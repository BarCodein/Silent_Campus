# 第八轮 C · 默认手写字体与开源渲染复现

2026-12-31，北京时间。起始 `BASE=HEAD=2c675b80eaf2c306cf260b5af2ace7be8cfb0b48`，仅本线 P0：没有修改正式渲染器、POM、共享接口、其他轮目录或真实资料。所有输入、tile 和样张均为合成材料。交付索引见 [target-round8/C/index.md](../../target-round8/C/index.md)，无参入口见 [tools/p0/paper-r8/README.md](../../tools/p0/paper-r8/README.md)。

## 1. 结论与推荐

**无字库最佳组合（P0 建议，不是正式接入）：** 保留现有 `StudyPaper`、`PaperFormula`、分页和导出链，正文首选 **Yozai Light（悠哉细）**，保留 KaiTi/STKaiti 回退；公式仍由原 `PaperFormula` 渲染。38px 同稿对照中，它比当前 STKaiti 更轻、更接近硬笔随手写，且没有出现假粗体。若更重视规整、均衡和易读，**LXGW WenKai Light（霞鹜文楷细）** 是更稳妥的备选。Regular 两款也可用、更实，但 Light 的手写感与任务目标更贴合。这个选择是作者目检建议，仍需用户自己看最终整页；机械通过不代表用户接受。

**必须先说明的限制：** 当前 `PaperFormula.Fonts` 只把汉字、CJK 符号与标点和“，。？！：；（）”路由到 `hanFamilies`。英文、数字、希腊字母及公式仍按原 faces 渲染。所以本轮的字体对照是**正文汉字/CJK 标点的字族对照**，不是全字符、全界面的字体替换。若未来正式采用某款字体，需要单独批准的渲染器接口改动，不能把本轮的 JVM 动态注册当作产品接入。

**可选字库：** C84 的合成字形库原型行为正确，但仅为接口可行性实验。合成占位图不是笔迹，不能据此评价真实手写质量；本线不建议在当前授权下采集或训练个人字迹。若以后开启，应另做 opt-in、文件格式、质量验证、隐私与删除机制，并保持公式排版独立。

## 2. C81：固定上游、许可与隔离运行

三个仓库都在隔离临时目录获取，固定提交、原始工作树干净，未把第三方源码或字体放进仓库。完整来源与文件哈希见 `target-round8/C/runs/run-001/audit/source-manifest.txt`。

| 项目 | 固定提交 | 许可核对 | 实际运行分类 | 是否改源码 |
|---|---|---|---|---|
| [handwriting-engine](https://github.com/8-321/handwriting-engine/tree/91fbdb21573f4af73505b79e4467d605db543468) | `91fbdb21573f4af73505b79e4467d605db543468` | 根目录无 LICENSE/LICENSE.txt/COPYING，README 明确仓库不内置字体；没有把其代码复制进项目 | 原版代码实跑；仅在隔离副本的 `字体/` 加入获准的 Yozai Light；不用 `--use-library`、不读 `字库/` | 否 |
| [Handright](https://github.com/Gsllchb/Handright/tree/7a52cb0ee8f3d333ab754dd94c0f2d8c3e364b75) | `7a52cb0ee8f3d333ab754dd94c0f2d8c3e364b75` | BSD-3-Clause；仓库 `__version__` 与安装包均为 `8.2.0` | 原版库实跑；我们自己的 `RunHandright.py` 调用公开 API，PNG 保存和 PDF 由调用器用 Pillow 完成 | 否 |
| [Md2Handwriting](https://github.com/PlyusWang/Md2Handwriting/tree/d6a2260e494faa0d9f9d00eef690ac4268c7e5a0) | `d6a2260e494faa0d9f9d00eef690ac4268c7e5a0` | MIT；要求 `handright==8.2.0`、`Pillow>=10,<11` | 原版代码实跑；运行副本移除了许可不明的 `to/`（“香蕉闻雪灵感体”和 `PhotoHandMath*` 数学字体等）和作者 `outputs/`，用 `--font` 明确传入 Yozai Light | 否 |

**版本与依赖：** 全局 Python 未改；使用独立临时 venv，Python 3.13.5。上游正文/公式运行所需核心版本：Pillow 10.4.0、handright 8.2.0、numpy 2.4.6、matplotlib 3.11.2、fontTools 4.68.0、opencv-python-headless 5.1.0.95、python-docx 1.2.0。Handright 仓库开发 `requirements.txt` 写了 `Pillow==8.3.2`，但 `setup.py` 的安装约束是 `pillow>=8.3.2,<11`；Md2Handwriting 要求 `Pillow>=10,<11`，因此本机隔离环境选 10.4.0，未改全局 Pillow 13。无需执行任何上游安装脚本，pip 只安装二进制 wheel。

**静态安全面：** 重点核对三个入口/依赖的实际导入、字体路径、参数、文件读写和网络调用；未发现入口使用的网络 API。handwriting-engine 的 `--use-library` 与个人照片/字库路径明确不使用；三个项目均只读取我们传入的合成文本、字体和输出路径。该核对是任务范围的静态检查，不是对所有源码行的通用安全审计。

### 实跑内容与参数

同一合成正文 `target-round8/C/runs/run-001/inputs/shared-body.md`（SHA-256 `C67726A26DCA1FF282DE2170CD1DDA37F2ECABA3D037E6EA892414AACAA08E9D`，131 字，其中非空白 116、不同非空白码点 73）与同一公式探针 `shared-formula.md`（SHA-256 `1A500CAC2D6D4D200DFE3306ECDDC819B611E16377A974CD729F9084A720E3FC`，164 字，其中非空白 156、不同非空白码点 56）都使用 Yozai Light，种子 `20261231`，A4/150 DPI、1240×1754。每个项目正文与公式各 1 页。

| 项目 | 正文可见字号/版式（本轮实际值） | 纸/墨 | 原生输出 | 正文耗时 | 公式探针耗时 |
|---|---|---|---|---|---|
| handwriting-engine | 默认 `char-mm=7.8`（150 DPI 下约 46px），横线纸，默认扰动 1.0；A4 | 横线、蓝黑 | CLI 直接保存 PNG 与 PDF；PDF 由项目内部 Pillow 调用 | 2238 ms | 2308 ms |
| Handright | 调用器设 `font.size=38`、`line_spacing=70`、左/右/上/下边距 128/86/166/96、`word_spacing=0`；其余扰动用库默认值 | 浅色纯纸、RGB `#1c3963` | 库无文件/PDF API；PNG 和 `pillow-wrapped.pdf` 均为本线调用器保存 | 751 ms | 757 ms |
| Md2Handwriting | 默认 `font_size=34`、`line_spacing=1.45`、左右边距 120/100、上下边距 120；`print`；`export-scale=1`、`export-dpi=150` | print 纯白，默认墨色/浓淡变化 | 原项目 `--no-gui` 的 PNG/PDF 导出 | 1645 ms | 1406 ms |

**手写正文目检：** 三个工具都把同一合成正文排成 1 页。按 1:1 放大和整页检查，未见笔画重叠、缺字方框或页面截断；handwriting-engine 笔画最淡、更像铅笔/水笔的真实抖动，Handright 较细且轮廓干净，Md2Handwriting 汉字笔画明显更重、更饱，视觉密度最高。三者的背景、字号、墨色、行距并未统一为同一套正式渲染参数，因此它们是**三个原项目各自默认风格的实际运行**，不是同参数下的科学字体评分。

### 公式支持单列

| 实现 | 本轮实际行为 | 能说的边界 |
|---|---|---|
| handwriting-engine | 把 `$$x(t)=A\cos(\omega t+\varphi)$$` 等原文逐字写入页面，能看到 `$$`、反斜杠和命令名 | 无 Markdown/LaTeX 公式解析与排版；不是部分公式支持错误，而是整体按普通文本处理 |
| Handright | 同样把 LaTeX 原文当普通字符逐字输出；长行按字符宽度换行，`\mathrm` 被断在两行 | 无 Markdown/LaTeX 公式解析；不负责公式结构 |
| Md2Handwriting | 识别 `$$…$$`，本次三个样张形成分式横线、根号线、上下标、求和/积分符号和希腊字母外观，结构可读 | 有有限 LaTeX/Markdown 支持；本轮移除了作者捆绑的数学字体，实际用获准字体/程序绘线，不能当作作者默认公式效果；README 自身列有 `<br>`、希腊字符、括号位置等待解决问题，未验证完整 LaTeX 子集 |
| Java `PaperFormula`（本线与正式基线） | 三个显示公式正常排版；R7 复现的 `shared-formula` 在融合扰动下 `formulaTransforms=3`、`formulaFallbacks=0`、最大公式轴偏差读数 `3.841146` | 有限有界子集，不是完整 LaTeX；正式代码未改 |

**作者示例分列：** 本轮没有把上游仓库自带示例图当作实验结果；Md2Handwriting 的作者 `outputs/` 在运行副本中被移除。表中的全部 PNG/PDF 都是本轮对共享合成输入的实际运行结果。

### PDF 与独立回读

- 正式 Java/本线 PDF 由 `StudyPdf`/`R8Pdf` 生成；`PaperPdfReadback` 逐页解码并与对应 PNG 逐像素比对，全部通过。
- 另外用隔离 venv 的 **PyMuPDF 2.3** 作为独立只读查看器复核 `run-001` 全部 **25 个 PDF、64 页**：页数全部与配对 PNG 一致；按对应 PNG 的 1240×1754 目标栅格化后尺寸全部一致；**58 页与 PNG 逐像素一致**（全部 19 个 Java/本线 PDF）。
- 6 个上游 PDF 页有不可忽略但很小的 JPEG 编码差异（上游 Pillow PDF 保存 JPEG；PNG 是无损的）：平均绝对差 `0.0863–2.1179`、最大差 `51–95`、不同像素占比 `0.0134–0.8489`。这是 PDF 可读且视觉对应、但不是与 PNG 逐像素相等的证据，不能写成“全部精确回读”。逐文件数值见 `target-round8/C/runs/run-001/audit/pdf-readback.tsv`。
- 原始 150 DPI 直接栅格化时，Java 的 A4 页面框 `595.275591×841.889764 pt` 会被 MuPDF 向上取整到 1241px 宽；独立回读改用嵌入页的 1240×1754 目标尺寸，避免把 PDF 页面单位取整误判为内容尺寸错误。项目自己的解析器仍是无损逐像素主证据。

## 3. C82：固定 Java 基线的字体对照

使用正式 `StudyPaper.compose(draft, hanFamilies)`；没有修改 `StudyPaper`。文字为同一份合成短稿 `R8Sample.fontCompare()`（`fonts/<slug>/short/`）和 R7 固定长稿 `R7Sample.note()`（`fonts/<slug>/long/`），A4 正文 38px、显示公式 41px、行内公式按现有规则，公式 faces 不变。短稿为 1 页，五款字体的长稿均为 6 页。

| 候选 | 真实文件（未进仓库） | 官方发布 | SHA-256 | OS/2 字重 | Java 字族 | 许可 |
|---|---|---|---|---|---|---|
| STKaiti（基线） | `STKAITI.TTF`，12,736,196 bytes，系统字体 | Windows 自带 | `A29C99C161FC43CE6ABA2D7C152065359C2CB3019BE4AE6248171178CB7D04D5` | 400 | STKaiti | 仅作本机对照，未再分发 |
| Yozai Light | `Yozai-Light.ttf`，15,229,134 bytes | [v0.868](https://github.com/lxgw/yozai-font/releases/tag/v0.868) | `0EFC843308810C04EC394D8AF27D0871ADA3A9CC4860A226ABDE88A1BC67B3BD` | 300 | Yozai Light | SIL OFL 1.1 |
| Yozai Regular | `Yozai-Regular.ttf`，15,605,374 bytes | v0.868 | `25071998A0FE6A72F54C235E714986D259633E5FF670B1A2B5E264387F3316AC` | 400 | Yozai | SIL OFL 1.1 |
| LXGW WenKai Light | `LXGWWenKai-Light.ttf`，28,625,516 bytes | [v1.530](https://github.com/lxgw/LxgwWenKai/releases/tag/v1.530) | `9A50E3F0F51FAD60D68152D5191BCE1A495BFC4B9CEB1CEE24833835511D1DCA` | 300 | LXGW WenKai Light | SIL OFL 1.1 |
| LXGW WenKai Regular | `LXGWWenKai-Regular.ttf`，25,928,940 bytes | v1.530 | `2D73EEA94AD808999D90C0000C239A84A33B09D4BC6AB6C5B8BBF1EDA8A7FC8B` | 400 | LXGW WenKai | SIL OFL 1.1 |

四个 TTF 下载 SHA-256 与 GitHub release asset digest 一致；`fonts/`、许可证原文均只在隔离临时目录。只通过 `Font.createFont` + `GraphicsEnvironment.registerFont` 注册到当前 JVM，`font-audit.tsv` 中五款的 `java_bold`、`java_italic` 都是 false，未使用系统假粗细。

**覆盖与回退：** Yozai Light 的 cmap 有 26,006 个码点；两份共享输入的所有非空白字符在其 cmap 内，fontTools 精确核对缺字 0。短稿中会走主字族的汉字/CJK 标点共 122 次、67 个不同码点，五款字体主字族缺字均为 0、未解析均为 0；长稿同样是缺字 0。这里的“主字族”只包括 `PaperFormula.Fonts` 实际路由给 `hanFamilies` 的字符，不把未走该路径的拉丁/希腊/符号误算作候选字体覆盖不足。

**目检：** 同区域 3:4 对照见 `runs/run-001/fonts/compare-3x4.png`，整页短稿/长稿首见 `overview-short.png`/`overview-long.png`。在 38px 正文和 1:1 局部中，两款 Light 都可读，未见明显断笔或缺字方框；Yozai Light 更轻松、像本人随手写，LXGW WenKai Light 更规整稳定；Regular 更实、更重一些。STKaiti 仍是较重、偏毛笔的当前外观。结论是主观建议，不代替用户目检。

**公式保持：** 外部字体注册前后，STKaiti 短/长稿每一页的像素哈希完全相同；注册前后走原 `PaperFormula` 的 STKaiti 公式/正文实验页也逐像素相同。短稿的纯展示公式区域 `x=100,y=715,w=1080,h=160` 在五款字体下逐像素相同。源文件中公式 faces 的构建顺序没有改变；本轮没有把 Yozai/LXGW 注入公式字体。

## 4. C83：三个原版与自建 Java 复现

| 类别 | 结果 | 归档 |
|---|---|---|
| 原版实跑 | 三个固定上游均成功运行正文与公式探针，各 1 页 | `runs/run-001/upstream/<engine>/`，日志、耗时和命令参数同目录 |
| 环境净化后的原版 | handwriting-engine 只补入获准字体；Md2Handwriting 只移除未许可字体/作者输出并显式传入获准字体；源码文件哈希与固定仓库相同 | 同上；`audit/source-manifest.txt` |
| 修改后运行 | 无。没有改上游代码，也没有把改版结果标为原版 | — |
| Java 独立复现 | R7Paper 的 `original` 与 `fusion` 两个风格 × `shared-body`/`shared-formula` 两个合成输入，共 4 例，各 1 页 | `runs/run-001/self/r7-java/` |
| 作者示例 | 未使用，作者输出不进入交付证据 | — |

Java 复现使用同一 Yozai Light，页面 1240×1754，种子 20261231。它和三个上游不同：R7 是上一轮本线已有的 Java 扰动实现，使用 `R7Paper` 的整字/行/公式扰动，不是任何上游代码。`shared-body` 的 original/fusion 公式变换均为 0（无公式）；`shared-formula` 的 original 为 0、fusion 为 3，公式回退 0。全部 Java/上游 PNG 和 PDF 的 3:4 局部、整页和 PDF 可查看 `upstream/compare-body-3x4.png`、`upstream/compare-formula-3x4.png`、`upstream/overview-*.png`。同一区域的局部比较只做等比缩小和裁切，没有拉伸字形；裁切框为 `x=40,y=40,w=1110,h=1480`，缩到 `444×592`。

耗时只代表本机本轮，包含进程/启动开销，不能外推为稳定性能。上游六例耗时见上表；Java 导出、回读的逐步耗时在各自 `summary.txt`。全部上游退出码为 0，没有因缺字体或布局异常失败。

## 5. C84：可选合成字形库与回退

原型 `R8GlyphBank` 以 Unicode 码点为键；每个码点可有多个变体；用 `seed + 稳定行标识 + 字符位置 + 码点` 哈希选变体；空白图、null/坏图不能画，调用方回退默认字体。变体在每次出现时按稳定键选择，未用一个全局缓存冻结同字。

C84 固定页使用 `R8FallbackLab`：1240×1754、正文 38px、公式 40px、固定基线 236/306/376/446/850、公式基线 570/710、墨色 `#1c3963`、RULED 纸；公式永远调用原 `PaperFormula`，不接字形库。tile 是 64×64 透明 ARGB 合成占位笔迹，不是字体或真实笔迹。

结果（`runs/run-001/c84/summary.txt`）：

| 案例 | 命中 | 跟踪但缺字 | 空白 | 坏图 | 结果 |
|---|---:|---:|---:|---:|---|
| 无库 | 0 | 0 | 0 | 0 | 默认字体基线 |
| 部分库 | 19 | 7 | 2 | 6 | 命中替换；量回退；复空白回退；声坏图回退 |
| 仅坏图/缺字 | 0 | 7 | 2 | 6 | 与无库整页逐像素相同 |
| 部分库同种子 | 19 | 7 | 2 | 6 | 与部分库逐像素相同 |
| 部分库换种子 | 19 | 7 | 2 | 6 | 与部分库不同，只改变正文命中字 |

部分库的变体使用为：振 variant 0=5、variant 1=4；平 variant 0=3、variant 1=7，两种变体都被用到。最大宽度/above/below 指标偏差为 0；换库前后行基线、页面尺寸、字号、墨色不变；两个公式区域像素在五个案例间完全一致。5 页 PDF 被项目解析器逐像素回读，并被 PyMuPDF 独立读取；页序为 no-bank、partial、bad-only、same-seed、other-seed。

**限制：** 占位图不是可读汉字，也不证明真实笔迹质量；没有持久化格式、导入校验、尺度/基线提取、隐私或 UI。若以后做正式可选字库，必须另开授权和接口设计；本轮只提供线外原型和验证结论。没有采集、训练或存储任何个人笔迹。

## 6. 复现命令

以下命令在本轮隔离资源存在时执行；资源根为 `%LOCALAPPDATA%\Temp\qc-r8-c-2c675b80`，未进入仓库或系统配置。目录已写入的方式不覆盖：再次运行请使用新的 `target-round8/C/runs/run-NNN`。无参 Java 入口不需要这些外部资源。

```powershell
$Resource = Join-Path $env:LOCALAPPDATA 'Temp\qc-r8-c-2c675b80'
$Run = Join-Path (Get-Location) 'target-round8\C\runs\run-001'
$Py = Join-Path $Resource 'venv\Scripts\python.exe'
$pwsh7 = Join-Path $env:LOCALAPPDATA 'Temp\QuietCampus-PS7-7.7.1\pwsh.exe'

# 无参：仅本机 STKaiti + C84，离线、无安装
& $pwsh7 -NoProfile -File ./tools/p0/paper-r8/Test-Paper.ps1

# 完整 C82/C84 与本线 Java 复现（需要四个获准官方 TTF 在仓库外）
& $pwsh7 -NoProfile -File ./tools/p0/paper-r8/Test-Paper.ps1 `
  -FontDir (Join-Path $Resource 'fonts') `
  -SelfFont (Join-Path $Resource 'fonts\Yozai-Light.ttf')

# handwriting-engine：两个 case
foreach ($case in 'body','formula') {
  & $Py (Join-Path $Resource 'runtime\handwriting-engine\手写生成.py') `
    (Join-Path $Run "inputs\shared-$case.md") --font 悠哉细 --paper 横线 --ink 蓝黑 `
    --dpi 150 --page A4 --seed 20261231 `
    --out (Join-Path $Run "upstream\handwriting-engine\$case\export\page.png") `
    --pdf (Join-Path $Run "upstream\handwriting-engine\$case\export\document.pdf")
}

# Handright：固定源码直接导入，调用器写 PNG 与 Pillow 二次封装 PDF
foreach ($case in 'body','formula') {
  & $Py ./tools/p0/paper-r8/upstream/RunHandright.py `
    --source (Join-Path $Resource 'src\Handright') `
    --font (Join-Path $Resource 'fonts\Yozai-Light.ttf') `
    --input (Join-Path $Run "inputs\shared-$case.md") `
    --output (Join-Path $Run "upstream\Handright\$case") `
    --seed 20261231 --width 1240 --height 1754 --font-size 38 --line-spacing 70 `
    --left-margin 128 --right-margin 86 --top-margin 166 --bottom-margin 96
}

# Md2Handwriting：净化运行时副本，--no-gui，显式指定获准字体
foreach ($case in 'body','formula') {
  & $Py (Join-Path $Resource 'runtime\Md2Handwriting\handwriting_app.py') `
    --no-gui --md (Join-Path $Run "inputs\shared-$case.md") --mode print `
    --formats PNG,PDF --font (Join-Path $Resource 'fonts\Yozai-Light.ttf') `
    --background-dir (Join-Path $Resource 'runtime\Md2Handwriting\empty-backgrounds') `
    --export-scale 1 --export-dpi 150 --seed 20261231 `
    --output (Join-Path $Run "upstream\Md2Handwriting\$case\export")
}

# 独立回读全部 PDF，并生成三个上游的统一 3:4/总览对照
& $Py ./tools/p0/paper-r8/AuditRun.py --run $Run
```

fontTools 覆盖核对是临时只读脚本，读取两份 `inputs/*.md` 与 Yozai-Light.ttf 的 `getBestCmap()`，结果缺字 0；没有把字体、克隆、venv 或第三方样张放进仓库。

## 7. 证据等级、未验与后续最小动作

**已获证据：** 固定提交与版本核实；许可证静态核对；原版代码实际运行；隔离 venv 二进制依赖；本机 Java 正式渲染器/导出链；fontTools 字形与字重审计；项目自身图像 PDF 逐像素回读；PyMuPDF 独立回读；全部 PDF 页数/尺寸；合成 tile 的边界/像素断言；作者对整页和同区域 3:4 样张的目检。

**未验或不能外推：** 用户对观感与默认选择的接受；所有 Unicode 字符、所有字号/分辨率/字号冲击、其他 Windows/Java/Python 版本；完整 Markdown/LaTeX 语法矩阵；上游自带数学字体的原始公式外观；大规模长文性能和多页内存；真实个人笔迹质量；正式应用接入和 Windows 字体分发。未做账号、网络服务、外部模型、真实作业或系统通知测试。

**后续最小动作（需用户/A 决定是否另开正式接入任务）：**

1. 若决定采用 Yozai Light 或 LXGW WenKai Light：先确定 OFL 字体是否随安装包分发及许可证展示方式；当前只验证了“本机临时文件 + JVM 内注册”。
2. 设计正式正文首选字族接口时，除汉字/CJK 标点外，明确英文、数字、希腊字母、符号和标题的字族策略；保持公式字体和有限命令集不变，并增加无假粗细、回退、分页和导出回归测试。验收至少要覆盖本报告的同稿整页、3:4 局部、逐页回读和用户目检。
3. C84 只作为可选接口原型；在真实字库授权未开启前，不采集个人笔迹、不加入持久化存储，也不把合成占位图当作可用产品字形。

本轮没有阻断任务；handwriting-engine 需补入获准字体、Md2Handwriting 需移除许可不明的数学/手写字体，均已通过隔离副本与显式字体解决，并在报告中单列，而不是悄悄沿用。所有未通过或未执行的项目均保持未验，不写成成功。
