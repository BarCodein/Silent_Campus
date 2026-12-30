# E 线 · 第六轮交付记录

仅 E 追加。PREPARED 不写开工记录。批准后记录北京时间和基线，收尾写一次最终结果。若阻塞只补一条最小依赖说明。

- STARTED　时间、BASE、起始指纹和本轮范围。
- READY / PARTIAL / BLOCKED / FINDING　完成范围、命令、通过与失败、输出位置、变更路径和最终指纹。分别标注静态分析、离线合成、真实只读、实站未经验证。
- 交接　复现步骤、未解决风险、后续最小动作。记录实际起止、测试耗时和等待，勿记真实身份、网页原文、凭据或账号信息。

## 本轮记录

- STARTED　2026-12-31 00:14:55 +08:00；BASE=`8b7f3d0a38d0fdb1eb4bad4dab19f16616712567`；E 线起始摘要=`E3B0C44298FC1C149AFBF4C8996FB92427AE41E4649B934CA495991B7852B855`（无文件）；范围 E61–E63，仅合成样本、公开资料与隔离预检。

## 最终结果

- **PARTIAL**　2026-12-31 00:24:11 +08:00 收尾；实际起止 00:14:55–00:24:11（约 9 分 16 秒），等待其他线/用户 0 分钟，未轮询其他线。离线研究、合成实验与门控入口已完成；没有真实通知/QQ/微信会话证据，故按验收表不作实站 PASS。
- **E61 收尾**　公开证据与本仓旧探针失败把 `0x80070490` 高度收敛到“未打包宿主无包身份和清单 `userNotificationListener` 能力”；微软 issue #6172 是他人复现、贡献者评论，不是官方最终结论。未在本机有包身份条件下验证，也未重跑真实监听。
- **E62 收尾**　交付 `tools/p0/notification-r6/Test-Notifications.ps1`（无参离线）、`SyntheticNotificationLab.java`、公开元数据助手、门控的注册/释放探针源码及包装脚本、占位稀疏包清单。默认路径只查公开元数据/自身包身份、编译预检、未签名清单校验和自建合成源，**不调用真实监听、权限请求、历史枚举或清除**；探针带 `--authorized` 的真实路径从未执行。
- **变更路径**　`tools/p0/notification-r6/` 下 7 个新增文件；`docs/research/notification-r6.md` 新增；本 `REPORT.md` 仅追加。未改 POM、共享接口、构建工具或他线文件；未安装、签名、导入证书、改设置、发送系统通知、暂存、提交、切分支、推送或派生 Agent。
- **静态证据**　[研究稿](../../research/notification-r6.md)记录了官方文档与 issue 链接、旧 P0 证据、QuitBot/wxauto/openclaw-weixin 固定提交源码复核。`javac -Xlint:all --release 21` 退出 0；无暂存内容，`git diff --check HEAD -- tools/p0/notification-r6 docs/research/notification-r6.md` 退出 0；UTF-8/尾换行/行尾空白人工脚本检查 0 个问题。
- **离线合成证据**　PowerShell 7.6.9（环境自带便携版）与 Windows PowerShell 5.1.26100.10248 均退出 0，输出一致：

```text
NOTIFY_ENV windows=10.0.26300.0 winps=5.1.26100.10248 metadata=PRESENT packageIdentity=NONE sdk=10.0.26100.0 registrationProbe=COMPILED manifest=VALIDATED_UNSIGNED realNotificationApiCalled=false
NOTIFY_SYNTHETIC_OK checks=136 qq=68 weixin=68 callbacks=14 bodyAccesses=14 duplicates=8 outOfOrder=4 removals=2 gaps=12 registrationFailures=2 contentFailures=2 postExitCallbacks=0
```

  PS7 测试耗时 5507 ms、PS5.1 测试耗时 3902 ms。实验覆盖订阅、到达、重复、乱序、解除/撤权、退订、注册与内容失败及重试、合成账本重启、退出后回调/正文访问不增加；不相关应用拒绝时正文访问为 0。`qq`/`weixin` 只是匿名种类的合成检查数，不是真实平台测试。
- **探针与清单证据**　包装脚本无参退出 2；编译与未签名预览包校验分别输出 `REGISTRATION_PROBE_COMPILED listenerCalls=NONE`、`REGISTRATION_PACKAGE_VALIDATED sdk=10.0.26100.0 install=false sign=false`。无参运行编译出的探针退出 2；主线错误入参退出 2；Java 错误 CLI 调用退出 2 且无成功行。清单静态校验确认 `runFullTrust`、`unvirtualizedResources`、`uap3:userNotificationListener`、`AllowExternalContent=true` 且 SxS 身份一致。**包未签名、未注册、未安装，有包身份的运行时仍为待验。**
- **E63 收尾**　QQ、微信分别按私聊、群聊、前台、最小化、静音、折叠、重启列出真实“未测/UNKNOWN”与候选边界；未保存真实正文。两者当前均保留原生提醒，不接自动采集或历史补拉；Windows 通知预览至多映射为 `PushInput` 提示，不能承诺会话/消息 ID、完整性或撤回。官方机器人、人工导出/备份和 UIA 路线已分开裁定。
- **最终指纹**　开工（无文件）`E3B0C44298FC1C149AFBF4C8996FB92427AE41E4649B934CA495991B7852B855`；最终 `AA5AB56AA0ACCB6524D44EC5A61CD6F28522D9A664896A26EA2F737D8BCC184D`（`Lane.ps1 -Mode Seal/Verify`，files=8，state=RUNNING，HEAD 等于 BASE）。测试前后两次 Seal 与一次 Verify 均相同；临时目录 `target-round6/E` 无残留文件。
- **交接**　由 A 审核本报告并集中申请隔离环境中的测试包签名/注册与通知访问；获批后先运行门控探针，只有注册/释放通过才继续 QQ/微信隔离合成消息实测。当前不申请权限、不进入真实客户端；真实 API 预检仅完成公开元数据和自身包身份检查，`realAccess=NOT_TESTED`。
