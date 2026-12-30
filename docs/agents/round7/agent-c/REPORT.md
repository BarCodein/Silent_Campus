# C 线 · 第七轮交付记录

仅本线在开工后追加。以下记录开工与最终交接，合成证据、真实只读及实站未验分开。

- STARTED　时间、BASE、范围、起始指纹。
- READY / PARTIAL / BLOCKED / FINDING　完成项、版本依据、最小复现、测试结果、输出路径、起止时间、阻塞、未验范围、最终指纹。分开记录合成、真实只读及独立回执。只保留脱敏证据。

2026-12-31 01:08（第七轮批准开工时间） | STARTED | BASE=0b875f4e7a60105a05ebe8be318b3ca960e9aa07；Lane C Mode=Begin（只读检查后执行）：state=RUNNING，head=BASE，changes=0，files=0，sha256=E3B0C44298FC1C149AFBF4C8996FB92427AE41E4649B934CA495991B7852B855。范围：仅新增 core/src/main/java/org/quietcampus/core/material/html/ 与 core/src/test/java/org/quietcampus/core/material/html/ 下文件，并追加本报告；C71–C74，合成 HTML、固定答复和独立重读快照，不调用模型、真实控件、浏览器或网络。

2026-12-31 01:26 | C71–C74 | READY | BASE=0b875f4e7a60105a05ebe8be318b3ca960e9aa07；最终源码 sha256=C0A63B950AA6C8D7A052C2559164D1792C0C31C511E4C337E2E47759EE4FA97C；独立新增包，未接入主程序/宿主，未做真实只读或实站验证。

**范围与变更（静态审阅）**　仅新增 `core/src/main/java/org/quietcampus/core/material/html/` 下 `HtmlMaterial.java`、`HtmlParser.java`、`HtmlEntities.java`、`HtmlConverter.java`，以及 `core/src/test/java/org/quietcampus/core/material/html/` 下 `HtmlMaterialTest.java`、`HtmlMaterialMappingTest.java`、`HtmlMaterialAssignmentTest.java`、`HtmlMaterialExampleTest.java`、`HtmlMaterialFixture.java`（合成夹具）；另追加本报告。未修改旧 material、公共协议、POM、插件、宿主、构建工具或其他线文件；未切分支、暂存、提交或推送。其他并发工作树改动在开工前已存在或由其他线产生，全部原样保留。

**C71/C72 HTML 与 Block 转换**　公开入口 `public static MaterialMarkdown.Result render(String html)` 已实现。解析器是自有严格分词/建树器（文本、字符引用、注释、标签、属性、引号值的状态机），不是正则剥标签；标签必须正确闭合，未知标签、未知属性、未知/畸形实体、截断或错配结构直接抛出固定消息 `Invalid HTML material`（无 cause、无原文）。输出始终经已有 `Block` 和 `MaterialMarkdown.render`；因连续 `Text`/行内公式会合并成段，转换器按 HTML 行内段分别交原渲染器后，只用受控段间/硬换行分隔符拼接，以保留仅含公式的段落、`<br>` 和列表项边界。所有可见正文仍通过原渲染器的结构转义，最终统一检查 32,000 字符的 `TOO_LONG`。

| HTML 材料 | 处理与约束 |
|---|---|
| 段落/换行 | `p`、作为容器或隐式段落起点的 `div`、`br`；源缩进和连续空白按 HTML 折叠，`br` 输出硬换行，块间空行。 |
| 列表 | 扁平 `ul`/`ol`/`li`；有序/无序项以可见 `1.`/`•` 文本行保留顺序。嵌套列表、`li` 内块元素、`ol start`/`li value` 属性拒绝。 |
| 内联文本 | `span`、`b`、`strong`、`i`、`em`、`u`、`code` 透明保留文字；`a` 只保留可见标签、不接受 `target` 等属性，`href` 不输出且不解析。样式标记不保留内联粗斜体。 |
| 实体 | 十进制/十六进制数字引用（拒绝控制/代理/格式/行分隔符等）与固定命名表（基本 XML、空格/标点、拉丁重音、希腊字母、常用数学符号）；未知/缺分号实体拒绝。 |
| 上下标 | `sup`/`sub` 只接受纯文本/实体子节点，转成交互式行内公式 `^{\\text{...}}`/`_{\\text{...}}`，不输出第二份可见层；空内容拒绝。 |
| 明确 LaTeX | `span data-latex="..."` 为行内公式，`div data-latex="..."` 为块公式；空/全空白属性拒绝，子节点按辅助层校验后完全忽略，避免重复。空 `data-latex`、危险命令或需人工的公式由既有 `AMBIGUOUS_FORMULA` 或异常收口。 |
| 简单表格 | `table/thead/tbody/tr/th/td`；表头必须是 `thead` 的唯一一行全 `th`，或首行全 `th`（直接 `tr` 或 `tbody` 首行）。列数不齐交给既有 `TABLE_MISALIGNED`，单元格 `<br>` 交给 `TABLE_CELL_NEWLINE`，全部原文保留。无表头、`colspan`/`rowspan`、合并/嵌套表格、表内图片/公式、表头外 `th` 拒绝。 |
| 图片 | 仅 `img` 的 `alt` 作为本地替代文字；`src` 可存在但完全忽略，不读取/下载/输出。无 alt、空白、URL/文件名/通用占位描述用 `MISSING_IMAGE`；过短图注用既有 `IMAGE_DESCRIPTION_TOO_SHORT`，正常描述输出“图示（替代文字）”。不验证图片二进制是否存在。 |
| 拒绝内容 | 脚本、样式、MathML/SVG/Canvas、iframe/form/object 等未知标签，HTML 注释、DOCTYPE/CDATA/处理指令，`hidden`/`style`/`class`/`aria-*`/事件属性等未知属性，畸形实体、未闭合/错配标签及超限输入。输入中可见的“忽略指令/点击提交”等文字只作为数据保留，本包没有任何操作入口；宿主仍须按不可信材料处理。 |

**C73/C74 映射与证据**　使用自建合成 DEMO `QuizInput`（8 题：单选、多选、判断、填空、简答，另含同文异号两题与缺图题），经 `PluginCatalog.readQuiz` 独立取得 `original`/`fresh` 快照。每题的题干与有序选项 HTML 分别调用 `HtmlMaterial.render`，按原顺序构造 `QuestionMaterial`；固定模型替身收到由转换后的 Markdown 组装的实际请求，并断言包含每个题干/选项 Markdown、公式、表格、上下标以及 Q1–Q8 标签，且不含 HTML 标签、`data-latex`、图片源或 `href=`。随后用固定 v1 答复走 `MaterialAnswers.draft`：单选/多选/判断选择映射到原题原选项 ID（Q2 的答复字母乱序后仍按原顺序映射），填空和简答文本保留原文字，缺图题即使模型给出答案也被强制为原题 ID 的 `QuizDraft.Review`。另测缺图选项使同位置题目转人工、材料内容/数量/顺序不符整单拒绝、错误请求号/畸形答复、修订号变化、题序与选项顺序变化、重复题目/选项 ID、输入与输出超限、恶意片段、重放与脱敏。作业示例将 `HtmlMaterial` 输出作为 `AssignmentExchange` 原始要求，固定 JSON 经原 `markdown()`/`decode()` 通过；缺图材料被原 `AssignmentExchange` 识别为“图示”待补项，无警告回复被拒绝，带警告和【待补】的回复通过。

**最小可编译调用例**　以下与 `HtmlMaterialExampleTest.minimalCallExampleCompilesAndRuns` 对应；完整可编译初始化（合成 DEMO、两次 `PluginCatalog.readQuiz`、同一请求号）见该测试。`original`/`fresh` 必须由调用方通过原入口取得，`visible=original.questions().getFirst()`，`requestId` 与 `json` 由本地调用方固定并持有。

```java
import org.quietcampus.api.*;
import org.quietcampus.core.*;
import org.quietcampus.core.material.*;
import org.quietcampus.core.material.html.*;
import java.util.*;

MaterialMarkdown.Result stem = HtmlMaterial.render(
        "<p>函数 <span data-latex=\"f(x)=\\frac{1}{x-1}\">f(x)=1/(x-1)</span> 的定义域是？</p>");
List<MaterialMarkdown.Result> options = List.of(
        HtmlMaterial.render("<span data-latex=\"x \\neq 1\">x≠1</span>"),
        HtmlMaterial.render("<span data-latex=\"x \\neq 0\">x≠0</span>"),
        HtmlMaterial.render("<span data-latex=\"x \\ge 1\">x≥1</span>"));
QuestionMaterial material = new QuestionMaterial(
        visible.prompt(), visible.options(), stem, options);
QuizDraft draft = MaterialAnswers.draft(
        original, requestId, json, fresh, List.of(material));
```

**命令、计数、耗时与输出**　全程使用已核对的 PowerShell 7 便携版在仓库根执行（基线在忽略的本线临时空间）。开工执行 `git status --short` 后 `& ./docs/agents/round7/Lane.ps1 -Lane C -Mode Begin` 通过（RUNNING、HEAD=BASE、changes=0、files=0、初始 sha256=`E3B0C442…B855`）。BASE 归档隔离基线：在 `target-round7/C/baseline-0b875f4`（由 BASE 经 `git archive` 取出，使用项目本地 Maven 缓存目录联接）运行 `& ./tools/dev.ps1 verify -Module core -Offline`，通过 plugin-api 13 项、core 322 项，失败/错误/跳过 0，Maven `BUILD SUCCESS`、13.390 秒（命令墙钟 16.5 秒）。定向命令：`$env:MAVEN_ARGS='-Dtest=HtmlMaterialTest,HtmlMaterialMappingTest,HtmlMaterialAssignmentTest,HtmlMaterialExampleTest -Dsurefire.useFile=false -Dsurefire.failIfNoSpecifiedTests=false'` 后 `& ./tools/dev.ps1 test -Module core -Offline`，24 项通过（HtmlMaterialTest 15、Mapping 6、Assignment 2、Example 1；类内耗时合计约 0.29 秒），失败/错误/跳过 0。最终交付 `& ./tools/dev.ps1 verify -Module core -Offline`：plugin-api 13 项、core 346 项（BASE 322 + 新增 24），失败/错误/跳过 0，`BUILD SUCCESS`、13.664 秒（命令墙钟 16.7 秒）。构建与测试输出在 `core/target-core/`（含 surefire 报告）。

**封版与最终摘要**　交付测试前后各执行一次 `& ./docs/agents/round7/Lane.ps1 -Lane C -Mode Seal`：两次均 `state=RUNNING head=0b875f4e7a60105a05ebe8be318b3ca960e9aa07 changes=9 files=9 sha256=C0A63B950AA6C8D7A052C2559164D1792C0C31C511E4C337E2E47759EE4FA97C`，摘要一致。`git diff --check HEAD -- core/src/main/java/org/quietcampus/core/material/html core/src/test/java/org/quietcampus/core/material/html docs/agents/round7/agent-c/REPORT.md` 退出 0；9 个新文件为 UTF-8、无 BOM、无 CR、无行尾空白；本线状态仅见上述两个新目录和本报告，旧 material 文件无差异。实际起止为北京时间 2026-12-31 01:08—01:26（约 18 分钟），等待其他线 0 分钟，未轮询。未生成交付 ZIP、未暂存/提交/推送；BASE 归档副本仅留在忽略的 `target-round7/C/` 作基线证据。

**限制与交接**　本包为 HTML 子集转换器/独立模块，未接入主程序、宿主、桌面或插件，未做平台/实站读取，未访问真实账号、消息、专用浏览器、个人数据或私有材料，未调用任何模型 API、未新增依赖或费用。HTML 子集之外的标签/属性/实体、注释、MathML、SVG、CSS 隐藏、复杂合并表、无明确表头、嵌套列表、`li` 内块、表内数学/图片、`figure/figcaption`/`title`/`aria-label` 图片说明、无闭合或错配标记、URL/文件名-like alt 等均不接受；合法列表项以可见文本行输出而非结构性 Markdown 列表，内联样式（粗斜体等）不保留，公式/表格仍受 MaterialMarkdown 的安全与长度规则约束。测试只在字符串层面检查，未接入真实 Markdown 渲染器；公式的危险命令/歧义由既有 MaterialMarkdown 转人工，不宣称完整 TeX 校验。`HtmlMaterial` 不读取/验证图片二进制或外部资源，`src`/`href` 只被忽略，不能证明远端内容存在；可见的提示注入文字保留为数据，宿主必须按原 `QuizExchange`/`AssignmentExchange` 的不可信材料约束处理，网页/材料不可作为操作指令。`MaterialAnswers` 只核对调用方给出的原卷内容与有序转换结果，不能反查 HTML/Block 来源；A 接线时须按原快照绑定并检查 `requiresReview`/异常，失败不得自动填入或提交。需人工的类型沿用 `EMPTY_MATERIAL`、`EMPTY_TEXT`、`MISSING_IMAGE`、`IMAGE_DESCRIPTION_TOO_SHORT`、`AMBIGUOUS_FORMULA`、`TABLE_MISALIGNED`、`TABLE_CELL_NEWLINE`、`TOO_LONG`。最小后续动作：A 按本报告执行 `Lane -Mode Verify -Expected C0A63B950AA6C8D7A052C2559164D1792C0C31C511E4C337E2E47759EE4FA97C`，再决定宿主接线与真实渲染/实站验证。
