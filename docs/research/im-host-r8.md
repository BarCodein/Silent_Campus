# 个人通信提醒 · 第八轮 A

2026-12-31，Windows，Java 21 语言级别。新实验限合成事件与本进程离线窗口。个人 QQ、个人微信、系统通知均 NOT_TESTED。没有注册监听器、切换会话、读取用户窗口、签名、安装、发送或调用模型。

## A81 选型

本轮重新核对下列公开资料。以[第三轮个人通信](personal-im.md)和[通知注册复盘](notification-r6.md)为基线。上游源码与说明不算本机结果。

| 路径 | 证据 | 判断 |
|---|---|---|
| 平台提供的接收渠道 | [QQ 机器人官方入口](https://bot.q.qq.com/wiki/develop/api-v2/)说明机器人与用户、群的关系。[微信官方仓库 2560efe](https://github.com/Tencent/openclaw-weixin/blob/2560efe620427de3c3ceb4a6a4487fe0bab58ea0/src/channel.ts#L224)声明 direct | 均未证实能读个人原有群或他人发给本人的私聊。无需引入机器人依赖或分发令牌 |
| 应用通知 | [微软通知监听器](https://learn.microsoft.com/en-us/windows/apps/develop/notifications/app-notifications/notification-listener)要求清单能力和授权，撤权可能只返回空集合，按通知类型取列表 | 既有两次注册失败 0x80070490。缺包身份仍是推断。当前没有获准的隔离系统，也不能事前按获准会话限制通知集合。保持原生提醒，不再用个人环境试注册 |
| 指定窗口 | [ElementFromHandle](https://learn.microsoft.com/en-us/windows/win32/winauto/uiauto-obtainingelements)可从指定窗口开始。[事件文档](https://learn.microsoft.com/en-us/windows/win32/winauto/uiauto-eventsforclients)说明注销后仍可能迟到。[RuntimeId](https://learn.microsoft.com/en-us/windows/win32/api/uiautomationclient/nf-uiautomationclient-iuiautomationelement-getruntimeid)可复用 | D 先在自建控件验证。A 使用关闭后丢弃、重新建基线、缺口告警。控件号不能直接当消息 ID |
| 开源实现 | [QuitBot 5e4349d](https://github.com/GEYUANwuqi/QuitBot/blob/5e4349d040df0959b0d95a946207c232cbb5f92e/docs/onebot11.md)依赖已加载界面及账户动作。[wxauto 05e5a52](https://github.com/cluic/wxauto/blob/05e5a52379c99f401dc512acfdd811b3d701da8b/wxauto/wxauto.py#L84-L87)有唤起和切换窗口的操作 | 仅参考界面生命周期及上轮[开源实现复核](notification-r6.md#开源实现复核)。不引入第三方脚本、依赖、网络服务或账户能力，不转用其代码或许可 |

当前 PushInput 收到的是有来源及记录键的 RawItem，PersonalReminders 依据完整来源、记录编号和修订去重。控件变化不能证明有新消息，也不足以分辨普通群和白名单群。本轮将处理器保留在 P0。合成实验可明确注入获准范围与稳定测试编号，避免真实库、虚构真实会话、写正式收件箱或关闭原生提醒。

下一步依赖 D 的已知窗口测试。只有在能够事前限定单一测试会话、无点击或切换、不改变已读且能辨认新信号后，才由 A 申请单平台、指定测试对象、限时、只计数的验证。若无法隔离，在无私人资料的独立环境验证前保持关闭。系统通知能力另行授权。

## A82–83 合成输入到本地提示

根目录执行下列四项。需要 PowerShell 7.2+、JDK 25（编译目标 21）与已缓存的项目依赖。最后两项需 D 的默认交付输出。每次使用独立的 target-round8/A/host-* 目录。窗口测试只操作自己进程内的控件，运行后自动退出。

```powershell
& ./tools/p0/im-host-r8/Test-ImHost.ps1
& ./tools/p0/im-host-r8/Test-ImHost.ps1 -WindowCheck
& ./tools/p0/im-host-r8/Test-ImHost.ps1 -LaneD
& ./tools/p0/im-host-r8/Test-ImHost.ps1 -WindowCheck -LaneD
```

ImEvent 整批校验实验文件，拒绝多余字段、重复键、混入真实内容或未知类型。只认无 BOM UTF-8 文件，最多 2 MiB、10000 条，每条最多 1024 个 UTF-16 单元。消息编号限 e 后跟 1–31 位数字，首位非零。编号、时延和会话号只服务合成实验。每平台一次只开一路。来源、通道、会话和合成编号共同确定身份，乱序不使用序号代替身份。无身份时只计数。以合成的显式授权启动，初始内容、变更、删除和重复不弹。断流显示来源异常，重新建立基线前到达的编号保持静默。撤权、关闭或会话代次切换会让旧回执失效。合成库保留首见时间，避免重开后提醒时间冲突。

ImPreview 用正式 SqliteInboxStore、PersonalReminders、SqliteReminderStore 和 WorkspaceWindow 检验下游，替身只写固定测试标题和空正文。生产版不依赖本目录。各平台的实际客户端接收、信号触发、程序捕获、端到端延迟和覆盖率均未知。D 的自建控件事件与提供给 A 的固定 JSONL 是两组独立证据，未把自建窗口输出直接接入 Java。

### 复现结果与取舍

- 撤权后、下一次窗口刷新前仍能投递，以及换会话后仍可确认旧弹窗，两项回归先失败，改为在同一临界区移除失效记录并更新提醒后通过。原有两个来源只撤其一时另一个仍可提醒。
- 两个顺序启动的 JVM 共享本次离线数据库。首轮各平台提醒一次，重开后旧消息不重复，新消息各提醒一次。另一个未确认弹窗随撤权消失。断流产生可见提示，重建基线后恢复。
- D 首批 10 组 41 条合成事件，另 45 个负例均拒绝。实验序列期望 13 次，宿主实际放行 10 次。第 06 组 GAP 后 1 次缺少新基线，第 07、08 组各 1 次在撤权或关闭后仅有新快照。快照来源不能自行恢复授权。独立创建已获授权的监听实例后可恢复。保留该差异，避免缺口或停止后误报。
- 合成 UIA 通道的 QQ 7 次、微信 1 次，合成 TOAST 通道各 1 次。临时库确认 10 次，重开重放新增 0 次。两组独立窗口实测 8 + 2 次，均逐条核对隐私文案和确认按钮。TOAST 在这里仅代表输入分类，没有调用 Windows 通知 API。

真实客户端最小准入条件由 A 负责复核。D 的合成控件测试不能证明真实客户端提供相同信号。先验证窗口可限定为测试会话，且有稳定的新到标识、无需读取正文、不会改变已读。否则停在离线验证。即使后续获准，关闭后仍要检查回调释放、迟到投递和原生提醒保留情况。
