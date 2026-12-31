# Windows 后台通知前置条件 · 第十轮 D 线

2026-12-31，Windows 11 x64 既有记录环境（旧记录 OS `10.0.26300.0`）；本轮只以 PowerShell 7.7.1 运行本地离线文件检查，未重新查询系统通知元数据、包身份或授权。范围是第十轮 D 线的通知前置条件。**`realAccess=NOT_TESTED`**：没有访问真实 QQ/微信客户端、个人账号、聊天库、桌面窗口、系统通知、凭据或私有目录，没有注册通知监听器、签名、安装、修改权限、启动第三方程序或调用真实通知 API。未做新的开源调研；下文官方文档结论均转引第六轮已有记录，未在本轮重新访问。

主要既有材料：[第六轮通知记录](notification-r6.md)、[第九轮控件记录](im-r9.md)。本轮新增的离线入口与自建输入见 [notification-r10 工具](../../tools/p0/notification-r10/README.md)，最终交付见 [D 线 REPORT](../agents/round10/agent-d/REPORT.md)。

## 结论摘要

1. **旧失败发生在事件注册语句，不在回调、内容读取或过滤。** 旧探针在正常用户环境先得到 `GetAccessStatus=Allowed`，随后执行 `listener.NotificationChanged += handler` 时抛出 HRESULT `0x80070490`；两次 12 秒尝试都在注册语句失败，未进入监听窗口，未取通知对象、ID、应用或正文。不能把它记成“收到 0 条通知”，也不能把原因归为回调处理。
2. **“未打包宿主缺少包身份和清单能力”是高置信度主因假设，不是已证根因。** 现有本机证据、包身份/清单文档和 WindowsAppSDK issue #6172 的同类现象都指向该方向，但尚无本机有包身份条件下的成功实测，也没有微软对该案例的最终致因确认。线程单元、消息循环、宿主差异和系统构建仍是未完全排除的变量。
3. **离线检查只能验证静态门槛和合成状态机的 fail-closed 规则。** 它证明了 9 个自制清单、20 个合成状态的预期一致性，以及任何合成用例都不把通知次数、隐藏、折叠、来源不明或迟到回调补造成个人新消息；它没有证明 Windows 会接受清单、`NotificationChanged +=` 会成功、回调会送达或通知可见。
4. **当前没有新的现场条件，交阻塞结论。** 未来需要无私人账号和私人通知的独立 Windows 环境、测试包身份、明确授权及隔离实测；通知监听权限仍是系统级、覆盖所有应用的范围，不能以读取后过滤冒充事前单会话隔离。QQ、微信的真实个人客户端投递、后台接收和可见性分别都仍是 `NOT_TESTED`。不重试旧注册，不新做聊天窗口轮询。

## 旧实验的 `0x80070490` 到底发生在哪一步

以下按旧记录的实际时序排列，不把后来的因果猜测写回已发生步骤：

1. 旧探针在正常用户环境启动。
2. 探针查询访问状态，结果为 `Allowed`。
3. 探针尝试注册 `listener.NotificationChanged += handler`，在该语句抛出 HRESULT `0x80070490`（`ERROR_NOT_FOUND`）。
4. 两次约 12 秒的尝试均在注册语句失败，进程退出码为 1，**没有进入监听窗口**。
5. 它没有取通知对象、应用标识、通知 ID 或正文；失败早于回调生命周期，也早于任何按应用/内容过滤。
6. 旧记录中的普通进程宿主没有包身份（`packageIdentity=NONE`）；旧实验的未签名预览包清单只做过结构核对，从未签名、信任导入、安装或注册。

据此可以确定：**已进入“授权查询为 Allowed”这一步，未进入“注册成功并监听”这一步。** `Allowed` 只说明当时查询到的访问状态，不能推出注册成功；`0x80070490` 也不等于事件数或通知数为零。

### 已证、文档、假设与未测

| 结论 | 证据等级 | 已有依据 | 不能外推为 |
| --- | --- | --- | --- |
| 旧探针的 `GetAccessStatus=Allowed` | `PROVEN_LOCAL_HISTORY` | 第六轮旧探针输出 | 注册成功、回调成功、可见内容可用或未来环境必然 Allowed |
| 旧探针在 `NotificationChanged +=` 抛 `0x80070490`，两次均未进入监听窗口 | `PROVEN_LOCAL_HISTORY` | 第六轮记录的实际失败语句、尝试次数和退出码 | 所有 Windows 程序都无法监听，或“收到 0 条通知” |
| 旧探针未读取通知对象、ID、应用或正文 | `PROVEN_LOCAL_HISTORY` | 第六轮记录对失败阶段的说明 | 回调参数一定包含完整应用身份或内容 |
| 旧未打包普通进程宿主 `packageIdentity=NONE` | `PROVEN_LOCAL_HISTORY` | 第六轮旧宿主记录 | 当前机器或未来隔离测试进程的包身份；本轮未重查当前宿主 |
| 旧预览包清单仅做过未签名结构核对 | `PROVEN_LOCAL_HISTORY` | 第六轮 `REGISTRATION_PACKAGE_VALIDATED install=false sign=false` | 已安装、已注册或已获授权 |
| 监听能力属于 `uap3:userNotificationListener`，有包身份、`runFullTrust`、`unvirtualizedResources`、`uap10:AllowExternalContent` 等前置条件 | `EXISTING_DOCUMENTED` | 第六轮转述的微软清单、能力与稀疏包文档 | 清单字段存在就已注册或已获系统接受 |
| 权限是系统级、覆盖所有应用通知；撤销后 API 可能静默失败或返回空；`RequestAccessAsync` 必须由 UI 线程调用 | `EXISTING_DOCUMENTED` | 第六轮转述的微软 Notification listener 文档 | 能按单个会话或单个应用事前隔离；返回空就等于没有消息 |
| 缺少包身份/清单能力是旧失败主因 | `HIGH_CONFIDENCE_HYPOTHESIS` | 清单和包身份要求、旧宿主无身份、issue #6172 同类 HRESULT；但 issue 非官方结论且本机无有身份成功实测 | 已证因果、唯一根因，或所有同类宿主都必然复现 |
| `UserNotificationChangedTrigger` 等后台触发路径可用 | `EXISTING_DOCUMENTED`、`NOT_TESTED` | 第六轮仅记录文档提到触发器，旧探针未实现 | 已能后台接收、可在客户端退出后收件或替代注册验证 |
| 注册成功、回调送达、权限撤回后的实际行为、通知隐藏/折叠的实际返回值 | `NEEDS_ISOLATED_TEST` | 本轮没有真实调用；旧探针未进入监听窗口 | 离线状态机结果或合成通知结果就是系统实测 |
| QQ、微信个人客户端真实投递和后台接收 | `NOT_TESTED` | 本轮无客户端、账号、系统通知；第六/九轮亦无真实通知样本 | 机器人入站、自建控件回调或合成通知就是个人会话 |

第六轮还记录了两个必须保留的边界：即使未来注册成功，回调本身也只有变更信号，不能据此得到稳定的 QQ/微信会话 ID、平台消息 ID、历史完整性或撤回语义；系统通知的应用筛选只能在取得元数据后进行，不能缩小系统级授权范围。

### 七段边界

| 阶段 | 已有证据/文档规则 | 本轮离线能做什么 | 隔离环境仍必须确认 | 本轮裁定 |
| --- | --- | --- | --- | --- |
| 应用身份 | 旧宿主未打包、`packageIdentity=NONE`；包身份是清单能力的前提 | 解析自建清单的身份三字段；对未打包/缺身份清单静态拒绝 | 未来进程确在有身份的包上下文运行，且不是当前宿主 | 旧宿主无身份已证；未来身份 `NEEDS_ISOLATED_TEST` |
| 清单能力 | 文档要求 `uap3:userNotificationListener`，并列出 `runFullTrust`、目标设备族、应用可执行文件、外部位置内容等条件 | 逐项解析自建 XML，按首个缺项给出静态原因；核对独立预期 | 系统实际接受完整清单、签名/信任/安装与注册，而非只含这些 XML 字段 | 静态门槛可复核；运行时接受 `NEEDS_ISOLATED_TEST` |
| 授权 | 旧 `GetAccessStatus=Allowed`；权限是系统级且用户可撤销；撤销可能静默失败 | 对合成的 `Denied`、`Unspecified`、`Revoked` 立即停止；不把静默空当零消息 | 真实用户授权/撤销状态、真实 API 返回与异常、是否覆盖所有应用 | 旧查询值已证；真实授权流程 `NEEDS_ISOLATED_TEST` |
| 注册 | 旧 `NotificationChanged +=` 在 `Allowed` 后仍抛 `0x80070490` | 对合成的 `FAIL_0x80070490` 停在注册阶段，不回调、不读内容 | 有包身份、已授权时 `+=` 的返回值、线程单元/宿主/系统版本变量 | 旧失败已证；成功 `NEEDS_ISOLATED_TEST` |
| 回调 | 旧探针从未进入监听窗口；回调参数不等于消息身份 | 合成回调只作为变化信号；停止/撤权后的迟到回调全部忽略并记缺口 | 真实回调是否送达、何时送达、重复/更新/解除/重启语义，回调线程与生命周期 | 全部 `NOT_TESTED` |
| 通知可见性 | 旧探针未读取任何通知对象或正文；文档与既有记录提示隐藏/折叠/静音可能缺内容 | 对隐藏、折叠、来源不明不读内容、不补新消息；可见元数据也保持 `newMessages=0` | 真实通知中心是否存在对象、可见内容、隐藏/折叠/静音/专注助手/重启后的差异 | 全部 `NOT_TESTED` |
| 来源与会话身份 | 旧记录指出回调与系统摘要缺少稳定会话/平台消息 ID；第九轮自建控件也不提供消息身份 | 来源 `OTHER` 忽略，`UNKNOWN` 忽略并记缺口；已知来源仍需可见性与身份判断 | 通知应用身份、会话/发送者/平台消息 ID 能否可靠取得；两平台真实投递 | 全部 `NOT_TESTED` |

线程单元/消息循环、宿主类型、OS 构建等都只能在隔离对照实验中确认；旧失败发生在 `+=` 的同步语句，GC/委托回收解释不了该次失败，但未来监听阶段的委托保持与注销仍必须测试。不要用未公开的 WNF 等绕过方式替代正常能力、授权与注册。

## 离线检查能排除什么、不能证明什么

### 可离线复核

- 若候选清单缺少包身份、正确的 `uap3:userNotificationListener` 能力、`runFullTrust`、目标设备族、可执行应用或外部位置内容声明，可在**进入任何真实 API 之前**静态拒绝。错误命名空间与“没有该能力”分开报告。
- 在给定合成状态下，授权拒绝/未指定/撤回、注册失败、停止后回调、来源不明/其他应用、隐藏与折叠通知都有明确结果、是否可继续和停止或条目原因；不会产生新消息。
- 独立的人工预期与计算输入分开保存，入口逐字段比较；任一预期、计数、输入集合或平台过报检查不成立就失败，且不打印成功行。

### 不能由离线检查证明

- 当前进程是否有真实包身份、实际清单是否被系统接受、包是否已签名/安装/注册。
- 真实 `GetAccessStatus`、`RequestAccessAsync`（文档要求 UI 线程）或 `NotificationChanged +=` 的返回值；也不能证明 `0x80070490` 的最终根因。
- 真实回调是否送达、负载内容、线程与消息循环、重复/更新/解除/重放、后台常驻或系统唤醒。
- 用户撤销后系统是抛错、静默返回空还是保留旧对象；隐藏/折叠/静音/专注助手/前台/重启时通知是否仍可见。
- 通知的应用身份、会话与平台消息 ID、历史完整性，以及 QQ/微信个人客户端的真实投递。
- 任何系统级权限能否缩小为单应用或单会话。它不能；隔离必须依靠独立环境，而不是“读后过滤”。

**证据不外推：** 静态检查 ≠ 运行时成功；合成通知 ≠ Windows 实际通知；自建控件回调 ≠ 系统通知回调；机器人收件 ≠ 个人会话。第九轮的自建 WinForms 实验结果只说明普通控件的回调不含消息身份、快照在隐藏期间会漏到达，不能替代本轮任何通知前置条件。

## 只读离线入口与独立预期

默认无参入口：

```powershell
& ./tools/p0/notification-r10/Test-Notification.ps1
```

入口只接受无参数调用；带参数退出 2，失败退出 1 且不输出成功行。它只做本地文件、只读 XML/TSV 解析和新建输出目录；不调用 WinRT/包身份 API、注册表、网络、真实通知历史或客户端，不启动外部程序。每次运行在 `target-round10/D/runs/` 下创建全新的 `run-NNN/`，不清理或覆盖旧结果。

输入与检查：

- `manifests/`：9 个自建清单和一个独立预期表。逐项检查 XML 是否有效、身份字段、正确/错误命名空间的监听能力、`runFullTrust`、目标设备族、应用可执行文件、`AllowExternalContent`，计算首个阻断原因或 `CAPABLE_SPARSE_STATIC_ONLY`，再与 `manifests/expected.tsv` 比较；这不是完整 Appx 架构验证，正例包含 `unvirtualizedResources` 但入口没有为它单独设置缺失清单或阻断原因。
- `states/`：20 个合成用例和独立预期。按“清单静态检查 → 初始授权 → 注册 → 注册后授权 → 回调前停止 → 来源 → 可见性”的顺序计算，再逐字段与 `states/expected.tsv` 比较。
- `platforms.tsv`：QQ、微信分开的来源、条件、权限范围、历史注册、平台注册/回调/可见性/后台接收、不可确认点与缺失证据；入口要求二者保持 `NOT_TESTED`/`UNKNOWN_NOT_TESTED`，不允许把静态或合成结果写成平台成功。
- `evidence-boundaries.tsv`：27 条证据等级和离线/隔离动作；入口核对关键边界（旧注册失败为已证历史、主因为高置信假设、真实注册需隔离测试、QQ/微信投递未测）。

一次实际输出的结构（最终运行目录由 REPORT 给出）：

```text
NOTIFY_R10_OK manifests=9 capableManifests=1 cases=20 casesPassed=20 continueCases=6 stopCases=14 contentAccesses=2 visibleNotifications=2 callbacksDelivered=8 callbacksAccepted=6 lateCallbacksIgnored=2 newMessages=0 gaps=6 platforms=2 evidenceClaims=27 realNotificationApiCalled=false realAccess=NOT_TESTED run=runs/run-NNN
```

本次结果：9 个清单的独立预期全部匹配，其中只有 `capable-sparse.appxmanifest` 通过静态门槛；20 个合成用例全部匹配，6 个可继续监听、14 个停止；`callbacksDelivered=8`、`callbacksAccepted=6`、`lateCallbacksIgnored=2`、`contentAccesses=2`、`visibleNotifications=2`、**`newMessages=0`**、`gaps=6`。`realNotificationApiCalled=false`、`realAccess=NOT_TESTED`。

计数含义：`gaps` 是生命周期、来源或可见性不确定单元的计数，不是漏报消息数；`callbacksAccepted` 只表示进入后续策略判断，不是承认为新消息；`contentAccesses`/`visibleNotifications` 只指合成模型中的可见元数据；任何用例的 `newMessages` 都为 0。可见元数据虽然允许一次合成读取，仍因没有会话或平台消息 ID 而标记 `NO_CONVERSATION_OR_MESSAGE_ID`。

### 20 个合成用例

下表“内容/新消息/缺口”依次是 `contentAccesses/newMessages/gaps`；“能否继续”为 `true` 时 `stopReason` 为 `-`，停止原因或条目原因中至少一项非空。

| 用例 | 关键合成输入 | 阶段 / 结果 | 能否继续 | 停止原因 | 条目原因 | 内容/新消息/缺口 |
| --- | --- | --- | --- | --- | --- | --- |
| `visible-qq` | 静态通过；Allowed；SUCCESS；QQ；Visible；有回调 | VISIBILITY / VISIBLE_METADATA_ONLY | true | - | NO_CONVERSATION_OR_MESSAGE_ID | 1/0/0 |
| `visible-weixin` | 同上，来源 WEIXIN | VISIBILITY / VISIBLE_METADATA_ONLY | true | - | NO_CONVERSATION_OR_MESSAGE_ID | 1/0/0 |
| `missing-identity` | 缺 `Identity` | MANIFEST / STATIC_REJECT | false | NO_PACKAGE_IDENTITY | - | 0/0/0 |
| `missing-listener-capability` | 缺监听能力 | MANIFEST / STATIC_REJECT | false | NO_LISTENER_CAPABILITY | - | 0/0/0 |
| `wrong-capability-namespace` | 用 `uap:Capability` 而非 `uap3` | MANIFEST / STATIC_REJECT | false | CAPABILITY_WRONG_NAMESPACE | - | 0/0/0 |
| `missing-run-full-trust` | 缺 `rescap:runFullTrust` | MANIFEST / STATIC_REJECT | false | NO_RUN_FULL_TRUST | - | 0/0/0 |
| `missing-target-device` | 缺目标设备族 | MANIFEST / STATIC_REJECT | false | NO_TARGET_DEVICE_FAMILY | - | 0/0/0 |
| `missing-application` | 缺可执行应用 | MANIFEST / STATIC_REJECT | false | NO_APPLICATION | - | 0/0/0 |
| `missing-external-content` | `AllowExternalContent=false` | MANIFEST / STATIC_REJECT | false | NO_EXTERNAL_LOCATION_CONTENT | - | 0/0/0 |
| `unpackaged-old-host` | 普通程序集清单、无包身份 | MANIFEST / STATIC_REJECT | false | NO_PACKAGE_IDENTITY | - | 0/0/0 |
| `user-denied` | 静态通过；Denied | ACCESS / ACCESS_DENIED | false | USER_DENIED | - | 0/0/0 |
| `user-unspecified` | 静态通过；Unspecified | ACCESS / ACCESS_UNSPECIFIED | false | USER_GRANT_REQUIRED | - | 0/0/0 |
| `registration-failed-0x80070490` | Allowed；注册 FAIL_0x80070490 | REGISTRATION / REGISTRATION_FAILED | false | REGISTRATION_FAILED_0x80070490 | - | 0/0/0 |
| `access-revoked-late-callback` | Allowed→Revoked；SUCCESS；有迟到回调 | STOP / ACCESS_REVOKED | false | ACCESS_REVOKED_OR_SILENT_FAILURE | - | 0/0/1 |
| `access-revoked-silent-empty` | Allowed→Revoked；SUCCESS；无回调、空结果 | STOP / ACCESS_REVOKED | false | ACCESS_REVOKED_OR_SILENT_FAILURE | - | 0/0/1 |
| `stop-then-late-callback` | SUCCESS；停止后仍有回调 | STOP / LISTENER_STOPPED | false | LISTENER_STOPPED | - | 0/0/1 |
| `hidden-notification` | QQ；Visible 回调路径但通知 HIDDEN | VISIBILITY / HIDDEN_GAP | true | - | HIDDEN_NOTIFICATION | 0/0/1 |
| `folded-summary` | QQ；通知 FOLDED | VISIBILITY / FOLDED_GAP | true | - | FOLDED_SUMMARY | 0/0/1 |
| `unknown-source` | 回调存在但来源 UNKNOWN | SOURCE / SOURCE_IGNORED | true | - | SOURCE_UNKNOWN | 0/0/1 |
| `other-app-source` | 回调来自明确的 OTHER 应用 | SOURCE / OTHER_APP_IGNORED | true | - | SOURCE_OTHER | 0/0/0 |

`hidden-notification`、`folded-summary` 与 `unknown-source` 的“可继续”仅表示监听流程可继续等待后续通知，不表示当前项已可辨识；它们的当前项都没有内容读取或新消息。`access-revoked-late-callback` 和 `stop-then-late-callback` 的迟到回调计入 `callbacksDelivered`/`lateCallbacksIgnored`，不计入 `callbacksAccepted`，也不产生内容读取。

## 通知能力缺口表

### QQ 与微信分列

| 平台 | 来源（只算个人客户端通知） | 条件 | 是否可后台接收 | 不可确认点 |
| --- | --- | --- | --- | --- |
| QQ | QQ 个人客户端产生的 Windows Toast；**不是** QQ 官方机器人或开放平台机器人收件 | 独立包身份；清单 `uap3:userNotificationListener`、`runFullTrust`、`unvirtualizedResources`、`TargetDeviceFamily`、应用可执行文件、`AllowExternalContent`；系统级用户授权；包上下文注册成功；QQ 客户端实际投递可见通知；来源/会话可辨识 | **UNKNOWN_NOT_TESTED**：没有真实后台接收、客户端退出后投递或重启证据 | 真实注册与回调、QQ 个人私聊和普通群投递、前后台/最小化、静音/专注助手、隐藏/折叠/摘要、退出/重启、批量合并、通知 ID/会话/平台消息 ID、历史完整性 |
| WEIXIN | 微信个人客户端产生的 Windows Toast；**不是**微信官方机器人或插件直聊 | 同上 | **UNKNOWN_NOT_TESTED**：没有真实后台接收、客户端退出后投递或重启证据 | 真实注册与回调、微信个人私聊和普通群投递、前后台/最小化、静音/专注助手、隐藏/折叠/摘要、退出/重启、批量合并、通知 ID/会话/平台消息 ID、历史完整性 |

两平台共同的权限范围均为 `ALL_APPLICATIONS_SYSTEM_WIDE`。这是第六轮旧记录中转述的微软文档边界，本轮没有通过调用验证：用户授予的是覆盖所有应用通知的系统级访问，不能只授权 QQ/微信，也不能只授权一个会话。**读取后按应用或来源过滤不是事前隔离**；如果未来使用这一权限，必须在没有私人账号、私人聊天数据和真实通知的独立 Windows 测试用户/虚拟机中验证，并将系统仍会暴露其他测试/系统通知这一事实写入方案。

旧本机注册历史对两平台都只证明未打包普通宿主的失败：`UNPACKAGED_HOST_FAILED_0x80070490`。这不是平台级结论，不能写成“QQ 通知不支持”或“微信通知不支持”；两平台的 `platformRegistration`、`platformCallback`、`visibilityCoverage` 和 `realAccess` 均为 `NOT_TESTED`。

### 分别尚缺的证据

**QQ：**

- 在有独立包身份、正确清单能力、系统授权且已安装的隔离环境中，`NotificationChanged +=` 的成功返回；目前只有未打包失败历史。
- 注册成功后的真实回调、事件负载、线程/消息循环、重复/更新/解除/停止后迟到回调与释放行为。
- QQ 个人客户端向系统通知中心实际投递私聊与普通群通知的证据；通知是否可见、延迟、重复、摘要缺口及覆盖时段全部未测。
- 客户端前台、最小化、后台、静音、专注助手、隐藏、折叠、退出、重启、批量合并下的实际通知是否存在、何时出现、内容是否足够。
- 通知应用身份、会话/发送者身份、平台消息 ID 能否从系统元数据取得，以及历史完整性；当前均无证据。
- QQ 官方机器人事件属于机器人所在的群/机器人会话，不是老师的个人 QQ 既有私聊或普通群历史，不能替代上面的个人客户端证据。

**微信：**

- 同样缺少隔离包身份下的真实注册、回调、权限撤回、停止/释放和重启实测；目前只有合成状态。
- 微信个人客户端向系统通知中心实际投递私聊与普通群通知的证据；没有任何真实通知样本。
- 客户端前台、最小化、后台、静音、专注助手、隐藏、折叠、退出、重启与批量合并下的实际行为全部未测。
- 系统通知的应用身份、会话/发送者身份、平台消息 ID、消息内容覆盖和历史完整性全部未确认。
- 官方机器人只声明机器人直聊，不是个人既有私聊或个人群；开源 UIA 路径属于界面读取/置前路线，不是 Windows 通知证据。两者均不能填入个人客户端投递的空白。
- 第九轮只在自建普通 WinForms 控件上得到“回调是变化信号、快照漏隐藏到达”；这不是微信通知实测，不能外推。

## 未来独立 Windows 环境的最小验证顺序

### 进入条件（本轮均未获授权、未执行）

- 使用独立 Windows 测试用户或专用虚拟机，**无私人 QQ/微信账号、无私人聊天数据、无真实通知**；只使用专用测试账号与合成通知源。日常机的原生提醒保持原样，不关闭、不清空、不改变权限。
- 由 A 与用户逐项明确批准：隔离环境、测试包身份与测试证书、签名/信任/安装、通知系统权限及撤销、注册探针、合成通知源、若需要的测试账号与网络。**本轮 D 线没有现场、安装、签名、注册、权限或账号授权**，下列步骤只是未来条件。
- 先保留本轮离线入口作为静态预检和状态机回归；任何静态通过都只能当作进入隔离实验的门槛，不能当作运行时结果。

### 顺序（前一项不通过就停在当前项）

1. **环境隔离与基线。** 建好无私人账号/数据/通知的专用测试用户或虚拟机，记录 OS 构建、宿主类型、时间与测试边界；确认日常机不被改动。系统通知权限将覆盖该环境的全部应用通知，这一点先写入方案和知情同意，不以程序过滤声称为事前隔离。
2. **测试包身份与清单。** 用专用测试发布者和测试身份，清单声明 `uap3:userNotificationListener`、`runFullTrust`、`unvirtualizedResources`、`TargetDeviceFamily`、`Application/Executable` 和 `uap10:AllowExternalContent=true`；测试证书只在隔离环境生成。签名、信任、安装各自作为单独授权动作；不可把旧未打包宿主直接当作验证对象。可先用本轮静态入口核对清单字段，但它不是完整 Appx 架构验证。
3. **包上下文身份确认。** 仅以已安装的包上下文启动测试组件，记录实际包身份非 `NONE`、安装/清单被隔离系统接受。若包身份缺失或安装失败，记录阶段与错误并停止，不继续访问通知。此时仍不读任何通知内容。
4. **系统授权。** 由用户在隔离环境设置中给测试应用开启通知访问，测试程序不自行提权、不绕过申请 UI 线程约束；记录 `GetAccessStatus` 的真实结果。非 `Allowed` 就停止。权限仍覆盖所有应用，隔离环境内也可能出现系统/测试应用通知，因此授权前应确保其中没有私人数据。若中途撤权，立即停止并记缺口，不把随后空列表当“没有消息”。
5. **包上下文注册探针。** 只有前一步通过，才运行经批准的注册/释放探针，记录 `NotificationChanged += handler` 是否成功、HRESULT、阶段、线程单元/宿主的系统版本。旧失败为 `0x80070490`；若新环境仍在注册语句失败，保留单次有界结果并停止，不无限重试、不把失败外推为所有 Windows 程序都不支持。旧探针和旧注册路径不因本轮检查而自动重试。
6. **合成通知源与回调生命周期。** 仅在注册成功后，在隔离环境内用自建合成通知源产生无私人内容的测试 Toast，只记事件计数、阶段、状态、时延和错误类别，不记真实正文。先验证可见到达和最小元数据；再分别覆盖来源过滤（本测试应用与另一明确其他应用）、未知来源、隐藏/折叠/摘要、无回调/重复/更新/解除、停止后迟到回调、撤权、退出、重启与恢复。不可见或折叠项只记缺口，不补造新消息；回调数量不是消息数量。回调负载若不含会话/平台消息 ID，不得在后续映射成“确认的新个人消息”。
7. **后台接收单独验证。** 第 6 步只证明已注册监听器在运行时的回调；要声称后台接收，还需另获批准验证进程/后台任务在窗口关闭、最小化、锁屏或重启后的存活、唤醒、权限与恢复。`UserNotificationChangedTrigger` 等在既有记录中只是文档提及，旧探针未实现，本轮也不实现；不能把它列为已可后台接收，更不能由前台监听器外推。
8. **平台投递（更后一层，需另行批准）。** 只有注册、回调、合成通知和可见性门槛都有真实只读证据，才考虑在同一个隔离环境里用专用 QQ/微信测试账号发送唯一合成短句。QQ、微信分别独立测试，一次只做一个平台、一个私聊或普通群，并先后覆盖前台、最小化、后台、静音/专注助手、折叠、退出/重启与批量；只留计数、状态、时延和缺口。任何私人数据、非目标通知内容、账号异常、授权撤销或用户暂停都立即停止。该层不等于正式接入或个人会话自动采集，不在本轮执行。

### 停止条件

- 测试环境无法保证无私人账号/数据/真实通知，或无法事前限定范围；停止，不做现场预演。
- 包身份/安装/清单被系统拒绝，或用户未授权、权限被撤回；停止，保留阶段和错误类别，不绕过。
- `NotificationChanged +=` 失败或出现非预期 HRESULT，注册后没有有界证据；保留一次明确失败，不无条件重试。
- 出现来源/身份/显示状态不明、通知不可见或折叠，记录为缺口；不能当作新消息，继续监听也只等待后续可确认事件。
- 看到任何非测试/私人内容、非预期应用通知或无法解释的数据流；立即停止，不保存正文，不扩大访问。
- 用户要求停止、状态开关不再为 RUNNING、权限发生变化或日常环境风险上升；立即停止并清理。

### 清理与释放

1. 先执行并记录 `NotificationChanged -= handler`；确认移除、停止定时器/后台任务/回调处理，再退出探针，保留无迟到回调的计数窗口。若无法退订或仍有回调，保持停止状态并报告，不继续读取。
2. 由有权限的用户在隔离环境撤销测试应用的通知访问，并卸载测试包，移除仅在隔离环境使用的测试证书信任、包注册、后台任务和测试账号（若为此创建）。
3. 删除仅属于测试的临时日志和文件；不调用 `ClearNotifications`，不清空或改动日常机、隔离环境中原有的真实/用户通知与原生提醒设置。优先丢弃整个隔离 VM 或恢复干净快照，只带走脱敏计数和状态。
4. 核对无监听器进程/句柄、无已注册测试包/后台任务、无测试证书信任、无残留通知权限、无临时文件或服务；确认日常机未被改动后才释放环境。若未来曾做过系统级权限操作，清理必须覆盖该权限本身。

## 证据等级、限制与下一步

- **已证历史：** 旧未打包宿主在 `GetAccessStatus=Allowed` 后注册失败于 `NotificationChanged +=`（`0x80070490`），未进入监听窗口、未读取通知；旧宿主无包身份。仅适用于旧实验条件。
- **既有文档/记录：** `uap3:userNotificationListener` 清单能力、包身份/`runFullTrust`/外部位置条件、`GetAccessStatus`/撤销后静默失败、UI 线程要求和后台触发器的文档提及。本轮未做新的开源调研或实测。
- **离线规则：** 9 个自制清单的静态检查和 20 个合成状态机的逐例策略；入口实际运行通过，但只证明给定输入下的规则与预期一致。
- **合成状态：** 授权拒绝/撤回、注册失败、隐藏/折叠、来源不明、停止后回调等只在本线合成表内成立，不代表 Windows 行为。
- **未测：** 真实包身份、真实授权、注册成功、回调、通知可见性、撤权/重启/后台接收、真实 QQ/微信个人客户端投递和会话身份全部未测；`realNotificationApiCalled=false`、`realAccess=NOT_TESTED`。

**当前阻塞结论：** 既有失败没有新增条件，不能重试或改写为成功；离线检查不足以开启真实通知路线。当前最窄的下一步是等待用户/A 对独立隔离环境及其中包身份、注册探针和系统授权分别作出明确许可，先取得“注册失败还是成功、在哪个阶段”的真实证据，再谈合成通知、后台接收和平台投递。未获这些条件前，保留原生提醒，不启动客户端、不注册监听器、不轮询聊天窗口，也不把机器人或自建控件结果当作个人会话成功。

## 复现

在仓库根目录用 PowerShell 7.2+（本机为便携 7.7.1）：

```powershell
& ./tools/p0/notification-r10/Test-Notification.ps1
```

无参数时退出 0、仅打印一行 `NOTIFY_R10_OK ...`，写入本次新建的 `target-round10/D/runs/run-NNN/`；带任意参数退出 2，失败退出 1 且不打印成功行。产物为该目录下的 `manifest-results.tsv`、`offline-results.tsv`、`capability-gaps.tsv`、`evidence-boundaries.tsv` 和 `summary.txt`；每次运行新建目录，不覆盖、不清空旧结果。

参考：[通知第六轮](notification-r6.md)、[控件第九轮](im-r9.md)、[第十轮 D 线最终记录](../agents/round10/agent-d/REPORT.md)、[离线工具说明](../../tools/p0/notification-r10/README.md)。
