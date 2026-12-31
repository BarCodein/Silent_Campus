"""Compose the fixed PenGPT trajectories and Md2Handwriting formulas.

Three pages share exactly the same trajectory archive, formula input and
canvas. The original page uses the untouched baseline PNGs. The two
coordinated profiles change only documented presentation parameters:
PenGPT line width (re-plotted from saved trajectories), Md2Handwriting
RenderSettings, final scale, common ink colour and vertical/horizontal heads.
All layout and measurements are written as JSON; this is an external
composition, not a native page of either model.
"""

import argparse
import hashlib
import json
from pathlib import Path

import numpy as np
from PIL import Image
from scipy import ndimage

ROOT = Path(__file__).resolve().parents[3]
RUN = ROOT / "target-round14/C/run-001"
WIDTH = 1500
HEIGHT = 1714
LEFT = 100
TOP = 70
ROW_HEIGHT = 142
GAP = 16
BOTTOM = 80
BACKGROUND = "#faf9f3"
SEQUENCE = [
    ("zh", 0), ("zh", 1), ("zh", 2),
    ("formula", "x-of-t"), ("formula", "v-max"), ("formula", "amplitude"), ("formula", "acceleration"),
    ("zh", 3), ("formula", "period"), ("zh", 4),
]
STRESS = ["nested-fraction", "definite-integral", "matrix", "piecewise"]
DETAILS = [
    ("detail1", "汉字与公式同页", (80, 360, 1100, 860)),
    ("detail2", "小数、负号、上下标、根号与分数", (80, 850, 1100, 1490)),
]
VARIANTS = [
    {
        "id": "original",
        "label": "原样",
        "description": "md2handwriting 默认设置与 PenGPT 原始 1.60 线宽，沿用旧版缩放/居中",
        "zhSource": "pengpt/line-{n:02d}.png",
        "zhScale": 0.85,
        "zhWeight": 1.60,
        "formulaProfile": "original",
        "formulaScale": 1.0,
        "formulaSettings": {"formula_scale": 1.0, "formula_stroke_width": 1.0,
                            "math_symbol_bold_strength": 1.0, "formula_opacity": 100.0},
        "ink": None,
        "formulaIndent": 220,
        "formulaOffsetY": 0,
        "zhOffsetY": 0,
    },
    {
        "id": "coordA",
        "label": "协调甲·蓝黑轻公式",
        "description": "汉字保留基线条宽并略缩小；公式减小字号、降低笔重；统一蓝黑墨；公式略上移",
        "zhSource": "pengpt/line-{n:02d}.png",
        "zhScale": 0.83,
        "zhWeight": 1.60,
        "formulaProfile": "coordA",
        "formulaScale": 1.0,
        "formulaSettings": {"formula_scale": 0.86, "formula_stroke_width": 0.6,
                            "math_symbol_bold_strength": 0.0, "formula_opacity": 100.0},
        "ink": "#26394A",
        "formulaIndent": 246,
        "formulaOffsetY": -3,
        "zhOffsetY": 0,
    },
    {
        "id": "coordB",
        "label": "协调乙·暖黑重汉字",
        "description": "汉字加重并略放大；公式略缩但保持接近默认笔重；统一暖黑墨；公式略下移",
        "zhSource": "pengpt/styles/w2.40/line-{n:02d}.png",
        "zhScale": 0.88,
        "zhWeight": 2.40,
        "formulaProfile": "coordB",
        "formulaScale": 1.0,
        "formulaSettings": {"formula_scale": 0.95, "formula_stroke_width": 1.0,
                            "math_symbol_bold_strength": 0.9, "formula_opacity": 100.0},
        "ink": "#1B1A18",
        "formulaIndent": 205,
        "formulaOffsetY": 2,
        "zhOffsetY": 0,
    },
]


def sha256(path):
    digest = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


def display(path):
    path = Path(path).resolve()
    return str(path.relative_to(ROOT)).replace("\\", "/") if path.is_relative_to(ROOT) else str(path)


def rgb(hex_color):
    value = hex_color.lstrip("#")
    return tuple(int(value[index:index + 2], 16) for index in (0, 2, 4))


def resized_layer(path, scale, ink_hex=None):
    source = Image.open(path).convert("RGBA")
    size = (max(1, round(source.width * scale)), max(1, round(source.height * scale)))
    if ink_hex is None:
        return source if size == source.size else source.resize(size, Image.Resampling.LANCZOS)
    alpha = source.getchannel("A")
    if size != source.size:
        alpha = alpha.resize(size, Image.Resampling.LANCZOS)
    layer = Image.new("RGBA", size, rgb(ink_hex) + (0,))
    layer.putalpha(alpha)
    return layer


def width_samples(layer):
    alpha = np.asarray(layer.getchannel("A"))
    ink = alpha >= 128
    if not ink.any():
        raise RuntimeError("component has no ink")
    distance = ndimage.distance_transform_edt(ink)
    ridge = ink & (distance >= ndimage.maximum_filter(distance, size=3) - 1e-9)
    widths = 2.0 * distance[ridge]
    if len(widths) == 0:
        raise RuntimeError("component has no ridge samples")
    return widths


def summarize(samples):
    samples = np.asarray(samples, dtype=float)
    return {
        "samples": int(len(samples)),
        "medianPx": round(float(np.median(samples)), 2),
        "meanPx": round(float(np.mean(samples)), 2),
        "p90Px": round(float(np.percentile(samples, 90)), 2),
    }


def compose_variant(variant, output_dir):
    page = Image.new("RGBA", (WIDTH, HEIGHT), rgb(BACKGROUND) + (255,))
    records = []
    zh_samples = []
    formula_samples = []
    label = variant["label"]
    for index, (kind, value) in enumerate(SEQUENCE):
        if kind == "zh":
            number = value + 1
            source = RUN / variant["zhSource"].format(n=number)
            scale = variant["zhScale"]
            ink = variant["ink"] if variant["ink"] else "#000000"
            layer = resized_layer(source, scale, variant["ink"])
            item_id = f"zh-{number}"
            x = LEFT
            offset_y = variant["zhOffsetY"]
            samples = width_samples(layer)
            zh_samples.extend(samples.tolist())
        else:
            source = RUN / "formulas" / variant["formulaProfile"] / f"{value}.png"
            scale = variant["formulaScale"]
            ink = variant["ink"] if variant["ink"] else "#12100E"
            layer = resized_layer(source, scale, variant["ink"])
            item_id = value
            x = LEFT + variant["formulaIndent"]
            offset_y = variant["formulaOffsetY"]
            samples = width_samples(layer)
            formula_samples.extend(samples.tolist())
        row_top = TOP + index * (ROW_HEIGHT + GAP)
        y = row_top + (ROW_HEIGHT - layer.height) // 2 + offset_y
        if x < 0 or y < 0 or x + layer.width > WIDTH or y + layer.height > HEIGHT:
            raise RuntimeError(f"component outside page: {variant['id']} {item_id} x={x} y={y} {layer.size}")
        page.alpha_composite(layer, (x, y))
        item_widths = width_samples(layer)
        records.append({
            "row": index,
            "kind": kind,
            "id": item_id,
            "source": display(source),
            "sourceSha256": sha256(source),
            "scale": scale,
            "ink": ink,
            "placed": [x, y, layer.width, layer.height],
            "rowTop": row_top,
            "rowCenter": row_top + ROW_HEIGHT / 2,
            "centerOffsetY": round(y + layer.height / 2 - (row_top + ROW_HEIGHT / 2), 2),
            "offsetYSetting": offset_y,
            "width": summarize(item_widths),
        })
    page_rgb = page.convert("RGB")
    page_file = output_dir / f"{variant['id']}.png"
    page_rgb.save(page_file)
    details = []
    detail_dir = output_dir / "details"
    detail_dir.mkdir(parents=True, exist_ok=True)
    for detail_id, detail_label, box in DETAILS:
        crop = page_rgb.crop(box)
        one = detail_dir / f"{variant['id']}-{detail_id}-1x.png"
        two = detail_dir / f"{variant['id']}-{detail_id}-2x.png"
        crop.save(one)
        crop.resize((crop.width * 2, crop.height * 2), Image.Resampling.LANCZOS).save(two)
        details.append({
            "id": detail_id,
            "label": detail_label,
            "box": list(box),
            "oneX": display(one),
            "twoX": display(two),
            "oneXSha256": sha256(one),
            "twoXSha256": sha256(two),
        })
    result = {
        "id": variant["id"],
        "label": label,
        "description": variant["description"],
        "page": display(page_file),
        "pageSha256": sha256(page_file),
        "zhSourcePattern": display(RUN / variant["zhSource"].format(n=1)).replace("line-01.png", "line-{n:02d}.png"),
        "zhScale": variant["zhScale"],
        "zhWeight": variant["zhWeight"],
        "formulaProfile": variant["formulaProfile"],
        "formulaScale": variant["formulaScale"],
        "formulaSettings": variant["formulaSettings"],
        "ink": variant["ink"],
        "formulaIndent": variant["formulaIndent"],
        "formulaOffsetY": variant["formulaOffsetY"],
        "zhOffsetY": variant["zhOffsetY"],
        "zh": summarize(zh_samples),
        "formulaMain": summarize(formula_samples),
        "rows": records,
        "details": details,
    }
    return result


def stress_sheets(output_dir):
    """Stack the four remaining formulas so failures stay visible."""
    result = {}
    for variant in VARIANTS:
        layers = []
        for formula_id in STRESS:
            source = RUN / "formulas" / variant["formulaProfile"] / f"{formula_id}.png"
            layers.append((formula_id, resized_layer(source, 1.0, variant["ink"])))
        width = max(layer.width for _, layer in layers) + 120
        height = sum(layer.height for _, layer in layers) + 50 * (len(layers) - 1) + 120
        sheet = Image.new("RGBA", (width, height), rgb(BACKGROUND) + (255,))
        y = 60
        records = []
        for formula_id, layer in layers:
            sheet.alpha_composite(layer, (60, y))
            records.append({"id": formula_id, "y": y, "width": layer.width, "height": layer.height})
            y += layer.height + 50
        file = output_dir / f"stress-{variant['id']}.png"
        sheet.convert("RGB").save(file)
        result[variant["id"]] = {
            "file": display(file),
            "sha256": sha256(file),
            "canvas": [width, height],
            "items": records,
            "formulaProfile": variant["formulaProfile"],
            "ink": variant["ink"],
        }
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", type=Path, default=RUN / "pages")
    args = parser.parse_args()
    output_dir = args.out.resolve()
    output_dir.mkdir(parents=True, exist_ok=True)
    started = __import__("time").perf_counter()
    variants = {variant["id"]: compose_variant(variant, output_dir) for variant in VARIANTS}
    stress = stress_sheets(output_dir)
    params = {
        "schema": "pen-mix-r14/v1",
        "page": {
            "width": WIDTH, "height": HEIGHT, "background": BACKGROUND,
            "left": LEFT, "top": TOP, "rowHeight": ROW_HEIGHT, "gap": GAP, "bottom": BOTTOM,
            "rowPitch": ROW_HEIGHT + GAP,
        },
        "sequence": [{"kind": kind, "value": value} for kind, value in SEQUENCE],
        "stress": STRESS,
        "details": [{"id": detail_id, "label": label, "box": list(box)} for detail_id, label, box in DETAILS],
        "alignment": "ink-box centre relative to fixed row centre; formulaOffsetY and zhOffsetY are added after centring",
        "variants": VARIANTS,
        "inputs": {
            "note": display(RUN / "pengpt/meta.json"),
            "noteSha256": sha256(RUN / "pengpt/meta.json"),
            "trajectories": display(RUN / "pengpt/trajectories.npz"),
            "trajectoriesSha256": sha256(RUN / "pengpt/trajectories.npz"),
            "formulaInput": "tools/p0/pen-mix-r14/inputs/unified-formulas.json",
            "formulaInputSha256": sha256(ROOT / "tools/p0/pen-mix-r14/inputs/unified-formulas.json"),
        },
        "postProcessing": "external layout, RGBA resize, ink tinting and optional formula/Chinese style profile; not native model output",
        "timings": {"composeWallSeconds": None},
    }
    params["timings"]["composeWallSeconds"] = round(__import__("time").perf_counter() - started, 3)
    metrics = {
        "schema": "pen-mix-r14/v1",
        "sampling": {
            "inkDefinition": "RGBA alpha >= 128 on the final placed layer before alpha compositing",
            "strokeEstimator": "2 * Euclidean distance transform sampled at 3x3 local maxima of the distance field",
            "units": "page pixels at 1500x1714 canvas",
            "error": "raster threshold/ridge approximation; anti-aliasing and resampling move the estimate by roughly 0.5-1 pixel; not a physical pen-width measurement",
        },
        "variants": variants,
        "stress": stress,
    }
    (RUN / "params.json").write_text(json.dumps(params, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    (RUN / "metrics.json").write_text(json.dumps(metrics, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    for variant_id, data in variants.items():
        print(f"{variant_id}\tzh={data['zh']['medianPx']}/{data['zh']['meanPx']}\tformula={data['formulaMain']['medianPx']}/{data['formulaMain']['meanPx']}\tpage={data['pageSha256']}")
    print(f"composeWallSeconds={params['timings']['composeWallSeconds']}")


if __name__ == "__main__":
    main()
