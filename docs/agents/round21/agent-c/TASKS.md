# DPSK C · Study Pilot 自动处理复用

先读[入口](../README.md)、[基线](../BASELINE.md)、[接口](../DELIVERY.md)、[验收](../ACCEPTANCE.md)和[样本约定](../FIXTURE.md)。

1. 复用上轮 C 的 39 项覆盖表、D 桥接结论和 A 的两个只读反例。不重跑整套。先查固定版 packages/platform-mooc/src 的 policy/execute、quiz、homework-read、review，逐段核实真实导出与许可，交 reuse.md。
2. 独立导出最少的固定上游文件，用无网络的本地虚构对象串联至少一条从任务识别到处理决策及结果分类的真实函数路径。优先补此前模拟掉的编排与处理函数连接。禁止账号、真实客户端传输、运行带个人配置的 CLI、平台调用或使用真实答案。模拟响应只证本地行为。
3. 验证异常正文误报零剩余、自评缺状态误报完成两个反例在本地适配后保留 UNKNOWN。列明普通作业撰写、附件、交作业与评分的不同能力，交 capabilities.csv、最小复现、许可与依赖清单、Java 保留建议。

在 target-round21/C/run-NNN/ 新目录独立交付。按影响做 L0 或 L1 验证。报告记录首交文件、摘要、失败边界、复现方法和最终 STOPPED。
