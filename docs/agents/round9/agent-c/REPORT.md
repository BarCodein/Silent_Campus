# DPSK C · 第九轮交付

- STARTED　2026-12-31 12:54（北京时间）。`README.md` 为唯一 `STATE=RUNNING`；`BASE=HEAD=342739e14d208ca4113ff46b2e0938e979b77100`；`C_EXTERNAL=APPROVED`，范围仅限隔离临时目录中许可明确的免费公开硬笔字体、少量公开字形样本及合成实验，不安装字体、不执行新增第三方程序、不上传材料。以 PowerShell 7.7.1 在仓库根运行 `git status --short` 与 `Lane.ps1 -Lane C -Mode Begin`；Begin 成功输出 `R9 lane=C mode=Begin state=RUNNING head=342739e14d208ca4113ff46b2e0938e979b77100 changes=0 files=0 sha256=E3B0C44298FC1C149AFBF4C8996FB92427AE41E4649B934CA495991B7852B855`。当时无本线改动；其他线既有修改原样保留。证据等级目前仅为启动核对。

## 封版结果 · READY（2026-12-31 13:23，北京时间）

- **时间与状态：** 工作时段为 12:54–13:23 北京时间（开始只记到分钟），约 29 分钟连续开发、运行和核验；等待其他线、外部服务或人工操作 0 分钟，无睡眠或轮询占位。交付前复查唯一开关仍为 `STATE=RUNNING`、`BASE=HEAD=342739e14d208ca4113ff46b2e0938e979b77100`、`C_EXTERNAL=APPROVED`。本线无交付阻塞；C93 的真实多书写者样本和 Yono 0.300 未验，用户最终观感/选型未发生。
- **改动范围：** 仅新增本线 `tools/p0/paper-r9/`（12 个 Java 源、`Test-Paper.ps1`、`README.md`）与 `docs/research/paper-r9.md`，共 15 个 owned 文件；正式 `desktop`、`PaperFormula`、POM、共享接口、构建工具、旧轮和其他线未改。未暂存、提交、切分支、推送、重置或清理共享工作树；其他线已有修改原样保留。
- **产物：** [交付索引](../../../../target-round9/C/index.md) · [研究记录](../../../research/paper-r9.md) · [P0 README](../../../../tools/p0/paper-r9/README.md)。`run-001` 85 个文件（含资源清单）、59 PNG、15 PDF；`run-002` 为真正无参对照，39 个文件。字体、许可证原文、原始笔顺 JSON 和临时环境只在 `%LOCALAPPDATA%\Temp\qc-r9-c-342739e1`，不进入仓库或交付目录。

### 四项队列

| 项目 | 结论与证据等级 | 通过 | 失败 | 跳过或未验 |
|---|---|---|---:|---|
| C91 天然连笔 | **PASS**；本机合成离线。实际加载并渲染四款真实公开字体，核对字节指纹、真实 OS/2 字重、覆盖和回退；冻结 Yozai 布局，仅换格内真实字形。Long Cang 为首选方向，Yono Hand 0.100 为清晰备选；Yisu 连笔有限，Zhi Mang Xing 重墨且部分词难辨，为失败/反例 | 4/4 候选 + 基线；候选跳过 0 | 0 | 0 |
| C92 字内变化 | **PASS**；本机合成像素级、确定性与目检。关闭等于基线；局部位移加轻微提按不改行框、整字旋转或公式。70px 隔离页清楚，38px 正文变化偏轻；只作可关闭辅助，不冒充天然连笔 | 5/5 案例、70px 隔离页、跨进程同 seed 与末段稳定性 | 0 | 0 |
| C93 公开字库 | **机制样例 PASS；真实公开多书写者样本 NOT_TESTED**。用四款真实公开字体字形作变体，明确不是同一书写者笔迹，也不是合成占位；两 seed 稳定性与混排限制已记录。没有合法的少量公开多笔迹材料，未采集个人字迹 | 2/2 seed 页；每 seed 28 命中、1 缺字（`龘` U+9F98）、1 回退；同 seed 像素一致 | 0 | 真实多书写者范围 1 项未验；候选字体跳过 0 |
| C94 运笔选型 | **PASS**；本机合成离线。用 8 个公开笔顺记录（76 画）做中线编号、自写受控提按及字体同区词组对照；压力宽度是算法模拟，不是采集的真实笔压，未在相邻笔画/汉字间加线。可用于诊断，不作可用字体 | 8/8 字、2/2 页；缺失/未解析 0 | 0 | 0 |

**C91 证据：** 四候选与基线均 1 页、17 行、14 个公式内框；`lineInfo`、公式区域列表及公式内框像素一致。散文口径 208 个非空白字符、121 个不同码点；缺字次数依次为 Yozai Light 0、Long Cang 1（`U+00B7`）、Yono 3（`U+00B7`、`U+3000`）、Yisu 2（`U+3000`）、Zhi 1（`U+00B7`），未解析均 0，均成功回退 Yozai Light。Yozai Light 的真实 OS/2 字重为 300，四候选均为 400；JVM 无假粗体/斜体。真实文件 SHA-256、版本、许可、来源、覆盖及整页指纹见 [字体审计](../../../../target-round9/C/runs/run-001/fonts/font-audit.tsv) 和[字体摘要](../../../../target-round9/C/runs/run-001/fonts/summary.txt)；基线 PNG SHA-256 为 `7657D961004A4E3B33D09E8947E62E0358C99829E56E8722ECC2430E48CF59E3`。

**C92 证据：** 关闭态 `off` 与原 `physics.png` 逐像素相同；`bend-81437`、`mild-81437`、`mild-81439`、`stronger-81437` 相对关闭态分别差 75,956、82,941、83,920、93,072 个像素（强对照不推荐，不是测试失败）；各案例行几何、公式几何和公式像素不变。同 seed 重复及 run-001/run-002 跨 Java 进程的五个 PNG SHA-256 全部一致；同字六个不同位置得到六个不同栅格；“振”的同一位置重复稳定。追加末段后总页数变 2，原 17 行 `lineInfo` 与页号区域以外前文像素不变。参数与结果见 [C92 摘要](../../../../target-round9/C/runs/run-001/c92/summary.txt)。

**C93 证据：** 种子 81437/81439 各命中 28 次、无可用公开变体 1 次并回退 1 次；实际公开字体用量分别为 Long Cang 3/6、Zhi Mang Xing 9/9、Yono Hand 8/5、Yisu Huasha 8/8，换 seed 相差 21,161 个像素。两页 PDF 项目回读通过。公开多书写者真实样本的边界、检索限制和混用不统一见[研究记录](../../../research/paper-r9.md)第 5 节；没有把不同字体冒充同一人，也未用合成占位图。

**C94 证据：** Hanzi Writer Data 提交 `68d10a4b21150cae5e1ebbd223eed289cf32d90c`，来自 Make Me a Hanzi，Arphic Public License；只取平/衡/位/置/振/动/速/度 八个 JSON，原始文件不进入仓库。Long Cang 在三词组中最自然，Yono 清晰但连笔弱，Yisu 较规整，Zhi Mang Xing 重墨难辨（失败/反例）；算法中线提按在密集字上出现覆盖和编号拥塞，未达到可用字重与自然连笔。详见 [C94 摘要](../../../../target-round9/C/runs/run-001/strokes/summary.txt)。

### 验证、复现与封版

- **完成入口：** `run-001` 完整运行退出 0，输出 `R9_LOCAL_OK ... baseline=exact c92=5 prefixStable=true`、`R9_FONTS_OK ... candidates=4 skipped=0 frozenLayout=true`、`R9_BANK_OK ... candidates=4 hits=28 fallback=1`、`R9_STROKES_OK ... chars=8 fonts=5`、`PAPER_R9_OK ... yozai=True fonts=True bank=True strokes=True`。`run-002` 真正无参运行退出 0，只跑基线+C92，明确打印 `SKIP C91/C93: -FontDir was not supplied.` 与 `SKIP C94: -HanziDir was not supplied.`；这些是按设计跳过，不是资源失败。
- **PDF/目检边界：** 15 个最终 PDF 均由项目自写 `PaperPdfReadback` 回读为 1 页、1240×1754，像素与对应 PNG 相同；这不是独立 PDF 查看器结论，未做 OCR、自动断笔或完整可读性分类。全页和 1:1 局部目检未见正文重叠、压线、意外裁切或缺字框；C94 骨架编号密集拥塞和 C93 混排不统一已明示，最终观感由用户确认。
- **复现命令：**

```powershell
$root = Join-Path $env:LOCALAPPDATA 'Temp\qc-r9-c-342739e1'
$ps7 = Join-Path $env:LOCALAPPDATA 'Temp\QuietCampus-PS7-7.7.1\pwsh.exe'

& $ps7 -NoLogo -NoProfile -File ./tools/p0/paper-r9/Test-Paper.ps1 `
  -YozaiFont (Join-Path $root 'fonts\Yozai-Light.ttf') `
  -FontDir (Join-Path $root 'fonts') `
  -HanziDir (Join-Path $root 'hanzi')

& $ps7 -NoLogo -NoProfile -File ./tools/p0/paper-r9/Test-Paper.ps1
```

- **两次 Seal：** 均在 PowerShell 7.7.1、仓库根执行。第一次 13:22:30，`R9 lane=C mode=Seal state=RUNNING head=342739e14d208ca4113ff46b2e0938e979b77100 changes=15 files=15 sha256=C4BDB8D51C394BD789C7C062C224B139FBA4A0B46C8E3CB600949E3D4A7C0CE7`；第二次 13:22:50 输出完全相同。两次之间无 owned 文件改动；REPORT 不计摘要，之后只写本报告，不再改 owned 源码或新增 run。A 可在停写后用 `Lane.ps1 -Lane C -Mode Verify -Expected C4BDB8D51C394BD789C7C062C224B139FBA4A0B46C8E3CB600949E3D4A7C0CE7` 复核。交付前 `git diff --check`、本地链接、UTF-8/BOM、尾随空白和资源隐私扫描通过。
- **隐私与资源释放：** 输入均为合成物理稿，不含真实作业、账号、姓名、个人笔迹、凭据或令牌；未采集、训练、调用模型或上传。未安装字体/软件、未改系统字体表，第三方字体仅本 JVM 注册；未执行新引入的第三方程序，fontTools 只作既有临时环境的只读元数据审计。Java/PowerShell 进程均已退出，无后台作业或外部服务占用；隔离临时资源留作 A 复核，因非个人数据且用于复现，未删除。
- **最小下一步与停写：** 用户查看[交付索引](../../../../target-round9/C/index.md)中的 [字体 3:4 对照](../../../../target-round9/C/runs/run-001/fonts/compare-3x4.png)、[Long Cang 1:1](../../../../target-round9/C/runs/run-001/fonts/long-cang/detail-1to1-3x4.png)、[Yono 1:1](../../../../target-round9/C/runs/run-001/fonts/yono-hand-0100/detail-1to1-3x4.png)与 [C94 词组板](../../../../target-round9/C/runs/run-001/strokes/phrases/page.png)，在自然连笔和清晰硬笔之间确认。正式采用须另行批准字体分发/渲染器正文接口任务并保留公式不变；C92 不建议默认启用，C93 在取得合规少量公开多笔迹材料前保持未验。**本报告写入完成即停写；状态 READY。**
