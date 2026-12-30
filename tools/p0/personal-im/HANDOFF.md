# DPSK D · 个人 QQ / 微信 P0 交接

基线 `db1baade46f833ff3f61c5917644cc8d84dd0021`，2026-12-30。仅在本线授权路径写入；未修改正式插件、POM、构建工具、公共接口或他人文件，未暂存、提交、推送、切分支、派任务或设定时器。工作区原有其他开发线修改保持原样。

## 结论

老师发给**个人账号**的 QQ/微信私聊和既有普通群消息，当前没有可用的官方个人读取接口。建议两平台都保留原生提醒，暂缓自动采集；Windows 通知预览是日后唯一优先验证的只读候选，但旧的 `NotificationChanged` 回调 `0x80070490` 阻塞仍在。官方机器人只能作为机器人来源：QQ 官方文档新增“群消息（全量模式）”，机器人入群并开启“接收所有消息”后可收到群内普通消息；微信官方插件仍只声明 `direct`。两者都不能当作个人账号读取能力。

## 交付文件

- `tools/p0/personal-im/PersonalImCheck.java`：默认包、JDK 21 语言级别、无第三方依赖，仅接受 `--synthetic`。纯内存合成边界检查。
- `tools/p0/personal-im/UiaLifecycleFixture.cs`、`Test-UiaLifecycle.ps1`：自己启动并只查询自己子进程的跨进程 WinForms UIA 生命周期实验。
- `docs/research/personal-im.md`：D1–D3 路线、证据、选型、接口映射与真人验证计划。
- `tools/p0/personal-im/target-lane-report/verification.json`：由 `Test-ImResearch.ps1 -Delivery` 生成，**未手填**；`status=PASSED`、`realAccess=NOT_TESTED`、`qq=71`、`weixin=70`、基线为上述 HEAD。

## 实际检查与环境

- 本机为 Windows 11 x64。开始与交付时 `git status --short` 均显示其他开发线的既有改动；本线只新增上述文件。
- 首次直接运行预检时，当前命令宿主实际是 Windows PowerShell 5.1.26100.10248，因脚本 `#requires -Version 7.2` 失败。确认系统没有 `pwsh` 后，使用官方 PowerShell v7.7.1 的 `PowerShell-7.7.1-win-x64.zip`，按发布页 `hashes.sha256` 校验 SHA-256 后解压到临时目录运行；未安装到系统。可用 PowerShell 7.2+ 复现。
- 本机 Java 只有 `C:\Program Files\Java\jdk-25`，所以以 JDK 25、`--release 21` 编译；源码与机器脚本按 Java 21 语言级别处理。
- PowerShell 7 预检实际输出：`IM_READY baseline=db1baade46f833ff3f61c5917644cc8d84dd0021 mode=synthetic`。
- PowerShell 7 交付实际输出：`IM_SYNTHETIC_OK qq=71 weixin=70`（退出码 0；`qq=71`、`weixin=70` 是各自实际通过的正整数检查数）。机器报告生成于上述路径。
- 额外 CLI 边界：无参数和非 `--synthetic` 参数均退出码 2，标准输出 0 字节；失败不会打印成功行。
- 自建控件实验实际退出码 0，13 条 `Require` 断言及子进程/命令检查通过；输出如下，未纳入机器报告。

```text
target_process_verified=True
visible_fields body=True sender=True timestamp=True automation_id=True runtime_id=True body_pattern=TextPattern name_is_body=False offscreen=False
hidden_fields body=False sender=False timestamp=False window_shell_accessible=True
hidden_replacement latest_observable=False intermediate_observable=False
shown_after_hidden body=True sender=True timestamp=True intermediate_absent=True runtime_id_stable=True
minimized_fields body=True sender=True timestamp=True offscreen=True
reopened_fields new_process=True old_handle_unavailable=True body=True sender=True timestamp=True runtime_id_changed=True
```

该实验只能说明自建标准 WinForms 控件在本机 UIA 环境中的表现，不是 QQ/微信实测。

## 复现命令

在仓库根目录的 PowerShell 7.2+ 中执行：

```powershell
& ./tools/Test-ImResearch.ps1 -Preflight
& ./tools/Test-ImResearch.ps1 -Delivery
& ./tools/Test-ImResearch.ps1 -CheckReport
& ./tools/p0/personal-im/Test-UiaLifecycle.ps1
```

无第三方依赖的 JDK 21 语言级别入口也可手工编译确认（`JAVA_HOME` 指向 JDK 21 或更高版本）：

```powershell
$out = Join-Path $env:TEMP ('im-check-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $out | Out-Null
& javac --release 21 -encoding UTF-8 -proc:none -classpath $out -d $out ./tools/p0/personal-im/PersonalImCheck.java
& java -ea -cp $out PersonalImCheck --synthetic
```

自建控件脚本会在临时目录编译并在结束时清理 `.exe`/编译目录；它短暂显示自己创建的合成窗口，不打开任何真实客户端。

## 证据来源

详细论证与链接见 `docs/research/personal-im.md`。本轮核对的关键来源：

- QQ 机器人官方文档：[事件索引](https://bot.qq.com/wiki/develop/api-v2/autogen/)、[群全量模式](https://bot.qq.com/wiki/develop/api-v2/autogen/event/group_message_create.html)、[群 @](https://bot.qq.com/wiki/develop/api-v2/autogen/event/group_at_message_create.html)、[单聊](https://bot.qq.com/wiki/develop/api-v2/autogen/event/c2c_message_create.html)（2026-12-25 更新；INDEX 2026-12-18）。
- 腾讯客服：[QQ PC 导出](https://kf.qq.com/faq/161230MfMfqy161230q2ENVr.html)、[QQ 手机备份/迁移](https://kf.qq.com/touch/sappfaq/2310122aM7NJ231012ja6FzE.html)、[微信备份/还原](https://cs.help.wechat.com/hc/zh-cn/articles/11917889397775)。
- 微软：[通知监听器](https://learn.microsoft.com/en-us/windows/apps/develop/notifications/app-notifications/notification-listener)、[UI Automation 概述](https://learn.microsoft.com/en-us/dotnet/framework/ui-automation/ui-automation-overview)。
- 腾讯开源 `openclaw-weixin` 提交 `2560efe620427de3c3ceb4a6a4487fe0bab58ea0`（3.1.0-beta，2026-12-29，MIT）：`README.md`、`src/channel.ts`，后者仅声明 `chatTypes: ["direct"]`。
- 开源候选 `GEYUANwuqi/QuitBot` 提交 `5e4349d040df0959b0d95a946207c232cbb5f92e`（2026-11-15，源码可见非商业禁止再分发）：README、`docs/capabilities.md`、`docs/onebot11.md`、`tests/test_history.py`、`tests/test_notifications.py` 和自定义许可。仓库有合成测试，但本轮未克隆、安装或运行；未采信独立用户运行反馈。
- 开源候选 `cluic/wxauto` 提交 `05e5a52379c99f401dc512acfdd811b3d701da8b`（仓库推送 2026-04-13，README 指向归档 3.9.x 分支；Apache-2.0）：仓库树无测试目录；`wxauto/wxauto.py`、`wxauto/elements.py` 显示强制置前、依赖当前列表/红点和 RuntimeId。未安装或运行。
- 既有本仓证据：[QQ P0](../../../docs/research/qq-p0.md)、[微信 P0](../../../docs/research/weixin-p0.md)、[系统通知 P0](../../../docs/research/messaging-p0.md)。

对开源作者声明、源码/测试证据和本机实测已分别记录；本轮没有取得可核验的第三方用户运行反馈，也未把星标数当运行证据。

## 尚未验证 / 证据缺口

- 没有真实 QQ/微信访问授权；本轮没有登录、打开客户端、读取通知、运行机器人、获取凭据、读取聊天库或发送消息。
- Windows 通知监听器在打包 Java 应用中的清单能力、授权和实际 `NotificationChanged` 注册尚未解决；旧失败为 `0x80070490`。QQ/微信是否投递普通群/私聊到通知中心、静音/折叠/退出/重启行为未实测。
- 官方机器人真实授权、QQ 全量模式资格/限额/事件投递、微信机器人 beta 绑定和群能力未实测；未证明任何个人历史补拉。
- QQ/微信真实 UIA 的隐藏/最小化/虚拟列表/控件字段/版本差异未测；自建 WinForms 实验只证明其自身控件行为。
- 图片、文件、语音、撤回、通知 ID 重用、历史完整性和官方导出格式均未实测。

## 已知漏报条件

- 通知：未授权/撤销权限、关闭通知中心或横幅、专注助手、群静音、客户端未运行、折叠摘要、图片/文件占位、正文截断、通知替换/ID 重用、解析前无应用范围。权限撤销可能静默返回空，不能当没有消息。
- 机器人：机器人未入群或未开启全量接收、仅 @ 模式、事件订阅/权限变化、重复推送去重不全、重连间隙、群 openid 与个人账号不可映射；微信插件不声明群聊。
- UIA：窗口隐藏子控件消失、最小化只读但屏幕不可见、虚拟列表/未加载历史、自绘无正文、替换中间版本丢失、重开后旧句柄失效、RuntimeId 不是消息 ID；wxauto 还会将窗口置前并依赖红点。真实客户端比自建控件更不稳定。
- 导出：QQ 手动导出和微信备份/还原都不是实时接口，版本格式与字段完整性未验证；微信备份不是通用明文导出。

## 下一步

1. 请用户按本线交付决定是否让 A 审查并本地提交；本线不执行 Git 写操作。A 复核报告与隐私边界即可；报告仅覆盖 Java 合成入口，不覆盖 UIA 实验、实站或文档。
2. 若继续，优先做一次**隔离 Windows 用户环境 + 专用测试账号**的通知验证：必须取得用户通知监听权限和打包应用身份，先确认回调注册与合成通知，再测试一个测试私聊和一个测试群。不得读取未授权真实通知，不向模型或第三方发送内容。
3. 只有通知路线失败且用户另行明确授权，才考虑在单个选中的测试会话/隔离客户端上验证 UIA；不要启用 UIA 扫描器，不要复用 QuitBot 受限许可代码，不要安装或运行 wxauto。
4. QQ 群全量机器人可作为独立“机器人来源”备选，需管理员同意和机器人侧权限；微信只能先验证机器人直聊。两者均不解决个人账号历史，不得据此写 `PullInput` 补拉承诺。
