"""Render the fixed synthetic formulas with Md2Handwriting's own renderer.

This project runner only calls the retained upstream render_formula_image().
It records the explicit RenderSettings used by a style profile so width,
size and opacity changes stay reproducible and separate from Chinese output.
"""

import argparse
import hashlib
import json
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
RUN = ROOT / "target-round14/C/run-001"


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
    started_all = time.perf_counter()
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", type=Path, default=ROOT / "target-round13/E/run-001/source/Md2Handwriting")
    parser.add_argument("--input", type=Path, default=ROOT / "tools/p0/pen-mix-r14/inputs/unified-formulas.json")
    parser.add_argument("--out", type=Path, default=RUN / "formulas/original")
    parser.add_argument("--pydeps", type=Path, default=ROOT / "target-round13/E/run-001/pydeps")
    parser.add_argument("--base-size", type=int, default=96)
    parser.add_argument("--seed", type=int, default=0)
    parser.add_argument("--formula-scale", type=float, default=1.0)
    parser.add_argument("--formula-stroke-width", type=float, default=1.0)
    parser.add_argument("--math-symbol-bold-strength", type=float, default=1.0)
    parser.add_argument("--formula-opacity", type=float, default=100.0)
    parser.add_argument("--label", default="original")
    parser.add_argument("--font", type=Path)
    parser.add_argument("--math-font", type=Path)
    parser.add_argument("--no-math-font", action="store_true")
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
    settings = app.RenderSettings(
        seed=args.seed,
        render_scale=1.0,
        formula_scale=args.formula_scale,
        formula_stroke_width=args.formula_stroke_width,
        math_symbol_bold_strength=args.math_symbol_bold_strength,
        formula_opacity=args.formula_opacity,
    )
    items = json.loads(args.input.read_text(encoding="utf-8"))
    result = {
        "renderer": "Md2Handwriting (PlyusWang)",
        "label": args.label,
        "source": display_path(source),
        "sourceCommit": subprocess.check_output(
            ["git", "-C", str(source), "rev-parse", "HEAD"], text=True
        ).strip(),
        "runner": display_path(__file__),
        "runnerSha256": sha256(__file__),
        "input": display_path(args.input),
        "inputSha256": sha256(args.input),
        "baseSize": args.base_size,
        "seed": args.seed,
        "renderScale": settings.render_scale,
        "settings": {
            "formula_scale": settings.formula_scale,
            "formula_stroke_width": settings.formula_stroke_width,
            "math_symbol_bold_strength": settings.math_symbol_bold_strength,
            "formula_opacity": settings.formula_opacity,
            "formula_jitter_factor": settings.formula_jitter_factor,
            "formula_line_waviness": settings.formula_line_waviness,
            "formula_offset_x": settings.formula_offset_x,
            "formula_offset_y": settings.formula_offset_y,
        },
        "font": {"path": display_path(font_path), "sha256": sha256(font_path)},
        "mathFont": None if math_font is None else {
            "path": display_path(math_font),
            "sha256": sha256(math_font),
        },
        "pillow": PIL.__version__,
        "handright": getattr(handright, "__version__", "unknown"),
        "coldProcess": True,
        "includesLibraryAndFontLoad": True,
        "includesPngDiskWrite": True,
        "items": [],
    }
    for item in items:
        started = time.perf_counter()
        try:
            image = app.render_formula_image(
                item["latex"], args.base_size, settings, font_path, resolver, math_font
            )
            file = out_dir / f"{item['id']}.png"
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
    result["totalWallSeconds"] = round(time.perf_counter() - started_all, 3)
    (out_dir / "meta.json").write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    for item in result["items"]:
        print(f"{item['id']}\tok={item['ok']}\t{item.get('width', '')}x{item.get('height', '')}\t{item.get('error', '')}")
    print(f"label={args.label} totalWallSeconds={result['totalWallSeconds']:.3f} meta={out_dir / 'meta.json'}")


if __name__ == "__main__":
    main()
