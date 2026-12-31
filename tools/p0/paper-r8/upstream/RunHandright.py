"""Our own caller for the upstream Handright library. It does not modify Handright.

The fixed upstream checkout is inserted before site-packages so this run uses
the repository source. Handright has no file or PDF API; PNG saving and the
optional PDF assembly below are performed by this caller with Pillow.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
from pathlib import Path

from PIL import Image, ImageFont


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


def main() -> int:
    parser = argparse.ArgumentParser(description="Run the fixed Handright source on synthetic text.")
    parser.add_argument("--source", required=True, type=Path, help="fixed Handright checkout")
    parser.add_argument("--font", required=True, type=Path, help="approved TTF file")
    parser.add_argument("--input", required=True, type=Path, help="synthetic UTF-8 text file")
    parser.add_argument("--output", required=True, type=Path, help="new output directory")
    parser.add_argument("--seed", type=int, default=20261231)
    parser.add_argument("--width", type=int, default=1240)
    parser.add_argument("--height", type=int, default=1754)
    parser.add_argument("--font-size", type=int, default=38)
    parser.add_argument("--line-spacing", type=int, default=70)
    parser.add_argument("--left-margin", type=int, default=128)
    parser.add_argument("--right-margin", type=int, default=86)
    parser.add_argument("--top-margin", type=int, default=166)
    parser.add_argument("--bottom-margin", type=int, default=96)
    args = parser.parse_args()

    source = args.source.resolve()
    font_path = args.font.resolve()
    input_path = args.input.resolve()
    output = args.output.resolve()
    if not (source / "handright" / "__init__.py").is_file():
        raise SystemExit("--source is not a Handright checkout")
    if not font_path.is_file():
        raise SystemExit("Approved font file is missing")
    if output.exists():
        raise SystemExit("Refusing to overwrite an existing Handright output directory")

    sys.path.insert(0, str(source))
    import handright

    module_file = Path(handright.__file__).resolve()
    try:
        module_relative = module_file.relative_to(source).as_posix()
    except ValueError as error:
        raise SystemExit("Imported Handright did not come from the fixed checkout") from error

    text = input_path.read_text(encoding="utf-8").rstrip("\r\n")
    background = Image.new("RGB", (args.width, args.height), (255, 254, 250))
    font = ImageFont.truetype(str(font_path), size=args.font_size)
    template = handright.Template(
        background=background,
        font=font,
        line_spacing=args.line_spacing,
        fill=(28, 57, 99),
        left_margin=args.left_margin,
        top_margin=args.top_margin,
        right_margin=args.right_margin,
        bottom_margin=args.bottom_margin,
        word_spacing=0,
    )
    pages = list(handright.handwrite(text, template, seed=args.seed))
    if not pages:
        raise SystemExit("Handright returned no pages")

    pages_dir = output / "pages"
    pages_dir.mkdir(parents=True)
    png_hashes = []
    for index, page in enumerate(pages, start=1):
        path = pages_dir / f"{index:02d}.png"
        page.save(path, format="PNG", dpi=(150, 150))
        png_hashes.append(sha256_file(path))

    pdf_path = output / "pillow-wrapped.pdf"
    pages[0].save(
        pdf_path,
        "PDF",
        save_all=True,
        append_images=pages[1:],
        resolution=150.0,
    )
    metadata = {
        "engine": "Handright",
        "classification": "upstream original source, our caller and Pillow PDF assembly",
        "module_version": handright.__version__,
        "module_file": module_relative,
        "font_file": font_path.name,
        "font_sha256": sha256_file(font_path),
        "input_file": input_path.name,
        "input_sha256": sha256_file(input_path),
        "seed": args.seed,
        "width": args.width,
        "height": args.height,
        "font_size": args.font_size,
        "line_spacing": args.line_spacing,
        "left_margin": args.left_margin,
        "right_margin": args.right_margin,
        "top_margin": args.top_margin,
        "bottom_margin": args.bottom_margin,
        "word_spacing": 0,
        "fill_rgb": [28, 57, 99],
        "background_rgb": [255, 254, 250],
        "page_count": len(pages),
        "png_files": [f"pages/{index:02d}.png" for index in range(1, len(pages) + 1)],
        "png_sha256": png_hashes,
        "png_dpi_metadata": 150,
        "pdf_file": pdf_path.name,
        "pdf_sha256": sha256_file(pdf_path),
        "pdf_kind": "Pillow secondary assembly; Handright 8.2.0 has no native PDF writer",
        "formula_parsing": "none; input is passed through as literal text",
    }
    (output / "run.json").write_text(
        json.dumps(metadata, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    print(
        f"HANDRIGHT_OK module={module_relative} version={handright.__version__} "
        f"pages={len(pages)} size={pages[0].width}x{pages[0].height} mode={pages[0].mode}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
