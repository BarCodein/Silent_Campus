# A 线 · 第六轮交付记录

仅 A 追加。PREPARED 不写开工记录。批准后记录北京时间和基线，收尾写一次最终结果。若阻塞只补一条最小依赖说明。

- STARTED　时间、BASE、起始指纹和本轮范围。
- READY / PARTIAL / BLOCKED / FINDING　完成范围、命令、通过与失败、输出位置、变更路径和最终指纹。分别标注静态分析、离线合成、真实只读、实站未经验证。
- 交接　复现步骤、未解决风险、后续最小动作。记录实际起止、测试耗时和等待，勿记真实身份、网页原文、凭据或账号信息。

2026-12-31 00:13:27 | STARTED | R6 lane=A mode=Begin state=RUNNING head=8b7f3d0a38d0fdb1eb4bad4dab19f16616712567 changes=0 files=64 sha256=A784B05ED4B995E9F4AE96754ABBB083B6EB419C4C72154B2448C0EF2DFEDFD8 | A61 已绑定课程重启与完整性核对。

2026-12-31 00:18:03 | A61 | LIVE | 受审 C53-r5 宿主重开前后均 CURRENT、游标存在、成功时间存在。用户确认来源页已同步 31 条并正常退出。通过正式存储 API 只读检查，代次 1 → 2，31 个不同键、31 条课堂、0 空标题。随后独立观测副本仅在终页与官方分页回执处增加内存计数，保留原导航、范围、请求守卫、账号和班级核对。用原有绑定和游标 open → pull → close，19.39 秒。课堂筛选 20 + 11，末页 has_more=false。31 个可见标题和日期时间与回执顺序逐条相符，独立重建的时间和标题键、返回次序、入库键与标题全部一致，游标稳定。程序和浏览器残留均 0。未出现新增课次，不能据此宣称已测真实新增或开课提醒。

2026-12-31 00:25:57 | A62 | READY | 诊断副本先定位到同总数的错误课次与网页替换课次仍能过关，两个离线用例先失败。新实现核对官方每页成功状态、标题顺序及数量，失败不交付半页。定向 9 项通过。Test-DevelopmentLane.ps1 -Lane yuketang -Delivery 134+13 全通过，61 秒，Seal 前后 7F140BA2AE1CB4295CF3B2F8FA49478BC923BCC121F6C8A36965C3024961D050。新增验证后的插件在独立只读宿主再次核对已绑定课程，17.75 秒，31 条一致，新增、变化、缺失各 0，终页游标一致，个人程序和专用进程前后均 0。真实未见新课次、开课和失效，相关判断限合成。

2026-12-31 00:25:58 | A63 | STARTED | 用户实机截图中输入框与说明混同，CourseWindow.review 的无边框 TextField 继承透明底，且空白文本可启用确认。集成只改 desktop 的 CourseWindow 和 app 的 StudyWindowCheck，合成验证两平台。

2026-12-31 00:27:36 | A63 | READY | 分别在 desktop/src/main/java/org/quietcampus/desktop/CourseWindow.java 与 app/src/test/java/org/quietcampus/app/StudyWindowCheck.java 增加关联标签、可见边界、空白校验与两平台窗口回归。以受审第五轮应用和本轮两份编译结果，150% 缩放运行 StudyWindowCheck，COURSE_HOST_WINDOW_OK synthetic=true checks=338 reopened=true sends=0。没有重建个人绑定。

2026-12-31 00:32:02 | A64 | READY | 五线 Verify 与各自 Seal 一致，主程序和窗口两份源码均与快照一致。复现时在干净的 84bef59 上用 JDK 25 及已有离线缓存，禁浏览器下载，执行 `& ./tools/dev.ps1 workspace-smoke -CourseWeb -Offline`。996 项通过。WORKSPACE_OK、COURSE_HOST_WINDOW_OK checks=338 reopened=true sends=0。A 抽查排版样张并核对 7 对导出图与回读图，均一致。E 只审查门控、元数据和合成证据，未申请通知权限。B 实站身份未证，未接手个人绑定。六次分模块本地提交已完成，无跨线退修，详见[验收表](../ACCEPTANCE.md)。
