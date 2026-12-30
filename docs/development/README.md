# QuietCampus · 三条独立开发线

> 此页记录第一轮。[第二轮](round2/README.md)、[第三轮](round3/README.md)、[第四轮](../agents/ACCEPTANCE.md)和[第五轮](../agents/round5/ACCEPTANCE.md)均为历史。最新分工和启动条件见[第六轮协作入口](../agents/round6/README.md)。

**三线阶段已结束。** 用户批准后转入单线集成。主体、MOOC、雨课堂独立交付分别保存在 `7015a9a`、`c1ec41a`、`6815d78`。新教学插件现已纳入默认构建，仅在离线体验中启用。见[联调交接](../../app/HANDOFF.md)和[演示步骤](../delivery/windows.md#从课程任务进入练习)。下文保留从技术基线 `8abcdbe` 开始的历史分工、构建边界和共同验收样例，不作为再次启动或开通实站的指令。

## 这一轮要给使用者带来什么

每天打开桌面时，能看出哪些事情需要今天办、哪些平台最近确实查过。选中任务才读题，判断不出时明确提示缺什么。分开显示“本地草稿”“网页已经填写”“平台已存”和“提交已确认”。优先打通可核查的只读路径，继续用现有钉钉来源，保留及时提醒、简报和专注流程。

| 线 | 交付场景 | 阅读和启动 | 唯一交接文件 |
| --- | --- | --- | --- |
| Astra A · 本对话 | 离线工作区同时展示现有消息和两类教学样本，从任务进入只读预览，重启后找回草稿 | [任务与验收](main.md) · [启动词](prompts/main.md) | [app](../../app/HANDOFF.md) |
| Astra B · 另一对话 | MOOC 与 SPOC 保留两套状态，测验可安全提取时生成题面，在断网控件上逐题回读 | [任务与验收](mooc.md) · [启动词](prompts/mooc.md) | [mooc](../../plugins/mooc/HANDOFF.md) |
| DPSK C · 用户的 DSH | 区分课堂日志、开课、入课、出勤和随堂题，重复事件只提示一次，固定答案在本地替身回读 | [任务与验收](yuketang.md) · [复制给 DSH](prompts/yuketang.md) | [yuketang](../../plugins/yuketang/HANDOFF.md) |

三条都是开发线。没有第四个协调进程，A 不派活给 B/C。开工前参阅[选型和实测依据](references.md)、[插件 v1](../architecture/plugins.md)、[协作规范](../../AGENTS.md)。用户手动复制 C 的启动词，在 DSH 监督，结束后只需通知完成。B 也直接留档。没有逐项消息、自动续跑或轮询其他对话。

## 冻结边界

| 构建入口 | 本线组件及外部依赖 | 可共同依赖的项目模块 |
| --- | --- | --- |
| A · `app` | core、desktop、storage-sqlite、dingtalk、demo | plugin-api v1、domain |
| B · `plugins/mooc` | Playwright 1.55.0 | plugin-api v1、domain |
| C · `plugins/yuketang` | Gson 2.12.1 | plugin-api v1、domain |

- A 可写 `app/src`、`core/src`、`desktop/src`、`storage-sqlite/src`、`plugins/dingtalk/src` 中本任务所需的文件。优先只在 app 改装配，公共签名保持兼容。B、C 仅写各自 `plugins/<id>/src`。另各写指定 HANDOFF。两插件的 Java 源码与合成测试分别置于 `org.quietcampus.mooc`、`org.quietcampus.yuketang` 单层包中，以匹配课程源码白名单。测试数据用代码内构造的合成片段。
- 全部 POM、根构建、`domain`、`plugin-api`、`plugins/teaching`、`plugins/demo`、`tools`、公共文档、发布脚本及其余路径只读。原教学模块保留列表、游标、投影和浏览器测试作为对照，集成时决定替换哪一段。不要复制整套旧浏览器或在新插件引用旧实现。旧 P0 和本地个人文件可能已有未提交变更，绝不清理、纳入提交或当作独立构建依赖。
- 各线用各自 Maven 输出和临时测试目录。可选 profile 分别为 `mooc`、`yuketang`，只有旧模块使用 `teaching`。主程序没有新插件的编译依赖。平台构建仅带共享的 domain 和 plugin-api，主程序编译失败不阻断平台测试。构建缓存由工具使用。工作目录共享，路径规则及检查脚本不能提供操作系统级隔离。
- 不改 Git 索引、分支或其他线的代码，不提交、不推送。每条线只向自己的文档追加一次完整交接，长任务可在同一节更新检查点。接口不够时先做内部适配，交接写最小签名、原因和失败用例。确有隐私、损坏或外部副作用风险才立即停下相关操作并报告。完成任务清单后停止。

## 交付接口

| 环节 | 谁负责 | 不变量 |
| --- | --- | --- |
| 注册和调度 | 宿主按模式、授权范围和启用代次路由，插件核对自身绑定 | 每个插件 ID 一个实例，可管理多个明确绑定的 `SourceKey`。同平台多个入口保留独立 scope、游标和失败状态。旧、新同 ID 实现不可同时注册 |
| 列表 | 插件实现 `PullInput.pull(source,cursor)` | 已验证的只读输入转成 `Page`。`ItemKey` 覆盖平台、账号、范围、本地任务号。改期和作业阶段独立处理。只用已提交游标续拉，重放不变，失败不推进；缺失不推定删除 |
| 任务 | 宿主使用 `RawItem` 和现有规则 | `QUIZ`、`ASSIGNMENT` 是任务证据。`LESSON` 仅课堂线索。`Progress.UNKNOWN` 不算完成。没有稳定跨入口任务号时不自动合并状态，局部异常保留上次成功数据 |
| 预览 | 插件可同时实现 `QuizDiscovery extends QuizInput` | 用户明确选择当前测验或作业后由宿主调用 `QuizDiscovery.checked`。插件从已核对的记录定位被动预览。`Optional.empty()` 表示无安全入口，登录失效、解析失败、读取中断单列。课堂日志不能用作题号 |
| 交换 | 宿主调用 `PluginCatalog.readQuiz`、`QuizReview`、`QuizExchange` | 题面为 `Sheet`，给模型的输入为 Markdown，回复是固定 JSON。重新读回整份题面并复核请求号后生成 `QuizDraft`。插件只收本地类型，不解析模型文字。图片或公式缺失时不给出残缺整卷 |
| 试填 | 插件单独提供 `QuizRehearsal`，仅离线演练 | 由本地空白副本按 ID 找控件，回读后重建新草稿，`checked` 检查请求、批次、整卷、未动项和答案。只显示本地计数，禁止把结果写成服务器状态。`ActionOutput` 和真实授权路径不变 |

各平台交付一个能由测试显式创建的入口，建议命名 `MoocPlugin`、`YuketangPlugin`，构造器注入数据提供者、允许的来源和 `Clock`。样本实现使用 `DEMO`，没有默认登录或自动发现。参数的内部类型归各插件，本轮无需为它们约定共享配置类。交接给出可编译的构造示例及关闭方式。将来接入 LIVE 必须另验。

## 三线都要重现的最小样例

每条线在自己的测试中构建这份合成输入，使用本线插件 ID、账号别名 `sample`、范围 `class-a`、任务键 `quiz-7`、修订 `2`、预览批次 `preview-a`。若本地键由适配器生成，则固定相同输入并检验它在两轮间稳定，交接注明生成规则。题序故意不按 ID 排列。

| 位置 | 题号与类型 | 题面和选项，括号内为本地 ID | 预期草稿 |
| --- | --- | --- | --- |
| Q1 | `q9` SINGLE | 二加三等于多少？ A 四 (`c8`)，B 五 (`c1`) | Select q9 → c1 |
| Q2 | `q2` MULTIPLE | 选出偶数。 A 二 (`n5`)，B 三 (`n7`)，C 四 (`n3`) | Select q2 → n5、n3 |
| Q3 | `q6` SINGLE | 需要核实吗？ A 是 (`yes`)，B 否 (`no`) | Review q6，两个选项都保持空白 |

A 通过 `QuizExchange` 用以下固定回复验证 Markdown 和题号归位。B、C 直接构造对应类型，不消费这段 JSON。三线都需读回已填 2 题、未动 1 题。若换成另一账号、另一批次或交换 Q1 的选项顺序，旧草稿必须在第一次改动前被拦下。每条线在交接标注对应测试名。

```json
{"version":1,"requestId":"843195ab-19e9-4ce5-a0cc-f9739bd7f9b8","answers":[
  {"question":"Q2","choices":["A","C"]},
  {"question":"Q3","review":true},
  {"question":"Q1","choices":["B"]}
]}
```

## 自测与交接

在仓库根用 PowerShell 7 运行本线命令。基线去掉 `-Delivery`，结束时加上。脚本调用 `tools/dev.ps1 verify -Module … -Offline`。同一条命令不能并发执行两次。

```powershell
& ./tools/Test-DevelopmentLane.ps1 -Lane main -Delivery
& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Delivery
& ./tools/Test-DevelopmentLane.ps1 -Lane yuketang -Delivery
```

脚本检查冻结文件相对 HEAD 的变化、清洁构建、模块测试数和交付时的实现产物。它不判定功能达标，也不能发现所有越界改动。开工和收尾用 `git status --short` 对照，交付时逐条填自己的验收表。`ownTests` 只数目标模块，`contractTests` 是三线重复执行的公共测试。不能三倍计数。不要为通过检查编写空类或无断言测试。

交接只含非敏感信息。记录基线、改动路径、验收编号与测试名、环境和命令、通过/失败/跳过、可复现步骤、独立入口、风险、未测范围及下一阶段的最小接口请求。分别标明静态审阅、本机合成、断网控件、实站只读、真实写入和平台独立回执。没有测试的一律写未测。

## 准备阶段实测基线

2026-12-30，Windows，代码提交 `8abcdbe`。三个命令同时启动，主程序构建 706 项通过（app 自身 95 项），两个平台各执行公共契约 7 项、自身 0 项。交付检查分别拒绝两个空模块，冻结检查也拒绝了未提交的公共接口修改。当前状态是可以开工，不能据此声明平台验收通过。

- 从该提交导出源码后，在新目录执行 `Test-CourseSource.ps1 -Teaching`，11 模块 746 项、跳过 0，外部示例 JAR 的输入、输出和重载通过。新平台模块只占构建入口。746 项含上述 706 项和旧教学模块 40 项。
- `workspace-smoke -Offline` 使用合成来源、隔离库和测试回复。工作区、扩展示例和学习窗口通过，学习窗口 130 项检查。独立用本页 JSON 调用已有 `PluginCatalog`、`QuizExchange` 与新接口，乱序回复正确还原为两项已填、一项未动。这个对照只验证了数据约定，真实控件由各线另行证明。
- 开源离线实跑和证据范围见[选型记录](references.md)。此轮没有开始三线业务实施、登录真实平台、提交作业、调用模型或重启旧自动化。

## 下一阶段才做的事

1. 用户确认三线结束后核对各交接与工作树，分路径保存版本。先接入一个教学来源，验收后再接第二个，保留钉钉独立运行。旧同 ID 适配器停用后才启用新实例。对照旧游标、授权与历史，禁止静默迁移或覆盖。
2. 测试正式宿主与实际插件的列表、失败、重启、选题、离线回读。按允许范围单独做实站只读核对，条件不足只保留测试入口。课程信息不自动发送给模型。任何计次、自动保存、入课、签到、提交都按具体授权另验。旧测验的未知结果不重试。
3. 全部组装后再做全工程验收、断网窗口、安装与源码解压重建。只有稳定可复查的证据才把对应能力标为实站可用。课程提交和个人使用的长期标准仍按[交付计划](../tasks/delivery.md)执行。
