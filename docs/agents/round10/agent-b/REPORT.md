# B · 第十轮交付记录

## STARTED · 2026-12-31 13:40:00 北京时间

BASE 3592803ba01a6a6017f8444ffbd23af460355d5d，Begin 19 文件 0 改动，48B240F6704BA7731AFDAC39C675D640F3A244024C81A64BD006CA44FDFF5B46。预检 LANE_READY。上轮同源码摘要 92 项插件和 13 项契约通过。本轮仅离线，未获专用配置、实站、人工窗口或绑定许可。周余 43%。

## 结论 · PARTIAL

本轮只做本机合成验证。未打开 MOOC 专用配置或个人浏览器，未访问实站或真实接口，未读凭据、SPOC、题面、成绩或个人库，未绑定、进课或提交。旧轮人工许可未复用。B 未取得也未占用专用配置，无现场进程待交接。下述官网链接均来自[第九轮已审材料](../../round9/agent-b/REPORT.md)，本轮未重新访问。

| 范围 | 本轮离线 | 真实自动 | 本人辅助 |
| --- | --- | --- | --- |
| 期次与目录 | 通过。发现并修复双读漏掉结束日变化。单日期继续拒绝 | L2 阻塞，未证实目标卡片提供完整期次 | 未测 |
| 认证交接 | 通过。自动登录失败、人工到站后离线核对分开模拟，取消和失效均关闭 | L1 阻塞，既有未知认证 302 无新增安全依据 | 未测 |
| 清单 | 正式接口合成回放，改期、互评、分页与故障恢复见交付结果 | L3 未测，无合法绑定 | 目录诊断不进入课程，不具备此权限 |
| 主程序和重启 | 同版插件合成重开与旧游标保留，非个人库验收 | L4、L5 未测，归 A | 未测 |

### 期次 · 13:40:00–13:43:21

- 依据[Study Pilot 前期验证](../../../research/study-pilot-runtime.md)的作者声明、反馈范围和 93 项既有合成测试，复核本机研究副本的 [0.3.16 课程归一化](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/courses.ts#L67-L86)与同版 types.ts。课程对象的 id 代表课程，termPanel.id 代表一次开课。缺失时第三方的 0 是占位，不能当作有效期次。同课跨期的 courseId 可不变，独立的开始和结束时间来自该开课期对象。仅参考字段语义，未接入或运行第三方客户端。
- [已审官网卡片模板](https://www.icourse163.org/pub/h/home/desktop/components/coursePanel/coursePanelBody/courseCard/component.html)与[对应模块脚本](https://mc.stu.126.net/pub/s/tp_home_desktop_modules_course_index_50ac605eb84e9f860c693c329dfc8765.js)显示，在学状态可仅由结束日期生成。标题、封面、课程号、内层进度链接均不能证明开课期。即使外层合法课程链接带 tid 或 termId，也只用于检查目标及变化。绑定仍需原契约下明确可见的同卡期号或完整有效区间，无法从单日期推算。
- 复现同一合成卡片，固定课程、标题、明确期号和目标，仅改结束日期。旧实现两次目录仍相等。修复后将已核实的结束日作为本次调用内的比对证据，复读和点击前发现变化即停止。日期写法不同但日历日相同可通过。普通卡片仅比对独立标有学期结束的日期，嵌套面板限自身可见状态。未改变 Match、Binding、公开接口或游标格式，未将结束日保存为新的绑定条件。因此不能据此识别跨进程中复用了相同标签的所有开课期。
- 初始对照与修复复验使用同一个 EndDelta 源程序，ONLY_END_CHANGED_READS_EQUAL 从 true 变为 false。只改期号、相同 cid 改 tid 两组前后均为 false。未在原路径覆盖旧结果。

### 认证与目录诊断 · 13:43:21–13:49:58

- 保留正式自动启动路径、逐跳拒绝与取消。原记录中的首页认证 302 发生在到达个人中心之前。现有模板只能解释到站后如何渲染，未证明认证过渡的只读语义。不盲试，不改写身份或请求头，不跟随未知跳转。人工到站能交给相同的本人、页签、页面边界、单卡、期次和完整性检查，合成成功不证明新进程自动复用登录。
- 一次性脱敏诊断放在测试源码 MoocAssistedCheck.inspect。只接收调用方已经获得明确许可且由本人确认后移交的独立上下文，不启动浏览器、不负责登录或观察登录过程。仅该上下文离线，禁止新请求和新 WebSocket，目标页另设优先阻断，防止早已有的页面处理器抢先接收请求。只接受唯一合格中心，输出 MODE=ASSISTED、两次阶段计数和结果。未执行显示 UNKNOWN，0 代表已查未通过或计数为零。两遍默认相隔 700 ms。全程不点击、不返回身份、日期、原始链接或候选对象，正常、拒绝、异常及取消均关闭移交的上下文。应仅接收全新隔离、无其他用户任务的专用上下文，现有连接及未知驱动崩溃情况未实测。
- 合成窗口模拟在线指示时仍拦截所有请求。移交后读前确认为离线，正常路径新请求 0、新页面 0。独立故障注入使页面主动发起一次合成请求，原页面处理器收件 0。自动 match 在合成登录提示时报 LOGIN_REQUIRED，同一组测试内已到站页面得到的结果仅归人工辅助，不修改自动结果。补验只见结束日、邻卡与隐藏期次、内层链接、同名、无可信边界、封面不符、账号或页签切换、出现分页、登录失效、挑战和取消。所有回放只用模拟数据。

### 下一步最少需要

先由 A 确认平台能否提供针对本人当前目标卡片的官方只读依据。若仅靠新接口才能取得，应先核实用途与最小访问范围，再另行批准。所需字段限公开课归属、同卡课程标识、有效开课期标识、明确期号或原始起止时间及必要的完整性标记。必须能将这些字段与同一条已选记录对应，不能靠同名跨表拼接。没有这层依据时不建议用户重复登录。

若有新证据，建议只安排一次本人到站。调用方先核对新授权、专用独占和单次使用约束，用户到达公开课列表后本机确认，移交目录诊断，双读后立即释放。目录权限不包含进入课程。正式 L1 仍需官方可核对的只读认证交接。L2 需正式 match，L3 需本人另行确认绑定及获准的同期清单核对。

### 正式交付 · 13:49:58–13:55:13，随后复核

仓库根 PowerShell 7.7.0，Java 21 语言级别，已有 Chrome 和 Playwright Java 1.55.0。启动前检查了固定 HEAD 和唯一状态行。Begin 仅用于本轮首次干净开工，以下命令按节点执行。

~~~powershell
git status --short
& ./docs/agents/round10/Lane.ps1 -Lane B -Mode Begin
& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Preflight
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD='1'
& ./docs/agents/round10/Lane.ps1 -Lane B -Mode Resume
& ./docs/agents/round10/Lane.ps1 -Lane B -Mode Seal
& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Delivery
& ./docs/agents/round10/Lane.ps1 -Lane B -Mode Seal
& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -CheckReport -Delivery
git diff --check HEAD -- plugins/mooc/src
git status --short
~~~

- 改动为 `plugins/mooc/src/main/java/org/quietcampus/mooc/` 下 MoocBrowser、MoocConnector、MoocPublicCard 和 MoocTerm。新增同包测试源 MoocAssistedCheck、MoocAssistedCheckTest 两个文件，均应纳入审核。未改变共享接口、POM、构建工具或其他线文件，无暂存、提交、额外安装、外部模型或费用。
- PASSED，插件 99 项（辅助 7、连接器 12、目录 50、插件 8、跳转 9、回放 13），共享契约 13 项，失败 0、错误 0、跳过 0。含主文档、脚本、弹窗、在途取消及路由失效的本机回环保护，禁止目的地实收 0。覆盖同课换期、登录失效和分页后旧游标可复用，改期后互评记录不变，再次同步不重复。未接触真实登录或清单。机器报告 `plugins/mooc/target-lane-report/verification.json` 的 realAccess 为 NOT_TESTED，复核 LANE_REPORT_OK。Surefire 留下跨盘绝对类路径提示，未更改构建配置，所有套件均执行。
- 源码 Seal 前后均 21 文件、6 项改动，SHA256 `2A1CD7B34FC234B5943CD29F001F2C8E7235AB61F142B6DD41DA74171F9654A8`，与机器报告一致。已核对 2 个未跟踪测试文件和 4 个修改文件的 UTF-8、隐私、行尾空白及差异。其他线在途修改保留。复核时周余 42%。
- 独立产物均位于 `target-round10/B/`，各次使用新目录。EndDelta-134207220、EndDelta-134250009 为改前和改后。CheckHandoff-134619449、CheckHandoff-134807147 为阶段检查及补充普通链接和等价日期。CheckIsolation-134929084 为自动与辅助分离、旧路由处理器收件 0。每个目录含同名 Java 入口和 offline.log。定向实验使用模块测试类路径，按 UTF-8 以 javac --release 21 编译至新目录运行，交付由正式测试独立覆盖。`target-round10/B/Delivery-134957950/delivery.log` 为最终构建日志。旧轮材料未改，所有本轮合成窗口已关闭。
- 北京时间 2026-12-31 13:40:00–13:55:51，墙钟 951 秒。正式验证 315 秒，其余调查、编码、定向验证和交接 636 秒。等人待机 0 秒。B 至此停写。

## 第十轮联测退修 · 弹窗先于首个受控导航

- A 退回的离线联测在 `publicPanelOpensOnlyItsTitleAfterAnIndependentTermMatch` 命中旧 `MoocBrowser.tasks` 第 681 行，报 INVALID_DATA。原堆栈没有保存事件次序。离线回放让标题先开空白弹窗，等 `waitForPopup` 返回后才发出导航，旧即时断言在同一处失败。此时路由尚未确定课程，合法目标被提前判错。回放支持这一原因，未追溯推断实站行为。
- 本次仅改 `MoocBrowser.java` 和 `MoocDirectoryTest.java`。插件在既有超时内通过 Playwright 事件循环等待路由确认和弹窗实际地址，地址须与获准课程及期次一致。弹窗已知后只接受该弹窗主框架的文档导航，等待期间不再接纳首页或个人中心文档。禁跳、取消、关闭和超时均停止，退出时撤销待导航状态。无固定睡眠、重试或扩大请求。原有逐跳防护、本人、可见期次及清单核验保留。
- 复现入口位于 `target-round10/B/` 的 PopupOrder-140633576（旧即时断言加离线事件驱动）、PopupOrder-140722456（初改 6 项）和 PopupOrder-140859354（补充来源与关闭检查，共 8 项）。各自的 PopupOrder.java 用当时的模块测试类路径和 javac --release 21 在独立目录运行，结果见同目录 offline.log。新增 7 个 JUnit 场景及原联测用例通过。正确目标只放行首页、个人中心和课程各一次，返回 2 项。错用课程号、原页代发、提前关闭、取消和超时均无课程请求。换期跳转只到首个获准课程。所有新增场景弹窗与会话各关闭一次，6 个失败分支均未进入清单。
- 退修前以 Resume 对应首次交付摘要 `2A1CD7B34FC234B5943CD29F001F2C8E7235AB61F142B6DD41DA74171F9654A8`。按上节命令 Seal、Delivery、Seal 双次一致，最终 21 文件 7 项变更，SHA256 `4140B7C7218BA2DCBFF170767469703A0176B0C2A8CB6107D1E18E3FBE8FD41D`。日志 `target-round10/B/Delivery-140945891/delivery.log`。插件 106 项（含目录 57、逐跳保护 9），共享契约 13 项，失败、错误、跳过全 0。机器报告 PASSED，复核 LANE_REPORT_OK。git diff --check、UTF-8、隐私和行尾检查已通过，含 2 个未跟踪测试文件。其他线改动保留，未改索引。
- 等级为合成回放及本机离线运行，realAccess 为 NOT_TESTED。未开 MOOC 专用窗口、未占用真实会话，未做实站读写、绑定或回执核验。全工程复核由 A 在独立副本完成。交付验证前周余 41%，收尾时查询未返回有效值，未追加高耗步骤。
- 退修时间为北京时间 2026-12-31 14:02:40–14:16:06，墙钟 807 秒，含正式验证 322 秒。等人待机 0 秒。交付即停写。
