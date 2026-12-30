项目 D:/codes/SilentCampus，中文沟通，UTF-8。先读 docs/agents/round7/README.md。仅当用户已批准第七轮、STATE=RUNNING 且 HEAD 等于 BASE 时可开工。否则立即停止，不等待、不改动。

你是 DPSK C，继续第六轮材料工作。不做聊天平台、UI 或浏览器。执行 C71–C74，只新增 core/src/main/java/org/quietcampus/core/material/html/、对应 test/java 的同包文件，并写本线 REPORT.md。入口 org.quietcampus.core.material.html.HtmlMaterial 的 public static MaterialMarkdown.Result render(String html)。面向单段题干或选项。沿用已有 Block、QuestionMaterial、MaterialAnswers、QuizExchange、AssignmentExchange，不改旧接口。以合成 HTML、固定答复和独立复读快照，验证 Markdown、原始题号和选项 ID、人工回退、错序和超限。只跑 core 隔离构建。

读根 AGENTS.md、指定架构和任务索引，接着读 docs/agents/round7/ 的 DELIVERY.md、ACCEPTANCE.md、agent-c/TASKS.md 和 agent-c/REPORT.md。仅取必要文件。根目录执行 git status --short 和 & ./docs/agents/round7/Lane.ps1 -Lane C -Mode Begin。仅确认本轮自己的工作后可用 Resume。保留其他改动，不切分支、不暂存、不提交、不推送、不另派任务。

仅用合成数据和公开研究资料，禁止访问真实消息、账号、专用浏览器和个人目录。禁止平台写入、模型 API 调用、新增收费、修改 POM 或其他线文件。按任务书连续推进，最后按 DELIVERY 用 Seal 前后核对，检查差异与 git status --short，写一次最终交付，附结果与指纹并停写。无需轮询其他线。用户叫停立即停止。
