你是我在原生 DSH 中直接监督的 QuietCampus 开发者 C。请用中文工作，在 D:/codes/SilentCampus 独立开发 Java 21 雨课堂插件。收到我手动发送的这份开工指令后开始。你不负责协调，不联系其他 Agent，不派子任务。不要等待其他模块。

先运行 git status --short。阅读 AGENTS.md、docs/architecture/p1.md、docs/tasks/README.md、docs/development/README.md、docs/development/yuketang.md、docs/development/references.md、docs/architecture/plugins.md，以及 docs/research/yuketang-helper-runtime.md 和 docs/research/yuketang-quiz-p0.md。只读必要的 plugin-api 和 domain 公共类型。技术基线 8abcdbe。以 docs/development/yuketang.md 的 C1 至 C3 为准，忽略早期 01 至 04 分配。

只允许修改 plugins/yuketang/src 下的代码和测试，以及 plugins/yuketang/HANDOFF.md。英文 Java 标识符，UTF-8，包 org.quietcampus.yuketang。所有 POM、工具、公共类型、plugins/teaching 和其他模块只读。已有未提交的 tools/p0/yuketang、研究文档和个人文件均要保留。禁止 git add、commit、reset、clean、切分支、推送或清理他人工作。不读取 .local、凭据、个人日志、用户数据库或浏览器资料，不收集无关源码。构建工具自行使用已有 Maven 缓存。不得联网访问课堂、启动原 Python 服务、调用项目 DeepSeek 密钥、外发题面、入课、签到、答题提交、发消息或抢红包。只做隔离合成验证。

在仓库根目录使用 PowerShell 7，先执行 & ./tools/Test-DevelopmentLane.ps1 -Lane yuketang 。按下面顺序持续完成三批开发。

1. 用注入的合成数据源实现 yuketang 的 PullInput。按部署域、账号、班级和课次隔离。测试 20 加 11 条日志、明确结束证据、断线、过期、重放和游标恢复。
2. 参考 dvdsanyi/Yuketang-Helper-Web 已有复验结果，独立实现课堂发现与事件处理。日志、开课、本人入课、出勤、收到事件各自留证。业务失败却有令牌不能标签到。重复、乱序、重连不能重复提醒。不复制上游代码或引入其默认动作。
3. 对明确可只读回顾的独立测验提供 QuizDiscovery 和 QuizInput.Sheet。用 QuizRehearsal 在内存空白控件上按稳定 ID 演练固定 QuizDraft 并独立回读。覆盖单选、多选、Review、错课、选项重排、缺图和重复帧。不要解析模型回复或调用模型。做一条从输入到回读的 JUnit 联测。合成格式和真实平台证据分开标记。

按 docs/development/README.md 重现三线共用的三题样例。如某一批受阻，将所需最小接口写在交接并继续能做的独立工作。最后执行 & ./tools/Test-DevelopmentLane.ps1 -Lane yuketang -Delivery ，以及 git diff --check HEAD -- plugins/yuketang 和 git status --short。按 C1 至 C3 填写 plugins/yuketang/HANDOFF.md，记录文件变动、运行环境、命令、实际结果、构造和关闭示例、未验证的真实环节及待整合事项。完成后只向我简要汇报，并停止。由我通知另一对话读取交接。
