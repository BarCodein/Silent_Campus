# 平台插件接口 v1

同一平台可只采集、只输出，也可组合。插件只需依赖 [plugin-api](../../plugin-api) 与 [domain](../../domain)，不接触 UI 或数据库实现。参照 [DemoPlugin](../../plugins/demo/src/main/java/org/quietcampus/demo/DemoPlugin.java) 和 [注册文件](../../plugins/demo/src/main/resources/META-INF/services/org.quietcampus.api.CampusPlugin)。

## 扩展步骤

1. 新建 `plugins/<id>` 或独立 JAR。提供 public 无参实现类。实现 `CampusPlugin` 的子接口，返回稳定小写标识、编译目标主版本 1 和 `DEMO` 或 `LIVE`。构造器不登录、不发起网络请求。重复标识、空能力、不兼容版本拒绝注册。
2. 在 `src/main/resources/META-INF/services/org.quietcampus.api.CampusPlugin` 逐行写入实现类全名。由宿主把信任的 JAR 和依赖加入类路径。内置插件需在根 POM 注册并由 app 声明依赖。无需修改核心业务。现有入口只调用 `demo`。新来源由宿主明确选择并配置允许的账号和会话。
3. 通过合成样本测试重复页、空页、缺失、失效、乱序、跨账号和查询失败。真实接入要单独验证范围。插件 API 主版本针对不兼容变更升级，兼容能力用新子接口扩展。现阶段无热安装、权限沙箱和第三方签名校验，类路径插件具有进程权限。

| 能力 | 输入与结果 | 当前支持 |
| --- | --- | --- |
| `PullInput` | 单个 SourceKey 和可选游标，返回不可变 Page | 已接入同步器 |
| `PushInput` | 指定来源、记录回调和失败回调，返回可关闭的订阅 | 已定义，待实现生命周期管理 |
| `ActionOutput` | 声明操作名，接收幂等操作 UUID、目标、操作名与参数，返回确认、拒绝或未知 | 仅契约，宿主不执行 |

## 输入的约定

- 页面既可包含消息，也可包含公告、作业、测验、签到或课堂。将平台记录映射到 `RawItem`，正文保留必要文本。不要记录整份 HTTP 响应、浏览器凭据或其他账号原文。
- `hasMore=true` 必须提供新游标。短页和空页也可能有后续。最后一页仍可保留恢复点。无可靠结束证据且无法续读时报告 `INVALID_DATA`。可重试故障用 `UNAVAILABLE`，确需重新授权才用 `LOGIN_REQUIRED`。中断直接传递。
- 同一源内要保证稳定身份和修订顺序。禁止用列表下标、随机 DOM id 或抓取时间作稳定主键。没有可靠编号时应维护本地映射，匹配不确定时保留独立候选。相同修订号代表同一内容，变化必须提高修订号。
- [MOOC](../research/mooc-p0.md) 双入口标题和截止时间相同仍保留两份证据。[雨课堂](../research/yuketang-p0.md) 不能将首屏当全量。[钉钉](../research/dingtalk-dws-p0.md) 需隔离进程诊断流和事件流，断流用进度补拉。

## 输出的约定

输出端可独立注册。输入、网页、附件和模型建议均不能触发隐式执行。后续宿主应核对执行插件、目标账号和范围、操作白名单及用户授权，持久化操作号后再执行。结果未知时先核实远端状态，避免重试造成重复操作。
