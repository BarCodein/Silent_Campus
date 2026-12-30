# QuietCampus

一个本地运行的 Java 桌面应用。目标是收齐授权来源的校园事务，让紧急事项及时出现，其余事项留在简报里。

当前版本可在 Windows 上运行**离线体验**和**个人工作区**。正式应用已在限定钉钉会话中核验只读历史与空页同步。完整的消息、任务和提醒流程已通过合成窗口验收。真实投递的验证范围见[交付记录](docs/tasks/delivery.md)和 [P0 接口报告](docs/research/platform-interfaces-p0.md)。

## 运行

Windows 11 x64、PowerShell 7。实测 JDK 25.0.1，编译目标 Java 21。默认使用 `JAVA_HOME`，本机未设置时回退至 `C:\Program Files\Java\jdk-25`，也可传 `-Jdk`。首次构建需要联网下载 Maven 3.9.11 和依赖到 `.local/m2`。脚本不会修改系统环境变量。

```powershell
& ./tools/dev.ps1 verify
& ./tools/dev.ps1 start -Offline
```

第一次使用请选择“离线体验”。两个模拟来源提供五条校园消息，打开任务即可查看依据并标记完成。紧急提醒默认隐藏内容，可确认或稍后处理。在“来源”暂停和恢复一个来源，在“专注”启动倒计时。“设置”可改提醒、关键词和托盘行为。

从“离线体验”打开“作业与小测”（Ctrl + 8）。小测助手支持粘贴、读取样卷、逐题核对、保留手工答案和重开草稿。作业助手支持生成提纲、检查缺项，作业排版可导出带手写风格的 PNG 和 PDF。两个助手可逐次授权使用 DeepSeek 官方 `deepseek-flash`。发送前核对本次题面，收到回复后自行决定是否采用。未配置密钥仍可用本地功能。见[操作步骤](docs/delivery/windows.md)。

“个人工作区”使用当前 Windows 用户加密保护的绑定和独立的加密收件箱。当前版本需要已登录的 DWS，可以通过 `QUIETCAMPUS_DWS` 指定本机 `dws.exe` 绝对路径。正式教学插件尚未开放。该工作区不会将消息传给外部模型。来源不正常时仍应核对原平台。

### 早期演示回归

运行 `& ./tools/dev.ps1 demo -Offline` 进入保留的旧版演示。

“今日”汇总需要处理的事项，点击任务查看原始依据。“收件箱”可分别浏览原始记录和本地任务，支持搜索与截止筛选。“来源状态”显示最近的同步结果。演示数据存放在 `.local/demo/inbox.db`。重复启动仍为三条原始记录和两个本地任务。自动化检查分别使用 `.local/smoke` 与 `.local/ui-smoke`，不修改日常演示库。演示不连接真实账号，不发送消息或提交任务。

在“收件箱”中选择“本地任务”，搜索“提交实验报告”，点击“标记完成”。重开演示后可在同一位置点击“重新打开”。保存只改变本地任务，原始依据和平台进度保持不变。如果多个窗口修改了同一任务且内容不一致，按 F5 或点击“刷新本地任务”，核对最新内容后再操作。刷新会保留当前筛选，仅读取本地任务。更多快捷键见[窗口操作](desktop/HANDOFF.md)。

旧版 v1 模拟库首次打开会自动升级至 v2，暂无降级工具。如需保留旧版本，请先关闭程序并备份原目录。早期 v2 演示库若只缺少分页标记表 `task_catalog`，启动时会自动补建并保留已有记录，无需删除 `inbox.db`。其他结构异常仍会中止启动。

| 命令 | 用途 |
| --- | --- |
| `& ./tools/dev.ps1 workspace-smoke -Offline` | 以独立合成数据在正式窗口完成提醒、任务、专注和暂停恢复操作，重开验证 |
| `& ./tools/dev.ps1 smoke -Offline` | 无窗口跑通插件发现、两页拉取、去重与 SQLite 入库 |
| `& ./tools/dev.ps1 ui-smoke -Offline` | 启动窗口，检查 3 → 2 → 3 条，自动退出 |
| `& ./tools/dev.ps1 task-smoke -Offline` | 在独立构建目录启动两次窗口，实际触发本地完成、重启、重新打开和刷新，并核对来源记录 |
| `& ./storage-sqlite/src/test/verify-recovery.ps1` | 使用独立测试进程验证事务中断恢复，勿与存储模块构建同时执行 |
| `& ./tools/dev.ps1 verify -Module core -Offline` | 仅验证指定模块和依赖，编译产物按模块隔离 |
| `& ./tools/Measure-Java.ps1` | 分开统计正式、测试、P0 源码的物理行及估算代码行 |

开发脚本用 Maven Wrapper。也可在 IDEA 中导入根 `pom.xml`。直接执行 `mvnw.cmd` 时使用 Maven 默认缓存，可能需要重新下载。`-Offline` 适用于已缓存当前依赖的开发脚本。

## 开发入口

- [协作规范](AGENTS.md)及[三条开发线的任务、验收和启动词](docs/development/README.md)
- [架构与边界](docs/architecture/p1.md)和[如何新增插件](docs/architecture/plugins.md)
- [平台接口验证](docs/research/platform-interfaces-p0.md)

个人工作区已接钉钉。MOOC 与雨课堂插件已纳入默认构建，在「离线体验 → 来源」单独启用。可从公开课、SPOC 或雨课堂任务核对题面、试填和重开加密草稿。详见[课程演示](docs/delivery/windows.md#从课程任务进入练习)。两个平台的真实传输仍待验证。
