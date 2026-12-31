"""Render a same-size character sheet for the single-character PenGPT-Chinese model.

The glyphs are generated independently by the official patched PenGPT code. The
grid layout is applied here by the caller and is not a native full-page output.
"""

import argparse
import json
import os
import sys
from pathlib import Path


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", type=Path, required=True, help="Patched PenGPT-Chinese repository root")
    parser.add_argument("--checkpoint", type=Path, required=True)
    parser.add_argument("--inputs", type=Path, nargs="+", required=True)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--meta", type=Path, required=True)
    parser.add_argument("--seed", type=int, default=0)
    parser.add_argument("--temperature", type=float, default=0.7)
    parser.add_argument("--width", type=float, default=6.0)
    parser.add_argument("--greedy", action="store_true")
    parser.add_argument("--device", default="cpu")
    parser.add_argument("--keep-duplicates", action="store_true")
    args = parser.parse_args()

    source = args.source.resolve()
    input_paths = [path.resolve() for path in args.inputs]
    sys.path.insert(0, str(source / "pengpt"))
    os.chdir(source / "pengpt")

    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt
    import torch
    from pengpt import SampleParams, load_for_sampling, plot_words, write_paragraph

    if args.device == "cpu":
        torch.set_num_threads(min(4, torch.get_num_threads()))
    model, dataset, config, checkpoint = load_for_sampling(
        str(args.checkpoint.resolve()), args.device
    )
    shapes_only = config.glyph and config.text_drop >= 1

    chars = []
    skipped = []
    seen = set()
    for input_path in input_paths:
        text = input_path.read_text(encoding="utf-8")
        for char in text:
            if "一" <= char <= "鿿" and (not shapes_only or char in dataset.told.shape_rows):
                if args.keep_duplicates or char not in seen:
                    chars.append(char)
                    seen.add(char)
            elif not char.isspace():
                skipped.append(char)

    params = SampleParams(
        temperature=args.temperature,
        do_sample=not args.greedy,
        max_tokens=config.max_seq_length - 1,
        source="",
        n_at_a_time=1,
        burn_in=0,
        seed=args.seed,
        space_width=0.06,
        line_width=args.width,
        line_height=0.34,
        linewidth=1.1,
    )
    words = write_paragraph(model, dataset, " ".join(chars), params)

    figure, axes = plt.subplots(figsize=(12, 8), dpi=150)
    plot_words(axes, words, params, color="k")
    figure.savefig(args.out, bbox_inches="tight")
    plt.close(figure)

    args.meta.write_text(
        json.dumps(
            {
                "model": "PenGPT-Chinese",
                "checkpoint": args.checkpoint.name,
                "seed": args.seed,
                "temperature": args.temperature,
                "greedy": args.greedy,
                "line_width": args.width,
                "glyphs": chars,
                "skipped_non_han": "".join(skipped),
                "layout": "caller-applied line wrap; no native full-page output",
                "torch": str(torch.__version__),
            },
            ensure_ascii=False,
            indent=2,
        )
        + "\n",
        encoding="utf-8",
    )
    print(f"wrote {args.out} chars={len(chars)} skipped={''.join(skipped)!r}")


if __name__ == "__main__":
    main()
