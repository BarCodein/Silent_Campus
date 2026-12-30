# Astra B · 中国大学 MOOC 与 SPOC 交接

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
