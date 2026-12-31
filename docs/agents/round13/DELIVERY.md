# 接口、归属和隔离

## 写入权

模块内 Java 文件含对应测试包。每线另可写本线 REPORT.md。公共契约、POM、构建工具、存储结构、其他平台、正式手写引擎和原有改动冻结。新增 Java 标识符使用英文，中文交接，UTF-8。

| 持有人 | 独占范围 |
|---|---|
| A | app 的 CourseConnectorHost、CourseSources、LiveCoursePort、WorkspaceApplication、PersonalHost、PracticeCampus、SubmissionPreparation 及其集成测试。CourseRequests 仅为本人引导入口传入独立超时。desktop 的 CourseWindow、WorkspaceCourses、WorkspaceView 和对应测试。仅就现有入口接线。管理本轮文档、现场与验收。 |
| B | plugins/mooc/src 下 MOOC 身份、目录、清单和相关测试。不得改 C、D 专属新增文件及 OfflineForm、MoocRehearsal。 |
| C | plugins/mooc 的 org.quietcampus.mooc 包新增 MoocQuestionFragments.java 与 MoocQuestionFragmentsTest.java。core 的 org.quietcampus.core.material.html 包可新增独立 FormulaFragments.java 与其测试，仅在确有缺口时由 A 以 render 函数接入。 |
| D | plugins/mooc 测试包 org.quietcampus.mooc 新增 OfflineSubmission.java、OfflineSubmissionTest.java 和必要的 OfflineReceiptFixture.java。仅复用已有断网控件与只读检查，禁止写入正式插件或真实提交。 |
| E | tools/p0/formula-r13/ 自有脚本、合成稿和说明，docs/research/formula-r13.md。第三方源码、模型、字体、图片、HTML 和日志只放本线忽略目录。 |

## A 与 B · 应用内一条最短路径

保持 [CourseConnector](../../../plugin-api/src/main/java/org/quietcampus/api/CourseConnector.java) 不变。A 从现有来源入口调用 find，收到唯一 Match 后由本人核对并 confirm，再由 open(Context) 和 Session.pull 接入现有游标、加密库与快照。B 的 match(Selection) 只读目录，不能借它进任务页。新进程复用官方支持的已授权专用配置，身份、开课与账号须可复核。禁止根据标题或孤立 tid 直接拼出绑定。完整清单沿用 MoocAssessmentRows，状态未知保留 UNKNOWN。失败保留原进度，不视为空。

若当前目录不能提供同期开课证据，优先通过已核实官方选课记录构建关联。若须由本人点卡进入，先在合成页验证最小辅助流程，登记后用本人操作辅助核对。仅辅助路径不得伪装成自动恢复。确有跨模块缺口时仅报告最小签名和调用例，由 A 决定是否接入，不并发改公共接口。

## C 与 D · 共用输入和输出

共同试卷使用 [离线样例](FIXTURE.md)，双方各自在隔离目录读取该固定输入，不相互引用新增类。遵循 [QuizInput](../../../plugin-api/src/main/java/org/quietcampus/api/QuizInput.java)、[QuizDraft](../../../plugin-api/src/main/java/org/quietcampus/api/QuizDraft.java) 及 [SubmissionPreparation](../../../app/src/main/java/org/quietcampus/app/SubmissionPreparation.java)。平台模块仅依赖 plugin-api、domain 和现有 provided Playwright。禁止增加 core 或 app 依赖。

- C 提供包内 final class MoocQuestionFragments。static QuizInput.Sheet read(com.microsoft.playwright.Page page, QuizInput.Target expected) throws InputFailure, InterruptedException。仅从预先呈现的离线合成页读取，校验目标与版本，保留原题序、原选项 ID 和净化后的单行 HTML 片段。static String requirements(com.microsoft.playwright.Page page, QuizInput.Target expected) 同异常，返回作业要求片段。每个片段可交给现有 HtmlMaterial.render；若用可选转换器则提供 public static MaterialMarkdown.Result FormulaFragments.render(String html)，保持原问题标记。不能表达的图片、公式须显式待核或拒绝，不能忽略后自动放行。
- D 提供同包测试类 OfflineSubmission。构造 OfflineSubmission(com.microsoft.playwright.Browser browser, QuizInput.Sheet fresh)，内部只创建自己的断网副本，implements AutoCloseable。实例 ActionOutput.Outcome submit(UUID operation, QuizDraft draft) throws InputFailure, InterruptedException，Optional<Receipt> lookup(UUID operation)，嵌套 record Receipt(UUID operation, QuizInput.Target target, UUID requestId, ActionOutput.Outcome outcome)，int submissions()，int requests()，void close()。提交只交给隔离模拟平台，回执从平台记录独立查询，不能把本地勾选或 submit 返回值抄成回执。不同步骤可加包内测试入口。作业文本另测原文复核、写入和读回，不另造公共协议。
- A 的集成副本用同包临时桥接或独立测试类路径，将 C 的 Sheet 经现有材料转换、严格答案解码和源复核得到 QuizDraft，交给 D 的断网副本。小测用已有 MaterialAnswers、QuizExchange，作业用 AssignmentExchange。仅固定合成响应，不调 DeepSeek。回执映射须另核实任务、操作号和动作。正式插件保持只读。

## 隔离与交接

1. 开工先看 git status --short、git rev-parse HEAD 和本线边界。A、B、C、D 各自用 git archive <README 中的 BASE 提交号> 导出必要 Maven 模块的 pom.xml、src、根 pom.xml 与必要 examples/campus-extension/src/main 到 target-round13/线名/新运行号，仅覆盖本线文件。用根 mvnw.cmd、现有 .local/m2 缓存、-o -f 副本/pom.xml -pl 目标模块 -am test，设置独立 -Dqc.buildDir=target-r13-线名、-Dtest=指定测试、-Dsurefire.failIfNoSpecifiedTests=false。核对指定测试实际执行。不要将目标测试未执行视作成功。禁止共享构建目录和清空旧结果。仅已安装 Chrome、空白临时配置、禁下载。E 独用 target-round13/E/新运行号。
2. 跨模块验证使用临时副本的 classes/test-classes 及现有依赖类路径，不把实验桥接或模型带到正式产品。A 覆盖停写的实际交付源码再联测，记录输入指纹，不能只测 BASE。
3. 启动写 STARTED、基线、北京时间、范围。结束一次写 READY、PARTIAL 或 BLOCKED，附复现命令、输入指纹、用例与效果、首次失败、耗时、待验项、释放和停写。只记录阶段和计数，不保留真实网页、链接参数、身份、正文或题面。结束检查 git status --short、git diff --check 及未跟踪文件的 UTF-8 和隐私。各线不切分支、不暂存提交或推送。只由 A 归档。
