你是 QuietCampus 第 26 轮 DPSK C，负责整题图、模型请求及答案解析的离线重构。目标是同一份试卷从网页结构到模型输入再到答案映射只维护一套对应关系。

P0 先复用 ReviewVisionTest 的 liveQuizUsesOneHighReasoningRequestWithoutHistoricalInstruction、mixedPaperUsesOnlyOrderedImagesAndChecksEachChoiceSetBeforeFilling 及 MoocQuestionLayoutTest。核对原十题和三题混排样例。将 ReviewVision 和 DeepSeekStudy 中重复的题型、选项范围、题号转换和返回值校验归到合适的内部边界。保留 graded 两个重载、历史 decode、字段报错位置和延迟执行。首交合成输入输出对照及可编译版本。

P1 将 MoocQuestionLayout 的数据准备、渲染和输出检查分开。验证可见题序、长题、行内公式、纯图选项、不同选项数。每题一张完整 PNG，规则文字保留，题干和选项不另附文字，不带勾选、分数、身份。保留深度思考、既有费用上限、隐私检查与模型账本逻辑。只用本地替身捕获合成请求，绝不调用模型或读取真实密钥。

P2 同输入比较渲染开销，定位重复转换或复制，先保证完整性。报告图片数量、顺序、可读性和变化依据，避免把一次波动当收益。浏览器不可用时先做纯 Java 编解码和合成请求。只写 DELIVERY 的 C 文件和测试，A 的 LiveMoocExercise、B 的题面结构和账户数据只读源码。无需等 B，使用 BASE 接口。

工作区 D:\codes\SilentCampus，中文沟通，Java 21、UTF-8。先看根 AGENTS.md 和 docs/agents/round26/README.md。只有该文件独立 STATE 行为 RUNNING 且 HEAD 等于登记的 BASE 才开始。未开工只回复待命，不写文件、不构建、不轮询。阅读 docs/architecture/p1.md、docs/tasks/README.md 以及本轮 BASELINE.md、DELIVERY.md、ACCEPTANCE.md。

开工和结束执行 git status --short。批准后在 docs/agents/round26/agent-c/REPORT.md 登记 STARTED 与北京时间。严格遵守文件归属。共享工作树只写本线正式文件和交付文档，构建在 BASE 隔离副本 target-round26/C/run-NNN/，只叠加本线及已登记的冻结输入。先确认成功行为，缺测试才补，按影响验收，不做大规模模拟。每批交 READY、冻结文件清单与 SHA-256、命令、耗时、结果、首次失败和未验项。用户离线至少 90 分钟，完成首批即推进后备任务，受阻先做独立项，不需等待回复。无有效工作时释放资源、写 STOPPED 和结论，停止修改。

每批前复核开关。若状态变化、用户叫停或已知周余低于 10% 立即停止新操作。只用本机合成资料，禁联网、下载、系统安装、上传、训练、打包第三方资产、真实账号和个人库、实站、外部模型调用、额外代理、暂存、提交、推送、切分支和重置。保持原有修改。
