# 第二十一轮 E · 同题评估与匿名对照页

- STARTED：2027-01-01 18:01:00 +08:00（北京时间；开工目录创建于 18:01）。
- 开工核对：`docs/agents/round21/README.md` 独立行 `STATE=RUNNING`；主仓 `HEAD=BASE=724f8951660f157541f6ceb29a8031965b17aba3`；`.local/research/study-pilot` `HEAD=SP_BASE=3b1d08c8edf0e51658f45ec15ca0fe113db3c31d`。
- 开始 `git status --short` 已查：工作树已有其他线/其他对话修改与未跟踪文件（含 AGENTS、app、插件、旧轮文档与 target-round21/B 等）；本线全部保留，不覆盖、不暂存、不提交、不切分支、不改索引。Study Pilot 仅开工前已有的未跟踪 `.qc/`，未动。
- 任务输入摘要（SHA-256，18:01 核对）：
  - `docs/agents/round21/FIXTURE.md` `e46911a80874dcbfdf0f229cbb93ef0ee8fe308566d0b19d913ead475887f4ec`
  - `docs/agents/round21/DELIVERY.md` `64a9fa4a032488df040af9746c0ad1518e0850d3a0394dfd3dc673a84f2c85d4`
  - `docs/agents/round21/ACCEPTANCE.md` `b30949cd6ec36c1b3d67dc9ebde94f5186b1fb56039703005128a9ea085c1b2e`
  - `docs/agents/round21/README.md` `50c09f09e5ae0e1d66ccda7cfc2d1b9448cebbb04f497418a9c3582148be7976`
  - `docs/agents/round21/agent-e/TASKS.md` `c0d1728b16d7213965547d1c4ddc1a4f1239ff6d93c67a36df39b80a672c4297`
- 范围：只写 `target-round21/E/run-001/` 新目录与本 REPORT。只离线；不联网、不安装、不访问个人资料、不接触实站/浏览器会话/模型/密钥、不做平台写入、不改主程序或旧轮、不暂存/提交/推送、不派生代理。真实历史卷和三次模型请求由 A 独占，本线只用匿名虚构枚举行，不发送/接收真实 rows。
- 队列：先交稳定 `evaluate.mjs` 与输入输出说明并测试；随后交离线匿名结果页生成器、可本地打开的示例页与 A 的本机内存调用示例；最后做 L0/L1 验证、清理、报告与 STOPPED。

## FIRST_DELIVERY

- 时间：2027-01-01 18:03:00 +08:00（北京时间；测试于 18:02:41 完成，哈希于 18:02:45 核对）。核对时 `STATE=RUNNING`，`HEAD=BASE=724f8951660f157541f6ceb29a8031965b17aba3`，Study Pilot `HEAD=SP_BASE=3b1d08c8edf0e51658f45ec15ca0fe113db3c31d`，Study Pilot 仍仅有原未跟踪 `.qc/`。
- [evaluate.mjs](../../../../target-round21/E/run-001/evaluate.mjs)：9,542 字节，SHA-256 `be3f12f4c26d978a509873cf1d026370b31643fcb0185c9ddf623828348d7c9d`。Node ESM，导出 `evaluate(rows)` 及固定枚举/版本 `round21-eval-v1`、`EvaluationError`；返回顶层恰为 `{groups,pairs,comparable}`。
- [INTERFACE.md](../../../../target-round21/E/run-001/INTERFACE.md)：9,657 字节，SHA-256 `e7b85645a87169042c627132a79317f0c6f17f7cff5e4390ce065265301c8d34`。含输入字段/严格校验、组/对/逐题输出、accuracy 与转换数规则、封闭差异枚举、错误码与可选匿名数值 meta。
- [tests/evaluate.test.mjs](../../../../target-round21/E/run-001/tests/evaluate.test.mjs)：14,888 字节，SHA-256 `58df046f033513396454fc93d279e9e6e4a2ba2200d765e62977e6843b666f3c`；仅用匿名虚构枚举行。
- 首版验证（L0/L1）：`node --test tests/evaluate.test.mjs`（Node v26.15.0，无依赖、未安装、未联网）**10/10 pass，exit 0**，测试自身 `duration_ms=125.8254`；日志 `logs/evaluate-test.log`（1,752 字节，SHA-256 `aa2a880b957caa03508f2b8fa1ece09ac816fd36ea4557dd732b555447cd496e`）。覆盖部分可比、零可比、未知/无效/UNAVAILABLE、整组缺失或失败、精确分数、冻结输入不变，以及非数组/空数组/额外字段/错序/重复/缺口/非法 key、state、choice、evidence 拒绝。
- 稳定接口摘要：`accuracy = correct / comparable`；`comparable = key !== null` 的题数。`comparable === 0` 或该组在任一可比题上为 `UNAVAILABLE` 时 `accuracy=null`（整组未调用/失败/缺组不填命中或 0 分）；可比题上的 `UNKNOWN`/`INVALID` 计入分母但不正确。另给 `coverage=valid/total`、`keyedCoverage=validComparable/comparable`、`unscorableComparable` 与状态分项。成对固定 F–P、F–T、P–T：`bothValid` 共同有效、`agreements`/`disagreements`、`bothValidComparable`、`wrongToRight`/`rightToWrong`（无可比答案时为 null）。逐题仅 `{index,state,evidence}` 或 `{index,category}`，输出不含 choice/key；双方 VALID 但选择不同一律 `CHOICE_DIFF_UNEXPLAINED`（原因未明），不推断具体识别错误。
- 当前阻塞：无。下一步交付离线匿名报告生成器 `report.mjs`、本机内存调用示例与示例页，随后做报告/CLI/隐私扫描的 L0/L1 验证并封版。真实历史卷、标准答案与三次模型请求由 A 独占，本线不等待、不接触。

## FINAL_DELIVERY

**STATUS=PASS（本线离线评估器与报告生成器完成并验证；真实历史卷、官网标准答案、三组模型请求与真实计量未执行，仍由 A 独占，不在本线结论内）。** FINAL_DELIVERY：2027-01-01 18:10:00 +08:00。

### 最终核对与输入版本

- 2027-01-01 18:09:30 +08:00 封版核对：入口 `STATE=RUNNING`；主仓 `HEAD=BASE=724f8951660f157541f6ceb29a8031965b17aba3`；Study Pilot `HEAD=SP_BASE=3b1d08c8edf0e51658f45ec15ca0fe113db3c31d`，状态仍仅原有未跟踪 `.qc/`。
- 输入摘要：`FIXTURE.md` `e46911a8…`、`DELIVERY.md` `64a9fa4a…`、`ACCEPTANCE.md` `b30949cd…`、`agent-e/TASKS.md` `c0d1728b…` 与开工一致。入口 `README.md` 开工时为 `50c09f09…`，执行期间由 A 更新使用登记（SITE 记 `USED 1/1 18:06:07–18:08:52 RELEASED`、新增 HISTORY 行等）；18:09 只读复核时哈希为 `8e92db1c…`、随后为 `1e7bffef…`，内容显示 E 线授权、交付与范围未变，`STATE=RUNNING` 且无停止通知。本线未修改该文件；入口哈希变化属 A 的并行登记，其余输入未变。
- 开工与结束均检查 `git status --short`：结束时共 46 行，含既有他线改动与未跟踪文件及本线未跟踪 REPORT；未暂存、未提交、未推送、未切分支、未改索引。`target-*/` 由仓库既有 `.gitignore:12` 忽略，运行目录不显示在 `git status`，但文件完整保存在 `target-round21/E/run-001/`。

### 最终产物（22 个文件，合计 1,118,338 字节）

| 产物（均位于 `target-round21/E/run-001/`） | 字节 | SHA-256 |
|---|---:|---|
| [evaluate.mjs](../../../../target-round21/E/run-001/evaluate.mjs) | 9,542 | `be3f12f4c26d978a509873cf1d026370b31643fcb0185c9ddf623828348d7c9d` |
| [INTERFACE.md](../../../../target-round21/E/run-001/INTERFACE.md) | 14,674 | `01fba75dca90f5765e32dfe58511aa30ade6e7b1c7bcf9bcf96bbee24e27ebda` |
| [report.mjs](../../../../target-round21/E/run-001/report.mjs) | 48,032 | `8a8fdf954c236e0c786f2992fcdcb97c5370847e863cee380b7c27315deca5c0` |
| [README.md](../../../../target-round21/E/run-001/README.md) | 9,417 | `a3532957165c22e5c19b49213c04446b59abc15831be022a0bc24c1cf115c4d0` |
| [example.mjs](../../../../target-round21/E/run-001/example.mjs) | 4,169 | `329a93e91908967c123d8e1150de04ac2ac9103cc4c76483d311ce3a8d3f8c66` |
| [tests/evaluate.test.mjs](../../../../target-round21/E/run-001/tests/evaluate.test.mjs) | 14,888 | `58df046f033513396454fc93d279e9e6e4a2ba2200d765e62977e6843b666f3c` |
| [tests/report.test.mjs](../../../../target-round21/E/run-001/tests/report.test.mjs) | 21,276 | `d74150154a16b1e709455a762a4cabab51bdb20831a2cc99d2364432f165455c` |
| [example/example-report.html](../../../../target-round21/E/run-001/example/example-report.html) | 29,897 | `a61e8b5c8d08c37dea76ee370e1b9903150d458499c44cdce173681e10c93150` |
| [example/example-no-key.html](../../../../target-round21/E/run-001/example/example-no-key.html) | 30,622 | `e8c720bebefe4de314a3f5a1a0325d6eaa08885662da47eaaffb72dadbab50ff` |
| [example/example-stats.json](../../../../target-round21/E/run-001/example/example-stats.json) | 6,011 | `e7837291f4afb6e1e2636d9feaab75b757ff00858630f1cd0b07df6ecae89d5c` |
| [example/example-meta.json](../../../../target-round21/E/run-001/example/example-meta.json) | 403 | `51bd14ba58d8dea90814c6e8bd23bc3125b49dc7e7178097c3adce2db53f15ee` |
| [logs/all-tests.log](../../../../target-round21/E/run-001/logs/all-tests.log) | 3,038 | `d86dc77cc41835b8ce7a8da18d593b0c8f29e8369f204532995df043340f497f` |
| [logs/all-tests-first-failure.log](../../../../target-round21/E/run-001/logs/all-tests-first-failure.log) | 11,116 | `09ef2e0a446f1e904e0204cd234017c4d7c2318c811e170a652ed299124cbefc` |
| [logs/all-tests-second-failure.log](../../../../target-round21/E/run-001/logs/all-tests-second-failure.log) | 4,790 | `4bcab05c669e14bd25d1fa66c800b723f7a55a0d746444d69d1c062f5ca3dc3f` |
| [logs/evaluate-test.log](../../../../target-round21/E/run-001/logs/evaluate-test.log) | 1,752 | `aa2a880b957caa03508f2b8fa1ece09ac816fd36ea4557dd732b555447cd496e` |
| [logs/example-run.log](../../../../target-round21/E/run-001/logs/example-run.log) | 450 | `d2122eda3ece5a55ca3e3b7ded6cd8fa599dc86601aa6a291f40da614d337afc` |
| [logs/cli-example.log](../../../../target-round21/E/run-001/logs/cli-example.log) | 42 | `0b5db56c38714d442be21f1903ba101845519320571965ad80fb8d0239605705` |
| [logs/visual-review.md](../../../../target-round21/E/run-001/logs/visual-review.md) | 2,919 | `b88d731ea4351d03a5e5d911bdb81fa5c17cec0f80d5acdedb4467f9b228fe7b` |
| [logs/qa/example-report-top.png](../../../../target-round21/E/run-001/logs/qa/example-report-top.png) | 153,865 | `26cae2800b179882e62bc88e0d76ec236a99905b59b223ce561ab8dc8fb6336a` |
| [logs/qa/example-no-key-top.png](../../../../target-round21/E/run-001/logs/qa/example-no-key-top.png) | 114,222 | `d9701ad822309458a2aa8353195c99b7119d7513b1881f0a112591d4711f6955` |
| [logs/qa/example-report-full.png](../../../../target-round21/E/run-001/logs/qa/example-report-full.png) | 390,989 | `ee073e3f8e3ae8bac291c48e460b7730d628180768b75b057c16f28d323d6232` |
| [logs/qa/example-report-lower.png](../../../../target-round21/E/run-001/logs/qa/example-report-lower.png) | 246,224 | `bec3bc0fb45b4f0cc5d3b8864e947b3ee923a50180d451d56db9be53863ea1f4` |

`example-report.html`、`example-no-key.html` 为纯本地静态页；`example-stats.json` 与虚构 `example-meta.json` 供 CLI 演示，均不含 choice/key。`tmp/` 已移除；`logs/qa/` 只保留 4 张合成示例页目检截图。最终交付与首交摘要一致：`evaluate.mjs`、`tests/evaluate.test.mjs` 自首交后未改；新增报告生成器、示例、说明与测试。

### 最终接口与首屏摘要

- `evaluate(rows)` 返回顶层恰为 `{groups, pairs, comparable}`，每组含 DELIVERY 要求的 `total/valid/unknown/invalid/comparable/correct/accuracy` 及透明计数 `unavailable/validComparable/wrong/unknownComparable/invalidComparable/unavailableComparable/unscorableComparable/coverage/keyedCoverage` 和逐题 `{index,state,evidence}`；pairs 固定 F–P、F–T、P–T，含 `bothValid/agreements/disagreements/bothValidComparable/wrongToRight/rightToWrong` 和逐题 `{index,category}`；输出不含 choice/key。`accuracy=null` 当 `comparable===0` 或任一可比题 UNAVAILABLE；UNKNOWN/INVALID 入分母但不正确；无可比答案时转换数为 null。双方 VALID 但选择不同一律 `CHOICE_DIFF_UNEXPLAINED`（原因未明），不推断具体识别错误。
- `renderReport(result, meta)`/`writeReport(result, meta, outPath)` 仅读 `evaluate` 结果与可选数值 meta，不读 rows；严格校验 stats 字段与规则一致性，额外/缺失/不一致字段抛 `ReportError` 且不回显未知内容。CLI `node report.mjs --stats <stats.json> --out <report.html> [--meta <meta.json>] [--force]`：`--out` 已存在需 `--force`，成功仅打印字节数，失败退出码 2，JSON/读取/写入/冲突/参数错误不打印原文。
- 首屏含：显著提示条（无标准答案 / 部分组准确率不可计算 / 准确率可计算）；每组正确数与分母、准确率（null 显示“不可计算”）、有效覆盖率、可比题有效覆盖、无法判分数、无结果、状态构成、时长、请求、输入/输出/合计 token、费用（缺失显示“未提供”）；F–P/F–T/P–T 成对卡片显示共同有效、分歧、一致、可比且共同有效、错→对/对→错与差异类别计数。逐题表仅匿名号（index+1）、状态、evidence 与成对类别。页面内联 CSS/系统字体，无脚本、无外链、无图片、无远程字体、无遥测，CSP `default-src 'none'; style-src 'unsafe-inline'`。
- A 的本机内存调用示例见 [example.mjs](../../../../target-round21/E/run-001/example.mjs) 与 [运行说明](../../../../target-round21/E/run-001/README.md)：只用虚构匿名枚举行；真实调用应在 A 内存构建 rows、调用 `evaluate(rows)`，再 `writeReport(stats, meta, outPath)`，不把 rows 写盘。

### 测试、验证与首次失败

- **级别：L0/L1（本地模块与 CLI 回归）**。`node --test tests/evaluate.test.mjs tests/report.test.mjs`（Node v26.15.0，无依赖、未安装、未联网）→ **18/18 pass，0 fail，exit 0**，测试自身 `duration_ms=1093.225`；日志 [all-tests.log](../../../../target-round21/E/run-001/logs/all-tests.log)。其中 evaluate 10 项（部分可比、零可比、未知/无效/整组缺失或失败、精确分数、冻结输入、错序/重复/缺口/额外字段拒绝），report 8 项（首屏指标与逐题表、无标准答案、整组不可用、静态无外链/无脚本/无选择泄漏、meta 严格校验、stats 一致性拒绝与不回显、写入与输入不变、CLI 复现/覆盖保护/错误路径）。未跑 L2–L4，未与主程序或 A 现场集成。
- **首次失败保留**：首次全量 14/18，4 项均为测试断言/期望问题——P 组覆盖率断言写成 `VALID 3 / 全部 5 题`（实际 `VALID 4`）；用 `!includes("0.0%")` 误伤 `80.0%` 的子串；`/choice/i` 静态扫描命中固定枚举 `CHOICE_DIFF_UNEXPLAINED`；构造 pair 计数不一致样本时未同步 `disagreements`，先触发前置合计校验导致路径与期望不同。修正后第二次 17/18，最后一项是 T 组“可比题构成”误把无 key 的 VALID 行算入（应为 `VALID 1`）。全部修正只改测试，未改 `evaluate.mjs` 或 `report.mjs` 逻辑；日志 [第一次](../../../../target-round21/E/run-001/logs/all-tests-first-failure.log) 与 [第二次](../../../../target-round21/E/run-001/logs/all-tests-second-failure.log) 保留。
- **示例生成**：`node example.mjs` exit 0（日志 [example-run.log](../../../../target-round21/E/run-001/logs/example-run.log)）；混合示例 F 准确率 0.2（1/5），P、T 因可比题存在 UNAVAILABLE 为 null；无答案示例三组准确率与转换数均为 null，仍显示有效覆盖率与分歧。示例中的 7 行与所有计量均为虚构，不是模型实测。
- **CLI 一致性**：`node report.mjs --stats example/example-stats.json --meta example/example-meta.json --out <临时路径>` exit 0，输出 29,897 字节，与内存示例 `example-report.html` 的 SHA-256 同为 `a61e8b5c…`（逐字节一致）；成功输出不含路径或输入内容，日志 [cli-example.log](../../../../target-round21/E/run-001/logs/cli-example.log)。CLI 的输出覆盖保护、输入输出同路径冲突、无效 JSON、额外 stats 字段不回显、无效 meta、缺参数与未知参数均由报告测试覆盖。
- **本地静态页目检**：Chrome 159.0.8154.113 无头 `file://`、隔离 profile 打开两个合成示例页，截图并人工查看 1440×1050 首屏与 1440×2400 下半部（裁剪）；确认提示条、三组卡片、成对卡片、7 行匿名表、说明区清晰，无横向溢出或截断；目检记录 [visual-review.md](../../../../target-round21/E/run-001/logs/visual-review.md)，截图在 [logs/qa/](../../../../target-round21/E/run-001/logs/qa/)。这是本机离线静态目检，不是实站/真实数据验证；其他浏览器、字体、DPI、移动端与辅助技术未验。

### 复现命令

在 `target-round21/E/run-001/` 下（Node v26.15.0，无安装、无联网）：

```powershell
node example.mjs
node --test tests/evaluate.test.mjs tests/report.test.mjs
node report.mjs --stats example/example-stats.json --meta example/example-meta.json --out example/example-report.html --force
```

第一条重建示例页与匿名 JSON；第二条应 18/18 pass；第三条用匿名统计 JSON 重建与内存示例一致的页面（`--force` 覆盖同一示例页）。`node report.mjs --help` 显示 CLI 用法。测试会使用运行目录内 `tmp/` 临时子目录并在结束后清理，当前交付已移除 `tmp/`。

### 耗时

- STARTED 18:01:00；FIRST_DELIVERY 18:03:00；FINAL_DELIVERY 18:10:00（北京时间）。总墙钟约 9 分钟（含读规范、实现、测试、目检与记录；无模型/现场等待）。
- 测试执行：首次 18:07:25 启动（1.097 s），修正后 18:07:38（1.064 s），18:07:45 通过（1.093 s）；报告/CLI 测试实际耗时约 0.93–0.92 s，其余为 evaluate 与报告纯函数测试。示例与本地静态目检在约 18:06–18:08 完成。测试与目检合计为秒级到十余秒，未单独精确核算，未超过测试时间预算；未为填满时间扩大测试。

### 限制、失败边界与未验项

- **数据边界**：E 只使用匿名虚构枚举行与虚构计量；没有接触真实历史卷、真实 rows、官网标准答案、成绩、账号、图片、链接或模型输出，也没有调用模型或联网。示例中的 0.2/null 等数值只是合成演示，不代表任何模型准确率或真实计量。真实请求、真实 key 核对与匿名 rows 由 A 独占并在本机内存组装；A 需自行按真实试卷核对题数与行数（只能检查 index 0..N−1 连续，发现不了尾部漏题）。
- **规则边界**：`accuracy=null` 采用严格规则（comparable=0 或任一可比题 UNAVAILABLE）；没有官网唯一标准答案时准确率与错→对/对→错不可计算，不能用分歧替代正确率，也不能借用上轮或合成题答案。未知/无效计入分母但不正确；无结果/缺组不填 0 分。可比题有效覆盖与无法判分数单独列出，避免把全部题覆盖率与可比题覆盖率混用。
- **归因边界**：行结构只有 state/choice/evidence，没有“同题可核对的关键量差异”。两组均 VALID 的答案分歧一律 `CHOICE_DIFF_UNEXPLAINED`（原因未明），不声称识别错误；`READ_ERROR`/`UNCERTAIN` 只是输入 evidence 的证据类别，不等于已证实某处 OCR/读取失败。若需细分归因，应由 A 另行提供同题关键量差异，当前 E 不编造。
- **计量边界**：时长、请求数、token 与费用微元来自 A 提供的匿名数值 meta；E 不调用模型、不推算也不核验真实用量，缺失显示“未提供”。meta 只接受指定数值字段，未知字段忽略；已提供字段若为负、非有限、非整数（requests/token）或错误类型会抛 `INVALID_META`。
- **工具边界**：`report.mjs` 只读严格的 `evaluate(rows)` 结果（JSON 往返后亦可），不接受 rows；额外/缺失/不一致字段会拒绝，避免把未核实内容渲染为事实。报告页为无脚本静态页面，不支持筛选/导出/自动刷新或费用控制；仅本地 Chrome 159 无头目检，未验证其他环境。
- **验收边界**：本线只完成独立离线工具、示例与 L0/L1 验证，未执行 L2–L4、真实历史卷、三组模型请求、实站读取或端到端联调；不能把合成示例写成现场或模型实测通过。真实历史卷、标准答案与三次模型请求仍由 A 决定和执行；A 可用本工具生成最终实测报告，但需自行确认输入匿名化、题数、答案来源与计量属实。
- **未验清单**：真实数据下的最终报告（由 A 执行）；其他浏览器/字体/DPI/移动端与辅助技术；主程序集成；真实模型请求与计量；真实照片/截图的 OCR 或识别错误归因。

### 资源释放与状态

- 未调用模型、未联网、未安装依赖或工具、未访问个人资料/浏览器实站/会话、未做平台写入、未改主程序或旧轮/他线文件、未暂存/提交/推送/切分支/派生子代理。仅只读使用本机已审 Node v26.15.0 与 R12 venv 的 Python 3.13.5/Pillow 13.0.0 检查本地截图尺寸（`-B` 不写字节码）；未写入 `target-round12`、`.local/research/study-pilot` 或主仓其他路径。
- 本线只写 `target-round21/E/run-001/` 新目录与本 REPORT。运行目录最终 22 个文件、1,118,338 字节；`tmp/`（含 Chrome 隔离 profile/环境/临时文件）已清理；按命令行筛选的本线 Chrome 进程为 0；无后台作业/服务器。两仓 HEAD 与各自基线一致；Study Pilot 仅有开工前已存在的未跟踪 `.qc/`；主仓 `git status --short` 的 46 行均为既有/并行改动与本线未跟踪 REPORT，本线未修改、暂存或提交它们。
- 日志保留首次/第二次失败与最终通过证据，示例页、哈希、命令与边界均如上。真实数据阶段由 A 在本机内存调用 `evaluate(rows)` 与 `writeReport(stats, meta, outPath)`，E 不接收真实 rows。

**STOPPED：2027-01-01 18:10:00 +08:00（北京时间）。此后本线不再写入文件；真实历史卷与模型请求仍归 A。**
