#!/usr/bin/env python3
"""Directly runnable example for the frozen layout API.

From ``tools/handwriting``::

    python -B -m layout.example

It parses a tiny Markdown text and paginates synthetic measured boxes.  C must
replace the fixed sizes below with widths/heights measured from its own
rendered Chinese, formula and image blocks.
"""
from __future__ import annotations

import json

from .document import API_VERSION, LayoutError, paginate, parse

TEXT = """# 简谐运动

质点沿水平直线振动

$$
x(t) = A\\cos(\\omega t + \\varphi)
$$

## 计算与检验

最后检查分段函数在零点处的取值

$$
s(t) = \\begin{cases} A\\cos(\\omega t), & t \\ge 0 \\\\ 0, & t < 0 \\end{cases}
$$
"""


def main() -> int:
    blocks = parse(TEXT)
    print(f"{API_VERSION}: {len(blocks)} blocks")
    rows = []
    for block in blocks:
        kind = block["kind"]
        if kind in ("h1", "h2"):
            width, height = len(block["value"]) * 80, 143
            row_id = block["id"] + "-r01"
        elif kind == "text":
            width, height = len(block["value"]) * 72, 121
            row_id = block["id"] + "-r01"
        else:
            width, height = 558, 89
            row_id = block["id"]
        rows.append({"id": row_id, "kind": kind, "width": width, "height": height,
                     "line": block["line"]})

    pages = paginate(rows, width=1536, height=2048)
    print(f"rows={len(rows)} pages={len(pages)}")
    print(json.dumps(pages, ensure_ascii=False, indent=2))

    try:
        parse("行内 $x$ 公式")
    except LayoutError as error:
        print(f"refused with line {error.line}, code {error.code}: {error}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
