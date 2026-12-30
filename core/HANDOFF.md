# 02 核心框架交接

平台规则须记录可信标识、跨入口状态、去重反例和操作回执证据。 平台开发前执行根 AGENTS.md 的调研与验证要求，交接附[验收清单](../docs/tasks/coordination.md#平台调研与集成验收)所列证据和后续任务。

## 12 月 30 日 · 两类模型答复

小测入口为 `new QuizExchange(QuizReview, UUID)`，先 `markdown()`，收到答复后向 `draft(json, fresh)` 传入独立重读的有序试卷。桌面本地展示通过 `reply(json, fresh)` 同时核对选项标识与显示值。只限没有平台绑定的本地练习可以走 `practice`。作业用 [AssignmentExchange](ASSIGNMENT.md)，对格式、缺失材料、未经核对的实测声明分别拒绝。两个入口都不联网、不执行动作、不写文件。

兼容新增 [QuizDraft](../plugin-api/src/main/java/org/quietcampus/api/QuizDraft.java)，未改动现有插件的抽象方法。模型输出不能提供操作或控件地址。详细样例见[插件文档](../docs/architecture/plugins.md)。`verify -Module core -Offline` 的 299 项与 `verify -Module plugin-api -Offline` 构建通过。平台回填、截图、账本和模型实测由 01 独立验证。

## V 今日简报与 T–V 最终验收

11:12 `& ./tools/dev.ps1 verify -Module core -Offline` 基线 215 项，收尾 233 项全通过，失败、错误和跳过均为 0。本轮仅在 core 用合成数据、内存元数据与任务仓储验证，不调用外部模型或平台。01 接入私有工作区和 UI。不涉及用户操作。

```java
var message = new DailyBriefing.Message(item, marksByKey.get(item.key()), context, decision);
var report = new DailyBriefing(clock).build(messages, tasks);
var counts = report.counts();
String overview = report.summary();
```

- `messages` 传同一已授权视图的完整消息和状态集合，包含已读、普通和已归档的记录，不能预先只保留未读重要消息。已在宿主计算重要性时可使用三参构造 `Message(item, mark, important)`。同记录键的旧版只取最新，跨平台、账号、范围的本地同号分别处理。不一致的记录与标记要求刷新。
- `important()` 为未读、未归档的重要消息，按采集时刻倒序，标题和短摘要只在受保护的 UI 展示。`summary()` 只给计数。不会把任务或消息写回仓储。用户直接创建的无证据任务照常参与。带证据的任务至少需要一条当前范围内未归档的证据，全归档时不在简报重现，不删除任务或影响独立提醒。
- `confirmation()` 优先列待确认，其他开放任务按注入时钟的本地日期分组。`today()` 含今天已过的时刻，`soon()` 为今天之后且尚在未来 24 小时内的到期项，构造时可传 Duration 调整。三组任务不重复。跨日、手工跟进、归档后修订及跨账号同号均已回归。

## U 消息人工跟进

11:10 阶段 `& ./tools/dev.ps1 test -Module core -Offline` 226 项通过。宿主先核实用户选中的来源、消息和修订仍是当前已提交记录，完成 `processor.project(item, context)`，再由用户确认调用下列接口。

```java
var result = processor.followUp(item, context, title, dueAt);
var snapshot = result.snapshot();
db.putProcessorState(processor.exportState());
// 用户确认编辑后，沿用实际显示的快照及版本
if (result.editable()) {
    var changed = processor.editFollowUp(snapshot, nextTitle, nextDueAt);
    db.putProcessorState(processor.exportState());
}
```

自动任务原样返回，`created()`、`editable()` 都为 false。只有处理器明确登记的单条原始证据跟进才能编辑，可用 `processor.isFollowUp(task)` 决定入口。来源修订只前移证据版本，标题、截止和用户完成决定按人工设定保留。用户需要完成或重开时仍走 LocalTaskActions。来源、证据、绑定、版本不匹配时拒绝覆盖。缺失配套处理器状态不根据正文、标题或字段相似认领编辑权。任务和处理器状态是两次写入，宿主应串行保存，保存失败时保留内存状态并报告，不重建空处理器。

## T 收件箱的已读与归档

11:08 阶段 `& ./tools/dev.ps1 test -Module core -Offline` 220 项通过。01 在后台把同一用户的私有加密库接入如下。

```java
var marks = new InboxMarks(keys -> {
    var batch = db.metadataBatch(keys);
    return new InboxMarks.Batch(batch.version(), batch.values());
}, (version, changes) -> db.updateMetadata(version, changes, Set.of()));
var state = marks.observe(committedItems);
var read = marks.change(state.get(item.key()), InboxMarks.Action.READ);
var archived = marks.change(read, InboxMarks.Action.ARCHIVE);
var restored = marks.change(archived, InboxMarks.Action.RESTORE);
```

每次按完整 ItemKey 和修订观察已提交记录。高修订重回待阅，恢复仅解除归档，原有阅读状态保留。批处理用 `change(displayedMarks, action)`，传入用户看到的 Mark，不能在提交旧指令时替换成刚读到的新状态。读写中断、损坏或多实例竞争均上抛，重载后核对。每批一次读取、至多一次原子提交，使用 `inbox.marks.v1.` 前缀下的 64 个分片。键和记录都不含消息正文或来源明文。2,000 条合成记录已验证同一批次读写和重放零额外写入。状态更新不修改平台和原始记录。

## P 用户主动核对潜在重复任务

10:51 `& ./tools/dev.ps1 verify -Module core -Offline` 215 项全部通过，无失败、错误或跳过。再次执行 `& ./examples/campus-extension/build.ps1 -Verify`，实际扩展 JAR 的三种能力、同步、回执、防重、关闭与重开均通过。

01 在后台收到用户的核对请求后，从同一份已提交数据取得选中快照、任务列表与证据。每个证据使用 `new DuplicateReview.Evidence(item, context)`，按 `item.key()` 索引。示例为 `new DuplicateReview(rules).suggest(selected, snapshots, evidenceByKey, 20)`。返回已排序的不可变候选，展示 `candidate()`、`similarityPercent()` 及 `reasons()`。不会修改任何仓储、自动映射或任务，不能作为执行授权。

仅核对活跃、有完整证据、同账号匿名别名及同可信课程标识的任务。宿主须保证不同账号不共用别名，课程别名不代替可信映射。不同可信任务号、不同章节序号、签到、个人回执、缺失或不可信证据均排除。只接受结构化作业、测验或可信老师的任务要求。标题按归一化后的相邻双字组合计算 Dice 相似度，默认阈值 75%，只返回指定上限的结果。建议中标明截止相同、冲突或缺失，原有自动合并仍须课程与任务双标识。

合成测试 2,000 条同名任务（含 500 条其他账号），用户选一条，取前 20 项，预热 4 轮后 11 轮本机中位数 112.02 ms。未计数据库读取和 GUI，宿主在后台运行。JUnit 验证逆序输入排名不变且不跨账号。复现命令如下。

```powershell
& 'C:\Program Files\Java\jdk-25\bin\java.exe' -Xms128m -Xmx512m -cp 'core/target-core/test-classes;core/target-core/classes;plugin-api/target-core/classes;domain/target-core/classes' org.quietcampus.core.ReviewMeasurement
```

本轮未接入真实账号、外部模型或平台写操作，无需用户操作。01 负责最终宿主接入、私有存储与全工程验收。

## N、O 手工任务与来源分组

10:47 N 模块阶段 204 项通过。后台实例 `var editor = new LocalTaskEditor(store)`，新建 `var task = editor.create(intentId, title, dueAt)`，改为无截止 `var changed = editor.edit(task, newTitle, Optional.empty())`，取消 `editor.cancel(changed)`。用户每次新建意图生成一个 UUID，同一次原样重试沿用该 UUID。只处理无平台证据的 OPEN 或 COMPLETED 任务。重复确认仅接受紧邻版本且全字段与目标一致的结果。取消保留原字段。编辑竞争、写后回执丢失、伪造无证据快照、完成状态与提醒均已验证。

10:49 O 模块阶段 209 项通过。按用户创建 `var groups = new LocalGroups()` 或 `new LocalGroups(decryptedState)`。设置 `groups.assign(source, verifiedSender, new LocalGroups.Labels(important, teacher, Optional.of(alias)))`，使用 `var match = groups.resolve(source, verifiedSender, baseContext)`。规则调用 `match.context()`，本机展示 `match.courseAlias()`。读取与移除分别用 `labels` 和 `remove`。匿名发送者必须来自可信上游，不能从正文、群昵称或转发信息推断。空发送者角色只作用于私聊，课程别名可在同来源继承，不能升级为可信课程映射。来源及发送者采用摘要，`groups.exportState()` 含课程别名，宿主必须按用户加密认证后才能持久化。

## M 重启投影及验收

10:45 执行 `& ./tools/dev.ps1 verify -Module core -Offline` 199 项通过，失败、错误、跳过均为 0。建议 01 在 `PersonalTimeline.project` 只需要分类的循环内用 `MessageDecision decision = processor.project(item, context)`，处理完一批再保存一次状态。相同或旧修订在校验可信映射、同版摘要后只按当前规则重算显示判断。新证据和更高修订仍按正常流程处理。无修改时复用已编码的状态。

只在同一已提交收件箱、配套任务库和处理器状态内使用 `project`。此路径不检查已知任务是否被其他进程改写或删除，也不返回现时任务状态。处理器重建、迁移或需当前任务快照时保留完整 `process` 验证。是否允许即时投递仍须核实当前任务状态、历史水位与送达回执。

在项目根目录完成模块 verify 后可运行以下测量。

```powershell
& 'C:\Program Files\Java\jdk-25\bin\java.exe' -Xms128m -Xmx512m -cp 'core/target-core/test-classes;core/target-core/classes;plugin-api/target-core/classes;domain/target-core/classes' org.quietcampus.core.ReplayMeasurement
```

本机 JDK 25 合成内存仓储，2,000 条记录含 1,500 个任务和 500 条回执。两条路径各预热 4 次，再交替先后顺序测 11 对。每次计入状态恢复、重放、分类核对与导出。中位数 `process` 为 37.87 ms、1,500 次任务读取，`project` 为 32.60 ms、0 次任务读取。两者均 0 写入，分类和导出状态相同。JUnit 另用 1,200 条记录断言读写次数及结果，不断言机器速度。上述数字不是实际 SQLite、加密或 UI 的端到端延迟。

## K、L 中文规则与历史提醒

10:41 K 完成，阶段测试 187 项通过。局部否定紧急词不压制后续真正紧急信息，辟谣和签到回执不生成行动。私聊和明确提及保留优先。改期排除废弃旧时间，缺失时刻保持待确认。

10:43 L 完成，`& ./tools/dev.ps1 test -Module core -Offline` 195 项通过。手工完成后重放不写入，重新分类保留完成，撤回及取消后旧修订不会复活。建议 01 在更换规则前按已展示来源分别调用 `processor.suppressHistory(items)` 并将 `exportState()` 与新设置配套保存，再重建处理器。新状态 V2 可读 V1。新规则分类正常显示，规则命中所触发的新即时提醒还要检查 `processor.allowsImmediate(item)`。该方法只做历史和非活跃证据拦截，不替代确认任务状态、时效、已排队租约和送达防重。高于水位的新修订可以重新评估。临期计划仍由 ReminderPlanner 独立重算。

## P6 独立扩展 H–J

10:39 模块 `& ./tools/dev.ps1 verify -Module core -Offline` 183 项全通过，另执行 `& ./examples/campus-extension/build.ps1 -Verify` 两次，均输出 `PASS API 1 | 3 providers | 2 course pulls + replay | 2 verified commands | close + reload`。实际生成 JAR 不在宿主类路径上，验证仅输入、仅输出、双向、重放、错误账号、核实回执、移动文件和重开。见[示例接入及限制](../examples/campus-extension/README.md)。

宿主使用 `try (var extensions = TrustedPluginLoader.open(List.of(trustedJar)))`，先检查 `problems()`，再通过 `catalog().enable(id)` 逐一显式启用。损坏、版本错误、缺失提供者、隐式依赖、重复路径及 ID 均有错误隔离回归。仅运行已审核的本地可信代码，加载即能执行构造器，类加载器不是权限沙箱。关闭前等在途调用结束。不改根 POM、app 或 plugin-api。无真实来源、模型或持久化执行。

## P6 模拟命令和防重

10:33 G 已通过 `& ./tools/dev.ps1 verify -Module core -Offline` 共 178 项。用 `new RuleTrial(clock, settings).compare(item, context, proposed)` 在同一时刻比较 `current()/proposed()/changes()`，不修改线上配置和任务。建议入口 `new SuggestionService(rules)` 默认关闭。显式配置形如 `new SuggestionService(rules, approvedSources, advisor, capacityPerSource)`，只对已授权来源的非私聊通知、作业和行动要求，发送分类枚举及紧急、有截止、截止需核实三个布尔值。顾问只返回固定提示枚举，不可更改原规则判断、权限或任务。调用 `evaluate(item, context)` 取 `local()/status()/hint()`。失败、中断、过时、无授权、超过容量均回退本地。`revoke(source)` 和 `close()` 作废在途结果。按来源记录键和修订号在实例生命周期内去重，不跨进程持久化。仅与内存顾问联调，无模型客户端、外部发送或费用。

10:31 E、F 已联调。`& ./tools/dev.ps1 test -Module core -Offline` 共 168 项通过，包含 40 个并发操作竞争、禁用再启用、过期和撤权、任务版本变化、参数替换、处理中断、写入失败、进程重启、回执不一致等。仅使用合成插件和共享内存防重替身，生产存储由 01 适配。

```java
var commands = new ActionCommands(catalog, taskStore, journal, clock,
        Map.of(approvedDemoSource, Set.of("offline.archive")), lookup);
var grant = commands.authorize(displayedSnapshot, immutableRequest, expiresAt);
ActionJournal.Entry result = commands.execute(grant);
// 异常退出后，仅查独立回执，禁止自动重发
ActionJournal.Entry checked = commands.reconcile(operationId);
```

- 仅用户逐条确认后才允许宿主授权。四参构造默认拒绝所有操作，带白名单的构造也仅接受开启的 DEMO 输出能力、指定完整来源及动作、目标属于当前 OPEN 且 AGENT_CANDIDATE 的已提交快照。授权不可跨实例，禁用再启用仍失效。`revoke(grant)` 返回是否在派发前撤销成功。最终派发前再次检查授权、过期时间和任务快照，检查与插件调用无法组成跨系统事务。撤权不承诺撤回已派发操作。
- `ActionJournal` 实现要在同一用户私有存储的一个事务内判断操作号唯一且相同 effectKey 未被占用，并持久化 PENDING，只有首次成功的调用返回 true。按 Entry 全字段原子比较后提交 `expected.transition(next)`。禁止将记录简化为最后一个操作号。操作号绝不复用，同一完整目标和动作跨参数及任务版本防重，只有明确 NOT_SENT 才允许新的操作号。保留未知和处理中状态，不能靠过期、重启或换号释放。仅存操作号、摘要和枚举，摘要仍属私有数据。
- `lookup` 是 `ActionCommands.ReceiptLookup`，接收 UUID，独立只读返回 `Optional<ActionCommands.Receipt>`，核对操作号、目标、动作、结果。不能用请求现场伪造回执。未确认时保留 PENDING 或 UNKNOWN，独立核实后才能转为终态。本服务不自动完成任务，不启用真实输出。

## 长期目标首组 · 规则、任务与提醒

10:27 A–D 模块离线验收通过。`& ./tools/dev.ps1 verify -Module core -Offline` 共 152 项，失败、错误、跳过均为 0。仅在 core 内用合成数据、内存任务仓储及固定时钟联调。没有联网、平台写入、桌面或 SQLite 端到端验证。

宿主在后台为每位用户、每个任务仓储共用一个处理器。只传已提交的原始记录，接入示例如下。

```java
var settings = RuleSettings.defaults();
var rules = new CampusRules(clock, settings);
var processor = restoredState.map(s -> new TaskProcessor(taskStore, rules, s))
        .orElseGet(() -> new TaskProcessor(taskStore, rules));
var result = processor.process(item, context);
if (result.changed()) refreshTask(result.saved().orElseThrow());
String checkpoint = processor.exportState();
var plan = new ReminderPlanner(clock, settings.urgentWindow()).plan(taskStore, focus);
```

- `restoredState` 是本用户配套的 `Optional<String>`。消息处理和人工决议在同一串行队列中执行，宿主在每次成功处理后保存状态，包括没有改动任务但修订号前进的情况。默认仅内存。导出串含修订、标识摘要、时间、人工决定和证据状态，不含标题、账号或正文原文。编码和校验和不提供保密性，如获准落盘，由 01 加密认证后放入私有存储。若使用偏好分片，注意 04 单值 1024 字节、每空间 128 键的限制，先校验容量再按版本整批替换，禁止截断。状态二进制上限 16 MiB。任务与宿主状态非同一事务，支持丢失一次写入回执后原样重试。版本或证据不配套时保留原任务并上抛冲突，请重新载入匹配状态，不要清空后覆盖。
- `context` 的 `courseId` 与 `trustedTaskId` 必须是用户范围内已核实的稳定映射，同时齐全才跨插件和账号别名合并。未经映射仅按完整来源键与本地记录键更新，不从标题、课程名、日期猜测。主动撤回与仍有效的证据共存时保留任务并请求确认。多条时间候选按最早时刻提醒，证据保留原顺序。变更来源映射、外部编辑或并发写入不静默覆盖。
- 用 `processor.deadlineCandidates(task.id())` 展示候选。用户确认时调用 `processor.resolve(displayedSnapshot, chosenDueAt)`，返回最新快照，随后再次导出状态。`Optional.empty()` 明确选择无截止。用户决定和本地完成保留，`LocalTaskActions` 继续只做本地完成切换。
- `plan(Collection<TaskStore.Snapshot>, focus)` 与 `plan(taskStore, focus)` 可选。每次重算只把未来两小时内（可配置）的活跃任务放入 `urgent()`，到达截止点转入逾期，不推定完成。`briefing()` 的 `OVERDUE/TODAY/TOMORROW/LATER/UNDATED` 均有列表。`deferred()` 是专注时暂缓展示的简报项，不重复发送。宿主按 `nextEvaluation()`、新提交或专注切换重算，主程序负责通知去重。即时消息的 `decision().delivery()` 和任务的时间判断分开。

01 负责应用装配、获准的加密与 SQLite 验证。当前无用户操作或待决策项。

10:18 A 和时间解析已就绪。联调前 `& ./tools/dev.ps1 verify -Module core -Offline` 99 项，阶段 `& ./tools/dev.ps1 test -Module core -Offline` 129 项通过。规则入口 `new CampusRules(clock, RuleSettings.defaults()).evaluate(item, context)`，上下文缺省用 `MessageContext.empty()`。时区取业务时钟。相对时间只锚定真实发送时间，缺年、缺日期或时刻、夏令时歧义不猜测。签到卡缺时效依据时降至简报。所有候选仅供本地决策，无平台操作。

## 第三批联调 · 2026-12-30 北京时间 02:01 已完成

- 01 为每个已授权的 `SourceKey` 保留一个 [SourceRefresh](src/main/java/org/quietcampus/core/SourceRefresh.java) 实例，构造方式为 `new SourceRefresh(scheduler, source, limits)`。首次 `request()` 立即启动，忙时只保留一个后续请求，复用同一只读阶段。补拉期间的新信号仍可合并到下一轮。完成回调在锁外执行。
- 只有 CURRENT 自动交接，每轮遵守传入的调度限制。其他停止原因或异常原样传给挂起请求。其他调用方已占用该来源、已关闭或调度容量已满时，返回异常阶段，不自动重试。只合并本实例收到的信号，不接管外部任务。
- `close()` 撤销挂起请求，返回零页 CANCELLED。运行中仅取消该实例所启动的具体轮次，保留调度器及其他来源。已进入提交的事务仍按原有规则完成。旧调度 API 保留，无定时轮询、无新增真实监听。
- 02 执行 `& ./tools/dev.ps1 verify -Module core -Offline`，基线 83 项，阶段 93 项，最终 **99 项通过，0 失败、0 错误、0 跳过**。新增 16 项覆盖 100 个并发信号合并、连续交接、六类非 CURRENT 结果、存储失败、外部占用、关闭与取消隔离、回调重入和交接失败。02 仅使用内存与合成样本。01 另已确认应用侧 500 个合成信号只追加一次补拉，含 SQLite 临时库。未做真实平台验证。
- 无待协调或阻塞项。仅修改 `core/`，未暂存、提交或改动自动化。

## 第二批联调 · 2026-12-30 北京时间 01:47 已完成

- 新增无参 [RevisionConflictException](src/main/java/org/quietcampus/core/RevisionConflictException.java)，异常只含固定错误类别。补充 [InboxStore.commit](src/main/java/org/quietcampus/core/InboxStore.java) 契约。04 仅在确认同版冲突且整页已回滚时抛出该异常。已核对 04 当前实现的字段比较、按键核对顺序和回滚异常处理。
- [SyncService](src/main/java/org/quietcampus/core/SyncService.java) 按完整 `ItemKey` 和 `revision` 校验当前页，只有 `observedAt` 可以改变。任意同版的类型、标题、正文、截止或进度不符都拒绝整页，即使中间夹着更高修订。仅保留当前页每个键和修订的首条引用，不调用 `InboxStore.items`。跨页比较由存储在事务中按键完成，已存更高修订时可忽略旧版。
- 同页冲突直接提交空记录的 INVALID_DATA。跨页冲突在整页回滚后使用原预期代次另做一次相同的空记录提交。保留原游标与成功时刻，不发成功事件，状态值改变时才发状态事件。调度器不计入成功页，不自动重试。01 可在来源修订正确后正常重开调度。
- 失败状态写入前再次检查取消、超时和中断。回滚不明、附带其他故障、代次竞争、空记录写入异常均上抛，无递归补写，不覆盖其他调用的新进度。
- `& ./tools/dev.ps1 verify -Module core -Offline` 联调前 70 项通过，01:45 为 80 项，01:46 最终 83 项，0 失败、0 错误、0 跳过。新增 [13 项修订冲突回归](src/test/java/org/quietcampus/core/RevisionConflictTest.java)，含拒绝扫描历史、失败保留与恢复、回滚后并发写入及取消。02 只使用合成数据和内存替身，具体 SQLite 与应用集成由 04 和 01 验证。无待协调事项。未改自动化，未暂存或提交。

## 第一批联调 · 2026-12-30 北京时间 01:41 已完成

按 01 分配新增 [TaskStore](src/main/java/org/quietcampus/core/TaskStore.java) 和 [LocalTaskActions](src/main/java/org/quietcampus/core/LocalTaskActions.java)。已核对 04 的 `SqliteTaskRepository`、01 的 `DemoWorkspace` 和 `TaskUpdates` 调用，签名一致，无待协调事项。仅改 `core/`，未暂存、提交或改动自动化。

- 仓储在 `org.quietcampus.core`，嵌套 `Snapshot`、`Query`、`Cursor`、`Page`，提供 `find`、`save`、`page`。创建传版本 0，更新传所读版本，已保存版本从 1 开始。直接重试相同内容可复用当前或上一版本。筛选区间左闭右开，指定任一时间边界排除无截止任务。页大小 1 至 200，截止时间升序，无截止排最后，同一时刻按标准 UUID 文本排序。只原样传回同库同查询的游标，任务集变化后从首页重读。
- 01 在后台线程调用 `new LocalTaskActions(store).setStatus(displayedTask, target)`。传入用户看到的完整任务，成功后用返回值刷新。只支持 OPEN 和 COMPLETED。全字段与目标相同直接返回，不写库。否则全字段须与展示值相同，再按本次读到的版本保存，仅替换本地状态。待确认、已取消状态作为输入或目标均抛 `IllegalArgumentException`。未知来源进度保持原值。
- 任务不存在或内容冲突时抛 `ConcurrentModificationException`，请刷新后让用户重新判断。写冲突只重读一次，目标所有字段一致才接受，不覆盖其他编辑。读写故障和取消原样抛出。传入的是 `Task` 而非带版本快照，如果展示后任务曾变化又完全恢复原值，接口按当前内容判断。读取到保存之间仍有乐观版本保护。
- 联调前后运行 `& ./tools/dev.ps1 verify -Module core -Offline`，基线 46 项，01:40 为 67 项，01:41 最终 70 项，0 失败、0 错误、0 跳过。新增 21 项本地状态操作和 3 项仓储值对象测试，覆盖双方同时完成、过期标题/截止/证据顺序与范围、目标状态相同但内容不同、重复请求、缺失、读写失败、取消、提交确认丢失和重开重试。02 仅使用内存替身及合成数据，具体 SQLite 和应用联测分别由 04、01 负责。

## 同步框架

2026-12-30 北京时间 01:33 已完成本轮交接。仅修改 `core/`，保留 `PluginCatalog.discover()`、现有构造器和 `SyncService.pullOnce(SourceKey)`。模块离线测试 46 项全过，无需用户操作。未暂存、提交或切换分支。

### 01 的接线入口

已对照工作树中的 `Main.syncDemo`，演示入口已调用新调度器。后续由 01 连接能力开关、授权来源选择、取消操作和事件刷新。处理调度结果时，建议将 `ExecutionException` 中的 `InterruptedException` 按中断传播，避免统一显示为存储错误。

宿主每套插件实例共用一个 `PluginCatalog`。下例在后台线程执行，`store` 是宿主提供的 `InboxStore`，`source` 是选定的演示 `SourceKey`，`refresh` 是快速投递刷新信号的 `Consumer<SyncEvent>`。长期运行时保留这些对象，在退出时按相反顺序关闭。不要在 JavaFX 线程等待结果、读取数据库或开关插件订阅。

```java
try (var plugins = PluginCatalog.discover()) {
    var sync = new SyncService(plugins, store, Clock.systemUTC(), CampusPlugin.Origin.DEMO);
    var limits = new SyncScheduler.Limits(12, Duration.ofSeconds(45), 3,
            Duration.ofSeconds(1), Duration.ofSeconds(8));
    try (var events = sync.subscribe(refresh);
         var scheduler = new SyncScheduler(sync)) {
        var round = scheduler.start(source, limits);
        // 其他线程可调用 scheduler.cancel(source) 停止这一轮。
        var result = round.toCompletableFuture().get();
        // 检查 result.stop()，按需重读 store.state(source) 和 store.items(source)。
    }
}
```

- `plugins.capabilities()` 返回以插件 ID 为键的只读快照，分别显示模式、拉取、推送、输出和启用状态。默认只开启 DEMO。LIVE 仍需宿主核对授权范围、隔离数据并显式 `plugins.enable(id)`，用 LIVE 服务拉取。启用本身不访问平台，不调用输出。
- 推送入口为 `plugins.subscribe(source, mode, onItem, onFailure)`。宿主保存并关闭返回的句柄。跨来源或空记录报告 INVALID_DATA。订阅建立和关闭都可能阻塞。禁用用 `plugins.disable(id)`，会取消该插件的拉取和退避，关闭订阅。再次启用需重新订阅。关闭整个目录后不可再启用。
- 调度器只启动指定的一轮，不自行轮询。按完整 `SourceKey` 互斥，覆盖同目录下其他调度器和单页入口。重复启动、禁用、调度器已关闭会同步抛出 `IllegalStateException`。其他账号和范围可并行。关闭调度器发出取消并拒绝新工作，宿主应在关闭存储前等已启动的轮次结束。
- 为限制批量补拉占用的连接和内存，每个调度器默认最多同时保留 8 个来源，包括退避及取消后未退出的轮次。可用 `new SyncScheduler(sync, maxActiveSources)` 调整。满额时同步抛 `RejectedExecutionException`，未启动的来源不入队，请由宿主在其他轮次结束后再发起。
- `PAGE_COMMITTED` 在成功页提交后发出，状态值改变时再发 `STATUS_CHANGED`，包括失败和恢复。事件仅含来源本机别名、代次和状态等元数据。回调在当前提交线程运行，多个来源可能并发。注销用返回句柄的 `close()`。仅用于视图刷新，不能替代可靠投递。

### 结果与边界

| 结束原因 | 处理建议 |
| --- | --- |
| CURRENT | 适配器报告本轮读完，不能据此推断完整历史 |
| PAGE_LIMIT、TIME_LIMIT、CANCELLED | 以后从最后一次成功提交的游标重开。不会自动将状态改成 CURRENT |
| RETRY_LIMIT | 仅对 UNAVAILABLE 指数退避。连续失败时等待翻倍至上限，成功后重置等待，重试总额在各页间共享 |
| LOGIN_REQUIRED、INVALID_DATA | 立即停止。恢复授权或修复数据后重新启动 |

`pages` 只计成功页，`lastCommit` 含本轮最后一次已提交状态，包括失败。空值表示本轮没有提交。外部中断、存储失败和过期写入通过阶段异常传递。循环检测包含本轮起始游标，拒绝循环页的数据并保留上一成功点。已访问的游标集合只在单轮内保留，跨轮次和进程仅靠持久化检查点续读。

达到总时限会中断插件或退避。若插件忽略中断，到期仍会报告 TIME_LIMIT，之前已取消则报告 CANCELLED。迟到响应无法写入。插件实际退出前仍占用来源和并发名额，宿主不能强杀插件线程。可用 `plugins.whenReleased(source).thenRun(...)` 在释放后恢复相应按钮或安排后续工作。它不预留下一轮，插件永不返回时也不会发出释放信号。读库、已开始的提交与其事件通知不会强行打断，可能超过时限。插件需设置自身 I/O 超时，存储应有合理的等待上限。

### 离线验证

`& ./tools/dev.ps1 verify -Module core -Offline`，开发前 7 项通过，01:33 最终 46 项通过，0 失败、0 错误、0 跳过。使用内存替身、合成插件、可推进时钟和真实中断，覆盖短空页、循环、重启、重复投递、范围隔离、取消、退避、启停、写入失败和事件顺序。故障用例产生预期的脱敏观察者警告。02 未运行真实平台、全工程、UI 或 SQLite 集成，均由 01 统一安排。

01:23 新增两个故障用例，先复现再修复，离线复验 32 项全过。观察者在同一次发布中注销后不再接收尚未分发的事件。退避结束但重读进度时取消，未发出的请求不再计为重试。

01:25 加入并发来源容量限制，离线复验 35 项全过。验证了 12 个并发请求经过两套调度器只启动一次、满额拒绝和取消后释放容量。另覆盖在订阅建立过程中禁用再启用、清理迟到句柄和保留其他插件订阅。

01:26 订阅初始化前后检查中断，迟到句柄关闭失败时保留原始中断，缺失订阅句柄按 INVALID_DATA 处理。离线复验 37 项全过。

01:27 故障恢复联测通过，累计 41 项。分别在读取检查点、拉取、提交前、已写入但确认丢失时中断，重建目录和服务，仅保留内存存储。四条路径再经历断网、重试、乱序重放，均从实际保存的游标继续并收敛到最高修订号。确认丢失时不发成功事件，宿主需重读存储。

01:29 为不响应中断的插件补充到期反馈，离线复验 43 项全过。覆盖正常到期和提前关闭调度器两条路径，均验证报告计数、互斥和迟到响应丢弃。

01:31 用公开的来源释放通知验证超时后的安全重入，43 项全过。空闲来源立即完成，无须宿主轮询或等待内部线程。

01:33 增加单页读取检查点时禁用、提交回调中禁用再启用、启动时期限计算失败的回归。旧轮次不被重新激活，启动失败不遗留来源锁或并发占用。任务书内独立事项已完成。

## 本地小测助手

2026-12-30，01 集成入口为 [StudyQuiz](src/main/java/org/quietcampus/core/StudyQuiz.java)。本地解析和精确计算使用 Java 21 标准库。无共享状态、模型调用、平台访问或答案持久化。

```java
var questions = StudyQuiz.parse(StudyQuiz.sample());
var first = questions.getFirst();
var suggestion = StudyQuiz.suggest(first);
var answer = suggestion.answer(); // Optional.of("B")
var explanation = suggestion.reason();
String canonical = StudyQuiz.format(questions);
boolean unchanged = questions.equals(StudyQuiz.parse(canonical));
```

**接线约定**

- 每题用 `[单选]`、`[多选]`、`[判断]`、`[填空]`、`[简答]` 起头。选择题的选项从 `A. 内容` 开始，按原顺序连续编号，支持 2 到 26 项。题型可带“题”字，支持中文括号、全角符号、换行、同一行的多个带标点选项和按行复制的制表符分隔选项。判断题可以省略选项，固定 A 正确、B 错误。填空与简答题的选项列表为空。
- `parse` 返回不可变的 `List<StudyQuiz.Question>`，每项含 `kind()`、`prompt()` 和去掉序号的 `options()`。原文和规范文本均最多 20000 个 UTF-16 代码单元、最多 40 题。格式冲突时整批抛 `IllegalArgumentException`，消息只含原因及可用的行号。宿主应保留原草稿，等待用户修订。
- `suggest` 对单选和判断给出字母，对多选按选项顺序给出连写字母，对填空给出精确数值。不能确定时 `answer()` 为空，`reason()` 给出原因。每次重新计算。恢复草稿前请同时校验来源、任务、修订及完整题目列表，题干、题型或选项顺序变化时不要沿用旧答案。建议由本人核对，不能作为已交卷的凭证。
- 仅处理可完整识别的四则算式、括号、负号、`^` 整数次幂、可精确化简的 `√` 或 `sqrt(...)` 及判断题中的单个比较关系。用约分后的分数运算，循环小数保留分数。单个题干或选项最多 256 字符参与计算，每式最多 16 层括号、64 次二元运算或开方，单个数最多 48 位数字，幂指数绝对值最多 32，中间结果约分后分子、分母各最多 256 位二进制。上标、隐式乘法、单位、自然语言推理、多空、歧义和简答题均需人工核对。

**离线实测**

`& ./tools/dev.ps1 verify -Module core -Offline` 从 233 项增至 251 项，全过，零失败、错误和跳过。新增 18 项涵盖五种题型、文本往返、换行和全角符号、输入与运算上限、精确分数、上标误读、诱导文字、选项换位与改题。其中一项用独立整数表达式对照 693 组正负数组合。全部使用合成材料。

[离线浏览器回放](../docs/research/taskflow-p0.md)另行执行，原有草稿与附件 23 项、题目交换与人工回执 19 项通过。未联调 JavaFX、草稿存储或真实课程，正式宿主集成由 01 统一安排。无需用户操作。

## 从作业要求生成本地提纲

`StudyAssignment.prepare(requirements)` 返回题名、可改写提纲、核对项与警告。输入上限 4000 字符，清单最多 16 项，按原文分步最多预列 7 项，已发现的冲突和待补附件需人工核对。实验数据、引用和结论保留待填提示。规则未能识别的内容仍须以原要求为准。

本模块 `& ./tools/dev.ps1 verify -Module core -Offline` 从 251 项增至 267 项，16 项新测试全过。01 另在实际离线窗口验证了草稿、勾选、提纲追加、覆盖确认、要求改动后旧勾选失效，未访问或提交真实作业。
