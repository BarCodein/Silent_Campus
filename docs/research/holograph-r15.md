# Holograph 预设同稿筛选（第十五轮 E）

- 线：DPSK E；日期：2026-12-31
- 基线／提交：`BASE=HEAD=783ae87cf46aec12bcc0a55fcaa6b20cf80eb366`；Holograph 仍为固定提交 `7fbcc3b5f348efe24975d41db6e64ebba867b465`
- **整线状态：READY（仅本机合成稿筛选）**。最终选哪套由用户看样张决定；本报告不是正式渲染器切换。
- 入口：[离线画廊](../../target-round15/E/run-001/report/index.html) · [工具与隔离说明](../../tools/p0/holograph-r15/README.md) · [本线 REPORT](../agents/round15/agent-e/REPORT.md)

## 0. 结论摘要

在已隔离的本轮运行目录中，15 套本机现有 Holograph 预设全部可读、全部渲染成功；用「第二～四行 + 对应四式」的同尺度缩样筛选后，交付 3 份两页整稿候选：**`neat`（工整，上轮样张 D 基线）、`neat_square`（工整楷正）、`upright`（方正）**。三份都完整覆盖 FIXTURE 的十行中文、79 个唯一汉字／110 个汉字字次和统一九式；六次整稿渲染日志均无缺字、无中文借用、无缺符号、无公式回退。

这里的 **15 是预设手写档案数，不是模型数**。第十四轮已固定代码与数据证据：预设渲染是 CPU 查表、选样、绘制与扰动，不是逐页运行神经网络；自建字迹或生成新字才需要 GPU。

## 1. 隔离先于运行

按 R14 TASKS 先读上轮研究稿第 9、10 节和旧 `render.ps1`，针对上轮 `$home` 误写用户主目录事件的教训，本轮用 Python 脚本而非 PowerShell 变量处理路径：

1. **固定根**：脚本只认 `target-round15/E/run-001`，传不出任意输出根；写前检查 README 的 `STATE=RUNNING` 且 `HEAD=BASE`。
2. **完整路径与重解析点**：在创建运行目录前，核对仓库与运行父目录；对 R14 的 `source`、`tex`、`venv` 递归扫描，确认没有重解析点，再复制经过批准的源码与 TeX 树。新运行根的副本也再次扫描。
3. **工作副本**：R15 自有源码副本与整套 TeX 副本（TinyTeX、texhome、texmf-config、texmf-var、texmf-cache）。R14 `data/p6/texmath_cache.pkl` 明确排除在复制之外，首次渲染前不存在，避免复用上轮失败缓存。
4. **子进程环境**：Python/TeX 子进程用显式构造的最小环境；`HOME`、`USERPROFILE`、`APPDATA`、`LOCALAPPDATA`、`TEMP/TMP/TMPDIR`、`MPLCONFIGDIR`、XDG 三项、`HOLOGRAPH_HOME`、`TEXMF*`、`FN_TEXBIN`、Python 缓存与用户 base 全在本轮运行根下。只读依赖仅 R14 venv 的解释器/包与 `FN_PANDOC`。
5. **拒绝验证**：用运行根内合成的含 `..` 路径尝试逃逸，守卫在文件操作前拒绝；向错误输出子树的写入同样被拒；所有可写环境变量均为运行根内路径。日志在 `target-round15/E/run-001/logs/guard-check.json`。
6. **只读审计**：开工快照与收尾重扫比较，R14 `source`、`tex`、`venv` 的文件数、字节数、最新修改时间/ mtime 均未变；本轮根无重解析点。见 `results/final-audit.json`。

本轮没有写入、索引或主动浏览用户主目录；未对用户目录运行 `mktexlsr`，未改系统字体/TeX，未下载或安装。边界说明：只读复用的 R14 venv 以系统 Python 为基解释器，执行时必然只读加载系统 Python 标准库；子进程设置了 `PYTHONNOUSERSITE=1`，不使用用户 site-packages，也没有写系统 Python 或用户配置。R14 venv 的 `.pth` 同时只读复用 R12 的 numpy/scipy/Pillow/matplotlib/fontTools/tqdm；全程禁写字节码，收尾实测 R12 site-packages 自 STARTED 后修改文件为 0 个。第一次测试调用因脚本把数据目录名 `preset_neat` 当成 CLI 名称而拒绝（`REFUSED: preset not available: neat`），在构建任何渲染目录前失败；修正为 CLI 的短名 `neat` 后，所有渲染成功。该失败是调用包装的命名错误，不是 Holograph 或隔离失效。保留记录见 `logs/first-failure-preset-name.txt`。

## 2. 固定稿件、输入与分页

输入按 `docs/agents/round15/FIXTURE.md` 逐字写入 `tools/p0/holograph-r15/inputs/`：

- 缩样 `screen-lines2-4.md`：第 2～4 行中文与 x-of-t、amplitude、v-max、acceleration 四式；27 个唯一汉字。
- 整稿 `section1.md`：第 1～5 行（第 1 行作标题）与前五式；40 个唯一汉字。
- 整稿 `section2.md`：第 6～10 行（第 6 行作标题，即“计算与检验”）与后四式；51 个唯一汉字。全文十行共 79 个唯一汉字（110 字次）、九式；第 1 页为主观选型页，第 2 页用于核对嵌套分式、定积分、矩阵、分段函数。
- 九个 LaTeX 公式逐条来自 `tools/p0/formula-r13/inputs/unified-formulas.json`，输入中没有 ID 文本；插入顺序遵循 FIXTURE（第 2 行后两式，第 3～5 行后一式，第 7～10 行后一式）。
- 输入 SHA-256：缩样 `DF7B0868D91160368E5AD3B39E4FC657A9DC2DA9BD30663A0497F6BC78171AA2`；第一页源 `6D7F8E3D5A948C3278FCCEE2CC4A5FCDC99173FA435E7D2C3486E9EC2375F231`；第二页源 `D619ACEADF31A0D208137F916693D83F6A649AF05ABC521A96411D33CD826A4B`。

**关于分页的透明说明：** Holograph 0.1.0 没有强制分页的 Markdown 语法，raw TeX page break 会被 `p6/doc.py` 当作未写入内容。为满足“第一节、第二节分开起页”且不改上游代码，本轮将同一稿件按两节拆为两个输入文件，分别用同一预设/纸张/seed 渲染成各 1 页，再用 PyMuPDF 按顺序组成一份 2 页 PDF/PNG 候选。文本、公式、插入顺序均未改写，两页均完整来自实际 XeLaTeX/手写路径；但应知道这是“分别渲染后合成”，不是单次多页自动分页。若后续上游支持强制分页，可重验两页是否完全等价。

## 3. 3:4 与原生 A4 的处理

Holograph 原生页面为 A4 2480×3508（300 dpi）与 595.276×841.89 pt PDF，不是本轮比较规格 3:4。固定做法：

1. 保留原生 `outputs/native/` 文件不改；
2. 从原生 PDF 居中裁掉上下相等的空白纸边：每边 24.094 pt（约 8.47 mm），得到 210×280 mm、严格 3:4 的内容窗口；
3. 将窗口矢量置入 576×768 pt 页面（3:4），再以 192 dpi 渲染成精确 1536×2048 PNG；
4. 全部 15 张缩样与 6 张候选页在 300 dpi 原图上检测墨迹框，确认没有任何墨迹落在被裁掉的区域。最小上侧余量：缩样 113.61 px、候选 120.61 px（均为原生 300 dpi 像素），下侧余量更大；页面宽向没有裁切，没有拉伸。

因此候选页仍是整页内容加空白，只是把 A4 的上下空白对等地裁为 3:4，并在同样 3:4 的 PDF/PNG 规格里呈现。没有把不同页面单独缩放、没有改变字形宽高比。

## 4. 全部现有预设的缩样结果

数据目录中有 `gen.pkl` 的 `preset_*` 共 15 套。全部缩样成功：每套 1 页、退出码 0，墙钟 5.377–7.040 s（单次），均无缺字、中文借用、缺符号、TeX 错误或 mathtext 回退。缩样日志 15 份位于 `logs/renders/screen-*.log`，机器汇总 `results/screening.json`。

目检初筛（仅据缩样，不代表未入围者的整稿效果）：

| 预设 | 中文名 | 缩样观察 |
|---|---|---|
| `neatest` | 最工整 | 笔画均匀、圆润，清楚；与 neat 接近但更规整 |
| `neat` | 工整 | 自然均衡；上轮样张 D 基线，保留为候选 |
| `neat_round` | 工整圆润 | 圆润、清楚，整体较温和 |
| `neat_slim` | 工整清秀 | 细笔、清秀，但公式和小字较细 |
| `neat_slant` | 工整右斜 | 右倾工整，稳 |
| `neat_square` | 工整楷正 | 字幅更大、笔力足、楷正；进入候选 |
| `upright` | 方正 | 挺拔、成熟、结构清楚；进入候选 |
| `round` | 圆润 | 圆润，略有连带感 |
| `slanted` | 右斜 | 倾斜明显，仍可读 |
| `cursive` | 连笔 | 连笔较多，中文笔画偏挤，小字较难辨 |
| `hurried` | 潦草 | 连笔/长划明显，不适合作为清晰候选 |
| `tall` | 瘦长 | 字形瘦长，横向较挤，清晰度下降 |
| `wide` | 扁宽 | 扁宽、偏细，部分字间有粘连感 |
| `big` | 字大 | 字大但在缩样上就出现单字换行，整页节奏被打断 |
| `small` | 字小 | 整洁但字号偏小，不优先 |

入围逻辑：在保持自然、成熟、清楚的目标下，保留上轮 D 的 `neat` 作为直接基线；再选两套与之有可见差异、但仍规整的方案：`neat_square` 的楷正笔力和更大字幅、`upright` 的方正与挺直。`neatest` 也很清楚，但因三份上限及与 `neat` 风格接近未进入整稿；这不构成对它的质量否定。

## 5. 三份整稿候选

全部候选：`preset:neat`、`preset:neat_square`、`preset:upright`；`ruled_cream`、`ipad pdf`、seed 20261231。每份两页；两节各自一页，没有自动续页。三次 s1 与三次 s2 渲染均 exit 0，日志 0 缺字、0 借用、0 缺符号、0 公式回退。

| 候选 | 中文名 | 两节耗时 s（s1/s2） | 整稿目检 |
|---|---|---:|---|
| `neat` | 工整 | 8.486 / 9.081 | 两页完整、行自然，第二页无单字成行；整体与 R14 D 延续一致，笔画较轻、公式偏小 |
| `neat_square` | 工整楷正 | 6.520 / 7.156 | 字幅更大、笔力更足、复杂公式更醒目；第二页“量”“值”各出现单字续行 |
| `upright` | 方正 | 6.644 / 6.475 | 端正挺直、结构清楚；第二页同样有“量”“值”单字续行 |

单字续行是左栏宽度与字幅共同造成的常规排版换行，不是缺字、丢符号或换页失败；没有用删字、缩字或重排公式掩盖。三份候选文件：`outputs/candidates/{preset}.pdf`（2 页，3:4）、`{preset}-page1.png`、`{preset}-page2.png`（均为 1536×2048）。

### 5.1 复杂公式结构

三份候选第二页的同一组公式均成功：

- 嵌套分式 `\frac{1}{1+\frac{1}{x}}=\frac{x}{x+1}`：内外分数线和分子 1 完整；
- 定积分 `\int_0^T v(t)\,\mathrm{d}t=\Delta x`：上下限、d 与 Δx 完整；
- `pmatrix`：左右圆括号与 `m,0,0,M` 四个单元格完整；
- `cases`：左花括号、两行、`A\cos(\omega t)`、`t\ge0` 与 `t<0` 完整。

这些均在 XeLaTeX 排版成功的路径内书写；没有出现 R14 受控缺字体样本中“退出 0 但仍回退 mathtext”的印刷观感。完整日志见 `logs/renders/full-*.log`，机器汇总见 `results/candidate-renders.json`。

### 5.2 同一公式局部

为排除整页缩略图的缩放影响，另对三份候选第二页在**同一归一化坐标窗**上裁出四组局部，各保留 1× 与 2× LANCZOS 版本：嵌套分式、定积分、矩阵、分段函数。窗口在三个候选上完全相同，因此 2× 图之间可直接同尺度比较。另以同一 720×520 窗口对 15 份缩样做出 1:1 细节表。详见 `report/assets/details/`、`report/assets/preset-detail-contact-sheet.png` 与 `results/report-assets.json`。

## 6. 与第十四轮样张 C / 样张 D 的参照关系

参考页复制自只读旧产物并显著标注，不与本轮同稿做数值硬比较：

- **样张 C**：取 R14 C 线 `coordA.png`（C 线协调甲·蓝黑轻公式，见 R14 C REPORT 的盲选映射；R14 A `compare.html` 将样张 C 说明为“保留细中文，减轻公式，统一蓝黑”）。它是 5 行中文的外拼页，1500×1714，版式、字号与稿件都不同于本轮；参照点是中文大字重带来的清晰度与蓝黑公式区分。该轮 C 线报告同时记录了矩阵缺少外围括号、分段函数负号贴近等上游限制，本轮没有把这些旧限制带入 Holograph 结果。
- **样张 D**：R14 A `compare.html` 明确把样张 D 标为 Holograph neat 预设的五行页（1786×2526 A4）。本轮保留 `neat` 作为直接延续，并按 R15 十行九式重做两页；因此本轮 neat 可用于和样张 D 对照“自然度与一致性”，但输入和页面比例不同仍须记住。另两套候选探索比 neat 更重的笔画（neat_square）和更直立的骨架（upright），供用户在“清晰/成熟/自然”之间取舍。
- 样张 C 的参考图与样张 D 的参考图已只读复制到 `report/assets/reference/`。本线没有重跑 PenGPT/Md2Handwriting，没有改动 R14 产物。

## 7. 缺字、缺符号、回退与可用数

| 范围 | 可用数/渲染 | 缺字 | 中文借用 | 缺符号 | TeX/公式回退 |
|---|---:|---:|---:|---:|---:|
| 15 套缩样（27 个唯一汉字、4 式） | 15/15，全部 1 页 | 0 | 0 | 0 | 0 |
| 3 份整稿（79 个唯一汉字、110 字次、9 式，共 6 页） | 3/3，各 2 页 | 0 | 0 | 0 | 0 |

说明：Holograph 若缺少汉字会先从其他预设“借用”（会在日志中打印 borrowed），若都没有或符号无轨迹会打印 `no handwriting for`，而 TeX 失败会打印 `TeX could not set a formula, using mathtext`。本次所有这些标记在 15 份缩样和 6 份候选页日志中的计数均为 0；没有“未测当失败”，也没有把缩样的无缺字外推到其余 12 套的十行整稿。唯一反复出现的 stderr 是上游 `p6/texmath.py` 两处 Python 无效转义 `SyntaxWarning`，与 TeX/公式结构无关。

## 8. 测试、时间与释放

- 有效工作从 2026-12-31 19:50:06（北京时间，STARTED）到本报告收尾；用户没有离线等待，未请求扩权。
- 做了 22 次实际渲染：1 次链路干跑（`dryrun-neat`）加 21 次正式取证（15 缩样 + 6 候选页）；另做 15 张缩样与 6 张候选页的规范化和墨迹裁切核对、21 页取证日志分析、1 次守卫检查、多次 `STATE/HEAD` 与最终只读审计。没有重跑 R14 上游 pytest（旧环境未变，19 passed 为旧证据）；测试/守卫投入远低于本线有效时间的 20%。
- 本轮新增下载 **0 字节**，未新增安装；运行目录磁盘包含从 R14 只读复制的源码/TeX 与产物，见 `isolation.json`、`results/final-audit.json`。
- 所有 Python 子进程退出；无本线后台任务、服务、监听端口或待释放权限。用户侧只需打开画廊、点开候选 PDF/PNG，自选偏好后告知。

## 9. 限制

1. 只有三套做了整稿；其余 12 套只做第 2～4 行缩样，不能推断它们的整稿公式换行、缺字或美观。
2. 只固定 seed 20261231、`ruled_cream`、ipad/pdf；未测其他 seed、纸张、photo/scan、多页续页、长作业。
3. 没有修改 Holograph 源码；没有强制分页，因此候选由两节分别渲染后合成。此点应作为复核重点，不隐藏在“同稿”表述中。
4. 归一化设计为对比口径，不是 Holograph 原生尺寸；A4 原生文件保留在 `outputs/native/`，需要原生形态时可直接使用。
5. 没有进行 OCR 或数学结构自动评分；“正确/清晰”基于日志符号检查与目检，不等于可读性受控实验。用户视觉偏好才是最终选择依据。
6. 未验证自建字迹、GPU 推理、外部模型、真实平台或作业，也未验证其他 PDF 阅读器对 3:4 合成 PDF 的显示差异；所有结论限于本机合成稿与非商业研究。

## 10. 证据索引

- 隔离：`target-round15/E/run-001/isolation.json`、`logs/guard-check.json`、`results/final-audit.json`
- 输入：`tools/p0/holograph-r15/inputs/`、`isolation.json` 的 `inputs`
- 15 套结果：`results/screening.json`、`report/assets/preset-contact-sheet.png`、`report/assets/preset-detail-contact-sheet.png`
- 三份整稿：`results/candidate-renders.json`、`results/candidates.json`、`outputs/candidates/`
- 同公式局部：`report/assets/details/`、`results/report-assets.json`
- 参照：`report/assets/reference/`、R14 A `compare.html`、R14 C/E 报告
