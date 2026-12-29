# QQ、微信和 Windows 通知监听可行性

2026-12-29，Windows 11 x64。**正常 Windows PowerShell 进程的通知访问状态为 Allowed，沙箱中为 Denied。** 两轮检查都未读取真实通知。QQ 和微信的实际投递仍待验证，现阶段保留原生提醒。建议优先验证在原应用不弹窗时系统是否仍能提供可辨认的通知。如果做不到，该渠道只能辅助查看，不宜承担老师临时联系的提醒职责。

## 第一轮实测：接口存在性

在项目根目录运行以下脚本。脚本用 [WinRT ApiInformation](https://learn.microsoft.com/en-us/uwp/api/windows.foundation.metadata.apiinformation?view=winrt-26100) 查询元数据，不读取 Current 属性的值，不检查或申请真实用户权限，不获取、修改或删除任何通知。

```powershell
powershell.exe -NoProfile -NonInteractive -File .\tools\p0\messaging\Test-NotificationMetadata.ps1
```

| 环境和项目 | 观察结果 |
| --- | --- |
| Windows 10.0.26300.0，Windows PowerShell 5.1.26100.10248 | 正常 Windows 用户环境退出码 0，7 项均存在 |
| UniversalApiContract v3、UserNotificationListener、Current | 均存在 |
| GetAccessStatus、RequestAccessAsync、GetNotificationsAsync、NotificationChanged | 均存在，未调用这些方法或注册事件 |

沙箱中的 PowerShell 无法读取脚本策略，使用正常 Windows 环境复验通过。未变更执行策略或系统配置。没有登录 QQ 或微信、检查私人会话、采集屏幕或安装依赖。Java 应用打包、授权和实际投递仍待测试。

## 第二轮实测：当前调用者的访问状态

第二个探针获取监听器实例，仅调用 [GetAccessStatus](https://learn.microsoft.com/en-us/uwp/api/windows.ui.notifications.management.usernotificationlistener.getaccessstatus?view=winrt-26100) 查询状态。没有调用授权、读取或清除通知的方法，也未注册监听事件。

```powershell
powershell.exe -NoProfile -NonInteractive -File .\tools\p0\messaging\Test-NotificationAccess.ps1
```

| 运行环境 | 返回值 | 解读 |
| --- | --- | --- |
| 沙箱内 Windows PowerShell 5.1，直接查询 | Denied | 该进程无权读取通知。不能据此判定用户手动拒绝过授权 |
| 正常 Windows PowerShell 5.1.26100.10248，运行上述脚本 | Allowed | 当前进程查询到可访问状态。尚未验证实际收到事件，也不能推断打包后的 Java 应用有同样权限 |

脚本退出码 0 表示完成查询，具体状态取自 accessStatus。不能根据结果差异确定是沙箱、包身份还是其他配置造成的。

**能否限定到一个测试会话？** [列表查询](https://learn.microsoft.com/en-us/uwp/api/windows.ui.notifications.management.usernotificationlistener.getnotificationsasync?view=winrt-26100)只有通知种类参数。[变更事件](https://learn.microsoft.com/en-us/uwp/api/windows.ui.notifications.usernotificationchangedeventargs?view=winrt-26100)只提供变更类型和通知 ID。按 ID [取得单条对象](https://learn.microsoft.com/en-us/uwp/api/windows.ui.notifications.management.usernotificationlistener.getnotification?view=winrt-26100)后，才可检查 [AppInfo](https://learn.microsoft.com/en-us/uwp/api/windows.ui.notifications.usernotification?view=winrt-26100) 过滤应用。公开接口不能在接收前按 QQ 或微信的具体群聊、联系人或测试标记划定范围。仅按应用过滤也可能包含同一应用里的其他私人会话。

## 限时新增事件计数探针

已通过 Windows PowerShell 5.1 内存编译和源代码静态检查。以下命令只编译，省略参数也只编译。

```powershell
powershell.exe -MTA -NoProfile -NonInteractive -File .\tools\p0\messaging\Test-NotificationEventCount.ps1 -CheckOnly
```

用户单独允许后，才将 `-CheckOnly` 换成 `-Seconds 20`。时长必须为 1 至 30 秒。探针在访问状态为 Allowed 时订阅 [NotificationChanged](https://learn.microsoft.com/en-us/uwp/api/windows.ui.notifications.management.usernotificationlistener.notificationchanged?view=winrt-26100)，回调仅比较 ChangeKind 是否为 Added。程序不读取通知 ID、应用、标题、正文或已有列表。计数窗口结束后注销回调并复查权限。输出仅含新增次数和配置时长。

该计数是系统级的。正数不能证明来自 QQ 或微信，零也不能单独证明目标客户端不支持通知。真实应用来源和内容预览需要另外确认测试范围。

### 第二轮事件注册实测

正常用户环境下使用 Windows PowerShell 5.1 的 MTA 模式，两次尝试 12 秒的新增计数测试均在本机测试气泡发出前结束。第二次增加分阶段诊断，确认访问状态为 Allowed，但在注册 NotificationChanged 回调时返回 HRESULT `0x80070490`，进程退出码 1。未进入监听窗口，未读取任何通知对象，不能把这次结果记为收到 0 条。

失败原因尚未确定。建议按[微软应用清单与权限说明](https://learn.microsoft.com/zh-cn/windows/apps/develop/notifications/app-notifications/notification-listener)用有独立应用标识并声明通知能力的测试组件复验。先验证注册和一条合成通知，再评估 QQ、微信的实际可用性。不能把 PowerShell 探针的结果外推为所有 Windows 程序均不可用。

## 第三轮离线验证：来源筛选与错误处理

在项目根目录执行以下命令，JDK 25 实测 **10/10 通过**。这是独立的 Java 合成数据测试，未调用 WinRT、注册监听或读取实际通知。

```powershell
java tools/p0/messaging/SyntheticNotificationCheck.java
```

| 合成场景 | 预期与实测 |
| --- | --- |
| 注册失败、权限已撤销、缺少来源 | 3 项标记采集缺口，不访问正文 |
| 移除事件、非目标应用、名称前缀相似的应用 | 3 项忽略，不访问正文 |
| 预览为空、标记不匹配、标记匹配、读取中途撤权 | 分别返回预览缺失、忽略、识别成功、采集缺口 |

前 6 项使用一旦被调用就抛出断言错误的正文提供器，能发现过滤前偷读正文的问题。来源采用虚构应用标识，真实客户端标识仍需获准后确认。该结果只覆盖主程序内的处理顺序，无法解决第二轮的 Windows 回调注册错误，也无法隔离同一应用下的不同会话。

## 文档证据与适用范围

- **QQ**。腾讯维护的 [QQ Bot 项目](https://github.com/tencent-connect/openclaw-qqbot/blob/main/README.zh.md)支持机器人私聊、群聊和免 @ 响应配置。[v2.0.5 版本说明](https://github.com/tencent-connect/openclaw-qqbot/releases/tag/v2.0.5)也涉及群与私聊准入规则。只有目标群允许机器人加入、平台确实向其投递相应事件时，才值得适配。响应模式无法证明机器人可以获得每条群消息，更不能据此推断个人账号私聊或既有群历史可读。
- **微信**。[腾讯维护的微信插件](https://github.com/Tencent/openclaw-weixin)通过绑定机器人收发消息，[发布记录](https://github.com/Tencent/openclaw-weixin/releases/tag/v3.0.0-beta-1)区分预发布与稳定版。[OpenClaw 接入说明](https://github.com/openclaw/docs/blob/main/docs/channels/wechat.md)仅列出直聊与媒体，明确不支持群聊。未发现该路线能支持个人账号原有课程群或原有老师私聊的证据。
- **Windows 系统通知**。[微软监听说明](https://learn.microsoft.com/zh-cn/windows/apps/develop/notifications/app-notifications/notification-listener)要求声明应用清单能力并取得用户授权；[API 参考](https://learn.microsoft.com/en-us/uwp/api/windows.ui.notifications.management.usernotificationlistener?view=winrt-26100)要求在 UI 线程发起授权。授权覆盖系统通知，范围可能超过用户选择的聊天软件。只能基于系统收到的应用通知解析预览，无法由此保证完整历史、附件或静音期间的消息。权限撤销时可能只返回空列表，需独立确认访问状态。
- **备用方案**。[UI Automation](https://learn.microsoft.com/en-us/dotnet/framework/ui-automation/ui-automation-overview)依赖客户端控件公开的可访问性信息。窗口改版、虚拟列表和截断均可能影响读取。若必须持续切换窗口才能工作，会打断学习。局部 OCR 同样依赖可见内容，暂不作为后台采集路线。

## 下一轮最小验证建议

1. 先用独立测试账号或隔离的 Windows 用户环境，为 QQ、微信各选一个测试会话。让测试方发合成短句，对比默认提醒与关闭横幅但保留通知中心两种情况。先人工确认系统通知中心是否有应用、会话与可识别文字。若均无有效预览，可跳过对应监听器开发。
2. 仅在用户另行允许后，在没有个人消息的隔离测试环境中验证通知事件。先复查访问状态，仅在 Allowed 时短时监听新增事件，不枚举已有通知。先按应用元数据过滤，再在获准的测试环境内检查合成标记。只报告计数、重复数和延迟，不存原文、标题或成员标识，不发送给模型。超时立即解除监听。若要求绝对不接触其他通知对象，个人日常环境不满足测试条件。
3. 复验隐藏预览、群免打扰、通知折叠、重启及撤权。不可见或无法确认的时段应提示采集缺口。若关闭原应用提醒会同时切断采集，应明确提示保留原生提醒。接口验证不等于可以无损接管通知。

建议将该能力做成 Windows 只读输入插件，界面标注“通知预览”。不声明群历史、离线补拉或执行权限。进程内按来源过滤不能缩小 Windows 授权本身的范围，用户应能独立停用组件。
