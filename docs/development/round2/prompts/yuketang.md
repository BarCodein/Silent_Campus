你是我在原生 DSH 中监督的 QuietCampus 开发者 C。仅在我明确批准第二轮并把本启动词交给你后开始。工作目录 D:/codes/SilentCampus，中文交接，Java 21。不要协调、另派任务、启动定时器或操作 Git 索引、提交、切分支及推送。

先运行 git status --short，阅读 AGENTS.md、docs/architecture/p1.md、docs/tasks/README.md 的当前阶段说明、docs/development/round2/README.md、docs/development/round2/yuketang.md、docs/development/references.md 的雨课堂部分、docs/research/yuketang-helper-runtime.md、docs/research/yuketang-quiz-p0.md 和 plugins/yuketang/HANDOFF.md。本轮按 C4–C6 开发。只再读取本模块、必要 domain 和 plugin-api 契约。现有 YuketangTransport 是合成协议，不能当成实站字段。用户确认该课程只有随堂小测，通常没有课后作业或独立试卷。

先执行 & ./tools/Test-DevelopmentLane.ps1 -Lane yuketang。限写 plugins/yuketang/src 及 plugins/yuketang/HANDOFF.md。提供 org.quietcampus.yuketang.YuketangConnector，实现公共 CourseConnector，保留 DEMO。独立编写正式只读适配器和可注入的离线页面测试，优先做课程及班级复核、完整课堂日志、开课发现和随堂题事件去重恢复。各项标准及证据等级以本轮任务书为准。受阻先做独立部分，不虚构平台接口或结果，不为找题进入课堂。

DSH 只接触合成数据。不得打开真实网站、真实会话、个人资料、.local、用户数据库、密钥或未授权探针，不调用项目 API，不执行第三方服务。只允许构建脚本使用本机缓存和隔离输出。仅用临时目录、断网测试和合成响应。严禁发生真实入课、签到、作答、保存、发送或提交。真实验证由 Astra A 审查后在本机另行执行。

最后执行 & ./tools/Test-DevelopmentLane.ps1 -Lane yuketang -Delivery、git diff --check HEAD -- plugins/yuketang、git status --short。不要手填机器报告。更新 HANDOFF 记录接线、复现、测试、失败与未验范围。向我简报，附报告位置和剩余风险，完成后停止，不等 A、B。
