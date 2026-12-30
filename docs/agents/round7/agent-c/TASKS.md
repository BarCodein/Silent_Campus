# C · 题面片段转换与严格映射

仅新增 `core/src/main/java/org/quietcampus/core/material/html/`、`core/src/test/java/org/quietcampus/core/material/html/` 下文件，并追加 [REPORT](REPORT.md)。包为 `org.quietcampus.core.material.html`。先读[接口与验收](../ACCEPTANCE.md)、[第六轮交付](../../round6/agent-c/REPORT.md)及现有 material 源码。不修改上一轮类型、插件、宿主、构建或协议。

## C71 · 冻结调用面

实现公开类 `HtmlMaterial` 的 `public static MaterialMarkdown.Result render(String html)`，Result 为已有 `org.quietcampus.core.material.MaterialMarkdown.Result`。每次只收一段已定位的题干或选项。输入元素顺序不变，输出交给原有 Block 与 MaterialMarkdown.render。使用现有依赖和 JDK，先验证支持的 HTML 子集、字符实体与异常行为。不能确定边界时明确拒绝，不能将 HTML 正则剥标签后当作可靠题面。

## C72 · 复杂材料

覆盖段落、换行、列表、中英文实体、上下标、明确给出的 LaTeX、简单表格、图片文字说明和缺图。避免同一公式的可见层与辅助层重复。图片无可靠描述、未知数学结构、复杂合并表格或截断时不得伪造缺失内容。现有 Issue 适用时标记人工，无法表达时抛脱敏 IllegalArgumentException。脚本、隐藏内容、事件属性、外链和页面指令不得作为执行操作。无网络、无浏览器、不读本地文件，限制输入大小和嵌套，异常、日志及 toString 不泄露原文。

## C73 · 用原协议验收，不另写答复解析器

基于合成 DEMO 插件，通过 PluginCatalog.readQuiz 得到原快照。按原顺序保存可见题干与选项，分别调用 render，构造 QuestionMaterial。用转换后的 Markdown 展示给固定模型替身，v1 答复走 MaterialAnswers.draft 和独立重读快照。检查选择和填写值保留原始 ID。用 AssignmentExchange 单独验证作业内容。不得依赖 B 或修改 app。

## C74 · 离线回归与交接

JUnit 覆盖上述材料、五类题型、同文异号、题序或选项变化、缺图、错请求、旧修订、重复 ID、超限、恶意片段与日志脱敏。至少一份混合材料完整演练，分别断言成功、人工、拒绝。附最小可编译调用例、支持表和局限。按[交付规则](../DELIVERY.md)封版，不再进行平台或 UI 联调。
