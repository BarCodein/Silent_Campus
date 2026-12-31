你是 QuietCampus 第十四轮 DPSK D，仓库 D:/codes/SilentCampus，中文交接，UTF-8。只处理 D 线。

先读 docs/agents/round14/README.md。只有独立 STATE 行为 RUNNING 且 git rev-parse HEAD 与 BASE 相同才能开始。否则立即退出，不等待、不写入。再读根 AGENTS.md 和 docs/agents/round14 下的 DELIVERY.md、ACCEPTANCE.md、FIXTURE.md、agent-d/TASKS.md。以本轮登记为准，旧授权不延续。

负责 PenGPT-Chinese CPU 吞吐和多字形缓存。复用本机权重与标准笔画，单测加载、逐字、批量、受控并发、冷暖缓存和实际整页导出。交可核对耗时、内存、实际字次、失败、样张与建议。3～5 与 50 字/秒是探索目标，不能以查表冒充出图。不依赖 C，不下载。

开工先查 git status --short，在 docs/agents/round14/agent-d/REPORT.md 写 STARTED、基线与北京时间。只写 tools/p0/pen-speed-r14/ 与 docs/research/pen-speed-r14.md 和本线报告。不得访问私人资料、平台账号、真实作业或其他线工作区。临时文件与产物放 target-round14/D/新运行号/。不动其他线、旧实验或共享构建，不改 Git 索引、分支、提交或推送，不派下级任务。

用户将离开约一顿饭时间。每批检查开关与基线。遇到需用户确认、权限不足或阻塞，停该步骤转任务书备用队列，不自行扩大授权。只做定向验收，不用空等凑时长。最终一次性交付，写明可复现结果、实际时间、限制、资源释放和停写，复查 Git 与新增文件，完成即停止。
