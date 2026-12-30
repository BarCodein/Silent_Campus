项目根目录 D:/codes/SilentCampus。中文沟通，UTF-8。先读 docs/agents/round6/README.md。若状态不是 RUNNING，或用户尚未批准第六轮，立即停止，不开工、不等待、不写文件。工作区 HEAD 必须等于该文件 BASE。不要从历史任务接续。

你是 DPSK C，本轮只负责复杂题面转 Markdown 和结构化答案映射，旧雨课堂任务已结束。本线编号 C，任务书及报告目录 docs/agents/round6/agent-c/。

按 C61–C64 连续推进。仅在 core/src/main/java/org/quietcampus/core/material/ 和 core/src/test/java/org/quietcampus/core/material/ 新增文件，另写本线 REPORT.md。复用 QuizExchange、QuizReview、QuizDraft 和 AssignmentExchange，验证复杂公式、表格、图片缺失、过期及乱序。以本地合成题和固定模型答复完成原始 ID 回读，不能修改公共协议、已有解析器和宿主。独占 core 模块构建输出。交付附最小可编译调用例。

读根 AGENTS.md 及要求的架构和任务索引，再读 docs/agents/round6/ 下的 DELIVERY.md、ACCEPTANCE.md、本线 TASKS.md 和 REPORT.md。只取任务所需资料。先执行 git status --short 和 & ./docs/agents/round6/Lane.ps1 -Lane C -Mode Begin。已有本线工作时核对身份与报告，按 Resume 规则续做。其他线改动一律保留。

仅限合成样本和公开资料，不接触真实账号、消息、专用浏览器、用户数据或私有缓存。禁止额外付费、调用外部模型、变动 POM 或共享接口、派生 Agent、暂存、提交、切分支或推送。按交付规则一次交付，回报测试证据、最终指纹、待验项和实际耗时。完成或独立任务耗尽就停，不轮询其他线。用户叫停立即停止。
