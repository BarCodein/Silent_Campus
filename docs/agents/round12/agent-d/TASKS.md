# D · 后台批量执行和恢复

只写[分配文件](../DELIVERY.md)，对照[验收表](../ACCEPTANCE.md)及[第七轮演练](../../round7/agent-a/REPORT.md)。已有单项执行、名单和回执实现继续使用。包名 org.quietcampus.app。

1. **D121。** AutomationBatch 对提交清单先做不可变快照与校验。以完整 ItemKey 识别重复，完全相同只执行一次。同键不同版本或内容冲突要在派发前拒绝，不能随意取第一项。维护首次输入顺序和来源隔离，使用现有 BackgroundTasks.submit，禁止在 FX 线程阻塞。
2. **D122。** 混合名单内外、明确失败、结果未知和跨来源并发。沿用原始 Decision 和 newReport 供 A 处理提醒。避免重复排队和无限并发。异常不能被伪造成成功、未发送或自动重发。用既有 PrivateWorkspace 与模拟回执验证关库重开，未决仅核验，成功完成报告仅一次。不新增持久化格式。
3. **D123。** 独立测试使用现有 AutomationPractice.answer 或受控替身，不等 C。交一个批量调用示例、每类结果计数以及重启前后准备、派发、核验与报告次数。仅模拟账号、临时库和 DEMO，禁止改动 LIVE 或访问任何实际平台。
