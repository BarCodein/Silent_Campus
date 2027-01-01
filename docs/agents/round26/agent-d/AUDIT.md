# DPSK D · 第 26 轮拦截审计（优先批）

状态：**STOPPED（D 线，2027-01-02 01:28 北京时间）；最终版本 = 优先批 + P2；A 修复已复核，D26-07 待 A 处理**。
审计基线：安静校园 `BASE=f245e85af482a36370a468599ba971426a9c6c2c`；生产源码只读。
方法：固定提交源码与既有测试静态核对；另在本线隔离副本运行最小合成反例和既有保护用例。没有运行用户应用、真实任务、个人库、真实账号、实站或外部模型；没有读取 `人类日志.txt`、真实题面、真实回执或数据库。以下是**离线依据**，不是新实站结论。

## 0. 优先结论

本轮先发现两条会真正拦住“用户已明确授权”的恢复路径的问题，A 已在 `run-007`/`run-008` 修复，D 用原反例复核通过；另保留一条相邻缺口 D26-07 待 A 处理：

1. **D26-01（A 已修复；D 复核）**：重试在回填/提交前被线程中断时，`MoocDelegation.run` 直接返回，预留日志仍是 `PENDING`；而草稿续答只接受已经转成 `UNKNOWN` 的日志。未写检查点、未用续答认领的合法续答因此被隐藏。应用正常关闭会 `previews.shutdownNow()`。A 在 `run-007`/`run-008` 对 `status==UNKNOWN` 的中断先写 `UNKNOWN`，D 原反例通过。
2. **D26-02（A 已修复；D 复核）**：首次作答只停在说明页/声明页（`NOT_SENT`，程序未派发）后，用户自行在官网完成；复查 SPOC 得到 1/2 时，原判定要求“从未有过日志”才允许第二次作答。A 以 `initialRetakeAllowed` 补上“首次未派发且可继续”的状态，同时保留 SPOC 1/2、无检查点和显式第二次授权；D 原反例通过。
3. **D26-07（待 A）**：同一中断异常路径只覆盖 `execute` 中的 `UNKNOWN`，对于已预留、已到 `PAPER` 但尚未回填时发生的 `NOT_SENT` 中断仍不落盘，导致无法通过 `renewableRetake` 重新授权；D 第三个反例在 A 官方 `run-008` 上仍失败。

这些修复没有删除任何身份、防重、检查点或已有草稿保护；D 未发现把 `PENDING`/`UNKNOWN`、已有检查点或已使用认领的记录重新派发的放宽。

## 1. P0 发现

### D26-01　中断把已预留重试留在 `PENDING`，单次草稿续答被隐藏

**修复复核（2027-01-02 01:23，A `run-007`/官方 `run-008`）**：A 在 `MoocDelegation.run` 捕获 `InterruptedException` 时，对 `reserved && permit.isRetake() && status==UNKNOWN && !permit.resumeDraft()` 先以 `UNKNOWN` 完成日志交易，再恢复中断位（A `run-008` 该文件 277–287 行）；D 以 A `run-008` 的 `MoocDelegation.java`/`ExerciseHostJournal.java` 叠加原反例验证，原 F1 **已通过**。A 同时保留了 `resumeKey` 一次性认领和已到检查点只查回执的行为。原 D26-01 的 `PENDING` 不重派保护未删除；但修复只覆盖 `status==UNKNOWN` 的“执行中中断”，对回填前（`PAPER`/`NOT_SENT`）中断仍留下缺口，见 D26-07。A `run-007` 的 `regression.log` 已把 D 的原有反例和正式 24 项合为 26/26；D 的原始两反例在自己隔离副本中独立通过（详见 REPORT）。

| 字段 | 内容 |
|---|---|
| 编号 | D26-01 |
| 类别 | 内部状态机与异常落盘（技术限制）；**修正** |
| 文件/方法 | `app/src/main/java/org/quietcampus/app/MoocDelegation.java`：`resumableDraft` 310–314、`renewableRetake` 293–302、`retakePermit` 316–324、`run` 402–570（中断分支 546–549、状态落盘 563–569）。`MoocExercise.execute` 1375–1391（1376 将中断相关失败转成 `InterruptedException`）。`PersonalHost.close` 1056–1073（1061 `previews.shutdownNow()`）。 |
| 触发条件 | 用户已明确授权第二次作答，流程已预留 `operation/retake/2`，`stopKey` 已写 `FILLING`，尚未写交卷检查点；应用关闭或线程在回填期间被中断。`session.execute`/`MoocExercise.execute` 抛出或转发 `InterruptedException`。 |
| 实际后果 | 日志保持 `PENDING`，`stoppedBeforeDispatch=true`，没有检查点，`mooc.continue.*` 认领尚未写入；但下次启动后 `resumableDraft` 要求日志等于 `original.transition(UNKNOWN)`，`renewableRetake` 要求 `NOT_SENT`，两者都不成立。SPOC 复查 1/2 时 `retakeAvailable=false`，界面没有“继续第二次作答”；即使构造普通重试许可，`run` 也会因已有操作返回旧状态而不进入回填。用户已授权的本次续答无法使用，只能改到官网手工完成。 |
| 证据（离线） | **源码静态**：`run` 在 533 行把局部 `status` 设为 `UNKNOWN`，534 行执行；546–549 行捕获 `InterruptedException` 后直接返回，不经过 563–569 行 `journal.transition`。而 `resumableDraft`（310–314）、`renewableRetake`（293–302）分别只接受 `UNKNOWN`/`NOT_SENT`。**隔离反例 F1**：`target-round26/D/run-001/base/app/src/test/java/org/quietcampus/app/MoocDelegationBoundary26Test.java` 的 `interruptedRetakeBeforeCheckpointKeepsItsOneUseDraftContinuation`；合成 SPOC 1/2、重试在 `execute` 抛 `InterruptedException`。BASE 运行 `Tests run: 2, Failures: 2, Errors: 0`（本用例两条断言失败：`resumeDraft` expected true/false，`retakeAvailable` expected true/false），Maven 18.476 秒、实际 21.394 秒；叠加 A 冻结 `run-002` 后同一结果，Maven 19.336 秒、实际 22.086 秒。日志：[`base-test.log`](../../../../target-round26/D/run-001/base-test.log)（SHA-256 `4C1CE8EE089B6C77AF402E3E0417E535231D345B41878AB7C37679A81EC49703`），[`A-frozen-test.log`](../../../../target-round26/D/run-002/A-frozen-test.log)（`B3CD92146087A84A8EBA29D066F1017BBA4786A3C4B60B359972BD85EB764C34`）。 |
| 必须保留的保护 | 已有检查点、已到检查点但回执未确认：只查回执，不重开；`PENDING`/`UNKNOWN` 不得变成新的自动重交；一操作一 effect 与绑定；`resumeKey` 只能认领一次。特别是 A 已冻结批新增的 `MoocDelegationTest.interruptedResumeWithoutDispatchNeverReclaimsTheSameDraft` 所保护的“认领后再次中断不能再次领取”，必须保留。本项只针对**首次中断时尚无任何认领**的状态。 |
| 误拦风险 | 高且现实：关闭应用会在 `previews.shutdownNow()` 中断工作线程，`PersonalHost` 注释也预期要等被中断的浏览器操作收尾；当前实际没有把结果落盘。它不造成多交，但让用户失去已授权的唯一续答。 |
| 建议 | 让“已预留且在回填阶段中断”的重试与其它已预留失败走同一结果落盘路径：已进入 `FILLING`/`execute` 的中断记录为 `UNKNOWN`；尚未派发的按既有 `NOT_SENT` 与停止阶段处理。保留 `resumableDraft` 的检查点、一次性认领、同一操作/effect、SPOC 1/2 验证。不要把 `PENDING` 直接当作可重派，也不要清除已写入的 `resumeKey`。`MoocExercise` 只需继续如实抛出 `InterruptedException`，由 A 在状态层收口。 |
| 责任线 | A（`MoocDelegation` / `ExerciseHostJournal` / `PersonalHost` 状态与关闭）；B 确认 `MoocExercise.execute` 在中断时的精确语义与关闭责任。 |
| 复验方法 | 保留 F1；修复后先在隔离副本验证中止后 `resumeDraft=true`、SPOC 1/2 时 `retakeAvailable=true`，再用合成已有 9 题/唯一空题的页面验证只补空题、自动保存后复核、检查点一次、提交确认各一次。同时重跑 `newUnitWithPossibleDraftSurvivesRestartWithoutReopening`、`draftClaimKeepsOriginalJournalAndRequiresANewReceipt`、`secondAttemptCanBeReauthorizedAfterStoppingBeforeFill`、`interruptedResumeWithoutDispatchNeverReclaimsTheSameDraft`。 |
| 处置状态 | **原 F1 已由 A `run-007`/`run-008` 修复并经 D 复核；相邻回填前中断见 D26-07。** |

### D26-02　首次作答仅停在说明页且未派发，人工完成后 1/2 仍不提供第二次作答

**修复复核（2027-01-02 01:23，A `run-007`/官方 `run-008`）**：A 新增 `ExerciseHostJournal.initialRetakeAllowed`（A `run-008` 159–163 行：`unstarted`，或首次操作仍可 `canResume` 且没有重试检查点），并用于 `observeReceipt` 的 `RECORDED` 资格和 `run` 中 generation -1 的旧记录判断（A `run-008` 230、313 行）。D 在 A `run-008` 文件上重跑 F2，**已通过**；仍保留 SPOC 1/2、截止/身份、显式第二次授权、检查点与一次性 effect 保护。A `run-007` 正式测试还覆盖首次说明页未被派发、随后查实 1/2 后的第二次授权。

| 字段 | 内容 |
|---|---|
| 编号 | D26-02 |
| 类别 | 授权/占用判定过严（不是未知结果重派）；**修正** |
| 文件/方法 | `MoocDelegation.java`：`unstarted` 247–249、`previous` 239–245、`renewableRetake` 293–302、`retakePermit` 316–324、`run` 422–431、`observeReceipt` 353–382（374–380）。`PersonalHost.java`：`canRetakeSpoc` 494–500、`updateLinked` 471–477、`queueExercise` 630–651、回执后地址写入 685–687。`WorkspaceView.java`：`addExercise` 569–611、`requestRetake` 637–654。 |
| 触发条件 | 首次作答（generation 0）只到达说明页/诚信声明页，`begin` 返回 `START_PAGE`（或同类未派发停止），日志为 `NOT_SENT`，无检查点；程序没有进入作答也没有交卷。用户随后自行在官网完成该次作答，SPOC 列表独立核对为有效提交 1/2、总次数 2。 |
| 实际后果 | `observeReceipt` 将本地状态转成 `RECORDED`，但 `available` 要求 `unstarted(item)` 或 `renewableRetake(item)`；前者为假（已有首次操作日志），后者为假（首次操作不是 `effect/retake/2`）。因此 `retakeAvailable=false`，SPOC 地址不会由此次查询写入行缓存，`canRetakeSpoc` 为假，界面没有“第二次作答”。即使绕过界面直接构造重试许可，`retakePermit` 返回普通 generation -1，`run` 因 `previous(item).isPresent()` 直接返回旧状态，不预留、不进入页面。用户无法在仍有 1 次机会时使用自动化。 |
| 证据（离线） | **源码静态**：`unstarted` 以是否有 `previous` 判断，不区分 `NOT_SENT`；`observeReceipt` 的 `RECORDED` 分支只在“无日志”或“日志是重试且 NOT_SENT”时给资格；`run` 对 generation -1 只要 `previous` 存在就返回旧结果。`PersonalHost` 只有查询返回 `retakeAvailable` 或 `nowConfirmable` 才写入 `nextAddress`，`canRetakeSpoc` 要求该地址非空。**隔离反例 F2**：同一测试文件的 `firstAttemptStoppedBeforeStartCanBecomeAnExplicitSecondAttemptAfterManualCompletion`；合成首答停在 `START_PAGE`，随后伪造 SPOC 1/2。BASE 和 A 冻结批均 `retakeAvailable=false`、第二次许可 `execute` 次数为 0（expected 1）。日志同上，`Tests run: 2, Failures: 2`。 |
| 必须保留的保护 | 只有 `NOT_SENT` 且无检查点的首次操作才可视为“未派发”；`PENDING`/`UNKNOWN` 首次操作不能变成第二次作答，只能查回执或人工收口。仍须平台 SPOC 记录 `used=1,total=2`、本人/课期核对、未过截止、用户明确点击“第二次作答”并再次确认，且不得覆盖已有勾选。未删除 `canResume` 的 0/2 首答说明页继续路径。 |
| 误拦风险 | 中高。停在说明页是专门支持的停止阶段，用户去官网完成也是正常恢复；平台记录已给出 1/2，但应用没有“第二次作答”。这不是平台规则未知导致的猜测，而是本地 `NOT_SENT` 与“从未操作”混同。 |
| 建议 | 把“从未有日志”和“最新首次操作为明确 `NOT_SENT`（无派发、无检查点）”统一为“可显式开始第二次作答”的前置状态；不要接受 `PENDING`/`UNKNOWN`/`REJECTED`。同步调整 `observeReceipt` 的资格、`retakePermit`/`run` 对 generation -1 的旧记录判断以及宿主地址写入。`canResume` 继续只处理 SPOC 0/2 的首答说明页继续，不自动重试；第二次作答仍走原确认框和一次性 effect/操作号。 |
| 责任线 | A（`MoocDelegation` / `ExerciseHostJournal` / `PersonalHost` / `WorkspaceView`）；B 负责确认首次作答停在说明页时的状态分类无需改变。 |
| 复验方法 | 保留 F2；修复后要求 `observeReceipt(...).retakeAvailable()==true` 且一次普通重试 `execute` 恰好进入一次；再补最小合成测试覆盖：`NOT_SENT` 首答 + SPOC 1/2 可以进入第二次作答，`UNKNOWN`/`PENDING` 首答 + SPOC 1/2 不得进入；已有测试 `secondAttemptRequiresNewRowAfterRestartAndCannotRepeat`、`secondAttemptCanBeReauthorizedAfterStoppingBeforeFill`、`newUnitWithPossibleDraftSurvivesRestartWithoutReopening` 继续通过。 |
| 处置状态 | **原 F2 已由 A `run-007`/`run-008` 修复并经 D 复核。** |

### D26-07　回填前阶段被中断的重试仍留 `PENDING`，无法重新授权（D26-01 修复后的相邻缺口）

| 字段 | 内容 |
|---|---|
| 编号 | D26-07 |
| 类别 | 中断异常的状态落盘范围不完整；**修正** |
| 文件/方法 | A `run-008` `MoocDelegation.java` 捕获 `InterruptedException` 分支 277–287 行（只在 `status==UNKNOWN` 时 `history.finish`）；`ExerciseHostJournal.java` `initialRetakeAllowed` 161–163、`renewableRetake` 166–178、`run` 的 retake 判断约 228–230、`observeReceipt` 的可用性 312–315。BASE 对应 `MoocDelegation.run` 546–549、`resumableDraft` 310–314、`renewableRetake` 293–302。 |
| 触发条件 | 用户已明确授权第二次作答；已预留重试并已通过 `PAPER` 停止点（页面已到但尚未回填），`status` 仍为 `NOT_SENT`；在模型请求/暂存（`solveAndStage`）或 `execute` 之前被中断。 |
| 实际后果 | A 的修复只处理 `status==UNKNOWN`（执行中）中断；`NOT_SENT` 时仍直接 `CHECK_PLATFORM` 返回，日志保持 `PENDING`，`stopKey=PAPER`。重启后 `resumableDraft` 要求 `FILLING`+`UNKNOWN`、`renewableRetake` 要求 `NOT_SENT`，`initialRetakeAllowed` 也不成立（已有重试日志）；查分返回 `retakeAvailable=false`，再次构造重试许可只返回旧状态，`execute` 不进入。正常非中断失败在相同 `PAPER` 停止点会落为 `NOT_SENT` 并通过 `renewableRetake` 允许用户重新授权；中断路径反而更严。 |
| 证据（离线） | D 追加的第三个反例 `interruptedRetakeBeforeFillStillNeedsARecoverableAuthorization` 位于 [`run-004/test/MoocDelegationBoundary26Test.java`](../../../../target-round26/D/run-004/test/MoocDelegationBoundary26Test.java)（8,908 字节，SHA-256 `1F1FE6CB19CADBACFEC0B48BE8E77A1BAFF50482B176E013089CE10C76962421`）。在 `target-round26/D/run-005/` 以 BASE 叠加 A 官方 `run-008` 的 `MoocDelegation.java`、`ExerciseHostJournal.java` 和该测试，运行结果为 **Tests run: 3, Failures: 1, Errors: 0**：原 D26-01/D26-02 两反例通过，本用例两条断言失败（`retakeAvailable` expected true/false；重新授权的 `execute` 次数 expected 1/0）；Maven 23.005 秒、实际 26.215 秒。日志 [`A-run008-D-boundary.log`](../../../../target-round26/D/run-005/A-run008-D-boundary.log)，SHA-256 `C430DA09740B8977924ACD87D5F26DBD2CB7D94DD0928EF2831A051713A35399`。同一反例在 A `run-007` 的对应文件上结果相同（run-004）。 |
| 必须保留的保护 | `resumeDraft` 的一次性认领（已认领后再次中断不得再领）、已有检查点、错误版本/错课期、`PENDING` 在重启后不得自动变成可重派。只在已预留、未执行 `execute`、未写检查点且不是 `resumeDraft` 的重试上补记真实 `NOT_SENT`；`renewableRetake` 的 `PAPER/START_PAGE/PLEDGE` 白名单、SPOC 1/2 与用户新授权仍须满足。`OPENING` 不因补记 `NOT_SENT` 而自动获得重试。 |
| 误拦风险 | 中高。应用关闭会中断预览线程；用户可能在模型等待/暂存时关闭应用，此时没有回填也没有检查点，但已授权的第二次作答失去可重新授权入口，只能改人工。它不造成重复提交；修复不改变任何派发门禁。 |
| 建议 | A 把 `catch (InterruptedException)` 的落盘条件从仅 `status==UNKNOWN` 扩展到“已预留、非 `resumeDraft` 的重试且 `status` 为 `NOT_SENT` 或 `UNKNOWN`”，用实际 `status` 走既有 `finish`/`renewableRetake` 判定；恢复中断标记。不要为 `resumeDraft`、首次操作或 `PENDING` 旧记录增加自动续答。 |
| 责任线 | A（`MoocDelegation`/`ExerciseHostJournal` 状态与关闭）；B 不改 `MoocExercise` 的中断抛出语义。 |
| 复验方法 | 保留第三个反例：`PAPER` 阶段中断后，合成 SPOC 1/2 的只读查分应给出 `retakeAvailable=true`，新授权的第二次作答 `execute` 恰好一次；同时重跑 D26-01/D26-02 原两反例、`secondAttemptCanBeReauthorizedAfterStoppingBeforeFill`、`interruptedResumeWithoutDispatchNeverReclaimsTheSameDraft`，确认已认领与检查点门禁不退化。 |
| 处置状态 | **待 A 处理；D 未改生产代码。** |

## 2. 已核实必须保留的行为与保护

这些不是“待删除的重复逻辑”。删除前必须有替代证据；D 本轮未发现可以删除的理由。

| 保护 | BASE 位置 | 现有测试/离线结果 | 处置 |
|---|---|---|---|
| 已有草稿/勾选不可覆盖，冲突停交 | `MoocExercisePaper.compatibleDraft` 435–440、`sameSelections` 442–473；`MoocExercise.execute` 1238–1241 | `MoocQuestionFragmentsTest.recoveryPaperAllowsExistingAnswersOnlyForExplicitRecovery`、`liveIllustratedReaderAndLabelClicksWorkOffline`；D 在 BASE 运行 5 项保护用例通过（5/5） | 保留 |
| 检查点在提交点击之前，未知回执只查不回写 | `MoocExercise.execute` 1341–1358；`MoocDelegation.checkpoint` 338–351、`observeReceipt` 353–382 | `draftClaimKeepsOriginalJournalAndRequiresANewReceipt`、`secondAttemptRequiresNewRowAfterRestartAndCannotRepeat`、`gradedRestartUsesOnlyCheckpointAndMatchingSpocRecord`；A 冻结批 22/22 独立复现通过 | 保留 |
| SPOC 打开前、回填后、提交前分别重查，计数与地址标签匹配才确认 | `MoocExercise.requireFresh` 调用点 272、1292；`SpocReceipt.Record.confirms` 33–43；`MoocDelegation.observeReceipt` 363–380 | `gradedAttemptConfirmsExactlyOnceAgainstFreshSpocRow`、`gradedDryRunHoldsAfterPostFillSnapshotChangeWithoutCheckpointOrClick`、`gradedRestartUsesOnlyCheckpointAndMatchingSpocRecord` | 保留（不同时间必须复核） |
| 旧操作、旧检查点、已认领后不重派 | `MoocDelegation.canResume` 275–286、`resumableDraft` 310–314、`run` existing 450–451、`checkpoint` 345–347 | `newUnitWithPossibleDraftSurvivesRestartWithoutReopening`、`draftClaim...`、A 冻结批 `interruptedResumeWithoutDispatchNeverReclaimsTheSameDraft` | 保留 |
| 同一任务/修订/本人/课期/截止的绑定与活动 guard | `MoocDelegation.check` 205–214；`MoocExercise` 的 `verifyAttempt`、`verifyDocument`、绑定验证 | `MoocDelegationTest` 22 项中相关用例；`CourseConnectorHostTest` 的归属/重启/未知收口用例 | 保留 |
| 题面动态题数、2–26 选项、单/多选映射；仅允许图片字节变化但文字/结构变化仍停 | `MoocReview.Question` 32–43；`MoocReviewDocument.MAP_LIVE` 68–123、`readLiveStable` 443–499；`MoocExercise.currentQuestions` 1099–1151 | `MoocOwnerListTest.mixedAttemptReadsBackEveryGroupAndConfirmsOnce`、`MoocQuestionFragmentsTest.liveIllustratedReaderAndLabelClicksWorkOffline`、`liveStabilityAllowsImageByteChangesButStillRejectsTextChanges`；D 在 BASE 运行前两项通过 | 保留；历史 `Batch` 的 10 题/4 项限制只在历史回顾路径 |
| 模型请求只发每题一张整题图，不带旧选择/得分/答案；解码严格校验题号、题型、范围与漏题 | `ReviewVision.screenshots` 64–77、`decode` 140–169；`DeepSeekStudy.graded` 165–180 | `ReviewVisionTest`、`MoocQuestionLayoutTest` 等既有覆盖 | 保留 |
| 本地完成任务在重启后按原链接版本补记；已改变任务版本不补 | `PersonalHost.restoreCompletions` 551–558；`PersonalTimeline.restoreExercise` 341–344、`completeExercise` 346–350 | `CourseConnectorHostTest.shutdownAfterReceiptRestoresOnlyTheUnchangedTaskWithoutReplaying`；A 冻结批的 3 项宿主测试通过 | 保留 |
| 完成/人工收口后的只读复核不再改原日志、不再报一次 | `MoocDelegation.observeReceipt` 357–358、`ownerConfirm` 391–399；`PersonalHost` 收口路径 | `MoocDelegationTest.ownerConfirmationClosesTaskOnlyAfterPositiveReadOnlyRecord`（含 540–547 行收口后只读） | 保留（上轮 D 报告已记为修复） |

**D 本轮实际运行的既有保护用例**：`MoocOwnerListTest` 的 `gradedAttemptConfirmsExactlyOnceAgainstFreshSpocRow`、`mixedAttemptReadsBackEveryGroupAndConfirmsOnce`、`gradedDryRunHoldsAfterPostFillSnapshotChangeWithoutCheckpointOrClick`，以及 `MoocQuestionFragmentsTest` 的 `recoveryPaperAllowsExistingAnswersOnlyForExplicitRecovery`、`liveIllustratedReaderAndLabelClicksWorkOffline`，在 BASE 隔离副本 **5/5 通过**，实际 116.375 秒（Maven 1 分 53 秒）；日志 [`base-protected-tests.log`](../../../../target-round26/D/run-001/base-protected-tests.log)（SHA-256 `83F83D5123522F2D544C678F74E99C78DE9972E566653B6009135A10D3D73C50`）。该耗时主要来自三次离线浏览器页面测试，未重复跑全量。

## 3. P1 待证与样本边界（暂不升级为缺陷）

以下项目有代码依据，但缺少真实页面样本或平台规则证据；**不得**仅凭关键词或样本猜测直接删除保护，也不得把它们写成已证实的实站缺陷。

### D26-03（待证）`Progress.DONE` 与 SPOC 1/2 的组合

- **位置**：`MoocDelegation.observeReceipt` 379 行、`run` 415 行；`PersonalHost.queueExercise` 649 行；`MoocExercise.open` 257 行、`requireFresh` 305–318 行。
- **问题**：如果公开课列表在第一次提交后显式显示“已提交”，`RawItem.Progress` 会是 `DONE`；即使 SPOC 列表独立核对为 1/2，上述四处都会拒绝第二次作答。D 没有真实只读样本证明“1/2 时公开列表是否显示已提交”，旧轮黄金记录只证明当时实际走的路径成功，不能反推 `DONE` 从未出现。
- **误拦风险**：若平台在 1/2 时仍显示“已提交”，这是高影响假拦截；若“已提交”只在两次用尽后显示，则当前门是合理保护。现有 `secondAttemptRequiresNewRowAfterRestartAndCannotRepeat` 使用的是 `UNKNOWN` 进度，没有覆盖 `DONE`。
- **建议/责任**：由 A/B 用一次只读样本确认公开列表进度语义；在样本确认前保留现状。若 `DONE` 只代表“至少提交过一次”，SPOC 1/2 的第二次作答应以已核实的 SPOC 计数、截止和用户确认“留一次授权”为准，不以公开列表 `DONE` 单独拦截。
- **复验**：补一条只读合成的 `DONE + SPOC 1/2` 行为测试，区分平台语义后再改；不能把当前拒绝写成永久预期。

### D26-04（待证）程序自己自动保存后出现“草稿”字样

- **位置**：`MoocExercisePaper.CHECK` 141–164（`blocked` 154 行无条件含“草稿”；`answered` 153 行只由本次 `progress` 放宽）；`verifyDocument` 219–225；`MoocExercise.savedHint` 1219–1223。
- **问题**：程序自己回填后，如果平台把自动保存状态显示为“草稿已保存/草稿保存中”，`CHECK` 仍会以“草稿”拒绝；`savedHint` 只识别“已自动保存/自动保存成功/答案已保存”三种短语。真实第四周第二次提交前检查未出现新的保存提示（`app/HANDOFF.md` 2027-01-02 记录），所以目前只有合成静态反例，不能定因为当前实站故障。
- **现有保护**：现有 `liveIllustratedReaderAndLabelClicksWorkOffline` 验证本次 `已作答1` 可放行；`recoveryPaperAllowsExistingAnswersOnlyForExplicitRecovery` 保护已有勾选；`gradedEligibilityIgnoresDeclarationButKeepsDraftAndTimerGuards` 保护打开前的草稿/计时状态。**不能**直接删除所有“草稿”判断，否则会覆盖真正的旧草稿或新开考页。
- **建议/责任**：B 保留现有门禁；若后续有真实页面保存提示样本，应区分“本次已核实进度后的自动保存状态”和“打开前已存在草稿/新开考页”。在没有样本前仅记录待证。复验需同时覆盖旧草稿拒绝、已有选择拒绝、本次已选进度允许。

### D26-05（待证/能力边界）动态题面读取的额外保守规则

- **位置**：`MoocReviewDocument.MAP_LIVE` 94–113（要求每个选项有 `li`、唯一 `.f-richEditorText`、明确多选标记、2–26 选项）；`COLLECT_LIVE` 351、379（可见文本/关键字过滤、拒绝 `data-latex/.katex/.MathJax` 字段节点）；`collectLive` 570（题干和选项去重）、573（重复题面拒绝）。
- **性质**：这些规则防止声明复选框混入选项、未知控件、隐藏答案、重复题面映射歧义，也形成了当前能力边界。它们没有被本轮真实页面证明为“合法题面被误拦”；但也可能拦住使用重复通用题干、相同选项文本、MathJax/KaTeX 或不同 DOM 包装的合法卷。`plugins/mooc/HANDOFF.md` 已把“明确可见多选题标记/原生控件”等列为边界，普通历史 `Batch` 的 10/4 规则是历史专用。
- **建议/责任**：B 保留已有多选题识别、控件一一对应、题干/选项完整性和重复检测；等有真实页面样本再区分“题型证据”与“偶然 DOM 习惯”。不要按关键词或固定 10/4 恢复门禁，也不要凭合成页面就放宽。复验应由 B 用新样本和现有混排夹具并跑。

### D26-06（待证）SPOC 回执 2 分钟时间窗

- **位置**：`SpocReceipt.Record.confirms` 33–43。
- **性质**：要求记录时间不早于 `sent` 的分钟、不晚于 `now` 且不晚于 `sent+120s`，并同时核对 `previous/used/total`、分数和页面对当前记录的唯一性。真实第四周第二次回执通过；没有证据表明平台时钟偏差或显示延迟超过该窗口。它是回执归属保护，不应为了“宽容”删除。
- **建议/责任**：B 保留；若后续实站出现“平台已记录但本地 120 秒外才读到”，先记录实际时间和时区再评估是否只调整等待/读取时机，不把其他记录当作本次回执。复验使用 `SpocReceipt` 现有记录测试及 `MoocDelegationTest` 的匹配用例。

### P1 核对结论（未升级为缺陷）

- **模型输入/题数/题型**：`ReviewVision.screenshots` 只接受与题数相同的整题 `Part`，`StudyVision.fields` 校验题号从 0 连续、`SINGLE/MULTIPLE` 和 2–26 选项；`DeepSeekStudy.graded` 只送图片和固定规则，不把旧勾选、得分、身份、题面辅助文本并入请求。C 报告 19/19 通过，D 只读核对；D26-03/05 是未证实的边界，不是已知拒绝。
- **历史周次限制**：正式 SPOC 的 `paired()` 走 `SpocReceipt.supportsTitle`，接受任意正整数/中文数字的“第 N 周/单元测试或测验”；`MoocDelegation.eligible/thirdWeek` 及 `MoocExercise.secondWeek/thirdWeek/fourthWeek` 只服务旧的无分/诊断入口。`newUnitWithPossibleDraftSurvivesRestartWithoutReopening` 覆盖“第21单元测验”配对；C/B 的混排/动态题数测试与历史 10 题四选 `MoocReview.Batch` 相互独立。D 未发现把第几周或十题固定为普通 SPOC 入口的新限制。
- **信号重复**：A `run-008` 只在 `MoocTrace` 白名单新增 6 个固定计数（`ATTEMPT_ROLE_RADIOS/CHECKBOXES/EDITORS`、`TIMEOUT_*`），B/C/E 没有新增自由文本或身份字段；`MoocTrace.accept` 仍只收已知事件、0–10000 计数，`write` 失败只禁用日志。同一发布周期内重复读取验证（行两次、题面两次、记录两次）是稳定性/时序复核，不是可删除的副作用重复。没有发现同一事件会再次执行写操作。
- **失效代码/死代码**：D 未找到当前主入口的无调用死代码。`MoocExercisePaper.snapshot/READ/history` 的 10 题四选逻辑、`MoocReview.Batch`、`ReviewVision.INSTRUCTION` 均仍被历史/诊断路径使用；`MoocExercise.openThirdWeek*`、`openFourthWeekAttempt*` 是显式单次诊断，不在 PersonalHost 的普通 SPOC 队列里。建议保留并在文档标明历史范围，不以删代码数量评价重构。
- **异常吞没**：诊断类 `catch`（`MoocExercise.log`、`diagnoseRead`、`MoocTrace` 写失败等）不改变操作授权或执行顺序；`MoocExercise.execute` 对 `RuntimeException/InputFailure` 仍返回 `UNKNOWN`/`REJECTED` 供状态层记录，`receipt` 失败返回 `UNKNOWN` 并保留检查点。唯一本轮发现的“吞掉导致状态永久卡住”是 D26-01/D26-07 的中断路径；D26-01 已修，D26-07 已交 A。其余如 `MoocReviewDocument.collectLive` 把截图失败折成 `INVALID_DATA` 只损失诊断细因，不产生错误放行或重复写入。

## 4. P2 已冻结批次差异复核

核对时点：2027-01-02 01:19–01:21（北京时间）。本节只读各线冻结副本；清单逐项重算 SHA-256，未改其他线目录。

### A · `run-002` → `run-004` → `run-005`

- **冻结清单**：A 的 `run-002` 3 份（2 个主源码/日志接口与 1 个测试），`run-004` 6 份，`run-005` 7 份；D 逐项重算，`run-004` 6/6 一致、`run-005` 7/7 一致（每份清单均与 A 的 `A.sha256` 相同）。`run-002` 的三份文件及摘要见本 AUDIT 前版/REPORT 首批记录。
- **结构**：`run-004` 新增 `ExerciseHostRows`（不可变行、地址与更新事件），`PersonalHost` 用单次快照替换多个 volatile 字段/方法；`run-005` 只给 `LiveMoocExercise` 增加包内 `Supplier<DeepSeekStudy>` 注入（默认仍为 `DeepSeekStudy::forReasoning`），并保留 E 待接续的接口位置。`ExerciseHostJournal` 收拢操作号、effect/binding、草稿认领、检查点和回执转换；`MoocDelegation` 保持公开/包内入口和调用顺序。**没有改 POM、数据库结构、操作号、键、事件名或账本含义。**
- **模块依赖**：所有冻结文件在 `app` 包内；`ExerciseHostRows` 只依赖 `desktop.WorkspaceCourses`、`domain.RawItem`、`storage.PrivateWorkspace`，`ExerciseHostJournal` 只依赖既有 `core`/`domain`/`storage`/`SpocReceipt.Record`；`LiveMoocExercise` 新增的 `Supplier` 是 JDK 类型。没有新增跨模块或第三方依赖。
- **日志、临时数据、取消/释放**：D 未发现新的自由文本日志；行与事件 `toString` 只输出状态/大小，`ExerciseHostRows` 不变；没有新增临时文件、线程或后台任务。`PersonalHost` 的 async 回调以 `id`/快照同一性防止迟到发布，`cancelAll/cancelSource` 把行集合置空；`MoocDelegation`/`MoocExercise` 的 session/catalog 仍由原 try-with-resources 关闭。`LiveMoocExercise` 的差异同时去掉了 BASE 开头的 UTF-8 BOM（功能上无变化，若 A 要减少差异可恢复；不影响编码合规）。
- **独立验证**：D 在 `target-round26/D/run-002` 上对 A `run-002` 的冻结三文件独立运行 22/22 通过；在 `run-003` 上对 A 最新 `run-005` 的 7 个文件独立运行 A 报告的 23 项组合（`MoocDelegationTest` 19 + `CourseConnectorHostTest` 4 个方法）**23/23 通过**，实际 9.258 秒（Maven 6.589 秒，增量编译；日志 [`A-run005-23.log`](../../../../target-round26/D/run-003/A-run005-23.log)，SHA-256 `BE927FC53C9D5F20DC1E02C06108BD75EB7133120E0CDA096EDD7FBDC8524C3C`）。同一 `run-003` 上 D 的 F1/F2 反例仍 **2/2 失败**，实际 21.44 秒，日志 [`A-run005-test.log`](../../../../target-round26/D/run-003/A-run005-test.log)（`D63E4E4E482711CC74735AD14D254EA8C81E30C2B8A776C12C1917B0435EF4C0`）。因此结构拆分的测试通过，但 D26-01/D26-02 在 A 最新冻结批仍未解决。
- **集成面（run-005 时点）**：A `run-005` 的 `inputs.txt` 登记的是 `B/run-004` 与 `C/run-001/frozen/p0`；当时 B 已有 `run-007` P1、C 已 STOPPED 并冻结 final 8 文件、E 已 STOPPED 且带取消退出风险。A 报告 L3 链 `ExerciseHostChainTest#chain` 1/1、52.62 秒测试/约 63 秒 Maven，D 未独立重跑该临时链；它是按旧输入的跨模块自测，**不等于 B/C/E 最终冻结组合已联测**。A 报告中的 E 退出清理修订在本节核对时还没有独立 READY 批次，仍需后续清单复核。
- **官方 READY · 审计退修与集成输入（A `run-008`，2027-01-02 01:23）**：`A.sha256` 共 11 份，D 重算 11/11 一致；`inputs.txt` 已登记 `B/run-009`、C `p0` 与 `p1`（合为 final 8 文件）、E frozen 8 文件。相对上批新增/修改覆盖 D26-01、D26-02 修复、E 退出清理 3 文件、`MoocTrace` 6 个固定事件（`ATTEMPT_ROLE_RADIOS/CHECKBOXES/EDITORS`、`TIMEOUT_*`，A run-008 `MoocTrace.java` 54–56 行）及相应正式测试。D 在 `run-005` 以 BASE 叠加该批的 `MoocDelegation.java`/`ExerciseHostJournal.java` 运行 D 三反例：原 F1、F2 **通过**，新 D26-07 **仍失败**（Tests run 3, Failures 1, Errors 0；23.005 秒 Maven/26.215 秒实际；日志 [`A-run008-D-boundary.log`](../../../../target-round26/D/run-005/A-run008-D-boundary.log)，SHA-256 `C430DA09740B8977924ACD87D5F26DBD2CB7D94DD0928EF2831A051713A35399`）。A 报告的全量回归 `whole.log` 在 01:25 核对时仍在运行/尾部尚未看到 BUILD SUCCESS，D **不**把未完成的 whole.log 记为全量通过；A run-007 `regression.log` 的 26/26 因其包含 D 原两反例且已由 A 记录，D 只引用为 A 的结果，D 原始复现以本行自己的日志为准。
- **E 文件归属提示**：官方 `run-008` 的 11 文件中含 E 单写范围内的 `HandwritingRenderer.java`、`StudyHandwritingAdapter.java`、`HandwritingRendererTest.java`。E 已于 01:09 STOPPED 并保持其 frozen 8 文件不变；A 在 `REPORT.md` 1:16/1:23 公开登记“E 停写后接续修正”，没有覆盖 E 冻结副本，属于披露过的集成补丁。D 不把它算作 E 的原交付，也不替 E 重写；请 A/用户在最终验收时确认这项跨归属修改可接受，并把 A 的 3 文件与 E 的 frozen 记录分别保留。A `run-006` 报告手写定向 7/7、exit-check `PARENT_AND_CHILD_RELEASED=2 STAGING=0 PRESERVED=1 PUBLISHED=0`（D 只读该日志，未重跑真实引擎或该退出进程替身）；这关闭了 E 的“取消后立即退出”已知风险说明，但不等于真实引擎中途取消/断电已验。

### B · `run-004` / `run-007` / `run-009`（STOPPED final）

- **冻结清单**：D 重算 `run-004` 4/4、`run-007` 7/7 与清单一致。`run-004` 新增 `MoocSubmission`，收敛 `MoocExercise` 的派发/确认；`run-007` 新增 `MoocAttemptRecords`，把只读核对的稳定任务身份与开考/提交前的完整记录复核集中。无 POM、无删除文件。
- **模块依赖/隐私**：新类只引用 `plugin-api`、`domain`、Playwright 和同包类型；没有 `core`/`app`/存储依赖。`MoocSubmission` 只写既有 `WRITE_PHASE_*`、`SUBMIT_*`、`USER_CONFIRMATION` 等白名单事件和计数；`MoocAttemptRecords` 只写已有 `SPOC_*`、`RECEIPT_*` 事件，不写页面文本、记录正文、地址或账号。D 未发现新日志键。
- **取消/释放**：`MoocBrowser` 把同一 `exerciseProfile` 的获取移到 `exerciseList` 启动目录/页面之前，并只在 `close` 释放实际取得过的 profile；`lookup` 与写入入口共用此释放路径，未取得占用的失败不释放别人的占用。`MoocSubmission` 的 onDialog 在第一次弹窗即撤销 `accepting`，阻止“警告后再确认”；它只持有页面引用到同一派发调用。`MoocAttemptRecords` 不创建线程/临时文件。
- **记录复核**：`requireFresh` 从 `baseline==null` 时保存完整记录，之后要求 `record.equals(baseline)`；这会把“同次数但测试分钟/分数变化”也停在交卷前，属于更严格的保护，未发现会放宽旧检查。`verifyLookup` 在只读查分时只要求稳定键/类型/标题/截止，显式不要求提交后的进度或正文不变。
- **分线验证**：B 报告 P0 2/2、P1 5/5 定向通过（D 未重跑这些离线浏览器用例，按分线证据记录）。B 于 01:21:58 STOPPED，最终 `run-009` 清单 8 份，D 重算 8/8 一致（清单 SHA-256 `82CD56E5E009E7DCF788D9F643BBD83CDBCC532B2787DEC3CC110CA0FA6EDCA4`）；相对 `run-007` 新增 `MoocAttemptRecordsTest`、最终修改 `MoocAttemptRecords` 与插件 `HANDOFF.md`，没有删除。B 报告 L1 最小复验 2/2（`MoocOwnerListTest#lookupChecksOwnerAndStableTaskAndReleasesOnFailure`、`MoocAttemptRecordsTest`），D 未重跑。B `run-008` 的 P2 分周反例一度因整页统计（10 个单元标题、12 个截止标签）被 `MoocAssessmentRows.verify` 拒绝，B 改为按唯一目标标题、最近带截止祖先和唯一可见截止定位，保留稳定键/折叠/两次投影核验；该修复属于 B 自己批次的假拦截修正，不是 BASE 既存缺陷。B 的最终交付为 final PASS（离线 B 范围），不等于 A 的 L3/L4 或实站。

### C · STOPPED final

- **冻结清单**：`target-round26/C/run-001/frozen/final/MANIFEST.sha256` 8 份，D 重算 8/8 一致。C 报告最终 19/19（`MoocQuestionLayoutTest` 3、`DeepSeekStudyTest` 9、`ReviewVisionTest` 4、`StudyVisionTest` 2、`StudyCaptureTest` 1）通过，D 未重复运行；C 已 STOPPED（01:14），不再追加。
- **结构/依赖**：新增 `StudyVision` 收拢历史/动态字段、题号转换和答案解码；新增 `MoocLayoutDocument/Output/Renderer` 把题面准备、浏览器输出检查和离线上下文拆开；`ReviewVision`/`DeepSeekStudy`/`MoocQuestionLayout` 保留原入口并委托。模块方向仍为 app→既有 mooc `Question` 类型、plugins/mooc→plugin-api/Playwright，没有 POM 或公共接口破坏。
- **临时数据/资源**：渲染只创建离线 BrowserContext、`setOffline(true)`、路由全部 abort、CSP `default-src 'none'; img-src data:`；`try (browser; context)` 关闭上下文和浏览器；PNG 以内存字节返回，不写临时文件。没有新增日志正文。C 报告已将 Chrome 与隔离构建目录清理；D 未发现需由 A 接管的未释放 C 资源。
- **集成面**：A `run-005` 当时只登记 C `p0`；A 后续官方 `run-008` 的 inputs 已同时登记 C `p0` 与 `p1`，即 C final 8 份，A 的全量/链验证须以该组合为准。D 未声称 A 已重跑 C final 的真实页面或模型路径；C 的离线证据仍为分线报告。

### E · STOPPED final（PARTIAL）

- **冻结清单**：D 重算 `E/run-001/frozen/SHA256SUMS.txt` 8/8 一致；E 报告 `HandwritingRendererTest` 2、`StudyHandwritingAdapterTest` 2、新增两个测试各 1，合计 6/6 通过；真实三样式/重开和旧导出也通过，D 未重复真实引擎。E 已 STOPPED（01:09）且 STATUS=PARTIAL。
- **依赖/隐私/临时数据**：只改 app 内既有手写适配器和两个新增纯类；未改 POM、桌面契约、脚本或共享缓存。子进程 stdout/stderr 均重定向丢弃，异常消息为固定文本；输入 Markdown 暂存在本线/配置的 `QUIETCAMPUS_HANDWRITING_STAGING` 下，输出/缓存目录按既有约定隔离；不读写用户个人库。
- **已保留的取消/超时语义**：正常存活 JVM 中，超时会终止父子进程、保留已有文件、清理暂存输入；取消时保留已有文件、不发布 manifest，暂存 `input-*` 按设计保留以避免与仍在退出的渲染器竞争。`HandwritingRenderer` 仍使用虚拟线程（daemon）。
- **未关闭风险与 A 接续**：E 自己记录“取消后宿主立即退出 JVM”时清理 finally 不保证执行，曾留下 4 个本线替身 python 子进程/临时目录。A 在 `run-006`/官方 `run-008` 以非守护平台线程承接，退出前释放本次暂存输入，并给出 `hand.log` 7/7 与 `exit-check/verified.log`（`PARENT_AND_CHILD_RELEASED=2 STAGING=0 PRESERVED=1 PUBLISHED=0`）；D 只读这些日志，未重跑真实引擎/退出进程替身。该补丁跨 E 单写范围、见 A 段归属提示；真实引擎中途取消、强杀 JVM/断电仍不在已验证范围，E 的 PARTIAL 记录保留。

### 同一判定重复与不同时间必须复核

| 类型 | 项目 | 判断/处置 |
|---|---|---|
| **同一页面/同一读取内重复** | B `MoocAttemptRecords.verifyLookup` 两次评估任务行身份；C `StudyVision.fields` 的题号/题型/选项校验；A `ExerciseHostRows` 的界面行判定 | 可共享同一字段/对象与校验助手，减少重复实现；同一读取内的两次独立 DOM 验证用于证明页面稳定，不能只保留一次后仍宣称稳定 |
| **同一请求的用户界面快照与入队权威判定** | A `PersonalHost.canRetakeSpoc`（/`retakeAddress`）与 `queueExercise` 内再次调用；`retakePermit` 与 `run` 的许可检查 | 两者不是矛盾重复：前者是 FX 线程可见状态，后者必须在 worker/预留前按当前日志与截止重新判定。**合并实现、保留最终重查**；不能因为页面已显示就跳过 |
| **同一请求内可共享的资格表达式** | `MoocDelegation.retakePermit`/`run`、`ExerciseHostJournal.blocked`/`observeReceipt` | 可用一个权威判定函数返回“可续/可新开/只查回执”；但 `run` 在 reserve 前仍须用当前 `ActionJournal`、SPOC 计数和 guard 复核。D 修复 F2 时不得删掉这些最终复核 |
| **不同时间必须复核** | SPOC 打开前、回填后、提交前、提交后独立回执；B `requireFresh`/`records.confirm` 的基线 vs 第二次读取 | **保留**。平台次数、截止、计时、已有记录可能变化；`gradedAttemptConfirmsExactlyOnceAgainstFreshSpocRow`、`gradedDryRunHoldsAfterPostFillSnapshotChangeWithoutCheckpointOrClick`、`gradedRestartUsesOnlyCheckpointAndMatchingSpocRecord` 覆盖 |
| **不同时间必须复核** | 填后、自动保存等待后、SPOC 复核后、最终派发前的 `sameSelections`；填前/填后题面结构 | **保留**。这些读回保护的是自动保存和页面刷新；不是可合并的“同一判定” |
| **不同时间必须复核** | `MoocDelegation.check` 的 active、线程中断、截止、操作/修订、来源当前性；`checkpoint` 的存在性 | **保留**。A 的 `run-005` 和 B 的 `MoocSubmission` 未放宽；删除会造成过期授权或重交风险 |
| **不同时间必须复核** | 重启后 `observeReceipt`、`ExerciseClosure` 已存在时只读、`restoreCompletions` | **保留**。`lookupThenOwnerConfirmationCompletesTaskAndKeepsJournalUnknown`、`ownerConfirmationClosesTaskOnlyAfterPositiveReadOnlyRecord`、`shutdownAfterReceiptRestoresOnlyTheUnchangedTaskWithoutReplaying` 覆盖 |

## 5. 保留 / 合并 / 修正 / 删除 / 待证清单

| 处置 | 项目 | 责任线 | 验收方法 |
|---|---|---|---|
| **保留** | 所有身份、账号/课期/截止/修订绑定、活动 guard | A/B | 既有 `MoocDelegationTest`、`CourseConnectorHostTest`、`MoocOwnerListTest` 相关用例；不得用删检查换通过 |
| **保留** | 旧检查点、已认领续答、`PENDING`/`UNKNOWN` 不自动重派 | A | `newUnitWithPossibleDraftSurvivesRestartWithoutReopening`、`draftClaim...`、`gradedRestart...`、A 新增 `interruptedResumeWithoutDispatchNeverReclaimsTheSameDraft` |
| **保留** | SPOC 打开/回填后/提交前多次复核；检查点先于点击；同一时间点不需要重复的检查可共享实现但运行前必须以最新状态再核 | A/B | `MoocDelegation` 19 项与宿主 4 项（D 复现 A 最新 23/23）；插件 `gradedAttempt...`/`secondAttempt...` |
| **合并** | `PersonalHost` 的界面快照判定与入队时权威判定共享同一 predicate/Journal API；A 的 `ExerciseHostJournal` 已做结构化收拢；队列入口仍保留最终重查（UI 缓存不是授权） | A | 同一合成状态分别断言显示/入队；禁止只测界面 |
| **合并** | BASE 中 `retakePermit` 与 `run` 对资格重复计算，可由 A 的 `ExerciseHostJournal` 提供一个“读取/判定”结果，但 `run` 必须在 reserve 前按当前日志再核 | A | F2 修复测试 + 旧日志/已认领反例 |
| **合并（C 已冻结 final）** | `ReviewVision`/`DeepSeekStudy` 中题号/题型/选项范围校验与解码错误定位的重复，应由 C 在自己的重载中共享；D 不改生产代码 | C | C final 8 文件 + `ReviewVisionTest` 与混排整题图输出对照；A `run-008` 已登记 C final，D 未独立重跑其真实路径 |
| **修正（A 已修，D 复核）** | D26-01 执行中中断落盘 | A | F1 + A 原 23/26 项 + 合成九题一空续答；D 在 `run-008` 上 F1 通过 |
| **修正（A 已修，D 复核）** | D26-02 未派发首答后的显式第二次作答 | A | F2 + 原第二次作答/未知不重派测试；D 在 `run-008` 上 F2 通过 |
| **修正（待 A）** | D26-07 回填前 `NOT_SENT` 中断仍不落盘，不能重新授权 | A | F3 + `secondAttemptCanBeReauthorizedAfterStoppingBeforeFill`；D 在 `run-008` 上仍失败 |
| **删除** | **本轮不建议删除**任何生产门禁或历史 10/4 代码；历史 `Batch`/`MoocExercisePaper.history` 的 10 题四选只服务历史回顾，不应推广也不应误删 | B（历史路径） | 历史回顾既有测试；普通流程动态题数测试保持不变 |
| **待证** | D26-03 `DONE + SPOC 1/2`、D26-04 本次自动保存后“草稿”字样、D26-05 动态 DOM/公式/重复题干边界、D26-06 回执时间窗 | A/B | 需要真实只读样本或专门合成样本；先保留原行为并记录 |

## 6. 当前处置与未验项

- D 的反例保留在隔离副本，未写入共享测试树（`target-round26/D/run-001` 至 `run-005` 的 `base/` 及 `run-004/test/`）；共享根测试与生产源码未被 D 修改。原始 F1/F2 在 BASE 和 A `run-002/run-005` 失败、在 A 官方 `run-008` 通过；追加的 F3 在 A `run-008` 仍失败。测试命名为 `*Boundary26Test`，按任务书由 D 保留隔离副本交责任人，不把当前失败写成共享树预期。
- 未访问实站、个人库、账号、真实题面、模型、旧日志或数据库；D26-01/D26-02 的修复核验和 D26-07 都是离线源码与合成反例结论，不证明当前实站发生频率。D26-03 至 D26-06 明确未升级为缺陷。
- 未运行用户应用、真实任务、真实引擎或模型请求；离线 Maven 均使用既有 `.local/m2` 缓存和 `-o`。无 D 线后台任务或进程留在运行；构建仅发生在 `target-round26/D/run-001|002|003|004|005/`。
- 后续工作：A 官方 `run-008` 已冻结并由 D 复核原 F1/F2 通过、D26-07 仍失败；A 全量回归在本报告核对时未完结。B 已 STOPPED；C/E 已 STOPPED。P1 的死代码/异常吞没/信号重复索引见第 4/5 节。D 的首批报告时间与实际耗时见 REPORT。
