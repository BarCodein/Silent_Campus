# Windows 通知回调与个人 QQ、微信 · 第六轮 P0

2026-12-31，Windows 11 x64（OS 版本 `10.0.26300.0`）。范围是 DPSK E 的 E61–E63。只使用本仓合成代码、临时构建产物和公开资料；**没有访问真实通知、QQ、微信、账号、客户端或凭据，`realAccess=NOT_TESTED`**。本轮没有申请权限、安装应用、导入证书、修改系统设置或启动真实监听。

## 结论摘要

1. 旧探针的 `GetAccessStatus=Allowed` 只说明当时查询到的访问状态，不能推出 `NotificationChanged` 可以注册。此前两次注册都在 `+=` 处返回 `0x80070490`，尚未进入监听窗口。
2. 现有证据把失败原因**高度集中于“进程没有包身份且没有清单中的 `userNotificationListener` 能力”**：微软文档要求清单能力，能力适用于有包身份的应用；一个未打包 WinUI 3 应用复现了同一 HRESULT，且其他监听器 API 正常。该解释尚非微软确认的最终根因，也未在本机有包身份条件下实测成功。
3. 本轮交付的 `Test-Notifications.ps1` 无参只查 7 项公开元数据、当前宿主自身包身份、编译/打包预检和自建合成事件源，**不创建 `UserNotificationListener`**。合成实验室 136 项通过（QQ、微信各 68 项），它验证的是回调、去重、顺序、撤销、失败、重启和退出语义，**不是 Windows 实际回调**。
4. QQ 与微信的真实个人会话通知均未实测。两者的个人客户端通知只能继续作为“待独立的隔离环境授权后验证的只读预览候选”；不实现自动采集或历史补拉。官方机器人仍是独立来源，不能替代个人账号会话。

## E61 · 复核失败与缩小原因

### 已有本机实测

起点是[上轮通知 P0](messaging-p0.md#第二轮事件注册实测)和[第三轮个人通信结论](personal-im.md#d2-独立验证)：

- 正常用户环境运行旧计数探针，访问状态为 `Allowed`，但执行 `listener.NotificationChanged += handler` 时抛出 HRESULT `0x80070490`。两次 12 秒尝试均未进入监听窗口，进程退出码 1；不能把结果记成“收到 0 条”。
- 该探针未取通知对象、ID、应用或正文。问题发生在注册阶段，早于回调生命周期，因此不是回调里读取正文或过滤应用造成。
- `0x80070490` 对应 `ERROR_NOT_FOUND`（“元素未找到”）。它提示事件源在系统侧找不到所需的注册主体，但单凭 HRESULT 不能证明唯一根因。

本轮没有重跑该真实探针，也没有再次查询 `Current` 或访问状态，以免在未获权限时扩大范围。

### 本轮核对的外部证据

| 来源 | 类别 | 版本/时间 | 可确认的事实 | 边界 |
| --- | --- | --- | --- | --- |
| [Microsoft：Notification listener](https://learn.microsoft.com/en-us/windows/apps/develop/notifications/app-notifications/notification-listener) | 官方文档，访问于 2026-12-31 | 页面更新 2026-07-15 | 必须给应用清单添加 User Notification Listener 能力；使用前查 `GetAccessStatus`；`RequestAccessAsync` 必须从 UI 线程调用；用户撤销后 API 可能静默失败，例如列表返回空 | 页面没有列出 `0x80070490` 的专门故障表 |
| [Microsoft：uap3:Capability](https://learn.microsoft.com/en-us/uwp/schemas/appxpackage/uapmanifestschema/element-uap3-capability) | 官方清单架构，访问于 2026-12-31 | 页面更新 2026-06-17 | `userNotificationListener` 属于 `uap3:Capability`，命名空间 `http://schemas.microsoft.com/appx/manifest/uap/windows10/3`，最低 Windows 10 1607 | 架构只规定声明方式，不代替运行时授权 |
| [Microsoft：App capability declarations](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/app-capability-declarations) | 官方文档，访问于 2026-12-31 | 页面更新 2026-12-02 | “Most scenarios … only to apps that have package identity”；Medium IL 的 Win32 应用通常还需要 `runFullTrust`；能力声明适用于打包应用 | 具体到本 API 的未打包行为仍需独立验证 |
| [Microsoft：Grant package identity by packaging with external location](https://learn.microsoft.com/en-us/windows/apps/desktop/modernize/grant-identity-to-nonpackaged-apps) | 官方文档，访问于 2026-12-31 | 页面更新 2026-10-03 | 稀疏包/外部位置可给 Win32 应用包身份；清单使用 `uap10:AllowExternalContent`、`runFullTrust`、`unvirtualizedResources`；正式安装需要匹配证书并注册 | 文档示例本身不能替代本机安装授权；签名和信任导入属于未获批动作 |
| [microsoft/WindowsAppSDK issue #6172](https://github.com/microsoft/WindowsAppSDK/issues/6172) | 他人运行反馈与贡献者评论，访问于 2026-12-31 | 创建 2026-01-29；API 状态 open | 未打包、自包含 WinUI 3（Windows App SDK 1.8.4，Windows 11 24H2 26100）中，`RequestAccessAsync` 返回 Allowed、`GetNotificationsAsync` 正常，但注册 `NotificationChanged` 抛 `0x80070490`；贡献者评论称有包身份的应用看起来正常，但仍在追问官方支持 | 不是官方结论；只有两条评论，尚无修复或最终说明 |

issue 中另有一条评论建议使用未公开的 WNF、`_RtlSubscribeWnfStateChangeNotification_` 绕过。本线**不采用**：它不是公开受支持的监听路径，可能绕过既定能力与授权边界，也无法保证版本和维护性。

### 候选原因比较

| 假设 | 支持证据 | 反证或未排除项 | 当前位置 |
| --- | --- | --- | --- |
| H1：普通 PowerShell/未打包进程没有包身份，且没有清单能力，系统无法完成事件源注册 | 官方清单与包身份要求；issue 相同 HRESULT、相同“其他 API 正常”现象；贡献者称有身份应用正常；旧探针是无包身份进程 | 未在受控有身份主机上复验成功；issue 仍未获官方确认 | **高置信度主因，待实测确认** |
| H2：线程单元/消息循环不匹配 | 旧探针使用 MTA；官方要求 `RequestAccessAsync` 在 UI 线程调用；事件回调线程模型可能受宿主影响 | issue 的 WinUI 3 宿主不同于旧 PowerShell MTA 探针，仍复现相同错误，说明线程不是唯一条件；旧探针在 `+=` 同步失败，尚未到回调调度 | 低概率作为单独主因；保留为后续对照变量 |
| H3：回调委托被回收或生命周期过早结束 | 真实事件处理必须保住委托引用并在退出前注销 | 旧失败发生在 `+=` 赋值表达式本身，尚未注册成功，GC 不能解释此 HRESULT | 不是本次注册失败的原因；仍必须由释放/退出测试约束 |
| H4：当前 Windows 构建的 API 整体失效 | 旧环境和 issue 均碰到 `0x80070490` | 元数据存在、访问状态可查；issue 报告其他监听器 API 正常；issue 的构建为 26100，本机为 26300 | 暂不支持；仍需保留 OS 构建变量 |
| H5：用户未授权或授权已被拒绝 | 文档要求用户授权 | 旧探针查询为 `Allowed`；issue 中 `RequestAccessAsync` 也返回 `Allowed` | 不能解释事件注册失败 |

结论应写成：**“未打包宿主缺少包身份/清单能力”是当前最强的可检验解释；不是已经完成的因果证明。** 最小确认实验必须先让测试组件获得独立包身份、声明 `uap3:userNotificationListener` 并由用户在隔离环境授权，再检查注册与释放。若失败，继续保留 HRESULT、阶段、线程状态和系统版本，不把失败外推为“所有 Windows 程序都不支持”。

### 对旧回复和行为边界的纠正

- “Allowed”只表示访问状态查询值；注册、事件到达、应用过滤、预览可读是四件不同的事，必须分别取证。
- [上一轮个人通信观察](personal-im.md)已经指出，公开回调参数只有变更类型和通知 ID；要得到应用身份仍需按 ID 取单条对象。真实实现若取对象，必须先确保不读取文字正文，按应用元数据筛选后再解析内容；这不能缩小系统授权的全局范围。
- 即使未来通知注册成功，也不能从通知预览得到稳定的 QQ/微信会话 ID、平台消息 ID、历史完整性或撤回语义。

## E62 · 隔离验证与最小实测入口

### 本轮交付

| 文件 | 作用 | 默认行为 |
| --- | --- | --- |
| [Test-Notifications.ps1](../../tools/p0/notification-r6/Test-Notifications.ps1) | 无参离线入口：核验运行环境、公开元数据、自身包身份、探针编译/清单预检、合成事件实验室；打印固定统计行 | 不接受参数；失败非零；临时文件只写入 `target-round6/E/` 并在结束时清理 |
| [SyntheticNotificationLab.java](../../tools/p0/notification-r6/SyntheticNotificationLab.java) | 纯内存合成事件源，除 `--synthetic` 外拒绝执行 | 不访问 WinRT、文件、网络、进程、剪贴板或真实应用标识 |
| [Get-NotificationMetadata.ps1](../../tools/p0/notification-r6/Get-NotificationMetadata.ps1) | 在 Windows PowerShell 5.1 中用 `ApiInformation` 查 7 项公开元数据 | 不读取 `Current`，不调用监听器方法 |
| [NotificationRegistrationProbe.cs](../../tools/p0/notification-r6/NotificationRegistrationProbe.cs) | 供未来授权实验使用的独立注册/释放探针源码 | 无参退出 2；有参但无包身份退出 3；只有显式 `--authorized --seconds N` 且包身份存在时才可能访问监听器；不请求权限、不枚举历史、不读通知 ID/应用/正文 |
| [Test-NotificationRegistration.ps1](../../tools/p0/notification-r6/Test-NotificationRegistration.ps1) | 只编译探针或做未签名包清单校验的入口 | 无参退出 2；没有运行探针的模式 |
| [Package.appxmanifest](../../tools/p0/notification-r6/Package.appxmanifest)、[NotificationRegistrationProbe.exe.manifest](../../tools/p0/notification-r6/NotificationRegistrationProbe.exe.manifest) | 最小稀疏包清单及嵌入 Win32 清单，展示独立身份和能力声明 | 身份/发布者为占位符，不含证书，不可直接安装或签名 |

### 实际命令与输出

在仓库根目录的无参入口：

```powershell
pwsh -NoProfile -File .\tools\p0\notification-r6\Test-Notifications.ps1
```

也已在 Windows PowerShell 5.1 实测：

```powershell
powershell.exe -NoProfile -NonInteractive -File .\tools\p0\notification-r6\Test-Notifications.ps1
```

两种宿主均退出 0，统计行一致：

```text
NOTIFY_ENV windows=10.0.26300.0 winps=5.1.26100.10248 metadata=PRESENT packageIdentity=NONE sdk=10.0.26100.0 registrationProbe=COMPILED manifest=VALIDATED_UNSIGNED realNotificationApiCalled=false
NOTIFY_SYNTHETIC_OK checks=136 qq=68 weixin=68 callbacks=14 bodyAccesses=14 duplicates=8 outOfOrder=4 removals=2 gaps=12 registrationFailures=2 contentFailures=2 postExitCallbacks=0
```

实测环境还使用环境自带的便携 PowerShell 7.6.9；未安装。JDK 为 25.0.1，源码以 `--release 21` 编译；Windows SDK 为 10.0.26100.0。入参错误时入口退出 2；合成的 Java 入口无参或带错误参数也退出 2 且不打印成功行。探针编译和清单预检另得：

```text
REGISTRATION_PROBE_COMPILED listenerCalls=NONE
REGISTRATION_PACKAGE_VALIDATED sdk=10.0.26100.0 install=false sign=false
```

最后一行表示 Windows SDK 的 `MakeAppx` 以 `/nv` 成功校对了未签名预览包的结构；**没有签名、信任导入、安装或注册该包**。清单解析到能力 `runFullTrust`、`unvirtualizedResources`、`userNotificationListener`，`uap10:AllowExternalContent=true`。无参运行探针可执行文件也实测退出 2；带 `--authorized` 的路径从未执行。

### 合成事件实验室

实验不是 WinRT 代理，也没有后台线程/定时器。事件接口只接受 `appKind`、`eventType`、`syntheticId` 和 `testClock` 四个字段；内容提供器在实验类内部，只有应用过滤通过后才可能被调用。结果按 QQ、微信各跑一遍，共用相同的生命周期断言，因此 `qq=68`、`weixin=68` 只表示合成覆盖数，不表示两平台真实通知已测。

| 验证项 | 合成场景 | 预期/实测要点 |
| --- | --- | --- |
| 订阅 | 先模拟注册失败，再正常注册 | 失败注册不活动；正常注册后才可能交付 |
| 到达 | 目标种类的 `ADDED` | 回调 1 次，正文访问 1 次，四字段原样保留 |
| 重复 | 同事件重放；同一活动 ID 再次 `ADDED` | 均为重复，不回调、不再取内容 |
| 乱序 | 较晚更新之后到达较旧更新/解除 | 旧事件不覆盖新状态，不取内容 |
| 解除与撤销 | 有效 `REMOVED`；随后撤权；显式取消订阅 | 解除只回调元数据不取内容；撤权/退订后进入缺口，不回调 |
| 失败 | 注册失败；内容读取失败后重试 | 无回调/零内容访问或显式失败；重试可成功，不伪装成功 |
| 重启 | 保存合成去重账本，新建实验室实例并恢复，旧回调静默 | 重启前事件不重复交付，新事件正常交付，旧实例不回调 |
| 退出 | 退出旧/新实例后继续发布 | 返回退出状态，回调计数和正文访问计数都不变 |
| 过滤先于内容 | 不相关种类、`OTHER` 事件 | 正文访问计数始终为零 |

实验室的“撤权”按安全语义记为采集缺口；真实文档说撤销后某些 API 可能静默返回空。这个差异是有意设计，不能把合成结果当作 WinRT 实际抛错或返回值的证据。类似地，真事件参数没有应用种类字段；合成事件直接带应用种类，仅用于验证过滤顺序。

## 有包身份的最小隔离方案（尚待批准）

当前无包身份进程只能完成静态预检。下面是把 H1 变成实测证据的最小路径，**本轮不执行**；所有动作需 A 审核并由用户逐项授权。

1. **隔离环境**：在独立 Windows 测试用户或测试虚拟机中做实验，不放个人 QQ/微信、真实通知或私人资料；使用专用测试账号。保留用户日常机器上的原生提醒，不关闭或清空它们。
2. **身份与清单**：使用本线提供的稀疏包样板，把占位发布者 `CN=QuietCampus-Test` 换成隔离环境内专门生成的测试证书主题；声明 `uap3:userNotificationListener`、`runFullTrust` 和 `unvirtualizedResources`，保留 `uap10:AllowExternalContent=true`。测试证书只在隔离环境生成、签名和信任，不导入当前机器。
3. **安装与授权**：在用户明确批准后，仅于隔离环境安装并注册测试包；由用户在该环境的设置中只为测试应用开启通知访问。程序不调用 `RequestAccessAsync`。
4. **注册/释放探针**：从已注册的包上下文运行 `NotificationRegistrationProbe.exe --authorized --seconds 5`。通过条件是输出 `REGISTRATION_PROBE_OK identity=PRESENT ... registered=true released=true`，且访问状态仍为 `Allowed`；失败时记录 stage、HRESULT、线程模式与系统版本。探针只读访问状态和变更类别计数，不读 ID、应用、标题或正文。
5. **结果解释**：即使有身份后成功，也不能把差异完全归因于包身份，因为历史样本是 PowerShell、未来样本是独立 C# 进程，宿主、清单、线程和构建版本同时变化。若初次失败，再在批准范围内增加相同宿主的对照或无该能力的清单版本，不采用 WNF 等未公开绕过。
6. **清理**：先确认 `NotificationChanged -= handler` 成功，再退出探针；随后由有权限的用户在隔离环境卸载测试包、移除测试证书和临时文件。不要调用 `ClearNotifications`，不要清理真实通知或改变用户原生提醒设置。

只有上述注册证据通过，才值得集中申请下一层真实消息测试。QQ/微信至少各需一个测试私聊和一个测试群，由测试方发送唯一合成短句，并分别覆盖前台、最小化、静音、折叠和重启；任何不可确认的时段都应记缺口。测试中的通知权限仍是系统级范围，无法仅靠按应用过滤把授权缩到一个会话。

## E63 · QQ 与微信分别裁定

### 边界

本轮对两个平台都没有打开客户端、账号或读取个人会话；因此下面真实行为全部是 **UNKNOWN/未测**。`qq=68`、`weixin=68` 只是合成实验室把匿名种类分别设为 QQ、微信后的检查数。官方机器人、客户端 UIA 和人工导出只作不同路线区分，不与个人客户端通知混写。

### QQ

| 维度 | 本轮真实已测 | 个人 QQ 系统通知预览（候选） | 专用 QQ 机器人（独立来源） | 历史/人工路径 |
| --- | --- | --- | --- | --- |
| 私聊 | 否，UNKNOWN | 若 QQ 把老师私聊投递到系统通知，才可能提示；无会话/消息 ID，不能保证完整 | 官方 C2C 事件只覆盖用户与机器人，不覆盖老师发给个人 QQ 的私聊 | 无自动读取个人既有会话的官方接口；PC 人工导出不是实时来源 |
| 群聊 | 否，UNKNOWN | 若普通群消息被系统收录，才可能作为提示；同一应用下可能混入其他私聊 | 机器人所在群可按授权接收 @ 或全量模式（需入群/开启，见往轮研究）；不是个人账号既有群 | 人工导出；机器人事件不等于个人群历史 |
| 前台 | 否，UNKNOWN | 前台时横幅可能被抑制，但通知中心对象/回调是否出现未知 | 服务端事件不依赖 QQ 窗口前台；未实测 | 需人工操作 |
| 最小化 | 否，UNKNOWN | 最小化时是否仍产生可听/中心通知未知 | 不依赖窗口最小化；未实测 | 需人工操作 |
| 静音 | 否，UNKNOWN | 群静音、专注助手或应用内设置可能直接不产生通知；会漏报，不能当“没有消息” | 不依赖客户端 UI 静音，但机器人权限/服务可用性未测 | 只包含人工选择的时刻 |
| 折叠 | 否，UNKNOWN | 折叠/合并摘要可能只有数量或汇总，正文不足；记为缺口 | 机器人事件是否完整仍取决于事件模式；未实测 | 人工导出可能有部分文本，格式未测 |
| 重启 | 否，UNKNOWN | 重启后既有通知是否保留、事件是否重放、是否补发均未测；没有历史补拉承诺 | 重连和事件重放/去重未实测 | 只能手动导出 |

**QQ 裁定**：优先保留原生提醒；如以后获批，只把 Windows 通知预览作为个人消息的低侵入只读提示候选，并明确其摘要、静音、折叠、退出时可能漏报。QQ 官方机器人可单列为“机器人来源”，不是个人账号读取能力；当前不写自动采集或 `PullInput` 历史实现。

### 微信

| 维度 | 本轮真实已测 | 个人微信系统通知预览（候选） | 腾讯 `openclaw-weixin` 机器人（独立来源） | 历史/人工路径 |
| --- | --- | --- | --- | --- |
| 私聊 | 否，UNKNOWN | 若个人私聊进入系统通知，才可能提示；无会话/消息 ID，不能保证 | 官方插件在固定提交 `2560efe…` 的 `channel.ts` 中只声明 `chatTypes:["direct"]`；是用户与机器人的直聊，不是个人既有私聊 | 官方备份是手机到电脑再还原到手机，不是可读的历史接口 |
| 群聊 | 否，UNKNOWN | 个人群可能出现在通知中心，但未测；即使有预览也不能确认会话范围 | 当前源码未声明群聊；不得把可选 `group_id` 字段当作群投递承诺 | 无通用明文自动导出；连接备份不是可读历史 |
| 前台 | 否，UNKNOWN | 前台/全屏时系统是否仍回调未知；可能只保留中心项 | 机器人长轮询不依赖客户端前台；未实测 | 需人工操作 |
| 最小化 | 否，UNKNOWN | 最小化时是否产生通知未知 | 不依赖窗口最小化；未实测 | 需人工操作 |
| 静音 | 否，UNKNOWN | 群静音、专注助手或关闭通知可能漏报 | 不依赖客户端 UI 静音，但服务可用性和准入未测 | 仅人工选择的快照 |
| 折叠 | 否，UNKNOWN | 折叠/摘要可能无正文，不能声称可辨认发送者或课程内容 | 机器人直聊事件文本是否完整需另行验证 | 备份只用于还原，不是可解析文本 |
| 重启 | 否，UNKNOWN | 重启后中心项、回调重放、漏发均未测 | 机器人断线恢复、去重和游标只针对机器人入站，不是个人历史 | 人工还原/恢复，无实时性 |

**微信裁定**：优先保留原生提醒；Windows 通知预览同样只能待授权验证，不能保证个人会话覆盖。腾讯官方机器人只声明直聊，不能覆盖个人既有私聊或课程群；开源 UIA 路线（如固定提交 `05e5a52…` 的 `wxauto`）会置前/输入并依赖当前界面，不采用。当前不实现自动采集或历史补拉。

### 路径与事件提示映射

| 能力 | 可映射为 | 不能承诺 |
| --- | --- | --- |
| Windows 通知预览（待授权验证） | `PushInput` 的低侵入“有新通知”提示；按应用/ID/时间记录，元数据筛选通过后才读文字 | 会话身份、平台消息 ID、完整历史、附件、撤回、静音/折叠/退出期间的完整性；授权范围仍是系统级 |
| QQ 官方机器人 | 独立的机器人来源 `PushInput`；按机器人消息 ID 去重 | 个人账号既有私聊/群历史；未测试的入群/全量权限和事件重放 |
| 微信官方机器人 | 独立的机器人直聊来源 | 群聊、个人既有私聊、个人历史 |
| 人工导出/备份 | 用户主动选择的离线人工快照 | 自动采集、实时提醒、跨版本稳定解析、通用明文读取 |
| 客户端 UIA 轮询（不采用） | 无自动映射 | 后台只读、完整历史；QuitBot 的 `test_notifications.py` 实际测试的是联系人页 UIA/请求卡片，不是 Windows 通知回调；wxauto 依赖置前和当前列表 |

### 开源实现复核

- [QuitBot 固定提交](https://github.com/GEYUANwuqi/QuitBot/tree/5e4349d040df0959b0d95a946207c232cbb5f92e)：其[测试](https://raw.githubusercontent.com/GEYUANwuqi/QuitBot/5e4349d040df0959b0d95a946207c232cbb5f92e/tests/test_notifications.py)通过 `NotificationUI` 和 UIA 控件树读取/处理请求卡片；[OneBot 说明](https://raw.githubusercontent.com/GEYUANwuqi/QuitBot/5e4349d040df0959b0d95a946207c232cbb5f92e/docs/onebot11.md)明确“监听依赖 GUI 轮询和后台界面刷新”，标准心跳/断线补发未适配。它不是 Windows `NotificationChanged` 方案，不能解决注册失败；本轮未安装/运行，许可仍限制再利用。
- [wxauto 固定提交](https://raw.githubusercontent.com/cluic/wxauto/05e5a52379c99f401dc512acfdd811b3d701da8b/wxauto/wxauto.py)：可见 `_show()` 调用 `ShowWindow`/`SetWindowPos`/`SwitchToThisWindow`，`CheckNewMessage` 依赖界面红点，`GetNextNewMessage` 依赖当前加载控件和 RuntimeId；没有 Windows 通知事件来源。本轮未安装/运行。
- [腾讯 openclaw-weixin 固定提交](https://raw.githubusercontent.com/Tencent/openclaw-weixin/2560efe620427de3c3ceb4a6a4487fe0bab58ea0/src/channel.ts)：`capabilities.chatTypes` 只有 `["direct"]`，且为机器人渠道；本轮未安装/运行。

### 固定统计与后续最小动作

`Test-Notifications.ps1` 成功时固定输出上面的 `NOTIFY_ENV` 与 `NOTIFY_SYNTHETIC_OK` 两行；错误参数、缺少元数据、合成断言失败或编译/清单校验失败均非零退出，且不会打印成功统计行。真实结果当前只能写 `realAccess=NOT_TESTED`。

后续由 A 审核本报告并集中申请必要权限；负责人和验收条件如下：

1. **A / 用户**：决定是否批准隔离环境中的包签名、注册和通知访问（E62 第 4 步）。验收：在不含个人会话的隔离环境运行注册/释放探针，得到明确的注册结果或带阶段/HRESULT 的失败证据。
2. **E 或经授权的执行者**：仅在上一项通过后，按 QQ、微信各自独立测试一个私聊与一个普通群；验收记录是通知是否出现、延迟、重复、摘要缺口和覆盖窗口，不保存真实正文。
3. **A**：只有注册和合成消息证据都通过，才评估打包 Java 宿主或独立适配器；当前不接正式工程、不改公共接口、不写 POM、不要求默认启用监听。

参考的既有本仓研究：[通知 P0](messaging-p0.md)、[个人 QQ/微信 P0](personal-im.md)。
