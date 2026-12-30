# 个人 QQ 与微信消息获取 · 第三轮 P0

**结论（2026-12-30）**　对老师发给**个人 QQ/微信账号**的私聊、现有普通群消息，两平台都没有可交给 QuietCampus 的官方个人读取接口。首选只保留原生提醒；Windows 通知预览是唯一值得在单独授权后继续验证的低侵入候选，但此前[回调注册失败](messaging-p0.md#第二轮事件注册实测)，不能当成已可用来源。官方机器人只覆盖“用户与机器人”或“机器人所在群”的机器人来源：QQ 新增的群全量模式可接收机器人所在群的全部消息，但仍是机器人来源，不是个人账号既有会话。本轮没有打开 QQ/微信、读取系统通知或私人窗口、申请权限、读取凭据或聊天库、注入客户端、拦截通信、调用付费服务或运行未经审查的项目。

机器可复现结论：`IM_SYNTHETIC_OK qq=71 weixin=70`；本机自建控件实验退出码 0。机器报告由脚本生成，`realAccess=NOT_TESTED`。

## D1 路线对比

### 先区分三种“消息”

1. **个人账号会话**：老师发给用户本人 QQ/微信的私聊，或用户本人已加入的普通群消息。
2. **官方机器人会话**：用户与机器人单聊、群成员 @机器人，以及 QQ 本轮确认的机器人“接收所有消息”模式。即使 QQ 全量模式能见普通群消息，身份仍是 `bot`、`group_openid` 和 `member_openid`，不等于个人账号登录态。
3. **本机旁观数据**：系统通知预览、客户端公开给 UIA 的控件文本、用户手动导出的文件。它们可能包含个人会话，但没有平台消息 ID、历史完整性或稳定的会话身份。

### QQ

**官方接口：只有机器人身份，不是个人账号接口。** QQ 机器人官方文档当前列出：

- `GROUP_AT_MESSAGE_CREATE` 在用户“@机器人”时触发，字段含消息 `id`、`group_openid`、发送者 `member_openid`、正文、时间、附件等；官方注明相同消息 `id` 可能重复推送，应结合 `msg_seq` 去重。
- `GROUP_MESSAGE_CREATE` 是**本轮需更新的发现**：机器人开启“接收所有消息”功能后，群内每条消息（不限于 @）推送该事件，字段与群 @ 事件一致。这证明机器人所在群可以拿到普通群消息，前提仍是机器人已入群并开启该功能；机器人资格、管理规则和限额未核验。
- `C2C_MESSAGE_CREATE` 是“用户给机器人发送单聊消息”，只覆盖用户与机器人，不覆盖老师发给个人 QQ 的私聊。官方注明同一 `msg_id` 可能重复推送，应结合 `message_scene.ext` 的 `msg_idx` 去重。
- 官方 API 索引中未见读取个人账号既有会话、任选个人历史或群历史的接口。机器人事件流不能证明历史补拉。文档页末更新时间为 2026-12-25，索引为 2026-12-18。

**Windows 通知预览：最接近个人会话的旁观路径，仍未验证。** [微软通知监听说明](https://learn.microsoft.com/en-us/windows/apps/develop/notifications/app-notifications/notification-listener)要求应用声明 `User Notification Listener` 能力并取得用户授权；调用者可读到应用信息、通知创建时间、通知 ID 和 Toast 文本元素，但公开对象没有会话 ID、发送者身份或 QQ 消息 ID。拿到通知后才能按应用过滤，授权范围可能是全部应用的通知。访问被撤销时查询可能返回空列表，必须先查访问状态。此前本机在正常用户环境确认 `Allowed`，但注册 `NotificationChanged` 返回 `0x80070490`；本轮未重复调用、未读取任何通知。QQ 自绘弹窗是否进入通知中心、个人私聊/普通群是否实际投递、折叠/静音/退出时的行为均为 **UNKNOWN**。

**客户端 UI Automation：有活跃实现，但只能作为待验方案。** 见下方候选表。UIA 依赖 QQ 界面把文字暴露为可访问属性。本轮自建控件的独立实验表明：隐藏后消息子控件不可见，最小化时字段可读但 `IsOffscreen=True`，隐藏期间替换内容无法观察，重开后只有新窗口可达；控件 RuntimeId 也不是消息 ID。即使真实 QQ 能暴露部分控件，它仍只覆盖当前加载视图，不能证明收齐或历史补拉。

**官方导出/备份：人工动作，不是自动来源。** 腾讯客服 PC QQ 说明是在客户端“消息管理器”中选择联系人或分组后手动导出消息记录；搜索索引中的完整说明还区分可读文本/网页格式与可重新导入的加密 `.bak`。手机 QQ 的备份/迁移帮助明确“手机备份至电脑端的聊天记录目前仅支持恢复至手机，暂不支持直接导入电脑端查看”。本轮没有执行导出，也没有确认当前版本的格式稳定性、字段或是否包含完整历史；不应当作实时采集接口。

### 微信

**官方机器人：只声明直聊。** 腾讯维护的 `openclaw-weixin` 在提交 `2560efe620427de3c3ceb4a6a4487fe0bab58ea0` 为 3.1.0-beta（2026-12-29，MIT）。官方 `README.md` 描述扫码绑定、机器人接收/发送和本地凭据保存；`src/channel.ts` 的 `capabilities.chatTypes` 只有 `["direct"]`，没有群聊声明。历史更新机制、消息 ID 去重和游标恢复都针对机器人入站消息，不能推出能读取用户与老师的既有私聊或既有课程群。旧研究已看到消息结构可选 `group_id`，但字段存在不等于生产服务会向机器人投递任意群消息。

**Windows 通知预览：** 与 QQ 相同，受同一 Windows 能力、授权范围和回调阻塞；微信是否把普通群、个人私聊写入通知中心以及折叠/静音行为未实测。没有可见路径能把通知预览转成微信平台消息 ID 或会话标识。

**客户端 UI Automation：暂不采用。** [wxauto](https://github.com/cluic/wxauto) 的维护分支是 3.9.x 归档版本，仓库树没有测试目录；源码会调用 `ShowWindow`、`SetWindowPos`、`SwitchToThisWindow` 将窗口显示并置前，发送路径还使用键盘和剪贴板。读取新消息依赖窗口红点、当前加载列表和控件 RuntimeId，历史加载要靠滚轮。这些行为不能满足“后台只读、不打扰、完整历史”的要求。当前微信 4.x 未验证。本轮未安装、导入或运行它。

**官方备份/恢复：不能作为导出。** [腾讯客服帮助](https://cs.help.wechat.com/hc/zh-cn/articles/11917889397775)说明 Windows/Mac 微信可以把手机聊天记录备份到电脑，再还原到手机；没有官方通用明文导出接口的说明。旧研究也未发现可直接交给插件读取的稳定明文格式。备份数据的加密、解析或绕过授权不在本项目范围，且本轮禁止读取聊天库。

### 开源候选核对

| 候选 | 版本/许可与维护迹象 | 作者声明 | 源码与测试证据 | 他人运行反馈 | 本机实测与复用判断 |
| --- | --- | --- | --- | --- | --- |
| 腾讯 `openclaw-weixin` | `2560efe620427de3c3ceb4a6a4487fe0bab58ea0`，3.1.0-beta，2026-12-29；MIT | 官方微信机器人通道，扫码绑定，支持长轮询；自动保存凭据 | `src/channel.ts` 仅 `direct`；README 描述机器人入站恢复与 ID 去重；有 CI 声明但本轮未执行 | 未取得并采信独立运行反馈 | 未安装运行。只覆盖机器人直聊；不能证明个人会话。若以后做机器人，可依 MIT 评估复用，当前不进入正式工程 |
| `GEYUANwuqi/QuitBot` | `5e4349d040df0959b0d95a946207c232cbb5f92e`，2026-11-15；源码可见、非商业、禁止再分发自定义许可 | 基于官方 QQ 原生界面的 Windows UIA/Linux AT-SPI 服务；131 个动作，含发送、群管理和账号绑定 | `tests/test_history.py` 用合成控件树验证解析不发明 sender/direction/id、失败后恢复状态；`docs/capabilities.md` 明言消息查询来自客户端已加载视图、监听依赖 GUI 更新和加载，提交附带的 `docs/onebot11.md` 称监听依赖 GUI 轮询和后台界面刷新，尚无标准心跳/断线补发 | 未取得并采信独立运行反馈；仓库活跃不等于功能已在本机成立 | 未安装运行。需要登录真实 QQ，写能力广泛；不得按当前授权运行。许可禁止再利用代码，只能参考其“未知字段不填”和失败恢复做法 |
| `cluic/wxauto` | `05e5a52379c99f401dc512acfdd811b3d701da8b`，仓库推送 2026-04-13；归档包版本 39.2.1、兼容微信 3.9.X；Apache-2.0 | 用于 UIAutomation 技术交流，README 明确禁止生产使用；当前 README 指向 wxauto.org | 仓库树无测试目录；`wxauto.py` 的 `_show` 主动置前，`GetNextNewMessage` 依赖红点和当前列表，`elements.py` 用 RuntimeId 识别新消息 | 未取得并采信独立运行反馈 | 未安装运行。当前微信 4.x 不在其声明范围；输入、剪贴板和置前行为不符合本线约束，不推荐复用 |

### 关键维度

| 维度 | Windows 通知预览 | 官方机器人 | 客户端 UIA | 官方导出/备份 |
| --- | --- | --- | --- | --- |
| 个人私聊、普通群 | 仅在系统确实投递预览时可旁观；QQ/微信实际投递未验证 | QQ 仅机器人私聊/群；微信仅机器人直聊。均不等于个人既有会话 | 取决于客户端当前暴露的控件和加载范围 | 仅用户主动选择的手动快照 |
| 前台、最小化 | 由系统通知策略决定，不依赖窗口在前台；两客户端实际行为 UNKNOWN | 不依赖客户端是否在前台，但机器人服务和授权要可用；未实测 | 自建控件隐藏时子控件消失，最小化仍可读但 `IsOffscreen=True`；真实 QQ/微信未验证。wxauto 会强制置前 | 客户端需运行供人工操作 |
| 静音、折叠、客户端退出 | 静音或关闭通知可能无事件；折叠/汇总只有摘要；退出时不产生新事件。缺失不能推成“没有消息” | 无证据表明受客户端界面静音影响；客户端退出后机器人服务能否继续接收取决于部署，未实测 | 依赖当前已加载列表；关闭客户端即停止采集。折叠和虚拟列表可能漏项 | 退出后无实时性；人工执行 |
| 图片、文件 | 通常只能拿文字占位或摘要，拿不到原文件 | 事件可带附件 URL/元数据；本轮未下载、未验证取回 | 可能只显示占位控件；展开、打开或下载会产生额外副作用，本轮不做 | QQ 人工导出可能含部分媒体；微信备份用途是还原手机，不是插件读取 |
| 历史补拉 | 不支持；只能看系统当前保留的通知，范围未知 | QQ 文档只证明事件与机器人接口，未证明个人/任选群历史；微信机器人游标也不是个人历史 | 只覆盖已加载视图；滚轮加载需要操作界面，不是完整历史 | QQ 可手动导出选定历史但不自动；微信无通用明文导出 |
| 消息唯一标识 | 通知 ID + 创建时间可用于本机去重，不是平台消息 ID | 机器人 `id` 及其去重字段，范围限于机器人来源 | RuntimeId 是控件/窗口标识；替换正文不变，重开改变，不是消息 ID | 未发现可依赖的跨版本消息 ID 契约 |
| 撤销 | 未见可靠的撤回事件；不能从通知消失推断消息撤销 | 文档提供机器人消息撤回 API，未证明能收到他人撤回事件 | 可能只看到“撤回”系统文本；未实测 | 导出是时刻快照，不保证已包含后续撤销 |
| 授权成本 | 打包应用身份、清单能力、用户允许访问通知；范围偏大且撤销需复查 | QQ 机器人注册/入群/全量接收开关；微信机器人需扫码绑定授权（本版本 beta） | 无需 Windows 通知权限，但需要运行并读取客户端进程界面；可能打扰、违反平台条款风险 | 用户手动选择并导出；无 API 授权可替代 |

## D2 独立验证

### 纯内存合成入口

`tools/p0/personal-im/PersonalImCheck.java` 是默认包、JDK 21 语言级别、无第三方依赖。只有 `--synthetic` 可运行；无参数和其他参数均以退出码 2 拒绝且标准输出为空。成功只输出一行：

```text
IM_SYNTHETIC_OK qq=71 weixin=70
```

分别覆盖 QQ 与微信：权限拒绝/未决在读取正文前短路、非目标应用忽略、静音且无通知为覆盖缺口、私聊与普通群预览、通知重复、同通知原地更新、同 ID 再次出现、群静音仍有通知、折叠摘要、合并预览、只有标题、缺失形状、形状未知、缺少会话 ID、缺少事件 ID 两次不按正文合并、重名但不同会话、机器人直聊、QQ 群 @/全量模式、微信群机器人不声明、未验证群范围、类型不匹配，以及个人来源与机器人来源使用相同编号和文字时仍隔离。所有判定都不产生消息条数，也不声称覆盖完整；事件数与通过检查数只用于测试统计。

本轮还确认：`PersonalImCheck` 失败时不会打印成功行；不带参数时退出码 2。`Test-ImResearch.ps1 -Delivery` 实际生成 `tools/p0/personal-im/target-lane-report/verification.json`，内容为 `status=PASSED`、`realAccess=NOT_TESTED`、`qq=71`、`weixin=70`，基线为 `db1baade46f833ff3f61c5917644cc8d84dd0021`。本机只装了 JDK 25，因此以 JDK 25 加 `--release 21` 编译运行；源码和测试脚本按 21 语言级别处理。系统 PATH 中没有 PowerShell 7，本轮使用官方发布的便携 PowerShell 7.7.1 并核验了发布页 SHA-256 后执行，未安装到系统。

### 自建控件的跨进程 UIA 生命周期实验

`tools/p0/personal-im/UiaLifecycleFixture.cs` 启动自己编译的两个子进程：子进程只创建合成 WinForms 控件，父进程用 `AutomationElement.FromHandle` 查询子进程句柄，并校验窗口所属 PID 与 UIA 提供的 `ProcessId`。不枚举桌面、不访问 QQ/微信/系统通知/剪贴板/网络。实际输出：

```text
target_process_verified=True
visible_fields body=True sender=True timestamp=True automation_id=True runtime_id=True body_pattern=TextPattern name_is_body=False offscreen=False
hidden_fields body=False sender=False timestamp=False window_shell_accessible=True
hidden_replacement latest_observable=False intermediate_observable=False
shown_after_hidden body=True sender=True timestamp=True intermediate_absent=True runtime_id_stable=True
minimized_fields body=True sender=True timestamp=True offscreen=True
reopened_fields new_process=True old_handle_unavailable=True body=True sender=True timestamp=True runtime_id_changed=True
```

这超出旧研究同进程文本框实验的部分：

- 消息正文位于只读多行 TextBox 时，UIA Name 取自相邻标签文本，**不是正文**；正文要从 `TextPattern` 读取。真实客户端若只暴露 Name 或自绘文字，不能假定正文可读。
- `Form.Hide()` 后，窗口外壳还在 UIA 树里，但消息子控件消失，发送者、正文和时间全部不可读；隐藏期间发生的两次替换都不可观察，重新显示时只读到最后一版。说明后台隐藏时轮询不仅不能读新消息，也无法恢复隐藏期间的中间版本。
- 最小化状态下，这套测试控件仍可读，但 `IsOffscreen=True`；这是控件可访问性结果，不代表真实 QQ/微信或屏幕可见。
- 销毁并由新进程重新打开后，旧句柄不可用；必须重新取句柄，新控件的 RuntimeId 已改变。RuntimeId 只能用于当前控件的技术定位，不能充作平台消息 ID。

该实验只证明“自建标准 WinForms 控件在 Windows 11 本机 UIA 环境中的行为”，不能证明真实 QQ/微信的控件树、最小化行为、权限或跨版本稳定性。没有从这次输出推断任何客户端能力已经可用。

## D3 决策交接

### 推荐、备选与暂缓

| 平台 | 当前推荐 | 备选 | 暂缓及理由 |
| --- | --- | --- | --- |
| QQ | **保留原生提醒，不做个人会话自动采集** | 如在允许测试的真实会话上继续，只把 Windows 通知预览作为只读辅助候选，并明确“仅预览、可能缺失”；机器人只单独标记为机器人来源，其中群全量模式需机器人入群并开启“接收所有消息” | 暂缓自动捕获和任何 `PullInput` 历史实现。官方机器人不能读个人既有会话；Windows 监听此前注册失败且没有会话/消息身份；UIA 依赖可见加载视图、许可不适合再利用，且会打扰客户端 |
| 微信 | **保留原生提醒，不做个人会话自动采集** | 机器人直聊仅用于用户与已绑定机器人的补充对话；以后若授权可再验 Windows 通知预览 | 暂缓自动捕获、UIA 和历史。官方机器人只声明 `direct`；当前开源 UIA 归档面向 3.9.x 且需要置前；官方备份只能还原到手机，无通用明文导出 |

对两平台而言，**不能把“能找到消息”改写成“能收齐个人会话”**。下一项真正需要真人配合的验证应是 Windows 通知路径，而不是先开发后台常驻或 UIA 扫描器。

### 映射到 PullInput / PushInput 的最小方案

- **Windows 通知预览 → `PushInput`（仅预览候选）**：每条系统通知携带应用身份、账户别名（仅来自用户明确选择的来源）、通知 ID、创建时间、原文文本元素和“未知范围”标记；先验权限和来源，再读正文。不能产生平台消息 ID 或历史页；授权拒绝、无事件、摘要/占位正文、身份未知均写采集缺口或待核实，不能写成空列表或完整完成。不提供 `PullInput`；仅在真正拿到事件流后再评估。
- **官方机器人 → 独立 `PushInput` 来源**：QQ 可用机器人单聊、群 @ 和群全量事件，微信只可用机器人直聊；身份范围为机器人 openid/群 openid，消息 ID 只在机器人来源内去重，必须与个人通知隔离。不能证明历史补拉，因此不映射 `PullInput`。QQ 群全量模式可以作为后续“机器人来源”候选，但不得声称覆盖个人账号原有群。
- **客户端 UIA → 暂不建议映射**：如未来有单独授权且能证明稳定字段，最多是当前加载视图的只读轮询，不是历史 `PullInput`；缺正文、隐藏、虚拟化、重开、版本变化和替换丢失都必须形成缺口。当前不设计后台扫描接口。
- **官方导出/备份 → 人工导入路径**：只按用户主动选择的导出片段做本地待核实材料，不是自动来源；QQ 的导出格式和微信备份文件不做解析、解密或自动化承诺。

### 日后最小真人验证（本轮不执行、不索取）

1. **最小环境**：另备隔离的 Windows 测试用户环境、专用 QQ/微信测试账号和可联系测试账号，里面不放真实私人会话。需要的最低权限只有：测试负责人允许测试组件访问 Windows 通知；仅在测试环境开启 QQ/微信的系统通知预览。QQ 机器人备选还需要管理员同意入群及机器人侧开启全量接收；微信只验证机器人直聊。所有凭据留在测试负责人处，不写入 QuietCampus 或本仓库。
2. **先验 Windows 通知注册**：用独立应用标识和清单声明 `User Notification Listener`，用户只授权该测试组件；先用测试方发出的合成通知确认 `NotificationChanged` 能注册、权限撤销后返回状态可辨，再确认按应用元数据过滤发生在解析正文之前。此前 `0x80070490` 的失败不解决，不进入客户端验证。
3. **只测合成消息**：在两个测试账号的私聊和普通测试群各发唯一合成标记；只记录测试标记是否出现、时间延迟、重复次数、字段缺失类别，不保存或上送无关通知正文。覆盖默认提醒、仅通知中心、窗口前台/最小化、群静音、折叠、客户端退出与重启；任何不可确认的时段记为覆盖缺口。先人工确认通知中心是否有目标应用、会话或可辨认文本。
4. **退出与清理**：测试结束先注销变更回调/停止后台任务，再撤销通知监听权限、退出测试组件，按已知通知 ID 清理测试通知（不要用“清空全部通知”），退出测试账号并删除仅含合成标记的临时日志和编译产物。确认不再运行、无网络外发、无真实凭据落盘。
5. **UIA 只作为后续独立实验**：若通知路线失败且用户另行批准，只在一个明确选中的测试会话、隔离测试客户端中进行；先验证隐藏、最小化、虚拟列表和字段稳定性。确认没有稳定消息标识或不完整时立即停止，不做桌面扫描。

### 已知漏报条件与未验证能力

- 通知未获得授权、用户关闭横幅/中心、专注助手、隐私设置、群静音、客户端离线或不启动、通知被折叠成摘要或只给图片/文件占位、长预览截断、应用标识变化、通知 ID 重用或撤销后的空返回。
- QQ 机器人未入群、未开启全量模式、未订阅事件、只 @ 才收到事件、权限/限额变化、重复推送去重不完整或重连丢失。微信机器人当前只声明直聊，群能力未知。
- 真实 QQ/微信 UIA：隐藏时是否也移除子控件、最小化、窗口重建、消息列表虚拟化、未加载历史、同名会话、图片/文件、撤回和不同版本均未验证；实验只覆盖自建 WinForms 控件。
- 官方导出/备份格式、版本差异、是否包含媒体和是否可再次导入未实测；不读取真实文件。
- 本轮没有验证任何真实通知投递、机器人授权、服务端事件、真实客户端读取或历史补拉。`realAccess=NOT_TESTED` 是准确的边界标记。

### 证据入口

- 官方：[QQ 机器人事件索引](https://bot.qq.com/wiki/develop/api-v2/autogen/)、[群全量事件](https://bot.qq.com/wiki/develop/api-v2/autogen/event/group_message_create.html)、[群 @ 事件](https://bot.qq.com/wiki/develop/api-v2/autogen/event/group_at_message_create.html)、[单聊事件](https://bot.qq.com/wiki/develop/api-v2/autogen/event/c2c_message_create.html)、[QQ PC 导出](https://kf.qq.com/faq/161230MfMfqy161230q2ENVr.html)、[QQ 手机备份](https://kf.qq.com/touch/sappfaq/2310122aM7NJ231012ja6FzE.html)、[微信备份/还原](https://cs.help.wechat.com/hc/zh-cn/articles/11917889397775)。
- 微软：[通知监听器](https://learn.microsoft.com/en-us/windows/apps/develop/notifications/app-notifications/notification-listener)、[UI Automation 概述](https://learn.microsoft.com/en-us/dotnet/framework/ui-automation/ui-automation-overview)。
- 腾讯开源：[openclaw-weixin channel](https://github.com/Tencent/openclaw-weixin/blob/2560efe620427de3c3ceb4a6a4487fe0bab58ea0/src/channel.ts)。
- 开源候选：[QuitBot](https://github.com/GEYUANwuqi/QuitBot/tree/5e4349d040df0959b0d95a946207c232cbb5f92e)、[QuitBot 历史测试](https://github.com/GEYUANwuqi/QuitBot/blob/5e4349d040df0959b0d95a946207c232cbb5f92e/tests/test_history.py)、[wxauto](https://github.com/cluic/wxauto/tree/05e5a52379c99f401dc512acfdd811b3d701da8b)。
- 既有本仓证据：[QQ P0](qq-p0.md)、[微信 P0](weixin-p0.md)、[系统通知 P0](messaging-p0.md)。
