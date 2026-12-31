# D · 第十三轮交付记录

- STARTED　2026-12-31 16:50:52 北京时间；`docs/agents/round13/README.md` 为 `STATE=RUNNING`，HEAD 与 BASE 均为 `09a5c5c36ce5317851c08452d9aae33f73bfbe0b`；开工前已查 `git status --short`，保留其他线既有修改。范围仅 `plugins/mooc/src/test/java/org/quietcampus/mooc/` 包内新增 `OfflineSubmission.java`、`OfflineSubmissionTest.java` 及必要的 `OfflineReceiptFixture.java`，并写本 REPORT；不改正式插件、POM、公共接口、存储或其他线文件。临时构建和测试输出仅写 `target-round13/D/` 下新运行号。只使用共同合成试卷、离线断网控件、临时输出与内存模拟平台；不连接官网、不读取真实账号、不触发真实外部操作、不调用模型，不派子任务，不切分支、暂存、提交或推送。

- READY　2026-12-31 17:02:52 北京时间；从 STARTED 起约 12 分 00 秒，有效工作约 12 分 00 秒，等待本人 0（按墙钟计，未把并行开发与测试时间相加）。交付前复核 `docs/agents/round13/README.md` 仍为 `STATE=RUNNING`，HEAD 与 BASE 仍为 `09a5c5c36ce5317851c08452d9aae33f73bfbe0b`。首轮 JUnit 测试一次通过；唯一首次失败是临时桥接检查编译时写错了 `ConcurrentModificationException` 的包名，已修正，详见下文。

## 结论与范围

- **D 线测试交付 READY。** 在隔离断网页上完成单选、多选、填空、简答的实际控件回填和读回；提交只进入独立的内存模拟平台，回执只从平台记录查询。固定样例的四题经实际合成浏览器控件回读，得到 **7 个控件值**，其中 **3 个选中选项、2 个非空文本值**；一次模拟提交生成一条平台记录，再由独立查询确认。
- **交付文件：** 仅新增 [OfflineSubmission.java](../../../../plugins/mooc/src/test/java/org/quietcampus/mooc/OfflineSubmission.java)、[OfflineReceiptFixture.java](../../../../plugins/mooc/src/test/java/org/quietcampus/mooc/OfflineReceiptFixture.java)、[OfflineSubmissionTest.java](../../../../plugins/mooc/src/test/java/org/quietcampus/mooc/OfflineSubmissionTest.java) 与本 REPORT。三者都在 `plugins/mooc` 测试包 `org.quietcampus.mooc`，没有改动正式插件、`OfflineForm`、`MoocRehearsal`、POM、公共接口、存储结构或其他线文件。
- **授权的开发依据：** 唯一开关为 `RUNNING`、开工时 HEAD 等于 BASE；开工前已查 `git status --short` 并保留其他线修改。未切分支、暂存、提交、推送或派发任务。结论只覆盖 D 的离线测试边界；真实网站、真实账号、真实提交回执、真实模型、C 的新类和 A 的应用接线均未由本轮验证，保持 `NOT_TESTED`。没有调用模型或任何真实外部操作。

## 实现与调用边界

### OfflineSubmission

- `final class OfflineSubmission implements AutoCloseable`，所需接口为 `OfflineSubmission(Browser, QuizInput.Sheet)`、`ActionOutput.Outcome submit(UUID, QuizDraft) throws InputFailure, InterruptedException`、`Optional<Receipt> lookup(UUID)`、`int submissions()`、`int requests()`、`void close()`，并保留约定的嵌套记录 `Receipt(UUID operation, QuizInput.Target target, UUID requestId, ActionOutput.Outcome outcome)`。
- 构造器只创建一个属于自己的断网副本，复用 `OfflineForm`：空白的 `about:blank`、离线上下文、关闭 JavaScript、禁止下载和服务工作线程、拦截请求，并安装事件观察器。它不接收页面、地址或浏览器上下文参数，不关闭调用方传入的 `Browser`。
- `submit` 先核对 `draft.source()` 等于构造时的 `fresh`，并以 `QuizDraft.Review` 表示未作答的输入一律在写入前拒绝；自动提交不从缺答制造完整提交。随后复用 `MoocRehearsal` 按稳定题目标识和选项标识检查空白表单、逐项写入并核对。写入完成后再次扫描全部实际控件，按实际值重建 `QuizDraft`，要求它和原始草稿完全相等，且页面请求、观察到的 save/submit 事件均为 0，才把这份观察值交给模拟平台。因此平台收到的不是提交方法的草稿副本，而是控件读回后的值。
- 每次写入尝试只使用当前这份断网副本；异常、中断或控件不符不会自动重试。浏览器或控件读回异常被归为固定 `InputFailure(INVALID_DATA)`；页面切换、篡改、换序、缺答、陈旧草稿会在平台派发前停止。调用线程的中断在派发前检查并原样抛出，不伪造结果。
- 平台响应明确为 `CONFIRMED` 或 `REJECTED` 时原样返回；模拟丢响应时，平台已保存记录但 `submit` 返回 `UNKNOWN`。`UNKNOWN` 不会被当作成功，也不触发自动再提交。平台重复冲突（同一操作号、不同内容）以 `IllegalStateException` 拒绝，原记录保持。
- `lookup` 仅从模拟平台记录读取并返回原始身份字段，不读取本地 `QuizDraft`、不调用 `submit`，也不把上次返回值抄成回执。返回的字段不预过滤，调用方必须独立核实操作号、完整目标（含修订和批次）及请求号，再映射到底层任务和动作。`OfflineSubmission` 本身不充当正式 `ActionOutput`，不创建授权、不写操作日志。
- 计数含义：`submissions()` 是本调用端实际送到模拟平台的提交次数（包括已保存但响应丢失的一次）；`requests()` 是此前页面观察到的浏览器文档/网络请求数，和模拟平台提交不是同一计数。另有包内测试入口 `writes()` 与 `readback()`，只用于核对实际控件，不扩展公共协议。`close()` 才关闭本实例的离线上下文；模拟平台记录不会随调用端关闭而消失，故可重建调用端查询。

### OfflineReceiptFixture

- 测试专用内存模拟平台，和调用端对象分开：保存 `Submission(operation, target, requestId, readback, controls)`、平台结果和独立查询计数。`Submission` 要求读回的 `QuizDraft` 与目标、请求号一致并防御性复制控件映射。
- 同一操作号只有一条记录：完全相同的重发返回原结果且不新增记录；同一操作号换了答案、请求号或来源会被拒绝并保留原记录。回执按操作号从平台记录读取，模拟平台不读取浏览器，也不自动重派。
- 测试控制：`plan(...)` 预设 `REJECTED`/`UNKNOWN`，`loseResponse(...)` 只丢下一次响应并保留平台记录，`reset()` 在每个测试前清空平台；`received/records/lookups` 分别记录到达平台的提交、唯一记录和独立查询次数。这些控制都在测试命名空间，不进入正式模块。平台按操作号幂等，不按“相同效果的其他操作号”去重；后者由现有 `ActionJournal` 负责，见临时桥接检查。

## 复现与测试结果

**级别：L2 模块验收（仅 `plugins/mooc` 及必要上游），不是 L3 应用整链、L4 全量或真实平台验收。** 从 BASE 的独立副本开始，只覆盖本线三个测试源文件；共享 `plugins/mooc` 目录未用于构建。副本在 `target-round13/D/run-001/build/`，来源归档为 `run-001/base.zip`。执行命令：

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-25'
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
& .\mvnw.cmd -o -f D:/codes/SilentCampus/target-round13/D/run-001/build/pom.xml `
  -pl plugins/mooc -am test `
  "-Dmaven.repo.local=D:/codes/SilentCampus/.local/m2" `
  "-Dqc.buildDir=target-r13-d" `
  "-Dtest=OfflineSubmissionTest" `
  "-Dsurefire.failIfNoSpecifiedTests=false"
```

- Maven 反应堆仅含 parent、domain、plugin-api、mooc 四个项目；`OfflineSubmissionTest` **8/8 通过，0 失败、0 错误、0 跳过**。测试本身 23.287 秒，Maven 总时间 30.008 秒，入口端到端 32.53 秒，Maven 退出 0。Java 25.0.1、Maven Wrapper 3.9.11、`--release 21`、Playwright 1.55.0、Chrome 159.0.8154.113；Chrome 使用本机已有安装，无浏览器下载。
- 运行证据：`run-001/maven-test.log` 与 `run-001/build/plugins/mooc/target-r13-d/surefire-reports/TEST-org.quietcampus.mooc.OfflineSubmissionTest.xml`；脱敏摘要为 [summary.txt](../../../../target-round13/D/run-001/summary.txt)。

| 用例 | 结果与关键断言 |
| --- | --- |
| `fourAnswersAreReadBackFromControlsAndSubmittedOnce` | PASS：四类控件回填，实际读回 7 个控件值（3 选、2 文），5 次控件写入，1 次模拟提交，1 条平台记录，1 次查询。 |
| `droppedResponseReopensWithLookupOnlyAndNeverResubmits` | PASS：首次 `UNKNOWN`，平台记录已为 `CONFIRMED`；重建调用端后只查询，两次查询得到同一回执；平台仍只有 1 条记录、1 次到达。 |
| `rejectedAndUnknownOutcomesRemainDistinctFromConfirmation` | PASS：平台明确拒绝/未知保留各自类型；无记录的操作查询为空；不冒充确认。 |
| `duplicateOperationKeepsOneRecordAndChangedContentCannotReplaceIt` | PASS：相同操作号重发返回原结果但记录仍 1 条；同操作号改内容被拒，原记录不变。 |
| `receiptIdentityMustMatchOperationTargetAndRequestId` | PASS：查询记录带完整操作号、目标、请求号；错误请求号或另一来源无法通过调用方身份核对，平台记录不被替换。 |
| `staleReorderedOrIncompleteDraftStopsBeforeAnyWriteOrDispatch` | PASS：换来源、修订、批次、题序、选项序、题干以及缺答共 7 种变体，均为 0 控件写入、0 模拟提交、0 页面请求、0 平台记录。 |
| `assignmentTextKeepsReviewedOriginalAndExactLongMultilineReadback` | PASS：作业要求原文复核；1588 字符多行长文本由实际合成浏览器控件 `textarea` 写入并逐字读回；原文变更在写入前拒绝。 |
| `truncatedTextControlIsRejectedBeforeAnyDispatch` | PASS：带长度上限的合成浏览器控件 `textarea` 把 100 字符输入截成 32 字符，既有 `MoocRehearsal` 回读不符并以 `INVALID_DATA` 拒绝；未产生模拟提交。 |

### 独立计数（主场景）

| 项目 | 计数 | 来源 |
| --- | ---: | --- |
| 共同样例题目 | 4 | `FIXTURE.md` 独立构造的 `Sheet` |
| 实际控件值 | 7 | 5 个选项 + 2 个文本 |
| 选中选项 | 3 | q7 的 v1；q2 的 c6、c1 |
| 非空文本值 | 2 | q9 的 `60`；q1 的固定文本 |
| 控件写入 | 5 | 3 次勾选 + 2 次填写 |
| 模拟提交 / 平台记录 | 1 / 1 | `submissions()` 与平台独立计数 |
| 独立回执查询 | 1 | 调用端 `lookup`；平台查询计数 |
| 浏览器网络请求 | 0 | 离线上下文与 `requests()` |
| 真实外部操作 | 0 | 没有访问站点、账号、模型或真实平台 |

丢响应场景的计数为：首次 `submit` 返回 `UNKNOWN`，平台保存 1 条 `CONFIRMED`，送达平台 1 次；首次调用端发送 1 次、平台查询 0 次；关闭后重建调用端，发送 0 次、写入 0 次、浏览器请求 0 次。重建后两次独立查询都读到同一平台回执，平台查询累计 2 次，送达仍为 1。相同操作号的拒绝/未知结果不转成确认；明确拒绝保留 `REJECTED`，未知结果保留 `UNKNOWN`。首轮测试后未改交付源码或测试，也未重跑。

### 作业长文本

作业文本通过测试内独立构造的断网合成浏览器控件 `textarea` 和既有 `MoocRehearsal` 演练，未增加作业公共协议，也未改 `SubmissionPreparation` 或 `AssignmentExchange`。样例要求固定为“用一句话写出匀速直线运动的路程关系。”，答案固定为“路程等于速度乘时间。”；另以 1588 字符（含换行、符号和长尾段）验证写入和实际读回逐字相等，且检查前后要求文本一致。把要求改为“两句话”的独立副本在写入前拒绝，控件仍为空。截断副本把上限设为 32，100 字符输入实际只读回 32 字符，既有排练检查拒绝整次提交，未调用模拟平台。这一演练是 D 的本地证据，不等同于 A 后续的作业整链。

## 与现有 ActionCommands 的接线验证

为了不只停留在“本地成功”，在 `target-round13/D/run-002/` 编译了**不交付**的临时桥接检查 [OfflineActionBridgeCheck.java](../../../../target-round13/D/run-002/bridge-src/org/quietcampus/mooc/OfflineActionBridgeCheck.java)，直接使用从 BASE 副本编译的真实 `ActionCommands` 和 `PluginCatalog`；`TaskStore`、`ActionJournal` 由内存任务仓储、内存操作日志适配，另配可移动测试时钟和一个一次性输出包装。它不依赖 C，不连接现实平台，也不是正式 `PrivateActionJournal`/SQLite 的断电恢复测试。

桥接的 `ActionOutput` 包装只对一个已授权请求调用一次对应的 `OfflineSubmission.submit`，先核对操作号、任务目标、动作和固定草稿；`ActionCommands.ReceiptLookup` 按下列边界把平台回执映射为应用回执：

```java
ActionCommands.ReceiptLookup lookup = operation -> offline.lookup(operation)
        .filter(r -> operation.equals(r.operation()))
        .filter(r -> authorizedTarget.equals(r.target()))
        .filter(r -> draft.requestId().equals(r.requestId()))
        .map(r -> new ActionCommands.Receipt(r.operation(), r.target().item(),
                authorizedAction, r.outcome()));
```

`authorizedTarget`、`authorizedAction` 和 `draft` 必须来自本次授权绑定的任务、条目和请求，不能由回执或模型文字提供。`QuizDraft` 与授权快照仍由现有准备/审批链持有。结果：

- **临时桥接检查 37 项通过，退出 0，15.79 秒。** 依据 [bridge-check.log](../../../../target-round13/D/run-002/bridge-check.log) 与 [summary.txt](../../../../target-round13/D/run-002/summary.txt)。首次编译曾因笔误把 `ConcurrentModificationException` 从 `java.util.concurrent` 导入而失败，保留 [compile-bridge.log](../../../../target-round13/D/run-002/compile-bridge.log)；改为 `java.util` 后重新编译退出 0，最终日志为 [compile-bridge-002.log](../../../../target-round13/D/run-002/compile-bridge-002.log)。这是临时检查源码的编译修正，交付的三个源文件和首轮 JUnit 结果未改。
- **正常提交与同操作重放：** 真实 `ActionCommands` 首次得到 `CONFIRMED`，日志状态 `CONFIRMED`，插件调用 1 次、回执查询 1 次、平台记录 1 条；同一授权再次执行返回原日志项，插件调用与回执查询均不增加；**新操作号、相同目标/动作**被现有操作日志以 `ConcurrentModificationException` 阻止，包装调用 0 次，平台记录仍为 1。`ActionCommands` 是实际应用代码；`ActionJournal` 的持久化后端由内存实现适配。
- **授权失效/撤权/取消：** 过期授权、派发前撤销的授权、授权后任务改为 `CANCELLED` 三种情况均被拒绝；插件调用 0 次、`submit` 0 次、控件写入 0 次、操作日志 0 条、平台记录 0。该结果证明现有 `ActionCommands` 的授权检查与 D 的提交边界相接时不会先写后查；未验证派发后的撤销（现有语义只可核验结果）。
- **丢首次响应后重开：** 首次执行后操作日志保持 `UNKNOWN`，平台记录为 `CONFIRMED`，插件调用 1 次但回执查询 0 次；关闭并重建 `OfflineSubmission` 和新 `ActionCommands` 后，`reconcile` 仅查询 1 次即转为 `CONFIRMED`，重建调用端期间模拟提交 0 次、控件写入 0 次、浏览器请求 0 次；再次 `reconcile` 不再查询。插件全程只调用 1 次，平台送达 1 次、记录 1 条。
- **明确拒绝：** 平台 `REJECTED` 经包装和真实 `ActionCommands` 后仍为 `REJECTED`，平台记录 1 条、回执查询 1 次；再次执行同一授权仍为原拒绝项，不增加插件调用或回执查询。现有 `BackgroundTasks` 对该状态继续走人工处理，`REJECTED` 未被包装成成功。
- 桥接包内还存在一条请求号过滤检查：错误请求号的 `ReceiptLookup` 返回空。真实 `PrivateActionJournal`/SQLite、`BackgroundTasks` 的完整任务状态机和 A 的 UI 接线不在本临时检查内。

## 输入指纹与产物

- BASE：`09a5c5c36ce5317851c08452d9aae33f73bfbe0b`；隔离归档 [base.zip](../../../../target-round13/D/run-001/base.zip) SHA-256 `65C7CCA22AC9B6A6F1385808F02B04B2DB6FAFAF00E9B5518CCA994B80BC8744`（1,196,192 字节）。归档由 BASE 的根/模块 POM、源码、Maven Wrapper 等必要输入生成；只覆盖了本线三个新测试文件。
- [OfflineReceiptFixture.java](../../../../plugins/mooc/src/test/java/org/quietcampus/mooc/OfflineReceiptFixture.java)：SHA-256 `72B4B020F8E1FD60FEA43FF73672919467A2618C2177D68A425EBAE2F5931106`；git blob `e299ea3b4a67d7c8559dae32fcb208b5db10e77f`；6086 字节。
- [OfflineSubmission.java](../../../../plugins/mooc/src/test/java/org/quietcampus/mooc/OfflineSubmission.java)：SHA-256 `886F27154AC7E54F2766C2DE9E822AB1D3722A82232CDB495A514A2005ED79AC`；git blob `e9cf8c5aab9747e0913a4a63cc43141fd8e51b37`；7956 字节。
- [OfflineSubmissionTest.java](../../../../plugins/mooc/src/test/java/org/quietcampus/mooc/OfflineSubmissionTest.java)：SHA-256 `C3016B2E6DDF74FB53A670418F35CA5DAD1B462A85494518A4E5CA86F4A0F131`；git blob `4b4518941a2dbfcf69fc1dd3603ef17f3370d841`；23228 字节。
- 构建副本中上述三个文件与共享工作树 SHA-256 相同；主测试日志 `run-001/maven-test.log` SHA-256 `ACD0ECE1D797375EF9B528E57A4491DB8C43F48CE21D5E337746B0B6B2B7BD24`。摘要：[JUnit 摘要](../../../../target-round13/D/run-001/summary.txt) SHA-256 `8C7557DCC8AC411E7F7845058A176F4EA504D70FD29FD7BB44A618FF8B0FEE02`，[桥接摘要](../../../../target-round13/D/run-002/summary.txt) SHA-256 `C156BB9CD6D8313F9B24C86B7B0E89C3A1EB4791D9F804B4A07F53458A8EBEF0`。
- 临时桥接输入 [OfflineActionBridgeCheck.java](../../../../target-round13/D/run-002/bridge-src/org/quietcampus/mooc/OfflineActionBridgeCheck.java) SHA-256 `2F8BC9AC0C5BA85EFCE53A8F63108766C3429E6A96DFF2D22ABDD5C70B5BAE83`；结果日志 `bridge-check.log` SHA-256 `46EC81909DFD9716007A04478AAFF52B1A8279FC3084E80341CCCB70BFAD0EF4`。上述临时输入与日志不是交付源文件，未进入 Git。

## 限制、首次失败与最小后续动作

- **未证项：** 未连接官网或任何真实站点，未读真实账号/页面/通知/提交记录，未调用模型，未做真实写入或真实回执，未签发/安装权限；未运行全量、L3 应用整链或 L4。真实平台是否接受这种回填、回执字段或操作号策略，需要后续独立授权和现场证据；本报告不计那些为通过。
- **持久化边界：** 模拟平台和桥接的日志/任务仓储是内存替身。D 验证了“关闭调用端、重建浏览器副本后凭同一模拟平台查询”，以及“用同一操作日志重建 ActionCommands 后只查询”；没有验证物理断电、SQLite 事务、`PrivateActionJournal` 持久性或真实进程崩溃恢复。那些既有实现未被本线改动，也不能由本次内存演练顶替。
- **接线边界：** `OfflineSubmission` 位于测试范围、包内可见，不是正式插件；临时桥接也不交付。A 集成时要在独立副本中让包装核对 `Request` 的操作号、任务目标和动作，按当前授权请求绑定修订/批次/请求号，再把核实后的回执交给真实 `ActionCommands`/`BackgroundTasks`；不能把 `lookup` 的原始命中直接当作成功。作业文本的本地演练不新增作业协议，真实作业仍走现有 `AssignmentExchange`/`SubmissionPreparation`。
- **建议的最小后续动作：** A 在其隔离集成副本中接入 C 的合成 `Sheet`/固定回复，经现有材料转换、严格解码和源复核得到 `QuizDraft`，交给本线 `OfflineSubmission`；保留现有授权、`ActionJournal`、`BackgroundTasks` 的防重和任务状态机，不嵌入模型、不让正式插件执行写操作。若后续获得新的真实平台许可，再从“实际页面校验 → 回填 → 读回 → 单次受控提交 → 独立回执”的独立只读/受控步骤逐段验证；没有许可则保持离线结论。
- **当前收口：** D 线内无需新增公共接口、POM、模型或权限；没有自动重试、无法确认当成功或真实提交等未解决代码缺陷。真实接入的待验项由 A/B 按本轮登记决定，不阻塞本线交付。

## 释放与停写

运行器在测试结束后退出 0；所有 `OfflineSubmission` 的浏览器上下文由 try-with-resources 关闭，`Playwright` 驱动和 Chrome 进程在测试/桥接 JVM 退出时关闭。本线没有安装包、下载、权限、真实账号、后台服务或需保留的进程；仅保留 `target-round13/D/` 下归档、隔离构建、日志、Surefire 报告和摘要供复核。没有开始任何调查性或真实站点任务，没有可释放的实站专用配置。开始与结束的工作树中，其他线的既有改动保持不变；本线新增为上述三个测试源文件和本 REPORT（均未提交）。报告写入后立即停止写入，停写时间 **2026-12-31 17:02:52 北京时间**；随后只做只读复核并向用户交接。
