# B · 第十二轮 MOOC 分周清单与 P2 断网演练

## STARTED · 2026-12-31 15:50:11 北京时间

BASE 8b1b64c75f5607e4ae1a660684b61f89b6dbe29a，本线源码开工无差异。本人从官网近代物理公开课进入「测验与作业」，目标为正式解析器和辅助工具共同核对分周清单、首尾、截止、状态和复读。自动接入与本人辅助分开验收。另在断网合成页面验证 P2 选择题映射及读回。无旧窗口许可沿用。

## PARTIAL · B121–B123 停写交付

**实站本人辅助核对了 12 个候选块中的 10 个，完整性未通过。** 修正漏读后，正式读取与辅助工具均通过 12 块合成回放。本轮许可已用尽，修正后的实站数量、首尾与截止覆盖仍待验证。未绑定、未写平台、未访问 SPOC、真实题目或任务详情，未读凭据、导出会话或调用模型。

### 证据与验收

| 路径 | 判定 | 实测与限制 |
|---|---|---|
| B121 正式分周读取，断网合成 | PASS | 无 article 的分周页面修前读到超时，修后 4 行产生 5 条，含同周同截止的测验、测试、作业和独立互评。提交已完成 1，互评待办 1，另 3 项个人状态未知。另一个 12 块样例仅 10 个标题含单元前缀，修后两条路径均覆盖全部 12 块，合成测验类 6、作业 6、截止 12、个人状态未知 12，首尾及复读一致。 |
| B122 本人到站与来源，实站辅助 | PASS | 专用窗口两次确认。目录本人、公开课页签、唯一目标、卡片边界、目录完整各 1。保留个人中心，由本人从目标卡片进入新页。同窗来源、同一本人、官网、同课、清单标题、入口和复核中心稳定各 1。在此浏览器上下文断网，原地复读一次。 |
| B122 真实完整性 | FAIL | 12 个可见 article，按单元标题筛选只覆盖 10 个。解析并去重后 10，测验或测试 6、作业 4、截止 10，未分类、冲突均 0。已读子集的首尾、顺序和第二次读取一致。提交完成 0、待办 0、未知 10，作业互评未知 4。折叠状态可见互评截止与尝试数标记均 0，未展开，不能断言没有互评或尝试。其余两块内容及类型未证。 |
| 正式 L1 自动恢复 | BLOCKED | 既有自动入口 302 归属未核实，无新依据，未重复登录。本人手动到站仅证明辅助路径。 |
| 正式 L2 目录与同期开课 | BLOCKED | 唯一目标卡片未见完整期次或同条期次标识，清单页单独有期次标识，独立期次字段 0。未用课程号、单个日期或孤立标识代替绑定依据。 |
| 正式 L3 同期清单、L4 工作区、L5 重开增量 | NOT_TESTED | 真实正式链路缺前置条件。合成的精确地址、同名换期、缺清单和失败保留游标已回归，不能推定实站工作区已通过。 |
| B123 P2 断网演练 | PASS | 两题 Markdown 不含稳定 ID。按题号解码逆序合成回复，按原标识映射单选和多选，读回 3 个选项。题干变化、选项换序、题序变化均拒绝。控件文字变化或顺序变化各拒绝一次，误写 0。请求 0、保存 0、提交 0。真实题面、写入与独立回执 NOT_TESTED。 |

### 变更和定位

- 依据[上轮记录](../../round11/agent-b/REPORT.md)、[原 P0](../../../research/mooc-p0.md) 与 [Study Pilot 0.3.16 实验](../../../research/study-pilot-runtime.md)。旧版曾复读 12 条，不能用旧版字段或总数填补本次缺失。沿用课程与开课标识分别确认的边界，独立实现，无第三方代码引入。
- 新增包内 MoocAssessmentRows，MoocBrowser 与测试侧 MoocAssistedList 共用可见行提取。在已有本人、课程和同一期次校验后处理精确清单入口，保留旧页面与原请求限制。优先核对全部可见 article，缺该结构时按标题向上找最小独立截止容器。核对遗漏的截止、歧义、冲突、时序、范围与两次快照。优先稳定标识，缺失时按类型、标题和截止区分。隐藏或富文本中的状态及单独尝试数不算个人完成。提交与互评独立。辅助仅输出匿名计数与相等判断。
- MoocDirectoryTest、MoocAssistedCheckTest 覆盖正式与辅助路径。MoocRehearsalTest、OfflineForm 校验单选、多选、控件变化、网络及动作计数。A 沿用 CourseConnector 原有调用，不需要改接口或加载辅助类。
- 下列路径均相对 target-round12/B/。WeeklyList-155143452/offline.log 复现无 article 时正式路径原先约 20 秒后 UNAVAILABLE。Window-155323379/offline.log 开窗前通过分周、过早确认、已到站、正例、范围以及正式解析检查。15:50 登记的一次许可于 15:54:13.903–15:55:10.135 使用。Window-155323379/session.log 为匿名阶段和计数，CONTEXT_RELEASED、进程退出 0，已通知 A，登记 USED。
- MixedList-155600694/offline.log 合成复现了优先筛选单元标题造成的 12 取 10。HiddenList-160114990 的字段子串断言会误匹配互评字段，改为精确断言后 HiddenList-160139141/offline.log 复现隐藏状态误报已完成，修正为只读取可见文字。最终结果见下方增量测试。
- P2 使用既有合成样本，PluginCatalog → QuizInput / QuizReview → QuizExchange.markdown / draft → MoocRehearsal / QuizRehearsal.checked → OfflineForm。首个临时回放按纯文本断言失败，按实际 Markdown 题号修正后 Exchange-160006031/receipt.log 记录两个选择题、3 个读回、3 次来源拒绝和 2 次控件拒绝。无模型、无真实操作。

### 复现与耗时

Windows、PowerShell 7、JDK 25 的 Java 21 语言级别、Playwright 1.55.0 及本机 Chrome。根目录按下列三批分别运行，使用已缓存依赖。只复现合成测试，不启动专用窗口。

~~~powershell
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD='1'
$filters=@(
  'MoocAssistedCheckTest,MoocDirectoryTest#*ssessment*+rescheduleAfterLoginAndTermFailuresKeepsTheCommittedPeerCursor+publicPanelOpensOnlyItsTitleAfterAnIndependentTermMatch,MoocConnectorTest,CourseConnectorTest'
  'MoocRehearsalTest#twoChoicesReadBackByIdAndRejectChangedControlsBeforeAnyWrite+commonThreeFromListToOfflineCopy+staleIdentityOrderOrOldAnswerStopsBeforeFirstChange+mixedTenMapsUnorderedValuesByIdAndRejectsReusedQuestion'
  'MoocAssistedCheckTest#assessmentMetadataExcludesHiddenProgressAndRejectsReversedDeadlines+weeklyCheckComparesVisibleDeadlinesAndStopsAtTheFirstIncompleteRow+everyAssessmentArticleIsCountedEvenWithoutUnitPrefix+confirmedAssessmentPageSupportsGroupedRowsWithoutAuthorizingNavigation+userOpenedListIsSeparateFromBindingAndPersonalCompletion,MoocDirectoryTest#weeklyAssessment*+verifiedCourseOpensOnlyItsExactAssessmentList'
)
foreach($filter in $filters) {
    $env:MAVEN_ARGS="-Dtest=$filter -Dsurefire.failIfNoSpecifiedTests=false"
    & ./tools/dev.ps1 test -Module plugins/mooc -Offline
    if ($LASTEXITCODE) { throw 'MOOC test failed' }
}
~~~

| 证据 | 结果 | 墙钟 |
|---|---|---|
| L2 List12-155706528/test.log | 辅助 14、正式目录 8、MOOC 连接 12、公共连接契约 6，共 40 项通过 | 86.21 秒 |
| L2 Quiz12-155915811/test.log | P2 相关 4 项通过 | 23.62 秒 |
| 独立 Exchange-160006031/receipt.log | 真实 Markdown 编解码与合成控件读回通过 | 13.64 秒 |
| 修正隐藏字段后 L1 Fields12-160218828/test.log | 辅助 5、正式 3，共 8 项通过，含重叠回归。失败、错误、跳过均 0 | 最后串行 40.62 秒 |

独立回放用第一批目录测试生成的类路径，另建空输出目录。根目录配置 JDK 25 在 PATH 后运行。

~~~powershell
$suite=[xml](Get-Content -Raw plugins/mooc/target-plugins-mooc/surefire-reports/*Directory*.xml)
$cp=($suite.testsuite.properties.property | Where-Object name -eq 'java.class.path').value
$cp=".local/m2/com/google/code/gson/gson/2.12.1/gson-2.12.1.jar;$cp"
$o=(New-Item -ItemType Directory -Path "target-round12/B/Replay-$([guid]::NewGuid())").FullName
javac -encoding UTF-8 --release 21 -cp $cp -sourcepath core/src/main/java -d $o target-round12/B/Exchange-160006031/QuizExchangeCopy.java
java -cp "$o;$cp" org.quietcampus.mooc.QuizExchangeCopy
~~~

### 指纹和待验

git hash-object --no-filters，公共依赖与开工 BASE 一致。正式包和测试包均为 org/quietcampus/mooc，源码根为 plugins/mooc/src。下表为最终联测输入。

| 路径 | 指纹 |
|---|---|
| main · MoocAssessmentRows.java 新增 | e2dc97beb54bb0135888a0d6f11ba1c797e3971d |
| main · MoocBrowser.java | a778fe28ec359c4570d4060127d2171d7671fd3d |
| test · MoocAssistedCheckTest.java | 6ab9e100e9829e538e4620f06c5d18a637f38328 |
| test · MoocAssistedList.java | 78effad267e303e884d6db0f8248d665723c5068 |
| test · MoocDirectoryTest.java | 01093dca60aa10270a1d0aa2e00b13561a1424ad |
| test · MoocRehearsalTest.java | 088cafa6d67b6a2d435f8cf8ab301c2a2bf6c6be |
| test · OfflineForm.java | 3a1441f71bb0cf0ff5978394d12374280acbec0d |
| 独立 Exchange-160006031/QuizExchangeCopy.java | feaed52d5580411876856f0e61c8e93669ed9dcd |

实站只运行了修正前的版本，输入如下，不能用最终指纹覆盖其结论。

| 当时输入 | 指纹 |
|---|---|
| MoocBrowser.java | 0b0590e216878b1701035cb86f2a3c24fa8b045f |
| MoocAssessmentRows.java | 15cd9c15440e79aeed1149020d3a3f569d7475ef |
| MoocAssistedList.java | 3d0a9011dcafd64b6bd1be5037e59bfdb0aa1b75 |
| MoocAssistedCheckTest.java | 7b82650b00af5c3c1f2f07a1c85f4462bd7370d5 |
| MoocDirectoryTest.java | 54533621e042f6f59b63eff8b1445c2137d97e1f |
| Window-155323379/AssistedWindow.java | d25ee7d93cb85e1318caea0f495a22e55c42a3f1 |
| Window-155323379/CheckList.java | dfd801ec3edd6be31e5131355bdf391ac603d731 |

下一次需单独许可后才能用修正版本核对真实所有候选块的数量、首尾、截止与复读。正式接入还缺可核实的本人恢复入口和同一已选记录的开课证据。真实 P2 权限与独立回执均未验证。已复核范围、未跟踪源码、UTF-8、隐私和空白，保留其他线改动。开发首段 15:50:11–15:54:13，现场约 56 秒含本人操作和窗口建立释放，15:55:10 后定位修复及 P2 开发与测试交叠，末批验证 16:02:18–16:02:59，随后核对和交付。并行耗时未累加。

北京时间 2026-12-31 15:50:11–16:06:21，总墙钟 970 秒。专用窗口已关闭并释放，B 线停写。
