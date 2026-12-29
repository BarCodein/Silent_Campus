# QuietCampus

一个本地运行的 Java 桌面应用。目标是收齐授权来源的校园事务，让紧急事项及时出现，其余事项留在简报里。

当前交付为 **P1 架构基线**。程序只启动模拟插件，展示从来源到收件箱的最短可运行流程。真实平台的验证结果单独见 [P0 接口报告](docs/research/platform-interfaces-p0.md)。

## 运行

Windows 11 x64、PowerShell 7。实测 JDK 25.0.1，编译目标 Java 21。默认使用 `JAVA_HOME`，本机未设置时回退至 `C:\Program Files\Java\jdk-25`，也可传 `-Jdk`。首次构建需要联网下载 Maven 3.9.11 和依赖到 `.local/m2`。脚本不会修改系统环境变量。

```powershell
& ./tools/dev.ps1 verify
& ./tools/dev.ps1 demo -Offline
```

选择记录查看详情，用方向键浏览，勾选筛选框只看有截止时间的事项。演示数据存放在 `.local/demo/inbox.db`。重复启动仍为三条。演示不连接真实账号，不发送消息或提交任务。

| 命令 | 用途 |
| --- | --- |
| `& ./tools/dev.ps1 smoke -Offline` | 无窗口跑通插件发现、两页拉取、去重与 SQLite 入库 |
| `& ./tools/dev.ps1 ui-smoke -Offline` | 启动窗口，检查 3 → 2 → 3 条，自动退出 |
| `& ./tools/dev.ps1 verify -Module core -Offline` | 仅验证指定模块和依赖，编译产物按模块隔离 |
| `& ./tools/Measure-Java.ps1` | 分开统计正式、测试、P0 源码的物理行及估算代码行 |

开发脚本用 Maven Wrapper。也可在 IDEA 中导入根 `pom.xml`。直接执行 `mvnw.cmd` 时使用 Maven 默认缓存，可能需要重新下载。`-Offline` 适用于已缓存当前依赖的开发脚本。

## 开发入口

- [协作规范](AGENTS.md)及[三个独立对话的启动词](docs/tasks/README.md)
- [架构与边界](docs/architecture/p1.md)和[如何新增插件](docs/architecture/plugins.md)
- [平台接口验证](docs/research/platform-interfaces-p0.md)

首批并行开发完成后，由主对话集成一个真实输入插件，再贯通规则、任务、紧急提醒和简报。正式存储隐私措施、安装包、长期稳定性测试仍待完成。
