# 第七轮接口与验收

以下为开发约定，实际证据与限制列于文末。公共生产签名保持不变。A 与 C 之间只有一个新增的编译依赖，收口时由 A 接入。

## 冻结的边界

| 边界 | 输入 → 输出 | 责任 |
|---|---|---|
| B → A | 原 `CourseConnector.match(Selection)` → 唯一 `Match`，本人确认后 `open(Context)` → `Session.pull`，结束必 `close` | B 保持 MoocConnector 无参及诊断入口。不得用题面接口替代任务清单，用户确认和绑定只在 A。MOOC 不依赖 C 或新增 core 依赖 |
| 平台 → A | 原 `QuizInput.Target` 包含 ItemKey、修订、尝试号。原 `QuizReview` 保留题、选项和顺序。富文本仅限来源明确、同一快照的题干或单项片段 | 本轮使用合成输入。平台专属定位与控件 ID 留在插件，禁止用题干、显示字母或标题重新匹配。没有富文本标识时按纯文本处理 |
| C → A | 新增 `org.quietcampus.core.material.html.HtmlMaterial`，公开静态 `MaterialMarkdown.Result render(String html)`，每次只收一段。不可安全表示时抛不含原文的 `IllegalArgumentException` 或返回已有枚举能准确表达的待复核结果 | A 先用 `Function<String, MaterialMarkdown.Result>` 注入合成替身。C 封版后 A 传 `HtmlMaterial::render`，各片段必须独立。异常或待复核均禁止整份自动提交 |
| 材料 → 应答 | 复用 `QuestionMaterial`、`MaterialAnswers.draft(original, requestId, json, fresh, materials)` → `QuizDraft`。作业用 `AssignmentExchange` → `Result` | 转换结果用于 Markdown，原题原选项用于身份比对。保留 v1 请求号与 Q1、A 等标签规则。严格回复由原解码器验证，Select、Write 指向原始 ID，Review 或 needsReview 转人工。模型替身必须断言实际收到的 Markdown |
| A → 执行插件 | `ActionCommands.authorize/execute/reconcile`、`ActionOutput.Request`、`PrivateActionJournal`、独立 ReceiptLookup | 仅显式授权的 DEMO。动作参数只引用临时草稿，不存题面。执行器按原控件 ID 试填、读回、模拟提交。结果不明只查回执，严禁开 LIVE 出口 |
| D → A | 独立样张目录、样本与参数索引、指标、复现说明 | 单独验收，主应用不依赖 P0 类、字体或外部工具 |

## 验收矩阵

| 线 | 必须实际观察的结果 | 不能替代的证据 |
|---|---|---|
| A70 单独验收 | 按[现场计划](agent-a/FIELD.md)先核对就绪与释放，再报告覆盖时段、汇总卡、成员记录、修订与提醒各层证据。外部写入为 0 | 调度成功不等于消息已到。无样本或未观察 UI 必须单列，不能据此判断本人出勤 |
| A | 同一批名单内外任务跑过后台宿主。名单外仅原平台提醒，取题、模型、提交计数均 0。名单内正常过程提醒 0、模拟提交 1、核验后完成报告 1。重启、并发、失效、撤权、回执丢失均不重复提交 | 测验和作业各一条端到端合成用例。只写接口或单独测试分流函数不能通过。线上执行本轮不测 |
| B | 按[原有 L1–L5](../round5/ACCEPTANCE.md)累计，独立列自动会话、唯一课程、完整任务、主程序显示、重启。课程、期次或本人不明停在当前层 | 本人辅助到站单列。历史 12 条、肉眼登录、合成 HTML 不算正式接入。无法取得证据报 PARTIAL 或 BLOCKED |
| C | 离线片段 → Markdown → 固定 v1 答复 → 原始题号、选项或文本。缺图、乱序、过期、错请求、同文异号均有负例，零网络 | 纯文本原样拼接、只转换不验证答复不能通过。A 补一条真 C 跨模块合成检查 |
| D | 同稿三版整页、同区域放大、PNG 与 PDF 回读、种子复现、缺字及公式问题清单。单列字体可用性与性能 | 原项目试跑、Java 独立复现、作者样例分开。无授权项列未测，不能借用截图充当输出 |

## 2026-12-31 · 交付审查

01:08 开工，01:35 四线已停写。独立交付阶段没有等待其他线改接口。A 为 C 保持函数注入点，准备和自测与其他线并行。D 未进入应用编译范围。

| 范围 | 证据 | 尚未证明 |
|---|---|---|
| [A70](agent-a/REPORT.md) | 只读预检与一次性安排完成。07:40–08:40 独立运行，08:48 核查 | 现场投递、卡片变化、弹窗、实际结束和清理待观察，绝不认定为已签到 |
| [A71–73](agent-a/REPORT.md) | 01:08 开工。10 项后台、3 项程序入口、3 项签到样本、13 项课程宿主测试。加密库重开、并发、中断、失败恢复、迟到回执和去重 | 模拟平台与固定模型，仅限离线。个人工作区没有启用线上自动答题、提交或收费调用 |
| [B](agent-b/REPORT.md) | 827 秒，交付 251 秒，插件 83、契约 13。本人确认同一窗口后断网，两次核对一致。归属、昵称、所选公开课页签和唯一在学目标均获辅助证据 | 仅一个完整日期，不能组成期次。认证首跳未解，L1–L5 未通过。没有真实绑定、读取题面或任务清单，未动 SPOC |
| [C](agent-c/REPORT.md) | 01:08–01:26。core 346 项，新增 24 项。宿主已用可见 HTML 片段转换测验、选项与作业。回填前重读原始选项；缺图、截断、不能表示的材料停止 | 仅限受支持子集，不是通用 HTML 引擎，未用真实题面 |
| [D](agent-d/REPORT.md) | 01:12–01:33，运行约 81 秒。576 项实验检查，第二 JVM 复现 60 页。A 另用 PDF 工具查看融合版六页 A4 的首页，解码七个主版本共 41 页 PDF 的 RGB 流，与对应 PNG 逐像素一致 | Java 独立实验，未运行第三方程序或集成界面，未测试真实材料 |

### 样张取舍

对照在本机 `target-round7/D/runs/run-001/samples/`，复现命令及许可依据见[实验记录](../../research/paper-r7.md)。目测融合版的行与字间距变化较克制，重复汉字字形仍较一致。分数与根号结构清楚，公式变化很小。建议优先比较正文整字与行级变化，保留原公式定位及现有字体回退。混排处出现数字与 Hz 分行，跨页处引导语和公式可能分开，应先改进换行。矩阵与分段公式仍提示不支持。暂不默认启用任何实验样式。

### A74 · 统一验收和复现

- A、B、C、D 停写后 PAUSED，四份源码指纹复核通过。全新 BASE 归档替换本轮 app、MOOC 和 HTML 子包，逐文件比较 78 + 18 + 9 份代码及测试，差异为 0。排版实验独立。01:35 至 01:41 完成集成和首批提交。C `8316a83`、B `1f86d60`、A `ed33b78`、D `a868ca4`，未推送。
- 隔离运行 `& ./tools/dev.ps1 workspace-smoke -CourseWeb -Offline`，Maven 耗时 4 分 39 秒。统计 Surefire XML 共 1041 项，失败、错误及跳过均为 0。plugin-api 13、core 346、存储 111、demo 6、钉钉 108、MOOC 83、雨课堂 134、桌面 84、应用 156。未启动旧教学插件测试。JavaFX 工作区与扩展实际启动，重开防重通过。课程合成窗口累计 338 项检查，发送 0。窗口数字不与 JUnit 重复相加。
- **稳定性风险**　A 的独立交付 verify 使用旧版 BASE MOOC，`unreviewedRedirectIsBlockedBeforeAnyOtherSection` 及其单项复测均未取得预期的完整诊断计数，分别缺 CLOSE 或 BLOCK_DOCUMENT。原版前置基线、B 交付和本次统一运行通过。集成用例耗时 2.903 秒，内部 3 秒限时。不能断言根因或已消除。后续单独区分冷启动、页面导航与诊断收尾时序，不放松禁止跳转的断言。
- 可运行构建位于本机 `target-round7/A/integration72/app/target-workspace-smoke`。根目录 PowerShell 运行 `& ./target-round7/A/Try-R7.ps1 -Quiz -Assignment`。省略两个开关即名单为空，仅指定其中一个则只委托对应任务。附加 `-LateReceipt` 演练先提醒核对、重开查回执。实跑双委托产生人工提醒 1、模拟提交 2、完成报告 2，外部操作 0。延迟模式额外核对 2 次，提交数不增加。临时库退出清理，命令不接入个人库。
- 上述脚本、样张与构建为本机忽略产物。其他机器构建后可按 `tools/dev.ps1` 的工作区模块路径及类路径启动 `org.quietcampus.app.Main --automation-demo quiz assignment`，真实工作区仍由 `& ./tools/dev.ps1 start -CourseWeb -Offline` 进入。请避开早间观察窗口。01:41 复查本次 Windows 任务 Ready，下一次触发 07:40，无停止标记或提前运行。
