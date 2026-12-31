"""Render the fixed unified LaTeX samples with Md2Handwriting's own renderer.

This runner only loads the upstream module and calls its existing
render_formula_image(); it does not patch upstream code or change its fonts.
"""

import argparse
import hashlib
import json
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
RUN = ROOT / "target-round13/E/run-001"


def sha256(path):
    digest = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


def display_path(path):
    path = Path(path).resolve()
    return str(path.relative_to(ROOT)).replace("\\", "/") if path.is_relative_to(ROOT) else str(path)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", type=Path, default=RUN / "source/Md2Handwriting")
    parser.add_argument("--input", type=Path, default=ROOT / "tools/p0/formula-r13/inputs/unified-formulas.json")
    parser.add_argument("--out", type=Path, default=RUN / "outputs/md2handwriting")
    parser.add_argument("--pydeps", type=Path, default=RUN / "pydeps")
    parser.add_argument("--base-size", type=int, default=96)
    parser.add_argument("--seed", type=int, default=0)
    parser.add_argument("--font", type=Path)
    parser.add_argument("--math-font", type=Path)
    parser.add_argument("--no-math-font", action="store_true")
    parser.add_argument("--tag", default="")
    args = parser.parse_args()

    source = args.source.resolve()
    out_dir = args.out.resolve()
    out_dir.mkdir(parents=True, exist_ok=True)
    sys.path.insert(0, str(args.pydeps.resolve()))
    sys.path.insert(0, str(source))

    import PIL
    import handright
    import handwriting_app as app

    font_path = (args.font or source / "to" / "香蕉闻雪灵感体.otf").resolve()
    if args.no_math_font:
        math_font = None
    else:
        math_font = (args.math_font or app.default_math_font_path()).resolve()
    if math_font is not None and not math_font.exists():
        raise FileNotFoundError(math_font)
    resolver = app.FontResolver(font_path, math_font)
    settings = app.RenderSettings(seed=args.seed, render_scale=1.0)
    items = json.loads(args.input.read_text(encoding="utf-8"))
    result = {
        "renderer": "Md2Handwriting (PlyusWang)",
        "source": str(source.relative_to(ROOT)).replace("\\", "/"),
        "sourceCommit": subprocess.check_output(
            ["git", "-C", str(source), "rev-parse", "HEAD"], text=True
        ).strip(),
        "runnerSha256": sha256(__file__),
        "input": str(args.input.resolve().relative_to(ROOT)).replace("\\", "/"),
        "inputSha256": sha256(args.input),
        "baseSize": args.base_size,
        "seed": args.seed,
        "renderScale": settings.render_scale,
        "font": {
            "path": display_path(font_path),
            "sha256": sha256(font_path),
        },
        "mathFont": None if math_font is None else {
            "path": display_path(math_font),
            "sha256": sha256(math_font),
        },
        "pillow": PIL.__version__,
        "handright": getattr(handright, "__version__", "unknown"),
        "items": [],
    }
    for item in items:
        started = time.perf_counter()
        try:
            image = app.render_formula_image(
                item["latex"], args.base_size, settings, font_path, resolver, math_font
            )
            stem = f"{item['id']}{args.tag}"
            file = out_dir / f"{stem}.png"
            image.save(file)
            result["items"].append({
                **item,
                "ok": True,
                "file": str(file.relative_to(ROOT)).replace("\\", "/"),
                "width": image.width,
                "height": image.height,
                "sha256": sha256(file),
                "renderMs": round((time.perf_counter() - started) * 1000, 1),
            })
        except Exception as error:
            result["items"].append({
                **item,
                "ok": False,
                "error": f"{type(error).__name__}: {error}",
                "renderMs": round((time.perf_counter() - started) * 1000, 1),
            })
    meta_name = f"meta{args.tag}.json"
    (out_dir / meta_name).write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    for item in result["items"]:
        print(f"{item['id']}\tok={item['ok']}\t{item.get('width', '')}x{item.get('height', '')}\t{item.get('error', '')}")
    print(f"meta={out_dir / meta_name}")


if __name__ == "__main__":
    main()
