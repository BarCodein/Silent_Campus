# 第七轮 · 版本隔离与验收

## 开关

根目录 PowerShell 7.2+，JDK 21 或本机 25 配合 release 21，UTF-8。DSH 可用已核过的便携 PowerShell。工作树共享，保留其他改动，不读取无关资料，不清库或清目录。PREPARED 只能读任务书、检查状态和运行 Inspect。用户批准且 [入口](README.md) 为 RUNNING 后才开发。每次实站前复查状态、时间、授权和资源占用。

```powershell
git status --short
& ./docs/agents/round7/Lane.ps1 -Lane C -Mode Inspect
```

各线替换 C 为自己的字母。开工改用 Begin，已有本轮工作在确认归属后使用 Resume。记录起始摘要和时间。脚本只检查 HEAD、共享路径和本线文件，不授权任何实站操作。各线产物仅入已忽略的 `target-round7/<大写线号>/` 或模块专用构建目录，报告不进入源码摘要。禁止混用上一轮开关。

## 互不等待的构建

- A 仅写 app/src。用 git archive 从 BASE 取工程 POM、构建入口、示例和必要模块源码，独立目录中用完整 app/src 替换基线对应目录，含删除项。只复用本地 Maven 缓存，不复制用户配置。运行 `& ./tools/dev.ps1 verify -Module app -Offline`。不在共享树用 -IsolatedMain，它会读正在编辑的 core。前置自测用固定渲染替身。C 冻结并通过指纹验证后再接入其 html 子包。钉钉现场方案见[专页](agent-a/FIELD.md)，不能运行未验收的个人模式。
- B 先执行 `& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Preflight`，已有基线见上一轮。改动后用 `& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Delivery`，复核加 -CheckReport。仅占 plugins/mooc 和自己的输出，禁止启动个人工作区。
- C 前后各执行 `& ./tools/dev.ps1 verify -Module core -Offline`，中间按需定向测试。独占 target-core。D 仅用冻结的正式排版、既有第六轮样本和必要的固定类，编写无参离线入口 `& ./tools/p0/paper-r7/Test-Paper.ps1`，输出全进 target-round7/D，不扫描正在变化的目录，不改 Maven。
- 任务书允许的开源调研与未授权的安装、下载运行、改系统配置严格分开。默认无模型调用和新增费用，不得传真实材料。D 缺少额外资源时先完成已有字体的 Java 对照。

## 一次交付

最终测试前后分别 `& ./docs/agents/round7/Lane.ps1 -Lane C -Mode Seal`，摘要须一致。检查新文件、git diff --check HEAD -- 本线目录、git status --short。只写本线 REPORT.md，记录复现、证据、限制、实际起止、摘要和 READY / PARTIAL / BLOCKED。无代码只写 FINDING，不封空包。无需重复全量验收，不跨线改文件、暂存、提交或推送。

A 在 RUNNING 或 PAUSED 用 `& ./docs/agents/round7/Lane.ps1 -Lane C -Mode Verify -Expected <摘要>` 逐线核对。全部停写后 PAUSED，基线加已审 A、B、C 在全新隔离目录运行一次 `& ./tools/dev.ps1 workspace-smoke -CourseWeb -Offline`，核对源码指纹与窗口、失败恢复，记录可用启动方式。D 独立看图。所有摘要须在首次提交前核完，A 仅按已审路径分模块本地提交，保留其他改动。代码关闭与早间一次性现场安排独立，现场仅用调度时指定的已验版本，未完成事件不得提前记通过。
