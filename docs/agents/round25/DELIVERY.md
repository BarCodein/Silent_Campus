# 第 25 轮接口与写入边界

[状态与许可](README.md) · [验收](ACCEPTANCE.md)。以下是开工后的接口约定，准备期没有新增 Java 实现。保留现有生产入口与历史读卷语义。Java 21、UTF-8，公共 domain、core、plugin-api、数据库结构、POM 和构建脚本保持原样。

## A / B / C 共用一份试卷

1. **B 提供结构。** 沿用 `MoocExercise.currentQuestions() → List<MoocReview.Question>`。Question 保留 index、prompt、choices，追加 `QuizInput.Kind kind`，仅使用已有 SINGLE、MULTIPLE。三参构造保留并默认为 SINGLE。题序从 0 连续，选项按页面可见顺序，内部索引从 0 起。N 取当前完整卷的实际题数。控件和可见题型要能对应，不能把承诺框当多选。选项标签按各题实际数量生成，首验覆盖 A–D。未支持的题型、缺项或分页未齐时明确指出，禁止只截前十题或跳题。历史 Batch 及旧工具保留原契约。
2. **C 提供图片。** 保持 `MoocQuestionLayout.render(Playwright, List<Question>) → List<Part>`。每题一张 PNG，图内可辨 Q1…QN、单/多选、题干、题图和逐项字母。输出和输入逐项同序，不附题文，不带原勾选和成绩。B 继续经 `questionScreenshots(questions)` 调用，C 不操作真实页面。B 先在本线报告发布结构源码和摘要，C 在独立副本引入。若接口未到，先在副本用三参数据或兼容桩，不把桩交入正式工程。
3. **A 负责模型。** `DeepSeekStudy.forReasoning().graded(questions, screenshots)` 仍返回 `Request<Map<Integer,String>>`。保留整题图、深度思考和既有预算。提示只包含规则、题数与输出约定，题文仅在图内。按本次结构解码，例如 `{"Q1":"B","Q2":"AC"}`，内部为 `{0:"B",1:"AC"}`。单选只能一项，多选按集合处理，字母无重复且在本题可选范围内。漏题、重复键、越界或题型冲突均在写入前定位。保持旧历史卷解码器可用。
4. **B 提供回填。** 加 `MoocExercise.stageSelections(UUID operation, List<Set<Integer>> selections, Runnable guard)`，保持 `stageVisual(UUID,List<Integer>,Runnable)` 为单选兼容入口。示例对应 `[{1},{0,2}]`。校验题序、题型、选项和题面映射后再写，逐项读回按集合比较。只对本次明确授权的控件操作，不把已有选择当成此次回填。A、B 共用原检查点、提交和回执路径。诊断停交仍可能自动保存。
5. **A 管理流程。** `WorkspaceView → PersonalHost → LiveMoocExercise.runner → MoocDelegation`。新任务按已绑定来源、课期、稳定键和版本核准。取消试点的周次白名单时保留旧周次历史与旧操作身份，不能靠标题猜任务或自动重开。可重新授权与只查回执分开处理。固定十张图的说明同步改成准确描述。B 核对归属、次数、分钟和分数，A 核对原操作记录并处理本地完成与通知。

## E 与 A 的桌面接口

E 在 desktop 定义 `StudyHandwriting` 和 `WorkspaceStudy.handwriting()`，后者为默认返回 `Optional.empty()` 的兼容方法。`StudyHandwriting` 包含 `Style { A, C, E }`、`Export(List<Path> pages, Path pdf, Path manifest)`、`boolean available()` 和 `Job start(String title, String body, Path folder, Style style, long seed, Duration timeout)`。`Job.done()` 返回 `CompletionStage<Export>`，`cancel()` 传递至渲染任务。E 在 app 提供 `StudyHandwritingAdapter.configured() → Optional<StudyHandwriting>`，只从受信的本机部署配置取得运行环境，调用现有 `HandwritingRenderer.render`。应用不向桌面暴露脚本和解释器路径。

A 唯一修改 `PersonalHost.study()`，在已有练习工作区的匿名实现中接入 E 的可选能力。E 先交接口和适配器，再用本线临时宿主跑桌面。A 最后核对真实应用的练习入口。保持正式个人工作区现有产品边界，旧手写风格复选框和 PNG/PDF 导出继续可用。只传草稿标题与正文，真实作业、账号、题面和提交均不在此链路。

## 谁可以写哪些文件

| 线 | 正式写入范围 | 交付 |
|---|---|---|
| A | app 的 WorkspaceApplication、PersonalHost、PersonalTimeline、LiveMoocExercise、MoocDelegation、DeepSeekStudy、ReviewVision 和相关宿主测试，desktop 的 WorkspaceView、WorkspaceCourses，应用交接与总文档 | 合并各接口、现场与验收报告 |
| B | plugins/mooc 中题面、任务识别、控件、验证、回执的相关实现和测试、插件 HANDOFF。排除 C 文件 | 最先交 Question、stageSelections 兼容接口，再交执行版本和变化清单 |
| C | plugins/mooc 的 MoocQuestionLayout.java、专属 MoocQuestionLayoutTest.java。其他试验代码仅在本线隔离目录 | 布局实现、compare.md、合成样张与分段指标 |
| D | 不写正式源码，只读固定版本已有资料 | assignment.md 含逐步证据、附件处理、写入风险、可复用性与最小验证建议 |
| E | desktop 的 WorkspaceStudy、StudyPaperPane、StudyWindow、新 StudyHandwriting 和专属 UI 组件，app 新 StudyHandwritingAdapter 及专属测试 | 接口和适配器首交、桌面入口、合成样张及操作说明 |

各线只写本行、`docs/agents/round25/agent-x/REPORT.md` 与本线新 `target-round25/X/run-NNN/`。A 管理开关和集成，不覆盖其他线正在修改的源码。独立构建在 BASE 副本内按需引入冻结文件，报告每个外部输入版本。若接口需变动先在报告写影响与最小替代并通知 A，继续不依赖该接口的任务。共享分支不切换，不暂存、提交、推送或清理他人产物。
