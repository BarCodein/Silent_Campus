# 手写风格与公式排版对照实验

第七轮 D 线的独立 P0 实验。它不修改正式应用，用同一份合成物理笔记对照原版、整字/行级变化、正文/公式分别控制，再分别检查可用字体和软换行。所有页面、PDF、指标和诊断文件都在 `target-round7/D/`；默认入口不联网、不下载字体、不运行外部项目、不调用模型。

## D71 · 基线与资料复核

### 正式基线

正式基线仍是 [`StudyPaper`](../../desktop/src/main/java/org/quietcampus/desktop/StudyPaper.java)、[`PaperFormula`](../../desktop/src/main/java/org/quietcampus/desktop/PaperFormula.java)、[`StudyExport`](../../desktop/src/main/java/org/quietcampus/desktop/StudyExport.java) 和 [`StudyPdf`](../../desktop/src/main/java/org/quietcampus/desktop/StudyPdf.java)。第六轮之后这些文件没有变化。

- 页面为 1240×1754，左边距 128、右边 1154、顶 166、底 1658，行步长 70，正文 38。
- `PaperFormula` 是有限 TeX 风格子集的本地解析器，支持分式、根式、上下标、积分、求和、希腊字母和符号；不支持 `\begin`、`&`、矩阵和分段环境。
- 字体顺序为 `Segoe Print`、`STXingkai`、`KaiTi`、`STKaiti`、`Cambria Math`、`Noto Sans CJK SC`、`Microsoft YaHei`、Serif；缺字或未知命令抛错，不调用 TeX 或网络。
- 本轮继续使用第六轮[软换行研究](paper-r6.md)的 `ParagraphReflow`；第一组固定原始源码行，第三组才启用软换行。

### 外部公开资料

以下都只读公开文件或 GitHub API，没有下载或运行第三方项目，也没有复制其代码。

| 资料 | 固定版本/许可证 | 实现、依赖、测试与字体 |
|---|---|---|
| [Md2Handwriting](https://github.com/PlyusWang/Md2Handwriting/tree/d6a2260e4) | `d6a2260e4`；代码根 `LICENSE` 为 MIT | `handwriting_app.py` 用 Handright 做正文字形，`stable_seed` 用 BLAKE2b 组合种子和对象键；`sketch_line` 细分线段并抖动点，`fraction_box`、`sqrt_box`、`cases_box` 各自生成结构线并绑定种子；`render_hand_char` 调 Handright 的 `Template`。`requirements.txt` 要求 `handright==8.2.0`、matplotlib、numpy、Pillow、fonttools、python-docx。提交树中未见测试目录。仓库有 `to/香蕉闻雪灵感体.otf` 和 `to/out/PhotoHandMath.*`，树中未见这些字体单独的许可文件，不能把代码 MIT 自动推定为字体许可；本轮不使用。 |
| [Handright](https://github.com/Gsllchb/Handright/tree/7a52cb0ee) | `7a52cb0ee`；BSD-3-Clause | `_core.py` 先对整字做水平/竖直/字号高斯扰动，再对提取出的连通区域做位置和角度扰动；源码明确提取的是连通区域，不是笔顺。`setup.py` 要求 Python ≥3.8、Pillow ≥8.3.2 且 <11；仓库有 `tests/test_handwrite.py`、`test_multi_templates.py`、`test_template.py` 和 CI 工作流，本轮未运行。库本身不带字体，测试目录下有字体资源但未见独立字体许可，本轮不使用。 |
| [chinese-handwriting-generator](https://github.com/kinrooo/chinese-handwriting-generator/tree/ab160743f) | `ab160743f`；代码 Apache-2.0 | `assets/fonts/fonts-manifest.json` 列 Ma Shan Zheng、Long Cang、Zhi Mang Xing、Liu Jian Mao Cao、ZCOOL KuaiLe、Xiaolai 六款 OFL-1.1 字体，并给出字体许可文件、SHA-256、上游仓库与提交；`tests/test_smoke.py` 检查字体清单、覆盖和确定性输出。六款字体未下载、未安装、未用于样张。 |
| [JLaTeXMath](https://github.com/opencollab/jlatexmath) `master` | README 声明 GPL-2.0-or-later WITH Classpath-exception-2.0 或 MIT 双许可；随库字体各有 OFL、Knuth、公有领域或 GPL 许可 | 支持矩阵、cases 等更完整 LaTeX，可作为未来公式引擎对照；本轮没有批准的本地制品，按要求不下载、不运行，因此独立公式引擎和矩阵/cases 渲染列为未测。 |

从这些资料借鉴的是控制维度：Md2Handwriting 把文字、数学符号和结构线分别处理并给每类稳定种子；Handright 把整字扰动放在字形和笔画扰动之前。本轮 Java 实验没有实现 Handright 的连通区域/笔画级扰动，也没有实现 Md2Handwriting 的草绘分数线、根号、cases；只在其上做了保守的整字、行和公式块控制。

## D72 · 独立 Java 对照

入口为 [`Test-Paper.ps1`](../../tools/p0/paper-r7/Test-Paper.ps1)，默认无参。脚本显式编译固定源码闭包（[`PaperR7`](../../tools/p0/paper-r7/src/org/quietcampus/desktop/PaperR7.java)、[`R7Paper`](../../tools/p0/paper-r7/src/org/quietcampus/desktop/R7Paper.java)、[`R7TextFonts`](../../tools/p0/paper-r7/src/org/quietcampus/desktop/R7TextFonts.java)、[`R7Style`](../../tools/p0/paper-r7/src/org/quietcampus/desktop/R7Style.java)、[`R7Seed`](../../tools/p0/paper-r7/src/org/quietcampus/desktop/R7Seed.java)、[`R7Pdf`](../../tools/p0/paper-r7/src/org/quietcampus/desktop/R7Pdf.java)、[`R7Export`](../../tools/p0/paper-r7/src/org/quietcampus/desktop/R7Export.java)、[`R7FontAudit`](../../tools/p0/paper-r7/src/org/quietcampus/desktop/R7FontAudit.java)、[`R7Visuals`](../../tools/p0/paper-r7/src/org/quietcampus/desktop/R7Visuals.java)、[`R7Sample`](../../tools/p0/paper-r7/src/org/quietcampus/desktop/R7Sample.java)，以及第六轮的 `ParagraphReflow`、`PaperPdfReadback` 和所需正式类型）。它不编译 `core` 的新包，不读取其他线的构建输出；只为既有 `StudyAssistant` 类型的编译闭包读取本机已缓存 Gson 2.12.1，未下载依赖、未改 POM。

### 固定条件与版本

- 合成稿：以第六轮七节合成稿为底稿，增加第八节高频重复字和混合字符、第九节嵌套公式/积分、第十节结语，共约六页。包括重复汉字、中英文、标点、数字、单位、希腊字母、括号、上下标、嵌套分式、根式、求和、积分和跨页长段。
- 纸张 1240×1754、正文 38、RULED 横线纸、标题 54；固定种子 `20261231`；固定时钟 `2026-12-31T00:00:00Z`（Asia/Shanghai）；`-Xms512m -Xmx1g`、JDK 25.0.1、无头模式。
- 第一组不使用软换行预处理；第三组才调用第六轮 `ParagraphReflow`。

| 版本 | 正文整字 | 行级位置 | 公式 | 说明 |
|---|---|---|---|---|
| `A-original` | 关 | 关 | 关 | 正式 `StudyPaper`，无变化 |
| `B-whole-line` | 开 | 开 | 关 | 整字扰动 + 行级扰动 |
| `C-body` | 开 | 关 | 关 | 只控制正文 |
| `C-formula` | 关 | 关 | 开 | 只控制公式 |
| `Fusion` | 开 | 开 | 开 | 三项同时开启 |
| `Seed2` | 开 | 关 | 关 | 与 `C-body` 同算法、不同种子 |
| `SoftWrap` | 关 | 关 | 关 | 只启用第六轮软换行 |
| `fonts/<slug>` | 关 | 关 | 关 | 固定字体样张，只换正文首选字体 |

扰动上限：整字平移 ±0.8/±1.2 px、旋转 ±1.4°、缩放 ±2.5%；行平移 ±1.2/±1.0 px、斜率 ±0.08°；公式绕数学轴（约基线上方 0.29 em）旋转 ±0.8°、缩放 ±0.6%、平移 ±0.5/±0.6 px。公式包围盒扩张超过行内 3.5 px 或行间显示 8 px 安全余量时退回未扰动公式；本轮 25 个公式全部应用扰动、0 回退，最大轴偏差约 2.87 px。

整字种子由 `文档种子 + 稳定源码行号/视觉行 + 字符位置 + 码点` 派生（`R7Seed`），不使用共享随机序列或全局绘制顺序。线条和公式也各自从稳定对象键取种子。`R7TextFonts` 在无变体时沿用正式字体次序，因此 `R7Style.original` 与正式 `StudyPaper` 逐页像素相同。

第二组固定上述字体样张、关闭全部风格，只把正文首选字体替换为固定允许清单中的可用字族；公式仍用正式 `PaperFormula` 字体链。字体审计只查询 AWT 已安装字族注册表，不遍历用户字体目录；没有安装或复制字体。

## D73 · 测量与验收

默认成功输出（每次运行使用新的 `runs/run-NNN/`）：

```text
PAPER_R7_OK checks=576 mainCases=7 fontCases=19 fonts=19/21 pagesA=6 pagesSoftWrap=5 styleOffDiff=0 seedRepeatDiff=6212 seedFormulaDiff=0 prefixDiff=0 formulaTransforms=25 formulaFallbacks=0 repro=ok samples=target-round7/D/runs/run-001/samples
```

### 程序检查

- 样张：7 个主版本、19 个字体版本，每个版本都有 PNG 和 PDF；主版本 PDF 另实际解码出 `readback/*.png`。PNG 1240×1754，逐像素等于预览渲染；PDF 的目录、页树、交叉引用、A4 MediaBox、间接长度和 Flate 图像流均可回读，解码图与 PNG 逐像素一致。
- 回归：关闭全部样式的 `R7-off` 与正式 `StudyPaper` 6 页像素差为 0；样式关闭时可回到 A。
- 独立复现：父进程写完 26 个案例、60 页后，启动第二个 JVM 重新合成并逐页计算像素 SHA-256，26/26 案例、60/60 页一致（`REPRO_OK cases=26 pages=60`）。
- 种子变化：`C-body` 与 `Seed2` 页数相同；重复汉字区域有 6212 个像素变化，公式区域像素差为 0，说明整字变化按位置发生而公式未受正文种子影响。
- 修改末段：追加合成尾段后总页数从 6 变为 7；受影响页之前 5 页排除页眉页码区域后像素差为 0，页数变化单独记录。
- 软换行：只启用第六轮 `ParagraphReflow` 后 6 页变 5 页；76 条普通正文源码行、合并 59 处软换行。每页末行的 `A`/`SoftWrap` 文本对照写入 `metrics/soft-wrap.tsv`，跨页位置随之改变。
- 压力样本：矩阵、cases 和不支持命令都在原第 2 行报告“包含暂不支持的命令”，不改普通稿；缺字样本在原第 2 行报告“本机缺少所需字形 U+1F9FF”，均未进入导出。
- 页面边界：每个导出页左右和底部安全边距内无内容像素；公式扰动受包围盒余量约束，字符/行扰动上限小于行步长的一半，人工查看未发现错误重叠。
- 重复导出：正式 `StudyExport` 与实验 `R7Export` 在同一时钟下均生成新目录，原 PNG/PDF 字节不变。整个运行目录由递增 `run-NNN` 隔离，性能表、字体审计、总览和放大图也不会覆盖旧输出。

### 字体可用性与缺字

固定允许清单 21 个， 本机可用 19 个；`Noto Sans CJK SC` 和 `Noto Serif CJK SC` 未安装，没有被下载。所有可用字体生成的一页 PDF/PNG 均通过回读和尺寸检查。主字体缺字均为**可回退**，回退后未解决缺字为 0；逐字位置、类别、码点和回退字体见 `fonts/fallback-locations.tsv`。

| 字族组 | 主字体缺失（次） | 类别与回退 |
|---|---:|---|
| Segoe Print、Segoe Script、Cambria Math、Cambria、Arial、Times New Roman | 各 93 | 中文 63、标点 24、括号 6；回退 STXingkai |
| MS Gothic | 7 | 中文 7；回退 STXingkai |
| STXingkai、STXinwei、KaiTi、FangSong、SimSun、SimHei、YouYuan、LiSu、DengXian | 各 1 | 数学符号 1；回退 Segoe Print |
| STKaiti、STFangsong、Microsoft YaHei | 0 | 固定样张全部由主字体覆盖 |

上表是固定字体样张的统计，不代表这些字体能覆盖所有中文或所有数学符号。字体覆盖与回退全文在 `fonts/availability.tsv`、`fonts/coverage-summary.tsv` 和 `fonts/fallback-locations.tsv`。

### 性能与视觉检查

性能文件是 `metrics/performance.tsv`：固定 JDK 25.0.1、Windows 11 amd64、22 个逻辑处理器、`-Xms512m -Xmx1g`。每个案例先记录一次进程内首次计时，再执行三次预热计时并取中位数；计时内容是 `compose + render 全部页`，不含 PNG/PDF 写盘。峰值堆内存用 `MemoryPoolMXBean` 在每次预热运行前重置、运行后对各 heap pool 的 peak used 求和；它是堆池峰值之和，不是进程 RSS。

一次运行的主版本示例（毫秒；正式机器上每次以 `metrics/performance.tsv` 为准）：A 首次 560 / 预热中位 116 / 峰值堆 65.8 MB；B 253 / 196 / 77.7 MB；C-body 101 / 178 / 77.7 MB；C-formula 120 / 109 / 67.7 MB；Fusion 211 / 211 / 76.7 MB；Seed2 164 / 215 / 78.6 MB；SoftWrap 78 / 114 / 58.7 MB。19 个字体单页样张的预热中位约 77–91 ms、峰值堆约 18.9–20.4 MB。首次计时包含当次首次渲染和共享 JVM 已有预热状态的差异，不应当当作裸进程冷启动。

人工目检范围包括：

- 主版本整页总览、抽查的 PDF 回读页面，以及 `repeated-han`、`mixed-text`、`nested-formula`、`page-break-bottom`、`page-break-top`、`greek-letters`、`brackets`、`scripts`、`integral-sum` 同区域放大图；全部主版本 PDF 页另由程序逐页与 PNG 核对；
- 正文、希腊字母、全角/半角括号、上下标、嵌套根式与分式、积分和求和、负号与分数线均能辨认；
- `B`/`C-body`/`Fusion` 的整字旋转、缩放和行级偏移可见但受控；`C-formula` 只改变公式块，正文保持稳定；
- PDF 回读图与 PNG 一致；程序检查不能替代 OCR、独立 PDF 阅读器或真实用户对美观的判断。

## 交付样张

最终运行的根目录是 `target-round7/D/runs/run-001/`：

- 主版本：`samples/A-original/`、`samples/B-whole-line/`、`samples/C-body/`、`samples/C-formula/`、`samples/Fusion/`、`samples/Seed2/`、`samples/SoftWrap/`，每个都有完整 PNG 目录和 `作业文档-*/作业.pdf`。
- 交付入口示例：[A 原版 PDF](../../target-round7/D/runs/run-001/samples/A-original/作业文档-20261231-080000/作业.pdf)、[B 整字与行级 PDF](../../target-round7/D/runs/run-001/samples/B-whole-line/作业文档-20261231-080000/作业.pdf)、[C 正文 PDF](../../target-round7/D/runs/run-001/samples/C-body/作业文档-20261231-080000/作业.pdf)、[C 公式 PDF](../../target-round7/D/runs/run-001/samples/C-formula/作业文档-20261231-080000/作业.pdf)、[Fusion PDF](../../target-round7/D/runs/run-001/samples/Fusion/作业文档-20261231-080000/作业.pdf)。
- 总览：[主版本等比例总览](../../target-round7/D/runs/run-001/samples/overview/main-variants.png)、[软换行对照](../../target-round7/D/runs/run-001/samples/overview/softwrap.png)。
- 放大图目录：`samples/zooms/`；字体总览：`samples/fonts/contact-sheet.png`；字体审计：`fonts/`；程序指标：`metrics/`；重复导出证据：`samples/no-overwrite/`。

## 取舍与最小接入建议

- **正文**：`A` 最稳定、最接近当前桌面输出；`C-body` 提供可见但不改变分页的整字变化；`B` 增加行级自然感，但笔画位置更活跃，需人工确认可读性。三者共用同一分页和公式含义。
- **公式**：`C-formula` 只做保守的整块刚性扰动，保留分数线、根号、积分上下限和负号；它不等同于 Md2Handwriting 的结构线草绘，也不解决复杂公式。严格数学排版优先可选关闭。
- **字体**：`STKaiti`、`STFangsong`、`Microsoft YaHei` 在固定样张上主字体零缺字；其余多数字体有明确回退或数学符号回退，混排时可能混用字族。该结论只适用于本机已安装资源，不能自动推荐给其他机器。
- **最小接入**：在 `StudyPaper` 的组合阶段引入默认关闭的 `HandwritingStyle`（文档种子、正文/行/公式分别开关、稳定段落/字符键、样式-关闭与 A 回归测试），预览和导出共用同一个已组合页面对象；公式必须先做包围盒/安全余量检查并支持退回。字体选择只显示经许可且已安装的固定候选，不随应用分发字体文件。接入前仍需用户选择样式和字体，并由 A 复核许可与回读。

## 未测项和限制

- 未运行 Md2Handwriting、Handright、chinese-handwriting-generator 或 JLaTeXMath；所有效果是 Java 独立复现，不是原项目实测。
- 未实现笔画级/连通区域扰动、手写路径或草绘结构线；本次只有整字、行级和公式块控制。
- 未实现矩阵、cases 和完整 LaTeX；它们作为失败样本记录，不能从本轮推导复杂公式能力。
- 字体只来自本机已安装资源；外部项目中的 OFL 字体及其他字体没有下载、安装或再分发。字体文件再分发许可仍需逐款核实。
- 性能是固定机器、共享 JVM 内的相对实验值；没有测量裸进程冷启动、SSD/磁盘差异或真实大型文档。内存是堆池峰值之和，不是 RSS。
- PDF 回读器只验证本实现生成的图像型 PDF，不替代独立阅读器或数字签名验证；人工目检仅限本地合成样张。
- 本轮没有修改 `desktop`、POM、共享接口、真实账号、真实作业或平台写入路径；是否接入由用户和 A 决定。
