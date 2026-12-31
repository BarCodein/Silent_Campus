"""Independent PDF readback and upstream comparison sheets for one round-eight run.

This is our own audit helper, not project code and not part of the no-argument
offline Java test. It needs an isolated Python environment with Pillow, numpy
and PyMuPDF. PyMuPDF is used only as a read-only verification tool.
"""

from __future__ import annotations

import argparse
import csv
import hashlib
import json
from pathlib import Path

import numpy as np
import pymupdf
from PIL import Image, ImageDraw, ImageFont


ENGINES = [
    ("handwriting-engine", "handwriting-engine (original)"),
    ("Handright", "Handright (original + caller)"),
    ("Md2Handwriting", "Md2Handwriting (original; assets removed)"),
]
CASES = ["body", "formula"]
CROP = (40, 40, 40 + 1110, 40 + 1480)  # x, y, right, bottom; exact 3:4
BACKGROUND = (0xF2, 0xF4, 0xF6)
TEXT = (0x20, 0x33, 0x4A)


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


def pngs_under(directory: Path) -> list[Path]:
    return sorted(directory.rglob("*.png"))


def paired_pngs(pdf: Path, run: Path) -> list[Path]:
    """Find the PNG pages corresponding to a Java, self-built or upstream PDF."""
    if pdf == run / "c84" / "pages.pdf":
        order = ["no-bank", "partial", "bad-only", "same-seed", "other-seed"]
        return [run / "c84" / "pages" / f"{name}.png" for name in order]
    for ancestor in (pdf.parent, *pdf.parent.parents):
        png_dir = ancestor / "png"
        if png_dir.is_dir():
            found = pngs_under(png_dir)
            if found:
                return found
        if ancestor == run:
            break
    for ancestor in (pdf.parent, *pdf.parent.parents):
        pages_dir = ancestor / "pages"
        if pages_dir.is_dir():
            found = sorted(pages_dir.glob("*.png"))
            if found:
                return found
        if ancestor == run:
            break
    found = sorted(pdf.parent.glob("*.png"))
    if found:
        return found
    raise FileNotFoundError(f"No PNG pages found for {pdf}")


def render_pdf_page(document, index: int, target_size):
    page = document[index]
    if target_size is None:
        matrix = pymupdf.Matrix(150.0 / 72.0, 150.0 / 72.0)
    else:
        width, height = target_size
        matrix = pymupdf.Matrix(width / page.rect.width, height / page.rect.height)
    pixmap = page.get_pixmap(matrix=matrix, alpha=False)
    image = Image.frombytes("RGB", (pixmap.width, pixmap.height), pixmap.samples)
    return page.rect.width, page.rect.height, image


def audit_pdfs(run: Path) -> tuple[int, int, bool, bool]:
    audit_dir = run / "audit"
    audit_dir.mkdir(exist_ok=True)
    rows = []
    pdfs = sorted(run.rglob("*.pdf"))
    all_counts = True
    all_sizes = True
    version = getattr(pymupdf, "__version__", "unknown")
    for pdf in pdfs:
        pngs = paired_pngs(pdf, run)
        with pymupdf.open(pdf) as document:
            count_matches = document.page_count == len(pngs)
            all_counts &= count_matches
            pdf_hash = sha256_file(pdf)
            for index in range(document.page_count):
                png = pngs[index] if index < len(pngs) else None
                if png is None:
                    width_pt, height_pt, rendered = render_pdf_page(document, index, None)
                    rows.append(
                        {
                            "pdf": pdf.relative_to(run).as_posix(),
                            "pdf_sha256": pdf_hash,
                            "reader": "PyMuPDF",
                            "reader_version": version,
                            "pages": document.page_count,
                            "pdf_width_pt": f"{width_pt:.6f}",
                            "pdf_height_pt": f"{height_pt:.6f}",
                            "page": index + 1,
                            "render_width": rendered.width,
                            "render_height": rendered.height,
                            "png": "",
                            "png_width": "",
                            "png_height": "",
                            "page_count_matches_png": count_matches,
                            "size_matches": False,
                            "pixel_exact": False,
                            "mean_abs_diff": "",
                            "max_abs_diff": "",
                            "diff_pixel_fraction": "",
                        }
                    )
                    continue
                with Image.open(png) as opened:
                    png_image = opened.convert("RGB")
                width_pt, height_pt, rendered = render_pdf_page(
                    document, index, (png_image.width, png_image.height)
                )
                size_matches = rendered.size == png_image.size
                all_sizes &= size_matches
                if size_matches:
                    difference = np.abs(
                        np.asarray(rendered, dtype=np.int16)
                        - np.asarray(png_image, dtype=np.int16)
                    )
                    mean_abs = float(difference.mean())
                    max_abs = int(difference.max())
                    diff_fraction = float((difference.max(axis=2) > 0).mean())
                    exact = max_abs == 0
                else:
                    mean_abs = None
                    max_abs = None
                    diff_fraction = None
                    exact = False
                rows.append(
                    {
                        "pdf": pdf.relative_to(run).as_posix(),
                        "pdf_sha256": pdf_hash,
                        "reader": "PyMuPDF",
                        "reader_version": version,
                        "pages": document.page_count,
                        "pdf_width_pt": f"{width_pt:.6f}",
                        "pdf_height_pt": f"{height_pt:.6f}",
                        "page": index + 1,
                        "render_width": rendered.width,
                        "render_height": rendered.height,
                        "png": png.relative_to(run).as_posix(),
                        "png_width": png_image.width,
                        "png_height": png_image.height,
                        "page_count_matches_png": count_matches,
                        "size_matches": size_matches,
                        "pixel_exact": exact,
                        "mean_abs_diff": "" if mean_abs is None else f"{mean_abs:.8f}",
                        "max_abs_diff": "" if max_abs is None else max_abs,
                        "diff_pixel_fraction": ""
                        if diff_fraction is None
                        else f"{diff_fraction:.8f}",
                    }
                )
    fieldnames = [
        "pdf",
        "pdf_sha256",
        "reader",
        "reader_version",
        "pages",
        "pdf_width_pt",
        "pdf_height_pt",
        "page",
        "render_width",
        "render_height",
        "png",
        "png_width",
        "png_height",
        "page_count_matches_png",
        "size_matches",
        "pixel_exact",
        "mean_abs_diff",
        "max_abs_diff",
        "diff_pixel_fraction",
    ]
    with (audit_dir / "pdf-readback.tsv").open("w", encoding="utf-8", newline="") as target:
        writer = csv.DictWriter(target, fieldnames=fieldnames, delimiter="\t")
        writer.writeheader()
        writer.writerows(rows)
    summary = [
        f"reader: PyMuPDF {version} (independent read-only tool, not a project dependency)",
        f"pdfs: {len(pdfs)}",
        f"page_rows: {len(rows)}",
        f"all_page_counts_match_png: {str(all_counts).lower()}",
        f"all_render_sizes_match_png: {str(all_sizes).lower()}",
        f"all_pages_pixel_exact_after_rasterization: "
        f"{str(all(r['pixel_exact'] for r in rows)).lower()}",
        "rasterization: matrix chosen per page so the raster matches its paired PNG pixel dimensions "
        "(the JPEG-encoded upstream PDFs can still differ from their lossless PNG sources)",
        "note: Java PDFs are additionally checked pixel-exactly by the project's own image-only PDF parser. "
        "MuPDF at a literal 150 DPI rounds the Java A4 MediaBox to 1241 pixels wide; this audit "
        "uses the embedded image's 1240x1754 target instead of reporting that rounding as a size failure.",
    ]
    (audit_dir / "pdf-readback-summary.txt").write_text(
        "\n".join(summary) + "\n", encoding="utf-8"
    )
    print(
        f"AUDIT_PDF pdfs={len(pdfs)} pages={len(rows)} counts={all_counts} sizes={all_sizes} "
        f"pixel_exact={all(r['pixel_exact'] for r in rows)}"
    )
    return len(pdfs), len(rows), all_counts, all_sizes


def load_font(size: int, bold: bool = False):
    names = ["segoeuib.ttf", "segoeui.ttf", "arialbd.ttf", "arial.ttf"]
    for name in names:
        try:
            return ImageFont.truetype(name, size)
        except OSError:
            continue
    try:
        return ImageFont.load_default(size=size)
    except TypeError:
        return ImageFont.load_default()


def contact_sheet(title: str, panels, columns: int) -> Image.Image:
    cell_width = max(image.width for _, image in panels)
    cell_height = max(image.height for _, image in panels)
    label_height = 30
    gap = 18
    margin = 24
    rows = (len(panels) + columns - 1) // columns
    width = margin * 2 + columns * cell_width + (columns - 1) * gap
    height = margin * 2 + 42 + rows * (label_height + cell_height + gap) - gap
    sheet = Image.new("RGB", (width, height), BACKGROUND)
    draw = ImageDraw.Draw(sheet)
    title_font = load_font(19, bold=True)
    label_font = load_font(15, bold=True)
    draw.text((margin, margin - 2), title, fill=TEXT, font=title_font)
    for index, (label, image) in enumerate(panels):
        column = index % columns
        row = index // columns
        x = margin + column * (cell_width + gap)
        y = margin + 42 + row * (label_height + cell_height + gap)
        draw.text((x + 1, y + 1), label, fill=TEXT, font=label_font)
        panel_x = x + (cell_width - image.width) // 2
        sheet.paste(image, (panel_x, y + label_height))
    return sheet


def upstream_sheets(run: Path) -> None:
    upstream = run / "upstream"
    sources = []
    for case in CASES:
        short_panels = []
        overview_panels = []
        for engine, label in ENGINES:
            case_dir = upstream / engine / case
            pngs = pngs_under(case_dir)
            if not pngs:
                raise FileNotFoundError(f"No PNG pages for upstream {engine}/{case}")
            png = pngs[0]
            with Image.open(png) as opened:
                page = opened.convert("RGB")
            if page.size != (1240, 1754):
                raise ValueError(f"Unexpected upstream page size {page.size}: {png}")
            crop = page.crop(CROP).resize((444, 592), Image.Resampling.BICUBIC)
            short_panels.append((label, crop))
            overview_panels.append(
                (label, page.resize((298, 421), Image.Resampling.BICUBIC))
            )
            sources.append(
                {
                    "engine": engine,
                    "case": case,
                    "png": png.relative_to(run).as_posix(),
                    "sha256": sha256_file(png),
                }
            )
        contact_sheet(
            f"Round-eight upstream {case} - same 3:4 region (uniform scale)",
            short_panels,
            3,
        ).save(upstream / f"compare-{case}-3x4.png")
        contact_sheet(
            f"Round-eight upstream {case} - first pages", overview_panels, 3
        ).save(upstream / f"overview-{case}.png")
    with (upstream / "visual-sources.tsv").open("w", encoding="utf-8", newline="") as target:
        writer = csv.DictWriter(
            target, fieldnames=["engine", "case", "png", "sha256"], delimiter="\t"
        )
        writer.writeheader()
        writer.writerows(sources)
    print(f"AUDIT_SHEETS cases={len(CASES)} engines={len(ENGINES)}")


def main() -> int:
    parser = argparse.ArgumentParser(description="Audit a round-eight run directory.")
    parser.add_argument("--run", required=True, type=Path, help="target-round8/C/runs/run-NNN")
    args = parser.parse_args()
    run = args.run.resolve()
    if not (run / "upstream").is_dir():
        raise SystemExit("The run has no upstream directory")
    audit_pdfs(run)
    upstream_sheets(run)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
