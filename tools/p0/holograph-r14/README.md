# Holograph R14 复现入口

**状态：PARTIAL**。技术复现已完成，但 2026-12-31 18:27 发生过一次目录隔离失误（详见文末及[事件记录](../../../target-round14/E/run-001/logs/scope-incident-20261231.md)）；A 已将该验收项记为 **FAIL**，不能用清理抵消。本线不把本次交付描述为“全程只写允许路径”。

最终产物：

- 离线报告（含作者原例、本机样张、统一九式、失败样本、R13 对照）：[report/index.html](../../../target-round14/E/run-001/report/index.html)
- 研究稿：[docs/research/holograph-r14.md](../../../docs/research/holograph-r14.md)
- 下载预算与账本：[BUDGET.md](../../../target-round14/E/run-001/BUDGET.md)、[ledger.json](../../../target-round14/E/run-001/downloads/ledger.json)

## 1. 固定版本、来源与许可

| 项 | 固定值 / 来源 |
|---|---|
| Holograph 源码 | <https://github.com/Feynman724/holograph>，本机克隆 HEAD `7fbcc3b5f348efe24975d41db6e64ebba867b465`（与 R13 审阅版本相同；收尾时 `git ls-remote` 仍指向该提交） |
| 版本标记 | tag `v0.1.0`、`data-v1` 均指向 `25e4abe249b557aea917cf7cdffbfddc50edff65`；`pyproject.toml` 版本 0.1.0 |
| 官方预设数据 | release `data-v1` 的 `holograph-data-v1.tar.gz`，211,434,659 字节，SHA-256 `B63A42D38B47E676635211ED063228839708FC8B8C8B85EF3C1D7DBFBA052AAC`，与发布 `SHA256SUMS` 一致；解出 15 套预设与符号轨迹 |
| 未下载 | `holograph-models-v1.tar.gz`（119,840,153 字节，构建自建字迹才需要） |
| TeX | 官方 `rstudio/tinytex-releases` v2026.12.04 的 `TinyTeX-1-windows-v2026.12.04.exe`（73,775,585 字节）；解压到本运行 `tex/TinyTeX`，未执行系统安装、PATH 或注册表修改 |
| 补装 TeX 包 | `mathtools mhchem siunitx physics xecjk stix2-otf`，tlmgr 实际安装 55 个容器，按日志和 `tlpkg` 元数据 `containersize` 合计 123,924,088 字节 |
| Fandol | TeX Live 2026 已移除 `fandol`；从 CTAN obsolete 取回 `fandol.zip`（26,676,913 字节），解压到本运行 `tex/texhome/fonts/opentype/public/fandol/` 并只对该目录运行 `mktexlsr` |
| Python | 本运行新建 Python 3.13.5 venv；只读复用 `target-round12/E/venv` 的 numpy 2.5.5、scipy 1.18.1、Pillow 13.0.0、matplotlib 3.11.2、fontTools 4.69.1、tqdm 4.70.2；另装 opencv-python-headless 5.1.0.95、PyMuPDF 1.24.14、pypandoc_binary 1.17（自带 pandoc），以及仅用于跑上游测试的 pytest 9.2.0 与依赖 |

**许可（按上游文件核对）：**

- Holograph 代码：MIT（`LICENSE`）。
- 官方预设/符号数据、`docs/assets/` 图片：CC BY-NC-SA 4.0（`DATA_LICENSE.md` 明确写明预设页面属于该数据包的改编，沿用同许可）。作者图片在报告中标为“作者原例，不是本机输出”。
- PyMuPDF：AGPL-3.0（或 Artifex 商业许可）；`pypandoc_binary` 包装 MIT，但内含 GPL-2.0-or-later 的 pandoc；OpenCV Apache-2.0；其余见上游 `NOTICE.md`。本轮仅本机非商业研究，不构成可再分发组合的许可结论。
- 新装入的 Fandol 字体：上游 README 标 GPL + GPL font exception，包内 `COPYING` 为 GPLv3。

## 2. 机制结论（代码与运行证据）

1. `pandoc` 读 Markdown/LaTeX；`p6/texmath.py:42-62` 的固定 PREAMBLE 加载 `amsmath, mathtools, xcolor, mhchem, siunitx, physics, unicode-math, xeCJK`，数学字体固定为 `STIXTwoMath-Regular.otf`，中文主字体固定为 `FandolSong-Regular.otf`。
2. 公式、表格和编号先由 XeLaTeX 排版；PyMuPDF 读取 PDF 中的 glyph 框与 rule，再按框替换为笔迹。
3. 预设字迹是事先由 SDT 生成并筛选的汉字/字母/数字轨迹（`data/p3/preset_*/gen.pkl`），数学符号来自清理后的 MathWriting 轨迹。**预设渲染阶段是查表、选区、缩放/扰动与绘制，CPU 即可，不加载 PyTorch，不做神经推理。**`pyproject.toml` 把 torch 等放在 `[gpu]` 可选组；只有构建自建字迹或生成预设没有的新字才需要 GPU/模型包。
4. 输出样式 `ipad/pdf/photo/scan/scanapp`。上游 `tests/test_render.py` 用官方 `prob_zh.md` 一次生成五种并检查文件存在；本线另保留 `pdf` 与 `photo` 目检样张。

## 3. 输入与 SHA-256

固定输入位于 `tools/p0/holograph-r14/inputs/`：

| 文件 | 字节 | SHA-256 |
|---|---:|---|
| `R14-Main.md` | 314 | `DC32783D62122FD726F3D399F05F08FE942203F5EA36FB1A7833F8D0EF68E7D9` |
| `R14-Unified9.md` | 393 | `61ABCDFD063E3B44F867775A64A109BDF2D9300FEDA5CB9F25D4E4294CC0F44D` |
| `R14-Stress4.md` | 232 | `F66D98CE1DD5BF5088DF1E7DBD5AAEEAA8487786C3AAD7736D551D66E7BDFF9D` |
| `R14-Chinese.txt` | 149 | `BF7E0E41017B078DBFBD2F7EE23D684B523A534C79CD375EA36F79C09DA2E27A` |
| `Failure-NewFormula.md` | 197 | `0D9A8344A4785A633AD0EF64C7CDB1A39998935A24F8966F26D02648D23C523F` |
| `smoke.md` | 237 | `2CFB53381A9B60675EA278E6502870BA620270086353643D2E5522F5C0A14ACD` |

- 主样按 `FIXTURE.md`：前三行后接前四式，随后第四行、周期式、最后一行；逐字保留五行中文与重复字。
- 统一九式与 `tools/p0/formula-r13/inputs/unified-formulas.json` 的九条 `latex` 逐条相同；前五式同时用于主样，后四式另做 `R14-Stress4.md`。
- 官方样例输入为源码内 `tests/courses/prob_zh.md`（与作者 README quickstart 的命令一致）。

## 4. 复现方式

### 4.1 安全包装脚本（推荐）

[render.ps1](render.ps1) 在任何目录创建前检查：输入只能位于本工具目录、官方运行源码目录或本运行目录；所有环境变量、缓存、输出路径必须位于本运行目录内。已实测合法输入成功，越界输入在创建输出目录前被拒绝，见 `logs/guarded-wrapper-check.txt`。

在仓库根目录执行：

```powershell
pwsh -File tools/p0/holograph-r14/render.ps1 `
  -InputPath tools/p0/holograph-r14/inputs/R14-Main.md `
  -Name r14-main-recheck -Look pdf
```

结果写到 `target-round14/E/run-001/outputs/reproduce/r14-main-recheck/`，不覆盖本次证据目录；渲染缓存和临时文件也在该运行目录。`-Look pdf photo` 可同时生成 PDF 与照片效果。

### 4.2 直接命令

以下环境变量对每个进程生效，未写入系统或用户持久配置。`<run>` 指 `target-round14/E/run-001` 的绝对路径。

```powershell
$run = (Resolve-Path 'target-round14\E\run-001').Path
$env:PYTHONDONTWRITEBYTECODE = '1'
$env:PYTHONUTF8 = '1'
$env:HOLOGRAPH_HOME = "$run\source\holograph"
$env:FN_TEXBIN = "$run\tex\TinyTeX\bin\windows"
$env:TEXMFHOME = "$run\tex\texhome"
$env:TEXMFCONFIG = "$run\tex\texmf-config"
$env:TEXMFVAR = "$run\tex\texmf-var"
$env:TEXMFCACHE = "$run\tex\texmf-cache"
$env:TEMP = "$run\tmp\holo-temp"
$env:TMP = "$run\tmp\holo-temp"
$env:MPLCONFIGDIR = "$run\tmp\holo-mpl"
$env:XDG_CACHE_HOME = "$run\tmp\xdg-cache"
$env:XDG_CONFIG_HOME = "$run\tmp\xdg-config"
$env:XDG_DATA_HOME = "$run\tmp\xdg-data"
Push-Location "$run\source\holograph"
& "$run\venv\Scripts\python.exe" -m holograph render `
  (Resolve-Path 'tools\p0\holograph-r14\inputs\R14-Main.md').Path `
  --hand preset:neat --paper ruled_cream --look pdf `
  --out "$run\outputs\holograph-r14\r14-main" --seed 20261231
Pop-Location
```

作者 quickstart 的等价命令（本线已运行，输出保留）：

```powershell
& "$run\venv\Scripts\python.exe" -m holograph render tests/courses/prob_zh.md `
  --hand preset:neat --look pdf photo --out "$run\outputs\holograph-quickstart\prob" --seed 20261231
```

### 4.3 上游测试

在相同的 TeX/HOLOGRAPH/TEMP/MPL/XDG 环境下，于 `source/holograph` 执行：

```powershell
& "$run\venv\Scripts\python.exe" -m pytest -q -p no:cacheprovider `
  tests/test_paths.py tests/test_layout.py tests/test_render.py
```

本线结果：**19 passed in 29.32s**，exit 0；日志 `logs/pytest-upstream.log`。其中一条端到端测试用 `prob_zh.md` 生成 `ipad/pdf/photo/scan/scanapp` 五种输出并断言大小。stderr 仅上游 `p6/texmath.py` 的两条 Python 无效转义序列警告，不是 TeX 失败。

## 5. 本机结果与耗时

测量由只读复用的 `tools/p0/handwriting-r12/Measure-Process.py` 包装；单次运行，不代表吞吐基准。机器为 Windows、Intel Core Ultra 7 155H、31.5 GiB 内存；未启用 torch/CUDA。

| 样张 | 输入 | look | 页 | wall s | peak RSS MiB | PDF 字节 | 日志 |
|---|---|---|---:|---:|---:|---:|---|
| 冒烟 | `smoke.md` | pdf | 1 | 11.587 | 457.5 | 41,441 | `logs/holograph-smoke.json` |
| 官方 `prob_zh` | 上游样例 | pdf | 1 | 6.351 | 629.8 | 133,234 | `logs/holograph-prob-zh.json` |
| R14 主混排 | `R14-Main.md` | pdf | 1 | 6.746 | 589.7 | 80,838 | `logs/holograph-r14-main.json` |
| 统一九式 | `R14-Unified9.md` | pdf | 1 | 5.704 | 556.2 | 35,205 | `logs/holograph-r14-unified9.json` |
| 压力四式 | `R14-Stress4.md` | pdf | 1 | 2.153 | 376.7 | 19,643 | `logs/holograph-r14-stress4.json` |
| 作者 quickstart | 上游 `prob_zh.md` | pdf+photo | 1 | 14.660 | 1719.3 | 133,234 + 396,530（JPG） | `logs/holograph-quickstart.json` |

目检：主样五行中文与五式、统一九式的嵌套分数/积分/矩阵/分段式、压力四式均渲染为同一预设手写风格；`pmatrix` 括号、`cases` 花括号/条件、根号内分数、上下标与负号均可见。公式字号偏小、版面集中在页面上部，适合放大查看；不替用户作审美或可读性偏好结论。

## 6. 失败样本：TeX Live 2026 缺 Fandol，且失败会写入缓存

1. 官方 TinyTeX 安装后，`kpsewhich FandolSong-Regular.otf` 缺失；`tlmgr info fandol` 报 `cannot find package fandol`；tlmgr 日志 `logs/tlmgr-dryrun3.log`、`logs/tlmgr-dryrun2.log` 可查。随后才从 CTAN obsolete 取回并装上（未改 Holograph 源码）。
2. 受控复现：把 `TEXMFHOME` 指向本运行内的空目录，用一条未缓存的公式运行 `Failure-NewFormula.md`。退出码仍为 **0**，但 stdout 出现 `TeX could not set a formula, using mathtext:` 与 `Package fontspec Error ... The font "FandolSong-Regular" cannot be found`；公式呈印刷回退观感。
3. 更严重的是 `p6/texmath.py:545-632` 会把 `{"error": ...}` 也存入 `data/p6/texmath_cache.pkl`。恢复正确 `TEXMFHOME` 后直接重跑，仍命中失败缓存并再次回退（`logs/holograph-afterfix-rerun.out`）。
4. 删除本运行源码克隆里的该缓存后重跑成功（`logs/holograph-failure-clean-rerun.out`，PDF 52,974 字节）。**该缓存是上游的失败缓存缺陷，不是公式质量差异。**
5. 复现此样本前应先把 `source/holograph/data/p6/texmath_cache.pkl` 移开并选用未出现过的公式，否则复现会被已成功的缓存遮住；不要在真实用户目录运行本文的失败实验。证据在 `logs/holograph-failure-no-fandol.*`、`logs/holograph-afterfix-rerun.*`、`logs/holograph-failure-clean-rerun.*` 与 `outputs/holograph-failure-no-fandol/`。

## 7. 与 R13 的边界

- R14 只授权 E 使用 Holograph 和官方预设/依赖；R13 的 PenGPT × Md2Handwriting 样张只读引用，**未在本轮重跑**，也未写入 R13 目录。
- R13 混排基线第 3 行是旧文案“位移回到原值时速度最大”，且公式穿插顺序与 R14 `FIXTURE.md` 不同；R14 主样是“经过平衡位置时速率最大”。两者不是同输入、同尺度的严格基准比较，只用来说明路线差异与固定交付证据。
- R13 的 `md2-matrix.png` 缺矩阵括号；`hfmath-failure-ge-command.svg`、`hfmath-failure-max-command.svg` 记录 R13 的 `\ge`/`\max` 失败。R14 Holograph 的九式样张均通过 TeX 排版路径生成；这些对照不代表对 R13 其余能力的重新评价。

## 8. 限制与未验

- 仅跑固定输入、官方 `prob_zh`、冒烟与上游 19 项测试；未逐一覆盖上游 20 份课程作业、多页、全部 15 套预设/纸张、自建字迹、TikZ/pgfplots/circuitikz/tikz-cd/chemfig、`\ce{}`、`siunitx`/`physics` 宏的实际样例。相应宏包已装载到固定 PREAMBLE 能通过的程度，不等于这些特性已全验。
- 未下载模型包、未装 torch、未运行任何 GPU 推理、未训练、未上传、未付费。
- 作者 `docs/assets` 是上游原例；本机没有声称与其逐像素相同。`scan/scanapp` 只由上游测试检查了生成与大小，未目检。
- Fandol 来自 CTAN 已弃用目录，后续 TeX Live 版本可能继续变化；Holograph 固定 PREAMBLE 不改为本线授权，若上游后续修复应重新固定提交再验。
- Windows 便携环境包含：`target-round14/E/run-001` 总约 1.97 GB 磁盘（其中下载存储 418.7 MB、TinyTeX 639.8 MB、官方数据 390.5 MB、venv 436.5 MB；下载与解压副本重复计磁盘，不重复计入下载预算）。

## 9. 范围事件（必须披露）

2026-12-31 18:27:34，在 PowerShell 中误用了只读自动变量 `$home`（本意是 `$texhome`），导致后续 `New-Item/Copy-Item/mktexlsr` 指向用户主目录：在该处创建了 `fonts/opentype/public/fandol`（8 个 Fandol 文件）并被 `mktexlsr` 生成了 `ls-R`（最终 37,947,133 字节，内容为文件名索引）。发现后立即终止后台命令，按创建时间确认并在约 18:30 精确删除了该字体目录树、`ls-R` 及其空父目录；**未读取、未保留、未分析 `ls-R` 内容**，但该索引确实曾枚举用户主目录下的文件名，这是不可撤销的暴露面。错误字体已清理，正确的 Fandol 只安装到本运行 `tex/texhome`。A 在 `docs/agents/round14/README.md` 已记录目录隔离验收 FAIL；本线最终状态因此为 **PARTIAL**，技术交付完成不等于过程合规。脱敏记录见[事件记录](../../../target-round14/E/run-001/logs/scope-incident-20261231.md)。
