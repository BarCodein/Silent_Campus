# A · 第十三轮交付

STARTED　2026-12-31 北京时间 16:50:25。BASE 09a5c5c36ce5317851c08452d9aae33f73bfbe0b。主程序课程同步与跨线验收。app、desktop、plugins/mooc、core 起始无改动，索引空。

## 主线验收 · PARTIAL

基线、开工时间见上。本机 Windows，JDK 25，Java 21 语言级别，本机 Chrome，Playwright 1.55，离线缓存，宿主构建启用 course-web。未使用外部解答模型。B 的现场为本轮唯一专用会话，A 未重开、未访问个人库。各线耗时重叠，不相加。

| 项目 | 证据 | 结论 |
|---|---|---|
| 真实目录、课期、清单 | [B 的现场报告](../agent-b/REPORT.md)与[授权核销](../README.md)。本人手动导航，唯一课程卡匹配同一次页面加载的选课期和清单，复读一致 | 本人辅助 PASS。12/12，测验 6、作业 6、截止 12，提交状态未知 12、互评状态未知 6。折叠状态无法得知个人是否已完成 |
| L1 自动恢复 | 既有独立入口首个停点仍是登录跳转，未新增重试 | BLOCKED。不能判定掉线 |
| L2–L5 正式目录、同步、工作区与重启 | 当前应用与插件的本人交接入口只做合成验证。本轮现场用辅助入口，现场之后完善的正式版本未对真实课程执行 | 实站 NOT_TESTED。没绑定、读题、开启答题、提交或写平台 |
| 宿主与插件 | B 隔离测试 38 项，核对 7 个源码指纹和 5 份报告。A 用真实插件做断网定向测试；另用合成连接器走正式个人窗口和临时加密库 | 离线 PASS。支持本人确认后核对、丢弃候选、主动绑定、首轮同步结果、查看进度和重启。未将两个分段测试算作全程实站 |
| 题面到模拟回执 | [C](../agent-c/REPORT.md) 提取、应用 SubmissionPreparation、[D](../agent-d/REPORT.md) 测试副本按[共同样例](../FIXTURE.md)联调 | 合成 PASS。固定回复，非模型评测，非真实平台协议 |

### 入口与限制

含网页组件的版本进入「来源 → 课程与课堂」。保留原「核对课程」，按当次诊断分别显示首页跳转、身份、期次、登录或普通失败。新增 MOOC「由我打开课程目录」，仅在未绑定且具备能力时显式申请专用窗口。五分钟内先在已登录首页确认，其次进入我的课程并确认卡片。窗口内核对不自动授权绑定。关闭取消、超时中断，不把该回调复用于后台。核对成功后仍需本人填写显示名、勾选授权并确认才会启用。绑定成功不等于首次同步成功。原自动核对与预览超时不变。

建议下轮把第一目标放在本人能在应用看到真实清单。复用已证实的同窗链路，让用户主动打开官方目录和清单后就地读取，确认后再导入当前课程，不依赖独立恢复成功。保留正常后台恢复作为独立验收项。另获本人许可再做新窗口、绑定、重开及按需展开状态说明，未获许可不继续实站。

### 复现及失败修正

按[隔离约定](../DELIVERY.md)使用 target-round13/A/host 和 target-r13-A。A 的首次宿主定向 6 项通过，窗口 1 项通过。接线中间 B 仍在编辑，独立副本因目录方法尚未齐备编译失败，补齐后重建通过，未代改 B。guided2.log 的 8 项覆盖取消、确认、恢复及不复用人工回调，含合成 JavaFX。最终 source3.txt 记录实际覆盖的 22 个文件，逐个用 git hash-object --no-filters 核对。以下命令在已覆盖的副本上运行。

```powershell
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD='1'
$filter='MoocQuestionFragmentsTest,MoocDirectoryTest#explicitOwnerArrival*+matchedEnrollment*,CourseConnectorHostTest#guidedDirectory*+publicCourse*+weeklyAssessments*,Round12WindowCheck'
& ./mvnw.cmd -o -B -ntp "-Dmaven.repo.local=$pwd/.local/m2" -f target-round13/A/host/pom.xml -pl app -am -Pcourse-web "-Dqc.buildDir=target-r13-A" "-Dtest=$filter" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

- C 交付 9 项、D 交付 8 项，原始 5 份源码与两份报告指纹相符。C 停写后，A 在隔离副本删除第二个文本题的题号，旧版忽略该题，gap1.log 为预期红灯。集成修正拒绝无题号、隐藏或嵌套的题块及隐藏选项。新增用例以外其余 9 项仍通过。C 初版源码与测试对象前缀 4ef1ce3e、4e2e48a9，集成版 5914cc64、52fa1392。仍需平台总数或题号清单才能发现整块完全未下发的情况。
- join3.log 全部 16 项过，插件 12、宿主 4，约 62 秒。B 的两项只复核与本次应用衔接的人工目录、同期开课目标。未重跑全仓。
- 跨线临时验证在 target-round13/A/bridge。以宿主 Surefire 报告中的 java.class.path 加插件 test-classes 编译 Sample13.java 与 Journey13.java，运行 org.quietcampus.app.Journey13 docs/agents/round13/FIXTURE.md。取同一文档的两段 HTML，断网 Chrome 中抽取，走正式渲染、固定 JSON 和再次读取校验。四题读取 3 个选项和 2 个文本，7 个控件值，模拟平台存 1 条。重建客户端只查询操作号、完整目标、请求号及结果。另作同号重复提交负例，不增记录。作业对原文复核后写临时文本框读回一次，承诺勾选未变化，未派发。缺图在解答前停止。join3.log 记录复测 JVM 约 19 秒，浏览器网络请求、实站操作、模型调用均 0。桥接和浏览器产物保留在忽略目录，未接入正式执行。

### 手写公式 · 本机对照

[原例、实验和限制](../../../../docs/research/formula-r13.md) · [脚本](../../../../tools/p0/formula-r13/README.md) · [E 交付](../agent-e/REPORT.md)。本机查看 target-round13/E/run-001/report/index.html。A 在 target-round13/A/handwriting-comparison.html 提供无外链单文件样张，含公式对照长图。两者为本机忽略产物。A 使用原图中文字行和公式的本机输出，在独立 HTML 内按同一行位置混排。交互页三种切换各见 10 个公式展示位，单列放大通过，内嵌版核对 41 处图像引用的 18 份源文件摘要相同。

1. 看原始轨迹，Bimo 的第四行第二个「向」触发 point_limit，合成稿第 34 个字，550 个点，原始 SVG 仅该位置为红色。48 个字形都标为 native 不能证明所有字都完整。样张保留此失败。基于本次样张，优先 PenGPT-Chinese 与现有 Java 公式，字重及颜色衔接较好。合成文字中关于原值的措辞不严谨，核对页已注明「经过平衡位置时速率最大」。
2. 九组公式中 Java 有七组输出，矩阵、分段未生成。Md2Handwriting 的括号偏高、负号靠近等号，矩阵样例缺外围括号。hfmath 的矩阵结构清楚，分段条件的比较命令却显示为字面文字。应按公式结构逐项判定。两条路线均不足以整体替换现有引擎。
3. 未训练、未接入产品，汉字模型与公式分别生成。Holograph 尚未复现，依赖和数据条件见 E 报告。

### 收尾

17:09 主线定向联调通过，17:21 E 完成交付。独立核验 E 的三份输入、预览和资源清单摘要，57 份资源哈希全部一致，51 个不同的本地页面引用均可达。等待 E 期间完成独立视觉比对，未重跑生成模型。17:22 复核周余 33%，所有外线均停写后改 PAUSED，按 37 个已核对文件分模块本地提交。B 为 ec0b0bd，C 含集成纠正为 1baee1d，D 为 d61d0e4，A 为 cb4cb3e，E 为 f98c36e。最后归档为 CLOSED，未推送。保留原有规范改动、其他调研、雨课堂实验和个人记录。
