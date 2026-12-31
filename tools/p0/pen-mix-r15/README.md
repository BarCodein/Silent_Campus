# 第十五轮 C · PenGPT 汉字 × Md2Handwriting 多页导出

本目录是第十五轮 C 线的可复现脚本、合成输入与说明。**最终采用版**为消费 D 已公布 `READY_API` 的 C 运行 `run-002`，独立旧轨迹基线保留为 `run-001`；两版均为同一共同稿、同一样式、同样的两页版式。

最终采用版（D READY_API `round15-glyphs-v1`，C 独占冷缓存）：

- [离线预览 index.html](../../../target-round15/C/run-002/export/preview/index.html)：两页缩略、九式 1×/2× 放大、矩阵上游/最终对照、逐项清点表、D 缓存统计与参数；
- [第 1 页 PNG](../../../target-round15/C/run-002/export/page-1.png)、[第 2 页 PNG](../../../target-round15/C/run-002/export/page-2.png)（均 1536×2048）；
- [双页 PDF](../../../target-round15/C/run-002/export/document.pdf)（每页 1152×1536 pt，3:4，无损嵌入）；
- [manifest.json](../../../target-round15/C/run-002/export/manifest.json)、[metrics.json](../../../target-round15/C/run-002/export/metrics.json)。

独立旧轨迹基线（前五行复用 R14 轨迹、后五行本轮新生成；不使用 D 输出）：

- [离线预览](../../../target-round15/C/run-001/export/preview/index.html) ·
  [第 1 页](../../../target-round15/C/run-001/export/page-1.png) ·
  [第 2 页](../../../target-round15/C/run-001/export/page-2.png) ·
  [PDF](../../../target-round15/C/run-001/export/document.pdf) ·
  [清单](../../../target-round15/C/run-001/export/manifest.json)。

完整方法、量测、缓存联调证据与限制见 [研究记录](../../../docs/research/pen-mix-r15.md)；验收与停写记录见 [C REPORT](../../../docs/agents/round15/agent-c/REPORT.md)。本目录只含本线源码与输入，不含模型、字体、成品或缓存。

## 固定输入

- `inputs/manuscript.md`：UTF-8 Markdown 合成稿。`# 简谐运动` 为标题，`## 计算与检验` 为第二节起点并另起页；中文行间用 `<!-- after: id[, id2] -->` 指定公式插入。SHA-256 `AAFCE09DD4662F615EDCFE48FA4D19792D402A17C05E6F549B8DDCE9C22EC7FE`。
- `inputs/unified-formulas.json`：统一九式的本线副本，与共享输入逐字节相同，SHA-256 `3C35BB04B4E4A74760869F604DF0EECDA86A1B880205FB0F38EEC0DAA2DBA09C`。原始 LaTeX 不改写。
- `inputs/tail.txt`：共同稿第 6–10 行纯汉字，用于本轮新生成五行 PenGPT 轨迹；SHA-256 `B6CAACA6B34DDAD8E6D4A3B0D9DB9CDC47473AF118CDB143F3BCCF060FE71731`。
- `inputs/all-lines.txt`：共同稿十行纯汉字，供 D 的 `glyphs.py --input` 使用；SHA-256 `4515F707D35CFD056DF3F39F9D2B4F99E851809569A799DBEE6EDCC1F45E035C`。

仅按本轮 `HANDWRITING=APPROVED_LOCAL` 只读复用上一轮本机研究资产：PenGPT-Chinese 5.2M 权重与源码（权重 SHA-256 `EC54AE49450AC64FDB26D6B39E26C7BF2D615B7D06113D7BBA86F9E3C23BEC80`）、第十四轮前五行保存的轨迹、Md2Handwriting 提交 `d6a2260e494faa0d9f9d00eef690ac4268c7e5a0` 的源码/字体/依赖、既有 R12 CPU venv，以及 D 只读交付的 `tools/p0/pen-cache-r15/glyphs.py`。均未修改、打包或安装。Md2Handwriting 代码为 MIT；随仓库字体无独立许可文件，不能据此推断再分发权。

## 样式与字形生成方式

- 画布 1536×2048，背景 `#faf9f3`，统一墨色 `#26394A`。
- 汉字以原始 1.60 线宽、360 px/unit、200 dpi 从保存轨迹重绘；左边缘 120 px，标题缩放 0.92，正文/分节 0.83，中心偏移 0 px。**十行均按连续重复点切分显式 pen-up 笔段**，不连接抬笔间隙；第十四轮旧原始行图只作为只读基线，不直接贴入最终页。
- 公式由 Md2Handwriting `formula_scale=0.86`、`formula_stroke_width=0.6`、`math_symbol_bold_strength=0.0`、`formula_opacity=100`、seed 0、base size 96 渲染，落版不再缩放（1.0）；左边缘 346 px，行框中心偏移 −3 px。
- 第一节（第 1–5 行及主样五式）与第二节（第 6–10 行及四式）分页。固定稿第 1 页 10 项（顶边 152、行高 160、间隙 16），第 2 页 9 项（顶边 74、行高 197、间隙 16）。
- 统一九式中 `matrix` 的上游 `pmatrix` 输出缺外围括号。导出层以同一墨色补绘一对高括号（3.7–4.5 px 笔宽；最终矩阵 224×176），并在清单中标记 `postprocess=["outer-parentheses"]`、`upstreamMissingStructure=["outer parentheses"]`；上游原样保留在 `zoom/matrix-upstream-{1x,2x}.png`。其余八式不重绘；加速度负号紧贴等号等上游特性原样保留。
- 独立版与 D 版使用同一模型/种子/温度但生成路径不同，D 的逐字符轨迹与 R14 保存轨迹并非逐点相同（110 个字符数组仅 11 对等长、4 对逐点一致）；两版都完整无缺字、笔宽中位同为 4.0/4.0 px。最终采用 D READY_API 版。

## 复现命令

仓库根目录，PowerShell。环境为既有 `target-round12/E/venv/Scripts/python.exe`；设置 `PYTHONNOUSERSITE=1`、`PYTHONUTF8=1`、`PYTHONDONTWRITEBYTECODE=1`（D 运行另设 `HF_HUB_OFFLINE=1`、`TRANSFORMERS_OFFLINE=1`），避免改旧环境缓存。以下命令默认写/读 `target-round15/C/run-001`；如需重跑，请把输出换成新的运行号，避免覆盖已交付证据。

```powershell
$py = 'target-round12/E/venv/Scripts/python.exe'
$env:PYTHONNOUSERSITE='1'; $env:PYTHONUTF8='1'; $env:PYTHONDONTWRITEBYTECODE='1'

# 1. 第 6–10 行新 PenGPT 轨迹与行图（独立版 run-001 使用）
& $py 'tools/p0/pen-mix-r14/Render-PenGPT-Trajectories.py' `
  --input 'tools/p0/pen-mix-r15/inputs/tail.txt' `
  --out 'target-round15/C/run-001/pengpt-tail'

# 2. 统一九式（第十四轮协调甲设置）
& $py 'tools/p0/pen-mix-r14/Render-Md2Handwriting.py' `
  --input 'tools/p0/pen-mix-r15/inputs/unified-formulas.json' `
  --out 'target-round15/C/run-001/formulas' --label 'coordA-light-blue' `
  --formula-scale 0.86 --formula-stroke-width 0.6 `
  --math-symbol-bold-strength 0.0 --seed 0 --base-size 96

# 3. 独立旧轨迹版（run-001）：从轨迹切分 pen-up 重绘、落两页、PDF/放大图/清单
& $py 'tools/p0/pen-mix-r15/Export-PenMix.py'
& $py 'tools/p0/pen-mix-r15/Build-Preview.py'
& $py 'tools/p0/pen-mix-r15/Verify-Export.py'

# 4. 最终采用版（run-002）：按 D READY_API 冷生成十行，再消费其 meta.json + trajectories.npz
$env:HF_HUB_OFFLINE='1'; $env:TRANSFORMERS_OFFLINE='1'
& $py 'tools/p0/pen-cache-r15/glyphs.py' `
  --input 'tools/p0/pen-mix-r15/inputs/all-lines.txt' `
  --cache 'target-round15/C/run-002/glyph-cache' `
  --out   'target-round15/C/run-002/glyphs-out' --seed 0

& $py 'tools/p0/pen-mix-r15/Export-PenMix.py' `
  --glyphs-dir 'target-round15/C/run-002/glyphs-out' `
  --formulas-dir 'target-round15/C/run-001/formulas' `
  --out 'target-round15/C/run-002/export'
& $py 'tools/p0/pen-mix-r15/Build-Preview.py' --export-dir 'target-round15/C/run-002/export'
& $py 'tools/p0/pen-mix-r15/Verify-Export.py' --export-dir 'target-round15/C/run-002/export'
```

`Export-PenMix.py` 默认路径即固定稿。它校验输入摘要、十行九式顺序、轨迹/行图/元数据一致性、D 的逐行 NPZ 契约，不静默删式。若行/式超宽，会按不低于 55% 的额外缩放尝试并明确记录，否则报错而非输出不可辨认内容；固定稿全部 `widthScaleApplied=1.0`，无裁切、无回退。`--glyphs-dir` 模式会校验十行文本、行号、字符/缺字/数组数量、float32 有限配对数组，并把 D 轨迹按 R14 透明行图规则重绘到 C 自己的 `export/glyphs/`，之后照常落版。

## 生成文件与证据

两版导出目录结构相同（最终为 `target-round15/C/run-002/export/`，独立基线为 `run-001/export/`）：

| 路径 | 内容 |
|---|---|
| `page-1.png`、`page-2.png` | 两节整页，1536×2048 RGB PNG |
| `document.pdf` | 双页无损图像 PDF，MediaBox 1152×1536 pt，页面与图像同为 3:4 |
| `zoom/<id>-1x.png`、`zoom/<id>-2x.png` | 九式从最终页裁切的 1×/2× 局部放大，留白 28 px |
| `zoom/matrix-upstream-{1x,2x}.png` | 补括号前的上游矩阵原样对照 |
| `formula-fixed/matrix.png` | 导出层补括号后的矩阵图层 |
| `glyphs/zh-01.png`…`zh-10.png` | C 从轨迹切分 pen-up 重绘的十行最终行图 |
| `manifest.json` | 逐项清点、源路径与 SHA-256、放置框/缩放、墨色、笔宽、基线偏移、裁切/回退/后处理与来源 |
| `metrics.json` | 池化笔宽、耗时、清单/页数/PDF 摘要、后处理与零回退记录 |
| `preview/index.html`、`preview/build-meta.json` | 全离线本地预览；无远程字体、脚本或网络资源 |

D 版额外证据在 `target-round15/C/run-002/`：`glyphs-out/meta.json`、`glyphs-out/trajectories.npz`、`glyph-cache/`（79 个条目、140858 字节）、`logs/d-cold.json`（外部测量）、`logs/d-cold.out`、`logs/export-d.log`、`logs/verify-export.json`。独立版证据在 `run-001/pengpt-tail/`、`formulas/`、`probes-matrix/`、`probes-penup/`、`logs/`。

## 验证、实测与限制

- 定向验收：最终 D 版通过 **303 项检查**，独立版通过 **310 项检查**；两版均有 **30 个本地预览引用**全部可达、无远程 URL。检查含 FIXTURE 十行与九式插入一致、标题/分节角色、19 行顺序、页面尺寸/墨色、无裁切/无溢出/无回退、仅矩阵有后处理、矩阵双高括号像素、20 张放大图、公式元数据、轨迹 float32 配对及 pen-up 切分、D 轨迹/行图摘要、PDF 两页/MediaBox/无损图像流与 PNG 像素逐字节一致、预览摘要与链接。
- 最终采用版页面摘要：`A58488BFE2B9F593E69F9FB172303F02F1249A3F0E554FB6814CE1855D8C9816`（第 1 页）、`E4903394EA9DD8B245218AC6BAE02A4BE466BB580D39DC2D6259B316D25BA1E9`（第 2 页）；PDF `6D43E550E191E86B54929B6094D048EDA6D6AEA6E6C8AC8618E8CA3D1F922E5E`；预览 HTML `06F7C3025280E9A79B8BC37AE1A53575E5B3A90E9BAAF9DBB5B6D5707E96C389`。独立版页面 `22BD5CBC68FEA7DCFD7337755CD2D4D8AA4E198CB676ED06F0212EC483002D36`、`62560FEC294D27A045FF91F18B346DAC2B1B3C30D8CE2906E85DFB69A811A575`；PDF `6B94ECBA070C8B7AC1CB068314DCE3662E9A60397ABD38DD149FFB223380187A`。
- 最终页池化笔宽：D 版汉字 **4.00/4.25/4.47 px**（中位/均值/p90，22092 样本）、公式 **4.00/4.39/8.00 px**（5223 样本）；独立版汉字 4.00/4.27/4.47 px（20369 样本），公式相同。两版均延续第十四轮样张 C 的 4.00/4.00 px 中位。
- 实测：D READY_API 冷运行 **99.062 s 墙钟、峰值 304.1 MiB**（D 内部 `totalWallSeconds=98.1551`、生成 95.0434 s、模型载入 0.334 s；110 字次、79 新生成、31 次未触发新推理的复用、0 缺字）；D 版导出内部 2.515 s（外层约 3.411 s）；九式渲染内部 0.991 s（外层约 1.166 s）。从 D 冷运行到含公式成品落盘的有效管线约 **103.6 s**（不含探索、目检、文档、验收）。独立版尾五行冷生成内部 86.377 s（外层约 87.18 s）、导出内部 2.604 s（外层约 3.827 s），有效管线约 92.2 s。两版缓存/耗时边界不同，不与 D 的最终热重开实验相加估算。
- **pen-up 修复：** 复核发现 R14 旧原始行图未在连续重复点切分，存在抬笔连接伪笔段（探针见 `run-001/probes-penup/`）；最终两版均从轨迹重绘并切分，汉字池化均值由 4.59 降到 4.25–4.27 px、p90 由 6.00 降到 4.47 px，中位保持 4.00 px。第十四轮旧行图未改，仅作只读基线。
- PDF 已实际可视化复核：无头 Chrome/Edge 直接打开本地 PDF 只截到查看器背景；改用本机系统自带 `Windows.Data.Pdf`（WinRT，`run-002/render-pdf-winrt.ps1`，退出 0）加载最终 `run-002/export/document.pdf`，报告 2 页并输出 `run-002/pdf-winrt-page-1.png`、`pdf-winrt-page-2.png`（实际 3072×4096，3:4）。目视两页方向与内容正确；缩到 1536×2048 后与成品 PNG 的平均绝对像素差 0.24–0.29/255，约 94.6–95.6% 像素完全一致，确认 PDF 页面无拉伸、无内容缺失。其他第三方 PDF 阅读器未逐一测试。
- 未验项：D 的热重开/改字实验由 D 负责（C 只消费一次冷运行）；任意长稿/未登 LaTeX/其他 seed/字体/页面尺寸；OCR/断笔自动判定/DTW/审美评分；正式产品渲染器接入；导出进程内存峰值（D 冷运行内存已测）；其他 PDF 阅读器未逐一测试。字体/权重/缓存不打包、不再分发。
