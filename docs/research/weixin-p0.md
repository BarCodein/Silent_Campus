# 微信 P0 · 机器人接口与 Windows 无障碍读取

**判断**　腾讯公开的 OpenClaw 微信插件可作为机器人对话接入候选。Windows UI Automation（UIA）在自建控件上能读取界面主动暴露的文字，但微信客户端能否提供对应字段尚未实测。两条方案均不能承诺自动覆盖个人微信已有课程群、联系人私聊或历史记录。建议保留这些渠道的原生提醒。没有登录微信、绑定机器人、收发消息或访问私人窗口。

## Windows UI Automation 隔离实验

**问题**　同一句中文通知，分别放在只读文本框、自绘控件和提供了无障碍名称的自绘控件中，UIA 能读到什么？

本机 Windows 11 x64，使用系统 .NET Framework 编译器和 WinForms 创建两个不显示的测试控件。探针只接收本进程创建的句柄，先校验进程归属，再用 [AutomationElement.FromHandle](https://learn.microsoft.com/en-us/dotnet/api/system.windows.automation.automationelement.fromhandle) 定位，并按[微软线程建议](https://learn.microsoft.com/en-us/dotnet/framework/ui-automation/ui-automation-threading-issues)在单独线程检查 Name、ValuePattern 和 TextPattern。自绘样本在内存画布生成，未截取屏幕。全程不枚举桌面、移动焦点、读取系统通知或调整设置。

| 合成场景 | 本机实测结果 | 对插件的启示 |
| --- | --- | --- |
| 标准只读文本框展示中文通知 | 首次与更新后的正文都精确匹配 | 有可用语义字段时可读取当前内容 |
| 两次查询之间，同一文本框连续换过两次内容 | 再查只匹配最后版本，初始和中间版本均无法匹配 | 仅轮询当前控件不能还原全部变更 |
| 自绘文字，未提供正文无障碍名称 | 无正文匹配，无直接子节点 | 即使能定位控件，也可能读不到内容 |
| 同一个自绘控件主动提供合成正文作为无障碍名称 | 能精确匹配正文 | 关键在控件向 UIA 暴露哪些数据 |

最终版本连续三次编译运行均通过。输出中的 `painted_text=False` 是预期的阴性对照。每次运行只使用探针自己的控件，退出后清理临时编译产物。在项目根目录执行以下命令即可复验，运行无需联网、额外安装或开启微信。

```powershell
./tools/p0/weixin/test-uia.ps1
```

```text
standard_text=True refreshed_text=True prior_values_absent=True
painted_text=False painted_no_children=True painted_with_name=True
```

**适用边界**　此实验验证了同进程的标准控件与合成自绘对照，未验证微信的跨进程可访问性、真实消息列表、事件订阅、最小化状态或离线补拉。微软说明，控件能暴露的属性和模式取决于[无障碍提供程序](https://learn.microsoft.com/en-us/dotnet/framework/ui-automation/ui-automation-providers-overview)，[虚拟列表中未加载的项目](https://learn.microsoft.com/en-us/windows/win32/winauto/uiauto-workingwithvirtualizeditems)可能不在当前 UIA 树里。上表的连续覆盖测试模拟了丢失中间状态，未实测虚拟列表。

**下一步建议**　仅在用户单独授权并选中专用测试会话后，核对其合成消息能否提供稳定的会话、发送方、时间、正文和消息标识。若字段不全，标记为部分可读或不可用，不把空结果解释成没有新消息。禁止把其他窗口纳入扫描范围。首版不以这条路线承担紧急通知。

## 公开源码实测

复核腾讯仓库固定提交 `2560efe620427de3c3ceb4a6a4487fe0bab58ea0`，其 [package.json](https://github.com/Tencent/openclaw-weixin/blob/2560efe620427de3c3ceb4a6a4487fe0bab58ea0/package.json) 标记为 3.1.0-beta。本次没有安装该插件。

- [channel.ts](https://github.com/Tencent/openclaw-weixin/blob/2560efe620427de3c3ceb4a6a4487fe0bab58ea0/src/channel.ts) 只声明 `direct`。结合[官方绑定说明](https://github.com/Tencent/openclaw-weixin/blob/2560efe620427de3c3ceb4a6a4487fe0bab58ea0/README.md)，其适用范围是用户与已绑定机器人之间的对话。不能据此声称机器人可查看用户与老师的已有私聊。
- [api.ts](https://github.com/Tencent/openclaw-weixin/blob/2560efe620427de3c3ceb4a6a4487fe0bab58ea0/src/api/api.ts) 用机器人令牌和 `get_updates_buf` 游标长轮询 `ilink/bot/getupdates`。[types.ts](https://github.com/Tencent/openclaw-weixin/blob/2560efe620427de3c3ceb4a6a4487fe0bab58ea0/src/api/types.ts) 的更新请求只声明兼容字段和游标，未提供目标群、任意联系人或历史时间范围参数。
- `group_id` 是消息结构里的可选字段。它无法证明生产服务会向该机器人投递任意群消息。游标恢复、空响应也无法证明既有会话的历史覆盖率。

## 机器人接口复验

在项目根目录用 PowerShell 7 执行。默认只处理四个合成样本。第二条命令附加核对公开源码，只从固定 GitHub 提交取回三个文件，在内存检查，不调用微信服务。

```powershell
./tools/p0/weixin/verify.ps1
./tools/p0/weixin/verify.ps1 -CheckSource
```

本机实测两次均通过。四个合成样本覆盖普通机器人消息候选、出现群字段但能力未确认、空批次和错误批次。样本只验证本地判定逻辑，无法证明服务器授权或真实投递。若将来用户希望主动转发给机器人，再单独验证绑定和接收。自动收集课程群的可行性仍须另查。
