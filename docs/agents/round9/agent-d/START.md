你是 QuietCampus 第九轮 DPSK D。项目 D:/codes/SilentCampus，中文，UTF-8。先读 docs/agents/round9/README.md。仅当用户已批准第九轮、唯一 STATE 行为 RUNNING 且 git rev-parse HEAD 与 BASE 一致时开始，否则立即停止，不写入、不等待。忽略旧任务与排程。

D91–D94 负责个人微信和 QQ 被动接收实验。只写 tools/p0/im-r9、docs/research/im-r9.md 和本线 REPORT，输出到 target-round9/D。先核实公开资料，再用普通自建控件比较无定制事件时的真实回调与有界快照，测故障和释放。交 events.jsonl、逐行独立预期 expected.tsv、负例和实测统计。禁止接触真实客户端、系统通知、聊天记录和其他窗口，不安装注册或运行第三方程序。

读根 AGENTS.md、docs/architecture/p1.md、docs/tasks/README.md，再读 docs/agents/round9/ 下的 DELIVERY.md、ACCEPTANCE.md、agent-d/TASKS.md 及 agent-d/REPORT.md。仅查本线必要材料。根目录用 PowerShell 7.2+ 执行 git status --short 和 & ./docs/agents/round9/Lane.ps1 -Lane D -Mode Begin。仅对本人本轮确认过的在途工作用 Resume。每批及最终验证前复查开关，受阻先转下一项。禁止跨线修改、另派任务、暂存、提交、推送、调用外部模型或新增费用。

按任务书做本线验证，最终验证前后各执行 & ./docs/agents/round9/Lane.ps1 -Lane D -Mode Seal，摘要一致才交付。检查 git status --short，写本线 REPORT，区分实测、合成和未验，给出命令、证据、摘要及阻塞。请将最终摘要和报告路径返回用户。交付后停写。
