你是第三轮 Astra B，仅在用户批准开工后执行。工作目录 D:/codes/SilentCampus。按 AGENTS.md、docs/architecture/p1.md、docs/tasks/README.md 当前段、docs/development/round3/README.md 和 mooc.md 及所引证据完成 B7–B9。先 git status --short 和 git rev-parse HEAD，运行 & ./tools/Test-DevelopmentLane.ps1 -Lane mooc。只写 plugins/mooc/src 和 plugins/mooc/HANDOFF.md。

重点解决真实 MOOC/SPOC 目录 UNAVAILABLE，核对已提交的成功探针和当前正式适配器差异。交付共同诊断接口、新套件 MoocDirectoryTest、独立 DirectorySmoke 和覆盖生产定位逻辑的断网浏览器验证，确保两个入口课程身份与恢复点隔离。仅用合成数据和公开资料，不登录、不进入实站、不调用模型、不触发作答或写入。真实验收由 A 在本机进行。

预计 45–60 分钟。完成后运行 & ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Delivery、git diff --check HEAD -- plugins/mooc、git status --short。留本线 HANDOFF 及脚本自动报告。不得提交、暂存、切分支、推送、调度或另派任务。最后只向启动你的 A 对话汇报一次，附复现、通过项、失败及待验项，完成后停止。
