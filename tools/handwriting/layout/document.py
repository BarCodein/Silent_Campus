"""Round 17 E: pure Markdown block parsing and page layout.

Public API (frozen as ``round17-layout-v1``):

    parse(text: str) -> list[dict]
    paginate(rows, width=1536, height=2048) -> list[list[dict]]

The module uses only the Python standard library.  ``parse`` never opens a
file, resolves a path, runs TeX, or calls a network service.  ``paginate``
only performs arithmetic on the measured row boxes supplied by C.
"""
from __future__ import annotations

import math
import numbers
import re
from collections.abc import Iterable, Mapping

API_VERSION = "round17-layout-v1"

LEFT_MARGIN = 120
RIGHT_MARGIN = 120
TOP_MARGIN = 112
BOTTOM_MARGIN = 112
ROW_GAP = 16

_EPS = 1e-9
_KINDS = frozenset({"h1", "h2", "text", "math", "image"})
_MEDIA = frozenset({"math", "image"})
_HEADINGS = frozenset({"h1", "h2"})

_HEADING_RE = re.compile(r"^(#{1,2})[ \t]+(.+)$")
_IMAGE_RE = re.compile(r"^!\[([^\]\n]*)\]\(([^)\n]+)\)$")
_TEX_COMMAND_RE = re.compile(r"\\([A-Za-z@]+)")
_TEX_BEGIN_RE = re.compile(r"\\begin\s*\{\s*([^{}]+?)\s*\}")

# TeX primitives that can touch files/network/shell state, load packages, or
# redefine syntax.  E never executes TeX; rejecting these is defence in depth
# for the handoff to C, whose formula renderer must still apply its own
# command whitelist.
_BLOCKED_TEX_COMMANDS = frozenset({
    "atbegindocument", "atenddocument", "addbibresource", "bibinput",
    "catcode", "csname", "def", "directlua", "documentclass", "edef",
    "else", "endcsname", "everyjob", "fi", "futurelet", "gdef",
    "href", "if", "iffileexists", "iftrue", "iffalse", "immediate",
    "import", "include", "includeonly", "includegraphics", "input",
    "inputiffileexists", "jobname", "let",
    "loadclass", "loop", "lstinputlisting", "makeatletter", "makeatother",
    "newcommand", "newenvironment", "newread", "newwrite", "openin",
    "openout", "or", "output", "pdfobj", "pdfprimitive", "pdfrefximage",
    "pdfximage", "providecommand", "read", "readline", "renewcommand",
    "renewenvironment", "requirepackage", "shellescape", "special",
    "subimport", "url", "usepackage", "verbatiminput", "write", "write18",
    "xdef",
})
_BLOCKED_TEX_ENVIRONMENTS = frozenset({
    "filecontents", "filecontents*", "verbatimwrite",
})


class LayoutError(ValueError):
    """A locatable refusal from :func:`parse` or :func:`paginate`.

    ``line`` is a one-based source line when known.  Row errors carry the
    zero-based ``row_index`` of the input row as well as its ``row_id``.
    """

    def __init__(
        self,
        message: str,
        *,
        code: str,
        line: int | None = None,
        row_id: str | None = None,
        row_index: int | None = None,
    ) -> None:
        self.code = code
        self.line = line
        self.row_id = row_id
        self.row_index = row_index
        location: list[str] = []
        if line is not None:
            location.append(f"line {line}")
        if row_id is not None:
            if row_index is None:
                location.append(f"row id {row_id!r}")
            else:
                location.append(f"row {row_index + 1} (id {row_id!r})")
        text = f"{message} [{code}]"
        if location:
            text = f"{', '.join(location)}: {text}"
        super().__init__(text)


def _is_han(char: str) -> bool:
    code = ord(char)
    return (
        0x3400 <= code <= 0x9FFF
        or 0x20000 <= code <= 0x2A6DF
        or 0x2A700 <= code <= 0x2EBEF
    )


def _parse_error(message: str, line: int, code: str) -> LayoutError:
    return LayoutError(message, code=code, line=line)


def _validate_han_text(text: str, line: int, what: str) -> None:
    if "$" in text:
        raise _parse_error(
            "inline math is not supported; use a standalone $$ display block",
            line,
            "inline_math",
        )
    for char in text:
        if not _is_han(char):
            raise _parse_error(
                f"unsupported character {char!r} in {what}; only Han characters are supported",
                line,
                "unsupported_character",
            )


def _check_formula_fragment(fragment: str, line: int) -> None:
    if "$" in fragment:
        raise _parse_error(
            "unexpected $ inside a display formula", line, "dollar_in_math"
        )
    for char in fragment:
        if (ord(char) < 32 and char != "\t") or ord(char) == 127:
            raise _parse_error(
                f"unsupported control character {char!r} in display formula",
                line,
                "control_character",
            )
    for match in _TEX_COMMAND_RE.finditer(fragment):
        name = match.group(1)
        if name.lower() in _BLOCKED_TEX_COMMANDS:
            raise _parse_error(
                f"TeX command \\{name} is not allowed in a layout formula "
                "(file/network/shell/macro-level commands are refused)",
                line,
                "unsupported_tex_command",
            )
    for match in _TEX_BEGIN_RE.finditer(fragment):
        environment = match.group(1).strip()
        if environment.lower() in _BLOCKED_TEX_ENVIRONMENTS:
            raise _parse_error(
                f"TeX environment {environment!r} is not allowed in a layout formula",
                line,
                "unsupported_tex_environment",
            )


def _image_path(raw: str, line: int) -> str:
    path = raw.strip()
    if not path:
        raise _parse_error("image path is empty", line, "invalid_image_path")
    if path.startswith("/") or "\\" in path:
        raise _parse_error(
            "image path must be a relative path using forward slashes",
            line,
            "invalid_image_path",
        )
    if any(char.isspace() or ord(char) < 32 or ord(char) == 127 for char in path):
        raise _parse_error(
            "image path must not contain whitespace or control characters",
            line,
            "invalid_image_path",
        )
    if any(char in path for char in (":", "?", "#")):
        raise _parse_error(
            "image path must not contain a drive, URL scheme, query, or fragment",
            line,
            "invalid_image_path",
        )
    segments = path.split("/")
    if any(segment in ("", ".", "..") for segment in segments):
        raise _parse_error(
            "image path must be a normalized relative path without '.' or '..' segments",
            line,
            "invalid_image_path",
        )
    basename = segments[-1]
    if not basename.lower().endswith(".png") or len(basename) <= 4:
        raise _parse_error(
            "only relative PNG images are supported", line, "invalid_image_path"
        )
    return path


def _block(line: int, kind: str, value: str) -> dict[str, object]:
    return {
        "id": f"L{line:04d}-{kind}",
        "line": int(line),
        "kind": kind,
        "value": value,
    }


def parse(text: str) -> list[dict[str, object]]:
    """Parse the supported Markdown subset into ordered logical blocks.

    Supported: optional UTF-8 BOM (as the first str character), ``# `` and
    ``## `` headings, blank-line separated Chinese paragraphs, standalone
    ``$$`` display-math blocks (one-line ``$$...$$`` is also accepted), and
    standalone ``![alt](relative.png)`` image lines.  Consecutive non-blank
    body lines are concatenated into one ``text`` block.  A multi-line math
    block is joined with single spaces.

    Errors are :class:`LayoutError` with a one-based source ``line``.
    """
    if not isinstance(text, str):
        raise TypeError("parse() expects text as str; decode UTF-8 input first")
    if text.startswith("\ufeff"):
        text = text[1:]
    normalized = text.replace("\r\n", "\n").replace("\r", "\n")
    blocks: list[dict[str, object]] = []
    paragraph_parts: list[str] = []
    paragraph_start: int | None = None
    in_formula = False
    formula_start: int | None = None
    formula_parts: list[str] = []

    def flush_paragraph() -> None:
        nonlocal paragraph_parts, paragraph_start
        if paragraph_parts:
            blocks.append(_block(int(paragraph_start), "text", "".join(paragraph_parts)))
        paragraph_parts = []
        paragraph_start = None

    for line_number, raw_line in enumerate(normalized.split("\n"), start=1):
        stripped = raw_line.strip()
        if in_formula:
            if stripped == "$$":
                latex = " ".join(part for part in formula_parts if part).strip()
                if not latex:
                    raise _parse_error(
                        "empty display formula", int(formula_start), "empty_math"
                    )
                blocks.append(_block(int(formula_start), "math", latex))
                in_formula = False
                formula_start = None
                formula_parts = []
                continue
            _check_formula_fragment(stripped, line_number)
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
            if (
                len(stripped) >= 4
                and stripped.endswith("$$")
                and stripped.count("$$") == 2
            ):
                latex = stripped[2:-2].strip()
                if not latex:
                    raise _parse_error(
                        "empty display formula", line_number, "empty_math"
                    )
                _check_formula_fragment(latex, line_number)
                blocks.append(_block(line_number, "math", latex))
                continue
            raise _parse_error(
                "display math must be a standalone $$ block with matching delimiters",
                line_number,
                "invalid_math_delimiter",
            )

        if stripped.startswith("#"):
            flush_paragraph()
            match = _HEADING_RE.match(stripped)
            if not match:
                raise _parse_error(
                    "unsupported heading syntax; only '# ' and '## ' are supported",
                    line_number,
                    "invalid_heading",
                )
            level = len(match.group(1))
            heading_text = match.group(2).strip()
            if not heading_text:
                raise _parse_error("empty heading", line_number, "empty_heading")
            _validate_han_text(heading_text, line_number, "heading")
            kind = "h1" if level == 1 else "h2"
            blocks.append(_block(line_number, kind, heading_text))
            continue

        if stripped.startswith("!["):
            flush_paragraph()
            match = _IMAGE_RE.match(stripped)
            if not match:
                raise _parse_error(
                    "unsupported image syntax; expected a standalone ![alt](relative.png) line",
                    line_number,
                    "invalid_image_syntax",
                )
            path = _image_path(match.group(2), line_number)
            blocks.append(_block(line_number, "image", path))
            continue

        if "$" in stripped:
            raise _parse_error(
                "inline math is not supported; use a standalone $$ display block",
                line_number,
                "inline_math",
            )
        _validate_han_text(stripped, line_number, "text")
        if paragraph_start is None:
            paragraph_start = line_number
        paragraph_parts.append(stripped)

    if in_formula:
        raise _parse_error(
            "unclosed $$ display formula", int(formula_start), "unclosed_math"
        )
    flush_paragraph()
    if not blocks:
        raise _parse_error("input contains no supported content", 1, "empty_document")
    return blocks


def _number_value(value: object, *, what: str, error: LayoutError) -> int | float:
    if isinstance(value, bool) or not isinstance(value, numbers.Real):
        raise error.__class__(
            f"{what} must be a finite number",
            code="invalid_dimension",
            line=getattr(error, "line", None),
            row_id=getattr(error, "row_id", None),
            row_index=getattr(error, "row_index", None),
        )
    as_float = float(value)
    if not math.isfinite(as_float):
        raise error.__class__(
            f"{what} must be finite",
            code="invalid_dimension",
            line=getattr(error, "line", None),
            row_id=getattr(error, "row_id", None),
            row_index=getattr(error, "row_index", None),
        )
    return int(value) if as_float.is_integer() else as_float


def _page_dimension(value: object, name: str) -> int | float:
    if isinstance(value, bool) or not isinstance(value, numbers.Real):
        raise LayoutError(
            f"{name} must be a finite number", code="invalid_page_size"
        )
    as_float = float(value)
    if not math.isfinite(as_float):
        raise LayoutError(f"{name} must be finite", code="invalid_page_size")
    return int(value) if as_float.is_integer() else as_float


def _out_number(value: int | float) -> int | float:
    if isinstance(value, numbers.Integral):
        return int(value)
    as_float = float(value)
    if abs(as_float - round(as_float)) <= 1e-9:
        return int(round(as_float))
    return round(as_float, 9)


def _row_error(item: Mapping[str, object], message: str, code: str) -> LayoutError:
    return LayoutError(
        message,
        code=code,
        line=item.get("line") if isinstance(item.get("line"), int) else None,
        row_id=str(item["id"]),
        row_index=int(item["index"]),
    )


def _prepare_rows(rows: Iterable[Mapping[str, object]]) -> list[dict[str, object]]:
    if isinstance(rows, (str, bytes, bytearray)) or not isinstance(rows, Iterable):
        raise LayoutError(
            "rows must be an iterable of mappings", code="invalid_rows"
        )
    items: list[dict[str, object]] = []
    seen: set[str] = set()
    for index, row in enumerate(rows):
        if not isinstance(row, Mapping):
            raise LayoutError(
                f"row {index + 1} must be a mapping", code="invalid_row",
                row_index=index,
            )
        row_id = row.get("id")
        context_id = row_id if isinstance(row_id, str) else None
        if not isinstance(row_id, str) or not row_id.strip():
            raise LayoutError(
                f"row {index + 1} requires a non-empty string id",
                code="invalid_id",
                row_id=context_id,
                row_index=index,
            )
        if row_id in seen:
            raise LayoutError(
                f"duplicate row id {row_id!r}",
                code="duplicate_id",
                row_id=row_id,
                row_index=index,
            )
        seen.add(row_id)
        kind = row.get("kind")
        if not isinstance(kind, str) or kind not in _KINDS:
            raise LayoutError(
                f"unsupported row kind {kind!r}; expected one of {sorted(_KINDS)}",
                code="invalid_kind",
                row_id=row_id,
                row_index=index,
            )
        line = row.get("line")
        context = {
            "id": row_id,
            "index": index,
            "line": line if isinstance(line, int) and not isinstance(line, bool) and line > 0 else None,
        }
        dims: list[int | float] = []
        for field in ("width", "height"):
            if field not in row:
                raise _row_error(context, f"row requires {field}", "invalid_dimension")
            value = _number_value(
                row[field],
                what=f"row {field}",
                error=_row_error(context, "invalid dimension", "invalid_dimension"),
            )
            if float(value) < 1.0:
                raise _row_error(
                    context, f"row {field} must be at least 1 pixel", "invalid_dimension"
                )
            dims.append(value)
        items.append({
            "id": row_id,
            "kind": kind,
            "w": dims[0],
            "h": dims[1],
            "line": context["line"],
            "index": index,
        })
    return items


def paginate(
    rows: Iterable[Mapping[str, object]],
    width: int | float = 1536,
    height: int | float = 2048,
) -> list[list[dict[str, object]]]:
    """Place measured rows on pages without reflowing or re-measuring text.

    Frozen rules:

    * Content area: left/right 120 px, top/bottom 112 px.  Rows start at the
      top of each page.  A 16 px gap separates consecutive rows on a page.
    * Text and headings are left aligned; math and images are centred.
    * An ``h2`` starts a new page (unless already at the top of one).  An
      ``h1``/``h2`` and its first following content row share a page; a
      heading at the end of the document or a heading that cannot be kept
      with its first content row is reported instead of silently isolated.
    * Text/heading rows are never scaled and must already fit the width and
      the page content height.  Math/image rows are reduced uniformly only
      when required to fit the content width/height (or the space left under
      a heading); their aspect ratio is preserved.  They are never enlarged.
    * No empty pages are emitted.  The output preserves row order exactly.

    The returned pages contain only ``id``, ``x``, ``y``, ``width`` and
    ``height``.  Integer inputs give integers unless a scaled media row or a
    half-pixel centring position produces a fractional number.
    """
    width = _page_dimension(width, "width")
    height = _page_dimension(height, "height")
    left = LEFT_MARGIN
    right = width - RIGHT_MARGIN
    top = TOP_MARGIN
    bottom = height - BOTTOM_MARGIN
    content_width = right - left
    content_height = bottom - top
    if content_width <= 0 or content_height <= 0:
        raise LayoutError(
            f"page {width}x{height} leaves no content area after margins",
            code="invalid_page_size",
        )

    items = _prepare_rows(rows)
    if not items:
        return []

    pages: list[list[dict[str, object]]] = []
    page: list[dict[str, object]] = []
    cursor_y: int | float = top

    def finish_page() -> None:
        nonlocal page, cursor_y
        if page:
            pages.append(page)
        page = []
        cursor_y = top

    def place(item: Mapping[str, object], w: int | float, h: int | float) -> None:
        nonlocal cursor_y
        y = top if not page else cursor_y + ROW_GAP
        if item["kind"] in _MEDIA:
            x = left + (content_width - w) / 2.0
        else:
            x = left
        page.append({
            "id": item["id"],
            "x": _out_number(x),
            "y": _out_number(y),
            "width": _out_number(w),
            "height": _out_number(h),
        })
        cursor_y = y + h

    def fit_media(
        item: Mapping[str, object],
        max_width: int | float,
        max_height: int | float,
    ) -> tuple[int | float, int | float]:
        if max_width < 1 or max_height < 1:
            raise _row_error(
                item,
                "no room remains for this formula/image inside the content area",
                "media_no_room",
            )
        original_w = float(item["w"])
        original_h = float(item["h"])
        scale = min(1.0, float(max_width) / original_w, float(max_height) / original_h)
        placed_w = original_w * scale
        placed_h = original_h * scale
        if placed_w > float(max_width) + _EPS or placed_h > float(max_height) + _EPS:
            raise _row_error(
                item,
                "formula/image scaling could not satisfy the content area",
                "media_scale_failed",
            )
        if placed_w < 1.0 - _EPS or placed_h < 1.0 - _EPS:
            raise _row_error(
                item,
                "formula/image cannot fit at least one pixel in each direction without distortion",
                "media_too_small",
            )
        return _out_number(placed_w), _out_number(placed_h)

    index = 0
    total = len(items)
    while index < total:
        item = items[index]
        if item["kind"] in _HEADINGS:
            run_end = index
            while run_end < total and items[run_end]["kind"] in _HEADINGS:
                run_end += 1
            if run_end >= total:
                raise _row_error(
                    item,
                    "heading is not followed by a content row; isolated headings are not laid out",
                    "orphan_heading",
                )
            heading_run = items[index:run_end]
            content = items[run_end]
            for heading in heading_run:
                if heading["kind"] == "h2" and heading is not heading_run[0]:
                    raise _row_error(
                        heading,
                        "h2 must begin a page and cannot follow another heading in the same kept group",
                        "heading_sequence",
                    )
                if float(heading["w"]) > float(content_width):
                    raise _row_error(
                        heading,
                        f"heading width {heading['w']} exceeds content width {content_width}; C must wrap it first",
                        "row_too_wide",
                    )
                if float(heading["h"]) > float(content_height):
                    raise _row_error(
                        heading,
                        f"heading height {heading['h']} exceeds page content height {content_height}",
                        "row_too_tall",
                    )
            if content["kind"] in _MEDIA:
                content_w, content_h = fit_media(content, content_width, content_height)
            else:
                if float(content["w"]) > float(content_width):
                    raise _row_error(
                        content,
                        f"row width {content['w']} exceeds content width {content_width}; C must wrap text before pagination",
                        "row_too_wide",
                    )
                if float(content["h"]) > float(content_height):
                    raise _row_error(
                        content,
                        f"row height {content['h']} exceeds page content height {content_height}",
                        "row_too_tall",
                    )
                content_w, content_h = content["w"], content["h"]

            heading_sum = sum(float(h["h"]) for h in heading_run)
            available_for_content_h = float(content_height) - heading_sum - ROW_GAP * len(heading_run)
            if content["kind"] in _MEDIA:
                if float(content_h) > max(0.0, available_for_content_h) + _EPS:
                    content_w, content_h = fit_media(
                        content, content_width, available_for_content_h
                    )
            group_total = sum(float(h["h"]) for h in heading_run) + float(content_h) + ROW_GAP * len(heading_run)
            if group_total > float(content_height) + _EPS:
                if content["kind"] in _MEDIA:
                    raise _row_error(
                        content,
                        "formula/image cannot be kept with the preceding heading inside one page",
                        "heading_group_too_tall",
                    )
                raise _row_error(
                    content,
                    "first content row cannot be kept with the preceding heading inside one page",
                    "heading_group_too_tall",
                )

            starts_h2 = heading_run[0]["kind"] == "h2"
            if starts_h2 and page:
                finish_page()
            elif page:
                candidate_top = cursor_y + ROW_GAP
                if candidate_top + group_total > float(bottom) + _EPS:
                    finish_page()
            if not page and top + group_total > float(bottom) + _EPS:
                raise _row_error(
                    heading_run[0],
                    "heading group is taller than a fresh page",
                    "heading_group_too_tall",
                )
            for heading in heading_run:
                place(heading, heading["w"], heading["h"])
            place(content, content_w, content_h)
            index = run_end + 1
            continue

        w, h = item["w"], item["h"]
        if item["kind"] in _MEDIA:
            w, h = fit_media(item, content_width, content_height)
        else:
            if float(w) > float(content_width):
                raise _row_error(
                    item,
                    f"row width {w} exceeds content width {content_width}; C must wrap text before pagination",
                    "row_too_wide",
                )
            if float(h) > float(content_height):
                raise _row_error(
                    item,
                    f"row height {h} exceeds page content height {content_height}",
                    "row_too_tall",
                )
        if page and cursor_y + ROW_GAP + float(h) > float(bottom) + _EPS:
            finish_page()
        place(item, w, h)
        index += 1

    if page:
        finish_page()
    return pages
