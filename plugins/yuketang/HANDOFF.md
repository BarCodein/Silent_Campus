# DPSK C · 雨课堂交接

## 第五轮 · 真实课程匹配通过，完整清单待验

C53-r5 已验收。[A 现场记录](../../docs/agents/round5/agent-a/REPORT.md)和[C 交付](../../docs/agents/round5/agent-c/REPORT.md)分别记录独立核验和开发测试。正式目录在 r3、r4 利用已授权专用会话交叉核对身份，唯一班级命中 1，正常关闭。r5 未改目录匹配，仅在打开日志时复用已核对的学生页。当前实站到 L2，未新增个人绑定。独立辅助验证见到首屏 20 条，尚未证明完整。

离线插件 127 项和公共契约 13 项通过。A 另按正式宿主同时启用日志、任务和开课提醒。断网 Chrome 单页返回 2 条，分页返回 3 条，截断与错班均拒绝，重开游标稳定。正式环境仍须本人在本机确认绑定，逐页核对课堂筛选、结束标志、条数和时间，再检查个人工作区加密保存、去重和重启。开课提醒不表示进入课堂或签到。

## 第四轮 · 目录与学习日志

沿用 `YuketangConnector.withDiagnostics` 和测试包 `DirectorySmoke --directory-only`。从专用目录只读检查，输出限定为固定类别和计数。断网回放与专用登录现场结果分开，见[本线交付](../../docs/agents/agent-c/REPORT.md)和[复核记录](../../docs/agents/agent-c/REVIEW.md)。

- C02 的目录检查显示登录提示。用户正常打开同一专用浏览器能自动登录。等待窗口退出并确认为零占用后，仍复现相同提示。无需连续扫码。
- C03-r2 含 C05。修正识别第一帧即要求登录的问题，区分短暂提示、稳定登录页、数据受阻和冲突。实站在 DIRECTORY 停止，33.97 秒，UNAVAILABLE、DATA_BLOCKED，同站 GET、POST 各 1 项受阻，CLOSE 1。未确认哪一项是必要请求。下轮先查公开证据和读取语义，再评估精确放行范围。禁止全站放行。
- 课程、班级要求精确匹配，不能从标题子串推断。仅核对学习日志的课堂面板，加载失败或缺少结束证据时不推进游标。开课提示与入课、签到、测验分开。实站尚未取得唯一目录候选，日志内容、签到与课堂事件均未实测。
- C04-r2 插件 106 项、契约 13 项通过。开课公告仅用明确课次或公告标识，课程卡自身的编号不够。无独立日志入口时不点活跃卡，不提前确认日志进度。取消、回放、预告和已结束的卡片离线验证不产生提示。

## 第三轮 L2 · 课堂目录待修复

A 已在原基线核对 77 项本线测试和 13 项契约。集中验收时把独立目录工具收窄到已核对的专用目录与指定课程、班级。实站只运行主程序统一入口，未使用独立工具再次读取。第 1 次在 DIRECTORY 返回 UNAVAILABLE，11.67 秒，BLOCK_RESOURCE 6，CLOSE 1。匿名核对[官方入口](https://www.yuketang.cn/web)后，仅补充官方静态站点 `fe-static-yuketang.yuketang.cn` 下带版本号的入口脚本 HTTPS GET，并增加异步渲染等待。新增资源边界测试通过。

修正后定向复核 1 次，16.99 秒，DIRECTORY，UNAVAILABLE，BLOCK_METHOD 1，BLOCK_RESOURCE 19，TIMEOUT 1，CLOSE 1。没有证据判定被拦方法为特定的只读请求，不放行。未验证账号与班级，未取日志、作业或课堂事件，无入课、签到、题面读取或平台写入。下一步先在合成环境复现动态登录提示和目录延迟，再逐项核对必要读取方法，保留其他请求默认拒绝。

## 第二轮 L2 · 2026-12-30

A 接入正式工厂，在登录页和日志页之间再次检查账号显示名、部署、唯一课程与班级。关掉网页后台脚本的独立请求通道和 WebSocket，阻止跨端口及高风险片段跳转。真实浏览器每轮关闭，日志行只存标题和固定说明，重复标识冲突或列表不完整拒绝。带网页组件的整体验收插件 66 项通过。随后增加一条有开课信号且无独立日志入口时的保护。只交付这条公告，课堂日志与任务目录标为未知，不点击卡片、不推进日志恢复点。加测 `YuketangConnectorTest` 共 17 项通过。

实站目录核对返回 UNAVAILABLE。尚无实际账号标签、部署、页面选择器及结束标志通过的证据，不能据此推定课程无记录或没有任务。详见[主程序交接](../../app/HANDOFF.md)。以下是独立开发和历史证据。

## 后续单线集成

原交付 `6815d78`。桌面通过 `YuketangPractice` 使用 `YuketangPlugin` 的目录、分页题面、历史和课堂事件处理，关闭时一并释放传输。新增 `QuizPreviewTest.absentEntryRevokesCachedPreviewWithoutInventingDeletion`。原实现面对后续完整目录缺项，仍可重开缓存题面。现在撤销该来源缺项的预览与布局，保留历史和版本校验，重新出现后再核验。

合成事件在重启时重放，恢复课次和目录。用户可见依据存入加密收件箱，稳定的来源、事件键与修订配合宿主提醒回执防重。未持久化完整内存事件账本，任意实站流断点恢复仍待验证。见[宿主验收](../../app/HANDOFF.md)。以下为 C 线原交付。

**状态：C1–C3 的离线合成实现与测试已完成，真实平台未接入、未实测。** 依据[任务书](../../docs/development/yuketang.md)、[公共样例与冻结边界](../../docs/development/README.md)、[开源选型](../../docs/development/references.md)、[上游复验记录](../../docs/research/yuketang-helper-runtime.md)、[日志与题面 P0](../../docs/research/yuketang-quiz-p0.md) 和[插件 v1](../../docs/architecture/plugins.md)。所有业务实现与测试均为 Java 21 独立编写，包 `org.quietcampus.yuketang` 单层；未复制上游 Python 代码、资源、测试或默认动作。

任务书技术基线为 `8abcdbe`；本机开工时观察到仓库 HEAD 为 `0ad2ef6`，工作树同时包含其他开发线和既有未提交的 P0、研究文档、个人文件。这些内容全部保留，未读取或修改其正文，未使用共享 Git 索引，未提交、推送、切分支、清理或还原任何内容。

## 验收表

| 验收 | 状态 | 实现与测试方法、观测与限制 |
| --- | --- | --- |
| C1 绑定、清单与分页 | 已完成（合成离线） | `YuketangPlugin` 实现 `PullInput`，只通过注入的 `YuketangTransport` 读取合成历史日志、在课发现和测验目录。历史日志固定映射为 `RawItem.Kind.LESSON`。`PullInputHistoryTest` 18 项覆盖 20+11 条、显式结束标记、缺结束标记、重复行/重复页、重叠页、加载失败重试、会话失效、过期游标、跨绑定游标、重放、重启恢复、范围隔离、明文未发布、中断与关闭；`LessonEventsTest` 另有 3 项覆盖不完整发现、跨绑定发现和发现失败。 |
| C2 开课、事件与出勤 | 已完成（合成离线） | `DiscoveryParser`、`EventParser`、`LessonTracker` 独立实现发现与事件状态。`LessonEventsTest` 18 项覆盖开课、本人入课、出勤、随堂题、结束分别留证；重复帧、重复题帧、乱序、重连、账号/班级/课次隔离、旧课次晚到、失败业务码附令牌、无回执、回执冲突、身份不匹配、未知/不支持事件、章节切换、中断与关闭。提醒只在本地内存记录，去重键为课次身份与提醒种类（题目提醒再加题号）。 |
| C3 独立题面和本地回读 | 已完成（合成离线） | `YuketangPlugin` 同时实现 `QuizDiscovery` 与 `QuizInput.read`；`QuizCatalogParser`、`QuizPreviewParser` 严格校验页面、题号、选项、帧和只读条件，`InMemoryQuizRehearsal` 在断网内存空白控件中按稳定 ID 填写并独立回读新 `QuizDraft`。`QuizPreviewTest` 10 项覆盖未结束、已作答、选择即提交、图题缺失、超时、目录未发布、目录修订变化、重复题号、页面/题号矛盾、选项重排、重复帧、缺页、传输失败/中断、只观察目录记录和日志标题不能推断题面。 |
| 三线共同样例 | 已重现（合成） | `YuketangSharedSampleTest.sharedSampleFromInputToReadback` 使用插件 ID `yuketang`、账号别名 `sample`、范围 `class-a`、任务键 `quiz-7`、修订 `2`、预览批次 `preview-a`，题序 `q9`、`q2`、`q6`，回读计数 `filled=2, untouched=1`。同测试类另验证另一账号、另一批次、交换 Q1 选项顺序时旧草稿在第一次控件改动前被拒绝，以及纯 `Review` 回读和单次空白控件限制。 |

## 文件变动与本线边界

只新增/修改以下授权路径：

- `plugins/yuketang/src/main/java/org/quietcampus/yuketang/`：26 个 Java 源文件。入口与缓存：`YuketangPlugin`；只读边界：`YuketangTransport`、`SourceBinding`、`LessonIdentity`；输入与信号：`CursorCodec`、`WireJson`、`HistoryLogParser`、`DiscoveryParser`、`EventParser`、`QuizCatalogParser`、`QuizPreviewParser`、`QuizCatalogEntry`、`DiscoveryEntry`、`ClassroomEvent`；本地状态与证据：`LessonTracker`、`Evidence`、`EvidenceJournal`、`Reminder`、`LessonStateSnapshot`、`ClassroomEventResult`、`DiscoveryResult`；题面布局：`QuizLayout`、`QuizPlacement`；内存演练：`InMemoryQuizRehearsal`；标识：`Identifiers`。
- `plugins/yuketang/src/test/java/org/quietcampus/yuketang/`：6 个测试/测试辅助文件，`PullInputHistoryTest`、`LessonEventsTest`、`QuizPreviewTest`、`YuketangSharedSampleTest`、`QuizTestData`、`TestWire`。
- 本文件 `plugins/yuketang/HANDOFF.md`。

未修改任何 POM、`tools`、`domain`、`plugin-api`、`plugins/teaching`、`plugins/demo`、`plugins/mooc`、`app`、`core`、`desktop` 或其他模块；未写 `META-INF/services` 或资源文件。源文件均为 UTF-8、无 BOM、无制表符和尾随空白。

## 运行环境、命令与实际结果

环境：Windows x64；任务环境提供的 PowerShell 7.6.9（可执行文件在用户缓存运行时的 `dependencies/native/powershell/pwsh.exe`）；JDK 25.0.1，Maven 以 `--release 21` 编译；Maven Wrapper 3.9.11 使用此前已有的 `.local/m2/wrapper/dists/apache-maven-3.9.11` 缓存；`tools/dev.ps1` 将构建输出隔离在 `target-plugins-yuketang`，并传 `-o` 离线。默认工具 shell 是 Windows PowerShell 5.1，直接执行带 `#requires -Version 7.2` 的脚本会失败；以下命令均由 PowerShell 7.6.9 执行。

| 时间点 | 命令 | 实际结果 |
| --- | --- | --- |
| 开工 | `& ./tools/Test-DevelopmentLane.ps1 -Lane yuketang` | `LANE_BUILD_OK lane=yuketang module=plugins/yuketang ownTests=0 contractTests=7 deliveryChecks=False`；公共契约 `StudyBoundaryTest` 7 项通过，模块无测试。 |
| 开发中 | `& ./tools/dev.ps1 test -Module plugins/yuketang -Offline` | `Tests run: 49, Failures: 0, Errors: 0, Skipped: 0`（本模块）；公共契约 7 项通过。 |
| 收尾（非交付） | `& ./tools/Test-DevelopmentLane.ps1 -Lane yuketang` | `LANE_BUILD_OK lane=yuketang module=plugins/yuketang ownTests=49 contractTests=7 deliveryChecks=False`。 |
| 收尾（交付） | `& ./tools/Test-DevelopmentLane.ps1 -Lane yuketang -Delivery` | `LANE_BUILD_OK lane=yuketang module=plugins/yuketang ownTests=49 contractTests=7 deliveryChecks=True`，退出码 0。 |
| 收尾 | `git diff --check HEAD -- plugins/yuketang` | 无输出、退出码 0；另对 `plugins/yuketang/src` 32 个文件做 UTF-8/BOM、尾随空白和制表符扫描，结果 `SOURCE_SCAN_OK files=32`。 |
| 收尾 | `git status --short` | 本线新增 `plugins/yuketang/src/` 和修改 `plugins/yuketang/HANDOFF.md`；其余列出的修改属于工作树既有内容或其他开发线，未触碰。 |

## 入口、构造、调用与关闭示例

`YuketangPlugin` 是唯一明确入口，公开实现 `PullInput`、`QuizDiscovery`（因此也实现 `QuizInput`）和 `AutoCloseable`，返回稳定 ID `yuketang`、API 主版本 1、模式 `DEMO`。构造器注入只读传输边界、允许的来源绑定、业务 `Clock` 与 `ZoneId`。构造时不登录、不联网、不启动发现；模块没有无参构造器，也没有 ServiceLoader 注册文件，需由宿主或测试显式创建。

构造与调用形状如下（省略方法上下文；`transport` 是宿主注入的 `YuketangTransport` 实现，本轮只有测试替身，没有真实实现）：

```java
static void example(YuketangTransport transport) throws Exception {
    SourceKey source = new SourceKey("yuketang", "sample", "class-a");
    SourceBinding binding = new SourceBinding(source, "d1", "sample", "class-a");
    try (YuketangPlugin plugin = new YuketangPlugin(
            transport, List.of(binding), Clock.systemUTC(), ZoneId.of("Asia/Shanghai"))) {
        PullInput.Page page = plugin.pull(source, Optional.empty());
        RawItem selected = page.items().stream()
                .filter(item -> item.kind() == RawItem.Kind.QUIZ)
                .findFirst().orElseThrow();
        Optional<QuizInput.Target> target = QuizDiscovery.checked(plugin, selected);
        if (target.isPresent()) {
            QuizInput.Sheet sheet = plugin.read(target.get());
            // 三题样例的固定草稿；实际调用方按自己的 sheet 和采用记录构造。
            QuizDraft draft = new QuizDraft(
                    UUID.fromString("00000000-0000-0000-0000-000000000001"), sheet, List.of(
                            new QuizDraft.Select("q9", List.of("c1")),
                            new QuizDraft.Select("q2", List.of("n5", "n3")),
                            new QuizDraft.Review("q6")));
            InMemoryQuizRehearsal rehearsal = new InMemoryQuizRehearsal(sheet);
            QuizRehearsal.Counts counts = QuizRehearsal.checked(rehearsal, draft);
            QuizDraft readback = rehearsal.lastReadback().orElseThrow();
        }
        // 可选的本地课堂事件输入替身（均为合成 JSON）。
        ClassroomEventResult event = plugin.acceptEvent(syntheticEventJson);
        DiscoveryResult discovery = plugin.applyDiscoverySnapshot(syntheticDiscoveryJson);
    }
}
// close() 幂等；第一次关闭调用 transport.close()，之后 pull/locate/read/acceptEvent/
// applyDiscoverySnapshot/connectionLost/connectionRestored 抛 IllegalStateException。
```

公开方法：

- `PullInput.pull(SourceKey, Optional<String>)`：返回有序 `Page`，游标不透明且绑定来源；历史页、发现和测验目录任一读取/校验失败都以 `InputFailure` 结束，不返回半页。显式未发布是成功的空页或空目录并留证，不冒充普通空页。
- `QuizDiscovery.locate(RawItem)` / `QuizDiscovery.checked(provider, selected)`：只查本实例此前由 `pull` 观察到的测验目录记录，不打开尝试、不读网络。成功返回携带 `preview-a` 等批次的 `Target`；不安全或无观察记录返回 `Optional.empty()`；同修订业务内容矛盾抛 `InputFailure(INVALID_DATA)`。
- `QuizInput.read(Target)`：只读取已观察且安全的目标，经注入传输读取预览并校验元数据、帧、页面、题号、选项和完整页数；同目标同修订重读内容改变（如选项重排）拒绝，返回 `QuizInput.Sheet`。
- `applyDiscoverySnapshot(String)`、`acceptEvent(String)`：合成发现/事件替身入口，推进本地 `LessonTracker` 并返回计数/结果；不调用外部动作。
- `connectionLost()`、`connectionRestored()`：只记录连接证据，不改变本人入课、出勤或题目状态，不触发提醒。
- `lessonState(LessonIdentity)`、`reminders()`、`evidence()`、`quizLayout(ItemKey)`：只读本实例的内存快照；`evidence` 仅含种类、时间、可选课次身份、结果类别和计数，不含正文、题名、姓名、令牌或回执原文。
- `close()`：幂等关闭，关闭注入传输一次；关闭后只读快照仍可查看，所有操作入口拒绝继续执行；中断状态以 `InterruptedException` 传播。

失败类别：从传输原样传播 `InputFailure(LOGIN_REQUIRED)`、`InputFailure(UNAVAILABLE)`；本地 JSON/协议/范围/重复/结束证据/只读条件校验失败为 `InputFailure(INVALID_DATA)`；构造参数、重复来源绑定等编程错误为 `IllegalArgumentException`；关闭后调用为 `IllegalStateException`。

## C1 · PullInput 与键、游标规则

- `SourceBinding` 把宿主 `SourceKey(pluginId="yuketang", account 别名, scope 别名)` 绑定到平台侧 `deployment`、`account`、`classId`。历史记录必须带完整的 `deployment/account/classId/lessonId/recordId/revision/title/body/progress`；与请求绑定不一致的记录使整页失败，绝不混入本页。不同绑定即使平台 `account/classId` 同名，也因 `SourceKey` 不同而隔离；`localId` 再包含 `deployment/classId/lessonId`。
- 稳定本地键规则：历史日志 `lesson/<deployment>/<classId>/<lessonId>/log/<recordId>`；在课发现 `lesson/<deployment>/<classId>/<lessonId>/discovery`；独立测验直接使用平台稳定 `quizId`（三线样例为 `quiz-7`）。历史/发现/测验的 `revision` 取自合成协议；`observedAt` 取本次 `pull` 的注入时钟。历史日志格式不包含 `kind` 字段，额外 `kind` 会作为未知字段拒绝；历史记录无论标题如何都只产生 `LESSON`。
- 历史分页以 `YuketangTransport.HistoryPage` 的显式布尔证据 `hasMore`、`endMarkerSeen`、`explicitlyUnpublished` 和 `nextPageToken` 判断。`hasMore=true` 必须有非空、有效且不等于当前页令牌的下一令牌；`hasMore=false` 必须有 `endMarkerSeen=true`，否则 `INVALID_DATA`；`explicitlyUnpublished=true` 必须无记录且 `hasMore=false`，返回空页并记录 `HISTORY_LOG/UNPUBLISHED`。短页、空页仍可带 `hasMore=true`。页内同一 `localId` 同修订同业务内容折叠，同修订内容冲突或不同修订重复拒整页。
- 游标编码：`ykt1.<来源与绑定指纹的 16 字节 SHA-256 十六进制>.<base64url(transport token)>`。恢复时先核对指纹，再交给传输；跨绑定、跨账号/范围、篡改或空白游标直接拒绝。最后一页若传输给出下一令牌则保留恢复点，若没有则由宿主下次从头拉取并通过 `ItemKey`/`revision` 重放去重。重试、重放、重启后键和修订不变；失败不推进宿主已提交游标。
- 每次 `pull` 还读取在课发现和测验目录。发现完整范围才生成 `LESSON` 发现项并可能触发开课提醒；不完整或范围不匹配的发现只留拒绝证据，不产生项或提醒。测验目录在目录级或条目级明确未发布时不发布 `QUIZ` 项，并清除本来源已观察的预览缓存，防止旧目标继续读取。三项读取或解析任一失败时整页失败，不提交发现状态、目录缓存或新游标。

真实平台字段与分页证据均未核准；合成协议见下节。

历史记录与发现输入样例（合成）：

```json
{"deployment":"d1","account":"sample","classId":"class-a","lessonId":"L1","recordId":"r1",
 "revision":1,"title":"课堂日志","body":"合成正文","progress":"UNKNOWN","dueAt":null}
```

```json
{"lessons":[{"deployment":"d1","account":"sample","classId":"class-a","lessonId":"L1",
 "status":"ACTIVE","ordinal":10,"revision":1,"title":"课堂发现"}]}
```

`YuketangTransport.HistoryPage` 的分页证据不在 JSON 内，而是 Java 记录中的 `hasMore`、`endMarkerSeen`、`explicitlyUnpublished`、`nextPageToken` 与 `recordsJson`。

## C2 · 发现、事件、出勤与提醒

- 发现 JSON 的每条候选自行带有 `deployment/account/classId/lessonId/status/ordinal/revision/title`。解析器对缺字段、无效 ID、未知状态计数拒绝；已绑定范围外的候选也拒绝。只有完整且属于当前绑定的候选进入本地课次。课次顺序由同一班级内递增 `ordinal` 表示；新 `ordinal` 使旧课次标记 `superseded`，旧课次的晚到开课、题目、发现不再提醒，但证据仍保留。
- 合成事件公共字段为 `frameId/deployment/account/classId/lessonId/lessonOrdinal/sequence/kind`。已知种类：`LESSON_OPENED`、`LESSON_ENDED`、`SELF_JOINED`（`success`）、`ATTENDANCE_RESULT`（`businessCode`、可选 `receiptId`、可选 `classroomToken`）、`ATTENDANCE_CALL`（可选 `calledName`，只忽略读取）、`QUIZ`（`questionId`）。未知种类归为 `UNSUPPORTED`，不解析其载荷、不触发动作；已知种类的多余字段使整帧拒绝。班级令牌、姓名、登录态、连接和题目事件都不进入出勤确认逻辑；令牌值不保存，只记录是否出现。
- 日志、发现/开课、本人入课、出勤、收到事件、随堂题、结束分别写入不同证据种类：`HISTORY_LOG`、`DISCOVERY`/`LESSON_STARTED`/`LESSON_ENDED`、`SELF_JOINED`、`ATTENDANCE`、`EVENT_RECEIVED`、`QUIZ_EVENT`，另有 `CONNECTION_LOST`/`CONNECTION_RESTORED`。`lessonState` 独立暴露 `discoveredActive`、`openedEvent`、`started`、`ended`、`selfJoined`、`attendance`、题目接收/提醒计数和当前性，不把任一事实推定为其他事实。
- 事件帧以 `frameId` 去重；同帧同内容为 `DUPLICATE`，同帧不同内容或同课次不同 `lessonOrdinal` 为 `CONFLICT`，均不推进状态或提醒。题目提醒键包含 `LessonIdentity` 与 `questionId`，同一课次重复题帧、重连重放、乱序先到再补开课都只提醒一次；不同课次或不同班级的同题号相互隔离。先收到题目、后收到开课/发现时，在课次成为当前且开始后补发一次；已结束或已过期课次不提醒。结束证据单调，已结束课次不会因迟到开课/发现重新激活。
- 出勤判定只看 `ATTENDANCE_RESULT`：`businessCode != 0` 一律 `FAILED`（即使附令牌或回执）；`businessCode == 0` 且非空 `receiptId` 才视为独立回执候选并确认；无回执为 `UNKNOWN`（令牌无效）；任何失败、未知、不同回执、不同身份或不同课次的记录与确认并存时进入 `CONFLICT`，永不转为 `CONFIRMED`。同一回执重复只保持原状态。事件范围必须匹配已绑定的 `deployment/account/classId` 和课次，否则 `REJECTED`。
- 本模块不创建后台线程、不联网、不实现 `PushInput`、`ActionOutput` 或任何外部动作；提醒只写本实例内存列表，由未来宿主决定是否展示/持久化。

事件输入样例（合成；`kind` 为未知值时只作为不支持事件忽略）：

```json
{"frameId":"e1","deployment":"d1","account":"sample","classId":"class-a","lessonId":"L1",
 "lessonOrdinal":10,"sequence":101,"kind":"LESSON_OPENED"}
```

```json
{"frameId":"e2","deployment":"d1","account":"sample","classId":"class-a","lessonId":"L1",
 "lessonOrdinal":10,"sequence":102,"kind":"ATTENDANCE_RESULT","businessCode":0,
 "receiptId":"receipt-1","classroomToken":"opaque-token"}
```

## C3 · QuizDiscovery、题面与内存回演

- 测验目录条目必须是 `kind=INDEPENDENT_QUIZ`，并带 `quizId/lessonId/revision/title/progress/reviewState/answered/selectSubmits/missingImages/previewBatchId/dueAt`。只有 `reviewState=ENDED_READONLY`、`answered=false`、`selectSubmits=false`、`missingImages=false` 且有非空 `previewBatchId` 才具备安全预览资格；`ACTIVE`、`TIMED_OUT`、`UNPUBLISHED` 或不安全标志下 `locate` 返回空，伪造 `read` 拒绝且不调用预览传输。目录显式未发布或条目未发布清除该来源旧预览缓存。
- 预览由 `QuizPreviewPage(metadataJson, framesJson)` 提供。元数据必须与查询绑定、课次、测验、修订、批次和目录安全标志完全一致，且 `pageCount` 为 1–40。每帧有 `frameId/pageIndex/pageId/questions`，每题有 `questionId/kind/prompt/pageId/choices`（可选 `imageRequired/imageComplete`，默认 `false/true`）。题目的 `pageId` 必须等于帧的 `pageId`；同帧重复题号、跨页重复题号、同页不同内容、页索引/页 ID 冲突、缺页、题干或选项字段不合法、图题 `imageRequired=true` 而 `imageComplete=false`、元数据声明缺图或重复帧内容冲突都返回 `INVALID_DATA`，不返回残缺 `Sheet`。
- 同 `frameId` 且内容相同的重复帧折叠；同 `pageIndex/pageId` 且内容相同的不同 `frameId` 帧也折叠为分页去重。题序按页索引再按帧内顺序展开（样例故意不是按题号排序）。`QuizLayout` 保留每题的 `questionId/pageId/pageIndex/choiceIds`，用于证明课次、题号、页面、选项身份的映射。
- `QuizPreviewParser` 支持 `SINGLE/MULTIPLE/TRUE_FALSE/FILL/OPEN`（本次验收重点为单选/多选，复用 `QuizInput` 的类型约束）；同目标、同修订、同批次重读得到不同 `Sheet`（例如选项换序）拒绝并保留上次成功布局。`locate` 只读本实例已观察目录，不联网、不打开尝试。
- `InMemoryQuizRehearsal` 构造时接收一份空白 `Sheet`，把每个题号/选项 ID 映射到内存布尔控件，把无选项题映射到空文本控件。`replay` 在修改任何控件前核对完整 `Sheet` 相等、所有控件仍空白、所有值合法且选项顺序符合来源；随后只按稳定 ID 写入，`Review` 控件完全不碰，再从控件实际状态重建新 `QuizDraft` 并返回。`QuizRehearsal.checked` 验证它有独立返回值、与提案相等并给出 `filled/untouched` 计数。适配器单次使用；重复使用或换账号、换批次、换选项顺序都会在第一次改动前抛 `InputFailure(INVALID_DATA)` 并保持空白。它没有网络、浏览器、提交、签到或模型调用。

三线共同样例的完整输入形状（`d1` 为合成部署域，`preview-a` 为合成批次）：

```json
{"deployment":"d1","account":"sample","classId":"class-a","lessonId":"L1","quizId":"quiz-7",
 "previewId":"preview-a","revision":2,"reviewState":"ENDED_READONLY",
 "answered":false,"selectSubmits":false,"missingImages":false,"pageCount":2}
```

```json
{"frameId":"f1","pageIndex":0,"pageId":"page-1","questions":[
  {"questionId":"q9","kind":"SINGLE","prompt":"二加三等于多少？","pageId":"page-1",
   "choices":[{"choiceId":"c8","text":"四"},{"choiceId":"c1","text":"五"}]},
  {"questionId":"q2","kind":"MULTIPLE","prompt":"选出偶数。","pageId":"page-1",
   "choices":[{"choiceId":"n5","text":"二"},{"choiceId":"n7","text":"三"},{"choiceId":"n3","text":"四"}]}]}
```

```json
{"frameId":"f2","pageIndex":1,"pageId":"page-2","questions":[
  {"questionId":"q6","kind":"SINGLE","prompt":"需要核实吗？","pageId":"page-2",
   "choices":[{"choiceId":"yes","text":"是"},{"choiceId":"no","text":"否"}]}]}
```

目录中的对应条目为 `quizId=quiz-7, lessonId=L1, revision=2, kind=INDEPENDENT_QUIZ, previewBatchId=preview-a`，安全标志全为 `false`，`reviewState=ENDED_READONLY`。固定草稿为 `Select(q9,[c1])`、`Select(q2,[n5,n3])`、`Review(q6)`；回读计数为 `filled=2, untouched=1`，且 `q6` 选项控件保持全空白。

## 合成协议与真实平台证据的边界

以上 JSON 字段、分页标志、事件种类、`ordinal` 排序和 `receiptId` 语义都是**本轮为隔离测试定义的合成协议**，不是对真实雨课堂 HTTP/WebSocket/页面字段的声明。`YuketangTransport` 是运输适配边界；未来 LIVE 适配器需要独立验证字段、权限、登录恢复和只读性后再实现，生产代码不依赖任何浏览器或网络库。

以下真实环节本轮均未验证，保持待验：

- 真实登录、会话恢复、Cookie/令牌保管、学校部署域识别、账号与班级/课次的真实唯一标识；不读取 `.local`、凭据、个人日志、用户数据库或浏览器资料。
- 真实学习日志/课堂列表的分页结束证据、未发布提示、断线/超时/会话失效的分类；本模块只传播传输层给出的 `InputFailure` 或显式标志。
- 真实开课发现、本人入课回执、出勤独立记录、实时事件顺序/重连/题目覆盖率、课堂令牌与出勤的字段关系；本模块只验证合成事件状态机。
- 真实独立测验的只读回顾资格、题号/选项 ID、分页/帧结构、图片/公式完整性、选项重排、已作答/未结束/选择即提交的实际页面语义；本模块不打开任何真实课堂、测验或作业页面。
- 真实提交、签到、入课、消息、红包、答题回执；本模块没有这些写路径，测试中的 `RED_PACKET`/`CHAT`/`LOGIN_STATE` 只作为不支持事件被忽略。

已执行的验证层级：静态源码审阅；本机离线 JUnit（临时内存、合成 JSON、注入时钟与内存传输替身）；断网内存空白控件回演。未执行：实站只读、真实写入、独立平台回执、模型调用。网络、外部消息、签到、交卷、红包动作数均为 0（代码中无对应实现，测试替身只观察方法调用）。

## 六项独立证据与日志证据

| 环节 | 本模块独立证据 | 验证测试 | 真实平台结论 |
| --- | --- | --- | --- |
| 日志 | 历史页 `RawItem.Kind.LESSON` 与 `HISTORY_LOG`、`HISTORY_END_MARKER` 证据；标题不能产生题面 | `PullInputHistoryTest.historyRowsCanOnlyBecomeLessonClues`；`QuizPreviewTest.logTitleCannotCreateQuizPreview` | 未执行真实读取；P0 研究只提供已有日志观察，不是本模块回执 |
| 开课 | 完整绑定发现 `ACTIVE` 或 `LESSON_OPENED` 后的 `LESSON_STARTED` 证据与一次提醒 | `LessonEventsTest.discoveryJoinAttendanceQuizAndEndKeepSeparateEvidence`、`outOfOrderQuizIsAlertedOnceAfterOpenAndEndedLessonNeverAlerts` | 未验证真实发现/开课 |
| 本人入课 | 独立 `SELF_JOINED success=true` 事件的 `SELF_JOINED` 证据与 `selfJoined` 状态；不由令牌、连接、题目或开课推定 | `LessonEventsTest.joinLoginQuizAndConnectionNeverConfirmAttendance`、`identitySwitchKeepsLessonStateSeparate` | 未验证真实入课；上游复验指出其启动即发起签到，未采用 |
| 出勤 | 仅 `ATTENDANCE_RESULT` 同身份同课次、业务码 0 且独立 `receiptId` 才确认；失败带令牌仍 `FAILED`，无回执 `UNKNOWN`，冲突 `CONFLICT` 永不确认 | `businessFailureWithClassroomTokenIsNotAttendance`、`attendanceWithoutIndependentReceiptStaysUnknown`、`conflictingAttendanceReceiptsNeverBecomeConfirmed`、`independentAttendanceRequiresSameIdentityAndLesson` | 独立出勤回执为 0；真实回执格式未知 |
| 收到事件 | 每帧 `EVENT_RECEIVED`（OK/DUPLICATE/REJECTED/UNSUPPORTED/STALE）与 `QUIZ_EVENT`；重复/乱序/重连不重复提醒 | `duplicateFramesAndRepeatedQuizFramesEmitOneReminder`、`reconnectReplaysDoNotDuplicateAndUnsupportedFramesHaveNoEffect`、`ordinalAndFrameConflictsAreRejectedWithoutReminders` | 未验证真实事件流、字段和顺序 |
| 题面 | 仅安全目录条目可 `locate`，`read` 返回经页面/帧/选项校验的 `Sheet` 并保留 `QuizLayout` | `YuketangSharedSampleTest.sharedSampleFromInputToReadback`、`QuizPreviewTest.malformedPreviewFramesAreRejectedWithoutPartialSheet`、`optionReorderAtSameRevisionIsRejectedAndLastLayoutIsPreserved` | 未取得真实可回顾题面 |
| 回读 | `InMemoryQuizRehearsal` 从实际空白控件按稳定 ID 写入并独立重建草稿；`Review` 保持空白 | `YuketangSharedSampleTest.sharedSampleFromInputToReadback`、`staleDraftIsBlockedBeforeFirstChangeForAccountBatchOrOptionOrder`、`reviewOnlyDraftLeavesEveryControlBlankAndSingleUseAdapterIsRejected` | 仅离线内存控件，不是网页控件或平台回执 |

## 已知限制与待整合事项

- **无阻塞性的新公共接口需求**：当前 `PullInput`、`QuizDiscovery`、`QuizInput`、`QuizRehearsal` 已足够表达本线能力，未修改公共契约、POM 或构建工具。后续宿主接入要点：
  1. 显式构造 `YuketangPlugin`（无无参构造器/ServiceLoader 资源），注入只读 `YuketangTransport`、明确允许的 `SourceBinding` 集合、`Clock` 和 `ZoneId`；不要把它注册成默认登录或自动发现来源。
  2. 宿主按现有 `PullInput` 契约保存游标、提交整页并处理 `InputFailure`；本线不会把失败伪装成空页，也不会自行推进游标。每次 `pull` 同时读取发现与测验目录，任一辅助读取失败会使整页失败；若宿主希望互不阻断，需要另行设计接口并由宿主决定失败策略（当前实现优先安全，不返回半页）。
  3. 在调用 `QuizDiscovery.checked` 前，插件实例必须已由一次成功的 `pull` 观察过该测验目录；`locate` 不会为了发现 ID 访问网络或打开尝试。目录缓存、上次读取布局、同修订选项冲突检测和课次/提醒/证据去重目前均为**进程内内存**，重启后需宿主重新拉取目录并持久化提醒/证据（本模块未新增存储接口）。
  4. 宿主若需要持久化提醒幂等或出勤状态，应把本模块的 `Evidence`/`Reminder`/`LessonStateSnapshot` 作为本地语义输入自行落库；不要把这套合成事件证据当成平台独立回执。
  5. 真实 LIVE 适配器需要独立的字段映射、登录/授权、只读边界和网络隔离验证；本线未提供任何真实传输、浏览器或模型调用。`YuketangTransport` 的调用方可按真实页面/API 实现，但必须满足本交接的完整范围与显式证据约束后再启用。
- 真实环境下 `ordinal`、`receiptId`、分页结束标记、未发布提示、独立题面页面和选项重排的字段可能不存在或不同；当前只验证合成协议。`Clock` 用于采集时刻和证据时间，`ZoneId` 被规范化进时钟；合成协议要求 `dueAt` 带显式时区偏移，未实现本地日期猜测。
- 提醒/证据/状态无后台调度和持久化；证据日志容量上限 20,000 条，课次/测验缓存随实例存活，未实现跨进程恢复或定期清理。
- 本轮没有真实账号、网络访问、浏览器、外部模型、签到、入课、答题提交、消息或红包动作；后续现场验收需另获授权，按六项独立证据分别核对后再宣称实站可用。

## 测试清单（完整类名）

- `org.quietcampus.yuketang.PullInputHistoryTest`（18）：`twentyThenElevenLogsWithExplicitEndMarker`、`missingEndMarkerIsRejectedAndNotReportedAsEmpty`、`invalidPaginationEvidenceCombinationsAreRejected`、`duplicateRowsAreCollapsedAndConflictsAreRejected`、`overlappingPageRowsAreStableAndHostDeduplicates`、`replayKeepsKeysRevisionsAndCursorStable`、`loadFailureRetryAndExpiredSessionKeepHostCursor`、`expiredCursorIsNotSilentlyRestarted`、`cursorCannotBeReplayedAgainstAnotherBinding`、`pagesAndLocalKeysIsolateDeploymentAccountClassAndLesson`、`lessonAndRecordIdsArePartOfStableLocalKey`、`recordFromAnotherScopeIsRejected`、`duplicateSourceAliasCannotMapToTwoBindings`、`restartFromCommittedCursorKeepsKeysAndRevisions`、`explicitUnpublishedIsDistinctFromEmptyAndFailure`、`historyRowsCanOnlyBecomeLessonClues`、`interruptedPullDoesNotCallTransport`、`closeIsIdempotentAndStopsPull`。
- `org.quietcampus.yuketang.LessonEventsTest`（18）：`discoveryJoinAttendanceQuizAndEndKeepSeparateEvidence`、`duplicateFramesAndRepeatedQuizFramesEmitOneReminder`、`outOfOrderQuizIsAlertedOnceAfterOpenAndEndedLessonNeverAlerts`、`lateOldLessonEventsDoNotRemindAndQuestionIdsStayPerLesson`、`questionIdsAreIsolatedAcrossClasses`、`identitySwitchKeepsLessonStateSeparate`、`businessFailureWithClassroomTokenIsNotAttendance`、`attendanceWithoutIndependentReceiptStaysUnknown`、`conflictingAttendanceReceiptsNeverBecomeConfirmed`、`joinLoginQuizAndConnectionNeverConfirmAttendance`、`independentAttendanceRequiresSameIdentityAndLesson`、`incompleteDiscoveryEntriesNeverRemindAndAllowedScopesAreIsolated`、`pullDiscoveryOnlyAppliesItsOwnBindingAndUnknownIdentityIsRejected`、`reconnectReplaysDoNotDuplicateAndUnsupportedFramesHaveNoEffect`、`ordinalAndFrameConflictsAreRejectedWithoutReminders`、`discoveryFailureFailsPullWithoutPartialPage`、`eventProcessingNeverCallsTransportOrImplementsActionOutput`、`closeIsIdempotentAndStopsAllWrites`。
- `org.quietcampus.yuketang.QuizPreviewTest`（10）：`unsafeQuizStatesAreNeitherDiscoveredNorReadable`、`explicitUnpublishedClearsPreviouslyObservedPreview`、`catalogRevisionChangeInvalidatesOldSelectionAndRegressionIsRejected`、`malformedPreviewFramesAreRejectedWithoutPartialSheet`、`identicalDuplicateFramesAreDeduplicated`、`optionReorderAtSameRevisionIsRejectedAndLastLayoutIsPreserved`、`transportFailureTimeoutAndInterruptionKeepNoPartialLayout`、`locateUsesOnlyPreviouslyObservedRecordsAndNeverOpensAnAttempt`、`catalogScopeMismatchAndNonIndependentEntriesAreNotPublished`、`logTitleCannotCreateQuizPreview`。
- `org.quietcampus.yuketang.YuketangSharedSampleTest`（3）：`sharedSampleFromInputToReadback`、`staleDraftIsBlockedBeforeFirstChangeForAccountBatchOrOptionOrder`、`reviewOnlyDraftLeavesEveryControlBlankAndSingleUseAdapterIsRejected`。

以上共 49 项本模块 JUnit 测试，全部通过、跳过 0；公共契约 `org.quietcampus.api.StudyBoundaryTest` 7 项通过。测试只使用内存合成数据、临时内存控件和 `TestWire.FakeTransport`，不连接真实网站、模型、浏览器或本地个人资料。

---

## 第二轮交付（C4–C6，2026-12-30）

**结论：C4 合成页面与正式代码路径已交付；C5 离线事件恢复与宿主去重已交付；C6 合成题面和“只有随堂小测”联测已交付。真实网站只读、真实课堂事件、真实题面与真实回执均未在本环境执行，仍待 Astra A 审查后另行授权核对。**

开工时实际仓库 HEAD 为 `f179362`。本轮只修改 `plugins/yuketang/src` 与 `plugins/yuketang/HANDOFF.md`；未修改 POM、`plugin-api`、`domain`、`app`、`core`、`desktop`、其他插件、工具或研究探针，未提交、未切分支、未推送。DPSK 会话未打开真实网站、真实会话、`.local`、个人资料、用户数据库或密钥；未启动真实浏览器；没有模型调用、没有入课/签到/作答/保存/发送/提交。

| 任务 | 状态 | 实际交付与证据 |
| --- | --- | --- |
| C4 正式传输与课堂日志 | **PASS（离线合成页面）；真实页面待验** | 新增 `org.quietcampus.yuketang.YuketangConnector`，公开无参、实现 `CourseConnector`，ID `yuketang`；`match(Selection)` 只读目录卡片，`open(Context)` 返回 `LIVE` 会话。正式路径提供 `PlaywrightYuketangBrowserFactory` 与 Chrome 专用 profile 的只读导航/受限请求适配；同一 `YuketangLiveParser` 同时被正式路径与 `YuketangConnectorTest` 的注入页面使用。详见下文。 |
| C5 开课发现与事件恢复 | **PASS（离线合成事件）；真实被动事件传输 BLOCKED/未证明** | 列表卡片同范围的开课提示只转成 `ANNOUNCEMENT`，不点击入口、不握手；`YuketangConnectorTest.openNoticeBecomesOnlyAnnouncementAndNeverProvesAttendance` 覆盖。既有 `LessonTracker`/`EvidenceJournal` 复核通过：断线重放、同题号下一节重用、乱序、过期/结束、前课退场、账号切换、失败业务码带令牌、出勤独立回执等结论均保留在 `LessonEventsTest`（18 项）。新增离线重放测试验证首次 2 条唯一提示、重开回放键/修订不变、宿主按 `ItemKey+revision` 去重。 |
| C6 随堂题内容与最小联调 | **PASS（合成题面/无独立测验联测）；真实 PREVIEW 未申请** | LIVE 会话明确拒绝 `PREVIEW` 权限，不实现 `QuizDiscovery`，不把日志标题、开课提示或事件题号当成题干；`YuketangConnectorTest.inClassQuizOnlyLiveCourseDoesNotInventIndependentQuizWhileSyntheticPreviewStillRehearses` 验证只有随堂小测时 LIVE 只产生 `ANNOUNCEMENT`/`LESSON`，无 `QUIZ`/`ASSIGNMENT`。完整合成题面继续走原有 DEMO `YuketangPlugin`、`QuizDiscovery`、`InMemoryQuizRehearsal`；三题样例回读 `filled=2, untouched=1`，目录移除/未发布后旧目标不可读。 |

### 本轮入口与工厂参数

- `YuketangConnector`（`org.quietcampus.yuketang.YuketangConnector`）：
  - `public YuketangConnector()` 无参工厂，ID 固定 `yuketang`；构造、`id()`、`open(Context)` 不读盘、不联网、不启动浏览器。
  - `match(CourseConnector.Selection)`：仅允许 `section=classroom`。启动注入的只读浏览器并读取官网“我听的课”目录，读取页面可见账号/部署、卡片标题、卡片自己的班级标签和开课提示；不点击课程卡片，不进入课程。匹配要求标题按 `Selection.courseHint` 字面包含、`groupHint` 精确等于卡片班级标签（仅把标签内换行/连续空白规范为单个空格，不删除任何后缀），`expectedAccount` 精确匹配页面账号。无候选、多候选、缺标签、缺账号/部署证据、页面状态不明、账号不符都拒绝，不会取首项或返回其他班级。
  - `open(Context)`：校验 `Context` 中每个绑定；只接受 `section=classroom`、权限必须包含 `LOGS`、可附带 `TASKS`/`OPEN_NOTICE`，并拒绝 `PREVIEW`、缺少 `LOGS`、非 `classroom`、非 `yuketang` 插件 ID。返回 `CourseConnector.Session`（同时是 `PullInput`、`AutoCloseable`），`id=yuketang`、`apiMajor=1`、`origin=LIVE`。本轮 LIVE 会话不实现 `QuizDiscovery`。
  - `YuketangLiveSession.pull(SourceKey, Optional<String>)`：只接受本会话 Context 内的来源；关闭后调用抛 `IllegalStateException`。所有页面访问均由显式 `pull`（或显式 `match`）触发，浏览器在第一次需要时懒启动；会话成功后复用，失败/中断时关闭浏览器以便下一次重新校验，`close()` 幂等并关闭注入浏览器一次。
  - 测试/宿主接线的最小形状：

```java
CourseConnector factory = new YuketangConnector();
CourseConnector.Selection selection = new CourseConnector.Selection(
        dedicatedProfile, "classroom", "光学", Optional.of("光电 1 班"),
        Optional.of("已核对账号标签"), clock, Duration.ofSeconds(75));
CourseConnector.Match match = factory.match(selection);
CourseConnector.Binding binding = new CourseConnector.Binding(
        new SourceKey("yuketang", "sample", "class-a"), "classroom",
        match.course(), match.group(),
        Set.of(CourseConnector.Access.LOGS, CourseConnector.Access.OPEN_NOTICE));
CourseConnector.Context context = new CourseConnector.Context(
        dedicatedProfile, match.accountLabel(), List.of(binding), clock, Duration.ofSeconds(75));
try (CourseConnector.Session session = factory.open(context)) {
    PullInput.Page page = session.pull(binding.source(), committedCursor);
}
```

  - 传 `match.accountLabel()` 前仍需宿主/用户在本机确认账号与课程；插件只返回唯一匹配，不创建账号授权，也不打开课程。`dedicatedProfile` 必须是宿主选定、已获授权且独占的绝对规范化目录；插件不读取、复制或输出 Cookie、浏览器配置、凭据、完整页面或下载。
- 浏览器边界：`YuketangBrowserFactory` → `YuketangBrowserSession` → `YuketangLogStream`；页面快照只含受控字段 `YuketangDirectoryView`/`YuketangCourseCardView`/`YuketangLogHeaderView`/`YuketangLogRowView`/`YuketangLogBatchView`。`PlaywrightYuketangBrowserFactory` 使用缓存 Playwright Java 1.55.0（POM 中为 `provided`）和本机 Chrome（`channel=chrome`、专用 profile、headless、`acceptDownloads=false`，按 `Selection/Context.timeout` 设置默认超时）；`match` 只在目录页读取，`pull` 才进入已核对课程的“学习日志 → 课堂”列表，不点击上课/直播/签到/进入课堂提示，不打开课次或题目。正式适配器与离线测试使用同一个 `YuketangLiveParser`、`YuketangLiveCursor`、`YuketangLiveKeys` 和 `YuketangNavigationPolicy`。
- 只读导航/请求白名单：仅官方 `https://www.yuketang.cn`；仅 `GET`/`HEAD`/`OPTIONS`；仅允许官方 `/web`、`/web/...` 与登录路径的顶层导航；禁止 `lesson`、`quiz`、`exam`、`homework`、`assignment`、`checkin`、`live`、`classroom`、`enter`、`join`、`start` 路径段；其他协议/主机、`http`、`POST` 等写方法以及直接导航到课次/测验路径全部中止。仅允许点击“我听的课”“学习日志”“课堂”或与已核对课程名完全相同的卡片标题；`上课`、`进入课堂`、`直播`、`签到` 等标签不允许点击。`acceptDownloads=false`，不读取页面完整 HTML，只通过受限 locator 读取标题、班级、日志行和结束提示等字段。
- 错误分类：明确登录缺失/失效 → `InputFailure(LOGIN_REQUIRED)`；浏览器启动失败、超时、profile 占用、未加载完整、缺末页/缺少课堂入口、TASKS 无法证明为空或页面不可用 → `InputFailure(UNAVAILABLE)`；账号/课程/班级/部署身份错配、重复卡片或日志冲突、页面/行结构不符、同一修订内容矛盾、错误游标 → `InputFailure(INVALID_DATA)`；线程中断 → `InterruptedException`；关闭后调用 → `IllegalStateException`。浏览器原始异常和页面内容不进入异常消息或证据，只记录枚举与计数。

### C4 · 日志、分页、版本与恢复

- `pull` 以“完整小列表重读”为策略：每次都滚动读取课堂列表至显式结束提示，再将所有行作为一页返回（`hasMore=false`）。每次 `pull` 生成一个绑定到 `SourceKey + section + course + group + access` 的终止游标 `yktlive1.<SHA-256 指纹>`；同绑定旧游标可接受并触发完整重读，跨绑定/篡改/畸形游标在访问页面前拒绝。该游标不携带页面内容或账号标签。
- 行分类只有 `RawItem.Kind.LESSON`；标题和正文来自可见日志行文本的受控提取，不从标题、日志或开课提示推断 `QUIZ`/`ASSIGNMENT`。稳定键为 `live/lesson/<SHA-256(deployment, account, course, group, lessonKey)>`；开课提示为 `live/announcement/<SHA-256(deployment, account, course, group, noticeKey)>`。`revision` 只使用页面明确 `data-revision`（无值默认 1），绝不用抓取时间递增；同一键同修订内容变化或修订回退在会话内拒绝并保留上次主机记录，不同键可新增；页面中消失的记录不生成删除项。迁移/跨进程仍由宿主已提交记录和修订校验兜底。
- 20 + 11：`pullTwentyThenElevenLogsProducesOnlyLessonsAndStableReplay` 覆盖两个批次合计 31 行、全部 `LESSON`、键稳定、再次带游标重读结果相同。滚动重叠与首屏空白：`scrollOverlapAndFirstBlankScreenRecoverWithoutDuplicates` 覆盖 `PENDING` 页头和 `PENDING` 批次各一次重试后，20 行加含 3 行重叠的 14 行批次得到 31 个唯一键，保留结束标记。缺末页/缺入口/不可用/结构错误分别由 `missingEntryMissingEndAndUnavailableStatesFailClosed` 失败；`empty` 批次只有在明确结束标记下才是空页。明确未发布：`explicitTaskAndLogUnpublishedEvidenceIsNotAFailureOrTaskInvention` 区分 `TASKS` 的 `UNPUBLISHED`/`EMPTY_CONFIRMED` 与 `PRESENT`/`UNKNOWN`（前两者不生成任务并留证，后两者 `UNAVAILABLE`），日志未发布返回空页并留证而不是失败或凭空生成任务。目录不可用：`openNoticeBecomesOnlyAnnouncementAndNeverProvesAttendance` 覆盖目录读取 `UNAVAILABLE` 时日志仍返回，另留 `CONNECTOR_DIRECTORY`/`CONNECTOR_OPEN_NOTICE` 失败或不确定证据，不抹掉历史。
- 并发/关闭/中断：`crossBindingCursorInterruptAndCloseReopen` 覆盖跨绑定与畸形游标、批次读入时线程中断、关闭幂等、关闭后拒绝以及重新 `open` 新会话；`matchClassifiesStatesRetriesPendingAndHonorsInterrupts` 覆盖目录 `PENDING` 重试上限、登录/不可用/无效状态、错误 section、中断和浏览器打开失败。`navigationPolicyRestrictsRequestsAndClicks` 直接验证 URL/方法/点击白名单。未对真实浏览器进程执行这些测试。

### C5 · 开课提示、事件与跨进程恢复证据

- 目录卡片开课提示仅在页面账号/部署、课程名、班级标签与绑定同一卡片完全核对后生成 `ANNOUNCEMENT`（`openNoticeBecomesOnlyAnnouncementAndNeverProvesAttendance`）；优先使用卡片稳定 `noticeKey`（`data-lesson-id`/`data-notice-id`/`data-id` 或注入快照显式键），缺省使用提示文本 SHA-256 稳定内容键，不使用抓取时间。多个同范围卡片、缺标签、目录不可用或无法归属时不发出提示，只在证据中记录 `UNKNOWN`/失败；不会点击“进入课堂”或发起握手，不把开课提示记成本人入课或出勤。
- 既有事件状态机与证据复核仍由 `LessonEventsTest` 承担：`reconnectReplaysDoNotDuplicateAndUnsupportedFramesHaveNoEffect`（断线重连与重放）、`lateOldLessonEventsDoNotRemindAndQuestionIdsStayPerLesson`（前课退场与相同题号下节课重用）、`outOfOrderQuizIsAlertedOnceAfterOpenAndEndedLessonNeverAlerts`（乱序/过期结束）、`identitySwitchKeepsLessonStateSeparate`（账号切换）、`businessFailureWithClassroomTokenIsNotAttendance`/`attendanceWithoutIndependentReceiptStaysUnknown`/`conflictingAttendanceReceiptsNeverBecomeConfirmed`（失败业务码附令牌、无回执、回执冲突）等均继续通过；日志、本人入课、出勤、收到事件、题面证据分别保留在不同 `Evidence.Kind`。
- 本轮新增 `YuketangConnectorTest.replayedOpenAndQuizEventsYieldTwoStableAnnouncementsForHostDedupe`：离线 `YuketangPractice` 注入一条开课、同一来题两次，首次只产生 2 条唯一 `ANNOUNCEMENT`，同会话重放不增加；关闭后新建实例重放同一事件，键与修订逐项相同，宿主按 `ItemKey+revision` 合并后仍为 2 条。跨课次提示分开由既有测试的课次级键保证；目录移除/明确未发布后的旧题面不可读由 `QuizPreviewTest.absentEntryRevokesCachedPreviewWithoutInventingDeletion`、`explicitUnpublishedClearsPreviouslyObservedPreview` 及本轮 C6 联测共同覆盖。
- 可跨进程复原的仅依赖宿主已提交的 `RawItem`（稳定 `ItemKey`、`revision`）、提交游标和宿主提醒回执；插件内的 `LessonTracker`、`EvidenceJournal`、预览目录和本轮 `YuketangLiveSession.observed` 都是进程内状态，不写入明文文件。`YuketangPractice` 的演示路径重启时通过重放同一组合成帧重建内存状态；本轮 LIVE 路径不重建任何真实课堂事件流。
- **真实传输断点**：没有实现或验证真实课堂 WebSocket/握手/随堂题事件接收、真实 `lessonId`/事件序号、本人入课记录、独立签到回执、随堂题题干或提交回执；真实被动事件源需要另行授权和现场证据。当前结论仅到“离线合成事件流 + 列表卡片提示”。

### C6 · 随堂题、合成回演与无独立测验联测

- 真实 LIVE 绑定不接受 `PREVIEW`，LIVE 会话不是 `QuizDiscovery`；因此日志标题、开课提示和事件题号只作为 `ANNOUNCEMENT` 线索，不成为可读题面。真实班级不申请预习题面；真实题面字段仍未核对。
- 完整合成题面继续走 DEMO 的 `YuketangPlugin`（`QuizDiscovery` + `QuizInput.Sheet`）和 `InMemoryQuizRehearsal`，不进入 LIVE 控件。三题样例由 `YuketangSharedSampleTest.sharedSampleFromInputToReadback` 继续验证 `Select(q9,[c1])`、`Select(q2,[n5,n3])`、`Review(q6)`，回读计数 `filled=2, untouched=1`；`staleDraftIsBlockedBeforeFirstChangeForAccountBatchOrOptionOrder` 验证另一账号、另一批次、Q1 选项换序在第一次改动前拒绝，`reviewOnlyDraftLeavesEveryControlBlankAndSingleUseAdapterIsRejected` 验证 Review 不动控件及单次空白副本限制。
- 拒绝能力继续由 `QuizPreviewTest` 覆盖：未结束、已作答、选择即提交、图题缺失、超时、目录未发布/移除、修订变化、重复题号、页面/题号矛盾、选项重排、重复帧、缺页、传输失败/中断等；本轮新增 `inClassQuizOnlyLiveCourseDoesNotInventIndependentQuizWhileSyntheticPreviewStillRehearses` 把 LIVE 的“只有随堂小测、无独立试卷/作业任务”输入与合成三题回演、目录移除后旧题不可读连在一起。没有解析模型回复、调用模型、恢复原始回答、写入文件或进入平台预览。

### 测试、命令、报告与实际结果

环境：Windows x64，PowerShell 7.6.9（显式调用用户缓存运行时的 `pwsh.exe`），JDK 25.0.1，Maven Wrapper 3.9.11，离线 `-o`，模块隔离输出 `target-plugins-yuketang`。未启动真实浏览器或联网访问，Playwright 只作为已缓存 `provided` 依赖编译并在合成测试中以注入页面替身运行。

| 时间点 | 命令 | 实际结果 |
| --- | --- | --- |
| 开工基线 | `& ./tools/Test-DevelopmentLane.ps1 -Lane yuketang` | `LANE_BUILD_OK lane=yuketang module=plugins/yuketang ownTests=50 contractTests=13 deliveryChecks=False`。 |
| 开发中 | `& ./tools/dev.ps1 test -Module plugins/yuketang -Offline` | 本模块 66 项通过（原有 50 + 新增 `YuketangConnectorTest` 16），失败 0、跳过 0；公共契约 13 项通过。 |
| 第二轮交付 | `& ./tools/Test-DevelopmentLane.ps1 -Lane yuketang -Delivery` | `LANE_BUILD_OK lane=yuketang module=plugins/yuketang ownTests=66 contractTests=13 deliveryChecks=True`，退出码 0；脚本生成 [target-lane-report/verification.json](target-lane-report/verification.json)，内容为 `status=PASSED, baseline=f1793621673ee1cf427647169b1c2d418edf1878, ownTests=66, contractTests=13, requiredSuite=16, deliveryChecks=true, realAccess=NOT_TESTED`。未手写或修改该报告。 |
| 收尾 | `git diff --check HEAD -- plugins/yuketang` | 通过，退出码 0。 |
| 收尾 | `git status --short` | 本线仅出现 `plugins/yuketang/src` 新增与 `plugins/yuketang/HANDOFF.md` 修改；其余列出的工作树修改属于既有内容或其他线，未触碰。 |

`YuketangConnectorTest` 的 16 个方法：`factoryAndOpenValidationPerformNoBrowserIo`、`matchUsesOnlyDirectoryCardsWithExactLabels`、`matchRejectsDuplicateMissingNeighborAndWrongAccount`、`matchClassifiesStatesRetriesPendingAndHonorsInterrupts`、`pullTwentyThenElevenLogsProducesOnlyLessonsAndStableReplay`、`scrollOverlapAndFirstBlankScreenRecoverWithoutDuplicates`、`changedLogContentWithoutHigherRevisionIsRejectedAndOldRecordIsKept`、`liveKeysDistinguishDeploymentAccountCourseGroupAndLesson`、`explicitTaskAndLogUnpublishedEvidenceIsNotAFailureOrTaskInvention`、`missingEntryMissingEndAndUnavailableStatesFailClosed`、`wrongAccountCourseClassAndLoginAreRejected`、`openNoticeBecomesOnlyAnnouncementAndNeverProvesAttendance`、`crossBindingCursorInterruptAndCloseReopen`、`navigationPolicyRestrictsRequestsAndClicks`、`replayedOpenAndQuizEventsYieldTwoStableAnnouncementsForHostDedupe`、`inClassQuizOnlyLiveCourseDoesNotInventIndependentQuizWhileSyntheticPreviewStillRehearses`。测试页面由 `ConnectorTestSupport.ScriptedFactory` 注入，正式路径与测试共用 `YuketangLiveParser`；没有真实浏览器调用。

### 真实协议缺口、未核实字段与待整合事项

- **待 A 授权后只读核对的真实字段/DOM**：Playwright 适配器的账号/部署标签、课程卡片、班级标签、课程标题、学习日志入口、`课堂` 筛选、日志行、结束提示和“未发布/暂无”文本选择器目前均为保守启发式，未在真实页面运行过。真实页面的 `data-lesson-id`、`data-notice-id`、`data-revision`、卡片和日志结构、标签换行、登录提示、会话失效跳转、列表结束文案、任务未发布文案、API 请求方法均未核实；当前实现遇到结构不符一律失败关闭，不会空造清单。真实站点若使用 `POST` 读取数据或跨域静态资源，当前策略会保守拒绝/失败，需要 A 审查后另行调整（不得放宽写入或进入课次）。
- **真实运行限制**：Chrome/Playwright 进程实际启动、专用 profile 占用/登录恢复、headless 兼容性、真实页面超时和真实日志滚动行为均未执行；Playwright 的浏览器运行时由宿主 `-CourseWeb` 显式提供，默认构建和本线测试不启动浏览器。专用 profile 由宿主拥有，插件代码不读盘、不复制浏览器资料，但浏览器自身可能按正常运行方式更新该 profile。
- **真实事件与题面**：真实被动课堂事件（WebSocket/握手/event id）、真实本人入课、独立出勤回执、随堂题题干/选项、真实题面只读回顾、真实提交/保存回执均未实现或验证；LIVE 不申请 `PREVIEW`。若后续要接入，需要单独授权和现场证据，不能用日志标题、开课提示或事件题号替代题面证据。
- **跨进程恢复边界**：LIVE 会话的 `observed`、日志/提示证据、目录和输入输出状态仅在内存；“已提交游标 + 宿主 `ItemKey/revision` 与提醒回执”是当前唯一去重/恢复依据。宿主应把 `ANNOUNCEMENT`/`LESSON` 入库并在同一 `SourceKey` 下按稳定键+修订合并；不要在插件外把开课提示当成本人入课、出勤或可读题面。无需新建存储接口、明文文件或修改存储模块。
- **最小接口/权限**：C4–C6 不需要修改公共契约或 POM；正式宿主只需显式创建 `YuketangConnector`、调用 `match` 并由用户确认账号、以确认后的 `Binding` 调用 `open`/`pull`，在宿主侧保留提醒回执。下一阶段最小新增权限是 A 在获授权的专用 Chrome profile 下对“我听的课”目录和指定课程“学习日志 → 课堂”页做一次只读核对，以校正本适配器的选择器/文本/请求方法策略；任何入课、签到、作答、保存、发送、提交、模型调用和真实题面读取都不在本轮授权内。

**证据等级汇总**：静态源码审阅；组件离线 JUnit（合成页面快照、注入浏览器/日志流、注入时钟、临时目录 profile 路径）；断网内存 `QuizRehearsal`；未执行真实浏览器/实站只读；真实写入 0；独立平台回执 0；模型调用 0；网络请求 0（测试替身与 Playwright 适配器均未真实启动）。

---

## 第三轮交付（C7–C9，2026-12-30）

**开工 HEAD：`db1baade46f833ff3f61c5917644cc8d84dd0021`。** 本线只修改 `plugins/yuketang/src` 与本文件；未改公共 API、POM、工具、其他模块或研究探针，未提交、暂存、切分支或推送。工作树中其他对话的既有修改全部保留。DSH 未访问真实教学平台、真实会话、个人资料、`.local`、真实 Chrome profile、凭据或用户数据库；未启动真实 profile 浏览器；新增的真实 Chrome 回放只加载合成 HTML，并让测试上下文中止所有请求、关闭所有 WebSocket。未调用模型、未入课、未签到、未作答、未提交、未发送消息。

| 任务 | 状态 | 实际交付与证据 |
| --- | --- | --- |
| C7 先定位目录失败 | **PASS（离线诊断、断网 Chrome 选择器回放）；实站原因仍待 A 运行诊断确认** | 新增 `YuketangDiagnostics` 与公开静态工厂方法 `public static YuketangConnector withDiagnostics(java.util.function.BiConsumer<String,Integer> sink)`；默认构造器无输出。新增测试包独立入口 `org.quietcampus.yuketang.DirectorySmoke`：默认无参仅做假页面合成自检，`--directory-only` 只读专用 profile 目录、不打开课程详情。新增 `YuketangDirectoryTest`（7 项）在断网 headless Chrome 中回放生产选择器。 |
| C8 日志与事件 | **PASS（离线合成页面、断网 Chrome、注入事件流）；实站日志/开课仍待 A** | 修正 TASKS 未知/存在时阻断日志的问题：任务目录不可确认只记录 `CONNECTOR_TASKS/UNKNOWN`，不生成 `QUIZ`/`ASSIGNMENT`，已确认的课堂日志继续返回。增加部署一致的会话级校验；保留 A 的“有开课提示且无独立日志入口只交付公告、不点活跃卡、不推进日志游标”保护。Playwright 日志结束证据改为只认已核对课堂面板内的标记，并滚动真实面板容器，拒绝全页任意“没有更多”。 |
| C9 验收 | **PASS（合成网页/离线入口）；实站目录、日志总数、开课信号和任务状态未由 DSH 实测** | 断网 Chrome 覆盖分行标题、同名错班、登录失效、部署/账号标签唯一性、错误/隐藏面板、滚动重叠、缺结束、空目录、任务未知、开卡零点击；连接器测试补充部署变化、开课取消、重启稳定键、诊断固定键/回调异常/失败后关闭；原 67 项测试全部保留。 |

### C7 · 诊断协议、原因定位与正式入口

- 诊断公共入口精确签名：

```java
public static YuketangConnector withDiagnostics(
        java.util.function.BiConsumer<String, Integer> sink)
```

  默认 `new YuketangConnector()` 使用无操作诊断；回调异常由 `YuketangDiagnostics` 捕获，不改变授权、读取结果或已记录的成功/失败。回调线程安全地串行调用，输出仅来自两个固定枚举：
  - 阶段键（进入时发送 `1`）：`PROFILE`、`LAUNCH`、`HOME`、`DIRECTORY`、`IDENTITY`、`CANDIDATE`、`DETAIL`、`RECORDS`、`CLOSE`。
  - 计数键（只发非负增量）：`BLOCK_DOCUMENT`、`BLOCK_METHOD`、`BLOCK_RESOURCE`、`BLOCK_SOCKET`、`MATCH_COUNT`、`ROW_COUNT`、`TIMEOUT`。
  - `PROFILE`/`LAUNCH`/`CLOSE` 由连接器与会话生命周期发送；`HOME` 在导航首页前、`DIRECTORY` 在进入目录、`IDENTITY` 在读取唯一账号/部署标签前、`CANDIDATE` 在枚举课程卡片前、`DETAIL` 在确认卡片后进入学习日志前、`RECORDS` 在读日志批次前发送。`MATCH_COUNT` 只累计目标课程标题匹配卡片数，`ROW_COUNT` 只累计目标课程日志批次的唯一新增行数；`BLOCK_*` 由 Playwright 路由计数，`TIMEOUT` 由 Playwright 超时异常计数。所有输出不含地址、请求方法正文、账号、部署、课程名、标题、异常文本或页面快照。

- **对实站目录 UNAVAILABLE 的复核结论（代码分析，非现场结果）**：
  1. 原 `PlaywrightYuketangBrowserSession` 把 `Context.timeout` 强制夹到最多 20 秒，若宿主给的读取预算更长（或目录加载超过该上限）会在浏览器侧提前超时；已改为遵守宿主 `Selection/Context` 校验范围（1 毫秒至 5 分钟）内的实际 timeout，不再自行夹断。
  2. 原 `Playwright.create` 只向驱动进程传入 `PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD`，可能丢失 Windows 所需的 `SystemRoot`/`PATH`/临时目录等基础环境；已改为传入最小基础系统变量白名单并保留跳过浏览器下载标志，不传任意密钥或用户配置环境。
  3. 原“我听的课”只按精确可见文本查找且要求唯一，没有利用 tab 角色；现在先尝试可见的 `role=tab` 精确名称，再退回精确文本唯一匹配，歧义时不点击。
  4. 原目录失败只有笼统 `UNAVAILABLE`；现在通过上述阶段/阻断计数可区分：卡在 `HOME` 且有 `TIMEOUT` → 加载慢/超时；`LOGIN_REQUIRED` → 登录页；`DIRECTORY` 后无卡片或返回 `UNAVAILABLE` → 没有目录入口/未加载；`IDENTITY` 后 `INVALID_DATA` → 账号/部署标签缺失或不唯一；`BLOCK_DOCUMENT`/`BLOCK_METHOD`/`BLOCK_RESOURCE`/`BLOCK_SOCKET` 计数非零 → 被拦截的导航、非只读请求、静态资源或 WebSocket。未放宽任何已拦截类别。
  5. 原 `PlaywrightYuketangLogStream` 用全页文本识别“没有更多”，且滚动 `window`；现在通过 `YuketangPlaywrightPage.classroomPanel()` 选出唯一可见课堂面板，只在该面板内找行和结束标记，并滚动该面板元素。

- **测试包独立入口** `org.quietcampus.yuketang.DirectorySmoke`（位于 `plugins/yuketang/src/test/java`，不是主程序 ServiceLoader 入口，仅由 A 审查后在本机运行）：
  - 无参数：只运行 `ConnectorTestSupport.ScriptedFactory` 假页面的合成自检，不启动浏览器、不读取 profile、不访问网络；成功输出 `YUKETANG_DIRECTORY_SMOKE_OK synthetic=1`；参数错误输出 `YUKETANG_DIRECTORY_SMOKE_ERROR=ARGS` 并退出 2。
  - `--directory-only`：不接收课程、身份、URL 或 profile 路径命令行参数。以环境变量 `QUIETCAMPUS_YUKETANG_PROFILE`（或系统属性 `quietcampus.yuketang.profile`）取得宿主已经授权的独占专用 profile 绝对路径；缺失/无效/不存在时输出固定 `YUKETANG_DIRECTORY_SMOKE_ERROR=PROFILE_MISSING|PROFILE_INVALID|PROFILE_UNAVAILABLE` 并退出 2。运行后只做 `probeDirectory`（首页 → 我听的课 → 目录卡片提取），不打开卡片、不点课程、不读取详情；输出固定行 `YUKETANG_DIRECTORY_SMOKE state=<枚举> cards=<计数> lastStage=<阶段> closed=<0|1>` 与 `YUKETANG_DIAGNOSTICS <允许键=计数...>`，不输出账号、部署、标题、路径或异常正文。退出码 0 仅表示目录状态 `READY`，不代表已核对到具体课程。
  - 该真实模式 **未由 DSH 运行**；A 可在设置专用 profile 环境变量后运行独立入口，或直接使用主程序 `CourseDirectoryCheck` 对 `YuketangConnector.withDiagnostics` 的收集器。二者选一，避免重复访问。独立入口需测试类路径和 Playwright/Chrome 运行时（宿主 `-CourseWeb` 环境）；完整正式路径不依赖本测试入口。

### C8 · 日志、开课、任务分离与恢复

- 来源复核仍由 `YuketangLiveParser` 完成：目录/日志页的可见账号必须唯一且等于绑定账号，部署标签必须存在且在同一会话同一来源中保持稳定；日志页主标题必须等于绑定完整课名、班级标签等于绑定班级，否则 `INVALID_DATA`。部署变化时抛出 `INVALID_DATA`、丢弃本次页并保留宿主旧游标；测试 `deploymentChangeIsRejectedAndChangingBackKeepsTheCommittedCursorUsable` 验证恢复原部署后旧游标可重试。
- `YuketangLiveSession` 保留已确认日志与任务分离：`CONNECTOR_CLASSROOM_LOG`、`CONNECTOR_TASKS`、`CONNECTOR_DIRECTORY`、`CONNECTOR_OPEN_NOTICE` 分别留证。`TASKS` 为 `UNPUBLISHED`/`EMPTY_CONFIRMED` 时留证且不生成独立任务；`PRESENT`/`UNKNOWN` 时也不阻断课堂日志，只留 `CONNECTOR_TASKS/UNKNOWN`，不凭空生成 `QUIZ`/`ASSIGNMENT`。宿主不得把“未返回独立任务项”当成平台确认无作业；需要任务状态的宿主应以 `TASKS` 证据/绑定策略另行核对。测试 `explicitTaskAndLogUnpublishedEvidenceIsNotAFailureOrTaskInvention` 与新场景均覆盖该行为。
- 开课卡片保护保留：Playwright 适配器对同范围卡片有开课提示时拒绝点击，`YuketangLiveSession` 在 `hasIndependentLogEntry()` 为假时只返回已验证的 `ANNOUNCEMENT`，以输入游标原样返回而不推进日志恢复点；`liveCardNeverNavigatesToLogsOrAdvancesTheirCursor` 继续通过。Playwright 正式适配器默认不声称存在独立日志入口（保守），因此真实页面只要检测到开课提示，本轮只交付公告、不尝试点活跃卡；这是 C8 的安全选择。
- 日志滚动/结束：`PlaywrightYuketangLogStream` 只在已确认课堂面板内读取 `data-lesson-id`/日志行，滚动该面板元素；结束标记只来自该面板。面板不存在/多个可见候选/无法唯一确定时失败关闭（`UNAVAILABLE`），不使用全页文本。行仍只保留标题和固定 `"课堂日志"` 正文，避免复制可能含答案的列表片段。`ROW_COUNT` 只按唯一新增行计数；同键同修订不同内容或行读取异常会拒绝。
- 开课公告稳定键/取消/重启：`cancelledNoticeProducesNoNewAnnouncementAndRestartKeepsTheSameKey` 验证提示消失后不产生新公告，重启后同一课程/班级/提示键/修订产生同一 `ItemKey` 和 `revision`；已有事件重放、跨课次、账号切换、失败码附令牌、无回执/冲突、出勤确认和 `YuketangPractice` 重开测试继续通过。真实课堂事件流、本人入课、独立出勤回执和真实题面仍未实现/未验证，真实发现与离线事件回放、出勤证明严格分开。

### C9 · 合成网页与断网 Chrome 覆盖

- 新增 `YuketangDirectoryTest`（7 项）通过 headless Chrome（`channel=chrome`）在本地 `setContent` 合成 HTML 上调用生产 `YuketangPlaywrightPage`、`PlaywrightYuketangLogStream` 和 `PlaywrightPageSupport`；每个测试页面的所有 HTTP(S) 请求 route 均 `abort`，WebSocket route 均关闭，不使用真实 profile、不导航真实站点。测试方法：
  - `productionSelectorsReadScopedCardsAndWrappedLabels`：卡片标题/班级分行、同标题不同班级、账号/部署唯一、`MATCH_COUNT`、可见 tab 点击；
  - `loginMissingIdentityEmptyDirectoryAndMissingTabAreDistinct`：登录提示、缺账号标签、重复账号标签、空目录、缺目录页签；
  - `classroomPanelScrollIsScopedAndPageWideDecoyEndMarkerIsIgnored`：面板内滚动后追加含 3 行重叠的 14 行和结束标记，得到 31 个唯一键，页面级诱饵“没有更多了”不生效；
  - `missingEndAmbiguousPanelAndEmptyPanelAreHandledExplicitly`：缺少结束标记、两个可见面板、隐藏错误面板、空面板明确结束；
  - `taskAvailabilityUsesOnlyExplicitVisibleMarkers`：未发布、暂无试卷、存在任务项、未知四种任务状态；
  - `activeCardExtractionNeverClicksTheLessonEntry`：含开课提示的卡片只提取、不触发卡片点击；
  - `directorySmokeDefaultEntryRunsOnlyTheSyntheticSelfCheck`：`DirectorySmoke` 默认合成模式与错误参数。
- 原有 `LessonEventsTest`（18）、`PullInputHistoryTest`（18）、`QuizPreviewTest`（11）、`YuketangSharedSampleTest`（3）、`YuketangConnectorTest`（20）全部保留并通过；总模块测试 77 项，跳过 0。`YuketangConnectorTest` 新增/调整覆盖部署变化、开课取消/重启、诊断固定键与回调异常、TASKS 未知不阻断日志；`DirectorySmoke` 真实模式未在 DSH 执行。

### 第三轮命令、报告与结果

环境：Windows x64，PowerShell 7.6.9（显式调用本地 `pwsh.exe`），JDK 25.0.1，Maven Wrapper 3.9.11，离线 `-o`，模块输出 `target-plugins-yuketang`。Chrome 回放只在合成 HTML/断网 route 下运行；`DirectorySmoke --directory-only` 与真实 profile 均未执行。

| 时间点 | 命令 | 实际结果 |
| --- | --- | --- |
| 开工基线 | `& ./tools/Test-DevelopmentLane.ps1 -Lane yuketang` | `LANE_BUILD_OK lane=yuketang module=plugins/yuketang ownTests=67 contractTests=13 deliveryChecks=False`。 |
| 开发中 | `& ./tools/dev.ps1 test -Module plugins/yuketang -Offline` | `Tests run: 77, Failures: 0, Errors: 0, Skipped: 0`；其中 `YuketangDirectoryTest` 7 项通过（真实 headless Chrome、全部请求中止），公共契约 13 项通过。 |
| 交付前复验 | `& ./tools/Test-DevelopmentLane.ps1 -Lane yuketang -Delivery` | `LANE_BUILD_OK lane=yuketang module=plugins/yuketang ownTests=77 contractTests=13 deliveryChecks=True`；脚本生成 [target-lane-report/verification.json](target-lane-report/verification.json)。 |
| 收尾 | `git diff --check HEAD -- plugins/yuketang` | 通过，退出码 0。 |
| 收尾 | `git status --short` | 仅本线授权路径出现 `plugins/yuketang/src` 新文件/修改与本文件；其他线工作树修改保留。 |

机器报告（未手填、由最后交付命令生成）：`schema=2`、`lane=yuketang`、`baseline=db1baade46f833ff3f61c5917644cc8d84dd0021`、`status=PASSED`、`suite=YuketangDirectoryTest`、`ownTests=77`、`contractTests=13`、`requiredSuite=7`、`deliveryChecks=true`、`realAccess=NOT_TESTED`。

### 第三轮真实协议缺口、失败阶段与待整合

- **真实目录尚未跑通**：DSH 无法读取真实 profile，也没有访问真实站点；`DirectorySmoke --directory-only` 需要 A 用授权专用 profile 本机执行。此前实站 UNAVAILABLE 的确切根因仍未现场确认；上述超时上限、Windows 环境、tab 匹配、阻断统计四项是代码排查结果和修正，不代表已在实站证明。
- **真实页面待核实**：账号/部署标签选择器、课程卡片标题/班级结构、学习日志/课堂 tab 与面板结构、分页加载等待时间、结束标记文案、任务未发布/暂无文案、`data-*` 属性、静态资源域名和 API 是否使用 POST 均未核对。当前只读策略仍只放行官方同源 GET/HEAD/OPTIONS，阻断的请求只通过诊断计数报告，绝不放宽为泛化放行；A 审查后若需调整，必须针对已核对路径和资源单独验证。
- **真实日志/事件/题面未验**：未证明真实目录返回具体候选、日志首屏/滚动/唯一记录总数/结束证据、重开、开课信号或独立任务状态；未获取真实题面、未入课、未签到、未握手、未作答、未提交、未调用模型。真实 `DirectorySmoke` 成功时也不代表进入课堂或确认出勤。
- **跨进程恢复**：仍依赖宿主已提交游标、`ItemKey/revision`、稳定事件键与宿主提醒回执；插件会话内 `observed`、部署记录和课次状态仍是内存。任务目录 `UNKNOWN` 只作为证据记录，不生成任务；宿主需按证据/绑定策略避免把未知当无作业。
- **下一步最小动作**：A 在审查本线源码后用统一 `CourseDirectoryCheck` 或 `DirectorySmoke --directory-only`（profile 路径仅经环境变量传入）做一次只读目录核对，读取诊断阶段和 `BLOCK_*`/`TIMEOUT` 计数；若仍失败，按阶段定位并在授权范围补验选择器/超时/请求类别，不进入课堂、不签到、不作答、不写平台。
