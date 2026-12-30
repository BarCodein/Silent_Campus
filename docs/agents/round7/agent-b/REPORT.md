# B 线 · 第七轮交付记录

仅本线在开工后追加。当前无测试结果。

- STARTED　时间、BASE、范围、起始指纹。
- READY / PARTIAL / BLOCKED / FINDING　完成项、版本依据、最小复现、测试结果、输出路径、起止时间、阻塞、未验范围、最终指纹。分开记录合成、真实只读及独立回执。只保留脱敏证据。

## STARTED · 2026-12-31 01:08:15 北京时间

B71–B74，BASE 0b875f4e7a60105a05ebe8be318b3ca960e9aa07，Begin 16 文件 0 改动，BCF99B29328473391F0B6680E27C71A9D84654AFCA1F50CA373F17BDB1BA5D86。

## PARTIAL · 2026-12-31 01:22:01 北京时间 · 共 827 秒

### B71 · 证据和取舍

复核 [Study Pilot 0.3.16 本机验证](../../../research/study-pilot-runtime.md)及[原有研究](../../round5/EVIDENCE.md)。上游作者的读取声明、原 93 项离线结果与实站分开。[分页源码](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/courses.ts#L137-L181)按课程类型、页号读取并按期次去重，目录与学期详情分层。[会话判断](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/policy/session.ts#L150-L177)依赖会话材料或试读目录，试读成功也可能没有本人标识。其 MIT 代码、扩展、凭据读取和 RPC 均未引入。没有另装依赖或调用模型。

[官网个人中心](https://www.icourse163.org/home.htm)匿名、无凭据、禁止跳转，只读公开 HTML 和其版本化脚本文本，未执行。模板用当前用户编号核对中心归属。公开 pt_web_home 1c70a17d 与 core 06d26d26 可见当前用户和昵称引用。未找到证明自动认证跳转或额外 RPC 可在当前授权内安全使用的依据。选择本人经官网到站后断网验证归属与可见姓名的一致性，验证通过后独立实现。未增加网络例外。

### B72 · 本人辅助与正式入口分列

- 经 A 协调本轮单次许可，01:10:37 启动前复核 RUNNING、BASE、专用占用 0。禁用自动下载，既有专用 Chrome 本人自行导航及确认。其后仅该上下文离线，拒绝新请求。中心 1，当前用户标记 1，中心归属一致 1，昵称存在且匹配可见叶节点 1，登录或挑战提示 0，MOOC 页签 1 且选中，已查分页或忙碌标记 0，目标在学锚点 1。卡片两级父元素内完整日期 1、完整区间 0、简式期次 0、显式期次控件 0、静态链接 0。两次间隔 700 ms，页内对照身份、姓名、目标名称及日期匹配结果稳定，原值未输出。只能证明当前检测范围，不能断言整页无其他期次或目录完整。未进课程，未触及 SPOC、题面、绑定或私人库。窗口与确认合计约一分钟，关闭后占用 0。此授权已耗用。
- 自动实站本轮未重跑。[上轮](../../round6/agent-b/REPORT.md)首页未知认证跳转仍应阻断，不推定掉线。无可确认的完整期次，未取得正式 match，L1–L5 均未通过。本人辅助不代替正式进程，未验真实清单、独立回执、宿主显示和重启。
- plugins/mooc/src 新增 MoocIdentity、MoocTerm，修改 MoocBrowser、MoocSnapshot、MoocConnectorTest、MoocDirectoryTest、MoocRehearsalTest。公开课在页面内核对当前账号与中心归属、唯一可见姓名及切换，返回昵称加本地比对后缀（编号摘要前 128 位），不记录原始标识。该标签供宿主本地确认，旧纯昵称不自动迁移。课程页复核同标签。明确期次或有效完整日期范围才能继续，单独日期和仅有链接编号不接受。页面实际能否通过更严格的可见性检查、课程详情的本人及期次复核仍待验。

### B73–B74 · 合成与交付

- 离线定向通过 MULTI_OK、DATE_OWNER_OK、OFFLINE_OK。多页合并仅验证已具备页序、总量、同一期次和稳定任务编号的合成片段，跨页相同记录去重，缺页、冲突及错范围失败，旧游标复拉一致。浏览器真实分页仍拒绝，未接未审来源。覆盖同名异号、分开提交与互评截止、未知状态、换号及过期。断网合成题面换序后按原编号在独立副本试填并读回，未打开真实题面。
- Windows PowerShell 7、JDK 25 release 21、既有 Chrome，禁下载。根目录 docs/agents/round7/Lane.ps1 -Lane B -Mode Begin、Resume、Seal，tools/Test-DevelopmentLane.ps1 -Lane mooc -Preflight、-Delivery、-Delivery -CheckReport。交付 251 秒，插件 83（连接器 12、目录 45、跳转 8、插件 8、演练 10），契约 13，失败、错误、跳过均 0。回环禁止目标实收 0。机器报告 plugins/mooc/target-lane-report/verification.json 仅覆盖离线。git diff --check HEAD -- plugins/mooc/src、git status --short 及新增两文件已核。未动索引或其他线。
- 前后 Seal 一致，18 文件，7 项变更，SHA256 B82DDC759BFE3BC2F395CAA404FE5EFF9F544759939FFCBF0651210EAD4FAC48。B 已释放并停写。A 可核验该指纹。下一步需先有官方支持的认证交接及可复查的完整期次证据。之后由正式 match 唯一确认，再交 A 协调本人绑定，按 TASKS 的 open → pull → close 核对同期清单及重开。不得沿用本轮同窗许可。
