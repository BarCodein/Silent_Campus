# Holograph R15 · 预设同稿筛选

**状态：READY（本机合成稿筛选）。** 本线在隔离的本轮运行目录内完成 15 套预设缩样、3 份两页整稿候选及同一复杂公式的 1×/2× 局部对照。最终选用由用户看样张决定；本线不把“15 套预设”写成“15 个模型”。

## 交付入口

- 离线画廊：[report/index.html](../../../target-round15/E/run-001/report/index.html)
- 研究稿：[docs/research/holograph-r15.md](../../../docs/research/holograph-r15.md)
- 全部 15 套的 3:4 整页：`target-round15/E/run-001/outputs/normalized/thumbs/`（PNG 1536×2048、PDF 576×768 pt）
- 缩样总览：[preset-contact-sheet.png](../../../target-round15/E/run-001/report/assets/preset-contact-sheet.png)（整页）与 [preset-detail-contact-sheet.png](../../../target-round15/E/run-001/report/assets/preset-detail-contact-sheet.png)（720×520 同窗 1:1 细节）
- 三份两页整稿候选：`target-round15/E/run-001/outputs/candidates/{neat,neat_square,upright}.pdf` 与 `*-page1.png` / `*-page2.png`
- 同公式局部：`target-round15/E/run-001/report/assets/details/`（嵌套分式、定积分、矩阵、分段函数，各有 1× 和 2×）
- 原始渲染与逐次日志：`target-round15/E/run-001/outputs/native/`、`target-round15/E/run-001/logs/renders/`
- 汇总：`results/screening.json`、`results/candidate-renders.json`、`results/candidates.json`、`results/report-assets.json`、`results/final-audit.json`

## 1. 范围与许可

- 仅 E 线、仅本机合成稿与第十四轮已批准的本地 Holograph/预设/便携依赖。
- 未下载、安装、训练、上传、打包、外部模型调用、平台访问或私人资料读取；未系统安装、未改旧环境、其他线、索引、分支或提交。
- Holograph 代码 MIT；官方预设数据、符号轨迹及由预设写出的页面为 CC BY-NC-SA 4.0，仅本机非商业研究。R14 的 C/D 参照图同样只作只读研究参照，复制到本轮 `report/assets/reference/` 并标注来源。

## 2. 隔离证明（先于任何 TeX 启动）

所有写入固定在 `target-round15/E/run-001/`（工具与报告文档除外）。`holograph_r15.py` 不提供任意运行根参数，任何路径在写入前都要通过绝对路径、根目录包含和重解析点检查。

- 写入前只读检查：`D:\codes\SilentCampus`、`target-round15` 等现有祖先路径均非重解析点；`target-round15/E/run-001` 当时不存在。
- 复制来源（R14）递归扫描无重解析点：`source/holograph`、`tex`、`venv` 文件数/字节/最新 mtime 已记录在 `isolation.json` 的 `old_tree`。
- 在本轮目录建立源码副本与整套 TeX 树副本：`TinyTeX`、`texhome`（含 Fandol）、`texmf-config`、`texmf-var`、`texmf-cache`。R14 的 `data/p6/texmath_cache.pkl` **未复制**，首次渲染前确认缺失；本轮自己的缓存只写入本轮源码副本。
- 子进程环境为最小构造：`HOME`、`USERPROFILE`、`APPDATA`、`LOCALAPPDATA`、`TEMP`、`TMP`、`TMPDIR`、`MPLCONFIGDIR`、`XDG_*`、`HOLOGRAPH_HOME`、`TEXMFHOME`、`TEXMFCONFIG`、`TEXMFVAR`、`TEXMFCACHE`、`FN_TEXBIN`、`PYTHONPYCACHEPREFIX`、`PYTHONUSERBASE` 全部指向本轮运行目录。唯一有意在运行目录之外的只读输入是 R14 venv 解释器与 `FN_PANDOC`（均只读，路径记在 `isolation.json`）。
- 执行 R14 venv Python 时始终使用 `-B` 与 `PYTHONDONTWRITEBYTECODE=1`；未写 `.pyc` 到旧 venv。
- 强制拒绝验证（`python -B ... guard-check`，日志 `logs/guard-check.json`）：从运行目录内合成的 `..` 逃逸目标被拒；输出落在错误子树被拒；所有可写环境变量均在运行根内；没有生成任何越界文件。
- 收尾 `audit`：R14 `source`、`tex`、`venv` 文件数/字节/最新 mtime 与开工快照完全一致；本轮根无重解析点；合成逃逸目标不存在。见 `results/final-audit.json`。

上轮 `$home` 误写和用户主目录索引没有以任何形式重演；本轮没有对用户目录运行 `mktexlsr`，没有触碰系统 TeX 或系统字体。边界说明：批准复用的 R14 venv 以系统 Python 为基解释器，执行它时会只读加载系统 Python 标准库；子进程设 `PYTHONNOUSERSITE=1`，不使用用户 site-packages，未写系统 Python 或用户配置。R14 venv 的 `.pth` 还只读复用 R12 的 numpy/scipy/Pillow/matplotlib/fontTools/tqdm，同样限制为不写字节码；收尾实测 R12 site-packages 自 STARTED 后修改文件为 0 个（`logs/r12-readonly-check.txt`）。

## 3. 固定稿件与输入摘要

按 `docs/agents/round15/FIXTURE.md`：

| 文件 | 内容 | 字节 | SHA-256 |
|---|---|---:|---|
| `inputs/screen-lines2-4.md` | 第 2～4 行 + 对应 4 式，用于全部 15 套缩样 | 228 | `DF7B0868D91160368E5AD3B39E4FC657A9DC2DA9BD30663A0497F6BC78171AA2` |
| `inputs/section1.md` | 第 1～5 行（第 1 行作标题）+ 前 5 式 | 316 | `6D7F8E3D5A948C3278FCCEE2CC4A5FCDC99173FA435E7D2C3486E9EC2375F231` |
| `inputs/section2.md` | 第 6～10 行（第 6 行作标题）+ 后 4 式 | 430 | `D619ACEADF31A0D208137F916693D83F6A649AF05ABC521A96411D33CD826A4B` |

- 十行中文共 79 个唯一汉字、110 个汉字字次；九式原样取自 `tools/p0/formula-r13/inputs/unified-formulas.json`。
- 插入顺序：第 2 行后 x-of-t、amplitude；第 3～5 行后依次 v-max、acceleration、period；第 7～10 行后依次 nested-fraction、definite-integral、matrix、piecewise。输入中没有写公式 ID。
- **分页实现说明：** Holograph 0.1.0 的 Markdown 路径没有强制分页语法（raw TeX page break 会被当作未写入内容）。因此将同一稿件按第 1～5 行与第 6～10 行拆为 `section1.md` / `section2.md`，各自以标题起始渲染为 1 页，再用 PyMuPDF 按顺序合成 2 页 PDF。文本、公式、顺序未改；合成后的每个物理页仍完整来自原渲染页。若将来上游支持强制分页，可直接重跑验证是否等价。
- 全部渲染固定 `--hand preset:<name>`、`--paper ruled_cream`、`--look ipad pdf`、`--seed 20261231`。

## 4. 3:4 规范化

Holograph 原生输出是 A4（300 dpi 位图约 2480×3508；PDF 595.276×841.89 pt），本轮固定比较规格是 3:4 / 1536×2048。

- 原生 PDF 保留在 `outputs/native/`，未修改。规范化只做：居中裁去 A4 上下相同的空白纸边（约 8.47 mm/边，等价于 24.094 pt），得到 210×280 mm 的 3:4 页面；放入 576×768 pt 目标页并作为矢量内容保留；最后以 192 dpi 栅格化为精确 1536×2048 PNG。
- **无横向裁切、无非等比缩放、无重排、无重绘。** 全部 15 张缩样与 6 张候选页都在 300 dpi 原生图上核对墨迹范围：最小上边余量 113.61 px（候选 120.61 px），下边余量远大于裁切边，未裁到任何墨迹。每页的 `ink_bbox_px`、`clip_pt` 与 `crop_safe` 在 `results/screening.json`、`results/candidates.json`。
- 原生 2480×3508 与 1536×2048 的差异由等比缩放和上下留白裁切实现，不能把 3:4 图误当原始 A4 尺寸。

## 5. 渲染结果

### 5.1 全部已有预设缩样（15/15）

- 数据目录 `preset_*` 且含 `gen.pkl` 的预设共 **15** 套；`screening.json` 记录 15/15 退出 0、全部 1 页。单次墙钟 **5.377–7.040 s**。
- 缩样稿 27 个唯一汉字、4 条公式。15 套日志都无 `TeX error`、无 `TeX could not set a formula, using mathtext`、无 `no handwriting for`、无 `cannot write`、无中文借用提示。完整日志 `logs/renders/screen-*.log`。
- 缩样顺序（同时在 `SCREEN_ORDER`）：`neatest, neat, neat_round, neat_slim, neat_slant, neat_square, upright, round, slanted, cursive, hurried, tall, wide, big, small`。
- 这些是 15 套**预生成手写档案**，不是 15 个神经网络模型；预设路径的 CPU 查表/绘制结论沿用第十四轮固定提交审计。

### 5.2 三份整稿候选

三份都由上述两节分别渲染后按序合成，每份 2 页；`section1` 与 `section2` 均 1 页，无续页。六次渲染均退出 0；日志无缺字、无公式回退、无缺符号。

| 预设 | 中文显示名 | 选入理由（缩样目检） | 整稿观察 |
|---|---|---|---|
| `neat` | 工整 | 保留第十四轮样张 D 基线；自然、均衡 | 两页正文/公式完整，第二页无单字换行；字重较轻，公式仍偏小 |
| `neat_square` | 工整楷正 | 字幅更大、笔力更足，楷正稳定，复杂公式更醒目 | 第二页有 2 处单字续行（“量”“值”），属正常排版换行，非缺字 |
| `upright` | 方正 | 字形挺直、结构清楚，成熟稳重 | 第二页同样有 2 处单字续行（“量”“值”），公式结构完整 |

三份的逐次渲染耗时（s）为：neat 8.486 / 9.081（s1/s2）、neat_square 6.520 / 7.156、upright 6.644 / 6.475。候选页数、源页数、裁切安全与 PNG/PDF 摘要见 `results/candidates.json`。

### 5.3 结构检查

对三份候选的第二页逐项目检（并见 2× 局部图）：

- 嵌套分式：内外分数线、分子 1、分母中的分数完整；
- 定积分：上下限 0/T、`v(t)`、`\mathrm{d}t`、`\Delta x` 完整；
- 矩阵：`pmatrix` 左右括号与 `m,0,0,M` 两行两列完整；
- 分段函数：`\begin{cases}` 的花括号、两分支、`\cos(\omega t)`、`t\ge 0` 与 `t<0` 完整；
- 所有公式均由 XeLaTeX 排版成功后进入轨迹书写路径，没有 mathtext 印刷回退。

未测试其余 12 套的十行整稿，亦未测其他 seed、其他纸张、其他 look、自建字迹、GPU、TikZ/chemfig 等；均不得据此宣称。

## 6. 复现命令（当前工作区）

脚本为 `tools/p0/holograph-r15/holograph_r15.py`。在本轮运行已经准备完成的情况下，重渲染单个对象必须用新的 `--name` 或 `--force`；脚本不会因重名而静默覆盖：

```powershell
$py = (Resolve-Path 'target-round14\E\run-001\venv\Scripts\python.exe').Path
$tool = (Resolve-Path 'tools\p0\holograph-r15\holograph_r15.py').Path

# 单次重渲染示例
& $py -B $tool render --preset neat --input section1.md --name full-neat-s1 --force
# 重做规范化缩样与联系表
& $py -B $tool normalize-thumbs
# 重做候选两节与合成
& $py -B $tool render-candidates --presets neat neat_square upright --force
& $py -B $tool compose-candidates --presets neat neat_square upright
# 重做报告资产、局部图和验证
& $py -B $tool build-assets
& $py -B $tool audit
```

全新运行从 `prepare` 开始（当前 `run-001` 已存在时它会明确拒绝覆盖，需新运行号或新检出，不能删除或覆盖旧证据）：

```powershell
& $py -B $tool prepare
& $py -B $tool guard-check
& $py -B $tool batch-thumbs
& $py -B $tool normalize-thumbs
& $py -B $tool render-candidates --presets neat neat_square upright
& $py -B $tool compose-candidates --presets neat neat_square upright
& $py -B $tool build-assets
& $py -B $tool audit
```

`prepare` 只接受固定运行根并在开工前检查 `STATE=RUNNING` 与 `HEAD=BASE`。脚本内没有 `holograph download`、pip、网络或安装命令。当前 `run-001` 的完成时间、验证结果和文件摘要见 `results/` 与 `isolation.json`。

## 7. 未验与边界

- 15 套缩样只覆盖第 2～4 行和 4 条公式；只有 `neat`、`neat_square`、`upright` 做了十行九式的完整两页。
- 没有在本轮跑上游测试套件；Holograph 提交、数据、依赖和固定环境与第十四轮相同，旧测试 `19 passed` 仅作环境已被验证的背景，不计作本轮新测试。本轮新增验证是 22 次实际渲染（1 次链路干跑 + 21 次正式取证）、15 张缩样与 6 张候选页的裁切/墨迹核对、守卫检查和旧环境只读审计。
- 未逐个验证 15 套预设对十行稿的字符库覆盖；完整稿只对 3 套实测。
- 行内换行、单字成行是手写排版自然结果，不删字掩盖；已在候选说明中写出。
- 审美与最终选用留用户；没有把本线初筛排序当成用户偏好结论。
