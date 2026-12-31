# 个人微信与 QQ 离线技术验证 · 第八轮 D 线

2026-12-31，Windows 11 x64（OS `10.0.26300.0`）。范围是 DPSK D 的 D81–D84。只使用本仓合成源码、固定提交的公开文档/源码、本线静态清单和 `target-round8/D/` 临时产物；**没有访问真实通知、真实 QQ/微信客户端、个人账号、联系人、聊天数据库、凭据或私有目录，`realAccess=NOT_TESTED`**。没有申请 Windows 权限、注册或签名包、安装应用、调用 `UserNotificationListener`、打开真实客户端、抓取通知、运行第三方工具或调用外部模型。本线没有修改 `app`、插件、POM、构建工具、公共接口或往轮产物。

默认无参入口：[`Test-Im.ps1`](../../tools/p0/im-r8/Test-Im.ps1)。一次实际输出如下（回调数含 provider 的重复通知；连续运行中仅有 `uiaStructureCallbacks` 与 `uiaArrivalCallbacks` 在 40/41、20/21 间变化，其余计数稳定，最终一次的值以 `target-round8/D/summary.txt` 为准）：

```text
IM_R8_OK sequences=10 events=41 expectedReminders=13 negativeCases=45 negativeRejected=45 uiaKinds=2 uiaChecks=102 uiaFocusChecks=18 uiaStructureCallbacks=40 uiaPropertyCallbacks=30 uiaArrivalCallbacks=20 uiaUpdateCallbacks=6 uiaRemoveCallbacks=2 uiaReopenCallbacks=20 manifests=8 manifestCapable=1 manifestDenied=7 realAccess=NOT_TESTED
```

## 结论摘要

1. **官方接口仍不是个人账号读取接口。** QQ 本轮复核的 `GROUP_MESSAGE_CREATE`（全量模式）仍是机器人开启“接收所有消息”后收到的机器人来源事件；微信官方 `openclaw-weixin` 在固定提交的 `src/channel.ts` 仍只声明 `capabilities.chatTypes: ["direct"]`。两平台都没有本轮可交给 QuietCampus 的官方个人既有私聊/普通群读取接口。
2. **自建 Windows 控件路线有新实测。** 跨进程 UIA 实验在私聊、群聊两类合成窗口上通过 102 项检查：无焦点、事件回调、被动查询、同一节点更新、旧节点复用、控件消失、隐藏预览和进程重开都有机器证据。但这只证明自建 WinForms 控件和显式合成无障碍事件的行为，不是 QQ/微信 UIA 实测；事件回调依赖 provider 主动抛出事件，真实客户端是否如此未测。
3. **通知路径仍是打包能力缺口。** 新的 8 个静态清单检查只能证明“有包身份、正确声明 `uap3:userNotificationListener`、`runFullTrust`、目标设备和应用声明”的清单形状；实际 `NotificationChanged` 注册、权限授予、延迟、关闭和通知投递仍未执行。旧本机 `Allowed` 但 `+=` 返回 `0x80070490` 的阻塞仍在，公开 issue #6172 有同类未打包失败，但没有官方最终结论。
4. **离线交接协议可重放。** 默认入口生成固定路径的合成 `events.jsonl`（10 条序列、41 个事件）和 `expected-reminders.tsv`（总计 13 条期望提醒）；45 个越界、坏格式和语义负例在独立目录全部按预期拒绝。所有事件只用合成 `e` 编号，不含正文、账号、路径、控件树或 URL。
5. **两个平台分别评价。** QQ 与微信的真实个人会话均为 `NOT_TESTED`；Windows 通知路径对两者是同一个通用系统 API，覆盖缺口相同但实际投递未知；UIA 只对自建控件有证据，不能外推到任一客户端。替代方向见后文 D83 与 D84 的现场条件。

## 证据等级

| 等级 | 本轮内容 | 能证明什么 | 不能证明什么 |
| --- | --- | --- | --- |
| 真实自建 Windows 控件实测 | D82 `ImUiaFixture.cs` 的真实 Win32/WinForms HWND、跨进程 `AutomationElement.FromHandle`、UIA 事件订阅与被动树查询；102 项检查 | 自建合成窗口上的无焦点接收、控件生命周期和显式合成 provider 事件行为 | 真实 QQ/微信控件树、真实客户端事件、平台消息语义、真实消息时延 |
| 纯内存/合成回放 | D84 `ImReplay.java` 的 10 序列与 45 个负例；D82/D84 内的合成事件 | 协议字段、去重、乱序检测、撤权/关闭/重开和期望提醒数语义 | 任何真实系统通知、真实客户端或真实时钟行为 |
| Windows 系统通知 | 仅静态清单检查（8 个清单）与公开文档；旧第六轮通知 P0 只作基线引用，没有重跑其 136 项 | 清单声明条件与公开权限/打包要求；缺口定位 | 真实 `NotificationChanged`、通知对象/正文、QQ/微信实际投递、系统延迟、关闭可靠性 |
| 外部公开源码与文档 | 固定提交/日期的 QQ、微信、Microsoft、wxauto、QuitBot 页面；只读 | 作者声明、源码证据、测试存在性和已公开的副作用 | 第三方原项目实跑、他人真实反馈、未公开行为、许可以外的复用权 |
| 真实个人会话 | 无 | 无 | 真实 QQ/微信私聊、普通群、历史、通知权限或投递；一律 `NOT_TESTED` |

## D81 · 官方、UIA、通知与开源证据复核

### 官方接口

**QQ：机器人事件不等于个人账号读取。** 本轮重新读取了 [QQ 机器人官方文档的群消息（全量模式）](https://bot.qq.com/wiki/develop/api-v2/autogen/event/group_message_create.html)（页面最后更新 2026-12-25）。该页写明：机器人开启“接收所有消息”后，群内每条消息（不限于 @ 机器人）都推送 `GROUP_MESSAGE_CREATE`；字段含 `id`、`author`、`content`、`group_openid`、`timestamp`、`message_scene.ext`（`msg_idx`）等。其身份仍是机器人、`group_openid`、`member_openid`，前提是机器人已入群并开启该模式。往轮核对的 `C2C_MESSAGE_CREATE` 只覆盖用户给机器人发单聊，`GROUP_AT_MESSAGE_CREATE` 只在 @ 机器人时触发；官方 API 索引未见读取个人账号既有私聊或任选普通群历史的接口。

**微信：官方插件是机器人通道。** [Tencent/openclaw-weixin](https://github.com/Tencent/openclaw-weixin/tree/2560efe620427de3c3ceb4a6a4487fe0bab58ea0) 固定提交 `2560efe620427de3c3ceb4a6a4487fe0bab58ea0`，`package.json` 版本 `3.1.0-beta`。本轮重新读取了 `README.md`、`LICENSE` 和 `src/channel.ts`：README 描述扫码登录、自动保存凭据、长轮询、消息和附件；`src/channel.ts` 的 `capabilities.chatTypes` 只有 `["direct"]`，`outbound.deliveryMode` 也是 `"direct"`。仓库根有 `index.test.ts`、`vitest.config.ts`、CI 配置和 `npm run ci` 脚本；这些测试针对机器人通道实现，本轮**未运行**。许可文件正文明确写 “openclaw-weixin is licensed under the MIT”，`package.json` 的 `license` 也是 `MIT`；GitHub API 的 `license` 字段因识别器将其归为 `Other/NOASSERTION`，因此以实际 LICENSE 正文为准。它仍不覆盖个人账号既有私聊或既有课程群。

**结论：** 按平台分别，QQ 官方接口只有机器人来源，即使群全量模式能看到普通群消息，也不能读个人账号既有会话；微信官方插件只声明机器人直聊。官方导出/备份仍只是人工路径，不是实时接口；本轮未读取任何导出文件或备份。

### Windows 通知监听条件

本轮重新读取了 [Microsoft：Notification listener](https://learn.microsoft.com/en-us/windows/apps/develop/notifications/app-notifications/notification-listener)（页面更新 2026-07-15）、[App capability declarations](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/app-capability-declarations)（更新 2026-12-02）和 [授予非打包应用包身份的外部位置打包文档](https://learn.microsoft.com/en-us/windows/apps/desktop/modernize/grant-identity-to-nonpackaged-apps)（更新 2026-10-03）。可确认的事实：

- 通知监听必须在应用清单声明 **User Notification Listener** 能力；使用前应查 `GetAccessStatus`，`RequestAccessAsync` 必须从 UI 线程调用；用户可在 Windows 设置中随时撤销，撤销后 API 可能静默失败，例如 `GetNotificationsAsync` 返回空列表，因此空结果不能直接当作“没有消息”。
- `GetNotificationsAsync(NotificationKinds.Toast)` 返回 `UserNotification`，公开对象包含 `AppInfo`、`CreationTime`、`Id`、`Notification`（视觉绑定及文本元素）；页面也说明可用 `NotificationChanged` 前台事件和 `UserNotificationChangedTrigger` 后台任务，后台任务不直接给出变更详情，需要再同步当前通知状态。这些对象没有 QQ/微信会话 ID、发送者稳定身份或平台消息 ID。
- 能力声明主要适用于有包身份的应用；Medium IL 的 Win32 应用需要 `runFullTrust`，`uap10:TrustLevel="mediumIL"`、`uap10:RuntimeBehavior="win32App"`，外部位置清单还使用 `uap10:AllowExternalContent=true`、`unvirtualizedResources` 和 `runFullTrust`；发布需要证书、签名、信任和注册步骤。本轮**没有执行**创建证书、签名、信任导入、`MakeAppx`、`Add-AppxPackage` 或安装。
- 旧第六轮证据：普通未打包进程中 `GetAccessStatus=Allowed`，但 `listener.NotificationChanged += handler` 在注册语句本身抛出 `0x80070490`（`ERROR_NOT_FOUND`）。[microsoft/WindowsAppSDK issue #6172](https://github.com/microsoft/WindowsAppSDK/issues/6172)（创建 2026-01-29，读取时 open、comments=2、更新 2026-09-28）报告未打包自包含 WinUI 3、Windows App SDK 1.8.4、Windows 11 24H2 26100 上同样在订阅 `NotificationChanged` 时抛该 HRESULT，而 `Current`、`RequestAccessAsync`、`GetNotificationsAsync` 在其他调用中可用。它是他人现场报告，不是微软最终根因说明。
- 因此本轮仍把“普通进程没有包身份，且没有 `uap3:userNotificationListener` 清单能力”列为**高置信度、待包身份实测确认**的主因；没有证据证明线程单元、委托回收或 API 整体失效是注册失败的原因。未采用 issue 中提及的未公开 WNF 绕过方案。D83 的静态清单检查只验证声明条件，不把静态检查当作注册成功。

### 开源候选复查

| 项目 | 固定版本与许可 | 本轮复查的测试/源码证据 | 读写副作用与结论 |
| --- | --- | --- | --- |
| `cluic/wxauto` | 固定提交 `05e5a52379c99f401dc512acfdd811b3d701da8b`；GitHub API 于 2026-12-31 显示仓库 `archived=false`、默认分支 `main`、`pushed_at=2026-04-13`、SPDX `Apache-2.0`；分支有 `WeChat3.9.8`、`WeChat3.9.11`、`main` | 固定提交的 README 标题为“wxauto (2021-2025)”、标注微信 `3.9.X`、Python 3.9+，并声明仅用于 UIAutomation 学习，禁止实际生产、非法和商业用途；`wxauto/wxauto.py` 头部更新 2024-06-22、版本 3.9.11.17.1，`class WeChat.VERSION='3.9.11.17'`。根目录和 `wxauto/` 文件列表中未见测试目录；本轮未运行任何测试。旧记录中“3.9.x 维护分支归档”的表述需要修正为：当前仓库本身未归档，但代码/README 仍是 3.9.x 范围，另有 3.9.x 分支。 | 读取构造 `WeChat()` 会调用 `_show()`；`_show` 使用 `ShowWindow`、`SetWindowPos`、`SwitchToThisWindow` 置前。`_refresh`/`ChatWith`/`CheckNewMessage` 等会发送键盘快捷键、点击或切换聊天；`GetNextNewMessage` 依赖红点 `IsRedPixel`、当前列表/子控件和 `GetRuntimeId()`，`DoubleClick` 进入会话，`GetAllMessage` 只读当前加载项，`LoadMoreMessage` 用滚轮加载更多。发送路径 `SendMsg` 使用 `SetClipboardText`、`SendKeys('{Ctrl}v')`、`SendKey('{Enter}')` 和点击。读取并不满足“后台只读、无焦点、无界面打扰”；不适合直接复用，当前微信 4.x 也未由其声明支持。 |
| `GEYUANwuqi/QuitBot` | 固定提交 `5e4349d040df0959b0d95a946207c232cbb5f92e`；GitHub API 读取时默认分支 `master`、推送 `2026-11-15`、许可字段 `Other/NOASSERTION`；仓库 `LICENSE` 是自定义《QuitBot 源码可见、非商业使用与禁止再分发许可证 1.0》（`LicenseRef-QuitBot-NonCommercial-NoRedistribution-1.0`） | `docs/capabilities.md` 列出 131 个动作，Windows 使用 UIA、Linux 使用 AT-SPI/X11；`tests/test_history.py` 与 `tests/test_notifications.py` 使用 `SimpleNamespace`/`Control` 假控件树，不访问真实 QQ；历史测试断言未知文件元数据不猜 `sender`/`direction`/`id`，通知测试验证页面/窗口恢复和失败清理。仓库有测试不等于本机通过；本轮未克隆、安装或运行。 | `docs/capabilities.md` 明确写“读取操作可能打开页面、切换会话或使用焦点”，消息查询结果来自客户端已加载视图，历史筛选受加载范围限制；通知监听依赖 GUI 更新和加载，部分系统通知仅能作为扩展字段。同时包含发送、撤回、加表情、群设置/成员管理、文件下载/删除等大量写动作。许可禁止再分发和商业使用，只能参考其“不发明未知 sender/direction/id”和失败恢复思路，不能复用其代码；本机未装、未运行。 |
| 腾讯 `openclaw-weixin` | 固定提交 `2560efe620427de3c3ceb4a6a4487fe0bab58ea0`，`3.1.0-beta`；LICENSE 正文和 `package.json` 为 MIT（GitHub API 自动分类为 `NOASSERTION`） | 仓库有 `index.test.ts`、Vitest 配置、CI 工作流与 `npm run ci`，本轮只静态读取，未安装依赖或运行。 | 只声明机器人直聊和 `direct` 出站；二维码绑定后本地保存凭据，包含长轮询、附件下载、本地引用缓存等机器人通道功能。不能证明读取个人账号既有私聊/群或历史。 |

**证据分级说明：** 对上述项目，作者声明、源码静态证据、仓库测试存在性、他人运行反馈和本机实测是五类不同证据。本轮没有下载、克隆或执行任何第三方项目，也没有取得可采信的独立用户运行反馈；星标或仓库活跃度不作功能证据。`wxauto` 的读取/发送副作用来自固定提交源码本身；`QuitBot` 的“读取可能切页/切换/使用焦点”来自其固定提交能力文档。两者都没有被本线当作 QuietCampus 的现场实测。

## D82 · 自建合成 Windows 窗口

### 范围和实现

[`ImUiaFixture.cs`](../../tools/p0/im-r8/ImUiaFixture.cs) 是全新的本线合成 fixture。观察进程启动自己编译的同一个可执行文件作为子进程（`target DIRECT|GROUP <nonce>`），子进程只创建 WinForms 合成窗口；父进程通过标准输入输出拿到 `READY hwnd=... pid=...`，再用 `GetWindowThreadProcessId` 验证句柄属于该 PID，且 `AutomationElement.FromHandle(hwnd).Current.ProcessId` 与子进程 PID 一致。之后的所有 `FindAll(TreeScope.Descendants, ...)`、事件订阅和 `AutomationElement.FromHandle` 都只针对这一句柄的窗口子树；**没有枚举桌面或顶层窗口**。

观察线程为 STA，并运行 WinForms 消息循环（`Application.Run` + WinForms Timer）；等待回调时使用 `Application.DoEvents` 轮询，最长每个关键阶段 3 秒。焦点检查只调用一次 `GetForegroundWindow()`，将前后单个句柄与初始句柄及自建窗口句柄比较，只记录布尔值；没有保存其他窗口的标题、进程名、类名或句柄，没有调用 `SetForegroundWindow`、`SendInput`、点击、键盘输入或剪贴板。

子进程窗口使用 `WS_EX_NOACTIVATE`、`WS_EX_TOOLWINDOW` 和 `ShowWithoutActivation=true`；窗口包含：

- 一个仍可访问的合成外壳标签；
- 可整体隐藏的预览面板，内有显式 `DIRECT` 或 `GROUP` 合成种类标签、消息行、合成发送者和时间标签；
- 每行消息一个合成 `e#` 标识标签和一个只读多行 `TextBox` 正文；正文通过 UIA `TextPattern` 读取，UIA `Name` 与正文不同；
- 合成种类只是自建窗口展示的字符串，不代表 QQ/微信平台分类。

合成应用在自身内存事件后**显式抛出合成无障碍事件**：通过 WinForms `AccessibleObject` 的内部 `RaiseStructureChangedEvent`/`RaiseAutomationPropertyChangedEvent`（反射调用，仅用于 fixture），并辅以 `NotifyWinEvent`。观察进程同时订阅目标窗口子树的 `StructureChanged` 与 `Name/Value/IsOffscreen` `PropertyChanged` 事件。回调只累计计数和事件来源类型，不记录或打印 `NewValue`/旧值/正文；日志只有布尔值和计数。

**关键边界：** 初始短等待且没有显式事件抛出的尝试没有收到回调；最终版本在显式合成事件、STA 消息泵和最长 3 秒轮询下收到回调。由于线程模型、等待时间和显式抛出没有被做成完全独立的对照，不能把“未收到”外推成“WinForms 永远不会发 UIA 事件”，也不能把“收到”外推成“真实 QQ/微信会发 UIA 事件”。事件回调的存在依赖 provider 主动提供事件，真实客户端是否如此是待验项。

### 最终实测

两类自建窗口各跑一遍相同生命周期；每类 51 项检查、9 次焦点检查，总 `checks=102`、`focusChecks=18`。最终观察记录在 `target-round8/D/uia/uia-observations.tsv`，摘要如下（回调数含 provider 的重复通知，不是消息条数；结构/到达回调在连续运行中可能因重复通知多 1 次）：

| 覆盖项 | 事件回调证据（DIRECT / GROUP） | 被动查询证据（DIRECT / GROUP） |
| --- | --- | --- |
| 初始快照 | 订阅前读取基线 | 各 1 个合成消息，`e1` 标识、合成发送者/时间/种类可见；正文 `TextPattern` 可读且不等于控件 `Name`；`offscreen=false` |
| 无焦点 | 全周期 9 次/类检查；18 次检查中自建窗口从未成为前台（`childNeverForeground=true`）。连续运行时共享桌面出现过一次外部前台句柄切换，日志同时保留 `foregroundUnchanged` 与 `foregroundStableSincePrevious`，不将其误记为 fixture 抢焦点；fixture 不含激活/置前/点击/输入 API | 订阅、命令和查询均在自建窗口非前台时运行 |
| 新消息到达 | 每次到达均收到 `StructureChanged`（9–10 / 9）和属性变化（1 / 1），`callbackObserved=true` | 两行消息均可见，新 `e2` 正文与旧 `e1` 均匹配合成预期；`bodyCount=2` |
| 同一节点更新 | 属性回调 3 / 3，结构回调 0 / 0 | 同一 `e2` 正文变为更新版；`RuntimeId` 稳定 |
| 旧节点复用 | 属性回调 6 / 6，结构回调 0 / 0 | 同一行从 `e2` 改为 `e3`，旧 `e2` 标识消失、`e3` 标识出现；行控件 `RuntimeId` 保持稳定 |
| 控件消失 | 结构回调 1 / 1（由窗口无障碍对象显式抛出） | 重新查询只剩 `e1`，`e3` 不在树中；已移除元素的旧 `AutomationElement` 仍能读到一次缓存名（`staleElementUnavailable=false`），因此“消失”以**重新查询的树**为准，不能依赖旧对象引用 |
| 隐藏预览 | 隐藏动作结构/属性回调 0 / 0；隐藏期间两次修改产生属性回调 4 / 4（只计数） | 隐藏后外壳仍可访问，但种类、发送者、时间、消息行和正文全部从查询中消失；隐藏期间的中间版和最终版均不可观察；重新显示后只看到最终版，`RuntimeId` 与隐藏前相同；中间版不可见 |
| 退订与退出 | 两个 handler 的 `Remove...` 都成功；退订后等待窗口内回调增量为 0；窗口退出后回调计数不变 | 退出后旧窗口句柄 `IsWindow=false` 且 UIA 取句柄失败；`postQuitCallbacks=0` |
| 进程重开 | 新进程收到到达事件（结构 9 / 9、属性 1 / 1），`reopenCallbacks` 合计 20；重开后重新订阅、退订同样成功 | 新 PID、新窗口句柄，旧句柄不可用；新进程基线仍是初始 `e1`；正文 `RuntimeId` 与旧进程不同；新到达 `e2` 可读 |

补充观察：隐藏预览期间的属性事件仍能送达观察者，而被动树查询完全看不到内容；因此“隐藏预览”不能当作对 UIA 事件订阅者的隐私保证。本轮只计数，没有检查这些事件是否携带合成正文，也没有假定真实客户端行为。控件消失事件由子进程在窗口级无障碍对象显式抛出后才送达；针对行容器自身的尝试没有收到移除回调，说明事件源元素也会影响是否送达。旧 `AutomationElement` 在移除后仍返回缓存名，说明生命周期判断应使用新查询/句柄可用性，而不是单个旧对象的一次读数。

### 对平台与接入的含义

- 这条路径证明“离线被动查询 + 可选事件回调”在自建 Windows 控件上可运行，并且不需要把窗口切到前台；但真实 QQ/微信的控件树、虚拟列表、隐藏/最小化、字段稳定性和事件暴露都未测。
- `RuntimeId` 在自建控件中随窗口重开变化，但同一节点更新/复用保持不变；它最多是控件技术身份，不是平台消息 ID。旧轮自建实验的“隐藏后子控件消失、隐藏期间替换不可观察、重开后运行时 ID 改变”在本轮再次出现。
- 对真实客户端接入，事件回调不是必需的前置承诺：若只能被动查询，应明确这是“当前加载视图轮询”，缺失、隐藏、最小化和未加载历史都只能记缺口；若进一步获得独立授权做单会话 UIA 实验，也不能枚举桌面、切窗或点击。
- 本实验没有修改任何真实应用，也没有读取任何真实聊天/通知；102 项检查全部只覆盖合成窗口。

## D83 · 通知路径与静态能力缺口

### 本轮新增验证

[`Test-NotificationStatic.ps1`](../../tools/p0/im-r8/Test-NotificationStatic.ps1) 只解析 `tools/p0/im-r8/notification/` 下的 XML 清单，不加载 WinRT、不调用 `UserNotificationListener`、不创建包、不签署、不注册、不安装、不抓取通知、不改系统设置。8 个清单的正反例结果写入 `target-round8/D/notification/static-manifest-results.tsv`：

| 清单 | 静态结果 | 原因码 |
| --- | --- | --- |
| `capable-package.appxmanifest` | 能力形状完整 | `CAPABLE_STATIC_ONLY` |
| `missing-user-notification-listener.appxmanifest` | 拒绝 | `NO_LISTENER_CAPABILITY` |
| `wrong-namespace.appxmanifest` | 拒绝 | `CAPABILITY_WRONG_NAMESPACE` |
| `missing-identity.appxmanifest` | 拒绝 | `NO_PACKAGE_IDENTITY` |
| `missing-run-full-trust.appxmanifest` | 拒绝 | `NO_RUN_FULL_TRUST` |
| `capability-wrong-name.appxmanifest` | 拒绝 | `NO_LISTENER_CAPABILITY` |
| `missing-target-device.appxmanifest` | 拒绝 | `NO_TARGET_DEVICE_FAMILY` |
| `unpackaged.manifest` | 拒绝 | `NO_PACKAGE_IDENTITY` |

“能力形状完整”仅表示同时具有非空 `Identity`（Name/Publisher/Version）、位于 `http://schemas.microsoft.com/appx/manifest/uap/windows10/3` 命名空间的 `uap3:Capability Name="userNotificationListener"`、`rescap:runFullTrust`、Windows.Desktop `TargetDeviceFamily` 和非空 `Application Executable`；`uap10:AllowExternalContent` 另在结果表报告为 `true`。它**不是**可安装包、签名、注册或运行时注册成功的证据。所有负例都只是静态 XML 形状缺失，不代表真实系统错误码。

本轮没有重跑旧第六轮的 136 项合成通知实验室，也不把它当新增证据。D83 的新增内容只有：8 个静态清单检查、默认入口中的静态核验，以及 D84 中 `TOAST` 通道的纯内存合成事件序列（不是 WinRT 通知）。

### UIA 与通知路径对照

| 维度 | 自建控件 UIA（本轮实测范围） | Windows 通知监听（本轮静态/公开资料） |
| --- | --- | --- |
| 覆盖范围 | 仅当前自建窗口子树；控件行和正文可见性由窗口状态决定 | API 可访问系统当前通知；对 QQ/微信是否投递私聊/普通群、折叠/静音/专注助手行为完全未测；通知对象没有会话 ID、发送者稳定身份或平台消息 ID |
| 权限 | 不需要通知权限；但真实客户端 UIA 需要客户端把内容暴露为可访问控件，本线未获准访问真实客户端 | 需清单 `userNotificationListener` 能力、包身份和用户允许；撤销后 API 可能静默失败/空列表；权限是系统级通知范围，不是单个会话范围 |
| 打包条件 | 自建 WinForms 独立进程即可；真实客户端不适用 | 本轮静态确认必须有身份、正确能力、`runFullTrust`、目标设备和应用声明；Microsoft 文档说明打包/外部位置、证书签名的注册要求；实际打包/注册/签名未执行 |
| 事件/内容 | 最终 fixture 的合成 provider 显式抛结构/属性事件后观察者收到；被动查询可读合成正文；隐藏时被动树无字段但事件仍可能达 | `NotificationChanged` 只给变更类型/ID 之类的变化通知；要应用身份/文本需按 ID 读取对象并过滤，且旧探针在 `+=` 处失败；真实事件能否到达、正文是否完整未知 |
| 延迟 | 本轮只观察异步回调在轮询窗口内到达，没有测真实 QQ/微信时延；`delayMs` 是 D84 合成标签，不是测量值 | 真实通知的创建时间、系统投递延迟、忽略/折叠差异未知；旧失败发生在注册语句，不能记成“收到 0 条” |
| 关闭可靠性 | 两个自建进程的退订成功、退订后和退出后回调增量为 0；退出后旧句柄不可用；新进程需重新取句柄 | 静态清单不能验证运行时注销/权限撤销；文档说明用户可随时撤销且结果可能静默；真实 `-=`、后台任务、进程退出和重启行为本轮未测 |
| 身份与去重 | `RuntimeId` 不是消息 ID；同一行复用会保持控件身份，重开改变；只能用合成 `e#` 另配字段 | 通知 `Id` 仅是本机通知编号，系统可能更新/替换/过期；会话与平台消息身份缺失，不能直接变成平台去重键 |

**按平台判定：** 对 QQ 与 WEIXIN，Windows 通知监听是两平台共用的候选旁观路径，但本轮没有平台专属投递证据，也没有真实个人会话证据。QQ 的官方机器人仍只能作为独立机器人来源；微信官方机器人只声明直聊；两者都不替代通知路径的个人会话能力。对两者，当前更合适的替代方向仍是保留原生提醒、把自动采集保持未启用；若继续研究，应先在用户批准的隔离 Windows 测试环境里解决包身份/权限/注册，再只验证合成通知，之后才可能评估测试账号的实际投递。

## D84 · 事件协议、回放和 A 线交接

### 协议与语义

固定交接路径是 `target-round8/D/events.jsonl`；本线默认入口从 `tools/p0/im-r8/samples/` 的合成样本生成该文件，并生成机器可读的 `target-round8/D/expected-reminders.tsv`。协议严格使用 9 个字段：`v`、`platform`、`channel`、`session`、`seq`、`event`、`id`、`kind`、`delayMs`。只接受 `v=1`、platform `QQ`/`WEIXIN`、channel `UIA`/`TOAST`、正整数 session/seq、非负整数 delayMs、事件 `BASELINE/ARRIVE/UPDATE/REMOVE/GAP/REVOKE/CLOSE`。消息类事件 id 匹配 `e[1-9][0-9]*`（本实现最长 32 字符）且 kind 为 `DIRECT/GROUP/UNKNOWN`；控制类事件 id 为空串且 kind 为 `UNKNOWN`。未知字段、正文、账号、路径、控件树、URL 一律拒绝；唯一允许的字段集合外任何键都报 `UNKNOWN_FIELD`。

本轮回放器的确定性语义（写在本线 `ImReplay.java` 中，供 A 线自建替身对照）：

1. 流键是 `(platform, channel, session)`。不同平台即使 session、seq、id 和图相同也不合并；同一 `(platform, session)` 出现两个不同 channel 视为 `CHANNEL_MIX` 并拒绝，不能按编号跨通道猜测合并；一次回放的一条流只开一个通道。
2. 每条流第一条事件必须是 `BASELINE`；`CLOSE` 之后的下一条事件必须是 `BASELINE`，否则 `EVENT_AFTER_CLOSE`。`BASELINE` 是控制事件，本身不产生提醒；`CLOSE` 后必须重连基线。
3. 事件按**文件顺序**回放；`seq` 只用于检查乱序：当某事件 `seq` 小于该流此前最大值时计 `outOfOrder`，但仍按文件顺序处理，不重排。重复事件由相同流内的 `id` 判定：同一 id 再次 `ARRIVE` 不产生第二次提醒，即使中间经历 `REMOVE`；`UPDATE`/`REMOVE` 只改变状态/计数，不产生新提醒。
4. `ARRIVE` 只有在流已连接、未撤权、kind 为 `DIRECT` 或 `GROUP`，且该 id 在本流第一次出现时才计入一条提醒。`ARRIVE` 的 kind 为 `UNKNOWN` 时视作**动态身份不足，只计 `identityGaps`**，不计提醒；它的 id 仍进入已见集合，避免后续同 id 被误算。`UPDATE`/`REMOVE` 遇到未知 id 记 `unknownMutations`，不补发提醒。
5. `REVOKE` 标记权限撤销；撤销期间到达的消息事件计入 `suppressed`，不产生提醒，id 进入已见集合；恢复必须重新发 `BASELINE`（可先 `CLOSE` 再 `BASELINE`）。`GAP` 只记覆盖缺口，不重建缺失事件、不产生提醒，后续事件仍按状态处理。
6. `UPDATE`/`REMOVE` 不触发提醒；初始快照的基线事件不触发提醒。`delayMs` 是合成回放/交接字段，不参与提醒判定，**不是真实时延测量**。

**协议局限：** 协议没有“基线快照里有哪些 id”的字段。因此本线把 `BASELINE` 当作快照边界控制事件；初始快照中的既有条目不能被编码成“已提醒”的 ARRIVE，A 线若需要抑制快照条目，必须在自身替身中把快照内容留在协议外，协议内只发送基线之后的新到达。若需要把动态来源中身份不足的条目交给 A，只能走 `kind=UNKNOWN` 的缺口统计，不能伪造会话/消息身份。

### 合成序列与期望提醒数

`events.jsonl` 共 10 条序列、41 个事件，合计 **13 条期望提醒**。每条序列的期望值由 `target-round8/D/expected-reminders.tsv` 给出，主要列如下：

| 序列 / 源文件 | 平台/通道/session | 事件数 | 期望提醒 | 覆盖点与补充指标 |
| --- | --- | ---: | ---: | --- |
| `initial-snapshot` / `01-qq-uia-snapshot.jsonl` | QQ / UIA / 1 | 1 | 0 | 只有 BASELINE，初始快照不提醒；baselines=1 |
| `dual-platform-same-id-qq` / `02-qq-uia-direct.jsonl` | QQ / UIA / 2 | 2 | 1 | BASELINE + ARRIVE e1 DIRECT；与微信同号不合并 |
| `dual-platform-same-id-weixin` / `03-weixin-uia-direct.jsonl` | WEIXIN / UIA / 2 | 2 | 1 | 与 QQ 的 session/seq/id 同号；仅 platform 不同，仍各计 1 |
| `out-of-order-duplicate-group` / `04-qq-uia-group-out-of-order-duplicate.jsonl` | QQ / UIA / 3 | 4 | 2 | 群聊；seq 3 后到 seq 2（outOfOrder=1）；重复 e1（duplicates=1） |
| `update-remove-duplicate-id` / `05-qq-uia-update-remove.jsonl` | QQ / UIA / 4 | 7 | 2 | UPDATE、重复 ARRIVE、REMOVE、移除后同 id 再 ARRIVE 不重复提醒；duplicates=2、updates=1、removes=1 |
| `gap` / `06-qq-uia-gap.jsonl` | QQ / UIA / 5 | 4 | 2 | 显式 GAP；不凭空补事件；gaps=1 |
| `revoke-and-recover` / `07-qq-uia-revoke.jsonl` | QQ / UIA / 6 | 7 | 2 | 撤权期间 e2 被抑制（suppressed=1）；CLOSE 后 BASELINE 恢复再收 e3 |
| `close-reopen-toast` / `08-weixin-toast-close-reopen.jsonl` | WEIXIN / TOAST / 7 | 8 | 2 | 合成 TOAST 路径；CLOSE→BASELINE 重开；重开后旧 e1 仍去重；duplicates=1、updates=1、removes=1 |
| `toast-update-remove` / `09-qq-toast-direct.jsonl` | QQ / TOAST / 7 | 4 | 1 | 合成通知路径的 UPDATE/REMOVE 不追加提醒 |
| `identity-insufficient-gap-only` / `10-weixin-uia-identity-insufficient.jsonl` | WEIXIN / UIA / 8 | 2 | 0 | ARRIVE e1 kind=UNKNOWN：只记 identityGaps=1，不计提醒 |

合计：QQ 提醒 10 条（UIA 9 + TOAST 1），WEIXIN 提醒 3 条（UIA 1 + TOAST 2），总计 13 条。`TOAST` 序列是纯内存合成事件，不是 Windows 通知实测；`UIA` 序列也不是来自真实客户端，只用于交接协议回放。所有 `delayMs` 都是样本固定值，不是测量结果。

### 坏格式和越界负例

负例单独放在 `tools/p0/im-r8/negative/`，不在正例 `samples/` 或 `events.jsonl` 中；默认入口将每个负例的拒绝原因写入 `target-round8/D/negative/negative-results.tsv`。45 个文件全部按预期拒绝并匹配原因，覆盖：

- 未知/敏感字段：`text`、`body`、`account`、`path`、`controlTree`、`url`，以及缺失字段和重复键；
- 坏 JSON/坏类型：not-object、未闭合、尾随内容、尾随逗号、字符串/布尔类型冒充整数、非整数和小数、空行、空文件；
- 越界：版本不是 1、platform/channel/event 非法、session=0/负/超 long、seq=0/负/超 long、delayMs=负/超 long、消息 id 空/`x1`/`e0`/前导零/过长/数字、kind 非法、空值；
- 控制/语义：控制事件带 id 或非 UNKNOWN kind、ARRIVE 出现在 BASELINE 前、CLOSE 后未先 BASELINE、同一 platform+session 混用通道。

### A 线现场最小验证条件与必须停止的情形

**交接和现场前的机器条件：**

1. A 线先按协议自建替身，读取 `target-round8/D/events.jsonl` 回放；按上表逐条比对期望提醒数（总计 13），并核对 `expected-reminders.tsv` 的分项计数与 `negative-results.tsv` 的拒绝原因。完成后才讨论真实环境。
2. 真实通知现场必须使用**隔离 Windows 测试用户环境或测试虚拟机**，不在其中保留个人 QQ/微信、真实通知、个人资料或真实凭据；使用专用测试账号/测试联系人，最好由测试负责人手动操作。
3. 每次新增现场动作必须有用户明确授权：通知权限、包身份/清单、签名证书、注册/安装测试包及访问范围要分别记录平台、范围、时限和清理方式；仅复制提示词或旧轮授权不算。D 线没有这些授权，本轮也没有申请。
4. 测试前先确认测试应用身份与权限状态，再只发送唯一的合成测试标记。只记录是否出现、延迟、重复次数、字段缺失类别和覆盖窗口，不保存或上送无关通知正文；过滤应用身份发生在读取内容之前。不得注册后台常驻监听或打开真实客户端 UIA 扫描。
5. 真实测试按平台分别至少覆盖一个测试私聊和一个测试群；若只批准通知路径，则测试系统是否投递合成标记；若以后另行批准 UIA，只在单个明确选中的测试会话和隔离测试客户端内进行，不枚举桌面、不切窗、不点击、不修改已读、不发送。
6. 退出顺序应为：先移除变更回调/停止后台任务并确认不再收到回调，再退出测试组件和测试账号，按用户批准的规则撤销测试权限、清理测试包和仅含合成标记的临时日志；绝不调用 `ClearNotifications` 清理用户通知，不修改系统设置。

**必须立即停止或不得开始的情形：**

- 不是隔离环境，或存在真实个人 QQ/微信会话、真实联系人/账号、个人通知、凭据、聊天数据库、私有目录；任何读取/上报/保存这类数据的动作都必须停止。
- 用户没有明确批准新权限、包身份、签名、注册、安装、访问范围或时限；测试包不是由测试方控制的合成身份；需要绕过系统权限或使用未公开 API（例如 WNF）才能继续。
- 任何流程无法在注册前确认目标来源、无法把通知归到目标应用/测试会话、无法证明没有读取非目标个人通知；不能在权限未确认时先取通知列表再筛选。
- 真实通知监听进程没有包身份/清单能力，或在 `NotificationChanged +=` 处出现 `0x80070490` 等非成功结果；不得把失败记成“0 条通知”，也不得在失败状态下进入真实客户端测试。
- 用户撤销权限、权限查询非 `Allowed`、返回空列表但无法区分“没有新消息”和“权限/API 静默失败”；无法确认覆盖时只能记缺口并停止推断。
- 空回调、重复通知、折叠摘要、静音/专注助手导致缺口时，不能推断“没有消息”；不能为补齐历史而启用历史自动读取、扫描桌面或进入真实客户端写入。
- 任何拟进行的 UIA 测试要求切窗、点击、键盘/剪贴板、修改已读、发送消息，或窗口隐藏/最小化/控件消失/旧句柄失效而无法恢复；必须停在测试边界内并报告未验，不能扩大动作。
- 关闭阶段无法确认回调已移除、后台任务已停止、测试包/临时数据可清理；应停止后续真实步骤并保持结果未知，交由有权限的负责人处理。

## 复现、交付物和限制

在仓库根目录、PowerShell 7.2+：

```powershell
& ./tools/p0/im-r8/Test-Im.ps1
```

入口生成 `target-round8/D/events.jsonl`、`expected-reminders.tsv`、`negative/negative-results.tsv`、`uia/uia-observations.tsv`、`uia/uia-summary.txt`、`notification/static-manifest-results.tsv` 和 `summary.txt`；临时类文件和 fixture 可执行文件在 `target-round8/D/classes/`、`target-round8/D/native/`。默认入口失败时标准输出为空、标准错误带 `IM_R8_FAILED reason=...`，返回非零；带参数调用返回 2。入口只使用本机已有 JDK（本轮实际为 JDK 25，源码以 `--release 21` 编译）、PowerShell 7.7.1、.NET Framework 自带 C# 编译器与 WPF UI Automation 程序集；没有安装或下载任何东西。

**未测范围：**

- 真实 QQ/微信客户端、真实个人会话、普通群、通知投递、历史补拉、账号授权、机器人授权、真实通知权限和真实通知内容均未测试（`realAccess=NOT_TESTED`）。
- Windows 通知的 `NotificationChanged` 注册、访问状态、包签名/注册/安装、真实延迟、系统关闭/重启、权限撤销后的真实返回值均未执行；静态清单不是运行时成功证据。
- 自建 UIA 实验没有覆盖真实客户端窗口最小化、虚拟列表、媒体/文件占位、撤回、不同客户端版本或真实线程调度；本轮未重复旧轮的最小化/窗口隐藏对比，而是用合成预览面板的隐藏/显示验证“隐藏预览”路径。`RuntimeId`、事件回调与正文可读性都不是平台消息 ID 或完整性证明。
- 第三方项目（`wxauto`、QuitBot、`openclaw-weixin`）没有克隆、安装、导入或运行，也没有真实用户运行反馈；只依据固定提交的公开文档/源码做静态核查。
- D84 的 `TOAST` 只是合成事件通道标签，不表示调用了 Windows 通知 API；`delayMs` 不是测量时延。协议不表达基线快照里的既有 id，A 线需按上文局限处理。
- 未接触 `app`、POM、插件、公共接口或用户个人资料；未切换分支、暂存、提交、推送、另派任务或设定时任务。

## 外部资料入口

- QQ 机器人官方：[群消息（全量模式）](https://bot.qq.com/wiki/develop/api-v2/autogen/event/group_message_create.html)、[群 @ 事件](https://bot.qq.com/wiki/develop/api-v2/autogen/event/group_at_message_create.html)、[单聊事件](https://bot.qq.com/wiki/develop/api-v2/autogen/event/c2c_message_create.html)。
- Microsoft：[Notification listener](https://learn.microsoft.com/en-us/windows/apps/develop/notifications/app-notifications/notification-listener)、[App capability declarations](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/app-capability-declarations)、[Grant package identity by packaging with external location](https://learn.microsoft.com/en-us/windows/apps/desktop/modernize/grant-identity-to-nonpackaged-apps)、[WindowsAppSDK issue #6172](https://github.com/microsoft/WindowsAppSDK/issues/6172)。
- 腾讯：[openclaw-weixin](https://github.com/Tencent/openclaw-weixin/tree/2560efe620427de3c3ceb4a6a4487fe0bab58ea0)（`README.md`、`LICENSE`、`package.json`、`src/channel.ts` 固定提交）。
- 开源候选：[wxauto](https://github.com/cluic/wxauto/tree/05e5a52379c99f401dc512acfdd811b3d701da8b)（`README.md`、`LICENSE`、`wxauto/wxauto.py`、根目录与 `wxauto/` 列表）、[QuitBot](https://github.com/GEYUANwuqi/QuitBot/tree/5e4349d040df0959b0d95a946207c232cbb5f92e)（`LICENSE`、`docs/capabilities.md`、`tests/test_history.py`、`tests/test_notifications.py`）。
- 本线入口与实现：[`Test-Im.ps1`](../../tools/p0/im-r8/Test-Im.ps1)、[`ImReplay.java`](../../tools/p0/im-r8/ImReplay.java)、[`ImUiaFixture.cs`](../../tools/p0/im-r8/ImUiaFixture.cs)、[`Test-NotificationStatic.ps1`](../../tools/p0/im-r8/Test-NotificationStatic.ps1)。
- 往轮基线：[个人通信 P0](personal-im.md)、[系统通知 P0](messaging-p0.md)、[通知第六轮](notification-r6.md)。
