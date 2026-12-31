# Astra A · 第九轮验收记录

准备期间四线 Inspect 均为 PREPARED，HEAD 342739e，A 81 文件、B 19 文件、C/D 新目录各 0 文件，四线起始改动均为 0。工作树另有非本轮改动，保持原样。未启动任何开发或实机验证。

## A91–A93 · PARTIAL

2026-12-31 12:54–13:08 北京时间。获准开工，周余 46%，按用户要求将停止线改为低于 10%。A Begin 文件 81、改动 0，原 B 对话已续接，C/D 由用户在 DSH 启动。代码、自建窗口和现场核对交错进行，未等待新消息而停止开发。仅改 [P0 实验](../../../../tools/p0/im-host-r9)和[研究记录](../../../research/im-host-r9.md)，未改正式宿主。交付前后 Seal 同为 FCC8BC010CDE61FE83EF8FB5CC12CA687B66D1EF6C93F501FFC5331AB358F9FF，共 89 个文件、8 个改动。

- 12:58–13:02。首次拖选未命中且无采样，改倒计时选取。本次真实微信仅手动指定一个独立测试窗口，基线 8 个可遍历控件、0 个标准列表、0 行。126 次采样，稳定计数变化 0。用户决定不发，提前正常退出。没有实站投递样本。没有读取聊天正文、标题或联系人，未做 QQ 实机或系统通知授权。无可靠消息标识，不开放正式接收。
- 13:06–13:08。根目录 `& ./tools/p0/im-host-r9/Test-Scope.ps1`，6 项 JUnit，合成序列 42 行、4 次确认、重开新增 0。加 `-WindowCheck` 自建列表和邻窗实际运行，10 行 2 个 JavaFX 隐私弹窗、2 个确认，重开新增 0。分别记录自建控件和测试编号映射，不能外推实站。
- 预验 D 样本，加 `-LaneD` 和 `-LaneD -WindowCheck` 各一次。拒绝 43 个负例；54 行独立预期逐行一致，合成 QQ 8、微信 10 共 18 次弹窗和确认，重开重放新增 0。事件文件 SHA256 90906CA05BD6E285021A337D5E392993871AFD57FD9889791CDE8A25FBE70FF9。最终交接后核对版本。四条命令均退出 0，JavaFX 21 在 JDK 25 下有 Unsafe 弃用警告。

## A94 · 增量验收

12:58–12:59，B 的一次人工同窗已用尽。本人、入口及目标均核对到，旧单卡边界 0，同一直接父元素下可见 4 个链接。没有进入课程、绑定或读取清单。专用进程占用已归零。

13:12 核对 [B 交付](../agent-b/REPORT.md)，19 文件中 7 项变化，Verify 与机器报告均为 48B240F6704BA7731AFDAC39C675D640F3A244024C81A64BD006CA44FDFF5B46。CheckReport 成功，92 项插件含 50 项目录、13 项契约均通过。核对指定双层片段、初次与复读地址一致性、独立标题及封面、内部控件隔离、同址和错期负例。官网模板仅支持推断，不等于实站重测。缺完整期次或期号时保留 TERM_MISSING。未知认证跳转继续拒绝。L1–L3 阻塞，L4/L5 未测，未启用绑定。

13:12 核对 [D 首版](../agent-d/REPORT.md)，59 个文件，首版 Verify 为 EAF7A079D05EB97B5BFEFBFB68890F5DE9A6DC24EFCA41F626ABB0B17CC32D51，样本、逐行预期和负例清单与预验版相同。实测普通合成窗口的回调与基于快照的检测均有局限，统计分母分别为操作步骤与到达编号，不能混报。初版无参测试会清空输出目录，要求修正为只写独立新目录并保护已有文件。未在共享目录运行清理代码。

13:18 [D 修订](../agent-d/REPORT.md)通过。新 Verify 为 0BD6FE807F7EC1A01467D01B35CD3FBEA1B405E078864C5928396498D5A7657A，共 59 个文件。入口只在新的 runs/run-NNN 内测试，已存在的固定样本按摘要核对，不清空目录。D 记录 166 个原有文件未变。A 独立核对 run-002 与固定输入的全部 47 份文件一致，事件、逐行预期及负例索引与此前交叉回放摘要一致，复用已通过的弹窗结果。自建控件的回调覆盖 4 个到达步骤，也在 4 个无关步骤产生信号。按快照观察在两组各漏掉 5 条里的 1 条。不能据此开放真实来源。

13:14–13:21 集成。在 target-round9/A 下从 BASE 的正式工程和工具创建独立副本，叠加已核实的全部 19 个 MOOC 源文件，使用原离线缓存。首次申请运行窗口验收超时，未启动。第二次执行 `& ./tools/dev.ps1 workspace-smoke -CourseWeb -Offline` 退出 0，构建 6 分 07 秒，1,075 项测试，失败、错误、跳过均为 0。通过 EXTENSION_WINDOW_OK、WORKSPACE_OK、STUDY_WINDOW_OK、COURSE_WINDOW_OK、PLATFORM_WINDOW_OK、COURSE_HOST_WINDOW_OK。仅本机合成数据，未运行个人工作区。代码验证与 C、D 同时进行，未重新构建各线交付包。

## 样张抽验与复现

已核对 [C 的研究记录](../../../research/paper-r9.md)。以完整样张 run-001 的四个换字版本、四个弯曲提按版本和原图制作[本机对照页](../../../../target-round9/A/compare/index.html)。18 份 PNG 和 PDF 的文件哈希与完整样张相同。逐个确认 PDF 只有一页，直接解码内嵌的 1240×1754 RGB 图层，与 PNG 逐像素比较，九份差异均为 0。三段独立公式带与原图像素一致。断网 Chrome 在 390 和 1280 宽度验证切换、互换、重置、局部 3∶4 与整页比例，9 个选项的原图和 PDF 均可用。产物只留本地。

目检[同词对照](../../../../target-round9/C/runs/run-001/strokes/phrases/page.png)，龙藏体的“动”“速”有清楚的字内连带，适合优先看整页。Yono Hand 0.100 比较清楚，牵丝少。志莽行书较重。悠哉 Light 弯曲、提按只能改原有形状，过强会使笔画发抖。龙藏体在本稿的中点需回退。8 个字的中线笔顺试验只模拟运笔力度，四款公开字体混合字库 28 次命中、1 次回退，尚未验证同一个人多份字形。未改正式字体或分发字体。

### 无上轮样张时的额外复现步骤

本机样张及字体不入库。C 的脚本依赖上轮两个临时 Java 文件，直接在干净副本中无法编译。以下只在没有旧样张的新副本运行。使用 PowerShell 7、JDK 25、已有 Gson 缓存，先将 `$yozaiFont` 设为获准的悠哉 Light 本机文件绝对路径。未找到字体且缺少基线时实测失败，必须检查退出码。13:21 以明确路径补测通过，未运行字体下载。使用第七轮源码恢复第八轮参数后，重建原图 SHA-256 为 7657D961004A4E3B33D09E8947E62E0358C99829E56E8722ECC2430E48CF59E3，5 张 C92 图片均与 C 交付逐文件相同。

~~~powershell
$ErrorActionPreference='Stop'
$origin='tools/p0/paper-r7/src/org/quietcampus/desktop'
$out='target-round8/A/pen-sample'
if(Test-Path -LiteralPath $out){throw '需要无旧样张的新工作目录'}
$style=Get-Content -Raw -Encoding utf8 -LiteralPath "$origin/R7Style.java"
$seed=Get-Content -Raw -Encoding utf8 -LiteralPath "$origin/R7Seed.java"
$values=@{BODY_DX='2.05'; BODY_DY='3.65'; BODY_ROTATION_DEGREES='4.65'; BODY_SCALE='0.073'; LINE_DX='5.8'; LINE_DY='2.0'; LINE_SLOPE_DEGREES='0.19'}
foreach($name in $values.Keys){
    $style=$style -creplace (" double "+$name+" = [0-9.]+;"),(" double "+$name+" = "+$values[$name]+";")
}
$seed=$seed.Replace('(random.nextDouble() * 2.0 - 1.0)','Math.clamp(random.nextGaussian() * 0.48, -1.0, 1.0)')
New-Item -ItemType Directory -Path $out | Out-Null
Set-Content -LiteralPath "$out/R7Seed.java" -Value $seed -Encoding utf8
Set-Content -LiteralPath "$out/R7Style.java" -Value $style -Encoding utf8
& ./tools/p0/paper-r9/Test-Paper.ps1 -YozaiFont $yozaiFont
if ($LASTEXITCODE) { throw 'Rebuild failed' }
~~~

## 收口与后续

13:23 [C 交付](../agent-c/REPORT.md)通过独立实验验收，15 文件，Verify 为 C4BDB8D51C394BD789C7C062C224B139FBA4A0B46C8E3CB600949E3D4A7C0CE7。产物索引 102 处本地链接均可解析。无同一书写者多样本证据。全部停写后，A 在 PAUSED 再次核对四线摘要、基线、空索引与 B 机器报告。新文件 UTF-8 检查通过，只有用于验证解析器拒绝 BOM 的负例含 BOM。未提交样张、字体、账号或个人材料。

| 本地提交 | 范围 | 本轮结果 |
|---|---|---|
| a26c555 | B，约 18 分 24 秒 | 正式 MOOC 地址及课程卡片修正，仍待实站验证 |
| 0d386b7 | D，含修订约 23 分 43 秒 | 普通控件观察和离线事件样本，不能判定真实消息 |
| 184624c | A，开发和初验约 14 分钟，之后交叉核对、集成和收口 | 微信一个限定窗口观察，合成双平台提醒，未向正式应用接入 |
| d33c9cb | C，约 29 分钟 | 独立硬笔样张、字体对照、模拟提按和回退 |

北京时间 12:54 至 13:25，约 31 分钟。A 预验和集成与其他线重叠，最后一线交付到归档约 2 分钟，未将并行构建时间重复计入串行耗时。结束时周余约 44%。未推送。用户当前可在本机打开对照页和 PDF，正式应用没有新增可用账号绑定或自动接收承诺。

优先解决公开课的两个独立条件。先核实可受控的官方登录交接，再找能确认同一开课期的稳定字段，缺项继续拒绝绑定。通信后续须另获许可才做限定窗口真实新事件对照。若只有控件变化则继续用原生提醒。手写先请用户目检，确认候选后再决定接入。无新授权，不再开窗。
