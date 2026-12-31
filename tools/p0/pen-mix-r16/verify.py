"""Targeted acceptance checks for a round-16 C render.py output."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import time
import zlib
from html.parser import HTMLParser
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[3]


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


class Links(HTMLParser):
    def __init__(self):
        super().__init__()
        self.refs: list[tuple[str, str, str]] = []

    def handle_starttag(self, tag, attrs):
        for name, value in attrs:
            if name in {"href", "src"} and value is not None:
                self.refs.append((tag, name, value))


def parse_pdf(path: Path) -> tuple[bytes, list[tuple[str, str]], list[tuple[int, int, bytes]]]:
    data = path.read_bytes()
    if not data.startswith(b"%PDF-1.4"):
        raise AssertionError("PDF header is not %PDF-1.4")
    pages = re.findall(rb"/Type /Page\b", data)
    boxes = re.findall(rb"/MediaBox \[0 0 ([0-9.]+) ([0-9.]+)\]", data)
    if len(pages) != len(boxes):
        raise AssertionError("PDF page/MediaBox count mismatch")
    box_list = [(w.decode(), h.decode()) for w, h in boxes]
    for width, height in boxes:
        if abs(float(width) / float(height) - 0.75) > 1e-9:
            raise AssertionError("PDF MediaBox is not 3:4")
    pattern = re.compile(
        rb"/Subtype /Image /Width (\d+) /Height (\d+) /ColorSpace /DeviceRGB "
        rb"/BitsPerComponent 8 /Filter /FlateDecode /Length (\d+) >>\nstream\n")
    streams = []
    for match in pattern.finditer(data):
        width, height, length = (int(match.group(i)) for i in (1, 2, 3))
        start = match.end()
        streams.append((width, height, zlib.decompress(data[start:start + length])))
    if not streams:
        raise AssertionError("PDF has no embedded lossless image streams")
    xref = re.search(rb"startxref\n(\d+)\n%%EOF", data)
    if not xref:
        raise AssertionError("PDF startxref is missing")
    offset = int(xref.group(1))
    if data[offset:offset + 4] != b"xref":
        raise AssertionError("PDF startxref does not point to xref")
    return data, box_list, streams


def main() -> int:
    started = time.perf_counter()
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--input", type=Path)
    parser.add_argument("--base", type=Path)
    parser.add_argument("--log", type=Path)
    parser.add_argument("--expect-pages", type=int, default=2)
    parser.add_argument("--expect-han", type=int)
    parser.add_argument("--expect-formulas", type=int)
    parser.add_argument("--expect-fallbacks", type=int)
    parser.add_argument("--expect-unique-han", type=int)
    args = parser.parse_args()
    out = args.out.resolve()
    manifest = json.loads((out / "manifest.json").read_text(encoding="utf-8"))
    checks: list[str] = []

    def check(condition: bool, message: str) -> None:
        if not condition:
            raise AssertionError(message)
        checks.append(message)

    required = ("engine", "inputSha256", "seed", "pages", "hanCount", "formulaCount",
                "fallbacks", "wallSeconds")
    for key in required:
        check(key in manifest, f"manifest contains required field {key}")
    check(isinstance(manifest["engine"], str) and manifest["engine"], "engine is a non-empty string")
    check(isinstance(manifest["pages"], list) and all(isinstance(item, str) for item in manifest["pages"]),
          "pages is an array of PNG filenames")
    check(manifest["pages"] == [f"page-{index}.png" for index in range(1, len(manifest["pages"]) + 1)],
          "page filenames are continuous and ordered")
    check(isinstance(manifest["fallbacks"], list), "fallbacks is an array")
    check(manifest["wallSeconds"] > 0 and manifest.get("internalWallSeconds", 0) > 0,
          "wallSeconds and internalWallSeconds are positive")
    if args.expect_pages is not None:
        check(len(manifest["pages"]) == args.expect_pages, f"page count is {args.expect_pages}")
    if args.expect_han is not None:
        check(manifest["hanCount"] == args.expect_han, f"hanCount is {args.expect_han}")
    if args.expect_formulas is not None:
        check(manifest["formulaCount"] == args.expect_formulas, f"formulaCount is {args.expect_formulas}")
    if args.expect_fallbacks is not None:
        check(len(manifest["fallbacks"]) == args.expect_fallbacks,
              f"fallbacks count is {args.expect_fallbacks}")
    if args.expect_unique_han is not None:
        check(manifest["uniqueHanCount"] == args.expect_unique_han,
              f"uniqueHanCount is {args.expect_unique_han}")
    if args.input is not None:
        check(manifest["inputSha256"] == sha256_file(args.input.resolve()),
              "manifest inputSha256 matches the input file raw bytes")

    page_images: list[Image.Image] = []
    for page_index, name in enumerate(manifest["pages"], start=1):
        page_path = out / name
        check(page_path.is_file(), f"{name} exists")
        with Image.open(page_path) as image:
            check(image.size == (1536, 2048), f"{name} is 1536x2048")
            check(image.mode == "RGB", f"{name} is opaque RGB")
            rgb = image.convert("RGB")
        check(sha256_file(page_path) == manifest["pageDetails"][page_index - 1]["sha256"],
              f"{name} digest matches manifest")
        check(rgb.getpixel((0, 0)) == (250, 249, 243), f"{name} background is #faf9f3")
        array = np.asarray(rgb)
        ink_pixels = int(((array[:, :, 0] == 38) & (array[:, :, 1] == 57) &
                          (array[:, :, 2] == 74)).sum())
        check(ink_pixels > 1000, f"{name} contains unified #26394a ink")
        page_images.append(rgb)

    rows = [record for page in manifest["pageDetails"] for record in page["records"]]
    text_rows = [row for row in rows if row["kind"] == "text"]
    formula_rows = [row for row in rows if row["kind"] == "formula"]
    check(len(formula_rows) == manifest["formulaCount"], "formula rows match formulaCount")
    check(manifest["hanCount"] == sum(len(row["text"]) for row in text_rows),
          "hanCount equals the sum of rendered Han text rows")
    check(len(manifest["pages"]) == len(manifest["pageDetails"]),
          "pageDetails count matches pages array")
    previous_bottom = -1
    for row in rows:
        if row["orderOnPage"] == 1:
            previous_bottom = -1
        x, y, width, height = row["placed"]
        check(x >= 0 and y >= 0 and x + width <= 1536 and y + height <= 2048,
              f"{row['id']} lies inside its page")
        check(not row["clipped"], f"{row['id']} is not clipped")
        check(y >= previous_bottom, f"{row['id']} does not overlap the previous row")
        previous_bottom = y + height
        check(row["ink"] == "#26394A", f"{row['id']} uses unified ink")
        if row["kind"] == "formula":
            one = out / "zoom" / f"{row['id']}-1x.png"
            two = out / "zoom" / f"{row['id']}-2x.png"
            check(one.is_file() and two.is_file(), f"{row['id']} has 1x/2x close-ups")
            with Image.open(one) as a, Image.open(two) as b:
                check(b.size == (a.width * 2, a.height * 2), f"{row['id']} 2x is twice 1x")
        else:
            check(row["role"] in {"title", "section", "body"}, f"{row['id']} has a supported role")
    check(len(text_rows) >= 1 and len(formula_rows) >= 1, "output contains both text and formulas")
    check(any(row["role"] == "title" for row in text_rows), "output contains an H1 title row")
    check(any(row["role"] == "section" for row in text_rows), "output contains an H2 section row")
    section_rows = [row for row in rows if row["role"] == "section"]
    check(bool(section_rows) and all(row["orderOnPage"] == 1 for row in section_rows),
          "each H2 section heading starts a page")

    postprocessed = [row for row in formula_rows if row.get("postprocess")]
    check(len(postprocessed) == 1 and postprocessed[0]["id"] == "formula-08",
          "the sample matrix is the only post-processed formula")
    matrix = postprocessed[0]
    matrix_final = out / "formulas" / f"{matrix['id']}-final.png"
    matrix_raw = out / "formulas" / f"{matrix['id']}-raw.png"
    check(matrix_final.is_file() and matrix_raw.is_file(), "matrix raw and repaired layers are preserved")
    with Image.open(matrix_final) as image:
        alpha = image.convert("RGBA").getchannel("A")
        check(image.width > 152 and image.height > 156, "matrix repaired layer is larger than upstream")
        left_ink = alpha.crop((0, 0, 36, image.height)).getbbox() is not None
        right_ink = alpha.crop((image.width - 36, 0, image.width, image.height)).getbbox() is not None
        check(left_ink and right_ink, "tall left/right matrix parentheses are present")
    check((out / "zoom" / f"{matrix['id']}-upstream-1x.png").is_file() and
          (out / "zoom" / f"{matrix['id']}-upstream-2x.png").is_file(),
          "upstream matrix close-ups are retained")
    case_rows = [row for row in formula_rows if row.get("structure", {}).get("cases")]
    check(len(case_rows) >= 1, "piecewise case formula is present")
    for row in case_rows:
        check((out / "zoom" / f"{row['id']}-conditions-3x.png").is_file(),
              f"{row['id']} has a 3x conditions close-up")

    pdf_data, boxes, streams = parse_pdf(out / "document.pdf")
    check(manifest["pdf"]["sha256"] == sha256_file(out / "document.pdf"), "PDF digest matches manifest")
    check(len(boxes) == len(page_images), "PDF page count matches PNG pages")
    check(all(abs(float(w) / float(h) - 0.75) < 1e-9 for w, h in boxes),
          "all PDF MediaBoxes are 3:4")
    check(len(streams) == len(page_images), "PDF has one lossless embedded image per page")
    for index, (width, height, raw) in enumerate(streams):
        check((width, height) == (1536, 2048), f"PDF page {index + 1} image is 1536x2048")
        check(raw == page_images[index].tobytes(),
              f"PDF page {index + 1} pixels are lossless and identical to the PNG")
    check(b"/Im1 Do" in pdf_data and (len(page_images) < 2 or b"/Im2 Do" in pdf_data),
          "PDF content streams draw the embedded page images")

    preview_path = out / "preview" / "index.html"
    check(preview_path.is_file(), "offline preview exists")
    preview_text = preview_path.read_text(encoding="utf-8")
    check("http://" not in preview_text and "https://" not in preview_text,
          "preview contains no remote URLs")
    preview_parser = Links()
    preview_parser.feed(preview_text)
    local = 0
    for _, _, value in preview_parser.refs:
        if value.startswith(("http:", "https:", "//")):
            raise AssertionError(f"preview has remote reference: {value}")
        if value.startswith("#"):
            continue
        local += 1
        check((preview_path.parent / value).resolve().is_file(),
              f"preview reference resolves: {value}")
    check(local >= 20, "preview exposes pages, PDF, zooms and manifest")
    check((out / "glyphs-out" / "meta.json").is_file() and
          (out / "glyphs-out" / "trajectories.npz").is_file(),
          "glyph provider meta and trajectories are retained")

    if args.base is not None:
        base = json.loads((args.base.resolve() / "manifest.json").read_text(encoding="utf-8"))
        check(len(base["pages"]) == len(manifest["pages"]), "base and edit have the same page count")
        check(base["pageDetails"][0]["sha256"] == manifest["pageDetails"][0]["sha256"],
              "edit keeps the first page byte-identical")
        if len(manifest["pages"]) >= 2:
            check(base["pageDetails"][1]["sha256"] != manifest["pageDetails"][1]["sha256"],
                  "edit changes the second page")
        check(base["hanCount"] == manifest["hanCount"], "edit preserves Han character count")
        check(base["formulaCount"] == manifest["formulaCount"], "edit preserves formula count")

    result = {
        "out": str(out.relative_to(ROOT)).replace("\\", "/") if out.is_relative_to(ROOT) else str(out),
        "checks": len(checks),
        "localPreviewReferences": local,
        "hanCount": manifest["hanCount"],
        "uniqueHanCount": manifest["uniqueHanCount"],
        "formulaCount": manifest["formulaCount"],
        "pageSha256": [page["sha256"] for page in manifest["pageDetails"]],
        "pdfSha256": manifest["pdf"]["sha256"],
        "provider": manifest["glyphProvider"].get("apiVersion"),
        "wallSeconds": manifest["wallSeconds"],
        "wallSecondsMeasured": round(time.perf_counter() - started, 3),
    }
    log_path = args.log or (out / "logs" / "verify.json")
    log_path.parent.mkdir(parents=True, exist_ok=True)
    log_path.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"VERIFY_OK checks={len(checks)} localRefs={local} pages={len(page_images)} "
          f"han={manifest['hanCount']} formulas={manifest['formulaCount']} "
          f"wallSeconds={result['wallSeconds']} log={log_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
