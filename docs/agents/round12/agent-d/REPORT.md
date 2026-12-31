# D · 第十二轮交付记录

- STARTED　2026-12-31 15:50:30 北京时间；`docs/agents/round12/README.md` 为 `STATE=RUNNING`，HEAD 与 BASE 均为 `8b1b64c75f5607e4ae1a660684b61f89b6dbe29a`；启动前检查 `git status --short` 并保留原有修改。范围仅 `app/src/main/java/org/quietcampus/app/AutomationBatch.java`、`app/src/test/java/org/quietcampus/app/AutomationBatchTest.java` 与本 REPORT；临时产物仅写 `target-round12/D/` 下新建目录，从 BASE 建独立构建副本，不在共享 app 目录构建。只使用 DEMO、合成数据、临时库和现有 `BackgroundTasks`/`DelegationStore`/回执语义；不接触真实平台、账号、凭据或私人资料，不改既有执行逻辑，不派子任务，不切分支、暂存、提交或推送。

- READY　2026-12-31 16:00:22 北京时间；从 STARTED 起约 9 分 52 秒，有效工作约 9 分 52 秒，等待 0。最终复核时 `docs/agents/round12/README.md` 仍为 `STATE=RUNNING`，HEAD 与 BASE 仍为 `8b1b64c75f5607e4ae1a660684b61f89b6dbe29a`。首次测试即通过，无失败用例、无退修重跑。

## 交付范围

- 只新增 [AutomationBatch.java](../../../../app/src/main/java/org/quietcampus/app/AutomationBatch.java)、[AutomationBatchTest.java](../../../../app/src/test/java/org/quietcampus/app/AutomationBatchTest.java) 和本 REPORT。未改 `BackgroundTasks`、`DelegationStore`、已有执行逻辑、POM、公共接口、其他线文件或旧轮目录；未切分支、暂存、提交、推送、派发子任务或调用外部模型。临时构建/测试输出只在 `target-round12/D/`。
- 工作从 BASE 的独立副本开始：`target-round12/D/build-8b1b64c/` 由 `git archive HEAD` 选根/模块 `pom.xml` 与 `src`、`.mvn`、`mvnw*`、`examples/campus-extension/src/main` 得到，仅覆盖本线两个新文件；共享 `app` 目录未构建。归档在 `target-round12/D/base-8b1b64c.zip`。测试只用 DEMO、合成 `batch.test` 受控替身、`PracticeCampus`、临时加密 `PrivateWorkspace` 和模拟回执，没有 `LIVE`、真实账号、真实模型、真实平台或私人数据。

## 实现与契约

`AutomationBatch` 是 `org.quietcampus.app` 包内的 `final class`，签名经编译后 `javap` 核对为：

- `AutomationBatch(BackgroundTasks)`
- `CompletionStage<List<Outcome>> run(List<Work>)`
- `record Work(TaskStore.Snapshot expected, RawItem item)`（构造时拒绝 null 字段）
- `record Outcome(ItemKey key, BackgroundTasks.Decision decision)`（保留原始 `Decision`，不改 `newReport`）

行为：

1. **不可变快照/校验。** `run` 先在调用线程 `List.copyOf` 快照整个输入，不保留调用方的可变列表。它以完整 `ItemKey`（来源插件、账号、范围、localId）归并：完全相同的 `Work` 只保留首次并只调用队列一次；同键但 `expected`、任务快照版本或 `RawItem` 内容有任何不同的条目在创建执行器、调用任何 `queue.submit` 之前抛出 `IllegalArgumentException`，不会取第一项。null 列表/条目同步拒绝。
2. **调用现有队列。** 每条唯一工作通过一次 `BackgroundTasks.submit(expected, item)` 派发。`AutomationBatch` 不存储任务、不读插件、不写数据库、不新建持久化格式，也不产生或重发操作号；回执、准备、防重、完成状态、报告和恢复全部仍由现有 `BackgroundTasks`/`DelegationStore`/`PrivateWorkspace` 逻辑负责。
3. **有界、公平并发。** 单次 `run` 固定最多 `MAX_IN_FLIGHT=4` 个在途队列提交；输入中的来源按首次出现顺序轮流取下一个条目派发（每个来源内保持原输入次序），避免一个慢来源在批量前段占满所有工作线程。每次 `run` 的 4 个执行器线程为 daemon，全部任务结束后关闭；调用线程只做内存快照与启动，不等待队列结果，也不要求 JavaFX 线程阻塞。
4. **顺序与错误。** 返回的 `Outcome` 列表按每个完整键第一次出现的顺序排列，长度等于去重后的完整键数；结果只携带原始 `Decision`。队列执行异常使返回的 stage 异常完成，不映射成 MANUAL/CHECK/成功，也不自动重试或重新 submit。非法输入/冲突是 `run` 同步抛出的 `IllegalArgumentException`（null 为 `NullPointerException`）；有效输入后队列关闭等执行错误通过 stage 传播。

调用示例：

```java
var batch = new AutomationBatch(queue);
CompletionStage<List<AutomationBatch.Outcome>> pending = batch.run(List.of(
        new AutomationBatch.Work(openSnapshot1, item1),
        new AutomationBatch.Work(openSnapshot2, item2)));
pending.whenComplete((outcomes, failure) -> {
    // 在完成回调/后台处理，不在 JavaFX 线程等待。
    // outcomes 保持首次出现顺序；outcome.decision() 原样交给 A 的提醒/处理逻辑。
});
```

`queue` 仍由 A 创建、持有和关闭；`AutomationBatch` 没有额外的 `close`，也没有任何后台驻留线程。

## 隔离构建与验证

**级别：L2（受影响模块与直接相关回归），非 L4 全工程验收。** 从 BASE 独立副本执行，根 Maven Wrapper、离线仓、唯一 `qc.buildDir`：

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-25'
& .\mvnw.cmd -o -f D:/codes/SilentCampus/target-round12/D/build-8b1b64c/pom.xml `
  -pl app -am test `
  "-Dmaven.repo.local=D:/codes/SilentCampus/.local/m2" `
  "-Dqc.buildDir=target-r12-d" `
  "-Dtest=AutomationBatchTest,BackgroundTasksTest,AutomationPracticeTest" `
  "-Dsurefire.failIfNoSpecifiedTests=false"
```

结果：Maven 退出 0，入口端到端 **22.56 秒**（Maven 报告总时间 20.216 秒），首次即通过，无失败/错误/跳过，之后未改源码重跑。测试结果：

| 测试类 | 通过/总数（失败/错误/跳过） | 耗时 |
| --- | --- | --- |
| `AutomationBatchTest`（新增） | 7/7（0/0/0） | 1.788 秒 |
| `AutomationPracticeTest`（既有） | 3/3（0/0/0） | 0.777 秒 |
| `BackgroundTasksTest`（既有） | 14/14（0/0/0） | 1.077 秒 |
| 合计 | **24/24（0/0/0）** | 3.642 秒（测试本身） |

编译/测试环境：OpenJDK 25.0.1、Maven Wrapper 3.9.11、`--release 21`、PowerShell 调用 `.cmd`。构建反应堆含 parent、app 及其 9 个上游模块，共 11 个 Maven 项目；源码编译到副本的 `target-r12-d`；仅执行上表三类测试，不运行历史 Lane、没有 `-Delivery` 或全工程 clean verify。日志中的内部 API 警告来自基线 `StudyBudget`，本线两个文件无编译错误。Surefire 报告在 `target-round12/D/build-8b1b64c/app/target-r12-d/surefire-reports/`，原始日志在 `target-round12/D/run-001/maven-test.log`，脱敏摘要为 [`target-round12/D/run-001/summary.txt`](../../../../target-round12/D/run-001/summary.txt)。

### 新增测试覆盖

- `existingPracticeAnswerRunsThroughBatchAndReplayReportsNothingNew`：真实 `PracticeCampus` + `SubmissionPreparation` + `AutomationPractice.answer` 走一个批次（`manual`、`quiz`、`assignment`，并带一个重复 `quiz`）；首次结果为 `MANUAL`、`COMPLETED`(newReport=true)、`COMPLETED`(newReport=true)，去重后 3 个输出，确认 2 次；关库重开后原批次全部按原顺序返回，无新报告、无新读取、确认仍为 2 次。
- `mixedBatchReportsOnceAndUnknownReceiptIsOnlyReconciledAfterReopen`：两条来源 `alpha`/`beta` 的 4 个条目：HUMAN 手工项、自动成功、插件明确 REJECTED、插件 UNKNOWN；验证完整 Decision 保持、关库重开、迟到回执只核验不重发与报告一次（计数见下表）。
- `duplicateCollapseAndConflictsAreRejectedBeforeAnyDispatch`：空清单、null 列表/条目；同键不同 `Snapshot` 版本、同键不同 `RawItem` 版本均在派发前抛 `IllegalArgumentException`，此时 prepare/dispatch 均为 0；完全相同/等值的重复 Work 只产生 2 个结果并只 prepare/dispatch 2 次，保持 `[other,item]` 首现顺序。
- `runDoesNotWaitAndSnapshotsInputWithoutMergingEqualLocalIdsAcrossSources`：两个不同来源使用相同 localId `same`，结果保持 `[beta,alpha]` 且为 2 条；调用后立即 `input.clear()` 不影响结果；prepare 阻塞时 `run` 已返回且 stage 未完成，证明不等待且快照独立。
- `slowSourceDoesNotDelayOtherSourceAndInFlightWorkIsBounded`：输入前 6 个 `alpha` 条目、最后 1 个 `beta` 条目；所有 alpha prepare 被栅栏阻塞时，beta 条目已完成派发；释放后顺序仍为 `[a1..a6,b1]`，7 项全完成，测试的并发峰值不超过 `MAX_IN_FLIGHT=4`。
- `concurrentBatchRunsShareQueueProtectionAndReportOnlyOnce`：对同一实例/队列并发启动两个包含同一完整键的批次；两者最终均 `COMPLETED`，但只有一次 prepare、一次派发、一次回执查询、一次 newReport。
- `closedQueueFailsTheStageWithoutInventingAnOutcome`：关闭队列后提交有效批次，返回 stage 异常完成（`ExecutionException`），prepare/dispatch 为 0，未产生伪造 Decision/成功结果，不重试。

### 批量计数（混合名单、明确失败、未知回执与重开）

受控替身场景为 `[manual(HUMAN), success(AGENT_CANDIDATE), failure(REJECTED), unknown(UNKNOWN)]`；`prepare` 是测试在 `BackgroundTasks.Prepare.stage` 处计数，`dispatch` 是模拟插件 `execute` 次数，`receiptLookup` 是 `ActionCommands.ReceiptLookup` 查询次数，`newReport` 只数原始 `decision.newReport()==true`。这些数值由 `AutomationBatchTest` 逐项断言，不是估算。

| 阶段 | MANUAL | COMPLETED | CHECK_PLATFORM | prepare | dispatch | receiptLookup | newReport |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 重启前首次批次 | 2（手工+HUMAN + REJECTED） | 1 | 1（UNKNOWN） | 3 | 3 | 2 | 1 |
| 关库重开，未决回执仍缺失 | 2 | 1 | 1 | 0 | 0 | 1 | 0 |
| 提供匹配回执后重放 | 2 | 2 | 0 | 0 | 0 | 1 | 1 |
| 再次重放（已完成） | 2 | 2 | 0 | 0 | 0 | 0 | 0 |

补充分类：首次明确失败项的日志状态断言为 `REJECTED`，未知项为 `UNKNOWN`，成功项任务状态为 `COMPLETED`，未知项任务初次保持 `OPEN`；提供匹配回执后未知项任务变 `COMPLETED`、报告恰好一次。初始成功/失败各调用一次回执查询（2 次）；UNKNOWN 由插件直接返回，不调用 `verify`，所以初始不计查询。整个重启前后总派发仍为 3（其中成功完成 2，明确失败 1），没有任何成功/未知条目被自动重发。真实 `AutomationPractice` 批次另行验证：输出 3 条，`MANUAL` 1、`COMPLETED` 2、`CHECK_PLATFORM` 0，`newReport` 首次 2 次、重开重放 0 次。

## 输入指纹与产物

- BASE：`8b1b64c75f5607e4ae1a660684b61f89b6dbe29a`（根/模块 POM、src 等输入均由该提交的独立归档提供）
- `AutomationBatch.java`：SHA-256 `96FE3527D2127B9417B94E5320CCA9DCEAA00ADAFFB39D5339C44E1E79D288C9`；git blob `b436378ed6f9307b5b84a32c022bbedb91371085`；5363 字节。
- `AutomationBatchTest.java`：SHA-256 `BE658EC1AE458CEB51916F9FEA2537138FF3017955FCA7134CDBF6BF8E5DF665`；git blob `60539f65eb09e85e4ba5f1ddceb6fd470978241a`；28050 字节。
- 隔离归档 `target-round12/D/base-8b1b64c.zip`：SHA-256 `1DF6FC82C7365BEA9DF8FCF5F2D68EB659D7334FC7E4DBF3D65D8DC6DE25B7FA`。
- 证据产物：`target-round12/D/run-001/summary.txt`（脱敏测试/计数摘要，1732 字节）、`target-round12/D/run-001/maven-test.log`（原始 Maven 输出）、`target-round12/D/build-8b1b64c/`（隔离源码、编译类和 surefire XML）；共享工作树中的源码与副本内两文件哈希相同。

## 未证项、限制与最小后续动作

- 未做 A 的整链集成：本轮只在 BASE 上覆盖本线两个新文件，没有 A 尚未交付的名单面板/集成代码，也没有 C 的新类、真实模型、真实平台或真实回执。A 集成时仍需按契约调用 `AutomationBatch`，并自行拥有/关闭 `BackgroundTasks`。没有运行 L4 全工程、窗口、L3 集成或实际客户端；24 个受影响测试足以证明本线实现及即有关键回归，不证明 A 的新 UI 接线。
- 并发上限是**单次 `run` 最多 4 个在途队列提交**；同时发起多个 `run` 调用的总并发由宿主调用次数控制，但每个调用的阶段仍有界，跨 run 的同键防重由既有 `BackgroundTasks` gate/`DelegationStore` 负责。慢来源公平只在本批范围内保证；没有引入全局批调度器、持久化队列或新的重试策略。
- `run` 的冲突校验是同步 `IllegalArgumentException`；如果 A 希望在完成回调里统一处理，应在调用 `run` 处捕获该同步异常，并处理队列关闭等异常完成 stage。A 不应在 JavaFX 线程对 stage 调用阻塞 `get/join`，应用完成回调推进后续。
- 未做真实断电/崩溃；测试的“关库重开”是用同一加密文件和同一模拟回执的内存替身关闭 `PrivateWorkspace`/队列后再打开的受控重启模拟，不是 Windows 物理崩溃或真实平台持久性证明。未做全工程性能或压力基准；`MAX_IN_FLIGHT=4` 是保守常量而非性能测量结论。
- 最小后续动作：A 在集成副本接入两个文件，按统一比较/提醒逻辑使用 `Outcome.key()`、`Outcome.decision().result()` 和 `newReport()`，对 `run` 传入每项当前完整 `expected` 快照与 `RawItem`；若集成出现与批次/快照/异常语义不符的失败，保留首个失败并按 `AutomationBatchTest` 的最短场景复现。无需改动既有 `BackgroundTasks`/`DelegationStore`。

## 释放与停写

本线没有常驻服务、后台任务、监听器、安装包、权限或真实账号需要释放；测试的工作区/队列由 try-with-resources 关闭，队列工作线程随 `close` 停止，本线批次执行器在任务结束后 `shutdown`，Maven/Surefire 已退出 0。保留 `target-round12/D/` 下隔离副本、日志、测试报告和摘要以便 A 复核，不清空/覆盖旧运行物。`git status --short` 开始时已有其他线修改保持原样；交付后本线新增只有两个源码文件和本 REPORT（均未提交）。初稿于 2026-12-31 16:00:22 北京时间写入；最终只读复核仅订正两处措辞与最终停写时间，未改源码或重跑测试。最终停写时间 **2026-12-31 16:01:16 北京时间**；后续仅做只读复核，不再写入。
