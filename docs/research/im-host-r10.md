# 微信与 QQ 后台收件路线评估

2026-12-31，第十轮 A。目标是老师发给个人账号的私聊和已有班群。判断标准是用户启动 QuietCampus 后不用逐个开聊天，最好电脑也不用再登录。区分首次认证、恢复登录、机器冷启动、仅接收提醒和能否补拉历史。没有对个人账号进行任何新操作。

## 结论

首选验证**已登录安卓设备上的系统通知**。手机在场时，电脑无需安装或登录微信和 QQ。两端只做一次设备配对，手机端首次需要用户授予通知访问。来源应用仍需处于有效登录，授权或会话失效必须提示。手机收集端即使在 QuietCampus 关闭期间也要继续运行。只要上游未产生通知，收件箱就没有可补的消息。未发现官方允许第三方直接免认证、通读个人私聊及现有全部群的公开接口。

| 方案 | 是否要开具体聊天 | 必须保持的条件 | 电脑启动后能取什么 | 排序 |
|---|---|---|---|---|
| 已有 Android 手机 | 否 | 手机客户端登录、系统正常推送、采集器有权限并运行、配对 | 可设计取已捕获未确认的通知，加实时流。未实测 | 优先 |
| Windows 原生通知 | 否 | 对应电脑版已登录并实际向 Windows 发布通知，有通知读取许可 | 当前仍在通知中心的条目及新增条目。读不到已消失的部分 | 纯电脑优先验证 |
| 电脑 Android 虚拟机 | 稳态可无界面 | 虚拟机内另行认证，后台运行和应用兼容，通知权限 | 仅该环境收到的通知。宿主关机期间不能靠虚拟机持续收集 | 独立备选 |
| QQ 第三方会话桥 | 设计上可后台 | QQ 登录、外部运行时和版本匹配 | 依赖项目，超出稳定只读边界，不用个人主号验证 | 暂缓 |
| 微信与 QQ 机器人 | 否 | 单独机器人及平台授权 | 仅投递给机器人的事件。群覆盖和本人私聊要分开 | 单列扩展 |
| 桌面会话列表 | 部分情况无需逐个打开 | 客户端提供可读控件，常需保留主界面或焦点 | 一般只有最近一条，隐藏、折叠、同名均有缺口 | 不作主路径 |

## 关键源码与实验证据

下表的提交短号指向固定版本。项目声明、第三方反馈与本机验证分列。本机离线复现使用[独立入口与文件清单](../../tools/p0/im-host-r10/README.md)，没有安装第三方客户端或打包分发其源码。

### 个人账号的通知桥

- [North-latitude/wechat-qq-inbox · 161893d8](https://github.com/North-latitude/wechat-qq-inbox/blob/161893d8af7e97e94fe1ad72f02ab5d21213d0a0/android/app/src/main/java/com/local/unifiedinbox/collector/InboxNotificationListenerService.kt)，MIT，0.4.2。与目标最接近。源码按微信和 QQ 包名排除其他来源、跳过系统标记的汇总、解析消息数组再用普通文本兜底。规则只按会话名和关键词判断。匹配后同事务保存去重表、收件箱和可选发件队列。配置好服务端才尝试上传。开机请求重新绑定并调度重试，连接回调本身不补拉平台历史。Android 依赖 SDK 35、WorkManager 等。SQLite 未另加密，配置使用本机偏好文件。上游有上传、已读和心跳等后端测试，本次未运行。只借鉴本地过滤、存储后重传和接收回执，不照搬明文库与宽权限。
- [NotifyRelay/Android · 5a0937a7](https://github.com/NotifyRelay/Android/blob/5a0937a703e61fd860be1ba4adafc8cffc249d09/app/src/main/java/com/xzyht/notifyrelay/feature/notification/service/NotifyRelayNotificationListenerService.kt)。作者提供局域网 Android 与 JVM 桌面配对。读了通知服务、转发处理、Gradle 和桌面测试样例。主许可 MIT，第三方另列。功能还涉及媒体、文件、剪贴板、通知双向回传，远超收件所需。参考设备配对、单向传递与断线恢复，不原样运行整套。未实机。
- [KDE/kdeconnect-android · 75bdff47](https://github.com/KDE/kdeconnect-android/blob/75bdff4763e0dc519488792a39bd369980732b5a/src/main/java/org/kde/kdeconnect/plugins/notifications/NotificationsPlugin.kt)。通知插件里有包级开关、对已有通知做静默标记及队列延迟，也有取消与回复能力。文件标注 GPL-2.0-only 或 GPL-3.0-only 或 KDE 接受的许可。只借鉴启动抑制和分应用开关，不能把镜像通知当平台回执。
- [pppscn/SmsForwarder · d7e5d56e](https://github.com/pppscn/SmsForwarder/blob/d7e5d56ef4dac6a4b460f910e3c39ed9b1c617d1/app/src/main/kotlin/cn/ppps/forwarder/service/NotificationService.kt)。BSD-2-Clause，Gradle 工程包括其他独立依赖。通知回调按设置过滤后提交 SendWorker，部分路径会取消通知。只参考任务队列，禁止在本项目传播到公网服务或操作源通知。未找到以上两者相应测试的可靠运行证据，未运行客户端。

### Windows

- [PepsiColaya/wechat-notifier · d9b9ae2e](https://github.com/PepsiColaya/wechat-notifier/blob/d9b9ae2e3d6e669bcb275798414dc951c92e711d/watcher.py)，MIT。Python、PySide6、WinRT。只轮询通知列表，启动基线、按 ID 与文本比较、短时抑制相同正文。原代码会尝试请求权限，使用通知首行前缀辨认微信，在确认来源前就提取文本。其 README 所提 test_notify.py 未在仓库根取到。对原模块做了本机纯合成验证，见下文。
- [flyl1u/fly-island · bdcd16b6](https://github.com/flyl1u/fly-island/blob/bdcd16b618bb3d6f865d76d01f2cb3d4606cf7af/src-tauri/src/win32/notification_access.rs)，GPLv3，Rust、Tauri、WinRT。订阅失败不放弃读取，按变化信号及定期校对读取列表。作者的[QQ 兼容性报告](https://github.com/flyl1u/fly-island/blob/bdcd16b618bb3d6f865d76d01f2cb3d4606cf7af/docs/qq-notification-compatibility.md)记录该环境一次真实可读 QQ 通知。代码包含自动修复和激活界面的功能，不能直接带入。其发送者状态查询遇到的错误与本项目订阅阶段错误位置不同，不能仅按错误码归因。该项目[微信路线](https://github.com/flyl1u/fly-island/blob/bdcd16b618bb3d6f865d76d01f2cb3d4606cf7af/docs/wechat-reminder-compatibility.md)还用任务栏信号及可选的会话列表，单独的任务栏信号没有可靠的发信人和正文。未执行其探针、辅助功能修改或修复脚本。
- [zddiao-max/wechat-message-notifier · fce620d5](https://github.com/zddiao-max/wechat-message-notifier/blob/fce620d518f88074b5acd5f6ac16166e44a63dca/Engine/IncomingPolicy.cs)。V4 源码公开但有非标准限制。读了接收判定、工作线程、构建及测试脚本。按列表选中状态和未读数量过滤。作者描述最小化仍可能可用，但收进托盘可能失去会话项，未证明冷启动覆盖。只做方案比较。
- [GEYUANwuqi/QuitBot · 5e4349d0](https://github.com/GEYUANwuqi/QuitBot/blob/5e4349d040df0959b0d95a946207c232cbb5f92e/docs/capabilities.md)、[treers2/qq-operations · d05c0168](https://github.com/treers2/qq-operations/tree/d05c0168f421d4b3ed538c29ecc6dba0e523d6b7)。前者沿用[上轮审阅](im-r9.md)，使用原生可访问性接口，操作效果与已加载页面有关，许可限制再分发。后者 README 明示会临时使用鼠标键盘，未执行。都不能保证安静后台稳定接收全部对话。

### 平台接口和第三方运行时

- [tencent-connect/qqbot-nodejs · 04a64a9b](https://github.com/tencent-connect/qqbot-nodejs/blob/04a64a9b3d287c342df66510529af62dea333fe6/src/protocol/gateway/event-dispatcher.ts)，MIT，1.1.0。官方 Node SDK 区分 C2C、群提及和全量群事件，调用前提是机器人已经得到平台事件。按[上游测试](https://github.com/tencent-connect/qqbot-nodejs/blob/04a64a9b3d287c342df66510529af62dea333fe6/test/middleware-builtins.test.ts)和本地回放，消息到达和中间件是否继续执行是两个独立条件。即使能在获准的群接全量，也无法用该身份读取别人发给本人的私聊。官方文档页本次读取失败，群权限以当前控制台为准，不能推断特定学校群已获准。
- [Tencent/openclaw-weixin · 2560efe6](https://github.com/Tencent/openclaw-weixin/blob/2560efe620427de3c3ceb4a6a4487fe0bab58ea0/src/channel.ts)，MIT。腾讯 OpenClaw 插件暴露 direct，monitor 通过长轮询及进度恢复收取机器人事件。此前[审阅](personal-im.md)指出会保存配置，未登录或启用。个人已有聊天覆盖无证据。
- [wechaty/puppet-wechat · 09fedb14](https://github.com/wechaty/puppet-wechat/blob/09fedb147bebee1e28ac03c50debb7267af4b3d9/src/puppet-wechat.ts)，Apache-2.0，1.18.4。Puppeteer 浏览器会话可隐藏窗口，依赖网页端登录和扫描流程。仓库含单测和包测试。[用户反馈](https://github.com/wechaty/puppet-wechat/issues/173)有账户无法使用网页版；不能据此判定所有账户。未登录，不能承诺长期免确认，不使用非官方登录替代。
- [noctisynth/qq-cli · 7d3f161e](https://github.com/noctisynth/qq-cli/tree/7d3f161e995e50309f54d0e3a49c80fb5ee66f00)。作者称可与已登录 QQ 同时后台使用。Rust 工程，Windows 安装脚本会下载二进制并可能修改 PATH，测试说明以合成环境为主。原创代码 MIT 或 Apache-2.0，依赖的 [NapNeko/NapCatQQ · 105f38e3](https://github.com/NapNeko/NapCatQQ/tree/105f38e3ecb1428c147e0f9165f65f854233d988) 使用单独条款，当前 README 标注 Ending。维护和版本兼容不确定，不据此断言全部衍生版不可用。未运行安装程序或接入主号。
- [ExpertKT/notice-hub · 011bd9c8](https://github.com/ExpertKT/notice-hub/blob/011bd9c8347327e5d98d2f4d4d2636cb445abf9a/noticehub/adapters/qq/onebot.py)。与校务待办的目标相似。该适配器将已经收到的群事件转换为任务上游输入，过滤私聊和本人事件。第三方登录桥及其他来源的数据路径不会因装了聚合器而消失。PolyForm Noncommercial，独立设计消息归一化，不复制代码或运行数据访问模块。

## 本机离线验证

1. Windows 微信。Python 3.13 直接运行已审 watcher.py 的轮询逻辑，WinRT 由假对象提供。12 项通过，包含预期暴露问题的断言。启动已有项被抑制，新增触发一次。两个不同 ID 在短时间内出现相同正文只触发一次。同一槽位改内容会再次触发。初始快照异常后旧消息被当新消息。其他应用伪造微信前缀会误入，私聊中的 08:30 被拆出发送者 08。权限拒绝时不会读取，运行中没有逐次检查权限。无真实系统通知。
2. Android 微信与 QQ。IntelliJ 本机 Kotlin 编译器、JDK 25、目标 21。编译未改的两个测试类并用断言替身运行其 15 项方法，另跑 12 个解析对照。结构化消息可拆两条，平面行数组合成一条。时间字符串未拆错。同名群与联系人同时命中。缺少原始时间时使用后备时间，重复到达的身份可能不稳定。只写“收到三条”的正文仍会当一条摘要，需在业务层拒绝当任务原文。
3. 原 Android 开机接收器及监听服务。模拟正常启动、重绑拒绝、过滤、无规则、本地模式、配置后排队、存储失败及断连。两次模拟开机均发起了重新绑定请求，不能据此断言绑定成功。重连未主动回放历史。人为在断连后直接调用方法仍产生一批待处理数据。[Android 文档](https://developer.android.com/reference/android/service/notification/NotificationListenerService)说明正常断开后不再发事件，这个反例仅用于验证本地防护需要，不是 Android 真实投递故障。未启动 APK、真实系统回调、数据库或上传。
4. QQ 官方 SDK。Node 26 只加载五个固定源码文件。三种事件的分发、五组中间件策略和一次恢复信号验证通过。普通群事件被分发到 group，默认提及门控会拦住，开启仅透传时可继续下游而不作答。没有获取账号权限、建立网关连接或发送消息。

## 电脑 Android 虚拟机

本机只读检查得到 16 核、22 线程、约 31 GiB 可见物理内存，C 盘可用 27 GiB、D 盘 232 GiB。检测到宿主虚拟机监控程序，VirtualMachinePlatform 启用，HypervisorPlatform 为 Disabled（[状态枚举](https://learn.microsoft.com/en-us/windows/win32/cimwin32prov/win32-optionalfeature)）。CPU 两个虚拟化标记读为 false，不能仅据此推断固件状态。PATH 与当前检查环境的默认目录未检出 emulator，未穷举其他位置。未改系统功能。

Google 官方模拟器支持[隐藏窗口和保留用户分区](https://developer.android.com/studio/run/emulator-commandline)，Windows 的[硬件加速检查](https://developer.android.com/studio/run/emulator-acceleration)仍待实际验证。保留分区不保证应用登录态有效。首次安装、账号验证、权限和新设备提醒仍可能要求本人参与。未找到足以证明此配置允许长期与真机同时在线的官方保证。若登录要求退出手机、改变设备信任、出现验证挑战或无法产生通知，停止并交还本人。不能仿冒其他设备。若可选，优先用已有安卓手机，不增加一次异地或新设备登录。

## A 的技术选择和下一次验证

- 新增来源如仅有通知，标为“通知预览”，不等同于有游标的聊天历史。明确区分“接收端在线”“来源未知”“权限已撤回”“上次通知时间”“存在缺口”。只收到汇总就报告有更新，不据此分配任务。名称不唯一不自动关联，授权不可由关键词隐式扩大。
- 首选在已登录的 Android 设备只做来源过滤和加密临时队列，经首次配对单向发送到电脑。手机端通知权限能触达更多应用，包名过滤发生在系统授权之后，必须先获明确同意。来源过滤在正文解析之前完成，默认不留正文日志。确认落库后再回执，重开按同一采集事件号幂等。先测脱机队列，再测手机熄屏和来信，最后测重启与撤权。公开项目只作为实验参照，暂不将任一原程序接入私人账户。
- 若坚持纯电脑，D 的[前置检查](../agents/round10/agent-d/REPORT.md)与 [Windows 当前通知列表 API](https://learn.microsoft.com/zh-cn/windows/apps/develop/notifications/app-notifications/notification-listener)分开验收。上次 0x80070490 在订阅处，[其他开发者](https://github.com/microsoft/WindowsAppSDK/issues/6172)曾报告订阅失败时仍可读取列表，不能推断本机结果。先在无私人资料的独立环境验证读取和拒绝，再经许可核对两个客户端是否确实发系统通知。系统授权范围大于单应用，不在日常桌面尝试。不得清除系统通知。
- 若选择电脑上的 Android，先用空白环境和自建通知验证虚拟化、无窗口运行、重启及与主机互通；之后才评估账号共存与实测，机器或账号操作另行授权。原生提醒全程保留。
- 验收矩阵对微信、QQ 分开记录。桌面进程重开不手工登录、无聊天窗口、私聊与群聊各一、两条同文、同名冲突、折叠与静音、离线再连、收件后崩溃、撤权后零新入库。以平台实际发出、系统确有通知、探针实际捕获、落库、弹窗各记分母。未出现通知的消息报告覆盖缺口。不得以离线数字代替个人平台通过。
