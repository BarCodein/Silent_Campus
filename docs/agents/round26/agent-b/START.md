# Astra B · MOOC 执行流程与回执

仅在原 Astra B 对话续接。上轮 B25 已停写，旧许可全部结束。先看 [状态](../README.md)、[基线](../BASELINE.md)、[签名和写入范围](../DELIVERY.md)、[验收](../ACCEPTANCE.md)。未 RUNNING 不开工。仅本机隔离副本和断网合成回放，不占用正式配置。

- P0 沿 MoocExercise 的入口、begin、读卷、stageSelections、execute、receipt、close 画出首次、第二次、续答、诊断和只读的差异表。复用 MoocOwnerListTest 的 mixedAttemptReadsBackEveryGroupAndConfirmsOnce、gradedDryRunHoldsAfterPostFillSnapshotChangeWithoutCheckpointOrClick 及原单选用例。先提取回填至提交前复核或提交确认的单一职责，MoocExercise 仍做兼容入口。交一批可编译、可回放的输入。
- P1 整理页面生命周期、SPOC 初查和交卷前复查、回执归属及失败阶段。区分检查点、提交点击、确认点击、平台记录。保持同一工作线程、异常关闭和只查路径。补草稿冲突、未确认回执或误识别输入框中确有缺口的用例。与 A 对齐固定诊断事件。
- P2 根据 D 的证据合并冗余条件，标清历史周次路径和正式路径，清理明确不可达的私有重复实现。不得删除仍有调用者的旧接口、取消写前必要复核或改用户授权范围。输出回执字段与职责映射，列出主观作业无法复用的部分。

不等待 C，先用 BASE 布局，最终交 A 联测。若 Playwright 不可用，先交纯判断逻辑及用例，明确浏览器部分未验。只在开工后写插件交接、本线报告和冻结副本。
