# D 线 · 第八轮个人微信与 QQ 离线技术验证

这是第八轮 D 线的独立 P0 实验，不接入 `app`、插件或正式构建。它包含三块可复现内容：自建窗口的跨进程 UI Automation 实验、通知清单的静态正反例检查，以及个人消息交接协议的离线合成回放。

## 运行

在仓库根目录使用 PowerShell 7.2 或更高版本：

```powershell
& ./tools/p0/im-r8/Test-Im.ps1
```

入口不接受参数。成功时标准输出只有一行 `IM_R8_OK ...`，失败返回非零且不打印成功行。脚本只使用本机已有的 JDK（以 `--release 21` 编译）、.NET Framework 自带的 C# 编译器与 WPF UI Automation 程序集；不联网、不下载、不安装、不申请权限、不调用通知监听器、不运行第三方客户端。

## 边界

- **D82 自建控件**：观察进程只启动自己的合成 WinForms 子进程，校验子进程 PID 与窗口句柄，只在该窗口的子树内查询或订阅 UIA 事件；不枚举桌面，不读取其他窗口。焦点检查只比较前后 `GetForegroundWindow()` 的单个句柄，不读取其他窗口标题或进程。
- 合成窗口的内容全部是固定合成文本，日志只输出计数与布尔值，不记录正文。合成应用会在自身内存事件后显式抛出无障碍事件；这是自建 provider 的行为，不代表真实 QQ/微信会抛出 UIA 事件。
- **D83 通知路径**：只对 `notification/` 下的静态清单做 XML 解析与能力条件核验；不调用 `UserNotificationListener`，不签名、不注册、不安装、不抓取通知、不改系统设置。
- **D84 事件回放**：只读 `samples/` 和 `negative/` 中的合成 JSONL，输出到 `target-round8/D/`；不读取真实通知、QQ、微信、账号、联系人、控制台或聊天数据库，不碰 `app`。

## 输入

- `samples/`：10 条正例序列与 `expected.tsv`；覆盖双平台同号、初始快照、乱序重复、更新删除、缺口、撤权、关闭重开、TOAST 合成回放和身份不足。
- `negative/`：45 个坏格式/越界/语义负例与 `expected.tsv`；与正例分开存放。
- `notification/`：1 个静态能力清单正例、7 个缺少身份、能力、命名空间、`runFullTrust`、目标设备或应用声明的反例，以及 1 个未打包清单；`expected.tsv` 给出预期结果。
- `ImReplay.java`：严格 UTF-8 JSONL 解析、回放、期望提醒数核对与负例验证。
- `ImUiaFixture.cs`：自建合成窗口与观察者的源码。
- `Test-NotificationStatic.ps1`：静态清单检查器，可由默认入口调用。

## 输出

所有编译临时物与合成输出只写在 `target-round8/D/`：

- `events.jsonl`：约定的交接文件，10 条序列、41 个事件，不含正文、账号、路径、控件树或 URL。
- `expected-reminders.tsv`：每条序列的期望提醒数和分项指标，总计 13 条提醒。
- `negative/negative-results.tsv`：45 个负例的实际拒绝类别与预期匹配结果。
- `uia/uia-observations.tsv`、`uia/uia-summary.txt`：自建窗口的脱敏观察记录与统计行。
- `notification/static-manifest-results.tsv`：8 个静态清单的解析结果。
- `summary.txt`：本次默认入口的成功统计行。
- `classes/`、`native/`：本次编译的临时类文件与合成 fixture 可执行文件。

协议、期望提醒语义、证据等级、通知能力缺口、A 线现场最小验证条件与停止条件见 [研究记录](../../../docs/research/im-r8.md)。本线最终交付记录见 [REPORT](../../agents/round8/agent-d/REPORT.md)。
