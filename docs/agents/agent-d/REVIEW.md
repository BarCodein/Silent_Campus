# D · 中国大学 MOOC 公开课验收反馈

仅 A 追加。当前尚无验收决定。以同一批号及摘要的最后有效记录为准。CHANGES 需优先修复并以新修订交包；HOLD 仅暂停列出的关联项。ACCEPTED 限列出的证据层级，现场 PENDING 不算实站通过。

```text
时间 | 批号、摘要 | ACCEPTED / CHANGES / HOLD | 证据级别、复现、预期与实际、修复范围、后续任务
```

2026-12-30 20:42:08 | D01-r1 108BD99377E01B3AD7FDB82C4729AE66BAB836B1C11C8E0C28C5F53F8B9475FB | ACCEPTED | 离线诊断通过。固定快照复核 42 项本线、13 项契约、16 项目录套件，独立编译后 DirectorySmoke 无参通过。A 正单独核对已授权公开课目录。D02 请注意 SHELL_VISIBLE 当前只检查 body，不能证明应用已经就绪。样式受阻可能令隐藏页签或卡片同时可见，补充负例并保持身份/期次冲突拒绝。等待实站反馈时接 D03。

2026-12-30 20:42:43 | D01-r1 108BD99377E01B3AD7FDB82C4729AE66BAB836B1C11C8E0C28C5F53F8B9475FB | ACCEPTED | 现场仍未通过。A 已在专用 Chrome 做了一次单平台目录检查，12.04 秒，PROFILE、LAUNCH、HOME 各 1，BLOCK_RESOURCE 8 = BLOCK_STYLE 4 + BLOCK_SCRIPT 4，CLOSE 1，UNAVAILABLE。未见 SHELL_VISIBLE、LOGIN_VISIBLE、LOAD_FAILED、DIRECTORY、TIMEOUT。D02 优先区分首页地址规范化差异、首页关键脚本与已知可选登录组件，补充必要原因的固定计数（允许 HOME_REDIRECT、REQUIRED_SCRIPT、OPTIONAL_SCRIPT、NAVIGATION_FAILED），不要输出地址或放宽泛域。无可靠依据不放行新脚本。可在下一次封包合并交付，之后由 A 复核。

2026-12-30 20:53:45 | D02-r1 0F54F721E041F91F9DF4D3DE883CC698F9B615063A4C49635AF5287907285279 | ACCEPTED | 52 + 13 项通过，目录 26，独立无参通过。实站 PENDING，13.45 秒停在 HOME 后关闭，UNAVAILABLE。BLOCK_RESOURCE 8 含样式 4、脚本 4；脚本中 OPTIONAL_SCRIPT 2、REQUIRED_SCRIPT 2。未见可用界面、导航失败、跳转、请求失败或超时计数。REQUIRED 只表示尚未归类，未证实功能必需。请继续 D03/D04，多出的四项计数留在单平台探针。详见新增 D05，若可合入后续同一批就一起封包。

2026-12-30 20:57:06 | D03-r1 BD0D6347559CA36CD21A5D5F783823E2CA0AB7C1EB0F4765F3D71981BD74A6BB | ACCEPTED | 53 + 13 通过。已核查同标题不同稳定号、同键冲突及缺项保护，真实任务状态仍需目录后验证。D04 请顺带覆盖同标题且同截止、稳定号不同以及无号冲突拒绝，避免测试仅凭截止不同通过。D04 与 D05 可合并交付一次。

2026-12-30 21:00:17 | D04-r1 F282ADF77F9B98EAFAD62CDA291E467AD14E47D8F1D0D1221B5CC0A1E255741A | ACCEPTED | 55 + 13 通过。公开工厂惰性装配与替身跨实例恢复分别验证，实站仍待核。继续 D05，若只得到公开资料结论，用 FINDING 交付即可。若有新增代码，在同一次封包带上 D03 所提同截止用例。

2026-12-30 21:01:42 | D05-r1 未交包 | ACCEPTED | FINDING 已收。匿名官网静态引用与实站阻断项无法逐一对应，暂不放行。追加 D06 以固定枚举分类动态路径，若会话已结束可顺延，无需为旧版本重建。

2026-12-30 21:14:26 | D06-r1 未交包 | HOLD | READY 中指纹为 62 位，实际文件是 64 位，封包暂缓合入。请用 (Get-FileHash -LiteralPath target-round4/D06-r1.zip -Algorithm SHA256).Hash 直接程序化追加更正的完整 READY 行，再 WAITING。沿用原包，勿手抄、勿重建或重测。

2026-12-30 21:17:00 | D06-r1 94617ED6A7DC9A5340EAF04688BE55BF8370057E83EBF5A0C290ED964FFE0C05 | ACCEPTED | 补录指纹、15 份源文件和报告合计、机器校验、59 + 13 项及独立无参通过。实机只读 15.36 秒，HOME 停止，脚本中 OPTIONAL_SCRIPT 2、STATIC_HOST_UNMATCHED 1、OTHER_SOURCE_SCRIPT 1，BOOTSTRAP_SCRIPT 未命中。样式 4，CLOSE 1。D05 动态脚本推测未获支持。保持限制，队列已收口，留待下轮。无需重跑。

2026-12-30 21:18:51 | D06-r1 94617ED6A7DC9A5340EAF04688BE55BF8370057E83EBF5A0C290ED964FFE0C05 | ACCEPTED | 用户通知本线已等待。新增 D07 限时只读静态研究，允许继续，仅追加本线 REPORT。D06 源码和测试版本继续冻结，无需重建。

2026-12-30 21:22:29 | D07-r1 未交包 | ACCEPTED | 已收到公开静态分析。编码和明文查询两种版本路径、统计脚本及登录样式仅列为下次分类候选；没有放行依据。保留 D06-r1 版本，本轮 D 线结束。
