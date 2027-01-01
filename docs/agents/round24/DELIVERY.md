# 接口与文件归属

[开关和授权](README.md) · [任务与验收](ACCEPTANCE.md)。所有接口为开工后的约定，本次未新增源码。按 Java 21、UTF-8 工作，公共 domain、plugin-api、core、数据库结构、构建配置不改。若出现真实阻塞，先交最小接口差异和证据，由 A 协调，其他队列继续。

## A 与 B 共用正式执行路径

**SPOC 入口复用**　A 负责 WorkspaceView.requestSpoc、桌面与宿主衔接及私有工作区内的课程级配对。B 核对 SpocReceipt.validAddress 与现有只读归属校验可复用范围。优先使用已核验的唯一关联，否则首次配对只读核准再保存最少定位信息。地址摘要只能比对，不能还原网址；保留原提交检查点。不得仅凭标题、改写公开课网址或硬编码历史课号关联。每次后台仍核对官方来源、本人、课期和目标。复用地址不扩大选课、自动作答或写入授权。

- A 唯一写入 app 的宿主、必要桌面状态展示、对应测试与 app/HANDOFF.md。复用 [LiveMoocExercise.run](../../../app/src/main/java/org/quietcampus/app/LiveMoocExercise.java)、[MoocDelegation.run](../../../app/src/main/java/org/quietcampus/app/MoocDelegation.java) 及已有任务和操作记录。诊断程序只组装参数、提供事件接收器和显示结果。正式与诊断都经同一段业务编排，禁止各写一份提取、求解、回填、提交或查分逻辑。
- B 唯一写入 plugins/mooc 的执行相关 Java、对应测试与该插件 HANDOFF.md。以 [MoocExercise](../../../plugins/mooc/src/main/java/org/quietcampus/mooc/MoocExercise.java) 现有 openGraded、openSupervised、openGradedRecovery、openGradedRecoveryDryRun 为兼容入口，内部共用实现。正常新任务默认无头，现场调试可见。窗口显示、是否允许接续已有选择、是否停在交卷前分别表达，不能从窗口模式推导写权限。现有方法够用就保留签名；若缺独立切换，B 先交一个兼容重载的参数表和默认映射，A 确认后两侧一起使用，不改公共插件协议。
- 固定联调输入为 CourseConnector.Context、原 RawItem、BiConsumer<String,Integer> 事件、SPOC 地址及 BiConsumer<Instant,Integer> 提交检查点。A 管授权、任务键和生命周期，B 管浏览器、页面、操作与回执。保持 solveAndStage → execute → receipt 的职责及实际顺序。现有 currentQuestions → questionScreenshots → DeepSeekStudy.forReasoning().graded 继续作为默认路径，题面以重排 PNG 发送，不附辅助题文。
- 回执继续使用 [SpocReceipt.Record](../../../plugins/mooc/src/main/java/org/quietcampus/mooc/SpocReceipt.java) 的 used、total、minute、points、maximum 和现有归属判断。A 通过 Decision/result、newReport、原 journal 与现有任务状态更新界面。平台有历史记录、本人确认、自动核验完成、结果待核对分开显示。重启后不重复通知或提交。
- A、B 先按 BASE 独立工作，B 首交给 A 文件清单、版本、调用示例、验证命令和未验项。A 在独立输出目录联测，避免同时写同一构建目录。B 无权打开真实专窗。A 不在 B 停写前直接修改插件。

## C、D、E 交付给 A

三线各自仅写 target-round24/C、D 或 E 下新建的 run-NNN 及本线 REPORT.md。交付相对路径、输入版本、关键文件摘要和复现方法。报告内包含可复用结论，不让关键决定只存在于忽略目录。只能只读已跟踪源码和已审的本机开发依赖，不复制个人配置或旧实站资料。

| 线 | 输入和交付接口 | 使用方 |
|---|---|---|
| C | 独立 Java 样例 DirectQuestionCapture.capture(Locator question)，接收已定位的单题根节点，返回一张内存 PNG 的 byte[]，失败报分类原因。compare.md 逐题列两法字段/媒体覆盖、错位或遮挡、非题面信息、像素尺寸、字节、分段耗时及环境 | A 复核后才可用于获准的历史卷对照。B 不依赖该样例。无修改源页、重新请求、登录或提交能力 |
| D | audit.md 按阶段列出文件与方法、触发条件、实际后果、现场或源码依据、建议、责任线、最小回归。缺证据标未知 | A 处理宿主项，B 处理插件项；无权直接删除代码 |
| E | export-plan.md 对照 [HandwritingRenderer](../../../app/src/main/java/org/quietcampus/app/HandwritingRenderer.java) 的 render(input, job, cache, style, seed, timeout) → Future<Export>，明确 pages、pdf、manifest、取消与失败如何回到现有桌面导出流程 | A 留作后续接入，不改 MOOC、手写引擎或应用界面 |

每线只写自己的文档区。A 管 README、总报告、协调与验收。交付后冻结供使用的版本，变动给出增量说明。没有真实数据也能工作的线先交，不得代开其他线或自行扩权。
