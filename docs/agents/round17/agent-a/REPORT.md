# 第十七轮 A · 交接

STATUS=READY

2027-01-01 01:07–01:43:35 北京时间。历史图文读取、一次模型映射和断网试填已验。可比标准答案为零，正确率未知。本人作答页只核结构。手写三版与分页、缓存、取消联测已验。现场许可已用完，接手修正和限制见下。STOPPED。

北京时间 2027-01-01 01:07。BASE 724f895，14 项修改摘要、样稿和根目录差异已核。周余 23%。专窗由 A 独占。

01:08:28–01:09:54 本人在场，OWNER=USED。复用第十六轮后独立编译的 ObserveEntryOnce，启动前与结束时专用配置及工作区占用均 0，CLOSE、OBSERVATION_FINISHED 各 1，退出码 0。进入前详情已过期、1/2，说明页同时有声明和计分提示。本人两步点击各 1。真实作答页 10 个题干节点、40 个原生单选全部启用，原生可见 0，隐藏且有可见标签 40，媒体节点 7。未读取题文或答案、未代点、无选项操作和交卷。是否扣次或建立草稿未知，不能据此推定 7 张独立图片或历史卷同序。旧宿主使用其原定一次性标记及退出信号。

01:24:00–01:24:22 历史卷窗口 1/1 USED。本人、课期、目标与标题均通过。详情仍显示有效提交 1/2，不说明是否有草稿。40 项禁用、0 项可编辑。离线后 REVIEW_BLOCKER=1，整卷检查把文档一致性、题干数量、单选总数和加载/分页标记合在一起，原因未定。未产生可交付题面，未调用模型，CLOSE=1，专用占用 0→0。

01:29:43–01:30:15 HISTORY_EXTRA=USED，B 退修版摘要匹配。本人、课期、目标、历史页均通过，有效 1/2。首尾采样均 10 题、40 项禁用、50 字段、6 图，未完成/损坏/分页/字体加载/可见加载均 0。唯一阻断项为全页 aria-busy=true 1 个，可见 0 个，等待 10 秒超时。尚未确定它是否与题组相关。CLOSE=1，专用进程 0，无外发、无写入，MODEL 仍未使用。

A 接手 B17 后修正全页隐藏忙碌标记，MoocReviewDocument SHA256 0C97887ECE9461428B1437D276F255AFCD84ABC68C453499B817A6CEA21984EA。history-03/RunHistory 2/2 通过（16.845s）。01:32:20–01:32:44 HISTORY_FIX=USED，第三周有效提交 1/2。隐藏忙碌标记 1、可见 0、题组相关 0。10 题 40 选项、50 字段、6 图进入离线读取，第二题题干的媒体隔离未通过 REVIEW_CROP_BLOCKED=1。未申请模型请求或写入，CLOSE=1，进程 0。

A 接手的临时白底画布仅处理断网后已加载题内图片，隔离样式后截指定元素并立即移除。history-04/RunHistory 2/2 通过 17.613s（遮挡、透明、禁用状态、错位、不可比较），MoocReviewDocument SHA-256 99432D90E3A88C2B23578020FD90B8BDA8DE87A0F674C5050C88D49F36FD85FA。HISTORY_CANVAS=USED，01:36:46 至 01:37，详情有效提交 1/2，OFFLINE 后 10 题 40 个禁用项、3 道含图 6 图，两遍顺序与图文一致。CLOSE=1，OFFICIAL_CLOSED=1。真实试卷不留档。

MODEL=USED 01:37:24–01:37:27，单次去标识图文请求，图片内容块 6，模型返回完整映射 10/10。仅本机匹配明确标准答案，可比 0、未知 10，正确率不可计算。断网重建图片 6，试填读回 10/10，副本请求 0。计量记录 4582 微元，非供应商结算凭证。退出 0、专用占用 0。未在官网选择选项、保存或交卷。单次调试入口已锁，不构成日常自动化入口。

## 宿主和手写联测

A 在 app/src 实现 HandwritingRenderer，配置解释器与脚本，后台运行，独立工作目录，校验输入摘要、种子、样式、连续文件、PNG 尺寸和 PDF 头。现有 Java 导出不变。C/D/E 的引擎、样式、缓存、排版 4 份 SHA-256 均与报告、隔离副本一致。C 于 01:24 停写后，A 用本线运行目录的副本联调。Windows 下 Java 对已有解释器的 isExecutable 给出假阴性，改为校验常规文件并由进程启动报告权限错误。

原生 render.py 已通过应用宿主，章节缓存下首跑、跨进程复用、改末词 16.03 / 1.12 / 8.61 秒，双栏纸张第二栏明显空白。A 另写 app/src/main/handwriting/layout_render.py，调用 C 的输入校验、样式与环境、已装 Holograph 的原生笔迹和 TeX 排版，再用透明字块、D 的 Cache 及 E 的 parse/paginate 做单栏 3:4 页。此为可选本地组件，未接桌面按钮，未打包第三方依赖。效果与 C 原生两栏不同，C 为默认样式，A/E 同一字库的不同选样。支持已验收合成稿子集，非任意 Markdown。仅运行受信本机预设和专属可写依赖副本，测试稿不含个人数据。输出含本地墨迹缓存，用于合成实验，未验证真实作业及自动清理。

| 版本 | 进程秒 | 块命中 / 新增 | 页数 |
|---|---:|---:|---:|
| C 空字块缓存 | 5.10 | 0 / 19 | 2 |
| C 相同输入 | 1.50 | 19 / 0 | 2 |
| C 末词编辑 | 3.39 | 18 / 1 | 2 |
| C 长稿含插图 | 8.10 | 10 / 50 | 5 |
| A | 4.58 | 0 / 19 | 2 |
| E | 5.26 | 0 / 19 | 2 |

时间含 Java 启动、Python、输出与宿主检查。原生与分块两组共用已准备的 TeX、预设和本机依赖，非全新环境首次安装测速。核对 15 页 PDF 以 192 dpi 逐页还原的像素与 PNG 一致。重跑同图，末词变更仅第 2 页变化。三版像素有别。长稿 470 个汉字、9 式、1 图、60 块，页内无越界重叠，示意图位于第四页。A/C/E 与长稿均查看缩略页，根号、积分、矩阵和分段结构可见，未作逐字 OCR 或用户盲评。

[本机对照页](../../../../target-round17/A/render-01/index.html) · [两页 C](../../../../target-round17/A/render-01/book-C/output/document.pdf) · [五页 C](../../../../target-round17/A/render-01/book-long/output/document.pdf)

## 复核入口

- 运行目录 target-round17/A。JDK 25 的 javac --release 21 -encoding UTF-8。verify-01/RunCases ReviewVisionTest DeepSeekStudyTest 共 11/11，合成离线图片重建 2、试填 10、请求 0。history-04/RunHistory illustratedHistoryKeepsPositionsAndOnlyComparesExplicitKeys historySkipsPicturesAndNeverReadsExistingAnswers 以最终历史源码通过。试验类与网站入口分开，history-04/ReviewOnce 和各次旧现场宿主均已用尽，不重新执行。使用真实输入的部分只记录计数。图文方法 DeepSeekStudy.review 仅供明确授权的单次调试。
- verify-01/RunCases HandwritingRendererTest 2/2，CheckCancel 验证后台进程取消且已生成 PDF 不变，PreviewCheck 本地空白配置断网验证 11 张样图、切换与放大。手写复现使用 verify-01/RenderApp，依次传便携 python.exe、隔离副本的 app/src/main/handwriting/layout_render.py、合成 Markdown、新任务目录、缓存根、C（或 A/E）。指定 QC_HOLOGRAPH_RUNTIME 为独立受信的运行资料副本，包含 source/holograph 与 tex。解释器为第十四轮已有便携环境。对照 C 原生入口时仅替换脚本路径。render-01/check.py 检查页序、像素及边界。无下载、训练、打包或额外模型调用。
- B 原摘要适用于其交付时点。A 根据用户追加许可接手插件的两文件，以下是最终版本。未改 POM、公共接口或索引。未验证实站自动作答、提交、自动保存、回执及答案正确率。后续若需估计正确率，先确认是否有明确标示的官方标准答案，不能用原答卷或分数推导。

~~~text
93F808DD0BA3AED806FB167AFED4F2DF5DABC11306BA7C1025DF49C71AF1B9CD  app/src/main/java/org/quietcampus/app/DeepSeekStudy.java
9FC9DC0DCAEB58658155ADA9E7139FF7160EA0A9FCFBDF0EAA0C7ED6A01A3651  app/src/main/java/org/quietcampus/app/ReviewVision.java
BBCFAED77348B1B5C166682F12749ADEA521B856DAD394D1FBA04926E6F04D8A  app/src/main/java/org/quietcampus/app/HandwritingRenderer.java
E2E9857034E7D2015F716E122B8BAD4D4DB7C4A0A164A75CB46D43B1254AE87E  app/src/test/java/org/quietcampus/app/HandwritingRendererTest.java
3D5D3891FFD2196BF115757E8CE67FA016E2301D06E2613254F25E06C8310C06  app/src/test/java/org/quietcampus/app/ReviewVisionTest.java
21F0397191ED488DD556510395A1F259D8B20438B6F5F19285EE821BF9B2963D  app/src/main/handwriting/layout_render.py
C94369F45CF46526DD5D081B6D095D0B6D9A998CB7F478A7188B0D3B848EF94E  plugins/mooc/src/test/java/org/quietcampus/mooc/MoocQuestionFragmentsTest.java
99432D90E3A88C2B23578020FD90B8BDA8DE87A0F674C5050C88D49F36FD85FA  plugins/mooc/src/main/java/org/quietcampus/mooc/MoocReviewDocument.java
~~~
