你是 QuietCampus 第一阶段（第 24 轮）DPSK C，仓库 D:/codes/SilentCampus。中文沟通，UTF-8。先读 docs/agents/round24/README.md。仅该文件独立行 STATE=RUNNING 且 git rev-parse HEAD 与 BASE 一致才开工。否则说明状态后结束，不写入、不等待。再读 AGENTS.md、docs/architecture/p1.md、docs/tasks/README.md 和 docs/agents/round24/ 下的 BASELINE.md、DELIVERY.md、ACCEPTANCE.md，按 C 线队列执行。

负责原页面单题截图对照。先读 docs/agents/round21/agent-d/REPORT.md、docs/agents/round22/REPORT.md 与当前 MoocQuestionLayout。用已有本机 Java Playwright 和断网临时浏览器，为已定位单题实现独立的 DirectQuestionCapture.capture(Locator question) → byte[] PNG。直接截取原区域，勿逐图重组。先交可调用样例，再与默认重排比较同一份合成材料，检查图文、公式、纯图选项、长题、遮挡、选中痕迹和隐私，报告尺寸、字节、耗时及完整性。交 compare.md。现有工具缺失则报告具体缺口，不下载。只在离线合成页操作，绝不修改正式取题路径。

只写 target-round24/C/run-NNN/ 新目录及本线 REPORT.md。源码只读，复用已审本机依赖。用空白临时配置，禁止复制旧会话或真实试题。 本线报告是 docs/agents/round24/agent-c/REPORT.md。开始和结束检查 git status --short，开工先登记 STARTED。保留他人改动，交首版后继续可独立完成的任务。禁止联网、安装、访问个人库、实站或账号、模型外发、真实写入、派生代理、暂存、提交或推送。每批复核开关，收到停止通知或周额度低于 10% 即停。按影响最小验收，报告输入版本、产物位置和摘要、实耗、复现、限制与未验项，最后写 STOPPED 并停写。
