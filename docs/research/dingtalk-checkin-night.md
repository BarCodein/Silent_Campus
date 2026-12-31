# 群签到与平台回执 · 2026-12-31

[夜间授权与窗口](../tasks/night-20261231.md)只适用于本次实验。A 负责核查。开发前先以真实工具帮助和官方开发目录核实可用路径。

## 实测与出处

- Windows、JDK 25 / release 21、钉钉 DWS 1.0.74（c1fff15d）。在项目根目录执行 `$env:DWS_NO_UPDATE_CHECK='1'`，再用本地 `.local/dws-p0/dws.exe` 分别查看 `attendance --help`、`attendance +get-checkin-record --help` 和 `chat --help`。有外勤签到查询、考勤记录和发卡，没有在这些命令中发现以当前用户身份点击已有群签到卡的动作。对照[官方命令目录](https://github.com/DingTalk-Real-AI/dingtalk-workspace-cli/blob/main/docs/command-index.md)。不尝试写请求。
- 通过 `devdoc article search --query 签到 --size 16` 及同样的群签到关键词查询官方公开索引。分别读取下列五个官方页面，均 HTTP 200。默认受限访问曾超时，获准的公开页面只读请求成功。[签到概述](https://open.dingtalk.com/document/development/sign-check-overview.md)描述群和工作台场景，公开能力以读取为主。[用户签到](https://open.dingtalk.com/document/development/event-check-in.md)与[水印打卡](https://open.dingtalk.com/document/development/watermark-punch-in.md)为事件；[日程签到](https://open.dingtalk.com/document/development/sign-in-single-schedule-news.md)要求日程身份和写权限；[签到记录](https://open.dingtalk.com/document/development/obtain-the-check-in-records-of-multiple-users.md)是用户级查询，不能当作新群活动的提交入口或唯一回执。没有请求个人签到记录。
- 本机 Windows 定位开关可用，未请求坐标。钉钉桌面进程未运行，协议注册不证明可到达群活动页。[定位能力表](https://open.dingtalk.com/tools/explorer/jsapi?id=10256)给出的微应用 Windows 限制不能直接推导全部客户端行为。此前 [DWS 样本与手机截图](dingtalk-dws-p0.md)显示汇总卡和个人回执容易混淆。页面时钟、折叠人数、同日时间、显示名、路由关键字都不能替代活动 ID 和本人回执。

## 用户推荐项目

- [csust_auto_checkin 的 Python 源码](https://github.com/ArcticQuartz/csust_auto_checkin/blob/87fd9884f82f80140840a136681b400844748131/dingtalk_checkin.py)与[定时脚本](https://github.com/ArcticQuartz/csust_auto_checkin/blob/87fd9884f82f80140840a136681b400844748131/register_checkin_task.ps1)，固定版本 87fd9884。另读 README 和 MIT 许可。作者以 Python 标准库、ADB 和已连接安卓手机实现界面查找、预演及定时执行。代码有设备选择、解锁操作、重试、按日标记，日志可含地址。页面关闭和当天其他成员的卡片不足以证明本人完成。日期也无法区分同日多次签到。未发现适用于本次设备的独立测试证据。只借鉴先预演与分步取证，不复制源码，不运行任何外部脚本。未获得真机本轮预演授权。本机 PATH、默认 Android SDK 目录均未发现 ADB，进程数 0。没有列举 USB 设备或访问手机。
- [Elsewhere](https://github.com/peagothedreamer/Elsewhere)用于 iOS 模拟定位，本次要求真实定位，直接排除。不修改设备、安装工具、启动额外客户端、读取其他群或申请组织权限。其他考勤项目不作为本群入口证据。

## 选型与验收

1. 真实入口沿用冻结的单群观察器，检查订阅状态、增量补拉与独占释放，不根据网页地址触发操作。
2. 实现隔离的单次签到演练。对照同名群、账号切换、同日不同活动、旧卡更新、成员记录、过期、缺定位、验证要求。按窗口持久占位，含并发、进程重开、结果不明和回执迟到用例。成功仅来自相同操作、本人、准确群和活动的独立终态记录。合成能力不注册到个人模式。
3. 真机后续须由本人参与确认设备及特定页面。先核对两种入口能否关联同一活动、平台定位是否新鲜、是否可读取独立本人回执。缺证据时停在确认页之前。先在允许的单独测试活动预演，再按届时授权判断是否允许一次真实提交。

## 纯 Windows 补验队列（未授权开窗）

用户通过研究对话要求优先区分原生客户端与手机方案。本次已知证据不足以宣布纯电脑不可行。后续由 A 在本人另行许可的测试群或历史卡上按以下次序验收，无需手机、ADB、模拟器或模拟定位。固定版本线索包括[官方 Go SDK 的 CheckIn 模块](https://github.com/alibabacloud-go/dingtalk/blob/786c369faa58d9a3d18d75e11da14dd190ae3f8f/check_in_1_0/client.go)与 [DWS 命令说明](https://github.com/DingTalk-Real-AI/dingtalk-workspace-cli/blob/0bce0693301273bb29963cd4e80d914e6c960245/skills/multi/dingtalk-misc/references/attendance.md)，仅作资料索引。独立试验前复核版本，不复用第三方脚本。

| 检查点 | 通过条件 | 本次证据 |
|---|---|---|
| 读卡 | 精确群、可信发起时间、助手汇总与个人记录区分 | 仅历史读取与候选分类；时间窗口另验 |
| 可达 | 记录官方桌面版本，区分原生页、网页、扫码提示、旧卡过期。只进已确认无写副作用的入口 | 仅确认系统协议已注册。未启动客户端 |
| 定位 | 确认页面能取得当前设备真实且新鲜的位置，不输出经纬度或地址 | 系统开关已开，页面能力未验 |
| 允许提交 | 独立绑定本人、本群、此次活动，唯一可执行二次确认且无其他条件。无新授权则到此停止 | 未验 |
| 本人回执 | 同一活动下独立、准确的本人平台记录，区分平台记录和学校认定 | 未验 |

遇到入口来源不可信、活动不明、解锁或额外验证要求、点击可能产生写入，立即停止该路径。若仅手机可用，保留原生入口和提醒，未经进一步批准不转入手机控制。

## 现场失败复现和修正

[现场统计及释放状态](../tasks/night-20261231.md)。本次只读观察器的启动校验没有覆盖实际历史查询的二进制位置。事件通道使用明确的项目程序，历史调用 `PersonalCheck.executable()` 走 `DwsLocation`。运行于冻结的应用 JAR、未设置显式环境变量且固定安装路径未安装时，历史查找必然失败。对应实测的 `WATCH_BINARY=true HISTORY_BINARY=false SAME=false`。缺失的文件在 DwsProcess 启动前即被拒绝。日志只记录错误类别，不能排除其他故障。不能把监听就绪或进程退出 0 作为端到端验证。正式应用 PersonalSync 的两个通道已接收同一个参数，不修改正式应用的安全路径规则。

- 本机保有冻结归档时在根目录运行 `& ./tools/p0/dingtalk/Test-FieldPaths.ps1`。仅操作独立目录。显式校验旧源码 SHA-256 后向临时副本应用 [单路径补丁](../../tools/p0/dingtalk/field-single-path.patch)，编译并检查字节码，之后剥离真实入口、登录和调度部分，仅以注入时钟与内存阅读器回放提取的循环。首个模拟时钟按调用次数推进，误计临界轮询，改为首轮成功后跳到截止时刻。验证 1 次成功、1 张合成汇总卡、0 外部操作。冻结源码与运行物未改，独立资料不打包，无私有归档时不能复跑这一项。
- `java tools/p0/dingtalk/ObservationReport.java` 无参自测通过。补充识别所有拉取失败及不可用计数。离线读取脱敏结果明确报告 NO_SUCCESSFUL_PULL、UNVERIFIED。任务的真实结果没有改变。
- 下一次须有新的时间窗口授权。A 先在新的专用样本上核对两路真实路径和完整的一次只读拉取，区分通道可用性与消息数；若连续拉取失败，应尽早告警。还需在授权测试中验证订阅归属和异常终止清理，只有能核实本次创建的标识才可清理该项。不能按事件类型推断归属。
