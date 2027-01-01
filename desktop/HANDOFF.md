# 03 桌面前端交接

平台交互须标注实站观察、离线回放和用户可见结果的区别。 平台开发前执行根 AGENTS.md 的调研与验证要求，交接附[验收清单](../docs/tasks/coordination.md#平台调研与集成验收)所列证据和后续任务。

## 2027-01-01 · SPOC 未知结果人工收口

- `0f04730` 新增异常恢复界面：SPOC 成对小测的只读核对显示有效提交，且本地状态仍为 `CHECK_PLATFORM` 时，出现「人工确认收口」。确认弹窗说明旧自动操作仍未知；确认后由主程序再次只读复核，只有仍核实有效提交才完成本地任务，不会重新交卷或修改平台。
- `WorkspaceCourses.Exercise` 新增 `OWNER_CONFIRMED`；`WorkspaceView` 显示“平台记录已由本人确认，本任务已收口；原自动操作结果仍未知，程序不会重交。”`exerciseResult` 将其作为成功收口消息处理。`WorkspaceCourses.canConfirmSpoc` 与 `confirmSpoc` 默认关闭，只有主程序实现才开启。
- 定向 `WorkspaceTest` 12 项、`CourseConnectorHostTest` 25 项通过；覆盖只读回执后才出现入口、确认后任务完成、重启后状态保留及自动队列拒绝重排。未在真实第六周任务上执行人工确认。

## 12 月 30 日 · 练习与模型确认

工作台按 Ctrl + 8 打开。Ctrl + 1、2、3 切换作业排版、小测助手、作业助手。工作台绑定 `WorkspaceStudy`，未提供 `assistant()` 时隐藏模型按钮。模型按钮只准备预览。详细交互和独立检查见 [STUDY-MODEL.md](STUDY-MODEL.md)。

采用回复前按整份练习检查题目、顺序和已填值。单题类型错误则全部保留原状。对手工输入按原答案优先，小测只填空题。作业文稿保留原文，在末尾加上标题、正文和需核对内容。用户未点采用前不写入工作区。用量为估算上限，按本机配置共享。真实平台绑定和提交不在工作台内。常规桌面测试 82 项，独立工作台验收 130 项。

## 2026-12-30 收件箱、直达启动与本地备份（T–Y）

### 操作与回执

- 打开收件箱，默认显示未归档。可按未读、已读、已归档、所有记录筛选，并与搜索、来源及分类组合。仅浏览不会标记已读。Ctrl + U 切换未读筛选，列表或详情内 Ctrl + M 切换阅读状态，Ctrl + E 归档或恢复。恢复保留阅读状态。成功回执分别为“已标为已读”“已标为未读”“已归档，可在“已归档”中恢复”“已恢复到收件箱”。回执前保持原标记，冲突请刷新核对。
- 选中消息按 Ctrl + T 或点“创建跟进任务”，可改标题和本地截止。重试复用原请求。已有依据的任务直接定位，Ctrl + Enter 可在任务和原文之间跳转，Alt + 左返回筛选位置。跟进成功显示“已关联跟进任务”，单独授权后可再“编辑跟进任务”，保存显示“跟进任务已更新”。自动任务不开放此编辑权限。旧手工任务回执不变。
- 消息已读或归档后退出待阅队列，重新投递同一已读或已归档消息也不会显示。任务自己的临期提醒独立保留。
- 在设置页点“检查本地工作区”查看上次成功读取的密文字节数、来源、任务和未决动作数。点“导出密文备份”选择新文件，核对位置再“确认导出”。切页或取消清除未提交的位置。失败需重新选择，不会自动重试。备份不含密钥，丢失原绑定无法解密，没有恢复入口。

### 01 接线

- [WorkspaceSnapshot](src/main/java/org/quietcampus/desktop/WorkspaceSnapshot.java) 在九参后追加 `Map<ItemKey, InboxMark> inbox`，保留全部旧构造。[InboxMark](src/main/java/org/quietcampus/desktop/InboxMark.java) 参数为 `boolean read, boolean archived, Optional<UUID> followUp, long version`。按完整消息键传当前修订的标记版本。仅将处理器 `isFollowUp` 确认的任务编号填入 followUp，自动任务按 evidence 定位。
- [WorkspaceHost](src/main/java/org/quietcampus/desktop/WorkspaceHost.java) 保留原 Kind。默认能力均关闭。`supportsInboxActions()` 对应 `updateInbox(RawItem item, InboxMark expected, boolean read, boolean archived)`。`supportsFollowUp()` 对应 `createFollowUp(RawItem item, UUID id, String title, Optional<Instant> dueAt)`，UUID 仅标识重试意图，由宿主按消息身份去重。`supportsFollowUpEditing()` 对应 `editFollowUp(Task expected, String title, Optional<Instant> dueAt)`。均在后台执行，返回 `CompletionStage<WorkspaceSnapshot>`。宿主复核修订、版本及权限，原文变化时拒绝旧请求。
- `supportsWorkspaceHealth()` 对应 `CompletionStage<WorkspaceHealth> workspaceHealth()` 和 `CompletionStage<Void> exportBackup(Path destination)`。[WorkspaceHealth](src/main/java/org/quietcampus/desktop/WorkspaceHealth.java) 参数为 `long encryptedBytes, int sourceCount, int taskCount, int pendingActions`。失败须异常完成。宿主负责排他创建、拒绝覆盖、仅导出密文。UI 只传递用户确认的绝对路径，不记录文件名。
- `WorkspaceLauncher.direct(Mode mode, Starter starter)` 直接打开指定工作区。启动时暂时保活 JavaFX，成功后恢复调用方退出策略。失败退回选择器。个人首次配置取消时，宿主抛出 `CancellationException`，可由 `ExecutionException` 或 `CompletionException` 包装。选择器提示“已取消首次配置，未写入工作区”。回执不明请按普通失败处理。首次配置最多选择 64 个来源。读取目录失败会说明单独安装、登录官方 DWS 以及可信绝对路径和默认安装位置。

### 本轮实测

按下方命令完成开发前后的离线验证，最终 desktop 61 项、core 233 项通过。200% 缩放下正式窗口 32 项通过。合成测试不访问真实账号、真实目录或数据库，不启动真实采样。系统文件选择器和备份宿主均用替身验证，实际文件拒绝覆盖和密文内容由 01、04 联测。

125% 缩放五组独立进程共 62 项通过，无失败或跳过（正式窗口 32、旧演示 21、首次配置 7、启动生命周期 1、首次配置直达主窗口 1）。直达专项验证配置窗口关闭后零窗口期间仍保活、主窗口就绪恢复 implicitExit、用户退出后最终完成。另用已有 app/target-ui-smoke 类及本轮桌面、核心产物在 desktop/target-desktop 下的独立临时目录执行 `Main --ui-smoke`，得到 `UI_SMOKE_OK items=3 filtered=2`。新增合成场景位于 `desktop/target-desktop/ui-checks/`，包括 `workspace-inbox.png`、`workspace-archived.png`、`workspace-follow.png`、`launcher-cancelled.png`、`setup-directory-error.png`、`workspace-health.png`。构建产物未纳入版本管理。

## 首次配置（Q–S，单独新增）

北京时间 11:02 最终离线验证通过 desktop 55 项、core 215 项。下方命令的四组 JavaFX 合成窗口在 125% 缩放下共通过 52 项（旧演示 21、正式窗口 24、独立启动 1、首次配置 6），零失败或跳过。独立临时目录复验旧入口 `Main --ui-smoke`，输出 `UI_SMOKE_OK items=3 filtered=2`。新增范围仅限首次配置窗口、合成窗口检查和交接。

- 仅在用户选择个人工作区且本机尚未配置时，由 01 在启动器后台调用 [WorkspaceSetup.open(directory)](src/main/java/org/quietcampus/desktop/WorkspaceSetup.java)。返回 `CompletableFuture<Boolean>`，宿主可在后台等待，成功新建为 true，用户取消为 false。启动器被中断时可在提交前 `cancel(false)`。提交期间等待宿主结果，不把可能已写入的配置报告为取消。已有工作区直接加载，不用该入口追加来源。
- `WorkspaceSetup.Directory.load()` 返回 `CompletionStage<List<WorkspaceSetup.Choice>>`。用户同意前不会调用。每个 `Choice(String id, String name, boolean direct)` 对应一个唯一的临时不透明标识、供人辨认的名称和私聊标记。相同名称由适配器提供可区分的展示名。界面只显示类型和名称，重复标识拒绝整次结果。请勿传入账号凭据。
- `Directory.create(List<Choice> selected)` 返回 `CompletionStage<Void>`，只在最后确认后于后台调用，参数是不可修改的非空选择。01 负责重新核对当前组织和目录映射、只读能力、启用时间及回溯上限、仅新建且拒绝覆盖、加密持久化和取消后释放映射。界面不请求凭据，不调用 DWS，无法替代宿主的权限校验。
- 操作步骤为选择个人工作区，核对当前组织，点“同意并读取目录”。默认不勾选来源。Ctrl + F 搜索名字或类型，向下进入列表，空格勾选。搜索不会清空已选，点“核对范围”查看全部选中来源。可返回修改，或勾选“我已核对上述范围，仅新建工作区”后确认。取消、空目录、异常、回执不明都不会自动提交，重试新建须再次明确勾选。
- [WorkspaceSetupChecks](src/test/java/org/quietcampus/desktop/WorkspaceSetupChecks.java) 仅用合成回调。200% 缩放通过 6 项测试，覆盖 1,200 个长名称选项、窄屏、键盘筛选、清空及回退、同意门槛、空目录、重复标识、读取取消和迟到结果、保存中互斥及失败重试。截图在 `desktop/target-desktop/ui-checks/` 的 `setup-consent.png`、`setup-selection.png`、`setup-review.png`、`setup-narrow.png`。未读取真实组织、目录或个人数据。

## 2026-12-30 正式工作区与启动器

桌面由 03 负责。全部验证使用合成样本。未登录、未读取个人数据、未运行真实前台采样，也未向系统托盘添加图标。正式入口与旧演示在不同的 JavaFX 启动流程中运行。

### 给 01 的集成约定

- [WorkspaceLauncher.open](src/main/java/org/quietcampus/desktop/WorkspaceLauncher.java) 接收 `Starter`。选择前不访问工作区，后台调用 `WorkspaceWindow.Handle start(Mode mode) throws Exception`。按 `OFFLINE`、`PERSONAL` 创建隔离的宿主并返回窗口句柄。加载失败时由宿主清理未移交的资源，启动器显示通用错误并可重试。返回的 `CompletionStage<Void>` 在取消或选中的窗口关闭后完成。加载时退出会中断启动线程，宿主需响应中断。不要在此调用独立启动 JavaFX 的旧演示。
- 独立体验入口（例如宿主 `--practice`）在 `open` 返回后调用 `handle.markOffline()` 标识合成数据。它只修改窗口标题和左上角标识，数据隔离和关闭真实监测仍由宿主负责。
- [WorkspaceWindow.open](src/main/java/org/quietcampus/desktop/WorkspaceWindow.java) 接收 `WorkspaceSnapshot initial, Clock clock, WorkspaceHost host`。句柄提供 `ready()`、`closed()`、`publish(snapshot)`、`restore()`、`close()` 和 `notifyUrgent`。避免在 FX 线程阻塞等待。主动退出会在后台执行一次宿主 `close()`，仅隐藏到托盘时不会执行。
- [WorkspaceSnapshot](src/main/java/org/quietcampus/desktop/WorkspaceSnapshot.java) 支持四、六、八、九参构造。依次为 `revision, items, tasks, states`，追加 `settings, focus`，追加 `activity, flags`，最后可追加 `deadlineCandidates`。每次推送或命令回执都按提交顺序使用更高版本的完整快照。读取失败可异常完成以保留上次快照。单个来源失败仍须带上允许读取的缓存及真实状态，删除的范围不会从旧版本补回。候选可用 `TaskProcessor.deadlineCandidates(id)`，若该任务没有候选映射，才回退到当前任务和原始记录的结构化截止。界面不猜测日期。
- [WorkspaceHost](src/main/java/org/quietcampus/desktop/WorkspaceHost.java) 默认只读，`capabilities()` 声明可用命令。后台调用 `execute(WorkspaceCommand)`，宿主复核权限、任务身份和版本，负责持久化、异步刷新与重试。刷新、完成和重开、截止确认、提醒、专注、设置对应 `Refresh, Status, Deadline, Reminder, Focus, Settings`。已配置来源还可传 `SourceActivity(paused, syncing, canPause)`，宿主实现 `setPaused(SourceKey, boolean)`。暂停不等于清空记录。无来源、未初始化、失效、断连、同步中及已同步为空均有独立说明。
- 手工任务单独启用 `supportsManualTasks()`，保留原命令种类。宿主实现 `createTask(UUID id, String title, Optional<Instant> dueAt)`、`editTask(Task expected, String title, Optional<Instant> dueAt)`、`cancelTask(Task expected)`，均返回 `CompletionStage<WorkspaceSnapshot>`。只允许编辑或取消无平台依据的 OPEN、COMPLETED 任务。提交失败后同一表单只允许用冻结的原始字段与 UUID 重试。宿主须复核任务版本，再交给 `LocalTaskEditor`。
- [SourceActivity](src/main/java/org/quietcampus/desktop/SourceActivity.java) 可追加 `Live live, SourcePreferences preferences, boolean canConfigure, boolean canLabelContact`。只有私聊对端可以标记身份。群来源须使用七参构造并传 `canLabelContact=false`，界面只显示别名。六参构造按私聊兼容，三参构造关闭设置和角色标记。配置回调 `configureSource(SourceKey source, SourcePreferences expected, SourcePreferences desired)` 返回完整快照，宿主必须再次校验范围、角色权限和原值。名称只用于显示与搜索，授权和定位始终使用完整 key。监听状态和最近读取结果分开显示。
- `MessageFlags(privateChat, mentioned, importantContact, delivery)` 只传可信分类和规则最终分级。无需联系人名单。先推送工作区，再 `notifyUrgent(eventId, UUID)` 或 `notifyUrgent(eventId, ItemKey)`。非任务消息须有 URGENT 标记，静默消息只保留在收件箱。弹窗关闭不等于确认，确认不改变任务进度，`Reminder.snoozeUntil()` 为空表示确认。去重和延期由宿主持久化并在到期后重投。窗口在内存中按目标合并并保留最近 1024 个处理结果。
- [WorkspaceSettings](src/main/java/org/quietcampus/desktop/WorkspaceSettings.java) 保留五、九参，十参末尾为 `collectUsage`，旧构造及默认值均关闭统计。只在已保存同意且专注计时有效时由宿主创建 [ForegroundApps](src/main/java/org/quietcampus/desktop/ForegroundApps.java) 并调用 `start(Consumer<String>)`。一个实例限一次，撤销、专注结束、窗口退出时 `close()`。约每秒回调小写可执行文件名，空串须中断归属。首帧前、子进程不可用或关闭后 `available()` 为假。Windows 使用单个按需启动的系统 PowerShell 子进程，只读取前台模块基本名，不读取标题、路径、命令行或键盘内容。宿主负责将名称映射为本地别名、按时段累计并回传 `FocusStats`，不可用时仍可计时。

### 日常操作与复验

1. 在启动器选择“离线体验”使用合成数据，或选择“个人工作区”加载宿主已经配置的来源。选择失败可重试或退出。离线窗口左上角有明确标识。
2. Ctrl + 1 至 7 依次打开今日、收件箱、任务、简报、来源、专注、设置。F5 调用宿主刷新。Ctrl + F 搜索，向下键进入列表，Enter 阅读，Esc 返回或清除筛选。收件箱可按私聊、提及、重要联系人、静默分类筛选。
3. 详情中 Page Up、Page Down、Home、End 翻页。Ctrl + Enter 打开第一条关联项，也可直接点击其他关联项。Alt + 左方向键返回前次阅读位置并恢复筛选。冲突任务需主动选择候选时间才可确认。完成和重开只修改本地状态。
4. 紧急提醒默认隐藏标题，私聊始终仅显示通用提示。可打开任务或原文、稍后提醒、确认已读。关闭弹窗后可从底栏重开。默认关闭退出；开启托盘并成功安装后，关闭会留在后台，托盘可恢复或明确退出。无托盘时底栏提示关闭退出，顶部“退出”始终可用。
5. 在专注页选择时长，点“管理统计权限”进入设置。只有勾选“专注期间统计前台应用使用时间”并保存后才授权。取消勾选并保存可随时停止统计。自定义关键词每行一个。后台设置改变时保留草稿，需核对最新设置再保存。
6. 在任务页选择“新建任务”或按 Ctrl + N。截止按窗口时区填写，如 `2027-01-08 18:00`，留空表示无截止。时区跳时、回拨造成的无效或歧义时刻会被拒绝。编辑可改标题、改期或清空截止，保留完成状态。取消前需二次确认，记录仍保留。若提交后失去回执，直接点“重试”，关闭后请先刷新核对。
7. 来源页可核对未开启、连接中、实时监听、轮询补拉、需登录五种状态。在允许操作的来源下选择“来源设置”，本地显示名最长 128 个字符，清空可恢复默认名称。仅在核实私聊对端后勾选“重要联系人”或“教师来源”。编辑期间权限撤销会自动关闭旧对话框。
8. 今日、任务、收件箱和简报给通用标题补充单行预览，任务优先展示最近一条有正文的依据。原文搜索不受预览长度限制，提醒弹窗不会使用预览文本。

普通模块验证会清理本模块构建目录。随后单独运行可见窗口验收并保留合成截图。每组窗口测试独立初始化 JavaFX，须使用不同测试进程。

```powershell
& ./tools/dev.ps1 verify -Module desktop -Offline
$previousArgs = $env:MAVEN_ARGS
try {
    $env:MAVEN_ARGS = '-Dtest=WorkspaceDirectChecks,WorkspaceSetupChecks,WorkspaceLaunchChecks,WorkspaceChecks,InboxViewChecks -DreuseForks=false -Dsurefire.failIfNoSpecifiedTests=false -Dglass.win.uiScale=1.25 -Dqc.checkImages=true'
    & ./tools/dev.ps1 test -Module desktop -Offline
} finally {
    $env:MAVEN_ARGS = $previousArgs
}
```

截图只取测试进程的合成 JavaFX 场景，保存在忽略目录 `desktop/target-desktop/ui-checks/`。可查看 `launcher.png`、`workspace.png`、`workspace-dark.png`、`workspace-compact.png`、`workspace-links.png`、`workspace-sources.png` 和 `workspace-focus.png`。不加入版本管理。窗口测试覆盖 4,002 条合成记录、窄屏长文、跨日搜索、同号不同来源、静默与重复投递、异步结果乱序、暂停失败重试、设置冲突、显式统计授权与撤销、启动器重试及托盘替身。系统 PowerShell 管道仅使用固定合成返回值验证，真实桌面采样、原生托盘和个人宿主端到端由 01 根据授权另行联测。

新增合成截图同在上述目录。启动错误可见 `launcher-retry.png`，列表摘要和隐私弹窗为 `workspace-preview.png`、`workspace-notice.png`，统计授权为 `workspace-permission.png`。手工任务和来源可查看 `workspace-create.png`、`workspace-live.png`、`workspace-source-settings.png`、`workspace-group.png`。

### 10:55 实测结果（A–P）

首轮普通验证通过 desktop 39 项、core 99 项。完成手工任务和来源权限后，以上离线模块验证通过 desktop 55 项、core 215 项。125% 的三组窗口检查分别通过正式窗口 24 项、独立启动 1 项、旧演示 21 项，零失败或跳过。200% 缩放的正式窗口 24 项也通过。旧入口另用预构建的 app 依赖、最新 desktop/core 类，在 `desktop/target-desktop/` 下全新临时目录执行 `Main --ui-smoke`，输出 `UI_SMOKE_OK items=3 filtered=2`。未重新构建全工程，未打开任何已有演示库。已修正断连文案兼容、只读窗口隐藏的创建按钮和表单校验提示。暂无需用户参与的事项。

## 旧演示与夜间验收记录

2026-12-30 北京时间 02:01。03 已完成桌面第一批开发、本地任务保存与刷新联调。只修改 `desktop/`，未暂存、提交或切换分支。使用离线模拟快照，无账号、真实平台请求或外部模型调用。

## 供 01 集成

六参入口的 `changeStatus` 可直接传实现 [TaskCommands](src/main/java/org/quietcampus/desktop/TaskCommands.java) 的对象。01 的 `TaskUpdates` 已实现该接口，需传对象本身，包装成 `updates::apply` 会丢失刷新能力。旧版普通 `BiFunction` 仍仅支持保存。收件箱 → 本地任务右上角的按钮以“刷新本地任务”开头，成功后显示“已刷新本地任务”与总数。

[InboxWindow](src/main/java/org/quietcampus/desktop/InboxWindow.java) 保留原三参数 `showDemo(items, state, smoke)`。四参数 `showDemo(items, tasks, states, clock)` 和五参数版本（末尾加 `boolean smoke`）也只读。01 的 `Main` 已接入六参数版本。

```java
InboxWindow.showDemo(items, tasks, states, clock, smoke, changeStatus);
```

- 在 JavaFX 启动前调用一次。传入已读取的 `List<RawItem>`、`List<Task>`、`Map<SourceKey, SourceState>` 及带显示时区的 `Clock`。未同步或已同步为空的来源也应保留状态。缺失状态显示为未知。
- `changeStatus` 的类型为 `BiFunction<Task, Task.Status, CompletionStage<Task>>`。在工作线程传给宿主原始任务和目标状态。仅允许 `OPEN ↔ COMPLETED`，保留其余字段。宿主负责持久化，返回保存后的任务。当前绑定为 `workspace.changes()`，无其他待接回调。
- 按 UUID 防止重复提交。只有回执和预期任务完全一致才更新界面。失败保留原状态并按任务提示，遇到并发修改可按 F5 重读。关闭窗口后忽略迟到回执，已经接受的写入交给宿主完成。原始平台进度始终独立。
- `TaskCommands.reload()` 异步返回完整的本地任务列表，每个 ID 一条。刷新与保存互斥，刷新中不重复排队。成功时重新建立任务和原文的关联，保留当前搜索、截止筛选和选中身份。选中任务消失时回到首条匹配项，窄屏退出原详情。失败、空返回值、重复 ID 均保留旧列表与冲突提示。成功返回零条才清空任务列表，刷新按钮仍可用。
- 窗口每 30 秒按时钟检查跨日与截止变化，不轮询数据库。刷新只读取本地任务。来源记录和同步状态仍是启动快照，需重启后读取。主题和筛选只保留在当前窗口。

## 操作

在仓库根目录运行 `& ./tools/dev.ps1 demo -Offline`。窗口始终标明“模拟数据”。

| 操作 | 方式 |
| --- | --- |
| 今日、收件箱、来源状态 | Ctrl+1、Ctrl+2、Ctrl+3 |
| 搜索与筛选 | Ctrl+F 聚焦。空格分隔多个条件，同时匹配标题、正文、来源、类型、状态或优先级。可叠加“仅看有截止时间”。Esc 或“清空”恢复 |
| 浏览与阅读 | 搜索框按 Enter 或 ↓ 进入列表。↑ ↓ 选择，Home / End 到首尾，Enter 阅读，Esc 返回。低于 800 逻辑像素时，点击条目或按 Enter 单独打开详情 |
| 本地完成或重开 | 在“今日”或“收件箱 → 本地任务”打开详情，点击“标记完成”。也可在阅读区按 Tab 聚焦按钮，按空格执行。提示中的“查看任务”可跳到刚才的任务，点击“重新打开”恢复 |
| 刷新本地任务 | 其他窗口保存后，在“收件箱 → 本地任务”点击“刷新本地任务”，或在窗口内按 F5。刷新期间可切换选择、调整搜索，回执按此时的选择与筛选显示 |
| 来源核对 | 底栏显示整体状态。多来源时，在状态页点击“查看此来源的记录”按完整来源键筛选。Esc 清除限制 |
| 明暗主题 | Ctrl+D 或右上角按钮 |

今日优先展示紧急任务、今日截止和近期过期事项。还包含待确认、两天内即将截止的事项、无截止的待办及当日采集的简报。原始记录随可见任务展示。来源的截止更早时仍独立列出，提示核对差异。完成本地任务后，同截止的依据不会重新出现在今日待办中。收件箱保留全部来源原文和单独的本地任务列表，原文按采集时间倒序。采集时间和截止时间分别标注。已过截止不代表已完成。

## 离线验收

| 时间 | 结果 |
| --- | --- |
| 01:17、01:52 | 首轮修改前后 `& ./tools/dev.ps1 verify -Module desktop -Offline` 均通过。01:52 desktop 30 项、core 83 项，无失败或跳过 |
| 01:24、01:30、01:47、01:53 | `& ./tools/dev.ps1 ui-smoke -Offline` 验证了原入口、带任务快照的入口、带异步回调的入口。最后一次在键盘焦点和采集时间显示调整后复验通过。窗口校验来源 3 → 2 → 3 条及选中项，切换本地任务后返回原文并关闭，输出 `UI_SMOKE_OK items=3 filtered=2` |
| 01:29、01:44 | 过程中的两次 ui-smoke 分别遇到 storage-sqlite 迁移测试和 app 跨页修订冲突测试未通过。上游修改后已复验通过，未在 desktop 绕过任何测试 |
| 01:33–01:51 | 在 100%、125%、150%、175%、200% 输出缩放分阶段检查合成窗口。修复跨日简报消失时误切详情、操作按钮上 Esc 误清空筛选。最后一次 125% 通过 17 项窗口测试及 30 项普通测试 |
| 01:43 由 01 验证 | 01 在独立模拟库运行 `& ./tools/dev.ps1 task-smoke -Offline`，通过两次启动的保存、重开、来源不变检查。见[主对话记录](../docs/tasks/01-night.md) |
| 01:55–01:59 | 刷新联调前模块验证通过。新增异步刷新互斥、无效结果、空列表、关闭、冲突后重试与选择保持验证。125% 缩放下 39 项普通测试和 21 项合成窗口测试通过。检查了 380×480 窄屏刷新入口、空任务后重新填充和 940×630 下按新顺序保持选中身份 |
| 02:00–02:01 | 刷新联调后 `& ./tools/dev.ps1 ui-smoke -Offline` 输出 `UI_SMOKE_OK items=3 filtered=2` 并自动退出。200% 缩放下 39 项普通与 21 项窗口测试均通过。最后 `& ./tools/dev.ps1 verify -Module desktop -Offline` 通过，desktop 39 项、core 99 项，零失败和跳过 |

窗口检查覆盖 380×480 窄布局、横跨 800 像素的缩放切换、中文长标题和长正文、明暗主题、键盘焦点、4,000 条合成记录与重复修订、来源失败、同名范围隔离。使用伪回调检查任务切换、重复点击、乱序返回、异常与重试、关闭后的迟到回执。未做真实账号或真人体验测试。

需要显示环境的测试使用以下命令显式运行。普通模块构建不启动 JavaFX。可附加 `-Dqc.checkImages=true` 将本测试生成的场景图放到忽略目录 `desktop/target-desktop/ui-checks/`，不截取其他窗口。

```powershell
$previousArgs = $env:MAVEN_ARGS
try {
    $env:MAVEN_ARGS = '-Dtest=InboxViewChecks,AgendaTest,TaskActionsTest -Dsurefire.failIfNoSpecifiedTests=false -Dglass.win.uiScale=1.25'
    & ./tools/dev.ps1 test -Module desktop -Offline
} finally {
    $env:MAVEN_ARGS = $previousArgs
}
```

## 待协调

01 已在[窗口与重启验收](../docs/tasks/01-night.md)记录独立连接改标题后通过按钮和 F5 重读，筛选、选中项、来源记录和同步进度均保留。暂无技术阻塞或需本人操作的事项。请 01 在集中体验时一并收集今日优先顺序、简报阅读和本地完成提示的反馈。

## 12 月 30 日离线扩展示例界面

WorkspaceHost.extensions() 默认关闭。WorkspaceExtensions 的检查、显式加载、同步、准备、单次确认和只读核验由界面从后台调用。设置页用宿主能力决定是否展示。WorkspaceChecks 在 125% 缩放通过 33 项，含合成选择器和权限检查。此时尚未接到应用层的真实示例包。规则预览已有数据契约，宿主接线另行记录。

## 单线接入规则预览

WorkspaceTools 预览与保存共用校验，后台比较当前规则和草稿。编辑、放弃和加载新值都会使旧回调失效。125% 正式窗口 WorkspaceChecks 34 项通过。宿主和独立示例 JAR 接入详见 app/HANDOFF.md。

## 12 月 31 日 · 手写正文

手写模式标题、正文与常用中文标点优先 STKaiti、KaiTi，按字形回退；数学排版、打印及拉丁字母选字路径保持原样。未加界面、未下载或打包字体。仅复用第七轮[既有调研](../docs/research/paper-r7.md)及本机字库。对照首两行中文像素的红色分量低于 195 的部分累加差值。旧行楷、华文楷体、楷体、华文仿宋相对值 1.000 / 0.652 / 0.655 / 0.542，这是局部墨迹深度指标，不能换算成笔尖直径。选择 B 保留楷书笔势，机器缺字时可能有差异。不对字形做形态侵蚀，避免细笔断开。其他机器与整页流式换行需另核对。

`& ./tools/dev.ps1 verify -Module desktop -Offline` 前 84、后 88 项通过。另用以下命令在项目根目录复现同一份合成物理笔记，输出目录必须是新目录。比较用 P0 不进入应用。4 个版本的预览、PNG 及 PDF 逐像素读回一致。完整页为 A4，局部对照为 3:4。依赖已构建的应用依赖目录和 JDK 21 或更新版本。

```powershell
$cp = 'desktop/target-desktop/classes;app/target-app/dependency/*'
$run = 'target-night31/pen-' + [guid]::NewGuid().ToString('N')
New-Item -ItemType Directory -Path $run | Out-Null
javac --release 21 -encoding UTF-8 -cp $cp -d $run tools/p0/paper-r6/src/org/quietcampus/desktop/PaperPdfReadback.java tools/p0/paper-night/PenComparison.java
java '-Djava.awt.headless=true' -cp "$run;$cp" org.quietcampus.desktop.PenComparison "$run/proof"
```
