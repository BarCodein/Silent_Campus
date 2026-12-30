# 第六轮 · 版本隔离和一次性交付

## 现在只做预检

项目根目录运行 PowerShell 7.2+。编译环境为 JDK 21 或本机 JDK 25 配合 `--release 21`。如 DSH 没有全局 pwsh，使用本机已经核过的便携版，不另装。以下命令均在项目根目录使用，`C` 换成本线字母。

```powershell
git status --short
& ./docs/agents/round6/Lane.ps1 -Lane C -Mode Inspect
```

[Lane.ps1](Lane.ps1)只读检查唯一开关、HEAD、共享输入和本线文件。它不启动任务，不代替用户授权或测试。报告与临时产物不参与源码指纹。根目录已有的 P0、研究文件、私人资料不属于任何一线，勿打开、暂存、覆盖、清理。每次提交前对比起始清单。共享目录不切分支、不建多份 Git 索引、不全量暂存。

## 用户批准、A 改成 RUNNING 后

1. 各线执行 `& ./docs/agents/round6/Lane.ps1 -Lane C -Mode Begin`，确认本线干净。首次失败先核对归属。断点续做在确认是本轮自己的改动后用 `-Mode Resume`。在本线 REPORT 记 STARTED、时间、基线、初始指纹。转项、任何实站前和交付前复核状态，关闭或变更基线即停。
2. A、B 在仓库根目录分别用 `& ./tools/Test-DevelopmentLane.ps1 -Lane yuketang -Preflight`、`& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Preflight`，继承此前通过的同版本离线基线。中间按需 `& ./tools/dev.ps1 test -Module plugins/mooc -Offline`，A 换 yuketang。最终源码有变化才做同名 Lane 的 `-Delivery`（替换 -Preflight），冻结后可 `-Delivery -CheckReport` 核验。同一构建目录不得并发。旧轮 Batch.ps1、旧提示词及交包循环不适用。
3. C 独占 `target-core`，开工和交付执行 `& ./tools/dev.ps1 verify -Module core -Offline`，中间只跑相关测试。D、E 在自己的 P0 子目录提交带自检的入口，生成物全部放 `target-round6/D/`、`target-round6/E/`。默认无参必须离线、无真实数据、无持久改动。D、E 不挂入 Maven。A、B 不运行 P0 未经审查的脚本。
4. 收尾先固定代码再做交付测试。测试前后运行 `& ./docs/agents/round6/Lane.ps1 -Lane C -Mode Seal`，两个摘要必须相同。检查 `git diff --check HEAD -- <本线目录>`、`git status --short`，另审新文件。最终只写一次 READY、PARTIAL 或 BLOCKED，写明命令、计数、耗时、限制及最后摘要。无源码工作只记 FINDING 和依据，不封空包。不在工作树内生成 ZIP。遇退修核对基线后再续做。
5. A 以 `& ./docs/agents/round6/Lane.ps1 -Lane C -Mode Verify -Expected <64位摘要>` 校对，按实际变更审代码、权限及测试证据。B、C、D、E 不互审。没有实站证据不能记实站 PASS。只对差异、缺失证据或风险点追加复测。

## A 的集成窗口

- 开发中 A 若需运行宿主，用 BASE 的已验构建，或用 `git archive` 仅取已跟踪的工程 POM、必要模块 src、示例和构建入口，在 `target-round6/A/` 新建隔离树。只替换完整的本线源码，隔离树引用已有离线 Maven 缓存。不得用 `-IsolatedMain` 代替，因为旧脚本会读取 C 正编辑的 core，且不带 A 的新插件。不得从共享树直接启动未验收的代码访问个人数据。
- B 先交付并释放个人中心和浏览器，再由 A 独占真实工作区。只读核验现有绑定。首次 MOOC 绑定由用户在本机确认，未确认不能自动新增。禁止同时运行多个个人工作区。
- 各线冻结后，A 核对文件和审核报告。在一次性隔离树以 BASE 加已接收模块做一次 `& ./tools/dev.ps1 workspace-smoke -CourseWeb -Offline`。使用受审指纹及实际文件，保留删除项。无改动的旧成果引用原证据，后续变动只补测受影响路径。A 仅在有明确宿主复现时修改课程接线与相应测试，需另记文件清单、结果和复核，不混入插件摘要。
- 每位负责人确认停写后，A 暂停开关，逐线 Verify，按明确路径本地分模块提交。未验收文件保留原状，禁止推送。记录总时长、等待原因、验收耗时和真实未通过项，关闭本轮。
