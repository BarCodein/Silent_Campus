# 第九轮 C · 让中文更像日常水笔字

2026-12-31，北京时间。起始 `BASE=HEAD=342739e14d208ca4113ff46b2e0938e979b77100`，`STATE=RUNNING`，`C_EXTERNAL=APPROVED`。仅写本线 P0、合成样张与研究记录；正式 `desktop`、`PaperFormula`、POM、共享接口、其他轮均只读。全部物理文字由归档 `PenSample.java` 的合成弹簧振子稿复刻，没有真实作业、账号、个人笔迹、字体训练或外部模型。交付入口见 [target-round9/C/index.md](../../target-round9/C/index.md)，运行说明见 [tools/p0/paper-r9/README.md](../../tools/p0/paper-r9/README.md)。

## 1. 结论与建议

**作者首选（可目检后采用的方向）：Long Cang（龙藏体，Version 2.001）**。它在本次 38px 物理稿中用细线、明显的字内牵丝和行书连带，最直接地解决“悠哉 Light 加整字扰动仍太直、太规整”的问题；三个重点词组“平衡位置 / 振动 / 速度”在整页和 1:1 局部中仍可辨读。它缺标题中的中点 `·` U+00B7，回退 Yozai Light，未出现不可解析字形。它是手写行书/行草风，不是自称“硬笔楷书”的字体，是否接受其连笔强度应由用户目检决定。

**明确标注硬笔行楷的保守备选：Yono Hand 0.100 验证 fixture**。它是“硬笔行楷”，笔画细、转折清楚、可读性最好之一，但自然牵丝少于 Long Cang；当前真正可取得的只有仓库固定提交里的 0.100 验证 TTF，README 宣称的 0.300 字体文件/构建产物在该仓库树和 release 中不存在，本轮未运行其 Node 构建（禁止执行新增第三方程序）。它缺 U+00B7 和 U+3000，均回退 Yozai Light。

**Yisu Huasha Regular 1.070（一粟画沙）**是圆珠笔楷书，提按自然、较规整，但在这份稿件上更接近基线，未充分解决“缺少自然连笔”的主诉。**Zhi Mang Xing 2.001（志莽行书）**有很强的行书毛笔重墨感，多个物理词语辨识压力明显更高，本轮只作为过重/难读的对照，不推荐为本稿首选。

**字内变形（C92）只能作为可选辅助层，不应冒充天然连笔。** 固定 Yozai Light 与归档 `R7Style.wholeLine(81437)` 时，关闭字内变形逐像素等于原 `physics.png`；开启 1.5px 平滑弯曲 ± 0.06 轻微提按后，行位置/公式不变、同种子跨进程一致、换种子改变正文、末段追加不改前文。它确实改变笔画内部，但增加的是局部弯曲/墨量，不是汉字之间的真实牵丝；建议在用户选定天然连笔字体后按需试验性关闭或叠加，不作为默认。

**可选公开字库（C93）**仅完成“公开字体字形库”的机制对照：用四款真实公开字体作为同一码点的不同字形，命中 28 次、缺字回退 1 次（`龘` U+9F98），同种子稳定、换种子改变选择。它显示不同字体风格混排会不统一，不能替代同一书写者的多份笔迹样本。**真正公开多书写者小样本未取得，该部分标为未验**，不用合成占位图充数。

**运笔（C94）**用 8 个公开笔顺 `medians` 和自写宽度模型做局部实验：能看到真实中线、转折和顺序，以及提按后的粗细变化；但重建笔画偏均匀、没有字体自然连笔，编号在 16 画“衡”等密集字上较拥塞。它证明公开轨迹足以做可解释的局部对照，不能当作新的可用字体。**自然连笔应主要依赖字体自身的轮廓，而非在印刷轮廓或相邻字之间硬加线。**

以上全部是 P0 建议，不接入正式应用；任何正式采用都须另行批准，并处理字体许可、分发和正文接口。

## 2. 基线与复现

- 基线原件：`target-round8/A/pen-sample/physics.png`，SHA-256 `7657D961004A4E3B33D09E8947E62E0358C99829E56E8722ECC2430E48CF59E3`，1240×1754 单页；`physics.pdf` SHA-256 `D04E864F2EE691CB0F4468FC7B2F7005FEAA625A793573AD5AF67B555BF23357`。文件被复制（未改原件），项目图像 PDF 解析器逐像素回读等于 PNG。
- 合成文字：`inputs/physics.txt`，由归档 `PenSample.java` 的标题和正文逐字复刻；`physics-appended.txt` 仅用于末段稳定性测试。输入摘要见 `run-001/inputs/summary.txt`。
- **归档差异（复现关键）**：`target-round8/A/pen-sample/R7Style.java` 的整字/行扰动常数是 `BODY_DX=2.05, BODY_DY=3.65, BODY_ROTATION=4.65°, BODY_SCALE=.073, LINE_DX=5.8, LINE_DY=2.0, LINE_SLOPE=.19°`，`R7Seed.signed` 为高斯乘 0.48 并 `Math.clamp`；`tools/p0/paper-r7` 当前副本的对应常数明显更小、使用均匀分布。用当前副本重算不能逐像素复现归档图。`Test-Paper.ps1` 只编译归档的 `R7Seed.java`/`R7Style.java`，其余 `R7Paper`/`R7TextFonts` 作为只读既有源码使用。它们与归档常数组合后：
  - `R7Paper.compose(physics, R7Style.wholeLine(81437), "Yozai Light")` 与归档 PNG 逐像素相同；
  - `R9Paper` 的关闭态（ink disabled）也与归档 PNG 逐像素相同；
  - 页面、整字随机键、行随机键、公式 faces 与公式代码保持不变。
- **若原图缺失**：`PaperR9.prepareBaseline` 会在这套已编译的归档式 R7Style/R7Seed 与核准 Yozai Light 下用 `R7Paper` 重建一页，并在摘要标 `rebuilt`；若连归档 R7Style/R7Seed 源文件也不存在，则编译本身无法进行。本轮原图存在、SHA 校验通过，没有触发重建。脚本还依赖归档 R7Style/R7Seed 源码存在。
- 所有 PDF 由项目 `PaperPdfReadback` 校验（页数、1240×1754、与 PNG 逐像素相等）。这一轮没有运行独立 PDF 查看器，因此“可回读”限于该本机解析器，不外推到所有阅读器。

## 3. C91：固定版式，仅换天然连笔字体

### 方法

`R9TextFonts`/`R9Paper` 以 Yozai Light 计算全部正文框、行基线、整字随机值和公式位置；候选字体只作为显示字族，把真实字形居中画进既有字框，**不重排、不横向拉伸、不改公式**。这样 A 可检查基线及首选候选的同一行、同一公式。全部候选为 1 页、17 行、14 个公式内框；行信息与公式区域列表和基线完全相等，公式区域（去掉行内公式两侧间距后）逐像素相等。字体只在本 JVM 内 `registerFont`；`Font.isBold()`/`isItalic()` 全为 false，无假粗体。候选页面的 3:4 同区对照见 `fonts/compare-3x4.png`；每款另有 `detail-1to1-3x4.png`（x=86,y=300,w=1008,h=1344，1:1 裁切）。

### 真实文件、版本、许可、字重与覆盖

| 字体 | 真实文件 / 来源 | 版本 | SHA-256 | OS/2 | 许可 / 许可文件 |
|---|---|---|---|---|---|
| Yozai Light（基线） | `Yozai-Light.ttf`，15,229,134 B；[Yozai v0.868](https://github.com/lxgw/yozai-font/releases/tag/v0.868)，沿用第八轮核准缓存 | Version 0.868; September 12, 2025 | `0EFC843308810C04EC394D8AF27D0871ADA3A9CC4860A226ABDE88A1BC67B3BD` | 300 | SIL OFL 1.1；`yozai-font-OFL.txt`（round-8 临时缓存） |
| Long Cang（龙藏体） | `LongCang-Regular.ttf`，5,162,508 B；[Google Fonts 固定提交 d50d12f](https://github.com/google/fonts/tree/d50d12f162efc7bde4ce60f64b03949c56c9f317/ofl/longcang) | Version 2.001 | `E5BF2C3F24EF2327C6F136D8F73E2F9DFDF44896FDBEB35A9515F44777BB91BC` | 400 | SIL OFL 1.1；`LongCang-OFL.txt` |
| Yono Hand（验证 fixture） | `yono-v0.100-reference.ttf`，8,024,632 B；[guanghechen/yono 固定提交 19a4dbe](https://github.com/guanghechen/yono/tree/19a4dbe7ed37ab396391f42c5971b74d5b585363/tests/fixtures)；README 称当前 0.300，但该树无 `build/` 字体、无 release，未自行构建 | Version 0.100 | `2CD67DE328072001AFB9A0BCE200C8205E60636189804866898CC4738C21B267` | 400 | SIL OFL 1.1（fixture README 明示，来自 JasonHandwriting8；许可证嵌入字体）；`yono-jason8-OFL.txt`、`yono-glyphwiki-LICENSE.txt` |
| Yisu Huasha Regular（一粟画沙） | `YisuHuasha-Regular.otf`，20,217,400 B；[zjlgdx/yisu-fonts v1.070](https://github.com/zjlgdx/yisu-fonts/releases/tag/v1.070) | Version 1.070 | `125D1FBC90CAD690F4456B8E164B04BB63E02C882C6DF0399B016184AA82E18D` | 400 | SIL OFL 1.1；`Yisu-OFL.txt` |
| Zhi Mang Xing（志莽行书） | `ZhiMangXing-Regular.ttf`，4,063,532 B；[Google Fonts 固定提交 d50d12f](https://github.com/google/fonts/tree/d50d12f162efc7bde4ce60f64b03949c56c9f317/ofl/zhimangxing) | Version 2.001 | `644E0CAE9B40F0B10AB729A01BD32032E3973BAC22BE3DCCAE01BF6AE7FDE969` | 400 | SIL OFL 1.1；`ZhiMangXing-OFL.txt` |

**精确覆盖/回退**（以实际显示链审计，正文散文 208 个非空白、121 个不同码点；缺字不含公式源）：Yozai Light 缺 0；Long Cang 缺 1 次/U+00B7，回退 Yozai Light 1；Yono Hand 缺 3 次/2 个码点 U+00B7、U+3000，回退 Yozai Light 3；Yisu 缺 2 次/U+3000，回退 Yozai Light 2；Zhi Mang Xing 缺 1 次/U+00B7，回退 Yozai Light 1。所有未解析数均为 0，未出现缺字方框。原始字体实际覆盖的 cmap：Yozai Light 26,006、Long Cang 7,015、Zhi Mang Xing 7,015、Yono 9,461、Yisu 9,717 个码点（fontTools 只读审计）；不将“本稿 208 字未被回退”外推为全字符覆盖。

### 目检与选型

- **Long Cang**：细线、字形结构和连笔更像日常行书；在“平衡位置 / 振动 / 速度”三词组以及整页中可读，是作者首选的自然连笔候选。局限：它是手写行书风而非自称硬笔楷书；个别字（如“衡”的“彳/鱼”组合）较草；`·` 来自回退；正式采用前仍需用户整页确认。
- **Yono Hand 0.100**：笔画干净、硬笔行楷更明确，长文阅读负担低；连笔程度小于 Long Cang。局限：本轮只能用旧验证 fixture，不能声称已评估作者当前 0.300；U+00B7/U+3000 回退。若用户更看重清晰而非最强连笔，这是稳妥备选。
- **Yisu Huasha Regular**：圆珠笔/提按笔意明显，但连笔少于 Long Cang，更接近基线的规整感；多数字可读。可作为“自然笔压但少连笔”的对照，不足以单独解决用户主诉。
- **Zhi Mang Xing**：毛笔重墨、强连带，部分字号下“速度”“振动”等词难辨，视觉上与“水笔字”目标不一致；本稿不推荐。

## 4. C92：固定悠哉 Light 的字内弯曲/轻微提按

**实现：** `R9TextFonts` 保留归档 R7 的整字/行随机键和绘制路径；仅对汉字字形用 `R9GlyphWarp`：3× 超采样画字形掩模，按 `seed + 稳定行名 + 字符位置 + 码点` 生成局部正弦位移场（1.5px 弯曲）与高分辨率 alpha 的轻微膨胀/收蚀（0.06，实际宽度变化约 1/3 像素），不旋转/平移整个字形、不模糊整图、不改变字框、不连接相邻字。关闭时走原 R7 绘制路径。主候选参数：弯曲 1.5px、提按 0.06、种子 81437；另一粒种子 81439 仅改变字内参数；更强对照 2.6px/0.10；不推荐的更强测试在 70px 隔离页仍可读，但不是本稿建议。

**结果（`run-001/c92/summary.txt`）：**

| 样例 | 字内开关 | 相对关闭态不同像素 | 结果 |
|---|---|---:|---|
| off | 关（整字/行仍按归档 R7 wholeLine） | 0 | 与归档 `physics.png` 逐像素相同 |
| bend-81437 | 弯曲 1.5px，不调墨量 | 75,956 | 行/公式不变 |
| mild-81437 | 弯曲 1.5px + 提按 0.06 | 82,941 | 主候选，仍可读 |
| mild-81439 | 同参数，换种子 | 83,920 | 与 81437 不同 |
| stronger-81437 | 弯曲 2.6px + 提按 0.10 | 93,072 | 仅强度对照，不推荐 |

同种子重复渲染逐像素一致（同进程及 run-001/run-002 跨 Java 进程，五个 C92 PNG 的 SHA-256 全部一致）；两种子不同；提按层确实改变像素。隔离页 `ink-sheet-1to1-3x4.png`（70px、关闭整字/行扰动）中同一字的六次出现使用不同位置键；直接对“振”做 6 个位置的 `R9GlyphWarp.rasterize` 得到 6 个不同栅格，同位置重复相同。末段追加一段合成文字后变 2 页，但原 17 行的 lineInfo 与 y<1636 的原前文像素完全一致（只掩蔽页数“01/01→01/02”区域）。14 个公式内框/行位置在全部案例中逐像素相同。

**目检：** 主候选在 38px 整页及 1:1 裁切中可读，未见明显字腔断裂、压线、重叠或裁切；1.5px 弯曲/0.06 提按在正文中偏轻微，70px 隔离页最清楚。它会使字形略显不规则，但不产生自然的字内连笔；用户若期望明显手写流动感，应优先改字体而不是加大 C92 幅度。

## 5. C93：可选公开字库与真实边界

**真实公开多书写者样本未取得。** 检索到的公开中文书法字符集（例如 `zhuojg/chinese-calligraphy-dataset`，Apache-2.0，138,499 张/747MB 第三方网盘）超出“少量公开字形样本”的授权范围，且主要是毛笔书法而非水笔快写；若干手写数据集只有非商业/禁止衍生许可，不能用于本项目实验时直接下载。未使用 MSDS/MCCD 等 NC/ND 数据，也未从事任何个人字迹采集或训练。因此 C93 的“同一公开书写者、真实多字形样本”部分为 **NOT_TESTED**。

**已执行的机制样例：公开字体字形库。** 只是把四款许可明确的公开字体字形当作真实变体，不是合成占位图，也不是多份人的笔迹。页面固定 Yozai Light 54px 字格，真实字形居中、缺字回退基线；统计以汉字码点计。种子 81437/81439 下各命中 28 次、无可用公开字体变体 1 次（`龘` U+9F98，四款公开字体均无此字，回退 Yozai Light）；变体使用为：

- seed 81437：Long Cang 3、Zhi Mang Xing 9、Yono Hand 8、Yisu Huasha 8；
- seed 81439：Long Cang 6、Zhi Mang Xing 9、Yono Hand 5、Yisu Huasha 8；
- 同种子逐像素相同，换种子相差 21,161 个像素，逐页 PDF 回读通过。

目检：同一行不同风格混排明显不整齐（Yono 硬笔、Long Cang 行书、Yisu 圆珠笔、Zhi Mang Xing 重墨），说明“随便拼公开字体”不是自然的可选字库；若要正式做多变体字库，应该只使用同一书写者/同一风格且来源许可允许的样本，当前没有该授权材料。

## 6. C94：公开笔顺中线与受控提按局部实验

**数据：** Hanzi Writer Data（`chanind/hanzi-writer-data`）提交 `68d10a4b21150cae5e1ebbd223eed289cf32d90c`，来自 Make Me a Hanzi，派生自 Arphic PL KaitiM GB/UKai；README 与 `ARPHICPL.TXT` 明确为 **Arphic Public License**。只取 8 个单字 JSON：平5画、衡16画、位7画、置13画、振10画、动6画、速10画、度9画（合计76画）；JSON 各文件 SHA-256 与 `ARPHICPL.TXT` 见 `run-001/audit/source-manifest.txt`。原始数据只留隔离临时目录，不复制进仓库或交付索引。

**方法：** 自写解析与渲染，不执行第三方脚本。第一页对每字画三格：带笔顺编号的中线骨架、基于同一中线的受控宽度重建（按笔画方向中点较重、端部较轻，沿笔画轻微波动）、Yozai Light 参照。第二页为词组选型板，行是 Yozai、Long Cang、Yono Hand 0.100、Yisu Huasha、Zhi Mang Xing，最后一行是同一 8 字的中线提按重建。未在相邻字之间、两条独立中线之间加任何连接线。宽度曲线是作者定义的算法，**不是原始笔压或书写轨迹测量**。

**目检与建议：** 公开中线能可信地展示笔画顺序和转折；重建对“平、位、动、度”等较简单字清楚，对“衡、置、振、速”等复杂字可见密集笔画互相覆盖、编号拥塞；提按后的笔画比 Yozai 参照更粗，整体像自制笔刷字形，不如 Long Cang/Yono 的字体轮廓自然。词组板上“平衡位置 / 振动 / 速度”：

- **Long Cang** 最接近用户要的自然连笔，仍可读；作为首选候选。
- **Yono Hand 0.100** 更工整清晰但连笔弱；作为清晰备选。
- **Yisu Huasha** 较规整，连笔不足以解决主诉。
- **Zhi Mang Xing** 为失败/反例：重墨、行书连带强，但部分物理词辨识困难。
- **中线提按重建** 清楚证明可验证轨迹能用于局部提按实验，但未达到自然连笔和统一字重的可用程度。

## 7. 验证、状态与复现命令

- **run-001**：完整静态/资源审查后的实跑，85 个文件（含资源清单）、59 PNG、15 PDF；包括基线、C92 五案例+隔离页、C91 四候选、C93 两 seed、C94 两页。所有 15 个 PDF 用 `PaperPdfReadback` 逐页回读，页数 1、尺寸 1240×1754、像素与对应 PNG 相同；这是项目自写图像 PDF 解析器的结果，不是独立 PDF 阅读器结论。
- **run-002**：真正无参 `Test-Paper.ps1`，只生成基线+C92；明确输出 C91/C93/C94 跳过行。run-002 的 5 个 C92 PNG 与 run-001 的 SHA-256 全部一致，证明同种子跨进程稳定，且无参入口不依赖候选字体/公开数据。
- **覆盖/重叠/裁切检查：** 全页和 1:1 局部目检未见正文重叠、压线、意外裁切或缺字框；C94 的骨架编号在密集字上本身有拥塞（诊断图非正文）；C93 混排差异是有意呈现的限制。无 OCR/逐字断笔分类，不能把静态像素断言当成完整可读性证明。
- **环境：** JDK 25.0.1，`--release 21`，headless AWT；PowerShell 7.7.1（已有临时 `pwsh.exe`，未安装、不在 PATH）。运行入口不需要 Python；fontTools 4.68.0 只用于临时目录的只读独立元数据/覆盖检查。未修改全局字体、注册系统字体、安装软件或联网渲染。
- **命令（本轮实际运行）：**

```powershell
$root = Join-Path $env:LOCALAPPDATA 'Temp\qc-r9-c-342739e1'
$ps7 = Join-Path $env:LOCALAPPDATA 'Temp\QuietCampus-PS7-7.7.1\pwsh.exe'

# 完整 run-001
& $ps7 -NoLogo -NoProfile -File ./tools/p0/paper-r9/Test-Paper.ps1 `
  -YozaiFont (Join-Path $root 'fonts\Yozai-Light.ttf') `
  -FontDir (Join-Path $root 'fonts') `
  -HanziDir (Join-Path $root 'hanzi')

# 无参 run-002；脚本自动使用已核准的 Yozai 缓存并打印跳过项
& $ps7 -NoLogo -NoProfile -File ./tools/p0/paper-r9/Test-Paper.ps1
```

外部资源获取记录（在隔离临时目录，未由 `Test-Paper.ps1` 执行）：Yozai Light 沿用第八轮临时缓存的 `v0.868`；Long Cang、Zhi Mang Xing 取 Google Fonts 提交 `d50d12f162efc7bde4ce60f64b03949c56c9f317` 的 `ofl/...` 文件及 OFL；Yono 取 guanghechen/yono 提交 `19a4dbe7ed37ab396391f42c5971b74d5b585363` 的 `tests/fixtures/yono-v0.100-reference.ttf` 及继承许可文件；Yisu Huasha 取 `zjlgdx/yisu-fonts` release `v1.070` 的 Regular OTF 与 OFL；8 个 JSON、README、`ARPHICPL.TXT` 取 Hanzi Writer Data 提交 `68d10a4b21150cae5e1ebbd223eed289cf32d90c`。标签、哈希、允许范围见 `audit/source-manifest.txt`。没有执行任何新增第三方程序或安装字体。

## 8. 未验、阻塞与最小下一步

- **阻塞/未验：** C93 的真实公开多书写者样本没有合法、少量、可直接取得的材料，已标 NOT_TESTED；Yono 当前 0.300 无公开构建文件，未自行构建；未用独立 PDF 阅读器；未做全 Unicode/全字号/其他系统/OCR；用户目检与最终选型尚未发生；未接入正式应用。
- **最小后续动作：** 用户查看 `run-001/fonts/compare-3x4.png`、`run-001/fonts/long-cang/detail-1to1-3x4.png`、`run-001/fonts/yono-hand-0100/detail-1to1-3x4.png` 与 `run-001/strokes/phrases/page.png`，在 Long Cang（自然连笔）与 Yono Hand 0.100（清晰硬笔）之间确认；若正式采用，另开经批准的字体分发与渲染器正文接口任务，保留公式不动、加入回退/许可证/回归测试。C92 仅作为可关闭的实验层，不建议在没看样张前启用；C93 在有合规公开多笔迹材料前保持未验，不采集个人字迹。

本轮无最终失败测试、无等待中的外部服务或后台作业。隔离临时资源保留在 `%LOCALAPPDATA%\Temp\qc-r9-c-342739e1` 供复核，不进入仓库、全局字体表或交付目录。
