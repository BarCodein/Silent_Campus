# Astra B · 中国大学 MOOC 与 SPOC 交接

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
