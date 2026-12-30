# B 线 · 第六轮交付记录

仅 B 追加。PREPARED 不写开工记录。批准后记录北京时间和基线，收尾写一次最终结果。若阻塞只补一条最小依赖说明。

- STARTED　时间、BASE、起始指纹和本轮范围。
- READY / PARTIAL / BLOCKED / FINDING　完成范围、命令、通过与失败、输出位置、变更路径和最终指纹。分别标注静态分析、离线合成、真实只读、实站未经验证。
- 交接　复现步骤、未解决风险、后续最小动作。记录实际起止、测试耗时和等待，勿记真实身份、网页原文、凭据或账号信息。

## STARTED · 2026-12-31 00:14:15 北京时间

B61–B64，公开课只读及离线回归。BASE 8b7f3d0a38d0fdb1eb4bad4dab19f16616712567，Begin 16 文件、0 改动，D109A871642F984C7F3A41CF21CDBF4D229400FC4FA43EFAFFC0C9A5AE65A68C。

- 阻塞交 A · 正式 match 首页同源 302，OTHER_AUTH_PATH=1，非已核对的会员登录页路径。拒绝下一跳，专用占用 0→0。需 A 协调本人在专用同窗自行到达并确认公开课目录，随后仅断网核对本人标记和期次。无需重复登录试错，不授权自动认证。
## PARTIAL · 2026-12-31 00:24:50 北京时间 · 共 636 秒

**B61 真实只读，L1 未通过。** [第五轮证据](../../round5/EVIDENCE.md)、[上轮现场](../../round5/agent-b/REPORT.md)、[Study Pilot 0.3.16](../../../research/study-pilot-runtime.md)分开看目录、学期与个人状态。独立实现，不复用其传输、凭据或执行器。[官网首页](https://www.icourse163.org/)匿名无跳转读取 200，未见可核实本人身份的候选控件。公开登录页面能证明有登录界面，未证实本次认证动作只读。新进程 JDK 25 --release 21，本线临时编译目录优先于已有插件测试类路径，DirectorySmoke 无参 SYNTHETIC_OK，随后 --directory-only 调正式 MoocConnector.match，诊断版指纹 159241C83FD32E018C6B790E6915153F0AF9680325B759A4CA45AA2187687CCB。11.028 秒，HOME、HOME_302、OTHER_AUTH_PATH、REDIRECT_BLOCKED、LOGIN_REDIRECT_BLOCKED、QUERY_REDIRECT_BLOCKED、CLOSE 各 1，UNAVAILABLE。未跟随，无目录，不能推定掉线。占用前后均 0。最终版未重跑相同阻塞。未增加放行路径。

**B62 仅本人同窗辅助，L2 未通过。** 经本次明确许可，空白专用窗口由本人自行导航并在本机确认。确认后仅该上下文断网并拦截新请求，两轮 600 ms 间隔的结构计数相等。中心 1、选中公开课页签 1、符合目标名称及学期结束提示的锚点 1，原账号选择器 0，简式「第…期/学期/次开课」在锚点上两级范围命中 0。未覆盖所有日期型文字，也未验证本人标记与期次内容稳定。页面含个人中心用户参数，同值链接 11，带文字 10，用户相关图片带替代文字 1，均不能单独证明当前身份。不取昵称或参数值作替代。未点进课程。已关闭，专用进程 0。窗口等候与确认约 1 分钟，期间并行做离线检查。首次辅具启动时 Playwright 默认触发 Chromium 下载，显示 0% 时中断，未确认缓存残留，未完成安装。随后显式禁下载并使用既有 Chrome。该临时入口不随插件交付，不得沿用本次人工授权。

**B63 离线通过，L3–L5 未验。** plugins/mooc/src 下 MoocBrowser、MoocConnector、MoocRedirectGuard、MoocSnapshot 及 DirectorySmoke、MoocDirectoryTest、MoocRedirectTest 共 7 文件。保留无参入口与跳转前拒绝，增加认证分类、可见挑战停止、身份缺失/多标记诊断，提前检查并复核本人，排除泛昵称及隐藏或对话区域干扰。公开课同名行须有稳定编号，分开提交与互评截止及本人状态，次数和阶段不推定个人进度。测试包括回环禁止目标实收 0、断网分页失败和恢复、重复拉取、账号变更及合成同名作业。未绑定，未读真实任务、题面或个人库，未调用真实 PREVIEW，未访问 SPOC。下一步由 A 核实官方允许的认证交接及可明确指向当前用户、期次的证据，再做正式 match，本人确认后才用 TASKS 的 open → pull → close 逐项对照，重开复拉。

**B64 冻结。** Lane.ps1 -Lane B -Mode Begin / Resume / Seal，Test-DevelopmentLane.ps1 -Lane mooc -Preflight、-Delivery、-Delivery -CheckReport 通过。离线交付 213 秒，插件 79（目录 42、跳转 8、连接器 11、插件 8、演练 10），公共契约 13，失败、错误、跳过均 0。机器报告 plugins/mooc/target-lane-report/verification.json 仅覆盖离线。git diff --check HEAD -- plugins/mooc/src 和 git status --short 已核，无本线新增源码，未更动索引或其他线。测试前后 Seal 16 文件一致，SHA256 BCF99B29328473391F0B6680E27C71A9D84654AFCA1F50CA373F17BDB1BA5D86。B 已释放会话并停写。
