"""Local block renderer for the application's opt-in HandwritingRenderer worker."""
import argparse
import io
import json
import os
import sys
import time
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

TOOLS = Path(__file__).resolve().parents[4] / "tools" / "handwriting"
sys.path.insert(0, str(TOOLS))
from engine import render as engine
from layout.document import parse, paginate
from cache.store import Cache


class Writer:
    """Use the configured hand and TeX engine only on cache misses."""

    def __init__(self, paths, preset, blocks):
        env = engine.build_child_env(paths, Path.cwd() / "env")
        os.environ.clear()
        os.environ.update(env)
        os.chdir(paths["source"])
        sys.path.insert(0, str(paths["source"]))
        from p3.write import Doc, Profile, doc_formulas
        from p6 import texmath
        import p1.formula
        p1.formula.ENGINE = "tex"
        self.doc = Doc
        self.hand = Profile("preset_" + preset, messy=(1.0, 1.0))
        self.hand.pen_kind = "gel"
        self.hand.pen_scale = 1.0
        formulas = doc_formulas([("math", b["value"]) for b in blocks if b["kind"] == "math"])
        texmath.set_preamble("")
        texmath.prefetch(formulas)
        if any("error" in texmath.default().entry(f) for f in formulas):
            raise ValueError("formula")

    def draw(self, kind, value, seed):
        doc = self.doc(self.hand, "blank", seed)
        doc.lang = "zh"
        doc.on_paper = False
        page = doc.cur
        if kind == "math":
            doc.display(value)
        else:
            for char in value:
                if engine.is_cjk(char) and char not in self.hand.gen["own_cjk"] and not self.hand.gen["cjk"].get(char):
                    raise ValueError("missing glyph")
            if kind == "text":
                if doc.write_line(value, 0):
                    return None
            else:
                doc.heading(int(kind[-1]), value)
        if len(doc.pages) != 1:
            raise ValueError("oversized block")
        alpha = Image.fromarray(page.pen.alpha())
        bounds = alpha.getbbox()
        if not bounds or min(bounds[:2]) <= 0 or bounds[2] >= alpha.width or bounds[3] >= alpha.height:
            raise ValueError("clipped ink")
        alpha = alpha.crop(bounds).filter(ImageFilter.GaussianBlur(0.4))
        scale = {"h1": 1.12, "h2": 1.0, "text": 0.82, "math": 1.0}[kind]
        size = tuple(max(1, round(d * scale)) for d in alpha.size)
        if kind != "math" and size[0] > 1296:
            return None
        ink = Image.new("RGBA", size, (23, 47, 80))
        ink.putalpha(alpha.resize(size, Image.Resampling.LANCZOS))
        # Let pagination account for the breathing room, including tall fractions.
        layer = Image.new("RGBA", (ink.width, max(115, ink.height + 44)))
        layer.paste(ink, (0, (layer.height - ink.height) // 2))
        return layer


def export(args):
    start = time.perf_counter()
    config, config_hash = engine.load_style_config()
    paths = engine.runtime_paths(args.runtime.resolve())
    engine.validate_runtime(paths, config)
    doc = engine.parse_document(args.input)
    blocks = parse(doc.raw.decode("utf-8-sig"))
    images = {im["line"]: im for section in doc.sections for im in section.image_records}
    if (sum(b["kind"] == "math" for b in blocks) != doc.formula_count
            or sum(b["kind"] == "image" for b in blocks) != len(images)
            or len(images) != doc.image_count):
        raise ValueError("input mismatch")
    preset = config["styles"][args.style]["preset"]
    cache = Cache(args.cache / "layers-v1")
    common = dict(version=engine.sha256_file(Path(__file__)), config=config_hash,
                  engine=engine.sha256_file(Path(engine.__file__)), assets=engine.asset_digest(paths["source"], preset),
                  style=args.style, seed=args.seed, width=1296)
    layers, rows = {}, []
    writer = None
    hits = 0
    for i, block in enumerate(blocks):
        kind, value = block["kind"], block["value"]
        line = block["line"]
        if kind == "math":
            engine.validate_formula(value, line)
        offset = 0
        while offset < len(value):
            portion = value[offset:offset + 24] if kind == "text" else value[offset:]
            while True:
                ident = f"{i}-{offset}"
                key = dict(common, position=ident, kind=kind, content=engine.sha256_bytes(portion.encode()))
                if kind == "image":
                    key["png"] = images[line]["sha256"]
                raw = cache.get(key)
                if raw is not None:
                    with Image.open(io.BytesIO(raw), formats=["PNG"]) as stored:
                        layer = stored.convert("RGBA")
                    hits += 1
                    break
                if kind == "image":
                    raw = Path(images[line]["resolved"]).read_bytes()
                    if engine.sha256_bytes(raw) != key["png"]:
                        raise ValueError("changed image")
                    with Image.open(io.BytesIO(raw), formats=["PNG"]) as img:
                        layer = img.convert("RGBA")
                else:
                    if writer is None:
                        writer = Writer(paths, preset, blocks)
                    try:
                        layer = writer.draw(kind, portion, (args.seed + i * 1009 + offset) % 2147483647)
                    except Exception as error:
                        raise engine.RenderFailure("ink", "line could not be drawn", line) from error
                if layer is None:
                    if kind != "text" or len(portion) < 2:
                        raise ValueError("too wide")
                    portion = portion[:-1]
                    continue
                buf = io.BytesIO()
                layer.save(buf, format="PNG")
                cache.put(key, buf.getvalue())
                break
            layers[ident] = layer
            rows.append(dict(id=ident, line=line, kind=kind, width=layer.width, height=layer.height))
            offset += len(portion)
    pages = paginate(rows)
    if not pages or [b["id"] for p in pages for b in p] != list(layers):
        raise ValueError("page order")
    import fitz
    args.out.mkdir()
    names = []
    with fitz.open() as pdf:
        for number, page in enumerate(pages, 1):
            sheet = Image.new("RGB", (1536, 2048), "#fffdf7")
            paper = ImageDraw.Draw(sheet)
            paper.line((91, 92, 91, 1956), fill="#e7c9bb", width=2)
            for box in page:
                layer = layers[box["id"]]
                x, y, w, h = (round(box[k]) for k in ("x", "y", "width", "height"))
                if (w, h) != layer.size:
                    layer = layer.resize((w, h), Image.Resampling.LANCZOS)
                paper.line((92, y+h+7, 1440, y+h+7), fill="#d9e3e7", width=2)
                sheet.paste(layer, (x, y), layer)
            name = f"page-{number}.png"
            names.append(name)
            sheet.save(args.out / name)
            pdf_page = pdf.new_page(width=576, height=768)
            pdf_page.insert_image(pdf_page.rect, filename=str(args.out / name))
        pdf.save(args.out / "document.pdf", deflate=True)
    manifest = dict(engine="Holograph layers", style=args.style, seed=args.seed,
                    inputSha256=doc.raw_sha256, pages=names, hanCount=doc.han_count,
                    formulaCount=doc.formula_count, imageCount=doc.image_count, fallbacks=[],
                    cacheHits=hits, cacheMisses=len(rows)-hits, layout=pages,
                    wallSeconds=round(time.perf_counter()-start, 3))
    (args.out / "manifest.json").write_text(json.dumps(manifest, indent=2), encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    for name in ("input", "out", "cache"):
        parser.add_argument("--" + name, required=True, type=Path)
    parser.add_argument("--style", choices=("A", "C", "E"), default="C")
    parser.add_argument("--seed", type=int, default=0)
    parser.add_argument("--runtime", type=Path, default=os.environ.get("QC_HOLOGRAPH_RUNTIME", engine.DEFAULT_RUNTIME))
    opts = parser.parse_args()
    opts.input, opts.out, opts.cache = opts.input.absolute(), opts.out.absolute(), opts.cache.absolute()
    if opts.out.exists():
        raise SystemExit("output exists")
    try:
        export(opts)
    except Exception as error:
        print(f"Render failed ({type(error).__name__}) at line {getattr(error, 'line', None)}", file=sys.stderr)
        raise SystemExit(1) from None
