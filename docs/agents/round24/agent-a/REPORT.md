# A · 第一阶段

STARTED 2027-01-01 22:38 北京时间。BASE 62f8289，周余 86%。已核工作树，保留既有变更。先做课程级 SPOC 配对和统一执行，现场另行登记。

## 用户路径与结果

本轮部分通过。用户在「来源 → 课程与课堂」展开课程，查看成绩或授权一次任务。已核验过的同账号、同课、同期开课不再要求粘贴网址，课程和周次仍在确认框展示。「更换列表网址」只进行只读核对，失败不覆盖现有入口。无配对时仍可在该课程下首次输入。公开课来源学期不能唯一还原同步班地址，因此不猜班级。使用已有加密工作区，未改表结构。

第五周使用正式配置和相同的 `LiveMoocExercise.verifyList` 做只读验证。最初工具的超时参数超过既有上下文上限，在开窗前修正。第一次可见专窗经本人确认后超时，没有保存配对，无法确定具体页面。增加分段计数后按补充批准做一次无头核验。本人、公开课与唯一任务、SPOC 归属、详情、成绩行及复读全部通过，有效提交 1/2，时间和分数均有。只保存核验后的入口。独立进程重开原加密库读回一致。未触碰旧交卷记录。这是独立工具调用正式代码，未在真实桌面重启后再次查分。

第三周历史卷只查看一次。唯一目标和历史入口核对通过，断网后 10 题、40 个禁用选项、6 幅媒体。每题 4 个选项，10 个原区域均含选择标记和评分标签。A 在调用直截样例前排除全部区域，直截 0 张。仅在临时工具跳过标准答案提取，题文和题图在内存重排 10 张，共 622876 字节。区域检查 164 ms，字段提取 1513 ms，渲染 1997 ms。没有保存题面或模型外发。历史卷不适合直接作为模型输入。空白页面效果未知。

未发现获准的新任务。第一周已截止且旧操作未核实，不重开，不能用来证明本次独立回执。第六周已有本人参与的有头续答、逐项读回与独立核验记录，继续保留其原始操作号和状态。全轮没有开考、调用答题模型、回填、交卷或人工核销。专用配置均已释放。新测验从应用授权到无头执行、独立回执、本地完成、重启不再派发，仍缺同一次实站证据。

## 代码与分线复核

- `WorkspaceApplication → LiveMoocExercise.runner → MoocDelegation.run` 共用任务身份、授权、防重、求解、回填、交卷与查分。默认 STANDARD 为新任务无头，旧说明页的重新授权沿用可见路径。VISIBLE 只变显示。RECOVER、RECOVER_HOLD 仅显式诊断打开已有作答，后者在提交检查点前停，回填仍可能自动保存。不会自动续派旧记录。模型仍使用去标识整题重排图和深度思考。
- [B 交接](../agent-b/REPORT.md)的 6 个 Java 文件在接手时摘要相符。保留四个兼容入口与实站已有等待，普通作答校验本次勾选，跨模型调用复核题序、文字与部件。纯图片同位置内容替换与普通字节波动仍不能完全区分。A 另将既有勾选检查提前到模型输入前，复用作答页检查，移除后置重复计数。
- [C 对照](../agent-c/REPORT.md)的样例与指标摘要一致。合成 10 题，82 项检查通过。直接截取约 2.21 秒，重排约 2.18 秒，计时所含启动开销不同，不能判定速度优势。不改默认方案。
- [D 静态审查](../agent-d/REPORT.md)的优先清单及 19 项审查摘要已核。处理 F01 预检尚未登记时保留重新授权，F02 本次进度，F03 人工确认不被后续只读改写，F05 退出与任务补记，F07 题面对应，F08 已选项检查。已登记且可能开始的失败仍不自动重派。慢响应未定位不盲改超时。普通业务范围仍限当前课程、已适配周次和 10 道四选单选题。
- [E 接入方案](../agent-e/REPORT.md)两份产物摘要通过。手写 A/C/E 已有 Java 渲染宿主，桌面原导出仍走旧实现。待单独接入异步导出、取消及输出查看。本轮只审设计，未运行引擎。

## 验收

Windows、JDK 25、Java 21 目标。Maven 离线，项目内缓存。第一次联调编译遇 B 开发中的历史卷旧布尔参数，B 修正后隔离验证 2 项通过，24.241 秒。B 测试 L1 11/11，新增只读阶段诊断后 L0 编译通过。A 测试 L2 47/47，0 失败、错误、跳过，25.614 秒。含关闭时记账、重启补记、手动重开保留、人工确认后再次查分、配对换期隔离。重启只处理关联了未改动任务版本的本轮操作。没有唯一对应任务时不猜测归属。

桌面局部实机检查使用临时 `target-round24/A/PairDialogCheck.java`，在正式 JavaFX 视图挂接合成课程和记录调用的替身。已配对查分、已配对授权、只读更换和未配对输入四项通过，自动交卷按钮非默认键。未连接个人工作区。未执行全量测试。

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-25'
$env:MAVEN_USER_HOME=Join-Path $PWD '.local/m2'
$sel='CourseConnectorHostTest,MoocDelegationTest,ReviewVisionTest,WorkspaceEnrollmentTest'
& .\mvnw.cmd -o -B -ntp "-Dmaven.repo.local=$env:MAVEN_USER_HOME" -pl app -am -Pcourse-web '-Dqc.buildDir=target-r24a' "-Dtest=$sel" '-Dsurefire.failIfNoSpecifiedTests=false' test
$sel='MoocOwnerListTest#gradedAttemptConfirmsExactlyOnceAgainstFreshSpocRow+gradedDryRunHoldsAfterPostFillSnapshotChangeWithoutCheckpointOrClick,MoocQuestionFragmentsTest#recoveryPaperAllowsExistingAnswersOnlyForExplicitRecovery'
& .\mvnw.cmd -o -B -ntp "-Dmaven.repo.local=$env:MAVEN_USER_HOME" -pl app -am -Pcourse-web '-Dqc.buildDir=target-r24a' "-Dtest=$sel" '-Dsurefire.failIfNoSpecifiedTests=false' test
```

最后三项为 A 接手后的测试 L1 增量复验，与 B 首批有重叠。3/3 通过，耗时 105 秒，其中两个离线浏览器用例约 90 秒。两批集中验收 Maven 用时约 131 秒，另有临时 JavaFX 检查约 3 秒。日志位于本机 `target-round24/A/integrate.log` 和 `marks.log`。按开发与验收共约 21 分钟估算，计入测试编写与三次实站核对后超过 20% 目标。主要开销来自首次配对超时定位、追加现场对照和退出时机复现。未为已核实项重跑全套。

## 集成版本 SHA-256

下列为验收时的工作树输入。插件中的 MoocExercise、MoocExercisePaper、MoocQuestionFragmentsTest 以本节为准，保留 B 原始交付记录。分线独立产物在本机 [C 对照](../../../../target-round24/C/run-001/compare.md)、[D 审查](../../../../target-round24/D/run-001/audit.md)、[E 设计](../../../../target-round24/E/run-001/export-plan.md)。

```text
D94AF9B099836A9141F1F55302C4B4AFF24F4498F4906AE59CEA2AE1426D753C  app/src/main/java/org/quietcampus/app/CourseConnectorHost.java
1C3786A4EB148A5BE8126B6CFF66DA514A6B8B82F68EB1867BC8E986B9813145  app/src/main/java/org/quietcampus/app/LiveMoocExercise.java
CD47C6FDFA9F989E79D13688C050F084EDDB8E48258CD09FF2D1B671C34ED9BB  app/src/main/java/org/quietcampus/app/MoocDelegation.java
6EE5EC525B7DA5761897B2A0C542A8C111507FB6580036DF33FAF9F41CD53B43  app/src/main/java/org/quietcampus/app/PersonalHost.java
9E08421082CDA032F84B4A0ABDD72B67DD4EA8510042E19B9C56BB7EDDFD720B  app/src/main/java/org/quietcampus/app/PersonalTimeline.java
AB05FD6FF6D75C261F547AE1D0F3133C48CE5F63FE907615DAC480A96F1E6CF4  app/src/main/java/org/quietcampus/app/SpocPairing.java
A6EC20153732CD60CDB3DCF422FE0E69BEF3058CFAD6C861AC5F43B18E85295C  app/src/main/java/org/quietcampus/app/WorkspaceApplication.java
DB528517776289B27B5256124A1EF708BD61AEE3F8FE26067A80B7A67CD30DFF  app/src/test/java/org/quietcampus/app/CourseConnectorHostTest.java
76806383E18BC5A40C83DC2B4B133342A5219ED681274CFA07FFDEB1840A908D  app/src/test/java/org/quietcampus/app/MoocDelegationTest.java
6C5786CCD566D63D2DC82588B09FAD37FD44FCA2E1598BBA18990DED41B39666  desktop/src/main/java/org/quietcampus/desktop/WorkspaceCourses.java
B2BBC7F80E47E80B2382438B7057BD05AE36B1D47AAAB1805F6D87B8BFB801ED  desktop/src/main/java/org/quietcampus/desktop/WorkspaceView.java
E7A04D397818F4E7BEF4E0385B079E8FE2BDF6509575B20602300ACC19333D9E  plugins/mooc/src/main/java/org/quietcampus/mooc/MoocBrowser.java
6B1550B9F7A7D45748DC0797AE3E58A40806515946DC6F0AEB29D1B68532DF74  plugins/mooc/src/main/java/org/quietcampus/mooc/MoocExercise.java
C15DFB2488FC7BE89047F895C5FA475A84B2EC1996CF289F4440BABD237E0BB0  plugins/mooc/src/main/java/org/quietcampus/mooc/MoocExercisePaper.java
BAC78122D967CCB2D45D37BF9FC89BB2D2572A45C8357BC29390ED27A634DF72  plugins/mooc/src/main/java/org/quietcampus/mooc/MoocReviewDocument.java
4BA94749B809A7A4C9A1E51B607AE64E89B7EAEB3BEBA21DE3D0164255829F09  plugins/mooc/src/test/java/org/quietcampus/mooc/MoocOwnerListTest.java
14EA62A108B376A394C3D500E4C68EDBD1B315C5C12657892DA3BE78E7C30FE1  plugins/mooc/src/test/java/org/quietcampus/mooc/MoocQuestionFragmentsTest.java
```

STOPPED 2027-01-01 22:59 北京时间，周余约 85%。B、C、D、E 均已停写。未暂存、提交、推送。下一步需一份允许 AI 和自动提交、未执行且可独立核验的新任务。旧现场许可全部耗尽。
