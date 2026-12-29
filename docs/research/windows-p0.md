# Windows 前台应用与空闲检测 P0

2026-12-29，在本机 Windows 11 x64、JDK 25.0.1 上验证。Java 通过 FFM 直接调用 Windows API，未安装第三方依赖。前台识别、连续采样和离线日报周报汇总通过验证。尚未验证长期采样精度、真实锁屏与休眠事件投递、应用分类或报表持久化。

## 实测结果

| 检查项 | 正常用户环境 | 受限沙箱 |
| --- | --- | --- |
| 前台窗口、进程 ID、映像路径可读 | PASS | 已取得窗口和进程 ID，打开进程时返回 NO_HANDLE |
| 当前会话的最近输入时间可读，模运算后的空闲时长未超过系统运行时间 | PASS | PASS |
| 合成统计边界 | PASS | PASS |

默认模式只取一个样本。两次运行的前台进程不一定相同，不能单凭结果确定句柄失败的根因。正式应用应允许前台进程无法识别，跳过对应区间，避免把时长算给上一个应用。探针不读取窗口标题、键入内容或通知，不输出或持久化实际程序名、进程 ID、路径或逐条使用记录。

## 连续采样

**第二轮本机实测通过。** 正常用户环境下取得 61 个样本，前台映像识别与输入信号均为 61/61。总时间 60,001 毫秒，按测试阈值归入活动 60,001 毫秒，空闲、切换过渡、未知、断档均为 0 毫秒。五类时间合计符合实测总时长。没有观察到应用切换或跨过空闲阈值，这些路径仍只通过了模拟验证。活动时长仅表示近期有输入，不能证明全程都在操作。

使用 `--minute` 进行约一分钟的只读测试。每秒采样一次，包含起点和终点，按单调时钟的实测间隔累加。只在内存中比较相邻样本的临时映像标记。相同程序切换文档不会被当作不同程序，同一秒中往返切换则可能被漏掉。探针只报告总体时长分配，未保留逐应用统计。

每段时间只归到一类。超过 5 秒的间隔视作断档，任一端未识别或当前输入信号不可用时归为未知，前后映像标记不同则归为切换过渡。其余区间按末端的最近输入信号分入活动或空闲两类，使用 5 分钟的测试阈值。工具以毫秒为单位核对五类总和是否等于实测总时间。

模拟测试也使用相同累加逻辑。依次注入空闲阈值上下界、跨锁屏、长间隔、识别失败及恢复、无效输入信号、应用切换和负时间差。预期活动 1 秒、空闲 1 秒、断档 3601 秒、未知 3 秒、切换过渡 1 秒，合计 3607 秒。测试已通过。真实采样没有注册锁屏或电源事件，短时锁屏仍可能误计。

## 第三轮离线日报和周报验证

仅用合成数据运行 `--synthetic`。同一编译产物分别将 JVM 默认时区设为 UTC、上海和纽约，三次运行均输出 `synthetic-boundaries=PASS` 和 `synthetic-reports=PASS`。未改变系统时区或读取真实应用数据。

- 上海时间周日跨入周一，1 秒有效区间按午夜拆成 350 和 650 毫秒，分别归入前后两天及前后两周。随后暂停的 2 秒不计入活动。日报、周报合计均为 1000 毫秒。
- 纽约 2025 年 3 月 9 日和 11 月 2 日两次夏令时切换，当日分别按 23 小时和 25 小时分配，额外 1 毫秒归入次日。输入表示已确认的连续活动，采样缺口必须在切分前剔除。
- 这里只验证内存汇总算法。日界使用明确的报表时区，周一为测试周起点。尚未验证数据库、真实跨日运行或手动校时。

## 复验

在项目根目录使用 JDK 25 运行。仅测试模拟边界时不加载原生库，实测时需要允许此 Java 进程进行原生调用。

```powershell
java tools/p0/windows/WindowsFocusProbe.java --synthetic
java --enable-native-access=ALL-UNNAMED tools/p0/windows/WindowsFocusProbe.java
java --enable-native-access=ALL-UNNAMED tools/p0/windows/WindowsFocusProbe.java --minute
```

正常用户环境实测退出码为 0。JDK 25 使用 `javac -Xlint:all` 复编译时，`downcallHandle` 和两次 `libraryLookup` 产生 3 条受限原生调用警告。实际采样需显式启用原生访问，打包时应将授权范围限定在 Windows 适配模块。测试输出如下。

```text
synthetic-boundaries=PASS
foreground-image=PASS
last-input-signal=PASS
```

## 已验证的边界与后续工作

- 通过 [GetForegroundWindow](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-getforegroundwindow) 和 [GetWindowThreadProcessId](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-getwindowthreadprocessid) 定位前台进程，用受限查询权限调用 [QueryFullProcessImageNameW](https://learn.microsoft.com/en-us/windows/win32/api/winbase/nf-winbase-queryfullprocessimagenamew)。探针生成临时标记后清空路径缓冲区并关闭句柄。应用切换瞬间可能没有前台窗口。
- [GetLastInputInfo](https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-getlastinputinfo) 的信号限当前会话，时间戳可能回退。探针将 [GetTickCount64](https://learn.microsoft.com/en-us/windows/win32/api/sysinfoapi/nf-sysinfoapi-gettickcount64) 低 32 位与最近输入时间按无符号差值比较。模拟通过一次计数回绕，无法区分超过一个完整 32 位周期的无输入时段。没有输入不能说明用户离开，例如阅读教材。
- 模拟覆盖临界空闲阈值两侧、未知应用、跨锁屏区间、长采样缺口和负时间差。5 秒与 5 分钟只是固定测试值，实际阈值和阅读场景规则仍按规划留到实现时决定。
- 后续接入 [WM_WTSSESSION_CHANGE](https://learn.microsoft.com/en-us/windows/win32/termserv/wm-wtssession-change) 和 [WM_POWERBROADCAST](https://learn.microsoft.com/en-us/windows/win32/power/wm-powerbroadcast) 后，需要实测锁屏、解锁、挂起和恢复。建议恢复时重新建立采样起点。后续将合成测试与真实入库的报告总量对照。
