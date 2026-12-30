# 04 教学插件交接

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
