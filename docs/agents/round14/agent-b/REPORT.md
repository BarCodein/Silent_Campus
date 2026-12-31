# Astra B · 第十四轮交付

## STARTED · 2026-12-31 18:17:42 北京时间

BASE 134e9c6f30f570cb7bbbf291ae1e0ef3606106d7。开工时本线源码无差异，保留其他工作。用户由应用显式发起一次本人三步核对，在同一专用窗口内取得本人、目标公开课、同期开课及完整清单，供 A 在用户另行确认后导入。单独核验自动恢复可行性、截止与状态、合成题面材料。B_SITE=UNUSED，未占用。

## B_SITE · OCCUPIED · 2026-12-31 18:34:19 北京时间

仅限本轮登记的一次新进程只读恢复。官网个人中心公开模板提供当前用户自定位依据，Center-183347097 断网验证 8/8，首跳不自动跟随重定向，只有浏览器内本人一致且为指定公开课列表导航才允许下一文档。无人工确认，无凭据读取或实站绑定，身份不明即停止。现场起止与释放在交付段记录。

## PARTIAL · 同窗读取已交付，自动恢复阻塞

**B_SITE=USED · RELEASED**。北京时间 18:34:42.513–18:34:43.424，窗口占用约 0.91 秒。已向 A 报释放并核销。开关与基线复核通过。未重开。无人时没有代按任何确认，没有跟随认证跳转、检查登录过程、读取凭据、访问其他课或真实题面、执行绑定或写入平台。

### A 的调用入口

[正式方法](../../../../plugins/mooc/src/main/java/org/quietcampus/mooc/MoocOwnerList.java)已核对编译后的公开签名。供「本人打开并读取清单」调用，普通 match 仍只查目录，后台 open/pull 不会触发确认。

~~~java
public record Result(CourseConnector.Match match, PullInput.Page page) {}
public static Result read(CourseConnector.Selection selection, SourceKey source,
        Optional<String> cursor, BiConsumer<String,Integer> diagnostics,
        Predicate<String> confirm) throws InputFailure, InterruptedException
~~~

1. 输入限定公开课与约定来源。首次用近代物理和空游标。续读须传原完整课程名、账号、开课组及已保存的游标。沿用原有专用配置互斥、工作线程和 Selection 时限。只回报枚举及计数，Result 日志隐藏内容。
2. 工作线程依次请求 HOME_READY、DIRECTORY_READY、LIST_READY。首页确认前不观察登录。确认后只被动接收官网目录响应，复核当前用户、唯一在学卡片、同一记录的课程号、公开模式、开课标识、区间及卡片结束日期。与预期账号或开课不符时不进入第三步。取消按 InterruptedException 退出并关闭。
3. 本人进入清单并确认后，仅隔离该窗口网络。须由保留的中心页打开唯一新页，精确匹配同课程和同开课的 assessments 地址。核对本人、课程、两处可见清单标签和折叠标记。原地复读、完整性及历史游标校验通过才返回 MoocSnapshot.page 的整页，hasMore=false。显式空态也需复验。A 确认导入后负责保存。新方法无落库或第二次联网取首屏逻辑。

### 平台接入证据

| 项目 | 结论 | 范围 |
|---|---|---|
| L1 无人恢复 | BLOCKED · 实站 | 专用配置新进程，个人中心首文档发出 1 次，返回 3xx 即止，下一跳 0。未读取重定向目标，不能判断是否登录过期。真实本人、目录和清单均未到达。 |
| L2 本人同课同期 | PASS · 合成，NOT_TESTED · 本轮实站 | 同名跨期、错账号、跨课及跨期清单均拒绝。上轮本人实站曾核实同条选课，见[第十三轮](../../round13/agent-b/REPORT.md)。 |
| L3 完整清单 | PASS · 合成，NOT_TESTED · 本轮实站 | 模拟上轮结构，12 个折叠块中 10 个有单元前缀。测验 6、作业 6、截止 12、进度未知 12。无课程详情自动操作。删行、复读变化、未折叠或缺截止均拒绝整页。 |
| L4 应用内保存展示 | NOT_TESTED · B 线 | 只交给 A 已核对的匹配和整页，绑定、存储与界面由 A 集成。 |
| L5 重开及增量 | PASS · 插件合成，NOT_TESTED · 应用实站 | 独立临时会话续读，稳定标识下改截止及改提交各有一条版本升至 2，新增一个独立互评截止后共 13 项，再读结果和游标一致。无稳定标识的改期不按标题猜合并。 |

**登录差异和独立实验**。沿用[Study Pilot 0.3.16 既有研究](../../../research/study-pilot-runtime.md)的已认证浏览环境、课程与开课区分，以及 [P0](../../../research/mooc-p0.md) 的本人原生导航。未复用第三方程序或交给它会话。原自动首页已有未知认证 302，未重跑。本轮匿名静态核对[个人中心模板](https://www.icourse163.org/home.htm)及[中心模块](https://mc.stu.126.net/pub/s/pt_web_home_1c70a17d8ea0a0f8f9f7fec00d39ac66.js)。无查询参数时，已加载的本人页面可利用当前用户自行定位。模板 UTF-8 文本 SHA-256 为 8EABDFBD4CD4C717099F24450854A29D66B0292788086385E46DE7D5572BC3E1。采用官网中心的公开课片段验证，无账号参数拼接、无跨域放宽。实站单跳在文档脚本运行之前返回 3xx，因此没有证据把问题归因于目录解析、某个请求头或账号失效。未把实验入口接入自动调度。

- 下列路径均相对 target-round14/B。Center-182552861 首次编译遇 Clock 同名，限定 Java 类型后通过。Center-182712485 与 Center-182826740 合成重放表明挂起的导航中再求值原文档会互等，已停止这两个临时进程。改为文档跳转前只回传本人相等布尔值，未证实时拒绝。Center-183240429 初测 6 项通过。
- Center-183347097/CenterEntry.java 的 Git blob 为 541e18b57b51f643052f01424348ff4a572213ae。offline.log 8/8，含正例、换归属、登录提示、跳转、未知文档、安全验证、二次换号和撤销。site.log 留匿名首跳和释放时刻。首跳严格禁止重定向跟随和重试。无新增现场许可，复现仅可用 synthetic。
- 下一次实站最少由本人在应用主动打开同窗，确认已登录首页、目标公开课卡片、该课折叠清单，前后保留同一个人中心。核对总数、本人可见状态和截止时间，另经本人确认才绑定、保存及重开。无需再试未识别跳转。

### 验证与交付

测试 L1 的 OwnerFirst14-182125247.log 1/1 通过，19.849 秒。OwnerProgress14-182259462.log 首次 2/3 通过，35.079 秒。未互评紧接普通截止被当成互评截止，已分开解析。OwnerFix14-182411331.log 4/4 通过，32.397 秒。ViewBefore14-183723946.log 35.949 秒，3 项均复现问题。只有两处文字的新版清单被误拒、缺折叠标记仍可读、明确互评结果未知且无互评日期时少 1 项。已复用辅助路径的标签规则、在采集前核对折叠控件、独立保留互评未知。隐藏状态和尝试数不推断完成。

**测试 L2 · PASS**。Suite-181759947/Verify14-183830283.log，18:38:30–18:41:16，Maven 2 分 42 秒，含启动约 166 秒。在 plugin-api 和 plugins/mooc 的 target-r14-B/surefire-reports 中逐份核对 7 份 XML，48 项通过，失败、错误、跳过均为 0。CourseConnectorTest 6、MoocAssistedCheckTest 4、MoocConnectorTest 12、MoocDirectoryTest 5、MoocOwnerListTest 9、MoocQuestionFragmentsTest 10、MoocRedirectTest 2。含上述修复、三步逐次取消与关闭、明确空态、未验证跳转拒绝、普通目录和旧后台语义。仅用合成临时配置及受控本机回环。

Windows、PowerShell 7、JDK 25.0.1、Java 21 语言级别、Playwright 1.55.0 及已有 Chrome。Suite-181759947/base.tar 的 SHA-256 为 9334266B8BC4EECEC4CF41E5DF50C5924961075EC2B374295F482E01124E4BC1。从 BASE 用 git archive 导出各 POM、domain/src、plugin-api/src、core/src、plugins/mooc/src、examples/campus-extension/src/main 至新运行目录，覆盖下列八个本线文件。根目录复现时将 $run 设为隔离副本，TEMP、TMP 指向该副本。最小联测可仅选 MoocOwnerListTest。完整定向命令如下。

~~~powershell
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD='1'
$filter='CourseConnectorTest,MoocOwnerListTest,MoocConnectorTest,MoocDirectoryTest#explicitOwnerArrivalUsesOnlyDirectoryAndDoesNotBecomeAPull+cancelledOwnerArrivalNeverNavigatesOrStartsAutomaticRecovery+matchedEnrollmentAllowsOnlyItsExactCourseAndTerm+weeklyAssessment*,MoocAssistedCheckTest#ownerHandoffPairsOnlyTheSelectedEnrollmentWithItsOwnList+assessmentMetadataExcludesHiddenProgressAndRejectsReversedDeadlines+weeklyCheckComparesVisibleDeadlinesAndStopsAtTheFirstIncompleteRow+userOpenedListRequiresTheSameOwnerTargetAndOffering,MoocRedirectTest#realHttp302IsBlockedBeforeAnyNextHop+homeRedirectHintsNeverTrustQueryTextOrAnUnverifiedOrigin,MoocQuestionFragmentsTest'
& ./mvnw.cmd -o -f "$run/pom.xml" -pl plugins/mooc -am test "-Dmaven.repo.local=$pwd/.local/m2" "-Dqc.buildDir=target-r14-B" "-Dtest=$filter" "-Dsurefire.failIfNoSpecifiedTests=false"
~~~

**只读题面至 Markdown · PASS，仅合成**。独立 Material-183544807/CopyMaterial.java，Git blob b9f3123206d8c009a75854769a1edb669b83e911，material.log，约 10.49 秒。使用上述副本 MoocOwnerListTest 的 Surefire java.class.path，javac --release 21 配合副本 core/src/main/java 作为 sourcepath，独立编译后运行 org.quietcampus.mooc.CopyMaterial。断网且禁用页面脚本，MoocQuestionFragments → HtmlMaterial → QuestionMaterial 全程请求 0。四道乱序题、四个选项保留原题号和顺序，两个公式及上下标正确，替代描述保留，缺图和图注过短各 1 项需复核。隐藏答案未出现在材料中，重复号、漏号、隐藏题和版本不符 4/4 拒绝。插件未增加 core 依赖。

**真实只读题面 · NOT_TESTED**。如以后本人单独授权，最小范围为已核实本人及同课同期开课的一条已结束、已有可见只读回顾的任务。本人确认平台不会创建或恢复作答，再由本人到站，断开专用上下文网络，仅在内存比对该任务中一道题的题号、题型、选项顺序和缺图提示。只报计数，遇作答或确认入口、来源不明、题号或版本不唯一立即结束。不下载、不外发、不保留正文、不求解。缺图、公式歧义一律标记人工核对。需另行授权，禁止沿用本轮窗口。

**源码指纹**。下列八个文件位于 plugins/mooc/src 的 org.quietcampus.mooc 包，MoocAssistedList 与 MoocOwnerListTest 为测试源，其余为主源。git hash-object --no-filters 与隔离副本逐项一致。

~~~text
MoocOwnerList.java b32b3413ef99c7d10f463a0b00f08c88a9dac530
MoocConnector.java 6b0adf6931ce9523005449be6d3a8805d3875106
MoocBrowser.java 37a9f9f0a936b1d1747fa79081afa7d866722131
MoocIdentity.java 002c10c8d449f2df3d9960fffc6faf0516e5f586
MoocAssistedList.java 7ed66c4c936593f43b8721fab24df670afd37d1d
MoocOwnerListTest.java 75dd526f1474b398ccf8a045899a96be403d7c6f
MoocAssessmentRows.java 98449237428ea68549a4bb739ccb108f6463a849
MoocSnapshot.java d629781f7ab72546ada4241d76723a28caa20350
~~~

按每行「Git blob + 空格 + 仓库相对路径」排序，LF 连接无末尾换行，UTF-8 的 SHA-256 为 573F0695ED51C496E40944E81722E5B62D43A5471F44B6D995C6CA9DF2E69EE7。

**停写**。北京时间 2026-12-31 18:17:42–18:41:47，共 24 分 5 秒。无等人或空等时段。耗时包含上述并行准备、运行和核对，不重复相加。无下载浏览器、外部模型或新增费用。已检查开关、HEAD、git status --short、git diff --check HEAD -- 本线范围、新文件 UTF-8、空白及隐私。保留其他线改动，未暂存、提交或推送。专用窗口和临时测试均已结束，未改 POM、公共接口或模拟提交。
