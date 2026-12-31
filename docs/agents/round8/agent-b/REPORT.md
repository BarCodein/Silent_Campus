# Astra B · 第八轮记录

待开工。由本线在启动后填写，未测结果不得预填为通过。

- STARTED　北京时间、BASE、Begin 摘要、授权边界与前置检查。
- 各批次　工作内容、耗时、测试、等待及阻塞原因。写明证据来源、差异、最小复现与输出位置。
- 交付　状态、起止、前后 Seal、通过/失败/跳过、未验范围、资源释放、需要 A 协调的事项。不得记录隐私数据。

## STARTED · 2026-12-31 12:01:14 北京时间

B81–B84。BASE 2c675b80eaf2c306cf260b5af2ace7be8cfb0b48，Begin 19 文件 0 改动，4EC17707FD8358CA28155CC7DDBE11574AFB34CDA0DB8ACF315AB12526328068。周剩余 49%，Preflight LANE_READY。仅公开课只读，旧同窗授权已用尽，先做无需本人的部分。

## B81 · FINDING · 12:01:14–12:04:50

复用基线 8183f89 的[同版验证](../../../../plugins/mooc/HANDOFF.md)（插件 85、契约 13）。以 `git diff --stat 8183f89 HEAD -- plugins/mooc/src domain/src plugin-api/src pom.xml plugins/mooc/pom.xml` 核对无差异，先执行 `& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Preflight`。未动旧卡片负例，保留原 11 组拒绝与 4 组可用样本。

- [第六轮](../../round6/agent-b/REPORT.md)的正式专用入口停在首页同源 302，分类 OTHER_AUTH_PATH。手动导航由网站自行处理认证转换，正式保护器仅取已经允许的首跳，遇此 302 即停止。[第七轮](../../round7/agent-b/REPORT.md)本人到站后同窗断网两读，当前登录标记、中心归属和唯一可见昵称一致，公开课目标 1。旧的两级父元素检查只见 1 个日期，区间和期号均未见。三种证据分别是会话状态、归属和期次，不能相互代替。
- [Study Pilot 实测](../../../research/study-pilot-runtime.md)含作者声明、公开反馈范围和既有 93 项合成验证。复核 [0.3.16 课程列表](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/courses.ts) 与同版 endpoints.ts。作者的课程读取从已认证环境取得分类型、分页的结果，区分外层会话无效和内层空页，取 termPanel 的学期标识及起止时间。这不能证明新进程已登录，也没有授予插件调用该接口或读取完整个人课程库的权限。只借鉴证据分层，未复制其实现、会话或请求。
- 本轮仅匿名静态查阅[官网中心模板](https://www.icourse163.org/home.htm)、[核心脚本](https://mc.stu.126.net/pub/s/core_06d26d2637775e40a3c3730ec91449d9.js)和[中心脚本](https://mc.stu.126.net/pub/s/pt_web_home_1c70a17d8ea0a0f8f9f7fec00d39ac66.js)，不带用户配置、不跟随跳转、不执行脚本。核查 webUser、getMyLearnedCoursePanelList、_formatCourseCard 和 _doManipulateTerm。核心脚本以学期起止和时间判定状态，页面可以只呈现状态或一个日期。静态代码不能证明本人当前卡片显示完整区间，也未给出本次 302 可自动跟进的只读依据。
- 上次独立回环已发现原生导航与单跳取响应的请求形态不同，重启时会话标记也可能有差异。两个因素都是假设，无实站对照可归因。未复跑旧的 302，未仿造头、放行跳转、调用课程 RPC 或使用 CDP 原型。

## B82 / B84 · PARTIAL / READY（仅离线）

- 约 12:04:50–12:08:39，回环预试与正式守护回归。公开课原生网络默认离线，仅现有请求策略通过的单跳取响应可交付。关闭、超时、取消时禁止后续取响应，取回时再次检查，拒绝迟到的响应。已经到达服务端的请求无法撤回。未增加允许路径或改写请求头。
- 在 `MoocRedirectTest.publicBrowserDeniesLateResponsesAndNativeTrafficAfterGuardLoss` 中，本机空白配置、生产启动参数、127.0.0.1 真实 HTTP 服务。200 主页面实收 1，脚本、弹窗首文档和主导航的 302 来源各 1，禁止下一跳合计 0。在途请求实收 1，服务端于答复前触发取消，页面未收到结果，取消后再次取数实收 0。移除路由后新弹窗、数据和导航均有失败事件，服务端实收分别 0、0、0。模拟的是移除路由及在途取消，未证明驱动崩溃、所有网络通道或真实登录链安全。官网脚本能看到浏览器离线状态，兼容性待实站验证。
- 12:08:39–12:12:50，新增最小反例。修改解析前定向运行暴露核对期间新增同名标签仍被接受、“第3期作业即将截止”被认作期号、第二遍读行中新出现分页却仍返回清单。现于异步身份核对后复查唯一可见节点，读取卡片时对照同一快照的名称、期次、地址，复核本人、页签、数量和完整性。行复读后再核对清单与课程，分页出现则不交付游标。定向测试首次把变动过早触发在昵称扫描阶段，改用仅在读取期次时才访问的时间字段，确认账号、链接、页签选中状态、隐藏和分页变化均受检。对应 MoocRehearsalTest、MoocDirectoryTest。原有中断用例补验取消信号。
- 12:12:50–12:14:20，在本线临时目录准备一次性同窗辅助流程。临时编译时限定 Java Clock 以消除同名冲突。无参数仅跑合成网页，间隔 700 ms 两次，复用正式 MoocIdentity、MoocBrowser.cards 与 unique，核对单卡片和字段计数。单日期、完整有效区间、无可信卡片边界三组的唯一候选数依次为 0、1、0。临时程序不是正式 match，不参与构建。所有临时浏览器已关闭。

## B83 · BLOCKED · 现场证据

| 入口 | 本轮结果 | 仍需的证据 |
| --- | --- | --- |
| 自动 | 真实 L1 未证，仍停在既有 302 证据 | 可核对且获准的只读认证过渡，再由正式新进程确认本人 |
| 本人辅助 | 本轮没有新的同窗许可，未开窗。旧证据不续用 | 已告知 A，之后须由 A 先协调新的单次许可与专用配置占用。本人自行到站确认后，仅该窗口离线，双读目标卡片，不点击课程 |
| 合成 | 回环守护、目录、清单及恢复按离线套件验证 | 不折算实站等级 |

L2 未证，须本人、公开课页签、完整目录、唯一近代物理目标、同卡片明确期号或当前有效完整日期区间都成立，正式 match 后交 A 本机确认。单日期、标题和地址参数不作期次。L3 无合法绑定，未访问课程和清单，作业、单元测验、本人状态、提交及互评截止均未知。L4 主程序与 L5 真实重启复拉归 A，均待验。未接入日常浏览器或个人工作区，未读凭据，无 SPOC、取题、写入、下载浏览器或外部模型调用。

## 最终交付 · PARTIAL · B 停写

- 复现从仓库根目录使用 PowerShell 7.7，设置 `$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD='1'`，按顺序执行下列命令。已有 Chrome，Java 21 语言级别。测试临时产物在 target-round8/B，定向实验用本线构建测试类路径编译到该目录，启动 org.quietcampus.mooc.OfflineGuard、Focused 或 Assisted，均无参数。正式回归由交付命令独立运行。
```powershell
& ./docs/agents/round8/Lane.ps1 -Lane B -Mode Seal
& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Delivery
& ./docs/agents/round8/Lane.ps1 -Lane B -Mode Seal
git diff --check HEAD -- plugins/mooc/src
git status --short
```
- 12:14:20–12:18:59，交付脚本 278 秒。PASSED，插件 88（连接器 12、目录 47、插件 8、跳转 9、回放 12），共享契约 13。失败、错误、跳过各 0。realAccess=NOT_TESTED。日志 target-round8/B/delivery.log，同版报告 plugins/mooc/target-lane-report/verification.json。
- Seal 前后相同，19 文件中 9 项改动，SHA256 `C6E46A8E0F4977DA1D1648C1A5A10622B5C885B298A093E4E0405B7907B8CA4A`，与机器报告一致。无源文件新增，差异检查通过。其他线改动保留，未暂存或提交。A 可用 `& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -CheckReport -Delivery` 核验。
- 专用配置本轮未启动，B 释放独占并交还 A，不再自行使用。周剩余 48%。不等待用户或其他线。
- 北京时间 2026-12-31 12:01:14–12:19:29，实际 1096 秒。按墙钟分段，正式验证 278 秒，其余调研、定向实验、开发和交接合计 818 秒，等人待机 0 秒。
