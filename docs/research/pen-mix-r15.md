# 第十五轮 C · PenGPT 汉字与 Md2Handwriting 多页手写稿

2026-12-31，北京时间。`BASE=HEAD=783ae87cf46aec12bcc0a55fcaa6b20cf80eb366`，独立 `STATE=RUNNING`。本线只写 `tools/p0/pen-mix-r15/`、本记录、`docs/agents/round15/agent-c/REPORT.md` 与忽略目录 `target-round15/C/`；未改旧轮、正式渲染器、POM、公共接口或其他线，未下载、安装、训练、上传、打包、调用外部模型或访问平台/私人资料，未提交、切分支或派子任务。

**状态 READY。最终采用版：** C 在 `run-002` 冷缓存消费 D 已公布 `READY_API round15-glyphs-v1`，输出两节成品。
[离线预览](../../target-round15/C/run-002/export/preview/index.html) ·
[第 1 页 PNG](../../target-round15/C/run-002/export/page-1.png) ·
[第 2 页 PNG](../../target-round15/C/run-002/export/page-2.png) ·
[双页 PDF](../../target-round15/C/run-002/export/document.pdf) ·
[完整清单](../../target-round15/C/run-002/export/manifest.json) ·
[复现说明](../../tools/p0/pen-mix-r15/README.md) ·
[C REPORT](../agents/round15/agent-c/REPORT.md)。

**独立旧轨迹基线（D READY_API 公布前完成，仍保留）：**
[预览](../../target-round15/C/run-001/export/preview/index.html) ·
[第 1 页](../../target-round15/C/run-001/export/page-1.png) ·
[第 2 页](../../target-round15/C/run-001/export/page-2.png) ·
[PDF](../../target-round15/C/run-001/export/document.pdf) ·
[清单](../../target-round15/C/run-001/export/manifest.json)。

## 1. 结论

1. 最终 D 采用版用共同十行中文与统一九式生成两页 1536×2048 成品：第 1 页为标题、正文与主样五式；第 2 页以「计算与检验」分节，含其余中文与四式。十行九式逐项存在、顺序正确，没有删式、空白掩盖、裁切或回退。
2. 延续第十四轮盲选样张 C（协调甲·蓝黑）的清晰度：汉字以原始 1.60 线宽从轨迹切分重绘，标题 0.92、正文/分节 0.83；九式由 Md2Handwriting 以 `formula_scale=0.86`、`formula_stroke_width=0.6`、`math_symbol_bold_strength=0.0`、`formula_opacity=100` 渲染；统一墨色 `#26394A`。最终页池化中位笔宽为 **汉字 4.00 px / 公式 4.00 px**；独立版同为 4.00/4.00 px。
3. **pen-up 修复：** 复核发现 R14 旧原始行图脚本未在连续重复点上切分，抬笔处被连成多余笔画。最终两版都改为从保存轨迹逐笔段重绘（不连接抬笔间隙），笔宽中位保持 4.00 px、均值由 4.59 降到 4.25–4.27 px、p90 由 6.00 降到 4.47 px；旧原图未改，仅作基线。
4. **矩阵修复：** Md2Handwriting 上游 `pmatrix` 没有外围括号；导出层以同一墨色补绘一对高括号（矩阵由 152×156 变为 224×176），并在清单与放大对照中标明“上游缺结构、由 C 导出层补绘”。上游原样保留在 `zoom/matrix-upstream-{1x,2x}.png`；其余公式字形未重绘。
5. **D 接入：** 开工时 D 尚未交接；C 先完成独立基线。D 于 20:00:01 公布 `READY_API round15-glyphs-v1` 后，C 只读其 `glyphs.py`（SHA-256 与公布值一致）在 C 自己的新缓存/输出目录冷跑同稿一次：110 字次全部放置、79 个新生成、31 次同稿内复用、0 缺字；外部 99.062 s、峰值 304.1 MiB。最终采用版为 `run-002`，详见第 7 节。

## 2. 同稿与结构

`tools/p0/pen-mix-r15/inputs/manuscript.md`（SHA-256 `AAFCE09DD4662F615EDCFE48FA4D19792D402A17C05E6F549B8DDCE9C22EC7FE`）为 UTF-8 Markdown：

- `# 简谐运动` 作标题，`## 计算与检验` 作第二节起点并另起页；
- 其余为纯中文行；
- `<!-- after: id[, id] -->` 指定公式插入点，不把 ID 写进画面。

解析后的十行中文与 FIXTURE 第 1–10 行逐字一致，九式插入顺序为：`x-of-t`、`amplitude`（第 2 行后）→ `v-max`（第 3 行后）→ `acceleration`（第 4 行后）→ `period`（第 5 行后）→ `nested-fraction`（第 7 行后）→ `definite-integral`（第 8 行后）→ `matrix`（第 9 行后）→ `piecewise`（第 10 行后）。公式原始 LaTeX 只从 `inputs/unified-formulas.json` 读取；该文件与共享 `tools/p0/formula-r13/inputs/unified-formulas.json` 逐字节相同，SHA-256 `3C35BB04B4E4A74760869F604DF0EECDA86A1B880205FB0F38EEC0DAA2DBA09C`。

逐页顺序：

- 第 1 页（10 项）：`zh-1`（标题）、`zh-2`、`x-of-t`、`amplitude`、`zh-3`、`v-max`、`zh-4`、`acceleration`、`zh-5`、`period`；
- 第 2 页（9 项）：`zh-6`（分节）、`zh-7`、`nested-fraction`、`zh-8`、`definite-integral`、`zh-9`、`matrix`、`zh-10`、`piecewise`。

## 3. 轨迹来源与公式渲染

### 3.1 独立旧轨迹基线（run-001）

- 前五行从 `target-round14/C/run-001/pengpt/trajectories.npz` 只读复用；轨迹 SHA-256 `14A3A80976AC3DCB432C92DC02C3770AB056B7F86DE22CAC10B48EC9E64826B2`。旧五行原始行图 SHA-256 依次为 `0A2CAC299E57D5F58C718051B9F64806C93ECCFAEDB66C5F7A881E678CC199A9`、`DDF778DCFC7958B666E3B4B389B389DE8AE2E23994C43211A021CC881F2077A8`、`E8C8216A064B6C85A5220DA426704B9C7FD518BC5C2E177F0CC2A0A5A8832F90`、`E7AF0C92EFD932340985F7A233DB6854F38CF7E2D235A6E06662F850D0A5591F`、`3DD09A30AF3E550EDF52DDD2CA218825A78547C061F02D17A38FA2B8E923B044`。
- 第 6–10 行由本线用 R14 包装脚本以 PenGPT-Chinese 5.2M、CPU、seed 0、温度 0.7 新生成一次，输出 `run-001/pengpt-tail/`；输入 `inputs/tail.txt` SHA-256 `B6CAACA6B34DDAD8E6D4A3B0D9DB9CDC47473AF118CDB143F3BCCF060FE71731`。5 行共 62 字次、51 个唯一汉字（5/14/16/12/15 字），`skipped=[]`，`wordsReturned==len(chars)`；模型载入 0.397 s，内部总计 86.377 s（外层命令墙钟约 87.18 s）。checkpoint SHA-256 `EC54AE49450AC64FDB26D6B39E26C7BF2D615B7D06113D7BBA86F9E3C23BEC80`；轨迹档案 `run-001/pengpt-tail/trajectories.npz` SHA-256 `4702C259CCB50736B33929E5E8B7E33951787F1E931D62E3FD60270849E689CD`；62 个字符数组×2 键，配对 float32、有限值，`allow_pickle=False`。
- 独立版最终十行行图均由 `Export-PenMix.py` 从上述轨迹重绘并切分 pen-up（非直接贴旧 PNG），输出在 `run-001/export/glyphs/zh-01.png`…`zh-10.png`。旧原图仍保持原摘要未变。
- 合稿共 110 个汉字字次、79 个不同汉字。

### 3.2 最终 D READY_API 版（run-002）

D 的 `READY_API` 于 2026-12-31 20:00:01 公布：入口 `tools/p0/pen-cache-r15/glyphs.py`，`API_VERSION=round15-glyphs-v1`，19,901 字节，SHA-256 `80BCFBA5A513B582A0C26806A6179854C08838F102EEB8B75604EFD29E137A67`。C 在执行前核对实际脚本摘要与该值一致，运行后摘要仍一致。

- 调用：`glyphs.py --input tools/p0/pen-mix-r15/inputs/all-lines.txt --cache target-round15/C/run-002/glyph-cache --out target-round15/C/run-002/glyphs-out --seed 0`。输入是 C 自己的十行纯汉字（SHA-256 `4515F707D35CFD056DF3F39F9D2B4F99E851809569A799DBEE6EDCC1F45E035C`）。缓存与输出均在 C 自己的 `run-002`；未改 D 目录。
- 实际为**新空缓存冷运行**：`cacheHitKeys=0`、`cacheMisses=79`、`newlyGenerated=79`、`cacheHits=31`（同稿内重复字未再次触发推理的复用，不是已有磁盘缓存命中）、`totalChars=110`、`renderedChars=110`、`uniqueChars=79`、`failedChars=0`、`corruptCacheEntries=0`、`modelLoaded=true`。缓存目录含 79 个条目文件、共 140858 字节；格式 `pencache-r14-v1`。
- 实测（C 用既有 `tools/p0/handwriting-r12/Measure-Process.py` 包装，退出 0）：外部墙钟 **99.062 s**、峰值 RSS **304.1 MiB**。D 内部 `totalWallSeconds=98.1551`、`generationSeconds=95.0434`、`modelLoadSeconds=0.3342`、`layoutSeconds=0.0042`、`cacheLookupSeconds=0.0046`、`trajectoryWriteSeconds=0.0025`。固定 seed 0、温度 0.7、CPU 4 线程、风格 `glyph_kai.hand/text_drop=1.0 shapes-only`、checkpoint SHA-256 同上。
- 输出 `glyphs-out/meta.json` SHA-256 `906E16F49CEE99756B261EFFA9F57180E14B0E0E8305C9585AFFD4BBA9DC0F5B`；`trajectories.npz` SHA-256 `0EFFFACD1CE658207A0B245A6DEECBB16D269E315A463CFF22B727C7AF0CC396`；220 个数组（110 个字符的 x/y 对）、14519 个 x 点，`allow_pickle=False`、float32、有限、等长配对；`arraysSha256=CE4A2427B24393EE3ECB059304920BA72494BF8F631712F9E8D45F8D4CD76898`。检查按 D 的接口说明切分每笔末尾显式 pen-up 重复点，不连接抬笔间隙。
- D 版与独立版的轨迹并非逐点相同：同为 110 个字符数组，长度相等的只有 11 对，x/y 都逐点相同的有 4 对；D 版按唯一字缓存后按同稿布局，字形细节/间距与 R14 多字保存轨迹不同。两版文本、顺序、行数、风格与笔宽中位一致，均完整无缺字；页面哈希不同属预期。最终采用 D 版，独立版保留作对照。

### 3.3 公式渲染

Md2Handwriting 源码提交 `d6a2260e494faa0d9f9d00eef690ac4268c7e5a0`；由 R14 只读包装脚本调用上游 `render_formula_image()`，统一九式输入、seed 0、base size 96，输出 `run-001/formulas/`，两版共用同一组九图。设置固定为 `formula_scale=0.86`、`formula_stroke_width=0.6`、`math_symbol_bold_strength=0.0`、`formula_opacity=100.0`、`formula_jitter_factor=32.0`、`formula_line_waviness=2.6`；内部计时 0.991 s（外层约 1.166 s）。九张原图尺寸：`x-of-t` 558×89、`v-max` 233×73、`amplitude` 231×60、`acceleration` 177×50、`period` 222×113、`nested-fraction` 173×117、`definite-integral` 380×86、`matrix` 152×156、`piecewise` 683×193。公式元数据 `run-001/formulas/meta.json` SHA-256 `AB761E70549F47589C1AB18185F56E5E77147404BD6AA3E901E5D8F0DEC0511D`。

## 4. 公式结构与导出层补括号

- 定向探针（`run-001/probes-matrix/`）：原生 `pmatrix` 无括号；`\left(\begin{matrix}...\end{matrix}\right)` 与 `\left(\begin{pmatrix}...\end{pmatrix}\right)` 只生成普通大小括号，位于首行两侧，不能跨两行包住矩阵；`\bigl(...)\bigr)` 被画成字面命令。因此不改写原始 LaTeX，不假称上游完整输出，而在导出层为 `matrix` 补绘高括号。
- 补绘方式：从矩阵原图 alpha 扩展左右各 36 px、上下各 10 px，以 4× 超采样、3.7–4.5 px tapered 笔画（带轻微连续摆动）画左右高括号，LANCZOS 缩小后与矩阵本体 alpha 合并，统一着色 `#26394A`。最终矩阵 224×176。上游矩阵原图 SHA-256 `FB2DB3574F44C001DD7719E961C6C17E0CCE2EE218DFCF4D57CD6F07BF5111FA`；补后图层 SHA-256 `C306DA7D9097B56DC85D943CC9BA739D0FD27BCFDF73BEEF2C543DC6F842C10F`。两版清单均记 `upstreamMissingStructure=["outer parentheses"]`、`postprocess=["outer-parentheses"]`。
- 矩阵内部元素、分段函数大括号、嵌套分数、定积分上下限与根号均为上游原样渲染。`acceleration` 的负号紧贴等号属上游行为（`-\omega`、`-\,`、`- `、`-\quad` 四种输入输出相同）；`piecewise` 两行条件间距亦为上游行为。未手改这些符号。
- 九式落版缩放均为 1.0；均未启用额外缩宽；无回退、无删式、无裁切。

## 5. 排版与最终 D 版逐项清点

画布 1536×2048、背景 `#faf9f3`、RGB。中文左边缘 120 px，公式左边缘 346 px。每页统一行高（至少 160 px，或最大内容高+4 px 的较大者）与 16 px 间隙，整块垂直居中；行内垂直居中，公式再上移 3 px，中文偏移 0。标题 0.92，正文/分节 0.83。两版页几何相同：第 1 页顶边 152、行高 160、10 项；第 2 页顶边 74、行高 197、9 项。

下表为最终 D 版 `run-002/export/manifest.json` 的实测值（括号内为行框中心偏移/墨迹中心偏移，px；笔宽为行框中位）：

| 总序 | 页 | 项目（角色） | 文本 / 公式 | 落版框 (x, y, w, h) | 缩放 | 中位笔宽 | 中心偏移（框/墨） | 备注 |
|---:|---:|---|---|---|---:|---:|---|---|
+| 1 | 1 | zh-1（标题） | 简谐运动 | 120, 176, 305, 111 | 0.92 | 4.00 px | −0.5 / −0.5 | D 轨迹切分重绘 |
+| 2 | 1 | zh-2 | 质点沿水平直线振动 | 120, 356, 612, 103 | 0.83 | 4.00 px | −0.5 / −0.5 | — |
+| 3 | 1 | x-of-t | `x(t) = A\cos(\omega t + \varphi)` | 346, 537, 558, 89 | 1.0 | 6.00 px | −2.5 / −2.0 | — |
+| 4 | 1 | amplitude | `A = 0.08\,\mathrm{m}` | 346, 727, 231, 60 | 1.0 | 5.66 px | −3.0 / −3.0 | — |
+| 5 | 1 | zh-3 | 经过平衡位置时速率最大 | 120, 876, 831, 119 | 0.83 | 4.00 px | −0.5 / −0.5 | — |
+| 6 | 1 | v-max | `v_{\mathrm{max}} = A\omega` | 346, 1073, 233, 73 | 1.0 | 4.47 px | −2.5 / −3.5 | — |
+| 7 | 1 | zh-4 | 加速度方向与位移方向相反 | 120, 1240, 847, 95 | 0.83 | 4.00 px | −0.5 / −0.5 | — |
+| 8 | 1 | acceleration | `a = -\omega^{2} x` | 346, 1436, 177, 50 | 1.0 | 4.00 px | −3.0 / −3.5 | 负号紧贴等号为上游行为 |
+| 9 | 1 | zh-5 | 周期由质量和劲度系数决定 | 120, 1586, 869, 108 | 0.83 | 4.00 px | 0.0 / 0.0 | — |
+| 10 | 1 | period | `T = 2\pi\sqrt{\frac{m}{k}}` | 346, 1757, 222, 113 | 1.0 | 2.00 px | −2.5 / −1.5 | 根号/分数完整 |
+| 11 | 2 | zh-6（分节） | 计算与检验 | 120, 122, 371, 101 | 0.83 | 4.00 px | 0.0 / 0.0 | 第二节起点 |
+| 12 | 2 | zh-7 | 先化简分式再考虑自变量的范围 | 120, 333, 919, 105 | 0.83 | 4.00 px | 0.0 / 0.0 | — |
+| 13 | 2 | nested-fraction | `\frac{1}{1 + \frac{1}{x}} = \frac{x}{x + 1}` | 346, 537, 173, 117 | 1.0 | 2.00 px | −3.0 / −3.0 | 嵌套分数完整 |
+| 14 | 2 | zh-8 | 速度对时间的积分等于位移的变化量 | 120, 760, 1135, 103 | 0.83 | 4.00 px | 0.0 / 0.0 | — |
+| 15 | 2 | definite-integral | `\int_{0}^{T} v(t)\,\mathrm{d}t = \Delta x` | 346, 979, 380, 86 | 1.0 | 4.00 px | −2.5 / −2.5 | 上下限完整 |
+| 16 | 2 | zh-9 | 不同质量可以写成对角矩阵 | 120, 1184, 778, 107 | 0.83 | 4.00 px | 0.0 / 0.0 | — |
+| 17 | 2 | matrix | `\begin{pmatrix} m & 0 \\ 0 & M \end{pmatrix}` | 346, 1359, 224, 176 | 1.0 | 5.66 px | −3.5 / −3.5 | **导出层补外围括号** |
+| 18 | 2 | zh-10 | 最后检查分段函数在零点处的取值 | 120, 1609, 1079, 108 | 0.83 | 4.00 px | −0.5 / −0.5 | — |
+| 19 | 2 | piecewise | `s(t) = \begin{cases} A\cos(\omega t), & t \ge 0 \\ 0, & t < 0 \end{cases}` | 346, 1777, 683, 193 | 1.0 | 4.00 px | −3.0 / −3.0 | 大括号/条件完整 |

独立版 `run-001` 页几何相同，但汉字轨迹来自 R14 保存轨迹/本轮新尾稿，字形与间距不同，故汉字行框尺寸与页面哈希不同；两版清单各自记录实际值。笔宽量测同 R14：alpha≥128 为墨，3×3 最大滤波距离脊线取 2×EDT，逐行统计后按类别池化。最终 D 版汉字 22092 样本：中位 4.00 / 均值 4.25 / p90 4.47 px；公式 5223 样本：中位 4.00 / 均值 4.39 / p90 8.00 px。独立版汉字 20369 样本：中位 4.00 / 均值 4.27 / p90 4.47 px；公式相同。该指标是最终页像素近似，不是物理笔宽；标题/分节与其他行因放大或字形结构有行级差异。两版均目检未见意外断笔或裁切；未做 OCR、断笔自动分类或 DTW。基线偏移按层框中心与墨迹中心记录，公式统一设 −3 px 后实测约 −1.5 至 −3.5 px，中文 −0.5 至 0 px。

## 6. 成品摘要与验证

- **最终 D 版（run-002）**：第 1 页 `A58488BFE2B9F593E69F9FB172303F02F1249A3F0E554FB6814CE1855D8C9816`，第 2 页 `E4903394EA9DD8B245218AC6BAE02A4BE466BB580D39DC2D6259B316D25BA1E9`，PDF `6D43E550E191E86B54929B6094D048EDA6D6AEA6E6C8AC8618E8CA3D1F922E5E`，预览 HTML `06F7C3025280E9A79B8BC37AE1A53575E5B3A90E9BAAF9DBB5B6D5707E96C389`。`Verify-Export.py` 通过 **303 项检查、30 个本地预览引用**，日志 `run-002/logs/verify-export.json`。
- **独立基线（run-001）**：第 1 页 `22BD5CBC68FEA7DCFD7337755CD2D4D8AA4E198CB676ED06F0212EC483002D36`，第 2 页 `62560FEC294D27A045FF91F18B346DAC2B1B3C30D8CE2906E85DFB69A811A575`，PDF `6B94ECBA070C8B7AC1CB068314DCE3662E9A60397ABD38DD149FFB223380187A`，预览 HTML `D9567BEFB459B586A3896DA501BF1B06F1CBC9212994DA58A62DC56B17F6B722`。通过 **310 项检查、30 个本地预览引用**，日志 `run-001/logs/verify.json`。
- 两版 PDF 均由本线用标准库+zlib 写成两页图像 PDF：每页 MediaBox 1152×1536 pt（3:4），嵌入 DeviceRGB 8 位 FlateDecode 图像 1536×2048，内容流将图像等比铺满整页；无重采样、无拉伸。校验脚本解析 PDF 对象，确认两页数、MediaBox、各页嵌入图像尺寸，并把 FlateDecode 解压后的像素流与对应 PNG 的 RGB 字节逐字节比较一致。
- 校验还覆盖：FIXTURE 十行与九式插入逐项一致、标题/分节角色、19 行顺序、页面尺寸/不透明 RGB/#faf9f3/#26394A、逐项无裁切/无溢出/无回退/仅矩阵有后处理、矩阵补前后文件摘要及左右高括号像素、20 张放大图存在且 2× 为 1× 两倍、公式元数据与九图摘要、轨迹 float32 配对与 pen-up 切分、最终十行行图摘要、独立版 R14/R15 旧原图与轨迹摘要保持不变、D 的 meta/轨迹摘要与渲染行摘要、预览无外网 URL 且 30 个本地引用全部可达。
- 视觉检查：实际查看两版最终第 1、2 页及 `matrix-2x`、`matrix-upstream-2x`、`nested-fraction-2x`、`definite-integral-2x`、`piecewise-2x`、`period-2x`，确认标题/分节可读、两行矩阵有完整括号、嵌套分数/根号/上下限/分段大括号与条件符号均在，未见裁切、空白替换或画外溢出。用本机无头 Chrome 打开最终 D 版离线预览并截图（`run-002/preview-top.png`，SHA-256 `A7718D61F97B977F55A1CBDD6F66D2CDDA0B7850FA5D1ED85377AA25245F8B61`），标题、两页缩略、D 版本信息与链接可见。
- **PDF 实际可视化复核通过**：本机无 pdftoppm/mutool/magick/gswin64c，且无头 Chrome/Edge 打开本地 PDF 只截到查看器背景（`run-001/pdf-page-1.png` 及 `run-002/pdf-render-{chrome,edge}.png`，约 10 KB，不作渲染证据）。改用系统自带 WinRT `Windows.Data.Pdf`（脚本 `run-002/render-pdf-winrt.ps1`，退出 0）加载最终 `run-002/export/document.pdf`：识别到 2 页，渲染输出 `run-002/pdf-winrt-page-1.png`（SHA-256 `52373307B6D62EF8E7E1C974F70C0AC0171F381327BB2C8006EC450A0C2338C1`）与 `pdf-winrt-page-2.png`（SHA-256 `BCC5D7544D23696D44297E0E31E8EFE073D54032C93A3BB31BAD36DE83730780`），实际 3072×4096、3:4。实际查看两张渲染图，两页方向、标题/分节、九式、矩阵括号均正确、无裁切；缩到 1536×2048 后与成品页面 PNG 的平均绝对像素差分别为 **0.2354 / 0.2894**（0–255 标度）、p99 差 8/9、约 **95.64% / 94.60%** 像素完全一致，确认无拉伸/无缺页/无内容缺失。其他第三方 PDF 阅读器未逐一测试。
- 两版缓存/字体/系统限制：只据本机合成稿与已核准资产；字体/权重/缓存未打包；未验证其他页面尺寸、其他 seed/字体、任意长稿、真实作业/账号或正式渲染器接入；无 OCR/DTW/自动审美评分。

## 7. 实际缓存版本与 D 联调证据

主交付采用版本为 **D `READY_API round15-glyphs-v1` 的 `glyphs.py`（SHA-256 `80BCFBA5A513B582A0C26806A6179854C08838F102EEB8B75604EFD29E137A67`，19,901 字节）**。C 只读该工具和交付说明，未改 D 目录；C 的缓存 `run-002/glyph-cache/` 与输出 `run-002/glyphs-out/` 均在 C 自己的新运行目录。运行前实际脚本摘要与 D REPORT 公布的 READY_API 一致；`meta.json` 中 `apiVersion`、`scriptSha256`、`inputSha256`、`checkpointSha256` 与公布值/输入一致。

- 成功证据：退出 0；`run-002/logs/d-cold.json`（Measure-Process 记录：wall 99.062 s、peak RSS 304.1 MiB、exit 0）；`run-002/logs/d-cold.out`（D stdout：110 字次、110 放置、31 复用、79 新生成、0 缺字、generationSeconds 95.043、totalWallSeconds 98.1551）；`glyphs-out/meta.json`（110/110/79/31/79/0，`cacheHitKeys=0`、`cacheMisses=79`、`modelLoaded=true`）；缓存 79 个条目、140858 字节。D 的轨迹/行图已按第 3.2 节校验。
- 最终 D 版导出与预览：`run-002/logs/export-d.log`、`run-002/logs/build-preview-d.log`、`run-002/logs/verify-d.log` 与 `verify-export.json`；导出内部 2.515 s（外层约 3.411 s），预览构建内部 0.024 s，验收内部 0.685 s。页面/PDF/预览哈希见第 6 节。
- 与独立版的关系：独立版生成时 D 尚未公布 READY_API（开工时其 REPORT 为 NOT_STARTED、工具目录不存在）；独立版不依赖 D 输出，完成于 `run-001`。D 公布后最终版消费其冷运行；两版保留、互不覆盖。D 自己的冷/热重开/改末一字实验由 D 完成并报告，C 不把其数据并入本线耗时。
- 未做：C 未另跑 D 的热重开或改字实验（按任务分工由 D 进行）；未在 C 内复制 R14 缓存加速（本线选新空缓存冷跑，以实际验证 D 接口与计数口径）。若 D 后续修订版本，本记录只对应上述脚本摘要与 READY_API 时间。

## 8. 实测耗时与资源

各阶段独立进程，计时边界不同，不能相加为同一进程吞吐：

| 阶段 | 外层实测 | 内部计时 | 备注 |
|---|---:|---:|---|
| 独立 run-001 第 6–10 行 PenGPT 冷生成 | ≈87.18 s | 86.377 s | 模型载入 0.397 s；62 字次、51 唯一字 |
| D run-002 READY_API 冷生成 | **99.062 s** | 98.1551 s | 生成 95.0434 s、载入 0.3342 s；峰值 **304.1 MiB**；79 新生成、31 同稿复用、0 缺字 |
| 九式 Md2Handwriting 渲染（两版共用） | ≈1.166 s | 0.991 s | seed 0、base 96、九式全部成功 |
| 独立 run-001 导出（切分重绘+落版+PDF+放大图+清单） | ≈3.827 s | 2.604 s | 从轨迹重绘十行 |
| 最终 run-002 导出（消费 D 轨迹+落版+PDF+放大图+清单） | ≈3.411 s | 2.515 s | 十行从 D 轨迹切分重绘 |
| 预览构建 run-001 / run-002 | — | 0.019 s / 0.024 s | 均为最新构建 |
| 定向验收 run-001 / run-002 | — | 0.735 s / 0.685 s | 不含人工目检 |

- 有效计算管线（从汉字轨迹生成到含公式成品落盘，不含探索、目检、文档、验收）：独立版约 **92.2 s**（87.18 + 1.166 + 3.827）；最终 D 版约 **103.6 s**（99.062 + 1.166 + 3.411）。D 版模型生成约占 96%。
- 实际会话从 2026-12-31 19:50 开工到停写见 REPORT；期间包含读规范、矩阵/pen-up 探针、目检、D 接口核对、写文档与验收，无空等/睡眠轮询，等待 0 分钟。定向验证、目检与 D 联调核对合计约 8–10 分钟，占有效工作约 40–50%，**超过 20% 目标**；原因是本轮包含 D 接口首次联调、pen-up 缺陷复核与 PDF 新格式实际渲染，属必要的正确性验证；未跑全量回归（不适用），也没有扩大为其他输入/seed/字体实验。
- 导出进程峰值内存未单独采样（验收表未要求）；D 冷运行内存已用 Measure-Process 实测 304.1 MiB。新产物只写 C 的 `target-round15/C/`；无后台服务/下载/安装/训练/上传/打包/外部模型/付费/系统设置变更。停写前所有 Python/Chrome 进程退出、无后台作业；旧环境/缓存/权重/字体未改。

## 9. 失败、修正与未验

- **首个导出失败**（run-001，19:57:21 左右）：脚本把公式 JSON 列表顺序当作插入顺序，校验 `used_ids` 失败后退出 1，未产出成品；共同稿实际插入顺序是 `x-of-t, amplitude, v-max, ...`。已改为独立 `EXPECTED_INSERTION_IDS`；其后通过。
- **第二次失败**（19:57:28 左右）：分页循环中局部变量 `page` 被 PIL 图像覆盖，写页清单时报 `'Image' object is not subscriptable`；已改用 `canvas` 并重跑成功。两次失败输出未单独保存文件（当前 `run-001/logs/export.log` 为最终成功日志），失败原因与修正记录于此。
- **笔段缺陷**（20:01:56 发现）：R14/R15 轨迹含显式 pen-up 重复点，R14 旧原始行图脚本未切分，导致抬笔处出现连接线。已在 `Export-PenMix.py` 中新增 `split_pen_up_strokes()` 并用于两版（`run-001/probes-penup/` 保留切分前/后对比）。该修复改变了汉字池化均值/p90 与全部页面/行图摘要（中位仍 4.00 px）。
- **矩阵探针失败路径**：`\left(...\right)` 不产生跨两行括号、`\bigl` 被字面绘制；未采用伪修复，改为明确标注的导出层补绘。`acceleration` 间距命令无效果，保留上游行为。
- **D 接口时序**：开工时 D 为 NOT_STARTED；C 先按任务书完成独立基线。20:00:01 D 公布 READY_API 后，C 只读脚本并核对摘要，20:02:55–20:04:34 冷运行成功；未提前使用未交接接口。
- **未验**：其他第三方 PDF 阅读器未逐一测试（已用系统 WinRT 实际渲染两页）；D 的热重开/改字（由 D 负责）；任意长稿/未登 LaTeX/其他 seed/字体/页面尺寸；OCR/断笔自动判定/DTW/审美评分；正式产品渲染器接入；导出进程内存峰值；其他字体许可与再分发；D 版与独立版字形差异的用户审美偏好（本线按任务要求采用 D 版并由用户看成品决定后续）。

## 10. 权限、边界与停写

- 写入：`tools/p0/pen-mix-r15/`（三脚本、README、四份合成输入）、本记录、`docs/agents/round15/agent-c/REPORT.md`、`target-round15/C/run-001/` 与 `target-round15/C/run-002/`（含导出、行图、轨迹/缓存、探针、预览截图、日志）。未写其他线、旧轮、共享索引、POM 或正式渲染器；未提交/切分支/派子任务。
- 只读：R12 CPU venv、PenGPT 权重/源码/标准笔画、R14 轨迹/旧行图/公式设置、R13 Md2Handwriting 源码/字体/pydeps、D 的 `glyphs.py` 与接口记录。运行设置 `PYTHONDONTWRITEBYTECODE=1`，旧 `__pycache__` 时间保持开工前；D 运行另设离线环境变量。
- 资源释放：停写前检查无残留 Python/Chrome/后台作业；未释放或修改任何外部资源（无外部服务/下载/付费）。D 缓存保留在 C 自己的 `run-002/glyph-cache/`，不写回 D；如需清理由 A 按归档流程处理。
- 停写复核：结束时 `STATE=RUNNING`、`HEAD==BASE=783ae87cf46aec12bcc0a55fcaa6b20cf80eb366`、空索引；`git status --short` 保留其他线既有修改，本线范围仅新增/修改允许路径；Markdown 链接与 UTF-8/空白检查通过；`README.md` 与本记录可由 `Export-PenMix.py`/`Build-Preview.py`/`Verify-Export.py` 复现。最终时间与逐项证据见 [C REPORT](../agents/round15/agent-c/REPORT.md)。
