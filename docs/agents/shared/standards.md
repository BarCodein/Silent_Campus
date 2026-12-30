# 固定交付版本与验收方式

## 版本隔离

共享工作目录，分区写源码。开发期固定 Git HEAD 到[入口](../README.md)的 BASE，所有人都不切换共享分支、不清理其他文件。A 不在主目录边验收边提交。B 由原脚本从 HEAD 提取教学依赖，C、D 分别用各自模块的 target。每批发布**本线完整源码快照**，不复制其他线、个人资料或构建产物。下批可以继续编辑。

命名为 B01-r1、C01-r1、D01-r1 等。退修用更高 r 号，未发布的失败可重试。封包使用新文件名并拒绝覆盖；摘要检出变化，不提供防恶意篡改保证。不得手填或改写机器报告。A 复核的对象是包及其基线，不拿开发者后来修改的工作树代替。

## B、C、D 操作

在项目根目录使用 PowerShell 7.2+、本地 JDK 和离线缓存。先检查 Git 状态、开关、BASE、本线是否已有在途进度。下例为 B，C 改为 yuketang 和 C01-r1，D 改为 mooc 和 D01-r1。

```powershell
git status --short
git rev-parse HEAD
$lane = 'main'
$batch = 'B01-r1'
& ./tools/Test-DevelopmentLane.ps1 -Lane $lane
```

开工基线完整跑一次。后续接续沿用本线最近通过的同版结果；有新变更时先做相关测试。每批结束检查改动范围、新文件、敏感信息和本批验收项，在代码停止修改后依次执行以下步骤。任一步失败停止发布，修复或报告阻塞，不能沿用旧报告。

```powershell
git diff --check HEAD -- app/src desktop/src core/src plugins/dingtalk/src
& ./tools/Test-DevelopmentLane.ps1 -Lane $lane -Delivery
& ./docs/agents/shared/Batch.ps1 -Batch $batch -Publish
git status --short
```

C、D 把差异检查路径分别换成 plugins/yuketang/src、plugins/mooc/src。每批重新指定批号。脚本调用原 CheckReport，按相同算法复核包内全部源文件的摘要、基线、验收类、测试数及状态。输出 `target-round4/<批号>.zip` 和 zipSHA256。只接受本线 .java、.css 与一份原始 verification.json。目录改名和删除也要在 REPORT 列出。发布后最后追加完整 READY 行，A 以此为收件凭证。没有 READY 的残包不能验收。若发布后中断，按已有 zip 的 SHA-256 复核并补行，勿覆盖。

测试受阻写 BLOCKED，写清原因与所需证据。没有新增源码只交调查结论时写 FINDING，不能冒充已测试的 READY。用时分别记开发、构建、等待。源码有改动且部分目标依赖实站时，允许交付离线已通过的包，现场写 PENDING，明确未完成项。到达下一项先检查反馈。

## A 的复验

```powershell
& ./docs/agents/shared/Batch.ps1 -Batch B01-r1 -Verify <报告中的64位zipSHA256>
```

调用时将尖括号部分整体换成实际摘要。校验读取已交付包，不依赖当前源码、当前测试目录或后来生成的报告。只用已核实的包。对照 BASE 或上一验收包检查差异，重点看新增权限、异常处理、回归和测试质量。受影响源码根按完整集合替换，不能只覆盖同名文件而遗漏删除。不要直接在主目录解包。不得运行包内未审查的脚本。完整验收流程见[验收台](../ACCEPTANCE.md)。
