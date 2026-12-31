#!/usr/bin/env python3
"""Enlarge real variant pairs from a round-16 glyphs.py layout output.

Reads a layout meta.json/trajectories.npz pair and draws each selected character's
variant 0 and variant 1 side by side at one shared scale. The display translates each
glyph to its cell using its own min-x/min-y origin; it does not scale-normalize,
rotate, or alter the source arrays. The JSON report records stroke/point counts and
translation-normalized geometry so a pure translation cannot masquerade as a new
sample. This is a D-line evidence helper, not part of C's required interface.
"""

from __future__ import annotations

import argparse
import hashlib
import io
import json
import os
import shutil
import sys
import time
import uuid
from pathlib import Path

sys.dont_write_bytecode = True

import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[3]
PAGE_WIDTH = 1536
PAGE_HEIGHT = 2048
SUPERSAMPLE = 2
STROKE_WIDTH = 6.0
PAPER = (250, 249, 243)
INK = (24, 30, 44)
LEFT = 110.0
RIGHT = 70.0
TOP = 180.0
BOTTOM = 100.0
COLUMN_GAP = 80.0
ROW_GAP = 28.0
MAX_ROWS = 4


class PairError(Exception):
    """Fixed, content-free failure category for the command line."""


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest().upper()


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


def display_path(path: Path) -> str:
    path = path.resolve()
    return str(path.relative_to(ROOT)).replace("\\", "/") if path.is_relative_to(ROOT) else str(path)


def font(size: int):
    try:
        return ImageFont.load_default(size=size)
    except TypeError:
        return ImageFont.load_default()


def split_strokes(x: np.ndarray, y: np.ndarray) -> list[np.ndarray]:
    points = np.column_stack((x, y)).astype(np.float64)
    strokes: list[np.ndarray] = []
    start = 0
    for index in range(1, len(points)):
        if points[index, 0] == points[index - 1, 0] and points[index, 1] == points[index - 1, 1]:
            if index - start >= 2:
                strokes.append(points[start:index])
            start = index + 1
    if len(points) - start >= 2:
        strokes.append(points[start:])
    return strokes


def glyph_stats(strokes: list[np.ndarray]) -> tuple[dict, np.ndarray]:
    points = np.concatenate(strokes, axis=0)
    shifted = points - np.array([points[:, 0].min(), points[:, 1].min()])
    return {
        "strokes": len(strokes),
        "points": int(len(points)),
        "width": round(float(points[:, 0].max() - points[:, 0].min()), 6),
        "height": round(float(points[:, 1].max() - points[:, 1].min()), 6),
    }, shifted


def pair_distance(first: np.ndarray, second: np.ndarray) -> dict:
    distances = np.sqrt(((first[:, None, :] - second[None, :, :]) ** 2).sum(axis=2))
    forward = distances.min(axis=1)
    backward = distances.min(axis=0)
    return {
        "meanChamfer": round(float((forward.mean() + backward.mean()) / 2.0), 6),
        "maxNearest": round(float(max(forward.max(), backward.max())), 6),
    }


def run(args) -> None:
    started = time.perf_counter()
    meta_path = args.meta.resolve()
    out_dir = args.out.resolve()
    if not meta_path.is_file():
        raise PairError("meta.json is missing")
    if out_dir.exists():
        raise PairError("output directory already exists; use a new path")
    meta = json.loads(meta_path.read_text(encoding="utf-8"))
    if meta.get("mode") != "layout" or int(meta.get("variants", 1)) < 2:
        raise PairError("pair sheet requires a layout output with at least two variants")
    trajectory_path = meta_path.parent / "trajectories.npz"
    if not trajectory_path.is_file():
        raise PairError("trajectories.npz is missing beside meta.json")
    meta_traj = (meta.get("trajectories") or {}).get("file")
    if meta_traj and (ROOT / meta_traj).resolve() != trajectory_path:
        raise PairError("meta trajectory path does not match its output directory")
    glyph_map: dict[tuple[str, int], tuple[np.ndarray, np.ndarray]] = {}
    order: list[str] = []
    with np.load(trajectory_path, allow_pickle=False) as archive:
        for item in meta.get("items", []):
            chars = item.get("chars") or []
            variants = item.get("variants")
            if "variants" not in item or not isinstance(variants, list) or len(variants) != len(chars):
                raise PairError("meta items have no parallel variants array")
            for char in chars:
                if char not in order:
                    order.append(char)
            for index, (char, variant) in enumerate(zip(chars, variants)):
                x_key = f"L{int(item['line']):02d}_{index:02d}_x"
                y_key = f"L{int(item['line']):02d}_{index:02d}_y"
                x = np.asarray(archive[x_key], dtype=np.float32)
                y = np.asarray(archive[y_key], dtype=np.float32)
                if x.dtype != np.float32 or y.dtype != np.float32 or x.shape != y.shape or not np.isfinite(x).all() or not np.isfinite(y).all():
                    raise PairError("placed arrays are not equal-length finite float32")
                glyph_map.setdefault((char, int(variant)), (x, y))
    if args.chars:
        selected = [char for char in args.chars if "\u4e00" <= char <= "\u9fff"]
    else:
        selected = [char for char in order if (char, 0) in glyph_map and (char, 1) in glyph_map]
    selected = list(dict.fromkeys(selected))
    if not selected:
        raise PairError("no selected characters with both variants")
    if len(selected) > MAX_ROWS:
        raise PairError("select at most four characters for the fixed pair sheet")
    missing = [char for char in selected if (char, 0) not in glyph_map or (char, 1) not in glyph_map]
    if missing:
        raise PairError("a selected character lacks variant 0 or variant 1")

    prepared = []
    stats_rows = []
    for char in selected:
        row = {"char": char, "variants": {}}
        strokes_by_variant = {}
        shifted_by_variant = {}
        for variant in (0, 1):
            x, y = glyph_map[(char, variant)]
            strokes = split_strokes(x, y)
            if not strokes:
                raise PairError("selected variant has no drawable strokes")
            stats, shifted = glyph_stats(strokes)
            row["variants"][str(variant)] = stats
            strokes_by_variant[variant] = strokes
            shifted_by_variant[variant] = shifted
        row["geometry"] = pair_distance(shifted_by_variant[0], shifted_by_variant[1])
        stats_rows.append(row)
        prepared.append((char, strokes_by_variant))

    rows = len(prepared)
    cell_width = (PAGE_WIDTH - LEFT - RIGHT - COLUMN_GAP) / 2.0
    cell_height = (PAGE_HEIGHT - TOP - BOTTOM - ROW_GAP * (rows - 1)) / rows
    max_width = max(stats["variants"][str(v)]["width"] for stats in stats_rows for v in (0, 1))
    max_height = max(stats["variants"][str(v)]["height"] for stats in stats_rows for v in (0, 1))
    cell_pad = 54.0
    scale = min((cell_width - 2 * cell_pad) / max(max_width, 1e-9),
                (cell_height - 2 * cell_pad) / max(max_height, 1e-9))
    display_scale = scale * SUPERSAMPLE
    image = Image.new("RGB", (PAGE_WIDTH * SUPERSAMPLE, PAGE_HEIGHT * SUPERSAMPLE), PAPER)
    draw = ImageDraw.Draw(image)
    title_font = font(38 * SUPERSAMPLE)
    header_font = font(30 * SUPERSAMPLE)
    label_font = font(30 * SUPERSAMPLE)
    footer_font = font(20 * SUPERSAMPLE)
    ink_width = max(1, round(STROKE_WIDTH * SUPERSAMPLE))
    radius = ink_width / 2.0
    draw.text((PAGE_WIDTH * SUPERSAMPLE / 2, 55 * SUPERSAMPLE),
              "variant pairs - translation-normalized display", font=title_font, fill=INK, anchor="mm")
    for column, label in enumerate(("variant 0", "variant 1")):
        center = LEFT + column * (cell_width + COLUMN_GAP) + cell_width / 2.0
        draw.text((center * SUPERSAMPLE, 128 * SUPERSAMPLE), label, font=header_font, fill=INK, anchor="mm")
    for row_index, (char, strokes_by_variant) in enumerate(prepared):
        row_top = TOP + row_index * (cell_height + ROW_GAP)
        draw.text((45 * SUPERSAMPLE, (row_top + cell_height / 2.0) * SUPERSAMPLE),
                  f"c{row_index + 1}", font=label_font, fill=INK, anchor="lm")
        for column, variant in enumerate((0, 1)):
            cell_x = LEFT + column * (cell_width + COLUMN_GAP)
            cell_y = row_top
            ox = cell_x + cell_pad + (cell_width - 2 * cell_pad - stats_rows[row_index]["variants"][str(variant)]["width"] * scale) / 2.0
            oy = cell_y + cell_pad + (cell_height - 2 * cell_pad - stats_rows[row_index]["variants"][str(variant)]["height"] * scale) / 2.0
            for stroke in strokes_by_variant[variant]:
                shifted = stroke - np.array([stroke[:, 0].min(), stroke[:, 1].min()])
                # Use the same glyph origin for every stroke of this variant.
                all_points = np.concatenate(strokes_by_variant[variant], axis=0)
                origin = np.array([all_points[:, 0].min(), all_points[:, 1].min()])
                shifted = stroke - origin
                xs = (ox + shifted[:, 0] * scale) * SUPERSAMPLE
                ys = (oy + shifted[:, 1] * scale) * SUPERSAMPLE
                points = list(zip(xs.tolist(), ys.tolist()))
                if len(points) >= 2:
                    draw.line(points, fill=INK, width=ink_width, joint="curve")
                    for px, py in (points[0], points[-1]):
                        draw.ellipse((px - radius, py - radius, px + radius, py + radius), fill=INK)
    draw.text((PAGE_WIDTH * SUPERSAMPLE / 2, (PAGE_HEIGHT - 42) * SUPERSAMPLE),
              "same scale; no rotation or scale normalization; source arrays unchanged",
              font=footer_font, fill=INK, anchor="mm")
    page = image.resize((PAGE_WIDTH, PAGE_HEIGHT), Image.Resampling.LANCZOS)
    buffer = io.BytesIO()
    page.save(buffer, format="PNG", optimize=True)
    page_bytes = buffer.getvalue()
    created = False
    try:
        out_dir.mkdir(parents=True, exist_ok=False)
        created = True
        page_file = out_dir / "pair-sheet.png"
        temporary = out_dir / (".pair-sheet.png.tmp-" + uuid.uuid4().hex)
        try:
            with temporary.open("wb") as stream:
                stream.write(page_bytes)
                stream.flush()
                os.fsync(stream.fileno())
            os.replace(temporary, page_file)
        finally:
            if temporary.exists():
                temporary.unlink(missing_ok=True)
        result = {
            "schema": "quietcampus-pen-cache-r16-pairs/1",
            "meta": display_path(meta_path),
            "metaSha256": sha256_file(meta_path),
            "trajectories": display_path(trajectory_path),
            "trajectoriesSha256": sha256_file(trajectory_path),
            "arraysSha256": (meta.get("trajectories") or {}).get("arraysSha256"),
            "modelLoaded": False,
            "sourceVariants": meta.get("variants"),
            "columns": ["variant 0", "variant 1"],
            "rowLabels": [f"c{index + 1}" for index in range(rows)],
            "selectedChars": selected,
            "page": {
                "file": display_path(page_file),
                "width": PAGE_WIDTH,
                "height": PAGE_HEIGHT,
                "bytes": len(page_bytes),
                "sha256": sha256_bytes(page_bytes),
            },
            "display": {
                "scalePxPerUnit": round(scale, 4),
                "glyphTranslation": "each glyph translated by its own min-x/min-y; source coordinates unchanged",
                "scaleNormalized": False,
                "rotated": False,
                "note": "Display translation is only for side-by-side inspection; geometry differences below are also translation-normalized, and source point/stroke counts differ.",
            },
            "stats": stats_rows,
            "elapsedSeconds": round(time.perf_counter() - started, 4),
        }
        temporary_meta = out_dir / (".pairs-meta.json.tmp-" + uuid.uuid4().hex)
        try:
            temporary_meta.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
            os.replace(temporary_meta, out_dir / "pairs-meta.json")
        finally:
            if temporary_meta.exists():
                temporary_meta.unlink(missing_ok=True)
    except Exception as exc:
        if created:
            shutil.rmtree(out_dir, ignore_errors=True)
        raise PairError("pair sheet write failed: " + type(exc).__name__) from exc
    print(json.dumps({
        "selectedChars": selected,
        "page": len(page_bytes),
        "width": PAGE_WIDTH,
        "height": PAGE_HEIGHT,
        "elapsedSeconds": result["elapsedSeconds"],
    }, ensure_ascii=False))


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="render enlarged variant pairs from a round-16 layout run")
    parser.add_argument("--meta", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--chars", default="", help="up to four Han characters to compare, in order; default finds all with variants 0 and 1")
    args = parser.parse_args(argv)
    try:
        run(args)
        return 0
    except PairError as exc:
        print("render_pairs: " + str(exc), file=sys.stderr)
        return 2
    except Exception as exc:
        print("render_pairs: failed (" + type(exc).__name__ + ")", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
