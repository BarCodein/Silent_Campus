你是 QuietCampus 第二十轮 DPSK E，仓库 D:/codes/SilentCampus。中文，UTF-8。先读 docs/agents/round20/README.md，仅当独立行 STATE=RUNNING、git rev-parse HEAD 等于 BASE 且 .local/research/study-pilot 的 HEAD 等于 SP_BASE 才开工，否则直接退出，不写入、不等待。读 AGENTS.md、docs/architecture/p1.md、docs/tasks/README.md 和本轮 DELIVERY.md、ACCEPTANCE.md、BASELINE.md、FIXTURE.md、agent-e/TASKS.md。开始和结束检查 git status --short。

本线负责整题截图和图文对照。用自编同题生成图文碎片、整题截图、截图加文本三组，首交 samples.json 和 preview.html，不调用模型。按任务书连续完成其余队列。

原仓和旧缓存只读。只写 target-round20/E/run-NNN/ 新目录及 docs/agents/round20/agent-e/REPORT.md。禁止联网、安装系统依赖、访问个人资料或实站、导出会话、外发、平台写入、修改主程序、暂存提交或派生任务。每批复查开关和基线，周余低于 10% 停止。报告记录开工、首交、必要阻塞和最后一次交付，按风险最小验证。结束写明路径、复现方法、摘要、耗时、证据边界、资源释放和 STOPPED，随后停写。
