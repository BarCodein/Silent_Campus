# Astra B · 中国大学 MOOC 公开课

[本轮共同接口与权限](README.md) · [上轮交接](../../../plugins/mooc/HANDOFF.md) · [早期实测](../../research/mooc-p0.md) · [Study Pilot 实测](../../research/study-pilot-runtime.md) · [选型](../references.md)

第二轮版本 `c7a6dcf` 的 MOOC 目录约 35.8 秒后返回 UNAVAILABLE。历史探针曾读到 12 项，不能把旧数量写死。本轮只处理近代物理公开课（`section=mooc`）。暂停 SPOC 开发、实站读取和跨入口关联，保留旧实现和数据。

### B7 诊断

对比已提交 `tools/p0/mooc/MoocDualRead.java`、`MoocBrowser` 与 `MoocConnector`。逐阶段检查首页登录标记、“我的课程”入口、页面跳转、实际选中标签、在学卡片、可见学期及身份。实现共同约定 `MoocConnector.withDiagnostics` 和测试包 `org.quietcampus.mooc.DirectorySmoke`。补 `MoocDirectoryTest`。涉及登录的代码先交本机 A 审查，独立期不访问真实会话，不读取真实课程。允许合成断网浏览器。

### B8 修复清单

只查 MOOC 在学列表中的近代物理，唯一匹配且账号、课名与期次复核通过后，才读取“测验与作业”。核对同名、无 href、账号切换、标签未更新、静态资源缺失、部分分页。只允许有证据的官方只读路由和必要静态资源。未知请求先归类，不全放开。公开课不可用时报告具体阻塞，不切换其他入口。

### B9 验收

- 离线需证明公开课网页经过生产定位及解析，身份缺失、同名、错页签、过期、加载不全、请求受阻时安全失败。验证重复拉取、状态变更、恢复点和关闭。确认 `DirectorySmoke --directory-only` 只查 MOOC，成功和失败都不发起 SPOC 请求。诊断不得泄露信息。
- 实站由 A 只读验证。记录唯一匹配、作业和测验数量、截止时间、完成状态、重复同步及重开结果。成功标准是正式插件读到获准清单或能证明明确空清单。身份或期次未确认只报目录层。未通过时交接最后阶段、错误类别、阻断计数、最小修正建议。
- 本轮不进入试卷、取题、展开答题控件、提交、互评、启动视频或调用模型。历史操作回执仍为 UNKNOWN。交接后只向 A 报告一次，等待用户另行安排。
