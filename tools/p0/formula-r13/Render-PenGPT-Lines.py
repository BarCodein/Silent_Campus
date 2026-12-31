"""Lay out lines with the retained PenGPT-Chinese model.

The upstream model writes one glyph trajectory at a time. The caller only
selects single-character prompts, places the resulting strokes on fixed-scale
transparent canvases, and records what was skipped. It is not a native page.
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
RUN = ROOT / "target-round13/E/run-001"
DEFAULT_SOURCE = "target-round12/E/runs/run-001/source/extracted-pengpt-chinese-3301a4"
DEFAULT_CHECKPOINT = "target-round12/E/runs/run-001/weights/pengpt-chinese-5.2M.pt"


def sha256(path):
    digest = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", type=Path, default=ROOT / DEFAULT_SOURCE)
    parser.add_argument("--checkpoint", type=Path, default=ROOT / DEFAULT_CHECKPOINT)
    parser.add_argument("--input", type=Path, default=ROOT / "tools/p0/formula-r13/inputs/mixed-note.txt")
    parser.add_argument("--out", type=Path, default=RUN / "outputs/pengpt")
    parser.add_argument("--seed", type=int, default=0)
    parser.add_argument("--temperature", type=float, default=0.7)
    parser.add_argument("--px-per-unit", type=float, default=360.0)
    parser.add_argument("--dpi", type=int, default=200)
    parser.add_argument("--linewidth", type=float, default=1.6)
    parser.add_argument("--device", default="cpu")
    args = parser.parse_args()
    source_root = args.source.resolve()
    source_dir = source_root if (source_root / "pengpt").is_dir() else next(
        path for path in source_root.iterdir() if (path / "pengpt").is_dir()
    )
    checkpoint_path = args.checkpoint.resolve()
    out_dir = args.out.resolve()
    out_dir.mkdir(parents=True, exist_ok=True)
    sys.path.insert(0, str(source_dir / "pengpt"))
    os.chdir(source_dir / "pengpt")

    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt
    import torch
    from pengpt import SampleParams, layout_words, load_for_sampling
    from pengpt import write_paragraph

    if args.device == "cpu":
        torch.set_num_threads(min(4, torch.get_num_threads()))
    model, dataset, config, _checkpoint = load_for_sampling(str(checkpoint_path), args.device)
    shapes_only = config.glyph and config.text_drop >= 1
    lines = [line.strip() for line in args.input.read_text(encoding="utf-8").splitlines() if line.strip()]
    result = {
        "model": "PenGPT-Chinese",
        "source": str(source_dir.relative_to(ROOT)).replace("\\", "/"),
        "checkpoint": str(checkpoint_path.relative_to(ROOT)).replace("\\", "/") if checkpoint_path.is_relative_to(ROOT) else str(checkpoint_path),
        "checkpointSha256": sha256(checkpoint_path),
        "input": str(args.input.resolve().relative_to(ROOT)).replace("\\", "/"),
        "inputSha256": sha256(args.input),
        "seed": args.seed,
        "temperature": args.temperature,
        "pxPerUnit": args.px_per_unit,
        "dpi": args.dpi,
        "linewidth": args.linewidth,
        "layout": "caller-applied one-glyph-per-word line composition, not a native page",
        "torch": str(torch.__version__),
        "items": [],
    }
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
        strokes = []
        if placed:
            x_min = min(float(np.min(points[:, 0])) for points in placed if len(points))
            x_max = max(float(np.max(points[:, 0])) for points in placed if len(points))
            y_max = max(float(np.max(points[:, 1])) for points in placed if len(points))
            y_min = min(float(np.min(points[:, 1])) for points in placed if len(points))
            for points in placed:
                if len(points) > 1:
                    strokes.append((points[:, 0], -points[:, 1]))
            pad = 0.045
            x0, x1 = x_min - pad, x_max + pad
            y0, y1 = -y_max - pad, -y_min + pad
            width_px = max(2, int(round((x1 - x0) * args.px_per_unit)))
            height_px = max(2, int(round((y1 - y0) * args.px_per_unit)))
            figure = plt.figure(figsize=(width_px / args.dpi, height_px / args.dpi), dpi=args.dpi)
            figure.patch.set_alpha(0.0)
            axes = figure.add_axes([0.0, 0.0, 1.0, 1.0])
            axes.set_facecolor("none")
            axes.axis("off")
            for xs, ys in strokes:
                axes.plot(xs, ys, color="black", linewidth=args.linewidth, solid_capstyle="round")
            axes.set_xlim(x0, x1)
            axes.set_ylim(y0, y1)
            axes.set_aspect("equal", adjustable="box")
            file = out_dir / f"line-{line_number:02d}.png"
            figure.savefig(file, dpi=args.dpi, transparent=True, pad_inches=0.0)
            plt.close(figure)
        else:
            file = None
        result["items"].append({
            "line": line_number,
            "text": line,
            "chars": chars,
            "skipped": skipped,
            "wordsReturned": len(words),
            "file": None if file is None else str(file.relative_to(ROOT)).replace("\\", "/"),
            "width": width_px if file is not None else None,
            "height": height_px if file is not None else None,
            "sha256": None if file is None else sha256(file),
            "elapsedSeconds": round(time.perf_counter() - started, 3),
        })
        print(f"line={line_number} chars={len(chars)} skipped={skipped} words={len(words)} px={(width_px if file else None)}x{(height_px if file else None)} s={time.perf_counter() - started:.2f}")
    result["allChars"] = "".join(all_chars)
    result["uniqueChars"] = len(set(all_chars))
    (out_dir / "meta.json").write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"meta={out_dir / 'meta.json'}")


if __name__ == "__main__":
    main()
