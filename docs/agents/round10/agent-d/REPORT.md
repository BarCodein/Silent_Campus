# D · 第十轮交付记录

- STARTED　2026-12-31 13:47:21 北京时间；`docs/agents/round10/README.md` 为 `STATE=RUNNING`，HEAD 与 BASE 均为 `3592803ba01a6a6017f8444ffbd23af460355d5d`；`Lane.ps1 -Lane D -Mode Begin` 返回 `changes=0 files=0 sha256=E3B0C44298FC1C149AFBF4C8996FB92427AE41E4649B934CA495991B7852B855`。范围仅 `tools/p0/notification-r10/`、`docs/research/notification-r10.md` 与本 REPORT，产物仅写 `target-round10/D/` 下每次新建的运行目录。授权与边界：只使用既有通知/控件记录、线内自建 `appxmanifest`/合成状态与离线检查；不调用真实通知 API，不访问 QQ、微信、客户端、个人账号、聊天库、桌面窗口、系统通知、凭据或私有目录；不注册、安装、签名、修改权限、启动第三方程序、联网或调用外部模型；不做开源调研，不派子任务，不切分支、暂存、提交或推送。既有回放 0x80070490 仅作历史证据引用，不重试注册。

- READY（离线交付完成；真实通知现场路线 BLOCKED，无新条件）　2026-12-31 13:56:29 北京时间；从 STARTED 起约 9 分 08 秒，有效工作约 9 分 08 秒，等待 0。实际验证结束时 HEAD 仍为 `3592803ba01a6a6017f8444ffbd23af460355d5d`，开关仍为 `STATE=RUNNING`。

## 结论与证据边界

**真实通知路线保持阻塞。** 旧实验的已证事实只到：旧未打包普通进程在 `GetAccessStatus=Allowed` 后执行 `listener.NotificationChanged += handler` 时抛 HRESULT `0x80070490`；两次约 12 秒尝试都在注册语句失败，未进入监听窗口，未取通知对象、ID、应用或正文。不能记成“收到 0 条通知”。“缺少包身份/清单能力”是高置信度主因假设，不是已证根因；当前没有新条件，不重试旧注册，不启动 QQ/微信，不轮询聊天窗口。

离线完成的检查只证明静态清单门槛与合成状态机的 fail-closed 规则，不能证明真实包身份、系统接受清单、授权、注册、回调、可见性或 QQ/微信投递。静态检查 ≠ 运行时成功；合成通知 ≠ Windows 实际通知；自建控件回调 ≠ 系统通知回调；机器人收件 ≠ 个人会话。证据等级分层为：`PROVEN_LOCAL_HISTORY`（旧失败阶段与旧宿主无身份）、`EXISTING_DOCUMENTED`（第六轮转述的清单/授权/线程文档与后台触发器提及）、`HIGH_CONFIDENCE_HYPOTHESIS`（缺包身份/能力为旧失败主因）、`OFFLINE_STATIC_RULE`（自制清单静态拒绝）、`SYNTHETIC_FAIL_CLOSED`（20 个合成状态）、`NEEDS_ISOLATED_TEST`（真实注册/回调/可见性等）和 `NOT_TESTED`（QQ/微信真实投递等）。

## 授权、改动范围与资源

- 仅写本线三处：`tools/p0/notification-r10/`（16 个文件：`Test-Notification.ps1`、`README.md`、`platforms.tsv`、`evidence-boundaries.tsv`、`manifests/` 10 个、`states/` 2 个）、`docs/research/notification-r10.md`（1 个封版文件）和本 REPORT。未改 `app`、插件、POM、公共接口、共享工具、其他线文件、往轮目录；其他线既有工作树修改保持原样。
- 未注册/取消通知监听器，未调用真实通知、包身份、注册表、网络或客户端 API，未启动外部程序、未签名/安装/授权、未访问真实账号/聊天库/窗口/系统通知/凭据/私有目录，未调用外部模型或派子任务，未切分支、暂存、提交或推送。没有需要释放的真实权限、安装包、监听器或后台进程；脚本只读写本地文件。
- 入口无参数时退出 0；带任意参数真实退出 2，输出 `NOTIFY_R10_REFUSED reason=NO_ARGUMENTS_ACCEPTED`；失败路径退出 1 且不打印成功行。参数校验在首次验证中执行。

## 验证命令与结果

在仓库根目录使用 PowerShell 7.7.1（`& "$env:TEMP\QuietCampus-PS7-7.7.1\pwsh.exe" -NoLogo -NoProfile -File ...`）：

1. 最终验证前 Seal：`R10 lane=D mode=Seal state=RUNNING head=3592803ba01a6a6017f8444ffbd23af460355d5d changes=17 files=17 sha256=935304BC4370D3ED4F3962CD140171C9A430A1F2F02A3C69E5E5B4547AA6AD20`，退出 0。
2. 最终完整默认入口：`& ./tools/p0/notification-r10/Test-Notification.ps1`，退出 0，耗时 1.122 秒，输出并在新目录写入：

```text
NOTIFY_R10_OK manifests=9 capableManifests=1 cases=20 casesPassed=20 continueCases=6 stopCases=14 contentAccesses=2 visibleNotifications=2 callbacksDelivered=8 callbacksAccepted=6 lateCallbacksIgnored=2 newMessages=0 gaps=6 platforms=2 evidenceClaims=27 realNotificationApiCalled=false realAccess=NOT_TESTED run=runs/run-002
```

3. 最终验证后 Seal：与验证前完全同一行、同一 `sha256=935304BC4370D3ED4F3962CD140171C9A430A1F2F02A3C69E5E5B4547AA6AD20`（changes=17 files=17），退出 0；随后 `Lane.ps1 -Lane D -Mode Verify -Expected 935304BC4370D3ED4F3962CD140171C9A430A1F2F02A3C69E5E5B4547AA6AD20` 退出 0。两次摘要一致。
4. 文件保护：最终运行前已有 `target-round10/D` 下 5 个文件（首次预跑 `runs/run-001`）；运行后这 5 个文件的 SHA-256 与修改时间全部未变（changed=0）。17 个封版源文件在最终运行前后哈希与修改时间也未变。每次只新建独立运行目录，脚本无删除、清空或覆盖既有产物的动作。
5. 卫生：17 个封版文件 UTF-8 无 BOM、无非法 UTF-8、无行尾空白；`git status --short` 中本线只有 `tools/p0/notification-r10/`、`docs/research/notification-r10.md` 和本报告，其他线既有改动原样保留。REPORT 不参与 Seal 指纹。

## 离线检查结果

默认入口读取线内自建材料并将结果写入每次新建的 `target-round10/D/runs/run-NNN/`：

- **清单：** 9 个清单全部与 `manifests/expected.tsv` 匹配，1 个通过静态门槛并只标为 `CAPABLE_SPARSE_STATIC_ONLY`；其余 8 个按缺包身份、缺监听能力、错误命名空间、缺 `runFullTrust`、缺目标设备族、缺可执行应用、缺外部位置内容声明分别拒绝。解析不是完整 Appx 架构验证，未为 `unvirtualizedResources` 单独设置缺失清单分支。
- **状态机：** 20 个合成用例全部与 `states/expected.tsv` 匹配；6 个可继续等待后续监听、14 个停止。缺身份、错能力、用户拒绝/未指定、注册失败、撤权后迟到回调与静默空结果、停止后迟到回调、隐藏、折叠、未知来源、明确其他来源均按阶段给出 `canContinue` 和停止/条目原因。
- **不补造消息：** `contentAccesses=2`、`visibleNotifications=2`、`callbacksDelivered=8`、`callbacksAccepted=6`、`lateCallbacksIgnored=2`、`newMessages=0`、`gaps=6`。只有合成的可见 QQ/WEIXIN 元数据被读取一次；隐藏、折叠、未知来源无内容读取且各记缺口；迟到回调不计入接受或内容。`gaps` 是不确定单元数，不是漏报消息数。所有用例 `newMessages=0`。
- **入口自验：** 独立预期与计算输入分开保存，逐字段比较；计数断言、清单/案例数量、输入枚举、平台过报和输出路径均受校验。成功行固定统计已核对：`manifests=9 capableManifests=1 cases=20 casesPassed=20 continueCases=6 stopCases=14 contentAccesses=2 visibleNotifications=2 callbacksDelivered=8 callbacksAccepted=6 lateCallbacksIgnored=2 newMessages=0 gaps=6 platforms=2 evidenceClaims=27 realNotificationApiCalled=false realAccess=NOT_TESTED`。

## 通知能力缺口（QQ 与微信分列）

| 平台 | 来源 | 前置条件 | 是否可后台接收 | 不可确认点 |
| --- | --- | --- | --- | --- |
| QQ | QQ 个人客户端产生的 Windows Toast；不是 QQ 官方/开放平台机器人收件 | 独立包身份、`uap3:userNotificationListener`、`runFullTrust`、`unvirtualizedResources`、目标设备族、应用可执行文件、`AllowExternalContent`、系统级用户授权、包上下文注册、客户端实际投递可见通知 | `UNKNOWN_NOT_TESTED` | 真实包上下文注册/回调、QQ 个人私聊与普通群投递、前后台/最小化、静音/专注助手、隐藏/折叠/摘要、退出/重启/批量合并、通知/会话/平台消息 ID、历史完整性 |
| WEIXIN | 微信个人客户端产生的 Windows Toast；不是微信官方机器人或插件直聊 | 同上 | `UNKNOWN_NOT_TESTED` | 真实包上下文注册/回调、微信个人私聊与普通群投递、前后台/最小化、静音/专注助手、隐藏/折叠/摘要、退出/重启/批量合并、通知/会话/平台消息 ID、历史完整性 |

两平台权限范围均为 `ALL_APPLICATIONS_SYSTEM_WIDE`，是系统级、覆盖所有应用通知的权限，不能事前限定为单个应用或单个会话；**读取后按来源过滤不能冒充事前隔离**。旧历史只记为未打包宿主失败 `UNPACKAGED_HOST_FAILED_0x80070490`，不是平台级失败；两平台 `platformRegistration`、`platformCallback`、`visibilityCoverage`、`realAccess` 均为 `NOT_TESTED`，`backgroundReceive` 均为 `UNKNOWN_NOT_TESTED`。完整缺口、证据和逐平台尚缺证据见研究记录。

## 未测项、阻塞与最小下一步

- 未测：真实包身份和清单被系统接受、系统级用户授权与撤销、`NotificationChanged +=` 成功/失败的新运行、回调送达与负载、通知中心可见性/隐藏/折叠/静音/专注助手/重启、后台常驻与 `UserNotificationChangedTrigger`、应用身份/会话/平台消息 ID、QQ 与微信真实个人客户端投递、历史完整性和正式接入。`realNotificationApiCalled=false`、`realAccess=NOT_TESTED`。
- 阻塞：没有独立、无私人账号/私人通知的 Windows 环境；没有测试包身份、签名/安装、系统通知授权或真实注册条件的新许可。用户当前没有独立 Windows 环境，本轮不申请在日常机预演。没有新条件，保留原生提醒并停止现场路线，不重试注册、不做新的聊天窗口轮询。
- 最小下一步（未来另行批准，不在本轮执行）：在独立 Windows 测试用户/VM 中先确认无私人数据，再生成专用测试包身份与清单，经用户逐项授权签名/信任/安装和系统授权，先取得包上下文注册探针的明确成功或带阶段/HRESULT 的失败证据。只有注册成功后再用隔离环境合成通知源验证回调、隐藏/折叠、撤权、停止后迟到回调和重启；后台接收、QQ/微信平台投递各自再需新证据与新批准。清理必须先退订/停止探针，再由用户撤销测试权限、卸载测试包、移除隔离环境测试证书和临时文件，不调用 `ClearNotifications`、不动日常机原生提醒；具体最小顺序与清理见研究记录。

## 产物索引与停写

最终脱敏检查摘要为本次新建的 **`target-round10/D/runs/run-002/`**：

- `target-round10/D/runs/run-002/summary.txt`（固定成功统计行；权威交付摘要）
- `target-round10/D/runs/run-002/manifest-results.tsv`（9 行清单结果与 `match`）
- `target-round10/D/runs/run-002/offline-results.tsv`（20 个合成用例、字段与 `match`）
- `target-round10/D/runs/run-002/capability-gaps.tsv`（QQ/WEIXIN 分列缺口）
- `target-round10/D/runs/run-002/evidence-boundaries.tsv`（27 条证据边界）

开发期首次离线预跑保留在 `target-round10/D/runs/run-001/`，不覆盖、不清理，也不作为最终摘要；最终报告和交付以 `run-002` 为准。说明与复现入口见 [`tools/p0/notification-r10/README.md`](../../../../tools/p0/notification-r10/README.md) 和 [`docs/research/notification-r10.md`](../../../research/notification-r10.md)。无现场权限或资源需要释放；所有写入在本报告完成后停止，停写时间为 **2026-12-31 13:56:29 北京时间**，交付后只进行只读复核。
