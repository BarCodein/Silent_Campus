# 第 26 轮准备基线

[本轮状态](README.md) · [验收标准](ACCEPTANCE.md)

- HEAD 与 [第 25 轮](../round25/README.md)归档提交一致。此前已存在 AGENTS.md 的开发原则调整、未跟踪的 docs/architecture/source-guide.md 与人类日志.txt。保留现有修改，不打开个人日志，不覆盖原导读。准备只改 AGENTS.md 的当前阶段、任务索引和本轮文档。
- 准备前 AGENTS.md 的 SHA-256 为 `FC0DB06B9F60BCD64E0E5CEBC67F1E77750B03D1DE8E0755352F128FBAED360A`。原源码导读为 `46507DF8B75338E22DF7293EA5BAD222D1FC7C81718AB6606E80DDF7FFA63205`。新版导读由 A 另写本轮 SOURCE-MAP.md。
- [正式应用交接](../../../app/HANDOFF.md)记录第四周第二次无头续答。本人在正式入口授权，原草稿九题有勾选，十张整题图请求一次，复用九题，仅补一题，五次全卷核对，交卷检查点、提交和确认各一次，SPOC 有效提交从 1/2 到 2/2，本地完成。耗时 110.267 秒。只用这些脱敏事实作对照，不重新读取日志、库或题目。旧中断根因未知，页面刷新后少一道草稿的现象不等于交卷失败。
- [上轮验收](../round25/agent-a/REPORT.md)及[插件交接](../../../plugins/mooc/HANDOFF.md)已有混排、图片和手写证据。新卷首次无头闭环、真实多选、本人工作区重启后的该条记录均未实测。离线通过不能改变这些结论。上轮后续定向 21 项覆盖宿主、插件与防重，不等于全量通过。

## 结构对比起点

按本轮 BASE 文件物理行数统计，含注释和空行，仅用于定位。拆文件后同时报告新旧职责、总规模、调用方向和删除的重复判断，不能以移动行数代替改进。

| 线 | 源文件和行数 |
|---|---|
| A | PersonalHost 1075，WorkspaceView 1330，MoocDelegation 603，LiveMoocExercise 278 |
| B | MoocExercise 1535，MoocBrowser 1382，MoocExercisePaper 548，SpocReceipt 189 |
| C | MoocQuestionLayout 366，DeepSeekStudy 261，ReviewVision 174 |
| E | StudyHandwritingAdapter 255，HandwritingRenderer 137 |

技术栈沿用 [架构](../../architecture/p1.md)与当前 POM。JDK 25 编译 Java 21，Maven 离线，正式网页能力需 course-web。先复用现有测试，新增只覆盖缺口。
