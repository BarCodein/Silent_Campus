# 第 25 轮起点

基线与开关见[入口](README.md)。准备前工作树有 AGENTS.md 中此前的开发原则修改、未跟踪的 docs/architecture/source-guide.md 和人类日志.txt。保留全部，不打开个人日志。准备仅更新 AGENTS.md、任务索引及本轮文档。开工时再次核对 git status --short 和 HEAD，保护他人修改。独立副本按 BASE 取源码，协作规范与任务书按当前工作树读取。

| 已有证据 | 本轮如何使用 |
|---|---|
| [第 13 轮清单](../round13/agent-a/REPORT.md)和[双入口研究](../../research/study-pilot-runtime.md) | 历史记录为 6 个测验和 6 个作业。第七周或第七单元有无新增待查。不能由代码能匹配“第七周”推定有题 |
| [第 24 轮验收](../round24/agent-a/REPORT.md)、[应用交接](../../../app/HANDOFF.md)、[插件交接](../../../plugins/mooc/HANDOFF.md) | 第五周正式配置只读配对和新进程复用通过，第六周为已有选择的可见续答。没有新任务全程无头通过的证据 |
| [C 上次对照](../round24/agent-c/REPORT.md)和[D 限制审查](../round24/agent-d/REPORT.md) | 合成直截与重排时间接近。真实历史题带反馈，保留重排。复用结论，先查读取、模型、控件读回共同假设。无需复跑整套旧实验 |
| [Study Pilot 复现](../round20/agent-a/REPORT.md)和[执行分析](../round20/agent-b/REPORT.md) | D 核固定版本的作业路径。确认读取与写入分别做到哪一步，不从菜单或类型声明推断已实现 |
| [手写调研](../round24/agent-e/REPORT.md)和[上次接入设计](../../../target-round24/E/run-001/export-plan.md) | 已有渲染器，无桌面接线。上次设计在忽略目录，仅作参考。以本轮任务和正式签名为准 |

只复用覆盖充分且输入未变的证据。上一轮应用 47 项、插件 11 项和后续 3 项增量存在分工与重叠，不相加宣称全量通过。每个变更标明测试 L0–L4 和实站证据，阶段耗时分开记。
