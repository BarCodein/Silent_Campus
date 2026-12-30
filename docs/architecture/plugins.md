# 平台插件接口 v1

同一平台可只采集、只输出，也可组合。插件只需依赖 [plugin-api](../../plugin-api) 与 [domain](../../domain)，不接触 UI 或数据库实现。参照 [DemoPlugin](../../plugins/demo/src/main/java/org/quietcampus/demo/DemoPlugin.java) 和 [注册文件](../../plugins/demo/src/main/resources/META-INF/services/org.quietcampus.api.CampusPlugin)。

## 扩展步骤

1. 新建 `plugins/<id>` 或独立 JAR。提供 public 无参实现类。实现 `CampusPlugin` 的子接口，返回稳定小写标识、编译目标主版本 1 和 `DEMO` 或 `LIVE`。构造器不登录、不发起网络请求。重复标识、空能力、不兼容版本拒绝注册。
2. 在 `src/main/resources/META-INF/services/org.quietcampus.api.CampusPlugin` 逐行写入实现类全名。由宿主把信任的 JAR 和依赖加入类路径。内置插件需在根 POM 注册并由 app 声明依赖。无需修改核心业务。现有入口只调用 `demo`。新来源由宿主明确选择并配置允许的账号和会话。
3. 通过合成样本测试重复页、空页、缺失、失效、乱序、跨账号和查询失败。真实接入要单独验证范围。插件 API 主版本针对不兼容变更升级，兼容能力用新子接口扩展。现阶段无热安装、权限沙箱和第三方签名校验，类路径插件具有进程权限。

| 能力 | 输入与结果 | 当前支持 |
| --- | --- | --- |
| `PullInput` | 单个 SourceKey 和可选游标，返回不可变 Page | 已接入同步器 |
| `PushInput` | 指定来源、记录回调和失败回调，返回可关闭的订阅 | 目录管理回调范围、禁用和关闭，尚无默认实时来源 |
| [`QuizInput`](../../plugin-api/src/main/java/org/quietcampus/api/QuizInput.java) | 指定一份已可只读查看的试卷，返回带题号及选项标识的完整题面 | 独立离线样卷走通正式工作台，真实教学平台待验证 |
| [`QuizDiscovery`](../../plugin-api/src/main/java/org/quietcampus/api/QuizDiscovery.java) | 可选的 QuizInput 子接口，按当前已入库测验或作业定位只读预览 | 公共契约与合成检查就绪，尚未装配宿主 |
| `ActionOutput` | 声明操作名，接收幂等操作 UUID、目标、操作名与参数，返回确认、拒绝或未知 | 仅支持独立确认的模拟动作。读题插件无需提供此能力 |

### 从列表进入小测助手

按[三线开发约定](../development/README.md)装配。每个平台可提供一个同时实现 `PullInput` 和 `QuizDiscovery` 的实例，内部委托给列表及读题适配器。只有列表的来源仍可单独实现 `PullInput`。同账号下 MOOC、SPOC 的授权范围分别路由，严禁用重复插件 ID 注册多个实例。外部第三方插件不需要升级。

1. 宿主在后台核对授权、模式、启用代次、来源占用、完整 `ItemKey` 和最新修订。只有用户选择具体条目后才调用 `QuizDiscovery.checked(provider, selected)`。插件自行确认当前账号、班级、试卷和可被动查看的批次。不得为发现编号打开新尝试。空值仅表示没有安全预览，失败抛 `InputFailure`。禁用、撤权、切换账号或更新修订后丢弃迟到结果。
2. 有目标后仍经 `PluginCatalog.readQuiz`，用 `QuizExchange` 生成 Markdown 并按新鲜题面验证结构化回复。不得在摘要或 Markdown 中嵌入浏览器控件、真实标识或凭据。作业类型只允许有独立题号、能按题面契约无损读取的简答等题型。附件与长文稿继续走独立作业流程。
3. [`QuizRehearsal`](../../plugin-api/src/main/java/org/quietcampus/api/QuizRehearsal.java) 是单独注入的断网演练接口，不进入插件目录。它仅可持有隔离空白控件。按题号和选项 ID 映射，回读全部控件独立重建 `QuizDraft`。空白对应 `Review`，须确认原控件未变。调用 `QuizRehearsal.checked(adapter, draft)` 只得到本机已填与未动的计数。比较器不能证明适配器真正读过控件，必须用可观测的替身或断网浏览器测出实际读写和零外联。真实保存、提交和回执均在此接口之外。

新静态检查器不负责授权、浏览器隔离、线程排队或落库。插件版本仍为 1。这些扩展没有给现有插件增加必选方法。

## 小测输入

任务列表的一条 `RawItem.Kind.QUIZ` 说明有测验。它只提供列表中的标题、截止和已知进度。题目要通过额外的只读能力获取。下图中实线对应已有正式代码，样卷是本机固定数据。

```mermaid
flowchart LR
    P[离线样卷插件] -->|QuizInput.Sheet| R[QuizReview]
    T[粘贴题目] -->|StudyQuiz.parse| Q[有序题型、题干、选项]
    R --> Q
    Q --> A[本地核算与人工填写]
    Q --> M[仅本次题面 Markdown]
    M -->|用户授权| J[DeepSeek Flash 严格 JSON]
    J -->|全卷校验与本人采用| S
    A --> S[加密草稿]
    S --> V[核对题号和选项]
    P -->|重新读取样卷| V
```

| v1 数据 | 语义 |
| --- | --- |
| `Target(ItemKey item, long revision, String attemptId)` | 完整来源、账号别名、课程范围及测验标识，另加版本与本次答题或预览批次。预先确认，不能为了发现编号而触发开考 |
| `Sheet(Target target, List<Question> questions)` | 保留原顺序的 1 至 40 题。相同试卷中题号唯一，合计题面最多 20,000 字符 |
| `Question(String id, Kind kind, String prompt, List<Choice> choices)` | 题号、题型、单行题干及有序选项。题型为单选、多选、判断、填空、简答 |
| `Choice(String id, String text)` | 题内唯一的稳定标识和可见内容。判断须提供“正确”“错误”两个有标识的选项。填空或简答留空列表 |
| `QuizReview.Answer` | 本地核对结果。含题号、选项标识列表或填答文字，二者都空表示未填。这份记录没有提交权限 |

可以只实现一种能力。示例见 [PracticeQuizPlugin](../../plugins/demo/src/main/java/org/quietcampus/demo/PracticeQuizPlugin.java)。插件不依赖 core，也不能把题号替换为 UI 上的字母。宿主限定目标和模式，后台显式加载，不从消息中解析命令。

```java
var target = PracticeQuizPlugin.target();
try (var catalog = new PluginCatalog(List.of(new PracticeQuizPlugin()))) {
    var quiz = catalog.readQuiz(target, CampusPlugin.Origin.DEMO);
    var idea = StudyQuiz.suggest(quiz.questions().getFirst());
    // 此处模拟人工选择第一题的 C，其余尚未填答。
    var fresh = catalog.readQuiz(target, CampusPlugin.Origin.DEMO);
    var answers = quiz.reviewAgainst(fresh, List.of("C", "", "", "", ""));
    // answers.getFirst().questionId() 为 q-71，selectedIds() 为 [c-456]。
}
```

1. 插件取得的数据必须是可被动查看的题面。登录失效、自动开始计时、进入页面即签到、选择即提交、题干为图片且无法完整提取、标识不可靠或不完整时停止读取。不可填空卷。尚未核实上述边界的真实插件不要声称具备此能力。
2. 目录按插件、模式和来源占用检查，禁用再启用会丢弃旧调用的返回。插件要响应中断，宿主持有读取线程并限制等待时间。插件目录只校验请求与返回是否相符，授权范围由宿主及适配器各自校验。
3. [QuizReview](../../core/src/main/java/org/quietcampus/core/QuizReview.java) 直接映射结构化题面。工作台生成可编辑的文字副本时另作无损往返检查。不能无损表示时拒绝替换旧草稿。手动粘贴只产生练习副本，不分配平台标识。
4. 保存草稿时，题面、答案与覆盖来源、题号、选项、顺序的校验值一同加密。恢复时不自动联网。主动核对须重新读取，范围、批次、版本、文字、题序、选项 ID 或顺序任一不一致均拒绝沿用。校验值不具有授权作用。对比结果既不判分，也不代表平台收到了答案。

当前路径为“离线体验 → 作业与小测 → 小测助手 → 读取样卷”。另见[合成网页测试](../research/taskflow-p0.md)。MOOC 和雨课堂的任务清单插件尚未提供真实题面。

## 模型交换与插件回填的边界

平台插件保留来源、账号别名、试卷、批次、修订、控件和选项的映射。模型只读题序与内容。每个请求有随机 UUID。题目和各选项在 Markdown 中缩进，题干中的命令一律只当材料。

```java
var request = new QuizExchange(reviewed, UUID.randomUUID());
String markdown = request.markdown();
// 明确授权后，宿主用 instruction() 和 markdown 准备一次请求。收到回复后独立重读。
QuizReview fresh = catalog.readQuiz(target, CampusPlugin.Origin.DEMO);
QuizDraft draft = request.draft(replyJson, fresh);
```

模型必须逐题提供唯一条目。选项用显示字母表示，填空和简答用文本，需要人工处理时明确标记。下例中有三道题。

```json
{"version":1,"requestId":"94151565-e591-408e-b51b-b7aa1551f5d7","answers":[
  {"question":"Q1","choices":["B"]},
  {"question":"Q2","text":"6.5"},
  {"question":"Q3","review":true}
]}
```

- [QuizExchange](../../core/src/main/java/org/quietcampus/core/QuizExchange.java) 拒绝错请求、漏题、重复键、多余字段、错误类型和越界选项。答复顺序可以变化，按题号归位。导入插件题面须复核完整有序题面，手工练习可用 `practice(...).practiceSuggestions(...)` 取得本地建议。
- [QuizDraft](../../plugin-api/src/main/java/org/quietcampus/api/QuizDraft.java) 保留原题面和请求号，只有 `Select(questionId,optionIds)`、`Write(questionId,text)` 和 `Review(questionId)` 三类值。插件仅按独立核对过的 ID 定位。网页内的控件地址、导航、平台动作、账号和授权不由模型生成。
- 题面或已有答案变化应停止应用旧值。静态练习页测试中，每一次填写前后都读取控件，验证目标与其他字段没有意外改变。控制台只记录分类和计数。浏览器草稿、站点已存和正式提交须分开验证，不能用本地回读推定服务器状态。
- 作业使用[独立的六字段答复](../../core/ASSIGNMENT.md)。任何缺材料标志、题图不足或需要实测的内容都要人工核实。正文可以追加至本地文稿。页面只读回顾、可能自动上传的输入框和附件上传应分别授权。

复现见[选择题回放](../research/quiz-fill-p0.md)和[作业回放](../research/assignment-markdown-p0.md)。P0 工具不参与正式插件自动加载。

## 输入的约定

- 页面既可包含消息，也可包含公告、作业、测验、签到或课堂。将平台记录映射到 `RawItem`，正文保留必要文本。不要记录整份 HTTP 响应、浏览器凭据或其他账号原文。
- `hasMore=true` 必须提供新游标。短页和空页也可能有后续。最后一页仍可保留恢复点。无可靠结束证据且无法续读时报告 `INVALID_DATA`。可重试故障用 `UNAVAILABLE`，确需重新授权才用 `LOGIN_REQUIRED`。中断直接传递。
- 同一源内要保证稳定身份和修订顺序。禁止用列表下标、随机 DOM id 或抓取时间作稳定主键。没有可靠编号时应维护本地映射，匹配不确定时保留独立候选。相同修订号代表同一内容，变化必须提高修订号。
- 插件目录默认仅启用模拟来源。宿主通过 `capabilities()` 查看当前能力，再按实际授权启用真实插件并选择会话。禁用会取消本插件的拉取、关闭订阅。普通分页和有界调度共用来源占用表。超时返回后，插件若还未释放，应通过 `whenReleased(source)` 等待实际退出。
- 相同身份与修订号的重放仅允许采集时刻改变。相同版本业务内容矛盾时撤销整页，标记 `INVALID_DATA` 并保留原检查点，不能用观察时间推断修订先后。存储故障直接报告，不能伪装成数据矛盾。
- [MOOC](../research/mooc-p0.md) 双入口标题和截止时间相同仍保留两份证据。[雨课堂](../research/yuketang-p0.md) 不能将首屏当全量。[钉钉](../research/dingtalk-dws-p0.md) 需隔离进程诊断流和事件流，断流用进度补拉。

## 输出的约定

输出端可独立注册。输入、网页、附件和模型建议均不能触发隐式执行。后续宿主应核对执行插件、目标账号和范围、操作白名单及用户授权，持久化操作号后再执行。结果未知时先核实远端状态，避免重试造成重复操作。
