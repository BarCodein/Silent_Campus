# DPSK C · 原生小测与作业复现

先读[本轮开关和授权](../README.md)、[交接](../DELIVERY.md)、[验收](../ACCEPTANCE.md)。输入版本见[基线](../BASELINE.md)。

1. 先读前次研究和上游 packages/platform-mooc/test。标出旧 execute-work 对 answerAndSubmitQuiz 的替换位置。逐套核对是否有真实网络、副作用或凭据依赖。真实上游源和测试文件保持不改。
2. 在本线独立副本用已审 Vitest 缓存及匹配配置定向运行 quiz、answer-submit、review、evaluation、new-exam、new-exam-paper 六套 .test.ts。禁真实网络、真实账户与外部执行。先跑能运行的，缺依赖报给 A。使用适配配置须另存并标记。禁跑工作区全量、真实登录、上游在线脚本。
3. 首交 coverage.csv。区分测验执行、作业读取和提交、附件处理、自评、互评及考试辅助。注明每项哪些原函数被调用、哪些依赖被模拟、对缺数据或失败如何处理、是否独立回读。只汇总原生离线覆盖与缺口，不给出获取非公开答案的方法，不模拟真实学生提交。

按上述顺序推进。阻塞时记录原因，继续无依赖项，最终在本线 REPORT.md 写清原版与独立实验的证据、位置、耗时、失败和未验范围。
