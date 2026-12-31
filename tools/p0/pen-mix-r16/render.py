#!/usr/bin/env python3
"""QuietCampus round-16 C: Markdown -> PenGPT glyphs + Md2Handwriting pages.

Required entry:
    render.py --input manuscript.md --out NEW_DIR --seed 0

The input is parsed directly.  Supported Markdown: UTF-8, ``#``/``##``
headings, blank-line-separated Han-character paragraphs, and standalone
``$$`` display-math blocks.  Unsupported content or a missing glyph fails
non-zero with a source line and reason; no stale output is reused.
"""

from __future__ import annotations

import argparse
import hashlib
import html
import json
import re
import shutil
import sys
import time
import zlib
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from pathlib import Path

sys.dont_write_bytecode = True

from PIL import Image

ROOT = Path(__file__).resolve().parents[3]
DEFAULT_GLYPH_TOOL = ROOT / "tools/p0/pen-cache-r16/glyphs.py"
PAGE_WIDTH = 1536
PAGE_HEIGHT = 2048
BACKGROUND = "#faf9f3"
INK = "#26394A"
LEFT = 120
RIGHT_MARGIN = 120
FORMULA_LEFT = 346
TITLE_SCALE = 0.92
SECTION_SCALE = 0.83
BODY_SCALE = 0.83
ROW_GAP = 16
MIN_ROW_HEIGHT = 160
MIN_TOP_MARGIN = 36
FORMULA_OFFSET_Y = -3
TEXT_MAX_WIDTH = PAGE_WIDTH - LEFT - RIGHT_MARGIN
FORMULA_MAX_WIDTH = PAGE_WIDTH - FORMULA_LEFT - RIGHT_MARGIN
MIN_FORMULA_EXTRA_SCALE = 0.55
BOX_PAD = 28
PDF_DPI = 96
ENGINE = "QuietCampus C round16 (PenGPT-Chinese 5.2M + Md2Handwriting)"


class RenderFailure(Exception):
    def __init__(self, message: str, line: int | None = None):
        super().__init__(message)
        self.line = line


@dataclass
class Block:
    kind: str
    role: str
    text: str
    start_line: int
    end_line: int
    char_lines: list[int] = field(default_factory=list)
    structure: dict = field(default_factory=dict)


@dataclass
class Document:
    raw_bytes: bytes
    raw_sha256: str
    text: str
    blocks: list[Block]
    char_first_line: dict[str, int]
    unique_chars: list[str]
    han_count: int


def beijing_now() -> str:
    return datetime.now(timezone(timedelta(hours=8))).strftime("%Y-%m-%dT%H:%M:%S+08:00")


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest().upper()


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


def display_path(path: Path) -> str:
    path = Path(path).resolve()
    return str(path.relative_to(ROOT)).replace("\\", "/") if path.is_relative_to(ROOT) else str(path)


def rgb(hex_color: str) -> tuple[int, int, int]:
    value = hex_color.lstrip("#")
    return tuple(int(value[index:index + 2], 16) for index in (0, 2, 4))


def is_han(char: str) -> bool:
    code = ord(char)
    return (0x3400 <= code <= 0x9FFF) or (0x20000 <= code <= 0x2A6DF) or (0x2A700 <= code <= 0x2EBEF)


def validate_text_line(text: str, line: int) -> None:
    if "$" in text:
        raise RenderFailure("inline math is not supported; use a standalone $$ display block", line)
    for char in text:
        if not is_han(char):
            raise RenderFailure(
                f"unsupported character {char!r} in Chinese text; only Han characters are supported", line)


def parse_document(path: Path) -> Document:
    raw = Path(path).read_bytes()
    try:
        text = raw.decode("utf-8-sig")
    except UnicodeDecodeError as error:
        prefix = raw[:error.start].decode("utf-8", "ignore")
        raise RenderFailure("input is not valid UTF-8", prefix.count("\n") + 1) from error
    blocks: list[Block] = []
    paragraph_parts: list[str] = []
    paragraph_char_lines: list[int] = []
    paragraph_start: int | None = None
    paragraph_end: int | None = None
    in_formula = False
    formula_start: int | None = None
    formula_parts: list[str] = []

    def flush_paragraph() -> None:
        nonlocal paragraph_parts, paragraph_char_lines, paragraph_start, paragraph_end
        if paragraph_parts:
            blocks.append(Block(
                kind="paragraph", role="body", text="".join(paragraph_parts),
                start_line=int(paragraph_start), end_line=int(paragraph_end),
                char_lines=list(paragraph_char_lines)))
        paragraph_parts = []
        paragraph_char_lines = []
        paragraph_start = None
        paragraph_end = None

    for line_number, raw_line in enumerate(text.splitlines(), start=1):
        stripped = raw_line.strip()
        if in_formula:
            if stripped == "$$":
                latex = " ".join(part for part in formula_parts if part).strip()
                if not latex:
                    raise RenderFailure("empty display formula", formula_start)
                blocks.append(Block(
                    kind="formula", role="formula", text=latex,
                    start_line=int(formula_start), end_line=line_number))
                in_formula = False
                formula_start = None
                formula_parts = []
            else:
                if "$" in stripped:
                    raise RenderFailure("unexpected $ inside a display formula", line_number)
                formula_parts.append(stripped)
            continue
        if not stripped:
            flush_paragraph()
            continue
        if stripped.startswith("$$"):
            flush_paragraph()
            if stripped == "$$":
                in_formula = True
                formula_start = line_number
                formula_parts = []
                continue
            if len(stripped) >= 4 and stripped.endswith("$$") and stripped.count("$$") == 2:
                latex = stripped[2:-2].strip()
                if not latex:
                    raise RenderFailure("empty display formula", line_number)
                blocks.append(Block(
                    kind="formula", role="formula", text=latex,
                    start_line=line_number, end_line=line_number))
                continue
            raise RenderFailure(
                "display math must be a standalone $$ block with matching delimiters", line_number)
        if stripped.startswith("#"):
            flush_paragraph()
            match = re.match(r"^(#{1,2})[ \t]+(.+)$", stripped)
            if not match:
                raise RenderFailure("unsupported heading syntax; only '# ' and '## ' are supported", line_number)
            level = len(match.group(1))
            heading_text = match.group(2).strip()
            if not heading_text:
                raise RenderFailure("empty heading", line_number)
            validate_text_line(heading_text, line_number)
            blocks.append(Block(
                kind="heading", role="title" if level == 1 else "section",
                text=heading_text, start_line=line_number, end_line=line_number,
                char_lines=[line_number] * len(heading_text)))
            continue
        if "$" in stripped:
            raise RenderFailure("inline math is not supported; use a standalone $$ display block", line_number)
        validate_text_line(stripped, line_number)
        if paragraph_start is None:
            paragraph_start = line_number
        paragraph_parts.append(stripped)
        paragraph_char_lines.extend([line_number] * len(stripped))
        paragraph_end = line_number

    if in_formula:
        raise RenderFailure("unclosed $$ display formula", formula_start)
    flush_paragraph()
    if not blocks:
        raise RenderFailure("input contains no supported content")
    char_first_line: dict[str, int] = {}
    unique_chars: list[str] = []
    han_count = 0
    for block in blocks:
        if block.kind not in {"heading", "paragraph"}:
            continue
        han_count += len(block.text)
        for char, line_number in zip(block.text, block.char_lines):
            if char not in char_first_line:
                char_first_line[char] = int(line_number)
            if char not in unique_chars:
                unique_chars.append(char)
    return Document(
        raw_bytes=raw, raw_sha256=sha256_bytes(raw), text=text, blocks=blocks,
        char_first_line=char_first_line, unique_chars=unique_chars, han_count=han_count)


def wrap_text(
    text: str, library: dict, scale: float, max_width: int, source_line: int,
) -> list[tuple[str, int, int]]:
    from glyph_provider import scaled_line_width

    lines: list[tuple[str, int, int]] = []
    current: list[str] = []
    start = 0
    for index, char in enumerate(text):
        if not current:
            if scaled_line_width(char, library, scale) > max_width:
                raise RenderFailure(
                    f"a single character {char!r} is wider than the page text area", source_line)
            current = [char]
            start = index
            continue
        candidate = "".join(current) + char
        if scaled_line_width(candidate, library, scale) <= max_width:
            current.append(char)
        else:
            lines.append(("".join(current), start, index))
            current = [char]
            start = index
    if current:
        lines.append(("".join(current), start, len(text)))
    return lines


def layered(path: Path, scale: float, ink: str = INK) -> Image.Image:
    source = Image.open(path).convert("RGBA")
    size = (max(1, round(source.width * scale)), max(1, round(source.height * scale)))
    alpha = source.getchannel("A")
    if size != source.size:
        alpha = alpha.resize(size, Image.Resampling.LANCZOS)
    layer = Image.new("RGBA", size, rgb(ink) + (0,))
    layer.putalpha(alpha)
    return layer


def write_pdf(page_images: list[Image.Image], pdf_path: Path) -> dict:
    page_width_pt = PAGE_WIDTH / PDF_DPI * 72.0
    page_height_pt = PAGE_HEIGHT / PDF_DPI * 72.0
    count = len(page_images)
    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        f"<< /Type /Pages /Kids [{' '.join(f'{3 + 3 * i} 0 R' for i in range(count))}] /Count {count} >>".encode(),
    ]
    for index, image in enumerate(page_images, start=1):
        rgb_image = image.convert("RGB")
        data = zlib.compress(rgb_image.tobytes(), 9)
        name = f"Im{index}"
        content = (f"q {page_width_pt:.6f} 0 0 {page_height_pt:.6f} 0 0 cm "
                   f"/{name} Do Q").encode()
        image_number = 3 + 3 * (index - 1) + 2
        objects.append(
            (f"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 {page_width_pt:.6f} "
             f"{page_height_pt:.6f}] /Resources << /XObject << /{name} {image_number} 0 R >> >> "
             f"/Contents {3 + 3 * (index - 1) + 1} 0 R >>").encode())
        objects.append(b"<< /Length " + str(len(content)).encode() + b" >>\nstream\n" +
                       content + b"\nendstream")
        objects.append(
            (f"<< /Type /XObject /Subtype /Image /Width {rgb_image.width} "
             f"/Height {rgb_image.height} /ColorSpace /DeviceRGB /BitsPerComponent 8 "
             f"/Filter /FlateDecode /Length {len(data)} >>\nstream\n").encode() +
            data + b"\nendstream")
    output = bytearray(b"%PDF-1.4\n%\xe2\xe3\xcf\xd3\n")
    offsets = [0]
    for number, body in enumerate(objects, start=1):
        offsets.append(len(output))
        output += f"{number} 0 obj\n".encode() + body + b"\nendobj\n"
    xref = len(output)
    output += f"xref\n0 {len(objects) + 1}\n".encode()
    output += b"0000000000 65535 f \n"
    for offset in offsets[1:]:
        output += f"{offset:010d} 00000 n \n".encode()
    output += (f"trailer\n<< /Size {len(objects) + 1} /Root 1 0 R >>\n"
               f"startxref\n{xref}\n%%EOF\n").encode()
    pdf_path.write_bytes(output)
    return {
        "pages": count, "mediaBoxPt": [0, 0, round(page_width_pt, 3), round(page_height_pt, 3)],
        "imageMode": "DeviceRGB 8-bit, FlateDecode", "dpi": PDF_DPI,
        "note": "image drawn to the full MediaBox; page and image are both 3:4",
    }


def process_wall_seconds() -> float | None:
    try:
        import psutil
        return round(time.time() - psutil.Process().create_time(), 3)
    except Exception:
        return None


def cleanup_output(out: Path) -> bool:
    """Remove a failed new output with short retries for Windows file locks."""
    for _ in range(8):
        if not out.exists():
            return True
        shutil.rmtree(out, ignore_errors=True)
        if not out.exists():
            return True
        time.sleep(0.15)
    return not out.exists()


def row_height(rows: list[dict]) -> int:
    return max(max(int(row["finalSize"][1]) for row in rows) + 4, MIN_ROW_HEIGHT)


def total_height(rows: list[dict]) -> int:
    return row_height(rows) * len(rows) + ROW_GAP * (len(rows) - 1)


def fits_page(rows: list[dict]) -> bool:
    return total_height(rows) <= PAGE_HEIGHT - 2 * MIN_TOP_MARGIN


def paginate(rows: list[dict]) -> list[list[dict]]:
    pages: list[list[dict]] = []
    current: list[dict] = []
    for row in rows:
        if row.get("forceNewPage") and current:
            pages.append(current)
            current = []
        if current:
            trial = current + [row]
            if fits_page(trial):
                current = trial
            else:
                pages.append(current)
                current = [row]
                if not fits_page(current):
                    raise RenderFailure(
                        "one content row is too tall to fit on a page", int(row["sourceLine"]))
        else:
            current = [row]
            if not fits_page(current):
                raise RenderFailure(
                    "one content row is too tall to fit on a page", int(row["sourceLine"]))
    if current:
        pages.append(current)
    return pages


def build_preview_html(
    input_name: str, seed: int, doc: Document, pages_info: list[dict],
    rows: list[dict], provider: dict, formula_meta: dict | None,
    formulas: list[dict], fallbacks: list[dict], timings: dict,
) -> str:
    escape = html.escape
    formula_by_id = {item["id"]: item for item in formulas}
    total_rows = sum(len(page["records"]) for page in pages_info)
    gallery = []
    for formula in formulas:
        image_src = "../zoom/" + Path(formula["zoom2x"]).name
        extra = ""
        if formula.get("postprocess"):
            upstream = "../zoom/" + Path(formula["upstream2x"]).name
            extra = (
                "<div class=\"compare\">"
                f"<figure><img src=\"{escape(upstream)}\" alt=\"上游矩阵原样\">"
                "<figcaption>上游原样（无外围括号）· 2×</figcaption></figure>"
                f"<figure><img src=\"{escape(image_src)}\" alt=\"矩阵补括号后\">"
                "<figcaption>最终成稿（导出层补括号）· 2×</figcaption></figure></div>")
        else:
            extra = f"<figure><img src=\"{escape(image_src)}\" alt=\"{escape(formula['id'])} 2×\">" \
                    f"<figcaption>{escape(formula['id'])} · 2×（最终页）</figcaption></figure>"
        cases_note = ""
        if formula.get("conditions3x"):
            cases_src = "../zoom/" + Path(formula["conditions3x"]).name
            cases_note = f"<p class=\"muted\">分段条件局部 3×：</p><img src=\"{escape(cases_src)}\" alt=\"分段条件 3×\">"
        gallery.append(
            "<article class=\"formula-card\">"
            f"<h3>{escape(formula['id'])} <span class=\"muted\">源行 {formula['sourceLine']}</span></h3>"
            f"<p class=\"latex\">{escape(formula['latex'])}</p>{extra}{cases_note}"
            f"<details><summary>查看 1× 原尺度局部</summary>"
            f"<img src=\"../zoom/{escape(Path(formula['zoom1x']).name)}\" alt=\"1×\"></details></article>")
    page_cards = []
    for page in pages_info:
        page_cards.append(
            "<section class=\"page-card\">"
            f"<h2>第 {page['page']} 页</h2>"
            f"<p class=\"muted\">{page['size'][0]} × {page['size'][1]} px；{len(page['records'])} 项；"
            f"顶边 {page['top']} px；行高 {page['rowHeight']} px。<a href=\"../{escape(page['file'])}\">打开原图</a></p>"
            f"<a href=\"../{escape(page['file'])}\"><img class=\"page\" src=\"../{escape(page['file'])}\" alt=\"第 {page['page']} 页\"></a></section>")
    table_rows = []
    for page in pages_info:
        for record in page["records"]:
            if record["kind"] == "formula":
                content = f"<code>{escape(record['latex'])}</code>"
                flags = "；".join(record.get("postprocess") or []) or "无"
            else:
                content = escape(record["text"])
                flags = "无"
            if record.get("fallback"):
                flags += "；回退：" + escape(record["fallback"])
            table_rows.append(
                "<tr>"
                f"<td>{record['order']}</td><td>{record['page']}</td><td>{escape(record['id'])}</td>"
                f"<td>{escape(record['role'])}</td><td class=\"content\">{content}</td>"
                f"<td>{record['sourceLine']}</td>"
                f"<td>{record['placed'][0]}, {record['placed'][1]}<br>{record['placed'][2]} × {record['placed'][3]}</td>"
                f"<td>{record['scale']:.3f}</td><td>{flags}</td></tr>")
    provider_stats = provider.get("providerReported") or {}
    provider_html = ", ".join(
        f"{escape(str(key))}={escape(str(provider_stats[key]))}"
        for key in ("apiVersion", "totalChars", "renderedChars", "uniqueChars", "cacheHits",
                    "newlyGenerated", "failedChars", "samplesRequested", "samplesGenerated",
                    "samplesFromCache", "samplesReused", "samplesFailed", "generationSeconds",
                    "totalWallSeconds")
        if key in provider_stats) or "无（或由提供方未报告）"
    formula_profile = (formula_meta or {}).get("profile") or {}
    fallback_text = "无" if not fallbacks else "；".join(
        f"行 {item['line']}: {item['reason']}" for item in fallbacks)
    return f"""<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>第十六轮 C · Markdown 手写混排成品</title>
<style>
:root {{ color-scheme: light; }} * {{ box-sizing: border-box; }}
body {{ margin: 0; background: #eef1f4; color: #1e2a33; font: 16px/1.65 "Microsoft YaHei","PingFang SC","Noto Sans CJK SC",sans-serif; }}
main {{ max-width: 1500px; margin: 0 auto; padding: 28px 24px 64px; }}
h1 {{ margin: 0 0 8px; font-size: 1.7rem; }} h2 {{ margin: 0 0 10px; font-size: 1.25rem; }}
h3 {{ margin: 0 0 4px; font-size: 1.05rem; }}
a {{ color: #1a5e94; }}
.card,.page-card,.formula-card {{ background:#fff;border:1px solid #d8dee5;border-radius:12px;padding:18px;margin:16px 0; }}
.sub,.muted,figcaption {{ color:#586775;font-size:.9em; }}
.links a {{ display:inline-block;margin:0 14px 6px 0;font-weight:600; }}
.pages {{ display:grid;grid-template-columns:repeat(auto-fit,minmax(360px,1fr));gap:16px; }}
.page-card img.page {{ display:block;width:100%;height:auto;border:1px solid #cfd6dd;background:{BACKGROUND}; }}
.formula-grid {{ display:grid;grid-template-columns:repeat(auto-fit,minmax(430px,1fr));gap:14px; }}
.formula-card {{ margin:0; }} .formula-card img {{ max-width:100%;height:auto;background:{BACKGROUND};border:1px solid #e1e5e9;border-radius:6px;display:block; }}
.latex {{ font-family:Consolas,"Cascadia Mono",monospace;background:#f4f6f8;padding:6px 9px;border-radius:6px;overflow-wrap:anywhere; }}
.compare {{ display:grid;grid-template-columns:repeat(auto-fit,minmax(200px,1fr));gap:10px; }}
figure {{ margin:0; }} table {{ width:100%;border-collapse:collapse;font-size:.86rem; }}
th,td {{ text-align:left;vertical-align:top;padding:6px 8px;border-bottom:1px solid #e2e7ec; }}
th {{ background:#f3f6f9; }} .content {{ min-width:200px; }} .table-wrap {{ overflow-x:auto; }}
dl {{ display:grid;grid-template-columns:minmax(150px,230px) 1fr;gap:4px 14px;margin:0; }} dt {{ color:#4c5b68; }} dd {{ margin:0;overflow-wrap:anywhere; }}
</style></head><body><main>
<h1>第十六轮 C · Markdown → PenGPT 汉字 + Md2Handwriting 公式</h1>
<p class="sub">输入 <code>{escape(input_name)}</code> · seed {seed} · {escape(doc.raw_sha256)} · {len(pages_info)} 页 / {doc.han_count} 汉字字次 / {len(doc.unique_chars)} 唯一字 / {len(formulas)} 式。</p>
<div class="card links"><a href="../document.pdf">双页 PDF</a><a href="../manifest.json">manifest.json</a><a href="../glyphs-out/meta.json">字库 meta</a></div>
<div class="card"><h2>方法与版本</h2>
<dl><dt>入口</dt><dd><code>{escape(display_path(Path(__file__)))}</code>；实际输入字节 SHA-256 见清单。</dd>
<dt>字库</dt><dd><code>{escape(provider.get('tool',''))}</code>；API {escape(str(provider.get('apiVersion')))}；工具 SHA-256 <code>{escape(provider.get('toolSha256',''))}</code>；{escape(provider_html)}；字库子进程 {provider.get('providerWallSeconds')} s。</dd>
<dt>公式</dt><dd>Md2Handwriting 提交 <code>{escape((formula_meta or {}).get('sourceCommit',''))}</code>；profile <code>{escape(str(formula_profile.get('label','')))}</code>，formula_scale={formula_profile.get('formula_scale')}、formula_stroke_width={formula_profile.get('formula_stroke_width')}、math_symbol_bold_strength={formula_profile.get('math_symbol_bold_strength')}、formula_opacity={formula_profile.get('formula_opacity')}。</dd>
<dt>几何</dt><dd>{PAGE_WIDTH} × {PAGE_HEIGHT} px，背景 {BACKGROUND}，墨色 {INK}；标题 {TITLE_SCALE}，正文/分节 {BODY_SCALE}；公式行框上移 {FORMULA_OFFSET_Y} px；行高至少 {MIN_ROW_HEIGHT} px，行距间隙 {ROW_GAP} px。</dd>
<dt>回退</dt><dd>{escape(fallback_text)}</dd></dl></div>
<div class="pages">{''.join(page_cards)}</div>
<div class="card"><h2>公式放大对照（{len(formulas)} 式）</h2><p class="muted">2× 局部均从最终页裁切，留白 {BOX_PAD} px；矩阵另提供上游原样对照。</p><div class="formula-grid">{''.join(gallery)}</div></div>
<div class="card"><h2>逐项清点（{total_rows} 项）</h2><div class="table-wrap"><table><thead><tr><th>序</th><th>页</th><th>ID</th><th>角色</th><th>内容</th><th>源行</th><th>落版框 x, y / w × h</th><th>缩放</th><th>异常/后处理</th></tr></thead><tbody>{''.join(table_rows)}</tbody></table></div></div>
</main></body></html>"""


def main() -> int:
    internal_start = time.perf_counter()
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--seed", type=int, default=0)
    parser.add_argument("--cache", type=Path)
    parser.add_argument("--glyph-tool", type=Path, default=DEFAULT_GLYPH_TOOL)
    args = parser.parse_args()
    input_path = args.input.resolve()
    out = args.out.resolve()
    if out.exists():
        print(f"ERROR: output directory already exists: {display_path(out)}", file=sys.stderr)
        return 2
    if not input_path.is_file():
        print(f"ERROR: input file not found: {display_path(input_path)}", file=sys.stderr)
        return 2
    created_out = False
    try:
        parse_started = time.perf_counter()
        doc = parse_document(input_path)
        parse_seconds = round(time.perf_counter() - parse_started, 3)
        formula_blocks = [block for block in doc.blocks if block.kind == "formula"]
        engine = None
        engine_load_seconds = 0.0
        if formula_blocks:
            from formula_renderer import FormulaEngine, FormulaError
            engine_started = time.perf_counter()
            engine = FormulaEngine(args.seed)
            engine_load_seconds = round(time.perf_counter() - engine_started, 3)
            for block in formula_blocks:
                try:
                    block.structure = engine.validate(block.text)
                except FormulaError as error:
                    raise RenderFailure(str(error), block.start_line) from error
        out.mkdir(parents=True, exist_ok=False)
        created_out = True
        for directory in ("formulas", "chinese", "zoom", "preview", "logs"):
            (out / directory).mkdir()
        cache_dir = args.cache.resolve() if args.cache else out / "glyph-cache"
        from glyph_provider import (
            GlyphProviderError, build_glyph_library, render_text_line,
            scaled_line_width, display_path as gp_display_path,
        )
        glyph_started = time.perf_counter()
        try:
            glyph_library, provider = build_glyph_library(
                doc.unique_chars, out, cache_dir, args.seed,
                args.glyph_tool, doc.char_first_line)
        except GlyphProviderError as error:
            raise RenderFailure(str(error), error.line) from error
        glyph_seconds = round(time.perf_counter() - glyph_started, 3)

        formula_results: dict[int, dict] = {}
        formulas: list[dict] = []
        fallbacks: list[dict] = []
        formula_started = time.perf_counter()
        if engine is not None:
            formula_index = 0
            for block_index, block in enumerate(doc.blocks):
                if block.kind != "formula":
                    continue
                formula_index += 1
                formula_id = f"formula-{formula_index:02d}"
                try:
                    raw_image = engine.render(block.text)
                except FormulaError as error:
                    raise RenderFailure(str(error), block.start_line) from error
                raw_path = out / "formulas" / f"{formula_id}-raw.png"
                raw_image.save(raw_path)
                final_image = raw_image
                final_path = raw_path
                postprocess: list[str] = []
                matrix_info = None
                if block.structure.get("pmatrix"):
                    from formula_renderer import add_matrix_parentheses
                    final_image, matrix_info = add_matrix_parentheses(raw_image)
                    final_path = out / "formulas" / f"{formula_id}-final.png"
                    final_image.save(final_path)
                    postprocess = ["outer-parentheses"]
                extra_scale = min(
                    1.0,
                    FORMULA_MAX_WIDTH / final_image.width,
                    (PAGE_HEIGHT - 2 * MIN_TOP_MARGIN) / final_image.height,
                )
                if extra_scale < MIN_FORMULA_EXTRA_SCALE:
                    raise RenderFailure(
                        f"formula is too large to fit legibly (needs scale {extra_scale:.3f})", block.start_line)
                fallback = None
                if extra_scale < 1.0:
                    fallback = f"formula uniformly scaled to {extra_scale:.3f} to fit page"
                    fallbacks.append({"line": block.start_line, "reason": fallback})
                result = {
                    "id": formula_id, "index": formula_index, "blockIndex": block_index,
                    "sourceLine": block.start_line, "latex": block.text,
                    "rawFile": raw_path, "finalFile": final_path,
                    "rawPath": display_path(raw_path), "finalPath": display_path(final_path),
                    "rawSize": [raw_image.width, raw_image.height],
                    "finalSize": [final_image.width, final_image.height],
                    "rawSha256": sha256_file(raw_path),
                    "finalSha256": sha256_file(final_path) if final_path != raw_path else sha256_file(raw_path),
                    "extraScale": round(extra_scale, 6), "postprocess": postprocess,
                    "upstreamFile": raw_path if postprocess else None,
                    "upstreamPath": display_path(raw_path) if postprocess else None,
                    "structure": dict(block.structure), "matrixRepair": matrix_info,
                    "fallback": fallback,
                }
                formulas.append(result)
                formula_results[block_index] = result
        formula_seconds = round(time.perf_counter() - formula_started, 3)

        rows: list[dict] = []
        text_counter = 0
        text_started = time.perf_counter()
        for block_index, block in enumerate(doc.blocks):
            if block.kind == "formula":
                result = formula_results[block_index]
                final_size = [max(1, round(result["finalSize"][0] * result["extraScale"])),
                              max(1, round(result["finalSize"][1] * result["extraScale"]))]
                rows.append({
                    "id": result["id"], "kind": "formula", "role": "formula", "latex": block.text,
                    "sourceLine": block.start_line, "sourceEnd": block.end_line,
                    "image": result["finalFile"], "scale": result["extraScale"],
                    "rawSize": result["finalSize"], "finalSize": final_size,
                    "formulaIndex": result["index"], "postprocess": result["postprocess"],
                    "upstreamPath": result["upstreamFile"], "structure": result["structure"],
                    "fallback": result["fallback"], "forceNewPage": False,
                })
                continue
            scale = TITLE_SCALE if block.role == "title" else (
                SECTION_SCALE if block.role == "section" else BODY_SCALE)
            for line_index, (line_text, start_index, end_index) in enumerate(
                    wrap_text(block.text, glyph_library, scale, TEXT_MAX_WIDTH, block.start_line)):
                text_counter += 1
                text_id = f"text-{text_counter:02d}"
                raw_path = out / "chinese" / f"{text_id}.png"
                try:
                    raw_width, raw_height = render_text_line(line_text, glyph_library, raw_path)
                except GlyphProviderError as error:
                    raise RenderFailure(str(error), block.start_line) from error
                final_width = max(1, round(raw_width * scale))
                final_height = max(1, round(raw_height * scale))
                if final_width > TEXT_MAX_WIDTH:
                    raise RenderFailure(
                        f"text line is wider than the page text area after wrapping: {line_text}", block.start_line)
                source_line = (block.char_lines[start_index]
                               if block.char_lines and start_index < len(block.char_lines)
                               else block.start_line)
                rows.append({
                    "id": text_id, "kind": "text", "role": block.role, "text": line_text,
                    "sourceLine": source_line, "sourceEnd": block.end_line,
                    "image": raw_path, "scale": scale, "rawSize": [raw_width, raw_height],
                    "finalSize": [final_width, final_height], "fallback": None,
                    "postprocess": [], "forceNewPage": (line_index == 0 and block.role == "section"),
                    "sourceStartIndex": start_index,
                })
        text_seconds = round(time.perf_counter() - text_started, 3)

        page_started = time.perf_counter()
        page_chunks = paginate(rows)
        pages_info: list[dict] = []
        page_images: list[Image.Image] = []
        zoom_dir = out / "zoom"
        formula_by_id = {item["id"]: item for item in formulas}
        order = 0
        for page_number, chunk in enumerate(page_chunks, start=1):
            page_row_height = row_height(chunk)
            page_total_height = total_height(chunk)
            top = round((PAGE_HEIGHT - page_total_height) / 2)
            if top < MIN_TOP_MARGIN:
                raise RenderFailure(
                    f"page {page_number} content does not fit vertically", int(chunk[0]["sourceLine"]))
            canvas = Image.new("RGBA", (PAGE_WIDTH, PAGE_HEIGHT), rgb(BACKGROUND) + (255,))
            page_records = []
            for index_on_page, row in enumerate(chunk, start=1):
                order += 1
                layer = layered(row["image"], float(row["scale"]), INK)
                width, height = layer.size
                if [width, height] != row["finalSize"]:
                    raise RenderFailure("internal size mismatch while placing a row", int(row["sourceLine"]))
                x = LEFT if row["kind"] == "text" else FORMULA_LEFT
                row_top = top + (index_on_page - 1) * (page_row_height + ROW_GAP)
                row_center = row_top + page_row_height / 2
                y = row_top + round((page_row_height - height) / 2) + (
                    FORMULA_OFFSET_Y if row["kind"] == "formula" else 0)
                if x < 0 or y < 0 or x + width > PAGE_WIDTH or y + height > PAGE_HEIGHT:
                    raise RenderFailure("a content row would fall outside the page", int(row["sourceLine"]))
                canvas.alpha_composite(layer, (x, y))
                placed = [x, y, width, height]
                alpha = layer.getchannel("A")
                bbox = alpha.point(lambda value: 255 if value >= 128 else 0).getbbox()
                record = {
                    "order": order, "page": page_number, "orderOnPage": index_on_page,
                    "id": row["id"], "kind": row["kind"], "role": row["role"],
                    "text": row.get("text"), "latex": row.get("latex"),
                    "sourceLine": row["sourceLine"], "sourceEnd": row.get("sourceEnd"),
                    "placed": placed, "rowTop": row_top, "rowHeight": page_row_height,
                    "rowCenter": round(row_center, 2),
                    "centerOffsetY": round(y + height / 2 - row_center, 2),
                    "inkBoxInLayer": list(bbox) if bbox else None,
                    "scale": round(float(row["scale"]), 6), "rawSize": row["rawSize"],
                    "finalSize": row["finalSize"], "ink": INK,
                    "postprocess": list(row.get("postprocess") or []),
                    "structure": row.get("structure", {}),
                    "fallback": row.get("fallback"), "clipped": False,
                    "forceNewPage": bool(row.get("forceNewPage", False)),
                }
                if row["kind"] == "formula":
                    formula = formula_by_id[row["id"]]
                    if record.get("postprocess"):
                        upstream_layer = layered(row["upstreamPath"], 1.0, INK)
                        upstream_canvas = Image.new(
                            "RGBA", (upstream_layer.width + 2 * BOX_PAD, upstream_layer.height + 2 * BOX_PAD),
                            rgb(BACKGROUND) + (255,))
                        upstream_canvas.alpha_composite(upstream_layer, (BOX_PAD, BOX_PAD))
                        upstream_rgb = upstream_canvas.convert("RGB")
                        upstream1 = zoom_dir / f"{row['id']}-upstream-1x.png"
                        upstream2 = zoom_dir / f"{row['id']}-upstream-2x.png"
                        upstream_rgb.save(upstream1)
                        upstream_rgb.resize((upstream_rgb.width * 2, upstream_rgb.height * 2),
                                            Image.Resampling.LANCZOS).save(upstream2)
                        formula["upstream1x"] = display_path(upstream1)
                        formula["upstream2x"] = display_path(upstream2)
                        record["upstream1x"] = formula["upstream1x"]
                        record["upstream2x"] = formula["upstream2x"]
                page_records.append(record)
            page_rgb = canvas.convert("RGB")
            page_file = out / f"page-{page_number}.png"
            page_rgb.save(page_file)
            page_images.append(page_rgb)
            for record in page_records:
                if record["kind"] != "formula":
                    continue
                x, y, width, height = record["placed"]
                box = (
                    max(0, x - BOX_PAD), max(0, y - BOX_PAD),
                    min(PAGE_WIDTH, x + width + BOX_PAD), min(PAGE_HEIGHT, y + height + BOX_PAD),
                )
                crop = page_rgb.crop(box)
                one = zoom_dir / f"{record['id']}-1x.png"
                two = zoom_dir / f"{record['id']}-2x.png"
                crop.save(one)
                crop.resize((crop.width * 2, crop.height * 2), Image.Resampling.LANCZOS).save(two)
                formula = formula_by_id[record["id"]]
                formula["zoom1x"] = display_path(one)
                formula["zoom2x"] = display_path(two)
                formula["zoomBox"] = list(box)
                record["zoom1x"] = formula["zoom1x"]
                record["zoom2x"] = formula["zoom2x"]
                if formula["structure"].get("cases"):
                    condition_box = (
                        x + int(width * 0.38), y,
                        min(PAGE_WIDTH, x + width), min(PAGE_HEIGHT, y + height),
                    )
                    condition_crop = page_rgb.crop(condition_box)
                    conditions = zoom_dir / f"{record['id']}-conditions-3x.png"
                    condition_crop.resize(
                        (condition_crop.width * 3, condition_crop.height * 3),
                        Image.Resampling.LANCZOS).save(conditions)
                    formula["conditions3x"] = display_path(conditions)
                    record["conditions3x"] = formula["conditions3x"]
            pages_info.append({
                "page": page_number, "file": page_file.name, "path": display_path(page_file),
                "sha256": sha256_file(page_file), "size": [PAGE_WIDTH, PAGE_HEIGHT],
                "top": top, "rowHeight": page_row_height, "rowGap": ROW_GAP,
                "items": len(page_records), "records": page_records,
            })
        page_seconds = round(time.perf_counter() - page_started, 3)
        # Internal Path handles are no longer needed after page compose/zoom.
        for item in formulas:
            item.pop("rawFile", None)
            item.pop("finalFile", None)
            item.pop("upstreamFile", None)

        pdf_started = time.perf_counter()
        pdf_path = out / "document.pdf"
        pdf_info = write_pdf(page_images, pdf_path)
        pdf_info["file"] = display_path(pdf_path)
        pdf_info["sha256"] = sha256_file(pdf_path)
        pdf_seconds = round(time.perf_counter() - pdf_started, 3)

        preview_started = time.perf_counter()
        preview_dir = out / "preview"
        preview_path = preview_dir / "index.html"
        private_preview = build_preview_html(
            input_path.name, args.seed, doc, pages_info, rows, provider,
            (engine.metadata() if engine is not None else None), formulas, fallbacks,
            {})
        preview_path.write_text(private_preview, encoding="utf-8")
        preview_meta = {
            "file": display_path(preview_path),
            "sha256": sha256_file(preview_path),
            "pageRequest": 0, "network": 0,
            "note": "static offline HTML; local relative links only; no browser or network was used by render.py",
        }
        preview_seconds = round(time.perf_counter() - preview_started, 3)

        internal_wall = round(time.perf_counter() - internal_start, 3)
        full_wall = process_wall_seconds()
        wall_seconds = full_wall if full_wall is not None else internal_wall
        formula_meta = engine.metadata() if engine is not None else None
        timings = {
            "parseSeconds": parse_seconds,
            "formulaEngineLoadSeconds": engine_load_seconds,
            "formulaRenderSeconds": formula_seconds,
            "glyphProviderSeconds": glyph_seconds,
            "textLineRenderSeconds": text_seconds,
            "pageComposeSeconds": page_seconds,
            "pdfSeconds": pdf_seconds,
            "previewSeconds": preview_seconds,
            "internalWallSeconds": internal_wall,
            "processWallSecondsAtManifest": full_wall,
        }
        manifest = {
            "schema": "pen-mix-r16/manifest-1",
            "engine": ENGINE,
            "renderer": display_path(Path(__file__)),
            "rendererSha256": sha256_file(Path(__file__)),
            "generatedAt": beijing_now(),
            "input": display_path(input_path),
            "inputSha256": doc.raw_sha256,
            "seed": args.seed,
            "pages": [page["file"] for page in pages_info],
            "hanCount": doc.han_count,
            "uniqueHanCount": len(doc.unique_chars),
            "uniqueHanChars": "".join(doc.unique_chars),
            "formulaCount": len(formulas),
            "fallbacks": fallbacks,
            "wallSeconds": wall_seconds,
            "internalWallSeconds": internal_wall,
            "timings": timings,
            "page": {"width": PAGE_WIDTH, "height": PAGE_HEIGHT, "background": BACKGROUND,
                     "pdfDpi": PDF_DPI, "pdfFile": "document.pdf"},
            "style": {
                "left": LEFT, "rightMargin": RIGHT_MARGIN, "formulaLeft": FORMULA_LEFT,
                "titleScale": TITLE_SCALE, "sectionScale": SECTION_SCALE, "bodyScale": BODY_SCALE,
                "rowGap": ROW_GAP, "minRowHeight": MIN_ROW_HEIGHT, "formulaOffsetY": FORMULA_OFFSET_Y,
                "ink": INK, "textSpacingModelUnits": provider["spacingModelUnits"],
                "glyphPxPerUnit": provider["pxPerUnit"], "glyphDpi": provider["dpi"],
                "glyphLinewidth": provider["linewidth"], "formulaProfile": (formula_meta or {}).get("profile"),
            },
            "blocks": [
                {"kind": block.kind, "role": block.role, "startLine": block.start_line,
                 "endLine": block.end_line,
                 "text": block.text if block.kind != "formula" else None,
                 "latex": block.text if block.kind == "formula" else None}
                for block in doc.blocks
            ],
            "pageDetails": pages_info,
            "glyphProvider": provider,
            "formulaRenderer": formula_meta,
            "formulas": formulas,
            "pdf": pdf_info,
            "preview": preview_meta,
            "limitations": [
                "Supported Markdown subset only: H1/H2 headings, blank-line-separated Han text, standalone $$ formulas.",
                "Han text is composed from the glyph tool's per-character trajectories; titles/body use the retained R15 clarity scales.",
                "The whole-formula pmatrix render lacks outer parentheses upstream; the exporter adds them and records the repair.",
                "Unsupported LaTeX commands, embedded pmatrix, non-Han text or missing glyphs fail the run instead of being silently omitted.",
                "No external TeX execution, file I/O, network or model service is used; fonts/weights/caches are not redistributed.",
            ],
        }
        manifest_started = time.perf_counter()
        (out / "manifest.json").write_text(
            json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        manifest_seconds = round(time.perf_counter() - manifest_started, 3)
        # Keep the stage timing in a tiny sidecar because the manifest is already written.
        (out / "logs" / "render-timings.json").write_text(
            json.dumps({**timings, "manifestWriteSeconds": manifest_seconds, "wallSeconds": wall_seconds},
                       ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(
            f"OK pages={len(pages_info)} han={doc.han_count} unique={len(doc.unique_chars)} "
            f"formulas={len(formulas)} fallbacks={len(fallbacks)} wallSeconds={wall_seconds} "
            f"output={display_path(out)}")
        return 0
    except RenderFailure as error:
        if created_out:
            if not cleanup_output(out):
                print(f"WARNING: failed to remove incomplete output: {display_path(out)}", file=sys.stderr)
        if error.line is not None:
            print(f"ERROR line {error.line}: {error}", file=sys.stderr)
        else:
            print(f"ERROR: {error}", file=sys.stderr)
        return 2
    except Exception as error:
        if created_out:
            if not cleanup_output(out):
                print(f"WARNING: failed to remove incomplete output: {display_path(out)}", file=sys.stderr)
        print(f"ERROR: {type(error).__name__}: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
