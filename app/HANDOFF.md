# QuietCampus 应用交接

## 第 26 轮 · 续答、防重与结果显示

入口仍在「来源 → 课程与课堂」。跟踪按钮状态先看 ExerciseHostRows 和 PersonalHost，跟踪单次授权与恢复看 MoocDelegation 和 ExerciseHostJournal。原操作号、数据库和已认领标记沿用。对新发生的第二次作答中断，回填前记录 NOT_SENT，执行中记录 UNKNOWN，不能凭中断直接重发。旧 PENDING 保留，已过检查点的操作只能查回执。D26-01、02、07 的原始反例在最终批均通过。

LiveMoocExercise 继续发整题图，StudyVision 共用题目映射。手写导出按请求和产物拆分，取消后的子进程与暂存清理由渲染线程收尾。跨模块复现、合成流程的边界和未验项见[本轮验收](../docs/agents/round26/agent-a/REPORT.md)与[源码导读](../docs/agents/round26/SOURCE-MAP.md)。

## 2027-01-02 · 第四周原草稿无头续答及第二次回执

- 正式个人工作区从来源页核对 SPOC 后，由本人点击「授权继续草稿并交卷」。主程序经后台浏览器恢复 9 题，10 张整题图请求深度思考一次，已有 9 题一致，只点选第 10 题。整卷比对五次均一致，前两次 SPOC 核对均与原记录匹配。检查点成功写入一次，交卷和确认各点击一次。首次事后只读查到有效次数 2/2，逐次回执验证通过，日志依次出现 RECEIPT_CONFIRMED、JOURNAL_CONFIRMED、RESULT_COMPLETED，耗时 110.267 秒。未复现旧拦截。未验证刷新后末题草稿保留，也不能据此判定旧故障原因。
- 正式入口由 MoocTrace 在个人目录 diagnostics 下按次写入相对毫秒、固定事件及计数，不写账号、地址、答案、题图、成绩或异常正文。续答复用原操作，仅允许原绑定和版本、回填中断且没有交卷检查点、SPOC 核实 1/2、用户单次授权。另存一次性续答标记，发现新开考页或已有勾选冲突就停。旧记录和交卷检查点保留。
- 测试 L1 共 21 项通过。基线 7465a92 加工作树，隔离副本 target-round25/A/trace，离线 Maven -pl app -am -Pcourse-web，MoocDelegationTest 18 项、CourseConnectorHostTest 2 项、MoocOwnerListTest 1 项，详见 first.log。测试 L3 使用同一副本正式 Main --personal，实际后台续答与平台回执通过。

## 2027-01-02 · 第四周第二次作答的交卷前实站检查

- 仅一次有头诊断，用户恢复原草稿并手选第 10 题。无模型调用或程序选题。隔离入口在本机绑定页面勾选作为对照，以原运行副本的提交前检查顺序执行，未调用正式工作区的写入检查点。未点击交卷，专窗已释放。
- 首次和提交前 SPOC 均为 1/2，逐次记录一致，未触发超时后人工展开。首次勾选核对、等待 2.5 秒后、复读题面后、交卷检查点前共四次均为 10/10，空题和差异各 0。题序、文字与图片变化均为 0。交卷按钮唯一、可用、位置和链接检查通过，无可见弹窗，未过截止。最后事件为 `HELD_BEFORE_CHECKPOINT=1`。本次核验的是勾选稳定性，不评估正确率。未出现新的保存提示，原逻辑不会因此停止。
- 当时运行的隔离副本在 `target-round25/A/retake`。原版 WorkspaceApplication 第 81 行传入空诊断回调，LiveMoocExercise 第 175 行对 CHECK_PLATFORM 不附阶段。MoocDelegation 第 482 行在执行前标为 FILLING，MoocExercise 第 1309 行写检查点，1318 行才点击交卷。插件 1347 行的失败阶段事件未持久化。原操作只能定位到首次回填至检查点写入成功之前，无法确认当时触发的具体条件。
- 原版 MoocDelegationTest 16 项通过，其中 secondAttemptCanBeReauthorizedAfterStoppingBeforeFill 覆盖连续两次回填前停止后再授权和检查点写入。该测试无法复原当时的实时任务状态、无头页面和并发条件。本次诊断未修改原任务、防重记录或正式代码。

## 2027-01-02 · 第四周原草稿的实站诊断（未交卷）

- 有头诊断副本复用正式整题图和深度思考模块一次，已有九题与模型一致。只补第 10 题，整卷读回 10/10，3.5 秒后仍有 10 项。用户刷新后仅第 10 题空白，手点也复现。此项验证了当前页面勾选，未证明持久保存。
- 另两次均由用户本人点选一次、刷新一次。程序仅观察，不调用模型或发起写入。第一窗捕获 1 次保存，HTTP 200、业务码 0、84 毫秒，约 75 秒后刷新回到 9 项。第二窗统计到保存请求含 10 条答案、10 条有选项，HTTP 200、业务码 0、113 毫秒。约 33 秒后刷新，返回的答卷含 9 条答案、9 条有选项，页面也为 9 项，第 10 题空白。两窗已释放，未保留请求体、题面或答案。
- 本次差异发生在官网草稿写入与再次取回之间。仅凭计数无法区分后端保存、缓存或答卷版本。不能从恢复后的 9 项反推原程序漏点第 10 题，亦不能据此认定交卷曾发出。原运行无交卷检查点，具体中断行仍未知。保留防重记录，未更改正式作答逻辑。

## 2027-01-02 · 第四周回填中止与来源页状态刷新

- 用户复查第四周第二次作答，网页已有部分勾选，第 10 题空白。经许可只读检查本机，最近操作处于 `FILLING`，没有本次交卷前检查点。正式流程没有点击交卷。旧版未保存逐题事件，无法断定第 10 题是否曾在浏览器勾选。没有再进卷、调用模型或写平台。
- 从「来源 → 课程与课堂」展开测验。成绩核对与作答请求独立触发重绘，底部显示测验名与操作，完成时更新按钮并清除临时忙碌提示。保留防重状态。停在回填且无交卷检查点的记录在重启后也显示未点击交卷。第二次作答的人工核对须能看到第二条有效提交。
- 遇到新的回填中断时，当前任务行显示读回数、最后操作和可判明的超时或并发提示。读回只代表页面当时的勾选。逐题信息随会话释放，未持久化题目或答案。
- 测试 L1 与离线 JavaFX 窗口、浏览器回放共 32 项通过。使用 `-o -Pcourse-web -pl app -am` 运行 WorkspaceTest、MoocDelegationTest、CourseConnectorHostTest 两项配对与重启用例、Round12WindowCheck#exerciseFeedbackTracksLookupAndRetakeWithoutInboxChanges 和 MoocOwnerListTest#gradedAttemptConfirmsExactlyOnceAgainstFreshSpocRow。隔离构建两批耗时 24.718 秒与 53.720 秒。离线第 10 题点击与读回先于检查点，未复现实站末题缺失。

## 2027-01-01 · 第 25 轮，单多选混排与练习工作区手写导出

从「来源 → 课程与课堂」展开已绑定公开课。带截止时间的周单元或单元测验可核对 SPOC 成绩。标题只决定是否有适配能力。实际授权仍绑定本人、来源、开课期、稳定任务键和版本。已有操作沿用原操作号。过期第二周的旧练习入口独立保留，不自动启用。

正式路径为 `LiveMoocExercise.solveAndStage` → `DeepSeekStudy.graded` → `ReviewVision.decode` → `MoocExercise.stageSelections`。每题一张重排 PNG，模型启用深度思考。提示给出题数和规则，题文只在图中。本地依据题号、单选或多选和本题选项数验证答案。集合比较忽略字母顺序，缺失或无效的选项在回填前停止。旧历史卷仍按十题四选处理。

应用仅记录阶段，区分登记、到达题面、开始回填和交卷前检查点。重启后未核实的操作保留待核对状态。点击或自动保存均不能确认交卷。只读核对必须与原操作对应才自动完成。第五周配对、第六周续答的历史证据不算新任务实测。第 25 轮只读清单没有第七单元。

练习工作区「作业与小测 → 作业排版 → 手写导出」支持 A/C/E，默认 C，保留原 PNG/PDF。仅专用本机环境可用。启动前设置 `QUIETCAMPUS_HANDWRITING_PYTHON`、`QUIETCAMPUS_HANDWRITING_SCRIPT`（仓库内 `app/src/main/handwriting/layout_render.py`）和 `QC_HOLOGRAPH_RUNTIME`，均为绝对路径。运行目录须为已准备好的可写 Holograph 与 TeX 副本。标题用汉字，正文为汉字段落和独立双美元符号公式。个人工作区不新增此入口，不会上传文件。

详见[第 25 轮验收](../docs/agents/round25/agent-a/REPORT.md)和[桌面实测](../docs/agents/round25/agent-e/REPORT.md)。

## 2027-01-01 · 第 24 轮，SPOC 课程配对与完成状态

入口在「来源 → 课程与课堂 → 展开测验」。首次可以用「核对 SPOC 成绩」只读配对。查分或正式预检核验成功后，应用在本机加密工作区记住该账号、来源与课期的列表入口。同课后续周次直接使用，仍保留逐次授权与后台归属核验。「更换列表网址」只核对成绩，核对失败保留旧值。没有从公开课地址推算班级，也不从旧交卷摘要还原网址。

正式工作区调用 `LiveMoocExercise.runner(STANDARD, events)`。普通新任务默认无头，既有说明页的单独续行授权保留可见路径。诊断复用同一编排，可指定 VISIBLE、RECOVER、RECOVER_HOLD。后两者仅用于另行授权的已有勾选场景。停交仍会回填，可能产生平台自动保存。各模式共用 `MoocDelegation` 的防重记录和核验，不允许靠切换模式重发未知操作。

关闭工作区时等待执行线程结束记账。重开只补记已核实或本人确认过、对应原任务且版本没有变化的完成状态。单纯查到成绩不能补记，用户主动重开过的本地任务也不会被改回完成。本人确认后继续查分保留原自动操作日志，不重复报完成。

第五周已用正式配置只读配对并经独立进程读回。第六周沿用旧证据。新任务从正式应用无头执行到提交、自动核验并重启的现场仍待验。详见[第 24 轮验收](../docs/agents/round24/agent-a/REPORT.md)。

## 2027-01-01 · SPOC 未知操作的异常收容（人工确认）

`0f04730` 增加一条异常恢复路径，仅用于本地自动小测操作仍为 `CHECK_PLATFORM` 的 SPOC 成对任务。在「来源 → 课程与课堂」展开课程，先点「核对 SPOC 成绩」并填写该测验的 SPOC 列表地址；只有只读回执显示有效提交次数大于 0 时，才出现「人工确认收口」。弹窗明确提示原自动操作结果仍未知；本人确认后程序再次只读核对，仍查到有效提交时才写入任务级 `ExerciseClosure`，并把对应的开放任务标为完成。

`ExerciseClosure` 使用按任务键派生的哈希键，只保存确认时的有效提交次数、总上限和确认时间，不保存题目、答案、列表 URL 或账号。旧 `ActionJournal` 记录不转换状态，仍保持 UNKNOWN/PENDING；自动处理和再次确认均会被拒绝，平台没有写入、没有重交。重启后直接显示 `OWNER_CONFIRMED`；若尚未人工确认，重启后需重新只读核对才会再次出现确认按钮。

界面文案为“平台记录已由本人确认，本任务已收口；原自动操作结果仍未知，程序不会重交。”本次只覆盖 SPOC 成对未知提交，其他自动路径没有新增人工收口。没有对真实第六周旧记录执行新入口，主程序仍保留原“操作结果待核对”，由本人打开应用后使用。

离线验收：`MoocDelegationTest` 13 项、`CourseConnectorHostTest` 25 项、`WorkspaceTest` 12 项，共 50 项通过；覆盖有效/零提交、重启、旧日志不变、任务完成、界面状态和自动重派阻断。均为合成/模拟运行，没有实站人工收口。

## 第六周 · 2027-01-01 题面快照门禁移除与提交成功

- `176f744`、`43c94f4` 移除 `MoocExercise.currentQuestions` 与首次暂存题面的一致性门禁。先只移除了回填后的调用，预填阶段仍会阻断；完整移除后，文本、选项数量和图片部件差异只记计数，不再阻止回填或提交。
- `0ff275b` 将 SPOC 列表明细展开等待从 6 秒放宽到 12 秒；`30fdaca` 将实时读取的内部两次采样从“整题完全相等”放宽为“文本和部件结构一致”，图片 PNG 字节差异只记录 `REVIEW_IMAGE_BYTES_CHANGED_ROWS`，文本或结构变化仍以 `INVALID_DATA` 拒绝。
- 同一已开始作答的受控端到端：前三次完整跑批都未派发，均记为 `NOT_SENT`（分别止于 SPOC 明细 6 秒超时、预填题面快照门禁、同一次读取内相邻两次图片字节不一致）。第四次 `diagnostic/23/sixth-complete-4` 在已有 9 个勾选上完成 10 题回填和读回，模型新增 21,730 微元；回填后复读仍有 4 题 8 个图片部件字节变化，按新规则记录 `GRADED_QUESTIONS_UNBLOCKED_CHANGED=1` 后继续。
- `SUBMIT_ISSUED=1`、`SUBMIT_CLICK=1`、`SUBMIT_CONFIRM_CLICK=1` 各出现一次；`SUBMIT_CONFIRM_MATCH=1`，提交检查点一次。平台回执确认有效提交 **1/2**，独立只读复查仍为 1/2，诊断记录为 `CONFIRMED`。账本累计 **366,036 微元**。主程序原“操作结果待核对”记录未改，专用浏览器已释放。
- `diagnostic/23/sixth-complete-2` 与 `-3` 曾因诊断宿主在数据库关闭后才尝试收尾而停在 `PENDING`；两份事件日志都没有提交事件、也没有诊断检查点记录，且平台只读为 0/2，随后按该证据转为 `NOT_SENT`。三个未派发操作号的模型新增依次为 16,514、40,090、15,250 微元。
- 离线定向：新增实时稳定性用例验证“仅图片字节变化可通过、文本变化仍拒绝”；此前题面快照移除的合成停机用例与正常自动提交用例均通过。剩余未知点：图片字节为何会变化尚未查明，当前只是不再让它阻断流程。

## 第六周 · 2027-01-01 提交前断点诊断

- `4d5c2db` 为 GRADED 预提交阶段增加逐项事件（`SELECT_*` 汇总、`SUBMIT_MATCHES/ENABLED/SAFE`、`PRESUBMIT_*`、`WRITE_STOP_PHASE_*`），并增加仅诊断使用的 `openGradedRecoveryDryRun`：全部校验通过后也会在提交检查点之前返回 `UNKNOWN`。正常自动队列不调用该入口；事件只含名称和计数。
- 离线 L1：`MoocQuestionFragmentsTest` 的选项汇总用例与 `MoocOwnerListTest` 的诊断停机用例通过；后一用例确认 `PRESUBMIT_DRY_RUN_HELD=1` 时检查点回调 0 次、提交请求 0 次。既有正常自动提交、恢复资格和已有答案恢复 3 项复测通过。
- 实站一次诊断：登录后仍是同一已开始作答，进入时已有 9 个勾选。模型调用一次新增 14,698 微元，账本 272,452 微元。10 题回填读回，两次 `SELECT_MATCH=1` 均通过，提交前 SPOC 检查仍为 0/2。随后 `currentQuestions()` 复读出现 `GRADED_QUESTIONS_CHANGED=4`、`GRADED_QUESTIONS_PROMPTS_CHANGED=4`、`GRADED_QUESTIONS_CHOICES_CHANGED=4`、`GRADED_QUESTIONS_TEXT_PARTS_CHANGED=0`、`GRADED_QUESTIONS_IMAGE_PARTS_CHANGED=8`、`GRADED_QUESTIONS_PART_COUNTS_CHANGED=0`、`GRADED_QUESTIONS_MATCH=0`，并以 `WRITE_STOP_REASON_INVALID_DATA=1`、`WRITE_STOP_PHASE_REREAD_QUESTIONS=1` 停止。失败条件是暂存题面和选项的图片部件与回填后复读不一致（8 个图片部件变化、文本变化为 0），不是第 10 题、不是最终选项读回，也不是提交按钮。
- 本次没有出现 `SUBMIT_MATCHES`、`SUBMIT_ISSUED`、`SUBMIT_CLICK`、`PRESUBMIT_DRY_RUN_HELD` 或 `DISPATCH_CHECKPOINT_ATTEMPT`；诊断记录 `diagnostic/23/sixth-presubmit-1` 为 `NOT_SENT`。主程序原“操作结果待核对”和此前诊断记录均未改动。专用浏览器已释放，未修复、未重交。

## 第六周 · 2027-01-01 自动入口续跑与登录失效收容

- `440c9b2` 删除 SPOC 自动入口对独立完成/诚信声明的阻断，并自动处理说明页的开始控件；计时、付费、草稿和回执边界保留。首次正式主程序自动运行已通过说明页、自动开始、10 张整题截图、DeepSeek 深度思考（新增 136,350 微元），前 9 题回填，第 10 题未选中即停止。主程序记录“操作结果待核对”，SPOC 查询为 0/2，本机无 `mooc.sent.*` 检查点。用户人工复核确认 9 题已填、第 10 题空白、未提交。
- `9b39536` 增加仅供受控诊断使用的 `MoocExercise.openGradedRecovery`，允许同一已开始作答并保留已有勾选；正常自动队列不使用它，且进入模型前仍要求存在已勾选答案。受控宿主续跑时确认原作答有 9 个勾选、10 题字段一致；模型返回并回填全部 10 题（事件日志 `READ_BACK=1..10`、`FILLED=10`），随后在提交前校验阶段出现 `WRITE_STOP=1`，未写提交检查点、未点击提交。诊断记录为 NOT_SENT，模型新增 18,242 微元，总账 257,754 微元。收尾只读查分再次遇到 `LOGIN_REQUIRED`，提交后的 SPOC 计数未完成复核；提交前检查为 0/2。
- `d0a3a7c` 对自动化小测打开列表时发现的登录失效单独返回 `Result.LOGIN_REQUIRED`，不创建作答/防重记录；界面显示“平台登录已失效……重新登录后再发起”，登录后可重新授权。作答已经开始后的登录失效仍沿用保守记录语义；不自动登录。定向 `MoocDelegationTest` 12 项、`WorkspaceTest` 12 项通过。
- 当前两份作答相关记录均不能再自动重交：主程序保留第一次的待核对状态；诊断宿主保留第二次的 NOT_SENT 记录。需要先确认最后这次没有从其他路径提交，并另行决定是否修复提交前校验。专用浏览器已释放。

## 第六周 · 主程序实站验证未完成

使用当前工作树离线构建 `app -am -Pcourse-web -DskipTests package`，由 `Main --personal` 进入「来源 → 课程与课堂」，通过目标单元测试的一次性授权启动。正式入口在进入作答前返回 `PLEDGE_AND_GRADE`。未代确认声明、未触发模型请求、回填或提交。随后同一应用的「核对 SPOC 成绩」已返回零次有效提交，与处理前一致。防重记录保留，未重新进卷。实站权限不延续。

界面提示中的“与清单不一致”缺少依据。`MoocExercisePaper.entryStop` 只检测页面上的诚信声明和计分关键词，未对清单做冲突比较。此次验证仅证明应用内发起、入口停止和只读查分可用，自动交卷与新增回执关联仍待实站验证。

## 第五周后 · 单次自动处理与成绩核对

带网页组件的个人工作区进入「来源 → 课程与课堂」，展开已绑定的近代物理清单。对支持的单元测验选择「核对 SPOC 成绩」或「加入自动处理名单」，填写对应 SPOC 测验与作业列表网址。后者仅授权当前任务一次。未默认添加任何任务。

WorkspaceView → PersonalHost → LiveMoocExercise → MoocDelegation。正式求解采用第五周实验的整题重排方式。每题一张 PNG，图中含 Q 题号、题干、题图和 A–D 选项。单次用户消息仅有 10 个高分辨率图片块，原始文字仅在本机参与排版和隐私检查。系统指令要求按题号返回 JSON，DeepSeek 启用高强度思考。历史复盘输入不变。新版只做了离线核验。加密工作区保存防重状态、提交前时刻、次数上限和列表地址摘要。重启后可用原地址只读复核。RECORDED 表示平台已有成绩，只有本次操作与独立回执相符才进入 COMPLETED。结果未知时不重交。

基于 724f895 及既有工作树，JDK 25、Java 21 目标。测试 L2 定向共 16 项通过，77 秒。调整已有成绩显示与截止复查后仅复测应用和桌面相关 13 项，8.8 秒。未从桌面界面实站交卷。插件只读验证见 [MOOC 交接](../plugins/mooc/HANDOFF.md)。

```powershell
& .\mvnw.cmd -o -B -ntp "-Dmaven.repo.local=$PWD/.local/m2" '-Dqc.buildDir=target-r22receipt' -pl app -am '-Dsurefire.failIfNoSpecifiedTests=false' '-Dtest=WorkspaceTest#exerciseStopMessageDistinguishesTheStartPageFromSubmission,MoocOwnerListTest#exerciseIsExplicitAndDoesNotTurnOldHistoryIntoAReceipt+gradedAttemptConfirmsExactlyOnceAgainstFreshSpocRow+receiptRequiresSameAttemptMinuteAndScore,MoocDelegationTest,ReviewVisionTest' test
```

## 第十八轮后 · 第三周自动化小测

2027-01-01，用户批准第三周单元测验的自动化实站全流程，模型费用上限 1 元。一次性宿主已走到图文模型作答、10 题回填读回、提交和确认点击；未取得平台独立成功回执。用户后续人工确认确认弹窗确实存在，且过期测验的有效提交次数不会随提交变化。**该测验保持防重 UNKNOWN，不再重试。**

`MoocDelegation` 只在用户另行明确续次且此前记录均不阻止派发时允许新一代操作号，保留同一 effect/binding。普通工作区未开放第三周图文自动入口；完整实验宿主和日志在忽略目录 `target-round18/A/`。费用新增 20,352 微元，详见[报告](../docs/agents/round18/agent-a/REPORT.md)。

## 第十六轮后 · 第三周历史卷试答

2026-12-31 北京时间 21:49，单次调试入口通过[插件只读核对](../plugins/mooc/HANDOFF.md)后关闭官网专窗。仅在内存将 7 道已去标识的完整纯文字题及选项转为 Markdown，调用 DeepSeek 一次，按本地用量账本结算 2,796 微元（0.002796 元），两窗合计未超过 1 元。未发送图片、历史选择、成绩、解析或平台标识。

模型返回的 7 项选择全部可解析。按原题序在独立的断网空白副本试填并逐项读回，7 项一致，3 道含图题未动，副本请求 0。仅验证选择与控件对应，未核对答案正确率。没有官网作答、交卷或回执，未标记任务完成。此单次调试不启用后台试答，不复用本次许可。

## 第十六轮后 · MOOC 测验说明页

实站定位见[插件交接](../plugins/mooc/HANDOFF.md)。本人操作的调试使用独立一次性记录，必须原操作同修订且未送出，不能清除旧记录、重试未知结果或覆盖原回执。普通工作区无自动重开入口。现场诊断版记录 MANUAL，费用增量 0，未回写事后推断。

修复后 LiveMoocExercise 将说明页、独立完成、计分冲突、两者并存分别交给宿主。只保存停止类别，按操作标识关联到加密工作区。来源页对旧记录提示核对次数和作答规则，新记录按原因提示。新流程经过断网回放和临时库重开，未使用真实工作区重启验证。

JDK 25 按 Java 21 增量编译。MoocDelegationTest，MoocOwnerListTest 的 introductionStopsBeforeTheSecondButtonWithoutTimingOut 和 thirdWeekNeedsAnExplicitAttemptAndFreshReceipt，MoocQuestionFragmentsTest 的 onlyOwnerEntryCountsAndInstructionsStayReadOnly，WorkspaceTest 的 exerciseStopMessageDistinguishesTheStartPageFromSubmission 合计 11/11 通过，24.081 秒。未跑全量回归。

## 第四轮 · B06-r1 集成候选

入口仍为个人工作区的「来源」。私聊即时提醒，群聊按已保存规则处理。保存后显示读回的值，失败恢复原选择。仅在托盘启用且就绪时，最小化或关闭可留在后台。断线超过 24 小时的缺口提示保留至本窗口退出，旧历史请在钉钉核对。

- 受管 DWS 同类订阅保持互斥。未监听的私聊和白名单群以 4 秒为目标间隔，其余定时补拉为 120 秒。每秒至多发起一轮、同时至多四轮，失败退避。真实耗时还含事件合并、队列、身份复核和进程调用。
- 开发验收可临时设 JVM 参数 `-Dquietcampus.chatDiagnostics=true`。CHAT_QUERY 记录触发类型，CHAT_CAPTURE 记录发送至采集，CHAT_PENDING 只计队列，CHAT_PRESENTED 只计在可见窗口首次成为当前项。无时间证据不推算。诊断默认关闭。
- 两私聊两群的无网络耗时模拟中，120 秒内查询轮数由 8 增至 64，两个目标消息发起查询的最坏等待降至 3 秒。非实机延迟。现场仍需验证进程负载、五秒弹窗目标、真实休眠与托盘。先前试用版的现场样本见下文，不能代替本版验收。
- 按每轮成功单页估算，历史查询前后各校验一次身份，64 轮对应 192 次子进程启动，未含订阅和重试。优先与普通都到期时，连续 3 次优先后留给普通 1 次。64 群每轮 8 秒的启动模拟中，白名单群第二次查询从第 128 秒提前至第 9 秒，前 120 秒查询数保持 61。还需观察真实进程开销与跨页请求预算。
- 包指纹、B01 退修、交错重放、断线和合成窗口结果见[第四轮验收台](../docs/agents/ACCEPTANCE.md)和[B 线报告](../docs/agents/agent-b/REPORT.md)。

## 2026-12-30 · 第三轮钉钉试用

基线 `db1baade46f833ff3f61c5917644cc8d84dd0021`。依据[第三轮任务书](../docs/development/round3/main.md)、[DWS 实验与授权记录](../docs/tasks/delivery.md)和[钉钉插件说明](../plugins/dingtalk/README.md)。正式传输沿用 DWS 只读历史与临时事件，事件只唤醒对应来源，定时补拉独立保留。没有发送消息、外部模型请求、附件下载或新增账号授权。

- **A7 PASS（离线、正式窗口）**。个人工作区 → 来源 → 管理钉钉会话。可按会话切换群规则、明确勾选后核对新增与停止，随时关闭放弃。点击同意才读取目录，3 分钟有效，确认再复核组织、账号、同名及会话身份。允许停止全部，最多 64 个。已有卡片可修改别名、暂停、恢复。新增按独立时间起算，移除时先阻止迟到提交、关闭订阅并移出可见范围。原记录保留在密文内。再次添加建立新身份和新进度，不重放停止前的消息。
- **A8 PASS（合成）**。私聊与白名单群在专注时也提醒。普通群进简报，黑名单群及可确认的本人消息只进收件箱。人工跟进保留独立临期提醒。无法核对发送人时私聊可能提醒本人消息。通知全局开关与隐藏标题继续生效，切换规则不会重放历史。来源页显示连接和上次成功时间。每两分钟调度，实时订阅按账号及会话类型排队，离线补拉至多 24 小时，超过后可能漏消息。
- **A9 PARTIAL（实机）**。原授权一群一私聊首次补拉群新增 0、私聊新增 1。两个事件通道均 LISTENING，此轮未观察到新事件。退出首次发现 DWS 预演另含 `all=false` 和 `dry_run=true`，旧保护逻辑拒绝，临时订阅自然过期后确认数量为零。用虚构编号核实字段类型，加入预演完整性和负例测试。修正后重验两路 CURRENT、LISTENING，新增均为 0，加密重开计数不变，DWS 回查两种订阅均已退出。

### 试用版现场补验

- **真实私聊和白名单群弹窗通过（用户目视确认）**。在本机 Windows 试用版的个人工作区中，用户自行完成新增私聊及三人群提醒设置，确认两类真实来信均出现 QuietCampus 弹窗。原绑定保留，未代发测试消息。
- **本机只读复核**。仅统计本次启动后新绑定的两个会话，截至用户确认时，私聊和白名单群各持久化 2 条消息。按完整消息键和修订号匹配，每条各有 1 条提醒记录，首次复核时均已领取 1 次。领取数不等于用户看到的窗口数。4 条的发送方方向均未知，不能据此判断本人消息过滤效果。
- **发送至采集时间差**。按同一修订的 `private_message_facts.sent_at` 和 `items.observed_at` 计算。私聊 3.857、4.094 秒，白名单群 42.885、97.885 秒。采集时刻由插件读完一页后记录，早于实际弹窗。两端时钟可能有偏差，不能将这 4 条样本外推为稳定延迟。
- **群聊延迟**。两条群消息发送相隔 55 秒，采集时间戳完全相同。两条私聊发送相隔 19 秒，分两批采集。当前 `DwsEventSlot` 对同一账号的多个群串行分配监听，`PersonalHost.pulse` 每 120 秒补拉一次。群聊表现符合等待补拉的情形，缺少每次读取的触发原因，尚不能确定是轮询、事件唤醒还是手动刷新。
- **仍待核对**。A 线下一步用不含内容和身份的计数区分读取触发原因，优先缩短白名单群在轮转等待期间的延迟。复测时分开记录发送、采集和实际显示时间。下次正常重开时检查已确认的提醒是否重复、原绑定和白名单是否保留。未确认或稍后提醒的记录可能再次出现。建议保留钉钉原生通知。

### 集成结果

四线按原基线复核报告。B 的 MOOC 为 36 项，C 的雨课堂为 77 项，D 的 QQ 与微信合成检查分别 71、70 项。D 的自建窗口实验另行通过，隐藏期间替换消息不可完整回放，暂缓个人消息采集。仅上述研究线按五个文件单独提交，无真实客户端读取。

集中构建只执行一次 `& ./tools/dev.ps1 workspace-smoke -CourseWeb -Offline`，860 项 JUnit 全过，构建耗时 2 分 19 秒。工作区、三类扩展和学习窗口重启通过，学习窗口累计 330 项检查。正式网页目录只读实测两平台均 UNAVAILABLE，修正静态资源路径后定向运行 4 项相关测试通过，复验仍未匹配。无任务清单或日志成功证据，未入课。参见 [MOOC](../plugins/mooc/HANDOFF.md) 和 [雨课堂](../plugins/yuketang/HANDOFF.md) 的第三轮 L2 记录。这两处最后的网页调整没有重跑全套，钉钉试用镜像不带教学驱动。

### 复现与试用

- 主线 `& ./tools/Test-DevelopmentLane.ps1 -Lane main` 基线应用 117 项，结束加 `-Delivery` 用时 78 秒，应用 128 项、钉钉 108 项、契约 13 项，含 DingTalkCenterTest 10 项。检查其他线报告后才增加集中诊断，验收阶段清单与独立交付的源码摘要分开。
- 合成窗口用构建的应用类、测试类和依赖，JavaFX 模块路径沿用 workspace-smoke，增加 `-Dqc.onlyChatWindows=true` 调用 `org.quietcampus.app.StudyWindowCheck`，传入尚不存在的临时目录。42 项通过，覆盖管理、规则、弹窗、阅读、筛选、重开、撤销，目录只读一次。实机核验用当前用户明确选定的 DWS 和 `PersonalCheck --enrolled-pair`，仅适用于原始绑定恰好是一群一私聊且当前范围未变化的本机，禁止在自动化测试中启用。
- 本机双击 `.local/QuietCampus-DingTalk.cmd`，仅为此进程指定开发机 DWS 路径，直接启动个人工作区。本机试用镜像位于 `.local/release/04/2945cba6657c/便携 应用/QuietCampus`。重建可用 `& ./tools/release/Build-Portable.ps1 -BuildDir <隔离快照>/app/target-app`，再用 `Test-Portable.ps1 -Image <镜像目录>`。无 Java 环境路径的启动、自检、收件箱筛选均通过。额外检查本机启动入口在空白目录显示首次授权页，未请求真实目录。单独移动 EXE 时需携带整个镜像，并显式设置 QUIETCAMPUS_DWS 或使用当前用户应用的 Tools 目录。包内不含 DWS、网页驱动、凭据或数据。
- 工作区使用原 DPAPI 密钥及加密数据库。未保存会话选择时从原始绑定迁移，此后以库内 `dingtalk.selection.v1` 为准。旧版不认识停止记录，禁止在同一库上降级混用。教学入口仅启用公开课与雨课堂，SPOC 保留既有密文，不切换、不补拉。

## 2026-12-30 · 第二轮个人教学来源

以[第二轮契约](../docs/development/round2/README.md)、[主程序验收表](../docs/development/round2/main.md)与[选型记录](../docs/development/references.md)为准。本轮用户批准 A、B、C 并行，三线共同基线 `f179362`。上游实现只用于选型，真实登录不交给第三方程序。历史提交状态 UNKNOWN，不重做。

### 独立开发与验收

- **A4 PASS（合成）**　个人工作区 → 来源 → 管理教学来源。新 `CourseConnectorHost` 仅接收显式工厂，固定三种入口和两个浏览器专用目录。初始关闭。唯一课程匹配后核对本机账号显示名、课名与期次，二分钟单次票据，二次同意后仅写入该个人加密库。缺驱动、缺目录、账号变化、重名、登录失效及忙时拒绝。暂停和恢复沿用独立来源的加密设置，避免改变原钉钉绑定。暂不提供直接换绑。
- **A5 PASS（合成）**　`PersonalSync.connected` 为宿主装配入口，`LiveCoursePort` 复核插件标识、版本、LIVE、无输出、来源与记录类别。按平台串行操作，两个入口独立保存。钉钉实时订阅只接收钉钉来源。首次打开、每两分钟轮询及手动刷新经过原调度器。课堂日志只进简报，开课提示不自动生成任务。开课通知按来源和事件键去重，已确认的同键修订不重投。测试覆盖改期、乱序、游标拒绝、错源、故障保留、回放、加密重开、跨工作区及暂停恢复。
- **A6 PASS（合成）**　个人任务详情中的只读回顾使用独立窗口，限定当前证据，不打开练习工作台。读取前按平台在当前用户库占用一次额度，取消或失败也不自动重试。只接受一题单选，雨课堂不申请 PREVIEW。撤权、任务失效和关闭都会清空窗口。合成题用 DeepSeek 接口替身核对 Markdown、请求号及完整回复，跨两种断网副本回读 Q1=B、Q2=AC、Q3 留空，错误请求号、缺题被拒绝。未发出模型请求。
- **证据**　`& ./tools/Test-DevelopmentLane.ps1 -Lane main` 基线 app 107 项，结束加 `-Delivery` 后 app 117 项含新增 10 项，公共契约 13 项，耗时 73 秒。定向 JavaFX `StudyWindowCheck` 检查 39 项。首次重启检查暴露测试替身按采集时钟移动同版截止日，修正合成样本后通过。三线 `-CheckReport -Delivery` 均先于集成改动通过，B 有 26 项、C 有 66 项。机器报告仅说明各自交付时的离线状态，集成结果另计。

### 联调入口

默认模式不加载网页驱动。开发机带网页组件可运行 `& ./tools/dev.ps1 start -CourseWeb -Offline`，选择个人工作区后手工核对需要的入口。首次个人设置仍依赖原 DWS 工作区。专用 Chrome 必须已登录且未被其他进程占用。真实回顾不进入草稿、答案、导出或模型流程。测验按钮只发起权限检查，缺少被动回顾证据时不可读取。目录核验工具 `CourseDirectoryCheck` 仅在显式传参时运行，运行常规测试不会访问账号。

### 第二轮 L2 合成验收 PASS

- 审查 [Astra B](../plugins/mooc/HANDOFF.md) 和 [DPSK C](../plugins/yuketang/HANDOFF.md) 后，`WorkspaceApplication.connectors()` 在浏览器组件存在时显式装配两工厂。在未确认入口上不启动读取。未自动扫描插件目录，未引入旧教学模块。
- `& ./tools/dev.ps1 workspace-smoke -CourseWeb -Offline` 只执行一次。JUnit 826 项全通过，跳过 0、失败 0、错误 0。构建耗时 77 秒。扩展提供者 3 个，2 次合成批准，重启阻止重放。正式窗口完成消息、任务、提醒、专注、暂停和重启。学习窗口累计 330 项检查，含本轮 39 项。合成直播来源接到正式工作区并加密重开，全程未使用真实题面。
- 从同一构建的运行路径移除 Playwright、driver、driver-bundle 后单独启动，`CourseDirectoryCheck --without-driver` 确认没有创建工厂，隔离目录 `Main --ui-smoke` 得 3 项、筛选后 2 项。包含组件时 `CourseDirectoryCheck --factories` 检查到两个工厂。未重新打包或发布。

### 第二轮 L2 实站只读 BLOCKED

Windows，JDK 25.0.1，Playwright 1.55.0，已授权的两个专用 Chrome。集成构建的应用与测试类路径执行 `org.quietcampus.app.CourseDirectoryCheck --authorized-directory-only`，仅一次，明确传参才会核对目录。两个平台并行，MOOC 和 SPOC 共用同一专用目录并串行。只输出枚举和耗时。浏览器进程总数检查前后均为 14。

| 入口 | 目录结果 | 耗时 | 课程或课次详情 |
| --- | --- | --- | --- |
| 中国大学 MOOC | UNAVAILABLE | 35.846 秒 | 未打开 |
| 同步 SPOC | UNAVAILABLE | 25.945 秒 | 未打开 |
| 雨课堂 | UNAVAILABLE | 10.753 秒 | 未打开 |

未获得可唯一核对的候选。无真实绑定、任务清单、课堂日志、题面、模型调用、进入课堂、签到、平台写入或回执。未添加定时任务。登录态、页面结构和资源拦截尚无法区分。未扩大请求许可或再次访问账号。后续优先增加按页面阶段、资源类别和失败原因计数的脱敏诊断，先回放目录再单独核对实站，身份不明时由用户在本机确认。空清单必须有完整目录证据。

集成后复查发现有开课信号时，直接拒绝打开卡片会使已核实的公告随本轮日志失败丢失。由雨课堂插件改为仅返回公告并保留原日志游标，日志和任务状态未知。只补跑受影响的 `YuketangConnectorTest` 17 项，全通过，含新增用例。未将定向结果重复计入上面的 826 项。

## 2026-12-30 · 三线审查与桌面联调

用户批准结束独立阶段后单线实施。审查用[公共样例及边界](../docs/development/README.md)、[平台选型及已验证范围](../docs/development/references.md)和[验收清单](../docs/tasks/coordination.md#平台调研与集成验收)。三个独立提交分别为主体 `7015a9a`、[MOOC](../plugins/mooc/HANDOFF.md) `c1ec41a` 和[雨课堂](../plugins/yuketang/HANDOFF.md) `6815d78`。以下结论仅适用于离线体验。

### 装配与审查结果

- 主体保留原基础样本的选择，给两个新插件各自增加显式启用入口。只有点击[来源页按钮](../docs/delivery/windows.md#从课程任务进入练习)后才同步相应样本。按插件记住启用选择，按完整来源保存暂停和同步状态。退出时宿主关闭教学适配器。个人工作区的钉钉路径、旧库和授权不变。
- MOOC 在 `f3227da` 接入，`d6420fa` 增加可回顾的填空和多行简答。即使内容学期、测验名和本地编号相同，公开课与班级课的任务状态、草稿及恢复点也独立。两个入口各含四条记录。活动报告与互评可查看依据，未开放题面。样本选择题的演练回复不能用于文字作业。
- 雨课堂目录取消列出某份测验后，原插件仍可能从旧缓存打开题面。先用 `QuizPreviewTest.absentEntryRevokesCachedPreviewWithoutInventingDeletion` 复现，再在 `9af0a99` 修复。完整目录缺项立即撤销该来源的访问，保留历史记录。演练控件读写串行。
- `1c4e237` 装配 `YuketangPractice`，合成传输交给实际插件处理历史、倒序两页题面、开课和重复来题事件。重开后重放固定帧重建目录，收件箱及提醒回执经加密保存。验证不重复投递已确认提醒。未实现任意实站事件流的重启恢复。课堂日志、收到开课事件、本人入课和签到各自独立。

### 可复现验收

Windows x64、PowerShell 7、JDK 25.0.1、Java 21 语言级别。独立阶段的 A 线验收见下文，B 线复验模块 15 项，C 线复验模块 49 项，各自另有公共契约 7 项。合并后按下表分别验收，重跑的用例不累加。

| 范围 | 方法及结果 |
| --- | --- |
| 默认工程 | `& ./tools/dev.ps1 verify -Offline` 通过 783 项，错误、失败和跳过均为零。含 app 107、MOOC 15、雨课堂 50。 |
| 宿主与加密库 | [CourseWorkspaceTest](src/test/java/org/quietcampus/app/CourseWorkspaceTest.java) 12 项，含撤权、登录失效、来源间隔离、错误回读、写入草稿后重启、雨课堂目录恢复和重复事件。 |
| 正式桌面窗口 | `& ./tools/dev.ps1 workspace-smoke -Offline` 通过工作区和扩展检查。[StudyWindowCheck](src/test/java/org/quietcampus/app/StudyWindowCheck.java) 累计 291 项，覆盖三个来源各试填两题留一题、不同手工答案重开不串用、两道文字作业正确回读。截图位于 `app/target-workspace-smoke/study-*/platform-*.png`。 |
| Windows 本地构建 | 按[交付说明](../tools/release/HANDOFF.md)构建 0.2.0，包内 17 个 JAR，不含浏览器测试框架。安装器自测在新目录校验 194 份文件，便携入口、离线选择、密钥缺失不覆盖与恢复重试均通过。使用包内运行时在专用副本重跑课程窗口，`PACKAGED_PLATFORM_WINDOW_OK totalChecks=291 scopes=3 reopened=true sends=0`。未在个人目录安装或发布。 |
| 源码包重建 | 从 `71750cb` 导出白名单 398 份文件，按[交付复验记录](../tools/release/HANDOFF.md)在空目录构建。含旧教学模块的 11 个模块共 823 项通过，跳过 0，另验收扩展示例的三个提供者、两次读取与重放、两条模拟命令和重载。 |

### 下一步与边界

本轮没有接触真实课程、模型、平台控件、提交或回执。两个插件均仅开放 DEMO，旧 `plugins/teaching` 仅作可选构建对照。先由后续平台接入负责人用已授权的专用会话独立验证身份、课程与清单，再检查同名入口及安全回顾页，遇到计次或自动保存先停止。雨课堂须另验真实课次及事件恢复。不得按课堂日志推断出勤，也不得重试历史结果未知的提交。跨平台的模型调用和写回另行验收。

---

以下保留独立阶段的记录与当时的交接安排。

## Astra A · 2026-12-30 · 主体离线验收

按[主程序任务书](../docs/development/main.md)独立实施，代码起点 `0ad2ef6`，技术准备基线 `8abcdbe`。采用[选型记录](../docs/development/references.md)中的只读清单、任务判断与本地演练分离设计。按[平台验收清单](../docs/tasks/coordination.md#平台调研与集成验收)划分证据。本轮是宿主本机合成数据、JavaFX 实窗及内存空白控件验证。未加载第三方实现或 B、C 代码，未接账号、实站、真实控件、模型、提交或独立平台回执。未暂存、提交、推送。

### 三步体验

1. 仓库根目录用 PowerShell 7 运行 `& ./tools/dev.ps1 practice -Offline`。在「来源」点击「加载教学样本」。首次启用会在离线工作区记录这个选择，重开后无需重复添加。默认两条钉钉来源和五条消息不变。
2. 去「简报」搜索「波的叠加」，看来源和采集时间。去「任务」搜索「数学小测」，核对来源依据，点「查看课程测验」。可先选「演练示例答案」，回读两题、留空一题，当前草稿不动。
3. 亲自选择第一题 B、第二题 A 和 C、第三题留空，点「试填我的答案」，再点「保存草稿」。退出并重新打开同一离线工作区和任务，核对选项。保存与试填不修改完成状态。可在「来源」独立暂停或恢复同步。

### 验收记录

以下方法名除特别注明外均属 [CourseWorkspaceTest](src/test/java/org/quietcampus/app/CourseWorkspaceTest.java)。

| 验收 | 结果 | 复现与观测 |
| --- | --- | --- |
| A1 多来源与失败隔离 | 通过 | `loginBadPageAndTimeoutKeepEarlierRecordsWhileSiblingAdvances` 覆盖登录失效、错来源整页、超时、重开与恢复，保留旧记录、游标、上次成功时间。另一个账号同范围同题号正常刷新。`liveDuplicateOrMislabeledProvidersCannotBeAddedToPractice` 拒绝 LIVE、重复插件及错误绑定。 |
| A1 启用范围 | 通过 | `independentPauseInvalidatesDelayedReadAndPersistsByAccount` 和 `restoringTheSameBindingDoesNotReviveAnOldWindowOrAPausedSelection` 验证暂停只影响选定账号。恢复不会复活旧窗口权限。 |
| A2 投影与展示 | 通过 | `activationPreservesMessagesAndLessonIsNeverAnAssignment` 验证 4 个来源、7 条记录、3 个任务。教学测验只有一个任务和一条证据，刷新未增加提醒。日志仅列入简报，无本人出勤推断。`StudyWindowCheck.verifyCourses` 验证实际简报、任务入口、只读题面和停用时未保存修改的处理。 |
| A2 失败与迟到 | 通过 | `missingEntryLoginAndUnreadableSheetsHaveDifferentUserFeedback` 区分无预览、登录、不可用和格式错误。`StudyWindowCheck.verifyDelayedPreview` 在已有加密草稿时拒绝展示未确认的旧题，阻塞读题时关窗，释放后不复开。 |
| A3 共同样例与重启 | 通过 | `commonFixtureUsesStableIdsAndLeavesTheThirdControlUntouchedAcrossRestart` 用[约定](../docs/development/README.md)中的固定请求号检查 Markdown 与 Q2、Q3、Q1 乱序 JSON。映射 `q9 → c1`、`q2 → n5,n3`、`q6 → Review`。内存副本独立回读 2/1。加密重开保留 B、AC、空，普通草稿隔离，任务仍 OPEN。窗口每次生成新的请求号。 |
| A3 拦截 | 通过 | `mismatchedRequestAndIncompleteReplyNeverTouchControls` 与 `noPreviewStaleRevisionReorderedOptionsAndIncorrectReadbackCannotSucceed` 验证请求号、缺题、换序、换账号、换批次、修订变化和回读不一致。未通过检查不显示试填成功。 |

环境为 Windows、PowerShell 7、JDK 25.0.1、Java 21 语言级别。测试使用临时工作区，旧学习窗口中的模型和计费均为本机替身。课程预览页面不提供模型操作。

- 开发前 `& ./tools/Test-DevelopmentLane.ps1 -Lane main` 通过 706 项，含 app 95 项。开发后 `& ./tools/Test-DevelopmentLane.ps1 -Lane main -Delivery` 通过 715 项，含 app 104、plugin-api 7、core 299、storage-sqlite 111、desktop 82、demo 6、dingtalk 106，失败、错误和跳过均为 0。
- `& ./tools/dev.ps1 workspace-smoke -Offline` 退出码 0。`WORKSPACE_OK` 覆盖原两来源五消息、任务、提醒、专注、暂停和重启。`EXTENSION_WINDOW_OK` 覆盖三个示例提供者。`STUDY_WINDOW_OK` 原 130 项保留，`COURSE_WINDOW_OK` 累计 183 项窗口检查，含本次新增 53 项，已填 2、未动 1、重开成功、课程发送 0。合成截图位于 `app/target-workspace-smoke/study-*/course-briefing.png` 和同目录 `course-rehearsal.png`，下次清理构建会重建。
- 早期窗口复现过重开无法预览。测试每次重建不同的起始时刻，导致同一修订号的截止时间改变，被同版冲突保护拦截。测试现复用固定起点，与正式离线配置一致。课堂样本文本不再包含依赖本地时区的日期，展示时使用采集时刻。
- `git diff --check HEAD -- app core desktop storage-sqlite plugins/dingtalk` 通过，新增源码另查行尾空白。开始和结束均检查了 `git status --short`，保留其他线与既有改动。

### 接线与下阶段

- `app/src/main` 下新增 `CourseSources`、`PracticeCourses` 和 `CoursePreview`。调整 `WorkspaceApplication`、`PersonalHost`、`PersonalSync`、`DingTalkInbox`、`PersonalTimeline`。在宿主包中以 `WorkspaceApplication.practice(db, clock, base, courses)` 显式注入，每个 ID 一个 `CourseSources.Provider(input, labels, Optional.ofNullable(rehearsal))`。标签按完整 SourceKey 授权。可选第四参仅供固定合成答复。仅接受 DEMO，个人工作区继续走原钉钉入口。通过 `PersonalHost.close()` 停止预览线程、同步与工作区，未来平台自有传输资源须单独核对关闭责任。
- `desktop/src/main` 下 `WorkspaceStudy` 提供默认关闭的课程能力，`WorkspaceView` 管理选中证据，`StudyWindow` 与 `StudyQuizPane` 复核原题和草稿。`AgendaEntry`、`AgendaCell`、`ReadingPane` 区分无截止、未知进度的课堂日志。`core/src/main` 的 `QuizExchange.draftSaved` 兼容新增人工选择到类型化草稿的转换。测试位于 `app/src/test`。未改变插件协议、POM 或存储结构。
- 下一阶段先在隔离配置中装配一个新提供者，核对插件 ID 冲突、跨入口状态、关闭与重开，再接第二个。保留旧库和旧清单，不能静默合并。核对雨课堂事件去重、课次证据及题目目录的跨进程恢复，尤其是在已提交游标之后不能仅靠进程内缓存定位题面。本轮无需改动公共接口。真实平台读取、登录恢复、网页控件回填和平台回执均待另验。

## 历史交接

## 12 月 30 日 · 练习工作台与 DeepSeek

`PersonalHost.study()` 只在练习模式返回工作台。本地文稿、练习答案和要求清单按工作区及任务隔离保存。任务状态不随文稿保存改变。工作台只在点击模型按钮后准备预览，`DeepSeekStudy` 同时实现小测和作业，实际发送经过单次确认。小测只填空题，插件样卷在发送前和收到回复后均须重新读取原题。作业只追加预览中的正文和待核对清单。

- `DeepSeekTransport` 固定官方地址和 `deepseek-flash`，不跟随跳转。只在确认后使用已有 Windows 当前用户密钥。题面先在本地筛查明显的敏感字段，人工确认仍不可省略。模型无浏览器、平台权限或工作区写入能力。
- `StudyBudget` 与开发辅助共用受锁保护的整数微元账本。先预留，按返回用量校验和结算。断网、用量缺失或进程中断时保留尚未确认的额度。提供商拒绝和错误内容均不得自动重发。工作区加密、开发密钥和用量账本各自独立。
- `StudyModelLiveCheck` 为显式联网的合成题验收，参数限定为 `quiz`、`plugin`、`assignment`、`missing` 之一。每次调用均有费用，不纳入常规测试。任何真实题面测试须单独授权，不能通过此工具注入。
- `verify -Module app -Offline` 通过应用 95 项，含上游共 699 项。含教学模块的完整构建通过 739 项。零失败、零跳过。独立 `workspace-smoke` 在临时库使用模拟服务回复，通过 130 项工作台检查、普通工作流及扩展窗口。联网验收与窗口测试分开记录。

## 2026-12-30 早期演示库启动修复

原演示库和独立窗口测试库均标为 v2。原库缺少 `task_catalog`，原先的独立运行测试未覆盖这条升级路径。修复前，在原库的隔离副本和 [DemoWorkspaceTest](src/test/java/org/quietcampus/app/DemoWorkspaceTest.java) 中均复现相同启动错误。

- 入口保持为 `DemoWorkspace.load(Path)`。04 的[存储迁移](../storage-sqlite/HANDOFF.md)只对已知的早期表结构补建分页标记，保留原始记录。应用回归覆盖已有三条消息、尚未生成本地任务的旧库，首次启动后生成两项任务，再启动时任务身份和来源不变。
- 变更前后分别执行 `& ./tools/dev.ps1 verify -Module app -Offline`。修复后全工程 `verify -Offline` 通过 260 项，失败、错误、跳过均为零。`smoke -Offline` 和 `ui-smoke -Offline` 均通过。
- 先备份并校验，再用隔离副本验证两次启动。最后运行 `& ./tools/dev.ps1 demo -Offline`，确认原演示库可打开，JavaFX 窗口响应正常。只读比对备份和迁移结果，三条消息全部字段一致，现有两项任务和两条来源关联，SQLite 完整性及外键检查通过。未接入真实账号。

本轮无待协调事项。后续变更表结构时应先明确版本及升级路径，除新建空库外也要验证已有库重开。

## 正式桌面接线

- `& ./tools/dev.ps1 start -Offline` 打开选择页。无参 Main 同样先选择。practice 仅合成数据，personal 仅打开已有加密授权。demo、smoke、ui-smoke 和 task-smoke 保留旧版演示回归。生产接入前调用上下文必须已有明确授权，不把用户资料放入脚本。
- 个人账户与会话在 Windows 当前用户保护的 profile.dpapi，消息、任务、关键词和决议在专用 inbox.qc，附加 state.db 只保存匿名引用、回执和时段，应用名映射存加密库。已有库禁止重配覆盖。DWS 默认使用工作区本地工具，部署可用 QUIETCAMPUS_DWS 指定绝对路径。
- PersonalHost 使用后台串行队列，来源同步走独立调度器。PersonalTimeline 在主窗口外投影，PersonalReminders 处理去重、稍后和回执，PersonalFocus 默认不启动采样，需设置开启且专注时段生效。正常退出记录剩余时段，每分钟落一次阶段记录，中断可能损失不足一分钟。未采集真实前台应用。
- 真实双路首次增量只验证空页和重启。合成 PersonalHostTest 4 项验证状态、回执、延期、权限与存储隔离。workspace-smoke 通过，细节见 [验收计划](../docs/tasks/delivery.md)。


## 事件、标记和手工任务

- 11:01 验收。DWS Windows 进程仅关闭输入管道时仍会等待自然到期。改为 DwsEventLease，先检查当前身份与旧订阅，再通过本次 CLI 就绪行取得编号，核对类型与预览，分别停止并重新检查。绝不执行全局停止。真实两路第一次退出遗留已逐条清理。修复后同时 LISTENING，信号 0，两路 CURRENT，重开进度 3，退出复查同一身份 0 活动订阅。没有真实新投递，待自然消息验证。传输层订阅最长 150 秒，TTL 180 秒，期间只触发同一来源的历史读取，定时 120 秒兜底。发现其他占用同类型订阅或校验失败时保留轮询。
- 手工任务走 LocalTaskEditor。来源别名和私聊用户标签用 LocalGroups 加密保存，群不能设置个人角色。规则变更通过 suppressHistory 保护旧消息，临期仍独立计算。大状态使用工作区 processorState/putProcessorState。离线体验不会使用真实前台采样。

- 11:07 更新正式窗口验收。新提示语区分了确认提醒、开始及结束专注，验收按实际成功提示分别核对。workspace-smoke 构建 456 项通过。两个合成来源、五条消息、两条提取任务加一条手工任务，完成一项、修改来源显示名、暂停和恢复、确认提醒、启停专注后重开核对成功。


## 首次配置和旧库保护

- 个人工作区仅在本机配置、数据和附加状态都未创建时进入 WorkspaceSetup。用户同意前不读取目录，确认时按组织与会话 ID 复核，私聊还核对唯一联系人和会话映射。只保存选中的绑定和显示标签，标签存在密文中。新目录在同一父目录准备后发布，旧数据缺失或认证失败不能作为空库重建。
- DwsLocation 先核对显式环境变量 QUIETCAMPUS_DWS 的绝对路径与文件名。开发环境可从 Maven 类路径定位本工程工具。便携包可使用 %LOCALAPPDATA%\QuietCampus\Tools\dws.exe。不在任意进程工作目录中寻找可执行文件。
- 11:17 应用离线 verify 通过 489 项，包括首次目录同意及取消前不写入、拒绝映射改变、加密标签与原库被移走后的拒绝重建。DWS 目录 5 项使用合成响应。已有真实绑定未重新注册或扩展。

## 读写收件箱、跟进与密文备份

- PersonalTimeline 按完整消息键和修订号读取 InboxMarks，带版本修改已读和归档。跟进前核对当前记录，重复请求复用原任务，只有 TaskProcessor 认定的人工跟进可编辑。已读或归档后清理对应消息提醒，任务提醒单独判断。
- PersonalHost 后台检查库健康并按用户确认的未占用路径导出加密快照。备份不包含 Windows 密钥和附加库，恢复须使用配套配置。启动器的 direct 模式处理首配期间暂时没有可见窗口、取消、失败重试。
- 12 月 30 日 11:23 执行 workspace-smoke，正式 JavaFX 窗口跑完 2 个来源、5 条消息、4 个任务，已读、跟进创建和编辑、完成、专注、暂停、提醒、来源设置及重开核对通过。更新桌面与钉钉后再验 app，233 + 107 + 61 + 75 + 37 共 513 项通过。均为合成工作区。

## 12 月 30 日扩展示例后台交接

ExtensionDemo 只从本机显式审核的样例 JAR 加载，单次预览和动作均须传回原对象。示例仅在离线独立目录下用单独密钥保存进度。由 01 在独立目录对刚构建的 JAR 运行 ExtensionDemoCheck，三种能力、两次模拟回执、重开与拒绝重复通过。桌面和后台各自验证，接线后需再验。

## 单线接入离线示例与规则预览

- 只有 DEMO 来源允许 PracticeExtensions，个人来源即使离线也不提供此入口。PracticeKey 首次加载时才建立单独的 Windows 当前用户保护密钥。文件复核、提案使用原对象逐次确认，重开前释放已有会话。示例进度保存在离线专用目录，不随主工作区密文备份导出。
- PersonalTimeline.preview 固定比较时刻，仅使用已加载消息和本地规则。草稿不保存，不改任务，不触发同步、提醒或外部模型。
- 12 月 30 日 11:47 workspace-smoke 运行正式 JavaFX 控件及自动构建的真实示例 JAR，3 种提供者、2 次用户确认、1 次模拟归档，重开与防重成功。测试选择器仅替代操作系统文件对话框。其余流程覆盖 5 条合成消息、4 个任务、设置预览与重开。


## 12 月 30 日 · 发送时间与真实私聊提醒

- PersonalSync.messages 将同一个 DingTalkInbox 交给输入插件和同步服务。一个工作线程暂存一页，下一次读取状态时丢弃中断页。PersonalTimeline 使用精确修订的发送时间处理相对日期、规则预览和人工跟进。对已证实为本人发送的消息不自动生成任务或弹窗。缺失标记保留未知。
- DingTalkInboxTest 六项覆盖零点前后编辑、更新同一任务、重启、旧库、并发、失败与重放。本人标记和提及仅使用合成数据。应用及依赖 `& ./tools/dev.ps1 verify -Module app -Offline` 537 项通过，其中 app 53 项。
- DirectTestBinding 只查目录。DirectWindowCheck 是手动验收入口，每次须另获单个私聊和当次测试的授权。事件路径仅限已配置且唯一的私聊。轮询路径仅在外部核实当前学校账号、用户确认目标、目录中唯一精确匹配且为 direct 后，才从标准输入传入账号选择符和会话标识各一行。勿在命令或文件中记录标识，勿把临时绑定加入正式档案。
- 本轮轮询 3 次，收到一条普通私聊，0 个任务、1 次实际弹窗，重开临时密文后核实发送时间，已清理。测试在首条后拒绝继续读取，末次来源状态为 UNAVAILABLE，未进一步读取以定位原因。这里仅验收单条提醒和重开，不作持续健康或实时推送结论。

## 12 月 31 日 · 一次性签到防重离线演练

`Main --checkin-smoke` 仅合成数据，创建和清理独立临时加密库。私有操作日志按操作去重，`CheckInLedger` 额外按组织、账号、群和固定授权窗口抢占，换卡或更换授权号不能再次执行。同窗口必须恢复原始边界。操作之后重开库，独立回执核对只读，不重发。禁止将合成结果当作个人模式接入。5 项 `CheckInPracticeTest` 通过，含写后中断、结果不明、拒绝、重启及正常回执。[夜间交接](../docs/tasks/night-20261231.md)。

## 12 月 31 日 · 通知时效及后台处理稳定性

- ChatPolls 原有启动和手动请求会掩盖稍后的实时信号。现在保留首次排队时间并提升触发原因。正常轮询、实时信号与普通来源同时有积压时，仍每四次留一次给普通来源，其余三次优先轮次中让一次给真实信号。没有竞争时借用空位，不提高每秒一次和四路在途上限。已提交但分页未完的 PAGE_LIMIT 原来可能两分钟后才续读，改为成功冷却后继续。原有失败退避、暂停撤销和事件合并不变。
- 三项反例在修改前均未通过。修复后离线 38 项相关测试通过。64 路合成高压中普通来源在第四个轮次前得到机会，单路持续事件间隔不超过 4 个模拟时钟秒，全部来源有机会。这个上界依赖测试中的立即返回和固定秒表，不能当成实站延迟保证。
- 后台演练的原逻辑仅防重发，不防重复取题和求解。加密工作区现在用单次授权令牌在准备前原子占位。相同任务反复同步、并发准备、重开不再重复消耗该次授权。准备失败或中断直接转人工，明确重新授权可重做准备。已经有提交尝试时仍由原操作日志与独立回执处理。旧库没有准备记录，不能复原升级前无提交记录的准备历史。
- 修改前复现两个工作线程重复求解，以及答案无效后重启又执行。修复后 `BackgroundTasksTest,AutomationPracticeTest,CheckInPracticeTest` 共 22 项通过。另测已占位未取题时重开、求解中更换授权。中断恢复用合成工作区按阶段关闭重开，没有模拟真实断电。全程 DEMO，无实际模型请求，未对真实平台开启后台写入。
