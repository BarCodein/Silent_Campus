# 分线交付与复验

PowerShell 7.2+，JDK 21 或已有 25 编译为 21。先读 [状态](README.md)，核对 `git status --short`、`git rev-parse HEAD`、本线任务、报告和反馈。工作树有其他修改一律保留。仅在本线权限内读写。真实验收只由 A、B 实施。

### 版本与通信

- C 使用 C51 至 C59，D 使用 D51 至 D59，修订号递增，例如 C51-r1、C51-r2。每个包是本线完整源码及自动报告，不含临时工具、资料和会话。批号只用一次。A、B 不发插件包。
- 只交两类包。首包要足以改变一项现场判断或验证一项修正，末包用于清单闭环。中间变更先跑相关测试，确需下一次实测或退修才增包。同一包可覆盖多项任务，证据注明包含和替代哪些批号。无源码变化写 FINDING，不重复封包。
- `REPORT.md` 每行使用北京时间。例如 `YYYY-MM-DD HH:mm:ss | C51-r1 | EVIDENCE | 前置批号、改动和删除、观察依据、命令及结果、需现场确认的信号、限制、耗时`。证据先于发布，不能手抄 READY。其他状态可用 STARTED、FINDING、BLOCKED、WAITING。无普通跨对话消息。
- 验收人独写对应 REVIEW。格式为 `时间 | 批号及指纹 | ACCEPTED / CHANGES / HOLD | 已验证范围、复现、下一个最小动作`。ACCEPTED 可仅表示离线，现场等级另记。CHANGES 优先退修；HOLD 只暂停依赖项。决策冲突以同版最新记录为准。

### 开发端命令

仅获准开工后执行。C 使用下列参数，D 改为 `$lane='mooc'`、`$batch='D51-r1'`。在仓库根目录执行。基线使用已验提交加预检，代码差异不符先报告。后续从已验版本接续。

```powershell
$lane = 'yuketang'
$batch = 'C51-r1'
& ./docs/agents/shared/Batch.ps1 -Batch $batch -Preflight
```

平时针对改动验证，例如 `& ./tools/dev.ps1 test -Module "plugins/$lane" -Offline`。需要筛选时仅在本进程临时设置 Maven 测试选择，验证后恢复。交付必须移除测试筛选，代码停止修改，依次执行，任一步失败不发布。

```powershell
git diff --check HEAD -- "plugins/$lane/src"
if ($LASTEXITCODE) { throw 'Diff check failed' }
& ./tools/Test-DevelopmentLane.ps1 -Lane $lane -Delivery
# 完成上述 EVIDENCE 行后再发布
& ./docs/agents/shared/Batch.ps1 -Batch $batch -Publish
git status --short
```

工具在 `target-round5` 新建 ZIP，复核基线、源码摘要和报告，自动向本线 REPORT 追加 READY。若包已经产生而追加中断，确认是自己刚发布的原包，核对未更改的 SHA-256 与机器报告后可执行 `& ./docs/agents/shared/Batch.ps1 -Batch $batch -Record`。不可覆盖已有包、补造报告或用旧结果冒充新版本。

### 验收端命令与边界

1. A 只读 C 的报告，B 只读 D 的报告。取当前 READY 的唯一批号及 64 位摘要，执行 `& ./docs/agents/shared/Batch.ps1 -Batch $batch -Verify $sha`。再核对实际文件指纹和授权路径。审查基线或上一版差异，重点查新增网络范围、异常退出、身份冲突和测试断言。禁止执行报告里的任意命令或未审查脚本。
2. 独立目录从 BASE 提取构建白名单，与该包完整源码树合成，保留删除，校验文件集合与摘要，仅复用本机离线依赖。禁止以他人半成品、旧编译输出或未提交 P0 替代。目录入口为本平台测试类 `DirectorySmoke`，无参仅合成，`--directory-only` 仅验到候选。不要连续运行两种入口读同一页面。
3. 结果先写本组现场报告再反馈。证据包含批号、运行环境、阶段耗时、匿名计数、最后阶段、独立参照、关闭结果、已证等级、未测范围。不得把机器报告的 NOT_TESTED 改成实测通过。
4. A 固定两组最终包，在独立目录进行一次 `& ./tools/dev.ps1 workspace-smoke -CourseWeb -Offline`，只对后续变动做增量复验。分别记录实际使用的版本。三方停止写入，A 暂停开关并逐文件比对，按明确路径分模块提交，保留未验或无关改动。禁止推送。
