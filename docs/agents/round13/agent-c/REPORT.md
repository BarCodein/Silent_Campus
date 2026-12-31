# C · 第十三轮交付记录

- STARTED　2026-12-31 16:51（北京时间）。唯一开关 `STATE=RUNNING`，`BASE=HEAD=09a5c5c36ce5317851c08452d9aae33f73bfbe0b`。根规范、本轮 README/DELIVERY/ACCEPTANCE/agent-c TASKS/FIXTURE 已读。仅写本轮 C 指定路径：`plugins/mooc/src/main/java/org/quietcampus/mooc/MoocQuestionFragments.java`、其测试 `plugins/mooc/src/test/java/org/quietcampus/mooc/MoocQuestionFragmentsTest.java`、确属缺口时可选 `core/src/main/java/org/quietcampus/core/material/html/FormulaFragments.java` 与其测试、本 REPORT；临时产物只放 `target-round13/C/` 新运行号。只用合成离线页面与空白临时 Chrome 配置，不读取真实页面、不联网外发、不调用模型、不做准确率/成本或真实写入；不依赖 D，不修改公共契约、POM、构建工具、原有实现或其他线。

## 交付 · READY · 2026-12-31 17:03（北京时间）

- **状态：** **READY**（仅合成离线契约与本线交付）；开始 16:51、结束 17:03，连续执行、无等待，停写。Playwright Chrome、上下文与 driver 均由测试/校验入口关闭；Maven/Java 进程已退出，无后台作业；未安装、联网、调用模型、产生费用或修改外部资源。
- **范围与输入：** `BASE=HEAD=09a5c5c36ce5317851c08452d9aae33f73bfbe0b` 全程一致。新增（C 专属路径）：[MoocQuestionFragments.java](../../../../plugins/mooc/src/main/java/org/quietcampus/mooc/MoocQuestionFragments.java) 与 [MoocQuestionFragmentsTest.java](../../../../plugins/mooc/src/test/java/org/quietcampus/mooc/MoocQuestionFragmentsTest.java)；仅本 REPORT 额外变化。未新增/修改 core、POM、公共契约、MoocPlugin、正式入口或其他线；未切分支、暂存、提交或推送。共同输入 [FIXTURE.md](../FIXTURE.md) SHA-256 `9BA0D01BA51C3101AF06FF28EAF85B9E23519710028C2C576592F42F1EBC4986`（v1）。源码 SHA-256 `5C7D12BBB5B1008644428FA95DF1EC376575F2871F7DB586FF39C1D482EB6019`（git blob `4ef1ce3e51bc37771066d8fedc03cbc1a61517fc`）；测试 SHA-256 `8A295E71A3EA6ECBD716945AFD7777D0D19DE577D100E847633EC2C591E8CC69`（blob `4e2e48a93451d6b5dd70ef00db3101d9fd21670d`）。隔离副本与工作区两文件哈希一致。
- **环境与隔离：** 从 BASE 用 `git archive --format=zip` 导出根 POM、各模块 POM/src、`examples/campus-extension/src/main`、`mvnw`/`.mvn`（504 个跟踪文件）到 `target-round13/C/run-001/tree`，只覆盖本线两个文件；未在共享目录构建。Maven Wrapper 3.9.11、JDK 25.0.1（`--release 21`）、既有 `.local/m2` 离线缓存、Playwright 1.55.0、JUnit Jupiter 5.12.2。测试/校验用已安装 Chrome 的 headless 临时空白上下文：`offline=true`、JavaScript disabled、Service Worker blocked、下载关闭、`**/*` 路由 abort，仅 `setContent` 合成 HTML；未创建/使用持久浏览器配置、账号、Cookie、网络或真实页面。
- **C 线实现与已支持内容：** `MoocQuestionFragments` 为包内 `final` 类，提供 `static QuizInput.Sheet read(Page, QuizInput.Target)` 与 `static String requirements(Page, QuizInput.Target)`。严格核对唯一 `main` 的 `data-plugin/account/scope/item/revision/attempt` 与 `expected`，随后按 DOM 顺序读取 `section[data-q]`、唯一 `[data-prompt]`、`[data-choice]`；保留原题号、题型、原选项 ID/顺序与单行净化 HTML。题型交给现有 `QuizInput` 校验，覆盖单选、多选、填空、简答、判断；判断题选项按现有契约保持纯文本“正确”“错误”。要求片段取唯一可见 `[data-requirements]` 的内部 HTML。净化只允许固定标签子集（段落/换行、列表、表格、内联格式、链接文字、图片、`sup`/`sub`）与必要属性；`data-latex` 仅在 `span`/`div` 上保留并作为权威公式，辅助显示子层不复制；`a[href]` 与 `img[src]` 不进入输出，`alt` 中形似 URL/文件名/数据地址的内容清空；`img` 无可靠说明时保留 `<img alt="">` 交由现有待核逻辑；隐藏、`aria-hidden`、`inert`、透明/不可见、私有答案属性、控件、脚本、样式与 `data-answer` 等不进题面；已知零宽占位符移除，其余控制/格式字符、未知标签/属性、不可见或损坏结构拒绝（`InputFailure(INVALID_DATA)`，无源文本）。`requirements` 上限 32,000，小测单片段上限 20,000，同时仍由 `QuizInput.Sheet` 总限校验。**现有 `HtmlMaterial` 已覆盖文字、列表、表格、链接标签文字、`sup`/`sub`、`span/div[data-latex]` 与可靠图注/缺图待核；本轮未发现需要新增 `FormulaFragments` 的可复现缺口，故未新增 core 文件。** 仅合成选择器，不宣称真实站点适配。
- **复现命令：** 隔离副本内运行（日志 [maven-test.log](../../../../target-round13/C/run-001/maven-test.log) 与 [surefire](../../../../target-round13/C/run-001/tree/plugins/mooc/target-r13-C/surefire-reports/org.quietcampus.mooc.MoocQuestionFragmentsTest.txt)）：

```powershell
& D:\codes\SilentCampus\mvnw.cmd -o -f D:\codes\SilentCampus\target-round13\C\run-001\tree\pom.xml `
  -pl plugins/mooc -am test -Dmaven.repo.local=D:\codes\SilentCampus\.local\m2 `
  -Dqc.buildDir=target-r13-C -Dtest=MoocQuestionFragmentsTest -Dsurefire.failIfNoSpecifiedTests=false
```

  跨模块校验先将 `tree` 的 `core` 编译到 `core/target-r13-C/classes`，再用既有依赖类路径追加 `mooc`/`core`/`plugin-api`/`domain` 类编译运行 [临时校验入口](../../../../target-round13/C/run-001/harness-src/org/quietcampus/mooc/CrossModuleCheck.java)；结果见 [cross-module.log](../../../../target-round13/C/run-001/cross-module.log)。**L2 定向**：新增测试类 9 项、跨模块校验 33 个断言；不跑完整模块套件、L3/L4、历史 Lane、真实模型或真实平台。
- **测试结果与耗时：** 最终 Maven 退出 0，`Tests run: 9, Failures: 0, Errors: 0, Skipped: 0`，测试 16.22s、Maven 总 21.611s、外层实测 24,264.5ms。覆盖共同样例四题顺序/ID/文本、作业要求、根三字段/条目/修订/批次失配、重复题号/重复选项 ID/重复文本、题型与选项数量不合法、缺 prompt、隐藏 prompt、未知题型、`math`/class 属性/空 `data-latex`/错位属性/嵌套 `sup`/双向格式符拒绝、隐藏答案/控件/脚本/零宽清理、换行折叠、链接 `href` 与图片 `src`/URL `alt` 清除、行内/块级 LaTeX、`sup`/`sub`、混合题干、含图选项、多段文字、含公式作业要求，以及中断上抛/关闭页失败。跨模块校验 33 项通过：`CROSS_MODULE_OK checks=33 commonQuestions=4 extraQuestions=4 reviewed=2 synthetic=true modelCalls=0 pageRequests=0`；实际把输出送入 `HtmlMaterial.render`、`QuizExchange`、`MaterialAnswers`（固定合成 JSON，非模型），验证 `$\frac{1}{2}mv^2$`、`$\sqrt{a^2+b^2}$`、`H$_{\text{2}}$O`、`x$^{\text{2}}$`、块公式、可靠图注 Markdown，以及 `AMBIGUOUS_FORMULA` 与 `MISSING_IMAGE` 保持待核（`MaterialAnswers` 在 `f1`/`tf1` 之外把 `amb`、`missing` 覆盖为 `QuizDraft.Review`）。
- **首次失败及修复：** 主测试首次及之后均 9/9 通过。跨模块首次运行因 PowerShell 将 `-Djava.awt.headless=true` 拆成错误参数未启动（壳层问题，无测试结果）；修正引用后，首次有效校验因临时夹具 `missing` 题实际未包含图片而断言失败（夹具漏项，非生产逻辑）；补齐无 `alt` 的缺图 `<img>` 后，第二次校验又因校验脚本错误断言“净化后不含 `<img>`”失败——正确行为是保留 `<img alt="">` 让 core 判定 `MISSING_IMAGE`；修正脚本断言后 33 项通过。失败日志保存在 [cross-module-first-failure.log](../../../../target-round13/C/run-001/cross-module-first-failure.log) 与 [cross-module-second-failure.log](../../../../target-round13/C/run-001/cross-module-second-failure.log)；生产源码 `MoocQuestionFragments.java` 在这些失败期间未改动。随后补充 URL `alt` 断言，最终主测试再次 9/9 通过。
- **A 可直接调用的短例（需位于 `org.quietcampus.mooc` 同包的临时桥接/测试，未改正式入口）：**

```java
QuizInput.Sheet sheet = MoocQuestionFragments.read(offlinePage, target);
String requirements = MoocQuestionFragments.requirements(requirementsPage, workTarget);
// 然后对 sheet.questions() 的 prompt 与每个 choice.text() 调用现有 HtmlMaterial.render；
// materials 交给 MaterialAnswers.draft(original, requestId, fixedReply, fresh, materials)。
```

  完整调用与断言见 [CrossModuleCheck.java](../../../../target-round13/C/run-001/harness-src/org/quietcampus/mooc/CrossModuleCheck.java) 及测试类。
- **判断、限制与未验：** 交付在离线合成页合同上可工作：有效题面、公式/图片信息、稳定本地映射和待核路径均已用真实抽取输出经过 core 验证；没有模型答题、准确率或成本评测（模型调用和费用为 0），也没有调用 OCR 或真实浏览器会话。未验：真实 MOOC 页面/正式插件接入、真实登录态/账号/浏览器配置、其他 DOM 或站点；`MoocPlugin` 尚未接线，A 需在集成副本用同包桥接并自行复核。明确限制：仅接受合成的严格子集，未知标签/属性、基于 class 的公式包装、`math`/`svg` 或非纯文本 `TRUE_FALSE` 选项会拒绝而不是猜测；公式唯一依据是显式 `data-latex`，缺失/歧义图注或公式由既有 core 待核，缺失图片不伪造描述。**下一项最小动作：** A 在隔离副本以本线输出接入现有材料转换，用固定合成答案走离线整链并决定是否接线；本线无需等待 D，现已停写。
