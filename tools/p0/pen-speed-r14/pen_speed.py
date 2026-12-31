"""D-line PenGPT-Chinese CPU throughput, trajectory cache and page export.

Only synthetic fixture text and the already-retained local checkpoint/glyph data are used.
The script never downloads, trains, uploads or changes the old experiment tree. Warm cache
lookups do not import torch or load model weights; they still rasterise the cached strokes
into a real PNG. Caller layout and Pillow drawing are explicitly not PenGPT-native output.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import os
import subprocess
import sys
import time
import uuid
from pathlib import Path
from zipfile import BadZipFile

import numpy as np
from PIL import Image, ImageDraw

sys.dont_write_bytecode = True

ROOT = Path(__file__).resolve().parents[3]
FIXED_INPUT = Path(__file__).resolve().parent / "inputs/five-lines.txt"
SOURCE_COMMIT = "3301a43bbdb733d6afcf4a3d29294de259289cb7"
SOURCE_DIR = (ROOT / "target-round12/E/runs/run-001/source/extracted-pengpt-chinese-3301a4"
              / ("PenGPT-Chinese-" + SOURCE_COMMIT))
PEN_ROOT = SOURCE_DIR / "pengpt"
CHECKPOINT = ROOT / "target-round12/E/runs/run-001/weights/pengpt-chinese-5.2M.pt"
GLYPHS = ROOT / "target-round12/E/runs/run-001/weights/glyph_kai.hand.parquet"
CACHE_FORMAT = "pencache-r14-v1"
MODEL_NAME = "PenGPT-Chinese"
STYLE = "glyph_kai.hand/text_drop=1.0 shapes-only"
SEED = 0
TEMPERATURE = 0.7
TOP_K = None
MAX_TOKENS = 511
GUIDANCE = 1.0
SOURCE = ""


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest().upper()


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


CHECKPOINT_SHA256 = sha256_file(CHECKPOINT)
GLYPH_SHA256 = sha256_file(GLYPHS)


def is_han(char: str) -> bool:
    return "\u4e00" <= char <= "\u9fff"


def normalized_lines(path: Path) -> list[str]:
    return [line.strip() for line in path.read_text(encoding="utf-8").splitlines() if line.strip()]


def unique_han(text: str) -> list[str]:
    return list(dict.fromkeys(char for char in text if is_han(char)))


def cache_key_hash(char: str, seed: int, variant: int, temperature: float = TEMPERATURE,
                   cache_format: str = CACHE_FORMAT, checkpoint_sha256: str | None = None,
                   glyph_sha256: str | None = None, style: str = STYLE) -> str:
    checkpoint_sha256 = checkpoint_sha256 or CHECKPOINT_SHA256
    glyph_sha256 = glyph_sha256 or GLYPH_SHA256
    key = {
        "cacheFormat": cache_format,
        "model": MODEL_NAME,
        "sourceCommit": SOURCE_COMMIT,
        "checkpointSha256": checkpoint_sha256,
        "glyphSha256": glyph_sha256,
        "style": style,
        "char": char,
        "seed": seed,
        "variant": variant,
        "sampling": {
            "temperature": temperature,
            "topK": TOP_K,
            "doSample": True,
            "maxTokens": MAX_TOKENS,
            "guidance": GUIDANCE,
            "source": SOURCE,
            "nAtATime": 1,
            "burnIn": 0,
        },
    }
    data = json.dumps(key, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")
    return sha256_bytes(data)


def cache_entry_path(cache_dir: Path, key_hash: str) -> Path:
    return cache_dir / "entries" / (key_hash + ".npz")


def cache_stats(cache_dir: Path) -> tuple[int, int]:
    entries = cache_dir / "entries"
    files = list(entries.glob("*.npz")) if entries.is_dir() else []
    return len(files), sum(path.stat().st_size for path in files)


def trajectory_hash(points: np.ndarray, offsets: np.ndarray) -> str:
    data = np.asarray(offsets, dtype="<i4").tobytes() + np.asarray(points, dtype="<f4").tobytes()
    return sha256_bytes(data)


def strokes_from_points(points: np.ndarray) -> list[np.ndarray]:
    points = np.asarray(points, dtype=float).reshape(-1, 3)
    edges = np.diff(np.r_[0, points[:, 2] == 1, 0])
    return [points[a:b, :2].astype(np.float32)
            for a, b in zip(np.flatnonzero(edges == 1), np.flatnonzero(edges == -1)) if b - a >= 2]


def save_glyph(cache_dir: Path, key_hash: str, char: str, seed: int, variant: int,
               glyph: list[np.ndarray]) -> tuple[int, int, str]:
    if not glyph:
        raise ValueError("empty glyph")
    offsets = np.r_[0, np.cumsum([len(stroke) for stroke in glyph])].astype(np.int32)
    points = np.concatenate(glyph, axis=0).astype(np.float32)
    if not np.isfinite(points).all():
        raise ValueError("non-finite glyph")
    meta = {
        "cacheFormat": CACHE_FORMAT,
        "keyHash": key_hash,
        "model": MODEL_NAME,
        "char": char,
        "seed": seed,
        "variant": variant,
        "strokeCount": int(len(glyph)),
        "pointCount": int(len(points)),
        "trajectorySha256": trajectory_hash(points, offsets),
    }
    meta_bytes = json.dumps(meta, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")
    destination = cache_entry_path(cache_dir, key_hash)
    destination.parent.mkdir(parents=True, exist_ok=True)
    temporary = destination.with_name(destination.name + ".tmp-" + uuid.uuid4().hex)
    with temporary.open("wb") as stream:
        np.savez_compressed(stream, points=points, offsets=offsets, meta=np.array(meta_bytes))
        stream.flush()
        os.fsync(stream.fileno())
    os.replace(temporary, destination)
    return len(glyph), len(points), meta["trajectorySha256"]


def load_glyph(cache_dir: Path, key_hash: str, char: str) -> tuple[str, list[np.ndarray] | None, dict | None]:
    path = cache_entry_path(cache_dir, key_hash)
    if not path.is_file():
        return "miss", None, None
    try:
        with np.load(path, allow_pickle=False) as archive:
            points = np.asarray(archive["points"], dtype=np.float32)
            offsets = np.asarray(archive["offsets"], dtype=np.int32)
            raw_meta = bytes(archive["meta"].item())
        meta = json.loads(raw_meta.decode("utf-8"))
        if (meta.get("cacheFormat") != CACHE_FORMAT or meta.get("keyHash") != key_hash
                or meta.get("char") != char or meta.get("strokeCount") != len(offsets) - 1
                or meta.get("pointCount") != len(points) or offsets.ndim != 1
                or offsets[0] != 0 or offsets[-1] != len(points) or np.any(np.diff(offsets) <= 0)
                or points.ndim != 2 or points.shape[1] != 2 or not np.isfinite(points).all()
                or meta.get("trajectorySha256") != trajectory_hash(points, offsets)):
            return "corrupt", None, None
        glyph = [points[offsets[i]:offsets[i + 1]].copy() for i in range(len(offsets) - 1)]
        return "hit", glyph, meta
    except (OSError, ValueError, KeyError, BadZipFile):
        return "corrupt", None, None


def load_model(threads: int):
    """Import torch lazily so the warm path never pays its startup or RSS cost."""
    if not PEN_ROOT.is_dir() or not CHECKPOINT.is_file() or not GLYPHS.is_file():
        raise FileNotFoundError("local retained PenGPT source/weights/glyph files are required")
    sys.dont_write_bytecode = True
    import torch
    torch.set_num_threads(threads)
    try:
        torch.set_num_interop_threads(1)
    except RuntimeError:
        pass
    sys.path.insert(0, str(PEN_ROOT))
    old_cwd = os.getcwd()
    os.chdir(PEN_ROOT)
    try:
        import pengpt as pp
        started = time.perf_counter()
        model, dataset, cfg, _ = pp.load_for_sampling(str(CHECKPOINT), "cpu")
        loaded = time.perf_counter() - started
    finally:
        os.chdir(old_cwd)
    model.eval()
    return pp, model, dataset, cfg, loaded, torch.get_num_threads(), torch.get_num_interop_threads()


def write_paragraph(pp, model, dataset, char: str, seed: int, temperature: float) -> list[np.ndarray]:
    if not is_han(char) or char not in dataset.told.shape_rows:
        raise ValueError("glyph not covered")
    params = pp.SampleParams(temperature=temperature, do_sample=True, max_tokens=MAX_TOKENS, source=SOURCE,
                             n_at_a_time=1, burn_in=0, seed=seed, space_width=0.06, line_width=100.0,
                             line_height=0.34, linewidth=1.6)
    words = pp.write_paragraph(model, dataset, char, params)
    if not words:
        raise ValueError("no word")
    glyph = strokes_from_points(words[0])
    if not glyph:
        raise ValueError("no strokes")
    return glyph


def decode_batch_row(row: list[int], st, decode_word) -> list[np.ndarray] | None:
    """Same token-to-word rules as the upstream write(), for one independent row."""
    new = np.asarray(row[1:], dtype=np.int64)
    end = np.flatnonzero(new == st.END)
    new = new[:end[0]] if end.size else new
    new = new[new != st.PAD]
    chunks = [part[part != st.WORD] for part in np.split(new, np.flatnonzero(new == st.WORD))]
    chunks = [part for part in chunks if len(part)][:None if end.size else -1]
    words = [decode_word(part) for part in chunks]
    words = [word for word in words if len(word)]
    if not words:
        return None
    glyph = strokes_from_points(words[0])
    return glyph or None


def draw_page(blocks: list[list[list[np.ndarray | None]]], out_png: Path) -> dict:
    """Caller layout: centre each line, fixed cell grid, Pillow polyline rasterisation."""
    width = 1600
    margin_x, margin_y = 80, 64
    cell_w, cell_h, row_gap, block_gap = 104, 132, 14, 30
    px_per_unit, supersample, ink_width = 360.0, 2.0, 1.8
    rows = sum(len(block) for block in blocks)
    block_count = max(1, len(blocks))
    height = int(margin_y * 2 + rows * cell_h + max(0, rows - block_count) * row_gap
                 + max(0, block_count - 1) * block_gap)
    canvas = Image.new("RGB", (int(width * supersample), int(height * supersample)), "white")
    draw = ImageDraw.Draw(canvas)
    y0 = margin_y
    for block_index, block in enumerate(blocks):
        for row in block:
            start_x = (width - len(row) * cell_w) / 2
            bottom = y0 + cell_h - 14
            for col, glyph in enumerate(row):
                if glyph is None:
                    continue
                stacked_x = np.concatenate([stroke[:, 0] for stroke in glyph])
                stacked_y = np.concatenate([stroke[:, 1] for stroke in glyph])
                xmin, xmax = float(stacked_x.min()), float(stacked_x.max())
                ymin, ymax = float(stacked_y.min()), float(stacked_y.max())
                gx, gy = max(1e-9, xmax - xmin), max(1e-9, ymax - ymin)
                factor = min(1.0, (cell_w - 8) / (gx * px_per_unit), (cell_h - 24) / (gy * px_per_unit))
                center_x = start_x + col * cell_w + cell_w / 2
                for stroke in glyph:
                    xs = (center_x + (stroke[:, 0] - (xmin + xmax) / 2) * px_per_unit * factor) * supersample
                    # Old matplotlib plots used -y with an upward y-axis; in Pillow
                    # screen coordinates that is the same as retaining +y downwards.
                    ys = (bottom - (ymax - stroke[:, 1]) * px_per_unit * factor) * supersample
                    points = list(zip(xs.tolist(), ys.tolist()))
                    if len(points) >= 2:
                        draw.line(points, fill=(24, 30, 44), width=max(1, round(ink_width * supersample)),
                                  joint="curve")
                        radius = ink_width * supersample / 2
                        for x, y in (points[0], points[-1]):
                            draw.ellipse((x - radius, y - radius, x + radius, y + radius),
                                         fill=(24, 30, 44))
            y0 += cell_h + row_gap
        if block_index < len(blocks) - 1:
            draw.line((margin_x * supersample, (y0 - row_gap / 2) * supersample,
                       (width - margin_x) * supersample, (y0 - row_gap / 2) * supersample),
                      fill=(190, 196, 204), width=max(1, round(supersample)))
            y0 += block_gap - row_gap
    final = canvas.resize((width, height), Image.Resampling.LANCZOS)
    out_png.parent.mkdir(parents=True, exist_ok=True)
    final.save(out_png, format="PNG", optimize=False)
    data = out_png.read_bytes()
    return {"file": str(out_png), "width": final.width, "height": final.height,
            "bytes": len(data), "sha256": sha256_bytes(data)}


def base_metrics(mode: str, lines: list[str], args) -> dict:
    text = "\n".join(lines)
    requested = "".join(unique_han(text))
    return {
        "mode": mode,
        "engine": mode,
        "inputFile": str(args.input.relative_to(ROOT)).replace("\\", "/"),
        "inputSha256": sha256_bytes(text.encode("utf-8")),
        "fixtureSha256": sha256_bytes("\n".join(normalized_lines(FIXED_INPUT)).encode("utf-8")),
        "seed": args.seed,
        "temperature": args.temperature,
        "threads": args.threads,
        "threadsMeaning": "torch intra-op threads; 0 means no torch/model was loaded",
        "model": MODEL_NAME,
        "checkpointSha256": CHECKPOINT_SHA256,
        "glyphSha256": GLYPH_SHA256,
        "cacheFormat": CACHE_FORMAT,
        "style": STYLE,
        "requestedChars": sum(is_han(char) for char in text),
        "uniqueChars": len(requested),
        "failedChars": 0,
        "renderedChars": 0,
        "cacheHits": 0,
        "cacheMisses": 0,
        "generatedGlyphs": 0,
        "layout": "caller-applied fixed grid; PenGPT is a single-glyph model and emits no native page",
        "rasterizer": "Pillow ImageDraw polylines, 2x supersampled, LANCZOS downsample",
        "pxPerUnit": 360.0,
        "inkWidthPx": 1.8,
    }


def run_baseline(args) -> dict:
    lines = normalized_lines(args.input) * args.repeats
    metrics = base_metrics("baseline", lines, args)
    metrics["engine"] = "official-per-line"
    started = time.perf_counter()
    metrics["modelLoaded"] = True
    pp, model, dataset, cfg, loaded, actual_threads, interop = load_model(args.threads)
    metrics["modelLoadSeconds"] = round(loaded, 4)
    metrics["startupToModelLoadSeconds"] = round(time.perf_counter() - START - loaded, 4)
    metrics["threads"] = actual_threads
    metrics["torchInteropThreads"] = interop
    metrics["maxTokens"] = cfg.max_seq_length - 1
    rows_out = []
    generation = 0.0
    first = None
    failures = 0
    for line in lines:
        chars = [char for char in line if is_han(char)]
        if not chars:
            rows_out.append([])
            continue
        t0 = time.perf_counter()
        words = pp.write_paragraph(model, dataset, " ".join(chars),
                                   pp.SampleParams(temperature=args.temperature, do_sample=True,
                                                   max_tokens=cfg.max_seq_length - 1, source=SOURCE,
                                                   n_at_a_time=1, burn_in=0, seed=args.seed,
                                                   space_width=0.06, line_width=100.0, line_height=0.34,
                                                   linewidth=1.6))
        elapsed = time.perf_counter() - t0
        generation += elapsed
        if first is None:
            first = elapsed
        glyphs = []
        for index, char in enumerate(chars):
            points = words[index] if index < len(words) else None
            glyph = strokes_from_points(points) if points is not None else []
            if not glyph:
                failures += 1
                glyphs.append(None)
            else:
                glyphs.append(glyph)
        rows_out.append(glyphs)
    metrics["failedChars"] = failures
    metrics["renderedChars"] = metrics["requestedChars"] - failures
    metrics["generatedGlyphs"] = metrics["requestedChars"] - failures
    metrics["generationSeconds"] = round(generation, 4)
    metrics["firstGenerationSeconds"] = round(first, 4) if first is not None else None
    out_png = args.out / "page.png"
    t0 = time.perf_counter()
    image = draw_page([rows_out], out_png)
    metrics["drawExportSeconds"] = round(time.perf_counter() - t0, 4)
    metrics["cacheLookupSeconds"] = 0.0
    metrics["cacheStoreSeconds"] = 0.0
    metrics["outputBytes"] = image["bytes"]
    metrics["outputFiles"] = [str(out_png.relative_to(args.out)).replace("\\", "/")]
    metrics["pageSha256"] = image["sha256"]
    metrics["imageWidth"] = image["width"]
    metrics["imageHeight"] = image["height"]
    metrics["scriptInternalSeconds"] = round(time.perf_counter() - START, 4)
    return metrics


def process_sequence(sequence: list[str], pp, model, dataset, cache_dir: Path, args,
                     seed: int, variant: int) -> tuple[list[list[np.ndarray | None]], dict]:
    """Process one displayed block and return per-line glyph lists plus local timings/counts."""
    rows = [[char for char in line if is_han(char)] for line in sequence]
    glyph_rows: list[list[np.ndarray | None]] = []
    stats = {"failed": 0, "rendered": 0, "hits": 0, "misses": 0, "generated": 0,
             "corrupt": 0, "missingShape": 0, "generationSeconds": 0.0, "firstGenerationSeconds": None,
             "cacheLookupSeconds": 0.0, "cacheStoreSeconds": 0.0}
    memory: dict[str, list[np.ndarray] | None] = {}
    failed_keys: set[str] = set()
    for row in rows:
        out_row: list[np.ndarray | None] = []
        for char in row:
            if pp is not None and char not in dataset.told.shape_rows:
                stats["failed"] += 1
                stats["missingShape"] += 1
                out_row.append(None)
                continue
            key = cache_key_hash(char, seed, variant, args.temperature)
            if key in memory:
                glyph = memory[key]
                if glyph is None:
                    stats["failed"] += 1
                    out_row.append(None)
                else:
                    stats["hits"] += 1
                    stats["rendered"] += 1
                    out_row.append(glyph)
                continue
            if key in failed_keys:
                stats["failed"] += 1
                out_row.append(None)
                continue
            t0 = time.perf_counter()
            status, glyph, _meta = load_glyph(cache_dir, key, char)
            stats["cacheLookupSeconds"] += time.perf_counter() - t0
            if status == "hit":
                stats["hits"] += 1
                stats["rendered"] += 1
                memory[key] = glyph
                out_row.append(glyph)
                continue
            stats["misses"] += 1
            if status == "corrupt":
                stats["corrupt"] += 1
            if not args.allow_generate:
                failed_keys.add(key)
                stats["failed"] += 1
                out_row.append(None)
                continue
            # Shape coverage is already known when model/dataset were loaded.
            if pp is None or model is None or dataset is None:
                failed_keys.add(key)
                stats["failed"] += 1
                out_row.append(None)
                continue
            made = False
            try:
                t1 = time.perf_counter()
                glyph = write_paragraph(pp, model, dataset, char, seed, args.temperature)
                elapsed = time.perf_counter() - t1
                stats["generationSeconds"] += elapsed
                if stats["firstGenerationSeconds"] is None:
                    stats["firstGenerationSeconds"] = elapsed
                t2 = time.perf_counter()
                save_glyph(cache_dir, key, char, seed, variant, glyph)
                stats["cacheStoreSeconds"] += time.perf_counter() - t2
                made = True
            except (ValueError, RuntimeError, OSError):
                made = False
            if made:
                stats["generated"] += 1
                stats["rendered"] += 1
                memory[key] = glyph
                out_row.append(glyph)
            else:
                failed_keys.add(key)
                stats["failed"] += 1
                out_row.append(None)
        glyph_rows.append(out_row)
    return glyph_rows, stats


def run_cache(args) -> dict:
    lines = normalized_lines(args.input)
    variant_pairs: list[tuple[int, int]] | None = None
    if args.variant_seeds:
        seeds = [int(value.strip()) for value in args.variant_seeds.split(",") if value.strip()]
        variant_pairs = [(seed, index) for index, seed in enumerate(seeds)]
    if variant_pairs:
        blocks_lines = [lines for _ in variant_pairs]
        all_lines = [line for block in blocks_lines for line in block]
    else:
        all_lines = lines * args.repeats
        blocks_lines = [all_lines]
        variant_pairs = [(args.seed, args.variant)]
    metrics = base_metrics(args.label or "cache", all_lines, args)
    metrics["engine"] = "cache-or-variants"
    metrics["requestedChars"] = sum(is_han(char) for char in "\n".join(all_lines))
    metrics["uniqueChars"] = len(unique_han("\n".join(all_lines)))
    metrics["cacheStartedEmpty"] = cache_stats(args.cache_dir)[0] == 0
    before_entries, before_bytes = cache_stats(args.cache_dir)
    metrics["cacheEntriesBefore"] = before_entries
    metrics["cacheBytesBefore"] = before_bytes
    metrics["cacheDir"] = str(args.cache_dir.relative_to(ROOT)).replace("\\", "/")
    metrics["modelLoaded"] = False
    metrics["modelLoadSeconds"] = None
    metrics["firstGenerationSeconds"] = None
    metrics["generationSeconds"] = 0.0
    metrics["cacheLookupSeconds"] = 0.0
    metrics["cacheStoreSeconds"] = 0.0
    pp = model = dataset = None
    if args.allow_generate:
        metrics["modelLoaded"] = True
        pp, model, dataset, cfg, loaded, actual_threads, interop = load_model(args.threads)
        metrics["modelLoadSeconds"] = round(loaded, 4)
        metrics["startupToModelLoadSeconds"] = round(time.perf_counter() - START - loaded, 4)
        metrics["threads"] = actual_threads
        metrics["torchInteropThreads"] = interop
        metrics["maxTokens"] = cfg.max_seq_length - 1
    else:
        metrics["threads"] = 0
        metrics["threadsRequested"] = args.threads
    blocks = []
    aggregate = {"failed": 0, "rendered": 0, "hits": 0, "misses": 0, "generated": 0,
                 "corrupt": 0, "missingShape": 0, "generationSeconds": 0.0,
                 "firstGenerationSeconds": None, "cacheLookupSeconds": 0.0, "cacheStoreSeconds": 0.0}
    for block_lines, (seed, variant) in zip(blocks_lines, variant_pairs):
        rows, stats = process_sequence(block_lines, pp, model, dataset, args.cache_dir, args, seed, variant)
        blocks.append(rows)
        for key in ("failed", "rendered", "hits", "misses", "generated", "corrupt", "missingShape",
                    "generationSeconds", "cacheLookupSeconds", "cacheStoreSeconds"):
            aggregate[key] += stats[key]
        if stats["firstGenerationSeconds"] is not None and aggregate["firstGenerationSeconds"] is None:
            aggregate["firstGenerationSeconds"] = stats["firstGenerationSeconds"]
    out_png = args.out / "page.png"
    t0 = time.perf_counter()
    image = draw_page(blocks, out_png)
    metrics["failedChars"] = aggregate["failed"]
    metrics["renderedChars"] = aggregate["rendered"]
    metrics["cacheHits"] = aggregate["hits"]
    metrics["cacheMisses"] = aggregate["misses"]
    metrics["generatedGlyphs"] = aggregate["generated"]
    metrics["corruptEntries"] = aggregate["corrupt"]
    metrics["missingShapeChars"] = aggregate["missingShape"]
    metrics["generationSeconds"] = round(aggregate["generationSeconds"], 4)
    metrics["firstGenerationSeconds"] = (round(aggregate["firstGenerationSeconds"], 4)
                                         if aggregate["firstGenerationSeconds"] is not None else None)
    metrics["cacheLookupSeconds"] = round(aggregate["cacheLookupSeconds"], 4)
    metrics["cacheStoreSeconds"] = round(aggregate["cacheStoreSeconds"], 4)
    metrics["drawExportSeconds"] = round(time.perf_counter() - t0, 4)
    metrics["outputBytes"] = image["bytes"]
    metrics["outputFiles"] = [str(out_png.relative_to(args.out)).replace("\\", "/")]
    metrics["pageSha256"] = image["sha256"]
    metrics["imageWidth"] = image["width"]
    metrics["imageHeight"] = image["height"]
    after_entries, after_bytes = cache_stats(args.cache_dir)
    metrics["cacheEntriesAfter"] = after_entries
    metrics["cacheBytesAfter"] = after_bytes
    metrics["scriptInternalSeconds"] = round(time.perf_counter() - START, 4)
    if variant_pairs and len(variant_pairs) > 1:
        metrics["variantOrder"] = [{"seed": seed, "variant": variant} for seed, variant in variant_pairs]
    if args.allow_generate:
        metrics["runtime"] = {
            "modelLoadSeconds": metrics["modelLoadSeconds"],
            "firstGenerationSeconds": metrics["firstGenerationSeconds"],
            "generationSeconds": metrics["generationSeconds"],
            "cacheLookupSeconds": metrics["cacheLookupSeconds"],
            "cacheStoreSeconds": metrics["cacheStoreSeconds"],
            "drawExportSeconds": metrics["drawExportSeconds"],
        }
    else:
        metrics["runtime"] = {
            "modelLoadSeconds": None,
            "firstGenerationSeconds": None,
            "generationSeconds": 0.0,
            "cacheLookupSeconds": metrics["cacheLookupSeconds"],
            "cacheStoreSeconds": 0.0,
            "drawExportSeconds": metrics["drawExportSeconds"],
        }
    return metrics


def batch_generate(pp, model, dataset, chars: list[str], args) -> tuple[list[list[np.ndarray] | None], list[dict]]:
    import torch
    from pengpt import rotary_tables
    st = dataset.stroke_tok
    device = next(model.parameters()).device
    glyphs: list[list[np.ndarray] | None] = []
    timings = []
    generator = torch.Generator().manual_seed(args.seed)
    for start in range(0, len(chars), args.batch_size):
        chunk = chars[start:start + args.batch_size]
        context = torch.from_numpy(np.stack([dataset.encode_text(char) for char in chunk])).to(device)
        t0 = time.perf_counter()
        output = model.generate(
            torch.full((len(chunk), 1), st.BOS, dtype=torch.long, device=device),
            context, max_new_tokens=MAX_TOKENS, temperature=args.temperature, top_k=TOP_K,
            do_sample=True, end_token=st.END, pad_token=st.PAD,
            source=torch.zeros(len(chunk), dtype=torch.long, device=device),
            guidance=GUIDANCE, generator=generator)
        elapsed = time.perf_counter() - t0
        timings.append({"batchStart": start, "batchSize": len(chunk), "seconds": elapsed,
                        "tokens": int(output.shape[1])})
        for row in output.tolist():
            glyphs.append(decode_batch_row(row, st, st.decode_word))
    return glyphs, timings


def run_batch(args) -> dict:
    all_lines = normalized_lines(args.input)
    chars = unique_han("\n".join(all_lines))
    limit = args.limit or len(chars)
    selected = chars[args.char_start:args.char_start + limit]
    if not selected:
        raise ValueError("empty batch selection")
    rows = [selected[i:i + 8] for i in range(0, len(selected), 8)]
    page_lines = ["".join(row) for row in rows]
    metrics = base_metrics(args.label or "batch", page_lines, args)
    metrics["engine"] = "batch-shared-generator"
    metrics["rngScope"] = "one torch.Generator seeded once and shared across all chunks; not used to fill the per-key cache"
    metrics["requestedChars"] = len(selected)
    metrics["uniqueChars"] = len(set(selected))
    metrics["batchSize"] = args.batch_size
    metrics["charStart"] = args.char_start
    metrics["modelLoaded"] = True
    pp, model, dataset, cfg, loaded, actual_threads, interop = load_model(args.threads)
    metrics["modelLoadSeconds"] = round(loaded, 4)
    metrics["startupToModelLoadSeconds"] = round(time.perf_counter() - START - loaded, 4)
    metrics["threads"] = actual_threads
    metrics["torchInteropThreads"] = interop
    metrics["maxTokens"] = cfg.max_seq_length - 1
    glyphs, timings = batch_generate(pp, model, dataset, selected, args)
    metrics["batchTimings"] = timings
    metrics["generationSeconds"] = round(sum(item["seconds"] for item in timings), 4)
    metrics["firstGenerationSeconds"] = round(timings[0]["seconds"], 4) if timings else None
    failures = sum(1 for glyph in glyphs if glyph is None)
    metrics["failedChars"] = failures
    metrics["renderedChars"] = len(glyphs) - failures
    metrics["generatedGlyphs"] = len(glyphs) - failures
    blocks = [[[glyph for glyph in glyphs[start:start + len(row)]] for start, row in
               zip([sum(len(r) for r in rows[:i]) for i in range(len(rows))], rows)]]
    t0 = time.perf_counter()
    image = draw_page(blocks, args.out / "page.png")
    metrics["drawExportSeconds"] = round(time.perf_counter() - t0, 4)
    metrics["cacheLookupSeconds"] = 0.0
    metrics["cacheStoreSeconds"] = 0.0
    metrics["cacheHits"] = 0
    metrics["cacheMisses"] = 0
    metrics["outputBytes"] = image["bytes"]
    metrics["outputFiles"] = ["page.png"]
    metrics["pageSha256"] = image["sha256"]
    metrics["imageWidth"] = image["width"]
    metrics["imageHeight"] = image["height"]
    metrics["scriptInternalSeconds"] = round(time.perf_counter() - START, 4)
    return metrics


def run_concurrency(args) -> dict:
    all_lines = normalized_lines(args.input)
    chars = unique_han("\n".join(all_lines))
    limit = args.limit or 16
    selected = chars[:limit]
    size = math.ceil(len(selected) / args.processes)
    groups = [(i * size, selected[i * size:(i + 1) * size])
              for i in range(args.processes) if selected[i * size:(i + 1) * size]]
    metrics = {
        "mode": args.label or "concurrency",
        "engine": "two-independent-python-processes",
        "inputSha256": sha256_bytes("\n".join(selected).encode("utf-8")),
        "fixtureSha256": sha256_bytes("\n".join(normalized_lines(FIXED_INPUT)).encode("utf-8")),
        "seed": args.seed,
        "temperature": args.temperature,
        "threads": args.threads_per_child,
        "threadsMeaning": "torch intra-op threads per child; total compute-thread budget is processes * threads",
        "processes": args.processes,
        "totalComputeThreads": args.processes * args.threads_per_child,
        "batchSize": args.batch_size,
        "model": MODEL_NAME,
        "checkpointSha256": CHECKPOINT_SHA256,
        "glyphSha256": GLYPH_SHA256,
        "cacheFormat": CACHE_FORMAT,
        "requestedChars": len(selected),
        "uniqueChars": len(selected),
        "failedChars": 0,
        "renderedChars": 0,
        "cacheHits": 0,
        "cacheMisses": 0,
        "generatedGlyphs": 0,
        "outputBytes": 0,
        "children": [],
        "layout": "each child renders its own unique-character grid page; parent joins measurements",
    }
    children = []
    for index, (start, group) in enumerate(groups):
        child_out = args.out / ("child-" + str(index))
        child_phase = child_out / "phase.json"
        child_stdout = child_out / "stdout.log"
        child_stderr = child_out / "stderr.log"
        child_out.mkdir(parents=True, exist_ok=True)
        command = [sys.executable, str(Path(__file__).resolve()), "--mode", "batch",
                   "--label", (args.label or "concurrency") + "-child-" + str(index),
                   "--input", str(args.input), "--out", str(child_out), "--phase", str(child_phase),
                   "--threads", str(args.threads_per_child), "--batch-size", str(args.batch_size),
                   "--char-start", str(start), "--limit", str(len(group)), "--seed", str(args.seed),
                   "--temperature", str(args.temperature)]
        environment = dict(os.environ)
        environment["OMP_NUM_THREADS"] = str(args.threads_per_child)
        environment["MKL_NUM_THREADS"] = str(args.threads_per_child)
        environment["PYTHONDONTWRITEBYTECODE"] = "1"
        with child_stdout.open("wb") as stdout, child_stderr.open("wb") as stderr:
            process = subprocess.Popen(command, stdout=stdout, stderr=stderr, env=environment)
        children.append((process, child_phase, index, group))
    for process, child_phase, index, group in children:
        returncode = process.wait()
        phase = json.loads(child_phase.read_text(encoding="utf-8")) if child_phase.exists() else {}
        entry = {"child": index, "exitCode": returncode, "chars": "".join(group),
                 "metricsFile": str(child_phase.relative_to(args.out)).replace("\\", "/"),
                 "requestedChars": phase.get("requestedChars", 0),
                 "renderedChars": phase.get("renderedChars", 0),
                 "failedChars": phase.get("failedChars", 0),
                 "generatedGlyphs": phase.get("generatedGlyphs", 0),
                 "modelLoadSeconds": phase.get("modelLoadSeconds"),
                 "firstGenerationSeconds": phase.get("firstGenerationSeconds"),
                 "generationSeconds": phase.get("generationSeconds"),
                 "drawExportSeconds": phase.get("drawExportSeconds"),
                 "outputBytes": phase.get("outputBytes", 0),
                 "pageSha256": phase.get("pageSha256"),
                 "threads": phase.get("threads")}
        metrics["children"].append(entry)
        if returncode != 0:
            raise RuntimeError("concurrency child failed: " + str(index))
    metrics["failedChars"] = sum(item["failedChars"] for item in metrics["children"])
    metrics["renderedChars"] = sum(item["renderedChars"] for item in metrics["children"])
    metrics["generatedGlyphs"] = sum(item["generatedGlyphs"] for item in metrics["children"])
    metrics["outputBytes"] = sum(item["outputBytes"] for item in metrics["children"])
    metrics["modelLoaded"] = True
    metrics["modelLoadSeconds"] = round(max((item["modelLoadSeconds"] or 0.0)
                                            for item in metrics["children"]), 4)
    metrics["firstGenerationSeconds"] = round(max((item["firstGenerationSeconds"] or 0.0)
                                                  for item in metrics["children"]), 4)
    # Child generation phases overlap; the maximum is the closer wall-clock component.
    metrics["generationSeconds"] = round(max((item["generationSeconds"] or 0.0)
                                             for item in metrics["children"]), 4)
    metrics["drawExportSeconds"] = round(max((item["drawExportSeconds"] or 0.0)
                                             for item in metrics["children"]), 4)
    metrics["cacheLookupSeconds"] = 0.0
    metrics["cacheStoreSeconds"] = 0.0
    metrics["timingsMeaning"] = "modelLoad/generation/draw are maxima across concurrently running children, not sums"
    metrics["scriptInternalSeconds"] = round(time.perf_counter() - START, 4)
    return metrics


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--mode", choices=["baseline", "cache", "batch", "concurrency"], required=True)
    parser.add_argument("--label")
    parser.add_argument("--input", type=Path, default=FIXED_INPUT)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--phase", type=Path, required=True)
    parser.add_argument("--cache-dir", type=Path)
    parser.add_argument("--threads", type=int, default=4)
    parser.add_argument("--seed", type=int, default=SEED)
    parser.add_argument("--variant", type=int, default=0)
    parser.add_argument("--temperature", type=float, default=TEMPERATURE)
    parser.add_argument("--repeats", type=int, default=1)
    parser.add_argument("--allow-generate", action="store_true")
    parser.add_argument("--variant-seeds")
    parser.add_argument("--batch-size", type=int, default=8)
    parser.add_argument("--limit", type=int, default=0)
    parser.add_argument("--char-start", type=int, default=0)
    parser.add_argument("--processes", type=int, default=2)
    parser.add_argument("--threads-per-child", type=int, default=2)
    args = parser.parse_args()
    for field in ("out", "phase", "cache_dir", "input"):
        value = getattr(args, field)
        if value is not None:
            setattr(args, field, value.resolve())
    args.out.mkdir(parents=True, exist_ok=True)
    args.phase.parent.mkdir(parents=True, exist_ok=True)
    if args.mode == "cache" and args.cache_dir is None:
        parser.error("cache mode requires --cache-dir")
    if args.mode == "baseline":
        result = run_baseline(args)
    elif args.mode == "cache":
        result = run_cache(args)
    elif args.mode == "batch":
        result = run_batch(args)
    else:
        result = run_concurrency(args)
    args.phase.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({key: result.get(key) for key in ("mode", "requestedChars", "uniqueChars",
                                                       "renderedChars", "failedChars", "cacheHits",
                                                       "generatedGlyphs", "outputBytes")}, ensure_ascii=False))


START = time.perf_counter()


if __name__ == "__main__":
    main()
