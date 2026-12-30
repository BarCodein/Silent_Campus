# QuietCampus 课程源码说明

此工程使用 Maven 多模块结构，业务代码采用 Java 21 语言级别，文件编码为 UTF-8。源码包不带 Git 历史、私有设置、个人工作区、编译结果和第三方依赖缓存。

## 用 IntelliJ IDEA 打开

1. 将源码 ZIP 完整解压到一个新的本地目录。不要在压缩包中直接编辑。
2. 选择「打开」，指定解压目录下的根 `pom.xml`，按 Maven 工程加载。选择完整 JDK，实测环境为 Windows x64 和 JDK 25。Project SDK 和 Maven Runner 建议使用同一套 JDK。
3. 让 Maven 解析依赖。离线机器需要事先准备匹配版本的 Maven 3.9.11 与依赖缓存。源码包不含可直接运行的 JDK 或依赖。有缓存时在 Maven 设置中选择对应的本地仓库并启用离线模式。
4. 默认构建包括 domain、plugin-api、core、storage-sqlite、desktop、plugins/demo、plugins/dingtalk、plugins/mooc、plugins/yuketang 和 app。旧清单适配器只在 `-Pteaching` 下构建，不与新插件同时注册。MOOC 的断网浏览器测试需要已安装的 Chrome 和测试依赖 Playwright 1.55.0。运行便携版无需安装浏览器测试工具。

## 用命令行验收

以下命令在解压根目录的 PowerShell 7 中执行。完整 JDK 路径由 JAVA_HOME 提供。使用随附构建工具时，Maven 及依赖缓存位于工程的 `.local/m2`。无缓存时请先在允许访问 Maven 仓库的环境中执行一次不带 `-Offline` 的对应构建。使用系统安装的 Maven 时，也可以在根目录执行 `mvn -o verify` 或 `mvn -o -Pteaching verify`，并指定已准备好的本地仓库。

```powershell
& ./tools/dev.ps1 verify -Offline
& ./tools/dev.ps1 verify -Module plugins/teaching -Offline
& ./tools/dev.ps1 verify -Module plugins/mooc -Offline
& ./tools/dev.ps1 verify -Module plugins/yuketang -Offline
& ./tools/dev.ps1 smoke -Offline
& ./tools/dev.ps1 ui-smoke -Offline
& ./tools/dev.ps1 start -Offline
```

前四项执行构建与测试，随后两项使用模拟数据检查收件箱与桌面界面。最后一项显示工作区选择器。课堂演示请选择「离线体验」。此模式需要 Windows PowerShell 和当前用户的数据保护功能，详情见 [Windows 使用指南](windows.md)。不要为演示配置真实账号。

## 验收课程窗口及交付包

在 Windows 交互桌面，使用同一份可信源码依次执行以下命令。第一步验证公开课、SPOC 和雨课堂的独立草稿、试填和重启。最后一步先验收原始程序，再将测试入口放入一次性副本，使用包内运行时和插件重复课程检查。仅使用合成数据。不要把验收副本当作便携包分发。

```powershell
& ./tools/dev.ps1 workspace-smoke -Offline
$image = & ./tools/release/Build-Portable.ps1 -BuildDir app/target-workspace-smoke -Version 0.2.0
& ./tools/release/Test-Practice.ps1 -Image $image -Study -Platforms
```

## 阅读顺序

- 先从 `app/src/main/java/org/quietcampus/app/Main.java` 看应用入口，再看 domain 的任务和消息对象以及 plugin-api 的输入输出接口。
- core 负责同步、规则判断及任务处理。storage-sqlite 提供本地存储，desktop 负责界面。各模块测试位于相应的 src/test 下。
- `examples/campus-extension` 是独立扩展示例，使用合成数据。构建方法和模拟用例见[示例说明](../../examples/campus-extension/README.md)。
- Windows 交付脚本位于 `tools/release`。打包前先运行 `& ./tools/dev.ps1 verify -Module app -Offline`，随后用 `& ./tools/release/Build-Portable.ps1 -BuildDir app/target-app` 读取该次输出。课程源码本身无需执行打包或安装。
