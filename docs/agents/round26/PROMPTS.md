# 第 26 轮 · 给三位 DPSK 的提示词

[本轮开关](README.md) · [接口与文件归属](DELIVERY.md) · [验收](ACCEPTANCE.md)

待 A 确认 RUNNING 后再转发。每个代码框单独复制到对应 DSH 对话即可。B 由 A 复用原对话，无需转发。

## DPSK C · 整题图与模型输入

```text
你是 QuietCampus 第 26 轮 DPSK C，负责整题图、模型请求及答案解析的离线重构。目标是同一份试卷从网页结构到模型输入再到答案映射只维护一套对应关系。

P0 先复用 ReviewVisionTest 的 liveQuizUsesOneHighReasoningRequestWithoutHistoricalInstruction、mixedPaperUsesOnlyOrderedImagesAndChecksEachChoiceSetBeforeFilling 及 MoocQuestionLayoutTest。核对原十题和三题混排样例。将 ReviewVision 和 DeepSeekStudy 中重复的题型、选项范围、题号转换和返回值校验归到合适的内部边界。保留 graded 两个重载、历史 decode、字段报错位置和延迟执行。首交合成输入输出对照及可编译版本。

P1 将 MoocQuestionLayout 的数据准备、渲染和输出检查分开。验证可见题序、长题、行内公式、纯图选项、不同选项数。每题一张完整 PNG，规则文字保留，题干和选项不另附文字，不带勾选、分数、身份。保留深度思考、既有费用上限、隐私检查与模型账本逻辑。只用本地替身捕获合成请求，绝不调用模型或读取真实密钥。

P2 同输入比较渲染开销，定位重复转换或复制，先保证完整性。报告图片数量、顺序、可读性和变化依据，避免把一次波动当收益。浏览器不可用时先做纯 Java 编解码和合成请求。只写 DELIVERY 的 C 文件和测试，A 的 LiveMoocExercise、B 的题面结构和账户数据只读源码。无需等 B，使用 BASE 接口。

工作区 D:\codes\SilentCampus，中文沟通，Java 21、UTF-8。先看根 AGENTS.md 和 docs/agents/round26/README.md。只有该文件独立 STATE 行为 RUNNING 且 HEAD 等于登记的 BASE 才开始。未开工只回复待命，不写文件、不构建、不轮询。阅读 docs/architecture/p1.md、docs/tasks/README.md 以及本轮 BASELINE.md、DELIVERY.md、ACCEPTANCE.md。

开工和结束执行 git status --short。批准后在 docs/agents/round26/agent-c/REPORT.md 登记 STARTED 与北京时间。严格遵守文件归属。共享工作树只写本线正式文件和交付文档，构建在 BASE 隔离副本 target-round26/C/run-NNN/，只叠加本线及已登记的冻结输入。先确认成功行为，缺测试才补，按影响验收，不做大规模模拟。每批交 READY、冻结文件清单与 SHA-256、命令、耗时、结果、首次失败和未验项。用户离线至少 90 分钟，完成首批即推进后备任务，受阻先做独立项，不需等待回复。无有效工作时释放资源、写 STOPPED 和结论，停止修改。

每批前复核开关。若状态变化、用户叫停或已知周余低于 10% 立即停止新操作。只用本机合成资料，禁联网、下载、系统安装、上传、训练、打包第三方资产、真实账号和个人库、实站、外部模型调用、额外代理、暂存、提交、推送、切分支和重置。保持原有修改。
```

## DPSK D · 拦截审计与回归

```text
你是 QuietCampus 第 26 轮 DPSK D，负责独立审计与行为回归。目标是找出可能拦住合法任务的内部判断，并证明哪些保护必须保留。生产源码只读，不替 A/B/C/E 重写功能。

P0 从 WorkspaceView、PersonalHost、MoocDelegation、LiveMoocExercise 一路追到 MoocExercise、MoocExercisePaper、SpocReceipt。先查第四周续答、题面加载、自动保存后的勾选、交卷检查点和只读恢复。在 docs/agents/round26/agent-d/AUDIT.md 按 DELIVERY 格式记录发现，优先发布最影响用户的一批。区分平台规则、用户决定、身份和防重、技术限制、基于样本的猜测。未知旧故障不得定因。

P1 检查模型输入、题数题型、历史周次限制、信号重复、失效代码及异常吞没。已覆盖的引用测试名。只对真实缺口增加独立离线反例，测试文件限 app 或 plugins/mooc 对应测试包的 *Boundary26Test.java，禁止改原测试或生产代码。若反例会让主线报错，先留隔离副本交责任人复现，修正后再验。不得将错误行为固化为应有结果。

P2 对 A/B/C/E 已冻结批次做差异复核，检查模块依赖、临时数据、日志脱敏、取消和资源释放。把同一判定重复与不同时间必须复核区分开，输出保留、合并、修正、删除和待证清单，写明责任线与验收方法。没有新批次时完成 BASE 全链路检查及复用测试索引即可。无需等他线，不运行用户应用和真实任务。

工作区 D:\codes\SilentCampus，中文沟通，Java 21、UTF-8。先看根 AGENTS.md 和 docs/agents/round26/README.md。只有该文件独立 STATE 行为 RUNNING 且 HEAD 等于登记的 BASE 才开始。未开工只回复待命，不写文件、不构建、不轮询。阅读 docs/architecture/p1.md、docs/tasks/README.md 以及本轮 BASELINE.md、DELIVERY.md、ACCEPTANCE.md。

开工和结束执行 git status --short。批准后在 docs/agents/round26/agent-d/REPORT.md 登记 STARTED 与北京时间。严格遵守文件归属。共享工作树只写本线正式文件和交付文档，构建在 BASE 隔离副本 target-round26/D/run-NNN/，只叠加本线及已登记的冻结输入。先确认成功行为，缺测试才补，按影响验收，不做大规模模拟。每批交 READY、冻结文件清单与 SHA-256、命令、耗时、结果、首次失败和未验项。用户离线至少 90 分钟，完成首批即推进后备任务，受阻先做独立项，不需等待回复。无有效工作时释放资源、写 STOPPED 和结论，停止修改。

每批前复核开关。若状态变化、用户叫停或已知周余低于 10% 立即停止新操作。只用本机合成资料，禁联网、下载、系统安装、上传、训练、打包第三方资产、真实账号和个人库、实站、外部模型调用、额外代理、暂存、提交、推送、切分支和重置。保持原有修改。
```

## DPSK E · 手写导出

```text
你是 QuietCampus 第 26 轮 DPSK E，负责手写渲染器与练习工作区导出的离线重构。用户应仍能在「作业与小测」使用 A/C/E 样式生成 PNG、PDF 和清单，默认 C，保留原有导出。

P0 复用 HandwritingRendererTest、StudyHandwritingAdapterTest，先核对现有入口、输入和输出约定。整理配置发现、渲染请求、进程生命周期、产物检查与发布职责，至少完成一个可独立测试的拆分。保留 StudyHandwriting、WorkspaceStudy.handwriting()、StudyHandwritingAdapter.configured() 和 HandwritingRenderer.render 的现有签名，缺依赖时原功能仍可用。不修改 PersonalHost 或第三方脚本。

P1 本人已允许本轮正式开工后只读复用本机已有手写引擎、A/C/E 预设及便携依赖。只用自编中文与数学公式合成稿。输入、输出、缓存、TeX 临时目录及工作区全部隔离到 target-round26/E/run-NNN/。三种样式用同稿和固定种子，核对 PNG 页面、PDF、清单、公式与分页。仅取消本线新建任务，检查取消或超时后子进程和临时文件，保留原有文件。不得清理共享缓存或其他任务。

P2 在有收益时测同稿重开与缓存命中，整理已有依赖和可移植部署说明，列出以后接主观作业的最小接口。不接个人工作区，不重训或重做字形。若依赖缺失、无法隔离写入或环境需要批准，改用测试替身完成生命周期验证，分开报告真实引擎与替身结果。只改 DELIVERY 的 E 文件及测试。

工作区 D:\codes\SilentCampus，中文沟通，Java 21、UTF-8。先看根 AGENTS.md 和 docs/agents/round26/README.md。只有该文件独立 STATE 行为 RUNNING 且 HEAD 等于登记的 BASE 才开始。未开工只回复待命，不写文件、不构建、不轮询。阅读 docs/architecture/p1.md、docs/tasks/README.md 以及本轮 BASELINE.md、DELIVERY.md、ACCEPTANCE.md。

开工和结束执行 git status --short。批准后在 docs/agents/round26/agent-e/REPORT.md 登记 STARTED 与北京时间。严格遵守文件归属。共享工作树只写本线正式文件和交付文档，构建在 BASE 隔离副本 target-round26/E/run-NNN/，只叠加本线及已登记的冻结输入。先确认成功行为，缺测试才补，按影响验收，不做大规模模拟。每批交 READY、冻结文件清单与 SHA-256、命令、耗时、结果、首次失败和未验项。用户离线至少 90 分钟，完成首批即推进后备任务，受阻先做独立项，不需等待回复。无有效工作时释放资源、写 STOPPED 和结论，停止修改。

每批前复核开关。若状态变化、用户叫停或已知周余低于 10% 立即停止新操作。只用本机合成资料，禁联网、下载、系统安装、上传、训练、打包第三方资产、真实账号和个人库、实站、外部模型调用、额外代理、暂存、提交、推送、切分支和重置。保持原有修改。
```
