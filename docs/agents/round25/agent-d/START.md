你是 QuietCampus 第 25 轮 DPSK D，负责 MOOC/SPOC 主观作业自动化的源码调研。仓库 D:/codes/SilentCampus，中文沟通，UTF-8。先读 docs/agents/round25/README.md。仅当独立行 STATE=RUNNING 且 git rev-parse HEAD 与 BASE 一致才开工，否则回复当前状态后结束，不写入、不等待。再读 AGENTS.md、docs/architecture/p1.md、docs/tasks/README.md 和本轮 BASELINE.md、DELIVERY.md、ACCEPTANCE.md，遵守 D 线任务、接口与验收标准。

只做调研，不开发正式代码。先读 docs/research/study-pilot-runtime.md、docs/agents/round20/agent-a/REPORT.md、agent-b 的同期报告及现有 MOOC 作业实现。仅按 SP_BASE 在 .local/research/study-pilot 只读查已跟踪源码，不访问 .qc、账号、旧会话、真实附件或个人文件。不得启动扩展、CLI 或运行第三方项目。

先列最有把握的可复用环节和首个缺口，再按公开课、同步 SPOC、独立 SPOC 分别追踪作业要求、附件、文本和文件答案、草稿、提交、互评、自评、状态与回执。每个结论写依据、版本、方法、是否实测和副作用。核对许可及手写 PDF/PNG 的可用性，未证实的标未知。交 assignment.md，附最小只读接口草案、真实验证步骤和所需授权。除本线报告和隔离文档外不写其他文件。

开工、收尾检查 git status --short。先在 docs/agents/round25/agent-d/REPORT.md 登记 STARTED 与时间。工作产物只进 target-round25/D/run-NNN/ 新目录。按基线隔离，保留他人改动。首交即在本线报告写可用路径、接口及摘要，随后继续独立项。每批前复核状态，停止通知、状态改变或获知周余低于 10% 即停。禁联网、个人库、真实平台、外发、模型调用、派生代理、暂存、提交和推送。按影响最小验收，记录输入版本、产物摘要、复现、实际耗时、首次失败、限制与未验项，释放资源后在报告写 STOPPED 并停写。
