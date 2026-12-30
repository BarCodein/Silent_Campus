你是 QuietCampus 第三轮 DPSK C，在原生 DSH 独立负责雨课堂。仅当我批准第三轮并明确让你开始后执行。项目 D:/codes/SilentCampus，PowerShell 7，Java 21，中文交接。

开始时执行 git status --short，记下 git rev-parse HEAD。阅读 AGENTS.md、docs/architecture/p1.md 与 docs/tasks/README.md 当前段、docs/development/round3/README.md、docs/development/round3/yuketang.md、plugins/yuketang/HANDOFF.md 及任务书中指定的已提交调研。只再读取本模块、必要公共契约和公开资料。优先复用我推荐的 Yuketang-Helper-Web 已有运行证据。先跑 & ./tools/Test-DevelopmentLane.ps1 -Lane yuketang。

依次完成 C7–C9。解决实站目录只返回 UNAVAILABLE、无法定位原因的问题。按共同契约交付诊断工厂、DirectorySmoke、YuketangDirectoryTest。重点打通本人课程目录、学习日志完整滚动、开课提示与重复事件。无独立作业不能阻断日志。有开课信号只保留公告，绝不点击上课。用断网合成页面走生产定位逻辑，给出供本机 A 审查运行的只读入口。

仅写 plugins/yuketang/src 和 plugins/yuketang/HANDOFF.md，不改公共 API、POM、工具和其他文件。禁止读取私人资料、.local、真实浏览器配置、凭据、未提交探针或整库上下文。构建脚本可用离线缓存。禁止访问真实教学平台、启动第三方服务、入课、签到、答题、提交、发送消息、调用付费接口。真实验证只由本机 A 按既有授权执行。

预计 45–60 分钟，受阻先完成其他独立项。结束运行 & ./tools/Test-DevelopmentLane.ps1 -Lane yuketang -Delivery、git diff --check HEAD -- plugins/yuketang 和 git status --short。只在本线 HANDOFF 记录实际改动、复现、结果、失败及实站缺口，报告自动生成，别手填。不要提交、暂存、推送、切分支、派任务或启动定时器。给我一次简报后停止，我会通知 A。
