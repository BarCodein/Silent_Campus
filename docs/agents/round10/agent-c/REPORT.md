# C · 第十轮交付记录

- STARTED　2026-12-31 13:46（北京时间）。唯一开关 `STATE=RUNNING`，`BASE=HEAD=3592803ba01a6a6017f8444ffbd23af460355d5d`。以 PowerShell 7.7.1 在仓库根先查 `git status --short`，再运行 `Lane.ps1 -Lane C -Mode Begin`，成功输出 `R10 lane=C mode=Begin state=RUNNING head=3592803ba01a6a6017f8444ffbd23af460355d5d changes=0 files=0 sha256=E3B0C44298FC1C149AFBF4C8996FB92427AE41E4649B934CA495991B7852B855`。仅用既有核准字体缓存与合成物理稿，只写 `tools/p0/paper-r10`、`docs/research/paper-r10.md`、本线 REPORT，产物只进 `target-round10/C/`；不换字体、不动正式渲染器与 POM、不联网、不安装、不调用外部模型、不操作真实账号、不派子任务。

## A 接手修正 · 样张保留

原报告只计算完全不重叠的新增块，漏掉了一个原块分成多个仍有重叠的片段。用户授权 A 在 C 停写后修正统计及结论。两档均有正文分裂风险，志莽行书组合中档降为风险对照。以[双尺度复核和说明](../../../research/paper-r10.md)及 A 的最终交接为准。下文为修正前的工作时间与原始交付凭证。

## 封版结果 · READY（2026-12-31 14:12，北京时间）

- **时间与开工：** 13:46–14:12 连续工作约 26 分钟，Seal 与 git status 复核完成；无等待其他线、外部服务或人工确认的时段，无睡眠/轮询占位。写本 REPORT 的收口时间计入完成，之后停写。开工条件满足，Begin 0 文件/0 改动；封版时唯一 README 仍为 `STATE=RUNNING`、`BASE=HEAD=3592803ba01a6a6017f8444ffbd23af460355d5d`。本线无交付阻塞；用户最终选型尚未发生。
- **最终交付：** [run-005 索引](../../../../target-round10/C/runs/run-005/index.md)；[顶层索引](../../../../target-round10/C/index.md)；[研究记录](../../../research/paper-r10.md)；[P0 README](../../../../tools/p0/paper-r10/README.md)。`run-005` 共 214 个文件（含 class 与索引）、56 PNG、14 PDF；**两字体各 6 档、12 张同稿整页**（另 2 张 70px 放大诊断页），每档有 PDF、3:4 同部位局部、1:1 局部、readback、`style.txt`、`metrics.txt`。`run-001`–`run-004` 是保留的淘汰/标定运行，未覆盖或清理。
- **改动范围：** 只在 `tools/p0/paper-r10/` 新增 6 个 Java 源、`Test-Paper.ps1`、`README.md`，并新增 `docs/research/paper-r10.md`，共 9 个 owned 文件。未改正式 `desktop`、`PaperFormula`、POM、共享接口、构建工具、字体文件、旧轮或其他线；未暂存、提交、切分支、推送、重置或清理。`run-005` 使用固定合成物理稿、种子 81437、1240×1754、相同墨色/字号/版式/公式。只读取仓库外既有核准字体缓存，无下载、安装、系统字体修改、个人笔迹或外部模型。

### 队列与结论

| 项目 | 结论 | 证据/结果 |
|---|---|---|
| 固定输入、原样与字体 | **PASS** | 两候选真实文件/版本/OS/2 字重/许可/来源已核对：Long Cang 2.001 与 Zhi Mang Xing 2.001（均 OS/2 400、SIL OFL 1.1），SHA-256 见索引；原样页与第九轮对应 PNG、PDF **文件哈希相同**；所有变体 17 行、14 个公式框/区域与公式像素不变；页 1240×1754 |
| 细化/均衡实验 | **PASS（有限结论）** | 各字体完成原样、仅变细、仅均衡、组合轻、组合中五档，并额外交过细反例；`thinPx` 与单侧 `balance` 独立。4× 掩模全部 12 档 `new/lost/merged_components=0`、`holes_closed=0`、`clipped=0`；推荐 Long Cang `combined-mild`、Zhi `combined-moderate`。局部与整页见 run 索引 |
| 测量与质量证据 | **PASS（代理指标）** | 固定稿 112 个规范汉字、38px、4× 超采样、距离脊线宽度代理给出 p05/p25/p50/p75/p95/均值；每档参数、全部位分位数、4× 与 38px `out_` 连通/孔洞、裁切、缺字回退、render/compose 耗时均记录在 `stroke-metrics.tsv`、`glyph-metrics.tsv` 与逐档 `metrics.txt`。旧断言不覆盖分裂，已补测；仍有微腔开口风险（见下） |
| 复现与交付 | **PASS** | `run-005` 完整入口退出 0，14/14 PDF 由项目 `PaperPdfReadback` 回读为 1 页、1240×1754、与 PNG 同像素；`run-004` 与 `run-005` 的 52 个对应页图/PDF/3:4/1:1/放大图哈希一致，`run-003`–`run-005` 12 张整页 PNG 相同；无参数时退出 2 且不创建 run；源文件/环境/字体审计齐备 |

### 结果选型

- **总体优先：Long Cang（龙藏体）· 组合·轻。** 龙藏体原样已偏细，组合·轻把均值从 1.946px 降到 1.842px、p95 从 3.041px 降到 2.550px，p50 保持 2.000px；重点词组“平衡位置 / 振动 / 速度”和“衡、置、振、速、度”放大页保留连带与转折。用作首选方向，最终观感由用户确认。
- **Zhi Mang Xing（志莽行书）· 组合·中** 是该字体内更有效的硬笔化档：均值 2.599→1.873px，p50 2.5→2.0px，p95 4.243→2.693px；但风格仍明显偏毛笔重墨，且 4× 微腔开口 20、新微孔 14，均高于龙藏体组合·轻。修正后仅作风险对照。其保守档为组合·轻；`balance-only` 收敛有限且在 4× 有 11 新孔、8 孔开口（38px 另有 2 个孔闭合），不作首选。
- **反例：** 两款 `over-thin` 明显过细（Long Cang p50 1.000px、Zhi 1.118px），虽仍部分可读，不推荐；4× 新微孔分别 4/11。`thin-only`、组合·中可作更强/更细对照。`balance-only` 的 Long Cang 在 4× 零拓扑变化，但整体只略减、38px 记录 3 个孔闭合，不足以为主选。
- **共同边界：** 只对目标显示字体的汉字轮廓过滤；未改拉丁、数字、标点或公式字体。没有改变全局不透明度、没有缩字、模糊或加连接线。4× 掩模在志莽中档检出 14 个原块分裂，但仍有少量微腔开口/微小新孔；38px 输出掩模的阈值检查还会出现单像素级合并/孔洞变化（推荐的 Long Cang 组合·轻为 `out_merged=8, out_opened=9, out_newHoles=7, out_closed=0`；Zhi 组合·中为 `2,54,38,0`）。这些是未完全消除的细线结构风险，不能据代理计数外推为无损伤。

### 验证、封版与资源

- **复现命令：**

```powershell
$fonts = Join-Path $env:LOCALAPPDATA 'Temp\qc-r9-c-342739e1\fonts'
$ps7 = Join-Path $env:LOCALAPPDATA 'Temp\QuietCampus-PS7-7.7.1\pwsh.exe'
& $ps7 -NoLogo -NoProfile -File ./tools/p0/paper-r10/Test-Paper.ps1 -FontDir $fonts
```

  实际输出：`R10_FONT_OK font=long-cang styles=6 originalPng=round9`、`R10_FONT_OK font=zhi-mang-xing styles=6 originalPng=round9`、`R10_RENDER_OK run=target-round10/C/runs/run-005 fonts=2 styles=6 pages=12`、`PAPER_R10_OK ... pdfReadback=exact`，退出 0。`-FontDir` 缺失/不存在时输出 `SKIP` 并退出 2、未新建 run；无参行为已实测。
- **两次 Seal：** PowerShell 7.7.1 在仓库根执行，第一次 14:12:31、第二次 14:12:41，均输出 `R10 lane=C mode=Seal state=RUNNING head=3592803ba01a6a6017f8444ffbd23af460355d5d changes=9 files=9 sha256=4D775C94F41DBB096BFF63C0017E64B9805E57A3587A52E5937F593201D9EF60`。两次为同一摘要；REPORT 不进摘要。Seal 后已查 `git status --short`：其他线改动原样保留、共享索引为空，本线只新增允许路径；随后只写本报告并做只读核验。
- **缺字/回退：** 以显示链审计，两款各 208 个非空白散文码位、121 个不同码位；分别缺 1 次 `U+00B7` 并回退 Yozai Light=1，未解析 0。所有档相同。
- **PDF/证据等级：** 14 个 PDF 均由本机项目 `PaperPdfReadback` 回读一致；它不是独立 PDF 查看器。未使用 OCR、语义笔画识别、真实笔压采集或独立阅读器。Seal 前链接 112 个全部存在；owned 文档/源码 UTF-8 无 BOM、无尾随空白；图像尺寸、PDF 结构、PDF 回读、页面/局部/放大文件一致性检查通过。检查脚本自身的路径/尾部解析误报已修正。
- **资源与隐私：** 字体、许可和临时文件只在 `%LOCALAPPDATA%\Temp\qc-r9-c-342739e1` 供复核，未进仓库或交付目录；无个人字迹、真实账号、作业、令牌、凭据或真实通信。未安装软件/字体、未写系统字体表、未执行新外部程序；fontTools 4.68.0 只作既有临时环境的只读元数据核对。所有 Java/PowerShell 运行进程均已退出，无后台作业。
- **最小下一步与停写：** 用户查看[主运行索引](../../../../target-round10/C/runs/run-005/index.md)中的龙藏体组合·轻、志莽行书组合·中及其 1:1/放大页，确认是否接受这种“收粗、保留细线”的方向；如需更细可看组合·中（龙藏体），但需接受更多微腔/细线风险。若要正式采用，须另立字体分发与渲染器接口任务，并补用户目检、其他字号/系统、独立 PDF 与完整回归；不得把本轮 P0 当正式接入。**本报告写入完成即停写；状态 READY。**
