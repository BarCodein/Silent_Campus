# 第二轮 · 真实教学来源只读接入

**等待用户另行批准。** 本页是开工前的约定。准备阶段仅做会话首页预检、接口、构建与验收准备。任何脚本、旧任务和倒计时都不会触发开工。用户批准后，A 在原对话开发，B 在独立 Astra 对话开发，C 由用户复制启动词到原生 DSH。没有专职协调者。三线以开工时同一份本地 HEAD 为基线。

## 分工和工作顺序

| 开发者 | 允许修改 | 固定交付类及测试 | 开工材料 |
| --- | --- | --- | --- |
| Astra A | `app/src`、`desktop/src`、必要的 `core/src` 和 `app/HANDOFF.md` | `org.quietcampus.app.CourseConnectorHost` 与同包 `CourseConnectorHostTest` | [A4–A6](main.md) · [启动词](prompts/main.md) |
| Astra B | `plugins/mooc/src` 和 `plugins/mooc/HANDOFF.md` | `org.quietcampus.mooc.MoocConnector` 与同包 `MoocConnectorTest` | [B4–B6](mooc.md) · [启动词](prompts/mooc.md) |
| DPSK C | `plugins/yuketang/src` 和 `plugins/yuketang/HANDOFF.md` | `org.quietcampus.yuketang.YuketangConnector` 与同包 `YuketangConnectorTest` | [C4–C6](yuketang.md) · [启动词](prompts/yuketang.md) |

- 先看根协作规范、[架构](../../architecture/p1.md)、[任务索引](../../tasks/README.md)当前段、本页、自己的任务书及[上游选型](../references.md)相关段。按[调研验收清单](../../tasks/coordination.md#平台调研与集成验收)复用固定版本证据，关键路径改变时先补验证。保留接口 v1 及演示模式。Java 21，UTF-8，四空格，单层包名符合课程源码白名单。只写表内路径和脚本生成的临时输出。禁止修改公共契约、POM、工具、其他模块、研究探针和个人文件。
- 目标为约 30 分钟独立开发，5～10 分钟串行验收。按成果推进，不按时间跳过检查。前段先完成接入及失败用例，中段做主场景，后段做重启和防回归。模块同时处理自测与审查。A 用公共接口和替身提前写真实宿主逻辑，B、C 交付各自完整、可显式构造的插件。
- 不创建其他开发者、不轮询对话、不共享浏览器进程、不提交或推送。独立完成后交一次报告。C 完成由用户通知，B 完成直接报告一次。只有具体集成失败才把脱敏复现发回原负责人。所有报告核对完，A 才进入 L2，结束前再按路径本地提交。没有新指令不用发布包或推送。

## 冻结的工程接口

[CourseConnector.java](../../../plugin-api/src/main/java/org/quietcampus/api/CourseConnector.java) 为编译依据。B 与 C 分别提供公开无参工厂，显式装配。不自动扫描 JAR，不提供任何输出能力。构造、`id()`、`open` 均不读盘、不联网、不检查真实会话。一次 Context 仅含一个账号与一个插件。主程序只通过固定实现调用。

首次配置使用 `Match match(Selection selection) throws InputFailure, InterruptedException`。Selection 依次为专用 Path、section、已确认的课程关键词、可选班级或期次、可选预期账号标签、Clock、Duration。只访问官网课程目录，不进入课程详情。限定入口后逐一卡片核实，关键词只做字面包含，已有期次与账号必须精确匹配。确认唯一后返回 `selection.checked(new Match(accountLabel, course, group))`。同名不得取首项，无匹配或标签不全也要停止。checked 只检查三个标签，唯一性由插件证明。不得返回其他课程列表或身份。缺少可复核账号依据时只能让本人在本机核对候选，不能凭唯一标题自动信任新账号。结果只交本机主程序，确认后在内存构造 binding。

```java
CourseConnector factory = new MoocConnector(); // 或 new YuketangConnector()
var match = factory.match(selection);
// 主程序先复核原有授权与账号。只有确认通过才继续。
var binding = new CourseConnector.Binding(source, selection.section(), match.course(), match.group(), access);
var ctx = new CourseConnector.Context(selection.profile(), match.accountLabel(),
        List.of(binding), selection.clock(), Duration.ofSeconds(75));
try (CourseConnector.Session session = factory.open(ctx)) {
    PullInput.Page page = session.pull(source, committedCursor);
    // 实际宿主经 PluginCatalog 和 SyncService 入库。只对当前选中且已提交的记录定位预览。
    if (session instanceof QuizDiscovery discovery && access.contains(CourseConnector.Access.PREVIEW)) {
        var target = QuizDiscovery.checked(discovery, selected);
    }
}
```

| 契约 | 约束 |
| --- | --- |
| 工厂与会话 | `String id()` 为 `mooc` 或 `yuketang`。工厂校验自己的全部绑定和支持的权限组合，拒绝额外平台。返回 `CourseConnector.Session`，继承 `PullInput`、`AutoCloseable`，API 1，`Origin.LIVE`。不复用 DEMO 实例、不降级返回演示记录。关闭幂等，禁止迟到读写 |
| 身份与范围 | `SourceKey(pluginId, account, scope)` 仅本地别名，账号和范围不可混用。section 为 `mooc`、`spoc` 或 `classroom`。course 是核对后的完整课名，group 是期次或班级，accountLabel 是本地已核对的账号显示标签。同平台多入口用不同 scope，一次创建一个会话。若首次只有关键词，仅用于候选查找，未唯一核对不得建绑定 |
| 权限 | `TASKS` 只读清单，`LOGS` 只读日志，`OPEN_NOTICE` 仅观察列表上已有开课提示，`PREVIEW` 还须有 TASKS、被动回顾证据及当前单项授权。权限集合没有签到、入课、答题或提交能力。真实题面在内存核对，禁止转入普通练习的草稿、文件或模型路径 |
| 输入 | `pull(SourceKey, Optional<String>)` 只用已提交的恢复点。允许小列表全量重读，末页可不带游标。主键与修订可重放，采集时钟只用于 observedAt。遇到可变字段且无可信版本，保留上次记录，说明冲突或采用宿主已持久化并可验证的变更序列。不得以抓取时间编造版本 |
| 错误 | 明确登录失效 → LOGIN_REQUIRED。超时、忙、会话被占用、未加载完整 → UNAVAILABLE。身份错配、重复、页码矛盾、结构不符 → INVALID_DATA。中断抛 InterruptedException。任务为空需要明确证据。保留旧成功时间、记录和游标。只记录枚举和计数 |
| 题面与回填 | 可选 `QuizDiscovery` 与 `QuizInput.read` 沿用 v1。无可靠入口才返回空。给模型的输入由 A 用 `QuizReview` 编排 Markdown，严格 JSON 交 `QuizExchange`，插件不解释模型文字。B 的本地副本用现有 `MoocRehearsal(UUID, Sheet)`，C 用 `InMemoryQuizRehearsal(Sheet)`。仅在断网空白副本中回读，不能绑定到 LIVE 控件 |
| 课堂事件 | C 把有证据的提示按稳定键转成 ANNOUNCEMENT，日志为 LESSON。首次以轮询读取，能证明安全的被动事件源才考虑已有 PushInput。事件只能触发刷新，不能直接改变出勤或任务完成状态。宿主复用加密记录与提醒回执去重 |
| 浏览器 | 复用已缓存 Playwright Java 1.55.0 和本机 Chrome。两个插件的依赖为 provided，宿主运行用 `-CourseWeb` 显式引入。默认构建不带浏览器运行时，别让未装驱动阻断原程序。每平台专用目录独占，真实目录只由获准的本机宿主传入。按 profile 串行、按调用限时、异步关闭。禁止读取或复制 Cookie、个人浏览器配置、凭据、完整页面、下载及未审核的导航 |

## 交付与验收

1. 开始运行 `git status --short` 与 `& ./tools/Test-DevelopmentLane.ps1 -Lane main`，B/C 换成 `mooc`、`yuketang`。A 用 Git 基线固定两个插件，复制自己的三个源码目录到新的忽略目录。B/C 独立 Maven 输出。正常开发用定向单测，模块内自行修复。不可同时运行同一 lane 的两个构建。
2. L1 结束加 `-Delivery`，再运行 `git diff --check HEAD -- <本线授权路径>` 和 `git status --short`。对应模块的 `target-lane-report/verification.json` 由脚本生成，含基线、源文件摘要、耗时、模块与公共测试数及指定测试类数量。失败保留失败状态。不要手写报告、伪造结果或提交生成物。交付后不要再次跑不带 Delivery 的基线命令覆盖报告。
3. 各自 HANDOFF 追加一节。按任务编号列出 PASS、PARTIAL 或 BLOCKED，给出所改入口、测试方法、观察与限制、失败复现、尚需的最小权限。标明合成输入、断网浏览器、实站只读、实际写入和独立回执。脚本只验证离线证据。无现场证据一律待验。缺一条路径继续做其他工作，不用空实现冒充功能。
4. L2 由 A 在同一 HEAD 分别执行 `& ./tools/Test-DevelopmentLane.ps1 -Lane <名称> -CheckReport -Delivery`。先核对三份证据再提交。复核跨账号、授权、外发、浏览器关闭、恢复点和实际触发路径。报告只用于快速判断是否过期，不能证明测试充分。过期只补受影响线。接入两个具体工厂后用当前工作树执行 `& ./tools/dev.ps1 workspace-smoke -CourseWeb -Offline`，包含全部默认模块的 clean package、应用窗口和重启。再测不带浏览器驱动的启动兼容性。实站只读核对单独列出。L3 安装、归档和发布暂缓。
5. 开工前的登录预检只确认两平台官网首页可见登录态。真实读取由 A 在本机按授权单独执行。允许的两门课可加密保留绑定、清单和课堂日志。真实题面仅进内存，不进日志、报告、数据库、外部模型或 DSH。不启动课次、不触发计时或计次、不保存答卷、不提交、不发消息。无法保证时停止对应路径。

## 准备阶段核对记录

2026-12-30，Windows、PowerShell 7、JDK 25.0.1 编译 Java 21。只在 MOOC 和雨课堂各自已授权的专用 Chrome 首页检查登录标记，两边均可见，随后关闭。未读取课程详情、题面、成绩或个人答卷。用户确认雨课堂目标班仅有随堂小测。目录空与课堂事件不可互相推断。

准备提交 `3adcec6` 的三份独立报告已实测生成并复核，三次将开工前报告当作交付的检查均按预期拒绝。可选 `-CourseWeb` 的 app 构建验证了浏览器依赖入选。补充 `match` 后公共契约 13 项通过。每次切换 HEAD 都应重新生成本轮报告。脚本检查源码摘要和指定测试类，具体场景及真实证据仍按上述分级验收。当前各插件正式工厂和主程序接入均为下一轮待实现项。
