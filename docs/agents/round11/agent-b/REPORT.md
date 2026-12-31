# B · 第十一轮近代物理公开课

## STARTED · 2026-12-31 14:58:44 北京时间

BASE eed85ca3cc53eeb429797cef6c29ef9f72452a60，开工时本线源码无差异。目标是本人从官网已选课记录进入近代物理公开课，在同窗看到测验与作业，核对首尾、数量、提交与互评截止、状态、完整性和复读。人工辅助与正式自动接入分开验收。开工时未登记实机许可，未占用专用配置。

## PARTIAL · 本人已在官网看到清单，辅助读取仍待实站复验

本人从官网「我的课程 → MOOC课程」选中唯一近代物理在学卡片，能进入该课的「测验与作业」。最后一窗已核对本人、公开课页签、单卡及官方来源，程序在读取清单前拒绝了新版文档路径。用户提供的界面证据确认按周分组、单元测验或测试和作业、折叠行可见截止时间。未保留图片、标识、真实地址或内容。**本轮真实清单数量、首尾一致性、提交截止覆盖、互评截止、个人状态、完整性与复读均为 NOT_TESTED。** 不用 P0 数字回填本轮。

### 本人辅助与真实只读

三次分别经 A 登记，每次仅打开独立专用空白窗口，导航与确认均由本人完成。第二次确认后只设该浏览器上下文离线，不改变系统网络。三次日志均有 CONTEXT_RELEASED，退出码 0，均已通知 A，实机权限全部耗尽。未运行第三方客户端、读取凭据、打开任务、进入 SPOC、取题、绑定、写平台或访问个人工作区。

| 北京时间 | 证据与停点 | 判断 |
|---|---|---|
| 15:05:11–15:05:40 | Window-150421380 首次确认，STOP_DIRECTORY，尚无本人计数。用户确认操作未完成 | NOT_TESTED。补上专用空白页或首页提前确认时的同窗引导，由本人再次确认 |
| 15:08:05–15:09:28 | Window-150736034 两次确认。中心、本人、所选页签、在学目标、卡片边界、标题与封面、目录完整性检查均 1。明确期次和卡片外层期次标识均 0，新页 1 | 辅助到站 PASS，用户确认见到清单。解析前 STOP_ADDRESS，FAIL |
| 15:14:54–15:15:52 | Window-151423649 复核相同目录计数，新页 1，官方来源 1，STOP_ADDRESS_SCOPE | 辅助到站 PASS，地址检查 FAIL。已排除“官网来源不符”，未执行清单处理。关窗后才收到新版路径结构，未重开 |

### 第一个差异与修复

- [早期 P0](../../../research/mooc-p0.md)曾由官网标题进入清单，两轮各见 12 项。[MoocRead](../../../../tools/p0/mooc/MoocRead.java)按可见入口、页标题和 article 核对，展开列表详情后才有更多截止与次数证据。课件阶段与个人提交状态含义不同。本轮无课件操作。
- [Study Pilot 0.3.16 的对照](../../../research/study-pilot-runtime.md)及 [MoocSourceRelation.observedDocument](../../../../tools/p0/mooc/MoocSourceRelation.java)支持从已确认文档观察开课标识。课程号、单个结束日、单独的目标页 tid 均不能证明该卡片属于哪一期。当前在学卡片没有可独立核对的期号、完整起止区间或外层开课标识。没有凭据或第三方代码复用。
- 第二窗沿用了导航候选对地址的限制。带展示参数的合成页复现 STOP_ADDRESS。第三窗已将离线文档与导航分开，但仍限制了旧课程路径。用户证实新版为 `/mooc/learn/<课程标识>/assessments`，有数字 tid，无片段。合成同结构精确复现 STOP_ADDRESS_SCOPE。已在辅助检查修正，并分别限制官方来源、个人中心归属、新页、公开课与任务范围、期次冲突、标题及清单界面。旧入口仍支持。按周分组时找含唯一单元标题与截止时间的最小容器，使用页面内临时对象比较行序、首尾、截止及状态，只输出枚举与计数。未见明确个人状态保留 UNKNOWN，不用尝试次数判断已交。
- 正式 [MoocBrowser](../../../../plugins/mooc/src/main/java/org/quietcampus/mooc/MoocBrowser.java) 的 courseKey 不接受新版 assessments 路径，旧清单解析依赖链接角色和 article。新版 DOM 是否有这些角色仍未实测。新增回归明确断言辅助诊断不授权导航。本次未改正式源、请求范围、公开接口、宿主、POM、索引或构建。无删除项。
- 平台接入 L1、L2 为 BLOCKED。自动入口仍停在[此前未核实的认证跳转](../../round10/agent-b/REPORT.md)，没有新依据不重试。本人辅助的单卡结果缺独立期次，不能记作正式目录通过。L3、L4、L5 均 NOT_TESTED。正式入口仍为 CourseConnector.match、open、Session.pull、close。真实写入与独立回执未测。
- 最小后续是另获许可后用修后版本做同窗清单核对，优先核实新版可见行和截止的关联、首尾及完整性。只在原列表可见时记录互评和状态。当前窗口已全部关闭，未安排新实机。正式绑定还需本人确认、独立同卡开课依据与已核实的只读认证路径。

### 输入与复验

测试源均在 `plugins/mooc/src/test/java/org/quietcampus/mooc/`，摘要用 `git hash-object --no-filters`。其他依赖及配置沿用 BASE，Windows、PowerShell 7、JDK 25 按 Java 21 编译，Playwright Java 1.55.0 与既有 Chrome。第十轮正式源与契约测试结果复用。

| 测试源 | 文件摘要 |
|---|---|
| 修改 MoocAssistedCheck.java | 7f159846f170caa2f00f6f0167270dda95122d86 |
| 修改 MoocAssistedCheckTest.java | 235c616f2b3d2cf3f3954be4baced197b2cd5f43 |
| 新增 MoocAssistedList.java | 56d6cf64db59f2396f631fadea6484b47dee20e0 |

- 测试 L0 产物均在 `target-round11/B/` 各自新目录。CheckList-150259631 为初版，Window-150412635 临时启动器编译时 Clock 重名，改用 java.time.Clock。三个实机目录各有 AssistedWindow.java、CheckList.java、offline.log、session.log。首窗启动器摘要 e93b71a92dac9a71cb2fde443ed22f97be0b7560，后两窗均为 50e45cb39f01b0bb5b972afddc88bc37778e5438。合成入口 CheckList 只使用新建空配置和本地拦截回放。CheckList-151100132 复现展示参数失败，Window-151337601 和 Window-151423649 验证区分文档与导航。CheckList-151652038 在第三窗版本复现新版路由失败。旧目录未改，临时入口不供自动启动。
- 测试 L1 使用下列命令，独立 PowerShell 进程。只跑被改动的辅助类，含早确认、身份切换、错课、换期、分页、任务页、取消、旧清单与新版折叠分组。合成新版 3 行，测验或测试 2、作业 1、提交截止 3、明确个人状态 0、未知 3，首尾和复读一致。测试 12 项，失败、错误、跳过均 0。报告 `target-round11/B/L1-151743782/test.log`，测试类 32.87 秒，命令墙钟 41.54 秒。没有正式或跨模块改动，未重复跑整模块或全工程。

~~~powershell
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD='1'
$env:MAVEN_ARGS='-Dtest=MoocAssistedCheckTest -Dsurefire.failIfNoSpecifiedTests=false'
& ./tools/dev.ps1 test -Module plugins/mooc -Offline
~~~

- 2026-12-31 北京时间 14:58:44–15:19:33，实际墙钟 1249 秒，含本人操作。已检查 git status、git diff --check、未跟踪测试源、UTF-8、隐私和行尾。其他线差异原样保留。B 交付停写，专用配置已释放。

## A 复核后补充 · 正式入口已接线，PARTIAL

A 在首份记录后追加正式入口接线，以下覆盖前文“未改正式源”的阶段结论，前述三份测试源摘要不变。未重开窗口。修改 `plugins/mooc/src/main/java/org/quietcampus/mooc/MoocBrowser.java`，摘要 `8e2edcfe7e248014a4ed9c9ec4d7d7aaada2fe20`。修改同包测试源 `MoocDirectoryTest.java`，摘要 `631e691acc18617cb619c95ba83ba00201f99b0d`。其余正式源、依赖和接口沿用 BASE。

- 测试 L0 初次复现见 `target-round11/B/AssessmentLink-152037726/offline.log`。正式 open → Session.pull 处理同课同期清单，在旧 tasks 第 737 行提前报 INVALID_DATA。
- 修后仅在正式核对本人、目录、绑定和课程后接受现有“测验与作业”链接。当前公开课须带明确数字 tid。目标为同源同课程标识、同 tid 的精确 assessments 路径，限绝对或根相对规范地址，不带其他参数或片段。仅点击期间主框架一次文档 GET 适用，仍走既有逐跳守卫，落地后重新核对地址、本人、课程与期次。courseKey 继续拒绝以此地址直接选课。没有添加真实请求测试、自动认证例外、SPOC 路径或取题能力。
- 测试 L2 定向回放通过，合成既有合法绑定从正式清单入口读到 2 项及截止。跨课、换期和子路径均未进入清单，点击时替换目标没有到达回放端。覆盖旧弹窗、取消、改期与故障保留游标。连接器 12、目录 9、跳转 9、共享契约 6 均通过，失败、错误、跳过均 0。命令耗时 88.78 秒，日志 `target-round11/B/L1-152140268/test.log`。目录沿用定向脚本的 L1 前缀，本次实际范围为测试 L2。

~~~powershell
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD='1'
$env:MAVEN_ARGS='-Dtest=MoocDirectoryTest#*ssessment*+publicPanelOpensOnlyItsTitleAfterAnIndependentTermMatch+openerCannotSupplyThePendingPopupNavigation+cancelledPopupClosesWithoutAdmittingAnotherRequest+redirectedPopupCannotReplaceTheApprovedTerm+rescheduleAfterLoginAndTermFailuresKeepsTheCommittedPeerCursor,MoocConnectorTest,MoocRedirectTest,CourseConnectorTest -Dsurefire.failIfNoSpecifiedTests=false'
& ./tools/dev.ps1 test -Module plugins/mooc -Offline
~~~

正式清单复用既有 article 解析，分周无 article 的合成例只由辅助检查覆盖。没有现场 DOM 角色证据，不推断真实清单通过。平台接入 L1、L2 仍受阻，本轮未新验，L3–L5 未实测。专用配置已释放。

追加范围为北京时间 15:19:33–15:23:40，含前段本轮总墙钟 1496 秒。最终交付停写。
