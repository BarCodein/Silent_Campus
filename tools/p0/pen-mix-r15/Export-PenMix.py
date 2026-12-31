"""Round-fifteen independent local exporter for PenGPT Chinese + Md2Handwriting.

Inputs are UTF-8 Markdown with plain Chinese lines, optional ``#``/``##``
headings and ``<!-- after: formula-id[, ...] -->`` insertion comments, plus an
independent JSON list of LaTeX formulas.  The fixed fixture is supported end to
end.  Chinese trajectories come either from the previous round's first five
lines plus a fresh five-line tail rendered here, or from a D READY_API output
directory containing meta.json and trajectories.npz.

Formula bodies are rendered only by the retained Md2Handwriting renderer.
One explicitly recorded export-layer repair is applied: the upstream
pmatrix output has no outer parentheses, so tall parentheses are drawn in this
exporter's ink colour and flagged as post-processing.  Nothing else in the
formula glyphs is repainted or substituted.
"""

import argparse
import hashlib
import json
import math
import re
import sys
import time
import zlib
from datetime import datetime, timedelta, timezone
from pathlib import Path

import numpy as np
from PIL import Image, ImageChops, ImageDraw

try:
    from scipy import ndimage
except Exception:  # pragma: no cover - scipy is present in the retained venv
    ndimage = None

ROOT = Path(__file__).resolve().parents[3]
RUN = ROOT / "target-round15/C/run-001"
OLD_R14 = ROOT / "target-round14/C/run-001/pengpt"
TAIL_R15 = ROOT / "target-round15/C/run-001/pengpt-tail"
FORMULAS_R15 = ROOT / "target-round15/C/run-001/formulas"
SHARED_FORMULAS = ROOT / "tools/p0/formula-r13/inputs/unified-formulas.json"

PAGE_WIDTH = 1536
PAGE_HEIGHT = 2048
BACKGROUND = "#faf9f3"
INK = "#26394A"
LEFT = 120
FORMULA_LEFT = 346
ZH_BODY_SCALE = 0.83
ZH_TITLE_SCALE = 0.92
ZH_SECTION_SCALE = 0.83
FORMULA_PLACEMENT_SCALE = 1.0
ROW_GAP = 16
MIN_ROW_HEIGHT = 160
MIN_TOP_MARGIN = 36
ZH_OFFSET_Y = 0
FORMULA_OFFSET_Y = -3
RIGHT_MARGIN = 120
MIN_WIDTH_SCALE = 0.55
PDF_DPI = 96
BOX_PAD = 28

EXPECTED_FORMULA_IDS = [
    "x-of-t", "v-max", "amplitude", "acceleration", "period",
    "nested-fraction", "definite-integral", "matrix", "piecewise",
]
EXPECTED_INSERTION_IDS = [
    "x-of-t", "amplitude", "v-max", "acceleration", "period",
    "nested-fraction", "definite-integral", "matrix", "piecewise",
]


def beijing_now():
    return datetime.now(timezone(timedelta(hours=8))).strftime("%Y-%m-%dT%H:%M:%S+08:00")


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


def parse_manuscript(path):
    text = Path(path).read_text(encoding="utf-8")
    items = []
    for number, raw in enumerate(text.splitlines(), start=1):
        line = raw.rstrip()
        if not line.strip():
            continue
        comment = re.fullmatch(r"<!--\s*after:\s*(.*?)\s*-->", line.strip())
        if comment:
            ids = [part.strip() for part in comment.group(1).split(",") if part.strip()]
            if not ids or not items or items[-1]["kind"] != "zh":
                raise ValueError(f"line {number}: 'after' comment must follow a Chinese line and name formulas")
            items[-1]["after"].extend(ids)
            continue
        heading = re.match(r"^(#{1,6})\s+(.+?)\s*$", line)
        if heading:
            level = len(heading.group(1))
            role = "title" if level == 1 else "section"
            items.append({"kind": "zh", "role": role, "level": level,
                          "text": heading.group(2), "sourceLine": number, "after": []})
            continue
        if line.lstrip().startswith("<!--"):
            continue
        items.append({"kind": "zh", "role": "body", "level": 0,
                      "text": line.strip(), "sourceLine": number, "after": []})

    expanded = []
    zh_index = 0
    for item in items:
        zh_index += 1
        zh = dict(item)
        zh["zhIndex"] = zh_index
        zh["after"] = list(item["after"])
        expanded.append(zh)
        for formula_id in item["after"]:
            expanded.append({"kind": "formula", "id": formula_id, "afterZh": zh_index,
                             "sourceLine": item["sourceLine"]})
    return text, expanded


def load_formulas(path):
    records = json.loads(Path(path).read_text(encoding="utf-8"))
    by_id = {}
    for record in records:
        formula_id = record["id"]
        if formula_id in by_id:
            raise ValueError(f"duplicate formula id: {formula_id}")
        by_id[formula_id] = record
    return records, by_id


def resized_layer(path, scale, ink_hex):
    source = Image.open(path).convert("RGBA")
    size = (max(1, round(source.width * scale)), max(1, round(source.height * scale)))
    if size == source.size:
        alpha = source.getchannel("A")
    else:
        alpha = source.getchannel("A").resize(size, Image.Resampling.LANCZOS)
    layer = Image.new("RGBA", size, rgb(ink_hex) + (0,))
    layer.putalpha(alpha)
    return source.size, layer


def width_samples(layer):
    if ndimage is None:
        return np.asarray([], dtype=float)
    alpha = np.asarray(layer.getchannel("A"))
    ink = alpha >= 128
    if not ink.any():
        raise RuntimeError("component has no ink")
    distance = ndimage.distance_transform_edt(ink)
    ridge = ink & (distance >= ndimage.maximum_filter(distance, size=3) - 1e-9)
    widths = 2.0 * distance[ridge]
    return widths


def summarize_widths(widths):
    values = np.asarray(widths, dtype=float)
    return {
        "samples": int(len(values)),
        "medianPx": round(float(np.median(values)), 2),
        "meanPx": round(float(np.mean(values)), 2),
        "p90Px": round(float(np.percentile(values, 90)), 2),
    }


def summarize_many(samples):
    values = np.asarray(samples, dtype=float)
    return {
        "samples": int(len(values)),
        "medianPx": round(float(np.median(values)), 2),
        "meanPx": round(float(np.mean(values)), 2),
        "p90Px": round(float(np.percentile(values, 90)), 2),
    }


def render_trajectory_line(placed, file, px_per_unit, dpi, linewidth):
    """Same transparent line rendering contract as round fourteen."""
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    nonempty = [points for points in placed if len(points)]
    if not nonempty:
        raise RuntimeError(f"no strokes for {file}")
    x_min = min(float(np.min(points[:, 0])) for points in nonempty)
    x_max = max(float(np.max(points[:, 0])) for points in nonempty)
    y_max = max(float(np.max(points[:, 1])) for points in nonempty)
    y_min = min(float(np.min(points[:, 1])) for points in nonempty)
    pad = 0.045
    x0, x1 = x_min - pad, x_max + pad
    y0, y1 = -y_max - pad, -y_min + pad
    width_px = max(2, int(round((x1 - x0) * px_per_unit)))
    height_px = max(2, int(round((y1 - y0) * px_per_unit)))
    figure = plt.figure(figsize=(width_px / dpi, height_px / dpi), dpi=dpi)
    figure.patch.set_alpha(0.0)
    axes = figure.add_axes([0.0, 0.0, 1.0, 1.0])
    axes.set_facecolor("none")
    axes.axis("off")
    for points in placed:
        if len(points) > 1:
            axes.plot(points[:, 0], -points[:, 1], color="black", linewidth=linewidth,
                      solid_capstyle="round")
    axes.set_xlim(x0, x1)
    axes.set_ylim(y0, y1)
    axes.set_aspect("equal", adjustable="box")
    figure.savefig(file, dpi=dpi, transparent=True, pad_inches=0.0)
    plt.close(figure)
    return width_px, height_px


def split_pen_up_strokes(xs, ys):
    """Split one character array at consecutive duplicate pen-up endpoints."""
    points = np.column_stack([xs, ys])
    strokes = []
    start = 0
    for index in range(1, len(points)):
        if points[index, 0] == points[index - 1, 0] and points[index, 1] == points[index - 1, 1]:
            if index - start >= 2:
                strokes.append(points[start:index])
            start = index + 1
    if len(points) - start >= 2:
        strokes.append(points[start:])
    return strokes


def render_archive_line(archive, meta, meta_item, file):
    prefix = f"L{int(meta_item['line']):02d}"
    placed = []
    for index in range(int(meta_item["placedArrays"])):
        xs = archive[f"{prefix}_{index:02d}_x"]
        ys = archive[f"{prefix}_{index:02d}_y"]
        placed.extend(split_pen_up_strokes(xs, ys))
    if not placed:
        raise ValueError(f"line {meta_item['line']} has no drawable strokes")
    return render_trajectory_line(
        placed, file, float(meta["pxPerUnit"]), int(meta["dpi"]),
        float(meta.get("linewidth", 1.60)))


def load_meta(directory):
    directory = Path(directory).resolve()
    meta_path = directory / "meta.json"
    meta = json.loads(meta_path.read_text(encoding="utf-8"))
    return directory, meta, meta_path


def validate_trajectory_archive(meta, archive, expected_items):
    """Validate the round-fourteen per-line NPZ contract used by D's READY_API."""
    total_strokes = 0
    checked = []
    for item in expected_items:
        line = int(item["line"])
        prefix = f"L{line:02d}"
        count = int(item["placedArrays"])
        if count < 1:
            raise ValueError(f"line {line}: placedArrays is empty")
        if len(item.get("chars", [])) != len(item.get("skipped", [])) + count:
            raise ValueError(f"line {line}: chars/skipped/placedArrays disagree")
        if item.get("skipped"):
            raise ValueError(f"line {line}: skipped characters: {item['skipped']}")
        for index in range(count):
            x_key = f"{prefix}_{index:02d}_x"
            y_key = f"{prefix}_{index:02d}_y"
            if x_key not in archive or y_key not in archive:
                raise ValueError(f"missing trajectory arrays {x_key}/{y_key}")
            xs = archive[x_key]
            ys = archive[y_key]
            if xs.dtype != np.float32 or ys.dtype != np.float32:
                raise ValueError(f"{x_key}/{y_key}: expected float32")
            if xs.ndim != 1 or ys.ndim != 1 or len(xs) != len(ys) or len(xs) == 0:
                raise ValueError(f"{x_key}/{y_key}: arrays are not paired equal-length 1-D arrays")
            if not np.isfinite(xs).all() or not np.isfinite(ys).all():
                raise ValueError(f"{x_key}/{y_key}: non-finite value")
            checked.append(sum(1 for _ in xs))
            total_strokes += 1
    expected_keys = set()
    for item in expected_items:
        prefix = f"L{int(item['line']):02d}"
        for index in range(int(item["placedArrays"])):
            expected_keys.add(f"{prefix}_{index:02d}_x")
            expected_keys.add(f"{prefix}_{index:02d}_y")
    extra = sorted(set(archive.files) - expected_keys)
    if extra:
        raise ValueError(f"unexpected trajectory arrays: {extra[:4]}")
    return {"strokes": total_strokes, "points": checked, "keys": len(expected_keys)}


def prepare_glyph_sources(out, expanded, args):
    zh_items = [item for item in expanded if item["kind"] == "zh"]
    sources = {}
    provenance = {"mode": "independent-r14-plus-r15-tail"}
    if args.glyphs_dir:
        directory, meta, meta_path = load_meta(args.glyphs_dir)
        meta_items = meta.get("items", [])
        if len(meta_items) != len(zh_items):
            raise ValueError(f"glyph meta has {len(meta_items)} lines but manuscript has {len(zh_items)}")
        archive = np.load(directory / "trajectories.npz", allow_pickle=False)
        for number, (item, meta_item) in enumerate(zip(zh_items, meta_items), start=1):
            if int(meta_item["line"]) != number or meta_item["text"] != item["text"]:
                raise ValueError(f"glyph line {number} does not match manuscript text")
        archive_check = validate_trajectory_archive(meta, archive, meta_items)
        line_dir = out / "glyphs"
        line_dir.mkdir(parents=True, exist_ok=True)
        rendered = []
        for item, meta_item in zip(zh_items, meta_items):
            number = int(item["zhIndex"])
            file = line_dir / f"zh-{number:02d}.png"
            width, height = render_archive_line(archive, meta, meta_item, file)
            sources[number] = {
                "path": file, "width": width, "height": height, "metaItem": meta_item,
                "sourceKind": "d-ready-api",
            }
            rendered.append({"line": number, "file": display(file), "sha256": sha256(file),
                             "width": width, "height": height})
        provenance = {
            "mode": "d-ready-api",
            "directory": display(directory),
            "metaSha256": sha256(meta_path),
            "trajectories": display(directory / "trajectories.npz"),
            "trajectoriesSha256": sha256(directory / "trajectories.npz"),
            "model": meta.get("model"),
            "checkpointSha256": meta.get("checkpointSha256"),
            "seed": meta.get("seed"),
            "temperature": meta.get("temperature"),
            "inputSha256": meta.get("inputSha256"),
            "archiveCheck": archive_check,
            "penUpSplit": True,
            "renderNote": "re-rendered from the delivered trajectories; consecutive duplicate pen-up points split strokes and are not connected",
            "renderedLines": rendered,
            "metaSummary": {key: meta[key] for key in meta if key not in {"items"} and
                            isinstance(meta[key], (str, int, float, bool, type(None)))},
            "providerReported": {key: meta[key] for key in
                                 ("apiVersion", "totalChars", "requestedChars", "renderedChars",
                                  "uniqueChars", "cacheHits", "newlyGenerated",
                                  "generatedGlyphs", "failedChars", "cacheMisses",
                                  "generationSeconds", "modelLoadSeconds", "layoutSeconds",
                                  "cacheLookupSeconds", "trajectoryWriteSeconds",
                                  "totalWallSeconds", "coldWallSeconds", "hotWallSeconds",
                                  "modelLoaded", "cacheFormat", "cacheDir", "scriptSha256",
                                  "glyphSha256")
                                 if key in meta},
        }
        return sources, provenance

    if len(zh_items) != 10:
        raise ValueError("independent mode supports the fixed ten-line fixture (lines 1-5 from round 14, 6-10 from round 15 tail)")
    old_dir, old_meta, old_meta_path = load_meta(args.old_lines_dir)
    tail_dir, tail_meta, tail_meta_path = load_meta(args.tail_lines_dir)
    old_items = old_meta.get("items", [])
    tail_items = tail_meta.get("items", [])
    if len(old_items) != 5 or len(tail_items) != 5:
        raise ValueError("expected five lines in the round-fourteen source and five in the round-fifteen tail")
    old_ok = np.load(old_dir / "trajectories.npz", allow_pickle=False)
    tail_ok = np.load(tail_dir / "trajectories.npz", allow_pickle=False)
    old_check = validate_trajectory_archive(old_meta, old_ok, old_items)
    tail_check = validate_trajectory_archive(tail_meta, tail_ok, tail_items)
    line_dir = out / "glyphs"
    line_dir.mkdir(parents=True, exist_ok=True)
    legacy_raw_sha = {}
    rendered = []
    for number, item in enumerate(zh_items, start=1):
        if number <= 5:
            directory, meta, meta_item = old_dir, old_meta, old_items[number - 1]
            archive = old_ok
            local_line = number
            kind = "r14-reused-line"
        else:
            directory, meta, meta_item = tail_dir, tail_meta, tail_items[number - 6]
            archive = tail_ok
            local_line = number - 5
            kind = "r15-new-tail-line"
        if int(meta_item["line"]) != local_line or meta_item["text"] != item["text"]:
            raise ValueError(f"Chinese line {number} does not match {display(directory)} meta")
        raw_file = directory / f"line-{local_line:02d}.png"
        if not raw_file.is_file():
            raise ValueError(f"missing legacy Chinese line image: {display(raw_file)}")
        legacy_raw_sha[number] = sha256(raw_file)
        file = line_dir / f"zh-{number:02d}.png"
        width, height = render_archive_line(archive, meta, meta_item, file)
        sources[number] = {"path": file, "width": width, "height": height,
                           "metaItem": meta_item, "sourceKind": kind}
        rendered.append({"line": number, "file": display(file), "sha256": sha256(file),
                         "width": width, "height": height, "trajectorySource": display(directory)})
    provenance = {
        "mode": "independent-r14-plus-r15-tail",
        "penUpSplit": True,
        "renderNote": "all ten lines re-rendered in C from saved trajectories at the round-14 linewidth/PPU/DPI; consecutive duplicate pen-up points split strokes and are not connected",
        "renderedLines": rendered,
        "round14": {
            "directory": display(old_dir),
            "metaSha256": sha256(old_meta_path),
            "trajectoriesSha256": sha256(old_dir / "trajectories.npz"),
            "archiveCheck": old_check,
            "legacyRawLineSha256": {f"zh-{n}": legacy_raw_sha[n] for n in range(1, 6)},
            "model": old_meta.get("model"),
            "checkpointSha256": old_meta.get("checkpointSha256"),
            "seed": old_meta.get("seed"),
            "temperature": old_meta.get("temperature"),
            "userSelectedSample": "round-14 blind-selection sample C = coordA-light-blue",
        },
        "round15Tail": {
            "directory": display(tail_dir),
            "metaSha256": sha256(tail_meta_path),
            "trajectoriesSha256": sha256(tail_dir / "trajectories.npz"),
            "archiveCheck": tail_check,
            "legacyRawLineSha256": {f"zh-{n}": legacy_raw_sha[n] for n in range(6, 11)},
            "model": tail_meta.get("model"),
            "checkpointSha256": tail_meta.get("checkpointSha256"),
            "seed": tail_meta.get("seed"),
            "temperature": tail_meta.get("temperature"),
            "input": tail_meta.get("input"),
            "inputSha256": tail_meta.get("inputSha256"),
            "totalWallSeconds": tail_meta.get("totalWallSeconds"),
            "modelLoadSeconds": tail_meta.get("modelLoadSeconds"),
            "lines": [
                {"line": int(it["line"]), "text": it["text"], "width": it["width"],
                 "height": it["height"], "skipped": it["skipped"],
                 "elapsedSeconds": it.get("elapsedSeconds")}
                for it in tail_items
            ],
            "allChars": "".join(it["text"] for it in tail_items),
            "uniqueChars": len(set("".join(it["text"] for it in tail_items))),
        },
    }
    return sources, provenance


def add_matrix_parentheses(source, destination):
    """Draw tall outer parentheses for the upstream pmatrix glyph omission."""
    source_image = Image.open(source).convert("RGBA")
    alpha = source_image.getchannel("A")
    side_pad = 36
    top_pad = 10
    width = source_image.width + 2 * side_pad
    height = source_image.height + 2 * top_pad
    body = Image.new("L", (width, height), 0)
    body.paste(alpha, (side_pad, top_pad))
    supersample = 4
    big = Image.new("L", (width * supersample, height * supersample), 0)
    draw = ImageDraw.Draw(big)
    y_start = top_pad - 4
    y_end = top_pad + source_image.height + 4
    steps = 320
    for side in ("left", "right"):
        points = []
        for index in range(steps + 1):
            t = index / steps
            y = y_start + (y_end - y_start) * t
            bow = math.sin(math.pi * t) ** 0.75
            wobble = 0.55 * math.sin(t * 8.0 + (0.7 if side == "left" else 2.1))
            if side == "left":
                x_end = side_pad - 4
                x = x_end - (x_end - 8) * bow
            else:
                x_end = width - side_pad + 4
                x = x_end + (width - 8 - x_end) * bow
            points.append(((x + wobble) * supersample, y * supersample))
        for index in range(steps):
            t_mid = (index + 0.5) / steps
            final_width = 3.7 + 0.8 * math.sqrt(math.sin(math.pi * t_mid))
            stroke = max(2, int(round(final_width * supersample)))
            a = points[index]
            b = points[index + 1]
            draw.line([a, b], fill=255, width=stroke)
            radius = stroke / 2.0
            draw.ellipse([a[0] - radius, a[1] - radius, a[0] + radius, a[1] + radius], fill=255)
    bracket = big.resize((width, height), Image.Resampling.LANCZOS)
    combined = ImageChops.lighter(body, bracket)
    layer = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    layer.putalpha(combined)
    layer.save(destination)
    return {
        "sourceSize": [source_image.width, source_image.height],
        "fixedSize": [width, height],
        "sidePad": side_pad,
        "topPad": top_pad,
        "strokeWidthPx": [3.7, 4.5],
        "note": "upstream \\begin{pmatrix} omits outer parentheses; exporter draws them",
    }


def write_pdf(page_images, pdf_path, dpi=PDF_DPI):
    """Write a lossless two-page image PDF without letterboxing or stretching."""
    page_width_pt = PAGE_WIDTH / dpi * 72.0
    page_height_pt = PAGE_HEIGHT / dpi * 72.0
    count = len(page_images)
    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        f"<< /Type /Pages /Kids [{' '.join(f'{3 + 3 * i} 0 R' for i in range(count))}] /Count {count} >>".encode(),
    ]
    for index, image in enumerate(page_images, start=1):
        rgb_image = image.convert("RGB")
        data = zlib.compress(rgb_image.tobytes(), 9)
        name = f"Im{index}"
        content = (f"q {page_width_pt:.6f} 0 0 {page_height_pt:.6f} 0 0 cm "
                   f"/{name} Do Q").encode()
        image_number = 3 + 3 * (index - 1) + 2
        objects.append(
            (f"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 {page_width_pt:.6f} "
             f"{page_height_pt:.6f}] /Resources << /XObject << /{name} {image_number} 0 R >> >> "
             f"/Contents {3 + 3 * (index - 1) + 1} 0 R >>").encode())
        objects.append(b"<< /Length " + str(len(content)).encode() + b" >>\nstream\n" +
                       content + b"\nendstream")
        objects.append(
            (f"<< /Type /XObject /Subtype /Image /Width {rgb_image.width} "
             f"/Height {rgb_image.height} /ColorSpace /DeviceRGB /BitsPerComponent 8 "
             f"/Filter /FlateDecode /Length {len(data)} >>\nstream\n").encode() +
            data + b"\nendstream")
    output = bytearray(b"%PDF-1.4\n%\xe2\xe3\xcf\xd3\n")
    offsets = [0]
    for number, body in enumerate(objects, start=1):
        offsets.append(len(output))
        output += f"{number} 0 obj\n".encode() + body + b"\nendobj\n"
    xref = len(output)
    output += f"xref\n0 {len(objects) + 1}\n".encode()
    output += b"0000000000 65535 f \n"
    for offset in offsets[1:]:
        output += f"{offset:010d} 00000 n \n".encode()
    output += (f"trailer\n<< /Size {len(objects) + 1} /Root 1 0 R >>\n"
               f"startxref\n{xref}\n%%EOF\n").encode()
    Path(pdf_path).write_bytes(output)
    return {"pages": count, "mediaBoxPt": [0, 0, round(page_width_pt, 3), round(page_height_pt, 3)],
            "imageMode": "DeviceRGB 8-bit, FlateDecode", "dpi": dpi,
            "note": "image drawn to the full MediaBox; page and image are both 3:4"}


def main():
    started = time.perf_counter()
    parser = argparse.ArgumentParser()
    parser.add_argument("--manuscript", type=Path,
                        default=ROOT / "tools/p0/pen-mix-r15/inputs/manuscript.md")
    parser.add_argument("--formulas", type=Path,
                        default=ROOT / "tools/p0/pen-mix-r15/inputs/unified-formulas.json")
    parser.add_argument("--formulas-dir", type=Path, default=FORMULAS_R15)
    parser.add_argument("--old-lines-dir", type=Path, default=OLD_R14)
    parser.add_argument("--tail-lines-dir", type=Path, default=TAIL_R15)
    parser.add_argument("--glyphs-dir", type=Path,
                        help="D READY_API output directory with meta.json + trajectories.npz")
    parser.add_argument("--out", type=Path, default=RUN / "export")
    args = parser.parse_args()
    out = args.out.resolve()
    out.mkdir(parents=True, exist_ok=True)
    sys.dont_write_bytecode = True

    manuscript_text, expanded = parse_manuscript(args.manuscript)
    formula_records, formulas_by_id = load_formulas(args.formulas)
    if [record["id"] for record in formula_records] != EXPECTED_FORMULA_IDS:
        raise ValueError("this deliverable expects the fixed nine-formula input order")
    for item in expanded:
        if item["kind"] == "formula" and item["id"] not in formulas_by_id:
            raise ValueError(f"manuscript references unknown formula id {item['id']}")
    used_ids = [item["id"] for item in expanded if item["kind"] == "formula"]
    if used_ids != EXPECTED_INSERTION_IDS:
        raise ValueError(f"formula insertion order does not match the fixture: {used_ids}")
    zh_items = [item for item in expanded if item["kind"] == "zh"]
    if len(zh_items) != 10:
        raise ValueError("this deliverable expects the fixed ten Chinese lines")

    glyph_sources, glyph_provenance = prepare_glyph_sources(out, expanded, args)

    formula_dir = args.formulas_dir.resolve()
    formula_meta_path = formula_dir / "meta.json"
    formula_meta = json.loads(formula_meta_path.read_text(encoding="utf-8"))
    if formula_meta.get("settings", {}).get("formula_scale") != 0.86 or \
            formula_meta.get("settings", {}).get("formula_stroke_width") != 0.6 or \
            formula_meta.get("settings", {}).get("math_symbol_bold_strength") != 0.0:
        raise ValueError("formula profile does not match round-14 sample C parameters")
    if formula_meta.get("settings", {}).get("formula_opacity") != 100.0:
        raise ValueError("formula opacity must stay 100")
    formula_paths = {}
    for formula_id in EXPECTED_FORMULA_IDS:
        path = formula_dir / f"{formula_id}.png"
        if not path.is_file():
            raise ValueError(f"missing formula image: {display(path)}")
        formula_paths[formula_id] = path

    fixed_dir = out / "formula-fixed"
    fixed_dir.mkdir(parents=True, exist_ok=True)
    matrix_fix = add_matrix_parentheses(formula_paths["matrix"], fixed_dir / "matrix.png")
    matrix_fix["upstream"] = display(formula_paths["matrix"])
    matrix_fix["upstreamSha256"] = sha256(formula_paths["matrix"])
    matrix_fix["fixed"] = display(fixed_dir / "matrix.png")
    matrix_fix["fixedSha256"] = sha256(fixed_dir / "matrix.png")
    matrix_fix["postprocess"] = ["outer-parentheses"]
    formula_paths["matrix"] = fixed_dir / "matrix.png"

    # Load every layer first so page-height decisions use final pixel heights.
    loaded = []
    for item in expanded:
        if item["kind"] == "zh":
            number = int(item["zhIndex"])
            role = item["role"]
            scale = ZH_TITLE_SCALE if role == "title" else (
                ZH_SECTION_SCALE if role == "section" else ZH_BODY_SCALE)
            source = glyph_sources[number]["path"]
            raw_size, layer = resized_layer(source, scale, INK)
            x = LEFT
            offset_y = ZH_OFFSET_Y
            item_id = f"zh-{number}"
            record = {
                "order": 0, "kind": "zh", "id": item_id, "role": role,
                "text": item["text"], "sourceLine": item["sourceLine"],
                "source": display(source), "sourceSha256": sha256(source),
                "rawSize": [glyph_sources[number]["width"], glyph_sources[number]["height"]],
                "scale": scale, "ink": INK, "x": x, "offsetY": offset_y,
                "formulaLeft": False,
            }
        else:
            formula_id = item["id"]
            formula = formulas_by_id[formula_id]
            source = formula_paths[formula_id]
            raw_size, layer = resized_layer(source, FORMULA_PLACEMENT_SCALE, INK)
            x = FORMULA_LEFT
            offset_y = FORMULA_OFFSET_Y
            item_id = formula_id
            record = {
                "order": 0, "kind": "formula", "id": item_id, "role": "formula",
                "title": formula.get("title"), "latex": formula["latex"],
                "afterZh": item["afterZh"], "sourceLine": item["sourceLine"],
                "source": display(source), "sourceSha256": sha256(source),
                "rawSize": list(raw_size), "scale": FORMULA_PLACEMENT_SCALE,
                "ink": INK, "x": x, "offsetY": offset_y,
            }
            if formula_id == "matrix":
                raw_path = formula_dir / "matrix.png"
                record.update({
                    "upstreamSource": display(raw_path),
                    "upstreamSha256": sha256(raw_path),
                    "upstreamSize": matrix_fix["sourceSize"],
                    "postprocess": ["outer-parentheses"],
                    "upstreamMissingStructure": ["outer parentheses"],
                    "postprocessNote": matrix_fix["note"],
                })
        width_scale = 1.0
        max_width = PAGE_WIDTH - RIGHT_MARGIN - x
        if layer.width > max_width:
            width_scale = max_width / layer.width
            if width_scale < MIN_WIDTH_SCALE:
                raise RuntimeError(f"{item_id}: would need scale {width_scale:.3f} to fit; refusing illegible shrink")
            new_size = (max(1, round(layer.width * width_scale)),
                        max(1, round(layer.height * width_scale)))
            layer = layer.resize(new_size, Image.Resampling.LANCZOS)
            record["scale"] = round(record["scale"] * width_scale, 6)
        record["widthScaleApplied"] = round(width_scale, 6)
        record["placedSize"] = [layer.width, layer.height]
        record["_layer"] = layer
        record["_rawSize"] = raw_size
        loaded.append(record)

    # A level-two heading starts a new page.  Very long sections would continue
    # onto additional pages; the fixed fixture uses exactly two pages.
    pages = []
    current = {"items": [], "startedBy": None}
    for record in loaded:
        if record["kind"] == "zh" and record["role"] == "section" and current["items"]:
            pages.append(current)
            current = {"items": [], "startedBy": record["id"]}
        if not current["items"] and record["kind"] == "zh" and record["role"] == "section":
            current["startedBy"] = record["id"]
        current["items"].append(record)
    if current["items"]:
        pages.append(current)

    final_pages = []
    for page in pages:
        chunks = []
        chunk = []
        for record in page["items"]:
            trial = chunk + [record]
            max_height = max(r["placedSize"][1] for r in trial)
            row_height = max(max_height + 4, MIN_ROW_HEIGHT)
            needed = row_height * len(trial) + ROW_GAP * (len(trial) - 1)
            if needed > PAGE_HEIGHT - 2 * MIN_TOP_MARGIN and chunk:
                chunks.append(chunk)
                chunk = [record]
            else:
                chunk = trial
        if chunk:
            chunks.append(chunk)
        for chunk in chunks:
            final_pages.append({"startedBy": page["startedBy"], "items": chunk})

    pages_dir = out
    zoom_dir = out / "zoom"
    zoom_dir.mkdir(parents=True, exist_ok=True)
    page_images = []
    page_records = []
    zh_pool = []
    formula_pool = []
    order = 0
    for page_number, page in enumerate(final_pages, start=1):
        chunk = page["items"]
        max_height = max(record["placedSize"][1] for record in chunk)
        row_height = max(max_height + 4, MIN_ROW_HEIGHT)
        total_height = row_height * len(chunk) + ROW_GAP * (len(chunk) - 1)
        top = round((PAGE_HEIGHT - total_height) / 2)
        if top < MIN_TOP_MARGIN:
            raise RuntimeError(f"page {page_number} does not fit vertically")
        canvas = Image.new("RGBA", (PAGE_WIDTH, PAGE_HEIGHT), rgb(BACKGROUND) + (255,))
        record_list = []
        for index, record in enumerate(chunk, start=1):
            order += 1
            layer = record.pop("_layer")
            record.pop("_rawSize", None)
            width, height = layer.size
            x = record["x"]
            row_top = top + (index - 1) * (row_height + ROW_GAP)
            row_center = row_top + row_height / 2
            y = row_top + round((row_height - height) / 2) + record["offsetY"]
            placed = [x, y, width, height]
            clipped = x < 0 or y < 0 or x + width > PAGE_WIDTH or y + height > PAGE_HEIGHT
            if clipped:
                raise RuntimeError(f"{record['id']} is outside page {page_number}: {placed}")
            canvas.alpha_composite(layer, (x, y))
            alpha = np.asarray(layer.getchannel("A"))
            ys, xs = np.where(alpha >= 128)
            bbox = [int(xs.min()), int(ys.min()), int(xs.max()) + 1, int(ys.max()) + 1]
            widths = width_samples(layer)
            if record["kind"] == "zh":
                zh_pool.extend(widths.tolist())
            else:
                formula_pool.extend(widths.tolist())
            ink_center_y = y + (bbox[1] + bbox[3]) / 2
            record.update({
                "order": order, "page": page_number, "orderOnPage": index,
                "placed": placed, "rowTop": row_top, "rowHeight": row_height,
                "rowCenter": round(row_center, 2),
                "centerOffsetY": round(y + height / 2 - row_center, 2),
                "inkBoxInLayer": bbox,
                "inkCenterOffsetY": round(ink_center_y - row_center, 2),
                "width": summarize_widths(widths),
                "clipped": False,
                "overflow": False,
                "fallback": "none",
                "structureFallback": "none",
            })
            record_list.append(record)
            # 1x/2x formula close-up from the actual composited page.
            if record["kind"] == "formula":
                box = (max(0, x - BOX_PAD), max(0, y - BOX_PAD),
                       min(PAGE_WIDTH, x + width + BOX_PAD), min(PAGE_HEIGHT, y + height + BOX_PAD))
                crop = canvas.convert("RGB").crop(box)
                one = zoom_dir / f"{record['id']}-1x.png"
                two = zoom_dir / f"{record['id']}-2x.png"
                crop.save(one)
                crop.resize((crop.width * 2, crop.height * 2), Image.Resampling.LANCZOS).save(two)
                record["zoom1x"] = display(one)
                record["zoom2x"] = display(two)
                record["zoomBox"] = list(box)
        rgb_page = canvas.convert("RGB")
        page_file = pages_dir / f"page-{page_number}.png"
        rgb_page.save(page_file)
        page_images.append(rgb_page)
        page_records.append({
            "page": page_number, "file": display(page_file), "sha256": sha256(page_file),
            "size": [PAGE_WIDTH, PAGE_HEIGHT], "top": top, "rowHeight": row_height,
            "rowGap": ROW_GAP, "items": len(record_list),
            "startedBy": page["startedBy"], "records": record_list,
        })

    # Upstream matrix close-up for an honest before/after comparison.
    upstream_source = formula_dir / "matrix.png"
    upstream_size, upstream_layer = resized_layer(upstream_source, FORMULA_PLACEMENT_SCALE, INK)
    upstream_px = Image.new("RGBA", (upstream_layer.width + 2 * BOX_PAD,
                                     upstream_layer.height + 2 * BOX_PAD), rgb(BACKGROUND) + (255,))
    upstream_px.alpha_composite(upstream_layer, (BOX_PAD, BOX_PAD))
    upstream_rgb = upstream_px.convert("RGB")
    up1 = zoom_dir / "matrix-upstream-1x.png"
    up2 = zoom_dir / "matrix-upstream-2x.png"
    upstream_rgb.save(up1)
    upstream_rgb.resize((upstream_rgb.width * 2, upstream_rgb.height * 2),
                        Image.Resampling.LANCZOS).save(up2)

    pdf_info = write_pdf(page_images, out / "document.pdf")
    pdf_info["sha256"] = sha256(out / "document.pdf")
    pdf_info["file"] = display(out / "document.pdf")

    formula_meta_relative = display(formula_meta_path)
    provenance = {
        "manuscript": {"path": display(args.manuscript), "sha256": sha256(args.manuscript),
                       "text": manuscript_text},
        "formulaInput": {
            "path": display(args.formulas), "sha256": sha256(args.formulas),
            "sharedPath": display(SHARED_FORMULAS), "sharedSha256": sha256(SHARED_FORMULAS),
            "sameAsShared": sha256(args.formulas) == sha256(SHARED_FORMULAS),
        },
        "formulaRender": {
            "directory": display(formula_dir), "meta": formula_meta_relative,
            "metaSha256": sha256(formula_meta_path),
            "label": formula_meta.get("label"), "settings": formula_meta.get("settings"),
            "baseSize": formula_meta.get("baseSize"), "seed": formula_meta.get("seed"),
            "sourceCommit": formula_meta.get("sourceCommit"),
            "totalWallSeconds": formula_meta.get("totalWallSeconds"),
            "images": [
                {"id": item["id"], "width": item.get("width"), "height": item.get("height"),
                 "sha256": item.get("sha256")}
                for item in formula_meta.get("items", [])
            ],
            "matrixRepair": matrix_fix,
        },
        "glyphs": glyph_provenance,
        "style": {
            "source": "round-14 blind-selection sample C = coordA-light-blue",
            "background": BACKGROUND, "ink": INK,
            "zhBodyScale": ZH_BODY_SCALE, "zhTitleScale": ZH_TITLE_SCALE,
            "zhSectionScale": ZH_SECTION_SCALE,
            "formulaBakedSettings": formula_meta.get("settings"),
            "formulaPlacementScale": FORMULA_PLACEMENT_SCALE,
            "formulaInputIndentAbsolute": FORMULA_LEFT, "left": LEFT,
            "zhOffsetY": ZH_OFFSET_Y, "formulaOffsetY": FORMULA_OFFSET_Y,
        },
    }
    manifest = {
        "schema": "pen-mix-r15/export-1",
        "generatedAt": beijing_now(),
        "status": "READY",
        "page": {"width": PAGE_WIDTH, "height": PAGE_HEIGHT, "background": BACKGROUND,
                 "pdfDpi": PDF_DPI, "pdfFile": display(out / "document.pdf")},
        "inventory": {
            "chineseLines": len(zh_items), "formulaInstances": len(used_ids),
            "uniqueFormulaIds": len(set(used_ids)), "pages": len(page_records),
            "formulaIds": used_ids,
        },
        "provenance": provenance,
        "pages": page_records,
        "pdf": pdf_info,
        "zoom": {
            "directory": display(zoom_dir),
            "formulaIds": list(EXPECTED_FORMULA_IDS),
            "files": sorted(f.name for f in zoom_dir.glob("*.png")),
            "paddingPx": BOX_PAD,
            "note": "formula crops come from the final page; matrix upstream is shown separately",
        },
        "fixes": [matrix_fix],
        "limitations": [
            "The upstream Md2Handwriting pmatrix render has no outer parentheses; the exporter draws them and marks the repair.",
            "The acceleration negative sign remains tight to the equals sign as produced by the upstream renderer; no glyph was redrawn.",
            "Formula bodies are external imports laid out by this exporter, not a native mixed page of either model.",
            "Only the fixed synthetic fixture was verified; arbitrary long lines or unseen LaTeX may need additional handling.",
        ],
    }
    (out / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
                                       encoding="utf-8")

    export_wall = round(time.perf_counter() - started, 3)
    metrics = {
        "schema": "pen-mix-r15/metrics-1",
        "generatedAt": beijing_now(),
        "exportWallSeconds": export_wall,
        "glyphModelSeconds": glyph_provenance.get("round15Tail", {}).get("totalWallSeconds")
        if glyph_provenance["mode"] != "d-ready-api" else glyph_provenance.get("providerReported"),
        "formulaRenderSeconds": formula_meta.get("totalWallSeconds"),
        "pageSize": [PAGE_WIDTH, PAGE_HEIGHT],
        "inventory": manifest["inventory"],
        "inkWidth": {"zh": summarize_widths(zh_pool), "formula": summarize_widths(formula_pool),
                     "note": "ridge samples pooled over all placed rows of each kind"},
        "rowCount": sum(len(page["records"]) for page in page_records),
        "widthScaleApplied": {row["id"]: row["widthScaleApplied"]
                              for page in page_records for row in page["records"]
                              if row["widthScaleApplied"] != 1.0},
        "clippedRows": {row["id"]: True for page in page_records for row in page["records"]
                        if row["clipped"]},
        "fallbacks": {row["id"]: row["fallback"] for page in page_records for row in page["records"]
                      if row["fallback"] != "none"},
        "postprocess": [{"id": row["id"], "actions": row["postprocess"]}
                        for page in page_records for row in page["records"]
                        if row.get("postprocess")],
        "zoomFiles": manifest["zoom"]["files"],
        "pdf": pdf_info,
    }
    (out / "metrics.json").write_text(json.dumps(metrics, ensure_ascii=False, indent=2) + "\n",
                                      encoding="utf-8")
    for page in page_records:
        print(f"page {page['page']}: {page['items']} items {page['size']} top={page['top']} "
              f"rowHeight={page['rowHeight']}")
    print(f"inventory: {manifest['inventory']}")
    print(f"export={display(out)} wallSeconds={export_wall} ink={metrics['inkWidth']}")


if __name__ == "__main__":
    main()
