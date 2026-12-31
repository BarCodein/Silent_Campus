# 第十二轮分工与接口

## 独占写入范围

路径相对仓库根。app 包指 app/src/main/java/org/quietcampus/app/，测试同名包在 src/test/java 下。另可写各自 agent-x/REPORT.md。原有差异只读。根规范、POM、公共契约、core、存储、构建工具和其他插件冻结。交叉需求在报告中记最小调用例，保持现有签名。

| 线 | 允许改动 |
|---|---|
| A | app 包 CourseConnectorHost、CourseSources、LiveCoursePort、PersonalHost、WorkspaceApplication、AutomationPractice，新增 PracticeDelegation、Round12IntegrationTest 及相应宿主测试。desktop 中 WorkspaceHost、WorkspaceView、WorkspaceTools 及新增 PracticeDelegationPanel 和对应测试。只做既有来源展示和离线名单配置。管理本轮入口及验收 |
| B | plugins/mooc/src/ 下相关解析、接入和测试源，不写 app |
| C | 仅 app 包新增 BackgroundSolver.java、BackgroundSolverTest.java（测试目录），不改 DeepSeekStudy 或 SubmissionPreparation |
| D | 仅 app 包新增 AutomationBatch.java、AutomationBatchTest.java（测试目录），不改 BackgroundTasks 或 DelegationStore |
| E | tools/p0/handwriting-r12/ 下自有复现脚本与说明、docs/research/handwriting-r12.md。第三方程序、权重、图片和报告产物留在忽略目录 |

## 固定调用边界

A 的桌面设置传递还涉及 WorkspaceServices、WorkspaceWindow，限注入可选的离线名单服务，不改变其他服务的语义。PracticeCampus 仅为跨次打开的演示增加稳定、不受两分钟命令行样例截止限制的构造，保留原用法。

- A ↔ B 沿用 [CourseConnector](../../../plugin-api/src/main/java/org/quietcampus/api/CourseConnector.java) 的 match、open、Session.pull 和关闭语义。A 负责 find → 本人确认 → confirm → 同步及快照。B 负责本人、同课同期开课依据、稳定键、状态与游标。沿用已有条目类型和错误，不传页面、身份凭据或浏览器对象。真实入口证据不足时只做限次辅助核对，不把测试类接入生产。
- A ↔ C 同包 final class BackgroundSolver implements SubmissionPreparation.Solver。嵌套函数式接口 Transport 的方法为 byte[] complete(String model, String instruction, String markdown) throws InterruptedException。构造 BackgroundSolver(Transport transport)。实现 public String answer(String instruction, String markdown) throws InterruptedException。返回值为模型回复中的严格 JSON 正文。外层回包错误抛无敏感内容的 IllegalArgumentException，中断上抛。业务解码仍归 [SubmissionPreparation](../../../app/src/main/java/org/quietcampus/app/SubmissionPreparation.java)。仅注入合成传输，不读取密钥。
- A ↔ D 同包 final class AutomationBatch。嵌套 record Work(TaskStore.Snapshot expected, RawItem item) 及 record Outcome(ItemKey key, BackgroundTasks.Decision decision)。构造 AutomationBatch(BackgroundTasks queue)。CompletionStage<List<Outcome>> run(List<Work> work) 保持首次出现次序，每个完整键一个结果。queue 由 A 持有和关闭。现有 MANUAL、CHECK_PLATFORM、COMPLETED 和 newReport 保持原义，未知结果不映射成功。C、D 通过现有 Prepare 接口解耦，不相互引用。
- A 组装 PracticeCampus、SubmissionPreparation、C、BackgroundTasks 与 D。使用已存在的 DelegationStore.allow/revoke 与完整身份，在离线库设置时限，不把示例 localId 用于跨来源授权。C、D 缺席时分别用现有 answer 替身或逐项 submit 验证 A，最后接实物。E 无运行时接口，禁止向正式产品引入模型依赖。

## 构建隔离与交付

1. 开始和交付检查 git status --short 与 git rev-parse HEAD。各线只读本线任务、必要契约、筛选过的研究与公开资料，不看其他聊天或私人目录。产物在 target-round12/线名/新运行号，禁清空旧目录。禁止切分支、暂存、提交、推送及派生其他任务。仅 A 在分线停写并复核后按路径本地提交，排除原有改动与产物。
2. A、C、D 各在本线独立目录从 BASE 用 git archive 取根 pom.xml、各 Maven 模块的 pom.xml 和 src、examples/campus-extension/src/main 及必要构建脚本，排除真实配置。只覆盖本线源和测试，增量复用同一副本。用仓库根的 mvnw.cmd -o -f <副本>/pom.xml -pl app -am test，指定已有 .local/m2 为 maven.repo.local、唯一 qc.buildDir=target-r12-线名、-Dtest=选定测试类 和 -Dsurefire.failIfNoSpecifiedTests=false，检查目标用例确实执行。禁止在共享 app/target-app 并发构建。B 独用 tools/dev.ps1 test -Module plugins/mooc -Offline。A 最后只在集成副本覆盖停写的 A–D 实际源码，接入测试按需启用 -Pcourse-web，勿用旧 HEAD 代替待验插件。
3. REPORT.md 先写 STARTED、BASE、北京时间和范围。交付一次写 READY / PARTIAL / BLOCKED、实际起止、停写及释放、变更清单、源码与重要输入摘要、复现命令、证据级别、耗时、产物位置、失败原因和最小后续动作。检查未跟踪文件、UTF-8、隐私、git diff --check 和新文件内容。禁止保存真实页面、链接参数、正文、身份、凭据或个人字迹。公开项目来源按许可列明。
4. A 复核指纹、环境和覆盖。仅对可复现的缺陷或关键缺证退回，普通进度无需多方传话。全线停写置 PAUSED，审定后归档 CLOSED。E 若跨轮，先冻结阶段交付，续做另行登记。
