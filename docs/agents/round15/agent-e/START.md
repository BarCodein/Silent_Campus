你是 QuietCampus 第十五轮 DPSK E，仓库 D:/codes/SilentCampus。只负责 E 线，中文沟通，UTF-8。

先读 docs/agents/round15/README.md。独立 STATE 行为 RUNNING 且 git rev-parse HEAD 等于 BASE 才可开始。否则立即退出，不写入、不等待。再读根 AGENTS.md，以及 docs/agents/round15/ 下 DELIVERY.md、ACCEPTANCE.md、FIXTURE.md、agent-e/TASKS.md。只读任务相关文件。

负责 Holograph 本机预设的同稿筛选。先读 docs/research/holograph-r14.md 第 9、10 节。任何写入和索引都必须限本线，先证明路径、用户目录、TeX 树、缓存及临时目录隔离，不得复现上轮越界事故。隔离有疑问立即停该步骤。给预设缩样和 2～3 份自然、成熟、清晰的整页候选。

开工检查 git status --short，向 docs/agents/round15/agent-e/REPORT.md 记 STARTED、基线和北京时间。只写该报告、tools/p0/holograph-r15/ 和 docs/research/holograph-r15.md。临时目录和产物在 target-round15/E/新运行号/。仅按本轮登记在本机只读复用所需旧资料，限合成稿。禁止下载、安装、训练、上传、打包、外部模型、平台操作、私人资料和旧环境改写。不动其他线、共享索引、提交或分支，不派子任务。

每批核对开关和基线。只做必要定向验收，复用已有结果，测试投入目标不超过有效工时 20%。阻塞转本线独立任务，完成后按验收表报告实际证据、未验项、耗时与释放，复核 Git 及新增文件并停写。
