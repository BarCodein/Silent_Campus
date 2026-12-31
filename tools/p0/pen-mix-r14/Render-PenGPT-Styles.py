"""Re-render the fixed PenGPT trajectories at alternate stroke widths.

No model is loaded here. The same saved trajectories are plotted with the
requested line widths and otherwise identical scale/DPI, making the weight
comparison a rendering change rather than a new handwriting sample.
"""

import argparse
import hashlib
import json
import time
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[3]
RUN = ROOT / "target-round14/C/run-001"


def sha256(path):
    digest = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


def render_line(placed, file, px_per_unit, dpi, linewidth):
    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    nonempty = [points for points in placed if len(points)]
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


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--pengpt-dir", type=Path, default=RUN / "pengpt")
    parser.add_argument("--linewidths", default="1.60,1.80,2.00,2.20,2.40")
    parser.add_argument("--tag", default="trajectory-style")
    args = parser.parse_args()
    directory = args.pengpt_dir.resolve()
    meta = json.loads((directory / "meta.json").read_text(encoding="utf-8"))
    archive = np.load(directory / "trajectories.npz")
    linewidths = [float(value) for value in args.linewidths.split(",") if value.strip()]
    result = {
        "sourceMeta": str((directory / "meta.json").relative_to(ROOT)).replace("\\", "/"),
        "trajectoriesSha256": meta["trajectories"]["sha256"],
        "note": "same saved PenGPT trajectories; only plotted line width changes",
        "pxPerUnit": meta["pxPerUnit"],
        "dpi": meta["dpi"],
        "styles": [],
    }
    started_all = time.perf_counter()
    for linewidth in linewidths:
        folder = directory / "styles" / f"w{linewidth:.2f}"
        folder.mkdir(parents=True, exist_ok=True)
        style = {"linewidth": linewidth, "items": []}
        for item in meta["items"]:
            line = item["line"]
            prefix = f"L{line:02d}"
            stroke_count = item["placedArrays"]
            placed = []
            for index in range(stroke_count):
                xs = archive[f"{prefix}_{index:02d}_x"]
                ys = archive[f"{prefix}_{index:02d}_y"]
                placed.append(np.column_stack([xs, ys]))
            started = time.perf_counter()
            file = folder / f"line-{line:02d}.png"
            width, height = render_line(placed, file, meta["pxPerUnit"], meta["dpi"], linewidth)
            style["items"].append({
                "line": line,
                "text": item["text"],
                "file": str(file.relative_to(ROOT)).replace("\\", "/"),
                "width": width,
                "height": height,
                "sha256": sha256(file),
                "elapsedSeconds": round(time.perf_counter() - started, 3),
            })
        result["styles"].append(style)
    result["totalWallSeconds"] = round(time.perf_counter() - started_all, 3)
    (directory / "styles-meta.json").write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"styles={len(linewidths)} totalWallSeconds={result['totalWallSeconds']:.3f}")


if __name__ == "__main__":
    main()
