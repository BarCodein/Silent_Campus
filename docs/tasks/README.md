# 开发任务索引

**[第十六轮验收](../agents/round16/agent-a/REPORT.md)**　第三周实站核对本人、测验标题后，等题面超时。未交卷，扣次未知，不再重试。[授权记录](../agents/round16/README.md) · [双页混排](../research/pen-mix-r16.md) · [字形缓存](../research/pen-cache-r16.md) · [笔迹盲评](../agents/round16/agent-e/REPORT.md)

**[第十五轮验收](../agents/round15/agent-a/REPORT.md)**　MOOC 清单已能自动刷新 6 项测验、6 项作业。第二周测验实站止于新标签页，未交卷，复查有效提交仍为 1/2，禁止自动重开。[授权记录](../agents/round15/README.md) · [双页混排](../research/pen-mix-r15.md) · [字形缓存](../research/pen-cache-r15.md) · [笔迹对照](../research/holograph-r15.md)

**[第十四轮验收](../agents/round14/agent-a/REPORT.md)**　已归档，实站后续见上。[笔画对照](../research/pen-mix-r14.md) · [吞吐与缓存](../research/pen-speed-r14.md) · [Holograph 复现与目录隔离事件](../research/holograph-r14.md)

**[第十三轮验收](../agents/round13/agent-a/REPORT.md)**　已归档。MOOC 本人辅助已核清同期开课、12 项清单及截止，自动恢复和正式实站绑定待验。合成题面与模拟回执已联调。[手写数学公式对照](../research/formula-r13.md)仅供选型。

**[第十二轮验收](../agents/round12/agent-a/REPORT.md)**　已归档。MOOC 本人辅助读取 10 条，真实全量仍待验证。离线名单、解答适配和批量执行通过。[手写生成模型对照](../research/handwriting-r12.md)仅供选型。

**[第十一轮验收](../agents/round11/agent-a/REPORT.md)**　已归档。MOOC 新版清单入口离线通过，真实读取待验。微信与 QQ 暂缓接入。[硬笔样张](../research/paper-r11.md)供选型。按[影响范围验收](../agents/round11/ACCEPTANCE.md)。

**[第十轮验收](../agents/round10/agent-a/REPORT.md)**　已归档。MOOC 窗口时序与期次复核离线通过。微信、QQ 按用户选择先验证纯电脑安卓模拟器，未装机。手写两款共十二档及断连统计[见样张研究](../research/paper-r10.md)。

**[第九轮验收](../agents/round9/agent-a/REPORT.md)**　[本轮已关闭](../agents/round9/README.md)。MOOC 已修复地址和嵌套卡片的识别，自动认证与完整期次待实测。微信仅核对一个窗口的控件，未发测试消息。QQ 和微信均只在合成场景验证过弹窗。硬笔字体对照及运笔实验已出样，正式渲染未变。

**[第八轮验收](../agents/round8/agent-a/REPORT.md)**　[本轮已关闭](../agents/round8/README.md)。MOOC 本人辅助已识别本人及唯一目标链接，单卡边界、期次和自动认证仍待解。个人微信与 QQ 仅验证合成窗口及离线提醒。五款字体、三个开源项目与可选字库完成实验，正式渲染未切换。

**[第七轮归档](../agents/round7/ACCEPTANCE.md)**　[后续单线记录](night-20261231.md)含期次修复、字体更新及一次性观察结果。旧计划和一次性授权均不续用。

**[第六轮验收](../agents/round6/ACCEPTANCE.md)**　雨课堂真实工作区重启后 31 条记录与同期网页一致，真实新增待观察。MOOC 公开课手动可见，正式入口仍需解决认证交接、本人和期次识别。复杂题面为独立核心模块，排版和通知均为实验。参阅[运行状态](../agents/round6/README.md)，下方为历史记录。

**主体与两项教学插件的离线联调已通过。** [联调记录](../../app/HANDOFF.md)包含审查修复、打包复验及实站待验项。可按[演示步骤](../delivery/windows.md#从课程任务进入练习)试用。后续先核对真实账号与课程下的只读清单，再核对题面。[三条开发线](../development/README.md)的任务书、提示词和冻结边界保留作为历史记录，不启动并行工作或旧排程。

## 第一批独立开发对话（历史）

所有后续工作线都先查用户指定项目与官方资料，先验证关键路径再决定开发方案。 平台开发前执行根 AGENTS.md 的调研与验证要求，交接附[验收清单](coordination.md#平台调研与集成验收)所列证据和后续任务。

课程与产品长期要求见[持续交付计划](delivery.md)。下面保留最初的模块边界与启动方式，请勿用于本轮。

三个对话可以在同一个项目目录同时工作。每个对话使用下表对应的一句启动词。不同目录的 Git 工作树也可独立构建，首次运行需要准备本地依赖。待用户参与的事项按[集中协作清单](coordination.md)汇总。

| 对话 | 可直接复制的启动词 |
| --- | --- |
| [02 核心框架](02-core.md) | 你负责 QuietCampus 02 核心框架。阅读 AGENTS.md 和 docs/tasks/02-core.md，按任务书直接实现、测试并记录交接，限 core 目录。 |
| [03 桌面前端](03-desktop.md) | 你负责 QuietCampus 03 桌面前端。阅读 AGENTS.md 和 docs/tasks/03-desktop.md，基于模拟快照开发 JavaFX 界面，验证后记录交接，限 desktop 目录。 |
| [04 数据存储](04-storage.md) | 你负责 QuietCampus 04 数据存储。阅读 AGENTS.md 和 docs/tasks/04-storage.md，基于 SQLite v1 开发迁移和任务持久化，验证后记录交接，限 storage-sqlite 目录。 |

## 01 主架构与集成

01 在当前对话协调版本、共享契约和真实接入。第一批以已有的 `InboxStore`、`Task`、`RawItem`、`SourceState` 为共同输入，02 不等 04 的新表，03 不依赖真实平台。每次集成先读相应模块的 `HANDOFF.md`，再运行全量 `verify`、`smoke` 和 `ui-smoke`。测试结果须区分针对模拟数据、真实平台和人工核对的部分。

## 后续顺序

| 工作 | 前提 | 验收依据 |
| --- | --- | --- |
| 05 钉钉插件 | v1 拉取契约和授权范围 | 合成回放后，在指定会话核对历史、重复补拉和登录失效。实时投递需单独核对 |
| 06 教学插件 | 本地标识映射和覆盖范围约定 | MOOC 双入口保留候选，雨课堂覆盖滚动列表。未知进度不显示已完成 |
| 07 任务处理与通知 | 用户恢复此项工作，任务持久化可用 | 本地规则、截止冲突、人工确认、紧急提醒和简报形成闭环 |
| 08 专注与统计 | 主流程可用 | 专注时保留紧急提醒，应用时长可核对，退出可恢复 |
| 课程演示 | 截止 2027-01-10 前 | 验证至少一个真实自动来源、可断网演示、重启恢复、无开发环境安装及代码统计 |

QQ 和微信已有个人会话的自动获取仍属 P0。平台验证通过后再安排对应实现。
