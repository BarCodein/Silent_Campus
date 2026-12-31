# D 线 · 第十轮 Windows 通知前置离线检查

这是第十轮 DPSK D 的独立 P0 入口，不接入 `app`、插件、POM、公共接口或正式构建。它只读取本线自建的清单、合成状态和证据表，**不调用真实通知 API、包身份 API 或客户端**，不能把结果当作 Windows 运行时注册、回调或真实 QQ/微信投递成功。

## 运行

在仓库根目录使用 PowerShell 7.2+：

```powershell
& ./tools/p0/notification-r10/Test-Notification.ps1
```

入口不接受参数。成功时仅输出一行 `NOTIFY_R10_OK ...`，退出 0；带参数时输出 `NOTIFY_R10_REFUSED reason=NO_ARGUMENTS_ACCEPTED` 并退出 2；检查失败时向标准错误输出 `NOTIFY_R10_FAILED reason=...` 并退出 1，不打印成功行。

一次成功输出（`run` 为本次新建目录）：

```text
NOTIFY_R10_OK manifests=9 capableManifests=1 cases=20 casesPassed=20 continueCases=6 stopCases=14 contentAccesses=2 visibleNotifications=2 callbacksDelivered=8 callbacksAccepted=6 lateCallbacksIgnored=2 newMessages=0 gaps=6 platforms=2 evidenceClaims=27 realNotificationApiCalled=false realAccess=NOT_TESTED run=runs/run-NNN
```

## 输入

全部输入都在本目录内，为人工编写的合成材料；预期文件与计算输入分开保存，由入口逐字段比较。

| 路径 | 作用 |
| --- | --- |
| `manifests/expected.tsv` | 9 个清单的独立能力/原因预期。 |
| `manifests/capable-sparse.appxmanifest` | 一个包含身份、正确命名空间的 `uap3:userNotificationListener`、`runFullTrust`、`unvirtualizedResources`、目标设备族、应用可执行文件和 `uap10:AllowExternalContent=true` 的静态正例。 |
| `manifests/missing-*.appxmanifest`、`wrong-namespace-listener.appxmanifest`、`unpackaged.manifest` | 缺身份、缺能力、错误命名空间、缺 `runFullTrust`、缺目标设备族、缺应用、缺外部位置内容声明、未打包程序集清单的静态反例。 |
| `states/synthetic-states.tsv` | 8 列合成状态：用例、清单、初始/后续授权、注册结果、是否在回调前停止、是否交付回调、来源、可见性。 |
| `states/expected.tsv` | 20 个用例的独立预期：阶段、结果、是否可继续、停止/条目原因及各计数。 |
| `platforms.tsv` | QQ 与微信分别列出的来源、条件、权限范围、历史注册、后台接收、不可确认点和缺失证据。 |
| `evidence-boundaries.tsv` | 旧记录、文档、静态规则、合成状态、待隔离实测和未测项的边界表。 |

## 检查顺序与语义

清单检查按以下先后顺序给出首个阻断原因：格式 → 包身份 → 监听能力（缺失或错误命名空间）→ `runFullTrust` → `TargetDeviceFamily` → `Application/Executable` → `uap10:AllowExternalContent=true`。全部满足只记为 `CAPABLE_SPARSE_STATIC_ONLY`，不表示系统接受清单、已打包、已安装或已授权。

合成状态按以下顺序检查，前面不通过就停止，不再执行后续阶段：

1. 清单静态阻断；
2. 初始授权为 `Denied`/`Unspecified`/`Revoked`；
3. 注册失败或未尝试；
4. 注册后授权被撤回；
5. 回调前已停止监听；
6. 活动监听器收到回调后，先按来源过滤；
7. 已知来源的通知再按可见性处理。

`other-app-source` 是明确的其他应用来源，忽略但不记缺口；`unknown-source` 是来源不明，忽略并记一个缺口。`hidden-notification` 与 `folded-summary` 不读取内容、不产生新消息、各记一个缺口，但监听器可继续运行。`visible-qq`/`visible-weixin` 在合成模型中允许一次可见元数据读取，因缺少会话与平台消息标识仍为 `newMessages=0`。任何用例都不会把通知次数、不可见内容、折叠摘要或来源不明项补造成新消息。

这里的 `gaps` 是生命周期、来源或可见性不确定单元的计数，**不是漏掉的消息条数**；`newMessages` 恒为 0。`callbacksAccepted` 只表示回调被活动监听器接收并进入后续策略判断，不表示它被承认为个人新消息。`contentAccesses` 和 `visibleNotifications` 只统计合成模型中的可见元数据访问，没有访问真实通知。

## 输出与保护

每次运行只在 `target-round10/D/runs/` 下创建新的 `run-NNN/`，不删除、清空或覆盖已有运行；同一运行目录内也使用只新建文件的写入方式。若已有 `run-001`，下一次为 `run-002`。

| 文件 | 内容 |
| --- | --- |
| `manifest-results.tsv` | 每个清单的解析标志、计算能力/原因、独立预期和 `match`。 |
| `offline-results.tsv` | 每个合成用例的计算结果和与独立预期的 `match`。 |
| `capability-gaps.tsv` | QQ/微信各自的通知能力缺口表。 |
| `evidence-boundaries.tsv` | 本次复核的证据边界表副本。 |
| `summary.txt` | 成功统计行；只有一个数据行，不含表头。 |

任一只制作清单的预期不匹配、任一案例的预期不匹配、计数断言不成立、输入列或枚举非法、来源平台被过报或输出路径越界，入口都会失败。输出始终是脱敏状态、计数和规则，不含账号、窗口、真实通知或正文。

## 限制

- 仅静态解析自定义 XML 条件，不是完整 Appx 架构验证；没有签名、安装、注册包或调用真实 API。
- 当前逐项阻断链没有为 `unvirtualizedResources` 单独设置缺失清单或独立原因；正例清单包含该声明，但本入口不声称覆盖稀疏包的全部要求。
- 仅验证给定合成输入下的 fail-closed 规则；不能证明真实进程有包身份、系统授权状态、`NotificationChanged +=` 成功、回调送达、隐藏/折叠时的系统行为、撤权后的返回值或后台常驻。
- 权限是系统级、覆盖所有应用的范围；读取后按应用/来源过滤不能冒充事前单会话隔离。
- 真实 QQ/微信投递、普通群/私聊覆盖和后台接收均为 `NOT_TESTED`。机器人来源不属于个人客户端通知。

完整研究记录与未来隔离验证/清理顺序见 [notification-r10.md](../../../docs/research/notification-r10.md)，本线交付见 [REPORT](../../../docs/agents/round10/agent-d/REPORT.md)。
