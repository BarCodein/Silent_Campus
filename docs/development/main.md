# Astra A · 从事项进入学习工作台

**交付目标**　打开「离线体验」，在钉钉样本之外看到两个教学来源。选一条测验，查看原始依据和题目，填写本地答案，退出重开仍能继续。用户能分清未同步、已同步、暂时失效和没有预览。个人工作区原有钉钉绑定和提醒不变。

## 所有权与起点

- 按[共同约定](README.md)，只写 `app/src`、`core/src`、`desktop/src`、`storage-sqlite/src`、`plugins/dingtalk/src` 中本场景需要的文件和 [app/HANDOFF.md](../../app/HANDOFF.md)。冻结所有 POM，保留所有公开签名。优先修改 app 和 desktop，避免顺手改动无关模块。不要协调、启动或等候其他 Agent。
- 现有入口 `WorkspaceApplication`、`PersonalHost`、`PersonalSync`、`PersonalTimeline` 依赖具体 DWS 绑定。`PluginCatalog` 已要求同一 ID 唯一且负责读取生命周期。`StudyDraftStore`、`QuizExchange`、`PersonalReminders` 和 `PrivateWorkspace` 已存在。复用其工作流程。保留已交付样本和快捷键，原有测试不因多出来源而失去断言。
- 先看[选型记录](references.md)和[插件协议](../architecture/plugins.md)。B、C 不参与本线编译。使用两个小型显式 DEMO 实现，ID 例如 `example.course`、`example.lesson`。可在离线体验中提供明确入口载入额外样本，保留默认五条消息。不能使用插件源码、实际会话或账户配置。构造演示仅需现有接口。

## 三批连续工作与验收

| 编号 | 工作 | 必须能复现的结果 |
| --- | --- | --- |
| A1 | 拆开通用来源状态与 DWS 会话细节。保留既有历史拉取与实时唤醒路径，给外部教学输入留显式注入入口 | 用同一入口接教学测验、课堂日志与旧消息。跨账号同号不串，暂停一个只影响一个。登录失败、超时、坏页和重启后保留最后成功列表，显示失败类别与上次成功时间，另一路照常刷新 |
| A2 | 教学样本走正常同步、加密仓储、任务/提醒和简报。给可预览任务明确入口，点击后在后台定位当前证据，按模式进入只读工作台 | 测验有一个任务和一条证据。重复同步不重复提醒。课堂日志有来源和时间，不凭日志显示已签到或生成作业。普通事项能在简报找到，无安全预览、撤权、延迟返回、换课或变更修订时不显示过期题面 |
| A3 | 复用 Markdown、严格 JSON 和加密草稿。以固定答复和空白替身做本地演练，界面汇报回读计数 | 选项按 ID 对应，人工留空不改动。换序、错请求、缺题、回读不符均拦截。重启恢复同一来源和同一批次的草稿，过期草稿不投递。练习成功不修改任务完成或平台状态。保留旧个人模式隔离，实际模型调用、平台写入均为 0 |

需要新接口时只做宿主内部适配，交接写最小变更建议。主流程稳定后优先验证切换来源、加载期间关窗和重启恢复。不要将课堂助手、DWS 账号、出勤或编辑器细节写入公共类型。

## 命令和交接

```powershell
git status --short
& ./tools/Test-DevelopmentLane.ps1 -Lane main
# 完成修改后
& ./tools/Test-DevelopmentLane.ps1 -Lane main -Delivery
& ./tools/dev.ps1 workspace-smoke -Offline
git diff --check HEAD -- app core desktop storage-sqlite plugins/dingtalk
git status --short
```

最后的窗口命令仅跑应用依赖和合成工作区。补充可重复的 JavaFX 检查覆盖新路径，说明怎样在现有脚本运行或提供独立启动命令。交接写三步用户操作、每个验收编号的测试和未测项。若新功能只在测试类中可用，标为未完成。
