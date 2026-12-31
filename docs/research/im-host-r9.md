# 第九轮 A · 指定聊天窗口和提醒

## 选型与限制

沿用[上一轮接收调研](im-host-r8.md)和[个人通信候选](im-r8.md)。机器人接收范围不等于本人已有会话。wxauto 等项目有激活或切换行为，本轮不引入第三方脚本及代码，不复用其账号流程。系统通知缺少事前单会话限制和新的隔离条件，不申请权限。仅做 Windows 本机验证，用户保留原生提醒。

本轮只用系统自带的 .NET Framework、Windows UI Automation、既有 JDK 与项目依赖。微软的[事件订阅](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-setwineventhook)按进程或线程过滤，同一线程可能管理多个窗口。选用[指定顶层窗口](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-getancestor)和 [FromHandle](https://learn.microsoft.com/en-us/dotnet/api/system.windows.automation.automationelement.fromhandle)作为起点。只检查进程、线程、句柄归属和控件类型，避免按名字定位。控件的 [RuntimeId](https://learn.microsoft.com/en-us/dotnet/api/system.windows.automation.automationelement.getruntimeid) 也不作平台消息标识。官方接口说明仅用于选型，实际结果如下。

## 单窗口实测

2026-12-31，北京时间。授权只覆盖一次微信独立测试窗口的脱敏控件变化检查，最长 180 秒。首版拖选未命中，退出时样本 0。改成点击倒计时后一次定位指针下的窗口，验证微信进程，由本人确认确为独立测试窗口才开始。现场版在确认后约每 850 毫秒取一次结构快照，跳过文本、文档、编辑框和列表行的后代。每轮限 512 个控件、20 层深度，多列表或归属异常停止。相邻两帧一致才比较总量。没有读取窗口标题、联系人、正文、截图、通知集合或真实聊天库，没有主动打开或注册客户端。用户自行打开窗口可能影响客户端的已读状态。

微信 126 次采样，起始可遍历控件 8、标准 List 0、列表行 0，稳定数量变化 0。用户决定不发测试消息，A 仅请求本轮探针自身正常关闭，退出码 0。没有新消息对照，不能计算漏收率，也不能断言客户端没有其他可用结构。QQ 未获现场许可。现场后补了最小化停止和遍历过程时限检查，仅合成验证，未再开启真实观察。

本次许可已用尽。若以后另获批准，先确认独立窗口和用户可核对的一次受控投递。只在观察边界内比较新信号，不以时间或窗口变化自动认定私聊。若结构缺少可信事件标识，保留原生提醒。不要把受限窗口扩大为全桌面读取。

## 离线复现

在仓库根目录使用 PowerShell 7.2+、JDK 25（编译目标 21）、项目本机缓存。下列命令均不启用真实观察。窗口模式需要可用的桌面。后两项依赖 D 的合成验收文件。

```powershell
& ./tools/p0/im-host-r9/Test-Scope.ps1
& ./tools/p0/im-host-r9/Test-Scope.ps1 -WindowCheck
& ./tools/p0/im-host-r9/Test-Scope.ps1 -LaneD
& ./tools/p0/im-host-r9/Test-Scope.ps1 -LaneD -WindowCheck
```

- 默认检查两平台新到、重复、补发、删除或更新、缺口、过期基线、跨代迟到、撤权与关闭。两个先后启动的 JVM 只共享本次临时合成库，沿用第八轮 ImPreview 和正式提醒服务。
- 窗口模式仅以 fixture 参数启动自建列表。邻窗增项、短暂变动不算目标新增，目标稳定增加一次、隐藏后停止。仅在此合成来源已知身份时，把实测过的三个阶段映射成固定测试事件，再注入重复和关闭后迟到，核对正式 JavaFX 提醒的隐私文字、回执和重开。该过程为先采样后回放，不能度量实站延迟。真实入口的计数不进入 Java。
- D 的样本逐行绑定序号、平台、通道、会话和预期结果。同平台限定一路。非法事件独立拒绝，完整预期与输入配对后才进入提醒流程。仿真 UIA 和 TOAST 仅为通道标记，没有注册系统通知。

各项实际计数及封版证据见[本轮验收](../agents/round9/agent-a/REPORT.md)。真实客户端到消息、正式来源、真实弹窗、历史补拉均未验收。
