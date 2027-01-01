# 第 26 轮 A · 主程序与验收

STARTED 2027-01-02 01:01 北京时间。BASE f245e85。已核对基线、既有修改、原 B 对话和本轮离线授权。优先验证授权、防重、草稿和结果状态，再拆分主程序与集成冻结交付。

**STOPPED · 2027-01-02 01:40 北京时间 · PASS（离线重构与集成范围）**。A 用时约 39 分钟，首个集成快照在第 15 分钟完成，无等待本人。B、C、D、E 已停写。E 原报告保留 PARTIAL，取消后立即退出的缺陷已由 A 修复并以替身复验。所有本轮构建、浏览器回放和练习窗口已结束。保留工作树改动，未暂存、提交或推送。

[源码导读](../SOURCE-MAP.md) · [改动前后与拦截处置](../DECISIONS.md) · [独立审计](../agent-d/AUDIT.md) · [验收矩阵](../ACCEPTANCE.md)

## 用户可见结果

- 仍从「来源 → 课程与课堂」核对 SPOC 成绩。查询结束会结束忙碌状态。仅有新核验结果时提供相应授权入口，失败后收回旧资格。该用例在原版也通过，不能据此断定过去的界面问题已复现。
- 原草稿保留已有答案，只补空题。没有本次独立成绩时不能报成功，已到交卷检查点或认领过的草稿不能因重启再发。本轮用第四周合成数据核验了这条路径。没有修改任何真实任务。
- 纠正了三处会丢失后续授权机会的状态判断。解题中断、执行中断分开记录。首次仅停在说明页，后来由本人完成第一次并核实 1/2 时，也能单独授权第二次。已存在的 PENDING 记录不追溯改写。
- 练习工作区仍能打开作业、恢复草稿并导出 PNG 和 PDF。取消后立即退出时，渲染线程负责收尾。真实引擎三款合成样张见 [A](../../../../target-round26/E/run-001/samples/A/document.pdf)、[C](../../../../target-round26/E/run-001/samples/C/document.pdf)、[E](../../../../target-round26/E/run-001/samples/E/document.pdf)，每份 5 页。样张生成在退出修正前，修正后的进程清理由本机替身验证。

## 最终快照与验证范围

[源码增量包](../../../../target-round26/A/round26-source.zip) 适用于 f245e85af482a36370a468599ba971426a9c6c2c 的干净副本。含 21 个生产文件、9 个测试文件、基线和[逐文件 SHA-256](../../../../target-round26/A/run-010/source.sha256)，无删除。压缩包 SHA-256 为 `10566D5CCC34AAEE31B9C22AD2FAEB4F28E28297B3F23A9C5965EB2D6FBFD407`。逐文件清单摘要为 `65DFDF1575FD5E6D353254EDC102E224FA5285FAC346B1870F46FA749A5BEDEC`。压缩包已逐项解读核对，不含临时测试、个人数据、构建产物、引擎或依赖。

先叠 [B 最终批](../agent-b/REPORT.md)、[C 两批](../agent-c/REPORT.md)、[E 冻结版](../agent-e/REPORT.md)，再叠 A/run-010。参阅[分线清单摘要](../../../../target-round26/A/run-010/inputs.txt)和 [A 最终清单](../../../../target-round26/A/run-010/A.sha256)，后者摘要 `905EC7E608CDF3E39E2CD5A8EA672392B05BF646F4264F523951DDB7B3A53AA3`。A 在 E 停写后接续其 3 个文件。D 只交审计和隔离反例，正式测试保留对应覆盖。五线均已开工并交付。B 的中间批、C 的性能测量变体和各线临时装配不并入正式工程。

基线与最终 11 个既有生产类及相关嵌套类型经 javap 核对，[差异](../../../../target-round26/A/run-010/api-delta.txt)仅为私有 Opening 记录合并模式后减少三个访问器。未修改公开调用契约、POM、存储、数据库结构或已有工作区。结构对照范围共增加 527 行，拆分后仍有超千行的类。没有测得稳定的渲染提速。

### L3 · 一次贯通的离线续答

[A/run-009 日志](../../../../target-round26/A/run-009/chain.log)中 1/1 通过，测试 57.25 秒，Maven 约 81 秒。该批与全工程批次的正式源码一致。入口为 PersonalHost 提供的 WorkspaceCourses 接口。测试预置合成账号、首次记录和回填中断，调用正式查分和续答路径。两次查分均从隔离浏览器读取，网页由本地回放提供，模型传输由替身接管。断言依次验证以下结果。

1. 只查首次成绩，核实 1/2。原草稿认领一次。
2. 去除已选标记的 10 张整题图进入一次深度思考格式请求，不附辅助题文。保留 9 项，只有末题发生变更才允许合成端受理。读回 10 项。
3. 先记检查点，再触发一次模拟提交、一次确认，随后另读 SPOC。第二条为 30/50，第一条为 35/50，界面取本次的 30。仅有第一条或只看最高分都无法通过此用例。
4. 本地任务完成，重开同一临时库，拒绝再次派发，无二次完成报告。

复现时将[装配脚本](../../../../target-round26/A/run-009/assemble.py)用于全新隔离副本，传入该副本根目录。它从 B 的固定样例创建两份临时测试。用缓存 Maven 运行 `-o -Pcourse-web -pl app -am -Dtest=ExerciseHostChainTest#chain -Dsurefire.failIfNoSpecifiedTests=false test`。不能在共享源码目录生成。未模拟点击整个桌面的授权按钮。实际 JavaFX 窗口另行验收。

### L3 · 练习工作区与导出

[WorkspaceWorkflowCheck](../../../../target-round26/A/run-009/ui/practice.log) 以两个合成来源、5 条记录、4 个任务核对已读、回执、暂停、重开和预览。[StudyWindowCheck](../../../../target-round26/A/run-009/ui/study.log) 在隔离用户目录中实启 JavaFX，累计 338 个检查点，涵盖原有 PNG/PDF 各一份、草稿恢复、课程、平台及宿主窗口，真实发送 0。两份日志均为练习路径。未在桌面加载第三方手写资产，也未复验真人观感。

### 最后一次退修 · 01:28

[D 的剩余反例](../agent-d/REPORT.md)在 run-008 仍为 2/3。A 修改 MoocDelegation 的中断分支和 MoocDelegationTest，逐份比对确认仅这两份 Java 与全量批次不同。A/run-010 以同一 D 测试源码（SHA-256 前缀 1F1FE6CB19CADBAC）及正式主程序测试执行 `-o -Pcourse-web -pl app -am -Dtest=MoocDelegationTest,CourseConnectorHostTest,MoocDelegationBoundary26Test -Dsurefire.failIfNoSpecifiedTests=false test`。[27/27 通过](../../../../target-round26/A/run-010/final-app.log)，失败、错误、跳过均 0，35.237 秒，其中 D 的原始反例 3/3。新增差异仅涉及未认领草稿的第二次操作发生中断，成功续答路径沿用上一批证据。

### L4 · 全工程与交付包核对

[A/run-008 全量日志](../../../../target-round26/A/run-008/whole.log)于 01:37:41 结束。以 JDK 25、Java 21 编译目标、缓存 Maven 3.9.11 在隔离目录运行 `-o -B -ntp -Pcourse-web,teaching verify`。12 个构建项目全部成功。按 [XML 汇总脚本](../../../../target-round26/A/junitCounts.py)核对 145 份测试套件，1,288 项通过，失败、错误、跳过均 0。全量日志 SHA-256 为 `62C5552BFA935D33019AE94623A800C5623DA47CFE234608D146AB0F2CB173A5`。

| 模块 | 测试数 | 模块 | 测试数 |
|---|---:|---|---:|
| core | 346 | app | 242 |
| plugins/mooc | 190 | plugins/yuketang | 134 |
| plugins/dingtalk | 117 | storage-sqlite | 111 |
| desktop | 89 | plugins/teaching | 40 |
| plugin-api | 13 | plugins/demo | 6 |

全量串行耗时 15 分 17 秒，MOOC 模块占 12 分 14 秒，其中目录和测验两组离线浏览器回放分别用时 311、314 秒。本轮达到集中架构回归的范围，计入等待构建的时间会超过 20% 测试预算。仅做一次全工程构建，期间并行完成练习入口、审计退修和文档。分线、集成和增量复验与全量有重叠，不能累加通过数。

**最终包复验**　全量运行期间处理了 D26-07。将最终源码增量包还原到全新基线 A/run-011，仅执行受影响的 app 模块全部 34 套用例，使用 `-o -Pcourse-web,teaching -pl app -am -Dtest=<全量报告中 app 的全部测试类> -Dsurefire.failIfNoSpecifiedTests=false verify`。[242/242 通过](../../../../target-round26/A/run-011/rebuild.log)，失败、错误、跳过均 0，耗时 61 秒。[逐项对比](../../../../target-round26/A/compareApps.py)确认测试名称与全量一致，app 的 110 份和 MOOC 的 45 份 Java 源码与工作树一致（忽略换行差异）。未变模块沿用 run-008。该包不含 D 的临时反例。

## 后续边界

没有打开个人工作区、真实网站或真实答卷。外部模型、真实回填、真实提交均为零。新卷首次无头处理、真实多选、旧个人数据在重构后的恢复、模型答案准确率、平台延迟回执及系统强制退出仍未验证。上轮实站记录只用于定义合成验收标准。本轮未认定上轮中断的唯一根因。

四项待证行为保留，逐项见[处置表](../DECISIONS.md)。若以后批准接入主观作业，先核实一份作业的文本、附件及可验证的收件记录，区分平台收件与教师批改。复用授权、防重和任务版本，另行设计附件、草稿、提交与收件凭据。涉及真实任务、外发和写入时按任务重新确认。本轮没有启动后续开发。

## 分批记录

## READY · 审计退修与集成输入 · 01:23

供 D 核对。target-round26/A/run-008/A.sha256，SHA-256 49E3CC5A5F2A269896CB7538D863584B96720EE4F4863AB02BCE6E0A50F7DEB3，共 11 文件，含 E 停写后接续修正的 3 文件。inputs.txt 对应 B/run-009、C/frozen/p0 和 p1、E/frozen，先合入以上输入再叠 A。新增仅 ExerciseHostJournal、ExerciseHostRows，无删除。D 两条反例与正式相关 24 项已过，D 可复用 run-007/regression.log。全量回归进行中。

### 审计与退出清理 · 01:21

- E 退修在 A/run-006 复用 E 的冻结输入并叠加两处修正。非守护线程承担短暂适配和有超时的渲染，渲染实际结束后才释放本次暂存的 input.md，取消不提前删。只移除该输入与空目录。手写定向测试 7/7，hand.log 24.478 秒。exit-check 以本地 Python 短寿命替身启动父子进程，看到启动标志后立即取消并退出独立 JVM。退出后核对两个 PID 都不存活、暂存 0、旧文件仍在、无本次清单（verified.log）。不保证强杀 JVM 或断电。不改变 E 三样式图片的生成过程，未以改版重跑真实引擎。
- D26-01 与 D26-02 的 BASE 及 A 首批失败见 D 报告。在 A/run-007 按 D 指纹叠加原始两条反例，并把相邻的中断、恢复与检查点用例合入正式 MoocDelegationTest。regression.log 26/26，26.941 秒。已预留的二次作答在执行中正常抛中断时按 UNKNOWN 记账，最后恢复中断标记。没有更改既有 PENDING。仅可继续的首次说明页停点，在查实 1/2 后也可明确授权第二次。原有检查点、已认领与错版本保护不变。
- 比较 B 冻结文件与 run-005 合成事件，追踪仅补角色单选、复选和编辑器在抵达及超时时的数量，共 6 个固定事件。历史卷和 REVIEW_* 详细读图计数仍不加入自动任务日志。

## READY · 首个集成快照 · 01:16

测试 L3 业务链，非实站。A/run-005（A.sha256 共 7 文件，摘要 45CE10A00C25AC5FC8B7647CC338424F571DB9C2D168C550BC9EF6736A8ABE03，inputs.txt 记录 B/run-004 和 C/p0；D、E 均保持 BASE）。离线传输替身和本地浏览器合成路由。chain3.py 取同副本 B 的固定页面并改为第四周，拼出两份临时测试，选择器 ExerciseHostChainTest#chain，日志 chain3.log，1/1 通过，测试 52.62 秒，Maven 约 63 秒。

实跑 PersonalHost 的 WorkspaceCourses 接口，非 JavaFX 按钮。手动构造首次成绩和回填中断记录。后续从查分到继续草稿、10 张整题图、一次深度思考格式的本机替身、复用 9 项仅改末题、整卷读回、SPOC 前后核对、检查点、模拟提交和二次确认各一次、独立第二行回执、任务完成、重开防重为同一测试。仅发生末题变更时合成端点才受理。首次成绩 35，第二次 30，确认显示本次 30。启动、账户登录、真实模型与真实受理不在证明范围。

首次 chain.log 的生成测试常量前向引用编译失败，调整辅助类常量顺序。chain2.log 将中断种在只读查分内部，缓存的先前状态仍属未开始，不能复现续答。chain3 将中断移到首个二次作答动作，再重新查分。两次均只修改测试装配。

### 集成退修登记 · 01:16

E 已明确 STOPPED。保留 E/run-001/frozen 八文件原样及 PARTIAL 记录，A 单独接续 HandwritingRenderer、StudyHandwritingAdapter 的退出清理，仅改已复现的取消后退出风险。不更改配置、导出格式、公开签名和第三方引擎。改前据 E 的 LifecycleCheck 及四个残留替身，增加短寿命的本地进程回归，在新 A 批次验收。

## READY · 第二批 · 01:11

在原 PersonalHost 增加 lookupEndsBusyStateAndOnlyFreshEvidenceOffersRetake，先核实查分中、查完后可二次作答、再查失败收回资格。run-003/uibefore.log 1/1 用时 29.147 秒。拆分后 run-004/after.log 第一批命令在 CourseConnectorHostTest 选择中追加该项，23/23 用时 31.596 秒。清单 A.sha256 共 6 份，摘要 24739E1E588388D4422AECB2B9C49A23EBA01D6B681534F211E7A7A53B75AE71。ExerciseHostRows 统一不可变的行与操作状态，队列改为动作枚举，回执候选按同一次读取的操作核对。旧行为在该测试下正常，未声称复现了 UI 故障。

下一批按冻结版 B 的测试片段在 A 隔离副本生成一次性跨模块测试，将合成网页、模型传输替身和临时主程序连接。仅添加临时测试，不改变 POM，复现材料留在 A 的隔离目录。正式 LiveMoocExercise 允许包内注入延迟构造的模型，实际入口仍使用 forReasoning。

## READY · 第一批 · 01:05

- 五线均有实际开工登记。A 首先增加续答已认领、再次中断且未写提交检查点时重启不能再次领取的反例。测试 L1 在 BASE 加此用例的 run-001/before.log 和拆分后的 run-002/p0.log 各 22/22，通过同一批断言，耗时分别 15.220 秒和 32.110 秒，不相加计数。
- JDK 25、Java 21、缓存 Maven 3.9.11。隔离副本执行 `-o -pl app -am -Pcourse-web -Dtest=MoocDelegationTest,CourseConnectorHostTest#verifiedSpocListSurvivesRestartAcrossWeeksButNotAccountOrTermChanges+shutdownAfterReceiptRestoresOnlyTheUnchangedTaskWithoutReplaying+lookupThenOwnerConfirmationCompletesTaskAndKeepsJournalUnknown -Dsurefire.failIfNoSpecifiedTests=false test`。
- `target-round26/A/run-002/A.sha256` 清单摘要 4CC85573DDBCB5CC409B0584AB7734D915422316849AA1F1CE870B8604C4E6EA。共 3 份，新增 ExerciseHostJournal，原 MoocDelegation 保持调用接口，拆出操作号、持久化、草稿认领、检查点和回执转换，旧纯文字解题单列。未改数据库或旧操作身份。无实站。下一批处理桌面状态和整体验收。
