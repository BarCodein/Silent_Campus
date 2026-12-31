# 版本隔离与快速交付

使用根目录 PowerShell 7.2+、Java 21 语言级别，共享工作树，固定 HEAD 与干净索引。准备文件留在工作树，收口前不提交。既有非本线改动原样保留。禁止整库清理、分支切换、改 Git 配置、提交、暂存、推送、启动其他代理或定时任务。仅 A 在收口后按明确路径本地提交。

1. 先查 [README](README.md)。PREPARED 只允许 Inspect。RUNNING 时先检查 git status --short 并运行 Begin。每批、现场操作和交付前复查开关。只对自己本轮未封版的工作使用 Resume。A 在开工、阶段切换和长任务期间核实额度。周余低于 10% 时 PAUSED、通知 B 及用户暂停 DSH。若读不到额度则暂停高耗步骤并告知用户。DSH 不能由 A 强制中断。
2. 用本线字母代替 C。以下命令按节点执行。Begin 拒绝本线遗留改动。脚本校验冻结项及文件摘要，不代替人工核对修改范围。

~~~powershell
git status --short
& ./docs/agents/round9/Lane.ps1 -Lane C -Mode Begin
# 完成改动后，在最终验证前后各执行一次
& ./docs/agents/round9/Lane.ps1 -Lane C -Mode Seal
git status --short
~~~

3. 自测产物只放 target-round9/本线大写字母，B 的标准构建另用 target-plugins-mooc 和相应机器报告。C 获准的第三方资源只放独立临时目录，禁止提交。旧轮文件一律只读。P0 仅跑本线离线入口，禁止加载个人库。仅 B 用 `& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Preflight`，开发前核对同版离线基线，缺证据才补跑。最终一次 `& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Delivery`。若 A 确需修改 app，在 BASE 干净工程副本只覆盖完整 app/src，前后各运行 `& ./tools/dev.ps1 verify -Module app -Offline`。不使用在途 B 源码构建。
4. 摘要覆盖全部本线源码、指定研究文件和新增文件，排除 REPORT 及产物。两次 Seal 要相同。新增文件另查编码、行尾空白和隐私。改动后只重测受影响项，更新摘要。无文件可封时按 FINDING 交证据。仅在自己的 REPORT.md 记结果，报告过的版本立即停写。受阻先转独立队列。被要求暂停时立刻停，不为凑报告拖延。
5. A 在 RUNNING 期间可按交付顺序读审与 Verify。所有线停写后置 PAUSED，首个提交前再次核对各摘要。用 `& ./docs/agents/round9/Lane.ps1 -Lane C -Mode Verify -Expected <摘要>`，B 另用 `& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -CheckReport -Delivery`。报告有效不重建。C 抽验同稿与局部，D 复用交叉回放。风险未消除时精确退修本线。仅正式应用或插件有改动才从干净 BASE 叠加已审核源码，运行一次 `& ./tools/dev.ps1 workspace-smoke -CourseWeb -Offline`。独立报告真实与离线验收，按模块本地提交后写 CLOSED。
