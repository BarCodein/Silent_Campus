# 第十六轮 D · PenGPT 按需字库、预热与真实变体

状态：**READY_API 已固定**（`2026-12-31 20:53:33` 北京时间）；预热门控、重开、改末词与同字两种真实变体均已实测。完整数据见[研究稿](../../../docs/research/pen-cache-r16.md)，最终交接见 [D 线 REPORT](../../../docs/agents/round16/agent-d/REPORT.md)。

## 范围

- 只处理本轮登记的合成稿与纯汉字；只读复用本机既有 PenGPT-Chinese 5.2M 权重、标准笔画、上游代码和只读 Python 环境。**不下载、不安装、不训练、不上传、不打包、不调用外部模型、不访问平台或私人资料、不改写旧环境。**
- `glyphs.py` 是 C 的固定入口，默认命令兼容 R15；新增 `--variants N` 与 `--prewarm`。`render_pages.py` 和 `render_pairs.py` 是 D 线内部证据辅助，不是 C 的必需接口，也不是 C 的含公式成品。
- 所有本轮 D 自测产物、缓存、日志和测试副本在 [`target-round16/D/run-001/`](../../../target-round16/D/run-001/)；仓库不跟踪这些本机资料。

## 文件

| 文件 | 用途 |
|---|---|
| `glyphs.py` | 固定版本 C 接口，`API_VERSION=round16-glyphs-v1`。 |
| `render_pages.py` | 只读布局输出，绘制 1536×2048 纯汉字证据页；不加载模型。 |
| `render_pairs.py` | 只读 `--variants 2` 布局输出，绘制同字 v0/v1 放大对照并记录点数/笔画/几何统计。 |
| `inputs/first-two.txt` | 前两行冒烟输入（13 字次、12 唯一字）。 |
| `inputs/sample-han.txt` | 从本轮 `sample.md` 提取的 10 行中文原稿（110 字次、79 唯一字）。 |
| `inputs/sample-han-changed.txt` | 原稿末行「最后」改「随后」；与上轮同稿改字相同。 |
| `inputs/sample-han-missing.txt` | 原稿第 2 行末尾附 `鼀`（U+9F00）的缺字测试输入。 |
| `inputs/variant-pair.txt` | `质点运动质点运动`（8 字次、4 唯一字），用于同字变体对照。 |
| `inputs/tiny-prewarm.txt` | `质质点`（3 字次、2 唯一字），预热/默认选项小测。 |

## 固定版本与环境

- `glyphs.py`：29,661 字节，SHA-256 `0355263EFAD2296FEF4A1BF2C2DF8ECF8EF376D4A3885BB85658F39FDAA0A597`，`API_VERSION=round16-glyphs-v1`。
- `render_pages.py`：11,670 字节，SHA-256 `FF408774FB2A46B5B912A2B1A8D03FFB2CE9F4FEA41F1A2D00208F3D5535B56B`。
- `render_pairs.py`：13,737 字节，SHA-256 `909C73E069B16FA4E02E37A7C48DF53A0FE6A7D464A9587023B02586604FE0BE`。
- 只读环境：Python 3.13.5、NumPy 2.5.5、torch 2.11.0+cpu、Pillow 13、psutil 7.2.2；命中路径只依赖标准库与 NumPy。资产：权重 SHA-256 `EC54AE49450AC64FDB26D6B39E26C7BF2D615B7D06113D7BBA86F9E3C23BEC80`，标准笔画 SHA-256 `9E5E131810DE9DCFE86A7C127BF3D031BDF0807C9C71DB93D7E694F3D30241A2`，上游提交 `3301a43bbdb733d6afcf4a3d29294de259289cb7`。
- 固定温度 `0.7`、基准风格、CPU、torch 4 线程、变体 v 的实际采样种子 `--seed + v`。缓存不使用系统时间作为种子，除 NPZ/PNG 容器时间戳外可由种子复现。

## 调用契约

```powershell
$py = (Resolve-Path 'target-round12/E/venv/Scripts/python.exe').Path
$env:PYTHONDONTWRITEBYTECODE = '1'
$env:PYTHONUTF8 = '1'
$env:PYTHONNOUSERSITE = '1'
$env:HF_HUB_OFFLINE = '1'
$env:TRANSFORMERS_OFFLINE = '1'
& $py tools/p0/pen-cache-r16/glyphs.py `
  --input 汉字.txt --cache 缓存目录 --out 全新目录 --seed 0
```

- `--input`：UTF-8、逐行纯汉字合成稿；`--cache`：调用方独占的缓存目录，只写该目录；`--out`：必须不存在。成功退出 0，失败非零；缺字只如实计数并退出 0。`glyphs.py` 不写 PNG。
- 默认 `--variants 1`，输出 `meta.json` 与 `trajectories.npz`；`items` 保留 `line`、`text`、`chars`、`skipped`、`placedArrays`，并新增与 `chars` 等长的 `variants`。NPZ 仍从 `L01_00_x`、`L01_00_y` 起，每对等长有限 `float32`，x 从左到右，y 保持模型原始方向（增大向下），每笔有显式重复末点作 pen-up。与 R15 默认布局的数组和页面一致。
- **`--variants N`（N≥1）：** 变体编号 0..N-1；实际采样种子为 `--seed + v`。某字第 0、1、2… 次出现依次选变体 `0,1,...`，循环 `mod N`；只按该字自己出现序号，稳定且与相邻字无关。只生成输入实际需要的前 `min(出现次数,N)` 个变体。顶层 `variant` 仍为兼容旧字段 0；实际选择看顶层 `variants`、`variantNumbersUsed` 和 `items[].variants`。
- **`--prewarm`：** 只取输入中出现至少两次的字，给每个字建立前 `min(出现次数,N)` 个变体；不排版、不写 `trajectories.npz`，只在新 `--out` 写 `meta.json` 指标。典型 `--prewarm` 默认 N=1；`--prewarm --variants 2` 为重复字补两种真实形状。`prewarmChars`、`prewarmUniqueChars`、`samplesRequested`、`samplesGenerated`、`samplesFromCache`、`samplesFailed`、`failedChars`、`variantNumbersUsed`、`samplesByVariant`、各阶段秒数与 `corruptSamples` 均在该清单内。
- **布局计数：** `samplesRequested` 为输入与 N 所需的不同 `(字,变体)` 数；`samplesGenerated`（`newlyGenerated`/`generatedGlyphs` 同值）为本次真实模型调用数；`samplesFromCache`（与 `cacheHitKeys` 同值）为启动时命中的不同样本数；`cacheMisses` 为未命中或损坏样本数；`samplesReused = renderedChars - (samplesFromCache+samplesGenerated)` 为每个样本首次使用后的额外出现次数；`samplesFailed` 为无标准笔画的失败样本数；`failedChars` 为未放置的汉字出现次数；`cacheHits` 为未导致本次新模型调用的已放置字次，包含启动命中与同次复用。N=1 时现有旧字段含义与 R15 一致。
- **缓存：** 沿用 `pencache-r14-v1`；键包含模型、上游提交、权重/标准笔画 SHA-256、风格、字、基础种子、变体、解采样参数。R15 的 variant 0 条目可直接命中。条目仍为 `points`、`offsets`、`meta`，`allow_pickle=False`；临时文件、`fsync`、原子替换。损坏条目按未命中处理，`corruptSamples` 列出字、变体与 keyHash；完整命中时不导入 torch。禁止改 D、R15 或其他线缓存。
- **旧输出差异：** R15 的旧 C 整行上下文轨迹不是 R16 默认逐字采样的逐值黄金；R16 只保证默认格式、R15 逐字缓存键和布局兼容。C 应使用收到的本轮输出。

## 实测摘要

十行原稿 110 字次、79 唯一字，其中 22 个重复字覆盖 53 次，57 个唯一字只出现一次。

| 场景 | 样本数（请求/生成/缓存命中） | 复用/缺字 | 轨迹进程 | 峰值 RSS | 说明 |
|---|---:|---:|---:|---:|---|
| R15 缓存副本十行默认 | 79 / 0 / 79 | 31 / 0 | 0.795 s | 36.29 MiB | 数组摘要和两页与 R15 相同 |
| D162 新缓存预热 | 22 / 22 / 0 | 不排版 | 36.858 s | 295.27 MiB | 仅 `meta.json`，22 条共 38,199 字节 |
| D162 补齐全稿 | 79 / 57 / 22 | 31 / 0 | 77.730 s | 295.59 MiB | 缓存 79 条 140,858 字节；出图进程 1.290 s |
| D162 新进程重开 | 79 / 0 / 79 | 31 / 0 | 0.546 s | 35.75 MiB | 未加载模型；出图进程 1.389 s |
| D162 末词改字 | 80 / 1 / 79 | 30 / 0 | 5.697 s | 295.16 MiB | 仅新增「随」，缓存 80 条 143,377 字节；第 1 页不变 |
| D163 短文 `--variants 2` | 8 / 8 / 0 | 0 / 0 | 15.214 s | 295.26 MiB | 4 字各两真实变体；独立同种子重采样数组/页面相同 |
| D163 整稿 `--variants 2` 补变体 1 | 101 / 22 / 79 | 9 / 0 | 29.617 s | 295.46 MiB | 缓存 101 条 180,033 字节；第 1 页为变体版 |
| D163 整稿变体重开 | 101 / 0 / 101 | 9 / 0 | 0.725 s | 35.94 MiB | 未加载模型；页面与变体冷结果相同 |
| D163 整稿变体改末词 | 101 / 1 / 100 | 9 / 0 | 5.772 s | 295.99 MiB | 仅补「随」v0；前 9 行数组与第 1 页不变 |

- **预热成本不可隐去：** 预热 36.858 s 加补齐 77.730 s，单次十行总计 **114.588 s、79 个样本**；不能仅引用 77.730 s。与上轮 108.579 s 冷运行（不同运行/周期）相比，本轮没有证据表明预热降低单稿首次总成本；它把 22 个重复字成本前置，便于独立后台预热、跨稿复用和阶段观测。
- **真实变体不是平移：** 短文四字 v0/v1 的笔画数分别为 质 8/5、点 9/6、运 5/3、动 1/5，点数也不同，平移归一后平均 Chamfer 距离 0.013889～0.022221；放大图见[同字对照](../../../target-round16/D/run-001/variants-short-2/pairs/pair-sheet.png)。
- **固定种子：** 短文冷缓存、重开、全新空缓存同种子重采样三组 `arraysSha256` 均为 `DDE5BB316F1B3752E82A761008EB99F105493584FFCFE6BE1F1ACC3C23FE5C11`，页面均为 `C3E19FAF65E0C86B687A183B66D687159D11C9B408D59867986A6CD1A427AFCE`。
- **坏缓存/缺字：** 副本截断「简」v0（1,648→64 字节）后只重生成 1 个样本，数组和目标页面恢复；`鼀` 输入为 111 请求/110 放置、`samplesFailed=1`、`failedChars=1`，未伪造。已存在输出目录退出 2 且旧 meta 未变。

完整表格、页面哈希、阶段时间和输入/文件摘要见[研究稿](../../../docs/research/pen-cache-r16.md)。

## 复现

以下命令只写 `target-round16/D/repro-001/` 新目录；C 使用时换成自己的运行目录和输入。用既有只读 `measure_run.py` 包裹单条命令可得到外部墙钟、峰值 RSS 与 CPU。

```powershell
$py = (Resolve-Path 'target-round12/E/venv/Scripts/python.exe').Path
$env:PYTHONDONTWRITEBYTECODE = '1'; $env:PYTHONUTF8 = '1'; $env:PYTHONNOUSERSITE = '1'
$env:HF_HUB_OFFLINE = '1'; $env:TRANSFORMERS_OFFLINE = '1'
$run = 'target-round16/D/repro-001'
$tool = 'tools/p0/pen-cache-r16'

# 默认 R15 兼容输出
& $py "$tool/glyphs.py" --input "$tool/inputs/sample-han.txt" --cache "$run/cache" --out "$run/default" --seed 0

# 新缓存预热（默认 N=1），再补齐
& $py "$tool/glyphs.py" --input "$tool/inputs/sample-han.txt" --cache "$run/prewarm-cache" --out "$run/prewarm" --seed 0 --prewarm
& $py "$tool/glyphs.py" --input "$tool/inputs/sample-han.txt" --cache "$run/prewarm-cache" --out "$run/filled" --seed 0

# 真变体：短文与整稿
& $py "$tool/glyphs.py" --input "$tool/inputs/variant-pair.txt" --cache "$run/variant-cache" --out "$run/variants-short" --seed 0 --variants 2
& $py "$tool/glyphs.py" --input "$tool/inputs/sample-han.txt" --cache "$run/full-variant-cache" --out "$run/variants-full" --seed 0 --variants 2

# 实际出图；--out 必须为新目录
& $py "$tool/render_pages.py" --meta "$run/filled/meta.json" --out "$run/filled-pages"
& $py "$tool/render_pairs.py" --meta "$run/variants-short/meta.json" --out "$run/pair-sheet" --chars 质点运动
```

外部测量示例：

```powershell
& $py tools/p0/pen-speed-r14/measure_run.py `
  --phase "$run/filled-phase.json" --metrics "$run/filled-metrics.json" `
  --stdout "$run/filled-stdout.log" --stderr "$run/filled-stderr.log" -- `
  $py "$tool/glyphs.py" --input "$tool/inputs/sample-han.txt" --cache "$run/prewarm-cache" --out "$run/filled" --seed 0
```

## 边界

- `render_pages.py`/`render_pairs.py` 只用于 D 纯汉字证据，不含公式、Markdown 或 PDF；C 的最终版式、公式与整页产物由 C 线和 A 验收，D 未声称完成联调。
- `render_pairs.py` 为并排观察对每个字做展示性平移，所有字共用同一 px/unit、不旋转、不做逐字尺度归一；源数组未改。变体差异的统计也在平移归一后进行，并以不同笔画数/点数及几何距离确认不是整字平移。
- 未做完整 6,864 字库、系统字体扫描、OCR/质量评分、跨机或独占 CPU 基准、全线程矩阵、正式手写引擎/POM 接入、真实作业或私人材料。
- `--prewarm` 只覆盖出现至少两次的字，不报告非目标唯一字的缺字；完整布局仍按调用输入报告缺字。缺失脚本输出时不得用旧结果冒充本次；预热输出没有轨迹，不能直接渲染。
