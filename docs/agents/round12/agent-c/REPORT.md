# C · 第十二轮交付记录

- STARTED　2026-12-31 15:50（北京时间）。唯一开关 `STATE=RUNNING`，`BASE=HEAD=8b1b64c75f5607e4ae1a660684b61f89b6dbe29a`。仅新增 `app/src/main/java/org/quietcampus/app/BackgroundSolver.java`、`app/src/test/java/org/quietcampus/app/BackgroundSolverTest.java` 与本 REPORT；临时产物放 `target-round12/C/` 新目录。仅合成数据与注入替身，不调用真实模型/DeepSeekTransport、不用密钥、真实题面或个人库；不修改现有源码、公共协议、POM、构建工具或其他线；不在共享 app 目录构建。

## 交付 · READY · 2026-12-31 15:59（北京时间）

- **状态：** **READY**。开始 15:50、结束 15:59，连续执行、无等待；终检后停写。Maven/JDK 子进程均已退出，无后台作业；未释放或修改任何外部资源，未安装软件、联网、调用模型或产生费用。
- **范围：** `BASE=HEAD=8b1b64c75f5607e4ae1a660684b61f89b6dbe29a` 全程未变。新增（允许路径）：[BackgroundSolver.java](../../../../app/src/main/java/org/quietcampus/app/BackgroundSolver.java)、[BackgroundSolverTest.java](../../../../app/src/test/java/org/quietcampus/app/BackgroundSolverTest.java)、本 REPORT。删除项：无。未修改 `DeepSeekStudy`、`SubmissionPreparation`、`BackgroundTasks`、`DelegationStore`、公共接口、POM、构建工具、其他线或他人已有改动；未切分支、暂存、提交或推送。构建/证据产物在忽略目录 [target-round12/C/run-001](../../../../target-round12/C/run-001/)，不提交。
- **输入与摘要：** 新增文件实现 `BackgroundSolver implements SubmissionPreparation.Solver`，嵌套 `Transport.complete(String model, String instruction, String markdown)`，构造注入传输，`answer` 为 public；固定模型名 `deepseek-flash`。源码 SHA-256 `12BE6CC5D93C306DF93B7B4FA4D69C8A2EA883BF7DA145902B6F247A1BAC79EF`（git blob `cc1b77660b34e77910480f5c8a7d6995d43c670a`）；测试 SHA-256 `CC9F1245607C7316B5B0EFEF60D997FC1EE36D03823D652D9A328A8A07D6E9A3`（blob `fd26d23749b20bb52c8781f1c4a04a17370fa41f`）。隔离副本内两文件哈希与工作区一致。环境：Windows、PowerShell、Maven Wrapper Apache Maven 3.9.11（既有缓存，`-o` 离线）、JDK 25.0.1（编译目标 `--release 21`）、既有 `.local/m2`（Gson 2.12.1、JUnit Jupiter 5.12.2）。
- **隔离构建与复现：** 从 BASE 用 `git archive --format=zip` 导出根 `pom.xml`、各模块 `pom.xml` 与 `src`、`examples/campus-extension/src/main`、`mvnw`/`mvnw.cmd`、`.mvn`（共 495 个跟踪文件）到 `target-round12/C/run-001/tree`，只覆盖本线两个新文件；未在共享 app 目录构建。复现命令如下（原命令日志：[maven-test.log](../../../../target-round12/C/run-001/maven-test.log)）：

```powershell
& D:\codes\SilentCampus\mvnw.cmd -o -f D:\codes\SilentCampus\target-round12\C\run-001\tree\pom.xml `
  -pl app -am test -Dmaven.repo.local=D:\codes\SilentCampus\.local\m2 `
  -Dqc.buildDir=target-r12-C -Dtest=BackgroundSolverTest -Dsurefire.failIfNoSpecifiedTests=false
```

- **测试证据：L2 定向。** 隔离副本编译 `app` 及必需上游模块（`-pl app -am`），仅运行新增 `BackgroundSolverTest`，不跑全模块套件、历史 Lane、`-Delivery` 或 L3/L4。最终 **15 项全部通过**（`Tests run: 15, Failures: 0, Errors: 0, Skipped: 0`，测试耗时 0.417s）；第二次 Maven 总耗时 3.313s、外层实测 5,851.3ms。测试报告：[surefire txt](../../../../target-round12/C/run-001/tree/app/target-r12-C/surefire-reports/org.quietcampus.app.BackgroundSolverTest.txt)。覆盖：
  - **外层回包（C121）**：模型/系统指令/Markdown 分开且原样传递，完整回复正文原样返回（不裁剪、不猜答案）；13 类非法/不完整外层字节（null、截断 JSON、缺 usage、error 字段、多 choice、空/空白/缺 content、`finish_reason=length`/null、非法 UTF-8、尾随数据、超 256 KiB）均抛固定文案 `Invalid model reply` 的 `IllegalArgumentException`、无原因链且只调用传输 1 次；传输运行时异常同样不泄露内容；调用前已中断不发请求，传输抛中断原样上抛且不重试，传输返回前发生中断不返回答案。传输拦截确认未调用 `DeepSeekTransport`。
  - **小测与作业接线（C122）**：用受控替身 + `PracticeCampus` + 既有解码器/审核逻辑。小测校验原题 `speed`/`time`、选项 ID `distance-5`/`distance-6`、`requestId`、目标条目/修订/`attemptId=exercise-1`，选择 `B` 被映射为 `distance-6`、填空为 `time`/`60`，经 `PracticeCampus.execute` 读回 `CONFIRMED`；作业校验既有 `AssignmentExchange.Result` 的标题、正文、空警告及 `needsReview=false`，经 `PracticeCampus.execute` 读回 `CONFIRMED`。需确认时（小测 `Q2.review=true`、作业 `warnings` 非空且 `needsReview=true`）均在交付给 Port 前返回 `null`；缺图 HTML 材料在调用模型前停止（传输调用 0）；错误请求号、缺题、代码围栏包裹的 JSON 被现有 `QuizExchange` 拒绝为 `Invalid quiz reply`，警告标记不自洽被现有 `AssignmentExchange.Rejected(INCOMPLETE)` 拒绝；超过平台单字段 4096 字符的作业正文由 `PracticeCampus` 读回判定 `REJECTED`；将新快照选项顺序反转后，复用旧 `QuizExchange` 抛 `ConcurrentModificationException("Quiz changed")`。
  - **合成中文理工题（C122）**：本地练习小测使用含多行 Markdown、符号公式与多选项的合成题（选项 `2 m/s`/`6 m/s`/`9 m/s`、`2 × 3`/`√36` 等及填空），经 `QuizExchange.practice` 得到 `C`/`AB`/`14`；作业使用多行含公式要求与含 `F/m`、`v=at`、`½at²` 的多行正文，经 `AssignmentExchange` 得到完整结构化结果。全部为合成数据，未接触真实题面、账号、密钥或个人库。
- **首次失败及修复：** 首次隔离构建退出 1，15 项中 2 项为**测试期望错误**（生产代码未失败、未修改）：① `changedOptionOrderInvalidatesTheQuizSnapshot` 原断言 `IllegalArgumentException`，实际现有 `QuizExchange.reply` 在快照不匹配时直接抛 `ConcurrentModificationException("Quiz changed")`；已按既有行为修正测试期望。② `syntheticMultilineFormulaAssignmentRoundTripsThroughExistingDecoder` 把回复正文公式 `a = F/m` 误断言在请求 Markdown 上；已改为检查题干公式 `F = 6 N`，正文公式仍由 `decoded.body()` 断言。首次失败日志与首次运行环境保留在 [maven-test-first-failure.log](../../../../target-round12/C/run-001/maven-test-first-failure.log)；修正只改测试文件，增量重跑后 15/15 通过。另一次重试因 PowerShell 把 Maven/JDK 25 的原生 stderr 警告当作终止错误而未得到测试结果，改为继续捕获 stderr 后成功；不是测试失败。
- **C123 合成响应构造例：** `BackgroundSolverTest` 提供包内可直接调用的静态 `envelope(String content)` 与 `envelope(String content, String finishReason)`（完整实现见测试文件），用于构造严格 usage、单个 `finish_reason=stop` 的合成外层回包；A 可在同包集成测试中采用：

```java
BackgroundSolver solver = new BackgroundSolver((model, instruction, markdown) ->
        BackgroundSolverTest.envelope(AutomationPractice.answer(instruction, markdown)));
```

  其中 `AutomationPractice.answer` 是现有合成夹具，不含真实模型、网络或密钥。**结构 vs 答案：** 外层用例只证明回包完整、大小/结束原因与错误映射；业务解码/审核用例只证明严格 JSON 形状、`requestId`/批次/原题与选项 ID 绑定、作业正文/警告/待审标记及拒绝路径，不证明模型答对。合成已知值测试能核对夹具答案是否按预期携带（`F=6N,m=2kg,t=3s → v=9m/s`；`v₀=2,a=3,t=4 → v=14m/s`；作业 `s=vt=12m`），但传输是硬编码替身；错误但结构有效的选项仍会被现有解码器接受，真实模型正确率完全未验。模型调用与费用均为零。
- **交接观察（交给 A，不改其他文件）：** 旧快照/选项变序会在 `QuizExchange.reply` 直接抛 `ConcurrentModificationException`（不是 `IllegalArgumentException`），`SubmissionPreparation.stage` 会原样上抛；现有 `BackgroundTasks` 的 `RuntimeException` 回退路径可接住，但 A 的集成测试不要假定所有业务拒绝都是 IAE。`AssignmentExchange` 的警告/待审标记不一致会抛 `Rejected(INCOMPLETE)`；`BackgroundSolver` 只负责外层，不能把这些转换掉。
- **判断与未验：** 本线交付的是可注入、单次请求、无重试、不带凭据的 `BackgroundSolver` 与受控测试；A 可据此接入准备边界。尚未验证：A 的实际组装/`Round12IntegrationTest`、D 的调度/重启、全 app 模块回归、真实模型或 `DeepSeekTransport`、网络/密钥、真实题面与答案正确性、UI/真实平台写入。**最早未证环节：** A 的集成装配与随后任何真实模型路径；本轮无遗留失败。**下一项最小动作：** A 在集成副本覆盖本线两个文件，复用上述合成传输构造例完成其受控集成路径（无需真实模型）；本线停写。
