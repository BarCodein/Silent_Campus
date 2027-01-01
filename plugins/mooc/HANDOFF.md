# 中国大学 MOOC 与 SPOC 交接

## 第 26 轮 · 执行、确认与查分

- [分线证据与复现](../../docs/agents/round26/agent-b/REPORT.md)仅来自断网合成页。本轮保留公开签名、异常、动作和操作号。课程入口先用 `lookup` 核对折叠列表的稳定任务键、标题、类型和截止时间，再只读 SPOC。允许提交后进度变化。项目若换了标识，须先核对绑定和新任务，不能把同名成绩归给旧任务。
- `MoocExercise` 在同一工作线程管理一个操作。首次用 `openGraded` 或有头的 `openSupervised`。已核对 1/2 后，获准新开才用 `openRetake`。获准续原草稿用 `resumeRetake`，不重新开卷，已有选择与计划冲突时不写，完全匹配只补空。旧的 `openGradedRecovery` 与 `openGradedRecoveryDryRun` 是零次提交的有头诊断，后者仍可能自动保存。原第二至四周特定入口与历史卷独立。
- 宿主按原顺序调用 `begin → currentQuestions → questionScreenshots → stageSelections → execute → receipt`，用 try-with-resources 关闭。重复 execute 不重发。中断继续上抛，关闭时先关浏览器和驱动再释放占用。是否有检查点、续答是否已认领、重启后是否只查由宿主日志决定。
- `MoocSubmission` 负责提交控件、检查点、guard、一次点击及按需确认。停交在最终复核后、检查点前。原生弹窗仅接受本次点击期间同页的明确交卷提示，首个警告也消耗确认机会。网页弹窗仍复核本人、去向、截止与当前勾选。任何点击均不能判定已受理。
- `MoocAttemptRecords` 维护进卷前与提交前的同一份记录基线。独立读取仍经 `MoocBrowser.spocRecord → SpocReceipt.read`，校验本人、课期、地址、标题、截止和同一区块唯一表头。有效提交次数和上限取详情，次数、测试分钟、该次得分取同一逐次行，满分取同一详情。第二次低分不能用历史最高分代替。只有新记录匹配才设置 verifiedReceipt。结果不明时保留防重，重启仅 lookup 并按检查点复核。
- 主观作业可复用同线程会话、绑定校验、取消和未知结果处理原则。答题控件、附件或富文本保存、提交确认、迟交和批改状态需另验。不能用单多选勾选读回或测验分数表证明作业已交。

## 第 25 轮 · 动态题数与单多选

- 新测验继续使用 `openGraded → begin → currentQuestions → questionScreenshots`。题序、选项均从 0 开始。每个 `MoocReview.Question` 的第四个参数为 `QuizInput.Kind`，三参构造默认 SINGLE。题数由当前完整题块确定，除历史卷外不设十题要求，单题支持 2 至 26 项。历史 Batch 仍是十题四选的本地比对。
- `stageSelections(operation, selections, guard)` 接收与题序对应的非空选项集合，单选只能一个。旧 `stageVisual` 仅接单选。校验通过只暂存，`execute` 才写，`receipt` 独立查分。每个选项变化前检查授权和当前勾选，按组读回。已恢复且与目标一致的选择不重复点击。READ_BACK 按题计，SELECT_CHECKED 按实际勾选计，不能混用。
- 现场能力边界为可见题块、单个选项字段及原生 radio 或 checkbox。多选还须有明确可见多选题标记。读取和写入共享同一组定位，校验顺序、文本、控件和题型；多余控件、分页、题数不符或重排后定位失效时停下。LIVE_FAILED_ROW 从 0 开始，LIVE_BLOCKER 的 2、7、8 分别提示控件映射、声明题数、题型或内容不支持。读取超时另查 REVIEW_TIMEOUT_*。
- `SpocReceipt.supportsTitle` 与查分共用标题规则，分别支持“第 N 周单元”和“第 N 单元”下的测验或测试，不凭标题推导授权。保留旧周次入口、任务键、所属课期、同一行成绩、首次提交检查点与未知不重交语义。没有真实多选实测。[分线验收](../../docs/agents/round25/agent-b/REPORT.md)。

第 24 轮 A 在 B 停写后复核了普通作答页已选项的检查时机。首次读取前和回填前由 `MoocExercisePaper.verifyDocument` 检查原有勾选，无需依赖页面出现进度文案。显式恢复保持独立，本轮未实站作答。最终摘要与增量验证见[集成验收](../../docs/agents/round24/agent-a/REPORT.md)。

## 第 24 轮 · 统一新任务和续答执行

- 正式新任务使用 `MoocExercise.openGraded(context, selected, events, address, checkpoint)`。可见新任务改用 `openSupervised`。四入口都在打开前固定显示、接续、停交三个选项，走同一份目录恢复、原任务核对、SPOC 双端零次检查、回填读回、提交检查点和独立查分。正常入口不会因为显示页面而允许旧选择。
- `openGradedRecovery` 仅用于已获独立授权的同一次未提交作答，进入后必须找到原选择。`openGradedRecoveryDryRun` 同样可能先回填并触发平台自动保存，最终检查通过后停在检查点前。两者都不能用来重试提交不明的任务。第六周沿用旧状态。
- `SpocReceipt.validAddress` 只检查官方路径。宿主先查本人绑定和原任务，再调用 `MoocExercise.lookup`。成功表示该地址本次精确到站并通过本人、公开课源期、课程名、唯一周测标题和截止、有效次数及复读核对。零次也能核对地址。地址中的校内期次可能不同于源期，不能据此改写地址或推断只有一个同步班。宿主仅在本人、绑定和课期一致时复用核过的地址，仍逐次检查。只有原提交检查点与首次有效记录匹配才可归因。
- 包级 `reviewThirdWeek(context, selected, events, reader)` 复用历史卷图文检查和原页断网步骤。回调仅同步使用该页面和文档，退出自动关闭，不可留存浏览器对象。入口没有增加实站权限。

- `MoocExercise.lookup(context, selected, address, confirmHome, log)` 增加匿名阶段回调。事件按 HOME、DIRECTORY、IDENTITY、MATCH_COUNT、SPOC_LIST、SPOC_OWNER、SPOC_DETAIL、SPOC_RECORD、SPOC_RECHECK 排查，确认回调可为空。未触发下一阶段不能判定账号或课程错误。
- 新作答每次写前对照已读回的勾选，允许本次造成的“已作答”，拒绝额外选择。复用实时双采样的结构比较，在模型输入与回填前、提交前之间也检查题序、文本及部件结构。图像字节差异单独记数。同位置纯图片内容变化仍无法靠结构判断。保留 12 秒 SPOC 展开等待及逐题节奏。离线测试和版本见[本线报告](../../docs/agents/round24/agent-b/REPORT.md)，不代表新任务的正式无头实站验收。

## 第六周 · 门禁移除、图片稳定性放宽与实站提交

- `176f744`、`43c94f4`：`MoocExercise.currentQuestions` 不再要求后续读取与模型输入前的暂存题面完全相等；文本、选项数量和图片部件差异只记计数，不再阻断。`openGradedRecoveryDryRun` 仍可在全部校验后强制停机。
- `0ff275b`：SPOC 列表明细展开等待由 6 秒调整为 12 秒，避免慢响应时在只读前置检查超时。
- `30fdaca`：`MoocReviewDocument.readLiveStable` 的同一次读取双采样改为比较题号、文本和部件结构，图片 PNG 字节不同不再阻断，只记录 `REVIEW_IMAGE_BYTES_CHANGED_ROWS`。文本变化仍抛出 `INVALID_DATA`。新增离线用例覆盖两条分支。
- 实站结果：同一作答进入时已有 9 个勾选；10 题回填后复读出现 4 题 8 个图片部件字节变化，记录后继续；最终 10 个选项一致，提交按钮只有一个且可用，提交和确认各点击一次，平台回执确认有效提交 1/2，独立只读复查仍为 1/2。诊断记录 `diagnostic/23/sixth-complete-4` 为 `CONFIRMED`。详见[应用交接](../../app/HANDOFF.md)。

## 第六周 · 提交前断点诊断

- `4d5c2db` 新增预提交逐项计数事件与诊断停机：`MoocExercisePaper.sameSelections` 输出 `SELECT_*`（含首题序号，不含选项内容）；`MoocExercise.execute` 输出逐项校验与阶段事件，失败时输出 `WRITE_STOP_PHASE_*`。`openGradedRecoveryDryRun` 在全部校验通过后、提交检查点之前停机，且不会点击提交。新增断言确认停机时检查点为 0、提交为 0。
- 实站同一作答诊断：回填 10 题后，`currentQuestions()` 的复读比较失败。`GRADED_QUESTIONS_CHANGED=4`，4 题的题干与选项字段共有 8 个图片部件字节变化，文本部件变化 0、部件数量变化 0，最终 `GRADED_QUESTIONS_MATCH=0`。执行在第一处提交前校验 `REREAD_QUESTIONS` 以 `INVALID_DATA` 停止；没有进入最终选项读回、提交按钮扫描或提交检查点。详见[应用交接](../../app/HANDOFF.md)。

## 第六周 · 声明门禁移除、受控续答与登录失效

- `440c9b2` 后，GRADED 自动入口不再因独立完成/诚信声明停止；说明页开始控件由 `acceptStart` 自动处理。`gradedEligible` 仍拒绝计时、已保存、草稿、重新作答和付费提示。
- `9b39536` 增加 `openGradedRecovery` 和 `MoocExercisePaper` 的受控恢复分支，只供一次性诊断宿主使用。恢复模式允许已有勾选，但 `begin` 需要进入后确实发现已勾选选项，`stageVisual` 才可用；正常 `openGraded` 的非零勾选保护不变。新增 `LIST_CONTINUE_HINT`、`LIST_ANSWERED_HINT`、`GRADED_RECOVERY_CHECKED`、`GRADED_EXISTING_CHECKED` 事件，均只输出计数。
- 实站结果：同一作答恢复后 10 题回填读回，但在提交前校验阶段 `WRITE_STOP=1`；没有提交检查点、没有点击提交。诊断宿主在 `WRITE_STOP` 后查不到 SPOC 回执，收尾只读查分另遇登录失效。详见[应用交接](../../app/HANDOFF.md)。不重试提交。

## 第五周后 · 正式 SPOC 回执

只读入口为 `MoocExercise.lookup`。正式专用配置首次要求登录，获准另开一次可见专窗后由本人登录。独立启动器调用正式插件，实站查到第五周手动交卷的一条有效记录，次数、时间、得分与原窗口一致。已关闭释放，授权用尽。未进卷、未调用模型、未再次提交。

自动处理走 `MoocExercise.openGraded`。MoocQuestionLayout 复用驱动，在临时无头浏览器的断网环境中重排经核对的题干和选项。只在内存中返回整题截图，不截实际作答页。四个选项均为单图时按两列排版，其余逐行展示。仅尝试未截止、两端均无有效提交且题面完整的首份答卷。提交和二次确认各至多一次。`SpocReceipt` 校验本人、来源课期、唯一同周任务、截止时间及可见历史行，复读并对照有效分。回执须由零次变为一次、上限相同、北京时间记录落在提交所在分钟起至提交后 120 秒内且不晚于核对时刻。分钟精度无法区分同一分钟中其他客户端的并发操作。证据不足保持未知，仅复查。

自动提交、二次确认与新回执关联只通过断网浏览器验证。测试 L2 的复现命令与界面入口见 [应用交接](../../app/HANDOFF.md)。第五周已有成绩不能用作自动提交成功的证据。

## 第十八轮后 · 第三周自动化小测实站实验

2027-01-01，用户授权第三周测验及图文模型调用（费用上限 1 元）。A 的一次性实站宿主已把链路走到 10 题（4 题含图、7 张图）模型作答、回填读回、点击“提交答案”并操作确认弹窗；平台独立成功回执未取得，第三周测验不再操作。详见[实验报告](../../docs/agents/round18/agent-a/REPORT.md)。

本轮增加：当前作答页的图文读取、隐藏原生单选配可见标签的点击、仅拒绝可见输入控件的文档校验、显式一次性可见入口、提交确认和过期测验的回执计数规则。普通自动队列仍需另行接入图文路径；提交确认与过期回执尚缺真实成功回执验证。`MoocExercise.receiptCountsAllow` 对已截止测验允许有效提交次数不变，但仍要求新鲜、时间匹配的平台提交记录。

## 第十六轮后 · 本人进入第三周题面

2027-01-01，仅开发和离线验证。显式诊断入口 `MoocExercise.observeThirdWeekEntry(context, selected, diagnostics, guard)`。由宿主核对目标、独占和当次许可。普通同步及委托执行均不调用此入口。本人看到 OWNER_READY 后在专窗点一次「前往作答」，看到 OWNER_START_READY 后自行核对规则、处理声明并点一次「开始测验」。默认勾选不算点击。仅观察起始标签内同一地址、同一文档切换到题面，页面重载、另开标签、身份或标题变化、超时均停止，不补点。

OWNER_PAPER_VISIBLE 表示已核对本人、标题、可见题干节点和可用单选控件。仅报告结构计数，不代表整卷完整，不返回可写会话，不调用模型或选择答案。宿主可通过 OWNER_INSPECTION 在关窗前留出人工观察时间。一次性本机调试宿主位于 target-round16/A/entry-check-01，仅编译，未运行。历史授权与已核销的操作记录不复用。

基于 724f895 和未提交的前序调试改动，JDK 25 编译到 Java 21。测试 L1，MoocOwnerListTest 的 ownerCanEnterThePaperWithoutDelegatingAnAttempt 与 introductionStopsBeforeTheSecondButtonWithoutTimingOut 断网回放 2/2 通过，40.4 秒。前者复现预勾选声明、计分提示和同页切换，后者确认普通执行仍停在说明页。未实站验证，是否消耗机会未知。

## 第十六轮后 · 第三周历史卷只读验证

2026-12-31 北京时间，两次单独授权的「查看」专窗均已关闭，许可已用尽。首窗 21:45:51–21:46:07 到达新页后核对失败，未取题。第二窗 21:49:14–21:49:39 通过官网来源、个人中心、目录、本人和标题核对。进入前详情仍显示有效提交 1/2。只读控件 40 个，可编辑 0 个。断网后 10 题均能关联到各自的 4 个选项，两遍读取一致。跳过 3 道含图题，仅返回 7 道完整纯文字题及原位置。无开考、承诺操作、官网回填或提交。

显式入口为 `MoocExercise.reviewThirdWeek`，不挂在定时同步上。`MoocQuestionFragmentsTest.historySkipsPicturesAndNeverReadsExistingAnswers` 用合成历史卷验证跳过图片、保留题序、拒绝可编辑项，并让读取旧勾选状态的代码直接报错。试填工具 `MoocHistoryRehearsal` 只在测试源码中，以空白控件重建题序和选项，不复制官方页面。模型与回读见[应用交接](../../app/HANDOFF.md)。

## 第十六轮后 · 可视化定位第三周测验

2026-12-31 北京时间 21:32:17–21:35:30，单独授权的一次专窗已关闭，专用配置占用归零。仅由本人点击第三周「前往作答」一次。点击前清单显示已截止、不计分、有效提交仍为 1/2。新标签归属、本人和测验标题均通过。程序识别已勾选的复选框、承诺文字和第二个开始入口。本人核对明确该页要求独立完成，且有最高分计入最终成绩的提示。实际是否计分或扣次未知。未点击「开始测验」、未改勾选、未取题、未外发、未回填或交卷。不可重开或沿用许可。

此次现场用的是诊断版，说明页仍等到超时。随后在 MoocExercise.arrival 区分 INTRO 和 READY，核实同窗归属与标题后才上报 EntryStop。任何开始页、独立声明或计分冲突都不会提供试卷。openThirdWeekWithOwner 只观察指定入口上的本人操作，无代点回退，普通同步不启用。宿主与显示见[应用交接](../../app/HANDOFF.md)。

测试 L2 按实站特征断网复现已勾选声明与计分冲突，覆盖上一步识别、未触发第二按钮及正常合成卷面回归。初版控件测试禁用了脚本，事件监听未执行，已限定仅该离线用例启用脚本。修后无实站复测。下一次全流程验证需要明确允许自动作答、无独立完成要求且不计分的专用练习。

## 已绑定公开课的后台清单同步

在带网页组件的个人工作区，用户从「来源 → 管理教学来源 → 本人打开并读取清单」确认导入。之后工作区使用 `MoocConnector.forWorkspace`，已启用的近代物理公开课由原调度器调用 `Session.pull`。启动和定时刷新都走同一入口。在来源页检查上次成功时间和清单数量。暂停后不再安排拉取。

- 现场先复现同一课名显示两次被拒的问题。修复后用户在应用确认导入，本机显示 12 项，进度均未知。旧辅助工具曾用浏览器标题复核，正式清单现在也对重复标题做整段匹配。
- 一次独立进程实验在退出应用后从本地加密库恢复 12 项和原游标。使用已有专用 Chrome 会话，官网自行恢复登录。程序在首页选择「我的课程」，再按第十三轮验证的选课记录核对本人、唯一目标和开课期，直接读取对应的折叠清单。新进程无人工交互，测验 6、作业 6、截止 12，游标一致。未写入清单或修改绑定，专用浏览器已释放。此实验验证了读取路径，正式应用连续轮询和会话过期后的实站表现仍待验。
- 网络范围有变化。仅工作区指定的已绑定清单走浏览器原生加载，官网可能进行正常登录跳转及资源请求，不再由逐跳拦截器代发这些页面的请求。仅在登录后的首页安装目录读取器，程序不读取登录凭据，不操作登录或验证控件。账号、课期和清单仍须匹配，读取前断开该上下文的网络并复读。首次自动找课、SPOC、题面读取不使用这条路径。登录失效时仍需本人操作。
- 与 [第十四轮记录](../../docs/agents/round14/agent-b/REPORT.md) 中的旧入口区分。定向测试用 PowerShell 运行以下命令，使用断网临时浏览器及合成库，真实窗口须另行授权。

```powershell
$env:MAVEN_ARGS='-Dtest=MoocOwnerListTest#background*+repeatedCourseCaptionNeedsTheSameCourseInTheDocumentTitle,MoocConnectorTest,MoocDirectoryTest#matchedEnrollmentAllowsOnlyItsExactCourseAndTerm+explicitOwnerArrivalUsesOnlyDirectoryAndDoesNotBecomeAPull+unreviewedRedirectIsBlockedBeforeAnyOtherSection,CourseConnectorHostTest -Dsurefire.failIfNoSpecifiedTests=false'
& ./tools/dev.ps1 test -Module app -CourseWeb -Offline
```

插件 18 项、主程序 22 项通过，失败和跳过均为 0。包含原游标重放、改期只升一项修订、错账号、换期及登录失效时不打开清单。

## 第五轮 · 公开课入口和跳转

D52-r2 由 B 复核，插件 75 项、公共契约 13 项通过，另做 6 项增量复验。浏览器在读取官方页面及其允许资源时均先检查响应。可疑跳转停在下一次请求之前。独立回环测试中，脚本重定向的禁止目标收到请求数从 1 降到 0。一次短暂的登录提示不足以判定掉线。详见[交付](../../docs/agents/round5/agent-d/REPORT.md)和[B 现场记录](../../docs/agents/round5/agent-b/REPORT.md)。

自动核对尚未通过 L1。官网根入口及无参个人中心在专用会话均返回同源登录类跳转，未确认认证用途，不自动放行。用户手动到达列表后，同一窗口断网核对两次，公开课页签、目标课程、在学状态与期次均可识别，既有账号定位器命中 0。未创建真实绑定，也未验收清单及重开。下一步先确认官方支持的登录交接方式及可靠的本人标记，仍需在读取课程前检查身份。不要用课程卡片或站内其他用户的昵称代替本人身份。SPOC 继续暂停。

## 第四轮 · DPSK D · 公开课

D06-r1 离线 59 项和契约 13 项通过。公开工厂惰性打开、替身匹配和再次打开续读分别验收。同名同截止不同稳定号不合并，无稳定号时同键冲突拒绝。保留页面不完整和旧键缺失保护。未进入 SPOC、详情或题面。

A 在专用环境两次单平台检查分别使用 D01、D02。均在 HOME 停止并关闭。D02 用时 13.45 秒，拦截样式 4、脚本 4，其中 2 个为已知可选登录组件，另 2 个未归类。尚未证明必要性。D05 的匿名静态页面不足以判定运行中依赖。不扩大白名单，实站目录、期次、任务、状态和重启仍待验。[交付记录](../../docs/agents/agent-d/REPORT.md) · [验收反馈](../../docs/agents/agent-d/REVIEW.md)

D06 在相同范围补充固定分类后独立检查，15.36 秒停在 HOME 并正常关闭。两个未归类脚本分别来自未匹配既有路径的静态主机和其他来源。公开页面推测的 bootstrap 路径未命中。下轮先查匿名动态页面的实际依赖与受阻项是否对应，验证其必要性后再决定是否调整精确路径。

## 第三轮 L2 · 公开课目录待修复

仅 A 用 Windows 本机专用 Chrome 运行统一 `CourseDirectoryCheck --authorized-directory-only`。入口已用替身验明不调用 SPOC。第 1 次在 HOME 返回 UNAVAILABLE，11.87 秒，BLOCK_RESOURCE 8，CLOSE 1。匿名检查[官网首页](https://www.icourse163.org/)发现页面引用了此前未覆盖的 `mc.stu.126.net/pub/s/` 静态资源。只为公开课加上 HTTPS GET、对应脚本或样式类型、带 32 位版本指纹的文件路径。外部登录组件仍阻断，禁止交互登录或跳过身份核对。新增边界测试与缺失资源、数据请求受阻的断网回放共 3 项通过。

定向修正后再测 1 次，11.55 秒，HOME，UNAVAILABLE，BLOCK_RESOURCE 4，CLOSE 1。数量下降不足以证明根因。没有取得目录、期次和任务清单，也没有打开详情。下一步先拆分合成测试中的脚本、样式、数据请求与加载错误，按官方页面必要依赖逐项核实。不开放泛域、未知数据接口或跨入口回退。历史题目与提交状态不变。

## 第三轮 B7–B9 · 2026-12-30

基线 `db1baade46f833ff3f61c5917644cc8d84dd0021`。仅修改 `plugins/mooc/src` 和本交接。开工时本线干净，其他线已有修改，未动索引。仅近代物理公开课，保留旧 SPOC 代码与数据，无跨入口合并。未登录、未使用真实资料或模型、未访问实站或进行平台写入。

### 依据与判断

沿用[选型及官方资料](../../docs/development/references.md)、[历史清单实测](../../docs/research/mooc-p0.md)和[上游声明、运行与本机证据](../../docs/research/study-pilot-runtime.md)（Study Pilot `3b1d08c8edf0e51658f45ec15ca0fe113db3c31d`）。只参考页面判别方法，独立实现，不引入第三方代码、外部执行器或新依赖。基线 [MoocSession](../../tools/p0/mooc/MoocSession.java)、[MoocDualRead](../../tools/p0/mooc/MoocDualRead.java) 从首页进入默认公开课，点可见标题后按链接和 article 读取。[MoocSourceRelation](../../tools/p0/mooc/MoocSourceRelation.java) 记录了无静态链接的卡片和官方课程页数字期次。历史 12 项不能证明当前账号、数量或稳定任务号。

旧正式路径在首页检查全页分页，页签不明确时主动点击，强制卡片有 href，进入清单后自动展开详情。回放已验证这些环节的修正。第二轮约 35.8 秒的 UNAVAILABLE 缺少阶段证据，无法据此确认唯一根因。

### 交付范围

- **B7 PASS（离线）**　`MoocConnector.withDiagnostics` 只发约定键与非负增量，默认无输出。TIMEOUT 表示内部或整体超时，最后一个业务阶段定位等待点。CLOSE=1 只在关闭返回后发出，整体超时取消后最多额外等待 2 秒，缺少 CLOSE 时不能假定已关闭。回调抛出运行时异常不替代读取结果。
- **B8 PARTIAL（正式路径已离线验证，待实站）**　只核验已选 MOOC 标签、关联面板、可见账号和在学卡片。不切换页签。目录不点击课程，无链接时必须有可见期次。有链接时核对官方路径和参数。绑定后重新读取，客户端卡片须唯一、复核后才能打开带数字学期的官方课程弹窗，详情还须显示同一期次。核对账号、课名、期次后只点“测验与作业”，等待截止或明确空态，复读行证据，不点展开或答题控件。未显示提交证据保留 UNKNOWN。沿用 m2 恢复点，不依据缺行清空历史。
- **B9 PARTIAL（断网通过，实站与真实重启待验）**　[MoocDirectoryTest](src/test/java/org/quietcampus/mooc/MoocDirectoryTest.java) 使用临时 Chrome 目录、离线模式与本地响应，经过生产请求拦截、定位及解析。覆盖两种首页入口、同名和延迟重复、无 href、错标签与旧面板、缺失及切换身份、期次变化、登录过期、已结束、脚本或数据请求受阻、加载和分页、明确空态、超时及关闭。合成两行包含作业与测验，验证截止、未知和未提交、重复读取、分页失败后重开及已提交升版。初次测试发现隐藏分页误判，改为仅检查可见分页后通过。目录成功和失败均未放行 SPOC 或详情请求。

### 复现与 A 验收

Windows、JDK 25（release 21）、Playwright 1.55.0 和已安装的 Chrome。根目录开工检查 `& ./tools/Test-DevelopmentLane.ps1 -Lane mooc` 通过，插件 26 项、契约 13 项。新套件单跑 10 项通过。交付和报告核验分别用下列命令。

```powershell
& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Delivery
& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -CheckReport -Delivery
git diff --check HEAD -- plugins/mooc
git status --short
```

机器报告位于 `plugins/mooc/target-lane-report/verification.json`。若选择独立入口，可在本线构建后从本机生成的测试类路径运行无参自检。

```powershell
$suite = [xml](Get-Content -Raw -Encoding UTF8 plugins/mooc/target-plugins-mooc/surefire-reports/TEST-org.quietcampus.mooc.MoocDirectoryTest.xml)
$cp = ($suite.testsuite.properties.property | Where-Object name -eq 'java.class.path').value
& 'C:\Program Files\Java\jdk-25\bin\java.exe' -cp $cp org.quietcampus.mooc.DirectorySmoke
```

无参入口实测输出 `SYNTHETIC_OK`。最终交付插件 36 项、契约 13 项全部通过（新套件 10 项），无跳过。首次全量回归中旧合成空白页无法解析相对链接，已为 about:blank 恢复固定基准，线上文档仍按实际基址校验。

只由 A 审查后选择一次目录核对。独立入口在最后一行追加 `--directory-only`，固定本机专用目录和 mooc，不接受身份或路径参数，成功仅为待本机确认的候选。若用主程序统一入口则跳过独立实站模式，先证明主程序对 spoc 零调用。确认绑定后由 A 用原工作区只读核对清单、状态、截止、重复同步和重开，历史回执仍为 UNKNOWN。

若 HOME 或 DIRECTORY 停止，先按 BLOCK_DOCUMENT、BLOCK_METHOD、BLOCK_RESOURCE、BLOCK_SOCKET 区分；图片等非必要资源也会计数。脚本、样式和同站数据请求受阻会保守停止，未审核的资源、长时间有请求或登录标记变化都可能导致 UNAVAILABLE。只在本机核对所需官方只读路径及方法，不整站放行。IDENTITY 或 CANDIDATE 失败时先核实选中标记、账号、在学和可见期次，缺证据留在目录层。DETAIL 或 RECORDS 失败时核对课程页身份、期次、清单模板及完整性。未做新的实站尝试，无真实数量或阻断计数可报告。

## 第二轮 L2 · 2026-12-30

主程序已显式装配 `MoocConnector`，在独立交付后加强对编码路径以及查询参数中写入动作的拒绝，并补了请求策略测试。带网页组件的整体验收中，本插件 26 项通过。对照 [A 的实站记录](../../app/HANDOFF.md)，真实目录匹配在两处入口均返回 UNAVAILABLE，未核实本人账号或课次组合。双入口各 12 项仍为合成回放证据。

## 后续单线集成

原交付 `c1ec41a`。桌面通过 `PracticeCourses.installed` 显式装配 `MoocPlugin(new MoocPractice(base), ...)`。两个来源各有一份选择测验、一份可回顾的文字作业、一份活动报告及其互评。两侧的本地状态与来源进度互相独立。试填前再次读卷，每次创建独立的 `MoocRehearsal`。见[宿主验收](../../app/HANDOFF.md)及[用户步骤](../../docs/delivery/windows.md#从课程任务进入练习)。Playwright 只用于测试。下文记录独立开发期，实站未接入。

2026-12-30，B1 至 B3 本机合成验收通过。技术基线 `8abcdbe`，开工 HEAD `0ad2ef6`，两者在本模块及公共契约范围内仅相差交接模板。只写本页和 `plugins/mooc/src` 下的 Java 单层包 `org.quietcampus.mooc`。未暂存、提交、推送或接入宿主。见[任务书](../../docs/development/mooc.md)和[共同样例](../../docs/development/README.md)。

## 依据及取舍

静态审阅沿用[选型及官方资料](../../docs/development/references.md)、[Study Pilot 0.3.16 固定提交与本机复验](../../docs/research/study-pilot-runtime.md)（3b1d08c8edf0e51658f45ec15ca0fe113db3c31d）。作者声明支持扩展和 CLI 预演，未找到同课第三方成功反馈。其源码按源学期分组，准备阶段 93 项上游测试及 5 组回放显示可能丢掉一侧归属、空结果判成功、重放再次调用。只借鉴分层及学期关联。独立编写 Java，不引入 MIT 项目代码、安装脚本、会话文件、模型或执行能力。GinsMooc 作者声明不支持 SPOC。

[历史课程记录](../../docs/research/mooc-practice-p0.md)的提交结果仍为 UNKNOWN，不重做、不重试。参考[编辑器观察](../../docs/research/mooc-editor-p0.md)和[逐控件回放](../../docs/research/quiz-fill-p0.md)构造纯合成页面。没有读取私人配置、运行探针或复用真实材料。以下计数仅来自本轮本地测试。

## 验收证据

| 验收 | JUnit 方法 | 结果 |
| --- | --- | --- |
| B1 | MoocPluginTest.dualEntryResumesInEitherOrderAcrossTwoRestarts、independentTermAndAccountNeverShareIdentity | 双入口各 6 测验和 6 作业，反序拉取、行反序、两次重建恢复 8 和 3 两个检查点。相同标题、截止及内容学期仍保留两份状态。到期、0 次剩余、100 分且无回执仍 UNKNOWN，另一侧明确确认才 DONE。独立学期及另一账号隔离。登录失效和不可用不拖累另一侧。 |
| B1 | rejectIncompleteConflictingOrUnidentifiedPages、duplicatesAndReschedulingPreserveStageIdentity、interruptionDoesNotStartARead | 明确空页可用。缺号、冲突引用、缺源学期证据、绑定错位、不完整页、同键矛盾整页失败。相同重复行折叠。改期升版保键，互评 OPEN 与提交 DONE 独立。中断前不读。 |
| B2 | noDiscoveryForUnsafeOrUnboundPreview、recheckCourseBatchLoginAndAccessAtRead、incompletePaperNeverBecomesPartialSheet | 只有明确结束且可被动读取的提交阶段可定位。计时、活动中、禁用历史、未知或无稳定批次不取题。换课、换批次、失效和旧修订拦截。题干或选项含图、未知公式、隐藏、缺项、重复文字或 ID、数量不全均拒绝整卷，保留清单。 |
| 三线样例 | MoocRehearsalTest.commonThreeFromListToOfflineCopy | sample / class-a，quiz-7，修订 2，preview-a，固定请求号。按实际列表键重新读卷。内存和 Chrome 均为 2 已填、1 未动。Chrome 试填期间 8 次全卷扫描、3 次勾选，另 1 次独立检查。q9 仅 c1，q2 为 n5、n3，q6 两项均空。同请求再调无增加。 |
| B3 | tenGroupsSixSelectedFourReviewed、assignmentJudgmentFillAndLiteralText、onlyMiddleEditorChangesAndHiddenBuffersStayBlank | 10 组四选一共 40 项，14 次扫描、6 次勾选、4 题主动跳过。作业按列表键定位，判断、填空和简答共 8 次扫描、3 次改变。三可见编辑器加三隐藏缓冲区共 4 次扫描、1 次填写，只有中间可见项改变。预勾承诺始终保持。 |
| B3 | staleIdentityOrderOrOldAnswerStopsBeforeFirstChange、interruptedAfterSecondWriteNeverResends、accidentalChangeToReviewStopsRemainingWrites | 换账号、批次、修订、请求、题序、Q1 选项顺序、已有答案或隐藏编辑器均 0 次试填。第二次改变后中断，报告第一题已核对、第二题未确认，重放被拒。模拟第一题联动误改第三题时，回读定位第三题异常并停止。 |

## 复现和入口

Windows x64，PowerShell 7.7.0，JDK 25 编译至 Java 21，Playwright 1.55.0，本机 Chrome 159.0.8154.113。仓库根执行，需已缓存依赖及已安装 Chrome。

~~~powershell
git status --short
& ./tools/Test-DevelopmentLane.ps1 -Lane mooc
& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Delivery
git diff --check HEAD -- plugins/mooc
git status --short
~~~

基线自身 0、契约 7。中途共同样例首次按首行选择，字典序取到 quiz-10，1 项失败。改为明确按任务号和阶段选择后，交付 clean verify 自身 15（清单与预览 8、演练 7）、公共契约 7，失败、错误、跳过均 0。冻结检查通过。Maven 的 Unsafe 弃用警告未影响结果。

[MoocPlugin](src/main/java/org/quietcampus/mooc/MoocPlugin.java) 实现 PullInput 和 QuizDiscovery，固定 DEMO。无默认发现、登录、ActionOutput 或后台资源。以下片段可放入同包 JUnit 方法（throws Exception），使用测试专属 [Samples](src/test/java/org/quietcampus/mooc/Samples.java)。断网浏览器完整入口见 [MoocRehearsalTest](src/test/java/org/quietcampus/mooc/MoocRehearsalTest.java)。

~~~java
var data = new Samples();
var plugin = new MoocPlugin(data, java.util.List.of(Samples.MAIN, Samples.SYNC),
        Samples.CLOCK, data.gaps::add);
var page = plugin.pull(Samples.MAIN.source(), java.util.Optional.empty());
var selected = page.items().stream()
        .filter(i -> i.key().localId().equals("MOOC.course.term.term.QUIZ.quiz-7.SUBMISSION"))
        .findFirst().orElseThrow();
var target = org.quietcampus.api.QuizDiscovery.checked(plugin, selected).orElseThrow();
var draft = Samples.draft(plugin.read(target));
var copy = new MoocRehearsal(Samples.REQUEST, plugin.read(target));
var counts = org.quietcampus.api.QuizRehearsal.checked(copy, draft);
~~~

插件和内存副本无需关闭。调用方拥有注入源的生命周期。测试专属 [OfflineForm](src/test/java/org/quietcampus/mooc/OfflineForm.java) 以 try-with-resources 关闭临时上下文，AfterAll 关闭无头 Chrome 和驱动。仅 about:blank，禁网、禁页面脚本、禁服务工作线程及下载，拦截请求。驱动只在合成页检查结构和操作控件。各页请求 0，页面无表单、保存或提交入口，保存、提交均 0。计数只覆盖测试页。试填仅支持一次副本内防重，跨进程无持久防重。异常后查看 report() 的已核对写入题位、未确认题位（0 表示无）及读回不符题位，禁止自动重试。

## 集成边界

- [MoocSource](src/main/java/org/quietcampus/mooc/MoocSource.java) 需提供 list(Binding, Optional<Long>) 全快照和 preview(Binding, Target) 已存在的被动题面。每次定位、读卷重新取当前清单。提供者保证完整性、材料类别、可靠别名、明确阶段回执和单调修订，访问状态或批次变化也须升版。多图、富文本和公式无法无损表达时拒绝。Gap 回调只记录类别，宿主需按调用关联提示。无安全入口返回空，失败传 InputFailure，中断上抛。
- SourceKey 分账号和范围。localId 为入口.课程.入口学期.内容学期.类型.任务号.阶段，预览批次另入 Target。游标 m1 按完整绑定隔离，含可逆别名，仅供本地存储。宿主按页原子提交后才回传游标，跨页同版本矛盾及历史保留由宿主校验。无可靠编号时保留历史、报告失败。旧标题截止键及游标不可直接迁移，建议保留旧证据，单独建立经两次重启核对的映射，不能按同名同截止合并。
- 下一阶段由集成负责人停用旧同 ID 实例后显式注册一个新实例，核对授权、代次、最新修订、失败恢复和草稿重读。沿用 QuizDiscovery.checked、PluginCatalog.readQuiz 与 QuizRehearsal.checked，无公共签名变更需求。当前未做宿主、数据库、真实传输、实站只读、实站填写或写入、独立回执及模型调用验证。真实字段稳定性和两侧任务等价性仍待另行授权核查。本轮无需本人配合。

## 第二轮 B4–B6 · f179362 · L1 离线交付

2026-12-30，Windows PowerShell 7，Java 21，Playwright Java 1.55.0 和本机无头 Chrome。复用上文[固定版本选型](../../docs/development/references.md#中国大学-mooc)、[双入口与不稳定元素编号](../../docs/research/mooc-p0.md)、[只读历史模板](../../docs/research/mooc-quiz-p0.md)及[提交未知记录](../../docs/research/mooc-practice-p0.md)。未运行探针或第三方实现。以下 PASS 只指合成及断网验收。实站读取、实际写入、模型调用和独立回执均未执行。

### B4 · PASS（离线）

- [MoocConnector](src/main/java/org/quietcampus/mooc/MoocConnector.java) 公开无参，id 为 mooc。A 在带 -CourseWeb 的宿主显式构造，先 match(Selection)，核对账号、完整课名与期次后 open(Context)，同账号两侧各用自己的 SourceKey，section 为 mooc 或 spoc。只收 TASKS 或 TASKS + PREVIEW。保留原 DEMO，不能与 LIVE 同 ID 同时注册。构造、open、关闭空会话不触盘或启动浏览器。
- [MoocBrowser](src/main/java/org/quietcampus/mooc/MoocBrowser.java) 每次调用独占传入目录，工作线程管理驱动和上下文。超时或关闭取消在途结果，清理结束前目录仍忙。官网首页 → 我的课程或个人中心 → 选中页签 → 在学卡片。match 到此为止。pull 再核对目录、课程地址、标题和导航角色，仅 MOOC 展开明确的「展开详情」。SPOC 从 h4 关联截止块，不能靠本班空提示判断源课程为空。缺失加载证据、分页、切错入口、重复项或缺账号均停止。页面脚本的实际资源需求、重定向及网络行为仍须 A 现场复核。
- [MoocConnectorTest](src/test/java/org/quietcampus/mooc/MoocConnectorTest.java) 覆盖工厂、权限、关闭、字面关键词、重名、已结束、缺期次、错账号与错入口、导航和读请求限制。MoocRehearsalTest.bothOfflineTemplatesUseTheLiveSnapshotParser 用 about:blank 两套模板各读 12 项，含 SPOC 同时出现空提示和源课程任务。两侧同名异状态，页面请求 0。

### B5 · PASS（离线）

- [MoocSnapshot](src/main/java/org/quietcampus/mooc/MoocSnapshot.java) 小清单全量回放。账号、来源、入口、课程、组别和课程路径参数参与范围摘要，按类型、稳定任务号和阶段建键。缺号仅保留标题及明确截止的本地组合证据，改期或缺项导致旧键消失时返回 UNAVAILABLE，保留旧记录等待核对。稳定号存在时改期原键升版。没有远端版本时使用宿主原子提交的 m2 游标，按项存摘要及递增序号，排序与采集时钟不决定版本。校验和用于识别损坏，宿主仍须加密保护游标并检查提交代次。
- 提交和互评分开，12 个任务可能另有互评记录。缺截止不补，日期使用 Context.clock().getZone()。有效提交次数仅证明既往有效记录，不能证明某次未知操作成功。未取到明确状态保持 UNKNOWN。禁止据此重试。
- twoIndependentDozensReplayAfterRestartAndFailure、withoutStableIdRescheduleAndCorruptCursorCannotReplaceHistory、missingAndExplicitEmptyAreDistinctAndPeerHasOwnEvidence、boundedAndInterruptedCallsNeverDeliverLateData 覆盖换实例、倒序重放、错范围与损坏游标、单侧改期和提交、另一侧登录失效、未知结果、缺项、重复日期、空页、超时和取消。LOGIN_REQUIRED、UNAVAILABLE、INVALID_DATA 交宿主保留原成功时间及恢复点。

### B6 · PASS（断网映射），PARTIAL（真实模板）

- 宿主核对当前授权及已提交选中项之后调用 QuizDiscovery.checked，再 read(Target)。只支持已过截止、明确结束、当前任务内已呈现的独立只读单题，批次前缀 single.。需 data-review-id、data-status=ended、aria-readonly、稳定题号及选项号、明确数量和全部禁用的单选或多选。只提取题干和选项文字。多题、无稳定标识或需另开历史页时不开放。缺图文、隐藏、方向符、重复、公式或未知结构拒绝。历史十题整卷未证明有这样的单题边界。没有点击「查看」、开始、继续或重做的路径。真实判断、填空、简答模板未验证。
- [MoocRehearsalTest](src/test/java/org/quietcampus/mooc/MoocRehearsalTest.java) 的 commonThreeFromListToOfflineCopy、mixedTenMapsUnorderedValuesByIdAndRejectsReusedQuestion、offlineDirectoryListAndOnePassiveQuestion 及原有失败测试覆盖断网三题、十题混合、换题复用编号、控件换序、错批次及字段缺失。反序合成响应按题号恢复为 QuizDraft 的原卷顺序，模型 JSON 解析由 A 负责。选择按 Field(题号, 选项号)，文字按 Field(题号, 空串)，逐控件独立扫描。三题 2 填 1 留，十题 9 填 1 留，第三题未动。生产演练仅用 new MoocRehearsal(requestId, freshSheet)，严禁绑定 LIVE 控件。

### 复现与 L2

仓库根运行上文预检及交付命令。预检自身 15、契约 13。最终数值见脚本生成的 plugins/mooc/target-lane-report/verification.json。离线开发中 Maven Unsafe 弃用警告不影响验收。A 用同一 HEAD 执行 & ./tools/Test-DevelopmentLane.ps1 -Lane mooc -CheckReport -Delivery。无需改公共签名。请先复核专用目录、登录账号标签、激活页签、卡片期次或可见课程链接的 tid、导航与只读资源白名单。无 href 的客户端卡片、未识别的账号或期次、未审核路径和非单题回顾都可能被拒绝。只在已有授权内核对，禁止通过放宽身份检查、打开整卷或重试未知提交解决。

## 12 月 31 日 · 单线复核公开课期次

基于 B 的独立断网实验及仓库[先前调研](../../docs/research/mooc-p0.md)。JDK 25、Playwright 现有本机 Chrome、合成 DOM。先在原解析器运行 `MoocRehearsalTest#publicTermMustBelongToOneVisibleUnambiguousCard`，11 个反例中有 7 个被接受（编号 0、1、2、3、8、9、10）。首轮测试本身的路径含点号，规范化后才取得该基线。引入 `MoocPublicCard` 取代公开课固定上溯两级，限制在可识别的单卡、单链接内。隐藏和冲突信息不能提供期次，拒绝跨字段日期，只允许同一个日期字段换行。复测全部拒绝，4 个正例均通过。遇到没有明确边界的模板、多链接、同卡含日期和期号时保守停止，不能保证真实模板一定匹配。

`& ./tools/dev.ps1 verify -Module plugins/mooc -Offline` 85 项和 13 项契约通过，含新增二级窗口拦截与详情隐藏期次。两个只检验阻断分类的合成测试使用通常的 20 秒总预算以隔离浏览器冷启动，保留真实超时测试及原断言。未改认证、网络许可或生产超时。未知 302 仍拒绝。未启用独立实验的 CDP 原型，不能推断保护失联情况下的原型可用性。未读取实站或 SPOC，公开课 L1–L5 仍未证。下一步 A 在授权范围内复核官方只读认证路径及真实单卡片边界，单日期不能绑定。
