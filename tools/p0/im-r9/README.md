# D 线 · 第九轮个人通信被动信号实验

这是第九轮 DPSK D 的独立 P0 实验，不接入 `app`、插件或正式构建。重点是在**不使用任何定制 UIA 事件调用**的普通 WinForms 控件上，比较真实事件回调与有界只读快照，并交付可独立回放的合成事件样本。

## 运行

在仓库根目录使用 PowerShell 7.2+：

```powershell
& ./tools/p0/im-r9/Test-Im.ps1
```

入口不接受参数。成功时只打印一行 `IM_R9_OK ...`，失败返回非零且不打印成功行。脚本只使用本机已有 JDK（`--release 21`）、.NET Framework 自带 C# 编译器与 WPF UI Automation 程序集；不联网、不安装、不申请权限、不调用真实监听器、不运行第三方客户端或 A 宿主。每次运行创建全新的 `target-round9/D/runs/run-NNN/`，**不删除、不清空、不覆盖已有文件**；根目录 `events.jsonl`、`expected.tsv`、`negative/` 是 A 交叉回放使用的固定合同，只在缺失时初始化，存在时只做字节一致性核对。成功行包含 `run` 与 `fixedContract` 状态，`observed-statistics.tsv` 的 `hitUnit` 明确区分回调按到达步骤、快照按到达编号统计，两者不得混报。

## 结构

- `plans/passive-plan.tsv`：独立变更计划，作为合成控件实验真值。只有目标进程读取它。
- `ImPassiveTarget.cs`：启动自己的普通 WinForms 窗口（`ListBox`、只读 `TextBox`、`Label`、面板显示/隐藏、窗口关闭重建）；只做常规业务更新，不调用 `NotifyWinEvent`、`Raise*` 或任何 UIA/无障碍事件 API；同时把每一步实际执行时间写入独立 truth 文件。
- `ImPassiveObserver.cs`：启动并核对目标进程 PID/窗口句柄；事件模式只订阅结构/属性回调，快照模式按 100 ms 轮询、每次最多处理 64 个节点且不超过 250 ms；只在自建窗口子树读。观察器源码不打开计划或 truth 文件；计划/truth 路径只是转交给子进程的参数。
- `ImR9.java`：严格合成事件 schema、独立逐行预期核对、负例检查。
- `ImStats.java`：把计划/truth 与观察器输出比较，计算命中、遗漏、重复、误报、时延、焦点与清理指标；并生成跨平台同号检查。
- `samples/`、`negative/`：手工合成的正例序列/逐行期望与坏格式负例。

## 输出

临时构建和本次运行产物写入独立新目录 `target-round9/D/runs/run-NNN/`；根目录固定合同文件受保护：

- `runs/run-NNN/events.jsonl`：54 行、6 个正例样本文件；`runs/run-NNN/expected.tsv` 为逐行独立预期（行号、平台、通道、session、seq、alert），总计 18 条提醒。
- `runs/run-NNN/negative/`：43 个坏格式/越界/流结构负例、独立的预期类别与拒绝结果；空文件与带 BOM 文件是故意设置的编码负例。根目录 `target-round9/D/negative/` 为固定合同，已存在时只校验。
- `runs/run-NNN/passive/`：计划真值、目标 truth、回调/快照原始观察、`observed-statistics.tsv`（含 `hitUnit` 口径列）、逐窗口/逐到达明细、跨平台同号、关闭清理与守卫结果。
- `runs/run-NNN/summary.txt`：本次成功统计行。根目录旧的 `summary.txt`/`passive/` 是首次交付历史产物，入口保留不删。
- `target-round9/D/events.jsonl`、`expected.tsv`、`negative/`：A 线固定合同；本入口在存在时按 SHA-256 核对一致，不覆写，不存在时才初始化。

边界与证据等级见 [研究记录](../../../docs/research/im-r9.md)。本线交付记录见 [REPORT](../../agents/round9/agent-d/REPORT.md)。
