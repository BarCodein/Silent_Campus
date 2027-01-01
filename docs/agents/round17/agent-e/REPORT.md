# 第十七轮 E · 文档排版

- 线：DPSK E（文档解析与分页）。
- STARTED：2027-01-01 01:08:00 +08:00（北京时间）。
- 基线：`STATE=RUNNING`，`BASE=HEAD=724f8951660f157541f6ceb29a8031965b17aba3`。
- 开工前 `git status --short`：工作树已有其他对话/其他线的修改与未跟踪文件；本线不覆盖、不暂存、不重置。`tools/handwriting/`、`target-round17/` 尚不存在，本线将新建 `tools/handwriting/layout/` 与 `target-round17/E/run-001/`。
- 范围：只写本 REPORT、`tools/handwriting/layout/`、`target-round17/E/全新运行号/`。只读复用本轮许可内本机资料与依赖，仅合成稿；不下载、安装、上传、训练、打包第三方资产，不操作实站、不调用外部模型、不读私人材料、不派子任务、不改共享索引/分支/HEAD、不覆盖他线。
- 任务：从 R16 双页稿研究 `docs/research/pen-mix-r16.md` 提炼纯排版模块；按第十七轮 DELIVERY 提供 `layout/document.py` 的 `parse(text)` 与 `paginate(rows, width=1536, height=2048)`，先冻结接口并写 `READY_API`，再做长稿/公式/插图/超界验证与页框示意。

## READY_API

- 公布时间：2027-01-01 01:13:44 +08:00（北京时间）。核对时 `STATE=RUNNING`、`HEAD=BASE=724f8951660f157541f6ceb29a8031965b17aba3`。
- 接口版本：`round17-layout-v1`（`layout.document.API_VERSION`）。
- 入口与导入：`tools/handwriting/layout/document.py`；从 `tools/handwriting` 根导入 `from layout.document import parse, paginate, LayoutError, API_VERSION`。依赖仅 Python 标准库（`math`、`numbers`、`re`、`collections.abc`），不导入 `tools/p0`、不读文件、不调用网络/子进程/TeX。
- 文件摘要（冻结时）：
  - `tools/handwriting/layout/document.py`，25440 字节，SHA-256 `9E66EFFE4C99830208ECF293A360BF61CD11B74BB9272FBB03E2E15D133B0910`
  - `tools/handwriting/layout/__init__.py`，134 字节，SHA-256 `B0268327D34188B47CF64F8A860950DDB5FC8028EF2BD954B1D7EAEA94130D2A`
  - 契约文档 `tools/handwriting/layout/README.md`（冻结时可另补充示例/证据，不改接口语义）。
- 冻结签名：
  - `parse(text: str) -> list[dict]`：返回有序块，每项字段 `id`、`line`、`kind`、`value`；`kind ∈ {h1,h2,text,math,image}`；`line` 一基。`id` 由起始行与 kind 生成（如 `L0005-math`），全稿唯一。仅支持 `#`/`##` 标题、空行分段的中文正文、独立 `$$` 公式块（含单物理行 `$$...$$`）与独立 `![alt](relative.png)` 图片行。支持多行公式以单空格连接；不支持语法、行内 `$`、非汉字正文、图片逃逸/链接/非 PNG、空/未闭合公式、危险 TeX 原语等抛出 `LayoutError`，带源行号。
  - `paginate(rows, width=1536, height=2048) -> list[list[dict]]`：输入每项 `id`、`kind`、`width`、`height`（实际像素，唯一 id；可带 `line` 仅用于诊断）；输出每页有序行框，字段仅 `id`、`x`、`y`、`width`、`height`（左上角）。左右边距 120、上下 112，正文可用宽默认 1296、高默认 1824；固定行间隙 16；每页从 `y=112` 顶部向下排（不整页垂直居中）。
  - 分页：`h2` 在页首已有内容时强制另起页、不在空页上再开空页；`h1`/`h2` 与紧随的首个非标题行（连续标题串整体）必须同页，放不下则整组后移；标题串后无正文、标题组超出一页或 `h2` 位于非首标题组时报错。`text`/标题不缩放，超宽/超高报错；`math`/`image` 仅在必要时等比缩小（不放大），水平居中，标题组内继续为保证标题与首行同页而等比缩小；缩放后不足 1 px 或缺空间明确报错。输出不丢行、不重排、保持原序与唯一出现。
  - 异常：`LayoutError(ValueError)`，属性 `code`、`line`、`row_id`、`row_index`；消息含 `line N` 或 `row N (id '...')` 与 `[code]`，可定位。
- 冻结前已完成冒烟/边界验证：样稿 19 块（8 text、9 math、h1/h2 各 1）、两页分页；宽公式 3000×200→1296×86.4、竖图 400×3000→243.2×1824 等比；标题与竖图同页时竖图缩至 222×1665；H2 另起页、标题组整体后移；超宽/超高、孤立标题、重复 id、非法 kind/维度、极窄媒体、TeX 原语、图片逃逸等负向用例均返回预期 code 与行/行号。此段为冻结前测试摘要；长稿、页框示意与完整证据在冻结后继续补充。
- 冻结声明：以上签名与字段语义自本时刻冻结。后续只做兼容实现缺陷修正（若有，将在最终 REPORT 明确记录新摘要与原因），不改字段、返回形状、边距或分页/缩放语义。

## 冻结后独立工作与验证结果

**STATUS=READY**（本线纯排版模块、契约与合成验证完成；C/A 的真实笔迹、真实尺寸与成品整页联测未在本线执行，见“未验项”）。

- 冻结后未修改接口文件：`document.py` 与 `__init__.py` 的 SHA-256 仍为上方 READY_API 所报；最终 `verify_layout.py` 每次断言这两个摘要均通过。冻结后新增/补充的是 `layout/README.md`、可直接运行的 `layout/example.py` 与本线运行目录中的测试/页框证据，以及本 REPORT。
- 交付入口：`tools/handwriting/layout/document.py`（`parse`、`paginate`、`LayoutError`、`API_VERSION`），从 `tools/handwriting` 根按 `from layout.document import parse, paginate` 导入。`layout/README.md` 含完整契约、错误码和给 C 的调用示例；`layout/example.py` 可直接运行。
- 运行目录：`target-round17/E/run-001/`，最终 **16 个文件、172,317 字节**（全部为本线合成输入、脚本、日志、结果与页框示意）。临时 `tmp/`、`mpl/` 已删除，无 `__pycache__`、无后台作业/进程/缓存服务。

### 解析（parse）

- 共同样稿 `docs/agents/round16/sample.md`（SHA-256 `9583942c…d255a382`）解析为 **19 块**：h1 1、h2 1、text 8、math 9；块起始行序列 `[1,3,5,9,13,15,19,21,25,27,31,33,35,39,41,45,47,51,53]`，原序保持；9 个公式 `value` 与原文逐字符一致（含 pmatrix、cases 两个多行结构源式）。
- 统一长稿 `fixtures/long.md`（SHA-256 `85265919…d87298`，1905 字节）：第一节首段重复 **40 段**，在第二节前插入独立图片行，保留全部九式与两节。解析为 **59 块**：h1 1、h2 1、text 47、math 9、image 1；首段重复数、九式内容、图片位于 H2 前一行均经断言。
- 补充长段稿 `fixtures/wrap.md`（SHA-256 `a370be5b…11fd92`）：单段 540 汉字；解析为 h1+text 两块。合成测量按 18 字/行拆成 30 个 text 行 + 1 个 h1 行，共 31 行，验证 C 拆行后的排版输入。
- 解析支持：BOM、CRLF、空行分段、连续非空正文行拼接、多行公式以单空格连接、单物理行 `$$…$$`、独立相对 PNG 图片行（`.png` 大小写均可）。中文正文与标题仅接受汉字，且拒绝行内 `$`、`###`、列表、HTML、强调、链接、非汉字、空公式、未闭合公式、公式内含 `$`、越界/绝对/URL/反斜杠/非 PNG 图片路径及文件/网络/shell/宏定义类 TeX 原语；29 个负向用例全部返回预期 `code` 与一基源行号。
- `parse` 不读取文件、不解析符号链接、不调用 TeX/网络/子进程；图片文件的实际存在性、普通文件与符号链接校验由 C 在输入目录内完成（README 已明确）。

### 分页（paginate）

合成测量值（E 独立验证用，非真实笔迹）：正文 72 px/字 × 121 高，标题 80 px/字 × 143 高，九式依次取 R16 研究记录的尺寸 558×89、231×60、233×73、177×50、222×114、176×119、380×86、224×176、684×193；插图 800×400。脚本 `verify_layout.py` 的最终运行 **2562 项断言全部通过**（exit 0，日志 `logs/verify-layout.log`，结果 `results/verify-summary.json`）：

- **样稿**：19 个合成行框 → **2 页**，每页 10 / 9 行；H1 在第 1 页 `y=112`，H2 在第 2 页 `y=112`；9 个公式行框均在版心内。
- **统一长稿**：59 行 → **5 页**，每页 13 / 13 / 13 / 11 / 9 行。九式行框全部落在版心内、大小/比例不变；800×400 插图落在第 4 页（`x=368, y=1263`），下一行 H2 强制第 5 页从 `y=112` 开始，没有空页；全部 59 行按原序各出现一次。边界断言逐项核对页左右 120/上下 112、同页相邻行固定 16 px 间隔、无重叠、无越界。
- **长段稿**：31 个按测量宽拆出的行 → **3 页**（13 / 13 / 5 行）；标题 h1 与其后首个正文行同在第 1 页；全部行保留。
- **跨页稳定性**：同输入重复调用结果逐坐标相同；在长稿/长段稿末尾追加 3 行或 1 行后，既有页的全部行框与坐标完全不变（只在后部续排），未发生重排、越界或丢行。
- **标题与孤立标题**：H2 在已有内容后强制另起页；H2 在文首不产生空页；页底放不下的 H1 连同首行整组后移；文档末尾无内容的标题、标题组超过可用高、连续标题中非首行 H2 均明确报 `orphan_heading` / `heading_group_too_tall` / `heading_sequence`，不静默留下孤立标题。
- **超宽/竖图与比例**：宽 3000×200 的公式缩为 1296×86.4（`x=120`）；高 400×3000 的图片缩为 243.2×1824（`x=646.4`）；在 H2 下为保证标题与首行同页缩为 222×1665（`x=657, y=271`），全部保持原始宽高比，不放大、不裁切。800×400 正常图不缩放并水平居中；自定义 1000×1500 页宽高时 800×400 图等比缩为 760×380。极端细长媒体缩放后不足 1 px 或缺空间明确报错。
- **负向**：文本/标题超宽 1297 或超高 1825、标题组过高、空标题组、重复 id、非映射行、缺字段、非数值/布尔/NaN/零/负尺寸、非法 kind、非法页宽高、极端媒体、无空间媒体共数十个用例全部返回 `LayoutError`；行级错误带输入 0 基行索引、唯一 id 与可选源行号，`str(error)` 含 `row N (id '…')` 与 `[code]`。
- **纯标准库/安全**：AST 断言 `document.py` 只导入 `__future__`、`math`、`numbers`、`re`、`collections.abc`，无 `open/exec/eval/compile/__import__` 调用、无 `tools/p0` 引用；`parse` 只把输入 `str` 当数据，`paginate` 只做算术。`document.py` 摘要与冻结值一致。

### 示例与页框

- `example.py` 用 `python -B -m layout.example` 实际运行 exit 0：6 块 → 2 页，打印完整行框；末尾演示行内公式被拒绝（`line 1, code inline_math`）。完整日志 `logs/example.log`。
- [页框示意 HTML](../../../../target-round17/E/run-001/page-frames.html) 为自包含离线页面（11 个内联 SVG、5 个本地相对链接全部可达、84 个唯一 id、0 个 script、0 个远程 URL、0 个图片/脚本外链）：样稿 2 页、长稿 5 页、超宽公式 1 页、H2+高竖图 1 页、标题随首行 2 页；仅示意坐标/行框，不是实际笔迹。对应联系图：[样稿](../../../../target-round17/E/run-001/page-frames-sample.png)（802×606）、[长稿](../../../../target-round17/E/run-001/page-frames-long.png)（1948×606），已目检；框体、顺序与分页与 `paginate()` 返回一致。
- 页框中的 9 式、800×400 插图、行距、页边距、标题位置均来自 `verify_layout.py` 同一合成行框；真实字体/公式/插图渲染不在 E 线（C 或 A 核对）。

### 指纹（SHA-256，2027-01-01 01:18 最终复核）

| 文件 | 字节 | SHA-256 |
|---|---:|---|
| `tools/handwriting/layout/document.py` | 25440 | `9E66EFFE4C99830208ECF293A360BF61CD11B74BB9272FBB03E2E15D133B0910` |
| `tools/handwriting/layout/__init__.py` | 134 | `B0268327D34188B47CF64F8A860950DDB5FC8028EF2BD954B1D7EAEA94130D2A` |
| `tools/handwriting/layout/README.md` | 12125 | `F77AC085FBF1A99705ED5D9316F0EA37650786BF4D5375ABC8AC50F4B6C47C3D` |
| `tools/handwriting/layout/example.py` | 1737 | `C1C9B3485365D61D0373A54AAC9406E1AD8D7D8E94C1E300C89D227ABF18BFEE` |
| `target-round17/E/run-001/verify_layout.py` | 31219 | `60E52FAD352F145FA8E9C5735FE5961797F9973097499E21C9F900F78906F967` |
| `target-round17/E/run-001/prepare_fixtures.py` | 3643 | `461C52280AD1BFE945279E5EA34434CEB706EBFD3C4458113444942213F1A268` |
| `target-round17/E/run-001/make_page_frames.py` | 19676 | `755DE0640A224B8D864147A94F9844A0EB66E966354BCFB4C8847D725FF8A7B7` |
| `target-round17/E/run-001/fixtures/long.md` | 1905 | `85265919E9D9F1C5AB68EF2C4989A12990C4A2DE1ED2DB7A32DDFD07F0D87298` |
| `target-round17/E/run-001/fixtures/figure.png` | 6698 | `F106E3FE79FBF5F851C0E582A8BB0711749B8E0BC906E48B289FFFE96EE42AC4` |
| `target-round17/E/run-001/page-frames.html` | 55610 | `FF67876E62489873EC865DABC4EFBE3E0E29BD1DECEF3D9A51902B940986AC2F` |

## 复现命令与输入

在仓库根目录，使用既有只读 R12 venv Python（3.13.5；只读，未安装/修改），并设置：

```powershell
$py = (Resolve-Path 'target-round12\E\venv\Scripts\python.exe').Path
$env:PYTHONDONTWRITEBYTECODE = '1'
$env:PYTHONNOUSERSITE = '1'
$env:PYTHONUTF8 = '1'
$env:TEMP = (Join-Path (Resolve-Path 'target-round17\E\run-001').Path 'tmp')
$env:TMP = $env:TEMP
$env:MPLCONFIGDIR = (Join-Path (Resolve-Path 'target-round17\E\run-001').Path 'mpl')
New-Item -ItemType Directory -Path $env:TEMP,$env:MPLCONFIGDIR -Force | Out-Null
& $py -B 'target-round17\E\run-001\prepare_fixtures.py'
& $py -B 'target-round17\E\run-001\verify_layout.py'
$env:PYTHONPATH = (Resolve-Path 'tools\handwriting').Path
& $py -B -m layout.example
Remove-Item Env:PYTHONPATH
& $py -B 'target-round17\E\run-001\make_page_frames.py'
```

（`prepare_fixtures.py` 只读 `docs/agents/round16/sample.md` 并覆写本线 `fixtures/`；`verify_layout.py` 读共同稿与本线 fixtures，写 `results/verify-summary.json`；`make_page_frames.py` 写页框 HTML/PNG 与 `results/page-frame-summary.json`；全部只写 `target-round17/E/run-001/`。测试完成后可删除运行目录内 `tmp/`、`mpl/`。）

- 输入：只读共同样稿 [docs/agents/round16/sample.md](../../../../docs/agents/round16/sample.md)，SHA-256 `9583942c65da0325f9f62396a058f906773a2c9b83a73d0a7bbf5441d255a382`；R16 混排研究只读；未读取/写入私人材料。合成 fixture 元数据：`fixtures/fixture-meta.json`。
- 调用方示例与契约：[tools/handwriting/layout/README.md](../../../../tools/handwriting/layout/README.md)、[example.py](../../../../tools/handwriting/layout/example.py)。

## 失败、修正与验证投入

- **接口冻结前**：开发中做过样稿/边界冒烟；`document.py` 在冻结后未发现缺陷、未修改。首次冻结前冒烟发现并补齐了“标题组首个非媒体正文行超宽/过高校验”，之后才写入 READY_API 摘要。
- **测试脚本自身缺陷（非模块缺陷）**：`verify_layout.py` 首跑把拆行后的 `h1/h2` id 后缀误当 kind（实际 id 为 `…-h1-r01`），第二次运行 `verify_pages` 自定义页尺寸仍按默认 1536 宽检查居中；均已修正测试断言后通过。保留经过与最终通过日志 `logs/verify-layout.log`（早期控制台输出未单独留档，失败仅发生在测试断言、未产生错误布局或文件）。
- **日志截断**：首次运行 `layout.example` 时外层管道使用 `Select-Object -First 18`，导致日志只保留了前 18 行；已完整重跑并验证 exit 0、`pages=2` 与错误拒绝行均在 `logs/example.log`（非程序缺陷）。
- **开关校验命令**：一次前缀比较脚本误把 `BASE=` 与 `HEAD=` 前缀相比而提前退出，未创建文件；改为哈希比较后重跑，开工前与每批均正常。 
- **未发现/未报告旧环境写入**：R12 `site-packages` 29846 个文件在 STARTED 后修改数为 **0**；`tools/handwriting/layout` 与运行目录无 `__pycache__`；未运行 TeX、模型、Holograph/PenGPT/Md2Handwriting；仅用 R12 Python/Pillow 生成合成图与页框。
- **测试/验证投入**：L1/L2 本线纯模块验证（parse/paginate 单元、边界、负向、静态纯度、页框静态检查与目检），运行验证约 6 分钟，约占本线有效工时（约 12 分钟）的 50%，超出 20% 目标；原因是首次冻结需同时覆盖语法安全、标题组、超宽媒体、跨页稳定、错误定位与长稿证据；没有重复全量验证、没有无关测试。

## 未验项与联测状态

- C 在 `2027-01-01 01:18` 发布 READY_API 时明确写明其当前仍是章节级整页渲染，**尚未消费 E 的 `layout.document` 布局**（见 [C REPORT](../agent-c/REPORT.md)）；本线未修改/驱动 C 引擎，也未做真实三件套联测。真实字体测量、真实 Holograph 笔迹/公式/图片尺寸、真实 PNG/PDF 整页与页数由 C 或 A 核对；本报告的 2/5/3 页等是合成测量行框的结果，不能冒充真实样张页数。
- 未验证 C 实际传给 `paginate` 的行宽高与拆分方式是否满足“text/h1/h2 不可缩放、math/image 可等比缩小”的约定；若 C 的标题拆行/图片尺寸与此不同，需在联测中按 READY_API 契约调整 C 侧输入或重新评估。
- 未做真实图片文件存在性/符号链接/输入目录逃逸的 E 侧校验（`parse` 只做路径词法校验，且不读文件）；C 必须在读取图片时校验普通相对 PNG 与目录边界。未验证 C 公式渲染器是否接受 E 放行的全部命令；C 必须执行自己的命令白名单（E 仅额外拒绝文件/网络/shell/宏定义类 TeX 原语）。
- 未在图形浏览器中打开页框 HTML 截图（只做 HTML/SVG/链接静态校验并对 PNG 联系图目检）；未对真实笔迹样张或 PDF 做目检；未测试除 1536×2048 及一个自定义 1000×1500 以外的页尺寸、其他字体、非汉字正文、Markdown 扩展、真实引擎性能或 GPU/模型。
- 未运行/编译 Java、未改 POM/公共契约/数据库/旧 P0/旧轮样稿；未下载、安装、上传、训练、打包、外站、调用外部模型、读取私人材料、派新任务、改共享索引/分支/HEAD 或提交。工作树中其他线的修改与未跟踪文件为本轮并行工作，本线未覆盖、未暂存、未重置。

## 时间、权限与资源

- STARTED 2027-01-01 01:08:00 +08:00；**STOPPED 2027-01-01 01:20:00 +08:00**（北京时间）。有效工时约 12 分钟（含最终只读复核前的全部工作）；接口 READY_API 于 01:13:44 发布后未再改接口文件。
- 权限消耗：无外部权限、无网络请求、无下载/安装/训练/上传/外部模型/平台操作/审批升级；仅使用既有机 R12 Python 与 Pillow 读取本地共同合成稿、R16 研究与本线文件。
- 资源：本线运行目录 16 文件/172,317 字节；无后台作业、进程、服务或锁；临时 `tmp/`、`mpl/` 已清理；R12 依赖树修改 0；旧环境/Holograph/TeX/他线保持只读未改。
- 最终核对时 `STATE=RUNNING`、`HEAD=BASE=724f8951660f157541f6ceb29a8031965b17aba3`；`git status --short` 仅显示本线新增 `tools/handwriting/layout/` 与本 REPORT（以及并行其他线/既有修改），无本线越界改动。写入 STOPPED 后不再写入文件。
