# 第十五轮 Astra B 原对话 · 交接

## STARTED · 2026-12-31 19:50:36 北京时间

BASE 783ae87cf46aec12bcc0a55fcaa6b20cf80eb366。开工时本线源码无差异，保留其他改动。仅从已绑定公开课的第二周单元测验核对进度、次数、题面、控件与可归属本次的独立回执。以本轮分段授权为限，未占用专用配置。

## OCCUPIED 1 · 19:53:30 北京时间

A 已确认专用配置释放并移交。首窗依本轮登记仅由已编译的 BoundExerciseCheck --status-only 核对目标详情，无开始、取题、模型、回填或交卷。

## RELEASED 1 · 19:54:03 北京时间

19:53:46.586–19:54:03.325，宿主首窗 1/2，CLOSE=1。本人、唯一课程、指定周、稳定键、详情展开均为 1。已过截止，有效提交 1/2，余 1，出现不计分提示、查看类入口 1，匹配「前往作答」按钮 0。未发现明确计时、自动保存、承诺字样，不能据此排除。最后一次机会命中停止条件，不开考，不取题、不写入。现有提交记录不能归为本次回执。未使用第二窗。

## OCCUPIED 2 · 20:02:02 北京时间

19:54 追加末次许可已核，专用配置与工作区占用 0。A 的 Once 入口 5de58ee6eaeefa136d8c6d7daf2bd485d6e62962。五个主类原始编译文件摘要不同，javap -p -c -s -constants 逐项一致。仅运行本次限时入口，先持久防重，第二周单元测验仅不计分条件，1 元内去标识纯文字，仅完整核对后回填及最多一次交卷，不代签、不重试。

## RELEASED 2 · 20:02:49 北京时间

20:02:18.354–20:02:49.250，主程序 Once 唯一运行，OCCUPANTS=0。重新核准本人、期次、任务、有效提交 1/2，过期不计分及唯一前往作答链接。START_ISSUED=1、START_CLICK=1、NEW_TABS=1。未达 ATTEMPT_ARRIVAL，CLOSE=1、EXERCISE_STOP=1、DECISION=MANUAL。专用配置已释放，SITE 2/2 用尽。没有再次进入，无法确认平台是否计次。

## 可联调版本 V2 · 单项适配

按[正式绑定入口](../../../../plugins/mooc/HANDOFF.md)、[目标详情与历史回执](../../../research/mooc-practice-p0.md)、[只读控件证据](../../../research/mooc-quiz-p0.md)和[上轮清单](../../round14/agent-b/REPORT.md)核对。本人已绑定，采用本机专用配置、浏览器原生首页、登录后官网目录、同一选课记录与精确清单地址。未移用旧目标、历史题序、P0 写入脚本或旧授权。普通同步路径仍仅核对折叠清单。只有显式单项适配可以在联网时展开一个核实名下的目标详情。

- V1 首窗为 A 的 BoundExerciseCheck --status-only，宿主 Git blob a78b517e02ac275f23ffcaf162aa2f3dbcf0902b，配套 MoocBrowser 00049295c963a286237f685401ca473582cff6a2，MoocExercise a05baf9d96cfc284cc7e5e83a0753e224b440f37。MoocConnector 与 MoocAssessmentRows 同 V2。真实诊断在 target-round15/B/Suite-195030/status.log。按钮为 0 不代表没有同名链接，V2 按历史依据同时复核目标条目内的链接及按钮。
- V2 在一条宿主工作线程上使用 MoocExercise.open(context, selected, diagnostics)，始终关闭。只接受已绑定的公开课、唯一同期开课和已保存的完整任务键、正修订、标题、截止及元数据。核对修订、授权有效期并建立一次性防重记录由 A 的 guard 与持久日志负责。begin(guard) 单独控制一次开始，locate 和 read 不开考。开始前必须与本轮核实的有效次数、截止与不计分证据相符。题干和选项别名仅在同次文档内稳定，刷新、变题、换号、出现承诺、图示、非纯文字或不完整控件时拒绝自动继续。仅支持四选一及可核对的完整题数。
- stage 只暂存完整选择，execute 对同一 operation、任务、空参数与允许动作只消费一次。逐次核对原文档、本人、课期、同一份题面、选择顺序和状态，回填及交卷前调用 guard。只读回填状态和保存提示不足以证实云端受理。receipt 重新取得目标条目的平台记录，须核对有效次数变化和唯一可对应本次的成功时刻。其他情况含重启丢失对应证据均为 UNKNOWN，不重交。无法代替本人确认。
- 测试 L1。Windows，JDK 25.0.1 编译 Java 21，Playwright 1.55.0，本机 Chrome，禁下载。git archive 导出 BASE 的各 POM、domain/src、plugin-api/src、plugins/mooc/src 和 examples/campus-extension/src/main，input.tar SHA-256 为 BFD1150E6510D8B71C63A3F0E5117F398D6490BB8B69073BF39C1C5704590322。覆盖下列六个本线源码，在隔离目录设置 TEMP 和 TMP。Preflight.log 编译通过 2.815 秒。ExerciseFirst.log 2 项通过 25.908 秒。ExerciseV2.log 最终 3/3 通过，零失败、错误、跳过，Maven 36.708 秒。测试复用断网清单，验证一次显式开始、冷启动定位为空、缺答案不回填、一次勾选读回、防重及旧记录为 UNKNOWN、错周与歧义条件拒绝、后台游标续读。仅合成控件，无实站结论。

~~~powershell
$run = 'target-round15/B/Suite-195030'
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
& ./mvnw.cmd -o -f "$run/pom.xml" -pl plugins/mooc -am test "-Dmaven.repo.local=$pwd/.local/m2" "-Dqc.buildDir=target-r15-B" "-Dtest=MoocOwnerListTest#exercise*+backgroundRefreshReusesTheImportedCursorAndSkipsContent" "-Dsurefire.failIfNoSpecifiedTests=false"
~~~

交给 A 的 V2 源码指纹，Git hash-object --no-filters，位于 plugins/mooc/src 的 org.quietcampus.mooc 包，末项为测试。

~~~text
MoocConnector.java da85472a6f0481a015530c50327dce1935f1b664
MoocBrowser.java 42a3ced5e927be02539bbef809b4181fc2252afc
MoocAssessmentRows.java 6834abd0b1882f6cbecc5420cee6f3e18e6818e8
MoocExercise.java 27becc154cd0121fe5e3f4895b97a98b966daf51
MoocExercisePaper.java 808bc5be02c9b39a14135ba2417b0c2a7068d5cb
MoocOwnerListTest.java 10847bd50a9f212c8074e7ced2349bec8375e6f1
~~~

## PARTIAL · 实站第二周单元测验

本次只针对该项，真实路径的计数来自插件与正式宿主共用的 target-round15/B/Suite-195030/integrated.log。开考前由 A 的主程序核对有效期、当前键与版本，登记防重。同一工作区不能凭旧许可再试。

| 阶段 | 实站结果 | 已知边界 |
|---|---|---|
| 本人、课期、进度 | PASS | 绑定源唯一、本人同开课、稳定键及目标均匹配，展开第二周测验。有效提交 1/2，余 1，已过截止，出现不计分提示，查看类入口 1。没有打开旧答卷。没有明确计时、自动保存或承诺提示，未确认有无计时或保存。 |
| 开始 | 已点击 1 次，平台是否扣次 UNKNOWN | 仅在 19:54 追加末次授权后，重核同一条目及同一条件。入口 1，新标签页 1。无法确认新尝试是否建立。不得再开考。 |
| 题面与映射 | BLOCKED | 进入新页就绪检查前后停止，未产生 ATTEMPT_ARRIVAL。可核对的成功节点止于 NEW_TABS=1，随后关闭。总题数和可映射数均未知，取到题面 0。该版本没有进一步的失败分类，不推断页面超时、验证码、题型或扣次。 |
| 模型 | NOT_TESTED | 未达到模型节点，外发 0 次，新增费用 0 元。 |
| 回填、读回、自动保存 | NOT_TESTED | 真实控件变更 0，读回 0，自动保存无证据。 |
| 交卷、独立回执 | NOT_TESTED | 交卷 0 次，未查本次回执。旧记录不归本次。应用返回 MANUAL。 |

**事后窄范围修正**。新增标签来源、等待开始、超时、空白、关闭、同源、账号和驱动停止阶段。超时时仅在同课来源、本人和目标标题可复核的页面计数题干、单选、复选和内嵌框架，不读题干正文，不二次导航。将断网用例改为与实站一致的新增标签模式，仍验证尝试只开始一次、填写读回与不重交、旧记录不得确认。ExerciseTab.log 选 MoocOwnerListTest#exerciseIsExplicitAndDoesNotTurnOldHistoryIntoAReceipt 单项复测通过，0 跳过，Maven 25.803 秒。未在真实站点复测，不改写实站结论。

**最终指纹**。V2 后只改下列两项，其余四项与 V2 一致。

~~~text
MoocExercise.java 9f2897af729ca8635ce3426a3615c09fb7561add
MoocOwnerListTest.java 6739cb0b78762a04d004f1b3eb8e93494bd3105d
~~~

**保留项**。现场已关闭，SITE=USED 2/2。本人如需确认是否消耗末次机会，只需核对原平台第二周该测验的提交记录及剩余次数，避免启动新尝试。后续技术排查只适合在单独获准的已有页面上做无操作结构核对。禁止因本轮缺少证据重开、重做或清除防重记录。

**停写**。北京时间 19:50:36–20:04:59，共 14 分 23 秒。两次实站运行分别约 16.74 秒和 30.90 秒。无专门等待用户时段，准备、开发、构建和联调有重合，例行测试投入约 2 分半，未做全仓重测。开关、基线、git status --short、git diff --check HEAD -- 本线范围、UTF-8、新增文件隐私及隔离副本摘要已复核。新文件 MoocExercise.java、MoocExercisePaper.java，其余四个源码为修改。保留他线变更，未暂存、提交、推送或改动公共接口。

## COUNT_ONLY · OCCUPIED · 20:06:29 北京时间

20:05 新许可仅一次，最多三分钟。已核对占用 0、首窗绑定检查宿主和 V1 源码指纹，单独在 Count-2006 重编译 V1，核对入口无开考、模型或提交调用。仅 --status-only。

## COUNT_ONLY · RELEASED · 20:07:02 北京时间

20:06:48.268–20:07:02.169 约 13.90 秒。专用窗口已关闭，COUNT_ONLY 1/1 耗尽。只读证据在 target-round15/B/Count-2006/observed.log，与首窗匿名计数逐项一致。本人、同课同期、唯一第二周测验与原键均核实。有效提交仍为 **1/2，剩余 1 次**。截止已过，有不计分提示及查看类入口 1。相较开始前，平台列表未显示新增有效提交或扣减剩余次数。该结果不证明平台未创建尝试、没有草稿或仍可再次作答。仅展开目标详情，未点击前往作答，未进试卷，未查旧答卷，无题面、模型、回填、交卷或平台写入。原答题授权不恢复。补充任务 20:07:13 停写，仅追加本报告，正式源码指纹不变。
