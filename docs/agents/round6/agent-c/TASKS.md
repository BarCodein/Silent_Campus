# DPSK C · 复杂题面与结构化答复

只新增 `core/src/main/java/org/quietcampus/core/material/` 与对应 `core/src/test/java/org/quietcampus/core/material/`，另写 [REPORT](REPORT.md)。纯 Java 21，沿用已有依赖。只读必要的 core、plugin-api、domain 类型和[合成作业材料实验](../../../research/assignment-markdown-p0.md)。不读原始探针缓存、浏览器、账号、真实题面或模型配置。

### C61 · 明确已有功能和缺口

先读 QuizInput、QuizDraft、QuizExchange、QuizReview、AssignmentExchange 和相应测试。已有题号、选择映射、严格 JSON、请求号、复核与拒绝逻辑全部保留。用合成样例验证表格单元格换行或竖线、行内和块级数学、图注不足及选项含公式等问题。先记一份可重复的失败样例。不要重写 JSON 协议或引入新解析器依赖。

### C62 · 提供可独立调用的转换

在 `org.quietcampus.core.material` 新增 MaterialMarkdown。公开入口约定 `static Result render(List<Block> blocks)`，Result 至少提供 `markdown()`、`issues()`、`requiresReview()`。Block 只表达可见正文、公式、表格和本地图片替代描述。先把平台内容转成统一的有序片段，再生成题干、选项或作业要求的 Markdown。平台 ID 和控制信息仍由调用方本机持有，不能嵌入材料。不读 DOM、文件、网络或图片，不生成可执行 HTML。缺图、公式歧义、表格不齐、过长等不得静默丢失或猜测。无法无损表达的题转人工，不能移除问题后错位。

### C63 · 让现有严格映射真正跑通

本包公开静态入口 `MaterialAnswers.draft(QuizReview original, UUID requestId, String json, QuizReview fresh, List<QuestionMaterial> materials) → QuizDraft`。QuestionMaterial 至少含题干和有序选项的转换结果，按原卷顺序逐项核对内容与数量，禁止用显示字母猜平台 ID。用 `new QuizExchange(original, requestId).draft(json, fresh)` 处理 v1 答复并保留精确快照检查。缺少复核信息要拒绝，题干或任何选项需人工时该题只能产生 QuizDraft.Review。演示一个经 `PluginCatalog.readQuiz` 获得的 DEMO 快照，覆盖完整正确题和缺图人工题同卷。QuizReview 构造器是包内可见，不改变可见性。作业示例走 AssignmentExchange 的原请求与回复路径。所有应答使用本地固定样例，禁止调用模型和真实控件。

### C64 · 交付条件

JUnit 至少覆盖单选、多选、判断、填空、简答，含题干和选项公式、竖线表格、缺图、重复 ID、错请求、题序和选项乱序、同字不同 ID、过期修订、重放和日志脱敏。对比现有严格接口，合法结果须映射到原始 ID，异常不得局部填入。报告一个可编译的调用例、命令、结果及哪些类型还需人工。未接入主程序或实站要单独标注。
