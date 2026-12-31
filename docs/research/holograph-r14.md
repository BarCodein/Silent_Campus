# Holograph 技术核查与本机复现（第十四轮 E）

- 线：DPSK E（QuietCampus 第十四轮）
- 日期：2026-12-31
- 基线／提交：`BASE=HEAD=134e9c6f30f570cb7bbbf291ae1e0ef3606106d7`；Holograph 固定提交 `7fbcc3b5f348efe24975d41db6e64ebba867b465`
- **整线状态：PARTIAL**。技术交付完成；目录隔离验收因本线失误判 **FAIL**，详见本文第 9 节及[事件记录](../../target-round14/E/run-001/logs/scope-incident-20261231.md)。此结论不把清理当作未发生。
- 工具入口：[复现说明](../../tools/p0/holograph-r14/README.md) · [安全包装脚本](../../tools/p0/holograph-r14/render.ps1) · [离线报告](../../target-round14/E/run-001/report/index.html) · [预算账本](../../target-round14/E/run-001/BUDGET.md)

## 0. 结论摘要

| 验收内容 | 结果 | 关键证据 |
|---|---|---|
| 来源、版本、机制、依赖与许可核对 | **PASS** | 固定提交、源码、`pyproject.toml`、`NOTICE.md`、`DATA_LICENSE.md`、官方 release |
| 作者有明确输入的样例在本机运行 | **PASS** | `prob_zh.md` 的 `pdf` 与 README quickstart `pdf photo` 均生成；`19 passed` 的端到端测试覆盖五种 look |
| R14 中文主混排 | **PASS** | 五行中文与五式同页，输入 SHA-256 与 `FIXTURE.md` 核对 |
| 统一九式与压力四式 | **PASS** | 九条全部生成为同一预设手写风格，压力页四条单列 |
| 失败样本与限制 | **PASS（已记录）** | TeX Live 2026 缺 Fandol 的受控复现；退出码 0 的静默降级与失败缓存 |
| 上游测试 | **PASS** | `tests/test_paths.py`、`tests/test_layout.py`、`tests/test_render.py`：19 passed / 29.32 s |
| 资源与新增下载账本 | **PASS** | 新增下载 586,879,225 字节 / 上限 2,000,000,000；逐项来源、SHA-256、耗时与峰值内存 |
| 目录与写入隔离 | **FAIL** | 18:27 误用 `$home` 触发用户主目录误写；已终止、清理并披露，不能抵消 |
| 审美、个人可读性偏好 | 留用户 | 本线只给可放大样张和客观结构检查，不替用户作偏好结论 |

**整线：PARTIAL（技术复现可用并完成；过程隔离失败）。**

## 1. 来源、版本与许可

- 上游：<https://github.com/Feynman724/holograph>，本线浅克隆到 `target-round14/E/run-001/source/holograph`，HEAD `7fbcc3b5f348efe24975d41db6e64ebba867b465`；收尾时对远端 `git ls-remote` 核对仍为该提交。tag `v0.1.0` 与 `data-v1` 指向 `25e4abe249b557aea917cf7cdffbfddc50edff65`，`pyproject.toml` 声明版本 0.1.0。
- 官方预设数据 release `data-v1`：`holograph-data-v1.tar.gz` 为 211,434,659 字节，SHA-256 `B63A42D38B47E676635211ED063228839708FC8B8C8B85EF3C1D7DBFBA052AAC`，与发布 `SHA256SUMS` 一致；由官方 CLI 安装到 `source/holograph/data/`。成功识别 15 套预设（neat、cursive、hurried、round、tall、wide 等）与符号数据。没有下载 119,840,153 字节的 `holograph-models-v1.tar.gz`，预设渲染不需要它。
- 许可分层：
  - Holograph 代码：MIT。
  - 官方预设／符号数据及 `docs/assets/`：CC BY-NC-SA 4.0。`DATA_LICENSE.md` 明确说明用这些手写预设生成的页面属于数据包的改编，沿用 CC BY-NC-SA 4.0；本机样张同样受该限制，仅作非商业研究。
  - PyMuPDF：AGPL-3.0 或 Artifex 商业许可。`pypandoc_binary` 包装为 MIT，内含 pandoc 为 GPL-2.0-or-later。OpenCV 为 Apache-2.0，其余 Python 依赖见固定版本的 `NOTICE.md`。
  - 新补的 Fandol 字体包 README 标 GPL + GPL font exception，包内 `COPYING` 为 GPLv3。
- 本轮只做本机非商业研究，未上传、未分发组合、未改正式渲染器；上述依赖许可是否能用于未来对外产品，需要另行法律与架构判断，本线不给出“可商用”结论。

## 2. 机制核查：哪些是模型，哪些不是

上游 README 与代码一致地表明：

1. **读取与排版前段**：pandoc 读 Markdown／LaTeX；`p6/texmath.py:42-62` 的固定 PREAMBLE 加载 `amsmath, mathtools, xcolor, mhchem, siunitx, physics, unicode-math, xeCJK`，固定数学字体 `STIXTwoMath-Regular.otf`、主字体 `STIXTwoText-*`、中文主字体 `FandolSong-Regular.otf`。每个公式或文本公式片段由 XeLaTeX 排版为小页。
2. **框读取**：`p6/texmath.py:567-622` 用 PyMuPDF 打开 XeLaTeX 输出，读取每个 glyph 的框、宽高深和 rule（分数线、根号线等）。
3. **手写化**：字体 glyph 只是几何框；写手按框取对应的笔迹轨迹，再按版面位置缩放、变化、连线或扰动。上游 README 第 61 行之后说明“公式由 XeLaTeX 排版，手写替换每个 glyph 并保留 TeX 位置”。
4. **预设数据来源**：`data/p3/preset_*/gen.pkl` 是汉字、字母、数字的笔划轨迹，由 SDT 在 CASIA-OLHWDB 上训练、多稿生成后筛选；`data/p1/mw_symbols*.pkl`、`data/p7/mw_symbols_clean.pkl` 是 MathWriting 数学符号轨迹的选区、去杂划与尺度归一化。`kit.pkl`、数值化 `calib.json`、`targets.json` 服务于选区和页面风格。
5. **运行时算力结论**：`pyproject.toml:22-39` 把默认渲染依赖与 `[gpu]` 分开，注明 preset 为 CPU only、no torch。本机实际运行没有安装 torch，也没有加载 SDT 权重或 GPU 推理；预设渲染是**查表、选区、绘制、扰动与排版**。生成新字、构建自建字迹才需要 GPU 与模型包。这修正了“Holograph 每次出图都在跑神经模型”的可能误解。
6. **排版回退**：`p1/formula.py:127-143` 在 `ENGINE="tex"` 下先走 XeLaTeX，遇到 `TexError` 会打印警告并改用 matplotlib 的 mathtext（支持不了 `align/cases/arrays` 等全部结构）；两者都不行时甚至省略公式。退出码不因此改变。本线的受控失败样本验证了这个行为，见第 5 节。

## 3. 便携环境与最小依赖

全部新增安装在 `target-round14/E/run-001/` 内，未执行系统安装、注册表、持久 PATH 或系统字体写入：

| 组件 | 版本／来源 | 实际新增下载（字节） |
|---|---|---:|
| Holograph 源码浅克隆 | HEAD `7fbcc3b5…` | 4,261,137（`.pack/.idx/.rev` 保守计） |
| Python 运行包 | opencv-python-headless 5.1.0.95、PyMuPDF 1.24.14、pypandoc_binary 1.17 | 104,938,769 |
| Python 测试工具 | pytest 9.2.0 及 pluggy、colorama、iniconfig、packaging、pygments | 1,867,890 |
| TeX 发行版 | TinyTeX-1 Windows v2026.12.04，官方自解压包 | 73,775,585 |
| TeX 镜像包 | `mathtools mhchem siunitx physics xecjk stix2-otf`，实际 55 个容器 | 123,924,088 |
| TeX 仓库元数据／tlmgr 自更新／重试 | tlnet.yihui.org | 40,000,000（保守额度，未逐字节计量） |
| Fandol 字体包 | CTAN obsolete `fandol.zip` | 26,676,913 |
| 官方预设数据 | release `data-v1` tgz + `SHA256SUMS` | 211,434,843 |
| **合计** | 16 条账本记录 | **586,879,225 / 2,000,000,000** |

Python 3.13.5 新 venv 通过 `.pth` 只读复用 `target-round12/E/venv` 的 numpy 2.5.5、scipy 1.18.1、Pillow 13.0.0、matplotlib 3.11.2、fontTools 4.69.1、tqdm 4.70.2；没有写入旧 venv。所有新 wheel 与下载都保存在本运行 `downloads/`，可复核日志在 `logs/pip-*.log`、`logs/tinytex-*.log`、`logs/fandol-download.log`、`logs/holograph-data-download.log`、`logs/tlmgr-*.log`。详细来源、URL、SHA-256、版本与保存路径见 [ledger.json](../../target-round14/E/run-001/downloads/ledger.json)。

### 3.1 TeX Live 2026 兼容发现

上游 README 要求本机装 XeLaTeX，但没有为“TeX Live 2026 已移除 `fandol`”做兼容：

- TinyTeX-1 v2026.12.04 初始有 amsmath、xcolor、unicode-math、fontspec，但没有 mathtools、mhchem、siunitx、physics、xeCJK、STIX 和 Fandol。
- tlmgr 安装前六个宏包时拉入 55 个容器（中文依赖如 arphic、yinshui、wadalab 等），全部只写入本运行 TinyTeX；安装后 `kpsewhich` 对 Fandol 仍为 `MISSING`，`tlmgr info fandol` 显示仓库无此包。
- 从 CTAN 已弃用目录取得 Fandol v0.4（README CHANGELOG 注明 2026-11-21 标为 obsolete，移至 CTAN obsolete），把六个 OTF 与许可文件安装到 `tex/texhome/fonts/opentype/public/fandol/`，只对 `tex/texhome` 运行 `mktexlsr`；之后 `kpsewhich` 才找到全部所需文件。
- 未修改 Holograph 固定 PREAMBLE；修复是通过提供其硬编码字体，兼容层留在环境。该修复路径可复现，但依赖一个已弃用字体包，未来 TeX Live 再变化可能再次失效。

## 4. 本机结果

### 4.1 运行矩阵

Windows、Intel Core Ultra 7 155H（16 核 22 线程）、31.5 GiB 内存。单次运行由只读旧工具 `Measure-Process.py` 计量，非吞吐基准。

| 样张 | 输入 | look | 页 | wall s | peak RSS MiB | PDF 字节 |
|---|---|---|---:|---:|---:|---:|
| 最短冒烟 | `smoke.md`：x(t)、pmatrix、cases | pdf | 1 | 11.587 | 457.5 | 41,441 |
| 官方概率论 | `tests/courses/prob_zh.md` | pdf | 1 | 6.351 | 629.8 | 133,234 |
| R14 中文主混排 | `R14-Main.md` | pdf | 1 | 6.746 | 589.7 | 80,838 |
| 统一九式 | `R14-Unified9.md` | pdf | 1 | 5.704 | 556.2 | 35,205 |
| 压力四式 | `R14-Stress4.md` | pdf | 1 | 2.153 | 376.7 | 19,643 |
| README quickstart | 官方 `prob_zh.md` | pdf + photo | 1 | 14.660 | 1719.3 | 133,234 + 396,530（JPG） |

PDF 为 A4（595.276 × 841.890 pt），用 PyMuPDF 以 2.5×／3× 栅格化后目检；`pdf` 路径与 `photo` 路径均生成。照片模式在官方样例上显著抬高内存峰值（约 1.68 GiB）并增加扰动／纸张合成耗时。首跑冒烟比后续同内容重跑慢，包含初始模块加载与首次 TeX 编译。

### 4.2 作者原例与本机复现的区分

- 上游 `docs/assets/` 的 `samples.jpg`、`hands.jpg`、`writing.gif`、`looks.gif`、`comparison.png` 是**作者原例**，在离线报告中单列为“上游作者示例，不是本机输出”，未加工成看似本机结果的图。
- 本机运行了 README 第 42 行的明确输入 `tests/courses/prob_zh.md`（`--hand preset:neat --look pdf photo`），生成 `outputs/holograph-quickstart/prob.pdf` 与 `prob_1_photo.jpg`。概率论头题、分段密度求期望、方差证明与表格都转为手写，照片样式带纸张、阴影与折痕合成。另一份 `--look pdf` 单独输出保存在 `outputs/holograph-prob-zh/`。
- 未声称与作者展示图逐像素相同：作者图是多套 hand/paper/look 拼图，且未固定同一 seed；本线的可复现对象是固定提交、固定输入、固定 seed `20261231` 的本机产物。

### 4.3 R14 主混排

按 `FIXTURE.md` 的固定顺序：五行中文不变，先三行，后接前四式（x-of-t、v-max、amplitude、acceleration），第四行后放周期式，最后一行收尾。当前 `R14-Main.md` 严格如此；统一九式的前五式与 `tools/p0/formula-r13/inputs/unified-formulas.json` 逐条相同。

本机 `r14-main.pdf` 一页，`preset:neat`、`ruled_cream`、seed 20261231。目检可见：

- 五行中文与五式均为同一预设手写墨迹风格；字词与公式基线随纸面横线排布。
- 负号、小数点、上下标（如 `v_{\mathrm{max}}`、`\omega^2`）、根号内分数、`A=0.08\,\mathrm{m}` 的单位都显示在正确结构位置；`x(t)=A\cos(\omega t+\varphi)` 的括号与相位完整。
- 公式字号相对横线行高偏小；页面有效内容集中在上部，纸面留白多。这是可读性评估的客观起点，不替用户作“是否喜欢”的判断。

### 4.4 统一九式与压力四式

`r14-unified9.pdf` 一页九条全部出现，TeX 排版结构保留：

- 前五式与主样一致；
- 嵌套分数 `\frac{1}{1+\frac{1}{x}}=\frac{x}{x+1}`：内外分数线分层，未塌成平面文本；
- 定积分 `\int_0^T v(t)\,\mathrm{d}t=\Delta x`：上下限、微分与 Δx 可见；
- `pmatrix`：左右大括号存在，四个单元格排布正确；
- `cases`：左花括号、两行两条件、`\ge` 与 `<` 正确。

`r14-stress4.pdf` 是后四式单独一页，四条全部生成，说明成功不依赖前五式同页出现。所有这些均由 TeX 排版路径成功后的 glyp 框手写化而来，不是第 5 节的 mathtext 回退。

## 5. 失败样本与鲁棒性发现

### 5.1 真实环境触发

初始 TinyTeX 环境缺少 Fandol 时，`kpsewhich` 明确为 `MISSING`，`tlmgr info fandol` 报 `cannot find package fandol`；这正是上游固定 PREAMBLE 在 TeX Live 2026 的兼容缺口。安装 Fandol 后固定输入正常。此阶段保留了 tlmgr 干跑／安装日志与 kpsewhich 结果，但没有把“未装字体的环境”直接当作最终产物。

### 5.2 受控复现与静默降级

为区分“环境缺字体”和“公式本身质量”，把 `TEXMFHOME` 指向本运行内空目录，用此前未渲染的 `Failure-NewFormula.md`（含一条新公式）运行。结果：

- 退出码 **0**，仍生成 1 页 PDF；终端 stdout 多次打印 `TeX error: ... The font "FandolSong-Regular" cannot be found`，并打印 `TeX could not set a formula, using mathtext`。
- 目检该页：中文正文仍为手写风格，但公式部分明显变为印刷观感，与随后修复字体后的同一输入样张不同。该 PDF 不是正常手写公式结果。

### 5.3 失败缓存放大问题

恢复正确 `TEXMFHOME` 后直接重跑同一输入，仍回退；原因是 `p6/texmath.py:624-632` 把 `_compile` 返回的 `{"error": ...}` 结果也写入 `data/p6/texmath_cache.pkl`，下一次 `entry()` 直接命中，不再调用 TeX。删除本运行克隆内的该缓存文件后，再以正确 `TEXMFHOME` 运行，退出码 0 且公式恢复手写（用 4.5 s），PDF 与故障样本不同，见 `outputs/holograph-failure-no-fandol/Failure-NewFormula-clean.pdf`。

**影响：** 缺依赖时 Holograph 不是硬失败而是可观测性较弱的降级；用户若只看退出码和“完成”字样可能误以为公式仍是正常手写。失败缓存还可能使修复环境后的重试继续失败，直到清缓存。该行为属于上游鲁棒性风险，本线未改上游代码，只固定提交并记录。

证据：`logs/holograph-failure-no-fandol.*`、`logs/holograph-afterfix-rerun.*`、`logs/holograph-failure-clean-rerun.*`、`outputs/holograph-failure-no-fandol/`，报告中有同尺寸的并排放大图。注意：本运行缓存现在已是成功状态；若要再次复现，应先移开 `data/p6/texmath_cache.pkl` 并使用未出现过的新公式，且只在 R14 目录内操作。

## 6. 与 R13 PenGPT × Md2Handwriting 的边界对照

- R14 README 只给 C、D 复用 PenGPT／Md2Handwriting 的授权，E 只获准 Holograph。本线**没有**在本轮运行 PenGPT 或 Md2Handwriting，没有修改或覆盖 R13 产物；R13 图片只读复制到 R14 报告资产并标注来源。
- R13 旧混合页 `mixed-pengpt.png`：第 3 行为“位移回到原值时速度最大”，且公式穿插顺序与 R14 的 `FIXTURE.md` 不同。R14 修正文案为“经过平衡位置时速率最大”。因此两者只能做**路线与现象**对照，不能当同输入同尺度的严格 A/B。
- R13 统一稿 `local-md2-unified-page.png` 九式均出现，但 `md2-matrix.png` 的矩阵没有括号；`hfmath-failure-ge-command.svg`、`hfmath-failure-max-command.svg` 显示 R13 的 `\ge`/`\max` 曾被画成笔画或失败。Holograph 本轮九式的矩阵括号、cases 与 `\ge` 均由 TeX 排版结构保留，是相较 R13 固定失败样本的直接改进证据。PenGPT 的中文笔迹在 R13 基线中粗细变化更强、纸面更干净；Holograph `ruled_cream` 有横线且公式更小。哪种更适合本人由用户看样张决定。
- 未重新评价 R13 的全部公式覆盖或 PenGPT 吞吐；本线 M12 的吞吐与缓存由 D 线负责，不与本报告混同。

## 7. 资源、字节与磁盘

- 新增下载计入 586,879,225 字节，剩余约 1.413 GB；账本未计入本机复用的 R12 venv 包、R13 只读资料，也未把解压后磁盘体积重复算成下载。
- 本运行目录最终约 1.97 GB：下载存储 418.7 MB、TinyTeX 639.8 MB、官方预设数据 390.5 MB、venv 436.5 MB，另有源码、输出约数 MB。下载包与解压树同时保留，故磁盘大于新增下载。
- 单次渲染的峰值 RSS 457.5–629.8 MiB（pdf）与 1719.3 MiB（photo）；无 GPU 占用或显存推理。上游官方测试套件 29.32 秒完成（含五次 look 端到端），不是按 D 线的吞吐口径，不能换算为字／秒。
- 运行时除 `HOLOGRAPH_HOME`、TeX、Python 临时缓存与显式 `--out` 外无网络请求；`holograph download` 只在实验前拉取官方数据，已单独记账。渲染命令未启用 TeX shell escape。

## 8. 未验与限制

1. 只验证了固定合成输入、官方 `prob_zh`、冒烟与上游列出的测试；未逐一跑完 20 份课程作业、多页、全部 15 套预设与全部纸张，也未做不同 seed 的稳定性统计。
2. 未测 TikZ/pgfplots/circuitikz/tikz-cd/chemfig、`\ce{}` 化学、siunitx/physics 宏或图片嵌入的端到端样例；这些需要上游图库和额外宏包，超出本轮最小路径。已安装 PREAMBLE 所需包不代表这些特性已验证。
3. 未构建自建字迹、未下载模型、未跑 GPU；关于模型的部分只有源码与官方数据的静态核对，不是本机推理实测。
4. `scan`、`scanapp` 由上游测试断言产物存在且大于 10 KB，本线未逐张目检；本线目检的是 pdf 与 photo。
5. 仅 Windows 11 环境；路径、字体缓存与 TinyTeX 行为在其他系统不同。Fandol 已弃用，未来 TeX Live 兼容性未知。
6. 可读性、像不像个人字迹、是否可用于真实作业提交等，留用户亲自看图判断；平台规则、学术诚信和授权问题是本技术复现之外的要求。

## 9. 范围事件、清理与状态

**2026-12-31 18:27:34**，在一条用于安装 Fandol 的 PowerShell 命令中误用了只读自动变量 `$home`（本意 `$texhome`）。路径变量未按预期生效，后续 `New-Item/Copy-Item/mktexlsr` 作用于用户主目录，创建了：

- 一个 `fonts/opentype/public/fandol` 字体目录，含 8 个复制的 Fandol 文件；
- 一个 `ls-R` 文件（最终 37,947,133 字节），由 `mktexlsr` 生成，内容是对用户目录树文件名索引。

发现命令异常后立即终止后台作业，按创建时间核对，并精确删除了字体目录、`ls-R` 和随之创建的空父目录；已验证相关路径不存在。**没有读取、保留或分析 `ls-R` 的内容**，也未查看用户其他文件内容；但必须承认该索引曾枚举主目录下的文件名，这构成不可撤销的暴露面，且误写超出了本轮允许目录。随后正确的 Fandol 安装只在本运行 `tex/texhome` 完成并验证。脱敏记录见 [scope-incident-20261231.md](../../target-round14/E/run-001/logs/scope-incident-20261231.md)。

A 在本轮 [README](../agents/round14/README.md) 已登记：原操作目录隔离验收 **FAIL**，不能用清理代替；后续只处理实验目录合成输入与交付资料，遵守脱敏。本线接受该结论：**技术复现和交付为 PASS，但隔离项 FAIL，所以整线 PARTIAL，不是 READY**。

## 10. 复现入口与交付物

- [tools/p0/holograph-r14/README.md](../../tools/p0/holograph-r14/README.md)：固定版本、字节预算、命令、环境变量、输入 SHA-256、测试与限制。
- [render.ps1](../../tools/p0/holograph-r14/render.ps1)：带路径边界检查的复现包装；已验证越界输入在创建目录前被拒绝。日志 [guarded-wrapper-check.txt](../../target-round14/E/run-001/logs/guarded-wrapper-check.txt)。
- [离线 HTML 报告](../../target-round14/E/run-001/report/index.html)：所有图片在 `report/assets/`，相对路径，无外链依赖，可放大查看。
- [本线 REPORT](../agents/round14/agent-e/REPORT.md)：状态、起止时间、验收逐项、资源释放和范围事件。
- [预算账本](../../target-round14/E/run-001/BUDGET.md) 与 [ledger.json](../../target-round14/E/run-001/downloads/ledger.json)：上限、计划与实际、16 条明细。
