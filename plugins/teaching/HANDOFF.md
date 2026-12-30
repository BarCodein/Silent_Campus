# 教学插件交接

教学平台须按课程、身份和入口分别给出实测状态。 平台开发前执行根 AGENTS.md 的调研与验证要求，交接附[验收清单](../../docs/tasks/coordination.md#平台调研与集成验收)所列证据和后续任务。

## 2026-12-30 从列表到加密工作区、任务与简报

本轮已用临时 `PrivateWorkspace` 和合成数据验证下述流程。依赖 `core`、`storage-sqlite` 仅在教学模块的测试范围内生效。线上入口、权限及实际推送仍由 01 接入。下方较早记录按当时范围保留。

### 投影与提醒

直接将整个教学收件箱交给通用规则，实测会把带“请立即签到”“请完成本次作业”的课堂日志当成行动，并把同名改期前后的两个记录键分别建成任务。请在后台先提交来源记录和游标，再按来源调用 `TeachingProjection.select`。必须传入该授权来源完整的已提交记录，每键取最新修订。只传最近一页可能漏掉旧截止。单来源示例中，`snapshots` 为投影后读到的全部任务快照。

```java
var rows = db.inbox().items(source);
var selection = TeachingProjection.select(source, rows);
for (var item : selection.ready()) {
    processor.process(item, MessageContext.empty());
}
db.putProcessorState(processor.exportState());
var eligible = snapshots.stream()
        .filter(row -> row.task().evidence().stream().anyMatch(selection.readyKeys()::contains))
        .toList();
var plan = new ReminderPlanner(clock).plan(eligible, focus);
```

- `lessons()` 只展示课堂日志。新鲜的开课线索另从本次成功读取的 `TeachingReview.currentLesson()` 获取。不得由标题推导签到、入课或交卷。
- `conflicts()` 每组保留同一来源、同一类型、完整标题相同的多个记录键。没有可靠任务号时，改期与真正的同名任务都可能如此。保留旧任务及全部证据，暂停整组自动投影和提醒，在界面单列核对。它们不会自行成为简报中的待确认项。不要绕过筛选直接对全库调用 `ReminderPlanner.plan`，已排队的旧截止也需在投递前复核。标题同时变化时无法可靠关联。只有在首次投影前已有独立核实的课程和任务双重映射时，才可将其传入 `MessageContext`。已投影记录不能靠更换映射重绑。
- 完整截止按北京时间精确到秒。只有日期的手工导入待办进入 `NEEDS_CONFIRMATION`，等用户选择后调用 `processor.resolve` 并保存处理器状态。未知日期保留空截止。单纯到点列入逾期。来源明确显示“已截止”时，本人进度仍为未知，现有单证据待办在核心中转为 `CANCELLED`，界面可注明“活动已截止，交卷情况未知”。
- 提交作业与互评分开。首次出现即明确已交的记录不建待办，同键更高修订明确已交则完成已有任务。列表缺项不删除。游标只保存上次列表的修订，暂时缺席后再出现可能产生新修订，提醒应结合完整证据键、截止及既有回执去重。已完成项后来再显示未交，需用户核实后显式重新打开。
- `DailyBriefing` 传入完整授权范围的记录及当前 `InboxMarks`。未参与投影的记录将重要性设为 `false`。任务使用筛选后的快照。归档影响简报，独立任务提醒仍须单独判断。专注时只放行 `plan.urgent()`，`deferred()` 中的任务仍可在简报分组查看。消息和任务可能指向同一件事，宿主需防止重复投递。
- 测试宿主 [TeachingFlow](src/test/java/org/quietcampus/teaching/TeachingFlow.java) 仅演示单个来源和一页任务。生产端需完整翻页，另处理其他来源、跨来源证据和无证据的手工任务，保留用户核对结果。每个工作区共用一个处理器，从配套的 `db.processorState()` 恢复。收件箱、任务、处理器状态分别提交。重启先重放已提交记录，再决定能否提醒。

### 离线验收

[TeachingWorkflowTest](src/test/java/org/quietcampus/teaching/TeachingWorkflowTest.java) 通过正式 `SyncService` 配合合成读取器、显式可见表格导入、真实加密 SQLite 和固定业务时钟，验证重启重放、修订冲突、人工决议、同名隔离、改期及专注。登录失效、错班、缺少列表、坏日期和状态冲突保留旧游标及成功时刻。中断不推进。分别在收件箱提交后、任务写入但处理器状态未保存时重开并重放，无重复任务和证据。

三条命令共用 `target-plugins-teaching`，逐条执行。日常三项属于完整浏览器套件。常规验证不会启动浏览器。

```powershell
& ./plugins/teaching/src/test/verify-browser.ps1 -Daily
& ./plugins/teaching/src/test/verify-browser.ps1
& ./tools/dev.ps1 verify -Module plugins/teaching -Offline
```

本轮常规验证从教学 28 项增至 40 项，含 12 项工作区联测。上游 core 275 项、storage-sqlite 111 项全部通过。浏览器得到 `TEACHING_DAILY_OK tests=3` 和 `TEACHING_BROWSER_OK tests=19`。以上均零失败、错误和跳过。三项日常场景已接到加密库和简报。

| 合成场景 | 实测 |
| --- | --- |
| MOOC 列表 12 条 | 6 项待办，专注时 3 项临期放行、3 项暂缓，重开再读无重复 |
| 雨课堂两屏日志 30 条 | 1 条当前开课线索，重开后 30 条日志、0 项待办 |
| 雨课堂本人选取表格 3 行 | 2 项待办，今日与待确认各 1 项，专注时均暂缓，重开重放无修改 |

浏览器使用隔离的临时配置和合成页面，工作区另用独立临时目录。未使用真实账号、课程或个人配置，未执行应用窗口、实际推送、硬件断电或真实站点兼容性验收。

## 2026-12-30 作业、小测与开课提醒的只读核对

适用于本轮及后续接线。下方旧记录保留当时的测试基线。只改 `plugins/teaching/`，保留两个正式插件的构造器、来源标识、`TeachingReader` 和 `t1` 游标。没有注册或启动真实插件，没有修改应用、构建依赖及 P0。

### 给 01 的只读入口

`TeachingReview.read` 在后台按绑定拉取一次。返回结果只在内存中核对。正式同步仍可直接使用原来的 `MoocInput`、`YuketangInput` 和 `SyncService`。同一次操作只选择一种读取方式，避免重复访问。首次使用传 `Optional.empty()`，常规核对传该来源上次已成功保存的游标。以下变量中的 `reader` 是宿主已核准的专用读取器，或离线注入的合成读取器。

```java
var review = TeachingReview.read(binding, reader, clock, committedCursor);
var totals = review.counts();
var tasks = review.tasks();
var current = review.currentLesson();
var page = review.page();
```

- `tasks()` 只含作业和小测，按逾期、北京当天、以后、未给出完整时刻、已完成排列。每项有 `item()` 和 `timing()`。本人状态取 `item().progress()`。已截止、正在提交阶段、前往作答等都不能推断本人进度。只在已核实的同一任务块内识别明确个人标签，互评状态与提交截止分开。
- `counts()` 给出类型、个人状态和时限计数，状态计数不含课堂日志。`second.compareWith(first)` 只接受相同绑定，给出新增、改变、未改变和未观察到的数量。缺项不代表删除。按来源、账号、课程、期次或班级隔离，不把相同标题、时间或页面元素编号当成跨入口的稳定任务号。MOOC 和 SPOC 必须使用不同的 `SourceKey.scope` 和配套游标。更名、改期保留新旧记录待核对。
- `currentLesson()` 只有新鲜、唯一的“正在上课”记录才给出 `LessonHint(item, startedAt, validUntil)`。有效上限取观察后两分钟、开课后三小时、北京次日零点中最早者。两分钟是防止重放旧页面的保守选择，未据此推定课程时长。时钟早于采集时刻、有多个候选或线程中断均不提示。发送前应再次核对有效期、最近一次成功读取及授权，按完整记录键去重，失败后丢弃上一轮候选。建议只提醒用户从本人常用入口查看。这条线索不能证明入课、签到或交卷。
- `review.page()` 是 `PullInput.Page`。在专属加密工作区同事务提交记录和游标后，才能把该页任务交给 `TaskProcessor`。身份或内容未核实、游标失效、登录过期、异常及中断均不能按空列表覆盖。记录和游标不可写日志。只输出 `review.counts()`、比较计数和 `ChromeTeachingReader.diagnostics()` 的枚举及计数。
- 课程入口限定已选择的分区面板，复核当前账号和主标题。加载时等待已知遮罩消失，完整列表与空提示冲突时拒绝。SPOC 允许本班未发布和明确“源课程内容”同时存在。雨课堂要求唯一选中“课堂”，拒绝活动混杂、其他筛选面板及与条目分离的开课提示。没有新增访问路径、点击详情、开始答题、入课、上传、提交或签到能力。

### 雨课堂课后任务与可见清单

[雨课堂实测](../../docs/research/yuketang-p0.md)只确认了学习日志的开课线索，试卷与线上学习当时为空。没有可信课后作业模板。新增的 `VisibleTaskImport` 只接受本人明确选择并核对的四列文本，未作为在线读取器注册。插件不读取剪贴板、不打开文件或页面。字段行用于本地比对，无法证明来源账号的真实性。

```java
var source = new SourceKey(VisibleTaskImport.YUKETANG, "demo-account", "term-a-list");
var expected = new CourseBinding(source, "示例用户", "合成力学", "甲班");
var selected = "雨课堂\t示例用户\t合成力学\t甲班\n"
        + "作业\t运动规律报告\t2027-01-02 09:15\t未提交\n"
        + "小测\t第一章复习\t2027/01/03\t未知";
var importer = new VisibleTaskImport(expected, clock);
var review = importer.review(selected, Optional.empty());
```

- 制表符分列，首行依次为平台、账号显示名、课程、期次或班级。其后每行依次为类型、标题、北京时间截止、本人状态。显式类型支持作业、课后作业、测验、测试、小测、课后试卷。MOOC 和 SPOC 还可分别单列互评，状态用已互评、未互评、互评阶段或未知。
- 清单专用来源标识分别为 `VisibleTaskImport.MOOC`、`VisibleTaskImport.SPOC`、`VisibleTaskImport.YUKETANG`，对应首列 MOOC、SPOC、雨课堂。禁止与浏览器来源复用标识或游标。只需要数据页时调用 `importer.parse(selected, committedCursor)`。宿主应标注“手工导入”，只代表用户本次选择的范围。
- 日期接受带年份的斜线、横线或中文年月日，时刻可含秒。仅有日期保留原意，`dueAt()` 为空。缺失时间或状态可填写 `?`。明确已提交、已完成、未提交及小测的已交卷、未交卷才转换为相应个人状态。无法识别、夹杂课堂活动、列数错误、重名同截止状态冲突或超过 256 行则整批拒绝。重复导入原样数据沿用修订。

### 离线复验

以下三条命令共用 `target-plugins-teaching`，逐条执行。两套浏览器命令只使用临时配置、无头 Chrome 和拦截请求的合成页面。快速核对的 3 项已包含在完整 19 项中。

| 从工程根目录执行 | 结果 |
| --- | --- |
| `& ./plugins/teaching/src/test/verify-browser.ps1 -Daily` | `TEACHING_DAILY_OK tests=3` |
| `& ./plugins/teaching/src/test/verify-browser.ps1` | 开工前 8 项，收尾 `TEACHING_BROWSER_OK tests=19` |
| `& ./tools/dev.ps1 verify -Module plugins/teaching -Offline` | 开工前 13 项，收尾 28 项，零失败、错误或跳过 |

日常样本覆盖 6 项 MOOC 小测和 6 项作业，等待陈旧列表更新，浏览器重启后 12 项全相同。雨课堂从 20 条滚动到 30 条，只有一个有效开课提示，0 条作业混入。另从合成表格选择 3 条可见课后任务，区分未交卷、已交卷和未知进度，排除隐藏行及表外开课提示。

四个缺陷先用合成回归复现再修复，涉及登录遮罩下残留内容、其他课程分区的同名卡片、分行互评截止误作提交截止、旁栏开课提示误归属。完整套件另测临时登录恢复、空列表、同名异期和同日不同任务、选中筛选与面板不一致、动作入口拦截等。

尚未验证真实站点模板和路由、正式应用接线、加密库提交及提醒投递。这里读取的是列表元数据，不能把 `item.body()` 的状态摘要当成题干、作业要求或提交凭证。没有进入真实课程、获取题目、调用外部模型、选择文件、提交或签到。当前没有需要用户处理的事项。

## 02 接续 Q、R、S

按 01 的最新分工仅维护本模块。原有构造器、插件 ID、读取方法及游标格式不变。优先使用这里的新增说明，下方保留 04 原始交接作为基线。

### 2026-12-30 11:04 离线验收

- `& ./tools/dev.ps1 verify -Module plugins/teaching -Offline` 开工前 7 项，收尾 13 项全部通过。新增导航与资源边界、个人与跨平台目录拒绝、启动前中断、实时标签失效、256 行上限及重放。
- `& ./plugins/teaching/src/test/verify-browser.ps1` 独立 8 项全部通过，输出 `TEACHING_BROWSER_OK tests=8`。使用临时、离线、拦截全部页面请求的合成 Chrome 配置。额外覆盖两个延迟或新窗口、同名异期和已结束卡片、SPOC 源课程任务、日志区域切换和日期换行、静态脚本白名单、阻止非 GET 与未核准资源、匿名诊断。两条命令使用相同构建目录，按顺序运行。
- `git diff --check -- plugins/teaching` 通过。未访问真实网站、真实账号或用户浏览器配置，未执行 P0，未入课、开始作业、作答或签到。01 负责授权范围内的现场核对和宿主集成。当前不要求用户补充资料。

### 01 的诊断入口

```java
var reader = new ChromeTeachingReader(dedicatedProfile,
        ChromeTeachingReader.Section.MOOC, Set.of());
var input = new MoocInput(binding, reader, clock);
try {
    var page = input.pull(binding.source(), committedCursor);
    // 宿主先提交记录及游标，再发布同步结果
} finally {
    var stats = reader.diagnostics();
    var matched = stats.count(TeachingDiagnostics.Counter.TARGET_CARDS);
    // 界面只传递 stats.stage()、stats.outcome() 和必要计数
}
```

- 读取器按实例串行。未开始时是 IDLE / NOT_RUN。失败仍可取最近结束的读取阶段与结果。若在进入读取器前就因来源或游标拒绝，或在读取后解析日期失败，宿主以 `InputFailure` 或同步状态为准。读取成功不等于仓储已提交。
- `ACCOUNT_MATCHES`、`SECTION_MATCHES`、`COURSE_TITLES`、`GROUP_MATCHES`、`INACTIVE_CARDS`、`TARGET_CARDS` 分别帮助检查身份、分区、同名、班级或期次、过期和最终卡片。`MENU_MATCHES`、`ARTICLES`、`TASK_HEADINGS`、`DEADLINES` 用于任务页。`LOG_PANELS`、`LOG_HEADINGS`、`SCROLLS` 和 `END_MARKERS` 用于日志覆盖范围。另有弹窗、拦截方法、文档、资源和连接计数。只有枚举和数量，不输出网址、页面内容、错误原文、目录、账号、课程或游标。

### 只读边界与模板

- MOOC 原入口使用 `Section.MOOC`，SPOC 通过 `Section.SPOC` 明确选择。二者使用不同的 `SourceKey.scope` 和配套游标。SPOC 选择独立课程分区、菜单项、四级标题与最近的单任务截止容器。同屏出现“未发布”提示与源课程列表时，不能按空课处理。两种入口都不展开详情，不打开题目，不将互评截止混作提交截止。
- 雨课堂用原始 `new ChromeTeachingReader(path)`。先核实“我听的课”选中，再核实同一课程卡中的精确课程和班级。只读取学习日志“课堂”筛选。允许可见的具名日志区域或唯一选项卡面板、合并日期时间行和同日日期继承。仍需要明确的列表结束证据。正在上课的文字仅在北京当天开始后 3 小时内保留为实时状态，未来、跨日或过期改为“实时状态已过期”，历史记录和 UNKNOWN 进度保留。该时长是保守的提醒窗口，不代表课程实际结束时间。
- P0 只记录了站点入口、部分路径形态和可见页面结构，没有保留实际深层地址、外域清单或各校模板。扩展的站内路径是受限兼容候选。附加静态域默认为空，只能填写经宿主核准的完整站点域名，不接受通配符、端口或任意转向。只允许匹配平台的静态文件 GET，不授予这些域导航、接口或写入权限。未核准域、违规导航、非 GET、WebSocket、Service Worker 与下载一律阻止。若站点要求其他模板、POST、不同来源或无法核对身份，保持关闭并由 01 收集匿名阶段计数。
- 宿主只传入独立的已授权 Chrome 目录。拒绝常见日常浏览器目录及其子目录、目录链接、已知另一平台的专用目录；不负责创建登录配置，不自动查找真实资料。专用目录是否属于目标用户仍需由宿主确认。

## 04 原始交接

## 01 接入

`plugins/teaching` 为独立 Maven 模块，使用 01 提供的 teaching 配置和 Playwright Java 1.55.0。默认不发现、不注册、不启动，宿主在获授权后独立启用一种来源。包名 `org.quietcampus.teaching`。宿主示意代码如下。

```java
SourceKey source = new SourceKey(MoocInput.ID, accountAlias, courseTermAlias);
CourseBinding binding = new CourseBinding(source, accountLabel, course, termLabel);
PullInput input = new MoocInput(binding, new ChromeTeachingReader(dedicatedProfile), clock);
try (var catalog = new PluginCatalog(List.of(input))) {
    catalog.enable(input.id());
    var sync = new SyncService(catalog, workspace.inbox(), clock, CampusPlugin.Origin.LIVE);
    var state = sync.pullOnce(source);
    // 由宿主处理 state.status()，不得把失败展示为零条任务。
}
```

- 雨课堂使用 `YuketangInput.ID` 和 `new YuketangInput(binding, reader, clock)`，期次标签位置传页面班级原文。两个插件 ID 分别为 mooc、yuketang。一个实例绑定一个来源，目录内同一 ID 只注册一次。两平台独立配置，宿主保证专用目录、账号、课程、班级和学期各自匹配。多课接入需另做按来源分派。
- 所有正式读取在后台执行。Chrome 仅使用宿主显式传入的已有专用配置目录，不允许指向日常浏览器、调试或未授权目录。宿主负责本机授权、配置隔离与登录，账号显示名等放加密工作区。SourceKey 仅使用别名。请勿打印绑定、来源、原始游标或浏览器诊断。
- 离线注入 `TeachingReader`，返回来自实际观察的 `View(observed, rows)`。每行 `Row(title,time,status)` 仅保留必要字段。读取失败抛 InputFailure，中断向上传递。来源、绑定、游标不符或页面证据不完整均拒绝写入。

## 规则和覆盖范围

- 登录入口仅为两平台官方站点。核对页头唯一账号、课程名及同一卡片内期次或班级，目标页用同一主标题中的两个标签复核。只访问课程列表、测验与作业、学习日志的课堂筛选。只读 DOM，无凭据接口、题目点击、入课、签到、提交、聊天、截图或页面脚本求值。Chrome 本身仍会运行站点脚本并维护专用配置。
- 开始加载时可被动等待登录恢复最多 45 秒，明确过期映射 LOGIN_REQUIRED。浏览器不可用和等待超时映射 UNAVAILABLE。空结果、错误身份、歧义、异常日期、同键冲突映射 INVALID_DATA。未拿到正确证据时原有游标和成功记录不变。
- MOOC 仅支持测验与作业列表的 article 模板，不含 SPOC。只读提交截止时间，使用严格的北京时间，忽略互评截止时间。提交阶段、可作答按钮和未识别状态均保留 UNKNOWN。重名改期或更名保留独立记录，需要人工核实。
- 雨课堂仅导入课堂日志。末行按需滚动至多 8 次，每次确认旧行未丢失且顺序稳定，仅在当前面板出现明确结束提示时接受。仅有首屏或无增长不能证明完整，缺少结束标记时拒绝整页。根据北京时间最近已到的月日推算年份并检查星期，仅适合同一学期的日志。开始时间及出勤状态写入摘要，截止时间为空，任务进度 UNKNOWN。没有将学习日志等同于进入课堂。
- 每批最多 256 行。身份摘要包括来源、绑定、类别、标题和截止或开课时间。只从已提交游标恢复版本，原样重放沿用修订号，状态变化或缺失后重现使用新代次。游标包含绑定与行摘要、数字版本及校验值，限 40000 字符，与记录一起交给加密工作区。校验值仅检查意外损坏。不要单独重置游标或跨期复用来源。列表缺项不删除旧记录。

## 待协调

01 在授权范围内单独验证实际身份标签、主标题、站内路径、列表格式与登录恢复。当前只允许特定 HTTPS 页面、同站 GET，阻止下载、WebSocket 和 Service Worker。站点若依赖其他域、POST、不同路由或动态模板，可能无法加载。样本中的站内路径和结构仅用于合成验证，尚未验收任何实际账号。真实兼容性确认前保持关闭，不能为通过验证放开任意导航。

## 2026-12-30 离线验证

- `& ./tools/dev.ps1 verify -Module plugins/teaching -Offline` 前后均成功，最终 7 项通过，无失败、错误或跳过。覆盖改期、变更、重试、空页、无效日期、范围隔离、错游标、异常脱敏、中断和导航限制。
- `& ./plugins/teaching/src/test/verify-browser.ps1` 4 项通过，无失败、错误或跳过。需要本机已安装 Chrome，仅启动临时无头配置，离线拦截并返回合成内容。验证 MOOC 重启复读、雨课堂滚动追加与日期继承、登录过期零后续导航、跨卡与错班防护、隐藏副本、冲突和结束提示。未实测真实站点、长时登录恢复或宿主集成。
- 未运行或复制 P0 探针，未修改其他模块的构建、应用或真实资料，未加入任何依赖 JAR。
