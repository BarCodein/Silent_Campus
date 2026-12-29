# QQ 个人消息与官方机器人接口 P0

**个人 QQ 尚未通过自动采集验证，保留原生提醒。** 机器人只作为补充来源。本次核查使用公开文档、源码和离线合成样本，未登录、操作客户端、监听通知、读剪贴板或访问真实消息。

## 范围与证据

| 场景 | 验证结果 |
| --- | --- |
| 课程群里 @机器人 | [腾讯 BotGo 事件定义](https://github.com/tencent-connect/botgo/blob/fe31c0dfe469001e0f783d2f07e7de7bd08b403f/dto/websocket_event.go)包含 GROUP_AT_MESSAGE_CREATE。要先允许机器人加入目标群，并实测投递 |
| 普通课程群消息 | [腾讯 QQ Bot 插件](https://github.com/tencent-connect/openclaw-qqbot/blob/v2.0.5/README.zh.md)支持免 @ 响应配置。插件的响应策略不能保证任意群的非 @ 消息都会送达，也不能推断 @个人会通知机器人 |
| 老师单独联系 | [官方入口](https://bot.q.qq.com/wiki/develop/api-v2/)以机器人身份接入。C2C_MESSAGE_CREATE 对应用户与机器人的会话。没有证据说明它能访问老师发给个人 QQ 的私聊 |
| 离线历史 | [BotGo 的 Messages 方法](https://github.com/tencent-connect/botgo/blob/fe31c0dfe469001e0f783d2f07e7de7bd08b403f/openapi/v1/message.go)参数为 channelID。频道接口不能直接用于证明普通 QQ 群或个人私聊具有历史补拉能力 |

## 复验方法

PowerShell 7 实测 7/7 项静态契约检查通过，退出码 0。覆盖群 @ 事件、机器人私聊事件、事件订阅分类、群身份字段、单聊身份字段、消息公共字段和频道历史方法签名。没有测试真实服务端授权或投递。

在项目根目录使用 PowerShell 7。脚本从 GitHub 读取固定提交的三份腾讯源文件，只匹配源码中的签名和字段，不加载 SDK 或执行下载的代码。

```powershell
pwsh -NoProfile -File tools/p0/qq/Test-QqContract.ps1
```

[腾讯插件类型定义](https://github.com/tencent-connect/openclaw-qqbot/blob/b80b65095fefc921b5630bd00781d5c6be5e01b0/src/types.ts)区分群、群成员和机器人单聊用户的标识。接入时保留身份范围，避免凭昵称建立跨会话关联。

## 个人消息的两条候选路径

| 路径 | 可以获得的信息 | 缺口 |
| --- | --- | --- |
| Windows 系统通知预览 | 如果 QQ 投递系统通知，授权后的[通知监听器](https://learn.microsoft.com/en-us/windows/apps/develop/notifications/app-notifications/notification-listener)可读取文本元素。[系统记录](https://learn.microsoft.com/en-us/uwp/api/windows.ui.notifications.usernotification?view=winrt-26100)提供应用信息、通知 ID 和创建时间 | 权限范围涉及其他应用，需要在解析正文前过滤来源。QQ 自绘弹窗能否进入通知中心、能否区分账号均未验证。此前[回调注册失败](messaging-p0.md)，错误码 `0x80070490`。不能据此保证收齐普通群聊、私聊或离线消息 |
| 用户主动提供的文字片段 | 可将选定的明文导入待核实列表 | 未从 [QQ Windows 官网](https://im.qq.com/pcqq/)确认当前版本有稳定通用的聊天记录明文导出格式。手动补录无法及时发现老师来信，也无法证明历史完整性 |

机器人事件有自己的群或单聊身份范围。通知标题、系统通知 ID 和手动文本都不足以确定 QQ 消息 ID 或老师身份。即使不同路径传来同一段文字，也应保留各自的来源证据，交由任务分析阶段判断关联。

### 离线回放

项目根目录使用 JDK 25 运行，实测 22/22 通过，退出码 0。

```powershell
java tools/p0/qq/QqInputBoundaryCheck.java
```

- 通知预览 13 项。模拟首行标题和后续正文，区分重复投递、内容更新、ID 再利用及不同账号。缺正文、汇总、图片占位、隐藏或疑似截断的样本提示回原应用核实，后续可见的正文仍能进入分析。
- 手动文字 6 项。验证 UTF-8、带 BOM 的 UTF-16、换行和表情处理，拒绝非法编码、空字符和空输入。
- 机器人 3 项。验证群聊、机器人私聊与通知即使使用相同编号和文字仍分别保留，同一路径重复投递可识别。

回放仅使用合成数据和内存中的最近一次记录。账号标签由样本指定，预览规则只覆盖列出的示例。没有验证真实 QQ 的投递、导出格式、发送者识别或任务去重。

## 需要另行授权的测试

先在测试账号上人工核对普通群消息、群内 @个人和私聊能否进入 Windows 通知中心，分别记录有正文、仅摘要或无记录。若能导出明文，只用脱敏测试片段核对格式。

使用专用机器人和测试群，分别核对普通文字、@机器人、@其他人和直接发给机器人的合成消息。断开接收端后补发一条测试内容，再检查重连与可恢复范围。没有投递或补拉证据的路径保留原生提醒，并在应用显示覆盖缺口。
