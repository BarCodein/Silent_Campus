# 第十六轮 D · 交接

- STARTED　2026-12-31 20:50:31 北京时间；`docs/agents/round16/README.md` 的唯一开关为 `STATE=RUNNING`，HEAD 与 BASE 均为 `def000a4d5bfc030f1ea52b4169b055ae87fe2cb`；开工前已查 `git status --short`，保留其他线既有修改。范围仅 `tools/p0/pen-cache-r16/`、`docs/research/pen-cache-r16.md` 与本 REPORT；临时文件、缓存、日志和产物只写 `target-round16/D/` 下全新运行号。目标：向后兼容的 `glyphs.py` 与 READY_API，按需预热、重开、末字修改和同字两种真实稳定变体；D 自测只用合成稿和 D 自己的目录，不等待 C。只读复用本轮登记允许的本机 PenGPT 权重、标准笔画、上游代码与只读便携依赖；不下载、不安装、不训练、不上传、不打包、不调用外部模型、不访问平台或私人资料、不改写旧环境、不切分支、不暂存提交推送、不改共享索引或他线文件、不派子任务。

- **READY_API　2026-12-31 20:53:33 北京时间。** C 可按以下固定版本接入；此后 `glyphs.py` 冻结，若必须修订将更新版本、摘要并在本 REPORT 明示。
  - 入口：`tools/p0/pen-cache-r16/glyphs.py`，`API_VERSION=round16-glyphs-v1`，UTF-8 无 BOM，29,661 字节，SHA-256 `0355263EFAD2296FEF4A1BF2C2DF8ECF8EF376D4A3885BB85658F39FDAA0A597`。
  - 依赖与资产同登记范围：命中路径仅标准库与 NumPy；未命中时才导入只读环境的 torch 2.11.0+cpu、加载本机既有 PenGPT-Chinese 5.2M 权重、标准笔画与上游代码。固定 CPU、torch 4 线程、温度 0.7、基准风格；`glyphs.py` 不依赖 Pillow、不加载 Md2Handwriting、不写 PNG。
  - 默认命令（向后兼容 R15，C 可直接替换工具路径）：

    ```powershell
    $py = (Resolve-Path 'target-round12/E/venv/Scripts/python.exe').Path
    & $py tools/p0/pen-cache-r16/glyphs.py `
      --input 汉字.txt --cache 缓存目录 --out 全新目录 --seed 0
    ```

    可选 `--variants N`（正整数，默认 1）和 `--prewarm`。`--input` 为 UTF-8 逐行纯汉字；`--cache` 是调用方独占缓存且只写该目录；`--out` 必须不存在。成功退出 0，失败非零，不用旧结果；缺字如实计数并退出 0。`glyphs.py` 只向布局输出的根目录写 `meta.json` 与 `trajectories.npz`。
  - **默认兼容：** 不带新选项时，meta.json、trajectories.npz、items 的 `line/text/chars/skipped/placedArrays`、键 `Lxx_yy_x/y`、有限 float32 配对、逐行放置、x 书写方向与 y 向下的约定均沿用 R15；新增字段是增量。用 R15 的 80 条只读缓存副本跑共同十行，110/110 放置、生成 0、`modelLoaded=false`、数组摘要 `CE4A2427B24393EE3ECB059304920BA72494BF8F631712F9E8D45F8D4CD76898` 与 R15 相同，两页哈希也相同 `062DA665…AD76C` / `6A79C0BB…3485`。
  - **`--variants N`：** 为同一字生成真实变体 0..N-1；变体 v 的实际采样种子为 `--seed + v`（固定基础种子，本轮示例 0），缓存键同时记录基础种子与变体。每个字独立按其在放置文本中的 0 基出现序号稳定选变体：`variant = occurrence_index % N`。缓存键、采样、排布完全确定，不靠平移生成第二形。`items[].variants` 是与 `chars` 等长的变体号数组；`placedArrays`、`chars` 和 NPZ 键保持不变。顶层 `variant` 仍保留旧字段 0，实际逐字选择看 `items[].variants`、`variants`、`variantNumbersUsed`。本轮短文实测「质点运动质点运动」为 `[0,0,0,0,1,1,1,1]`，8 个真实样本，四字的 v0/v1 笔画数、点数与平移归一形状均不同。
  - **`--prewarm`：** 仅针对输入中出现至少两次的汉字，预填其所需变体 `0..min(出现次数,N)-1`；仅写新 `--out` 下的 `meta.json` 指标，不写 `trajectories.npz`、不排版。输出含 `mode=prewarm`、`prewarmChars`、`prewarmUniqueChars`、`inputHanChars`、`inputUniqueChars`、`samplesRequested`、`samplesGenerated`、`samplesFromCache`、`samplesFailed`、`samplesReused=0`、`failedChars`、`variantNumbers`、`variantNumbersUsed`、`samplesByVariant`、`generationSeconds`、`modelLoadSeconds`、`cacheLookupSeconds`、`totalWallSeconds`、`corruptCacheEntries`、`corruptSamples`、`missingShapeChars`。预热成本必须与本轮补齐全稿和实际布局分开报告；预热输出没有轨迹，C 不应试图从它渲染页面。
  - **采样与复用计数（布局）：** `samplesRequested` 是输入和 N 需要的不同 `(字, 变体)` 数；`samplesGenerated/newlyGenerated/generatedGlyphs` 是本次真实模型调用数；`samplesFromCache/cacheHitKeys` 是启动时已命中的不同样本数；`cacheMisses` 是启动时未命中或损坏的样本数；`samplesReused` 是实际放置字次超出“每样本首次使用”的额外复用；`samplesFailed` 是无标准笔画而失败的样本数；`failedChars` 是未放置的汉字出现次数；`cacheHits` 是未导致本次新模型调用的已放置次数（包含启动缓存命中和同次生成后的复用）；`variantNumbersUsed` 是实际出现的变体号。N=1 时这些旧字段与 R15 含义一致。输出数组只允许有限数值，读取用 `allow_pickle=False`；每笔仍以重复末点标记 pen-up，绘图按相邻重复点切分。
  - **缓存：** 沿用 `pencache-r14-v1` 格式与已记录的 R14/R15 键字段，新增变体号已包含在键与条目元数据中，旧 variant 0 缓存可直接命中；原子写仍为同目录临时文件、`fsync`、替换。损坏样本按未命中只补该 `(字, 变体)`，`corruptSamples` 给出字、变体和键；仅当真正需要生成时才导入 torch。禁止改 D、R15 或其它线缓存。
  - **已验冒烟：** R15 缓存副本十行 0 生成；`--prewarm --variants 2` 的「质质点」预热 1 个重复字、2 个样本、仅 `meta.json`；`--variants 2` 的「质点运动质点运动」8 字次/8 样本/2 变体；默认「质质点」3 字次/2 样本/1 次复用并实际出图。完整冷、预热、重开、改一字、同字变体与坏缓存证据在交付时补全。

- **最终交接 READY　2026-12-31 21:01:43 北京时间。** 从 STARTED 起 11 分 12 秒，等待用户 0，无阻塞挂起。写本记录前复核：`docs/agents/round16/README.md` 仍为 `STATE=RUNNING`，HEAD 与 BASE 仍为 `def000a4d5bfc030f1ea52b4169b055ae87fe2cb`；本线启动的相关 Python 进程清点 0，临时文件 0，自有 `.pyc` 0，旧上游源码起始后新 `.pyc` 0。**交付结论：D 线固定接口、兼容缓存、按需预热/补齐、重开、末词改字、两种真实变体和纯汉字证据页均完成。** 不声称完成 C 的 Markdown/公式成品或正式手写引擎接入。写入本记录后即停写，之后仅做只读复核。

### D 验收对照

| 验收项 | 实际证据 | 结论 |
|---|---|---|
| 预热命中与按需补字 | 十行新空缓存 `--prewarm` 只取 22 个重复字/53 个出现，生成 22 个真实样本；补齐全稿时 `samplesRequested=79`、`samplesFromCache=22`、`samplesGenerated=57`、`cacheHits=53`、`samplesReused=31`、`failedChars=0`；缓存 79 条、140,858 字节；两页与 R15 冷页相同 | 通过 |
| 新进程重开 | 单变体同缓存新进程 0 生成、79 样本全从缓存、110 字次命中、`modelLoaded=false`、轨迹 0.546 s / 35.75 MiB；变体十行重开 101 样本全命中、0 生成、轨迹 0.725 s / 35.94 MiB，数组与页面均同冷结果 | 通过 |
| 末行改字只补缺项 | 单变体只补「随」1 个样本，`cacheHits=109`、`samplesReused=30`、缺字 0，缓存 79→80 条；变体版只补「随」v0 1 个样本，`samplesFromCache=100`、`cacheHits=109`；前 9 行数组逐值不变、第 1 页哈希均不变，仅第 2 页改变 | 通过 |
| 同字两种真实变体与固定种子 | 「质点运动质点运动」`--seed 0 --variants 2` 真实生成 8 个样本，稳定选择 `[0,0,0,0,1,1,1,1]`；同缓存重开 0 生成；全新空缓存同种子重采样的数组摘要 `DDE5BB31…FE5C11` 与页面 `C3E19FAF…AFCE` 同冷运行。四字 v0/v1 笔画数 8/5、9/6、5/3、1/5，点数也不同，平移归一后的平均 Chamfer 0.013889～0.022221 | 通过 |
| 实际样张方向与断笔 | 实际查看单变体两页、变体页、改词后的变体第二页与放大对照：字形正立、无缺字替代、无越界裁切，笔间未跨 pen-up 间隙连线；页面均为 1536×2048，纯汉字证据页 | 通过 |
| 命中、采样、时间、内存与缓存大小 | 见下两表；每条均有 `glyphs-metrics.json` / `render-metrics.json` 外部墙钟和进程树峰值 RSS；缓存磁盘字节与条数独立记录 | 已实测 |
| 损坏项与缺字 | 截断副本「简」v0 后 `corruptCacheEntries=1`、只生成 1 样本、109 字次命中，`corruptSamples` 列字/v0/keyHash，数组/页面恢复冷结果；`鼀` 为 111 请求、110 放置、`samplesFailed=1`、`failedChars=1`，未生成假字；已存在输出目录退出 2 且旧 meta 未变 | 通过 |
| READY_API 与后向兼容 | 20:53:33 固定 `round16-glyphs-v1`，hash `0355263E…A597`，默认命令兼容 R15；用 R15 的 80 条缓存副本跑十行 0 生成、数组 `CE4A2427…6898` 和两页哈希与 R15 相同 | 通过；C 最终联调未由 D 验证 |

### D162 预热、补齐、重开与改末词

共同十行 110 字次/79 唯一字，其中 22 个重复字覆盖 53 次、57 个唯一字只出现一次。单变体共用 `d162/cache`；每行外部进程由只读 `measure_run.py` 采样。

| 步骤 | 请求样本 | 新生成样本 | 启动缓存命中 | 缺字 | 生成秒 | 轨迹进程 | 峰值 RSS | 出图进程 | 缓存条数/字节 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 空缓存预热 | 22 | 22 | 0 | 0 | 33.5162 | 36.858 s | 295.27 MiB | — | 22 / 38,199 |
| 补齐全稿 | 79 | 57 | 22 | 0 | 74.1573 | 77.730 s | 295.59 MiB | 1.290 s | 79 / 140,858 |
| 新进程重开 | 79 | 0 | 79 | 0 | 0 | 0.546 s | 35.75 MiB | 1.389 s | 79 / 140,858 |
| 末词改「随」后 | 80 | 1 | 79 | 0 | 2.1897 | 5.697 s | 295.16 MiB | 1.474 s | 80 / 143,377 |

- 预热只写 `meta.json`，`prewarmChars` 为 22 个重复字（`简动质点平位时速最度方向与移量数检化分变的对`），没有浪费唯一字采样。预热 36.858 秒 + 补齐 77.730 秒 = **114.588 秒 / 79 个真实样本**。不能只报补齐时间；本轮没有证据表明预热降低单稿首次总成本，它的可验证价值是把重复字成本前置、便于跨进程/跨稿复用。
- 补齐后摘要 `CE4A2427B24393EE3ECB059304920BA72494BF8F631712F9E8D45F8D4CD76898`，两页 `062DA665…AD76C` / `6A79C0BB…B3485`；重开摘要和页面完全一致，`modelLoaded=false`。
- 改末词后唯一字 80，缓存只新增「随」v0；`cacheHits=109`、`samplesReused=30`，摘要 `5F60181D…AAE3`；第 1 页仍 `062DA665…AD76C`，第 2 页 `7C9272B7…86A93D`。前 9 行所有数组键逐值不变，末行因首字形状和宽度变化重排 x。

### D163 真实变体与后文编辑

| 场景 | 请求/生成/缓存样本 | 复用/缺字 | 生成秒 | 轨迹进程 | 峰值 RSS | 缓存条数/字节 | 出图进程 |
|---|---:|---:|---:|---:|---:|---:|---:|
| 短文 `--variants 2` 冷 | 8 / 8 / 0 | 0 / 0 | 11.5109 | 15.214 s | 295.26 MiB | 8 / 12,995 | 0.727 s |
| 短文同缓存重开 | 8 / 0 / 8 | 0 / 0 | 0 | 0.465 s | 35.45 MiB | 8 / 12,995 | 0.757 s |
| 短文全新空缓存同种子重采样 | 8 / 8 / 0 | 0 / 0 | 9.6320 | 13.118 s | 294.75 MiB | 8 / 12,995 | 0.713 s |
| 整稿从 79 条 v0 缓存补 v1 | 101 / 22 / 79 | 9 / 0 | 25.6058 | 29.617 s | 295.46 MiB | 101 / 180,033 | 1.277 s |
| 整稿变体重开 | 101 / 0 / 101 | 9 / 0 | 0 | 0.725 s | 35.94 MiB | 101 / 180,033 | 1.329 s |
| 整稿变体改末词 | 101 / 1 / 100 | 9 / 0 | 2.3249 | 5.772 s | 295.99 MiB | 102 / 182,552 | 1.269 s |

- 短文三次数组摘要均 `DDE5BB316F1B3752E82A761008EB99F105493584FFCFE6BE1F1ACC3C23FE5C11`，页面均 `C3E19FAF65E0C86B687A183B66D687159D11C9B408D59867986A6CD1A427AFCE`；`items[0].variants=[0,0,0,0,1,1,1,1]`。`--variants` 真实采样种子为 `--seed + v`，不靠平移。
- 整稿变体冷摘要 `DE0B4CE228F9DF97E9E92A437C9699B87444EC4FFFB6FAC6B446D4907E89CFE9`，放置使用 v0 86 字次、v1 24 字次；页面 `C9525E24…AE815` / `2F400827…99EFC`，重开完全一致。改末词只补「随」v0，摘要 `216F118B…C024F6`；第 1 页仍 `C9525E24…AE815`，第 2 页 `6135D6C5…5E6`。前 9 行 190 个数组逐值一致。
- 同字放大对照（1536×2048）在 `variants-short-2/pairs/pair-sheet.png`，`c1..c4` 依次「质、点、运、动」，左 v0、右 v1；文件 228,103 字节、SHA-256 `D4259B3DF67006106D886D95F14E0FA9EF6B0D326BCA3406AED7DAFAEE71FAD2`。四字笔画/点数和宽高统计见研究稿；它只做展示性平移，不缩放归一、不旋转，源数组未改。

### 兼容、定向验证、首个失败

- **R15 缓存实例：** 复制 80 条 R15 缓存，不写原目录；十行默认 79 样本全从缓存、0 生成、未加载模型，轨迹 0.795 s / 36.29 MiB；数组 `CE4A2427…6898`、两页同 R15。默认小测「质质点」从空缓存生成 2 个样本及 1 次字次复用并实际出图；`--prewarm --variants 2` 的同一输入只预热 1 个重复字「质」的 v0/v1 两个样本，输出仅 `meta.json`。
- **固定种子与稳定选择：** 短文重开和全新空缓存复现三组数组、页面相同；变体按各字 0 基出现序号 `mod N`，无随机选择。整稿变体重开 0 生成，前 9 行与第 1 页在改字前后均不变。
- **坏缓存回退：** 副本把「简」v0（键 `EC5212140AAEDE5BA997E5016FCC348F699413D5FA0FAE2632CCE2CABEEDEE78`）从 1,648 截断为 64 字节；`corruptCacheEntries=1`、`corruptSamples` 明确记录、只生成 1 个样本、109 字次命中，输出数组与两页恢复冷结果。主缓存未破坏。
- **缺字：** 输入附 `鼀` 为 111 请求/110 放置，`samplesRequested=80`、`samplesGenerated=0`、`samplesFromCache=79`、`samplesFailed=1`、`failedChars=1`、`missingShapeChars=["鼀"]`；为核字形覆盖才加载模型，不生成假字，输出数组/页面同无缺字十行。
- **旧结果保护：** 对已存在输出再次运行退出 2，错误 `output directory already exists; use a new path`；旧 `meta.json` 哈希前后一致。失败不写旧结果。
- **首个失败（自测包装器）：** 最初选项冒烟把 PowerShell 自动变量 `$input`/`$args` 用作函数参数，使 `--input` 无值，argparse 在模型导入前退出 2；未产生缓存/输出，失败日志保留在 `prewarm-smoke/`、`variants-short/`。改用普通变量名并在 `prewarm-smoke-2/`、`variants-short-2/` 重跑均通过；不是 `glyphs.py` 逻辑缺陷，也未冒充成功。
- **版本稳定：** `glyphs.py` 在 20:53:33 的 READY_API 后未修改，最终仍 29,661 字节、SHA-256 `0355263EFAD2296FEF4A1BF2C2DF8ECF8EF376D4A3885BB85658F39FDAA0A597`。`render_pages.py` 只把证据清单 schema 名更新为 r16；`render_pairs.py` 新增为 D 证据辅助；二者不是 C 必需接口。

### 文件、输入与源码摘要

- **本线新增/修改：** `tools/p0/pen-cache-r16/glyphs.py`、`render_pages.py`（11,670 字节，SHA-256 `FF408774FB2A46B5B912A2B1A8D03FFB2CE9F4FEA41F1A2D00208F3D5535B56B`）、`render_pairs.py`（13,737 字节，SHA-256 `909C73E069B16FA4E02E37A7C48DF53A0FE6A7D464A9587023B02586604FE0BE`）、`README.md`（11,932 字节，SHA-256 `9E7F1B46AAE7BDD82AFC58D4287C928F5C64B0570DCB8B505A44AA7BB4003C12`）、`inputs/` 下 6 份合成输入，以及 `docs/research/pen-cache-r16.md`（23,091 字节，SHA-256 `8D2686286F8D62438D33A4ED0B8DBD8FDCB12F4FF87759BD715C4F6C13E43D88`）。本 REPORT 由模板写入 STARTED、READY_API 和最终交接。所有 D 写入仅在 `tools/p0/pen-cache-r16/`、`docs/research/pen-cache-r16.md`、本 REPORT 及 `target-round16/D/run-001/`。
- **输入摘要：** `sample-han.txt` 340 字节 `4515F707D35CFD056DF3F39F9D2B4F99E851809569A799DBEE6EDCC1F45E035C`；`sample-han-changed.txt` 340 字节 `AB3F20A3F5AE42B4599467E253EF93A9CEECE1D5DE150A5FE34E07A10D6BAC72`；`variant-pair.txt` 25 字节 `F95AAAA3FB55F78A8B353C3AFDA77EE0ECB480F80E38FCAB502EE6905BA81C23`；`sample-han-missing.txt` 343 字节 `6D458AB12996D7DB7496DAC2D3B9C6B355FB4C1F86619D50D48DECA121ADDF9E`；`first-two.txt` 41 字节 `1DB99B0DD7F24130B87E12C7D64C6F048D03308ABF2A8D7B512B9D8705D8E53D`；`tiny-prewarm.txt` 10 字节 `F3B5B1C1B551540993D4446E697E94841C955815D2499DE49B54314CFF437E84`。前四份由本轮 `sample.md`/报告输入派生，D 未改 C 的 Markdown。
- **资产摘要：** 权重 `pengpt-chinese-5.2M.pt` 20,883,061 字节 SHA-256 `EC54AE49450AC64FDB26D6B39E26C7BF2D615B7D06113D7BBA86F9E3C23BEC80`；标准笔画 `glyph_kai.hand.parquet` 1,116,098 字节 SHA-256 `9E5E131810DE9DCFE86A7C127BF3D031BDF0807C9C71DB93D7E694F3D30241A2`；上游提交 `3301a43bbdb733d6afcf4a3d29294de259289cb7`。只读，哈希未变。
- **复现与样张：** 命令、字段、计数、预热/变体语义和边界见 [工具 README](../../../../tools/p0/pen-cache-r16/README.md)；完整表、八张量化对照与证据链接见 [研究稿](../../../../docs/research/pen-cache-r16.md)。实际样张：[单变体首页](../../../../target-round16/D/run-001/d162/fill/out/pages/page-01.png)、[单变体第二页](../../../../target-round16/D/run-001/d162/fill/out/pages/page-02.png)、[同字放大对照](../../../../target-round16/D/run-001/variants-short-2/pairs/pair-sheet.png)、[变体改词后第二页](../../../../target-round16/D/run-001/d163-full/edit/out/pages/page-02.png)。它们是 D 纯汉字证据，不是 C 的含公式成品。
- **原始证据：** `target-round16/D/run-001/` 下 `backcompat/`、`api-default/`、`prewarm-smoke-2/`、`variants-short-2/`、`variants-short-reopen/`、`variants-short-repro/`、`d162/{prewarm,fill,reopen,edit}/`、`d163-full/{cold,reopen,edit}/`、`targeted-corrupt/`、`targeted-missing/`、`targeted-existing/`；每运行均保留外部 `glyphs-metrics.json`、日志、输出 `meta.json`，出图运行另有 `render-metrics.json` 与 `out/pages/render-meta.json`。失败 `prewarm-smoke/`、`variants-short/` 也保留。

### 未验项与边界

- 未由 D 验证 C 对 READY_API 的最终消费、Markdown 标题/九式公式/PDF 的整页成品；D 只交接口与纯汉字证据。C 的最终作业和公式版式由 C 线及 A 验收。
- 未做完整 6,864 字库预热、系统字体扫描、OCR、审美/质量评分、跨机或独占 CPU 基准、全线程矩阵、正式手写引擎/POM 接入、真实作业、账号平台或私人材料。
- 变体的几何差异只说明为独立真实采样，不表示某种字形质量更好或用户偏好；本轮仅对四个字做放大统计，其余 22 个重复字有 v0/v1 但未逐一做质量评价。
- `--prewarm` 只覆盖出现至少两次的字，清单不等于整稿缺字/覆盖报告；完整布局才报告全部缺字。预热输出无轨迹，不能直接渲染。
- 预热+补齐 114.588 秒不优于上轮单次冷运行 108.579 秒（不同运行批次，仅参照）；未承诺单稿首次使用能节省模型调用，它的作用已被限定为前置与跨稿复用。

### 工时、测试投入、权限与释放

- 有效工时从 STARTED `2026-12-31 20:50:31` 至本记录 `21:01:43`，共 **11 分 12 秒**，等待用户 0。额外定向验证（R15 兼容、默认/预热冒烟、短文重开与独立复现、坏缓存、缺字、输出拒绝、包装器失败）外部墙钟约 **45 秒**，约占本轮有效工时 **7%**；核心 D162/D163 实测是交付本身，不计入额外测试投入。未重复上轮线程矩阵、未做全量或付费测试。
- 权限消耗仅为本机允许路径读写与只读复用已登记资产；没有平台登录、账号、网络、费用、计次、外发、写入或交卷操作，也没有下载、安装、训练、上传、打包、外部模型调用或私人材料访问。
- 资源释放：本线启动的生成、渲染和测量 Python 进程全部正常结束；最终按命令路径清点相关 Python 进程 0，未启动后台服务、监听端口、数据库、锁或定时任务；运行目录无 `.tmp-*` 残留；工具目录无 `.pyc`；旧上游源码起始后新增 `.pyc` 0。失败日志、缓存副本、对照样张和成功输出保留在 `target-round16/D/run-001/` 供 A 只读复核；其他线修改未清理。
- **停写：** 本记录写于 `2026-12-31 21:01:43` 北京时间；此后不再修改脚本、输入、缓存、研究稿、报告或其他文件，只进行只读复核。最终复核：开关 `STATE=RUNNING`、HEAD=BASE、本线 Git 范围、三份文档链接/表格/UTF-8/换行、样张哈希、无进程与旧环境新 `.pyc`。
