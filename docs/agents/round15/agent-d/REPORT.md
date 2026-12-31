# 第十五轮 DPSK D · 交接

- STARTED　2026-12-31 19:50:09 北京时间；`docs/agents/round15/README.md` 的独立开关为 `STATE=RUNNING`，HEAD 与 BASE 均为 `783ae87cf46aec12bcc0a55fcaa6b20cf80eb366`；开工前已查 `git status --short`，保留其他线既有修改。范围仅 `tools/p0/pen-cache-r15/`、`docs/research/pen-cache-r15.md` 与本 REPORT；临时文件、缓存和产物只写 `target-round15/D/` 下全新运行号。目标是给 C 交付稳定的 `glyphs.py` 本地命令与逐行 NPZ，再用共同十行合成稿实际出图比较冷启动、跨进程热重开和改末一字。只读复用本轮登记允许的本机旧 PenGPT 权重、标准笔画与只读 Python 环境；不下载、不安装、不训练、不上传、不打包、不调用外部模型、不访问平台、账号或私人资料，不改旧环境、不派子任务、不切分支、不暂存提交推送。

- **READY_API　2026-12-31 20:00:01 北京时间。** C 可按下列固定版本接入；之后 `glyphs.py` 保持稳定，若必须修订将更新版本、摘要并在本 REPORT 明示。
  - 入口：`tools/p0/pen-cache-r15/glyphs.py`，`API_VERSION=round15-glyphs-v1`，UTF-8 无 BOM，19,901 字节，SHA-256 `80BCFBA5A513B582A0C26806A6179854C08838F102EEB8B75604EFD29E137A67`。
  - 依赖：命中路径仅 Python 标准库与 NumPy；未命中时才导入只读环境中的 torch 2.11.0+cpu 并加载本机既有 PenGPT-Chinese 5.2M 权重、6,864 字标准笔画和上游 `pengpt` 代码。使用既有只读 Python 3.13.5、NumPy 2.5.5，固定 4 个 CPU 线程。`glyphs.py` 不依赖 Pillow、不加载 Md2Handwriting，不生成 PNG。运行环境：`PYTHONDONTWRITEBYTECODE=1`、`PYTHONUTF8=1`、`PYTHONNOUSERSITE=1`、`HF_HUB_OFFLINE=1`、`TRANSFORMERS_OFFLINE=1`。
  - 调用签名（C 以子进程调用；示例路径由 C 换成自己的运行目录）：

    ```powershell
    $py = (Resolve-Path 'target-round12/E/venv/Scripts/python.exe').Path
    & $py tools/p0/pen-cache-r15/glyphs.py `
      --input target-round15/C/run-001/input.txt `
      --cache target-round15/C/run-001/glyph-cache `
      --out   target-round15/C/run-001/glyphs-out `
      --seed 0
    ```

    `--input` 为 UTF-8 逐行纯汉字；`--cache` 为 C 独占目录（可不存在，脚本只写该缓存）；`--out` 必须不存在。固定温度 `0.7`、基准风格、变体 `0`，没有额外可调项。成功退出 0；输出已存在、输入/模型/写出异常等失败非零且不留下可冒充本次的旧结果。缺字属于如实计数，不使进程失败。
  - **产物读取：** 成功后在 `--out` 根目录读取 `meta.json` 与 `trajectories.npz`；两者由脚本写入，只有轨迹和清单，不写页面。`meta.json` 的 `items` 按输入行保序，逐项含 `line`、`text`、`chars`（实际放置汉字）、`skipped`（含缺字或未支持字符）、`placedArrays`；`chars` 数等于该行数组对数。`trajectories.npz` 用 `np.load(..., allow_pickle=False)` 可读，键按 `L01_00_x`、`L01_00_y` 起；每对等长、有限 `float32`，x 已按原书写方向从左到右放置，y 保留模型原始方向（数值增大向下，不翻转），每笔末尾有一个显式 pen-up 重复点。绘图时用相邻重复点切分笔段，不要把 pen-up 间隙连起来。行布局沿用 R14 的 `space=0.06`、`line_width=100.0`、`line_height=0.34`。清单另含 `trajectories.sha256`、`arraysSha256`、`arrayCount`，以及模型/来源/输入指纹和阶段计时。
  - **计数口径：** 顶层含 `totalChars/requestedChars`（本次请求汉字次）、`renderedChars`、`uniqueChars`、`requestedUniqueChars`、`cacheHits`、`newlyGenerated/generatedGlyphs`、`failedChars`、`cacheMisses`、`cacheHitKeys`、`corruptCacheEntries`、`missingShapeChars`、`generationSeconds`、`modelLoadSeconds`、`modelLoaded`。`cacheHits` 是**实际放置且未造成新模型调用**的汉字次数，包括同一进程首次生成后的重复字复用；`cacheHitKeys` 是启动时直接命中现有缓存的唯一字键数。故冷运行也可有命中（同稿内重复字），不能把冷运行的 `cacheHits` 当作已有磁盘缓存数。`failedChars = requestedChars - renderedChars`，缺字逐行列在 `skipped`。`generationSeconds` 只计模型生成单字的墙钟；完整成本看外部进程耗时及各项阶段时间。
  - **缓存与兼容：** 沿用 R14 `pencache-r14-v1` 键和条目格式（`entries/<keyHash>.npz`，`allow_pickle=False`）；键含缓存格式、模型、上游提交、权重 SHA-256、标准笔画 SHA-256、风格、字、种子、变体、温度/topK/采样/maxTokens/guidance/source/nAtATime/burnIn。新条目先写同目录临时文件、`fsync` 后原子发布；完整命中时不 import torch、不加载模型。损坏或校验不通过条目按未命中回退，只补该字。已用前两行实测 12 个新条目与 R14 重叠字的缓存键、轨迹摘要均 12/12 一致；可按需把已有 R14 缓存条目复制到 C 自己的独立缓存目录以复用，禁止改 D/R14 目录。
  - **与旧 C 轨迹的差异：** R15 缓存与 R14 D 的 40 个重叠字条目缓存键、轨迹摘要均 40/40 一致，R14 缓存副本可直接预热。R14 C 的旧逐行数组按整行上下文生成，和本接口按唯一字 `seed 0` 独立生成并复用同字的结果不同；96 个同名键中仅 12 个长度相同、7 个逐值相同。**C 必须用本轮交付的 `trajectories.npz` 绘制，不能把旧 C 数组当作逐值黄金。** 数组格式兼容指键名、dtype、等长配对和逐行排列。
  - **两行动作实测（已目检方向）：** 新空缓存冷运行退出 0，13 字次、12 唯一字、真实生成 12、重复复用 1、缺字 0；外部进程 20.319 秒、峰值 294.67 MiB。新进程用同一缓存重开退出 0，13 全部命中、生成 0、`modelLoaded=false`、整进程 0.387 秒、峰值 34.32 MiB。实际页面 `target-round15/D/run-001/api-retry/out/pages/page-01.png` 为 1536×2048，SHA-256 `1E0727741E70CF139686B8E4467F8CC679D166D990F1CA356C2670EF9B1AD240`；由 D 的证据辅助脚本 `render_pages.py`（不是 C 的必需接口）用上列 NPZ 绘制，汉字正立、无缺字、无裁切。两行样本输出在 `target-round15/D/run-001/api-retry/out/`；首次失败的输出路径拼接错误保留在 `api/` 日志，已修复并在 `api-retry/` 重验。

- **最终交接 READY　2026-12-31 20:09:53 北京时间。** 从 STARTED 起 19 分 44 秒，等待用户 0，无阻塞挂起。写本记录前复核：`docs/agents/round15/README.md` 仍为 `STATE=RUNNING`，HEAD 与 BASE 仍为 `783ae87cf46aec12bcc0a55fcaa6b20cf80eb366`；本线启动的相关 Python 进程清点 0，临时文件 0，自有 `.pyc` 0，旧上游源码起始后新 `.pyc` 0。**交付结论：D 线本地接口、同稿冷/热/改一字实测、缺字/坏缓存闭环与纯汉字证据页均完成。** D 不声称完成 C 的公式混排成品或正式手写引擎接入。写入本记录后即停写，之后仅做只读复核。

### 最终验收对照

| 验收项 | 实际证据 | 结论 |
|---|---|---|
| 相同输入跨进程热重开 | 同一 79 字缓存、新进程、新输出：冷与两次热重开都输出 110/110 字；热重开 `newlyGenerated=0`、`cacheHits=110`、`modelLoaded=false`；三组 `arraysSha256` 均为 `CE4A2427B24393EE3ECB059304920BA72494BF8F631712F9E8D45F8D4CD76898`，两页 PNG 字节相同 | 通过 |
| 改一字只补缺项 | 同缓存只把末行「最后」改「随后」：新生成 1（唯一新增字「随」）、命中 109、缺字 0；主缓存 79→80 条，唯一新增条目字符为「随」；前 9 行所有数组逐值相同，第 1 页 SHA-256 不变 | 通过 |
| 重复字不重推 | 110 字次仅 79 个唯一字：冷运行真实生成 79、同稿复用 31，未为重复出现再次调用模型；热重开生成 0 | 通过 |
| 实际图像方向与裁切 | 两行页、冷运行两页、改后第二页均实际目检：字形正立、10 行顺序正确、第 1～5/第 6～10 行分页、笔段无跨空隙连线、无越界裁切；均为 1536×2048 | 通过 |
| 字符与缺字计数 | 十行原稿 110 字次/79 唯一；改字 110 字次/80 唯一；缺字输入 111 请求、110 放置、`failedChars=1`、`missingShapeChars=["鼀"]`，其所在行 `skipped=["鼀"]`，未生成假字 | 通过 |
| 峰值内存与冷暖墙钟 | 冷/热/改字轨迹进程分别 108.579/1.059（另一次 0.434）/5.255 秒，峰值 295.38/35.93（另一次 35.75）/294.55 MiB；出图进程 1.372/1.355（1.312）/1.244 秒，峰值 130.36/133.21（131.29）/130.28 MiB。完整表见研究稿第 4 节 | 已实测 |
| 坏缓存只补受影响项 | 测试副本「简」条目由 1,648 字节截为 64 字节：`corruptCacheEntries=1`、新生成 1、命中 109，数组摘要与两页均恢复为冷结果；主缓存未被破坏 | 通过 |
| 非零失败与旧结果保护 | 已存在输出目录被退出码 2 拒绝，错误为 `output directory already exists; use a new path`；新输出目录要求、失败清理与保留首次失败记录均落实 | 通过 |
| 热出图 50 字/秒探索目标 | 两次热重开端到端（两独立进程）分别 45.57 与 63.00 字/秒；进程内阶段合计对应 65.39 与 101.12 字/秒；纯出图约 80～88 字/秒。并行相关线活跃时未达，相关进程空闲时达到，不能承诺稳定 | 条件性观测，未作硬门槛 |
| READY_API 交接 | `2026-12-31 20:00:01` 固定 `round15-glyphs-v1`；脚本摘要其后未变；C 所需命令、字段、计数、缓存和实例均已写入本 REPORT。C 最终消费/成品联调未由 D 验证 | 接口已交付；C 集成待 C/A |

### 主实测汇总

共同输入 110 字次、79 唯一字；以下为外层进程墙钟，D 将轨迹进程与只读轨迹出图进程分开测量。端到端字/秒为 `110 / (轨迹进程秒 + 出图进程秒)`。

| 场景 | 字次 | 新生成 | cacheHits | 缺字 | 生成秒 | 轨迹进程秒 | 出图进程秒 | 两进程合计秒 | 端到端字/秒 | 轨迹/出图峰值 RSS |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|
| 空缓存冷运行 | 110 | 79 | 31 | 0 | 104.6917 | 108.579 | 1.372 | 109.951 | 1.00 | 295.38 / 130.36 MiB |
| 热重开，并行相关线活跃 | 110 | 0 | 110 | 0 | 0 | 1.059 | 1.355 | 2.414 | 45.57 | 35.93 / 133.21 MiB |
| 热重开，相关进程空闲 | 110 | 0 | 110 | 0 | 0 | 0.434 | 1.312 | 1.746 | 63.00 | 35.75 / 131.29 MiB |
| 末段改一字 | 110 | 1 | 109 | 0 | 1.7392 | 5.255 | 1.244 | 6.499 | 16.93 | 294.55 / 130.28 MiB |

- 冷运行真实生成率 `79 / 104.6917 = 0.755` 字/秒；模型加载 0.355 秒，缓存查找 0.0045 秒，布局 0.0043 秒，NPZ 写出 0.002 秒。冷运行生成阶段占整个轨迹进程约 96.4%，证明成本主体是逐字自回归，不是缓存、布局或页面绘制。冷运行 CPU 时间 409.094 秒、平均 376.8%。
- 改一字真实生成阶段 `1 / 1.7392 = 0.575` 字/秒；模型加载 0.330 秒、缓存查找 0.066 秒、CPU 时间 11.047 秒。相对冷运行无需重推 79 字，只补 1 字。
- 轻载热重开缓存查找 0.0587 秒，未导入/加载 torch；并行活跃时同项 0.6644 秒，且页面生成进程仍约 1.3 秒。主机并行负载解释了大部热墙钟差异；数组/页面在两次热重开中保持一致。50 字/秒只是探索目标，结果如实保留两种负载观测。
- 缓存磁盘：冷运行后 79 条、140,858 字节；改一字后 80 条、143,377 字节（增量 2,519 字节）；R14 缓存副本 40 条、72,507 字节。冷/热 `trajectories.npz` 各 148,134 字节，改字 148,694 字节；冷/热两页 PNG 共 677,447 字节，改字两页 679,401 字节。

### 定向验证与兼容性

- 前两行冒烟：新空缓存冷生成 12 唯一字（13 字次、重复 1），退出 0，进程 20.319 秒、峰值 294.67 MiB；同缓存新进程重开 13 命中、生成 0、`modelLoaded=false`，进程 0.387 秒、峰值 34.32 MiB；页面 1536×2048、SHA-256 `1E0727741E70CF139686B8E4467F8CC679D166D990F1CA356C2670EF9B1AD240`，方向目检通过后才发布 READY_API。
- R14 D 缓存兼容：40 个重叠字的缓存键和轨迹摘要均 40/40 一致；把 R14 的 40 条缓存复制到独立目录跑前两行，13 字次全部命中、生成 0、未加载模型，数组摘要 `DD85756B5D3D4BBE0CC75B26D226B18DC2A09E672C1516DB535D0C9C6F8F5225`。
- R14 C 旧数组不是本轮逐字采样的黄金：96 个同名键中仅 12 个长度相同、7 个逐值相同；R14 C 按整行上下文采样，R15 按唯一字独立 seed 0 生成并复用。格式兼容的判据是键名、dtype、等长有限配对与逐行排列；C 必须绘制本轮交付的 NPZ。该区别已在 READY_API 中明示。
- 缺字/损坏/旧缓存测试的详细输入、日志、原件与副本位于 `target-round15/D/run-001/targeted/`；坏条目截断信息在 `targeted/corrupt-entry.json`，缺字测试输入为 `targeted/missing/input.txt`。损坏测试用的是缓存副本，主缓存未破坏。
- 冷、两次热重开、损坏回退、缺字测试的两页 SHA-256 均相同：第 1 页 `062DA66515BD52B2E18B9CFB6D59C6559984CE5C31EE87B550D08ABE2C4AD76C`，第 2 页 `6A79C0BB9C7A7FAAB376E45D94DC70922BB1989E24B9EF5E417563B2C4DD3485`。改一字第 1 页仍为该值，第 2 页为 `7C9272B7244867FA36C59EA0616732AD6185C36241C8C949A22DCCAD9986A93D`。第 10 行首字「随」替代「最」导致该字数组长度 166→233，后续字符 x 平移而 y 不变；前 9 行所有键逐值不变。
- 完整命中时不 import torch、不加载模型已由代码路径、`modelLoaded=false`、峰值 RSS 35 MiB 级别和实际运行共同佐证；损坏条目被识别并只生成 1 字；缺字被跳过并如实列在 `skipped` 和 `missingShapeChars`。
- 共享主机探针：冷运行前系统 CPU 37.3%、匹配 `pen-mix-r15`/`pen-cache-r15` 的 Python 进程各 0；第一次热重开前 33.1%、各 4；改字前 26.5%、各 4；第二次热重开前 3.8%、各 0。逻辑 CPU 22、物理 CPU 16。并行干扰与两次热结果均应保留，不取单次最好值冒充稳定保证。

### 首个失败与版本稳定

- 首个实质失败在 READY_API 前的两行冷运行：生成 12 个唯一字并写入缓存成功，写出临时 NPZ 时因 `WindowsPath` 与字符串直接相加触发 `TypeError`，命令非零、输出目录清理；失败日志保存在 `target-round15/D/run-001/api/`。用缓存复现并取得堆栈后修正两处路径拼接，以全新缓存和输出 `run-001/api-retry/` 重验通过后，才在 20:00:01 写入 READY_API。修复未改缓存格式、脚本参数或输出结构。
- `glyphs.py` 在 READY_API 固定后未再修改，最终 SHA-256 仍为 `80BCFBA5A513B582A0C26806A6179854C08838F102EEB8B75604EFD29E137A67`（19,901 字节）。`render_pages.py` 为 `77615B5E05CBBF74D647E3DB273F49AE5034536FDF8952F88F44D6D85B476BEF`（11,615 字节）。两者均通过 AST 语法检查。

### 改动、输入与可复现入口

- **本线新增文件：** `tools/p0/pen-cache-r15/glyphs.py`、`render_pages.py`、`README.md`（10,691 字节，SHA-256 `011D0B5D62671A1B1237D403131DF0A748F780CB6228AF72A7FBABACED26C03B`）、`inputs/first-two.txt`、`inputs/fixture-10.txt`、`inputs/fixture-10-changed.txt`、`inputs/fixture-10-missing.txt`，以及 `docs/research/pen-cache-r15.md`（19,544 字节，SHA-256 `7562D01D9BEDAA53C1720E0BE9EC312BE547AB44AA0287C37A7AE6629D58629A`）。本 REPORT 由模板写入 STARTED、READY_API 与最终交接。所有本线改动仅为 `tools/p0/pen-cache-r15/`、`docs/research/pen-cache-r15.md` 和本 REPORT；未改其他线、旧环境、共享索引、POM 或正式引擎。
- **输入摘要：** `first-two.txt` 41 字节 SHA-256 `1DB99B0DD7F24130B87E12C7D64C6F048D03308ABF2A8D7B512B9D8705D8E53D`；`fixture-10.txt` 340 字节 `4515F707D35CFD056DF3F39F9D2B4F99E851809569A799DBEE6EDCC1F45E035C`；`fixture-10-changed.txt` 340 字节 `AB3F20A3F5AE42B4599467E253EF93A9CEECE1D5DE150A5FE34E07A10D6BAC72`；`fixture-10-missing.txt` 343 字节 `6D458AB12996D7DB7496DAC2D3B9C6B355FB4C1F86619D50D48DECA121ADDF9E`。D 工具目录副本与证据运行输入逐字节一致。
- **资产摘要：** 权重 `target-round12/E/runs/run-001/weights/pengpt-chinese-5.2M.pt` 20,883,061 字节 SHA-256 `EC54AE49450AC64FDB26D6B39E26C7BF2D615B7D06113D7BBA86F9E3C23BEC80`；标准笔画 `glyph_kai.hand.parquet` 1,116,098 字节 SHA-256 `9E5E131810DE9DCFE86A7C127BF3D031BDF0807C9C71DB93D7E694F3D30241A2`；上游提交 `3301a43bbdb733d6afcf4a3d29294de259289cb7`。均只读、哈希未变。
- **可复现入口与证据：** 命令、环境、字段、缓存约定、复现步骤与边界见 [工具 README](../../../../tools/p0/pen-cache-r15/README.md)；方法、完整表、样张和定向验收见 [研究稿](../../../../docs/research/pen-cache-r15.md)。原始外层指标与阶段日志在各 `target-round15/D/run-001/**/glyphs-metrics.json`、`render-metrics.json`，缓存阶段字段在各自 `out/meta.json`，页尺寸/哈希/绘制秒在 `out/pages/render-meta.json`。所有产物为合成数据，未写正式应用或平台目录。
- **D 纯汉字成品样张：** [冷第 1 页](../../../../target-round15/D/run-001/main/cold/out/pages/page-01.png)、[冷第 2 页](../../../../target-round15/D/run-001/main/cold/out/pages/page-02.png)、[改后第 2 页](../../../../target-round15/D/run-001/main/changed/out/pages/page-02.png)、[两行方向页](../../../../target-round15/D/run-001/api-retry/out/pages/page-01.png)。它们是 PenGPT 逐字轨迹经 D 辅助渲染器实际绘制的纯汉字证据页，不含公式，不是 C 的最终多页成品。

### 未验项与边界

- C 的公式/标点九式混排、PDF、最终整页版式和 C 对 READY_API 的实际消费结果未由 D 运行或验收，因此不把 C 的公式成品算作 D 通过项。D 已按本轮 DELIVERY 提供固定子进程入口、清单和 NPZ。
- 未做 OCR、审美或质量评分、全 6,864 字库预生成、系统字体扫描、跨机/独占 CPU 基准、完整线程矩阵复测、正式手写引擎或 POM 接入、真实作业、账号或平台操作、私人材料读取、下载/安装/训练/上传/打包/外部模型调用。
- 仅使用本轮登记允许的本机只读 PenGPT 权重、笔画、上游代码与旧 Python 环境；不安装、不改旧环境。R14 C 旧轨迹与本轮逐字轨迹不逐值相同，已在接口记录中说明；可复用的是格式与 R14 D 缓存条目。
- 50 字/秒探索目标不是硬门槛；本轮轻载达到 63.00 字/秒、并行相关线活跃时 45.57 字/秒。所有性能数字受共享主机、进程启动与缓存状态影响，不构成跨机或长期保证。

### 耗时、权限消耗与释放

- 有效工时从 STARTED `2026-12-31 19:50:09` 至本记录 `20:09:53`，共 **19 分 44 秒**，等待用户 0。核心实测与定向验收的外部墙钟合计约 **173.5 秒（2 分 54 秒）**，约占本轮有效工时 15%；未做全量、付费或重复线程矩阵测试。其余时间用于读契约、实现、调试、出图目检和文档。
- 权限消耗仅限本机登记路径内的读写：只读复用 R14/R15 允许的权重、笔画、上游代码与只读 Python 环境；写入仅 `tools/p0/pen-cache-r15/`、`docs/research/pen-cache-r15.md`、本 REPORT 及 `target-round15/D/run-001/` 新产物。没有平台登录、账号、网络、费用、计次、外发、写入或交卷操作；未访问私人资料。
- 资源释放：本线启动的 Python 包装、生成和渲染进程全部正常结束；最终按命令路径清点相关 Python 进程 0；未启动后台服务、监听端口、数据库、锁或定时任务；运行目录无 `.tmp-*` 残留；`tools/p0/pen-cache-r15/` 无 `.pyc`，旧上游源码起始后新增 `.pyc` 0。失败样本、缓存副本、日志与成功产物保留在 `target-round15/D/run-001/` 供 A 只读复核；不清理其他线修改。未下载/安装，无需释放新权限。
- **停写：** 本记录写于 `2026-12-31 20:09:53` 北京时间；此后不再修改脚本、输入、缓存、研究稿、报告或其他文件，只进行只读复核。最终复核内容：开关 `STATE=RUNNING`、HEAD=BASE、本线 Git 路径范围、文档链接/表格/UTF-8/换行、无进程与旧环境新 `.pyc`。
