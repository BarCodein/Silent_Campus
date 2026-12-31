"""Compose the same synthetic note with either Bimo or PenGPT Chinese lines.

This is an external layout step. Bimo supplies a native multi-line Chinese SVG
which is rasterized and sliced by ink rows; PenGPT supplies one-character
trajectories arranged into lines by Render-PenGPT-Lines.py. Formula lines are
the independent Md2Handwriting renders from this run.
"""

import argparse
import json
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[3]
RUN = ROOT / "target-round13/E/run-001"

SEQUENCE = [
    ("zh", 0),
    ("formula", "x-of-t"),
    ("formula", "v-max"),
    ("formula", "amplitude"),
    ("formula", "acceleration"),
    ("zh", 1),
    ("zh", 2),
    ("zh", 3),
    ("formula", "period"),
    ("zh", 4),
]


def ink_boxes_bimo(path):
    image = Image.open(path).convert("RGB")
    pixels = np.asarray(image)
    ink = pixels.min(axis=2) < 235
    rows = np.flatnonzero(ink.sum(axis=1) > 2)
    groups = []
    start = prev = int(rows[0])
    for value in rows[1:]:
        value = int(value)
        if value - prev > 12:
            groups.append((start, prev))
            start = value
        prev = value
    groups.append((start, prev))
    if len(groups) != 5:
        raise RuntimeError(f"expected 5 Bimo ink rows, found {len(groups)} in {path}")
    crops = []
    for top, bottom in groups:
        columns = np.flatnonzero(ink[top:bottom + 1].sum(axis=0) > 0)
        left, right = int(columns.min()), int(columns.max())
        crops.append(image.crop((max(0, left - 8), max(0, top - 8), min(image.width, right + 9), min(image.height, bottom + 9))))
    return crops, image.size, groups


def scaled(image, factor):
    return image.resize(
        (max(1, round(image.width * factor)), max(1, round(image.height * factor))),
        Image.Resampling.LANCZOS,
    )


def load_formulas(directory, ids):
    result = {}
    for formula_id in ids:
        path = directory / f"{formula_id}.png"
        if not path.exists():
            raise FileNotFoundError(path)
        result[formula_id] = Image.open(path).convert("RGBA")
    return result


def compose(chinese, formulas, args, label):
    row_height = args.row_height
    gap = args.gap
    top = args.top
    height = top + len(SEQUENCE) * row_height + (len(SEQUENCE) - 1) * gap + args.bottom
    page = Image.new("RGBA", (args.width, height), args.background)
    report = []
    y = top
    for kind, value in SEQUENCE:
        if kind == "zh":
            if value >= len(chinese):
                raise RuntimeError(f"missing Chinese line {value} for {label}")
            image, source = chinese[value]
        else:
            image, source = formulas[value], f"md2handwriting/{value}.png"
        image = image.copy()
        image.thumbnail((args.width - args.left - 70, row_height), Image.Resampling.LANCZOS)
        x = args.left + (args.formula_indent if kind == "formula" else 0)
        # Keep the natural line image; only center it vertically in the fixed row.
        yy = y + max(0, (row_height - image.height) // 2)
        if x + image.width > args.width - 30:
            raise RuntimeError(f"line too wide in {label}: {kind} {value} width={image.width} at x={x}")
        page.alpha_composite(image.convert("RGBA"), (x, yy))
        report.append({
            "kind": kind,
            "value": value,
            "source": source,
            "placed": [x, yy, image.width, image.height],
        })
        y += row_height + gap
    out = args.out / f"note-{label}.png"
    page.convert("RGB").save(out)
    return out, report


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--bimo-raster", type=Path, default=RUN / "outputs/bimo/mixed-note-2x.png")
    parser.add_argument("--bimo-scale", type=float, default=0.60)
    parser.add_argument("--pengpt-dir", type=Path, default=RUN / "outputs/pengpt")
    parser.add_argument("--pengpt-scale", type=float, default=0.85)
    parser.add_argument("--formula-dir", type=Path, default=RUN / "outputs/md2handwriting")
    parser.add_argument("--out", type=Path, default=RUN / "outputs/mixed")
    parser.add_argument("--width", type=int, default=1500)
    parser.add_argument("--left", type=int, default=100)
    parser.add_argument("--formula-indent", type=int, default=220)
    parser.add_argument("--row-height", type=int, default=142)
    parser.add_argument("--gap", type=int, default=16)
    parser.add_argument("--top", type=int, default=70)
    parser.add_argument("--bottom", type=int, default=80)
    parser.add_argument("--background", default="#faf9f3")
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    formula_ids = [value for kind, value in SEQUENCE if kind == "formula"]
    formulas = load_formulas(args.formula_dir.resolve(), formula_ids)

    boxes, bimo_size, rows = ink_boxes_bimo(args.bimo_raster.resolve())
    bimo_lines = [
        (scaled(image, args.bimo_scale), f"bimo mixed-note raster row {index + 1}")
        for index, image in enumerate(boxes)
    ]
    bimo_out, bimo_report = compose(bimo_lines, formulas, args, "bimo")

    pengpt_lines = []
    for index in range(1, 6):
        path = args.pengpt_dir.resolve() / f"line-{index:02d}.png"
        pengpt_lines.append((scaled(Image.open(path).convert("RGBA"), args.pengpt_scale), f"pengpt/line-{index:02d}.png"))
    pengpt_out, pengpt_report = compose(pengpt_lines, formulas, args, "pengpt")

    meta = {
        "layout": "external composition; not a native page of either Chinese model",
        "sequence": SEQUENCE,
        "bimoRaster": str(args.bimo_raster.resolve().relative_to(ROOT)).replace("\\", "/"),
        "bimoRasterSize": list(bimo_size),
        "bimoInkRows": rows,
        "bimoScale": args.bimo_scale,
        "pengptScale": args.pengpt_scale,
        "formulaDir": str(args.formula_dir.resolve().relative_to(ROOT)).replace("\\", "/"),
        "canvas": [args.width, args.width and (args.top + len(SEQUENCE) * args.row_height + (len(SEQUENCE) - 1) * args.gap + args.bottom)],
        "bimo": bimo_report,
        "pengpt": pengpt_report,
    }
    (args.out / "meta.json").write_text(json.dumps(meta, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"bimo={bimo_out} pengpt={pengpt_out} canvas={meta['canvas']}")


if __name__ == "__main__":
    main()
