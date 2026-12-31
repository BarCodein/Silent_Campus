# 版本隔离与交付

仓库根目录使用 PowerShell 7.2+，UTF-8，Java 21 语言级别。共享工作树、固定 HEAD、按路径独占，复用既有构建缓存。不要清理其他工作或把授权数据复制到隔离目录。开始和结束检查 git status --short，不读取其他线工作内容。A 使用现有额度状态，在开工、阶段切换和长任务期间核对，周剩余低于 40% 则暂停开发并通知 B 和用户停止 DSH。读不到则暂停高消耗工作，先做低耗核对并报告。DSH 独立进程无法强制中断，每批开始和最终验证前必须复查开关。禁止另起定时任务。

## 预检和交付命令

将 C 换成本线字母。准备期只用 Inspect。Begin 要求本线路径干净，Resume 限本轮本人已确认的在途工作。第一次检查输出记在自己的 REPORT。新代码改动必须做离线正反例，P0 自测代替无关模块编译。

```powershell
git status --short
& ./docs/agents/round8/Lane.ps1 -Lane C -Mode Inspect
& ./docs/agents/round8/Lane.ps1 -Lane C -Mode Begin
# 按任务书开发，交付测试前后各执行一次
& ./docs/agents/round8/Lane.ps1 -Lane C -Mode Seal
```

程序源码和本线研究文档计入摘要，报告与产物不计。两次 Seal 值必须一致，改动后重测受影响项。无代码可交付时只报 FINDING。仅本线 REPORT 追加摘要、真实起止与有效工作/测试/等待、复现命令、结果及阻塞。READY / PARTIAL / BLOCKED / FINDING 逐项说明证据等级。无输出、跳过、失败或无样本不能记成功。新文件也检查格式。B 仅最终一次直报 A，C/D 由用户转达。封版后停写。

## 构建和收口

- A 独占 target-round8/A。涉及 app 时从 BASE 仅导出工程 POM、构建入口与必要模块，隔离目录用完整当前 app/src 替换对应目录，包含删除项。在隔离树前后运行 `& ./tools/dev.ps1 verify -Module app -Offline`。合成提醒只在临时演示库和离线窗口测。不可加载未封版插件或现场个人资料。
- B 独占 target-plugins-mooc 和 target-round8/B。先 `& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Preflight`，改动前有当前同版证据则复用，否则先离线验证。最终 `& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Delivery`。A 仅加 -CheckReport 核对同版报告，过期才重建。
- C/D 仅各自 P0 无参离线入口和 target-round8/C、target-round8/D。旧样张和既有探针只读，禁止覆写往轮输出。第三方代码、字体、环境、样张均不进交付路径。不得把真实数据、外部模型、私有目录或未授权进程纳入测试。
- A 核对交付人在本线范围内的全部变更、未跟踪文件和关键负例。用 `& ./docs/agents/round8/Lane.ps1 -Lane C -Mode Verify -Expected <最终摘要>` 检查每个已封包。摘要只校验文件一致性。所有线停写后 PAUSED，在首次提交前核完所有摘要。仅有应用或插件改动时，将已审改动覆盖至干净基线，完整运行一次 `& ./tools/dev.ps1 workspace-smoke -CourseWeb -Offline`。P0 独立复验，不混入正式包。先验现场授权与安全性，后验真实入口。无回执保留未知。最后按审定路径分模块本地提交，记录证据并 CLOSED。
