# 第十一轮 A · Windows 后台提示与集成

STARTED · 2026-12-31 14:58 北京时间。BASE eed85ca3cc53eeb429797cef6c29ef9f72452a60，周余 40%。启动时 A 的 P0、研究和产物路径为空。沿用既有雨课堂等工作树差异，不动其内容。仅按本轮范围验证。

## Windows 窗口验证

15:04 真实客户端观察结束。A 复用第九轮限定窗口思路，独立探针见 [操作说明](../../../../tools/p0/im-host-r11/README.md)。首次编译旧编译器路径解析失败，改用 Join-Path 后编译通过。首次合成用例预期隐藏仍能见到新增行，实际 List 由 1 变成 0。保留这个负结论，新增隐藏顺序对照和恢复显示后新增可见的正对照。未将控件变化解释成收件。

PowerShell、系统 .NET Framework x64 编译器。最终运行目录 target-round11/A/probe-3d5b4f69e1a44bb3a8246d0110c7d6a4。BackgroundCheck.exe SHA-256 为 539F370C657D30BABE4F5627797C601D2349C839820177AEA48635A61DED2BDA。以 git hash-object --no-filters 核对输入。

| 文件 | 测试输入 |
|---|---|
| Build.ps1 | 49bc9681baf67205bc30437f13f32366895d5eeb |
| Fixture.cs | 51d90f5a2c1efc76601dd2d96b0e1d978068c631 |
| Measure.cs | 18f4331999da824b71996fcb49f85ecaaa75695b |
| Run.cs | e6377fb53d4cabba843f2234e0284e976a20ee9b |
| README.md | bdc1055d38b0ba0ee63d1064a7b59a912e7885e7 |
| comparison.tsv | 713c1c4ff8067330c0c0feda5ccaea46f987d46a |
| docs/research/im-host-r11.md | 6a3e9e7fe92b25ac30f14f3fa25390d21e204225 |

fixture 约 0.83 秒，FIXTURE_OK。可见/最小化/隐藏的总控件数为 9/7/7，列表项 1/0/0。隐藏状态新增不可见，恢复后可见 2 行，再新增变为 3 行。真实授权一次，未重跑。启动后微信 5 个有效样本、QQ 1 个有效样本，约 7 秒后失去两个窗口。退出码 0 仅说明观察器正常结束。结果见[现场记录](../../../research/im-host-r11.md)。

idle 合成双窗口通过，300 秒、233 轮、CPU 0.111%、平均专用工作集 37.80 MB、采样峰值 55.88 MB。用户确认收至托盘后普通测试私聊均已送达，微信闪动，QQ 未见明显反应，两者在 Win+N 均无留存。当前暂缓集成，未申请通知访问、未改自启动、未重启。

## 分线复核

**D · 研究通过。** 用户在 DSH 启动。15:14:03 停写。15:15 已按报告复核 6 个 SHA-256、A 与 D 的 15 条路线共用 18 列且无重复 ID 或空字段、42 项来源。抽查两页官方帮助并重新加总 API 36.1 四项下载量为 2,610,630,045 字节。本人普通私聊和现有普通群均未找到合适的官方个人收件方案，结论只涵盖已查资料。微信模拟器路线存在账号风险，QQ 同设备类型限制及登录共存待证。没有安装或运行虚拟机，不把配置建议或安装体积当作实际资源测量。见[D 线报告](../agent-d/REPORT.md)。

**C · 样张复核。** run-005 的 33 个输入摘要、两张整页 PNG 和两份 PDF 均匹配。查看两张三栏同稿及原尺寸局部，龙藏体更接近细笔，志莽行书仍有较强顿笔。按两个字体各 112 个不重复汉字逐行核算，四倍掩模分裂为 0、0，正文原块分裂由上轮的 12、13 降为 8、4，正文合并仍有 9、2。重点“置、动”均未检出分裂。降低了断笔风险，未证实已消除软笔感。正式桌面不切换。

复现限制沿用[此前本机基线](../../../../tools/p0/paper-r9/README.md)。除授权字体外还依赖未入库的 target-round10/C/runs/run-006 样张和 target-round8/A/pen-sample 下两个实验源文件，不可把新检出仓库当作具备完整本机缓存。与仓内第七轮同名类对照，R7Seed.signed 使用截断到 ±1 的高斯值乘幅度，高斯标准差 0.48。R7Style 的 BODY_DX、BODY_DY、BODY_ROTATION_DEGREES、BODY_SCALE、LINE_DX、LINE_DY、LINE_SLOPE_DEGREES 依次为 2.05、3.65、4.65、0.073、5.8、2.0、0.19。未更换本机参考输入。

C 于 15:18 停写。已核对[交付记录](../agent-c/REPORT.md)中 4 项源码与说明摘要，复用入选版固定种子、公式和 PDF 回读结果。用户可以直接看[龙藏体](../../../../target-round11/C/runs/run-005/fonts/long-cang/physics.png)与[志莽行书](../../../../target-round11/C/runs/run-005/fonts/zhi-mang-xing/physics.png)。

**B · 真实入口分段。** 三次现场均单独取得许可，已结束并释放。第一窗提前确认，第二窗本人看到清单但程序在地址处中止。第三窗本人、页签、单卡和官方来源均通过，仍在文档路径限制处中止。用户图示证明新版测验与作业使用按周分组的 assessments 路径，可见单元测验、单元测试、作业和截止；未证明完整条数、提交状态或稳定自动入口。未保存图片、学期号、个人信息和真实任务内容。

15:19 已审 B 首批辅助检查结果。12 项定向验证通过，重用相同版本的结果。复核发现正式 MoocBrowser 入口仍强制旧片段，已请原 B 在本轮原范围补同课程同期开课条件下的正式清单入口。仅离线验证，不新增实机。

**宿主定向验证。** 首次接线版本 MoocBrowser.java 在测试前后 git hash-object --no-filters 均为 8e2edcfe7e248014a4ed9c9ec4d7d7aaada2fe20。独立 PowerShell 进程运行以下命令，日志 target-round11/A/host-e8c6d5a7/host.log。3 项通过，失败、错误和跳过均为 0，测试 3.403 秒，命令 18.47 秒，与 B 的正式插件回放重叠。宿主使用替身及临时工作区，覆盖范围限制、重启后账号归属和失败保留进度，不验证网站。

~~~powershell
$env:MAVEN_ARGS='-Dtest=CourseConnectorHostTest#authorizedDirectoryAndProductionHostSkipPausedSectionEvenWithSavedBinding+publicCourseConfirmsNicknameButKeepsOwnerFingerprintAfterRestart+lastGoodStateSurvivesExpiredCursorWrongScopeLoginAndNetworkFailure -Dsurefire.failIfNoSpecifiedTests=false'
& ./tools/dev.ps1 test -Module app -CourseWeb -Offline
~~~

## 最终验收

2026-12-31 北京时间 15:27，CLOSED，周余最近一次为 38%。A、C、D 完成验证，B 部分完成。工作树原有差异独立保留，未推送。

- 8ab1a56 对应 [B 的追加交付](../agent-b/REPORT.md)。五份测试及实现文件摘要全匹配。正式插件先复现旧地址误拒，再验证已核实本人、同课同期开课标识的入口。插件 30 项及契约 6 项通过，辅助检查另测 12 项。正式入口合成读取 2 行，辅助工具分周样例 3 行。宿主测试对应相同插件源码。自动认证与开课期仍有缺口。下一步在另获许可后先核对新版分周行结构、数量与截止，验证真实清单读取，暂不扩大到作答。
- 554fc9a 对应 A 与 D 的通信验证。没有可推荐的免手动确认、可靠后台接收方案。保留原生提醒。0202560 对应 C 的硬笔样张，建议先看龙藏体。
- 四线约 14:59 至 15:14 同时进行。C 于 15:18 交付，B 发现正式接线缺口后追加验证，15:23:40 完成。15:24:59 暂停至 15:27 归档约 2 分钟，含核对源码、分批提交与记录。最后一条线停写至归档约 3 分 20 秒，含交付消息处理与 Git 本地署名重试。没有串行重跑模块或全量构建。
