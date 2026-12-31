# 第十五轮 DPSK E · 交接

- STARTED　2026-12-31 19:50:06 +08:00（北京时间）；独立入口 `STATE=RUNNING`；`BASE=HEAD=783ae87cf46aec12bcc0a55fcaa6b20cf80eb366`。开工前已查 `git status --short`，保留其他线与共享工作树既有修改。
- 范围：只做 E 线 Holograph 本机预设同稿筛选。仅写本 REPORT、`tools/p0/holograph-r15/`、`docs/research/holograph-r15.md`，运行副本、临时目录、TeX 树/缓存、HOME/USERPROFILE、Python 缓存与产物全部落到 `target-round15/E/run-001/`。只读复用第十四轮已批准的 Holograph 源码/官方预设、TinyTeX/Fandol/便携 Python 依赖，仅合成稿；不下载、不安装、不训练、不上传、不打包、不调用外部模型、不访问平台或私人资料，不改旧环境、其他线、共享索引、分支或提交，不派子任务。
- 隔离前置只读核对：`D:\codes\SilentCampus` 与 `target-round15` 等现有祖先路径均非重解析点；`target-round15\E\run-001` 开工时不存在；R14 的 `source\holograph`、`venv`、`tex` 入口均非重解析点；15 套预设目录均有 `gen.pkl`。
- **ENDED　2026-12-31 20:11:00 +08:00；状态 READY（E 线本机合成稿筛选已完成）**。有效工作约 20 分钟；用户离线等待 0，未请求扩权。最终选用由用户看样张决定，本线不把 15 套预设称为 15 个模型，也不把初筛排序当用户审美结论。

## 1. 结果摘要

在独立运行目录中完成了 R15 固定合成物理稿的预设筛选：

- **15/15** 套本机预设全部可读、全部渲染成功；每套缩样 1 页，单次墙钟 5.377–7.040 s。15 套缩样日志均无缺字、中文借用、缺符号、TeX 错误或 mathtext 回退。
- 交付 **3 份两页整稿候选**（不超过三份）：`neat`（工整，上轮样张 D 基线）、`neat_square`（工整楷正）、`upright`（方正）。三份都覆盖十行中文（79 个唯一汉字、110 个字次）与统一九式；六次整稿渲染均退出 0，无缺字/借用/缺符号/回退。
- 三份每份 2 页、3:4、1536×2048 PNG，另有 576×768 pt 的 3:4 PDF；原生 A4 文件保留在 `outputs/native`。
- 生成 15 套同窗细节图与三份候选的嵌套分式、定积分、矩阵、分段函数 1×/2× 局部；矩阵括号与 cases 花括号/条件/比较符号均完整。
- 实际做了 **22 次渲染**：1 次链路干跑 `dryrun-neat` + 21 次取证渲染（15 缩样 + 6 候选页）。没有运行上游 pytest 全量，旧 19 passed 只作背景，不计作本轮新测试。
- 本轮新增下载 **0 字节**、安装 0 项；R14 source/tex/venv 收尾审计与开工快照一致。

## 2. 隔离证明与权限

- **固定根**：脚本只认 `target-round15/E/run-001/`；没有任意输出根参数。每次写批次前检查 `STATE=RUNNING` 且 `git rev-parse HEAD` 等于 BASE。
- **路径与重解析点**：开工前核对仓库及运行父路径；R14 `source`、`tex`、`venv` 递归扫描无重解析点后才复制；新运行根无重解析点。完整值在 `target-round15/E/run-001/isolation.json`。
- **工作副本**：R15 自有 `source/holograph` 与整套 TeX 副本（`TinyTeX`、`texhome`、`texmf-config`、`texmf-var`、`texmf-cache`）。**未复制** R14 `data/p6/texmath_cache.pkl`；首次渲染前确认 R15 副本无该文件，之后缓存只写本轮副本。
- **环境**：Python/TeX 子进程用显式构造的最小环境；`HOME`、`USERPROFILE`、`APPDATA`、`LOCALAPPDATA`、`TEMP/TMP/TMPDIR`、`MPLCONFIGDIR`、XDG 三项、`HOLOGRAPH_HOME`、`TEXMFHOME/TEXMFCONFIG/TEXMFVAR/TEXMFCACHE`、`FN_TEXBIN`、`PYTHONPYCACHEPREFIX`、`PYTHONUSERBASE` 全部指向本轮运行根。只读外部输入仅 R14 venv（解释器/包）与 `FN_PANDOC`。
- **无旧字节码写入**：执行旧 venv Python 一律 `-B`，并设 `PYTHONDONTWRITEBYTECODE=1`、`PYTHONNOUSERSITE=1`。
- **拒绝验证**：合成逃逸目标（在运行内的 `guard-fixture` 下构造 `..` 路径）与错误输出子树均在文件操作前被拒；所有可写环境变量均在运行根内；没有越界文件产生。见 `logs/guard-check.json`。
- **旧环境只读审计**：收尾重扫 R14 `source`（325 文件）、`tex`（23194 文件）、`venv`（1997 文件）：文件数/目录数/字节/最新 mtime 与开工快照一致；本轮根无重解析点；输入 SHA 未变。见 `results/final-audit.json`。
- **披露边界**：批准复用的 R14 venv 以系统 Python 为基解释器，执行时只读加载系统 Python 标准库；已设 `PYTHONNOUSERSITE=1`，不使用用户 site-packages，未写系统 Python 或用户配置。其 `.pth` 还只读复用 R12 的 numpy/scipy/Pillow/matplotlib/fontTools/tqdm，全程禁写字节码；收尾实测 R12 site-packages 自 STARTED 后修改文件为 0 个（`logs/r12-readonly-check.txt`）。除了这些已批准依赖与只读 `FN_PANDOC`，没有主动浏览/索引用户主目录；没有对用户目录运行 `mktexlsr`，没有触碰上轮事故路径。
- 权限消耗：仅使用 `HANDWRITING=APPROVED_LOCAL` 的本地只读复用与本轮合成稿；未消耗平台访问、取题、交卷或付费权限。

## 3. 输入、方法、规范化与已知实现边界

- 输入在 `tools/p0/holograph-r15/inputs/`：`screen-lines2-4.md`（第 2～4 行 + 四式，27 个唯一汉字）、`section1.md`（第 1～5 行 + 前五式）、`section2.md`（第 6～10 行 + 后四式）。全部按 FIXTURE 字面顺序写；九式来自统一公式 JSON，不含 ID。十行共 79 个唯一汉字、110 字次。SHA-256：缩样 `DF7B0868D91160368E5AD3B39E4FC657A9DC2DA9BD30663A0497F6BC78171AA2`；第一页源 `6D7F8E3D5A948C3278FCCEE2CC4A5FCDC99173FA435E7D2C3486E9EC2375F231`；第二页源 `D619ACEADF31A0D208137F916693D83F6A649AF05ABC521A96411D33CD826A4B`。
- **分页边界**：Holograph 0.1.0 没有强制分页的 Markdown 语法，raw TeX page break 会被当作未写入内容。因此同一稿按两节拆为两个输入文件，分别用同一预设/纸张/seed 渲染成各 1 页，再用 PyMuPDF 按序合成 2 页候选；未改文本、公式或插入顺序。这是“分别渲染后合成”，不是单次自动多页排版，已写入 README/研究稿/HTML，需作为复核点。
- **3:4 规范化**：Holograph 原生 A4（PDF 595.276×841.89 pt；ipad PNG 约 2480×3507）。本轮保留原生文件；在 PDF 上居中裁掉上下各 24.094 pt（约 8.47 mm）空白纸边，得到 210×280 mm 的 3:4 窗口，矢量放入 576×768 pt 目标页，再以 192 dpi 输出精确 1536×2048 PNG。无横向裁切、无非等比缩放、无重排。所有 21 页取证样张均以 300 dpi 墨迹框核对；缩样最小上侧余量 113.61 px、候选 120.61 px，均未裁到墨迹。每页 `ink_bbox_px`/`clip_pt`/`crop_safe` 在 `results/screening.json`、`results/candidates.json`。
- 统一：preset、`ruled_cream`、`--look ipad pdf`、`--seed 20261231`；未使用其他纸张/look/seed。

## 4. 实际结果与首个失败

- 缩样顺序：`neatest, neat, neat_round, neat_slim, neat_slant, neat_square, upright, round, slanted, cursive, hurried, tall, wide, big, small`。耗时见 `results/screening.json`，全部 15/15 退出 0、1 页、无缺字/借用/缺符号/回退。
- 入围：`neat`（保留上轮样张 D 基线；自然）、`neat_square`（工整楷正；字幅更大、笔力更足、清楚）、`upright`（方正；挺直、成熟）。`neatest` 也清楚，但因三份上限与和 neat 接近未做整稿；`hurried`/`cursive`/`tall`/`wide`/`big`/`small` 在缩样上分别偏连笔、挤、粘连、单字换行或偏小。没有对未入围者做整稿推断。
- 三份整稿渲染耗时（s1/s2）：neat 8.486/9.081；neat_square 6.520/7.156；upright 6.644/6.475。每份两页、各节 1 页；第二页 `neat_square` 与 `upright` 各有“量”“值”两处单字续行，是正常版心换行，不是缺字，未隐藏/删改。
- **首个失败**：初版包装把数据目录名 `preset_neat` 当成 CLI 名，单跑 `neat` 时脚本在创建输出目录或启动 TeX 前拒绝（`REFUSED: preset not available: neat`）。修正为 CLI 短名 `neat` 后干跑 exit 0、1 页、15.899 s。保留记录 `logs/first-failure-preset-name.txt`；没有生成越界文件。
- 复杂结构：三份第二页的嵌套分式、定积分、矩阵、分段函数均由 TeX 排版成功后进入手写轨迹路径；矩阵外括号、cases 左花括号与两条件完整。没有出现 R14 缺字体样本的 mathtext 印刷回退。全部日志搜索无缺字/借用/无笔迹/TeX error/mathtext 回退；唯一反复的 stderr 是上游 `p6/texmath.py` 两处 Python 无效转义 SyntaxWarning，不是 TeX 报错。

## 5. 与第十四轮样张 C / D 的参照

- 只读引用 R14 C 线 `coordA.png`（协调甲·蓝黑轻公式；R14 A `compare.html` 把它标为样张 C，1500×1714，5 行外拼页）作“清晰度”参照；其大字重、蓝黑轻公式与本轮不同稿/版式/比例，不做数值硬比较。R14 C 报告记录的矩阵缺括号与分段负号贴近等号没有被带入本轮 Holograph 结果（本轮结构完整）。
- 保留 `neat` 作为 R14 A `compare.html` 标明的样张 D（Holograph neat 五行 A4 页，1786×2526）；R15 neat 是同 preset 同半稿重做的十行九式两页，用于检查自然度/一致性延续。neat_square 与 upright 是两种更重/更直的对照，不替代 neat 基线。
- R14 参照图复制到 `report/assets/reference/` 并标注来源；未重跑 PenGPT/Md2Handwriting，未改 R14 输出。

## 6. 交付物与复现入口

- [离线画廊（推荐先看）](../../../../target-round15/E/run-001/report/index.html)：15 套缩样（每张可点完整 3:4 页）、三份两页候选、四类同公式 1×/2×、R14 参照与日志计数。
- [工具说明与隔离/复现命令](../../../../tools/p0/holograph-r15/README.md) · [研究稿](../../../../docs/research/holograph-r15.md) · [隔离清单](../../../../target-round15/E/run-001/isolation.json) · [guard-check](../../../../target-round15/E/run-001/logs/guard-check.json) · [最终审计](../../../../target-round15/E/run-001/results/final-audit.json)。
- 15 套完整 3:4 PNG/PDF：`target-round15/E/run-001/outputs/normalized/thumbs/`；缩样总览图：`report/assets/preset-contact-sheet.png`（整页）、`report/assets/preset-detail-contact-sheet.png`（1:1 细节）。
- 三份整稿：`target-round15/E/run-001/outputs/candidates/{neat,neat_square,upright}.pdf` 及 `*-page1.png` / `*-page2.png`（1536×2048）。
- 同公式局部（1×/2×）：`target-round15/E/run-001/report/assets/details/`；逐文件摘要：`results/report-assets.json`。
- 渲染日志 22 份：`logs/renders/`（含 `dryrun-neat.log`；取证 21 份）；汇总 `results/screening.json`、`results/candidate-renders.json`、`results/candidates.json`。输入 SHA 在 `isolation.json` 与 README。
- 复现：`tools/p0/holograph-r15/holograph_r15.py` 提供 `prepare / guard-check / batch-thumbs / normalize-thumbs / render-candidates / compose-candidates / build-assets / audit`；运行命令与环境见 README。旧 venv Python 请用 `-B`；当前 `run-001` 已存在时 `prepare` 会拒绝覆盖。

## 7. 未验与限制

1. 15 套缩样只覆盖第 2～4 行与 4 式；只有 `neat`/`neat_square`/`upright` 做了十行九式整稿，其余 12 套未整稿、未推断。
2. 只测固定 seed 20261231、`ruled_cream`、`ipad/pdf`；未测其他 seed、纸张、photo/scan、续页、长作业。
3. 未修改 Holograph 引擎；分页以两节分别渲染后合成，3:4 以裁上下空白实现，均不是原生单次多页/A4 形态，已完整披露。
4. 未跑本轮上游 pytest；旧 `19 passed` 仅为环境背景。未做 OCR/自动评分，清晰度与成熟度是目检和日志检查，审美选择留用户。
5. 未验证自建字迹、GPU/模型、真实平台/作业、其他 PDF 阅读器显示；所有产物仅本机合成稿与非商业研究。
6. R14 venv 标准库由系统 Python 提供这一只读依赖已在第 2 节披露；不声称完全零读取任何系统安装。

## 8. 测试投入、Git 与释放

- 有效工作约 20 分钟；测试/守卫是定向小检查（守卫拒绝、日志标记扫描、HTML 静态校验与无头截图、裁切/旧环境审计），未重跑全量；测试/守卫投入未单独精确计时，从命令与生成物看远低于有效时间的 20%。没有购买、付费或外部调用。
- 收尾复核：`HEAD=783ae87cf46aec12bcc0a55fcaa6b20cf80eb366` 与 BASE 一致，`docs/agents/round15/README.md` 仍 `STATE=RUNNING`；本线未切换分支、未暂存、未提交或推送、未写共享索引。其他线已有修改保留。本线新增路径应为 `tools/p0/holograph-r15/`、`docs/research/holograph-r15.md` 与本报告，另有被 `.gitignore` 忽略的 `target-round15/E/run-001/`。
- 资源释放：所有 Holograph/TeX 子进程退出；未启动服务、端口或常驻进程；无本线后台作业。Chrome 无头QA 的用户配置/截图/临时 QA 副本已删除且无相关进程。运行目录保留 R15 自有副本、TeX 树、缓存、日志、results、report/assets 与 outputs 供 A/用户复核；R14 未被本轮写入，原始冻结依赖不由本线释放或清理。
- 未完成主动作：无。用户下一步只需打开离线画廊的 3 份候选 PDF 并选择偏好；本线交付停写，不自动轮询或继续。
