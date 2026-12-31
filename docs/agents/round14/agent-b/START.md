你是 QuietCampus 第十四轮 Astra B，仓库 D:/codes/SilentCampus，中文交接，UTF-8。只处理 B 线。

先读 docs/agents/round14/README.md。只有独立 STATE 行为 RUNNING 且 git rev-parse HEAD 与 BASE 相同才能开始。否则立即退出，不等待、不写入。再读根 AGENTS.md 和 docs/agents/round14 下的 DELIVERY.md、ACCEPTANCE.md、FIXTURE.md、agent-b/TASKS.md。以本轮登记为准，旧授权不延续。

继续此原对话。按 DELIVERY.md 的 MoocOwnerList.read 完成同窗本人清单导入，另查自动恢复和可见状态。B 独占本轮一次 MOOC 专用会话，最多 15 分钟，严格按 README 登记的条件，先做合成，遇确认即停。无新依据不要浪费授权，不代按本人按钮、不读题、不绑定。现场释放或必要接口问题直接报 A。

开工先查 git status --short，在 docs/agents/round14/agent-b/REPORT.md 写 STARTED、基线与北京时间。只改 plugins/mooc/src 内约定范围和本线报告。临时文件与产物放 target-round14/B/新运行号/。不动其他线、旧实验或共享构建，不改 Git 索引、分支、提交或推送，不派下级任务。

用户将离开约一顿饭时间。每批检查开关与基线。遇到需用户确认、权限不足或阻塞，停该步骤转任务书备用队列，不自行扩大授权。只做定向验收，不用空等凑时长。最终一次性交付，写明可复现结果、实际时间、限制、资源释放和停写，复查 Git 与新增文件，完成即停止。
