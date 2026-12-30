# 雨课堂助手 Web 版的本机复验与选型

2026 年 12 月 30 日，P0。建议 QuietCampus **保留课堂日志提醒，独立验证开课发现，暂不把这个项目接入个人工作区**。最重要的差异在签到回执。上游把课堂令牌存在视为签到成功。在本机合成反例中，业务码表示失败但附带令牌时，原函数仍发出成功事件。正式应用需要另取当前账号、班级、课次对应的本人出勤记录。

## 证据分层

| 来源 | 这次取得的证据 | 还不能确认的部分 |
| --- | --- | --- |
| 用户反馈 | 用户报告他人环境已跑通这个项目，故优先复验 | 未取得对方版本、学校部署、可用入口和独立出勤凭据 |
| 作者说明 | [dvdsanyi/Yuketang-Helper-Web v8.0.1](https://github.com/dvdsanyi/Yuketang-Helper-Web/tree/25602183dadffa1bc5fe3b42f5780c562ed994b2) 的 [README](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/README.md#功能) 声称模拟扫码进入课堂，支持自动签到、答题、弹幕、红包等 | 作者说明不能保证目标学校、课程、账号或新版本仍适用 |
| 官方资料 | [雨课堂使用帮助](https://www.yuketang.cn/static/html/faq.html) 介绍班级二维码、邀请码及授课现场扫码。[汕头大学学生指南](https://stuecc.stu.edu.cn/info/1032/1726.htm) 介绍身份绑定、从上课提醒进入及课堂互动 | 这些资料未给出面向第三方的学生签到契约、授权或可独立核验的回执格式 |
| 另一项目 | 作者引用的 [TrickyDeath/RainClassroomAssitant](https://github.com/TrickyDeath/RainClassroomAssitant/tree/59f82ef58749946ed51f3dcd28a5fa381ab69567) 在 [Monitor.py](https://github.com/TrickyDeath/RainClassroomAssitant/blob/59f82ef58749946ed51f3dcd28a5fa381ab69567/Scripts/Monitor.py) 和 [Classes.py](https://github.com/TrickyDeath/RainClassroomAssitant/blob/59f82ef58749946ed51f3dcd28a5fa381ab69567/Scripts/Classes.py) 中也区分班级及课次，先取课堂令牌再接实时通道。其 [依赖](https://github.com/TrickyDeath/RainClassroomAssitant/blob/59f82ef58749946ed51f3dcd28a5fa381ab69567/requirements.txt) 以 PyQt5 为主 | 仅对照源码，未运行此候选。两个实现有继承关系，不能算两份独立现场证据 |
| 本机复验 | 在固定提交原文件上运行上游 39 项检查与新增 43 项离线检查。共用合成输入、内存传输替身及临时存储 | 没有真实浏览器、网络课堂、个人会话、模型或真实回执 |

GitHub 标签 `v8.0.1` 和本次读取的主分支都指向 [25602183dadffa1bc5fe3b42f5780c562ed994b2](https://github.com/dvdsanyi/Yuketang-Helper-Web/commit/25602183dadffa1bc5fe3b42f5780c562ed994b2)。前端清单的 `0.0.0` 不能作为发行版本。此提交的源码归档未见 LICENSE、COPYING 或 NOTICE 文件，GitHub 仓库元数据中的许可字段为空。参考 [GitHub 许可说明](https://docs.github.com/en/repositories/managing-your-repositorys-settings-and-features/customizing-your-repository/licensing-a-repository)，本轮仅在本地核对行为。没有确认代码再分发许可，暂不复制实现、前端资源、上游测试或打包产物到 QuietCampus。可以参考课程与课次分离、按账号隔离观察器、断线后复核等设计，具体实现和测试自行编写。

## 运行前检查

- [后端依赖](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/requirements.txt) 包括 FastAPI 0.142.4、Uvicorn 0.54.0、Pydantic 2.14.3、requests 2.34.2、websocket-client 1.9.2、websockets 16.1.1、PyCryptodome 3.24.0、Google GenAI、OpenAI SDK、证书、目录与时区依赖。[构建流程](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/.github/workflows/build.yml) 目标 Python 3.15、Node 26，执行依赖安装、Vite 构建和 PyInstaller 打包。[前端](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/frontend/package.json) 使用 React 19.3.0。未安装依赖、执行包安装脚本、下载发行二进制或启动服务。
- [开发启动器](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/start.py) 会启动前后端进程。[打包入口](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/app_entry.py) 默认监听本机并自动打开浏览器。[Dockerfile](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/Dockerfile) 监听全部接口，[Compose](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/docker-compose.yml) 发布端口、挂持久卷并设置自动重启。读到的[账号依赖](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/routers/_common.py)只检查本机是否存在该账号。不能以账号存在替代调用者身份校验。
- [登录路由](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/routers/login.py) 接收扫码或口令流程产生的会话。[auth.py](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/auth.py#L106-L135) 按用户编号保存账号、更新课程缓存并启动监控。[服务启动](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/main.py#L120-L150) 还会恢复已登录账号的监控。仅启动已有数据的实例就可能触发后续外部动作。
- [config.py](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/config.py#L20-L206) 优先使用 `YUKETANG_STORE_DIR`，源码模式默认在项目旁的 `store`，打包版使用用户数据目录。配置包含会话、用户与课程、模型和推送密钥，明文 JSON 通过临时文件替换保存，损坏时可能另存备份。[事件日志](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/event_log.py) 按账号保存 JSONL，可能含题号、答案、弹幕等。程序日志还可能包含错误帧片段、课件图片地址及模型内容。
- [课程默认值](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/config.py#L82-L99) 启用课程、自动跟发弹幕和红包处理，四类题默认使用 AI。[课堂处理](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/lesson.py#L611-L682) 在缺少密钥、失败或超时时可能改用随机或空白答案，停止等待也可能立即进入提交分支。关闭题型不会阻止前面的签到尝试。[模型提供者](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/ai_provider.py#L94-L147) 可将课件图像或其地址交给 Gemini 或 ModelScope。[PushDeer](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/pushdeer.py#L183-L218) 可将消息送到配置的服务。原 HTTP 客户端对部分连接异常及服务端错误会重试，写请求缺少回执时不能直接沿用这种策略。

## 复验方法

本机为 Windows、PowerShell 7、CPython 3.13.5 x64。原生环境缺后端依赖，未运行完整 Python 3.15 服务。使用 [replay.py](../../tools/p0/reference/yuketang/replay.py) 直接运行已读过的原模块，每种模式一个进程。它只从本地归档读取白名单中的 8 个模块、依赖清单、原测试和两份翻译文件，先核对文件名与内容的组合 SHA-256 再放入全新临时目录。校验不符时停止，不能把校验值直接换成新版本。

从仓库根目录运行。仅缺少归档时需要从 GitHub 获取固定提交，已有归档时可完全离线。

```powershell
$ErrorActionPreference = 'Stop'
$base = Join-Path $PWD '.local/research/ykt-helper'
$archive = Join-Path $base 'reference.zip'
if (!(Test-Path -LiteralPath $archive -PathType Leaf)) {
    New-Item -ItemType Directory -Path $base -Force | Out-Null
    $revision = '25602183dadffa1bc5fe3b42f5780c562ed994b2'
    Invoke-WebRequest -Uri "https://codeload.github.com/dvdsanyi/Yuketang-Helper-Web/zip/$revision" -OutFile $archive
}
python -I -S -B ./tools/p0/reference/yuketang/replay.py upstream
if ($LASTEXITCODE) { throw 'Upstream check failed' }
python -I -S -B ./tools/p0/reference/yuketang/replay.py events
if ($LASTEXITCODE) { throw 'Replay check failed' }
```

- `upstream` 以原入口执行 [tests/test_reliability.py](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/tests/test_reliability.py)，保留作者自带的内存 HTTP、题目、AI 与线程测试。覆盖成功、异常、超时、手工已答、重复帧、课程开关、连续轮询失败、文案等。上游测试里的提交只进入内存列表。
- `events` 运行原始缓存、配置写入、轮询、课程筛选、课堂线程、签到判断、事件分发及日志回读。HTTP 和 WebSocket 使用内存替身，弹幕和红包的最终动作替换为计数信号。题型全部关闭。一次轮询使用合成等待器，未验证生产间隔和真实连接时序。
- 两种模式均禁用第三方站点包，覆盖配置目录，拦截套接字、子进程和越界文件操作。替代了 requests、websocket、platformdirs 以及 Pydantic 的默认值与字典转换，未验证 Pydantic 校验、FastAPI 路由、真实 TLS 或浏览器。最初清空全部环境导致 Windows 的 `_overlapped` 扩展加载失败，已保留 `SystemRoot` 并重新通过。审计钩子为已审查代码额外设防，不能用于运行任意不可信软件。

两次独立命令的成功输出如下。

```text
YKT_HELPER_UPSTREAM_OK checks=39 socketAttempts=0
YKT_HELPER_EVENTS_OK checks=43 courses=2 active=2 simulatedHandshakes=1 events=7 independentReceipts=0 socketAttempts=0
```

## 本机观测与现场缺口

| 核验环节 | 原函数与合成观测 | 现场结论 |
| --- | --- | --- |
| 课堂日志 | 本轮没有调用网页版日志。[已有早课记录](yuketang-p0.md#本次课的入口与回执)曾在学习日志发现正在上课，课程列表当时没有提示。点击后仍在日志，课后用户确认无本次入课记录 | 早课能发现开课，该入口当时未入课。未在本轮重试 |
| 课程匹配与账号 | [缓存刷新](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/auth.py#L56-L100)区分同名两班，失败后保留旧值。两个合成域返回同一用户编号时，原账号被更新并沿用已有设置。临时配置中可直接读回模拟会话和两种密钥占位值 | 真实学校的标识唯一性未知。绑定必须包含平台域、本人、班级和课次。旧缓存不能单独证明当前状态 |
| 发现开课 | [Monitor](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/monitor.py#L90-L195) 对两条同名活动只启动启用班级的线程。重复轮询仅一次模拟握手。若同课次编号换班，已登记对象仍保持原班，未重新绑定。默认轮询 30 秒，连续三次业务拒绝会走会话过期处理 | 班级名、课次号或 `lesson_start` 均不能单独证明进入。真实数据源的权限、字段、延迟及失效表现待验 |
| 入课 | [start_lesson](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/lesson.py#L127-L164) 在实时连接前就发起签到。替身捕获一次课堂握手，账号和课次符合预期 | 无真实入课。把该函数用作被动监听也会触发有副作用的尝试 |
| 本人签到回执 | [原判断](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/lesson.py#L217-L247)在业务码为零但无令牌时报告失败，业务码非零但有令牌时仍报告成功。后一项是人为制造的矛盾样本 | 独立回执 0。尚无证据表明平台会返回这种矛盾组合，也不能把令牌、握手、本地事件或其他课次记录记成本人已签到 |
| 收到事件 | [分发函数](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/lesson.py#L695-L777) 和本地日志产生 7 条事件，依次为开课、签到判断、点名、收到题目、跳过、再次收到同题、结束。点名按姓名匹配，重复题目通知仍可能出现。默认配置下同一弹幕三次及红包帧分别触发了替身，关闭后未触发 | 无真实消息收发。姓名不能唯一证明本人，未验证真实事件的顺序、重连、题目覆盖率和答题回执 |
| 提取与提交 | 上游合成测试使用自带题目对象和假传输。新增检查只观察禁用题型后的事件 | 未提取真实题干，未核实选项映射、勾选回读、平台提交或本人回执。未向任何模型发送课程内容 |

## 交接给 01

1. **01 负责下一项 P0 验证。** 在现有 Java 只读观察器上独立设计课程绑定与开课证据。先用合成样本核对跨域同号、同名不同班、班级与课次冲突、缓存过期和切换账号。仅授权范围内的唯一匹配可发提醒，抓取失败标为未知，不能按零节课处理。
2. **01 统一协调现场验收。** 仅在另有适用授权时核对真实日志与开课提醒，记录同一时刻的班级、课次是否一致和提醒次数。接入前必须证明观察本身不会触发签到、答题、消息或红包。当前继续提示本人从官方入口进入。任何涉及写操作或新权限的部分单独确认。
3. **正式集成门槛。** 由 01 分别验收发现、本人入课、本人出勤和实时事件。成功状态须能用同一身份和课次的独立记录复查，冲突或超时保留未知且禁止自动重发。即使这些条件通过，随堂题仍须单独验收题干、选项、回读、提交及平台回执。本轮不接入第三方进程，不迁移其配置、密钥或事件文件。
