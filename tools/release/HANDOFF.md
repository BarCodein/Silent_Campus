# 04 · Windows x64 本地交付

## S–U · 课程源码、归档验收与 Windows 使用说明

在仓库根目录使用 PowerShell 7.2 以上、Git、完整 JDK 和已有 .local/m2。01 先选定已审核的本地交付提交。命令只接受 7 至 40 位十六进制的本地提交哈希，建议使用完整哈希。下面的参考提交用于重放，发布时应换成包含最新版文档及工具的交付提交。

```powershell
$revision = '4bd75906fa938f74f590a47cfedcb07b9b159b04'
$zip = & ./tools/release/Export-CourseSource.ps1 -Commit $revision
& ./tools/release/Test-CourseSource.ps1 -Commit $revision -Archive $zip -CheckOnly
& ./tools/release/Test-CourseSource.ps1 -Commit $revision -Archive $zip
& ./tools/release/Test-CourseSource.ps1 -Commit $revision -Archive $zip -Teaching
```

- Export-CourseSource 只读取指定提交的白名单 Git 对象。每次使用全新 `.local/release/04/source-*/`，输出 ZIP 与 SHA-256。只纳入明确模块包内的业务及测试 Java、Maven 工程与 wrapper、正式资源、独立插件示例、必要脚本及 docs/delivery/source.md、windows.md。IntelliJ IDEA 直接打开根 pom.xml。排除私有 IDE 目录、工作树变化、探针、缓存、账号、编译产物、内部任务与交接、研发辅助、研究记录和仓库元数据。按路径、文件类型、大小、UTF-8 和明显敏感内容检查，无法识别所有嵌入源码的个人信息，选取提交前仍需人工审核。扩展包结构或新资源需显式更新 CourseSources.ps1 白名单。
- Test-CourseSource 核对文件数、顺序、大小写、重复、权限、逐字节 Git 内容与摘要，验证通过才解压。CheckOnly 不运行构建。构建使用全新随机目录、临时用户目录、独立 settings 和缓存的 Maven 3.9.11 离线运行，不加载开发工作树的 POM 或类文件。逐模块检查输出 JAR、测试报告及类路径，最后用解压目录新建的 3 个依赖 JAR 验收独立扩展示例。构建会执行指定提交的代码，只应选择可信提交。离线参数不等同于对不可信代码的网络隔离。
- 实测 4bd75906 的 236 个文件两次导出 SHA-256 均为 `7C69177E4DD6808CCFF96E94C891E5FF874764A29A3985C654DADEE2CB2BFAEA`。默认 8 模块 456 项、含 teaching 的 9 模块 469 项全过，两个独立树均通过 API 1 扩展示例。13 个禁用路径拒绝，替换 pom.xml 单字节并同步篡改校验值仍被拒绝。旧提交不含本轮新写的工具与文档，归档不会从未提交的文件补录。
- 复验更新后的本地提交 `5b9322c45b99e9b89a956b37e70b47fae104c528`。242 个文件，归档 SHA-256 为 `7317B1BA09A3E15E7923165D8E7AA63D7BDABBE08BB36A463D7BEF0CFA129FA8`，含教学模块 9 模块共 480 项通过，无失败、错误或跳过；独立扩展示例通过。该提交含新版 DwsLocation、绑定和缺失库保护，尚无本轮 docs/delivery、tools/release，01 需选定合入后的提交重新导出。
- Windows 说明覆盖便携启动、每用户安装、配置目录、退出、备份、回退、能力边界及安全局限。已跟进宿主 DwsLocation 固定路径变更，打包清单兼容旧 PersonalCheck 和新 DwsLocation。新版默认 `%LOCALAPPDATA%\QuietCampus\Tools\dws.exe`，显式 QUIETCAMPUS_DWS 绝对路径优先。下面 O–Q 的工作目录回退仅描述当时的快照。

## O–Q · 2026-12-30 后续构建和自检

使用 01 提供的 app/target-app 完成新构建。此镜像早于存储 R 批次的容量回滚修复，最终交付需要从更新后的编译结果重新构建并复验。以下路径替代后文首次 L–N 快照，均相对于 `.local/release/04/d53ac7fe840f/`。

| 产物 | 字节数 | SHA-256 |
| --- | ---: | --- |
| QuietCampus-0.1.0-windows-x64.zip | 61688856 | DF98364E531A4A07E297F5EF8D54EAEE95BF2830EDB974D40BF20F72C3911090 |
| installer-af4797b336e6/QuietCampus-0.1.0-user-x64.exe | 61699584 | 680D7973EAAFBD87ABC0F66399C4F9688F5A3E4EAC893A7453074BAB7462E263 |

```powershell
$image = & ./tools/release/Build-Portable.ps1 -BuildDir app/target-app
& ./tools/release/Test-ReleaseInventory.ps1 -Image $image
$installer = & ./tools/release/Build-UserInstaller.ps1 -Image $image
$temporaryImage = & ./tools/release/Test-UserInstaller.ps1 -Installer $installer
& ./tools/release/Test-Practice.ps1 -Image $temporaryImage
```

- O 仅用本地刚生成的安装器，脚本强制空白临时根、隔离工作目录与用户目录变量。安装器仅带 --self-test 参数进入自检，在读取系统用户目录之前分流，复用生产 Install 解压与目录发布函数，不执行实际安装入口、开始菜单或系统配置操作。9 种非法路径、损坏载荷、解压中断后重试、同名版本拒绝覆盖均通过。临时安装后逐个比对 188 个文件，再从临时镜像运行三个入口，全部通过。自检生成的测试文件仅保留在忽略的随机目录中。
- P Build-Portable 自动复核运行时模块许可 19 份、13 个 JAR、SQLite 原始许可、依赖版本与 Windows PowerShell。负例实测拒绝破损声明和多余数据库文件。未单独取得完整 OpenJFX 配套许可及源码，清单不等于外发许可审计。不检查或运行本机 DWS。当前宿主采用启动进程的 QUIETCAMPUS_DWS 完整绝对路径，未指定时从当前工作目录查找 `.local/dws-p0/dws.exe`。安装快捷方式把工作目录设为版本目录。建议 01 在交付前去除对可变工作目录的回退。勿将 DWS、探针、账号或资料放进发布包。应用内 app/legal/THIRD-PARTY.txt 另列外部条件。
- Q 使用测试专用 UI Automation 程序，仅对本轮启动路径及进程的「离线体验」按钮执行操作。全新的临时中文路径下 --practice 创建合成工作区，第二个目录仅放该临时库、缺少 profile.dpapi。无参选择器可见「无法加载离线样本。请重试或退出。」且文件哈希不变。补回同一临时配置，在同一选择器重试后出现离线体验窗口，正常退出。验证需要系统 Windows PowerShell、DPAPI、.NET Framework UI Automation 和可用交互桌面。不选个人工作区。旧 L–N 包一次未检测到离线窗口且进程返回 0，当前 app/target-app 包上述实测通过。直接 --practice 绕过选择器，建议 01 核对初始化 ready 异常能否显式提示，不能只靠退出码判定。
- 未测试真正安装位置、系统快捷方式、真实账号、其他用户或干净机器。用户本地安装前仍需 01 选择最终编译快照和接线。未提交或发布。

## L–N 首次构建步骤

在仓库根目录使用 Windows x64、PowerShell 7.2 以上、本机完整 JDK 及已完成的应用构建。等待宿主构建结束后运行。脚本仅读取指定的 classes 与 dependency，不启动 Maven，不下载依赖。建议针对 01 最终验收通过的构建目录重新生成一套产物。

```powershell
$image = & ./tools/release/Build-Portable.ps1 -BuildDir app/target-workspace-smoke
& ./tools/release/Test-Portable.ps1 -Image $image
$installer = & ./tools/release/Build-UserInstaller.ps1 -Image $image
```

- 首步可加 `-Jdk 'C:\Program Files\Java\jdk-25' -Version 0.1.0`。默认优先 JAVA_HOME。每次用 `.local/release/04/<随机目录>/`，保留已有产物。便携 ZIP 和校验值位于该目录，应用镜像在其「便携 应用」下。安装器与校验值在本次 installer-* 目录。只交付 ZIP 或安装 EXE 及对应的 .sha256，构建临时文件不要分发。用 `Get-FileHash -LiteralPath $installer` 核验。
- jpackage 生成运行时、窗口启动器、主类和相对路径配置。JavaFX Windows 模块独立放在 app/fx。第三方依赖版本锁定并对照本地 Maven 缓存的 SHA-256。正式应用仅复制 org/quietcampus/app 下编译类，项目 JAR 仅允许编译类、CSS、服务注册及 Maven 元信息。缺依赖、未知依赖和额外资源均终止。宿主升级依赖或引入教学插件时须同步审核清单、模块和许可。本轮应用构建不含教学插件。
- 对代码、CSS 和已编译依赖的信任以 01 指定构建为界，文件检查不能替代上游审计。运行时自带标准配置、证书信任库、合法声明及应用启动配置。未打包仓库、开发 JDK、源码目录、探针、账号配置、个人数据、消息、日志或用户密钥。未打包 Chrome 或 DWS。真实模式的外部前置条件仍由宿主处理。

## 验收结果

2026-12-30 使用 JDK 25.0.1、JavaFX 21.0.8、已有 app/target-workspace-smoke 构建。首次在受限环境调用 jpackage 报告目标不可写，经构建权限审批后成功。JDK 工具只用于构建。两套独立镜像均完成最终三项验收。测试进程的 PATH 不含 Java，环境中没有 JAVA_HOME 或开发类路径。使用含中文和空格的新工作目录和独立用户目录，不修改系统环境。未在另一台无 Java 的机器实测。

| 验收项 | 结果 |
| --- | --- |
| QuietCampus.exe --smoke | 退出 0，合成库 3 条消息和 2 个任务 |
| QuietCampus.exe --ui-smoke | 退出 0，合成界面 3 条记录，筛选 2 条 |
| 不传参数 | 按本次进程及同路径直属子进程核对「QuietCampus · 选择工作区」并关闭，退出 0，未选个人工作区 |
| 首次安装包静态验证 | 188 个 ZIP 项逐个比对镜像，读取 PE 托管资源，比对内嵌 ZIP 的尺寸与 SHA-256，通过。未执行安装器 |

首次构建目录为 `.local/release/04/c8afc7130ec6/`。它是既有编译快照，与后续工作树修改无自动关联。

| 产物 | 字节数 | SHA-256 |
| --- | ---: | --- |
| QuietCampus-0.1.0-windows-x64.zip | 61622245 | ED45EC0EE0CCCD61F4D2B89088C036F8C77F2ABC87AE7D53DD343F447C9ABBB4 |
| installer-161e00754826/QuietCampus-0.1.0-user-x64.exe | 61630464 | 14FEEB0E0731524DF5DE9C8B407B8C561FA51235A197182104C8BF16B3DC4AC6 |

## 当前用户安装方案与限制

本机 PATH、常用程序目录及本地工具缓存未发现 WiX、Inno Setup 或 NSIS。本轮选择系统自带 .NET Framework 4.x 编译器生成带 asInvoker 清单的 Windows x64 安装器。安装器只内嵌生成时冻结的 ZIP，在用户明确确认后才会校验载荷并解压到当前用户临时子目录，完整后移动到 `%LOCALAPPDATA%\Programs\QuietCampus\<版本>`，通过 WScript.Shell 新建当前用户开始菜单快捷方式。不提升权限，不注册服务，不更改注册表，不自动运行。相同版本或同名快捷方式已存在则拒绝。若 WScript 被禁用，提示从版本目录启动。

- 不含系统注册卸载、自动更新或签名。退出应用后手动移除对应版本的安装目录与该版本快捷方式即可。先核对该目录未存放用户文件，保留另行保存的个人工作区和密钥。不同版本并列安装。异常中断可能留下 .pending-* 目录。未做实际安装、卸载、非管理员账号或干净虚拟机验收。
- 后续若需要标准 MSI，可在构建机准备与 JDK 兼容的 WiX，另用 jpackage 的 --app-image、--type msi、--win-per-user-install 等选项，并单独验收升级和卸载流程。本轮未安装任何系统依赖。
- 应用内 app/legal 与 runtime/legal 保留本机可用声明。随包清单记录 OpenJFX、SQLite JDBC、JSON.simple 及运行时来源。未完成对外分发的许可、对应源码提供、签名及 Windows 信誉验收。校验值用于发现内容变化，不能代替签名。本轮未发布产物。
