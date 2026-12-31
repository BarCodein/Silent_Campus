"""Targeted acceptance checks for the round-fifteen C export."""

import argparse
import importlib.util
import json
import re
import time
import zlib
from html.parser import HTMLParser
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[3]
DEFAULT_EXPORT = ROOT / "target-round15/C/run-001/export"
FIXTURE = ROOT / "docs/agents/round15/FIXTURE.md"
FIXTURE_LINES = [
    "简谐运动",
    "质点沿水平直线振动",
    "经过平衡位置时速率最大",
    "加速度方向与位移方向相反",
    "周期由质量和劲度系数决定",
    "计算与检验",
    "先化简分式再考虑自变量的范围",
    "速度对时间的积分等于位移的变化量",
    "不同质量可以写成对角矩阵",
    "最后检查分段函数在零点处的取值",
]
EXPECTED_FORMULA_ORDER = [
    "x-of-t", "amplitude", "v-max", "acceleration", "period",
    "nested-fraction", "definite-integral", "matrix", "piecewise",
]
EXPECTED_AFTER = {
    "x-of-t": 2, "amplitude": 2, "v-max": 3, "acceleration": 4, "period": 5,
    "nested-fraction": 7, "definite-integral": 8, "matrix": 9, "piecewise": 10,
}


def sha256(path):
    import hashlib
    digest = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


def load_export_module():
    path = ROOT / "tools/p0/pen-mix-r15/Export-PenMix.py"
    spec = importlib.util.spec_from_file_location("export_pen_mix_r15", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class Links(HTMLParser):
    def __init__(self):
        super().__init__()
        self.refs = []

    def handle_starttag(self, tag, attrs):
        for name, value in attrs:
            if name in {"href", "src"} and value is not None:
                self.refs.append((tag, name, value))


def parse_pdf(path):
    data = Path(path).read_bytes()
    if not data.startswith(b"%PDF-1.4"):
        raise AssertionError("PDF header is not %PDF-1.4")
    page_objects = re.findall(rb"/Type /Page\b", data)
    if len(page_objects) != 2:
        raise AssertionError(f"expected 2 page objects, found {len(page_objects)}")
    boxes = re.findall(rb"/MediaBox \[0 0 ([0-9.]+) ([0-9.]+)\]", data)
    if len(boxes) != 2:
        raise AssertionError(f"expected 2 MediaBox entries, found {len(boxes)}")
    for width, height in boxes:
        if abs(float(width) / float(height) - 0.75) > 1e-9:
            raise AssertionError("PDF MediaBox is not 3:4")
    stream_pattern = re.compile(
        rb"/Subtype /Image /Width (\d+) /Height (\d+) /ColorSpace /DeviceRGB "
        rb"/BitsPerComponent 8 /Filter /FlateDecode /Length (\d+) >>\nstream\n")
    streams = []
    for match in stream_pattern.finditer(data):
        width, height, length = (int(match.group(i)) for i in (1, 2, 3))
        start = match.end()
        payload = data[start:start + length]
        streams.append((width, height, zlib.decompress(payload)))
    if len(streams) != 2:
        raise AssertionError(f"expected 2 embedded image streams, found {len(streams)}")
    xref_match = re.search(rb"startxref\n(\d+)\n%%EOF", data)
    if not xref_match:
        raise AssertionError("PDF startxref/trailer is missing")
    xref = int(xref_match.group(1))
    if data[xref:xref + 4] != b"xref":
        raise AssertionError("PDF startxref does not point at xref")
    return data, boxes, streams


def main():
    started = time.perf_counter()
    parser = argparse.ArgumentParser()
    parser.add_argument("--export-dir", type=Path, default=DEFAULT_EXPORT)
    args = parser.parse_args()
    export_dir = args.export_dir.resolve()
    manifest = json.loads((export_dir / "manifest.json").read_text(encoding="utf-8"))
    metrics = json.loads((export_dir / "metrics.json").read_text(encoding="utf-8"))
    checks = []

    def check(condition, message):
        if not condition:
            raise AssertionError(message)
        checks.append(message)

    module = load_export_module()
    check(sha256(ROOT / "tools/p0/pen-mix-r15/inputs/unified-formulas.json") ==
          sha256(ROOT / "tools/p0/formula-r13/inputs/unified-formulas.json"),
          "round-fifteen formula JSON is byte-identical to the shared nine-formula input")
    check(manifest["inventory"] == {
        "chineseLines": 10, "formulaInstances": 9, "uniqueFormulaIds": 9, "pages": 2,
        "formulaIds": EXPECTED_FORMULA_ORDER,
    }, "inventory records ten lines, nine unique formulas and two pages in fixture insertion order")
    check(manifest["provenance"]["manuscript"]["sha256"] ==
          sha256(ROOT / "tools/p0/pen-mix-r15/inputs/manuscript.md"),
          "manifest records the manuscript digest")

    fixture_text = FIXTURE.read_text(encoding="utf-8")
    fixture_block = re.search(r"~~~text\n(.*?)\n~~~", fixture_text, re.S)
    check(bool(fixture_block), "fixture ten-line block was found")
    check(fixture_block.group(1).splitlines() == FIXTURE_LINES, "fixture block matches the fixed ten lines")
    manuscript_text, expanded = module.parse_manuscript(
        ROOT / "tools/p0/pen-mix-r15/inputs/manuscript.md")
    zh_items = [item for item in expanded if item["kind"] == "zh"]
    check([item["text"] for item in zh_items] == FIXTURE_LINES,
          "manuscript Chinese lines equal the fixture in order")
    check(zh_items[0]["role"] == "title" and zh_items[5]["role"] == "section",
          "line 1 is the title and line 6 starts section two")
    check([item["id"] for item in expanded if item["kind"] == "formula"] ==
          EXPECTED_FORMULA_ORDER, "manuscript expands nine formulas in the fixture insertion order")
    check(all(item["afterZh"] == EXPECTED_AFTER[item["id"]] for item in expanded
              if item["kind"] == "formula"), "every formula is inserted after its required Chinese line")

    rows = [row for page in manifest["pages"] for row in page["records"]]
    check(len(rows) == 19 and [row["order"] for row in rows] == list(range(1, 20)),
          "manifest lists all 19 content rows in order")
    check([row["id"] for row in rows] == [
        "zh-1", "zh-2", "x-of-t", "amplitude", "zh-3", "v-max", "zh-4",
        "acceleration", "zh-5", "period", "zh-6", "zh-7", "nested-fraction",
        "zh-8", "definite-integral", "zh-9", "matrix", "zh-10", "piecewise"],
        "page flow follows Chinese lines and formula insertions exactly")
    check([row["id"] for row in manifest["pages"][0]["records"]] == [
        "zh-1", "zh-2", "x-of-t", "amplitude", "zh-3", "v-max", "zh-4",
        "acceleration", "zh-5", "period"], "page one has ten rows in expected order")
    check([row["id"] for row in manifest["pages"][1]["records"]] == [
        "zh-6", "zh-7", "nested-fraction", "zh-8", "definite-integral", "zh-9",
        "matrix", "zh-10", "piecewise"], "page two has nine rows in expected order")
    check(zh_items[0]["role"] == rows[0]["role"] == "title" and
          rows[10]["role"] == "section", "title and section roles are preserved in the manifest")
    check(metrics["rowCount"] == 19, "metrics row count is 19")

    page_files = [export_dir / f"page-{n}.png" for n in (1, 2)]
    page_images = []
    for page_number, page_file in enumerate(page_files, start=1):
        with Image.open(page_file) as image:
            check(image.size == (1536, 2048), f"page {page_number} PNG is 1536x2048")
            check(image.mode == "RGB", f"page {page_number} PNG is opaque RGB")
            rgb_image = image.convert("RGB")
            page_images.append(rgb_image)
            pixels = np.asarray(rgb_image)
        check(sha256(page_file) == manifest["pages"][page_number - 1]["sha256"],
              f"page {page_number} digest matches manifest")
        check(tuple(pixels[0, 0]) == (250, 249, 243),
              f"page {page_number} background is #faf9f3")
        ink_pixels = int(((pixels[:, :, 0] == 38) & (pixels[:, :, 1] == 57) &
                          (pixels[:, :, 2] == 74)).sum())
        check(ink_pixels > 1000, f"page {page_number} contains the unified #26394a ink")

    previous_bottom = -1
    for row in rows:
        if row["orderOnPage"] == 1:
            previous_bottom = -1
        x, y, width, height = row["placed"]
        check(x >= 0 and y >= 0 and x + width <= 1536 and y + height <= 2048,
              f"{row['id']} is fully inside its page")
        check(not row["clipped"] and not row["overflow"] and row["fallback"] == "none",
              f"{row['id']} has no clipping, overflow or fallback")
        check(row["widthScaleApplied"] == 1.0, f"{row['id']} keeps its planned scale")
        check(y >= previous_bottom, f"{row['id']} does not overlap the previous row box")
        previous_bottom = y + height
        check(row["placed"][2:] == row["placedSize"], f"{row['id']} placed size matches layer size")
        check(row["width"]["samples"] > 0, f"{row['id']} has measured ink widths")
        check(row["ink"] == "#26394A", f"{row['id']} uses the unified ink colour")
        if row["kind"] == "formula":
            if row["id"] != "matrix":
                check(row.get("postprocess") is None, f"{row['id']} has no post-processing")
            check((export_dir / "zoom" / f"{row['id']}-1x.png").is_file() and
                  (export_dir / "zoom" / f"{row['id']}-2x.png").is_file(),
                  f"{row['id']} has 1x and 2x close-ups")

    check(metrics["inkWidth"]["zh"]["medianPx"] == 4.0 and
          metrics["inkWidth"]["formula"]["medianPx"] == 4.0,
          "pooled final-page median ink width is 4.0 px for both Chinese and formulas")
    check(metrics["widthScaleApplied"] == {} and metrics["clippedRows"] == {} and
          metrics["fallbacks"] == {}, "no width scaling, clipping or fallback was needed")
    check(metrics["postprocess"] == [{"id": "matrix", "actions": ["outer-parentheses"]}],
          "only the matrix has an explicitly recorded export-layer repair")

    matrix = next(row for row in rows if row["id"] == "matrix")
    matrix_fix = manifest["provenance"]["formulaRender"]["matrixRepair"]
    check(matrix.get("postprocess") == ["outer-parentheses"] and
          matrix.get("upstreamMissingStructure") == ["outer parentheses"],
          "matrix records upstream missing outer parentheses and export-layer repair")
    fixed_path = export_dir / "formula-fixed/matrix.png"
    check(fixed_path.is_file() and
          matrix_fix["fixedSha256"] == sha256(fixed_path) and
          matrix_fix["upstreamSha256"] == sha256(ROOT / "target-round15/C/run-001/formulas/matrix.png"),
          "matrix upstream and repaired images are preserved with matching digests")
    with Image.open(fixed_path) as fixed_image:
        fixed_alpha = np.asarray(fixed_image.convert("RGBA").getchannel("A"))
    check(matrix["placed"][2:] == [fixed_alpha.shape[1], fixed_alpha.shape[0]] and
          fixed_alpha.shape[1] > matrix["upstreamSize"][0] and
          fixed_alpha.shape[0] > matrix["upstreamSize"][1],
          "repaired matrix is larger than the upstream matrix")
    left_ink = (fixed_alpha[:, :36] >= 128).any(axis=1)
    right_ink = (fixed_alpha[:, -36:] >= 128).any(axis=1)
    check(int(left_ink.sum()) > fixed_alpha.shape[0] // 2 and
          int(right_ink.sum()) > fixed_alpha.shape[0] // 2,
          "both tall outer parentheses are present in the repaired matrix")
    check((export_dir / "zoom/matrix-upstream-1x.png").is_file() and
          (export_dir / "zoom/matrix-upstream-2x.png").is_file(),
          "upstream matrix close-ups are retained for comparison")

    zoom_files = sorted(path.name for path in (export_dir / "zoom").glob("*.png"))
    check(zoom_files == sorted(manifest["zoom"]["files"]), "zoom file list matches manifest")
    check(len(zoom_files) == 20, "twenty zoom images: nine formulas x 2 scales plus two upstream matrix scales")
    for formula_id in EXPECTED_FORMULA_ORDER:
        for scale in (1, 2):
            path = export_dir / "zoom" / f"{formula_id}-{scale}x.png"
            with Image.open(path) as zoom:
                check(zoom.mode == "RGB", f"{formula_id}-{scale}x is opaque RGB")
        with Image.open(export_dir / "zoom" / f"{formula_id}-1x.png") as one, \
                Image.open(export_dir / "zoom" / f"{formula_id}-2x.png") as two:
            check(two.size == (one.width * 2, one.height * 2),
                  f"{formula_id} 2x image is exactly twice its 1x crop")

    formula_meta = json.loads((ROOT / "target-round15/C/run-001/formulas/meta.json").read_text(encoding="utf-8"))
    check(formula_meta["settings"]["formula_scale"] == 0.86 and
          formula_meta["settings"]["formula_stroke_width"] == 0.6 and
          formula_meta["settings"]["math_symbol_bold_strength"] == 0.0 and
          formula_meta["settings"]["formula_opacity"] == 100.0,
          "formula renderer uses round-14 sample C settings")
    formula_items = {item["id"]: item for item in formula_meta["items"]}
    check(set(formula_items) == set(EXPECTED_FORMULA_ORDER) and
          all(sha256(ROOT / "target-round15/C/run-001/formulas" / f"{fid}.png") ==
              formula_items[fid]["sha256"] for fid in EXPECTED_FORMULA_ORDER),
          "all nine source formula images match their renderer metadata digests")
    check(manifest["provenance"]["formulaInput"]["sameAsShared"] is True,
          "formula input is identical to the shared input")
    check(manifest["provenance"]["formulaRender"]["sourceCommit"] ==
          "d6a2260e494faa0d9f9d00eef690ac4268c7e5a0",
          "formula renderer commit is recorded")

    glyphs = manifest["provenance"]["glyphs"]
    if glyphs["mode"] == "independent-r14-plus-r15-tail":
        r14 = glyphs["round14"]
        r15 = glyphs["round15Tail"]
        check(all(sha256(ROOT / f"target-round14/C/run-001/pengpt/line-{n:02d}.png") ==
                  r14["legacyRawLineSha256"][f"zh-{n}"] for n in range(1, 6)),
              "round-14 legacy raw line images still match recorded baseline digests")
        check(sha256(ROOT / "target-round14/C/run-001/pengpt/trajectories.npz") ==
              r14["trajectoriesSha256"], "round-14 trajectory archive digest is unchanged")
        check(all(sha256(ROOT / f"target-round15/C/run-001/pengpt-tail/line-{n - 5:02d}.png") ==
                  r15["legacyRawLineSha256"][f"zh-{n}"] for n in range(6, 11)),
              "round-15 legacy raw tail line images match recorded baseline digests")
        tail_meta = json.loads((ROOT / "target-round15/C/run-001/pengpt-tail/meta.json").read_text(encoding="utf-8"))
        check(sha256(ROOT / "target-round15/C/run-001/pengpt-tail/trajectories.npz") ==
              r15["trajectoriesSha256"], "round-15 tail trajectory archive digest is unchanged")
        check(sha256(ROOT / "target-round15/C/run-001/pengpt-tail/meta.json") ==
              r15["metaSha256"], "round-15 tail metadata digest is unchanged")
        check(sum(len(item["chars"]) for item in tail_meta["items"]) == 62 and
              all(not item["skipped"] for item in tail_meta["items"]) and
              all(item["wordsReturned"] == len(item["chars"]) for item in tail_meta["items"]),
              "round-15 tail meta records 62 generated characters with no skipped glyphs")
        check(r15["totalWallSeconds"] is not None and r15["totalWallSeconds"] > 0,
              "round-15 tail generation time is recorded")
        for directory, meta_name, items_name in (
                (ROOT / "target-round14/C/run-001/pengpt", "meta.json", "items"),
                (ROOT / "target-round15/C/run-001/pengpt-tail", "meta.json", "items")):
            meta = json.loads((directory / meta_name).read_text(encoding="utf-8"))
            archive = np.load(directory / "trajectories.npz", allow_pickle=False)
            module.validate_trajectory_archive(meta, archive, meta[items_name])
            checks.append(f"trajectory archive {directory.name} follows the float32 paired-array contract")
    else:
        check(glyphs["mode"] == "d-ready-api", "glyph provenance mode is recognized")
        directory = ROOT / glyphs["directory"]
        meta = json.loads((directory / "meta.json").read_text(encoding="utf-8"))
        archive = np.load(directory / "trajectories.npz", allow_pickle=False)
        module.validate_trajectory_archive(meta, archive, meta["items"])
        checks.append("D cache trajectory archive follows the float32 paired-array contract")
    check(glyphs.get("penUpSplit") is True, "glyph renderer splits explicit pen-up duplicate points")
    check(len(glyphs["renderedLines"]) == 10 and
          all(sha256(ROOT / line["file"]) == line["sha256"] for line in glyphs["renderedLines"]),
          "all ten final line renders match recorded digests")
    rendered_by_line = {int(line["line"]): line for line in glyphs["renderedLines"]}
    for row in rows:
        if row["kind"] == "zh":
            line = rendered_by_line[int(row["id"].split("-")[1])]
            check(row["source"] == line["file"] and row["sourceSha256"] == line["sha256"],
                  f"{row['id']} uses its declared pen-up-split rendered line")

    pdf_data, boxes, streams = parse_pdf(export_dir / "document.pdf")
    check(manifest["pdf"]["sha256"] == sha256(export_dir / "document.pdf"),
          "PDF digest matches manifest")
    check(len(boxes) == 2 and all(abs(float(w) / float(h) - 0.75) < 1e-9 for w, h in boxes),
          "PDF has two 3:4 MediaBoxes")
    check([(w, h) for w, h, _ in streams] == [(1536, 2048), (1536, 2048)],
          "both PDF images are 1536x2048 with no resampling")
    for page_number, (_, _, raw) in enumerate(streams, start=1):
        check(raw == page_images[page_number - 1].tobytes(),
              f"PDF page {page_number} pixel stream is lossless and identical to the PNG")
    check(b"/Im1 Do" in pdf_data and b"/Im2 Do" in pdf_data and
          pdf_data.count(b" cm ") >= 2, "each PDF page draws its image over the full page")
    check(metrics["pdf"]["pages"] == 2 and metrics["pdf"]["mediaBoxPt"] == [0, 0, 1152, 1536],
          "metrics record two 1152x1536 pt PDF pages")

    preview_path = export_dir / "preview/index.html"
    check(preview_path.is_file(), "offline preview HTML exists")
    preview_text = preview_path.read_text(encoding="utf-8")
    check("http://" not in preview_text and "https://" not in preview_text,
          "preview contains no remote URLs")
    preview_parser = Links()
    preview_parser.feed(preview_text)
    local = 0
    for tag, attribute, value in preview_parser.refs:
        check(not value.startswith(("http:", "https:", "//")), f"preview reference is local: {value}")
        if value.startswith("#"):
            continue
        local += 1
        check((preview_path.parent / value).resolve().is_file(),
              f"preview local reference resolves: {value}")
    check(local >= 25, "preview exposes pages, PDF and formula close-ups")
    build_meta = json.loads((preview_path.parent / "build-meta.json").read_text(encoding="utf-8"))
    check(build_meta["htmlSha256"] == sha256(preview_path), "preview digest matches build metadata")
    check(build_meta["localOnly"] is True, "preview build is marked local-only")
    check(metrics["exportWallSeconds"] > 0 and
          metrics["exportWallSeconds"] < 60, "export wall time is recorded and plausible")

    result = {
        "schema": "pen-mix-r15/verify-1",
        "exportDir": str(export_dir.relative_to(ROOT)).replace("\\", "/"),
        "checks": len(checks),
        "localPreviewReferences": local,
        "glyphMode": glyphs["mode"],
        "inventory": manifest["inventory"],
        "pageSha256": [manifest["pages"][0]["sha256"], manifest["pages"][1]["sha256"]],
        "pdfSha256": manifest["pdf"]["sha256"],
        "pdfMediaBoxPt": manifest["pdf"]["mediaBoxPt"],
        "inkWidth": metrics["inkWidth"],
        "exportWallSeconds": metrics["exportWallSeconds"],
        "wallSeconds": round(time.perf_counter() - started, 3),
        "checked": checks,
    }
    logs = export_dir.parent / "logs"
    logs.mkdir(parents=True, exist_ok=True)
    log_path = logs / ("verify.json" if export_dir == DEFAULT_EXPORT else
                       f"verify-{export_dir.name}.json")
    log_path.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"VERIFY_OK checks={len(checks)} localRefs={local} mode={glyphs['mode']} "
          f"pages={len(page_images)} rows={len(rows)} pdfPages={len(streams)} "
          f"wallSeconds={result['wallSeconds']} log={log_path}")


if __name__ == "__main__":
    main()
