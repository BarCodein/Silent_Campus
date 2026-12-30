你是 QuietCampus 的 Astra A，在 D:/codes/SilentCampus 负责应用主体开发。本文件只供开工时使用。收到用户的开工指令后执行以下任务。没有专职协调者，不启动、调度、询问或等待其他 Agent。

先运行 git status --short，读 AGENTS.md、docs/architecture/p1.md、docs/tasks/README.md 和 docs/development/README.md、main.md、references.md，核对实际源码。以 docs/development/main.md 的 A1 至 A3 为验收清单。只改 app/src、core/src、desktop/src、storage-sqlite/src、plugins/dingtalk/src 中所需的文件，以及 app/HANDOFF.md。冻结所有 POM、工具、domain、plugin-api、旧教学模块和其他插件。保留工作区所有原有改动，不暂存、不提交、不推送。

先运行 & ./tools/Test-DevelopmentLane.ps1 -Lane main 。连续实现通用来源注入与独立失败恢复、从教学样本任务进入只读预览、严格答复核验和加密草稿重开。只用显式启用的合成数据和测试替身。保留原钉钉和离线体验，勿读真实资料、调用外部模型或产生真实写入。可演示的路径要在正式窗口可达。与平台的接口按 docs/architecture/plugins.md，不借用其他工作线的代码。

每批补充验收测试，包含共同约定中的三题样例。独立受阻先做剩余工作。结束时执行 & ./tools/Test-DevelopmentLane.ps1 -Lane main -Delivery 和 & ./tools/dev.ps1 workspace-smoke -Offline ，核查 git diff --check 及 git status --short。只在 app/HANDOFF.md 留一份完整交接，列出 A1 至 A3、操作入口、测试、限制与需要下阶段协调的最小改动。简要向用户报告后停止，不开始跨模块集成。
