#!/usr/bin/env python3
"""Round-16 D-line lazy PenGPT-Chinese glyph cache and trajectory exporter.

Backward-compatible default for C:
    python glyphs.py --input INPUT.txt --cache CACHE_DIR --out NEW_OUT_DIR --seed 0

Optional extensions:
    --variants N   sample real variants 0..N-1; variant v uses sampling seed = seed + v.
                   Each occurrence selects variant = zero-based occurrence ordinal of
                   that character in the laid-out input, modulo N (stable by position).
    --prewarm      fill only cache entries for characters occurring at least twice;
                   write a metrics-only meta.json, with no layout or trajectories.

The cache uses the retained R14 on-disk format (pencache-r14-v1), keyed by model,
source commit, checkpoint SHA-256, standard-stroke SHA-256, style, character, sampling
parameters, seed and variant. R16's default variant 0 is byte-compatible with R15's
cache keys. A fully cached run never imports torch or loads model weights. Output
`trajectories.npz` follows the R14/R15 placed-line array format: one x/y pair per
placed Han character, keys L01_00_x / L01_00_y onward. Each stroke's last point is
duplicated as a pen-up endpoint.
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
from collections import Counter
from pathlib import Path
from zipfile import BadZipFile

sys.dont_write_bytecode = True

import numpy as np

ROOT = Path(__file__).resolve().parents[3]
SOURCE_COMMIT = "3301a43bbdb733d6afcf4a3d29294de259289cb7"
SOURCE_DIR = (ROOT / "target-round12/E/runs/run-001/source/extracted-pengpt-chinese-3301a4"
              / ("PenGPT-Chinese-" + SOURCE_COMMIT))
PEN_ROOT = SOURCE_DIR / "pengpt"
CHECKPOINT = ROOT / "target-round12/E/runs/run-001/weights/pengpt-chinese-5.2M.pt"
GLYPHS = ROOT / "target-round12/E/runs/run-001/weights/glyph_kai.hand.parquet"
CACHE_FORMAT = "pencache-r14-v1"
API_VERSION = "round16-glyphs-v1"
MODEL_NAME = "PenGPT-Chinese"
STYLE = "glyph_kai.hand/text_drop=1.0 shapes-only"
TEMPERATURE = 0.7
TOP_K = None
MAX_TOKENS = 511
GUIDANCE = 1.0
SOURCE = ""
THREADS = 4
SPACE_WIDTH = 0.06
LINE_WIDTH = 100.0
LINE_HEIGHT = 0.34
API_HELP = "lazy per-glyph cache with optional real variants and repeated-character prewarm"
VARIANT_SELECTION = "for each character independently, zero-based occurrence ordinal across placed text modulo variants"
SAMPLING_SEED_RULE = "effective sampling seed = base seed + variant"

START = time.perf_counter()


class GlyphsError(Exception):
    """Fixed, content-free failure category for the command line."""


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


def display_path(path: Path) -> str:
    path = path.resolve()
    return str(path.relative_to(ROOT)).replace("\\", "/") if path.is_relative_to(ROOT) else str(path)


def is_han(char: str) -> bool:
    return "\u4e00" <= char <= "\u9fff"


def cache_key_hash(char: str, seed: int, variant: int) -> str:
    """R14/R15 key formula, generalized to the requested variant number."""
    key = {
        "cacheFormat": CACHE_FORMAT,
        "model": MODEL_NAME,
        "sourceCommit": SOURCE_COMMIT,
        "checkpointSha256": CHECKPOINT_SHA256,
        "glyphSha256": GLYPH_SHA256,
        "style": STYLE,
        "char": char,
        "seed": seed,
        "variant": variant,
        "sampling": {
            "temperature": TEMPERATURE,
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


def trajectory_digest(points: np.ndarray, offsets: np.ndarray) -> str:
    data = np.asarray(offsets, dtype="<i4").tobytes() + np.asarray(points, dtype="<f4").tobytes()
    return sha256_bytes(data)


def strokes_from_points(points: np.ndarray) -> list[np.ndarray]:
    points = np.asarray(points, dtype=float).reshape(-1, 3)
    edges = np.diff(np.r_[0, points[:, 2] == 1, 0])
    return [points[a:b, :2].astype(np.float32)
            for a, b in zip(np.flatnonzero(edges == 1), np.flatnonzero(edges == -1)) if b - a >= 2]


def save_cached_glyph(cache_dir: Path, key_hash: str, char: str, seed: int, variant: int,
                      glyph: list[np.ndarray]) -> str:
    if not glyph:
        raise GlyphsError("empty glyph")
    offsets = np.r_[0, np.cumsum([len(stroke) for stroke in glyph])].astype(np.int32)
    points = np.concatenate(glyph, axis=0).astype(np.float32)
    if not np.isfinite(points).all():
        raise GlyphsError("non-finite glyph")
    meta = {
        "cacheFormat": CACHE_FORMAT,
        "keyHash": key_hash,
        "model": MODEL_NAME,
        "char": char,
        "seed": seed,
        "variant": variant,
        "strokeCount": int(len(glyph)),
        "pointCount": int(len(points)),
        "trajectorySha256": trajectory_digest(points, offsets),
    }
    meta_bytes = json.dumps(meta, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")
    destination = cache_entry_path(cache_dir, key_hash)
    destination.parent.mkdir(parents=True, exist_ok=True)
    temporary = destination.with_name(destination.name + ".tmp-" + uuid.uuid4().hex)
    try:
        with temporary.open("wb") as stream:
            np.savez_compressed(stream, points=points, offsets=offsets, meta=np.array(meta_bytes))
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temporary, destination)
    finally:
        if temporary.exists():
            temporary.unlink(missing_ok=True)
    return meta["trajectorySha256"]


def load_cached_glyph(cache_dir: Path, key_hash: str, char: str, seed: int,
                      variant: int) -> tuple[str, list[np.ndarray] | None]:
    path = cache_entry_path(cache_dir, key_hash)
    if not path.is_file():
        return "miss", None
    try:
        with np.load(path, allow_pickle=False) as archive:
            points = np.asarray(archive["points"], dtype=np.float32)
            offsets = np.asarray(archive["offsets"], dtype=np.int32)
            raw_meta = bytes(archive["meta"].item())
        meta = json.loads(raw_meta.decode("utf-8"))
        if (meta.get("cacheFormat") != CACHE_FORMAT or meta.get("keyHash") != key_hash
                or meta.get("model") != MODEL_NAME or meta.get("char") != char
                or meta.get("seed") != seed or meta.get("variant") != variant
                or meta.get("strokeCount") != len(offsets) - 1
                or meta.get("pointCount") != len(points) or offsets.ndim != 1
                or offsets[0] != 0 or offsets[-1] != len(points) or np.any(np.diff(offsets) <= 0)
                or points.ndim != 2 or points.shape[1] != 2 or not np.isfinite(points).all()
                or meta.get("trajectorySha256") != trajectory_digest(points, offsets)):
            return "corrupt", None
        glyph = [points[offsets[i]:offsets[i + 1]].copy() for i in range(len(offsets) - 1)]
        return "hit", glyph
    except (OSError, ValueError, KeyError, BadZipFile, EOFError):
        return "corrupt", None


def load_model() -> tuple[object, object, object, float, str]:
    """Load the retained model only when at least one glyph must be generated."""
    if not PEN_ROOT.is_dir() or not CHECKPOINT.is_file() or not GLYPHS.is_file():
        raise GlyphsError("retained PenGPT model assets are unavailable")
    try:
        import torch
        torch.set_num_threads(THREADS)
        try:
            torch.set_num_interop_threads(1)
        except RuntimeError:
            pass
        sys.path.insert(0, str(PEN_ROOT))
        started = time.perf_counter()
        old_cwd = os.getcwd()
        os.chdir(PEN_ROOT)
        try:
            import pengpt as pp
            model, dataset, _cfg, _checkpoint = pp.load_for_sampling(str(CHECKPOINT), "cpu")
            loaded = time.perf_counter() - started
        finally:
            os.chdir(old_cwd)
        model.eval()
        return pp, model, dataset, loaded, str(torch.__version__)
    except GlyphsError:
        raise
    except Exception as exc:
        raise GlyphsError("model load failed: " + type(exc).__name__) from None


def generate_glyph(pp, model, dataset, char: str, seed: int, variant: int) -> list[np.ndarray]:
    """Draw one real sample; variant v uses effective sampling seed seed + v."""
    try:
        params = pp.SampleParams(temperature=TEMPERATURE, do_sample=True, max_tokens=MAX_TOKENS,
                                 source=SOURCE, n_at_a_time=1, burn_in=0, seed=seed + variant,
                                 space_width=SPACE_WIDTH, line_width=LINE_WIDTH,
                                 line_height=LINE_HEIGHT, linewidth=1.6)
        words = pp.write_paragraph(model, dataset, char, params)
        if not words:
            raise ValueError("no word")
        glyph = strokes_from_points(words[0])
        if not glyph:
            raise ValueError("no strokes")
        return glyph
    except Exception as exc:
        raise GlyphsError("generation failed: " + type(exc).__name__) from None


def points_with_pen_up_endpoints(glyph: list[np.ndarray]) -> np.ndarray:
    """Reconstruct the R14/R15 raw per-word array (one duplicate endpoint after each stroke)."""
    chunks = []
    for stroke in glyph:
        stroke = np.asarray(stroke, dtype=np.float64)
        chunks.append(stroke)
        chunks.append(stroke[-1:])
    return np.concatenate(chunks, axis=0)


def line_array_digest(arrays: dict[str, np.ndarray]) -> str:
    digest = hashlib.sha256()
    for key in sorted(arrays):
        value = np.asarray(arrays[key], dtype="<f4")
        digest.update(key.encode("utf-8"))
        digest.update(b"\0")
        digest.update(str(value.shape).encode("ascii"))
        digest.update(b"\0")
        digest.update(value.tobytes())
    return digest.hexdigest().upper()


def read_input(input_path: Path) -> tuple[bytes, list[str], list[str], list[str], Counter]:
    raw_input = input_path.read_bytes()
    try:
        input_text = raw_input.decode("utf-8")
    except UnicodeDecodeError:
        raise GlyphsError("input is not UTF-8") from None
    lines = [line.strip() for line in input_text.splitlines() if line.strip()]
    if not lines:
        raise GlyphsError("input contains no non-empty lines")
    all_han = [char for line in lines for char in line if is_han(char)]
    if not all_han:
        raise GlyphsError("input contains no Han characters")
    unique_han = list(dict.fromkeys(all_han))
    return raw_input, lines, all_han, unique_han, Counter(all_han)


def build_common_meta(args, variants: int, mode: str, raw_input: bytes, input_path: Path,
                      cache_dir: Path, model_loaded: bool, model_load_seconds: float | None,
                      torch_version: str | None, generation_seconds: float,
                      lookup_seconds: float, samples_requested: int, samples_generated: int,
                      samples_from_cache: int, samples_failed: int, samples_reused: int,
                      variant_numbers: list[int], variant_numbers_used: list[int],
                      samples_by_variant: dict[str, dict[str, int]],
                      corrupt_samples: list[dict[str, object]], missing_shape: list[str],
                      counts_meaning: dict[str, str]) -> dict:
    return {
        "model": MODEL_NAME,
        "apiVersion": API_VERSION,
        "mode": mode,
        "prewarm": mode == "prewarm",
        "script": display_path(Path(__file__)),
        "scriptSha256": sha256_file(Path(__file__)),
        "source": display_path(SOURCE_DIR),
        "checkpoint": display_path(CHECKPOINT),
        "checkpointSha256": CHECKPOINT_SHA256,
        "glyphSha256": GLYPH_SHA256,
        "input": display_path(input_path),
        "inputSha256": sha256_bytes(raw_input),
        "seed": args.seed,
        "temperature": TEMPERATURE,
        "style": STYLE,
        "variant": 0,
        "variants": variants,
        "variantMeaning": "legacy base variant; actual per-array selection is items[].variants",
        "samplingSeedMapping": {str(v): args.seed + v for v in range(variants)},
        "samplingSeedRule": SAMPLING_SEED_RULE,
        "variantSelection": VARIANT_SELECTION if mode == "layout" else "not applicable during prewarm",
        "variantNumbers": variant_numbers,
        "variantNumbersUsed": variant_numbers_used,
        "device": "cpu",
        "threads": THREADS if model_loaded else 0,
        "threadsMeaning": "torch intra-op threads; 0 means no torch/model was loaded",
        "pxPerUnit": 360.0,
        "dpi": 200,
        "linewidth": 1.6,
        "layout": ("not laid out; prewarm only" if mode == "prewarm"
                   else "caller-applied one-glyph-per-word line composition, not a native page"),
        "arrayConvention": "R14/R15 placed per-character arrays; x laid out left-to-right in model units, y not flipped; each stroke is followed by its duplicated pen-up endpoint",
        "modelLoaded": model_loaded,
        "modelLoadSeconds": model_load_seconds,
        "generationSeconds": round(generation_seconds, 4),
        "cacheLookupSeconds": round(lookup_seconds, 4),
        "samplesRequested": samples_requested,
        "samplesGenerated": samples_generated,
        "samplesFromCache": samples_from_cache,
        "samplesFailed": samples_failed,
        "samplesReused": samples_reused,
        "samplesByVariant": samples_by_variant,
        "cacheMisses": samples_requested - samples_from_cache,
        "cacheHitKeys": samples_from_cache,
        "newlyGenerated": samples_generated,
        "generatedGlyphs": samples_generated,
        "corruptCacheEntries": len(corrupt_samples),
        "corruptSamples": corrupt_samples,
        "missingShapeChars": missing_shape,
        "countsMeaning": counts_meaning,
        "cacheDir": display_path(cache_dir),
        "cacheFormat": CACHE_FORMAT,
        "torch": torch_version,
        "layoutSeconds": None,
        "trajectoryWriteSeconds": None,
        "totalWallSeconds": None,
    }


def run(args) -> None:
    started = time.perf_counter()
    if args.variants < 1:
        raise GlyphsError("variants must be at least 1")
    input_path = args.input.resolve()
    cache_dir = args.cache.resolve()
    out_dir = args.out.resolve()
    if not input_path.is_file():
        raise GlyphsError("input file missing")
    if out_dir.exists():
        raise GlyphsError("output directory already exists; use a new path")
    if cache_dir.exists() and not cache_dir.is_dir():
        raise GlyphsError("cache path is not a directory")
    if out_dir == cache_dir or out_dir.is_relative_to(cache_dir) or cache_dir.is_relative_to(out_dir):
        raise GlyphsError("cache and output must be separate directories")
    raw_input, lines, all_han, unique_han, counts = read_input(input_path)
    variants = args.variants
    mode = "prewarm" if args.prewarm else "layout"
    if mode == "prewarm":
        request_chars = [char for char in unique_han if counts[char] >= 2]
    else:
        request_chars = unique_han
    requests = [(char, variant) for char in request_chars
                for variant in range(min(counts[char], variants))]
    samples_requested = len(requests)

    glyphs: dict[tuple[str, int], list[np.ndarray]] = {}
    missing: list[tuple[str, int, str, str]] = []
    corrupt_samples: list[dict[str, object]] = []
    lookup_started = time.perf_counter()
    variant_stats: dict[str, dict[str, int]] = {
        str(v): {"requested": 0, "generated": 0, "fromCache": 0, "failed": 0}
        for v in range(variants)
    }
    for char, variant in requests:
        variant_stats[str(variant)]["requested"] += 1
        key_hash = cache_key_hash(char, args.seed, variant)
        status, glyph = load_cached_glyph(cache_dir, key_hash, char, args.seed, variant)
        if status == "hit":
            glyphs[(char, variant)] = glyph
            variant_stats[str(variant)]["fromCache"] += 1
        else:
            missing.append((char, variant, key_hash, status))
            if status == "corrupt":
                corrupt_samples.append({"char": char, "variant": variant, "keyHash": key_hash})
    cache_lookup_seconds = time.perf_counter() - lookup_started
    samples_from_cache = samples_requested - len(missing)

    pp = model = dataset = None
    model_loaded = False
    model_load_seconds = None
    torch_version = None
    generation_seconds = 0.0
    samples_generated = 0
    missing_shape: list[str] = []
    missing_shape_set: set[str] = set()
    if missing:
        pp, model, dataset, loaded, torch_version = load_model()
        model_loaded = True
        model_load_seconds = loaded
        for char, variant, key_hash, _status in missing:
            if char not in dataset.told.shape_rows:
                if char not in missing_shape_set:
                    missing_shape.append(char)
                    missing_shape_set.add(char)
                continue
            t0 = time.perf_counter()
            glyph = generate_glyph(pp, model, dataset, char, args.seed, variant)
            generation_seconds += time.perf_counter() - t0
            save_cached_glyph(cache_dir, key_hash, char, args.seed, variant, glyph)
            glyphs[(char, variant)] = glyph
            samples_generated += 1
            variant_stats[str(variant)]["generated"] += 1

    samples_failed = samples_requested - samples_from_cache - samples_generated
    for stats in variant_stats.values():
        stats["failed"] = stats["requested"] - stats["fromCache"] - stats["generated"]
    variant_numbers = sorted(set(v for _, v in requests))
    if mode == "prewarm":
        variant_numbers_used = sorted(set(v for (char, v) in glyphs))
        samples_reused = 0
        failed_chars = sum(counts[char] for char in missing_shape if char in set(request_chars))
        counts_meaning = {
            "inputHanChars": "all Han character occurrences in the input",
            "inputUniqueChars": "all distinct Han characters in the input",
            "prewarmUniqueChars": "distinct characters occurring at least twice that prewarm targets",
            "samplesRequested": "distinct (character, variant) cache entries targeted by prewarm",
            "samplesGenerated": "real model samples generated during this prewarm run",
            "samplesFromCache": "target entries already present in the cache at startup",
            "samplesFailed": "target entries unavailable because the character has no supported shape",
            "samplesReused": "0 during prewarm; no layout occurred",
            "failedChars": "input occurrences of target characters that have no supported shape",
            "generationSeconds": "wall time inside model sample generation only",
        }
        meta = build_common_meta(
            args, variants, mode, raw_input, input_path, cache_dir, model_loaded, model_load_seconds,
            torch_version, generation_seconds, cache_lookup_seconds, samples_requested,
            samples_generated, samples_from_cache, samples_failed, samples_reused, variant_numbers,
            variant_numbers_used, variant_stats, corrupt_samples, missing_shape, counts_meaning)
        meta.update({
            "inputHanChars": len(all_han),
            "inputUniqueChars": len(unique_han),
            "prewarmChars": request_chars,
            "prewarmUniqueChars": len(request_chars),
            "failedChars": failed_chars,
            "note": "prewarm fills only repeated-character cache entries; no layout or trajectories.npz is written",
        })
        created = False
        try:
            out_dir.parent.mkdir(parents=True, exist_ok=True)
            out_dir.mkdir(exist_ok=False)
            created = True
            tmp_meta = out_dir / (".meta.json.tmp-" + uuid.uuid4().hex)
            try:
                meta["totalWallSeconds"] = round(time.perf_counter() - started, 4)
                tmp_meta.write_text(json.dumps(meta, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
                os.replace(tmp_meta, out_dir / "meta.json")
            finally:
                if tmp_meta.exists():
                    tmp_meta.unlink(missing_ok=True)
        except Exception as exc:
            if created:
                shutil.rmtree(out_dir, ignore_errors=True)
            if isinstance(exc, GlyphsError):
                raise
            raise GlyphsError("output write failed: " + type(exc).__name__) from exc
        print(json.dumps({
            "mode": "prewarm",
            "prewarmUniqueChars": len(request_chars),
            "samplesRequested": samples_requested,
            "samplesGenerated": samples_generated,
            "samplesFromCache": samples_from_cache,
            "samplesFailed": samples_failed,
            "generationSeconds": round(generation_seconds, 3),
            "totalWallSeconds": meta["totalWallSeconds"],
        }, ensure_ascii=False))
        return

    arrays: dict[str, np.ndarray] = {}
    items = []
    rendered_chars: list[str] = []
    rendered_variants: list[int] = []
    seen_in_layout: dict[str, int] = {}
    layout_started = time.perf_counter()
    for line_no, line in enumerate(lines, 1):
        line_chars: list[str] = []
        line_variants: list[int] = []
        x_px = 0.0
        y_unit = 0.0
        for char in line:
            if not is_han(char) or char in missing_shape_set:
                continue
            ordinal = seen_in_layout.get(char, 0)
            variant = ordinal % variants
            glyph = glyphs.get((char, variant))
            if glyph is None:
                raise GlyphsError("missing requested variant after generation")
            seen_in_layout[char] = ordinal + 1
            points = points_with_pen_up_endpoints(glyph)
            points[:, 0] -= points[:, 0].min()
            width = float(points[:, 0].max())
            if x_px > 0 and x_px + width > LINE_WIDTH:
                x_px, y_unit = 0.0, y_unit + LINE_HEIGHT
            points[:, 0] += x_px
            points[:, 1] += y_unit
            index = len(line_chars)
            x_key = f"L{line_no:02d}_{index:02d}_x"
            y_key = f"L{line_no:02d}_{index:02d}_y"
            arrays[x_key] = points[:, 0].astype(np.float32)
            arrays[y_key] = points[:, 1].astype(np.float32)
            line_chars.append(char)
            line_variants.append(variant)
            rendered_chars.append(char)
            rendered_variants.append(variant)
            x_px += width + SPACE_WIDTH
        skipped = [char for char in line if not (is_han(char) and char not in missing_shape_set)]
        items.append({
            "line": line_no,
            "text": line,
            "chars": line_chars,
            "skipped": skipped,
            "variants": line_variants,
            "placedArrays": len(line_chars),
        })
    layout_seconds = time.perf_counter() - layout_started
    for key, values in arrays.items():
        if values.dtype != np.float32 or not np.isfinite(values).all():
            raise GlyphsError("invalid output array")

    requested_chars = len(all_han)
    rendered_count = len(rendered_chars)
    failed_chars = requested_chars - rendered_count
    cache_hits = rendered_count - samples_generated
    samples_reused = rendered_count - (samples_from_cache + samples_generated)
    if cache_hits < 0 or samples_reused < 0:
        raise GlyphsError("invalid sample accounting")
    variant_numbers_used = sorted(set(rendered_variants))
    counts_meaning = {
        "totalChars": "all Han character occurrences in the input",
        "cacheHits": "placed Han occurrences that did not require a new model sample in this run; includes cache hits and in-run reuse",
        "newlyGenerated": "distinct (character, variant) samples generated by the model in this run",
        "failedChars": "requested Han occurrences not placed; reported in per-line skipped",
        "samplesRequested": "distinct (character, variant) samples required by the input and variants count",
        "samplesGenerated": "actual model samples generated in this run",
        "samplesFromCache": "distinct requested samples already present in the cache at startup",
        "samplesReused": "extra placed occurrences beyond the first use of each available sample",
        "samplesFailed": "requested samples unavailable because the character has no supported shape",
        "cacheMisses": "requested samples absent or corrupt at startup",
        "cacheHitKeys": "requested samples already present at startup",
        "generationSeconds": "wall time inside model sample generation only; excludes model load, cache IO, layout and file writes",
    }
    trajectory_buffer = io.BytesIO()
    np.savez_compressed(trajectory_buffer, **{key: arrays[key] for key in sorted(arrays)})
    trajectory_bytes = trajectory_buffer.getvalue()
    trajectory_file = out_dir / "trajectories.npz"
    meta = build_common_meta(
        args, variants, mode, raw_input, input_path, cache_dir, model_loaded, model_load_seconds,
        torch_version, generation_seconds, cache_lookup_seconds, samples_requested,
        samples_generated, samples_from_cache, samples_failed, samples_reused, variant_numbers,
        variant_numbers_used, variant_stats, corrupt_samples, missing_shape, counts_meaning)
    meta.update({
        "items": items,
        "trajectories": {
            "file": display_path(trajectory_file),
            "sha256": sha256_bytes(trajectory_bytes),
            "arraysSha256": line_array_digest(arrays),
            "arrayCount": len(arrays),
            "note": "fixed per-glyph trajectories placed on lines; cached samples are not new inference",
        },
        "allChars": "".join(rendered_chars),
        "totalChars": requested_chars,
        "requestedChars": requested_chars,
        "renderedChars": rendered_count,
        "uniqueChars": len(set(rendered_chars)),
        "requestedUniqueChars": len(unique_han),
        "cacheHits": cache_hits,
        "failedChars": failed_chars,
        "layoutSeconds": round(layout_seconds, 4),
    })

    created = False
    try:
        out_dir.parent.mkdir(parents=True, exist_ok=True)
        out_dir.mkdir(exist_ok=False)
        created = True
        tmp_npz = out_dir / (".trajectories.npz.tmp-" + uuid.uuid4().hex)
        tmp_meta = out_dir / (".meta.json.tmp-" + uuid.uuid4().hex)
        write_started = time.perf_counter()
        try:
            with tmp_npz.open("wb") as stream:
                stream.write(trajectory_bytes)
                stream.flush()
                os.fsync(stream.fileno())
            os.replace(tmp_npz, trajectory_file)
            meta["trajectoryWriteSeconds"] = round(time.perf_counter() - write_started, 4)
            meta["totalWallSeconds"] = round(time.perf_counter() - started, 4)
            tmp_meta.write_text(json.dumps(meta, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
            os.replace(tmp_meta, out_dir / "meta.json")
        finally:
            for tmp in (tmp_npz, tmp_meta):
                if tmp.exists():
                    tmp.unlink(missing_ok=True)
    except Exception as exc:
        if created:
            shutil.rmtree(out_dir, ignore_errors=True)
        if isinstance(exc, GlyphsError):
            raise
        raise GlyphsError("output write failed: " + type(exc).__name__) from exc
    print(json.dumps({
        "mode": "layout",
        "variants": variants,
        "totalChars": requested_chars,
        "renderedChars": rendered_count,
        "samplesGenerated": samples_generated,
        "newlyGenerated": samples_generated,
        "cacheHits": cache_hits,
        "samplesReused": samples_reused,
        "failedChars": failed_chars,
        "generationSeconds": round(generation_seconds, 3),
        "totalWallSeconds": meta["totalWallSeconds"],
    }, ensure_ascii=False))


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=API_HELP)
    parser.add_argument("--input", type=Path, required=True, help="UTF-8 Han text, one line per input line")
    parser.add_argument("--cache", type=Path, required=True, help="explicit caller-owned glyph cache directory")
    parser.add_argument("--out", type=Path, required=True, help="new output directory; must not exist")
    parser.add_argument("--seed", type=int, default=0, help="base sampling seed; variant v uses seed + v")
    parser.add_argument("--variants", type=int, default=1, help="number of real variants per needed glyph (default 1)")
    parser.add_argument("--prewarm", action="store_true", help="prewarm only repeated characters; metrics only, no layout")
    args = parser.parse_args(argv)
    try:
        run(args)
        return 0
    except GlyphsError as exc:
        print("glyphs: " + str(exc), file=sys.stderr)
        return 2
    except Exception as exc:
        print("glyphs: failed (" + type(exc).__name__ + ")", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
