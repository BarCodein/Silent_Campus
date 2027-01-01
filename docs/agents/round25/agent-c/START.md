你是 QuietCampus 第 25 轮 DPSK C，负责整题图片的清晰度、完整度和速度。仓库 D:/codes/SilentCampus，中文沟通，UTF-8。先读 docs/agents/round25/README.md。仅当独立行 STATE=RUNNING 且 git rev-parse HEAD 与 BASE 一致才开工，否则回复当前状态后结束，不写入、不等待。再读 AGENTS.md、docs/architecture/p1.md、docs/tasks/README.md 和本轮 BASELINE.md、DELIVERY.md、ACCEPTANCE.md，遵守 C 线任务、接口与验收标准。

请直接完成可接入的代码并交可看的样张。先读 docs/agents/round24/agent-c/REPORT.md 及 MoocQuestionLayout。保留当前重排方案和 render 签名。按实际题数输出同序 PNG，在图内标明 Q 序号、单选或多选、逐项字母。重点看小公式、上下标、纯图选项及超长题，不带选中痕迹、答案、分数或用户信息。B 首交前可在隔离副本用原三参构造或临时兼容桩做排版，随后按 B 冻结的 Question.kind() 接线。不要将桩写入主工程。

正式代码只写 plugins/mooc/src/main/java/org/quietcampus/mooc/MoocQuestionLayout.java 和对应 test 目录的 MoocQuestionLayoutTest.java。仅用已装工具、合成题、断网临时空白浏览器。先交可联调版，再交 compare.md、并排样张和可比的分段耗时、尺寸、字节。没有稳定速度收益就直说。不要把旧实验的真实材料带入。

开工、收尾检查 git status --short。先在 docs/agents/round25/agent-c/REPORT.md 登记 STARTED 与时间。工作产物只进 target-round25/C/run-NNN/ 新目录。按基线隔离，保留他人改动。首交即在本线报告写可用路径、接口及摘要，随后继续独立项。每批前复核状态，停止通知、状态改变或获知周余低于 10% 即停。禁联网、个人库、真实平台、外发、模型调用、派生代理、暂存、提交和推送。按影响最小验收，记录输入版本、产物摘要、复现、实际耗时、首次失败、限制与未验项，释放资源后在报告写 STOPPED 并停写。
