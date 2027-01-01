# 合作接口与文件归属

[开关](README.md) · [基线](BASELINE.md) · [验收](ACCEPTANCE.md)

## 兼容约定

沿用 BASE 现有签名、异常、调用顺序和数据约定。无需等他线交接口，不预建通用框架。跨线改签名须先交兼容方案给 A，未协调前在自己包内适配。不得调整旧的操作号、持久化键、预算账本、授权含义、正式配置或数据结构。

1. A 保持 `WorkspaceView → WorkspaceCourses → PersonalHost → LiveCoursePort → MoocTrace.runner → LiveMoocExercise → MoocDelegation`。保留 `Permit`、`Decision`、`Result`、`Session`、`Open` 和 `checkpoint` 调用语义。UI 不做阻塞 I/O。日志仅固定事件、有限计数与耗时，保留原事件名和停止阶段。B 新增事件先列清单，由 A 同步白名单。
2. B 提供 `MoocExercise` 既有公开入口和重载。`lookup` 只读，`openGraded` 首次，`openSupervised` 有头交接，`openGradedRecovery` / `openGradedRecoveryDryRun` 恢复与停交，`openRetake` 第二次，`resumeRetake` 无头续草稿。停交仍可能自动保存。保持原线程、`begin`、`currentQuestions`、`questionScreenshots`、`stageSelections(UUID,List<Set<Integer>>,Runnable)`、`execute`、`receipt` 和 `close`。只查回执不进卷。`SpocReceipt.Record.confirms(previous,limit,sent,now)` 使用当次记录的次数、时间和有效归属。
3. B 定义的 `MoocReview.Question(index,prompt,choices,kind)`、`Part` 与历史三参构造不变。C 的 `MoocQuestionLayout.render(Playwright,List<Question>)` 每题一张 PNG，顺序对应原题。`DeepSeekStudy.forReasoning().graded(questions,screenshots[,badQuestion])` 保留请求预览、延迟执行和现有额度。题文只在图内，规则文字独立，不能加入原选择、分数或身份。`ReviewVision.decode` 保留历史和动态入口。
4. 内部题号、选项从 0 开始，模型题号从 Q1 开始。混排样例按 SINGLE 三项、MULTIPLE 四项、SINGLE 五项排列。模型 `{"Q1":"B","Q2":"AC","Q3":"E"}` → C 返回 `{0:"B",1:"AC",2:"E"}` → A 交 B `[{1},{0,2},{4}]`。完整校验后才可写，按集合读回。历史卷专用限制不推广到普通卷。
5. E 保持 `WorkspaceStudy.handwriting()`、`StudyHandwritingAdapter.configured()` 返回可选能力。`StudyHandwriting.start(title,body,folder,style,seed,timeout)` 返回可取消的 Job，`done()` 产出 pages、pdf、manifest。`HandwritingRenderer.render(input,job,cache,style,seed,timeout)` 保持兼容。A/C/E 样式、默认 C、旧 PNG/PDF 和练习入口不变。A 负责 PersonalHost 接线。
6. D 以报告和专属测试为交付接口。发现项用 D26-序号，给出文件、方法、触发条件、防止的后果、真实或离线依据、误拦风险、建议、责任线、复验方法和处置状态。原有必要保护不得因缺少一次现场样本被删除。

## 单写者

下列名称均指对应模块内的 Java 文件。允许同包新增窄职责协作者及其测试，名称按下表前缀归属，不批量格式化无关文件。

| 线 | 独占写入范围 |
|---|---|
| A | app 的 PersonalHost、PersonalTimeline、WorkspaceApplication、LiveMoocExercise、MoocDelegation、MoocTrace、MoocDelegationTest、CourseConnectorHostTest，desktop 的 WorkspaceView、WorkspaceCourses，新增 ExerciseHost*。管理总文档、app/HANDOFF.md 和本轮集成 |
| B | plugins/mooc 的 MoocExercise、MoocExercisePaper、MoocBrowser、MoocReviewDocument、SpocReceipt、MoocOwnerListTest、MoocQuestionFragmentsTest、插件 HANDOFF，新增 MoocAttempt* 或 MoocSubmission*。MoocReview 数据契约只读 |
| C | plugins/mooc 的 MoocQuestionLayout、MoocQuestionLayoutTest，app 的 DeepSeekStudy、ReviewVision 及各自 Test，新增 MoocLayout*、StudyVision*。不改 A 的模型接线、B 的网页读取或预算层 |
| D | 生产代码只读。专属新增测试限 app 与 plugins/mooc 对应测试包的 *Boundary26Test.java。报告和 AUDIT.md 写在 agent-d。仅由对应文件责任人消除重复逻辑 |
| E | app 的 HandwritingRenderer、StudyHandwritingAdapter 及各自 Test，desktop 的 StudyHandwritingPane，新增 HandwritingExport* 及其测试。桌面契约、第三方脚本和其他导出器只读 |

domain、core、plugin-api、存储层、POM、构建脚本不变。各线仅另写本线 agent-x/REPORT.md 与独立 `target-round26/X/run-NNN/`。A 独占修改开关。任何未列文件有必要改动时先记在报告，不覆盖他人文件。

## 可直接接续的交付

在 BASE 导出的隔离副本叠加本线白名单文件，构建、临时配置和样张仅落本线新目录。共享工作树只放正式源码、测试和报告。不要在共享根编译。仅使用既有离线缓存，禁止静默下载。每批交付在本线目录留不可再改的源码副本和相对路径 SHA-256 清单，列出新增及删除文件、外部输入、命令、结果、耗时。A 按清单从冻结副本联测，禁止直接复制其他线正在写的工作树。退修另发新批次并说明差异。
