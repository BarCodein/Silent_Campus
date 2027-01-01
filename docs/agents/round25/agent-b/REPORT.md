# 第 25 轮 B · 动态题数与单多选

STARTED · 2027-01-01 23:11:16 北京时间，BASE 7465a927d4a7b9a35174fb29c3e3008d5787e0bc。从原绑定的新测验读取同一卷的题型和选项，核对模型选择与实际控件，按题读回并凭一次独立回执核验。B 仅合成离线，现场归 A。

首交 · 23:12:07 北京时间，target-round25/B/run-001/plugins/mooc/src/main/java/org/quietcampus/mooc/ 已冻结，L0 test-compile 5.827 秒通过。MoocReview.Question(int index, List<Part> prompt, List<List<Part>> choices, QuizInput.Kind kind)，三参默认 SINGLE，每题 2–26 项。历史 Batch 保留十题四选。MoocExercise.stageSelections(UUID, List<Set<Integer>>, Runnable) throws InputFailure, InterruptedException。仅用于编译，首版只委托单选，混排读写尚未实现。SHA-256 如下。

- MoocReview.java 3BD6CC89C68283D5BB2644E2D7AD4BBE1B6B2CC1527BACDC532C96A2209B167F
- MoocExercise.java BF0A334E6C033519FC0A80FE38C735C3782BAD8078FD12B0B319E3027233F526

补充接口 · 23:13 target-round25/B/run-002/plugins/mooc/src/main/java/org/quietcampus/mooc/SpocReceipt.java，SHA-256 D68C134402A9CB0302F75E8AEE4BBC14AB0A7CA353A1F7762E9447B7143D33A4。SpocReceipt.supportsTitle(String) 与 heading 共用规则，区分周单元与单元。

执行版 · 23:17:50，target-round25/B/run-003。BASE 加以下文件。测试 L1 首批 6/6 通过，36.810 秒。混排模拟三题，12 项，读回三题四个选项，重复调用后一次模拟提交和确认，独立模拟回执。未调用模型，混排未使用 C 渲染。

```text
3BD6CC89C68283D5BB2644E2D7AD4BBE1B6B2CC1527BACDC532C96A2209B167F  MoocReview.java
114A1DD19B114CE3B89CA8D96D09286C74C12D961B5B542951D3124EBBF29BCC  MoocReviewDocument.java
6253C2E7AB0B0981C2609376726F1491C8F98BB23DD31132AACBEE1B50B8BFF8  MoocExercisePaper.java
D68C134402A9CB0302F75E8AEE4BBC14AB0A7CA353A1F7762E9447B7143D33A4  SpocReceipt.java
15699977DA2771E4E704339E40ACEA09E1C4B8341D0DDDEB5C7D3CDB0C79F48F  MoocExercise.java
3051EF3F6E576CBBE45BC868536574E24C5038AC1B01AD1B4C90BCC40989867D  MoocOwnerListTest.java
02C32F45CA3F55259AC18A7D6EAB78CB331A6B90633069B6A3D526246F3AE587  MoocQuestionFragmentsTest.java
```

## 最终交付 · 正式插件已实现，测试 L1 离线通过，实站未验

第六周的成功证据来自有头续答，保持原来从身份、来源、目标、分数基线到检查点和独立复查的执行顺序，保留页面等待及逐题间隔。历史周次状态、查阅和旧文本练习保留原契约。常规新任务通过 `SpocReceipt.supportsTitle` 筛出周单元或单元测验及测试，仍核实任务身份、截止时间、本人和课期。标题不构成绑定证据。复用和限制见[插件交接](../../../../plugins/mooc/HANDOFF.md)。

- 实时图文读取使用独立无答案键的 LiveBatch，检查每题可见题干、题型、选项、原生同组控件、可用性、分页和声明总题数。单选默认兼容原先未显示题型标签的 radio。多选须有可见题型标记及原生复选框。无法映射的声明框或多余选项不进入计划。Java 层保留每题实际选项数，暂存前比对题序、类型、文字和部件结构。图片字节差异不单独构成失败，结构相同的纯图片替换仍难以单独识别。
- 按每题非空集合核对范围和题型，单选仅一个，兼容原 stageVisual。首次已有勾选仍需显式接续。写入前校验同一文档内的控件与文字位置、当前完整勾选状态和授权，按需增减选择，逐次检查，按题报告读回。页面替换控件或出现额外勾选时保留失败状态，未确认不得重交。采用原 0 到 1 次、同上限、同一行成绩及检查点时间的独立回执要求。
- run-003 测试包括三题 3/4/5 项、单多单，错位输入先拒绝，正确集合按控件顺序核对。run-004 沿用同一版本，4/4 通过，96 秒。复验十题单选整题图、原选择的显式接续与停交、未知回执仅一次模拟提交、说明页兼容。两组无构建或断言失败。首个预期负例是单选位置传入两项，写入前拒绝。未接触正式账号。
- A 通知已用 run-003 在独立副本接正式宿主、C、模拟模型和回执。按 A 分工未重复运行同一混排场景。最终 run-005 在本线 7 文件之外只引入 C 首交的 MoocQuestionLayout.java（SHA-256 B659DF35B71820756C40836D773B1B36883354C9260A74D84CF5E6CE55EDC4D9），测试 L0 test-compile 4.936 秒通过。仅两份 B 文件相对 run-003 有变化，其他 5 个 SHA-256 沿用上表。最终混排新增截图断言由 A 验收，B 未实跑此断言。
  - MoocReviewDocument.java `EA0D29A8BBD1B9474BBAD4812CBA8167F03B9FB5E7DCC32720F9F2DED4DB4EC0`，追加读取超时的分页及字段计数、题数或题型及控件不符分类，正常读写无变化。
  - MoocOwnerListTest.java `2B5E25DD3F255152EC42B451411F158C829F1484B9D2A8D3AFE890553C694A53`，混排调用 questionScreenshots 并核对三个不同的非空图片部件。

### 复现

Windows PowerShell 7、JDK 25、Java 21 语言级别、缓存 Maven 3.9.11、Playwright 1.55.0。输入为 BASE 的父子 POM、domain 与 plugin-api 主源码、插件源码，覆盖上述本线文件及明确注明的 C 版本。各目录日志为 build.log 或 compile.log，测试明细位于插件 target/surefire-reports。使用空白临时配置与断网路由。根目录复现时用新的输出目录，保留已交记录。

```powershell
$env:JAVA_HOME='C:/Program Files/Java/jdk-25'
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD='1'
$repo=Join-Path $PWD '.local/m2'
$mvn=(Get-ChildItem "$repo/wrapper/dists/apache-maven-3.9.11/*/bin/mvn.cmd" | Select-Object -First 1).FullName
$base=@('-o','-B','-ntp',"-Dmaven.repo.local=$repo",'-pl','plugins/mooc','-am','-Dsurefire.failIfNoSpecifiedTests=false')
$sel='MoocOwnerListTest#mixedAttemptReadsBackEveryGroupAndConfirmsOnce+receiptRequiresSameAttemptMinuteAndScore,MoocQuestionFragmentsTest#liveIllustratedReaderAndLabelClicksWorkOffline+selectionDiagnosticsReportOnlyCountsAndQuestionIndex+liveStabilityAllowsImageByteChangesButStillRejectsTextChanges+recoveryPaperAllowsExistingAnswersOnlyForExplicitRecovery';
& $mvn @base -f target-round25/B/run-003/pom.xml "-Dtest=$sel" test
$sel='MoocOwnerListTest#gradedAttemptConfirmsExactlyOnceAgainstFreshSpocRow+gradedDryRunHoldsAfterPostFillSnapshotChangeWithoutCheckpointOrClick+exerciseIsExplicitAndDoesNotTurnOldHistoryIntoAReceipt,MoocQuestionFragmentsTest#gradedPaperIgnoresOwnerDeclarationButStillRequiresStart';
& $mvn @base -f target-round25/B/run-004/pom.xml "-Dtest=$sel" test
& $mvn @base -f target-round25/B/run-005/pom.xml test-compile
```

测试编写、运行和复核合计约 190 秒，与交接和代码复核有重叠。超过 20% 主因是原单选与接续两条路径均保留逐题等待，未重复启动混排。A 登记的完整清单未见新测验。正式无头、多选真实页面、模型外发、真实自动保存和交卷、独立平台回执及重启均未由 B 验证。不以历史结果或回放替代。B 验证进程已退出，无正式配置占用，无真实平台或模型操作。

STOPPED · 23:21:26 北京时间，历时 10 分 10 秒。
