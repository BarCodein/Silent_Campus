# 第十六轮 C · Markdown → PenGPT 汉字 × Md2Handwriting 多页导出

本目录是第十六轮 C 线的独立导出入口、逐字组行模块、公式渲染模块和定向验证脚本。输入直接是 [共同样稿](../../../docs/agents/round16/sample.md)，不再把稿件预先拆成中文文本和公式 JSON；同一入口按实际 Markdown 内容排版两页 1536×2048 PNG、无损双页 PDF 和局部放大图。

**最终采用版：** `run-002/cold`（空缓存首次运行，D16 `READY_API round16-glyphs-v1`；同一缓存重开与改稿分别保存在 `run-002/warm`、`run-002/edit`）。

- [离线预览](../../../target-round16/C/run-002/cold/preview/index.html)（两页、九式 2×、矩阵上游/最终对照、分段条件 3×、逐项清点、版本与耗时）；
- [第 1 页](../../../target-round16/C/run-002/cold/page-1.png) · [第 2 页](../../../target-round16/C/run-002/cold/page-2.png) · [双页 PDF](../../../target-round16/C/run-002/cold/document.pdf) · [manifest.json](../../../target-round16/C/run-002/cold/manifest.json)；
- 对照运行：[暖重开预览](../../../target-round16/C/run-002/warm/preview/index.html) · [改稿预览](../../../target-round16/C/run-002/edit/preview/index.html) · [改稿输入](../../../target-round16/C/run-002/sample-edited.md)。

完整方法、量测、失败修正与未验项见 [研究记录](../../../docs/research/pen-mix-r16.md)，最终交接见 [C REPORT](../../../docs/agents/round16/agent-c/REPORT.md)。

## 统一入口

在仓库根目录运行，环境为既有只读 `target-round12/E/venv/Scripts/python.exe`，并建议设置 `PYTHONDONTWRITEBYTECODE=1`、`PYTHONUTF8=1`、`PYTHONNOUSERSITE=1`、`HF_HUB_OFFLINE=1`、`TRANSFORMERS_OFFLINE=1`。`--out` 必须是全新目录；已存在或渲染失败均非零退出，不覆盖旧结果。

```powershell
$py = 'target-round12/E/venv/Scripts/python.exe'
& $py 'tools/p0/pen-mix-r16/render.py' `
  --input 'docs/agents/round16/sample.md' `
  --out   'target-round16/C/run-003/cold' `
  --seed  0
```

以上是最小默认命令；默认字库工具为 D16 `tools/p0/pen-cache-r16/glyphs.py`（`READY_API round16-glyphs-v1`），默认缓存位于新输出目录内的 `glyph-cache/`。本轮冷/暖/改稿三连测为共享缓存，实际命令加可选参数：

```powershell
$cache = 'target-round16/C/run-002/glyph-cache'

# 1) 首次（空缓存，79 个唯一字全部新生成）
& $py 'tools/p0/pen-mix-r16/render.py' --input 'docs/agents/round16/sample.md' `
  --out 'target-round16/C/run-002/cold' --cache $cache --seed 0

# 2) 同稿重开（同一缓存，新输出目录）
& $py 'tools/p0/pen-mix-r16/render.py' --input 'docs/agents/round16/sample.md' `
  --out 'target-round16/C/run-002/warm' --cache $cache --seed 0

# 3) 末行「最后」→「随后」改稿（同缓存；第 1 页应保持不变）
& $py 'tools/p0/pen-mix-r16/render.py' `
  --input 'target-round16/C/run-002/sample-edited.md' `
  --out 'target-round16/C/run-002/edit' --cache $cache --seed 0

# 4) 定向验收
& $py 'tools/p0/pen-mix-r16/verify.py' --out 'target-round16/C/run-002/cold' `
  --input 'docs/agents/round16/sample.md' --expect-pages 2 --expect-han 110 `
  --expect-formulas 9 --expect-fallbacks 0 --expect-unique-han 79
& $py 'tools/p0/pen-mix-r16/verify.py' --out 'target-round16/C/run-002/edit' `
  --input 'target-round16/C/run-002/sample-edited.md' --base 'target-round16/C/run-002/cold' `
  --expect-pages 2 --expect-han 110 --expect-formulas 9 --expect-fallbacks 0 --expect-unique-han 80
```

可选参数：`--cache`（跨运行共享字库缓存；不传时写 `<out>/glyph-cache`）、`--glyph-tool`（默认 D16；开发期可显式传 `tools/p0/pen-cache-r15/glyphs.py` 验证上轮接口）。C 不读 D 的 REPORT，不写 D 目录；每个 D 运行只写 C 自己 `run-002` 内的 `glyphs-out/` 和显式 `--cache`。

## 支持的 Markdown 与数学子集

- UTF-8（允许 UTF-8 BOM）；`# ` 一级标题、`## ` 二级标题；空行分隔的中文段落（同一段内连续非空物理行会直接拼接）；单独成行的 `$$` 包围公式（也支持同一物理行的 `$$...$$`）。
- 直接输入原文，不依赖原稿哈希、原行号、预定义公式 ID 或预拆文件；标题、正文、公式按原文出现顺序解析。一级标题在第一页；每个二级标题强制另起一页；纵向超出按行正常续页。
- 中文文本只支持汉字（CJK 统一表意文字）；ASCII 标点、Markdown 列表/强调/链接、代码块、行内 `$...$` 数学等未支持内容会以源行号和原因非零失败，不静默丢失。
- 公式不交给外部 TeX；仅由保留的 Md2Handwriting 自定义解析器渲染。安全命令白名单在运行时从 Md2Handwriting 自带的函数/符号/操作符集合派生；只允许 `pmatrix` 和 `cases` 环境。`\left`/`\right`（上游会静默丢掉）、`\bigl`/`\bigr`、未知命令、嵌入其他内容的 `pmatrix`、未闭合花括号/环境均明确报错。
- 缺字（提供方 `skipped`/`failedChars`）不会伪造或替代：渲染器以源行号失败并删除本次新建输出。失败目录清理对子进程 NPZ 句柄和 Windows 文件锁做了关闭/重试。
- 整条公式恰为一个 `\begin{pmatrix}...\end{pmatrix}` 时，上游缺外围括号；C 导出层按同墨色补绘高括号并在清单标记 `postprocess=["outer-parentheses"]`。其他情况不擅自补结构。`cases` 的分段大括号、`ge` 的 `≥`、两个条件与零点均由 Md2Handwriting 原样渲染。

## 公式样式（C162 改善）

沿用上轮样张 C 的清晰度：Formula 统一墨色 `#26394A`、标题 0.92、正文/分节 0.83、中文左 120 px、公式左 346 px、公式上移 3 px、行距间隙 16 px。公式参数在 C162 改为：

| 参数 | R15 基线 | R16 采用 |
|---|---:|---:|
| formula_scale | 0.86 | 0.86 |
| formula_stroke_width | 0.6 | **1.6** |
| math_symbol_bold_strength | 0.0 | 0.0 |
| formula_opacity | 100.0 | 100.0 |

- 变量字形与数学符号粗细设置不变；细结构线（根号/分数线/分段大括号）增厚。度量：`period` 行中位笔宽 2.0→4.0 px（均值 3.52→4.04），`piecewise` 行中位 4.0→4.47 px（均值 4.20→4.87）；九式池化中位仍 4.0 px，均值 4.37→4.55 px，p90 仍 8.0 px。`stroke_width=2.0` 的整数像素结果与 1.6 相同，故取 1.6。
- 最终公式尺寸：`period` 222×114、`nested-fraction` 176×119、`piecewise` 684×193；矩阵由上游 152×156 经导出层补括号变为 224×176，其余按 Md2Handwriting 输出原样放置，均无额外缩放或裁切。

## 模块与输出

| 文件 | 作用 |
|---|---|
| `render.py` | 唯一入口：Markdown 解析、分页、标题/段落/公式排版、PNG/PDF/放大图/预览/manifest。 |
| `glyph_provider.py` | 调用 D 兼容 `glyphs.py` 为**实际出现的唯一汉字**生成/读取逐字轨迹，校验有限 float32 配对数组，按 R15 同样的 1.60 线宽、360 px/unit、200 dpi、spacing 0.06 组行并切分 pen-up。 |
| `formula_renderer.py` | 只读加载 R13 Md2Handwriting 源码与字体；安全白名单、公式渲染、独立 pmatrix 括号修复。 |
| `verify.py` | 定向验收：必需清单字段、页图尺寸/墨色、公式/缩放/后处理、矩阵括号、分段条件放大、PDF 与 PNG 像素一致、预览本地链接、改稿首节稳定。 |

输出根目录固定包含 `page-1.png`、`page-2.png`……连续编号、`document.pdf`、`manifest.json`；另有 `formulas/`（上游原样与修复层）、`chinese/`（逐行中文原始图层）、`zoom/`（每式 1×/2×、矩阵上游对照、分段条件 3×）、`preview/index.html`、`glyphs-out/meta.json` 与 `trajectories.npz`、`glyphs-input.txt`、`logs/`。可选 `glyph-cache/` 在根目录或调用方指定处。`manifest.json` 含必需字段 `engine`、`inputSha256`、`seed`、`pages`（按页 PNG 文件名数组）、`hanCount`、`formulaCount`、`fallbacks`（行号和原因数组）、`wallSeconds`，另含完整 `pageDetails`、`blocks`、`glyphProvider`、`formulaRenderer`、`formulas`、`pdf`、`preview` 与内部阶段计时。

## 本轮实测摘要（D16 `round16-glyphs-v1`）

D16 `READY_API` 于 20:53:33 公布；C 在交付前**只检查一次**（21:00:55），随后用 `run-002` 新缓存联测。D16 脚本 29,661 字节，SHA-256 `0355263EFAD2296FEF4A1BF2C2DF8ECF8EF376D4A3885BB85658F39FDAA0A597`。

| 场景 | 外部完整进程墙钟 | 峰值 RSS | D16 内部 | 字库/唯一字 |
|---|---:|---:|---|---|
| 空缓存首次 cold | **109.225 s** | 371.2 MiB | 105.948 s provider；79 新生成、0 缺字 | 79 / 79 |
| 同稿重开 warm | **3.562 s** | 176.2 MiB | 0.577 s provider；79 缓存命中、0 新生成 | 79 / 79 |
| 改稿 edit | **8.610 s** | 372.1 MiB | 5.352 s provider；79 命中、1 新生成（随）、0 缺字 | 80 / 80 |

- 冷/热/改稿均退出 0，所有 `fallbacks=[]`；`render.py` 内部（manifest `internalWallSeconds`）分别为 108.77、3.17、8.228 s。`wallSeconds` 在 manifest 写入时为 108.95、3.319、8.391 s；外部完整进程含解释器启动/退出后见上表。`inputSha256` 原稿 `9583942C65DA0325F9F62396A058F906773A2C9B83A73D0A7BBF5441D255A382`，改稿为 `F39B75533476BF6C2C89D56635900FB6FDB739794429DF10D4DF7195A62F2CD2`。
- 页码/几何：两页均 1536×2048；第 1 页 10 项（顶边 152、行高 160），第 2 页 9 项（顶边 74、行高 197）；title/body/section/formula 角色与行号见清单。冷、热页面逐字节一致；改稿第 1 页逐字节一致、第 2 页变化（仅末行重排）。
- 页面摘要：原稿第 1 页 `36D3B105FFF03DD73D081BA5BB9CB8BFD6F2418297BA5082595B4B32C4405A52`、第 2 页 `A26E56453EEEC12F9C0CCF075890CDE69401CFF0A4BFFFB3BC4E7B821049C14F`；改稿第 2 页 `32474E3CCD78B9381548715D90689B22D9E3E90656CC61374FD932923D6840FF`。PDF：原稿 `BCCD9C4B452F6D6762B173AFB5B6E7416A50380084886FE8ECFDC578D493CA8C`、改稿 `B9E63DCFBCBDE046749F677EC375C0A95DFCEF1AB3B5D18B04B361C8D79AB3A5`；每页 1152×1536 pt，嵌入 1536×2048 无损像素流，逐字节等于 PNG。
- 定向验收：cold/warm 各 **191 项**、edit **196 项**通过，均 29 个本地预览引用、无外网 URL；验证日志在各自 `logs/verify.json`。负向：行内数学、`\left`/`\right` 未支持命令、缺字 `鼀` 均在源行 3 非零退出且不留下输出目录。
- 上轮字库对照：`--glyph-tool tools/p0/pen-cache-r15/glyphs.py` 暖运行/改稿也已通过同脚本（使用 R15 缓存，warm 3.695s、edit 8.662s），页面与 D16 默认输出在相同输入下逐字节一致；`run-001` 保留其开发期输出。

## 复现与限制

- 复现命令见上；所有输入、源码、输出摘要与耗时记录在本 README 与研究记录。仅使用本机合成稿和本机既有字体/权重/代码；未下载、安装、训练、上传、打包、外部模型、平台/私人资料、旧环境改写、共享索引/HEAD 更改、提交/分支/子任务。
- 当前只验证 `docs/agents/round16/sample.md`、其改稿及本线负向样例；未验证任意 Markdown 排版、未支持公式、其他 seed/字体、断笔自动检测、OCR/DTW、长稿分页极限、真实作业或正式手写引擎接入。D16 的 `--variants`/`--prewarm` 未被本入口消费（默认单变体兼容输出）。本轮未重新用图形 PDF 阅读器目视最终 PDF；PDF 以对象解析、MediaBox、FlateDecode 像素流与 PNG 逐字节一致验证，上一轮同一 PDF 写入方式的 WinRT 可视验证作为方法参考，不替代本 PDF 的逐例复核。字体/权重/缓存不打包、不再分发。
