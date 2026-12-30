# 教学插件交接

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
