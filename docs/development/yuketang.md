# DPSK C · 雨课堂插件

**交付目标**　给定已筛选的合成课堂清单和事件，可靠识别“我的班正在上课”和“出现了可回顾的题”。能区分历史、当前、重复、未知和本人出勤证据。演练一题从事件到结构化题面、固定草稿和本地读取结果。

## 工作环境

- 用户亲自监督原生 DSH。工作目录为 `D:/codes/SilentCampus`。只写 `plugins/yuketang/src`、[plugins/yuketang/HANDOFF.md](../../plugins/yuketang/HANDOFF.md)，包 `org.quietcampus.yuketang`。POM 已提供 plugin-api、domain、Gson 2.12.1、JUnit 5。使用 Java 21、UTF-8、注入 Clock 和 ZoneId。测试只用临时内存、合成 JSON、合成页面数据和可控事件源。
- 先读[本轮约定](README.md)、[开源选型](references.md)、[上游回放](../research/yuketang-helper-runtime.md)、[日志及题面](../research/yuketang-quiz-p0.md)、[插件接口](../architecture/plugins.md)。只读 `plugin-api/src`、`domain/src` 中需要的公开类型。仓库原有未提交的 `tools/p0/yuketang`、`docs/research/yuketang-p0.md` 等不是本线工作，勿还原、编辑、引入或提交。
- 上游项目的登录、恢复会话或启动监控就可能触发真实动作。不要运行、复制或接入 Python 助手。不访问 `.local`、个人配置、凭据、数据库、用户日志或真实页面。不调用应用的 DeepSeek、其他模型或付费接口，不启动浏览器、网络服务、实时订阅或真实提交。构建工具可自行使用本地 Maven 缓存。

## 连续任务与验收

| 编号 | 交付 | 必须覆盖 |
| --- | --- | --- |
| C1 | `yuketang` 单一入口实现 `PullInput`。只读注入历史日志、在课发现及分页证据，构造有序、可恢复的 `RawItem` | 20 条再加 11 条和明确结束标记，重复页、加载失败、会话失效、明确未发布、结束标记缺失。不同平台部署域、账号、班级、课次的同名同号不串。历史日志只出 `LESSON`。无完整范围的发现不能触发个人提醒。重启重放保持键和修订 |
| C2 | 用注入的合成事件推进本地课堂状态，区分开课、本人入课、出勤、随堂题、结束 | 正常顺序、乱序、重复、断流重连、身份切换、旧课次晚到和中断关闭。不同课的同题号不混，重复题帧只形成一次有效提示。姓名、登录态、课堂令牌、连接、题目事件都不证明本人已签到。失败业务码附令牌、无回执、回执冲突保留失败或未知。只有同一身份与课次的独立出勤记录可确认。核对不触发任何外部动作 |
| C3 | 对能安全回顾的独立 `QUIZ` 记录实现 `QuizDiscovery` 和 `QuizInput.read`，用 `QuizRehearsal` 在断网内存控件中核对结构化回填 | 最少一题单选和一题多选。按课次、题号、页面和选项身份映射。重复题号、页面与题号矛盾、选项重排、图题缺失、超时、已作答、未结束或选择即提交时拒绝。固定 `Select` 与 `Review` 分别验证回读和保持未动。题目不能从日志标题推断。网络、外部消息、签到、交卷、红包均为 0 |

事件先用本地可观察的输入替身，生产代码独立实现解析、校验和去重。对未确认的上游字段明确标为合成协议，保留运输适配边界，禁止宣称实站字段已核准。无需引入 WebSocket 客户端或修改通用 `PushInput`。模型与 Markdown 转换归 A，本线返回有稳定 ID 的 `Sheet`。交付一个从列表选中真实返回键、定位、读取、固定答复到内存回读的可执行 JUnit 示例。

```powershell
git status --short
& ./tools/Test-DevelopmentLane.ps1 -Lane yuketang
# 完成修改后
& ./tools/Test-DevelopmentLane.ps1 -Lane yuketang -Delivery
git diff --check HEAD -- plugins/yuketang
git status --short
```

每批可用 `& ./tools/dev.ps1 test -Module plugins/yuketang -Offline` 定位失败。不要放宽断言或复用其他构建输出。交接列 C1 至 C3 对应测试、真实协议缺口、输入样例和关闭行为，并明确开课、入课、出勤、收到事件、题面与回读六项独立证据。完成后向用户回报交接文件位置并停止。
