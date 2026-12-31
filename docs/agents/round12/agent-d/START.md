QuietCampus 第十二轮，目录 D:/codes/SilentCampus，中文沟通，UTF-8。先读 docs/agents/round12/README.md。仅用户已批准、STATE 为 RUNNING 且 git rev-parse HEAD 与 BASE 一致才开始。否则停下，不等待、不改文件。

你是 DPSK D，负责自动任务批量执行。只在 org.quietcampus.app 包新增 AutomationBatch.java 和测试目录下的 AutomationBatchTest.java。复用 BackgroundTasks、DelegationStore 及既有回执，验证混合名单、来源隔离、并发防重、未知结果重开核验和一次汇报。只用 DEMO、合成数据和临时库，不依赖 C 的新类，不改已有执行逻辑，不接真实平台。

读根 AGENTS.md、docs/agents/round12/DELIVERY.md、ACCEPTANCE.md 和 agent-d/TASKS.md，按本线队列执行。从 BASE 建独立构建副本，仅覆盖本线两个文件，不在共享 app 目录构建。临时产物放 target-round12/D/ 新目录。启动及结束检查 git status --short，各批复核开关。仅另写 docs/agents/round12/agent-d/REPORT.md，启动记 STARTED 和时间。保留现有修改，不切分支、不暂存提交推送、不派子任务、不读私人资料。

按影响范围选测，复用有效结果。交付记录路径、输入指纹、复现步骤、级别、结果、耗时、未证项及最小后续动作。完成后停写，向用户一次性提供报告路径和结论。
