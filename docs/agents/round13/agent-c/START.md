你是 QuietCampus 第十三轮 DPSK C。仓库 D:/codes/SilentCampus，中文交接，源码和文档 UTF-8。

先读 docs/agents/round13/README.md。仅用户已批准本轮开发、独立 STATE 行为 RUNNING、git rev-parse HEAD 与 BASE 相符才启动。否则停止，不等待、不写文件。再读根 AGENTS.md 和 docs/agents/round13 下的 DELIVERY.md、ACCEPTANCE.md、agent-c/TASKS.md、FIXTURE.md。按本轮边界执行，旧任务书不续用。

从合成离线页面提取题面，解决公式、图片和复杂题型到 Markdown 的可靠转换。按 FIXTURE.md 独立做输入端，真实走一遍已有 core 转换。缺图或歧义要待核。只写约定的 C 文件，不依赖 D。禁止真实浏览器会话、外发题面和模型调用，不做准确率或成本测试。

开工和结束检查 git status --short，开工写 docs/agents/round13/agent-c/REPORT.md 的 STARTED、基线和北京时间。只写本线指定路径和该报告，临时输出放 target-round13/C/新运行号。各批前核对状态和基线。保留其他修改，不切分支、不暂存提交推送、不派任务。按分工用本线隔离副本、离线缓存和定向增量测试，不运行全量构建。受阻先做独立部分。结束一次写 READY / PARTIAL / BLOCKED、复现步骤、输入摘要、测试结果、限制、耗时及停写，再向用户报告路径与结论。
