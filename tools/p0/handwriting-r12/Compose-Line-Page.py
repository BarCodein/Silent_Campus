"""Stack already-rendered line strips without resizing glyphs.

This is an explicitly manual page layout for the experiment. It must not be
presented as a native model full-page result.
"""

import argparse
from pathlib import Path

from PIL import Image


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--margin", type=int, default=70)
    parser.add_argument("--gap", type=int, default=42)
    parser.add_argument("lines", type=Path, nargs="+")
    args = parser.parse_args()

    images = []
    for path in args.lines:
        image = Image.open(path).convert("RGB")
        images.append(image)
    width = max(image.width for image in images) + args.margin * 2
    height = sum(image.height for image in images) + args.gap * (len(images) - 1) + args.margin * 2
    page = Image.new("RGB", (width, height), "white")
    y = args.margin
    for image in images:
        page.paste(image, (args.margin, y))
        y += image.height + args.gap
    args.out.parent.mkdir(parents=True, exist_ok=True)
    page.save(args.out, format="PNG")
    print(f"{args.out} {width}x{height} lines={len(images)}")


if __name__ == "__main__":
    main()
