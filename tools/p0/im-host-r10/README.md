# 个人通信来源 · 第十轮离线复现

仅评估公开项目，不是客户端插件。只执行[所列的 15 个文件](sources.tsv)，均有独立摘要检查。不加载上游项目的安装程序、启动入口、登录模块、账号、设备、系统通知或网络服务。三套运行互相独立，不含真实数据。

## 准备

本机上游副本位于 target-round10/A/inspect-01，不进入 Git。新副本按 sources.tsv 里的固定提交，从各自 GitHub 仓库取得公开原文件到任意独立目录，按 file 列摆放，保留同版本 LICENSE 到相应根目录（微信位于根，统一收件箱位于 inbox，QQ 位于 qq）。三个项目相应版本均给出 MIT 许可。不要执行仓库内的安装、配置或构建脚本。UTF-8 LF 下用 `git hash-object --no-filters 文件` 可核对 gitBlob。入口只接受本次已审阅版本，禁止为适配其他版本临时跳过检查。

## 本机验证

在仓库根使用 PowerShell 7.2+。需 Python 3.13、JDK 25、已有 Kotlin 编译器与 Node 26。本机 Kotlin 目录如下，其他机器需指定自己的编译器目录。工具不下载依赖。

~~~powershell
$base = 'target-round10/A/inspect-01'
$lab = 'tools/p0/im-host-r10'
python -I -B -S "$lab/test_wechat_toast.py" "$base/watcher.py"
if ($LASTEXITCODE) { throw 'Windows replay failed' }
& "$lab/Test-AndroidReplay.ps1" -Source "$base/inbox" -KotlinHome 'C:/Program Files/JetBrains/IntelliJ IDEA 2025.3/plugins/Kotlin/kotlinc' -JavaHome 'C:/Program Files/Java/jdk-25'
if ($LASTEXITCODE) { throw 'Kotlin replay failed' }
node --permission "--allow-fs-read=$lab" "--allow-fs-read=$base/qq" "$lab/qq-events.mjs" "$base/qq"
if ($LASTEXITCODE) { throw 'QQ dispatch failed' }
~~~

- 微信通知轮询逻辑以无系统能力的替身提供每轮通知列表。12 个断言覆盖已知局限，成功意味着复现预期行为，含误判。
- 安卓端直接编译未改动的两个上游测试类和七个源文件。使用极小的测试注解与断言替身，不声称执行了 Gradle 或 JUnit 框架。Android、协程、持久化、网络与定时调度均由内存替身承担。实际执行原始通知解析、规则、去重键、开机接收器和监听回调代码。上游 15 项、补充解析 12 项及生命周期检查。人为构造的异常和迟到调用不代表系统实测。
- QQ 使用 Node 内置 TypeScript 类型擦除，仅解析已核对的本地模块。输入是机器人收到后的虚构载荷。测试入口不能请求平台事件。验证三类事件、五组中间件判断及恢复信号。Node 可能输出实验性 API 提示。

每次编译使用独立目录。所有打印仅含固定测试名、计数和布尔状态。详见[研究与取舍](../../../docs/research/im-host-r10.md)。
