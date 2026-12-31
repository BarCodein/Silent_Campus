# 第十六轮 D · PenGPT 预热门控、重开与同字两种真实变体

## 1. 结论摘要

D 线在 `2026-12-31 20:53:33` 北京时间发布固定 `READY_API`：`glyphs.py` 版本 `round16-glyphs-v1`，默认命令向后兼容 R15 的 `meta.json`、`trajectories.npz`、逐行数组与坐标方向；新增可选 `--variants N` 和 `--prewarm`。用 R15 的 80 条缓存副本跑共同十行，110/110 字放置、0 新生成、未加载模型，数组摘要 `CE4A2427…6898` 和两页哈希都与 R15 相同。

本轮十行原稿仍为 **110 汉字次、79 唯一字**，其中 **22 个重复字覆盖 53 次**，57 个唯一字只出现一次。新缓存先预热重复字 22 个真实样本，补齐余下 57 个唯一字后得到 79 条缓存、110/110 放置；之后新进程重开 0 生成、未加载模型；只把末行「最后」改「随后」只补「随」1 个样本、109 字次命中，缓存 79→80 条，前 9 行与首节第 1 页不变。**预热阶段 36.858 秒必须计入：预热带补齐合计 114.588 秒、79 个样本；只报补齐 77.730 秒会隐去前置成本。** 本轮没有证据表明预热降低单稿首次总成本；它把 22 个重复字成本前置，便于跨稿复用及阶段观测。

真实变体方面：「质点运动质点运动」以 `--seed 0 --variants 2` 生成 8 个 `(字,变体)` 样本，按每个字自己的出现序号稳定选 `[0,0,0,0,1,1,1,1]`；四字的两种形状在笔画数、点数、宽高和归一几何上均不同。全新空缓存同种子重采样与冷运行、重开三组的数组摘要和页面都完全一致。整稿变体版从 79 条 v0 缓存只补 22 个 v1，之后重开 0 生成；改末词只补 1 个 v0，前 9 行数组与首节页不变。坏缓存副本只重生成受影响样本，缺字 `鼀` 如实报告，未伪造、未替代。

## 2. 输入、资产与环境

输入由本轮 [`sample.md`](../../docs/agents/round16/sample.md) 直接提取：只保留 10 行中文并去掉标题前缀与空白，结果与上轮共同五行稿一致。D 不解析公式、Markdown 或 PDF。

| 输入 | 字节 | SHA-256（大写） | 用途/统计 |
|---|---:|---|---|
| [`sample-han.txt`](../../tools/p0/pen-cache-r16/inputs/sample-han.txt) | 340 | `4515F707D35CFD056DF3F39F9D2B4F99E851809569A799DBEE6EDCC1F45E035C` | 十行原稿 110 字次/79 唯一字 |
| [`sample-han-changed.txt`](../../tools/p0/pen-cache-r16/inputs/sample-han-changed.txt) | 340 | `AB3F20A3F5AE42B4599467E253EF93A9CEECE1D5DE150A5FE34E07A10D6BAC72` | 末行「最后」→「随后」，唯一字 80 |
| [`variant-pair.txt`](../../tools/p0/pen-cache-r16/inputs/variant-pair.txt) | 25 | `F95AAAA3FB55F78A8B353C3AFDA77EE0ECB480F80E38FCAB502EE6905BA81C23` | `质点运动质点运动`：8 字次/4 唯一字 |
| [`sample-han-missing.txt`](../../tools/p0/pen-cache-r16/inputs/sample-han-missing.txt) | 343 | `6D458AB12996D7DB7496DAC2D3B9C6B355FB4C1F86619D50D48DECA121ADDF9E` | 第二条末尾附 `鼀`，111 请求字次 |
| [`first-two.txt`](../../tools/p0/pen-cache-r16/inputs/first-two.txt) | 41 | `1DB99B0DD7F24130B87E12C7D64C6F048D03308ABF2A8D7B512B9D8705D8E53D` | 前两行 13 字次/12 唯一字 |
| [`tiny-prewarm.txt`](../../tools/p0/pen-cache-r16/inputs/tiny-prewarm.txt) | 10 | `F3B5B1C1B551540993D4446E697E94841C955815D2499DE49B54314CFF437E84` | `质质点` 选项冒烟 |

十行依次为 4、9、11、12、12、5、14、16、12、15 个汉字次。22 个重复字为 `简动质点平位时速最度方向与移量数检化分变的对`，出现 53 次；其余 57 个唯一字出现一次。改字只新增「随」，保留「后」；原稿的「最」仍在第 3 行，所以改稿中唯一字从 79 变为 80 而字次仍 110。

环境与资产同上轮登记且未改：Python 3.13.5、NumPy 2.5.5、torch 2.11.0+cpu、Pillow 13、psutil 7.2.2；权重 SHA-256 `EC54AE49450AC64FDB26D6B39E26C7BF2D615B7D06113D7BBA86F9E3C23BEC80`，标准笔画 SHA-256 `9E5E131810DE9DCFE86A7C127BF3D031BDF0807C9C71DB93D7E694F3D30241A2`，上游提交 `3301a43bbdb733d6afcf4a3d29294de259289cb7`。只读复用，不下载、安装、训练、上传、打包或访问平台/私人资料。

## 3. 接口与实现

### 3.1 固定入口与兼容

```powershell
$py = (Resolve-Path 'target-round12/E/venv/Scripts/python.exe').Path
& $py tools/p0/pen-cache-r16/glyphs.py --input 汉字.txt --cache 缓存目录 --out 全新目录 --seed 0
```

`glyphs.py` 29,661 字节，SHA-256 `0355263EFAD2296FEF4A1BF2C2DF8ECF8EF376D4A3885BB85658F39FDAA0A597`，`API_VERSION=round16-glyphs-v1`。默认 `variants=1`：缓存键、逐字生成逻辑、布局和旧字段语义与 R15 一致；`items` 增加平行的 `variants` 数组，顶层增加样本级指标，旧读取器可忽略新增字段。NPZ 仍为 `Lxx_yy_x/y` 等长、有限 `float32`，每笔末尾重复最后点作 pen-up，x 从左到右、y 在屏幕向下。输出 `meta.json`、`trajectories.npz`（布局）或仅 `meta.json`（预热）。输出目录必须不存在；失败非零并清理新建输出；缺字如实计数并成功。

本轮 R15 缓存副本实测确认兼容，而不是只看代码：复制 R15 的 80 条缓存到 `target-round16/D/run-001/backcompat/cache` 后运行默认十行，`samplesRequested=79`、`samplesGenerated=0`、`samplesFromCache=79`、`modelLoaded=false`、`arraysSha256=CE4A2427B24393EE3ECB059304920BA72494BF8F631712F9E8D45F8D4CD76898`，两页哈希与 R15 完全一致。默认「质质点」又从空缓存真实生成 2 个样本并成功实际出图，未访问网络或旧环境写入。

### 3.2 真实变体

`--variants N` 为正整数（本轮用 2）；变体 v 的实际采样种子是 `seed + v`。缓存键记录基础种子和变体号，故 `(seed=0,variant=0)` 与旧 R15 键相同，`(0,1)` 是独立真实采样；不是从同一轨迹平移。

布局中每个字独立统计自己的出现序号，选 `variant = zero_based_occurrence_index % N`。第 1 次出现用 v0，第 2 次用 v1，第 3 次用 v0，以此类推；其他字、行、公式不参与。这个规则不随机、不随相邻字改变。`items[].variants` 与 `chars` 等长，给出每个放置数组实际变体；`variantNumbersUsed`、`samplesByVariant` 汇总使用和生成。只请求输入实际需要的前 `min(出现次数,N)` 个变体，不浪费采样。

独立采样身份由 `(字,变体,有效种子)` 决定；`seed=0,variants=2` 的 v0/v1 分别对应有效种子 0/1。所有缓存和输出保存该基础种子、变体和采样参数；相同根输入和种子在空缓存或旧缓存上产生同一数组。

### 3.3 预热

`--prewarm` 只统计输入中出现至少两次的汉字，按字建立前 `min(出现次数,N)` 个变体；不写 `trajectories.npz`、不排版，只新建 `--out` 并写 `meta.json`。`meta.json` 含 `mode=prewarm`、`prewarmChars`、`prewarmUniqueChars`、`inputHanChars`、`inputUniqueChars`、`samplesRequested`、`samplesGenerated`、`samplesFromCache`、`samplesFailed`、`samplesReused=0`、`failedChars`、`variantNumbers`、`variantNumbersUsed`、`samplesByVariant`、`generationSeconds`、`modelLoadSeconds`、`cacheLookupSeconds`、`totalWallSeconds`、`corruptCacheEntries`、`corruptSamples`、`missingShapeChars`。`failedChars` 只在预热门控范围内计无标准笔画的重复字出现次数。

预热只填缓存、不是本次布局，C 若把它与后续布局混算，必须同时报告预热墙钟与样本数；仅展示后续快照会隐藏成本。本轮十行预热带默认 N=1 的 22 个样本、补齐 57 个样本，合计正好 79 个唯一字样本，和未预热冷生成被请求的样本集合相同；区别在时序和可跨进程/跨稿复用。

### 3.4 计数口径

- `samplesRequested`：输入与 N 所需的不同 `(字,变体)` 样本数（不含未使用的更高变体）。
- `samplesGenerated` / `newlyGenerated` / `generatedGlyphs`：本次真实模型采样调用数。
- `samplesFromCache` / `cacheHitKeys`：启动时已存在的请求样本数。
- `cacheMisses`：启动时未命中或损坏的请求样本数。
- `samplesReused = renderedChars - (samplesFromCache + samplesGenerated)`：每个可用样本首次使用之后，额外放置的字次；只计布局。
- `cacheHits`：未导致本次新模型调用的所有已放置字次，包含启动缓存命中和同次生成后的复用；N=1 时与 R15 相同。
- `samplesFailed`：因缺标准笔画而无法产生的样本数；`failedChars`：未放置的输入汉字出现次数；`missingShapeChars` 列字。
- `variants`：请求的变体张数；`variantNumbers`/`variantNumbersUsed` 为涉及/实际出现的变体号；`samplesByVariant` 给出每号 requested/generated/fromCache/failed 数。
- `generationSeconds` 只含真实采样；`cacheLookupSeconds`、`modelLoadSeconds`、`layoutSeconds`、`trajectoryWriteSeconds` 分离；完整成本看外部进程 `elapsedSeconds`。

### 3.5 D 证据辅助

- `render_pages.py`（11,670 字节，SHA-256 `FF408774FB2A46B5B912A2B1A8D03FFB2CE9F4FEA41F1A2D00208F3D5535B56B`）：只读布局 meta/NPZ，不导入 torch；固定 1536×2048、五行为一页、360 px/模型单位、4 px 墨线、2× 超采样、Lanczos；按相邻重复点切分笔段，不连笔间空隙；页面按原始 y 向下。D 页面纯汉字，不是 C 成品。
- `render_pairs.py`（13,737 字节，SHA-256 `909C73E069B16FA4E02E37A7C48DF53A0FE6A7D464A9587023B02586604FE0BE`）：读取布局输出，取每个选中字的 v0/v1，以大尺度并排显示。所有字用同一 px/unit、无旋转、无逐字尺度归一；为并排显示只按该字自己的 min-x/min-y 平移，源数组不变。记录笔画数、点数、宽高与平移归一后的对称最近点距离（meanChamfer、maxNearest），用于说明不是整字平移；这是几何检查，不是 OCR 或质量评分。

## 4. D162 预热、补齐、重开与改末词

单变体流程使用同一个 `target-round16/D/run-001/d162/cache`，新空缓存起步；先预热，再补齐，再以新进程重开，最后只改末词。预热与布局为独立子进程，墙钟/峰值由外部 `measure_run.py` 测得。

| 步骤 | 请求样本 | 真实生成 | 启动缓存命中 | 缺字 | 生成秒 | 轨迹进程秒 | 峰值 RSS | 缓存条数/字节 | 出图进程秒 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 新缓存预热（重复字 22 个） | 22 | 22 | 0 | 0 | 33.5162 | 36.858 | 295.27 MiB | 22 / 38,199 | — |
| 补齐十行全稿 | 79 | 57 | 22 | 0 | 74.1573 | 77.730 | 295.59 MiB | 79 / 140,858 | 1.290 |
| 新进程重开（不加预热） | 79 | 0 | 79 | 0 | 0 | 0.546 | 35.75 MiB | 79 / 140,858 | 1.389 |
| 末词改「随」后 | 80 | 1 | 79 | 0 | 2.1897 | 5.697 | 295.16 MiB | 80 / 143,377 | 1.474 |

- **预热命中/补齐：** 补齐请求 79 个样本，启动直接命中 22 个预热样本，仍真实生成 57 个只出现一次的字；`cacheHits=53`（22 个重复字共出现 53 次），`samplesReused=31`，`failedChars=0`。缓存达到 79 条、140,858 字节。输出 `arraysSha256=CE4A2427…6898`，两页 PNG 与 R15 冷页相同：第 1 页 `062DA665…AD76C`，第 2 页 `6A79C0BB…B3485`。
- **重开：** 同一缓存、全新输出、新进程：79 个样本全从缓存，生成 0，`modelLoaded=false`，`cacheHits=110`，数组摘要与页面哈希不变；轨迹进程 0.546 秒、峰值 35.75 MiB，出图 1.389 秒。
- **改末词：** 同缓存只换输入为「随后」：请求 80 个唯一字，79 个样本命中、只真实生成「随」1 个（2.1897 秒），`cacheHits=109`、`samplesReused=30`、`failedChars=0`；输出摘要 `5F60181D…AAE3`，第 1 页保持 `062DA665…AD76C`，第 2 页变为 `7C9272B7…86A93D`。缓存新增 1 条、共 80 条/143,377 字节。前 9 行所有数组键逐值不变，末行因首字换形及宽度变化重新 x 平移。
- **隐藏成本校正：** `36.858 + 77.730 = 114.588 秒`；真实采样总数 `22 + 57 = 79`，没有比单独冷生成少调用模型。若只报补齐 77.730 秒，会把 36.858 秒预热隐藏掉。上轮 R15 十行冷运行 108.579 秒是上一轮、不同运行批次的记录，只能作参照；本轮没有受控证明预热降低单稿首次总成本。它的可验证价值是把重复字成本前置、在多个进程/稿件间复用，并让按需补齐的模型调用从 79 降至 57。

## 5. D163 同字两种真实变体

### 5.1 短文与固定种子复现

输入 `质点运动质点运动` 8 字次、4 唯一字；`--seed 0 --variants 2` 下每字第 1 次取 v0、第 2 次取 v1。缓存独立于 D162。冷产生 8 个 `(字,变体)` 样本（v0 4 + v1 4），无复用、无缺字。

| 运行 | 请求样本 | 真实生成 | 缓存命中样本 | 轨迹进程秒 | 峰值 RSS | 数组摘要 | 页面 SHA-256 |
|---|---:|---:|---:|---:|---:|---|---|
| 短文冷运行 | 8 | 8 | 0 | 15.214 | 295.26 MiB | `DDE5BB31…FE5C11` | `C3E19FAF…AFCE` |
| 同缓存新进程重开 | 8 | 0 | 8 | 0.465 | 35.45 MiB | 同上 | 同上 |
| 全新空缓存、同种子独立重采样 | 8 | 8 | 0 | 13.118 | 294.75 MiB | 同上 | 同上 |

- 生成阶段分别 11.5109 / 9.632 秒；相同种子在完全不同缓存上重采样仍得到完全相同的 8 对数组和页面，说明采样与选择可复现。重开不加载模型，说明缓存命中本身不重新采样。
- `items[0].variants = [0,0,0,0,1,1,1,1]`，`variantNumbersUsed=[0,1]`；`samplesByVariant` 为每号 requested=4、generated=4、fromCache=0（冷），重开均 fromCache=4。
- 出图进程分别 0.727 / 0.757 / 0.713 秒，峰值 119.46 / 116.04 / 114.44 MiB；固定 1536×2048。

四字的真实差异（只读源数组，先切 pen-up 笔段，再按各字自己的 min-x/min-y 平移；未旋转、未缩放归一）：

| 字 | 笔画 v0/v1 | 点数 v0/v1 | 宽×高 v0 | 宽×高 v1 | 平移归一 meanChamfer | maxNearest |
|---|---:|---:|---|---|---:|---:|
| 质 | 8 / 5 | 132 / 121 | 0.1875×0.225 | 0.1125×0.185 | 0.015447 | 0.090450 |
| 点 | 9 / 6 | 68 / 83 | 0.1575×0.1875 | 0.185893×0.2325 | 0.022221 | 0.056505 |
| 运 | 5 / 3 | 105 / 95 | 0.2075×0.187482 | 0.255×0.134994 | 0.021828 | 0.076531 |
| 动 | 1 / 5 | 115 / 113 | 0.143152×0.165 | 0.171357×0.2325 | 0.013889 | 0.069005 |

笔画数和点数都不同，已排除“只是整字平移”；进一步平移归一后的最近点平均距离仍为正，说明轮廓本身不同。它们是真实采样差异，不评估美观或可读性。

![同字变体放大对照](../../target-round16/D/run-001/variants-short-2/pairs/pair-sheet.png)

图中 `c1..c4` 依次为 `质、点、运、动`；左列 v0、右列 v1。全部同尺度，未对单字缩放；`pairs-meta.json` 保存同表与展示说明。普通纯汉字页见[短文页](../../target-round16/D/run-001/variants-short-2/out/pages/page-01.png)：v0/v1 混排在两段同一句中，方向正立、无裁切、无跨笔连线。

### 5.2 整稿两种变体、后文编辑与首段稳定

将 D162 补齐后的 79 条 v0 缓存只读复制到 `d163-full/cache`；先跑原稿 `--variants 2`：79 个 v0 直接命中，22 个重复字各补 v1 一个真实样本。再用同一缓存重开，最后只把末行末词改为「随后」。

| 运行（十行，N=2） | 请求/生成/缓存样本 | 复用/缺字 | 生成秒 | 轨迹进程秒 | 峰值 RSS | 缓存条数/字节 | 出图进程秒 |
|---|---:|---:|---:|---:|---:|---:|---:|
| 补整稿 v1 | 101 / 22 / 79 | 9 / 0 | 25.6058 | 29.617 | 295.46 MiB | 101 / 180,033 | 1.277 |
| 新进程重开 | 101 / 0 / 101 | 9 / 0 | 0 | 0.725 | 35.94 MiB | 101 / 180,033 | 1.329 |
| 末词改字 | 101 / 1 / 100 | 9 / 0 | 2.3249 | 5.772 | 295.99 MiB | 102 / 182,552 | 1.269 |

- 变体冷结果：`cacheHits=88`、`samplesReused=9`、`samplesFailed=0`、`modelLoaded=true`；输出摘要 `DE0B4CE2…9CFE9`。实际放置使用 v0 86 字次、v1 24 字次；v1 只给有第 2 次以上出现的 22 个字。缓存到达 101 条/180,033 字节。
- 重开：0 生成、未加载模型、`cacheHits=110`、`samplesReused=9`，数组摘要与两页哈希均同变体冷结果（`C9525E24…AE815` / `2F400827…99EFC`）。
- 改末词：只补「随」v0 一个真实样本（2.3249 秒），`samplesFromCache=100`、`cacheHits=109`、`samplesReused=9`，摘要 `216F118B…C024F6`，缓存 102 条/182,552 字节。第 1 页保持 `C9525E24…AE815`，第 2 页变为 `6135D6C5…5E6`。
- 逐键对照：前 9 行的 8+18+22+24+24+10+28+32+24 = 190 个数组全部逐值一致；仅第 10 行 30 个键中首字及后续 x 平移改变，y 中除换字行首的字形外不变。后文编辑没有改动首节数组或首节页。
- 变体页方向与 pen-up 由 D 的 `render_pages.py` 实际绘制并目检；它仍是纯汉字证据页，不含公式，不是 C 最终成品。

## 6. 兼容、损坏与缺字

### 6.1 R15 缓存只读兼容

R15 缓存原始目录未被写入；只把 80 条条目复制到本线 `backcompat/cache`。默认十行运行从这 80 条缓存全命中：79 请求样本、0 生成、110 字次命中、`modelLoaded=false`、`arraysSha256=CE4A2427…6898`、两页哈希 `062DA665…AD76C` / `6A79C0BB…B3485`；轨迹进程 0.795 秒、峰值 36.29 MiB，出图进程 1.185 秒、129.49 MiB。这验证了 R15 的版式/键/入口兼容，而不是仅比较代码常量。

默认「质质点」在全新缓存真实生成 2 个样本（1 字次复用，缺字 0），路径为 `api-default`，输出 3 字次、2 唯一字、`variants=[0,0,0]`。`--prewarm --variants 2` 的「质质点」只对重复字「质」生成两个变体，out 仅 `meta.json`，无 `items`/`trajectories`，2 个样本请求对应 v0/v1 各 1 个真实生成；证明预热不会偷偷把唯一字也预热。

### 6.2 坏缓存回退

复制 D162 的 80 条缓存，把「简」v0 条目从 1,648 字节截断为 64 字节；键 `EC5212140AAEDE5BA997E5016FCC348F699413D5FA0FAE2632CCE2CABEEDEE78`。默认十行运行退出 0：`corruptCacheEntries=1`、`corruptSamples` 明确列该字/v0/keyHash、`samplesFromCache=78`、`samplesGenerated=1`、`cacheHits=109`、`failedChars=0`，输出摘要 `CE4A2427…6898`，两页与冷页相同。原始主缓存未被截断；目标页由副本实际重绘。

### 6.3 缺字与保护

`鼀`（U+9F00）不在标准笔画中；输入 `sample-han-missing.txt` 为 111 请求，110 放置，`samplesRequested=80`、`samplesGenerated=0`、`samplesFromCache=79`、`samplesFailed=1`、`failedChars=1`、`missingShapeChars=["鼀"]`。模型为核对字形覆盖而加载，但不生成假字；数组摘要 `CE4A2427…6898`、两页与无缺字十行相同。主缓存未增加条目。缺字命令返回 0 并在清单如实报告，这是契约。

已有输出目录再次运行时退出 2，stderr 为 `glyphs: output directory already exists; use a new path`；原 `meta.json` 的 SHA-256 前后一致，未覆盖旧结果。

## 7. 成本、磁盘与测量限制

- **预热/补齐总成本：** 114.588 秒（36.858 + 77.730），79 个样本；其中补齐阶段命中 22 个预热样本并生成 57 个唯一字。单报 77.730 秒不完整；`generationSeconds` 33.5162 + 74.1573 = 107.6735 秒也高于 R15 的生成 104.6917 秒，说明共享主机状态下阶段时长会波动。
- **重开成本：** 单变体 0.546 秒轨迹 / 35.75 MiB；变体 0.725 秒 / 35.94 MiB；出图另为 1.389 / 1.329 秒。无模型加载，缓存只读。
- **改字成本：** 单变体 5.697 秒轨迹 + 1.474 秒出图；变体 5.772 + 1.269 秒。两者都只新增 1 个样本，但需要 import/load、查缓存和重写轨迹/缓存；生成阶段 2.1897 / 2.3249 秒。
- **缓存磁盘：** 预热后 22 条/38,199 字节；单变体补齐后 79/140,858，改字后 80/143,377；变体冷后 101/180,033，改字后 102/182,552；短文变体冷/复现各 8/12,995。NPZ 为 148,134（原稿）、148,694（改字）、9,653（短文）、149,232（整稿变体）、149,351（变体改字）字节；ZIP 字节受容器时间影响，数组摘要才是内容判据。
- **并行环境：** 共享 Windows 主机，逻辑 22/物理 16 CPU；本轮未独占 CPU，其他线可能同时运行。各表墙钟均为某次观测，不作为跨机或长期保证。`torch` 线程固定 4；峰值 RSS 为外部进程树采样，预热/补齐/改字约 295 MiB，热重开约 35～36 MiB，页面约 115～135 MiB。
- **测试投入：** 核心 D162/D163 实验属于交付实测内容；额外定向验证（R15 兼容、预热/默认冒烟、短文重开与独立复现、缺字、坏缓存、输出拒绝等）外部墙钟合计约 **45 秒**。已按“复用有效证据、仅做必要定向验证”收敛，未重复上轮线程矩阵。

## 8. 首个失败与修复

首个失败是 D 自测包装器的参数错误：「质点运动质点运动」/「质质点」冒烟前，用 PowerShell 函数参数名 `$input`（自动变量）和 `$args` 构造命令行，导致 `--input` 不带值，argparse 在导入模型前退出 2；未产生缓存/输出，目录 `run-001/prewarm-smoke/` 与 `variants-short/` 仅留空日志。改用普通变量名并在新目录 `prewarm-smoke-2/`、`variants-short-2/` 重跑后均通过；这不是 `glyphs.py` 逻辑缺陷，也未以失败样本冒充成功。

`glyphs.py` 在 READY_API 20:53:33 后未改；默认路径和新增选项在此之前均已实测。`render_pages.py` 的 schema 名称更新为 r16 是 D 证据辅助的版本文本变化，不改变 C 接口或轨迹。

## 9. 未验项与限制

- C 的 Markdown 输入、公式/标题混排、PNG/PDF 最终成品未由 D 运行；D 只交 `glyphs.py` 契约和纯汉字证据页，不把 C 的待办算作通过。
- 未做完整 6,864 字库预热、真实作业/私人材料、OCR、审美/质量评分、跨机或独占 CPU 基准、线程矩阵重测、正式手写引擎/POM 接入或网络下载。
- 变体只是同一模型在相同字上由不同有效种子产生的真实采样；同字外形差异不代表质量更好。本轮只对四种字制作放大对照；其余 22 个重复字也各有 v0/v1，但未逐个做几何表或质量评价。
- `--prewarm` 只看重复字，不覆盖仅出现一次的字，因此预热清单不应被当作全稿完整覆盖；完整布局才报告所有缺字。预热输出无轨迹，不能拿来渲染。
- `render_pages.py` / `render_pairs.py` 是 D 证据排布，不保证 C 的最终排版、字号、行距、公式基线或 PDF 输出一致。

## 10. 复现与证据位置

命令、环境、参数和边界见[工具 README](../../tools/p0/pen-cache-r16/README.md)。所有运行、缓存副本、日志、`glyphs-metrics.json`、`render-metrics.json`、输出 `meta.json`、`trajectories.npz` 和 PNG 位于 [`target-round16/D/run-001/`](../../target-round16/D/run-001/)；页面与变体对照路径在本文及 [REPORT](../agents/round16/agent-d/REPORT.md) 中链接。临时失败样本保留在 `prewarm-smoke/`、`variants-short/`，成功重跑在 `prewarm-smoke-2/`、`variants-short-2/`。
