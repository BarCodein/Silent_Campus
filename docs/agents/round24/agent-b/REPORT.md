# 第 24 轮 B · MOOC 正式执行

STARTED · 2027-01-01 22:38:32 北京时间。BASE 62f8289e4e3690244a50df23d0bd6ddfa8248802。输入从已绑定的新任务进入正式插件，预期无头与显示窗口同逻辑，接续及停交独立授权。核对依据为同一任务的独立 SPOC 记录和宿主状态。B 仅离线，A 负责现场。

首交 · 22:39 已直报 A 四入口映射及配对边界。22:44:56 隔离编译通过，随后直报 A 可联调版本及正式源码摘要，沿用原五参调用。A 在编辑中编译发现历史卷旧调用仍传布尔参数，已改用统一会话参数并按 A 要求补充包级断网回调。未改公共插件协议。

| 兼容入口 | 显示 | 可接续已有勾选 | 停在提交检查点前 |
|---|---|---|---|
| openGraded | 否 | 否 | 否 |
| openSupervised | 是 | 否 | 否 |
| openGradedRecovery | 是 | 是 | 否 |
| openGradedRecoveryDryRun | 是 | 是 | 是 |

回放强制无头离线。停交仍可能产生回填和自动保存。恢复仅供本人已核明同一中断作答时显式调用，要求有已选项。旧周次分支与 GRADED 分开，历史查看仅在原有本人、课程、历史状态、稳定性、禁用控件和断网验证后调用同步回调。

## 离线通过 · 现场由 A 单列

- [插件交接](../../../../plugins/mooc/HANDOFF.md)记录模式与地址边界。基线已有第六周可见续答、图片复读差异和独立查分的证据。保留逐题等待、SPOC 展开 12 秒、账号及课期验证、双端首次提交计数、提交检查点、复读与防重。冲突时第二个会话不能夺取或释放使用中的配置，关闭浏览器和驱动后恢复中断标志。重复执行不再点击。没有重开第六周。
- 普通新作答的原检查会在回填后再次检查“已作答”，可能误挡本次产生的进度。本次仅允许实际所有勾选与已读回记录完全一致的进度。未经接续授权的原答、外来勾选仍拒绝。该问题有源码和合成依据，未断言是第六周实站故障。
- 旧停交用例刻意把题干改为另一段文字后还要求放行。本轮按错题不能写的要求，复用实时双采样结构比较，跨模型输入、回填和提交检查题序、文本和部件布局。停交用例改验现场已有证据的图片字节变化，保留文字变化拒绝用例。单凭同一位置的 PNG 字节变化无法判定纯图片换题。当前自动路径仍限已验证的十题四选和周测标题，不能推为平台通则。未放宽草稿、计时、支付或平台并发限制。
- A 报首次只读配对超时，本线未接触现场。22:46:18 增加五参 lookup，原签名保留，诊断只传阶段与计数。MATCH_COUNT 后、SPOC_LIST 前包含公开课列表恢复及来源复核，不能据超时直接判定未登录。地址格式不能单独证明绑定。A 先核稳定任务和账号、来源、课期，再用只读成功的原始地址配对，重启继续逐次核对。不能将同源期推论成唯一班级，不能仅靠历史成绩核销原操作。
- 未等待 D，收尾时未收到需追加的插件证据。未接入截图替代方案、未改宿主及公用协议。本人登录、真实网络时序、实站配对持久化、第三周现场回调、新任务无头提交与本地重启均未由 B 验证。

### 复现与版本

PowerShell 7、JDK 25，Java 21 语言级别，已缓存 Maven 3.9.11、Playwright 1.55.0。测试 L1，隔离目录 target-round24/B/run-001 的 build.log 和插件 surefire-reports。主仓 BASE 提取父子 POM、domain 与 plugin-api 主源码，复制本线插件 src。仅本地路由合成响应、空临时配置、禁浏览器下载。执行 11 项全部通过，无失败或跳过。OwnerList 7 项 90.45 秒、QuestionFragments 4 项 4.497 秒，含编译总计约 100 秒。新增五参重载后仅补测试 L0，run-002/compile.log 记录 test-compile 6.512 秒，javap 核对三个 lookup 签名和四个执行入口，未重复跑浏览器。测试投入含编写约 145 秒，与审查及诊断重叠。超过 20% 主要来自两条保留逐题等待与自动保存等待的浏览器用例。

在仓库根按以下命令复用隔离输入。run-001 为初交，run-002 为最终源码。复跑时改用新输出目录。

```powershell
$env:JAVA_HOME='C:/Program Files/Java/jdk-25'
$repo=Join-Path $PWD '.local/m2'
$mvn=(Get-ChildItem "$repo/wrapper/dists/apache-maven-3.9.11/*/bin/mvn.cmd" | Select-Object -First 1).FullName
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD='1'
$sel='MoocOwnerListTest#graded*+receiptRequiresSameAttemptMinuteAndScore+thirdWeekOnlyReportsBoundDetailsAndCannotStart+exerciseRejectsAmbiguousEvidence,MoocQuestionFragmentsTest#recoveryPaperAllowsExistingAnswersOnlyForExplicitRecovery+liveIllustratedReaderAndLabelClicksWorkOffline+liveStabilityAllowsImageByteChangesButStillRejectsTextChanges+gradedPaperIgnoresOwnerDeclarationButStillRequiresStart'
& $mvn -o -B -ntp "-Dmaven.repo.local=$repo" -f target-round24/B/run-001/pom.xml -pl plugins/mooc -am "-Dtest=$sel" '-Dsurefire.failIfNoSpecifiedTests=false' test
& $mvn -o -B -ntp "-Dmaven.repo.local=$repo" -f target-round24/B/run-002/pom.xml -pl plugins/mooc -am test-compile
```

两版仅 MoocExercise.java 不同，初交摘要 DDB7B9327DAC316724B1D4C6415827330BC276C1B54CAE1554599BD8D7F758CA。以下列最终 SHA-256。

```text
E7A04D397818F4E7BEF4E0385B079E8FE2BDF6509575B20602300ACC19333D9E  MoocBrowser.java
CEAE905798CFB737770127A3DEE74500E59E83BE297BEFC57E75BDE58ED1FBE7  MoocExercise.java
EAA5541CA885BE063321CE710A351A5B26B7457E0D40B7A3D033700EB8818F0D  MoocExercisePaper.java
BAC78122D967CCB2D45D37BF9FC89BB2D2572A45C8357BC29390ED27A634DF72  MoocReviewDocument.java
4BA94749B809A7A4C9A1E51B607AE64E89B7EAEB3BEBA21DE3D0164255829F09  MoocOwnerListTest.java
6E14B5C2B40EEA441B6742DAA714AE59593D6087B2D1505EC35147096BE247FF  MoocQuestionFragmentsTest.java
```

STOPPED · 22:48:12 北京时间，历时 9 分 40 秒。验证进程均已退出，未占用正式配置，未使用实站、个人库、模型或写入权限。
