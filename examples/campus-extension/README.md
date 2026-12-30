# QuietCampus API 1 独立扩展示例

此目录不加入根 Maven 工程。示例插件只依赖 `domain`、`plugin-api` 和 JDK，模拟通知、归档与回执完全在内存中进行。没有账号、密钥、网络、浏览器或真实任务操作。仅合成验收宿主依赖 `core`。

## 打包与验收

使用 Windows PowerShell 7、JDK 21 或 25。在项目根目录运行下面两条命令，先生成隔离的依赖 JAR，再独立编译示例并验收。

```powershell
& ./tools/dev.ps1 verify -Module core -Offline
& ./examples/campus-extension/build.ps1 -Verify
```

仅打包时去掉 `-Verify`。离开源码树时可传入 `-ApiJar`、`-DomainJar` 指向已构建的 API 1 和领域 JAR，验收模式另加 `-CoreJar`。JDK 默认取 JAVA_HOME，或通过 `-Jdk` 指定。每次构建使用独立的 `target-extension/<随机目录>/`，最后输出 `campus-extension.jar` 完整路径。验收宿主类和 API 均不会打进插件，插件也不放入宿主类路径。

`src/main/resources/META-INF/services/org.quietcampus.api.CampusPlugin` 登记三个公开、无参的 ServiceLoader 提供者，分别声明 API 主版本 1 和 DEMO 模式。

| 插件 ID | 输入 | 输出 |
| --- | --- | --- |
| sample.inbox | 读取一条合成资料通知，保留续读游标 | 无 |
| sample.archive | 无 | 仅接受合成归档 |
| sample.both | 合成资料通知、按操作号只读查询回执 | 仅接受合成归档 |

固定账号别名为 `demo`，课程范围为 `course`，唯一目标键为 `material-1`。示例动作 `offline.archive` 只接受空参数。模拟输出只保存以操作号为键的内存回执，不保存原始请求。双向插件还允许查询 `receipt-<标准 UUID>` 范围，确认记录使用操作号作为记录键，标题为已核实目标插件 ID，正文为固定动作名。此编码只用于示例适配器，不要把普通消息当作回执。重开时模拟回执消失，不推断曾经成功。

## 宿主接入

只传入用户已审核并信任的本地 JAR。加载时就会执行插件构造器。类加载器仅隔离依赖和生命周期，不能限制恶意代码访问本机。不要扫描下载目录、使用未经审核的依赖或将扩展加入默认类路径。宿主安排后台线程进行加载、同步、执行和关闭。

```java
try (var extensions = TrustedPluginLoader.open(List.of(trustedJar))) {
    var catalog = extensions.catalog();
    if (!extensions.problems().isEmpty()) throw new IllegalStateException("检查扩展加载结果");
    catalog.enable("sample.both");
    var sync = new SyncService(catalog, inbox, clock, CampusPlugin.Origin.DEMO);
    sync.pullOnce(new SourceKey("sample.both", "demo", "course"));
}
```

- 输入为显式路径列表，不递归扫描。拒绝间接 JAR 引用。重复文件和重复 ID 只取第一次成功加载的提供者。问题列表仅含路径的零基下标和错误类别。其他可用提供者仍可按需启用。
- 所有显式扩展初始禁用。启用输入不会授权写入。仅在人工确认单条请求后才使用 `ActionCommands.authorize` 和 `execute`，持久化防重占位后方可执行。模拟回执经独立的 `SyncService` 拉取并核对。仅输出插件的目标由离线验收宿主合成。
- 可运行的完整流程见 [ExtensionCheck](src/check/java/org/quietcampus/check/ExtensionCheck.java)。[MemoryStores](src/check/java/org/quietcampus/check/MemoryStores.java) 仅为单线程验收替身，无法跨进程防重。实际宿主需另行实现原子持久化的 `ActionJournal`。
- 关闭前先停调度并等在途调用结束，再关闭加载器。脚本会移动刚生成的 JAR 并移回原处，用于验证 Windows 文件句柄已释放。重开后检查默认禁用、去重和内存回执清理。
