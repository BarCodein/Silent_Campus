#!/usr/bin/env python3
"""Render round-16 D-line pure-Han evidence pages from glyphs.py placed trajectories.

This helper only reads the caller's meta.json/trajectories.npz and draws real PNG
pages. It never imports torch or a model. Pages are fixed 1536x2048 portrait; groups
of five input lines become successive pages, matching the fixture's section break
after line five. Coordinates use the R14 direction (raw y increases downward on the
page). Consecutive identical points are the explicit pen-up markers and are not
connected across strokes.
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
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[3]
PAGE_WIDTH = 1536
PAGE_HEIGHT = 2048
LINES_PER_PAGE = 5
PX_PER_UNIT = 360.0
MARGIN_X = 80.0
MARGIN_TOP = 190.0
MARGIN_BOTTOM = 220.0
SUPERSAMPLE = 2
STROKE_WIDTH = 4.0
PAPER = (250, 249, 243)
INK = (24, 30, 44)


class RenderError(Exception):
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


def split_strokes(x: np.ndarray, y: np.ndarray) -> list[np.ndarray]:
    """Drop explicit pen-up duplicates and split, without joining strokes."""
    points = np.column_stack((x, y))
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


def load_rows(meta: dict, archive, page_count: int) -> tuple[list[dict], dict]:
    items = meta.get("items")
    if not isinstance(items, list) or not items:
        raise RenderError("meta.json has no items")
    if len(items) > page_count * LINES_PER_PAGE:
        raise RenderError("input has more lines than this fixed renderer supports")
    rows = []
    rendered_chars = 0
    for item in items:
        chars = item.get("chars")
        if not isinstance(chars, list) or len(chars) != item.get("placedArrays"):
            raise RenderError("item character count does not match placed arrays")
        line_number = int(item["line"])
        row = {"line": line_number, "text": item.get("text", ""), "strokes": 0, "chars": len(chars)}
        for index, char in enumerate(chars):
            x_key = f"L{line_number:02d}_{index:02d}_x"
            y_key = f"L{line_number:02d}_{index:02d}_y"
            if x_key not in archive.files or y_key not in archive.files:
                raise RenderError("placed array key is missing")
            x = np.asarray(archive[x_key], dtype=np.float32)
            y = np.asarray(archive[y_key], dtype=np.float32)
            if x.dtype != np.float32 or y.dtype != np.float32 or x.ndim != 1 or x.shape != y.shape:
                raise RenderError("placed arrays are not equal-length float32")
            if not np.isfinite(x).all() or not np.isfinite(y).all():
                raise RenderError("placed arrays contain non-finite values")
            strokes = split_strokes(x, y)
            row["strokes"] += len(strokes)
            for range_key, values in (("minX", x.min()), ("maxX", x.max()),
                                      ("minY", y.min()), ("maxY", y.max())):
                value = float(values)
                row[range_key] = min(row.get(range_key, value), value) if range_key.startswith("min") else max(row.get(range_key, value), value)
            for key, value in ((x_key, x), (y_key, y)):
                row.setdefault("points", []).append((key, value))
            rendered_chars += 1
        rows.append(row)
    return rows, {"renderedChars": rendered_chars}


def draw_page(rows: list[dict], page_index: int) -> Image.Image:
    scale = PX_PER_UNIT * SUPERSAMPLE
    width = PAGE_WIDTH * SUPERSAMPLE
    height = PAGE_HEIGHT * SUPERSAMPLE
    image = Image.new("RGB", (width, height), PAPER)
    draw = ImageDraw.Draw(image)
    row_height = (PAGE_HEIGHT - MARGIN_TOP - MARGIN_BOTTOM) / LINES_PER_PAGE
    ink_width = max(1, round(STROKE_WIDTH * SUPERSAMPLE))
    radius = ink_width / 2.0
    for row in rows:
        row_index = row["line"] - 1 - page_index * LINES_PER_PAGE
        row_center = MARGIN_TOP + row_height * (row_index + 0.5)
        raw_y_center = (row["minY"] + row["maxY"]) / 2.0
        # Gather the stroke arrays again by key, in the same character order.
        arrays = dict(row["points"])
        char_count = row["chars"]
        for index in range(char_count):
            x_key = f"L{row['line']:02d}_{index:02d}_x"
            y_key = f"L{row['line']:02d}_{index:02d}_y"
            for stroke in split_strokes(arrays[x_key], arrays[y_key]):
                xs = (MARGIN_X + (stroke[:, 0] - row.get("baseX", 0.0)) * PX_PER_UNIT) * SUPERSAMPLE
                ys = (row_center + (stroke[:, 1] - raw_y_center) * PX_PER_UNIT) * SUPERSAMPLE
                points = list(zip(xs.tolist(), ys.tolist()))
                if len(points) >= 2:
                    draw.line(points, fill=INK, width=ink_width, joint="curve")
                    for px, py in (points[0], points[-1]):
                        draw.ellipse((px - radius, py - radius, px + radius, py + radius), fill=INK)
    return image.resize((PAGE_WIDTH, PAGE_HEIGHT), Image.Resampling.LANCZOS)


def run(args) -> None:
    started = time.perf_counter()
    meta_path = args.meta.resolve()
    out_dir = args.out.resolve()
    if not meta_path.is_file():
        raise RenderError("meta.json is missing")
    if out_dir.exists():
        raise RenderError("output directory already exists; use a new path")
    meta = json.loads(meta_path.read_text(encoding="utf-8"))
    trajectory_path = meta_path.parent / "trajectories.npz"
    if not trajectory_path.is_file():
        raise RenderError("trajectories.npz is missing beside meta.json")
    meta_traj = (meta.get("trajectories") or {}).get("file")
    if meta_traj and (ROOT / meta_traj).resolve() != trajectory_path:
        raise RenderError("meta trajectory path does not match its output directory")
    page_count = (len(meta.get("items", [])) + LINES_PER_PAGE - 1) // LINES_PER_PAGE
    if page_count < 1:
        raise RenderError("no lines to render")
    with np.load(trajectory_path, allow_pickle=False) as archive:
        rows, counts = load_rows(meta, archive, page_count)
    load_seconds = time.perf_counter() - started
    render_started = time.perf_counter()
    pages = []
    page_buffers = []
    for page_index in range(page_count):
        page_rows = [row for row in rows
                     if (page_index * LINES_PER_PAGE + 1) <= row["line"] <= (page_index + 1) * LINES_PER_PAGE]
        if page_rows:
            # A fixed origin preserves scale and left alignment across cold, warm and edited runs.
            for row in page_rows:
                row["baseX"] = min(float(row["minX"]), 0.0)
            image = draw_page(page_rows, page_index)
            buffer = io.BytesIO()
            image.save(buffer, format="PNG", optimize=True)
            page_buffers.append((f"page-{page_index + 1:02d}.png", buffer.getvalue(), page_rows))
    render_seconds = time.perf_counter() - render_started

    created = False
    try:
        out_dir.mkdir(parents=True, exist_ok=False)
        created = True
        for name, data, page_rows in page_buffers:
            temporary = out_dir / ("." + name + ".tmp-" + uuid.uuid4().hex)
            try:
                with temporary.open("wb") as stream:
                    stream.write(data)
                    stream.flush()
                    os.fsync(stream.fileno())
                os.replace(temporary, out_dir / name)
            finally:
                if temporary.exists():
                    temporary.unlink(missing_ok=True)
            first = min(row["line"] for row in page_rows)
            last = max(row["line"] for row in page_rows)
            pages.append({
                "file": display_path(out_dir / name),
                "width": PAGE_WIDTH,
                "height": PAGE_HEIGHT,
                "bytes": len(data),
                "sha256": sha256_bytes(data),
                "firstLine": first,
                "lastLine": last,
                "chars": sum(row["chars"] for row in page_rows),
            })
        result = {
            "schema": "quietcampus-pen-cache-r16-render/1",
            "meta": display_path(meta_path),
            "metaSha256": sha256_file(meta_path),
            "trajectories": display_path(trajectory_path),
            "trajectoriesSha256": sha256_file(trajectory_path),
            "arraysSha256": (meta.get("trajectories") or {}).get("arraysSha256"),
            "variants": meta.get("variants"),
            "modelLoaded": False,
            "renderedChars": counts["renderedChars"],
            "pageWidth": PAGE_WIDTH,
            "pageHeight": PAGE_HEIGHT,
            "pxPerUnit": PX_PER_UNIT,
            "strokeWidth": STROKE_WIDTH,
            "supersample": SUPERSAMPLE,
            "linesPerPage": LINES_PER_PAGE,
            "coordinateMapping": "raw y increases downward; page y = row center + (raw y - row bbox center) * pxPerUnit; x left-aligned at margin",
            "strokeSplitting": "consecutive identical points are pen-up markers; split strokes without joining pen-up gaps",
            "pages": pages,
            "loadSeconds": round(load_seconds, 4),
            "renderSeconds": round(render_seconds, 4),
            "totalWallSeconds": round(time.perf_counter() - started, 4),
        }
        temporary = out_dir / (".render-meta.json.tmp-" + uuid.uuid4().hex)
        try:
            temporary.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
            os.replace(temporary, out_dir / "render-meta.json")
        finally:
            if temporary.exists():
                temporary.unlink(missing_ok=True)
    except Exception as exc:
        if created:
            shutil.rmtree(out_dir, ignore_errors=True)
        raise RenderError("page write failed: " + type(exc).__name__) from exc
    print(json.dumps({
        "modelLoaded": False,
        "renderedChars": counts["renderedChars"],
        "pages": len(pages),
        "renderSeconds": result["renderSeconds"],
        "totalWallSeconds": result["totalWallSeconds"],
    }, ensure_ascii=False))


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="render pure-Han evidence pages from glyphs.py output")
    parser.add_argument("--meta", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args(argv)
    try:
        run(args)
        return 0
    except RenderError as exc:
        print("render_pages: " + str(exc), file=sys.stderr)
        return 2
    except Exception as exc:
        print("render_pages: failed (" + type(exc).__name__ + ")", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
