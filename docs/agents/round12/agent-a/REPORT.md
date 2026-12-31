# A · 主程序与集成

STARTED 2026-12-31 15:49:34 北京时间。BASE 8b1b64c75f5607e4ae1a660684b61f89b6dbe29a。A 负责课程显示与核对、离线名单、跨线验收。启动时 app、desktop、plugins/mooc 均无改动。保留原有工作树差异，分线测试隔离。

## 用户入口与验收

- 正式工作区「来源 → 课程与课堂」中，已绑定 MOOC 公开课时可展开本机清单，按截止时间查看测验与作业。进度未知单列。暂停、同步或失败时提示本机记录。只读快照不触发取题。未绑定不生成课程样本。
- 「离线体验 → 设置 → 查看自动处理名单」。两个可配置样例和一个同名人工对照。每次加入后 1 小时有效，可以撤销。点击「运行一次演示」执行一个批次。模拟核验完成仅报告一次，重开后可见已完成记录。只在离线库保存演示状态。手动触发演示，不代表个人工作区开放平台操作。
- 唯一实站窗口已释放。本人到站后程序辅助复读，两次均匹配 6 个测验和 4 个作业，10 个截止，10 个提交状态未知。页面 12 个 article 与标题筛选 10 个不一致，未证清单完整。期次缺独立依据，无真实绑定和写入。见[现场登记](../README.md)。

## 增量复核

Windows，JDK 25，Maven Wrapper 离线，隔离副本 target-round12/A/host，产物目录 target-r12-A。按[分工](../DELIVERY.md)以 BASE 导出模块并覆盖 A，再覆盖 C、D 的实现和 B 的待验源码。使用 -Pcourse-web 及下列 -Dtest 选择，命令均为 test -pl app -am。不同轮次重叠用例不累加。

- CourseConnectorHostTest 的 weeklyAssessmentsKeepSeparateIdentitiesAndUnknownProgressAfterRestart、publicCourseConfirmsNicknameButKeepsOwnerFingerprintAfterRestart 和 lastGoodStateSurvivesExpiredCursorWrongScopeLoginAndNetworkFailure。最初测试替身误用异常代替枚举，修正后 3/3 通过，second.log，11.61 秒。
- C 的两个 SHA-256 与[交接](../agent-c/REPORT.md)一致，复核原日志 15/15。D 两项摘要与[交接](../agent-d/REPORT.md)一致，原日志 24/24，含 7 项新用例。两线均用合成数据。复用对应证据。
- Round12IntegrationTest、AutomationPracticeTest 首批 5/5，batch1.log，17.29 秒。补充整链回执丢失后在原模拟平台查回，打开同一加密库，不重新读题或提交。Round12IntegrationTest 最终 3/3，batch2.log，11.53 秒。
- Round12WindowCheck 使用两个独立的合成 JavaFX 工作区。首轮测试按标题前缀选窗可能选到提醒窗，改为精确标题。windows2.log 定向通过，11.33 秒，覆盖配置、撤销、运行、重复、课程展示和个人模式无入口。测试窗口已关闭。
- B 停写后核对[交接](../agent-b/REPORT.md)的 7 个源码指纹与原始日志，清单相关 40、控件 4、末批补测 8 项均通过，含重复。拒绝 5 类题目或控件变化，合成选项读回 3，无页面请求、保存或提交。
- 跨模块回放用临时 Round12Replay 和 Round12ReplayCheck，位于隔离副本 app 的测试包内。合成页面沿用 MoocDirectoryTest.mixedArticles，临时空配置和 Playwright 拦截返回本地页面。只替换网页响应，经正式 MoocConnector、CourseConnectorHost、PersonalHost，确认合成来源，等待 CURRENT，关闭并重新打开同一临时加密库，再同步。固定时区偏移无法给 Chrome 设置时区，首轮 UNAVAILABLE。改用 Asia/Shanghai 后 replay2.log 用时 27.40 秒。两次都是 12 条记录、12 条任务，6 测验、6 作业，包括两个不含单元前缀的综合作业。截止均有，状态均未知，原记录集合相等，意外请求 0。这里的两条作业仅来自合成输入，实站其余两个区块的类型仍未知。
- 末批对齐已拒绝、预登记前中断和待核对三种情况。明确拒绝与确定未发送交给本人，不误报结果未知，不开放重复派发。finaldemo.log，Round12IntegrationTest 4 项和 Round12WindowCheck 1 项全过，13.57 秒。

## 主线判定

| 用户目标 | 验收 |
|---|---|
| 真实 MOOC 清单 | 本人辅助读取部分通过，完整性 FAIL。已修订筛选规则，合成 PASS。实站 L1 自动恢复、L2 同课期次 BLOCKED，L3–L5 正式读取、桌面与重启 NOT_TESTED。下一次只需先授权一次修后对照，不能把单独出现的期次参数直接变成绑定。 |
| 清单展示和重开 | 合成 PASS。样本含已知进度、进度未知、断网保留和同名不同任务。未向个人工作区写入样本。 |
| 自动处理名单和批量执行 | 离线 PASS。主程序注入 C 的结构化解答适配器和 D 的批量队列。未连真实模型，不验证答案正确性，未在真实平台自动提交。 |

本机 PowerShell 7 在仓库根执行 `& ./tools/dev.ps1 practice -Offline` 可进入源码版演示。未改安装包。默认列表为空，运行前可撤销。演示中的两个可配置任务完成后，在同一离线库里重开仍保留结果。

15:49:34 启动。唯一现场约 56 秒含本人操作，和其他开发交叠。16:06:21 B 最后停写，16:07:38 最后一批主线回归结束，16:08:31 前完成主线证据复核，串行约 2 分 10 秒。未执行全量回归。E 并行实验与后续归档时间另计。

验收范围包含 app、desktop 和 plugins/mooc 下 23 个源码文件。清单保存在 target-round12/A/accepted.txt，按相对路径排序，行内容为 git hash-object --no-filters、两个空格和路径，UTF-8 LF，SHA-256 为 0DFDC6AFE4D44C7041950C7088A5BDC13132F33194E3280437EBB92721AADF55。A 在 WorkspaceServices 和 WorkspaceWindow 只增加离线服务传递，PracticeCampus 保留原命令行构造，未改共享契约或依赖。

## 手写独立目检

本机样张在 target-round12/E/runs/run-001/outputs。按同一段合成物理笔记的输入对照，以下仅为 A 的目检，未对真实笔迹或作业做测试。

- Inkzi 的作者示例与本机同稿 PNG 均为 SHA-256 DCD2948F0966595F804386565C7C6102ED0B3176ED8607DA452595377333CB04。换稿后短句末尾多写字形，原文的中文逗号与公式的 ω 在这份模型上超出词表。人工分行拼接的 unified_page_manual.png 第一行有重复，最后一行的 0.08 看起来像 008。保留作连笔观感对照。
- Bimo 的 unified_main.png 线条细，但有明显折角，0.08 的小数点呈红色短横，单位被分到下一行。公式遇到 x 即停。不能把一张成功渲染的页面当作数值正确的证明。
- PenGPT-Chinese 的 unified_sheet_w30.png 为脚本排版的 28 个去重汉字。值得优先做单字变体、可读性与重复字对比。标点、数字、单位、公式应继续由已有排版器逐项保证，字表本身不足以证明整页质量。

建议保留现有渲染器和回退字形。实验模型均未接入正式应用。

## CLOSED · 2026-12-31 北京时间 16:36

[E 交付](../agent-e/REPORT.md)于 16:34:53 停写。已核对[研究稿](../../../research/handwriting-r12.md)和[本机视觉对照](../../../../target-round12/E/runs/run-001/report/index.html)的 29 份图片摘要、34 处本地图片引用和放大脚本。14 项初筛，8 项深入审阅，3 项本机 CPU 推理。判定 PARTIAL，三个均为轨迹生成，未实跑图像扩散或少样本风格迁移。权重、页面和样张保存在本机忽略目录，Git 只保留说明、脚本和合成输入。研究稿归档时仅去掉多余末尾空行，原始指纹见 E 报告，归档 SHA-256 为 4FCB815009532E7FC624C72098775247EAC731B5979D1D216D73248CF34FD6FC。

本地提交依次为 MOOC ce81f6b、解答适配 553d37d、调度 99c3c28、桌面与联调 d9a1bfa、手写实验 e59192f。未推送，未改动已有非本轮文件。最后周余 35%。各线已停止。
