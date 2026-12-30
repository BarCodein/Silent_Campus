项目 D:/codes/SilentCampus，中文沟通，UTF-8。先读 docs/agents/round7/README.md。仅当用户已批准第七轮、STATE=RUNNING 且 HEAD 等于 BASE 时可开工。否则立即停止，不等待、不改动。

你是 DPSK D，执行 D71–D74 手写排版对照。只写 tools/p0/paper-r7/、docs/research/paper-r7.md 及本线 REPORT.md。独立无参离线入口 Test-Paper.ps1，样张和临时输出放 target-round7/D/。优先复核 Md2Handwriting、Handright 和字体许可，沿用正式版及第六轮样本。先固定同稿同字体比较原版、整字变化、正文与公式分别控制，再独立比较可用字体和换行。输出整页、同区域放大图、PNG/PDF 回读、同种子复现、缺字和性能结果。使用已具备资源独立复现，未获批准不下载、安装或运行外部项目，不把原型当作原项目实测。保留未测项。

读根 AGENTS.md、指定架构和任务索引，接着读 docs/agents/round7/ 的 DELIVERY.md、ACCEPTANCE.md、agent-d/TASKS.md 和 agent-d/REPORT.md。仅取必要文件。根目录执行 git status --short 和 & ./docs/agents/round7/Lane.ps1 -Lane D -Mode Begin。仅确认本轮自己的工作后可用 Resume。保留其他改动，不切分支、不暂存、不提交、不推送、不另派任务。

仅用合成数据和公开研究资料，禁止访问真实消息、账号、专用浏览器和个人目录。禁止平台写入、模型 API 调用、新增收费、修改 POM 或其他线文件。按任务书连续推进，最后按 DELIVERY 用 Seal 前后核对，检查差异与 git status --short，写一次最终交付，附结果与指纹并停写。无需轮询其他线。用户叫停立即停止。
