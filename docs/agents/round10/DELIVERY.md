# 独立交付

四线共享工作树，固定 BASE 与空索引。仅写各自任务书指定目录及自身 REPORT.md。仅 A 维护开关、验收记录和归档。构建产物仅写 target-round10/本线大写字母 下每次新建的目录。B 的标准插件测试按原脚本隔离。不得清空旧产物、切分支、动共享索引、推送或派子任务。禁止修改 POM、公共接口、正式桌面和既有工具。P0 与应用隔离。第三方资源、用户资料和生成物不提交。

1. 启动前读 README、AGENTS.md、任务书及验收表。PowerShell 7.2+，Java 21 语言级别。A 开工及各阶段检查周额度，低于 10% 停工并通知 B、用户暂停 DSH。读不到额度时暂停高耗步骤。无启动授权不执行 Begin。
2. 根目录运行 `git status --short`，以本线字母替换 C，运行 `& ./docs/agents/round10/Lane.ps1 -Lane C -Mode Begin`。非空本线先报告。每批开头、实机和交付前复核状态。已获准续做时用 Resume。其他线工作树修改原样保留。
3. B 先用 `& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Preflight`，结束用同脚本 -Delivery。C、D 仅运行独立离线入口，不启动其他线。每批完成即转下项，阻塞先做独立工作。常规进度不互发，只有授权、实质阻塞和交付时协调。
4. 各线最终验证前后运行 `& ./docs/agents/round10/Lane.ps1 -Lane C -Mode Seal`，两次摘要须一致，另查 UTF-8、隐私、行尾和未跟踪文件。结束时复核 git status。报告路径、摘要、实测等级、时长和限制，交付即停写。无新代码可交则交有证据的负结论，不空跑。
5. A 收到一线即用 Verify -Expected 对照报告，B 另做 -CheckReport -Delivery。报告有效就不重建。所有线停止后 A 置 PAUSED，在首个提交前按相同 HEAD 再核摘要。仅正式源码变化时，以 BASE 和已验变更在隔离副本做一次 `& ./tools/dev.ps1 workspace-smoke -CourseWeb -Offline`。按审定路径本地分批提交，最后写 CLOSED。

用户已单独批准 A 调研。启用预留路径 tools/p0/im-host-r10、docs/research/im-host-r10.md，仅限调研及离线验证，A 同样执行 Begin、Seal 和 Verify。
