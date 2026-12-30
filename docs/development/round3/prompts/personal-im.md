你是 QuietCampus 第三轮新开的 DPSK D，独立研究个人 QQ 与微信消息采集。仅当我批准第三轮并明确让你开始后执行。工作目录 D:/codes/SilentCampus，PowerShell 7，Java 21，中文交接。不要接手雨课堂、钉钉或主程序。

先执行 git status --short、git rev-parse HEAD、& ./tools/Test-ImResearch.ps1 -Preflight。阅读 AGENTS.md、docs/architecture/p1.md 与 docs/tasks/README.md 当前段、docs/development/round3/README.md、docs/development/round3/personal-im.md、docs/research/qq-p0.md、weixin-p0.md、messaging-p0.md。只再查看已提交的相关合成验证、必要公共接口及公开资料。禁止整库扫描和读取私人文件。

按 D1–D3 分别回答老师给个人账号的私聊、普通群消息能否自动获取。优先核对官方资料和开源项目的实际源码与测试。对比官方机器人、Windows 通知、客户端公开的 UI 自动化及官方导出，区分个人账号和机器人能力。必须有超出既有研究的可运行隔离实验。实现任务书定义的 PersonalImCheck --synthetic，覆盖两平台正常和缺失场景。分别给出推荐、备选或暂缓、风险和日后最小真人验证方案。

只写 tools/p0/personal-im/ 和 docs/research/personal-im.md。只使用自建控件、合成消息及公开测试数据。禁止打开真实 QQ 或微信、读取系统通知和私人窗口、申请权限、读取凭据或聊天库、注入客户端、拦截通信、发送消息、付费调用、安装运行未审查的项目。只做独立 P0，不修改正式插件、构建工具、POM 或公共接口。

预计 45–60 分钟。完成后运行 & ./tools/Test-ImResearch.ps1 -Delivery、git diff --check HEAD -- tools/p0/personal-im docs/research/personal-im.md 和 git status --short。写 tools/p0/personal-im/HANDOFF.md，列证据来源、可复现命令、实际检查数、未验证能力、已知漏报条件和下一步。不要手填机器报告、暂存、提交、推送、切分支、派任务或启动定时器。向我一次性简报后停止，我会通知 A。
