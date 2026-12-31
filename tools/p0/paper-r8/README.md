# 第八轮 C · 手写字体与开源渲染复现

这是第八轮 C 线的独立离线 P0，不修改 `desktop`、纸张、公式或 POM，也不接入正式应用。它使用全合成材料，把三件事分开取证：

1. 固定 `StudyPaper` 基线下比较 STKaiti、悠哉 Light/Regular、霞鹜文楷 Light/Regular；
2. 在隔离临时环境中实际运行三个固定提交的上游项目，另列本线 Java 复现；
3. 只用合成占位图验证可选字形库的命中、多变体、空白/坏图和默认字体回退。

完整结果、选择和限制见 [实验记录](../../../docs/research/paper-r8.md)，交付索引见 [target-round8/C/index.md](../../../target-round8/C/index.md)。

## 无参离线入口

要求 PowerShell 7.2+、带 `javac`/`java` 的 JDK 21 或 JDK 25，以及本机已缓存的 Gson 2.12.1。脚本不联网、不下载、不安装、不调用模型、不读取真实作业或账号。

```powershell
& ./tools/p0/paper-r8/Test-Paper.ps1
```

当前机器的 `pwsh` 不在 PATH，实际验证使用已有临时可执行文件，无需安装：

```powershell
$pwsh7 = Join-Path $env:LOCALAPPDATA 'Temp\QuietCampus-PS7-7.7.1\pwsh.exe'
& $pwsh7 -NoProfile -File ./tools/p0/paper-r8/Test-Paper.ps1
```

无参时只生成本机 STKaiti 基线、R7 固定长稿和 C84 合成字形实验；输出在 `target-round8/C/runs/run-NNN/`，每次新建，不覆盖旧 run。类文件在 `target-round8/C/classes/`。成功时最后一行形如：

```text
PAPER_R8_OK run=target-round8/C/runs/run-002 fonts=False self=False
```

可选参数用于复跑 C82 与 Java 自制复现。字体必须放在仓库外，脚本只在该 JVM 内 `registerFont`，不安装系统字体、不复制进仓库：

```powershell
$fonts = Join-Path $env:LOCALAPPDATA 'Temp\qc-r8-c-2c675b80\fonts'
& $pwsh7 -NoProfile -File ./tools/p0/paper-r8/Test-Paper.ps1 `
    -FontDir $fonts -SelfFont (Join-Path $fonts 'Yozai-Light.ttf')
```

`-FontDir` 要求恰好具备四个获准文件：`Yozai-Light.ttf`、`Yozai-Regular.ttf`、`LXGWWenKai-Light.ttf`、`LXGWWenKai-Regular.ttf`。缺少任一文件会失败，不会下载替代字体。

## 输出结构

每个 run 下：

- `inputs/`：共享合成正文与公式样张，以及 SHA-256；
- `java/stkaiti/`：正式 `StudyPaper` 短稿与 R7 固定长稿的 PNG、原生图像 PDF、项目回读图和摘要；
- `fonts/`：五款字体的短/长样张、`compare-3x4.png`、整页总览、`font-audit.tsv` 和摘要；`stkaiti-pre/` 保留注册外部字体前的对照；
- `self/r7-java/`：本线 R7 Java 复现，不从属任何上游；
- `c84/`：合成 tile、五个案例 PNG/PDF、3:4 对照、总览和摘要；
- `upstream/`：仅在另行运行三个上游后出现；
- `audit/`：独立 PDF 回读、来源/环境清单。

## 本线源码

| 文件 | 作用 |
|---|---|
| `src/org/quietcampus/desktop/PaperR8.java` | 统一入口 `local` / `fonts` / `self`，取证与断言 |
| `R8Sample.java` | 合成字体样张、共享正文、共享公式 |
| `R8Images.java` | 3:4 裁切、等比面板、接触表 |
| `R8GlyphBank.java` | 合成字形库原型：按码点、稳定变体选择、无效回退 |
| `R8FallbackLab.java` | 固定基线的 C84 实验页与原 `PaperFormula` |
| `R8FontAudit.java` | TTF SHA-256、OS/2 字重、JVM 注册与覆盖审计 |
| `R8Pdf.java` | C84 合成页的图像 PDF（本线代码，不是正式导出链） |
| `upstream/RunHandright.py` | 我们自己的 Handright 调用器；固定源码导入、PNG 保存、Pillow 二次封装 PDF |
| `AuditRun.py` | 可选独立回读/上游对照脚本，需要隔离 Python 环境的 PyMuPDF；无参离线入口不调用它 |

只读复用的既有代码：`StudyPaper`、`PaperFormula`、`StudyExport`、`StudyPdf`、`WorkspaceStudy`、`StudyAssistant`，R7 的 `R7Paper`/`R7Sample` 及支撑类，R6 的 `PaperPdfReadback`，以及未改动的基础类型。没有复制或改写正式渲染器。

## 证据边界

- 无字库结论是 P0 字族比较，不是正式接入；当前 `PaperFormula.Fonts` 的 `hanFamilies` 只影响汉字和特定 CJK 标点，拉丁、数字、希腊字母和公式仍用原 faces。
- C84 的 tile 是合成占位图，不是任何人的笔迹；没有采集、训练或持久化个人字库。
- 上游只按任务书使用获准公开字体。`handwriting-engine` 在固定提交无根目录 LICENSE，故未复制其代码；Md2Handwriting 运行时移除了许可不明的 `to/` 数学/手写字体和作者 `outputs/`，源码未改。Md2 的公式观感因此不一定是作者默认效果。
- `Handright` 没有文件/PDF 输出 API；Handright 的 PNG 保存和 PDF 均由我们的调用器用 Pillow 完成，PDF 明确是二次封装。
- 独立回读能证明 PDF 可读、页数/尺寸正确和栅格差异大小，不能替代用户目检；正式 Java PDF 的逐像素无损核对由项目自己的 `PaperPdfReadback` 完成。
