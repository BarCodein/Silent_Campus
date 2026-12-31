# 第九轮 C · 中文硬笔样张

这是第九轮 C 线的独立离线 P0，不修改 `desktop`、POM、正式 `StudyPaper`/`PaperFormula` 或任何正式接入入口。输入只用合成物理稿；所有输出都在 `target-round9/C/`，不提交、不安装字体、不调用模型。结果和选择见 [研究记录](../../../docs/research/paper-r9.md) 与 [交付索引](../../../target-round9/C/index.md)。

## 运行

需要 PowerShell 7.2+、带 `javac`/`java` 的 JDK 21 或 JDK 25，以及已缓存的 Gson 2.12.1。脚本不联网、不下载、不安装、不写系统字体。当前机器 `pwsh` 不在 PATH，使用已有临时可执行文件：

```powershell
$pwsh7 = Join-Path $env:LOCALAPPDATA 'Temp\QuietCampus-PS7-7.7.1\pwsh.exe'
& $pwsh7 -NoProfile -File ./tools/p0/paper-r9/Test-Paper.ps1
```

无参入口只生成：

- 原样 `physics.png`/`physics.pdf` 基线与 `physics.txt` 合成输入；
- C92 的字内弯曲/提按隔离样张、两粒种子、重复性与末段稳定性测试。

若检测到已核准缓存 SHA 的 `Yozai-Light.ttf`，C92 会渲染；否则复制并验证原基线，明确跳过 C92，而不是下载字体。C91/C93/C94 需要额外参数：

```powershell
$resource = Join-Path $env:LOCALAPPDATA 'Temp\qc-r9-c-342739e1'
& $pwsh7 -NoProfile -File ./tools/p0/paper-r9/Test-Paper.ps1 `
    -YozaiFont (Join-Path $resource 'fonts\Yozai-Light.ttf') `
    -FontDir (Join-Path $resource 'fonts') `
    -HanziDir (Join-Path $resource 'hanzi')
```

- `-YozaiFont`：既有核准缓存 `Yozai-Light.ttf`，SHA-256 必须为 `0EFC8433…B67B3BD`；不提供时只在两个已知临时缓存位置查找。
- `-FontDir`：Long Cang / Yono Hand 0.100 fixture / Yisu Huasha / Zhi Mang Xing 四款获准公开字体的真实文件，放在仓库外。缺某个文件只跳过该候选。
- `-HanziDir`：8 个公开 Arphic 笔顺中线 JSON（`平 衡 位 置 振 动 速 度`）；需同时提供 `-FontDir`。

脚本每次在 `target-round9/C/runs/run-NNN/` 新建一个 run，不覆盖旧 run。编译产物在 `target-round9/C/classes/`。成功时最后一行：

```text
PAPER_R9_OK run=target-round9/C/runs/run-002 yozai=True fonts=False bank=False strokes=False
```

## 源码

| 文件 | 作用 |
|---|---|
| `src/org/quietcampus/desktop/PaperR9.java` | 入口 `local` / `fonts` / `bank` / `strokes`、PDF 保存、PDF 回读、断言与摘要 |
| `R9Sample.java` | 复刻归档 `PenSample.java` 的合成弹簧振子稿，及 C92/C93 样本文字 |
| `R9InkStyle.java` | C92 关闭/弯曲/提按/更强参数 |
| `R9GlyphWarp.java` | 单个汉字字形的局部位移场弯曲与高分辨率 alpha 提按（不旋转/模糊整字） |
| `R9TextFonts.java` | 沿用 R7 整字随机键；可选冻结布局显示字族（只换格内字形） |
| `R9Paper.java` | R7Paper 的 R9 分支：布局/公式路径不变，可开关字内变形；公式区域为真实公式内框 |
| `R9FontAudit.java` | TTF/OTF SHA-256、OS/2 真实字重、JVM 注册与散文覆盖/回退审计 |
| `R9InkSheet.java` | 70px 重复字隔离页（关闭整字/行扰动，只比较字内效果） |
| `R9BankLab.java` | C93 公开字体字形库样例 |
| `R9StrokeLab.java` | C94 公开笔顺中线/受控提按实验与词组选型板 |
| `R9Images.java`、`R9Pdf.java` | 3:4 等比裁切/接触表与本线图像 PDF |
| `Test-Paper.ps1` | 无参离线入口；可选额外资源参数；不下载、不安装 |

**重要基线来源：** `Test-Paper.ps1` 编译 `target-round8/A/pen-sample/R7Seed.java` 与 `R7Style.java`，不使用 `tools/p0/paper-r7` 中不同的当前副本；后者常数更小，会导致像素不等。`R7Paper.java`、`R7TextFonts.java` 只读复用，纸张/整字随机键/公式仍与归档基线一致。若归档 `physics.png`/`physics.pdf` 缺失且有核准 Yozai Light，程序会用这套源码重建并标注 `rebuilt`；当前运行使用原图并已验证 SHA-256 `7657D961…E48CF59E3`。

## 实现与证据边界

- **C91 字体：** 布局完全由 Yozai Light 计算，候选字体只在既有字框内绘制自己的真实字形（居中、不横向缩放），因此行位置和 14 个公式区域与基线逐像素一致。缺字回退到 Yozai Light 并记录；无假粗体/斜体。此“冻结布局”是 P0 对照方法，不是正式渲染器接入。
- **C92 字内变形：** 采用 3× 超采样掩模的局部平滑位移与 alpha 膨胀/收蚀；不使用更大整字旋转或抖动、不模糊整图。关闭时逐像素等于归档基线；开启时行/公式几何不变，同种子重复像素一致、换种子改变正文、末段追加不影响前文。
- **C93：** 用四款获准公开字体的真实字形作为公开字形库变体，不是同一书写者的多份手写样本。公开多书写者样本未取得，C93 的真实多笔迹部分保持未验，不用合成图或不同字体冒充。混用字体会呈现明显风格不统一。
- **C94：** 只取 Hanzi Writer Data（Make Me a Hanzi）8 个单字的笔顺 `medians`，许可为 Arphic Public License；宽度曲线和提按是本线自写模拟，不是采集的真实笔压。不连接相邻笔画或相邻字。原始 JSON 和字体留在临时目录，不进入仓库。
- 作者目检确认：原样基线、Long Cang、Yono Hand 0.100 的整页/局部在本次 38px 稿件中可读；Zhi Mang Xing 对“速度/振动”等词辨识压力更高，仅作失败/对照；C94 骨架编号对 16 画“衡”等密集字有拥塞，是诊断图而非正文输出。最终观感仍由用户判断。

## 上游与交付

公开字体与笔顺数据的版本、来源和获取记录见 [研究记录](../../../docs/research/paper-r9.md)。本次不运行任何新增第三方程序，也不改动第三方字体/代码。交付路径只含生成样张、PDF、元数据与索引；不含字体二进制、原始公开数据集或临时环境。脚本不读取个人字迹，也没有个人字迹材料。
