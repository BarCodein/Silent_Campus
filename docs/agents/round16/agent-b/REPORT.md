# 第十六轮 B · 交接

## STARTED · 2026-12-31 20:53:38 北京时间

BASE def000a4d5bfc030f1ea52b4169b055ae87fe2cb。开工时本线源码无差异。A 于 20:53 接管现场，B 未占用，后续仅做离线开发和增量验证。从已绑定公开课的原任务定位唯一第三周单元测试，核对次数与计分提示，仅允许详情，并排查上轮作答页的首个未证实阶段。

## READY · B161–B163 离线交付

- **B161**　沿用原 `open` 签名。第三周只读，核实名下同课同期开课与目标原键、标题、类别、截止、内容及进度。宿主选原修订，插件要求正修订并沿用到尝试。只展开唯一详情，缺次数和无明确计分依据分别报未知。拒绝错课、同周作业、近似标题、开始和写入。保留既有第二周行为。
- **实站只读**　依据 [A 权限登记](../README.md)，A 独立副本于 20:58:08–20:58:26 核对第三周，已过截止，有效提交 1/2，按差值剩余 1 次，明确有不计分提示，未开始，窗口已关闭。B 未访问专用配置。不能由次数推断无草稿、一定能再次作答或已有新回执。
- **B162**　[上轮现场](../../round15/agent-b/REPORT.md)只证实新增一页，未证实等待超时或验证码。[历史取题](../../../research/mooc-quiz-p0.md)的禁用单选来自历史页，[练习实测](../../../research/mooc-practice-p0.md)也不能证明本次页面结构。复用正式同源、名下目录和开课验证，在检查控件前排除错误目的地。区分来源、空页、关闭、验证、登录、对话框、本人标记、归属与标题。身份标记延迟时继续限时等待。仅在归属和标题都通过后记录主文档控件及媒体计数，不读框架内容。
- **复现**　断网顶层放 3 个隐藏原生单选，2 个有关联可见标签，1 个可见框架内另有控件。旧可见选择器为 0，新等待可辨认结构，计 3、2、1，未触发选择，网络请求为 0。隐藏控件仍不参与回填。单独验证登录、验证提示、弹窗及仅框架的状态，计分、承诺、限时、可见框架均不能通过文档复核。这是旧条件可漏判的一种情形，真实卡点待 A 的独立证据。
- **B163**　20:59 登记仅 A 可用一次执行窗口。插件新增 `MoocExercise.openThirdWeekAttempt(context, selected, diagnostics)`，只允许第三周且需 TASKS 和 PREVIEW。原入口对第三周无执行能力。单独调用 `begin(guard)` 前后核对目标与权限，只在过期、不计分、1/2、无计时承诺或草稿风险时继续。沿用同线程 locate、read、stage、execute、receipt、close。仅完整纯文字、可见可操作原生单选和稳定映射可继续。异步开页、单次开始、合成 1 题 4 选项、回填读回、重复执行不重发、旧记录无法确认新提交已走通。独立新回执正例只验证解析条件，未证实真实平台完成。
- **待验**　应用实站执行、模型、回填、自动保存、交卷与独立回执均由 A 记录。B 专窗占用、开考、真实题目、外发、费用、写入均为 0，无资源待释放。未改宿主、POM、共享接口或其他线文件，未暂存、提交或推送。

### 隔离复现

Windows，PowerShell 7，JDK 25.0.1 编译 release 21，Playwright 1.55.0，本地无头 Chrome 和临时空配置。仅对合成页面做路由回放或离线拦截，禁止浏览器下载。运行目录 `target-round16/B/Read-2049`，以 BASE 的 POM、domain/src、plugin-api/src、plugins/mooc/src 和 examples/campus-extension/src/main 归档后仅覆盖本线改动。input.tar SHA-256 为 `0083669EE515FCD55519FBE3406D5B9F07D3AE7C3CC867A07BCCB78BB41F546B`。可在根目录复核该副本。

~~~powershell
$run = "target-round16/B/Read-2049"
$env:JAVA_HOME = "C:/Program Files/Java/jdk-25"
$env:TEMP = (Resolve-Path $run).Path
$env:TMP = $env:TEMP
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = "1"
$filter = "MoocOwnerListTest#thirdWeek*+exercise*,MoocQuestionFragmentsTest#attemptWait*"
& ./mvnw.cmd -o -f "$run/pom.xml" -pl plugins/mooc -am test "-Dmaven.repo.local=$pwd/.local/m2" "-Dqc.buildDir=target-r16-B" "-Dtest=$filter" "-Dsurefire.failIfNoSpecifiedTests=false"
~~~

| 日志 | 定向范围 | 通过 | Maven 秒 |
|---|---|---:|---:|
| Status16.log | 第三周只读首版 | 2/2 | 18.706 |
| Attempt16.log | 上述 filter，含原第二周合成回归 | 6/6 | 39.724 |
| Confirm16.log | 加强开始前复核、本人标记等待及文档拒绝条件后，MoocOwnerListTest#thirdWeekNeedsAnExplicitAttemptAndFreshReceipt,MoocQuestionFragmentsTest#attemptWait* | 2/2 | 20.652 |

三次失败、错误、跳过均为 0。用例有重叠，合计构建测试 79.082 秒。未运行全工程回归。

### 最终指纹

按 `git hash-object --no-filters`，正式源及测试与隔离副本逐文件相同。

~~~text
MoocExercise.java 3e9513a81c4c66014f4cedd64f940d310810d320
MoocBrowser.java b5c521f6ffb8a4d25fae0f46e9033e6f9e3979fa
MoocExercisePaper.java 0846dc0cfe35cb52325a0aa952647f788b08b172
MoocOwnerListTest.java 36048868198d2a1ad884a5d51fcbfa5100dcd856
MoocQuestionFragmentsTest.java 35c2cc1017ba255a44fbabcf27e03a6b8d58e44e
~~~

**停写**　北京时间 20:53:38–21:05:28，共 11 分 50 秒。无专门等待用户时段，已复核开关、基线、范围、UTF-8 和工作树，保留其他修改。
