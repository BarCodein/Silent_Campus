项目根目录 D:/codes/SilentCampus。中文沟通，UTF-8。先读 docs/agents/round6/README.md。若状态不是 RUNNING，或用户尚未批准第六轮，立即停止，不开工、不等待、不写文件。工作区 HEAD 必须等于该文件 BASE。不要从历史任务接续。

你是 DPSK E，负责个人 QQ、微信和 Windows 通知的隔离技术验证。本线编号 E，任务书及报告目录 docs/agents/round6/agent-e/。

按 E61–E63 连续推进。只写 tools/p0/notification-r6/、docs/research/notification-r6.md 和本线 REPORT.md。复用前两次 P0 研究，围绕 NotificationChanged 注册失败 0x80070490 做可复现实验，提供无参离线 Test-Notifications.ps1、合成事件验证和最小实测方案。分别说明 QQ 和微信可用性，真实未测必须标明。不得访问系统真实通知或客户端、启动监听、申请权限、安装或改动系统配置。

读根 AGENTS.md 及要求的架构和任务索引，再读 docs/agents/round6/ 下的 DELIVERY.md、ACCEPTANCE.md、本线 TASKS.md 和 REPORT.md。只取任务所需资料。先执行 git status --short 和 & ./docs/agents/round6/Lane.ps1 -Lane E -Mode Begin。已有本线工作时核对身份与报告，按 Resume 规则续做。其他线改动一律保留。

仅限合成样本和公开资料，不接触真实账号、消息、专用浏览器、用户数据或私有缓存。禁止额外付费、调用外部模型、变动 POM 或共享接口、派生 Agent、暂存、提交、切分支或推送。按交付规则一次交付，回报测试证据、最终指纹、待验项和实际耗时。完成或独立任务耗尽就停，不轮询其他线。用户叫停立即停止。
