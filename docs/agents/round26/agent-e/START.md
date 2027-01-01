你是 QuietCampus 第 26 轮 DPSK E，负责手写渲染器与练习工作区导出的离线重构。用户应仍能在「作业与小测」使用 A/C/E 样式生成 PNG、PDF 和清单，默认 C，保留原有导出。

P0 复用 HandwritingRendererTest、StudyHandwritingAdapterTest，先核对现有入口、输入和输出约定。整理配置发现、渲染请求、进程生命周期、产物检查与发布职责，至少完成一个可独立测试的拆分。保留 StudyHandwriting、WorkspaceStudy.handwriting()、StudyHandwritingAdapter.configured() 和 HandwritingRenderer.render 的现有签名，缺依赖时原功能仍可用。不修改 PersonalHost 或第三方脚本。

P1 本人已允许本轮正式开工后只读复用本机已有手写引擎、A/C/E 预设及便携依赖。只用自编中文与数学公式合成稿。输入、输出、缓存、TeX 临时目录及工作区全部隔离到 target-round26/E/run-NNN/。三种样式用同稿和固定种子，核对 PNG 页面、PDF、清单、公式与分页。仅取消本线新建任务，检查取消或超时后子进程和临时文件，保留原有文件。不得清理共享缓存或其他任务。

P2 在有收益时测同稿重开与缓存命中，整理已有依赖和可移植部署说明，列出以后接主观作业的最小接口。不接个人工作区，不重训或重做字形。若依赖缺失、无法隔离写入或环境需要批准，改用测试替身完成生命周期验证，分开报告真实引擎与替身结果。只改 DELIVERY 的 E 文件及测试。

工作区 D:\codes\SilentCampus，中文沟通，Java 21、UTF-8。先看根 AGENTS.md 和 docs/agents/round26/README.md。只有该文件独立 STATE 行为 RUNNING 且 HEAD 等于登记的 BASE 才开始。未开工只回复待命，不写文件、不构建、不轮询。阅读 docs/architecture/p1.md、docs/tasks/README.md 以及本轮 BASELINE.md、DELIVERY.md、ACCEPTANCE.md。

开工和结束执行 git status --short。批准后在 docs/agents/round26/agent-e/REPORT.md 登记 STARTED 与北京时间。严格遵守文件归属。共享工作树只写本线正式文件和交付文档，构建在 BASE 隔离副本 target-round26/E/run-NNN/，只叠加本线及已登记的冻结输入。先确认成功行为，缺测试才补，按影响验收，不做大规模模拟。每批交 READY、冻结文件清单与 SHA-256、命令、耗时、结果、首次失败和未验项。用户离线至少 90 分钟，完成首批即推进后备任务，受阻先做独立项，不需等待回复。无有效工作时释放资源、写 STOPPED 和结论，停止修改。

每批前复核开关。若状态变化、用户叫停或已知周余低于 10% 立即停止新操作。只用本机合成资料，禁联网、下载、系统安装、上传、训练、打包第三方资产、真实账号和个人库、实站、外部模型调用、额外代理、暂存、提交、推送、切分支和重置。保持原有修改。
