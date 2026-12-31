# 第十轮 C · 龙藏体与志莽行书的硬笔化 P0

仅做 **Long Cang（龙藏体）** 与 **Zhi Mang Xing（志莽行书）** 的局部笔宽实验：在固定第九轮物理稿、版式、字号、墨色、种子和 Java 公式的前提下，分别比较原样、仅细化、仅均衡、组合轻度、组合中度与过细反例。不换字体、不接正式渲染、不改字体文件、POM、公共接口或其他轮。完整结论见[研究记录](../../../docs/research/paper-r10.md)，最终主运行见[交付索引](../../../target-round10/C/runs/run-005/index.md)。

新增分裂检测的验证见[集成复核](../../../docs/research/paper-r10.md)。旧样张保留。新运行在两张 TSV 末尾增加 `split_components` 和 `out_split_components`，分别计数四倍掩模和正文尺寸下与多个候选块重叠的原墨块。入口执行 5 组合成检查，包含分裂和合并同时发生而总数不变的情况。

## 运行

需要 PowerShell 7.2+、带 `javac`/`java` 的 JDK 21 或 JDK 25、既有缓存的 Gson 2.12.1。脚本不联网、不下载、不安装、不写系统字体表。`-FontDir` 是**必填**的仓库外既有核准缓存目录，需同时包含：

| 文件 | 真实版本 | OS/2 字重 | SHA-256 |
|---|---|---:|---|
| `Yozai-Light.ttf` | 0.868 | 300 | `0EFC843308810C04EC394D8AF27D0871ADA3A9CC4860A226ABDE88A1BC67B3BD` |
| `LongCang-Regular.ttf` | 2.001 | 400 | `E5BF2C3F24EF2327C6F136D8F73E2F9DFDF44896FDBEB35A9515F44777BB91BC` |
| `ZhiMangXing-Regular.ttf` | 2.001 | 400 | `644E0CAE9B40F0B10AB729A01BD32032E3973BAC22BE3DCCAE01BF6AE7FDE969` |

Yozai Light 只用于固定版式与缺字回退，不是本轮显示候选。字体来源、许可文件和版本核对见研究记录；字体文件留在仓库外。

```powershell
$repo = 'D:\codes\SilentCampus'
$ps7 = Join-Path $env:LOCALAPPDATA 'Temp\QuietCampus-PS7-7.7.1\pwsh.exe'
$fonts = Join-Path $env:LOCALAPPDATA 'Temp\qc-r9-c-342739e1\fonts'
& $ps7 -NoLogo -NoProfile -File (Join-Path $repo 'tools\p0\paper-r10\Test-Paper.ps1') -FontDir $fonts
```

每次调用在 `target-round10/C/runs/` 下创建新的 `run-NNN/`，不覆盖、不清理既有运行。`-FontDir` 缺失或文件缺失/哈希不符时，脚本在创建新运行前输出 `SKIP` 原因并退出 2。

## 输出结构

每个 run 包含：

- `fonts/long-cang/`、`fonts/zhi-mang-xing/`：各 6 档；
- 每档 `physics.png`、`document.pdf`、`readback/01.png`、`crop-3x4.png`（同稿同部位 3:4，`x=40,y=40,w=1110,h=1480,scale=0.4`）、`detail-1to1-3x4.png`（`x=86,y=300,w=1008,h=1344,scale=1.0`）、`style.txt`、`metrics.txt`；
- 每个字体的 `compare-3x4.png`、`overview.png` 和 `focus-sheet/`（70px、无整字/行扰动的“衡置振速度 / 平衡位置　振动　速度”放大页，含 PNG/PDF/回读）；
- `stroke-metrics.tsv`（每档聚合）、`glyph-metrics.tsv`（112 个规范汉字的逐字统计）、`summary.txt`；
- `audit/font-audit.tsv`、`source-manifest.txt`、`environment.txt`、`sources-sha256.txt`。

最终主运行 `run-005` 有 12 张物理稿整页和 2 张放大诊断页，共 14 个 PDF。全部页面为 1240×1754。

## 参数

参数以 38px 正文为基准，按 `size/38` 随字号同比换算；只改汉字字形的局部轮廓，不移动、缩放、旋转或改色整个字。`thinPx` 是带最小半径保护的向内细化量；`balance` 只把超过 `targetRadiusPx` 的局部粗笔向目标收拢，**不会把细笔加粗**；`floorRadiusPx` 是细线保护下限。

| slug | 标签 | thinPx | balance | targetRadiusPx | floorRadiusPx |
|---|---|---:|---:|---:|---:|
| original | 原样 | 0.00 | 0.00 | — | 0.70 |
| thin-only | 仅细化 | 0.16 | 0.00 | — | 0.70 |
| balance-only | 仅均衡 | 0.00 | 0.40 | 1.05 | 0.70 |
| combined-mild | 组合·轻 | 0.08 | 0.30 | 1.05 | 0.70 |
| combined-moderate | 组合·中 | 0.18 | 0.55 | 0.95 | 0.70 |
| over-thin | 过细反例 | 0.36 | 0.70 | 0.80 | 0.60 |

## 实现与测量

- 字形先在字框内以 4× 超采样画成真实轮廓掩模；用精确欧氏距离变换求局部半径，以距离脊线估计局部半宽，平滑只作用于宽度场、不模糊轮廓；再按局部半径移动有符号距离轮廓。对汉字之外的字形、公式、纸张、引导线、行位置完全走原路径。
- 不降低全局不透明度、不缩字、不模糊整图、不加连接线、不修改字体文件。整字/行扰动仍使用归档 `R7Style.wholeLine(81437)` 和原 `R7Seed`，种子固定 81437。
- **笔宽代理**：在 38px 的 112 个固定去重汉字（不含整字/行扰动）上，对 4× 掩模的前景距离脊线像素取 `2×EDT 中心距离 / 4`，单位输出像素；分位数按线性插值汇总，属于长度加权的栅格代理，不是真实笔压。
- **连通与孔洞**：`new_components` 为新出现的墨迹连通块，`lost_components` 为丢失的基线连通块，`merged_components` 为合并多个基线连通块的候选块；`holes_closed`/`holes_opened` 为不再保持为封闭空腔的基线字腔中，因填墨闭合或因开裂连通外部的数量；`new_holes` 是新出现的空腔。`4x construction mask` 为构造分辨率严格检查；`out_` 列为最终 38px 面积平均输出掩模复核。两者都已写入 TSV，低分辨率阈值对单像素更敏感，不能把两者混为一个结论。
- `clipped_glyphs` 检查每个字形构造画布边界是否触墨；`clipped=0` 表示在本轮正常字框和 8px 保护边内没有字形裁切。页面和 3:4 裁切的尺寸、公式框还另行断言。

## 快速选择

- **Long Cang：观感候选 `combined-mild`（组合·轻）。** 它主要收窄 p75–p95 的粗笔端，保留细笔；p50 仍为 2.0px，均值从 1.946 降到 1.842px，四倍掩模分裂 0，正文尺寸分裂 12。若要更明显的细笔效果，可监看 `combined-moderate`，但更激进的档位有更多微小字腔开口。
- **Zhi Mang Xing：风险对照 `combined-moderate`（组合·中）。** 它是重墨字体，温和均衡不足以明显降低字重；中度把 p50 从 2.5px 降到 2.0px、均值从 2.599 降到 1.873px，四倍掩模分裂 14，正文尺寸分裂 13。它仍比 Long Cang 风格重，且有更多 4× 微腔诊断变化，不能据此称为自然水笔字体的最终答案。
- **保守选项：** Long Cang 的 `balance-only` 只收粗、不整体变细；Zhi 的 `combined-mild` 更克制。正式使用前应看整页与同部位局部。
- **反例：** 两款 `over-thin` 用来展示过细边界；其在 70px 和 38px 下仍部分可读，但笔画明显偏薄，不推荐。最终观感、选型与是否正式采用由用户判断。

## 上游与证据边界

只读复用第九轮 `R9Sample`、`R9Paper`、`R9TextFonts`、`R9Images`、`R9Pdf`、`R9FontAudit` 与归档的 `R7Seed`/`R7Style`，这些文件未改。测试入口重新编译所需源码，产物只写本线目标目录。未用个人笔迹、真实作业、外部模型、网络下载或新安装软件。

项目自写 `PaperPdfReadback` 对最终 14 个 PDF 逐页回读为 1 页、1240×1754、与 PNG 同像素；这不是独立 PDF 查看器。没有 OCR、真实笔压、全 Unicode、其他字号/系统或正式渲染接入结论；详细数据、限制和未知项见[研究记录](../../../docs/research/paper-r10.md)。
