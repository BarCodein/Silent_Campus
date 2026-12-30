# 第三轮 · 钉钉消息中心与真实教学接入

**准备阶段，须等用户明确批准第三轮开工。** 先交付可以在本人电脑上试用的钉钉消息中心。教学平台各自修复第二轮真实目录失败，个人 QQ 和微信只做技术验证。原基线 `c7a6dcf`，开工时统一用包含本任务书的同一 HEAD，四线记下完整提交号。本页同时给出所有跨线约定，未列出的公共接口保持原样。

| 线 | 任务与优先成果 | 独立期允许写入 | 证据入口 |
|---|---|---|---|
| Astra A | [主程序与钉钉](main.md) · 会话管理、通知和可启动的试用版 | `app/src`、`desktop/src`、`core/src`、`plugins/dingtalk/src`、`app/HANDOFF.md` | main · `org.quietcampus.app.DingTalkCenterTest` |
| Astra B | [中国大学 MOOC](mooc.md) · 近代物理公开课清单 | `plugins/mooc/src`、`plugins/mooc/HANDOFF.md` | mooc · `org.quietcampus.mooc.MoocDirectoryTest` |
| DPSK C | [雨课堂](yuketang.md) · 日志、开课提示 | `plugins/yuketang/src`、`plugins/yuketang/HANDOFF.md` | yuketang · `org.quietcampus.yuketang.YuketangDirectoryTest` |
| DPSK D | [QQ 与微信](personal-im.md) · 个人消息接口可行性 | `tools/p0/personal-im/`、`docs/research/personal-im.md` | `PersonalImCheck --synthetic` |

[给 B 的启动词](prompts/mooc.md) · [给 DPSK C 的启动词](prompts/yuketang.md) · [给 DPSK D 的启动词](prompts/personal-im.md)。A 直接执行主线任务书。开工后 A 仅启动一个独立 B 会话，两个 DSH 由用户分别启动。旧会话与排程不唤醒。

## 共享技术边界

- 冻结 `domain`、`plugin-api`、`storage-sqlite`、所有 POM、构建脚本和其余目录。构建生成物仅写忽略目录。A 的隔离快照使用本线四个源码目录和 HEAD 上的教学插件。B、C 各自只依赖冻结的 API。D 使用独立 JDK 探针，不参与正式构建。
- 输入沿用 [CourseConnector](../../../plugin-api/src/main/java/org/quietcampus/api/CourseConnector.java) 与[第二轮契约](../round2/README.md#冻结的工程接口)。保留原无参构造器、DEMO 和可选驱动。目录用 `match(Selection)`，身份复核后才能 `open(Context)` 和 `pull(SourceKey, Optional<String>)`。只读、无输出。未知状态不写成空清单。没有成功持久化的页不推进游标。
- B、C 分别在已有公开工厂增加静态方法 `public static MoocConnector withDiagnostics(java.util.function.BiConsumer<String,Integer> sink)` 和 `public static YuketangConnector withDiagnostics(java.util.function.BiConsumer<String,Integer> sink)`。默认构造无输出。A 在集成阶段从 `CourseDirectoryCheck` 调用，独立期不要跨模块引用新方法。每个入口单独创建收集器。
- 诊断回调只能用固定大写键和非负整数。进入阶段发 1，允许的键为 `PROFILE`、`LAUNCH`、`HOME`、`DIRECTORY`、`IDENTITY`、`CANDIDATE`、`DETAIL`、`RECORDS`、`CLOSE`。计数键为 `BLOCK_DOCUMENT`、`BLOCK_METHOD`、`BLOCK_RESOURCE`、`BLOCK_SOCKET`、`MATCH_COUNT`、`ROW_COUNT`、`TIMEOUT`。计数按增量汇总，只统计目标课程。终态仍使用原 InputFailure 原因或中断。回调异常不改变授权和读取结果。禁止任意动态键、地址、请求内容、身份、标题、异常正文和页面快照。断言超时能看到最后进入的业务阶段及关闭结果。
- B、C 在各自的测试包提供同名独立入口 `DirectorySmoke`，默认无参数只运行合成自检，`--directory-only` 仅对自己平台的本机专用目录核对候选，严禁打开详情。仅 A 本机在审查后运行涉及真实数据的模式，统一入口与独立入口二选一，禁止重复访问。详情验证由 A 复用正式工作区的二次确认，不新增第二套账号输入。禁止把身份、凭据、任意 URL 或 profile 路径放入命令行。

## 授权与交接

- **SPOC 暂停。** 近代物理只核对 `section=mooc`，不访问 SPOC 页签，不补拉、不以 SPOC 数据替代公开课结果。现有 `CourseDirectoryCheck --authorized-directory-only` 会遍历全部入口，本轮禁止直接运行。A 须先限制入口并用离线替身确认对 `spoc` 的调用为零，或使用 B 的 MOOC 专用 `DirectorySmoke`。保留已有代码、绑定和历史数据，SPOC 不作为本轮交付条件。

- 开发期间可读公开资料。DSH 只读任务所需的筛选材料、公共源码和合成样本，不读取整库、未提交研究、真实浏览器目录、聊天、应用库、密钥、个人笔记或其他会话。工具可使用现有构建缓存。不要把真实信息或私有材料带到模型、第三方代码和报告。B、C 可在隔离空目录对合成页面验证浏览器，禁用真实网络。
- A 可按原授权在本机只读验证既有钉钉会话。仅在相应工厂交付且审查通过后，A 核对近代物理 MOOC 公开课、雨课堂大学物理指定班级。每个平台独占一个专用浏览器目录。绑定、清单与日志只在本人授权的加密库保存。本轮不取真实题面，不做任何入课、签到、计次、答题、平台写入或外发。登录失效、需新范围及新权限时停在相应步骤，把最小需求集中交用户。QQ、微信未获真实读取授权。
- 各线先引用既有调研与选型证据，研发受阻就转到本线下一项。无例行消息或共享进度文件。B 完成后只向 A 汇报一次。C、D 由用户通知。交接写基线、授权路径、复现命令、结果、失败阶段、未验能力和后续最小动作，按任务编号标 PASS、PARTIAL、BLOCKED。合成、离线浏览器、实站目录、实站清单和重启分别计证。源码阅读不计为程序运行。

## 时间与验收

独立工作预算约 45–60 分钟。开工前记录 `git status --short`。A、B、C 在根目录执行下列命令，把 main 换成本线名。前后各一次，中途只跑相关测试。D 按自己的任务书执行，无需重复构建 Maven。

```powershell
& ./tools/Test-DevelopmentLane.ps1 -Lane main
# 独立开发完成时
& ./tools/Test-DevelopmentLane.ps1 -Lane main -Delivery
```

结束检查 `git diff --check HEAD -- 本线目录`、新增文件清单和 `git status --short`。三条工程线报告位于各自模块 `target-lane-report/verification.json`。D 的报告在 `tools/p0/personal-im/target-lane-report/`。不手填、不提交报告。不要提交、暂存、切分支或推送。

**A 的集中验收预算约 5–10 分钟。** 已交付线的静态审查和权限核对可提前进行。只有本线报告过期才补测本线。不得因 D 研究受阻推迟钉钉试用。按以下顺序收尾。

1. 在原 HEAD 执行 `& ./tools/Test-DevelopmentLane.ps1 -Lane main -CheckReport -Delivery`，同样核对 mooc 和 yuketang。D 用 `& ./tools/Test-ImResearch.ps1 -CheckReport`，仅读取报告和摘要。另人工检查新增源码、目录范围、插件请求与关闭、敏感数据及实际入口。新报告不接受旧轮次的测试类。
2. 只对合并后的源码跑一次 `& ./tools/dev.ps1 workspace-smoke -CourseWeb -Offline`。复用这次编译产物做必要的无驱动和手工窗口检查。MOOC 公开课与雨课堂可并行核对，先定位失败阶段。每次重试须已有明确修正，失败不循环刷新。需要本人或额外时间则先交付 A 并注明限制。
3. 分开报告实际收到的消息、清单、日志、空目录证据及失败，汇总每线耗时。只由 A 在各线基线核验后按路径本地提交，不推送。未完成线保留工作树。无关的安装器、归档、全平台重复回归和长时间运行留到交付阶段。
