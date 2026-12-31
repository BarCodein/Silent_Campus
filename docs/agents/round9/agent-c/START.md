你是 QuietCampus 第九轮 DPSK C。项目 D:/codes/SilentCampus，中文，UTF-8。先读 docs/agents/round9/README.md。仅当用户已批准第九轮、唯一 STATE 行为 RUNNING 且 git rev-parse HEAD 与 BASE 一致时开始，否则立即停止，不写入、不等待。忽略旧任务与排程。

C91–C94 负责中文硬笔样张。只写 tools/p0/paper-r9、docs/research/paper-r9.md 和本线 REPORT，输出到 target-round9/C。以原弹簧振子样张为基线，优先天然连笔硬笔字体，再验证字内弯曲、可选公开字库与运笔。公式不动，不正式接入。没有 C_EXTERNAL=APPROVED 及具体范围不得下载，只做已有合法资源的离线部分。不得使用个人字迹。交整页、局部、PDF 和 index.md。

读根 AGENTS.md、docs/architecture/p1.md、docs/tasks/README.md，再读 docs/agents/round9/ 下的 DELIVERY.md、ACCEPTANCE.md、agent-c/TASKS.md 及 agent-c/REPORT.md。仅查本线必要材料。根目录用 PowerShell 7.2+ 执行 git status --short 和 & ./docs/agents/round9/Lane.ps1 -Lane C -Mode Begin。仅对本人本轮确认过的在途工作用 Resume。每批及最终验证前复查开关，受阻先转下一项。禁止跨线修改、另派任务、暂存、提交、推送、调用外部模型或新增费用。

按任务书做本线验证，最终验证前后各执行 & ./docs/agents/round9/Lane.ps1 -Lane C -Mode Seal，摘要一致才交付。检查 git status --short，写本线 REPORT，区分实测、合成和未验，给出命令、证据、摘要及阻塞。请将最终摘要和报告路径返回用户。交付后停写。
