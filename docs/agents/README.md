# QuietCampus 第四轮协作（历史）

最新结果见[第八轮验收](round8/agent-a/REPORT.md)，[第八轮开关](round8/README.md)已关闭。[第七轮](round7/ACCEPTANCE.md)已归档。下方状态和编号只适用于第四轮。

STATE=CLOSED
BASE=68451e7a39a27147f4a19b4019239d2f0e406353

第四轮已收口。BASE 保留开工时版本用于追溯。最终采用 B06-r1、C04-r2、D06-r1，另收 D07 调研。结果、证据边界与提交见[验收台](ACCEPTANCE.md#集成记录)。旧启动词不再触发开发。

仅 A 维护以上两行。PREPARED 表示只完成准备。用户批准后，A 先确认主目录 HEAD、各线源码和冻结项，记录实际完整 BASE，再改为 RUNNING，启动独立 B 对话。用户把 C、D 的启动词分别复制到原生 DSH。任何提示词都不能代替用户批准。若 HEAD 有变化，先由 A 核实差异，不能自行重定基线。PAUSED 暂停，CLOSED 结束。每次开工、接续和交付前都重读状态。上轮改动、其他文件和历史脚本不作开工信号。

| 执行者 | 责任 | 入口 | 交付和反馈 |
|---|---|---|---|
| Astra A | 验收、集成、分发，空闲待机 | [验收台](ACCEPTANCE.md) | 各线 REVIEW |
| Astra B | 主程序、钉钉、核心内部实现 | [队列](agent-b/TASKS.md) · [启动词](agent-b/START.md) | [报告](agent-b/REPORT.md) · [反馈](agent-b/REVIEW.md) |
| DPSK C | 雨课堂 | [队列](agent-c/TASKS.md) · [启动词](agent-c/START.md) | [报告](agent-c/REPORT.md) · [反馈](agent-c/REVIEW.md) |
| DPSK D | 中国大学 MOOC 公开课 | [队列](agent-d/TASKS.md) · [启动词](agent-d/START.md) | [报告](agent-d/REPORT.md) · [反馈](agent-d/REVIEW.md) |

共同阅读[固定接口与权限](shared/contracts.md)、[交付与复验](shared/standards.md)。第三轮的 B 和 D 已换岗，旧编号和新批号不能混用。先解决白名单群延迟、雨课堂目录和 MOOC 首页。暂停 SPOC、QQ、微信、答题及新模型接入。

## 每条线独立前进

- A 独写 TASKS、REVIEW、验收台和最终模块 HANDOFF。各开发者独写自己的 REPORT 和授权源码。交付包使用专属批号，队列和报告不进源码包。
- 按自己的 REVIEW 中最新有效决定 → REPORT 中最后进度 → TASKS 的依赖顺序接续。正在做的任务先收束，退修优先于新任务。缺现场证据时，标明所需的最小信息，跳到独立项。可在前一包未验时继续本线开发，依赖未验收项必须注明。
- 完成一包只需追加一行报告。A 在活动会话中按到达顺序处理，先处理阻塞和权限风险。不为等待其他线延迟单包反馈。队列耗尽则 WAITING，不循环读文件、重复测试或消耗模型调用。
- 文件本身不会唤醒已退出的会话。若 DSH 停止，由用户输入“继续读取本线 REVIEW 和 TASKS 并执行”。A 若已待机，告知“A，检查交付队列”即可，无需中转报告。无额外定时任务，A 不直接控制 DSH。
