# 第十七轮 B · 交接

STARTED · 2027-01-01 01:07:43 北京时间。基线 724f8951660f157541f6ceb29a8031965b17aba3 加 BASELINE.md 本线 7 个文件，已核对 SHA-256。仅离线适配第三周历史查看，交给 A 从已绑定入口按原序读取 10 题和 40 项，在独立本地比较标准答案。

READY_API · 01:08:43 北京时间。plugins/mooc/src/main/java/org/quietcampus/mooc/MoocReview.java 首版 SHA-256 4F26F1969B040265128949F8F932E72C93F979586C018D736C642E6B92329DF9。JDK 25 javac --release 21 通过，副本 target-round17/B/Review-0107/api。四类均直接嵌套，compare 要求完整 0–9 到 A–D。read 此版固定拒绝，仅供接口编译。

## READY · 历史读取离线版

**交付**　用户从已绑定的近代物理第三周单元测试进入。A 在宿主一次调用 `MoocReview.read(context, selected, diagnostics)`，只打开历史「查看」。复用已有账号、课期、唯一条目、标题和禁用控件核验，在本窗口断网并拦截请求后读取同一文档两遍，按原序逐项比较。返回前已退出会话。用 try-with-resources 关闭 Batch，释放所持题目引用并清零本地答案键。原有 `reviewThirdWeek`、`observeThirdWeekEntry` 和执行入口保留，观察和写入路径均不调用新适配。

**最终 SHA-256**　主源位于 `plugins/mooc/src/main/java/org/quietcampus/mooc/`，测试位于同模块 `src/test/java/org/quietcampus/mooc/`。新增前两项，后两项在 [工作区基线](../BASELINE.md) 上增量修改。此版替代 READY_API 编译副本。

~~~text
MoocReview.java 04BAB4CBEF3C137B2B98C4ACA5011454A4129864B7F05196658D000956B376BE
MoocReviewDocument.java A38763B86899C1258C9844FC96D42331615108880F48CBC92F7929D764EB3ED6
MoocExercise.java 98531C5E50150B39FE7D82F51229AD9ADB55AC20948374345ECEDFCC1D049C75
MoocQuestionFragmentsTest.java E410DB0FC0DA51647612A87D8C6DF293F98676510C20E8C94086CE1CE0E1626F
~~~

**图文与比较**　仅遍历每题已核对的题干及四个选项的富文本，按 DOM 顺序交错文字、上下标和图像。普通图片、Canvas 复用已加载像素重新编码 PNG，不传源文件或地址。跨域像素受限或 SVG 只允许截取单个可见媒体元素，发现越界或其他元素重叠即停。可疑提示、残缺媒体、重复项、控件可编辑、两读错位均拒绝返回整卷。只在题组内匹配明确标示的标准答案或正确答案字母，不从旧勾选、颜色或解析推断。冲突、无法识别及两读不一致的键排除。仅接受完整题号 0–9 的 A–D 映射，返回可比与正确数量。无可比项时正确率未知。

**诊断**　REVIEW_QUESTIONS、CHOICES、ILLUSTRATED、PNG 分别计题、选项、含图题和实际图片，MATCHED 为两读相同题数，STABLE 表示最终复核通过。REVIEW_BLOCKER 的 1–6 分别代表全局构成、题选关联、文字与格式、媒体归属、缺图和其他结构异常。REVIEW_FAILED_ROW 或 REVIEW_CHANGED_ROW 从 0 起，字段 0 代表题干，1–4 代表选项。

### 测试 L1 · 合成断网

Windows，PowerShell 7.7.0，JDK 25.0.1，release 21，Playwright 1.55.0，本机无头 Chrome，临时离线上下文。隔离目录 `target-round17/B/Review-0107`。HEAD 的 POM、domain/src、plugin-api/src 及 examples/campus-extension/src/main 归档 input.tar 的 SHA-256 为 `A58D82971656BFD88D95281D6F72CBDC94ECEA6F6B830912BA5A3D4C050881BE`。插件源码复制工作树含原有未跟踪历史卷工具，不用单独的 HEAD 还原。以下命令在仓库根目录针对已交副本执行。

~~~powershell
$run='target-round17/B/Review-0107'
$env:JAVA_HOME='C:/Program Files/Java/jdk-25'
$env:TEMP=(Resolve-Path $run).Path
$env:HOME=$env:TEMP
$env:TMP=$env:TEMP
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD='1'
& ./mvnw.cmd -o -f "$run/pom.xml" -pl plugins/mooc -am test "-Dmaven.repo.local=$pwd/.local/m2" "-Dqc.buildDir=target-r17-B" "-Dtest=MoocQuestionFragmentsTest#illustratedHistory*+historySkips*" "-Dsurefire.failIfNoSpecifiedTests=false"
~~~

- Review1.log 首验 2/2，通过，25.640 秒。Review2.log 收紧答案歧义、保持旧禁用控件条件并加入选项移动反例后复验同两项 2/2，通过，15.592 秒。均无失败、错误或跳过。构建共 41.232 秒，含编写及核对的测试投入约 80 秒。没有跑全仓。
- 新样例合成 10 题、40 项、含图 3 题共 3 图，图片、SVG 和 Canvas 各一。两读相同，缺图和错位 0，副本请求 0。合成明确可比 2 项、正确 1 项，冲突及缺失排除。读取原勾选即抛错的保护通过。另行移动含图选项、移除图片、混入旧答案均被拒绝。旧纯文字历史回放及其无网试填仍通过。
- 现场与应用接入由 A 独占。B 未接触专用配置、真实图文、个人材料和模型，未取实站题、回填或提交，资源已释放。实际含图数、跨域图可截取性、标准答案可比数、宿主模型和读回结果均未由 B 实站验证。不能把合成分数当作实站成绩。既有七道纯文字成功记录见[插件交接](../../../../plugins/mooc/HANDOFF.md)。
- 已核对工作区及隔离副本指纹、UTF-8 和差异。仅修改所列文件及本报告，保留其余改动，未暂存或提交。主对话首次联调通知审批超时，重试成功。无等待用户时段。

STOPPED · 01:23:41 北京时间。总历时 15 分 58 秒，含联调通知审批超时。

## REOPENED · 01:25:08 北京时间

A 的首窗已释放。历史页 40 个禁用项、0 个可编辑项，断网后 REVIEW_BLOCKER=1。未证明题干数已齐或具体原因。B 只做离线退修，保留首版及失败记录。

### READY · 退修版离线交付

**首个失败点**　前次成功的纯文字入口与本次均用 `.j-title .j-richTxt,.j-title.j-richTxt` 和原生单选选择器。历史成功只证明当时的 10 题和 40 项。首版等待条件只确认 40 个禁用控件与文档加载状态，整卷报错还可能来自文档变化、原生单选总数、题干数量、分页或忙碌标记。缺图发生在其后，不能据此判定此前错误源于图片。未重开或重试实站。

**改动**　原查看和本人观察接口保留。图文入口在归属核对后固定同一文档句柄，只观察结构及加载状态。不读题文、不滚动、不触发取图。题干 10、禁用单选 40、题干和选项字段合计 50，图片与字体就绪，无分页、忙碌标记或可见加载提示，节点和数量稳定 350 毫秒，才复核归属并断网。10 秒内不满足即停。原有隐藏分页和 aria-busy 标记仍阻断。REVIEW_PRE、READY、TIME、READ、REPEAT 各记录 DOC、TITLES、RADIOS、DISABLED、PAGER、BUSY、LOADING 及可见量、媒体、公式、图片待载和损坏计数。复读错误只留计数、类别、行和字段位置。透明媒体白底，跨域或 SVG 仅截元素，检查可视范围、重叠和遮挡。文字上下标及已加载的公式图片保留原位。未知公式排版仍拒绝。

**测试 L1**　复用首版归档和本轮工作树新建 `target-round17/B/Refine-0125`，上文复现命令只替换运行目录。Stable.log 同两项 2/2 通过，失败、错误、跳过均为 0，Maven 20.953 秒。新增合成过渡状态为 40 个禁用项、9 个题干、隐藏分页和可见忙碌标记，复现同一失败码并分别记录各计数。恢复 10 题 40 项及 3 个媒体后在同一文档两读一致，透明像素白底检查通过，网络请求 0。真实跨域遮挡、题内公式类型和实际阻塞条件未验。B 不占窗，未用账号、模型或平台写入。退修版源码与隔离副本 SHA-256 如下，MoocReview 接口文件未变。

~~~text
MoocReview.java 04BAB4CBEF3C137B2B98C4ACA5011454A4129864B7F05196658D000956B376BE
MoocReviewDocument.java 334D85F5BA2FD9B78F764B3F7141547997ECE2D8E0910CBBA4FF16F32CB855D9
MoocExercise.java CD57B698CAB6F46DA2B60E873ECD02F72FCD6784EED5BD6FF95581A7AC92AACD
MoocQuestionFragmentsTest.java 58F8EF2439B3912CE8F18F07603EC912EDCA856D636FD693D26011A52CFE37A9
~~~

STOPPED · 01:29:07 北京时间。退修 3 分 59 秒。复查差异、工作树和 UTF-8，未改动其他线，无资源待释放。
