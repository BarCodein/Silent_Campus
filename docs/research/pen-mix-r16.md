# 第十六轮 C · Markdown 驱动的手写混排与多页导出

2026-12-31，北京时间。`BASE=HEAD=def000a4d5bfc030f1ea52b4169b055ae87fe2cb`，独立 `STATE=RUNNING`。本线只写 `tools/p0/pen-mix-r16/`、本记录、`docs/agents/round16/agent-c/REPORT.md`（含 STARTED）与忽略目录 `target-round16/C/`；未改旧轮、正式渲染器、POM、共享索引、其他线或旧环境，未下载、安装、训练、上传、打包、调用外部模型、访问平台/私人资料、提交、切分支或派子任务。

**状态 READY。最终采用版：** D16 `READY_API round16-glyphs-v1` 的 C `run-002` 冷缓存成品。
[离线预览](../../target-round16/C/run-002/cold/preview/index.html) ·
[第 1 页 PNG](../../target-round16/C/run-002/cold/page-1.png) ·
[第 2 页 PNG](../../target-round16/C/run-002/cold/page-2.png) ·
[双页 PDF](../../target-round16/C/run-002/cold/document.pdf) ·
[manifest.json](../../target-round16/C/run-002/cold/manifest.json) ·
[暖重开预览](../../target-round16/C/run-002/warm/preview/index.html) ·
[改稿预览](../../target-round16/C/run-002/edit/preview/index.html) ·
[改稿输入](../../target-round16/C/run-002/sample-edited.md) ·
[复现 README](../../tools/p0/pen-mix-r16/README.md) ·
[C REPORT](../agents/round16/agent-c/REPORT.md)。

## 1. 结论

1. `render.py --input sample.md --out 新目录 --seed 0` 直接解析 Markdown，按实际内容生成两页 1536×2048 PNG、无损双页 PDF、九式放大图与完整清单。十行中文、110 字次、79 唯一字、九式全部保留，`fallbacks=[]`，无裁切/缺字/静默缺式。
2. **内容无关：** 代码不按原稿哈希、原行号或预定义公式 ID 取内容。中文标题/段落与九式公式由 Markdown 语法与 `$$` 块即时解析；字库按实际出现的唯一汉字请求，公式仅由 Md2Handwriting 按实际 LaTeX 渲染。改稿「最后」→「随后」自动重排：第 1 页逐字节不变，第 2 页变化，唯一字 79→80，仅新增「随」生成。
3. **C162：** 保留 R15 样张 C 的清晰度，将 Md2Handwriting `formula_stroke_width` 从 0.6 调到 1.6（scale 0.86、math_symbol_bold_strength 0.0、opacity 100 不变），使周期式根号/分数线与分段函数大括号等细结构线增厚，同时变量/数学符号设置不变。`period` 行中位笔宽 2.0→4.0 px、均值 3.52→4.04；`piecewise` 行中位 4.0→4.47 px、均值 4.20→4.87；九式池化中位仍 4.0 px、均值 4.37→4.55、p90 仍 8.0 px。
4. **结构核对：** 整条 `pmatrix` 由导出层以同墨色补绘一对高括号（152×156→224×176），上游原样保留；分段 `\begin{cases}` 的 `t \ge 0`（字形含下横线）与 `t < 0`、两个零点、矩阵两行元素、积分上下限、根号、嵌套分式均可见，无裁切。
5. **D 联测：** 交付前只检查一次 D16 `READY_API`（21:00:55，版本 `round16-glyphs-v1`，脚本 SHA-256 `0355263E…`）。C 在 `run-002` 以空缓存测首次、同缓存重开、同缓存改稿三次完整进程：**109.225 s / 3.562 s / 8.610 s**，峰值 371.2 / 176.2 / 372.1 MiB；D16 生成计数 79 / 0+79 命中 / 1+79 命中，缺字 0。冷热页面完全一致，改稿第 1 页不变、第 2 页变化。

## 2. 输入与 Markdown 解析

- 直接输入 [sample.md](../../docs/agents/round16/sample.md)（748 字节，SHA-256 `9583942C65DA0325F9F62396A058F906773A2C9B83A73D0A7BBF5441D255A382`），不依赖手填坐标、公式编号或两份预拆文件。解析器只读取这一份源文原始字节。
- 支持：UTF-8（含可选 BOM）、`# ` / `## ` 标题、空行分段的中文正文（连续非空行直接拼接）、单独成行的 `$$` 围栏公式（及同一物理行的 `$$…$$`）。标题一级在第一页，每个二级标题强制另起页；超过单页可用高度按行续页。
- 不支持则带源行号非零退出：行内 `$…$`、`###` 等其他标题、非汉字正文（含 ASCII 标点/空格）、Markdown 列表/强调/链接/HTML、未闭合公式、空公式。公式命令白名单从运行时加载的 Md2Handwriting 自带 `FORMULA_FUNCTIONS`、`FORMULA_SYMBOLS`、`FORMULA_OPERATOR_COMMANDS` 与明确处理的结构命令派生；`\left`/`\right`（上游会静默丢括号）及所有未知命令、`\bigl`/`\bigr` 被拒绝。只允许 `pmatrix` 与 `cases` 环境且嵌套/闭合必须匹配。无外部 TeX、文件读写、shell 或网络执行路径。
- 解析后的 10 个中文块与 9 个公式块按原文顺序成为 19 行；`hanCount` 统计汉字字次（含标题）110、唯一字 79；`formulaCount=9`。`fallbacks` 仅用于显式非致命版式回退（本轮无）。
- 改稿由 C 在 `run-002/sample-edited.md` 生成：只把唯一一处「最后」换为「随后」，SHA-256 `F39B75533476BF6C2C89D56635900FB6FDB739794429DF10D4DF7195A62F2CD2`；原共同稿未改。

## 3. 字库提供方与逐字组行

### 3.1 上轮接口的版面验证（开发期）

- 将 R15 的 79 条缓存复制到 C 自己的 `run-001/glyph-cache`（只读源、写新目录），用 R15 `glyphs.py` 对 79 个唯一汉字逐行调用一次：79 字全部命中、0 新生成、0 缺字，测试仅 0.59 s。
- C 自行按 `spacing=0.06`、`px_per_unit=360`、`dpi=200`、`linewidth=1.60` 与 pen-up 重复点切分组行，与 R15 D 的十行 PNG 对比：**10/10 尺寸完全相同**（如 331×121、1001×143、1300×130），像素差仅少量抗锯齿级差值（均值 <0.0003、最大 1–2/255）。这证明 C 可按任意实际文本重组行，而不依赖行号或原稿哈希。
- 开发期的 R15 接口暖运行 `run-001/out-warm` 与改稿 `run-001/out-edit`：改稿 warm→edit 只有第 2 页变化、第 1 页哈希相同；`edit` 时 80 唯一字，R15 生成 1 个新字、79 次缓存命中。这些是开发验证，不是最终耗时口径。

### 3.2 最终 D16 READY_API 与逐字组行

- D16 `READY_API` 于 **20:53:33** 公布；C 在独立实现完成后于 **21:00:55** 只检查一次：入口 `tools/p0/pen-cache-r16/glyphs.py`，`API_VERSION=round16-glyphs-v1`，29,661 字节，SHA-256 `0355263EFAD2296FEF4A1BF2C2DF8ECF8EF376D4A3885BB85658F39FDAA0A597`；默认 CLI `--input/--cache/--out/--seed` 向后兼容 R15。此后未再检查/轮询其 REPORT。
- C 把解析出的唯一汉字按首次出现顺序每行一字写成 `glyphs-input.txt`，子进程调用 D16 `--input ... --cache ... --out ... --seed 0`（默认单变体 N=1，不消费 `--variants`/`--prewarm`）。`glyph_provider.py` 严格核对：items 顺序/文本、`skipped` 为空、`placedArrays=1`、键 `Lxx_00_x/y` 存在、float32、有限、等长非空、无额外数组（避免静默多/少变体），读取后立即关闭 NPZ。缺字映射回原 Markdown 行号并失败。
- 输出 `glyphs-out/meta.json` 与 `trajectories.npz` 留在本次新输出中供审计；C 的缓存只在调用方显式 `--cache`（本轮 `run-002/glyph-cache`），不写 D/R15 目录。D16 记录的 `totalChars` 是唯一字请求数（冷/热 79、改稿 80），不是文档汉字字次 110；C 在最终 `hanCount` 中报告 110，并在正文中按字库复用 110 个出现位置。
- 每个字库项按实际汉字的 stroke 数组缓存；C 逐字 `x -= min(x)` 后按 R15 间距递进组行，在连续相同点处切分 pen-up，绝不跨抬笔连线。最终每行仍以 1.60 线宽、0.92 标题/0.83 正文缩放、统一墨色 `#26394A` 落到 1536×2048 页面。

## 4. 公式引擎、C162 笔画改善与结构核对

- 保留 Md2Handwriting 源码提交 `d6a2260e494faa0d9f9d00eef690ac4268c7e5a0` 与随仓库字体；只读导入 `target-round13/E/run-001/source/Md2Handwriting` 及 `pydeps`。公式不经过外部 TeX、脚本或文件 IO，不修改旧环境/字体/源码。字体（中文 `香蕉闻雪灵感体.otf`、数学 `PhotoHandMath.ttf`）路径与摘要记入 manifest。
- 最终参数：`formula_scale=0.86`、`formula_stroke_width=1.6`、`math_symbol_bold_strength=0.0`、`formula_opacity=100.0`、base size 96、seed 传入值（本轮 0）。R15 基线为 `formula_stroke_width=0.6`，其余相同。渲染由 Md2Handwriting 原生 `render_formula_image()` 完成；仅对整条 `pmatrix` 做导出层补括号并标记后处理，其他公式不重绘。
- **C162 参数探针（`run-001/probes-formula/`，九式原图）**：基线 5046 个脊线样本，中位/均值/p10/p90 = 4.0/4.37/2.0/8.0 px；采用 1.6 后 4862 样本 = 4.0/4.55/2.0/8.0 px。分层看：`period` 2.0/3.52/6.0 → **4.0/4.04/6.0**；`piecewise` 4.0/4.20/7.21 → **4.47/4.87/8.0**；`nested-fraction` 2.0/2.71/4.0 → 2.0/2.61/4.0；`x-of-t`、`v-max`、`amplitude`、`acceleration`、`definite-integral`、`matrix` 不变。`stroke_width=2.0` 与 1.6 在整数线宽上结果相同（结构 3 px、符号 2 px），所以取 1.6。该改善是局部的：根号/分数线/分段大括号变厚，变量字形与数学符号粗细未加重；池化 p10/p90 极值没有宣称整体降低。
- 最终九式尺寸（原始→落版，均 `extraScale=1.0`）：`formula-01` 558×89、`02` 231×60、`03` 233×73、`04` 177×50、`05` 222×114、`06` 176×119、`07` 380×86、`08` 上游 152×156→最终 224×176、`09` 684×193（`piecewise` 比 R15 的 683×193 宽 1 px）。
- **矩阵**：整条公式恰为 `\begin{pmatrix}…\end{pmatrix}` 时（按内容检测，不是 ID/行号），以 4× 超采样画左右高括号（线宽 3.7–4.5 px），标记 `postprocess=["outer-parentheses"]`，保留上游 raw 图；验证脚本检查最终图层左右 36 px 区域均存在纵向墨迹，预览给出最终/上游 2× 对照。
- **分段与零点**：`piecewise` 的上游 `\ge` 渲染为带下横线的 `≥`，`<` 与两个 `0` 均可见；`zoom/formula-09-conditions-3x.png` 专项放大。矩阵两行 `m, 0 / 0, M` 与分段大括号、条件、积分上下限、根号、嵌套分式均目检完整；无语义缺失/裁切。
- 安全子集：允许环境 `pmatrix`、`cases`；命令来自 Md2 支持集合（函数、符号、操作符）及结构/字体命令。`left/right/bigl/bigr`、嵌套/多 `pmatrix` 会被拒绝；未知命令、未闭合花括号/环境、公式内 `$` 均带源行号失败。

## 5. 版面、分页与最终输出

- 画布 1536×2048、背景 `#faf9f3`、统一墨色 `#26394A`；中文左 120 px、公式左 346 px；标题 0.92、正文/分节 0.83；公式行框偏移 −3 px；每页按内容高度取统一行高（至少 160 px）+16 px 行间隙并纵向居中；二级标题（`##`）第一行强制另起页；超过页面可用高度按行续页。
- 最终共有两页：第 1 页 10 项（H1、4 段正文、5 式；顶边 152、行高 160）；第 2 页 9 项（H2、4 段正文、4 式；顶边 74、行高 197）。`page-1.png` 10 行/9 式逐项见 `manifest.pageDetails`；`hanCount=110`、`formulaCount=9`、`uniqueHanCount=79`、`fallbacks=[]`。
- 输出根目录：`page-1.png`、`page-2.png`、`document.pdf`、`manifest.json`；子目录：`formulas/`（raw 与矩阵修复层）、`chinese/`（逐行原始图层）、`zoom/`（九式 1×/2×、矩阵上游 1×/2×、分段条件 3×）、`preview/index.html`、`glyphs-out/`、`glyphs-input.txt`、`logs/`。清单必需字段：`engine`、`inputSha256`（原稿原始字节）、`seed`、`pages`（按页 PNG 文件名数组）、`hanCount`、`formulaCount`、`fallbacks`（对象数组）、`wallSeconds`；另含 `internalWallSeconds`、`timings`、`pageDetails`、`blocks`、`glyphProvider`、`formulaRenderer`、`formulas`、`pdf`、`preview`、`style`、`limitations`。
- `wallSeconds` 是 manifest 写入时的进程墙钟（psutil 创建时间起算），`internalWallSeconds` 是 `render.py` 内部计时；完整外部进程由 `Measure-Process.py` 包裹并在 REPORT/下节分别列出。两者边界不同。

## 6. 验证结果

- 定向验收 `verify.py`：cold、warm 各 **191 项**，edit **196 项**，均 29 个本地预览引用，全部通过。检查覆盖：必需清单字段与类型、`pages` 连续命名、输入字节摘要、页图 1536×2048/RGB/#faf9f3/统一墨色、逐行页内/无裁切/无重叠、标题与分节角色、分节起始页、公式数/汉字字数和、矩阵 postprocess 唯一且左右高括号存在、上游对照图、分段条件 3×、每式 1×/2× 放大、PDF 页数/MediaBox/FlateDecode 像素流与 PNG 逐字节一致、离线预览无 http(s) 且所有相对链接可达、glyphs meta/trajectories 保留；改稿对照还验证第 1 页完全相同、第 2 页不同、汉字/公式数不变。
- 页面摘要（原稿 cold = warm）：第 1 页 `36D3B105FFF03DD73D081BA5BB9CB8BFD6F2418297BA5082595B4B32C4405A52`，第 2 页 `A26E56453EEEC12F9C0CCF075890CDE69401CFF0A4BFFFB3BC4E7B821049C14F`；PDF `BCCD9C4B452F6D6762B173AFB5B6E7416A50380084886FE8ECFDC578D493CA8C`。改稿第 1 页（同上）、第 2 页 `32474E3CCD78B9381548715D90689B22D9E3E90656CC61374FD932923D6840FF`，PDF `B9E63DCFBCBDE046749F677EC375C0A95DFCEF1AB3B5D18B04B361C8D79AB3A5`。预览 HTML：cold `E74416C2DE81411FC822D0193D07422D0B27D39EF2CDB7F3ACFC5CA1EBC0B101`、warm `A8780144D09F75C0380B2BF374F75646799377B3B4396D20868421DC2A315168`、edit `CFE5BDB35511F6D4861A87896B4028207F49B17640A475B2502C92D665933721`（包含各自耗时/D16 统计，因此不同）。
- 目检：实际查看两页、矩阵最终 2×、分段最终 2× 与条件 3×、周期式 2×、改稿第 2 页；标题/分节/正文清晰，`随后` 生效，矩阵括号完整，`t≥0` 与 `t<0` 及两个零点均正确，无空白替换/越界。离线预览由 `verify.py` 检查本地链接与无外网 URL；本轮未另用图形浏览器截图（`preview` 是纯静态 HTML，无脚本/远程字体）。
- PDF：结构解析、页数/MediaBox 与像素流一致性通过；本轮未在图形 PDF 阅读器中重新目视该 PDF。上一轮对相同 PDF 写入方式做过 WinRT 实际渲染并留证，本轮仅沿用其方法参考，不把上轮页面当作本轮可视证据；本轮 PDF 与 PNG 的逐像素一致性已由本页验证直接证明。
- 负向验证（`run-001/logs/negative-*.log`）：行内数学退出 2、源行 3（`inline math is not supported`）；`\left`/`\right` 退出 2、源行 3（`unsupported LaTeX command: \left`）；缺字 `鼀` 退出 2、源行 3（`glyph provider skipped/missing character '鼀'`）。三次均不保留输出目录（缺字首次因 NPZ 句柄未关闭留下部分目录，修复后复测已清理，见第 8 节）。
- 输入/源码摘要：原稿 `9583942C65DA0325F9F62396A058F906773A2C9B83A73D0A7BBF5441D255A382`（748 字节）；改稿 `F39B75533476BF6C2C89D56635900FB6FDB739794429DF10D4DF7195A62F2CD2`（803 字节）。`render.py` `8103FE12107C22C804E980EA66E59D4857B19F9FE427A2ED101EC6E65FB0D991`（44,297 字节）；`glyph_provider.py` `2B400EA36979408FD7AF613EDE39FA582C452788DDBA3B9EB2FE5802DE092DA4`（11,379 字节）；`formula_renderer.py` `C619547C22B1618A228E04D2DF69B05BA710DB1BFBFF04C14BE77E92A8707828`（11,384 字节）；`verify.py` `209B64A9B100CD751A5F0BDC06816FD4B3ED568625AE3F4A4CBBB34DC1E42C7D`（13,373 字节）。

## 7. D16 接口版本与端到端冷暖耗时

C 在交付前只读检查一次 D16：`docs/agents/round16/agent-d/REPORT.md` 写明 **READY_API 20:53:33**、`tools/p0/pen-cache-r16/glyphs.py`、`API_VERSION=round16-glyphs-v1`、29,661 字节、SHA-256 `0355263EFAD2296FEF4A1BF2C2DF8ECF8EF376D4A3885BB85658F39FDAA0A597`；本轮在 21:00:55 读取确认，之后未再次检查。C 的 `glyph_provider` 实际路径/哈希/API 版本写入每个 manifest。

- 每次 `render.py` 都启动一个 D16 子进程，只传本次实际用到的唯一汉字（样本 79 字；改稿 80 字，含新增「随」），默认 N=1、不传 `--variants`/`--prewarm`。
- 共享缓存 `target-round16/C/run-002/glyph-cache`：冷后 79 条目/140,858 字节，改稿后 80 条目/143,377 字节。冷运行后所有同稿重开均可命中；C 没有使用 D 的预热命令或修改 D 目录。
- `run-002/logs/{cold,warm,edit}.json`（Measure-Process 外部度量）与各自 stdout/stderr：

| 运行 | 外部完整进程墙钟 | 峰值 RSS | D16 提供方墙钟 | D16 首次生成/缓存 | D16 缺字 | 结果 |
|---|---:|---:|---:|---|---:|---|
| cold（空缓存） | **109.225 s** | 371.2 MiB | 105.948 s | 79 新生成 / 0 命中；samplesRequested=79 | 0 | exit 0；页面 hash 见下 |
| warm（同稿同缓存） | **3.562 s** | 176.2 MiB | 0.577 s | 0 新生成 / 79 命中；modelLoaded=false | 0 | exit 0；与 cold 页面相同 |
| edit（末行改一字） | **8.610 s** | 372.1 MiB | 5.352 s | 1 新生成（随） / 79 命中；samplesRequested=80 | 0 | exit 0；第 1 页同、第 2 页变 |

- D16 内部：cold `totalWallSeconds=105.1811`、`generationSeconds=102.3573`、`modelLoadSeconds=0.4120`；warm 无模型载入；edit `totalWallSeconds=4.506`、`generationSeconds=1.8418`、`modelLoadSeconds=0.3672`。`render.py` 内部 `internalWallSeconds` 分别 108.77 / 3.17 / 8.228 s；manifest `wallSeconds` 分别 108.95 / 3.319 / 8.391 s；Measure-Process 外部完整墙钟包含解释器启动/退出，略高于上述值。
- `render.py` 自身阶段（cold）：formula engine 载入 0.826 s、公式渲染 0.282 s、字库提供方 106.004 s、逐行文字绘制 0.520 s、页面合成/缩放 0.531 s、PDF 0.532 s、预览 0.025 s；完整有效渲染 108.77 s。`glyphProviderSeconds`（106.004）与 D16 `providerWallSeconds`（105.948）的微小差异来自子进程包装/日志写入边界。
- 之前开发的 R15 字库路径（`--glyph-tool tools/p0/pen-cache-r15/glyphs.py`，独立 `run-001` 暖缓存）也跑通 warm/edit：外部 3.695 s / 8.662 s，D16 与 R15 在相同输入相同页面摘要（36D3…/A26E…）。最终采用版仍为 D16 `run-002/cold`，R15 结果只作兼容性对照。

## 8. 失败、修正与未验

- 第一个暖运行失败：公式记录中的 `WindowsPath`（`rawFile/finalFile/upstreamFile`）被直接纳入 manifest JSON，`Object of type WindowsPath is not JSON serializable`；已改路径字段为清单字符串并在页面合成后剥离内部 Path 句柄，重新运行成功。失败那次新建输出已清理。
- 第二个失败：缺字负向测试虽按行号退出 2，但 `glyphs-out` 仍有部分输出；原因是 `np.load` 打开的 NPZ 句柄在异常路径未关闭，Windows 文件锁导致清理失败。改为 `with np.load(...) as archive: arrays={...}` 立即关闭，并给清理加短期重试；复测缺字退出 2、源行 3、输出不存在。首次退出的残余目录在修复后手动清理。
- 公式参数选择：R15 基线 `formula_stroke_width=0.6` 下周期/分段细结构线 2 px，变量笔画明显更粗；候选 1.6/2.0 使结构线 3 px 且 2.0 无额外整数像素差异，采用 1.6。未通过降低数学符号粗度（已为 0.0）或非等比缩放来“改善”。
- 未支持/未执行：D 的 `--variants`/`--prewarm` 未消费；未测试同字多变体；未跑任意长稿/其他 seed/字体、未测试无 Markdown 公式之外的 LaTeX、未做自动断笔/OCR/DTW/审美评分；未接入正式手写引擎/POM。图形 PDF 阅读器目视本轮未做（逐像素一致性已验证）；图形浏览器打开预览本轮未做（静态 HTML/链接已校验）。D 的热重开实验由 D 自己负责，本线的 warm 是同一 `--cache` 的独立新进程复测。
- 时间/测试分工：用户要求每批核对开关，已逐批检查；只检查一次 D READY_API（21:00:55），没有轮询。测试与目检包含公式参数探针、R15 warm/edit、负向三项、D16 cold/warm/edit、`verify.py`、人工目检；具体耗时/预算占比见 REPORT。

## 9. 权限、资源与边界

- 仅写本线报告、`tools/p0/pen-mix-r16/`、本记录、`docs/research/pen-mix-r16.md` 与 `target-round16/C/run-001` / `run-002`；未改旧轮/其他线/共享索引/POM/正式渲染器；未下载/安装/训练/上传/外部模型/打包/平台操作/私人资料/提交/分支/子任务。
- 只读复用 R12 venv、R13 Md2Handwriting 源码/字体/pydeps、R15 D 工具/缓存、PenGPT 权重/标准笔画/R14 轨迹；D16 只读工具在 C 子进程运行并写入 C 自己的 `--cache/--out`。运行时 `PYTHONDONTWRITEBYTECODE=1`、`PYTHONUTF8=1`、`PYTHONNOUSERSITE=1`、离线环境变量；未改旧 `__pycache__`。
- 输出/缓存/日志只在 C 的忽略运行目录；没有外部服务、网络、付费或系统设置变更。D16 缓存保存于 `run-002/glyph-cache`，不写回 D；供 A 归档时按路径处理。结束前核对开关/基线/Git/UTF-8/子进程与后台作业（见 REPORT）。

## 10. 复现

见 [tools/p0/pen-mix-r16/README.md](../../tools/p0/pen-mix-r16/README.md) 的统一命令、冷/暖/改稿三连测与 `verify.py` 命令。输出目录必须全新；输入改动只需提供新的 Markdown 文件，标题/段落/公式按实际内容解析与渲染。所有证据（manifest、timings、日志、D16 meta/NPZ、放大图、负向日志）均在 `target-round16/C/run-002/` 与 `run-001/` 的本线运行目录内。
