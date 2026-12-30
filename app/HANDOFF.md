# 01 应用集成交接

## 2026-12-30 早期演示库启动修复

原演示库和独立窗口测试库均标为 v2。原库缺少 `task_catalog`，原先的独立运行测试未覆盖这条升级路径。修复前，在原库的隔离副本和 [DemoWorkspaceTest](src/test/java/org/quietcampus/app/DemoWorkspaceTest.java) 中均复现相同启动错误。

- 入口保持为 `DemoWorkspace.load(Path)`。04 的[存储迁移](../storage-sqlite/HANDOFF.md)只对已知的早期表结构补建分页标记，保留原始记录。应用回归覆盖已有三条消息、尚未生成本地任务的旧库，首次启动后生成两项任务，再启动时任务身份和来源不变。
- 变更前后分别执行 `& ./tools/dev.ps1 verify -Module app -Offline`。修复后全工程 `verify -Offline` 通过 260 项，失败、错误、跳过均为零。`smoke -Offline` 和 `ui-smoke -Offline` 均通过。
- 先备份并校验，再用隔离副本验证两次启动。最后运行 `& ./tools/dev.ps1 demo -Offline`，确认原演示库可打开，JavaFX 窗口响应正常。只读比对备份和迁移结果，三条消息全部字段一致，现有两项任务和两条来源关联，SQLite 完整性及外键检查通过。未接入真实账号。

本轮无待协调事项。后续变更表结构时应先明确版本及升级路径，除新建空库外也要验证已有库重开。

## 正式桌面接线

- `& ./tools/dev.ps1 start -Offline` 打开选择页。无参 Main 同样先选择。practice 仅合成数据，personal 仅打开已有加密授权。demo、smoke、ui-smoke 和 task-smoke 保留旧版演示回归。生产接入前调用上下文必须已有明确授权，不把用户资料放入脚本。
- 个人账户与会话在 Windows 当前用户保护的 profile.dpapi，消息、任务、关键词和决议在专用 inbox.qc，附加 state.db 只保存匿名引用、回执和时段，应用名映射存加密库。已有库禁止重配覆盖。DWS 默认使用工作区本地工具，部署可用 QUIETCAMPUS_DWS 指定绝对路径。
- PersonalHost 使用后台串行队列，来源同步走独立调度器。PersonalTimeline 在主窗口外投影，PersonalReminders 处理去重、稍后和回执，PersonalFocus 默认不启动采样，需设置开启且专注时段生效。正常退出记录剩余时段，每分钟落一次阶段记录，中断可能损失不足一分钟。未采集真实前台应用。
- 真实双路首次增量只验证空页和重启。合成 PersonalHostTest 4 项验证状态、回执、延期、权限与存储隔离。workspace-smoke 通过，细节见 [验收计划](../docs/tasks/delivery.md)。


## 事件、标记和手工任务

- 11:01 验收。DWS Windows 进程仅关闭输入管道时仍会等待自然到期。改为 DwsEventLease，先检查当前身份与旧订阅，再通过本次 CLI 就绪行取得编号，核对类型与预览，分别停止并重新检查。绝不执行全局停止。真实两路第一次退出遗留已逐条清理。修复后同时 LISTENING，信号 0，两路 CURRENT，重开进度 3，退出复查同一身份 0 活动订阅。没有真实新投递，待自然消息验证。传输层订阅最长 150 秒，TTL 180 秒，期间只触发同一来源的历史读取，定时 120 秒兜底。发现其他占用同类型订阅或校验失败时保留轮询。
- 手工任务走 LocalTaskEditor。来源别名和私聊用户标签用 LocalGroups 加密保存，群不能设置个人角色。规则变更通过 suppressHistory 保护旧消息，临期仍独立计算。大状态使用工作区 processorState/putProcessorState。离线体验不会使用真实前台采样。

- 11:07 更新正式窗口验收。新提示语区分了确认提醒、开始及结束专注，验收按实际成功提示分别核对。workspace-smoke 构建 456 项通过。两个合成来源、五条消息、两条提取任务加一条手工任务，完成一项、修改来源显示名、暂停和恢复、确认提醒、启停专注后重开核对成功。


## 首次配置和旧库保护

- 个人工作区仅在本机配置、数据和附加状态都未创建时进入 WorkspaceSetup。用户同意前不读取目录，确认时按组织与会话 ID 复核，私聊还核对唯一联系人和会话映射。只保存选中的绑定和显示标签，标签存在密文中。新目录在同一父目录准备后发布，旧数据缺失或认证失败不能作为空库重建。
- DwsLocation 先核对显式环境变量 QUIETCAMPUS_DWS 的绝对路径与文件名。开发环境可从 Maven 类路径定位本工程工具。便携包可使用 %LOCALAPPDATA%\QuietCampus\Tools\dws.exe。不在任意进程工作目录中寻找可执行文件。
- 11:17 应用离线 verify 通过 489 项，包括首次目录同意及取消前不写入、拒绝映射改变、加密标签与原库被移走后的拒绝重建。DWS 目录 5 项使用合成响应。已有真实绑定未重新注册或扩展。
