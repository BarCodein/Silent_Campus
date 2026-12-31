# A · 第十轮交付记录

## STARTED · 2026-12-31 13:39 北京时间

BASE 3592803ba01a6a6017f8444ffbd23af460355d5d，Begin 自有目录 0 文件，周余 43%。13:40 续接原 B，C、D 记录分别为 13:46、13:47:21。A 限公开资料和离线回放，研究路径 tools/p0/im-host-r10、docs/research/im-host-r10.md，另负责协作记录、核对和集成。无私人数据、真实通知、个人账号、安装或系统设置变更。

## A 调研交付 · 13:58 核验完成

- [研究报告](../../../research/im-host-r10.md)和[复现命令](../../../../tools/p0/im-host-r10/README.md)。target-round10/A/inspect-01 下 15 个文件的 git hash-object --no-filters 结果与 sources.tsv 全部一致。按 README 顺序只用合成输入，微信通知 12 项、Android 上游 15 项与补充解析 12 项、开机与重连回放、QQ 机器人 3 类分发、5 组判断和恢复信号通过。Android 测试替代了系统与存储。微信同文去重会漏报，Android 汇总可能当正文，QQ 机器人事件不能替代个人收件。未安装第三方应用，实际个人后台覆盖未知。A 两次 Seal 与 Verify 一致，16 文件，8D6C8C5DFF04907D5C850D9891F32DAC9A7F713AA94C5AA162234945B1793CC5。
- B 13:55:51 停写。13:56 在相同 HEAD 独立 Verify 及 -CheckReport -Delivery 通过，21 文件改 6，2A1CD7B34FC234B5943CD29F001F2C8E7235AB61F142B6DD41DA74171F9654A8。审查 4 个正式类和 2 个新测试类。新增日期仅用于同次读取消歧，未降低正式期次要求。辅助入口仅测试包接管已确认的上下文，断网双读后关闭。自动认证和期次仍阻塞。按基线加 21 个逐文件复核过的源码，13:57 开始隔离集成。
- D 13:56:29 停写。13:57 Verify 一致，17 文件，935304BC4370D3ED4F3962CD140171C9A430A1F2F02A3C69E5E5B4547AA6AD20。复核 run-002 中 9 份合成清单仅 1 份通过静态门槛，20 例 14 停 6 继续。拒绝和撤权时读取数 0，2 次迟到事件未消费，2 个可见样例均未计为新消息。检查脚本无通知调用、注册、安装或删除，未重复运行。仅 Windows 通知来源理论上无需打开单聊，系统级权限与真实投递均未测。

## 用户选定路线 · 纯电脑先验证 Android 模拟器

用户在初版研究完成后明确优先纯电脑。下一阶段以此处顺序为准，手机转发及 Windows 通知先保留对照。

1. A 已复查本机 Win32_ComputerSystem、Win32_OptionalFeature、PATH、SDK 环境变量及七个候选目录。Windows x64，约 31 GiB 内存、D 盘余 232 GiB，满足[建议的内存和空间](https://developer.android.com/studio/run/emulator)。VirtualMachinePlatform 已开，但 HypervisorPlatform 的 InstallState 为 2。未发现官方模拟器、系统镜像、adb 或 SDK 管理器。尚无可运行的官方虚拟设备证据。没有改配置或尝试登录。
2. 下一轮 A 先单列授权范围。获准后才在 D 盘放置官方 SDK、模拟器和单一测试镜像，核实许可和[加速自检](https://developer.android.com/studio/run/emulator-acceleration)。WHPX 变更、管理员操作或重启须另经用户安排。加速不可用或镜像启动失败，记录条件，不接个人账号。
3. 使用无私人信息的全新虚拟设备。仅合成应用发布通知，测试应用经手动授权使用 [NotificationListenerService](https://developer.android.com/reference/android/service/notification/NotificationListenerService)。首次可见设置后验证[无窗口启动](https://developer.android.com/studio/run/emulator-commandline)。主机仅监听回环，使用[官方主机别名](https://developer.android.com/studio/run/emulator-networking-address)及一次配对认证，只送预设事件号。核对两条同文、更新、折叠、重复、断线恢复、队列回执、退出及撤权。未授权、来源不符或撤权后接收数必须为零。冷启动和重开各测一次，记录时长和空闲内存。电脑关机时虚拟机也停，不能保证补历史。
4. 先取得模拟器支持情况的明确证据，再由本人决定是否单独授权测试账号和测试会话。独立验收 QQ、微信的兼容、首次登录、与手机共存、再次启动免交互及后台私聊和群聊投递。登录挑战、要求替换主设备或存在账号风险时停止。只按实测覆盖报告，不能把模拟器可启动算作个人消息可达。

环境选择附加检查。优先评估[官方带 Play 标记的手机镜像](https://developer.android.com/studio/run/managing-avds)，保持发行配置，不为获取额外权限修改镜像。[微信](https://play.google.com/store/apps/details?id=com.tencent.mm)与 [QQ](https://play.google.com/store/apps/details?id=com.tencent.mobileqq)有公开应用条目。条目可见不证明当前地区可安装或支持该虚拟设备。必须分别检查[系统与应用的架构兼容性](https://developer.android.com/ndk/guides/abis)、发行版本、是否需要额外商店账号及平台的正式支持范围。空机合成演示不依赖登录应用商店。

## B 首次联测退修

13:57:02 启动，独立副本 target-round10/A/int-30bba0ef4a，完整记录 smoke.log。原交付在模块测试通过，但同一摘要在集成中触发 MoocDirectoryTest.publicPanelOpensOnlyItsTitleAfterAnIndependentTermMatch 报 INVALID_DATA，MoocBrowser.tasks 第 681 行。弹窗出现时目标导航状态尚未满足检查。此前 99 项的模块记录不能覆盖这一结果。14:02 原 B 线已获同一任务 Resume，仅处理该问题及相关离线回归，不增加实站授权。

## 第十轮最终验收

- MOOC 修正后 B 在受控弹窗实际到达前等待，重放可稳定复现原失败，修后原用例与 7 个新增用例通过。14:09:45 交付验证，A 以相同摘要的独立副本 target-round10/A/int-944ee763fd 在 14:10:01 并行启动 workspace-smoke -CourseWeb -Offline，14:16:45 窗口结束。106 项插件与 13 项契约已计入全工程的 1,089 项，失败、错误、跳过均 0。扩展、工作区、学习、课程、平台、课程宿主六组窗口通过，详见 smoke.log。合成数据，真实 L1–L2 阻塞，L3–L5 未测。补查官方认证跳转、同次开课身份后再考虑明确范围的实站复核。B 最终摘要 4140B7C7218BA2DCBFF170767469703A0176B0C2A8CB6107D1E18E3FBE8FD41D。
- 手写 P0。抽看同稿“平衡位置、振动、速度”和两字体的整页。龙藏体轻档横画更清楚，志莽行书仍有浓重笔锋。A 发现旧统计漏计原块分裂。C 停写且用户批准后修正，补了 5 组双尺度合成回归。执行 Test-Paper.ps1 -FontDir 指向同一已核准缓存。run-006 通过，源码两次摘要 46634F822CD4D9123A256DE74E8049F06F26D618E9D443093E195CD22E0669C2。随后仅更正两份说明，复核编译输入 33 项与审计摘要相同，两张表逐字汇总相符，70 份产物与 run-005 字节一致。文档修订后的 Seal 两次均为 FFCC216E1CD5BD57FEC1A1B1EBEEE83E701C930AEC5D2E7CCBC8076CD6F9B83E。详见[断连统计](../../../research/paper-r10.md)。志莽中档的“动”有四倍掩模分裂，龙藏轻档的“置”在正文尺寸亦需留意，暂不切换正式字体。
- [本机交互对照](../../../../target-round10/A/compare/index.html)可选两字体共 12 档。独立读 PDF 单页图层，核对每像素与对应 PNG 一致，抽查三段公式像素差 0，两份原样与上轮文件相同。断网 Chrome 检查 390、1280 两种宽度、4 个区域、全部选项、快捷对照、还原及互换。无网络请求需求。生成物不提交。
- 本轮新增可直接体验的是上述离线样张。用户自行转发两份 DSH 提示词，另确认虚拟机优先及 C 纠错接手。未要求实机配合、登录或测试消息。A 全工程首次约 4 分 32 秒，修复复验 6 分 44 秒与 B 交付并行，晚于 B 停写约 39 秒。C 修正、核验和最后归档另计。
- 14:17 置 PAUSED，同一 BASE 下四线 Verify 和 B 的 -CheckReport -Delivery 全通过。周余 41%。本地分批提交为 5e1b0dd（MOOC）、587cd3e（通信调研）、30454ce（通知）、e97836b（字体与断连修正）。无推送，无新增现场权限。
