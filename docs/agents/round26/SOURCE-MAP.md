# 第 26 轮源码导读

从「来源 → 课程与课堂」选一个测验看起。先看查分如何改变按钮，再看点击授权后如何进入后台。读完一次提交，再倒过来找为什么重启后不会重发。全项目模块背景见[架构说明](../../architecture/p1.md)，本轮的取舍见[审计处置](DECISIONS.md)。

## 1. 查分结束后，为什么会出现不同的按钮

| 入口 | 读什么 |
|---|---|
| [WorkspaceView](../../../desktop/src/main/java/org/quietcampus/desktop/WorkspaceView.java) | 搜索 `requestSpoc`、`requestRetake` 和 `showExerciseUpdate`。收件箱没变化时，操作事件变化也会触发重绘。界面只取缓存 |
| [WorkspaceCourses](../../../desktop/src/main/java/org/quietcampus/desktop/WorkspaceCourses.java) | `ExerciseAction` 是查分、人工确认、第二次、续答或首次处理。`Exercise` 是状态。`ExerciseUpdate` 用请求号把进行中与终态配成一对 |
| [PersonalHost.CourseActions](../../../app/src/main/java/org/quietcampus/app/PersonalHost.java) | `queueExercise` 在工作线程核对来源、任务版本、当前状态和权限。只把需要浏览器的部分交给后台。返回 true 表示已排队 |
| [ExerciseHostRows](../../../app/src/main/java/org/quietcampus/app/ExerciseHostRows.java) | `running` 同时更新行和事件。`finished` 只用本次查到的证据给出二次作答或人工确认入口。查分失败能保留旧状态，但旧资格随之消失。`request` 只在运行中返回请求号 |
| [SpocPairing](../../../app/src/main/java/org/quietcampus/app/SpocPairing.java) | 把已核验的列表地址与当前绑定关联。重开可复用地址，不能拿地址本身证明身份 |

读代码时要区分**本次操作的结果**和**下一次可做的事**。例如预检失败时事件报告失败，若未建立操作记录，行仍可重新授权。查到 1/2 说明平台上有过一次有效提交。是否可继续原草稿还要看本地有没有派发检查点和认领记录。

## 2. 从授权走到回执

1. [LiveCoursePort](../../../app/src/main/java/org/quietcampus/app/LiveCoursePort.java) 连接课程服务。[MoocTrace](../../../app/src/main/java/org/quietcampus/app/MoocTrace.java) 只写固定事件、有限计数及经过时间。[LiveMoocExercise](../../../app/src/main/java/org/quietcampus/app/LiveMoocExercise.java) 按授权选择首次、第二次、本人接续或草稿续答入口。只查成绩走 `verifyList`。
2. [MoocDelegation.run](../../../app/src/main/java/org/quietcampus/app/MoocDelegation.java) 组织授权检查、打开、定位、解题、执行与核验。[ExerciseHostJournal](../../../app/src/main/java/org/quietcampus/app/ExerciseHostJournal.java) 决定哪个操作可以预留、哪份草稿可认领和哪条回执能改变结果。两者沿用原操作号与持久化键。关键顺序是先只读核人核课，再预留，最后才可开始。
3. [MoocExercise](../../../plugins/mooc/src/main/java/org/quietcampus/mooc/MoocExercise.java) 保存当前浏览器会话，负责进入题面、逐项比对、填选、等待与复读。[MoocBrowser](../../../plugins/mooc/src/main/java/org/quietcampus/mooc/MoocBrowser.java) 管配置占用和释放。读回勾选只能说明当前页显示了什么。
4. [MoocAttemptRecords](../../../plugins/mooc/src/main/java/org/quietcampus/mooc/MoocAttemptRecords.java) 记住进卷前那条记录，提交前再查一次。即使次数相同，原行发生变化也会停止。[MoocSubmission](../../../plugins/mooc/src/main/java/org/quietcampus/mooc/MoocSubmission.java) 管提交控件、写检查点、单次点击及确认。检查点在点击前写入，两者均不能证明平台已收卷。
5. [SpocReceipt.Record.confirms](../../../plugins/mooc/src/main/java/org/quietcampus/mooc/SpocReceipt.java) 复核次数、上限与逐次时间。第二次低于第一次时，用第二行得分。独立记录缺失时保留待核对状态。[PersonalTimeline](../../../app/src/main/java/org/quietcampus/app/PersonalTimeline.java) 只完成与原关联版本相同的任务。重启时先读本地结果，用户后续手改的状态不能被旧回执覆盖。

### 如何定位中断

| 证据 | 可得出的结论 |
|---|---|
| OPENING 或 PAPER，但没有 FILLING | 只知道已登记或到过题面，不能推断官网扣次 |
| FILLING 且无派发检查点 | 可能自动保存过。满足同一操作、未认领、重新查实 1/2 和新授权等条件时，原二次草稿可认领一次 |
| CHECKPOINT_SAVED 之后没有可匹配回执 | 只查结果。禁止据此补交 |
| 新记录匹配并完成本地记账 | 允许报告完成。只查记录不会重新解题 |

## 3. 从整题图片到填选

题面经 [MoocReviewDocument](../../../plugins/mooc/src/main/java/org/quietcampus/mooc/MoocReviewDocument.java) 映射到题干与选项。每题由 [MoocQuestionLayout](../../../plugins/mooc/src/main/java/org/quietcampus/mooc/MoocQuestionLayout.java) 调用 [MoocLayoutDocument](../../../plugins/mooc/src/main/java/org/quietcampus/mooc/MoocLayoutDocument.java) 准备图文、[MoocLayoutRenderer](../../../plugins/mooc/src/main/java/org/quietcampus/mooc/MoocLayoutRenderer.java) 在断网页面重排、[MoocLayoutOutput](../../../plugins/mooc/src/main/java/org/quietcampus/mooc/MoocLayoutOutput.java) 核图。单题图片含完整题干和选项。模型收到每题一张重排图，解题规则独立，不附辅助题文、旧勾选或分数。

[DeepSeekStudy.graded](../../../app/src/main/java/org/quietcampus/app/DeepSeekStudy.java) 延迟发起请求。[ReviewVision](../../../app/src/main/java/org/quietcampus/app/ReviewVision.java) 负责请求内容，[StudyVision](../../../app/src/main/java/org/quietcampus/app/StudyVision.java) 用同一组字段校验返回。混排样例中模型给 Q1、Q2、Q3 返回 B、AC、E，解码后的内部键是 0、1、2，`LiveMoocExercise.selections` 把答案转成 {1}、{0,2}、{4}。已有勾选冲突时不覆盖。

## 4. 练习工作区的手写导出

从「作业与小测」打开 [StudyHandwritingPane](../../../desktop/src/main/java/org/quietcampus/desktop/StudyHandwritingPane.java)。[StudyHandwritingAdapter](../../../app/src/main/java/org/quietcampus/app/StudyHandwritingAdapter.java) 发现本机能力并管理任务，[HandwritingExportRequest](../../../app/src/main/java/org/quietcampus/app/HandwritingExportRequest.java) 检查稿件。[HandwritingRenderer](../../../app/src/main/java/org/quietcampus/app/HandwritingRenderer.java) 启动本机程序并管理超时、取消和子进程，退出后释放暂存输入。[HandwritingExportArtifacts](../../../app/src/main/java/org/quietcampus/app/HandwritingExportArtifacts.java) 核对输入摘要、页码与文件。缺少配置时保留原导出。

## 5. 将来接主观作业的边界

可以复用任务身份、授权时效、防重、阶段日志与本地任务版本核对。需要另行确定富文本和附件的读取范围、草稿版本与上传成功证据、重复提交限制、平台受理凭据和批改状态。作业已收与成绩已出是两个事件。现有选择题的选项集合、两次尝试、成绩行时间窗都不能直接套用。本轮未添加作业自动化入口。
