# P0 平台接口核验

更新于 2026-12-30。以个人账号能否自动取得已有会话或在学课程任务为判断标准。乐学和延河课堂均暂缓。此轮未开始答题、提交内容、签到或发送消息。

## P1 建立期间的增量验证

- [12 月 30 日雨课堂早课](yuketang-p0.md)的学习日志显示目标课正在上课，但点击后仍停留在日志。用户课后核实无入课记录。本次未能入课及自动签到，随堂题提交 0 次。该入口目前只用于开课提醒。
- [钉钉](dingtalk-dws-p0.md)的 Java 子进程探针通过 8 项检查。CLI 版本与帮助来自真实程序，拆包、诊断流、超时回收使用合成进程。没有新增实时订阅。
- [MOOC](mooc-p0.md)双入口各有 12 项，SPOC 列表的 12 个 DOM 编号跨浏览器重启均未复现。持久化使用本地键，保留候选匹配。
- [雨课堂](yuketang-p0.md)两轮均从首屏 20 条滚动加载到 30 条。列表末尾有结束提示，历史总数未知。下表保留较早的首屏实测。

## 15 分钟验证窗口

本机北京时间 00:00 至 00:15。跨午夜指前一晚已登录的会话在零点后仍可使用，未覆盖完整 24 小时。各测试在窗口内分段运行。

| 来源 | 本轮证据 | 适用结论 |
| --- | --- | --- |
| [雨课堂](yuketang-p0.md) | 两次读取首屏 20 条日志，日期、时间、标题及出勤标签一致。试卷和线上学习返回明确空状态 | 可采集历史元数据。无新课堂样本，实时能力仍待确认 |
| [MOOC](mooc-p0.md) | 两轮复核 MOOC、SPOC，各 7 张课程卡。选中一门课双入口的 12 对任务标题和截止时间一致 | 标记候选重复。暂不自动合并提交状态，未验证不同课程任务的批量实收 |
| [钉钉](dingtalk-dws-p0.md) | 正常只读请求后访问凭据有效性恢复为真。先出现一次分页超时，复验得到 8 条且还有下页 | 无需重新登录。缺失字段和短页不代表账号过期或同步完成 |
| [QQ](qq-p0.md) | 22 项合成样本通过，覆盖预览、用户明文和机器人事件 | 仅验证本地处理逻辑。未验证客户端实际投递 |
| [微信](weixin-p0.md) | 自建控件可访问性测试和 4 项合成样本通过 | 控件不暴露语义或中间更新被覆盖时可能漏读，未接入个人微信 |

### 本地回归

在 Windows 项目根目录，使用 PowerShell 7、JDK 25 和已准备的 Playwright Java 依赖。运行 [统一脚本](../../tools/p0/Run-PlatformChecks.ps1) 默认只验证本地合成样本。可选的浏览器测试使用独立临时配置。两个命令均不读取账号会话或真实通知。

```powershell
& ./tools/p0/Run-PlatformChecks.ps1 -Offline
& ./tools/p0/Run-PlatformChecks.ps1 -Offline -BrowserFixture
```

## 平台接入概览

| 平台 | 已验证的输入能力 | 未验证与下一步 |
| --- | --- | --- |
| 钉钉 | [此前 DWS 实测](dingtalk-dws-p0.md)读到指定群与私聊历史、真实私聊推送、图片、PDF 和互动卡片 | 群订阅就绪，实际投递仍需新群消息核对。没有重复读取私人内容 |
| QQ | [腾讯 SDK](https://github.com/tencent-connect/botpy/blob/master/botpy/flags.py) 可找到群里提及机器人、单聊事件标记。[机器人文档](https://bot.q.qq.com/wiki/develop/api-v2/)介绍应用接入 | 未实收。机器人与个人账号权限不同。若目标群允许机器人，需分别测普通群消息、提及机器人、机器人私聊 |
| 微信 | [腾讯插件](https://github.com/Tencent/openclaw-weixin) 绑定后使用 [getupdates](https://github.com/Tencent/openclaw-weixin/blob/main/src/api/api.ts) 拉取。[类型声明](https://github.com/Tencent/openclaw-weixin/blob/main/src/api/types.ts) 中有可选 group_id | 未绑定或实收。字段存在不足以证明已有个人群聊可读。QQ、微信的[系统通知备用路线](messaging-p0.md)也未通过真实投递 |
| 中国大学 MOOC | [独立 Java 探针](mooc-p0.md)两次重启无界面 Chrome，均读到一门在学课的 12 项任务、截止与阶段，SPOC 源课程区也经 Java 核对 | 学生直连开放 API 权限、长期有效性与自动续期未验证 |
| 延河课堂 | [公开首页](https://www.yanhekt.cn/)此前返回 200，静态文本提示需 JavaScript | 暂缓，不纳入后续默认复验 |
| 雨课堂 | [独立 Java 复验](yuketang-p0.md)微信扫码后两轮各读取 20 条课堂标题，与小程序核对 1 条 | 当前课程试卷与线上学习为空，课后作业、截止和提交状态尚待样本 |

## 并行复验

- [雨课堂](yuketang-p0.md)的 Java 后台复验已覆盖课堂日志，第三方助手仅做源码审阅。
- [QQ](qq-p0.md)已核对官方机器人 SDK 的 7 个源码特征，未收发真实消息。
- [微信](weixin-p0.md)已核对固定版本源码并运行 4 个合成样本。该版本仅声明 direct，不能用可选群字段推断个人群可读。

## 业务响应与页面检测的区别

[MOOC 业务接口说明](https://docs.icourse163.org/api-doc/get-info.html)中的 GET /open/term/test/statistical 提供考核项目数量，GET /open/account/learned 查询学习进度。匿名无参数调用均得到 HTTP 200、JSON code=1000、缺少参数。可确认请求到达业务接口，不能验证有效凭据的权限或作业明细。未使用文档样例凭据。

在项目根目录用 PowerShell 7 执行 `& .\tools\p0\Test-PublicInterfaces.ps1`。此前 7 项符合预期，包含 2 项预期错误、3 项网页标记、2 项 SDK 源码标记。暂缓延河课堂后脚本保留 6 项。脚本不跟随重定向、不使用 Cookie、不保存响应。源码标记用于复核候选接口，无法验证实时事件投递。所有写入、提交能力均未实测。
