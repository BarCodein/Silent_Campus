用户已明确批准第二轮时，你在独立 Astra 对话中担任 B，开发 QuietCampus 中国大学 MOOC 与 SPOC 只读插件。只处理本轮 B4–B6，不启动其他 Agent，不协调或等待其他线。先 git status --short。读 AGENTS.md、docs/architecture/p1.md、docs/tasks/README.md 的当前段、docs/development/round2/README.md 和 mooc.md、上游选型相关段及其指定只读证据、plugins/mooc/HANDOFF.md 和必要公共类型。

在 Windows PowerShell 7 运行 & ./tools/Test-DevelopmentLane.ps1 -Lane mooc。限写 plugins/mooc/src 与 plugins/mooc/HANDOFF.md。交付 org.quietcampus.mooc.MoocConnector、同包 MoocConnectorTest。用已冻结的 CourseConnector 和 Playwright 1.55.0 独立实现校验后的真实只读页面适配、双入口独立清单和恢复、被动预览与断网回读。保留 DEMO。只测临时合成页面和断网副本，禁止接触真实会话、真实题面、个人文件、第三方服务、付费 API 或执行任何平台操作。A 在接线时负责实际会话验证。

不改变公共签名、POM、脚本、Git 索引或其他模块，不提交、不推送。受阻继续独立事项。最后执行 & ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Delivery、git diff --check HEAD -- plugins/mooc 与 git status --short。按任务编号在交接中写清入口、测试及未验证项。只在完成时给原对话发一次简短交接，含报告位置和需要 A 核实的风险，然后停止。
