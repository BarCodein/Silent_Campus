#!/usr/bin/env python3
"""Round-15 D-line lazy PenGPT-Chinese glyph cache and line trajectory exporter.

Interface for C:
    python glyphs.py --input INPUT.txt --cache CACHE_DIR --out NEW_OUT_DIR --seed 0

The input is UTF-8, one synthetic Han-only line per line. The cache uses the retained
R14 on-disk format (pencache-r14-v1), keyed by model, source commit, checkpoint SHA-256,
standard-stroke SHA-256, style, character, sampling parameters, seed and variant. Only
characters present in this input are generated. A fully cached run never imports torch or
loads model weights. Output `trajectories.npz` follows the R14 placed-line array format:
one x/y pair per placed Han character, keys L01_00_x / L01_00_y onward. Each stroke's
last point is duplicated as a pen-up endpoint, as in the R14 raw trajectory records.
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
API_VERSION = "round15-glyphs-v1"
MODEL_NAME = "PenGPT-Chinese"
STYLE = "glyph_kai.hand/text_drop=1.0 shapes-only"
TEMPERATURE = 0.7
TOP_K = None
MAX_TOKENS = 511
GUIDANCE = 1.0
SOURCE = ""
VARIANT = 0
THREADS = 4
SPACE_WIDTH = 0.06
LINE_WIDTH = 100.0
LINE_HEIGHT = 0.34
API_HELP = "lazy per-glyph cache -> R14-compatible placed line arrays"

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


def cache_key_hash(char: str, seed: int) -> str:
    """Exactly the R14 key formula, with R15's fixed style/temperature/variant."""
    key = {
        "cacheFormat": CACHE_FORMAT,
        "model": MODEL_NAME,
        "sourceCommit": SOURCE_COMMIT,
        "checkpointSha256": CHECKPOINT_SHA256,
        "glyphSha256": GLYPH_SHA256,
        "style": STYLE,
        "char": char,
        "seed": seed,
        "variant": VARIANT,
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


def save_cached_glyph(cache_dir: Path, key_hash: str, char: str, seed: int,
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
        "variant": VARIANT,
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


def load_cached_glyph(cache_dir: Path, key_hash: str, char: str, seed: int) -> tuple[str, list[np.ndarray] | None]:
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
                or meta.get("seed") != seed or meta.get("variant") != VARIANT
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


def load_model() -> tuple[object, object, object, float, str, int]:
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
        return pp, model, dataset, loaded, str(torch.__version__), torch.get_num_threads()
    except GlyphsError:
        raise
    except Exception as exc:
        raise GlyphsError("model load failed: " + type(exc).__name__) from None


def generate_glyph(pp, model, dataset, char: str, seed: int) -> list[np.ndarray]:
    try:
        params = pp.SampleParams(temperature=TEMPERATURE, do_sample=True, max_tokens=MAX_TOKENS,
                                 source=SOURCE, n_at_a_time=1, burn_in=0, seed=seed,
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
    """Reconstruct the R14 raw per-word array (one duplicate endpoint after each stroke)."""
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


def run(args) -> None:
    started = time.perf_counter()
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

    glyphs: dict[str, list[np.ndarray]] = {}
    missing: list[tuple[str, str, str]] = []
    lookup_started = time.perf_counter()
    corrupt_entries = 0
    for char in unique_han:
        key_hash = cache_key_hash(char, args.seed)
        status, glyph = load_cached_glyph(cache_dir, key_hash, char, args.seed)
        if status == "hit":
            glyphs[char] = glyph
        else:
            missing.append((char, key_hash, status))
            if status == "corrupt":
                corrupt_entries += 1
    cache_lookup_seconds = time.perf_counter() - lookup_started

    pp = model = dataset = None
    model_loaded = False
    model_load_seconds = None
    torch_version = None
    generation_seconds = 0.0
    generated_glyphs = 0
    missing_shape: list[str] = []
    if missing:
        pp, model, dataset, loaded, torch_version, actual_threads = load_model()
        model_loaded = True
        model_load_seconds = loaded
        for char, key_hash, _status in missing:
            if char not in dataset.told.shape_rows:
                missing_shape.append(char)
                continue
            t0 = time.perf_counter()
            glyph = generate_glyph(pp, model, dataset, char, args.seed)
            generation_seconds += time.perf_counter() - t0
            save_cached_glyph(cache_dir, key_hash, char, args.seed, glyph)
            glyphs[char] = glyph
            generated_glyphs += 1

    arrays: dict[str, np.ndarray] = {}
    items = []
    rendered_chars: list[str] = []
    layout_started = time.perf_counter()
    for line_no, line in enumerate(lines, 1):
        line_chars: list[str] = []
        x_px = 0.0
        y_unit = 0.0
        for char in line:
            if not is_han(char) or char not in glyphs:
                continue
            points = points_with_pen_up_endpoints(glyphs[char])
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
            rendered_chars.append(char)
            x_px += width + SPACE_WIDTH
        skipped = [char for char in line if not (is_han(char) and char in glyphs)]
        items.append({
            "line": line_no,
            "text": line,
            "chars": line_chars,
            "skipped": skipped,
            "placedArrays": len(line_chars),
        })
    layout_seconds = time.perf_counter() - layout_started
    for key, values in arrays.items():
        if values.dtype != np.float32 or not np.isfinite(values).all():
            raise GlyphsError("invalid output array")

    requested_chars = len(all_han)
    rendered_count = len(rendered_chars)
    failed_chars = requested_chars - rendered_count
    cache_hits = rendered_count - generated_glyphs
    counts_meaning = {
        "totalChars": "all Han character occurrences in the input",
        "cacheHits": "rendered Han occurrences that did not require a new model call; includes in-run reuse after first generation",
        "newlyGenerated": "distinct glyphs generated by the model in this run",
        "failedChars": "requested Han occurrences not placed; reported in per-line skipped",
        "generationSeconds": "wall time inside model glyph generation only; excludes model load, cache IO, layout and file writes",
    }
    trajectory_buffer = io.BytesIO()
    np.savez_compressed(trajectory_buffer, **{key: arrays[key] for key in sorted(arrays)})
    trajectory_bytes = trajectory_buffer.getvalue()
    trajectory_file = out_dir / "trajectories.npz"
    meta = {
        "model": MODEL_NAME,
        "apiVersion": API_VERSION,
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
        "variant": VARIANT,
        "device": "cpu",
        "threads": THREADS if model_loaded else 0,
        "threadsMeaning": "torch intra-op threads; 0 means no torch/model was loaded",
        "pxPerUnit": 360.0,
        "dpi": 200,
        "linewidth": 1.6,
        "layout": "caller-applied one-glyph-per-word line composition, not a native page",
        "arrayConvention": "R14 placed per-character arrays; x laid out left-to-right in model units, y not flipped; each stroke is followed by its duplicated pen-up endpoint",
        "items": items,
        "trajectories": {
            "file": display_path(trajectory_file),
            "sha256": sha256_bytes(trajectory_bytes),
            "arraysSha256": line_array_digest(arrays),
            "arrayCount": len(arrays),
            "note": "fixed per-glyph trajectories placed on lines; cached glyphs are not new inference",
        },
        "allChars": "".join(rendered_chars),
        "totalChars": requested_chars,
        "requestedChars": requested_chars,
        "renderedChars": rendered_count,
        "uniqueChars": len(set(rendered_chars)),
        "requestedUniqueChars": len(unique_han),
        "cacheHits": cache_hits,
        "newlyGenerated": generated_glyphs,
        "generatedGlyphs": generated_glyphs,
        "failedChars": failed_chars,
        "cacheMisses": len(missing),
        "cacheHitKeys": len(unique_han) - len(missing),
        "corruptCacheEntries": corrupt_entries,
        "missingShapeChars": missing_shape,
        "countsMeaning": counts_meaning,
        "modelLoaded": model_loaded,
        "modelLoadSeconds": model_load_seconds,
        "generationSeconds": round(generation_seconds, 4),
        "cacheLookupSeconds": round(cache_lookup_seconds, 4),
        "layoutSeconds": round(layout_seconds, 4),
        "trajectoryWriteSeconds": None,
        "totalWallSeconds": None,
        "cacheDir": display_path(cache_dir),
        "cacheFormat": CACHE_FORMAT,
        "torch": torch_version,
    }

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
        "totalChars": requested_chars,
        "renderedChars": rendered_count,
        "cacheHits": cache_hits,
        "newlyGenerated": generated_glyphs,
        "failedChars": failed_chars,
        "generationSeconds": round(generation_seconds, 3),
        "totalWallSeconds": meta["totalWallSeconds"],
    }, ensure_ascii=False))


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=API_HELP)
    parser.add_argument("--input", type=Path, required=True, help="UTF-8 Han text, one line per input line")
    parser.add_argument("--cache", type=Path, required=True, help="explicit caller-owned glyph cache directory")
    parser.add_argument("--out", type=Path, required=True, help="new output directory; must not exist")
    parser.add_argument("--seed", type=int, default=0)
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
