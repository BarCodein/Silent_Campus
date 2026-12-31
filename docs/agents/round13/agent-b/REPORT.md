# B · 第十三轮 MOOC 正式同步

## STARTED · 2026-12-31 16:50:55 北京时间

BASE 09a5c5c36ce5317851c08452d9aae33f73bfbe0b，开工时本线源码无差异。目标从应用的课程来源查找本人公开课，核对同一期次、完整清单与个人状态。独立判定新进程恢复、本人辅助与正式同步。仅按本轮授权使用专用配置。

## PARTIAL · 同卡开课及完整清单实站通过，自动恢复与应用内实站同步待验

**本人辅助实站读取 12/12，测验或测试 6、作业 6，12 条都有截止时间，提交进度全部未知。** 两次读取的首尾和逐行顺序一致。仅此次授权的近代物理公开课。没有取得真实题面、展开任务、发起绑定、写平台、使用 SPOC 或复制登录态。未用外部模型，未改构建、存储或公共接口。

### 逐项结果

| 路径 | 判定 | 结论 |
|---|---|---|
| 本人到站与目录 | PASS · 本人辅助 | 17:00:54–17:02:18，一个专用窗口，首页、目录、清单由本人依次确认。本人、MOOC 页签、唯一在学目标、卡片边界、标题及封面、目录完整各 1。可见期号或区间 0，外层期次标识 0。 |
| 选课期次 | PASS · 本人辅助 | 本人确认首页后被动匹配官网正常加载的公开课目录响应 1，来自已核对中心主框架。唯一目标、卡片课程与记录课程、公开模式、记录期次、当前起止与显示结束日期、清单同课同期开课、同窗来源、同一账号、中心稳定均 1。没有单独调用接口、观察登录、读取请求头或访问其他课。 |
| 完整性与状态 | PASS · 本人辅助与正式共用解析 | 同窗口断网原地复读 1 次。可见 article 12、标题含单元 10、折叠 12、读取 12、唯一 12、未分类 0、未配对 0、冲突 0。首尾各匹配 1，逐条一致 1。已交 0、未交 0、未知 12，作业互评已完成 0、待做 0、未知 6。可见互评截止与尝试次数标记均 0。未展开，不能推断无互评或未交。 |
| 正式登录 L1 | BLOCKED | 自动入口既有首个停点为官网首页同源未知认证 302。没有能授权该跳转的依据，未重试或放宽网络。 |
| 正式目录 L2、清单 L3 | NOT_TESTED · 实站正式链路 | 选课关联和清单已有上述实站辅助证据。新增显式工厂的 match、既有正式 open 和 pull 只经断网合成测试。真实绑定未获准，应用实站同步未执行。 |
| 应用 L4、重开增量 L5、独立回执 | NOT_TESTED · 实站 | 交 A 使用正式输入联测，未尝试重开专用配置。合成验证通过同名换期开课拒绝、失败保留原游标等。 |

[本轮登记](../README.md) 的 16:57 单次许可已耗尽。17:00:36 开窗前检查误匹配到历史耗尽文字，启动前即退出，核对当轮独立登记后只启动一次。Window-170014794/session.log 仅含三个确认阶段、匿名计数和 CONTEXT_RELEASED，进程退出 0，已直接通知 A 释放。专用窗口约 84 秒含本人操作、检查和释放，未重复开窗。

### 依据和改动

1. 沿用[原 P0](../../../research/mooc-p0.md)、[Study Pilot 运行记录](../../../research/study-pilot-runtime.md)以及[上轮实站与漏读修复](../../round12/agent-b/REPORT.md)。P0 的 MoocSession 让原生浏览器导航并由本人完成登录。Study Pilot 0.3.16 的已有认证环境与课程、开课区分可参考，未复制代码或传入会话。正式自动入口启用专用配置、原生离线和受控单跳获取，未知 302 在中心出现前被阻止。仅凭差异不能归因于某个请求头或凭据失效。显式交接只在本人确认到站后开始核对。
2. 匿名静态读取[个人中心](https://www.icourse163.org/home.htm)、[中心路由](https://mc.stu.126.net/pub/s/pt_web_home_1c70a17d8ea0a0f8f9f7fec00d39ac66.js)、[公开课模块](https://www.icourse163.org/pub/h/home/desktop/modules/course/index.html)和[实际卡片脚本](https://mc.stu.126.net/pub/s/tp_home_desktop_modules_course_index_50ac605eb84e9f860c693c329dfc8765.js)。前期网页检索工具无法展示脚本，改用无 Cookie、不跟随重定向的匿名静态读取，不执行第三方代码。脚本 UTF-8 文本 SHA-256 为 DDA0A4E32645991E04D22C27599465E16E7D21B66967FF263EDDD426D35247A0。目录使用 learnerCourseRpcBean.getMyLearnedCoursePanelList，将每条记录交给相应卡片。课程介绍使用学校短名和课程号，标题点击的学习地址还使用同条 termPanel.id，卡片状态可能仅有结束日期。此关系本轮已由本人到站后的实际记录和目标清单独立交叉核对。
3. 新增包内 MoocEnrollment，只被动识别精确官网目录响应，验证来源、本人、页签、单卡后才从内存选取同名唯一记录，再比对同卡课程介绍对应的课程、公开类型、有效起止及结束日期。复用既有 Playwright 提供的 Gson。MoocSnapshot 的摘要函数改为包内复用，开课组显示起止日期并附课程和期次的本地摘要，防同名同日起止换期。没有把首页登录、目录卡片单日或孤立清单标识当成开课证明。
4. MoocConnector.withOwnerArrival(sink, confirm) 由 A 仅在本人显式选择时创建。限定 mooc 和定位词近代物理，一实例仅一次 match，拒绝 open。MoocBrowser 在工作线程依次回调 HOME_READY 和 DIRECTORY_READY。由本人操作，第二次确认后断开该上下文网络，校验目录与重复观察后关闭。false 取消。目录查找不会打开课程。正常同步仍在原有工厂重新确认本人、核对开课组，仅当存在上述独立记录时允许该卡片打开同课同期精确 content 入口及已有 assessments 入口。原有可见期号路径和重定向保护保留。
5. MoocAssistedList 复用新增选课核对及上轮 MoocAssessmentRows。辅助结论只含计数和一致性。MoocAssistedCheckTest、MoocDirectoryTest 覆盖交接、取消、同名同日期换期、跨课、非公开模式、错误日期、目录歧义、缺行、隐藏状态、互评单列与原有入口。实站读取使用的 MoocAssessmentRows 仍为上轮修后版本，没有按任务总量写死。

### 隔离复现及证据

本机 Windows、PowerShell 7、JDK 25 以 Java 21 编译，Playwright 1.55.0，Gson 2.12.1，已安装 Chrome。所有临时产物在 target-round13/B/ 下。构建副本 Suite-165227996，仅基线加本线文件。按下表路径复现最终离线测试即可，不使用本人配置或重开现场。

~~~powershell
$base='09a5c5c36ce5317851c08452d9aae33f73bfbe0b'
$run="target-round13/B/Recheck-$([guid]::NewGuid())"
New-Item -ItemType Directory -Path $run | Out-Null
$poms=git ls-tree -r --name-only $base | Where-Object { $_ -like '*/pom.xml' }
git archive --format=tar --output="$run/base.tar" $base pom.xml $poms domain/src plugin-api/src plugins/mooc/src examples/campus-extension/src/main
tar -xf "$run/base.tar" -C $run
$m='plugins/mooc/src/main/java/org/quietcampus/mooc'
$t=$m.Replace('/main/','/test/')
foreach ($src in @('MoocEnrollment','MoocBrowser','MoocConnector','MoocSnapshot')) {
    Copy-Item "$m/$src.java" "$run/$m/"
}
foreach ($src in @('MoocAssistedList','MoocAssistedCheckTest','MoocDirectoryTest')) {
    Copy-Item "$t/$src.java" "$run/$t/"
}
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD='1'
$filter='CourseConnectorTest,MoocConnectorTest,MoocAssistedCheckTest#ownerHandoffPairsOnlyTheSelectedEnrollmentWithItsOwnList+everyAssessmentArticleIsCountedEvenWithoutUnitPrefix+assessmentMetadataExcludesHiddenProgressAndRejectsReversedDeadlines+everyChangeOfOfferingInvalidatesTheRepeatedRead+userOpenedListRequiresTheSameOwnerTargetAndOffering,MoocDirectoryTest#*nrollment*+*wnerArrival*+weeklyAssessment*+publicPanelOpensOnlyItsTitleAfterAnIndependentTermMatch+identityAndSelectedPanelAreMandatory+rescheduleAfterLoginAndTermFailuresKeepsTheCommittedPeerCursor+delayedEntryReplacingTransientLoginIsNotLoginExpiry+staleLoginOnCoursePageStopsBeforeTaskRecords+wrongAssessmentLinksNeverStartTheListRead+smokeIsDirectoryOnlyEvenOnClientCardsAndAmbiguity,MoocRedirectTest#realHttp302IsBlockedBeforeAnyNextHop+homeRedirectHintsNeverTrustQueryTextOrAnUnverifiedOrigin'
& ./mvnw.cmd -o -f "$run/pom.xml" -pl plugins/mooc -am test "-Dmaven.repo.local=$pwd/.local/m2" "-Dqc.buildDir=target-r13-B" "-Dtest=$filter" "-Dsurefire.failIfNoSpecifiedTests=false"
~~~

| 批次 | 覆盖及结果 | 耗时 |
|---|---|---|
| L1 R13Baseline-165519088.log | 先核对 11 项，含登录提示消退、失效、同名换期、无 article、单元标题漏读、隐藏状态和互评，全部通过 | Maven 约 76 秒 |
| L1 R13Arrival-165925873.log | 三步合成，精确期次、不匹配和重复记录 1 项通过，随后才启用登记窗口 | Maven 19.573 秒 |
| L1 R13Connector-170435740.log | 新增正式目录和普通同步主路径 2 项通过 | Maven 33.571 秒 |
| L2 R13Delivery-170621390.log | 38 项全过。公共契约 6、辅助 5、插件连接器 12、正式目录与清单 13、重定向保护 2。失败、错误、跳过均 0。已核对 Surefire 实际用例 | 17:06:21–17:08:59，最后串行墙钟约 158 秒，Maven 156 秒 |

前几批与最后一批有重叠，未累加用例数。Surefire 在 Windows 产生本地类路径盘符提示，已核对目标类实际执行。无全量构建。正式输入均已核对隔离副本与工作树一致。

### 文件指纹

以下为 git hash-object --no-filters。前四个文件在 plugins/mooc/src/main/java/org/quietcampus/mooc，后三个在同包 test 路径。

~~~text
MoocEnrollment.java 493f1b1becd965faf7062ef2b52b3d7bf26180be
MoocBrowser.java fe04041b2e6108612a9196e56b3c0fa0c3251e12
MoocConnector.java b09a16abbba95d74a5165cad6ba6324fa567f5e4
MoocSnapshot.java 3f06014b26a051f2b345918c72313378cc2f65ec
MoocAssistedList.java 50c87d3953f7b8214bd4d94535db6e98b2e6609d
MoocAssistedCheckTest.java b7319565f7fe89de4959f7dcfd434fb51a3cee0f
MoocDirectoryTest.java 2342bcedc5a2c02c867887c5dfe40df48676fc4a
~~~

现场使用上轮已修的 MoocAssessmentRows.java e2dc97beb54bb0135888a0d6f11ba1c797e3971d，本轮辅助 MoocAssistedList.java 与上表相同，当前窗口临时入口 Window-170014794/AssistedWindow.java c21e1f158b954e566d3de3ce4ee0b311a3c6064d。现场的 MoocEnrollment.java 为 2c47e633b97a058db52a7cd46945b132f6a43f26，随后补正式组别摘要、精确课程落点并整理同一响应匹配条件。正式工厂与同步用最终输入做合成验证，未在实站重跑。

下一步由 A 仅在另获用户许可后从现有来源入口核对显式交接。真实绑定须本人另行确认。正式无人值守恢复仍需核实官方安全登录过渡，未知重定向不得放开。实站未见的完成状态仍以原平台为准。

北京时间 2026-12-31 16:50:55–17:09:23，总墙钟 1109 秒。开发、静态调研和回放穿插进行，现场占用 84 秒，末批串行约 158 秒，后续为证据和范围复核，未累加重叠耗时。已核对 HEAD、git status --short、git diff --check、UTF-8、未跟踪文件与隐私边界。仅本线 7 个源码或测试文件和本报告，其他线差异保留。B 已释放并停写。
