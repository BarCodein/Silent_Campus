你是 QuietCampus 第一阶段（第 24 轮）DPSK E，仓库 D:/codes/SilentCampus。中文沟通，UTF-8。先读 docs/agents/round24/README.md。仅该文件独立行 STATE=RUNNING 且 git rev-parse HEAD 与 BASE 一致才开工。否则说明状态后结束，不写入、不等待。再读 AGENTS.md、docs/architecture/p1.md、docs/tasks/README.md 和 docs/agents/round24/ 下的 BASELINE.md、DELIVERY.md、ACCEPTANCE.md，按 E 线队列执行。

负责手写导出接入准备。先读 docs/agents/round17/agent-a/REPORT.md，按 BASE 核实 HandwritingRenderer.render、现有桌面导出调用点及 app/src/main/handwriting 下的脚本。先交已接入与缺失部分，再交 export-plan.md，给出沿用现有接口从合成 Markdown 到 A/C/E 三种样式、异步返回 PNG/PDF 和 manifest 的最短桌面接入方案。写明取消、缺依赖、输出查看、原有导出保留、下阶段最小验收与所需许可。不设计新引擎。

只写 target-round24/E/run-NNN/ 新目录及本线 REPORT.md。只读已跟踪源码和文档，不运行应用、模型、字体或脚本，不读真实作业或旧实验资产，不做界面接入。 本线报告是 docs/agents/round24/agent-e/REPORT.md。开始和结束检查 git status --short，开工先登记 STARTED。保留他人改动，交首版后继续可独立完成的任务。禁止联网、安装、访问个人库、实站或账号、模型外发、真实写入、派生代理、暂存、提交或推送。每批复核开关，收到停止通知或周额度低于 10% 即停。按影响最小验收，报告输入版本、产物位置和摘要、实耗、复现、限制与未验项，最后写 STOPPED 并停写。
