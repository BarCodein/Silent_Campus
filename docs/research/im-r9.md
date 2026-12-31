# 个人微信与 QQ 被动信号 · 第九轮 D 线

2026-12-31，Windows 11 x64（OS `10.0.26300.0`）。范围是 D91–D94。只使用本仓自建合成窗口、独立变更计划、本线合成事件样本与固定提交的公开文档/源码；**没有访问真实 QQ/微信客户端、个人账号、真实会话、系统通知、联系人、聊天记录、私有目录或凭据，`realAccess=NOT_TESTED`**。没有枚举桌面或其他窗口，没有申请权限、注册监听器、签名、安装、运行第三方程序或 A 宿主；没有调用外部模型或产生费用。

默认无参入口：[`Test-Im.ps1`](../../tools/p0/im-r9/Test-Im.ps1)。每次运行只创建新的 `target-round9/D/runs/run-NNN/` 并写入该目录，**不再清空或覆盖已有文件**；固定的 A 线合同文件 `target-round9/D/events.jsonl`、`expected.tsv`、`negative/` 只在不存在时初始化，存在时按 SHA-256 核对与本次运行一致后原样保留，不一致时失败且不覆盖。一次实际输出（`run` 为本次新目录、`fixedContract` 为 `preserved`/`initialized`；入口端到端约 49–52 秒）：

```text
IM_R9_OK events=54 expectedRows=54 expectedAlerts=18 sampleFiles=6 negatives=43 negativesRejected=43 callbackHitUnit=arrivalStep callbackHits=4 callbackMisses=0 callbackFpWindows=4 callbackFpSignals=7 callbackDuplicates=7 snapshotHitUnit=arrivalId snapshotHits=4 snapshotMisses=1 snapshotFpSignals=0 snapshotDuplicates=0 snapshotWxHits=4 snapshotWxMisses=1 crossPlatformSharedIds=4 closeAfterExit=0 closeAfterUnsubscribe=0 childForeground=0 guardRejected=2 realAccess=NOT_TESTED run=runs/run-NNN fixedContract=preserved
```

带参数调用返回 2，只输出 `IM_R9_REFUSED reason=NO_ARGUMENTS_ACCEPTED`。

## 结论摘要

1. **普通控件确实会产生真实 UIA 回调，但回调只是“发生变化的信号”，不含可用的消息身份。** 在完全不调用 `NotifyWinEvent`、`AccessibleObject.Raise*` 等定制事件 API 的普通 WinForms `ListBox`/`TextBox` 上，常规 `Items.Add`、条目更新、`Text` 赋值会产生原生 `StructureChanged`/`PropertyChanged` 回调；但负载只有变化类型/属性编号，不能说明是新消息、更新还是控件复用。
2. **有界只读快照能给出更可靠的身份边界，但有明确漏报。** 在同一独立计划下，快照法在两组合成平台通过 4/5 个真实到达事件，漏掉“隐藏预览期间的到达”1 个；对更新、同节点复用、未读数变化、隐藏复用和显示均不误报（0 误报、0 重复）。它必须在身份不明、节点复用、隐藏、重建或撤权时重置基线或记缺口，不能把未读角标或回调次数当作新消息。
3. **故障实验给出负结果与停止条件。** 回调法对到达步骤命中 4/4，但对 4 个非到达步骤（更新、同节点复用、隐藏复用、重新显示）共产生 7 个误报信号；因此事件回调不能单独升级为个人消息身份。未读数变化本身没有回调也没有快照提醒；同节点复用被快照识别为复用而不提醒；撤权后到达不投递，关闭后无回调残留。
4. **同号跨平台不合并。** 两个合成平台使用同一变更计划和相同 `e#` 编号，快照法分别提醒 `e2/e4/e5/e7`，跨平台检查表显示 4 个共享编号各自独立计数；D94 的事件样本也由两个平台在独立 session 中分别提醒同一编号。
5. **交付可独立回放。** `target-round9/D/events.jsonl` 有 6 个正例样本文件、54 行；`expected.tsv` 逐行给出 `row/platform/channel/session/seq/alert`，总计 18 条提醒（手动按行推导，并与本线独立参考模型交叉核对，未运行 A 宿主）。43 个坏格式/越界/流结构负例在 `negative/` 中全部拒绝并可逐文件核对。

## 证据等级

| 等级 | 本轮内容 | 能证明 | 不能证明 |
| --- | --- | --- | --- |
| 真实自建 Windows 控件实测 | `ImPassiveTarget.exe` / `ImPassiveObserver.exe` 的跨进程普通 WinForms 窗口实验；四组观察运行加关闭清理、守卫检查 | 普通控件在不显式抛事件时的真实回调内容与频度；有界快照在故障下的命中/漏报/误报/时延/焦点；关闭与释放 | 真实 QQ/微信客户端控件树、真实消息身份、真实通知、平台历史完整性 |
| 纯内存/合成回放 | `ImR9.java` 的 54 行逐行预期、独立参考模型和 43 个负例；跨平台/会话语义 | 事件协议字段、去重、顺序、缺口、撤权、关闭、迟到旧会话和逐行 alert | 任何真实客户端行为、真实通知投递或真实系统时钟 |
| 公开资料静态核查 | 固定提交的 wxauto、QuitBot、官方通知/QQ 事件资料（见 D91 表） | 版本、许可、源码副作用、公开能力声明与限制 | 第三方项目本机运行、独立用户反馈、未公开行为 |
| Windows 系统通知 | 仅引用往轮记录与公开资料；本轮无新增条件，未重试监听器 | 已知注册阻塞仍存在，不能靠通知路径作个人会话来源 | 注册成功、真实通知正文/延迟/覆盖 |
| 真实个人会话 | 未访问 | 无 | QQ/微信真实私聊、普通群、历史、授权；一律 `NOT_TESTED` |

## D91 · 公开资料与版本差异复核

### 按平台的已有会话信号来源

| 平台 | 官方资料/接口 | 开源实现信号来源（静态源码/作者说明） | 实际运行 | 结论 |
| --- | --- | --- | --- | --- |
| QQ | 官方接口只有机器人来源；[群消息（全量模式）](https://bot.qq.com/wiki/develop/api-v2/autogen/event/group_message_create.html)在机器人开启“接收所有消息”后把群内消息推给机器人，字段仍是 `group_openid`/`member_openid`，需要机器人已入群和相应权限；未见读取个人账号既有私聊/普通群的接口 | [QuitBot 5e4349d](https://github.com/GEYUANwuqi/QuitBot/tree/5e4349d040df0959b0d95a946207c232cbb5f92e) 是 Windows UIA / Linux AT-SPI 的 QQ 原生界面服务；`docs/onebot11.md` 说明消息、通知来自已加载原生界面，监听依赖 GUI 轮询和后台刷新；`docs/capabilities.md` 说明读取可能打开页面、切换会话或使用焦点；README 称可给每个会话独立聊天窗口，但“输入焦点仍由所在 Windows 桌面共享” | 未安装、未运行、没有真实 QQ 账号或窗口 | 开源实现只能证明“界面自动化可观察已加载视图”，不是官方个人接收接口；标准群/私聊事件还要求发送人数字身份映射或成员绑定，否则只进 `unresolved_message` |
| 微信 | 官方 [openclaw-weixin 2560efe](https://github.com/Tencent/openclaw-weixin/tree/2560efe620427de3c3ceb4a6a4487fe0bab58ea0) 是 OpenClaw 机器人通道，`LICENSE`/`package.json` 为 MIT（GitHub 自动 license 分类显示 NOASSERTION），`src/channel.ts` 的 `capabilities.chatTypes` 只有 `["direct"]`；没有个人账号既有会话读取接口 | [wxauto 05e5a52](https://github.com/cluic/wxauto/tree/05e5a52379c99f401dc512acfdd811b3d701da8b)：固定提交 `wxauto/wxauto.py` 头部版本 `3.9.11.17.1`，`class WeChat.VERSION='3.9.11.17'`；README 标注微信 `3.9.X`、`2021-2025`，仓库当前 `archived=false`、默认 `main`，另有 `WeChat3.9.8`/`WeChat3.9.11` 分支；无测试目录 | 未安装、未运行、没有真实微信客户端或窗口 | 只声明/实现旧版微信主窗口的 UI 自动化，不是个人读取 API；当前 4.x 版本差异未验证，不能外推 |

**机器人不计入个人通道。** 两平台官方机器人都是独立来源：QQ 群全量模式仍是机器人入群并由机器人权限控制；微信官方插件只声明机器人直聊，群能力和个人既有会话均无依据。

### 最小操作前提、焦点、单窗口与已读影响

**wxauto（微信，固定提交范围 3.9.X）**

- 最小前提：已登录的微信 3.9.X 主窗口，窗口类名为 `WeChatMainWndForPC`；源码 `__init__` 就调用 `_show()`，后者使用 `ShowWindow`、`SetWindowPos` 和 `SwitchToThisWindow` 把窗口显示并置前。Python 3.9+，Apache-2.0；README 声明仅用于 UIAutomation 学习、禁止生产/非法/商业用途。
- 信号来源：`CheckNewMessage()` 先 `_show()`，再用 `IsRedPixel` 检查聊天图标红点；`GetNextNewMessage()` 读取当前聊天窗口 `GetAllMessage()`/`GetChildren()`，用 `GetRuntimeId()` 拼接作为“消息 ID”定位新条目；当有红点时还会 `DoubleClick` 聊天图标、读取会话列表，并对新会话调用 `ChatWith(session)` 切换聊天。`GetAllMessage()` 只读当前加载的消息列表；`LoadMoreMessage()` 依靠滚轮向上加载历史。
- 焦点/单窗口影响：读取路径会唤起、置前、双击/点击/切换会话；无法在不操作当前聊天/主窗口的前提下限定任意单个已有会话。读取当前列表不必然写消息，但切换和点击会改变用户界面/焦点；发送路径 `SendMsg`/`SendFiles` 使用剪贴板、`SendKeys`、点击和 Enter，明确是写路径。`RuntimeId` 是控件/列表项技术身份，不是平台消息 ID；不能保证跨版本、虚拟列表、隐藏、折叠或重开后的稳定身份。
- 版本与范围：固定提交仍声明 `VERSION='3.9.11.17'`；仓库的 `WeChat3.9.8`/`WeChat3.9.11` 分支和 README 的 `3.9.X` 只是旧版支持范围，不能证明微信 4.x；源码 `_checkversion` 调用被注释，版本检查并非运行时强制。

**QuitBot（QQ，固定提交）**

- 最小前提：官方 QQ 客户端已安装并登录、后端与 QQ 在同一图形会话；Windows 使用 UIA，Linux 使用 AT-SPI/X11，Linux 说明要求启用 `org.a11y.Status`/`IsEnabled`、`ScreenReaderEnabled` 和 `--force-renderer-accessibility`，并提供显示/D-Bus 会话。它需要账号连接、监听范围配置和原生界面加载；本轮未启动。
- 信号来源：`docs/onebot11.md` 明确“数据来自 QQ 已加载的原生界面”，消息源发送“启动基线之后的新入站消息”，请求/通知/戳一戳/撤回等事件需要相应可见行和身份组合；`docs/capabilities.md` 说明支持独立聊天窗口轮询、部分请求与系统通知事件，但没有标准心跳和断线补发。`quitbot.unresolved_message` 对字段不足、未知发送人只保留原观察和原因；`message_id` 是按账号/会话/UI 键持久化的本地正 int32，不是 QQ 协议 `real_id`。
- 焦点/单窗口影响：能力矩阵明确写“读取操作可能打开页面、切换会话或使用焦点”；`docs/onebot11.md` 说明通知读取和请求处理会临时打开“联系人”页再返回“消息”页并恢复聊天窗口绑定。README 说独立聊天窗口适合分别读取会话，但“输入焦点仍由所在 Windows 桌面共享”。因此可把监听范围限定到配置中的会话，不能承诺所有读取都不打扰焦点或使用单窗口绝对隔离；对已读状态的影响文档没有保证，按不可假设处理。
- 许可/运行：自定义源码可见、非商业、禁止再分发许可证；GitHub API 的 license 字段为 `Other/NOASSERTION`。仓库有 `tests/test_history.py`、`tests/test_notifications.py` 的假控件树测试，但没有本机运行证据；只能参考其“不发明未知 identity”方法，不能复用其代码或据此声称已可用。

### Windows 通知与已读边界

- 往轮已两次确认：普通未打包进程在 `GetAccessStatus=Allowed` 时，`listener.NotificationChanged += handler` 于注册语句抛 `0x80070490`；[microsoft/WindowsAppSDK issue #6172](https://github.com/microsoft/WindowsAppSDK/issues/6172)（读取时 open、comments=2）有未打包 WinUI 3 同类现场，其他监听器 API 可用。根因仍是包身份/清单能力的强假设，未获官方最终说明。
- 本轮没有新的包身份/权限/隔离条件，按任务书**不重试**真实通知监听器，不把通知回调、系统通知列表或 `0x80070490` 作为新的个人信号来源。通知路径仍需要包身份、`uap3:userNotificationListener`、`userAllow`、签名/注册/安装及用户授权；即使成功也没有会话 ID、发送者稳定身份或平台消息 ID。
- 官方导出/备份仍为人工路径，不是实时被动信号；“机器人”“系统通知”“UIA 已加载视图”必须分别评价，不能用一种来源推断另一种。

## D92 · 普通自建控件实验

### 计划、真值与观察者隔离

本线使用两个独立可执行文件：

- `ImPassiveTarget.exe`：只读 `plans/passive-plan.tsv`，在自建 WinForms 窗口的普通 `ListBox`、只读 `TextBox`、`Label` 和预览面板上按固定偏移执行业务变更；每一步把实际 UTC 写入独立 truth TSV，并把 `READY/REBUILT hwnd=... pid=...` 作为控制信息写到标准输出。它不显式触发 UIA/无障碍事件：没有 `NotifyWinEvent`、没有 `AccessibleObject.Raise*`、没有反射调用无障碍 API，只使用 `Items.Add`/索引赋值、`Text` 赋值、`Visible`、窗口 `Show/Close/Dispose`。
- `ImPassiveObserver.exe`：只启动自己编译的目标进程；核对 `GetWindowThreadProcessId`、`IsWindow` 和 `AutomationElement.Current.ProcessId` 后才绑定。它只读取该窗口的 UIA 子树；不会打开计划文件或 truth 文件，计划/truth 路径只是转交目标进程的启动参数。守卫检查中故意传错 PID/空句柄，分别得到 `PID_MISMATCH`/`WINDOW_INVALID` 并拒绝接受。
- 独立比较器 `ImStats.java`：读取手工计划、目标 truth 和观察器输出；先核对 truth 逐步等于计划（step、偏移、动作、参数全部一致），再用 truth 实际执行时间给观察结果分配步骤窗口。观察器不读取计划的未来变更；事件样本与观察统计分开存放。

计划共 12 步（`atMs` 相对目标收到 `go` 后的毫秒）：

| step | atMs | 动作 | 真值含义 | 观察器预期/覆盖 |
| ---: | ---: | --- | --- | --- |
| 1 | 500 | `arrive e2 DIRECT` | 真正新到达 e2 | 正常到达 |
| 2 | 1300 | `unread 3` | 只改未读数，不新增消息 | 未读数不能当身份 |
| 3 | 2100 | `update e2 DIRECT` | 同 id 更新，未读数保持不变 | 不得第二次提醒 |
| 4 | 2900 | `reuse e2 e3 DIRECT` | 同一个 `ListBox` 索引/节点从 e2 复用显示 e3 | 控件复用不能冒充新消息 |
| 5 | 3700 | `batch e4\|DIRECT e5\|GROUP` | 同一次 UI 操作添加两条真正新到达 | 批量到达（两事件同一步） |
| 6 | 4500 | `hide` | 隐藏预览面板 | 被动树不可读 |
| 7 | 5300 | `hidden-arrive e6 DIRECT` | 隐藏期间真正新到达 e6 | 隐藏期间可能漏报 |
| 8 | 6100 | `hidden-reuse e6 e8 DIRECT` | 隐藏期间同节点复用为 e8 | 非新到达 |
| 9 | 6900 | `show` | 重新显示 | 必须重建基线而非补报 |
| 10 | 7700 | `rebuild` | 销毁旧窗口，建立新窗口（同一目标进程）并给 READY/REBUILT 控制信息 | 窗口消失/重建 |
| 11 | 8500 | `arrive e7 DIRECT` | 重建后的真正新到达 | 恢复观察后应命中 |
| 12 | 9700 | `arrive e8 GROUP` | 撤权时间之后的真实到达；观察器在 9200 ms 停止接受 | 不得投递/不得产生提醒 |

每个目标进程的 truth 文件在运行结束后由 `ImStats` 与计划逐步核对；所有正常运行 `plan-validation.tsv` 均为 `match=true`。独立观察进程本身没有读取计划/truth 的代码路径。

### 两种证据的定义

**真实事件回调（callback-only）**：订阅自建窗口子树的结构变化与 `Name/Value/IsOffscreen` 属性变化；每个事件只记录种类、UTC 和变化类型/属性名，不读取控件正文，也不把事件内容写入真值。回调没有消息标识或正文负载，因此按“到达步骤窗口”统计：

- 命中 = 真值到达步骤（含隐藏到达和批量）在窗口内至少出现一个回调；遗漏 = 没有回调；
- 误报窗口 = 非到达步骤窗口内出现回调；误报信号 = 这些窗口的回调数；
- 重复 = 同一窗口内超过第一个回调的回调数；
- 时延 = 第一个回调时间减真值动作时间。

**有界只读快照（snapshot-only）**：只读轮询，不订阅事件。每 100 ms 一次，单次最多处理 64 个 UIA 节点、最长 250 ms；无写、无点击、无焦点切换、无桌面遍历。只把普通 `ListItem` 的可见合成字符串 `e# | KIND` 作为候选身份；忽略 `unread=` 角标。只有连续可见状态下的新 id 且该节点 RuntimeId 从未在本平台/窗口出现过，才记为 `DETECTION`；已知 id 的更新不提醒；RuntimeId 已对应过其他 id 的节点视为复用并记 `SUPPRESSED`；列表不可见、窗口消失或重建后，下一份非空快照只作为新基线。撤权后停止查询和接受。

### 实测结果

本机多次完整默认入口运行均通过，确定性计数的最终文件在最新 `target-round9/D/runs/run-NNN/passive/observed-statistics.tsv`（报告列出最终运行目录）；一次最终运行（入口约 49–52 秒）：

| 方式 | 平台 | 真值到达事件/步骤 | 命中 | 遗漏 | 重复 | 误报窗口 | 误报信号 | 撤权后信号 | 退出后回调 | 焦点子窗口成为前台次数 |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 回调 | QQ | 5 / 4 | 4 | 0 | 7 | 4 | 7 | 0 | 0 | 0 |
| 有界快照 | QQ | 5 / 4 | 4 | 1 | 0 | 0 | 0 | 0 | 0 | 0 |
| 有界快照 | WEIXIN | 5 / 4 | 4 | 1 | 0 | 0 | 0 | 0 | 0 | 0 |

**口径不得混报：** 回调行的 `hits/misses` 以“到达步骤窗口”为分母（4 个到达步骤；5 个到达事件中的批量 e4/e5 只占一个步骤），快照行的 `hits/misses` 以“真值到达事件/编号”为分母（5 个到达事件）；`hitUnit` 列分别为 `arrivalStep` 与 `arrivalId`。两者不能相加、换算为同一命中率或当作同一分母比较；`truthArrivalEvents` 与 `truthArrivalSteps` 两列同时列出以便核对。

- 回调法：到达步骤 1、5、7、11 都收到结构/属性回调，故步骤级命中 4/4、遗漏 0；但批量步骤把两个到达事件压缩在同一个窗口，回调本身不能区分 e4 与 e5。非到达步骤 3（更新）、4（复用）、8（隐藏复用）、9（重新显示）也收到回调，形成 4 个误报窗口、7 个误报信号；步骤 2（未读数变化）、6（隐藏动作）、10（重建）没有回调。回调法不能从事件负载分别判断到达、更新、复用或显示。
- 快照法：QQ/WEIXIN 均命中 e2、batch 的 e4/e5、重建后的 e7，漏掉隐藏期间的 e6；这正是“隐藏预览期间不可见，重新显示后只建新基线、不补报”的安全负结果。快照没有把 e3 复用、隐藏复用为 e8、未读数变化或批量计数当作额外消息；`snapshots-qq-summary.tsv` 的 `suppressedReuse=1`、`gaps=2–3`（取决于窗口丢失是否与重建控制行在同一轮捕获）、`baselines=3`、`alerts=4`，`budgetExceededCount=0`、`maxNodesScanned=11`。
- 时延：重复运行中回调首个信号约 25–83 ms、快照命中约 48–225 ms（100 ms 轮询与进程调度决定）；这是本机自建控件观察时延，不是 QQ/微信平台时延，也不是通知延迟。最终一次的具体时延见 `observed-statistics.tsv` 与 `snapshot-detections.tsv`。
- 焦点：所有运行 `childForegroundCount=0`、`childForeground=false`；目标窗口使用 `WS_EX_NOACTIVATE`/`ShowWithoutActivation`，观察器只比较 `GetForegroundWindow()` 的单个句柄，未调用置前/激活/点击/输入/剪贴板。`foregroundChanges` 在共享桌面上偶尔计数非零（来自外部/系统前台句柄变化，非自建窗口成为前台），不作为程序抢焦点；不把它当作自建窗口焦点影响。
- 守卫：`guard-results.tsv` 为 `valid_handle=true`、`wrong_expected_pid=false PID_MISMATCH`、`zero_handle=false WINDOW_INVALID`；正常观察每次快照/控制行都核对 PID/句柄，失配即 `HALT` 退出，不继续接受事件。

## D93 · 故障与释放检查

| 覆盖项 | 实测/对照结果 | 结论 |
| --- | --- | --- |
| 相同未读数下的更新 | 步骤 3 `update e2` 未改 `unread`；回调窗口有 2 个误报信号，快照只把 e2 视为已知 id，不提醒 | 未读数相同/变化都不能作为新消息身份；回调单独会误报 |
| 未读数变化本身 | 步骤 2 `unread 3`：回调 0、快照 0 提醒 | 未读角标变化不等于可辨识新消息 |
| 同节点复用 | 步骤 4 e2→e3 同 `ListBox` 索引，RuntimeId 复用；快照 `suppressedReuse=1`，无提醒；回调 2 个误报信号 | 同节点/同 RuntimeId 新内容不得当作新到达 |
| 隐藏预览 | 步骤 6 hide 后快照 GAP；隐藏期间 e6 到达、e6→e8 复用；show 后只作为新基线，e6 漏报、e8 不冒充新消息；回调仍收到隐藏变更信号 | 隐藏期间不可读且可能漏报；重新显示必须重基线 |
| 批量合并 | 步骤 5 同一次 UI 操作加 e4/e5；回调 2 个结构回调（窗口级无法分辨两个 ID）；快照同一快照识别两个新 id，命中两条 | 回调数不是消息数；快照在可见批量中可分辨多条 |
| 窗口消失与重建 | 步骤 10 旧句柄失效、新句柄同 PID 重建；两次快照运行均 `rebuildObserved=true`、`rebuildVerified=true`、`oldHandleUnavailable=true`、`windowGenerations=2`；重建后 e7 命中 | 旧窗口失败必须停止/重建基线；不能继续读旧句柄或重报旧项 |
| 撤权后迟到回调 | 事件回调 pass 在 9200 ms 设置为不接受并退订；步骤 12 e8 发生在之后，`lateCallbacksAfterRevoke=0`、`callbacksAfterExit=0`、步骤 12 回调数 0；快照在撤权后停止查询，`postRevokeSignals=0` | 观察器侧的撤权/停止有效；这不是 Windows 权限撤销，未触碰系统权限 |
| 关闭后回调残留 | `callbacks-close` pass 保持订阅直到目标关闭：总回调 17（含撤权后步骤 12 的天然回调），`callbacksAfterExit=0`、`callbacksAfterUnsubscribe=0`、`unsubscribedAtExit=true`、`halted=false` | 目标退出后未观察到迟到回调；退订后再等待 300 ms 无回调 |
| 同号跨平台 | QQ 与 WEIXIN 快照运行使用同一计划/相同 e2/e4/e5/e7；`cross-platform.tsv` 四个 id 均 `qqCount=1`、`weixinCount=1`、`platformSeparation=separate` | 按平台/进程/窗口分离，不按编号跨平台合并；D94 另以两份平台序列验证 |
| 身份/窗口失配 | 守卫 `wrong_expected_pid=false PID_MISMATCH`、`zero_handle=false WINDOW_INVALID`；正常快照/回调每次验证句柄与 PID；所有正常运行 `halted=false` | 身份或窗口失配立即停止，不采样、不接受回调 |

**负结果原样保留：** 回调法在普通控件上能提示变化，但不能安全用于消息身份；隐藏期间的真实到达会被快照漏掉；控件移除/隐藏可能不产生相应事件；捕获到回调数不等于捕获到消息数。任何把这些信号“补造成成功新事件”的做法都不符合验收。

## D94 · 交叉验证与 A 线交接

### 交付格式与独立预期

`target-round9/D/events.jsonl` 是固定路径的 UTF-8（无 BOM）正例文件；逐行字段严格沿用 v1：`v`、`platform`、`channel`、`session`、`seq`、`event`、`id`、`kind`、`delayMs`。消息 id 为 `e[1-9][0-9]{0,30}`，控制事件 id 为空串且 kind 为 `UNKNOWN`；只允许合成标识。`target-round9/D/expected.tsv` 首行为：

```text
row	platform	channel	session	seq	alert
```

每个文件行对应一条数据行，`row` 从 1 起，`alert` 只取 0/1；逐行 alert 由人工在 `tools/p0/im-r9/samples/expected.tsv` 按文件/行号给出，再由本线独立参考模型按 [第九轮验收标准](../agents/round9/ACCEPTANCE.md) 语义核对，没有读取或运行 A 宿主。正例不包含任何正文、账号、路径、控件树或 URL。

本文件共 6 个样本文件、54 行、18 条 alert：

| 文件 | 平台/通道 | 场景与关键语义 | 行数 | alert 数 |
| --- | --- | --- | ---: | ---: |
| `01-qq-s1.jsonl` | QQ/UIA，session 1 | 首基线；e1 到达；同 id 重复；UPDATE/REMOVE 先见到 id 后再 ARRIVE 均不补报；UNKNOWN 后再 DIRECT 不补报；e5/e6 到达；同 session 再 BASELINE 不重置已见；e5 重复 | 13 | 3 |
| `02-weixin-s1.jsonl` | WEIXIN/TOAST，session 1 | 平台隔离：与 QQ 同 id e1/e5 仍各提醒；e7 到达、UPDATE、再 ARRIVE 不重复 | 6 | 3 |
| `03-qq-s2.jsonl` | QQ/UIA，session 2 | 新场景 session 开始先 BASELINE；重排 seq（5→2）不按 seq 去重；e8 重复、e9 UNKNOWN→DIRECT、e10 新到达 | 7 | 3 |
| `04-weixin-s2.jsonl` | WEIXIN/TOAST，session 2 | GAP 后旧/同 seq 的 BASELINE 不恢复（STALE），期间 e12 只入缺口；更新 BASELINE 后 e12 不补报、e13/e14/e15 按首见提醒 | 12 | 4 |
| `05-qq-s3.jsonl` | QQ/UIA，session 3 | 正常到达 e20/e21；插入迟到旧 session 1 的事件不提醒；REVOKE 后 BASELINE/ARRIVE/UPDATE 全部不提醒（平台末段） | 8 | 2 |
| `06-weixin-s3.jsonl` | WEIXIN/TOAST，session 3 | e30/e31/e33 到达、e32 UNKNOWN；迟到旧 session 1 事件不提醒；CLOSE 后 BASELINE 不恢复授权（平台末段） | 8 | 3 |

合计 54 行、18 个 alert（QQ 3+3+2=8，WEIXIN 3+4+3=10）。每个正常场景 session 独立且按 1→2→3 上升，平台间按文件交错；两处迟到旧 session 行是故意的迟到故障样本，ImEvent 层合法、gate 层按 STALE 期望 0。`delayMs` 是协议字段，不参与 alert 计算，也不是本机测量延迟。

**独立参考核对：** `ImR9.java` 重新实现严格 schema/stream 检查与独立 alert 推导；`generate` 把人工逐行 alert 和参考模型逐行比较，任何不一致失败；另起 JVM 的 `verify` 再读输出并核对行号、字段和 alert 总数。本轮实际输出 `R9_EVENTS_OK files=6 rows=54 alerts=18` 与 `R9_VERIFY_OK rows=54 alerts=18`。

### 负例

`tools/p0/im-r9/negative/` 有 43 个输入文件与独立类别清单；默认入口把输入复制到本次 `runs/run-NNN/negative/` 并写 `negative-results.tsv`；固定合同根 `target-round9/D/negative/` 只在尚不存在时初始化，之后只校验不覆盖。类别覆盖：

- 未知/敏感字段（6 个：`text`、`body`、`account`、`path`、`user`、`url`）、缺失字段、重复键；
- 版本值/类型、小数/指数数、字符串/布尔/空值类型、负数/溢出、零 session/seq、超 long session；
- 平台/通道/事件/kind 非法、空/数字/错误前缀/前导零/过长/`e0` 消息 id、控制事件带 id 或非 UNKNOWN kind；
- 非对象、坏 JSON、尾随数据/逗号、空行、空文件、带 BOM 文件、首个非 BASELINE、同平台+session 混通道、CLOSE 后非 BASELINE。

43 个文件全部按预期类别拒绝（`R9_NEGATIVE_OK files=43 rejected=43 matched=43`），且不进入 `events.jsonl`；`empty-file.jsonl` 与 `bom.jsonl` 是故意设置的编码负例，不是正例。

### A 的最窄接收方式与现场停止条件

1. **首选接收方式：有界快照 + 明确基线/缺口状态机，事件回调只作辅助变化信号，不作身份。** 只对用户已明确授权的单一来源/测试会话和已核验的窗口使用；每轮只持有该窗口句柄/进程身份，不枚举桌面，不读取其他窗口；不点击、不发送、不读正文、不改变已读状态、不注入、不申请系统权限。快照设节点数、单次耗时和轮询间隔上限；没有可见的合成/稳定身份时只记缺口。控件复用、隐藏、窗口消失/重建、GAP、REVOKE/CLOSE 或无法确认基线时，停止产生新提醒，重新发基线或等待明确恢复。
2. **不可用作身份的东西：** 未读数/红点/控件数、回调次数、RuntimeId 本身、seq 编号、同一控件/索引上的新文本；UNKNOWN 或曾出现在缺口/复用/更新/删除中的 id 不能再次伪装新增。真实通知仍受包身份/权限/注册阻塞且没有会话身份，不能偷偷把通知文本当个人会话读取。QQ/微信官方机器人仍是机器人来源，不计个人通道。
3. **必须停止：** 身份/窗口 PID 或句柄失配、目标不是自己启动/核对过的进程、窗口关闭或重建无法确认、读取需要点击/切换/输入/剪贴板/修改已读、出现真实个人资料或非本线合成内容、用户撤销授权或要求停止、观察到通知/系统权限注册异常（包括 `0x80070490`）、或无法区分“无消息”和权限/API 静默失败时。停止后不得继续采样或把缺失补成提醒。
4. **如何确认已释放：** 先取消事件订阅并停止快照轮询；等待至少一个观察周期并核对不再收到回调/查询；关闭目标窗口，确认旧句柄不可用且自己启动的目标进程已退出；不保留监听器、文件锁、剪贴板、通知或真实凭据。本机合成证据：`childForegroundCount=0`、`lateCallbacksAfterRevoke=0`、`callbacksAfterExit=0`、`callbacksAfterUnsubscribe=0`、`unsubscribedAtExit=true`、`oldHandleUnavailable=true`、`halted=false`。
5. **现场前置：** 真实 QQ/微信测试必须由 A 另行取得用户对单个平台、对象、范围、时限、清理方式的明确同意，并在可事前限定的隔离条件中执行；D 本轮没有任何实机授权，不参与实机。A 应先用自建两行替身回放本线 events/expected，核对 54 行与逐行 alert、再决定是否进行任何现场步骤；A 的文件/窗口/权限验证与本线自建观察器的证据分开记录。

## 复现命令与产物

在仓库根目录、PowerShell 7.2+：

```powershell
& ./tools/p0/im-r9/Test-Im.ps1
```

入口只使用本机已有 JDK 25（源码 `--release 21`）、PowerShell 7.7.1、.NET Framework 自带的 C# 编译器与 WPF UI Automation 程序集。每次运行创建新的 `target-round9/D/runs/run-NNN/`，全部编译物与观察统计写在该目录，成功时只输出一行 `IM_R9_OK ...` 到标准输出并写该目录的 `summary.txt`；失败写到标准错误并以非零退出，不打印成功行。实际耗时约 49–52 秒；不使用网络、不安装、不调用 A 宿主、不修改 `app`、POM、公共接口或往轮目录。已有根目录 `target-round9/D/events.jsonl`、`expected.tsv`、`negative/` 是 A 交叉回放读取的固定合同，本入口保护而不重写；固定合同不存在时才由首次成功运行初始化。

产物索引：

- `target-round9/D/runs/run-NNN/events.jsonl`、`expected.tsv`：本次独立运行生成的正例与逐行独立预期；根目录固定合同 `events.jsonl`/`expected.tsv` 如已存在则只核对、不覆盖。
- `target-round9/D/runs/run-NNN/negative/`：本次 43 个负例、预期类别、`negative-results.tsv`；根目录 `target-round9/D/negative/` 为固定合同。
- `target-round9/D/runs/run-NNN/passive/observed-statistics.tsv`：回调/快照方法统计（含 `hitUnit` 口径列）；`callback-windows.tsv`、`snapshot-detections.tsv`、`cross-platform.tsv`、`close-cleanup.tsv`、`guard-results.tsv`、`plan-validation.tsv`；各 pass 的原始回调/快照事件、观察器摘要与目标 truth。
- `target-round9/D/runs/run-NNN/summary.txt`：本次运行统计行（含 `run` 与 `fixedContract` 状态）；根目录旧 `summary.txt`/`passive/` 为首次交付时的历史产物，入口保留不删。
- 独立变更计划源在 [`tools/p0/im-r9/plans/passive-plan.tsv`](../../tools/p0/im-r9/plans/passive-plan.tsv)；`ImPassiveTarget.cs`、`ImPassiveObserver.cs`、`ImR9.java`、`ImStats.java` 和 `samples/`、`negative/` 在 [`tools/p0/im-r9/`](../../tools/p0/im-r9/)。
- 本线最终交付记录：[REPORT](../agents/round9/agent-d/REPORT.md)。

## 未验范围与阻塞

- 真实 QQ/微信客户端、真实个人会话、普通群、消息历史、已读状态、焦点影响、真实窗口虚拟化/自绘控件：均 `NOT_TESTED`；本轮只证明自建普通 WinForms 控件。
- 真实 Windows 通知注册、权限、延迟和关闭：无新增条件，未重试/未调用；`0x80070490` 仍阻塞。
- 第三方 wxauto/QuitBot/openclaw-weixin：只读公开文档/源码；未安装、未运行、未取得独立用户反馈；版本/许可与作者说明已在 D91 区分。
- 自建观察器的回调/快照时延、回调计数和焦点句柄比较依赖本机调度/共享桌面；最终一次结果在 `observed-statistics.tsv`，没有把它外推为真实客户端延迟或覆盖率。
- 没有运行 A 宿主；`events.jsonl` 与 `expected.tsv` 尚未经 A 的 `ImEvent`/交叉回放器复核，等待 A 独立核对。

## 公开资料入口

- 官方：[QQ 群消息全量模式](https://bot.qq.com/wiki/develop/api-v2/autogen/event/group_message_create.html)、[QQ 事件索引](https://bot.qq.com/wiki/develop/api-v2/autogen/)、[openclaw-weixin 固定提交](https://github.com/Tencent/openclaw-weixin/tree/2560efe620427de3c3ceb4a6a4487fe0bab58ea0)。
- 开源：[QuitBot 固定提交](https://github.com/GEYUANwuqi/QuitBot/tree/5e4349d040df0959b0d95a946207c232cbb5f92e)（README、LICENSE、`docs/capabilities.md`、`docs/onebot11.md`、两个假控件测试）、[wxauto 固定提交](https://github.com/cluic/wxauto/tree/05e5a52379c99f401dc512acfdd811b3d701da8b)（README、分支列表、`wxauto/wxauto.py`）。
- 微软通知条件与注册案例：[Notification listener](https://learn.microsoft.com/en-us/windows/apps/develop/notifications/app-notifications/notification-listener)、[WindowsAppSDK issue #6172](https://github.com/microsoft/WindowsAppSDK/issues/6172)。
- 往轮基线：[第八轮 D 线研究](im-r8.md)、[宿主差异](im-host-r8.md)、[通知第六轮](notification-r6.md)。
