# 第十三轮 E · LaTeX 手写数学公式与中文混排

2026-12-31，北京时间。`BASE=HEAD=09a5c5c36ce5317851c08452d9aae33f73bfbe0b`，独立入口 `STATE=RUNNING`。本线只写 `tools/p0/formula-r13/`、`docs/research/formula-r13.md`、本线 REPORT 和忽略目录 `target-round13/E/`。未改正式渲染器、POM、公共接口、其他线文件或 Git 索引；未训练、未付费、未上传、未安装系统组件、未读真实作业/账号/聊天/个人笔迹。

**交付状态：READY（本轮独立调研与两条方案本机复现完成；不是产品接入结论）。** 可直接打开的离线报告是 [target-round13/E/run-001/report/index.html](../../target-round13/E/run-001/report/index.html)（绝对路径 `D:\codes\SilentCampus\target-round13\E\run-001\report\index.html`）。报告内有 57 个本地资产，可点击放大；页面不加载远程脚本、字体、样式表或图片。

## 0. 结论先行

1. **本轮真正跑通两条不同方案：** Md2Handwriting（轻量 LaTeX 排版 + handright 字形 + 程序画结构线，属于直接手写风格）和 hfmath 0.0.2（LaTeX → Hershey 单线 SVG）。它们都不是神经手写模型，但技术路径不同；hfmath 更接近“单线笔式矢量”，Md2Handwriting 更接近“手写体公式图片”。
2. **没有任何一条可以替换现有 Java `PaperFormula` 基线。** Java 在 7/9 条统一公式上清晰稳定，矩阵/分段环境在 `\begin` 处拒绝；Md2Handwriting 会画矩阵两行字符但**丢失 pmatrix 圆括号**；hfmath 结构覆盖最好，却把 `\ge`、`\max`、`\bigl` 等未映射命令静默画成字面文本，而且字形不是手写。
3. **真正的手写轨迹优先候选是 Holograph，但本轮未跑。** 它用 SDT 生成汉字/字母/数字笔迹，用 MathWriting 的手写符号，再由 XeLaTeX 排版；本机缺 XeLaTeX/Pandoc，需要约 210 MB 预设数据、PyMuPDF（AGPL-3.0）等依赖和用户对数据/依赖的集中确认。本轮没有下载或运行 Holograph，因此不对其效果排名。
4. **Bimo 比 PenGPT 更易读。** 用同一份 5 行合成中文物理笔记、同一组 Md2Handwriting 公式外部拼排时，Bimo 汉字更接近日常硬笔，PenGPT 更草写；两页都是本线脚本插入公式的外部版式，不是模型原生混排。Bimo 源页面第 4 行有一处额外红笔迹，保留在报告中。
5. **许可仍需警惕。** Md2Handwriting 代码 MIT，但随仓库的字体没有独立许可文件；hfmath 仅 `package.json` 声明 ISC、仓库无独立 LICENSE；Holograph 预设数据 CC BY-NC-SA 4.0，PyMuPDF 是 AGPL-3.0；InkWrite 当前复合许可含非商业与额外限制；若干候选完全无许可证。Bimo/PenGPT 权重仍是 R12 的研究用途权重，不能外推到商业或分发。

## 1. E 线任务、选型与候选

本轮目标是独立调研并复现 LaTeX→手写数学公式，用户保留 Bimo 与 PenGPT-Chinese 汉字，Inkzi 淘汰；统一样例为 `x(t)=A cos(ωt+φ)`、`vₘₐₓ=Aω`、`A=0.08 m`、`a=−ω²x`、`T=2π√(m/k)`、嵌套分数、定积分、矩阵和分段函数；最终交付可放大的离线 HTML、研究稿、脚本和失败样本。

### 1.1 候选表

固定版本为 2026-12-31 本机 `git ls-remote`/GitHub 元数据快照；官方实现、README 和 LICENSE 优先于搜索摘要。

| 候选 | 官方实现 / 固定版本 | 机制 | 依赖、字体、权重 | 许可 | 本轮处理 |
|---|---|---|---|---|---|
| **Holograph** | [Feynman724/holograph](https://github.com/Feynman724/holograph)，`7fbcc3b5f348efe24975d41db6e64ebba867b465`，pyproject v0.1.0 | SDT 逐笔生成 + MathWriting 手写符号；XeLaTeX 排版、TikZ 重绘；15 套预设手迹 | Python 3.10+；XeLaTeX；`pypandoc_binary`（含 pandoc）；PyMuPDF；约 210 MB 预设数据；预设 CPU 可跑，自建手迹需 GPU | 代码 MIT；预设/符号数据 CC BY-NC-SA 4.0；PyMuPDF AGPL-3.0；pandoc GPL | **未跑**：本机无 XeLaTeX/Pandoc；210 MB 数据未下载；依赖与数据许可需用户集中确认 |
| **Md2Handwriting**（PlyusWang） | [PlyusWang/Md2Handwriting](https://github.com/PlyusWang/Md2Handwriting)，`d6a2260e494faa0d9f9d00eef690ac4268c7e5a0` | 轻量 LaTeX 公式排版；中文/英文/数字走 handright 字形；分数、根号等程序画线；支持拍照/打印导出 | Python 3.13；handright 8.2.0；Pillow≥10,<11；matplotlib/numpy/fonttools/python-docx；随仓库中文字体与 PhotoHandMath | **代码 MIT**；字体仅有名称/版权元数据，无独立字体许可文件 | **实跑 + 深读**：9/9 公式返回；作者 sample.md 成功；pmatrix 丢括号 |
| **hfmath**（LingDong-） | [LingDong-/hfmath](https://github.com/LingDong-/hfmath)，仓库 HEAD `7a34aa2c1bfe9bff8578f1ba5ef1162adf4a0d15`；npm `hfmath@0.0.2` | LaTeX 解析为嵌套盒子；单线 Hershey 字形转换为 SVG polyline/path | Node；运行时无依赖；约 158 KB CJS；不需要字体文件或网络 | `package.json` 为 **ISC**；发布包与仓库均无独立 LICENSE 文件 | **实跑 + 深读**：9/9 统一公式；Git blob 26/26 作者样例一致（HEAD） |
| **InkWrite** | [Echo-Denia/InkWrite](https://github.com/Echo-Denia/InkWrite)，`9b2630083928b2fa798ef8bc49f16a8cd83ef9d4` | XeLaTeX 排版 + 手写字体制作/手写稿生成 | XeLaTeX、PyMuPDF 等；本机未安装 | 当前 LICENSE：PolyForm Noncommercial 1.0.0 AND LicenseRef-MITNC-1.1（2026-12-29 起；历史版本 CC BY-NC 4.0），不是 OSI 开源 | **未跑**：缺 TeX；许可约束超出本轮研究使用 |
| **Tex2Hand** | [lihuss/Tex2Hand](https://github.com/lihuss/Tex2Hand)，`6acc1aab43dfbfe529db47e12c778fdc76c44385` | XeLaTeX→PDF→SVG 路径；部分数学字母/符号手绘；Handright 风格 | XeLaTeX、xeCJK、tikz、mathastext、pdftocairo、ImageMagick；Python 3.10+ | 仓库无许可证声明（GitHub API `license=NONE`） | **未跑**：缺工具链；许可不清 |
| **math2image** | [lunlu/math2image](https://github.com/lunlu/math2image)，`8a3eac6c610297da3b02a6cfcdd3c72f5ce9d9af` | LaTeX 文本转图片；手写效果为字体/模糊/纹理 | Python 3.7+、LaTeX 发行版、Poppler | MIT | **未跑**：缺 TeX/Poppler；是排版+图像效果，不是手写轨迹 |
| **latex_to_handwritten** | [Ryan-Big-Data-grade24-scut/latex_to_handwritten](https://github.com/Ryan-Big-Data-grade24-scut/latex_to_handwritten)，`19e38dc4e9752379d7cc42800477738ac5de8a72` | Python 把 LaTeX 经 matplotlib/字体和随机效果输出 | Python、matplotlib 等 | README 称 MIT，但仓库无 LICENSE 文件（GitHub API `license=NONE`） | **未跑**：许可文件缺口 |
| **RealInk** | [crh2007530/RealInk](https://github.com/crh2007530/RealInk)，`8c08854b3e3482d0eba90aa9434ff57f0827df2a` | 纯前端手写笔记/LaTeX 合成；26 字体 | 浏览器；仓库约 74 MB | 无 LICENSE（API `NONE`） | **未跑**：许可不清；没有复制代码 |
| **Text_to_HandWriting_Support_LaTex** | [RightLoop/Text_to_HandWriting_Support_LaTex](https://github.com/RightLoop/Text_to_HandWriting_Support_LaTex)，`64baba5a83d3f935006feb1e4488a3b5d127ed0c` | Electron/Vite 离线笔记；LaTeX 结构线自绘 | Node/Electron | 无 LICENSE（API `NONE`） | **未跑**：许可不清 |
| **md2handwriting**（CmAsterr） | [CmAsterr/md2handwriting](https://github.com/CmAsterr/md2handwriting)，`fa3539e3d6e96d532a15e4479334d093fb1999eb` | 浏览器 Markdown/LaTeX→纸面手写 | 浏览器；仓库约 142 MB | 无 LICENSE（API `NONE`） | **未跑**：许可不清；与 PlyusWang/Md2Handwriting 同名不同实现 |

未列入生成器的方向：

- **识别模型**（UniMERNet、TrOCR Math、手写数学 OCR 等）是“图片 → LaTeX”，与本轮“LaTeX → 手写图片”方向相反；不能把识别准确率当生成质量。
- **MathWriting** 是手写数学轨迹/符号数据集（Google Research），Holograph 用它作为数学符号来源；数据/代码各有条款（Holograph 标为 CC BY-NC-SA 4.0），不是独立可运行的 LaTeX→手写生成器。
- **JLaTeXMath、KaTeX、MathJax** 只完成结构排版或 Web 数学排版，不产生手写笔迹；单列为结构基线/工具，不计入手写生成器。
- 上轮已调研的 **Inkzi 淘汰**；Bimo/PenGPT 只承担汉字混排。SDT/One-DM 等通用手写模型不是 LaTeX→公式生成器，本轮不重开。

### 1.2 优先候选及理由

1. **Holograph**：从代码与 README 看，它把“汉字/字母/数字笔迹、数学符号、TeX 结构”分开处理，最接近“手写数学公式 + 中文笔记”的完整目标；但没有 TeX 工具链和预设数据就不能得到有效的本机证据，因此只记录首个阻塞点，不下效果结论。
2. **Md2Handwriting**：代码许可清晰、Python 依赖小、公式结构和中文/Markdown 版式都在同一工具里；直接生成手写风格。它是本轮直接手写公式的主实跑方案。问题是字体许可和 pmatrix/未知命令的语义正确性。
3. **hfmath**：可复现性最好（Node 无依赖、SVG 矢量、作者样例可精确比较），结构覆盖矩阵/分数/根号/积分/分段；但它是 Hershey 单线字体，不是手写，且命令集有限。定位为结构/回退基线。
4. **InkWrite/Tex2Hand/math2image** 等：都需要本机没有的 TeX/Poppler/ImageMagick 或缺少清晰许可，且有的只是字体加扰动。本轮遵循“大文件/额外权限先集中确认”，没有安装系统工具或下载大包。

## 2. 代码、字体、权重与许可审查

### 2.1 Md2Handwriting

- 仓库许可证 `LICENSE` 为 MIT（Copyright (c) 2026 PlyusWang）。
- 代码审计：本地复制/检出了 `handwriting_app.py`（130,803 B）与 README、requirements。搜索未发现 `requests`、`urllib`、`socket`、`subprocess`、`os.system`、`eval`、`exec`、`webbrowser`、`http://`、`download`、`pickle`、`ctypes` 或外部 `.exe` 调用；本机运行采用 `--no-gui --mode print`，不启用 CuPy/GPU 后处理，不联网。
- 依赖在 requirements 中固定为 `handright==8.2.0`、`matplotlib>=3.8`、`numpy>=2.0`、`Pillow>=10,<11`、`fonttools>=4`、`python-docx>=1.2`。本轮只用 PNG 输出，因此没有安装 python-docx；R13 的 `pydeps/` 只安装 Pillow 10.4.0 与 handright 8.2.0，其他依赖来自既有 R12 CPU venv。
- 字体：`to/香蕉闻雪灵感体.otf` 3,281,036 B，SHA-256 `631158842EC3821BD1141A25BA513CE5947B5765F92D56DC980D249A7058A8CC`，名字表有“香蕉闻雪灵感体”和版权字段，但无字体许可文字；`to/out/PhotoHandMath.ttf` 15,696 B，SHA-256 `FF2BABB356D1AEBD3C5F72FAE6729B9E0F406450BAE64328C2CFE4A4ADEF3B8F`，名称/版本字段写 “Photo Hand Math; extracted from photo”，无许可字段。GitHub 仓库根 LICENSE 是代码许可，不能自动视为字体再分发授权。
- 默认公式路径把 ASCII 字母/数字交给 handright（使用主字体），数学符号优先用 PhotoHandMath；`\begin{pmatrix}` 等环境只按行堆叠，没有矩阵括号；未知命令一般变成 text_box 字面。作者自己的 `outputs/1.2_print_001.png` 也出现 `\Longrightarrow` 被写成字母 Longrightarrow。
- 作者原例 `outputs/1.1_print_001.png`、`1.2_print_001.png`、`1.3_print_001.png` 是仓库自带页面；没有与本机统一输入绑定的 Markdown。本机用作者 `sample.md` 成功运行，但不宣称逐字节复现了作者页。

### 2.2 hfmath

- npm tarball `hfmath-0.0.2.tgz` 170,141 B，SHA-256 `4125B94D5C23B0A30E3D89E4A29ECE99656DED7B7B7A37B5FC8C0B0D36594C71`，解包 170,141→约 487 KB 源包；无运行时依赖。
- 仓库 HEAD `7a34aa2c1bfe9bff8578f1ba5ef1162adf4a0d15` 的 `dist/hfmath.js` SHA-256 `6E6E59802BDE83AFFB4C5670F3FB41EFD9C0207384759CFDEB69E9111AD13563`；另有 `src/`、`tools/tests.md`、`samples/000..025.svg`、`assets/*.svg`。作者 README 声称约 140 KB、无依赖、支持嵌套分数/矩阵/对齐；本机 Node 直接 `require`，无网络、无系统安装。
- 许可：npm `package.json` 和仓库 `package.json` 写 `"license": "ISC"`；npm tarball 与 Git 仓库中都没有独立 LICENSE 文件。合规再分发前需上游补齐许可证文本。
- 复现：用 `tools/samples.js` 的同一选项（SCALE_X=24、SCALE_Y=24、STROKE_W=2、BG_COLOR=white）运行仓库 `tools/tests.md` 的 26 个输入，与 Git blob（不是 Windows 工作树，避免 CRLF 转换）比较，仓库 HEAD 的 26 个均字节一致；npm 0.0.2 为 25/26（`025.svg` 不同）。统一 9 条公式用 HEAD 与 npm 0.0.2 的输出也全部字节一致。因此 npm 0.0.2 与仓库 HEAD 可互证统一公式，但作者样例的版本漂移要如实记录。
- 失败：`\ge`、`\max`、`\bigl` 没有映射会被画成字面文本；`\left(\frac{a}{b}\right)`、矩阵/分段、分数/根号/上下标则能正常结构化。它是单线 Hershey，不是手写模型；不存在真实笔顺、笔压或自然变化。

### 2.3 Holograph（深读、未跑）

- [Feynman724/holograph](https://github.com/Feynman724/holograph)，commit `7fbcc3b5f348efe24975d41db6e64ebba867b465`，pyproject 版本 0.1.0。
- README/pyproject 写：作者核心里汉字/字母/数字由 SDT 网络逐笔生成，数学符号来自 MathWriting；预设手迹 CPU 可运行，TeX 负责公式/表格/TikZ。
- 依赖包括 Python 3.10+、XeLaTeX（TeX Live/MacTeX）、numpy/scipy/pillow/opencv-python-headless/matplotlib/pymupdf/pypandoc_binary/fonttools 等；`holograph download` 约 210 MB 的预设数据/符号笔迹。
- 许可：代码 MIT；`holograph-data-v1.tar.gz` 预设数据/符号 CC BY-NC-SA 4.0；使用的 MathWriting CC BY-NC-SA 4.0、CASIA-OLHWDB 研究用途；PyMuPDF AGPL-3.0；pypandoc_binary 内含 GPL Pandoc。不得把“代码 MIT”误写成整套数据和依赖 MIT。
- 阻塞：本机无 XeLaTeX/Pandoc；未下载数据、未安装 Python/TeX 依赖、未运行；不声称其效果或性能。若下一轮补跑，需要用户集中确认本地 TeX 发行版、约 210 MB 下载、数据许可和非商业实验室使用边界。

### 2.4 其他候选许可（不运行原因）

- InkWrite 当前 LICENSE 是 PolyForm Noncommercial 1.0.0 AND MITNC-1.1，并保留 No Capture 等额外限制；旧版本（至 commit `8069eff…`）仍可按 CC BY-NC 4.0 非商业使用。它的当前许可比一般 CC BY-NC 更复杂，且需要 XeLaTeX。
- Tex2Hand、RealInk、Text_to_HandWriting_Support_LaTex、CmAsterr/md2handwriting 在 GitHub API 的 license 字段为 NONE；未发现根 LICENSE 文件，因此没有复制、运行或再分发代码。
- latex_to_handwritten 的 README 写 MIT，但根目录无 LICENSE 文件；仅记录差异，不当作已核实开源许可。
- Bimo/PenGPT 的权重继续沿用 R12 本机记录：Bimo HF revision `542d77e85394d3f308589e56c58b58c09b2003be`、Bimo descriptor SHA `a2bd1abcbcab64e4d453687b61b34d984ff35d945c515ff7d6ad96ab8fc2e9a1`；PenGPT 5.2M checkpoint SHA `EC54AE49450AC64FDB26D6B39E26C7BF2D615B7D06113D7BBA86F9E3C23BEC80`。只用于本地研究，未作为产品权重。

## 3. 环境与实跑信息

Windows 11 x64；Intel Core Ultra 7 155H（16 核 / 22 逻辑线程）；31.5 GB RAM；无 NVIDIA GPU；完成时 C 盘约 27.18 GB 可用。Python 3.13.5、Node v26.15.0、Java 25.0.1、Edge 159.0.4402.78；XeLaTeX、Pandoc、ImageMagick、Poppler 均不存在。R12 的 CPU venv（torch 2.11.0+cpu、numpy 2.5.5、matplotlib 3.11.2、fontTools 4.69.1 等）被复用但未修改；R13 的 pydeps 只含 Pillow 10.4.0、handright 8.2.0（7.13 MiB，安装于 `target-round13/E/run-001/pydeps/`）。无系统级安装。

### 3.1 hfmath

| 运行 | 结果 | 墙钟 | 峰值 RSS |
|---|---|---:|---:|
| 9 条统一公式（仓库 HEAD） | 9/9 返回 SVG；piecewise 的 `\ge` 为字面；其余结构正常 | 0.250 s | 65.0 MiB |
| 作者样例 26 个（仓库 HEAD） | 26/26 Git blob 一致 | 2.005 s | 87.0 MiB |
| 作者样例 26 个（npm 0.0.2） | 25/26；`025.svg` 不同 | 1.965 s | 86.9 MiB |

测试入口：`Run-Hfmath.cjs`（统一 9 式及失败探针）、`Reproduce-Hfmath-Samples.cjs`（作者 26 个输入，LF 规范化后按 Git blob 比较）；元数据在 `outputs/hfmath/meta.json`、`outputs/hfmath-failures/meta.json`、`outputs/hfmath-author-repro{,-npm}/meta.json`。主输入统一公式的输出选项 `SCALE_X=SCALE_Y=28、STROKE_W=1.6、MARGIN=18`，名义位置约 96 px 视觉级别；作者样例选项 `24/24/2、BG_COLOR=white`。

### 3.2 Md2Handwriting

| 运行 | 结果 | 墙钟 | 峰值 RSS |
|---|---|---:|---:|
| 9 条统一公式，默认字体，base 96 | 9/9 返回；matrix 丢括号；其余可辨 | 2.814 s | 107.4 MiB |
| 9 条统一公式，系统字体回退 | 9/9 返回；matrix 仍丢括号 | 3.419 s | 86.8 MiB |
| 作者 sample.md CLI，print 2x | 1 页 2480×3508 | 4.429 s | 315.5 MiB |
| 统一公式整页 CLI | 1 页；9 个公式 | 2.189 s | 206.1 MiB |

默认字体的 9 个输出尺寸：x(t) 641×105、v_max 268×85、A=0.08m 263×71、a=-ω²x 201×57、T 周期 259×138、嵌套分数 209×139、定积分 433×101、matrix 175×183、piecewise 785×225。作者页 1.1–1.3 的输入未随仓库给出；本机只运行了作者公开的 `sample.md`，不能将后者称为前者的同输入复现。默认字体与系统字体回退均为本机真实输出；系统回退不是作者默认，也不代表许可已彻底解决。

Meta：`outputs/md2handwriting/meta.json`、`meta_system.json`、`outputs/md2handwriting/cli-sample/sample_print_001.png`、`cli-unified/unified-sheet_print_001.png`；命令日志在 `logs/`。手写字形来源主要是 handright 字体扰动与程序结构线，不是神经轨迹；未做 OCR/DTW/用户验收。

### 3.3 Java PaperFormula 基线

`Run-Java-Baseline.py` 从 `HEAD:desktop/src/main/java/org/quietcampus/desktop/PaperFormula.java` 取源码到 `target-round13/E/run-001/baseline-java/src/`，用 javac 与临时 `FormulaBaseline` harness 编译；源 SHA-256 `D789BAE07634C1FADADC9E5029EAE3F0DA7794D9A98687CAE0173B23E1CB474D`。`PaperFormula.Fonts(true)` 以原有笔迹顺序、96 px 名义字号渲染。

- 7/9 通过：x(t)、v_max、A=0.08m、a=-ω²x、T 周期、嵌套分数、定积分。
- matrix 与 piecewise 均抛出 `LayoutError`：“包含暂不支持的命令，请改用数学符号或拆开公式。”
- 运行 6.562 s / 193.7 MiB（含 javac 约 6.249 s；单次）。正式渲染器、POM、公共接口未改；没有把隔离 harness 带入产品。
- 项目既有整页基线（R11 Long Cang）仅作参照，输入与本次统一公式不同；见报告 `baseline-r11-longcang.png` 与它的局部。

### 3.4 Bimo 与 PenGPT 混排

- Bimo：官方 Bimo 0.1.0 + R12 保留 HF 权重，CLI 连续页面 `mixed-note.svg`（1400×1800，参数见 README），26.013 s / 314.8 MiB。中文 5 行按墨迹裁成 5 条，再与 Md2Handwriting 公式外部拼排；保留原句顺序。第 4 行原图中有一处额外红色笔迹。
- PenGPT-Chinese：官方 `v0.1` + R12 checkpoint，`Render-PenGPT-Lines.py` 逐字提示、5 行独立生成，CPU、seed 0、temperature 0.7，65.608 s / 338.1 MiB；48 个字次、39 个唯一汉字，按 360 px/unit 绘制。字间距和换行由本线排版器完成；不是模型原生多行。
- 合成笔记文本：`简谐运动 / 质点沿水平直线振动 / 位移回到原值时速度最大 / 加速度方向与位移方向相反 / 周期由质量和劲度系数决定`；输入 SHA-256 `78294F8F3B2A75E51F5E5C82B8A9016B02DF70D785E7FC45C61A20A63295EA43`。
- 混排公式：统一输入中的前 5 条公式由 Md2Handwriting 默认运行产生；相同的公式 PNG 同时用于两页。合成页 1500×1714，白/暖白底 `#faf9f3`（与 Bimo 原 SVG 背景匹配），Bimo 2x→0.60、PenGPT 0.85 缩放；全部布局记录在 `outputs/mixed/meta.json`。该页是**外部拼排**，不是 Bimo/PenGPT/Md2Handwriting 任一模型的原生输出。
- 目检：Bimo 中文更可读，PenGPT 更草写；公式的粗黑字形与 Bimo 细线字形不一致。PoC 仅证明可以拼在一起，不代表有统一笔迹。

## 4. 统一 LaTeX 输入与核对结果

### 4.1 9 条精确输入

```latex
x(t) = A\cos(\omega t + \varphi)
v_{\mathrm{max}} = A\omega
A = 0.08\,\mathrm{m}
a = -\omega^{2} x
T = 2\pi\sqrt{\frac{m}{k}}
\frac{1}{1 + \frac{1}{x}} = \frac{x}{x + 1}
\int_{0}^{T} v(t)\,\mathrm{d}t = \Delta x
\begin{pmatrix} m & 0 \\ 0 & M \end{pmatrix}
s(t) = \begin{cases} A\cos(\omega t), & t \ge 0 \\ 0, & t < 0 \end{cases}
```

`inputs/unified-formulas.json` SHA-256 `3C35BB04B4E4A74760869F604DF0EECDA86A1B880205FB0F38EEC0DAA2DBA09C`；`inputs/unified-sheet.md` SHA-256 `61ABCDFD063E3B44F867775A64A109BDF2D9300FEDA5CB9F25D4E4294CC0F44D`。主输入用 `v_{\mathrm{max}}` 作一致性对照；`\max` 另有失败探针 `inputs/hfmath-failure-probes.json` SHA-256 `16A29A07DF6A3457B240B5BCAC059B03ED1BF010BDD1B238794998205CDA42D9`。

### 4.2 目检结果

| 核对点 | Md2Handwriting 默认字体 | Java PaperFormula | hfmath |
|---|---|---|---|
| 数字/小数点（0.08） | 可辨；单位 m 贴紧 | 清楚，0.08 m 有间隔 | 清楚 |
| 负号 | 可见但 = 与 − 贴近，近似三横；ω 形似 W | 清楚 | 清楚 |
| 上下标 | 可辨；积分上下限偏挤 | 清楚 | 清楚 |
| 根号范围 | 横线覆盖整个 m/k，有手写抖动 | 正确 | 正确（SVG 可放大） |
| 希腊字母 | ω、φ、π、Δ 可辨 | 正确 | 正确（Hershey 映射） |
| 括号 | 普通括号可读；pmatrix 丢括号 | pmatrix 失败；其它括号正常 | pmatrix、\left/\right 正常；\bigl 失败 |
| 分数歧义 | 嵌套分数线可区分；分母偏小 | 清楚 | 清楚 |
| 分段函数 | 花括号、两行、≥ 正常 | 不支持 \begin | 花括号/两行正确；\ge 字面 |
| 笔宽/基线 | 字形抖动、粗细不定、基线轻漂移 | 手写印刷感字体，基线稳定 | 单线统一宽度，基线规整 |

详细逐式图片与作者原例见 HTML；`outputs/java-baseline/meta.json` 保留错误字符串，`outputs/md2handwriting/meta.json` 与 `outputs/hfmath/meta.json` 保留每式输出 SHA-256。

## 5. 失败样本与归因

1. **Md2Handwriting pmatrix**：`\begin{pmatrix} m & 0 \\ 0 & M \end{pmatrix}` 返回成功图片，但 paren 丢失，只剩两行字符（175×183）。报告里保留图与输入；系统字体回退也不能修复。
2. **Md2Handwriting 作者 Longrightarrow**：作者自己的 `outputs/1.2_print_001.png` 中，`\Longrightarrow` 被写成字母 `Longrightarrow`。1:1 裁切保留。作者版已有“未映射命令画字面”问题，不是本机环境制造。
3. **hfmath 未映射命令**：统一 piecewise 的 `\ge` 和额外探针的 `t \ge 0`、`v_{\max}`、`\bigl(x\bigr)` 均输出字面文本。同一 HEAD 对 `\left(\frac{a}{b}\right)`、紧凑矩阵/分段正常，因此是命令覆盖缺口，不是环境问题。
4. **hfmath 版本差异**：npm 0.0.2 与仓库 HEAD 的 dist 字节不同；统一 9 式输出一致，但作者 26 个样例中 npm 少 1 个（025.svg）。轮末以 HEAD 为主证据，以 npm 为发布版本对照。
5. **Java PaperFormula**：`\begin` 环境被原解析器拒绝；这是现有有界设计，不是本轮新缺陷。需要接入时另行评估，不能直接改正式渲染器。
6. **Md2Handwriting 排版质量**：A=0.08m 的 m 紧贴数字、等号/负号拥挤、积分上下限挤在积分号旁、嵌套分数分母小；这些是可见可读性风险，不是崩溃。与作者 `sample.md` 运行一样，成功返回不等于语义完全正确。
7. **Bimo/PenGPT 混排**：Bimo 原输出有额外红色笔迹；PenGPT 汉字更草；两套中文与公式是外部拼排，公式粗黑字形与 Bimo 细线不统一。不能据此说某个模型已学会多语言混排。
8. **Holograph/TeX 路线未跑**：缺 XeLaTeX/Pandoc、210 MB 数据未下载、依赖许可未确认，这是“未跑”不是“失败”；不得把未跑写成质量差。

## 6. 资源、原料与可复现入口

- 本机原始物料：`target-round13/E/run-001/`（source、pydeps、outputs、logs、tmp、report、baseline-java）。源目录约 37.5 MiB，pydeps 7.13 MiB，输出约 2.86 MiB，报告资产/页面约 8.15 MiB；均为忽略目录。source 只含本次审查的克隆（Md2Handwriting 约 34.7 MiB、hfmath 仓库 1.95 MiB、hfmath npm 包 0.63 MiB；其余小仓库只拉取树/元数据）。
- `target-round12/E/runs/run-001/weights/` 的 Bimo/PenGPT 权重未复制、未修改；`target-round12/E/venv/` 未安装新包，只在 R13 的 pydeps 加 Pillow/handright。
- 输入：`tools/p0/formula-r13/inputs/`（统一公式 JSON/Markdown、混排中文、hfmath 失败探针）；脚本：同目录的 `Run-Hfmath.cjs`、`Reproduce-Hfmath-Samples.cjs`、`Render-Md2Handwriting.py`、`Render-PenGPT-Lines.py`、`Run-Java-Baseline.py`、`Compose-Mixed-Page.py`、`Prepare-Report-Assets.py`、`Build-Report.py` 和 Java harness。
- 主证据：`target-round13/E/run-001/report/index.html`、`report/assets-manifest.json`（57 个资产）、`outputs/md2handwriting/meta.json`（9 项 + 默认字体 SHA）、`outputs/md2handwriting/meta_system.json`、`outputs/java-baseline/meta.json`、`outputs/hfmath/meta.json`、`outputs/hfmath-author-repro/meta.json`（26/26）、`outputs/hfmath-author-repro-npm/meta.json`（25/26）、`outputs/mixed/meta.json`、`outputs/pengpt/meta.json`、`outputs/bimo/mixed-note.json` 和 `logs/*.json`。
- 复现命令、依赖安装和固定版本全部写在 [tools/p0/formula-r13/README.md](../../tools/p0/formula-r13/README.md)。HTML 的“资源和复现”也摘要列出。
- 资源计时：hfmath 9 式 0.250 s / 65.0 MiB；hfmath 26 样例 2.005 s / 87.0 MiB（npm 1.965 s / 86.9 MiB）；Md2 9 式默认 2.814 s / 107.4 MiB、系统回退 3.419 s / 86.8 MiB；Md2 sample 页 4.429 s / 315.5 MiB、统一整页 2.189 s / 206.1 MiB；Java 6.562 s / 193.7 MiB；Bimo 26.013 s / 314.8 MiB；PenGPT 65.608 s / 338.1 MiB。全部单次，不含成功缓存偏移，不是稳定基准；无 GPU 测试。

## 7. 选型与下一步

1. **Holograph 是唯一值得为“真实手写轨迹”再申请条件的候选。** 先集中确认本地 TeX 发行版或可接受替代、210 MB 预设数据、数据 CC BY-NC-SA 4.0 与 PyMuPDF AGPL-3.0 的使用边界，再复现一个最小公式页；不能跳过许可只下载数据。若用户不准，不重复询问、不找镜像。
2. **hfmath 可保留为结构/矢量回退基线。** 在固定提交下它可完全稳定复现，尤其适合矩阵、嵌套分数、积分、分段的矢量骨架；但必须显式维护命令白名单/失败表（至少 `\ge`、`\max`、`\bigl`），不能当手写模型宣传。无独立 LICENSE 文件的问题应先向作者/上游确认。
3. **Md2Handwriting 是当前唯一直接手写风格且跑通的方案，但尚不适合产品。** 下一轮若要继续，先用许可明确的字体替换两张随仓库字体（Segoe Print 回退只能说明技术可行、不能直接作为产品字体），修复 pmatrix 括号与未知命令字面输出，并补 9 条公式的语义/视觉回归。其 MIT 代码可研究，但字体不要随包分发。
4. **正式 Java `PaperFormula` 主线不动。** 保持其可读性与明确失败；任何公式生成接入都应是可选实验层，不能替换正式渲染器。当前它对矩阵/分段环境的拒绝是现有边界，需要产品级需求时再单独设计。
5. **中文混排继续保留“外部拼排”标签。** Bimo 比 PenGPT 可读，PenGPT 更风格化；若下一轮做产品原型，需要另行研究统一的笔宽/基线/字号映射与许可，而不是把本轮混排页当模型能力。

## 8. 验证、未验与停写

测试级别：**L2 本线独立实验**（固定版本、隔离依赖、官方程序/补丁推理、统一公式、作者原例核对、Java 隔离基线、离线 HTML 与本地引用检查、UTF-8/行尾检查）。不是 L3 应用集成或 L4 全工程；未运行历史 Lane、全工程构建/测试。

上游测试检查：hfmath 的 `tools/run_tests.js` 是枚举测试输入、写 SVG/PDF 调试图的脚本，没有断言型测试；Md2Handwriting 仓库没有专门的自动化测试套件，只有作者 sample.md 与 outputs 示例；Holograph 有 `tests/` 与 pytest 配置，但本轮未安装其 TeX/Python 依赖，未运行。因此本轮以 26 个作者样例（hfmath 可做 Git blob 字节比较）、作者 sample.md 页面、统一 9 式、Java 隔离调用和失败探针作为可复核测试证据，不把这些称为上游完整测试通过。

已证：hfmath 9/9 生成、仓库 HEAD 26/26 作者 Git blob 字节一致、npm 25/26；Md2 9/9 公式返回、作者 sample.md 页输出；Java 7/9；Bimo/PenGPT 共用中文输入生成并外部拼排；HTML 无远程嵌入、本地资产可达；资产哈希与 manifest 一致。

未证：OCR、DTW、风格识别、用户/教师问卷、真实作业或账号；负号/小数点/上下标语义的机器识别；GPU/VRAM/性能；其他 seed/温度、跨机器/跨 Python/Node 版本；作者 Md2 页 1.1–1.3 的输入绑定；Holograph 的实际效果；字体和权重的商用/再分发；任何正式应用集成。

已停止：本线当前无后台作业。结束时复核 `STATE=RUNNING`、`HEAD=BASE`、暂存为空；只写允许路径与忽略目录；其他线的已有改动未触碰。具体时间、命令、输出指纹、待验项和停写在 [agent-e REPORT](../agents/round13/agent-e/REPORT.md) 封版记录中。
