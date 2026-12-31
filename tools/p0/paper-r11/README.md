# 第十一轮 C · 龙藏体与志莽行书硬笔化 P0

本轮是第十轮的增量实验，只回答“在同稿、同版式、同字体上，能否换一组更保守的参数减少断连，同时仍然更细、更均匀”。不换字体、不改正式渲染器、不改 POM/公共接口/旧轮，不使用个人字迹。完整结论和限制见[研究记录](../../../docs/research/paper-r11.md)，主交付见[run-005 索引](../../../target-round11/C/runs/run-005/index.md)。

## 复用与输入

- 只读编译第十轮**当前更正版** `R10GlyphStyle`、`R10GlyphFilter`、`R10StrokeMetrics`、`R10TextFonts`、`R10Paper`。其中 `R10StrokeMetrics` 含集成时补上的 `split_components` / `out_split_components`；本轮不复制、不改写该检测逻辑。
- 复用 `target-round10/C/runs/run-006/` 中同稿的“原样”和“上轮代表版”页/局部/指标（龙藏体 `combined-mild`、志莽行书 `combined-moderate`）。不复制或修改旧证据；本轮只生成新候选及拼版对照。
- 字体只从显式 `-FontDir` 指向的仓库外既有核准缓存读取：
  `Yozai-Light.ttf`（0.868，OS/2 300，SHA-256 `0EFC843308810C04EC394D8AF27D0871ADA3A9CC4860A226ABDE88A1BC67B3BD`）、`LongCang-Regular.ttf`（2.001，OS/2 400，`E5BF2C3F24EF2327C6F136D8F73E2F9DFDF44896FDBEB35A9515F44777BB91BC`）、`ZhiMangXing-Regular.ttf`（2.001，OS/2 400，`644E0CAE9B40F0B10AB729A01BD32032E3973BAC22BE3DCCAE01BF6AE7FDE969`）。
- 合成稿件使用未修改的 `R9Sample.physics()`；种子 81437、A4 1240×1754、Yozai Light 固定版式、字号/墨色/纸色/公式保持不变。入口不需要 Python、联网或安装。

## 运行

需要 PowerShell 7.2+、JDK 21/25 和既有缓存 Gson 2.12.1：

```powershell
$ps7 = Join-Path $env:LOCALAPPDATA 'Temp\QuietCampus-PS7-7.7.1\pwsh.exe'
$fonts = Join-Path $env:LOCALAPPDATA 'Temp\qc-r9-c-342739e1\fonts'
& $ps7 -NoLogo -NoProfile -File ./tools/p0/paper-r11/Test-Paper.ps1 -FontDir $fonts
```

脚本先核对本轮 `STATE=RUNNING`、HEAD=BASE、空索引和字体 SHA；随后在 `target-round11/C/runs/` 新建 `run-NNN/`，编译到该 run 的 `classes/`，运行最终候选，再写审计和计时。每次新建目录，不覆盖或清理旧运行。缺 `-FontDir`、目录不存在、文件缺失或 SHA 不符都在创建新 run 前给出 `SKIP` 并退出 2。

可选的参数扫描用同一入口加 `-Sweep`，只生成该 run 的 `sweep.tsv` / `sweep-summary.txt`。最终交付不需要它；它保留在源码中用于复核选参过程。

## 最终候选

| 字体 | slug | thinPx | balance | targetRadiusPx | floorRadiusPx |
|---|---|---:|---:|---:|---:|
| Long Cang（龙藏体） | `lc-r` | 0.08 | 0.20 | 1.02 | 0.88 |
| Zhi Mang Xing（志莽行书） | `zm-ae` | 0.14 | 0.05 | 1.05 | 0.86 |

`thinPx` 是带最小半径保护的细化量；`balance` 只收拢超过 `targetRadiusPx` 的粗笔，绝不加粗细线；参数按 `size/38` 换算。只作用于目标显示字体的汉字轮廓；不改变全局不透明度、整字尺寸、位置/旋转、纸面、背景或公式。

## 结果摘要

- **Long Cang `LC-R`：** p50 2.000px、p95 2.693px、均值 1.847px；上轮轻档为 p50 2.000、p95 2.550、均值 1.842px。4× 分裂/流失/合并/闭合孔/裁切均为 0；38px 的 `out_new/out_lost` 为 0，但 `out_split_components=8`（上轮 12）。重点“置、动”双尺度分裂均为 0（上轮“置”38px 分裂 1）。
- **Zhi Mang Xing `ZM-AE`：** p50 2.062px、p95 3.808px、均值 2.236px；上轮中档为 p50 2.000、p95 2.693、均值 1.873px。4× 的新增/丢失/合并连通块、原块分裂、闭合孔和裁切均为 0（孔洞开口 16），38px 原块分裂 13→4，重点“动、置”双尺度均不分裂。它明显比上轮中档保守，换来了更少的断连。
- **残余：** 两份候选在 4× 尺度上均没有新增/丢失/合并连通块、没有闭合字腔或裁切；在 38px 输出掩模上龙藏仍有 8、志莽仍有 4 个原块分裂事件，并各记录 1 个微孔闭合（龙藏“物”、志莽“期”）。上轮代表的长处是更细/上尾更短，新候选的长处是连接更安全；**新候选不是全面支配，推荐仅代表下一步目检候选，不直接切换正式渲染**。

## 输出与验证

最终 run 含：

- 两字体候选 `physics.png`、`document.pdf`、`readback/01.png`、`crop-3x4.png`（x=40,y=40,w=1110,h=1480,scale=0.4）、`detail-1to1-3x4.png`（x=86,y=300,w=1008,h=1344,scale=1.0）；
- `comparisons/*-3x4.png`、`comparisons/*-fullpages.png`：原样 / 上轮代表 / 本轮候选三栏同尺度；
- `candidate-metrics.tsv`（2 行候选、含双尺度统计）、`candidate-glyph-metrics.tsv`（112 字、33 列逐字指标）、每字体 `summary.txt`；
- `audit/reference-sha256.txt`、`environment.txt`、`sources-sha256.txt`。

最终 `run-005` 通过：现行原样页逐像素等于上轮原样、14 个公式区域坐标/像素不变、17 行几何不变、同进程固定种子重绘逐像素一致、PDF 逐像素回读一致（1 页/1240×1754）；候选 PDF 均为本项目写出的图像 PDF。独立进程 `run-006` 的 12 个候选/对照 PNG/PDF 文件与 `run-005` 哈希全部一致。项目自写 PDF 解析器不等于独立 PDF 阅读器。

本实验不是全量回归，不运行历史 Lane、`-Delivery` 或正式应用测试；不证明其他字号、其他系统、其他正文、全 Unicode 或正式分发可用。最终观感与是否采用由用户决定。
