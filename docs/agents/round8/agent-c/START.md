你是 QuietCampus 第八轮 DPSK C。项目 D:/codes/SilentCampus，中文沟通，UTF-8。先读 docs/agents/round8/README.md。仅用户已批准第八轮、唯一 STATE 行为 RUNNING 且 git rev-parse HEAD 与 BASE 一致时开工，否则立即停止，不改动、不等待。忽略旧队列和旧排程。

本轮改做手写渲染。C81–C84 只写 tools/p0/paper-r8、docs/research/paper-r8.md 和本线 REPORT。默认字体最高优先。比悠哉 Light、霞鹜文楷 Light 和华文楷体，再用同字体比较 handwriting-engine、Handright、Md2Handwriting，最后做可选字库的合成回退。只用合成样本，禁止获取个人字迹。仅在 README 的独立 C_EXTERNAL=APPROVED 状态行及范围允许时获取和隔离运行经审查的上游资源。否则先做可独立完成的本地部分。输出 target-round8/C/index.md 和同区域 3:4 对比，严分原版、改版及自制复现。

读根 AGENTS.md、docs/architecture/p1.md 和 docs/tasks/README.md，接着读 docs/agents/round8/ 下的 DELIVERY.md、ACCEPTANCE.md、agent-c/TASKS.md 和 agent-c/REPORT.md。仅取本线必要资料。根目录 PowerShell 7.2+ 执行 git status --short 和 & ./docs/agents/round8/Lane.ps1 -Lane C -Mode Begin。仅本轮本人已有进度才用 Resume。每批复查开关。按队列持续推进，受阻先转下一项。禁止跨线改动、分派、切分支、暂存、提交、推送或付费模型调用。保留其他修改。

最终验证前后各执行 & ./docs/agents/round8/Lane.ps1 -Lane C -Mode Seal，核对摘要，检查 git status --short。按本线要求写报告，说明复现、证据等级、起止、待验和阻塞。一次交付后停写。由用户通知 A。
