# 第十七轮 E · `layout.document` 纯排版模块

`API_VERSION = round17-layout-v1`。只依赖 Python 标准库；正式组件从 `tools/handwriting` 根按 `layout.document` 导入：

```python
from layout.document import parse, paginate, LayoutError, API_VERSION
```

本模块不做渲染、不读图片、不读字体、不运行 TeX、不联网。C 负责读取 Markdown、生成插图 PNG、实测行框与最终绘制。

## 1. 冻结接口

```python
parse(text: str) -> list[dict]
paginate(rows, width=1536, height=2048) -> list[list[dict]]
```

- `parse` 返回有序块列表，每项恰有 `id`、`line`、`kind`、`value` 四个字段。
  - `line` 从 1 起，是块的起始源行；多行公式取开头 `$$` 所在行，段落取首行。
  - `kind` 为 `h1`、`h2`、`text`、`math`、`image`。
  - `value` 为标题/正文文字、公式源码或相对图片路径。
  - `id` 由块起始行与 kind 确定性生成，如 `L0001-h1`、`L0003-text`、`L0005-math`，全稿唯一、随原序递增。
- `paginate` 输入为 C 渲染后的行框序列，每项字段 `id`、`kind`、`width`、`height`；额外字段忽略。可选 `line` 仅用于错误定位，不参与排布。
  - `id` 必须是非空字符串且在整次调用内唯一。
  - `width`、`height` 为正的有限像素数值（至少 1）。建议整数；等比缩放结果可能为浮点数。
- `paginate` 返回按页分组的列表，每页为有序 dict 列表，每项恰有 `id`、`x`、`y`、`width`、`height`；坐标是行框左上角像素。输入中的每一行按原序出现且只出现一次。

## 2. `parse` 支持的 Markdown 子集

输入为已解码的 `str`；若首字符是 UTF-8 BOM (`\ufeff`) 会忽略。`\r\n` 与 `\r` 归一为 `\n`；行号按物理行计。

- `# 一级标题`、`## 二级标题`：仅这两种；`###`、无空格 `#`、空标题均报错。标题文字只允许汉字。
- 空行分段的中文正文：连续非空物理行直接首尾相接组成一个 `text` 块；正文只允许汉字。ASCII 标点/空格、列表、引用、强调、链接、HTML、代码围栏、表格等都会以源行号报错。
- 独立公式：
  - 单独一行的 `$$` 开始，后续到单独一行的 `$$` 结束，块内可有多行；去每行首尾空白后以单个空格连接。
  - 也接受同一物理行完整闭合的 `$$...$$`。
  - 空公式、未闭合、`$` 出现在公式内、开头 `$$` 但分隔符不完整均报错。
  - 公式源码按原序保留；`parse` 不解释公式、不检查命令白名单。它另外拒绝文件/网络/shell/宏定义类 TeX 原语（如 `\input`、`\include`、`\openin`、`\write`、`\catcode`、`\def`、`\usepackage`、`\href`、`\includegraphics` 等）及 `filecontents` 环境（大小写不敏感）。C 的公式渲染器仍必须执行自己的受支持命令白名单；E 的拒绝只是纵深防御，不是完整 TeX 安全边界。
- 图片：必须单独成行 `![alt](relative/path.png)`；`alt` 不进入返回值，`value` 为路径。路径必须是以 `/` 分隔、不含空段/`.`/`..`/反斜杠/盘符/协议/查询/片段/空白/控制字符的普通相对路径，且文件名为 `.png`（大小写不敏感）。`![x](../a.png)`、`![x](https://...)`、`![x](a.jpg)`、行内图片均报错。`parse` **不读取文件、不解析符号链接**；C 必须把路径解析到输入目录内并确认是普通 PNG（拒绝链接、目录逃逸和网络）。
- 空文档、只有空白的文档、不支持的字符或语法均抛出 `LayoutError`，带一基源行号。
- 不支持：行内 `$...$`、公式与正文同行的其他混排、更高级标题、Markdown 列表/强调/链接/HTML、图片之外的行内元素、任意文件读写、TeX 执行、外部资源。

## 3. `paginate` 排布规则

默认页 1536×2048；边距固定：

- 左/右边距 120，上/下边距 112；正文可用宽 `width - 240`（默认 1296），可用高 `height - 224`（默认 1824）。
- 每页第一行从 `y = 112` 开始；同页相邻行固定间隔 `ROW_GAP = 16`。不做整页垂直居中。
- `h1`/`h2` 与紧随其后的第一个非标题行（标题串整体）必须在同一页，避免孤立标题。若当前页剩余高度不足，整个标题组移到新页；若标题串之后没有正文、或标题组在全新页仍放不下，明确报错。`h2` 必须是该标题组首行；`h2` 在当前页已有内容时强制另起新页，空页不会再开一张空页。`h1` 不强制另起页。
- `text`、`h1`、`h2` 行不缩放：C 必须先按实测宽度拆行。`width` 超过可用宽报 `row_too_wide`，`height` 超过可用高报 `row_too_tall`。标题可被 C 拆成多个同 kind 行，它们作为连续标题组处理。
- `math`、`image` 行：
  - 仅在需要时等比缩小（`scale = min(1, 可用宽/原宽, 可用高/原高)`），绝不放大；返回缩放后的比例尺寸（可能为浮点数，比例精确保留到浮点精度）。
  - 在正文宽内水平居中；正文与标题左对齐在 `x = 120`。
  - 若公式/图片紧跟标题，为保证标题与首行同页，会进一步等比缩小到标题下方可用高度，仍保持比例。
  - 缩放后宽或高不足 1 px、或标题占满高度导致无可用空间、或标题组超过整页可用高度时明确报错，不裁切、不重叠。
- 输入超过一页时按行自然续页；不丢行、不重排、不拆行、不改比例。`h2` 所在新页第一行坐标 `y = 112`。
- 返回页码无空页；`rows` 为空时返回 `[]`。

## 4. 错误

统一异常：

```python
class LayoutError(ValueError):
    code: str
    line: int | None       # parse 错误必有；paginate 在输入行带 line 时提供
    row_id: str | None     # paginate 行错误
    row_index: int | None  # 输入 rows 的 0 基下标
```

`str(error)` 以 `line N` / `row N (id '...')` 开头，并以 `[code]` 结尾。常见 `code`：

- `parse`：`inline_math`、`invalid_heading`、`unsupported_character`、`invalid_math_delimiter`、`dollar_in_math`、`unclosed_math`、`empty_math`、`control_character`、`unsupported_tex_command`、`unsupported_tex_environment`、`invalid_image_syntax`、`invalid_image_path`、`empty_document`。
- `paginate`：`invalid_page_size`、`invalid_rows`、`invalid_row`、`invalid_id`、`duplicate_id`、`invalid_kind`、`invalid_dimension`、`row_too_wide`、`row_too_tall`、`orphan_heading`、`heading_sequence`、`heading_group_too_tall`、`media_no_room`、`media_too_small`、`media_scale_failed`。

## 5. 给 C 的调用示例

C 读入 UTF-8（允许 BOM），先用真实字体/公式/图片得到每个渲染行的像素尺寸，再把每个拆行作为独立 `row` 交给 `paginate`。拆行必须使用唯一 id；建议 `<parse id>-r<序号>`，并把块 `line` 一并带入便于诊断：

```python
from layout.document import parse, paginate, LayoutError

text = path.read_text(encoding="utf-8-sig")       # C 负责读取与解码
blocks = parse(text)                               # 不读任何文件

rows = []
for block in blocks:
    if block["kind"] in {"text", "h1", "h2"}:
        # C 用自己的字体实测宽度并断行；下面仅示范如何形成行框
        for line_no, (line, px_w, px_h) in enumerate(wrap_with_measured_width(block), 1):
            rows.append({
                "id": f'{block["id"]}-r{line_no}',
                "kind": block["kind"],
                "width": px_w,
                "height": px_h,
                "line": block["line"],              # 可选，供错误定位
            })
    elif block["kind"] == "math":
        png = render_formula(block["value"])       # C 的公式渲染，E 不参与
        rows.append({"id": block["id"], "kind": "math",
                     "width": png.width, "height": png.height, "line": block["line"]})
    else:                                           # image
        png = read_regular_png_inside_input_dir(block["value"])  # C 必须做路径/链接校验
        rows.append({"id": block["id"], "kind": "image",
                     "width": png.width, "height": png.height, "line": block["line"]})

pages = paginate(rows, width=1536, height=2048)
for page_no, page in enumerate(pages, 1):
    for box in page:
        draw_row(page_no, box["id"], box["x"], box["y"], box["width"], box["height"], rows_by_id[box["id"]])
```

- `wrap_with_measured_width`、`render_formula`、`read_regular_png_inside_input_dir`、`draw_row` 是 C 的职责，本模块不提供。
- 每个被拆出的文字行重复传原 kind（例如都是 `text`）；标题拆成多行时也重复 `h1`/`h2`。C 必须保证每个标题文字行宽度不超过 1296（或 C 自定页宽时的可用宽）。
- `rows` 顺序即阅读顺序；`paginate` 不根据 `id` 排序。

## 6. 安全与未验边界

- `document.py` 只导入 `math`、`numbers`、`re`、`collections.abc`；无文件、路径、网络、子进程或 TeX 调用。
- 不验证公式命令是否被 C 的数学渲染器支持；不校验公式括号/环境闭合（该部分由 C 的渲染器负责，C 必须用源行号或块 id 报告失败）。
- 不做图片尺寸解码、文件存在/符号链接/输入目录约束；C 必须完成该验证。
- 不替代 C 的字体实测断行；不接受需要转义的 Markdown；不渲染真实笔迹，页框示意只验证坐标与顺序。
- 页面尺寸可由调用方调整；边距常量固定。

## 7. 可直接运行的示例与第十七轮 E 验证证据

- 示例：[example.py](example.py)。在 `tools/handwriting` 运行 `python -B -m layout.example`，会解析含标题、正文与两条公式的小稿，生成 6 个合成测量行框并输出 2 页坐标；最后演示行内公式被 `LayoutError` 拒绝。完整输出见 [example.log](../../../target-round17/E/run-001/logs/example.log)。
- 冻结哈希：`document.py` SHA-256 `9E66EFFE4C99830208ECF293A360BF61CD11B74BB9272FBB03E2E15D133B0910`；`__init__.py` SHA-256 `B0268327D34188B47CF64F8A860950DDB5FC8028EF2BD954B1D7EAEA94130D2A`。`example.py`、本 README 与运行测试是在冻结后新增/补充，不改接口文件。
- 本轮合成验证（仅 E 独立测试，尺寸为合成测量值，不是 C 的实际字体测量；真实笔迹/公式像素/成品整页由 C 或 A 核对）：
  - [页框示意 HTML](../../../target-round17/E/run-001/page-frames.html)：样稿 2 页、长稿 5 页及超宽公式/高竖图/标题随首行三个边界案例；内联 SVG、无脚本、无远程资源。联系图：[页框-样稿](../../../target-round17/E/run-001/page-frames-sample.png)、[页框-长稿](../../../target-round17/E/run-001/page-frames-long.png)。
  - [verify_layout.py](../../../target-round17/E/run-001/verify_layout.py) 与 [verify-summary.json](../../../target-round17/E/run-001/results/verify-summary.json)：**2562 项检查通过**。样稿 19 行 → 2 页（10/9 行）；统一长稿 59 行 → 5 页（13/13/13/11/9 行），九式行框与 800×400 插图均在版心内、比例保持；长段合成稿 31 行 → 3 页（13/13/5 行）；追加行后既有页坐标完全不变；全部负向错误 code/行号/行 id 与严格媒体缩放/错误定位有用例。完整控制台见 [verify-layout.log](../../../target-round17/E/run-001/logs/verify-layout.log)。
  - 统一长稿与合成图：[fixtures/long.md](../../../target-round17/E/run-001/fixtures/long.md)、[fixtures/figure.png](../../../target-round17/E/run-001/fixtures/figure.png)、[fixture-meta.json](../../../target-round17/E/run-001/fixtures/fixture-meta.json)。长稿构造：共同样稿第一节首段重复 40 段、保留全部九式，并在第二节前插入 `![示意图](figure.png)`；共 59 块（h1/h2 各 1、text 47、math 9、image 1）。
- 未验项：本模块不渲染真实笔迹；C 的真实字体/公式/图片尺寸、真实 PNG/PDF 样张与三件套联测由 C/A 完成；E 未修改正式引擎、P0、旧环境或其他线。分页规则、标题组处理与媒体缩放只在本轮合成尺寸与页框上验证，其他字体/页宽/输入需另行回归。
