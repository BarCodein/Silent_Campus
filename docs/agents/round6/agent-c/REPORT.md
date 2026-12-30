# C 线 · 第六轮交付记录

仅 C 追加。PREPARED 不写开工记录。批准后记录北京时间和基线，收尾写一次最终结果。若阻塞只补一条最小依赖说明。

- STARTED　时间、BASE、起始指纹和本轮范围。
- READY / PARTIAL / BLOCKED / FINDING　完成范围、命令、通过与失败、输出位置、变更路径和最终指纹。分别标注静态分析、离线合成、真实只读、实站未经验证。
- 交接　复现步骤、未解决风险、后续最小动作。记录实际起止、测试耗时和等待，勿记真实身份、网页原文、凭据或账号信息。

2026-12-31 00:13 | STARTED | BASE=8b7f3d0a38d0fdb1eb4bad4dab19f16616712567；Lane C Mode=Begin：state=RUNNING，head=BASE，changes=0、files=0、sha256=E3B0C44298FC1C149AFBF4C8996FB92427AE41E4649B934CA495991B7852B855。范围：仅新增 core/src/main/java/org/quietcampus/core/material/ 与 core/src/test/java/org/quietcampus/core/material/ 下文件，并追加本报告；C61–C64，合成题面/本地固定答复，不调用模型、真实控件或外网。

2026-12-31 00:26 | C61–C64 | READY | BASE=8b7f3d0a38d0fdb1eb4bad4dab19f16616712567；最终源码 sha256=47CF66B50FD22B294416963FA2343FDD2E9174A81768B2D5B21888144DBA0E19；独立模块，未接入主程序，未做真实只读或实站验证。

**范围与变更（静态审阅）**　仅在 `core/src/main/java/org/quietcampus/core/material/` 新增 `Block.java`、`MaterialMarkdown.java`、`QuestionMaterial.java`、`MaterialAnswers.java`；仅在 `core/src/test/java/org/quietcampus/core/material/` 新增 `MaterialFixtures.java`（合成夹具）、`MaterialMarkdownTest.java`、`MaterialAnswersTest.java`、`MaterialExampleTest.java`、`AssignmentMaterialTest.java`。未修改公共协议、`QuizReview` 构造器可见性、`QuizExchange`、`QuizDraft`、`AssignmentExchange`、POM、工具、宿主或其他模块；其他线/历史工作树改动全部保留，未暂存、提交、切分支或推送，未生成 ZIP。

**C61 既有功能与可重复失败样例**　原有题号、选项字母到原始 ID、严格 v1 JSON、请求号、复核与拒绝逻辑全部保留，`MaterialAnswers` 直接调用 `new QuizExchange(original, requestId).draft(json, fresh)`，未重写协议或增加解析器依赖。`MaterialMarkdownTest.legacyReviewMarkdownShowsTheReproducibleC61Gap` 对经 `PluginCatalog.readQuiz` 取得的 DEMO 合成卷固定复现旧 `QuizReview.markdown()` 的缺口：`表达式 | 取值；a | b | 2` 中的竖线保持原始未转义文本，`观察图，选择正确的结论。` 没有任何缺图/人工复核标记，选项 `$x \neq 1$` 也只是原样文本；测试同时断言旧输出不含 `需人工复核` 和 Markdown 竖线转义。旧类不改，只用新入口修复这些路径。

**C62 MaterialMarkdown**　`public static Result render(List<Block> blocks)` 与 `Result(markdown(), issues(), requiresReview())` 已提供；`Block` 仅有 `Text`、`Formula(INLINE/BLOCK)`、`Table`、`Image` 四种可见片段，不携带 ID、URL、路径或控制字段。连续 `Text`/行内 `Formula` 合成段落，块级公式、表格、图片独立成块；公式保留 `\frac`、`\sqrt`、`\begin{aligned}`、`\neq`、`\ge`、转义 `%` 等源文本。正文对 `& < >` 实体化，转义可改变 Markdown 结构的反斜杠、反引号、强调、链接括号、标题、波浪线、竖线、美元符号和代码围栏，并防护行首列表、Setext、缩进代码和分隔线，不把正文当 HTML。表格用 GFM，单元格竖线转义并保留首尾空白；空表头或行列数不齐转 `TABLE_MISALIGNED`，单元格换行转 `TABLE_CELL_NEWLINE`，两类表格均保留全部表头/行/单元格原文并转人工。图片空替代描述转 `MISSING_IMAGE`，去除空白后不足 6 个码点转 `IMAGE_DESCRIPTION_TOO_SHORT`，正常输出仅为本地替代文字，不含链接/路径。公式为空、行内换行、含 `$`/反引号/原始 `<`/`>`、未转义 `%`/`#`、花括号或 `\begin...\end` 不配对、尾随单反斜杠或含会导航/写入 HTML 的 MathJax/KaTeX 命令时转 `AMBIGUOUS_FORMULA`。无法无损放入普通 Markdown 的公式/表格用带标记的代码围栏保留原文；围栏长度按源中最长反引号串动态确定，标记和围栏外的内容不执行 HTML。最终 Markdown 超过 32,000 字符转 `TOO_LONG`，完整保留不截断。`issues` 为固定枚举并去重排序，`requiresReview == !issues.isEmpty()`；`Block`、`Result` 的 `toString` 仅含长度/计数/状态。

**C63 结构化映射**　`QuestionMaterial(prompt, options, stem, optionMaterials())` 同时保存原卷可见题干、有序选项文本及按顺序转换的 Result，`requiresReview()` 覆盖题干或任一选项。`MaterialAnswers.draft(QuizReview original, UUID requestId, String json, QuizReview fresh, List<QuestionMaterial> materials)` 拒绝空参数、空材料项、数量不符、题干文字/选项文字或选项数量不符（固定消息 `Invalid quiz material`，无 cause、无原文）；全部通过后才调用现有 `QuizExchange.draft`，保留其严格 JSON、错误请求号、精确快照与异常语义（`Invalid quiz reply`、`Quiz changed`）。原卷问题 ID 始终来自快照/已验证 `QuizDraft`，不以显示字母猜 ID；只要该题材料 `requiresReview()`，对应值改写为使用原 questionId 的 `QuizDraft.Review`，其余值不变，数量与位置不变；失败不返回局部草稿。同字不同 ID 的两题在两个位置分别保留各自题目和选项 ID。作业示例把 `MaterialMarkdown` 输出原样传入 `AssignmentExchange`，走其 `markdown()`/`decode()` 原请求/回复路径；固定本地 JSON 字段顺序打乱仍严格解析。缺图材料还会被 `AssignmentExchange` 识别为“图示”待补项，无警告回复被 `Rejected(INCOMPLETE)` 拒绝，带【待补】和图示警告的回复通过。

**C64 验证覆盖**　自建 DEMO `QuizInput`（不新增 `plugins/demo` 依赖）经 `PluginCatalog.readQuiz` 取得含完整题与缺图人工题的同卷快照。主测试覆盖单选、多选、判断、填空、简答五类；题干和选项公式；含竖线的表格材料；缺图题干；重复题目/选项 ID；错误请求号；答复题序、字段顺序、多选字母顺序乱排；材料顺序/内容/数量异常；同字不同 ID；修订号/尝试号变化及新问题顺序；同一输入重放；`toString` 与异常脱敏。材料任一位置需人工时只把该位置改为 `Review`，后续题目不移动。缺图题干和缺图选项两条路径均有测试，重复 ID 既在直接构造协议对象处拒绝，也在经 `PluginCatalog` 读取时安全转为 `INVALID_DATA`。

**最小可编译调用例**　以下片段与 `MaterialExampleTest.minimalCallExampleCompilesAndRuns` 对应；该测试已在本次构建中编译运行，使用经 `PluginCatalog.readQuiz` 读取的单题 DEMO 快照，`original`/`fresh` 的实际取得及完整初始化见该测试。

```java
import org.quietcampus.api.*;
import org.quietcampus.core.*;
import org.quietcampus.core.material.*;
import java.util.*;

// original/fresh 由本机调用方经 PluginCatalog.readQuiz(target, Origin.DEMO) 取得；
// requestId 与 QuizExchange 请求一致，json 是同一份固定 v1 本地答复。
var question = original.questions().getFirst();
var stem = MaterialMarkdown.render(List.of(
        new Block.Text("函数 "),
        new Block.Formula("f(x)=\\frac{1}{x}", Block.FormulaMode.INLINE),
        new Block.Text(" 在整个定义域上的值域是？")));
var optionA = MaterialMarkdown.render(List.of(
        new Block.Formula("y \\neq 0", Block.FormulaMode.INLINE)));
var optionB = MaterialMarkdown.render(List.of(
        new Block.Formula("y = 0", Block.FormulaMode.INLINE)));
var material = new QuestionMaterial(question.prompt(), question.options(),
        stem, List.of(optionA, optionB));
UUID requestId = UUID.fromString("22222222-3333-4444-8555-666666666666");
String json = """
        {"version":1,"requestId":"22222222-3333-4444-8555-666666666666","answers":[
          {"question":"Q1","choices":["A"]}]}""";
QuizDraft draft = MaterialAnswers.draft(original, requestId, json, fresh, List.of(material));
```

**命令、计数、耗时与证据**　均使用已核对的 PowerShell 7 便携版在仓库根执行。开工时 `git status --short` 后 `& ./docs/agents/round6/Lane.ps1 -Lane C -Mode Begin` 通过（RUNNING、HEAD=BASE、changes=0、files=0、初始 sha256=`E3B0C442…B855`）。基线 `& ./tools/dev.ps1 verify -Module core -Offline` 通过：plugin-api 13 项、core 299 项、失败/错误/跳过均为 0，Maven `BUILD SUCCESS`、总耗时 12.997 秒。开发中定向命令为设置 `MAVEN_ARGS='-Dtest=MaterialMarkdownTest,MaterialAnswersTest,MaterialExampleTest,AssignmentMaterialTest -Dsurefire.useFile=false -Dsurefire.failIfNoSpecifiedTests=false'` 后执行 `& ./tools/dev.ps1 test -Module core -Offline`，23 项通过（Markdown 12、Answers 8、Example 1、Assignment 2，失败/错误/跳过 0）。封版后交付命令 `& ./tools/dev.ps1 verify -Module core -Offline` 通过：plugin-api 13 项、core 322 项（原 299 + 新增 23）、失败/错误/跳过 0，Maven `BUILD SUCCESS`、总耗时 13.001 秒（命令行墙钟 15.9 秒）。构建与测试输出位于 `target-core/`，单元报告在其 surefire 输出目录。源码审查：`git diff --check HEAD -- core/src/main/java/org/quietcampus/core/material core/src/test/java/org/quietcampus/core/material` 退出 0；另核对 9 个新文件为 UTF-8、无 BOM、无 CR、无行尾空白；`git status --short` 中本线仅见两个 material 新目录和本报告，其他改动为开工前已有并保留。

**封版与最终摘要**　交付测试前后各执行一次 `& ./docs/agents/round6/Lane.ps1 -Lane C -Mode Seal`，两次均为 `state=RUNNING head=8b7f3d0a38d0fdb1eb4bad4dab19f16616712567 changes=9 files=9 sha256=47CF66B50FD22B294416963FA2343FDD2E9174A81768B2D5B21888144DBA0E19`，摘要一致。实际起止为北京时间 2026-12-31 00:13—00:26（约 13 分钟）；交付验证本身约 16 秒，等待其他线 0 分钟，未轮询。未生成 ZIP，未暂存/提交。

**限制与交接**　本包是独立模块，未接入主程序、宿主、桌面界面、持久化或 `workspace-smoke`；真实只读、实站页面、真实账号/消息/专用浏览器/用户数据/私有缓存均未接触，外部模型未调用，零外发。测试只在字符串层面验证 Markdown，未接入或运行真实 GFM/MathJax/KaTeX 渲染器；公式检查是保守的结构/危险命令检查而非完整 TeX 校验，可能把含 `$`、反引号、`<`/`>`、未转义 `%`/`#`、部分命令或环境名的可渲染公式转人工。`MaterialAnswers` 会核对调用方给出的原卷可见内容、有序转换结果及数量，但无法从 Result 反查调用方提供的 `Block` 是否确实取自该平台页面；接入方必须保证 Block 来源，并在使用前检查 `requiresReview()`。需人工的类型为 `EMPTY_MATERIAL`、`EMPTY_TEXT`、`MISSING_IMAGE`、`IMAGE_DESCRIPTION_TOO_SHORT`、`AMBIGUOUS_FORMULA`、`TABLE_MISALIGNED`、`TABLE_CELL_NEWLINE`、`TOO_LONG`；任一出现在题干或选项即令该题为 `QuizDraft.Review`。后续最小动作是由 A 按本摘要执行 `Lane -Mode Verify -Expected 47CF66B50FD22B294416963FA2343FDD2E9174A81768B2D5B21888144DBA0E19`，再决定宿主接线与真实渲染/实站验证。
