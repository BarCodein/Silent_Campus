"""Generate the fixed five-line PenGPT-Chinese trajectories once.

The model writes one glyph trajectory at a time. This runner keeps the raw
trajectories in an NPZ archive for later style-only re-rendering, and writes
the untouched baseline line PNGs. It is not a native page renderer.
"""

import argparse
import hashlib
import json
import os
import sys
import time
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[3]
RUN = ROOT / "target-round14/C/run-001"
DEFAULT_SOURCE = "target-round12/E/runs/run-001/source/extracted-pengpt-chinese-3301a4"
DEFAULT_CHECKPOINT = "target-round12/E/runs/run-001/weights/pengpt-chinese-5.2M.pt"


def sha256(path):
    digest = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


def display_path(path):
    path = Path(path).resolve()
    return str(path.relative_to(ROOT)).replace("\\", "/") if path.is_relative_to(ROOT) else str(path)


def render_line(placed, file, px_per_unit, dpi, linewidth, color="black"):
    """Reuse the round-thirteen caller layout: transparent PNG at fixed DPI."""
    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    nonempty = [points for points in placed if len(points)]
    if not nonempty:
        return None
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
            axes.plot(points[:, 0], -points[:, 1], color=color, linewidth=linewidth,
                      solid_capstyle="round")
    axes.set_xlim(x0, x1)
    axes.set_ylim(y0, y1)
    axes.set_aspect("equal", adjustable="box")
    figure.savefig(file, dpi=dpi, transparent=True, pad_inches=0.0)
    plt.close(figure)
    return width_px, height_px


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", type=Path, default=ROOT / DEFAULT_SOURCE)
    parser.add_argument("--checkpoint", type=Path, default=ROOT / DEFAULT_CHECKPOINT)
    parser.add_argument("--input", type=Path, default=ROOT / "tools/p0/pen-mix-r14/inputs/mixed-note.txt")
    parser.add_argument("--out", type=Path, default=RUN / "pengpt")
    parser.add_argument("--seed", type=int, default=0)
    parser.add_argument("--temperature", type=float, default=0.7)
    parser.add_argument("--px-per-unit", type=float, default=360.0)
    parser.add_argument("--dpi", type=int, default=200)
    parser.add_argument("--linewidth", type=float, default=1.6)
    parser.add_argument("--device", default="cpu")
    args = parser.parse_args()
    started_all = time.perf_counter()
    source_root = args.source.resolve()
    source_dir = source_root if (source_root / "pengpt").is_dir() else next(
        path for path in source_root.iterdir() if (path / "pengpt").is_dir()
    )
    checkpoint_path = args.checkpoint.resolve()
    out_dir = args.out.resolve()
    out_dir.mkdir(parents=True, exist_ok=True)
    input_path = args.input.resolve()
    sys.path.insert(0, str(source_dir / "pengpt"))
    os.chdir(source_dir / "pengpt")

    import torch
    from pengpt import SampleParams, layout_words, load_for_sampling, write_paragraph

    if args.device == "cpu":
        torch.set_num_threads(min(4, torch.get_num_threads()))
    load_started = time.perf_counter()
    model, dataset, config, _checkpoint = load_for_sampling(str(checkpoint_path), args.device)
    model_load_seconds = round(time.perf_counter() - load_started, 3)
    shapes_only = config.glyph and config.text_drop >= 1
    lines = [line.strip() for line in input_path.read_text(encoding="utf-8").splitlines() if line.strip()]
    result = {
        "model": "PenGPT-Chinese",
        "source": display_path(source_dir),
        "checkpoint": display_path(checkpoint_path),
        "checkpointSha256": sha256(checkpoint_path),
        "input": display_path(input_path),
        "inputSha256": sha256(input_path),
        "seed": args.seed,
        "temperature": args.temperature,
        "pxPerUnit": args.px_per_unit,
        "dpi": args.dpi,
        "linewidth": args.linewidth,
        "device": args.device,
        "layout": "caller-applied one-glyph-per-word line composition, not a native page",
        "run": "cold model load, five independent single-glyph prompts, original baseline PNGs",
        "includesModelLoad": True,
        "includesLayout": True,
        "includesPngDiskWrite": True,
        "modelLoadSeconds": model_load_seconds,
        "torch": str(torch.__version__),
        "items": [],
    }
    arrays = {}
    all_chars = []
    for line_number, line in enumerate(lines, 1):
        chars = [char for char in line if "一" <= char <= "鿿" and (not shapes_only or char in dataset.told.shape_rows)]
        skipped = [char for char in line if char not in chars]
        all_chars.extend(chars)
        params = SampleParams(
            temperature=args.temperature,
            do_sample=True,
            max_tokens=config.max_seq_length - 1,
            source="",
            n_at_a_time=1,
            burn_in=0,
            seed=args.seed,
            space_width=0.06,
            line_width=100.0,
            line_height=0.34,
            linewidth=args.linewidth,
        )
        started = time.perf_counter()
        words = write_paragraph(model, dataset, " ".join(chars), params)
        placed = layout_words(words, params)
        file = out_dir / f"line-{line_number:02d}.png"
        dimensions = render_line(placed, file, args.px_per_unit, args.dpi, args.linewidth)
        if dimensions is None:
            raise RuntimeError(f"PenGPT produced no ink for line {line_number}")
        width_px, height_px = dimensions
        elapsed = time.perf_counter() - started
        prefix = f"L{line_number:02d}"
        for stroke_index, points in enumerate([p for p in placed if len(p)]):
            arrays[f"{prefix}_{stroke_index:02d}_x"] = points[:, 0].astype("float32")
            arrays[f"{prefix}_{stroke_index:02d}_y"] = points[:, 1].astype("float32")
        result["items"].append({
            "line": line_number,
            "text": line,
            "chars": chars,
            "skipped": skipped,
            "wordsReturned": len(words),
            "placedArrays": sum(1 for p in placed if len(p)),
            "file": display_path(file),
            "width": width_px,
            "height": height_px,
            "sha256": sha256(file),
            "elapsedSeconds": round(elapsed, 3),
        })
        print(f"line={line_number} chars={len(chars)} skipped={skipped} words={len(words)} px={width_px}x{height_px} s={elapsed:.2f}")
    trajectory_file = out_dir / "trajectories.npz"
    np.savez_compressed(trajectory_file, **arrays)
    result["trajectories"] = {
        "file": display_path(trajectory_file),
        "sha256": sha256(trajectory_file),
        "arrayCount": len(arrays),
        "note": "fixed model trajectories; later style renders do not regenerate the model",
    }
    result["allChars"] = "".join(all_chars)
    result["uniqueChars"] = len(set(all_chars))
    result["totalWallSeconds"] = round(time.perf_counter() - started_all, 3)
    (out_dir / "meta.json").write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"modelLoadSeconds={model_load_seconds:.3f} totalWallSeconds={result['totalWallSeconds']:.3f}")
    print(f"meta={out_dir / 'meta.json'}")


if __name__ == "__main__":
    main()
