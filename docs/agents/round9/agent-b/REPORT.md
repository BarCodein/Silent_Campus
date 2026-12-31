# Astra B · 第九轮交付

## STARTED · 2026-12-31 12:54:26 北京时间

BASE 342739e14d208ca4113ff46b2e0938e979b77100。Begin 0 改动、19 文件，C6E46A8E0F4977DA1D1648C1A5A10622B5C885B298A093E4E0405B7907B8CA4A。Preflight LANE_READY，复用同一源码指纹的上轮验证（88 + 13，目录 47），机器报告的旧基线提交与本轮不同，交付时重建。周剩余 46%，开始时辅助许可待登记。

## 结论 · PARTIAL

| 项目 | 正式自动路径 | 本人辅助 | 合成验证 |
| --- | --- | --- | --- |
| B91 入口 | 实站 NOT_TESTED。仅公开课本人中心新增精确 `#/home/course`，未改变认证跳转策略 | PASS。本人到站后唯一中心可识别 | PASS。正式 match 允许正确入口，地址近似、错误中心、编码、重复或额外参数、错域、SPOC、加载后改片段均拒绝 |
| B92 卡片与期次 | BLOCKED。新模板解析器未在专用页面复验，期次未知 | 本人、页签、目标 PASS，原卡片边界 FAIL。未到期次复核 | PASS。复现旧解析器拒绝，修复后可识别带明确期次的单卡，只有一个日期时保留拒绝 |
| B93 认证与保护 | L1 BLOCKED。既有未知认证 302 无可安全跟进的新依据 | 不把本人手动到站计入自动登录 | PASS。单跳保护及取消、失去路由见交付回环结果 |
| B94 清单与恢复 | L2、L3 BLOCKED。无正式候选与确认绑定，条数、截止、状态均未知。L4、L5 现场 NOT_TESTED | 不在本次许可内，未进课 | 合成绑定验证期次切换、改期、互评、分页、登录失败与旧游标复用 |

### B91 与 B92 现场 · 12:54:26–12:59:11

- 参考[第八轮 A 验收](../../round8/agent-a/REPORT.md)、[第八轮 B 记录](../../round8/agent-b/REPORT.md)和原临时程序。正式 MoocBrowser 对同一入口在发起、最终定位、读取前后都作核验。同文档片段变化可能不触发请求拦截。旧合法入口保留，新增片段须是指定 HTTPS 主机、准确中心文件、单个规范本人参数和完整匹配的片段，仍须 MoocIdentity 核实归属。
- 先在临时目录运行 PathSample 调正式回放，随后 CardStages **无参数**仅跑离线合成。12 个错误地址均拒绝，21 种阶段场景通过，包括官网首页与唯一中心并存、重复中心、页签错、加载中、邻课日期、同名、嵌套、显隐、同址和异址封面、单日期、冲突、复读间身份或期次变化。未知项输出 -1，不能当作零。位置为 `target-round9/B/stages-synthetic.log`，仅合成内容。
- 登记 APPROVED_ONCE 后，12:58:20–12:59:11 本人一次专用同窗。本人从首页自行到站并确认后才断开该浏览器上下文并拦截新请求。间隔 700 ms 的两次结果一致。中心 1，离线 1，登录或挑战提示 0，正式本人归属复核 1，现有完整性检查通过，已查分页标记 0，公开课页签 1 且选中，目标可见锚点 1。旧最近边界 0。锚点直接父 div 只有 1 个子元素，包含 4 个可见锚点，其中有文本的 3 个、有 href 的 3 个。标题和链接标记复读一致。不能据此证明目录无其它缺口。
- **未执行的现场阶段**包括嵌套边界内链接归属、封面和标题同目标判定、同卡可见期次字段数、完整区间、期号及正式 unique。现场为 CARD / NO_CARD，辅助程序遇到多个文本链接即停止下钻，未把多条链接误报成多个候选。诊断计数没有直接证明现场类名。新模板的识别和测试在关窗后完成。专用进程占用 0 → 0，已通知 A 并归还，许可 USED。无再次开窗，不接触日常浏览器、凭据、个人库或登录过程，未读取其他课程、SPOC、题面、成绩或真实清单，未绑定或写平台。未保留真实地址、参数、网页、截图或令牌。

### B92 模板核查与修复 · 12:59:11–13:05:35

1. 匿名只读[个人中心公开模板](https://www.icourse163.org/home.htm)、[公开课程模块](https://www.icourse163.org/pub/h/home/desktop/modules/course/index.html)、[公开卡片组件](https://www.icourse163.org/pub/h/home/desktop/components/coursePanel/coursePanelBody/courseCard/component.html)、[对应版本的模块脚本](https://mc.stu.126.net/pub/s/tp_home_desktop_modules_course_index_50ac605eb84e9f860c693c329dfc8765.js)。只读公开静态文件，不带用户会话，不执行代码，不跟随重定向。官方卡片是外层可点击锚点，内含学校、进度等独立操作。该结构能解释现场计数，仍需同版实站验证。公开脚本用学期结束时间拼出在学状态，状态可能只显示一个结束日期。模板未证实有独立可见期次。不能从不得而知的开课日期、标题、地址或单个结束日期推算期次。
2. 独立构造四链接合成 DOM，首轮在旧 MoocPublicCard.read 报 INVALID_DATA。正式实现限定唯一外框、标题、封面和可见状态，按结构隔离内部操作，不取其文字或网址作课程定位和期次。复核标题与封面一致，绑定后仅以再次核对的标题节点为入口。普通双链接卡必须是唯一可见封面图与标题，且两者解析到完全相同、含明确学期标识的合法目标。地址标识只证明双入口指向相同，不能充当期次。
3. 没有独立可见期次则报 TERM_MISSING 并停止。以明确期号或有效完整区间做合成正例，单个结束日期只可核对矛盾。完整期次字段是测试条件，未声称官网实际有该字段。学校、进度等内层入口不能提供期次。隐藏、异址、相邻卡片日期、不同名封面、不同期次同名、错误边界与冲突均有反例。EvidenceSample 定向结果 PANEL_OK、EXISTING_OK、TITLE_OK。

### B93 / B94 · 13:05:35–13:08:13

- [Study Pilot 0.3.16 实测与来源](../../../research/study-pilot-runtime.md)区分作者声明、公开反馈和 93 项既有合成验证。[课程实现](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/courses.ts)从已有认证环境取得分类型分页结果和学期字段，外层无会话与内层空页有区别。未复制第三方实现或调用课程 RPC。[官网中心脚本](https://mc.stu.126.net/pub/s/pt_web_home_1c70a17d8ea0a0f8f9f7fec00d39ac66.js)确认公开课页面路由，不能证明认证过渡只读。[Playwright Route.fetch 文档](https://playwright.dev/java/docs/api/class-route#route-fetch)说明零次重定向的语义。本人自行导航可经过网站认证流程，正式程序只取已许可的单跳响应。不能把 302 归因于某个请求头、账号失效或页面片段。本次未再请求专用会话首页，不放行未知路径、不改写头、不模拟身份。
- RecoverySample 使用正式 open → pull → close 和离线合成绑定。期次不符时停在详情前，登录失效时停在清单前。重开后用旧游标，稳定标识作业改期生成第 2 版，互评记录未变，再拉结果不重复。定向结果 RECOVERY_OK。分页末端、重叠去重和缺页由 MoocConnectorTest 验证，真实页面见未处理分页仍拒绝交付完整清单。
- 下一步由 A 协调官方支持且可核查的只读认证过渡及独立可见期次来源。B 仅在新增依据和许可范围内验证。不得把模板推断、辅助双读或合成候选作为正式绑定。L1 和 L2 成立后再由本人核对绑定，L3 需正式同步与同期清单逐项比对。

### 封版 · 13:08:13–13:12:11 验证，随后复核

根目录 PowerShell 7.7.0，Java 21 语言级别，Playwright Java 1.55.0，使用已有 Chrome。按时间顺序的主要命令如下，Begin 仅限首次路径干净时运行。

~~~powershell
git status --short
& ./docs/agents/round9/Lane.ps1 -Lane B -Mode Begin
& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Preflight
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD='1'
& ./docs/agents/round9/Lane.ps1 -Lane B -Mode Resume
& ./docs/agents/round9/Lane.ps1 -Lane B -Mode Seal
& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Delivery
& ./docs/agents/round9/Lane.ps1 -Lane B -Mode Seal
& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -CheckReport -Delivery
git diff --check HEAD -- plugins/mooc/src
git status --short
~~~

- Delivery 237 秒，PASSED。插件 92 项（连接器 12、目录 50、插件 8、跳转 9、回放 13），契约 13 项。失败 0、错误 0、跳过 0。机器报告 `plugins/mooc/target-lane-report/verification.json` 标记 realAccess=NOT_TESTED，独立核验 LANE_REPORT_OK。离线证据含正式路径回放，不代表实站验收。
- MoocRedirectTest 回环实收断言通过。主文档、子脚本、弹窗各有 302 首跳，禁止目的地合计 0。在途取消不交付响应，取消后的新请求实收 0，移除路由后新导航、弹窗和数据请求实收均为 0。该模拟不能证明任意浏览器崩溃或认证过渡安全。
- 正式变更仅 7 个既有文件。MoocBrowser、MoocPublicCard、MoocTerm、MoocConnector，以及 DirectorySmoke、MoocDirectoryTest、MoocRehearsalTest。未新增源码或改公共签名、构建、POM 和其他线文件。无暂存、提交、外部模型或付费。编码与差异检查通过，旧轮产物只读。
- 临时目录 `target-round9/B`。delivery.log、stages-synthetic.log 仅作本机核验。定向实验按模块测试类路径在该目录以 UTF-8 和 `javac --release 21` 编译后运行同包 PathSample、CardStages、EvidenceSample、RecoverySample 无参数入口。CardStages 属于新卡片修复之前的结构诊断，不能替代正式回归。本人模式已用尽，不复跑。
- 两次 Seal 和机器报告一致，19 文件 7 改动，SHA256 `48B240F6704BA7731AFDAC39C675D640F3A244024C81A64BD006CA44FDFF5B46`。周余 45%。B 已交还资源，停写。
- 北京时间 2026-12-31 12:54:26–13:12:50，合计 1104 秒。按墙钟分段，本人开窗、确认、双读和释放合并计 51 秒，未单独计量其中等待确认时间。其余开发、核验、交接 1053 秒（含交付验证 237 秒）。无等人待机或等待其他线。
