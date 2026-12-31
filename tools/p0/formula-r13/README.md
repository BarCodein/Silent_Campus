# 第十三轮 DPSK E · LaTeX 手写数学公式复现

本目录只放本线自有脚本、合成输入和说明。第三方源码、依赖、字体、模型、输出、日志、预览与 HTML 均在忽略目录 `target-round13/E/run-001/`。完整调研见 [docs/research/formula-r13.md](../../../docs/research/formula-r13.md)，离线视觉报告见 [report/index.html](../../../target-round13/E/run-001/report/index.html)，封版记录见 [agent-e REPORT](../../../docs/agents/round13/agent-e/REPORT.md)。

## 范围与结论

- 用户保留 Bimo 与 PenGPT-Chinese 汉字，Inkzi 淘汰。Bimo/PenGPT 只用于汉字混排对照，不作为公式生成器；沿用 R12 本机研究权重，未重新下载。
- 本轮实跑两条不同方案：**Md2Handwriting**（轻量 LaTeX 排版、handright 字形扰动、程序结构线）与 **hfmath 0.0.2**（LaTeX → Hershey 单线 SVG）。两条都不是神经手写模型。
- **Holograph 0.1.0** 是更接近真实手写轨迹的候选；本机缺 XeLaTeX/Pandoc，需要约 210 MB 预设数据、AGPL PyMuPDF 等依赖和用户集中确认，因此未运行。**InkWrite、Tex2Hand、math2image、RealInk、RightLoop、CmAsterr/md2handwriting** 等未跑原因见报告候选表。
- 统一 9 条公式、Java PaperFormula 基线、Bimo/PenGPT 两套汉字混排、作者原例、失败样本均已离线整理。**不要把这些结果当成正式渲染器接入建议**。
- 状态：**READY**（本轮独立调研/复现完成；Holograph 与字体许可为明确限制）。

## 固定版本、许可与字体

| 项目 | 本轮固定版本 | 代码/数据/字体许可 |
|---|---|---|
| [Md2Handwriting](https://github.com/PlyusWang/Md2Handwriting) | commit `d6a2260e494faa0d9f9d00eef690ac4268c7e5a0` | 代码 MIT；仓库 `LICENSE` 只直接覆盖代码。`to/香蕉闻雪灵感体.otf`（3,281,036 B，SHA-256 `631158842EC3821BD1141A25BA513CE5947B5765F92D56DC980D249A7058A8CC`）和 `to/out/PhotoHandMath.ttf`（15,696 B，SHA-256 `FF2BABB356D1AEBD3C5F72FAE6729B9E0F406450BAE64328C2CFE4A4ADEF3B8F`）没有独立字体许可文件；名称表有版权/字体名，未见许可条目。仅研究对照，不随包分发。 |
| [hfmath](https://github.com/LingDong-/hfmath) | 仓库 commit `7a34aa2c1bfe9bff8578f1ba5ef1162adf4a0d15`；npm `0.0.2` tarball | `package.json` 声明 ISC；发布包和仓库均没有独立 LICENSE 文件。仓库 HEAD `dist/hfmath.js` SHA-256 `6E6E59802BDE83AFFB4C5670F3FB41EFD9C0207384759CFDEB69E9111AD13563`；约 158 KB，运行时无依赖。 |
| [Bimo](https://github.com/barium3/Bimo) | 沿用 R12 的 `bimo 0.1.0`、HF revision `542d77e85394d3f308589e56c58b58c09b2003be` | 代码 MIT；权重受 CASIA 等上游数据条款约束；R13 未重新下载、未扩权。 |
| [PenGPT-Chinese](https://github.com/AllenReder/PenGPT-Chinese) | 沿用 R12 的官方 `v0.1` + `pengpt-zh.patch`、checkpoint | 代码 Apache-2.0；权重 research-only；R13 未重新下载、未扩权。checkpoint SHA-256 `EC54AE49450AC64FDB26D6B39E26C7BF2D615B7D06113D7BBA86F9E3C23BEC80`。 |

R12 研究环境的来源和完整许可说明见 [R12 研究稿](../../../docs/research/handwriting-r12.md)。Holograph 未下的引用信息仅见 [R13 研究稿](../../../docs/research/formula-r13.md)；未安装 TeX，未下载其数据。

## 已验证环境

Windows 11 x64，Intel Core Ultra 7 155H（16 核/22 线程），31.5 GB RAM，无 NVIDIA GPU；Python 3.13.5，Node v26.15.0，Java 25.0.1，Edge 159.0.4402.78。**XeLaTeX、Pandoc、ImageMagick、Poppler 缺失**。C 盘在完成后约 27.18 GB 可用。

本线重用 `target-round12/E/venv/` 里的 CPU Python 依赖（torch 2.11.0+cpu、numpy 2.5.5、matplotlib 3.11.2、fontTools 4.69.1 等），未修改该环境。R13 只在 `target-round13/E/run-001/pydeps/`（7.13 MiB）安装了 Md2Handwriting 需要的 `Pillow==10.4.0` 与 `handright==8.2.0`；`Render-Md2Handwriting.py` 先把 pydeps 放到 sys.path 前面，因此运行时使用 Pillow 10.4.0。未做系统级安装。

## 输入

- `inputs/unified-formulas.json`：9 条统一 LaTeX 公式，SHA-256 `3C35BB04B4E4A74760869F604DF0EECDA86A1B880205FB0F38EEC0DAA2DBA09C`。
- `inputs/unified-sheet.md`：从同一 JSON 生成的 Md2Handwriting 整页输入，SHA-256 `61ABCDFD063E3B44F867775A64A109BDF2D9300FEDA5CB9F25D4E4294CC0F44D`。
- `inputs/mixed-note.txt`：Bimo/PenGPT 共用的 5 行合成中文物理笔记，SHA-256 `78294F8F3B2A75E51F5E5C82B8A9016B02DF70D785E7FC45C61A20A63295EA43`。
- `inputs/hfmath-failure-probes.json`：`\\max`、`\\ge`、`\\bigl` 兼容性探针，SHA-256 `16A29A07DF6A3457B240B5BCAC059B03ED1BF010BDD1B238794998205CDA42D9`。
- 统一 LaTeX 原文：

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

主输入使用 `v_{\mathrm{max}}` 以便同尺寸比较；另用 `v_{\max}` 探测 hfmath 的未映射命令。所有输入均为本线合成，不含真实作业、题面、账号或个人笔迹。

## 复现命令

以下在仓库根 `D:/codes/SilentCampus`、PowerShell 中按本轮固定位置运行；先确认 `docs/agents/round13/README.md` 的 `STATE=RUNNING` 与 `BASE=HEAD=09a5c5c36ce5317851c08452d9aae33f73bfbe0b`。本轮 `target-round13/E/run-001/source/` 已有对应克隆；其他机器可按表中 commit 重新克隆。

### hfmath

```powershell
node tools/p0/formula-r13/Run-Hfmath.cjs
node tools/p0/formula-r13/Reproduce-Hfmath-Samples.cjs
node tools/p0/formula-r13/Reproduce-Hfmath-Samples.cjs `
  --package target-round13/E/run-001/source/hfmath-npm/package/dist/hfmath.js `
  --out target-round13/E/run-001/outputs/hfmath-author-repro-npm `
  --label "hfmath npm 0.0.2 tarball"
node tools/p0/formula-r13/Run-Hfmath.cjs `
  --input tools/p0/formula-r13/inputs/hfmath-failure-probes.json `
  --out target-round13/E/run-001/outputs/hfmath-failures
```

`Reproduce-Hfmath-Samples.cjs` 对 Git blob 比较，避免 Windows 检出把作者 SVG 转成 CRLF；仓库 HEAD 匹配 26/26，npm 0.0.2 匹配 25/26。`Run-Hfmath.cjs` 必须使用 `--package` 指向的发布包；默认使用仓库 HEAD。

### Md2Handwriting

```powershell
$py = "target-round12/E/venv/Scripts/python.exe"
$src = "target-round13/E/run-001/source/Md2Handwriting"
$run = "target-round13/E/run-001"
# 本线只在 target-round13/E 加小型依赖：
& $py -m pip install --no-cache-dir --target "$run/pydeps" "Pillow==10.4.0" "handright==8.2.0"
# 统一公式（默认作者字体；输出 9 个 PNG + meta.json）：
& $py tools/p0/formula-r13/Render-Md2Handwriting.py --base-size 96 --seed 0
# 许可回退探针（不加载随仓库字体；输出 *_system.png + meta_system.json）：
& $py tools/p0/formula-r13/Render-Md2Handwriting.py --base-size 96 --seed 0 `
  --font "C:\Windows\Fonts\segoepr.ttf" --no-math-font --tag=_system
# 作者 sample.md 的原生页（本机运行；不是 1.1–1.3 的同输入复现）：
$env:PYTHONPATH = (Resolve-Path "$run/pydeps").Path
& $py "$src/handwriting_app.py" --no-gui --md "$src/sample.md" --font "$src/to/香蕉闻雪灵感体.otf" `
  --mode print --formats PNG --export-scale 2 --export-dpi 300 --seed 20260519 `
  --output "$run/outputs/md2handwriting/cli-sample"
# 本线统一公式整页：
& $py "$src/handwriting_app.py" --no-gui --md "tools/p0/formula-r13/inputs/unified-sheet.md" `
  --font "$src/to/香蕉闻雪灵感体.otf" --mode print --formats PNG --export-scale 2 --export-dpi 300 --seed 20260519 `
  --output "$run/outputs/md2handwriting/cli-unified"
```

### Java PaperFormula 隔离基线

```powershell
target-round12/E/venv/Scripts/python.exe tools/p0/formula-r13/Run-Java-Baseline.py --size 96
```

它只从 `HEAD:desktop/src/main/java/org/quietcampus/desktop/PaperFormula.java` 取源码，复制到忽略目录并以 `javac` 编译；没有修改正式源码、POM 或公共接口。7/9 成功；matrix、piecewise 的 `\begin` 被原解析器拒绝。

### 保留汉字混排

```powershell
$py = "target-round12/E/venv/Scripts/python.exe"
$r12 = "target-round12/E/runs/run-001"
$run = "target-round13/E/run-001"
$env:PYTHONNOUSERSITE = "1"; $env:PYTHONUTF8 = "1"; $env:HF_HUB_OFFLINE = "1"; $env:BIMO_OFFLINE = "1"
$env:BIMO_HOME = (Get-ChildItem "$r12/weights/bimo-hf" -Recurse -Directory -Filter "542d77e85394d3f308589e56c58b58c09b2003be" | Select-Object -First 1).FullName
$note = Get-Content "tools/p0/formula-r13/inputs/mixed-note.txt" -Raw -Encoding UTF8
$note = $note.TrimEnd("`r", "`n")
& $py -m bimo --offline --assets $env:BIMO_HOME write $note --continuous --bounds 0 0 1400 1800 `
  --font-size 92 --padding 70 --direction horizontal --line-spacing 54 `
  --svg "$run/outputs/bimo/mixed-note.svg" --record "$run/outputs/bimo/mixed-note.json"
# PenGPT：官方补丁 + R12 checkpoint；单字提示、逐行绘制（约 65 s / 338 MiB）
& $py tools/p0/formula-r13/Render-PenGPT-Lines.py --seed 0 --temperature 0.7
```

Bimo SVG 需要经 Edge 无头模式以一个 2800 px 宽的 SVG→HTML 包装页光栅化，得到 `outputs/bimo/mixed-note-2x.png`；其 5 行墨迹坐标已记录在 `outputs/mixed/meta.json`。本次运行的包装页和命令日志在 `target-round13/E/run-001/tmp/` 与 `logs/`。混排页的最终外部排版由：

```powershell
target-round12/E/venv/Scripts/python.exe tools/p0/formula-r13/Compose-Mixed-Page.py
```

完成。它把 Bimo 的 5 行或 PenGPT 的 5 行与同一组 Md2Handwriting 公式 PNG 放进 1500×1714 白底页；**不是模型原生整页**。

### 报告与验证

```powershell
& $py tools/p0/formula-r13/Prepare-Report-Assets.py
& $py tools/p0/formula-r13/Build-Report.py
```

`Prepare-Report-Assets.py` 从原始输出来源复制/裁切 57 个本地资产并写 `report/assets-manifest.json`；`Build-Report.py` 生成离线 `report/index.html`（内联 CSS/JS，无外部脚本/字体/图片）。资源计时使用 R12 已交付的 `tools/p0/handwriting-r12/Measure-Process.py`；结果均在 `target-round13/E/run-001/logs/`。

## 本轮实测（单次，非基准）

| 运行 | 墙钟 | 峰值 RSS | 结果 |
|---|---:|---:|---|
| hfmath 9 条统一公式 | 0.250 s | 65.0 MiB | 9/9 SVG；piecewise 的 `\ge` 字面 |
| hfmath 作者样例 26 个（仓库 HEAD） | 2.005 s | 87.0 MiB | 26/26 Git blob 一致 |
| hfmath 作者样例（npm 0.0.2） | 1.965 s | 86.9 MiB | 25/26；025.svg 不同 |
| Md2 9 条统一公式（默认字体） | 2.814 s | 107.4 MiB | 9/9 返回；matrix 丢括号 |
| Md2 9 条统一公式（系统字体回退） | 3.419 s | 86.8 MiB | 9/9 返回；matrix 仍丢括号 |
| Md2 作者 sample.md 整页 | 4.429 s | 315.5 MiB | 1 页 2480×3508 |
| Md2 统一公式整页 | 2.189 s | 206.1 MiB | 1 页 |
| Java PaperFormula 隔离 | 6.562 s | 193.7 MiB | 7/9；matrix/piecewise 拒绝 |
| Bimo 中文笔记 CLI | 26.013 s | 314.8 MiB | 1400×1800 SVG |
| PenGPT 中文 5 行 | 65.608 s | 338.1 MiB | 5 个单行 PNG；逐字生成 |

## 已知失败与不要外推的事项

- Md2Handwriting 的 `pmatrix` 不生成括号，只返回两行字符；作者自己的 `outputs/1.2_print_001.png` 中 `\Longrightarrow` 被写成字母。其 `render_formula_image()` 成功返回不代表语义正确。字体许可未明确，不能直接分发其字体或把默认输出当成合规素材。
- hfmath 未映射 `\ge`、`\max`、`\bigl` 等命令时会静默画成字面文本；`\left...\right`、矩阵、分段等可以正常，但 npm 0.0.2 对某些紧凑写法与仓库 HEAD 有差异。Hershey 单线不是手写模型；没有笔压、粗细或真实笔迹变化。仓库没有独立 LICENSE 文件。
- Java PaperFormula 是现有有界子集；矩阵/分段环境拒绝是原设计。保持正式源码不动，任何接入都需另行设计，不可把本实验的隔离输出当成产品实现。
- Bimo 输出第 4 行带一处额外红色笔迹；PenGPT 的汉字更草写。混排页为外部合成；没有做 OCR、DTW、风格分类或用户目检问卷。
- Holograph 未跑；其约 210 MB 数据、XeLaTeX/Pandoc 以及数据许可与 AGPL 依赖需用户集中确认后再做。未下载其数据或权重，不对其效果下结论。
- 未做 GPU/CUDA 性能、跨机器复现、商用许可审查或正式集成；未改正式渲染器/POM/公共接口，未训练、未上传、未付费、未系统安装、未访问真实作业/账号/聊天/个人笔迹。

## 本目录文件

- 输入：`inputs/unified-formulas.json`、`inputs/unified-sheet.md`、`inputs/mixed-note.txt`、`inputs/hfmath-failure-probes.json`。
- 生成/测量：`Run-Hfmath.cjs`、`Reproduce-Hfmath-Samples.cjs`、`Render-Md2Handwriting.py`、`Render-PenGPT-Lines.py`、`Run-Java-Baseline.py`、`Compose-Mixed-Page.py`、`Prepare-Report-Assets.py`、`Build-Report.py`。
- 隔离 Java harness：`java/org/quietcampus/desktop/FormulaBaseline.java`。
