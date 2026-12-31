"""Glyph library provider and per-character line renderer for round sixteen.

The glyph tool is any D-compatible ``glyphs.py`` accepting
``--input --cache --out --seed`` and emitting R15-compatible
``meta.json`` + ``trajectories.npz``.  C calls it only for the unique Han
characters actually present in the parsed Markdown, one character per input
line, and composes paragraphs itself.  No source hash, line number or
predefined formula ID is used for glyph selection or layout.
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys
import time
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[3]
SPACING = 0.06
PX_PER_UNIT = 360.0
DPI = 200
LINEWIDTH = 1.6
PAD = 0.045


class GlyphProviderError(Exception):
    def __init__(self, message: str, line: int | None = None):
        super().__init__(message)
        self.line = line


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


def display_path(path: Path) -> str:
    path = Path(path).resolve()
    return str(path.relative_to(ROOT)).replace("\\", "/") if path.is_relative_to(ROOT) else str(path)


def split_pen_up(points: np.ndarray) -> list[np.ndarray]:
    """Split at consecutive duplicate pen-up endpoints, never joining gaps."""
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


def build_glyph_library(
    unique_chars: list[str],
    out_dir: Path,
    cache_dir: Path,
    seed: int,
    tool_path: Path,
    char_first_line: dict[str, int],
) -> tuple[dict[str, np.ndarray], dict]:
    """Invoke the D-compatible glyph tool for unique chars and validate output."""
    tool_path = Path(tool_path).resolve()
    if not tool_path.is_file():
        raise GlyphProviderError(f"glyph tool not found: {display_path(tool_path)}")
    if not unique_chars:
        raise GlyphProviderError("no Han characters were found in the document")
    out_dir = Path(out_dir).resolve()
    glyph_input = out_dir / "glyphs-input.txt"
    glyph_input.write_text("\n".join(unique_chars) + "\n", encoding="utf-8")
    provider_out = out_dir / "glyphs-out"
    if provider_out.exists():
        raise GlyphProviderError("provider output directory already exists inside the new output")
    logs_dir = out_dir / "logs"
    logs_dir.mkdir(parents=True, exist_ok=True)
    env = os.environ.copy()
    env.update({
        "PYTHONDONTWRITEBYTECODE": "1",
        "PYTHONUTF8": "1",
        "PYTHONNOUSERSITE": "1",
        "HF_HUB_OFFLINE": "1",
        "TRANSFORMERS_OFFLINE": "1",
    })
    env.setdefault("OMP_NUM_THREADS", "4")
    env.setdefault("MKL_NUM_THREADS", "4")
    command = [
        sys.executable, str(tool_path),
        "--input", str(glyph_input),
        "--cache", str(Path(cache_dir).resolve()),
        "--out", str(provider_out),
        "--seed", str(seed),
    ]
    started = time.perf_counter()
    process = subprocess.run(
        command, cwd=ROOT, env=env, capture_output=True, text=True,
        encoding="utf-8", errors="replace",
    )
    provider_wall = round(time.perf_counter() - started, 3)
    (logs_dir / "glyph-provider.stdout.log").write_text(process.stdout or "", encoding="utf-8")
    (logs_dir / "glyph-provider.stderr.log").write_text(process.stderr or "", encoding="utf-8")
    if process.returncode != 0:
        tail = (process.stderr or process.stdout or "").strip()[-1000:]
        raise GlyphProviderError(f"glyph provider exited {process.returncode}: {tail}")
    meta_path = provider_out / "meta.json"
    archive_path = provider_out / "trajectories.npz"
    if not meta_path.is_file() or not archive_path.is_file():
        raise GlyphProviderError("glyph provider did not write meta.json + trajectories.npz")
    meta = json.loads(meta_path.read_text(encoding="utf-8"))
    items = meta.get("items")
    if not isinstance(items, list) or len(items) != len(unique_chars):
        raise GlyphProviderError(
            f"glyph provider returned {len(items) if isinstance(items, list) else 'no'} items "
            f"for {len(unique_chars)} unique characters")
    with np.load(archive_path, allow_pickle=False) as archive:
        arrays = {key: archive[key] for key in archive.files}
    library: dict[str, np.ndarray] = {}
    expected_keys: set[str] = set()
    for expected_line, char in enumerate(unique_chars, start=1):
        item = items[expected_line - 1]
        if int(item.get("line", -1)) != expected_line or str(item.get("text", "")).strip() != char:
            raise GlyphProviderError(
                f"glyph provider item order/text mismatch at unique-character line {expected_line}",
                char_first_line.get(char),
            )
        skipped = item.get("skipped") or []
        if skipped:
            raise GlyphProviderError(
                f"glyph provider skipped/missing character {char!r}: {skipped}",
                char_first_line.get(char),
            )
        count = int(item.get("placedArrays", 0))
        if count != 1:
            raise GlyphProviderError(
                f"expected one placed array for single character {char!r}, got {count}",
                char_first_line.get(char),
            )
        prefix = f"L{expected_line:02d}"
        x_key, y_key = f"{prefix}_00_x", f"{prefix}_00_y"
        expected_keys.update((x_key, y_key))
        if x_key not in arrays or y_key not in arrays:
            raise GlyphProviderError(f"missing provider arrays {x_key}/{y_key}", char_first_line.get(char))
        xs, ys = arrays[x_key], arrays[y_key]
        if xs.dtype != np.float32 or ys.dtype != np.float32:
            raise GlyphProviderError(f"{x_key}/{y_key} must be float32", char_first_line.get(char))
        if xs.ndim != 1 or ys.ndim != 1 or len(xs) != len(ys) or len(xs) == 0:
            raise GlyphProviderError(f"{x_key}/{y_key} must be paired non-empty 1-D arrays", char_first_line.get(char))
        if not np.isfinite(xs).all() or not np.isfinite(ys).all():
            raise GlyphProviderError(f"{x_key}/{y_key} contains non-finite values", char_first_line.get(char))
        library[char] = np.column_stack([xs, ys])
    extra_keys = sorted(set(arrays) - expected_keys)
    if extra_keys:
        raise GlyphProviderError(
            "glyph provider returned unexpected arrays (variants are not consumed by this renderer): "
            + ", ".join(extra_keys[:4]))

    reported_keys = [
        "apiVersion", "totalChars", "requestedChars", "renderedChars", "uniqueChars",
        "cacheHits", "newlyGenerated", "generatedGlyphs", "failedChars", "cacheMisses",
        "cacheHitKeys", "corruptCacheEntries", "generationSeconds", "modelLoadSeconds",
        "modelLoaded", "layoutSeconds", "cacheLookupSeconds", "trajectoryWriteSeconds",
        "totalWallSeconds", "cacheFormat", "cacheDir", "scriptSha256", "glyphSha256",
        "mode", "samplesRequested", "samplesGenerated", "samplesFromCache",
        "samplesReused", "samplesFailed", "variantNumbers", "variantNumbersUsed",
        "variants", "prewarmChars", "prewarmUniqueChars", "inputHanChars",
        "inputUniqueChars", "samplesByVariant",
    ]
    provenance = {
        "tool": display_path(tool_path),
        "toolSha256": sha256_file(tool_path),
        "apiVersion": meta.get("apiVersion"),
        "providerMeta": display_path(meta_path),
        "providerMetaSha256": sha256_file(meta_path),
        "providerTrajectories": display_path(archive_path),
        "providerTrajectoriesSha256": sha256_file(archive_path),
        "providerInput": display_path(glyph_input),
        "providerInputSha256": sha256_file(glyph_input),
        "providerInputChars": "".join(unique_chars),
        "cacheDir": display_path(Path(cache_dir).resolve()),
        "providerWallSeconds": provider_wall,
        "providerReported": {key: meta[key] for key in reported_keys if key in meta},
        "providerStdout": display_path(logs_dir / "glyph-provider.stdout.log"),
        "providerStderr": display_path(logs_dir / "glyph-provider.stderr.log"),
        "libraryCharacters": len(library),
        "spacingModelUnits": SPACING,
        "pxPerUnit": PX_PER_UNIT,
        "dpi": DPI,
        "linewidth": LINEWIDTH,
        "padModelUnits": PAD,
    }
    return library, provenance


def _glyph_width(points: np.ndarray) -> float:
    xs = points[:, 0]
    return float(xs.max() - xs.min())


def raw_line_width(chars: str, library: dict[str, np.ndarray], spacing: float = SPACING) -> int:
    if not chars:
        return 0
    total = sum(_glyph_width(library[ch]) for ch in chars) + spacing * (len(chars) - 1)
    return max(2, int(round((total + 2 * PAD) * PX_PER_UNIT)))


def scaled_line_width(chars: str, library: dict[str, np.ndarray], scale: float) -> int:
    return max(1, int(round(raw_line_width(chars, library) * scale)))


def compose_line_strokes(chars: str, library: dict[str, np.ndarray]) -> list[np.ndarray]:
    cursor = 0.0
    strokes: list[np.ndarray] = []
    for char in chars:
        if char not in library:
            raise GlyphProviderError(f"no glyph for character {char!r}")
        points = library[char].copy()
        points[:, 0] -= points[:, 0].min()
        width = float(points[:, 0].max())
        points[:, 0] += cursor
        strokes.extend(split_pen_up(points))
        cursor += width + SPACING
    return strokes


def render_text_line(
    chars: str, library: dict[str, np.ndarray], file: Path,
) -> tuple[int, int]:
    """Render one line of text from the glyph library with transparent ink."""
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    strokes = compose_line_strokes(chars, library)
    if not strokes:
        raise GlyphProviderError("text line has no drawable strokes")
    x_min = min(float(points[:, 0].min()) for points in strokes)
    x_max = max(float(points[:, 0].max()) for points in strokes)
    y_max = max(float(points[:, 1].max()) for points in strokes)
    y_min = min(float(points[:, 1].min()) for points in strokes)
    x0, x1 = x_min - PAD, x_max + PAD
    y0, y1 = -y_max - PAD, -y_min + PAD
    width_px = max(2, int(round((x1 - x0) * PX_PER_UNIT)))
    height_px = max(2, int(round((y1 - y0) * PX_PER_UNIT)))
    figure = plt.figure(figsize=(width_px / DPI, height_px / DPI), dpi=DPI)
    figure.patch.set_alpha(0.0)
    axes = figure.add_axes([0.0, 0.0, 1.0, 1.0])
    axes.set_facecolor("none")
    axes.axis("off")
    for points in strokes:
        if len(points) > 1:
            axes.plot(points[:, 0], -points[:, 1], color="black", linewidth=LINEWIDTH,
                      solid_capstyle="round")
    axes.set_xlim(x0, x1)
    axes.set_ylim(y0, y1)
    axes.set_aspect("equal", adjustable="box")
    Path(file).parent.mkdir(parents=True, exist_ok=True)
    figure.savefig(file, dpi=DPI, transparent=True, pad_inches=0.0)
    plt.close(figure)
    return width_px, height_px
