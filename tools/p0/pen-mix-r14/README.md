# 第十四轮 C · PenGPT 汉字 × Md2Handwriting 公式协调样张

本目录是第十四轮 C 线的可复现脚本、合成输入和说明。固定使用同一组 PenGPT 汉字轨迹与同一组 Md2Handwriting 公式输入，生成原样与两档协调样张；产物只写 `target-round14/C/` 的忽略目录。完整记录见 [研究记录](../../../docs/research/pen-mix-r14.md)，最终报告见 [agent-c REPORT](../../../docs/agents/round14/agent-c/REPORT.md)，交互预览见 [preview/index.html](../../../target-round14/C/run-001/preview/index.html)。

## 固定输入

- `inputs/mixed-note.txt`：第十四轮共同五行合成物理笔记，保留原句、顺序与重复字；SHA-256 `BF7E0E41017B078DBFBD2F7EE23D684B523A534C79CD375EA36F79C09DA2E27A`。48 字次、40 个唯一汉字。
- `inputs/unified-formulas.json`：统一九式的本线副本，与前一轮共同输入逐字节相同，SHA-256 `3C35BB04B4E4A74760869F604DF0EECDA86A1B880205FB0F38EEC0DAA2DBA09C`。主样只用 `x-of-t`、`v-max`、`amplitude`、`acceleration`、`period`；其余四式仅做压力对照。
- 固定素材：PenGPT-Chinese 5.2M 研究权重（checkpoint SHA-256 `EC54AE49450AC64FDB26D6B39E26C7BF2D615B7D06113D7BBA86F9E3C23BEC80`）、Md2Handwriting 提交 `d6a2260e494faa0d9f9d00eef690ac4268c7e5a0` 及其既有字体（`香蕉闻雪灵感体.otf` `631158842EC3821BD1141A25BA513CE5947B5765F92D56DC980D249A7058A8CC`、`PhotoHandMath.ttf` `FF2BABB356D1AEBD3C5F72FAE6729B9E0F406450BAE64328C2CFE4A4ADEF3B8F`）。仅本机研究使用，未打包、未安装、未下载、未修改字体或权重；Md2Handwriting 代码 MIT，随仓库字体无独立字体许可文件，不能由此推断再分发权。

## 样张方案

画布统一 `1500×1714`、背景 `#faf9f3`；十行顺序为中文 1、2、3 → `x-of-t`、`v-max`、`amplitude`、`acceleration` → 中文 4 → `period` → 中文 5；固定行高 142、间隙 16（行距 158）。

| 方案 | 汉字轨迹 / 线宽 / 缩放 | 公式 RenderSettings（scale / stroke / math bold / opacity） | 统一墨色 | 公式左缩进 / 垂直偏移 |
|---|---|---|---|---:|
| 原样 | 原始行图 / 1.60 / 0.85 | 1.0 / 1.0 / 1.0 / 100 | 原样：汉字 `#000000`、公式 `#12100E` | 220 / 0 |
| 协调甲·蓝黑轻公式 | 原始行图 / 1.60 / 0.83（仅缩放着色） | 0.86 / 0.6 / 0.0 / 100 | `#26394A` | 246 / −3px |
| 协调乙·暖黑重汉字 | 同一轨迹重绘 / 2.40 / 0.88 | 0.95 / 1.0 / 0.9 / 100 | `#1B1A18` | 205 / +2px |

汉字与公式的中心都先落在行框中线，再施加公式垂直偏移（负值向上、正值向下）；所有偏移与放置坐标记录在 `run-001/params.json`、`metrics.json` 中。三页均为**外部拼排**：PenGPT 生成逐字轨迹，Md2Handwriting 生成独立公式 PNG，再由本线排版器放置；不是任一模型的原生混排页面。协调甲/乙的公式仍由 Md2Handwriting 自己的 `render_formula_image` 生成（只改 RenderSettings）；汉字复用了同一批轨迹，没有重新采样模型或更换底稿。

## 脚本与运行

在仓库根执行；使用已有 R12 CPU venv 与 R13 的 handright 依赖缓存，不改旧环境、不联网。脚本默认目标为本次 `target-round14/C/run-001`；重跑前请把 `--out`/脚本内 `RUN` 指向新的运行号，避免覆盖本次证据。

```powershell
$py = "target-round12/E/venv/Scripts/python.exe"
$env:PYTHONNOUSERSITE = "1"; $env:PYTHONUTF8 = "1"; $env:PYTHONDONTWRITEBYTECODE = "1"
$run = "target-round14/C/run-001"

# 1. 生成固定五行轨迹与原始行图（一次冷启动，约 63 s）
& $py tools/p0/pen-mix-r14/Render-PenGPT-Trajectories.py --out "$run/pengpt"

# 2. 从同一轨迹档案重绘用于协调的线宽（不加载模型）
& $py tools/p0/pen-mix-r14/Render-PenGPT-Styles.py --pengpt-dir "$run/pengpt" --linewidths 1.60,1.80,2.00,2.20,2.40

# 3. Md2Handwriting：原样、协调甲、协调乙（各一次新进程）
& $py tools/p0/pen-mix-r14/Render-Md2Handwriting.py --out "$run/formulas/original" --label original
& $py tools/p0/pen-mix-r14/Render-Md2Handwriting.py --out "$run/formulas/coordA" --label coordA-light-blue --formula-scale 0.86 --formula-stroke-width 0.6 --math-symbol-bold-strength 0.0
& $py tools/p0/pen-mix-r14/Render-Md2Handwriting.py --out "$run/formulas/coordB" --label coordB-warm-heavy --formula-scale 0.95 --formula-stroke-width 1.0 --math-symbol-bold-strength 0.9

# 4. 同画布拼排、裁切、量测、盲选页与离线校验
& $py tools/p0/pen-mix-r14/Compose-PenMix.py
& $py tools/p0/pen-mix-r14/Build-Preview.py
& $py tools/p0/pen-mix-r14/Verify-PenMix.py
```

`Render-PenGPT-Trajectories.py` 保存 `trajectories.npz`（96 个轨迹数组）和原始行图；`Render-PenGPT-Styles.py` 只读取该档案绘图，不重新抽样模型。`Render-Md2Handwriting.py` 只在脚本内导入旧的 Md2Handwriting 代码和 `target-round13/E/run-001/pydeps`（Pillow 10.4.0、handright 8.2.0），没有安装或写入旧环境。所有最终 PNG、JSON、日志和 `preview/` 均在忽略的 `run-001` 中。

## 产物索引（均相对 `target-round14/C/run-001/`）

- `preview/index.html`：离线盲选、揭晓映射、参数表、指标表、整页与 1×/2× 细节、压力对照；`preview/blind-key.json` 与 `preview/build-meta.json`。
- `pages/{original,coordA,coordB}.png`：三张完整样张（1500×1714）；`pages/details/*-detail1-{1x,2x}.png` 与 `*-detail2-{1x,2x}.png`：共用裁切框；`pages/stress-*.png`：剩余四式压力图。
- `params.json`、`metrics.json`：输入、画布、方案参数、逐项放置坐标、笔宽/高度/基线代理与采样说明。
- `pengpt/`：原始五行 PNG、`trajectories.npz`、样式线宽图、`meta.json`；`formulas/{original,coordA,coordB}/`：各九式 PNG 与 `meta.json`；`logs/`：运行/测量/校验日志。
- `target-round14/C/run-002/`：本次另起的复现核对与峰值内存运行；PenGPT 轨迹/行图与三档公式 PNG 均与 run-001 逐字节一致。

## 实测与边界

- 最终页中位笔宽（汉字 / 主样公式）：原样 `4.00 / 6.00 px`，协调甲 `4.00 / 4.00 px`，协调乙 `6.00 / 6.00 px`（详细均值、p90、逐行高度与偏移见 `metrics.json`）。
- 复现：run-002 的 PenGPT 5 张行图、轨迹档案与 27 张公式 PNG 与 run-001 完全一致；PenGPT 峰值 RSS `335.6 MiB`（墙钟 76.982s，另一次为 63.307s）；三档公式峰值 `105.3–107.6 MiB`。脚本/测量/校验命令行日志见 `logs/measure-*.json` 与 `logs/verify.json`。
- `Verify-PenMix.py` 通过 193 项检查、42 个本地预览引用；预览 HTML 无外链、无远程资源。
- 未做 OCR、DTW、自动评分、用户问卷、真实作业或正式渲染器接入；矩阵缺外围括号、负号贴等号等 Md2Handwriting 既有行为保留在压力样本中，未手工描改。审美结论由用户盲选决定。
