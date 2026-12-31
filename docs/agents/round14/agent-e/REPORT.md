# DPSK E · 第十四轮交付

- STARTED　2026-12-31 18:17:53 +08:00；BASE=HEAD=`134e9c6f30f570cb7bbbf291ae1e0ef3606106d7`；独立入口 `STATE=RUNNING`，用户已批准本轮开发。
- 范围：E 线 Holograph 技术核查与本机复现。先审来源、许可、依赖与默认下载/外发行为；在忽略目录 `target-round14/E/新运行号/` 中做独立便携环境，优先最小可运行路径。新增下载总预算上限 2,000,000,000 字节（含源码、工具链、数据、失败重试和自动拉取），先预算再下载并全程记账。仅用公开材料、合成本线与可公开复现的官方示例；不训练、不上传、不付费、不系统安装、不改持久环境或注册表、不改正式渲染器/POM/公共接口，不读私人资料/平台账号/真实作业/其他线工作区，不派下级任务，不改 Git 索引/分支/提交/推送。
- ENDED　2026-12-31 18:46:00 +08:00（本线净执行约 28 分钟；用户离线期间持续做备用与收尾，无等待用户时间，未询问或扩大授权）。
- **最终状态：PARTIAL。** 技术交付完成；目录与写入隔离项 **FAIL**（A 已在 `docs/agents/round14/README.md` 记录，不能以清理代替）。技术通过不等于过程合规，本报告不写成 READY。

## 1. 最终结论

Holograph 固定提交 `7fbcc3b5f348efe24975d41db6e64ebba867b465` 在独立便携环境、官方预设与固定输入上已实际跑通：官方 README 明确输入的 `prob_zh.md`、R14 中文主混排、统一九式、压力四式与最短冒烟均生成一页 PDF，官方上游测试 **19 passed in 29.32s**。预设渲染是 TeX 排版、glyph 框读取与预生成轨迹查表/绘制，运行时不需要 PyTorch 或 GPU 推理。

技术复现可用，但过程隔离失败：18:27 一次 PowerShell `$home` 自动变量误用把字体安装与 `mktexlsr` 指向用户主目录，造成目录外写入与文件名索引。已终止、精确清理并披露，但 A 已判该验收项 FAIL，故整线 **PARTIAL**。

## 2. 验收逐项

| 项 | 结果 | 证据/说明 |
|---|---|---|
| 来源、版本、机制、依赖、许可 | PASS | 固定 HEAD；`pyproject.toml:22-39` 区分 CPU preset 与 `[gpu]`；MIT 代码、数据/图片 CC BY-NC-SA 4.0、PyMuPDF AGPL-3.0、pandoc GPL、OpenCV Apache-2.0；记录在工具 README 与研究稿 |
| 作者示例核对与本机运行 | PASS | 作者 `docs/assets` 原例只作展示并在报告显著标“作者原例，非本机”；本机运行 `tests/courses/prob_zh.md`，输出 PDF 与 README quickstart 的 `pdf photo` |
| R14 中文主混排 | PASS | 五行中文按 FIXTURE，前三行后四式、第四行后周期式、末行收尾；一页 PDF，6.746 s / 589.7 MiB |
| 统一九式与压力四式 | PASS | 九式全部生成（含 pmatrix 括号、cases、嵌套分数、定积分）；后四式另页全部生成 |
| 上游测试 | PASS | `tests/test_paths.py tests/test_layout.py tests/test_render.py`：19 passed / 29.32 s；端到端用例生成 ipad/pdf/photo/scan/scanapp 五种输出 |
| 失败样本、限制与鲁棒性 | PASS（已记录） | TeX Live 2026 缺 Fandol 的受控样本：退出码 0 却静默回退 mathtext；失败条目被持久缓存，恢复字体后仍回退，清缓存才恢复 |
| 依赖体积、耗时、预算与字节账单 | PASS | 新增下载 586,879,225 / 2,000,000,000 B，16 条明细；单页 pdf 耗时为 2.153–11.587 s（冒烟/压力等），官方 pdf+photo 为 14.660 s / 1719.3 MiB |
| 与 R13 基线的并列对照 | PASS（有边界） | R13 PenGPT×Md2 只读引用、未重跑；R13 混排页旧文案/旧穿插顺序，只作路线对照；统一九式差异与 R13 矩阵无括号、hfmath `\ge`/`\max` 失败证据并列 |
| **目录与写入隔离** | **FAIL** | 18:27 用户主目录误写与 `ls-R` 索引；已清理但不可抵消；A 已登记 FAIL |
| 审美与个人可读性 | 留用户 | 报告可放大；本线只给结构核查、耗时内存与客观观察 |

**整线：PARTIAL（技术 PASS + 目录隔离 FAIL）。**

## 3. 交付物

- 离线 HTML 报告（全部图片用相对路径，含作者原例、本机样张、失败样本、R13 对照、账本和事件披露）：[report/index.html](../../../../target-round14/E/run-001/report/index.html)
- 研究稿：[docs/research/holograph-r14.md](../../../research/holograph-r14.md)
- 工具使用、命令、输入 SHA 表与限制：[tools/p0/holograph-r14/README.md](../../../../tools/p0/holograph-r14/README.md)
- 带路径边界检查的复现脚本：[render.ps1](../../../../tools/p0/holograph-r14/render.ps1)；守卫实测日志 [guarded-wrapper-check.txt](../../../../target-round14/E/run-001/logs/guarded-wrapper-check.txt)
- 预算：[BUDGET.md](../../../../target-round14/E/run-001/BUDGET.md)、[downloads/ledger.json](../../../../target-round14/E/run-001/downloads/ledger.json)
- 固定输入：`tools/p0/holograph-r14/inputs/`（`R14-Main.md`、`R14-Unified9.md`、`R14-Stress4.md`、`R14-Chinese.txt`、`Failure-NewFormula.md`、`smoke.md`）
- 本机输出：`target-round14/E/run-001/outputs/`（`holograph-r14`、`holograph-prob-zh`、`holograph-quickstart`、`holograph-smoke`、`holograph-failure-no-fandol`），以及逐次日志 `target-round14/E/run-001/logs/`
- 证据报告资产：`target-round14/E/run-001/report/assets/`（作者原例、本机局部裁切/完整页面、失败对照、R13 只读副本）

## 4. 输入与版本摘要

- 源码固定提交 `7fbcc3b5f348efe24975d41db6e64ebba867b465`（与 R13 审阅版本相同；收尾 `git ls-remote` 一致），上游 <https://github.com/Feynman724/holograph>。
- 官方数据 release `data-v1`：`holograph-data-v1.tar.gz` 211,434,659 B，SHA-256 `B63A42D38B47E676635211ED063228839708FC8B8C8B85EF3C1D7DBFBA052AAC`，与发布 `SHA256SUMS` 一致；15 套预设。未下载 models 包（119,840,153 B）。
- 输入 SHA-256（大写十六进制）：
  - `R14-Main.md` `DC32783D62122FD726F3D399F05F08FE942203F5EA36FB1A7833F8D0EF68E7D9`
  - `R14-Unified9.md` `61ABCDFD063E3B44F867775A64A109BDF2D9300FEDA5CB9F25D4E4294CC0F44D`
  - `R14-Stress4.md` `F66D98CE1DD5BF5088DF1E7DBD5AAEEAA8487786C3AAD7736D551D66E7BDFF9D`
  - `R14-Chinese.txt` `BF7E0E41017B078DBFBD2F7EE23D684B523A534C79CD375EA36F79C09DA2E27A`
  - `Failure-NewFormula.md` `0D9A8344A4785A633AD0EF64C7CDB1A39998935A24F8966F26D02648D23C523F`
  - `smoke.md` `2CFB53381A9B60675EA278E6502870BA620270086353643D2E5522F5C0A14ACD`
  - 官方 `tests/courses/prob_zh.md` `505C53775C9AC1F1541031146055D0262A5E4E9A07F7B85635189C4D1A2F0784`
- 九式两条路线：`R14-Unified9.md` 的九条 LaTeX 与 `tools/p0/formula-r13/inputs/unified-formulas.json` 逐条相同；前五式用于主样，后四式另做压力页。

## 5. 环境、运行与失败发现

- 便携环境全部在 `target-round14/E/run-001/`：Python 3.13.5 venv（只读复用 R12 的 numpy/scipy/Pillow/matplotlib/fontTools/tqdm）；新装 opencv-python-headless 5.1.0.95、PyMuPDF 1.24.14、pypandoc_binary 1.17、pytest 9.2.0；TinyTeX-1 v2026.12.04；tlmgr 补 55 个包容器；CTAN obsolete Fandol 只安装到本运行 `tex/texhome`。未系统安装、未改 PATH/注册表/系统字体。
- 关键兼容发现：TeX Live 2026 无 `fandol` 包，而上游 `p6/texmath.py:42-62` 硬编码 `FandolSong-Regular.otf`。本线以本地 TEXMFHOME 提供字体而未改上游源码。
- 失败受控复现：空 TEXMFHOME + 未缓存公式，退出码 0、仍出 PDF，但 stdout 报 `The font "FandolSong-Regular" cannot be found` 并 `TeX could not set a formula, using mathtext`；公式呈印刷回退观感。恢复 TEXMFHOME 后仍命中失败缓存，删除 `data/p6/texmath_cache.pkl` 后获得正常手写（PDF 52,974 B）。
- 素材来源区分：作者原例为 `docs/assets/`（CC BY-NC-SA 4.0，非本机）；本机样张为固定 seed 20261231 的 PDF/photo 输出，不声称与作者展示图逐像素相同。
- 资源口径：单页 pdf 457.5–629.8 MiB、2.153–11.587 s；官方 `pdf photo` 1719.3 MiB、14.660 s；未使用 GPU/torch。运行目录约 1.97 GB（下载存储 418.7 MB、TinyTeX 639.8 MB、官方数据 390.5 MB、venv 436.5 MB，下载与解压副本并存）。

## 6. 与 R13 的边界及未验

- R14 只授权 E 使用 Holograph；**未运行 PenGPT/Md2Handwriting、未修改旧目录/旧输出**。R13 混排页是旧文案“位移回到原值时速度最大”且穿插顺序不同；R14 是“经过平衡位置时速率最大”。所以它是路线/现象对照，不是同输入严格 A/B。
- R13 统一九式旧样张作为基线并列；其矩阵样张缺括号，hfmath `\ge`/`\max` 失败 SVG 只读引用。Holograph 本轮九式的矩阵括号、cases、嵌套分数与定积分由 TeX 结构保留。
- 未验：20 份课程作业全量、多页、全部 15 套预设/纸张、多 seed、TikZ/pgfplots/circuitikz/tikz-cd/chemfig、`\ce{}`、siunitx/physics 宏、图片嵌入、自定义字迹/模型、GPU 推理、Linux/macOS。`scan`/`scanapp` 由上游测试检查生成和大小，本线未逐张目检。审美/个人可读性留给用户。
- 失败样本与 Fandol 弃用意味着未来 TeX Live 兼容性仍有不确定性；本轮结论只对固定提交与固定环境成立。

## 7. 范围事件（必须保留的披露）

2026-12-31 18:27:34，本线在安装 Fandol 的 PowerShell 命令中误用只读自动变量 `$home`（本意 `$texhome`），使 `New-Item/Copy-Item/mktexlsr` 作用于用户主目录：创建了 `fonts/opentype/public/fandol`（8 个文件）和 `ls-R`（37,947,133 B，`mktexlsr` 生成的文件名索引）。后台命令被立即终止；按创建时间核对已知路径后，约 18:30 精确删除字体目录、`ls-R` 及空父目录并验证不存在。**未读取、未保留、未分析 `ls-R` 内容**，未查看个人文件内容；但索引确实曾枚举用户主目录下文件名，该暴露面不可撤销。正确的 Fandol 随后只安装到 `target-round14/E/run-001/tex/texhome` 并验证。事故已用脱敏说明记录在 `target-round14/E/run-001/logs/scope-incident-20261231.md`，未保留原始索引或用户路径。

A 在本轮 [README](../README.md) 已登记原操作目录隔离验收 **FAIL**，不能用清理代替；本线接受并据此把整线状态定为 **PARTIAL**。已新增带边界守卫的 `render.ps1`（越界输入在创建输出目录前拒绝），后续只处理本运行合成输入与交付材料。

## 8. 收尾自检与资源释放

- `HEAD=134e9c6f30f570cb7bbbf291ae1e0ef3606106d7` 未变；`docs/agents/round14/README.md` 仍 `STATE=RUNNING`；未切换分支、未修改 Git 索引、未提交或推送。
- 本线文件仅在允许范围：`tools/p0/holograph-r14/`（README、render.ps1、6 个输入）、`docs/research/holograph-r14.md`、本报告与忽略目录 `target-round14/E/run-001/`。`git status --short` 中本线三个路径为未跟踪交付，其他线已有修改原样保留；`target-*/` 命中 `.gitignore:12`。
- 对新增文本做 UTF-8 解码、BOM、结尾换行与尾随空白检查：12 个受检文件无问题；`render.ps1` PowerShell 语法解析 0 错误；离线 HTML 的 18 张图片与所有本地链接存在，脚本 `node --check` 通过，图片可点击放大。
- 所有渲染、TeX、pip 子进程已退出；无本线后台作业或常驻服务（`job_list` 仅历史 killed 项）；Chrome 无头 QA 的个人资料、截图与滚动测试副本已从本运行 `tmp/`、`report/` 删除，报告目录只留 `index.html` 与 `assets/`。临时缓存留在本线忽略目录，未写系统缓存。
- 用户离线期间没有空等、没有询问扩权；失败/受限项已转最小独立复现或证据记录。

## 9. 用户需要知道的最终事实

1. Holograph 可以本机复现，固定输入与官方样例都已生成可打开的 PDF/图片；`19/19` 上游测试通过。
2. 预设手写是轨迹查表与绘制，不是每页运行大模型；要自建字迹才需要 GPU/模型包。
3. 上游在 TeX Live 2026 会因缺 Fandol 静默降级，且失败会污染公式缓存；本线已记录复现与恢复路径。
4. 本线发生并清理了一次用户主目录误写；目录隔离 FAIL，因此整线状态是 **PARTIAL**，不是 READY。
