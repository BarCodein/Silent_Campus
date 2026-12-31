# E · 第十三轮交付

- STARTED　2026-12-31 16:51:08 +08:00；BASE=HEAD=`09a5c5c36ce5317851c08452d9aae33f73bfbe0b`；独立入口 `STATE=RUNNING`。
- 范围：E 线手写数学公式与中文混排；用户保留 Bimo、PenGPT-Chinese 汉字，Inkzi 淘汰。先调研并审代码、字体、权重和许可，再争取本机复现；交付可放大的离线 HTML、研究稿与复现入口；不改正式渲染器，不训练、不付费、不上传、不系统级安装。仅写 `tools/p0/formula-r13/`、`docs/research/formula-r13.md`、本报告和忽略目录 `target-round13/E/`；其他线修改保持不动。
- FINISHED　2026-12-31 17:21:33 +08:00；实际工作约 30 分 25 秒；结束时 `HEAD=BASE`，`STATE=RUNNING`，暂存区为空。
- **交付状态：READY（本轮独立调研/复现完成，不是正式产品接入）。** 已完成 10 个候选审查、2 条不同方案本机实跑、统一 9 条 LaTeX 公式与 3 引擎对照、作者原例核对、Java PaperFormula 隔离基线、Bimo/PenGPT 两套汉字混排、失败样本和可放大离线 HTML。明确未完成/待批准：Holograph 的神经笔迹路线因缺 XeLaTeX/Pandoc、约 210 MB 预设数据和依赖/数据许可确认而未跑；Md2Handwriting 字体许可未清。它们阻止“可直接接入”的结论，但本轮要求的“至少一条直接手写数学、两条不同方案”已经达成。
- 等待与范围：本轮没有申请用户新增下载/许可，因为只使用了公开源码/小包和既有 R12 保留权重；没有等待用户答复、没有轮询其他线。Holograph 所需的大文件、TeX 安装和数据/AGPL 许可留待下一轮集中确认，未自行扩大权限。用户已于 2026-12-31 16:50:25 批准第十三轮开发；本线入口始终为 RUNNING。

## 1. 可见交付入口

- 离线视觉报告：[report/index.html](../../../../target-round13/E/run-001/report/index.html)（绝对路径 `D:\codes\SilentCampus\target-round13\E\run-001\report\index.html`）。包含作者原例、本机复现、统一公式、逐项核对、Bimo/PenGPT 混排、失败样本、Java 基线与复现/资源信息；图片和 SVG 可点击放大，Dialog 支持适合窗口、1:1、加减缩放和新窗口打开。页面无远程脚本、字体或图片。
- 研究稿：[docs/research/formula-r13.md](../../../research/formula-r13.md)。
- 工具、输入和完整命令：[tools/p0/formula-r13/README.md](../../../../tools/p0/formula-r13/README.md)。
- 原始物料：`target-round13/E/run-001/`（source、pydeps、outputs、logs、tmp、report、baseline-java）。全部在 `.gitignore` 的 `target-*` 忽略范围内。

## 2. 实际完成与结论

### 2.1 候选与选型

- 审查 10 个相关候选：Holograph、Md2Handwriting（PlyusWang）、hfmath（LingDong-）、InkWrite、Tex2Hand、math2image、latex_to_handwritten、RealInk、Text_to_HandWriting_Support_LaTex、CmAsterr/md2handwriting。另单列识别方向（UniMERNet、TrOCR 等是图片→LaTeX）、符号数据集（MathWriting）和纯结构排版器（JLaTeXMath/KaTeX/MathJax）。记录官方仓库、固定提交/版本、依赖、作者样例、许可和未跑原因。
- **实跑 1：hfmath 0.0.2**（仓库 HEAD `7a34aa2c1bfe9bff8578f1ba5ef1162adf4a0d15`，npm tarball 0.0.2）。LaTeX → Hershey 单线矢量 SVG，Node 无运行时依赖。9/9 统一公式返回；作者 `tools/tests.md` 的 26 个输入对 Git blob **26/26 字节一致**；npm 0.0.2 为 **25/26**（仅 `025.svg` 不同）。统一 9 式在仓库 HEAD 与 npm 0.0.2 输出字节一致。
- **实跑 2：Md2Handwriting**（PlyusWang，`d6a2260e494faa0d9f9d00eef690ac4268c7e5a0`）。Python + handright + 程序结构线；默认字体与系统字体回退各跑 9/9；作者 `sample.md` 本机生成 1 页（2480×3508）。但 **pmatrix 丢圆括号**；作者原例 1.2 中也可见 `\Longrightarrow` 被写成字母。属于直接手写风格、非神经轨迹。
- **未跑但优先的真正神经路线：Holograph**（Feynman724，`7fbcc3b5f348efe24975d41db6e64ebba867b465`，v0.1.0）。首个阻塞：本机无 XeLaTeX/Pandoc；还缺约 210 MB 预设数据、PyMuPDF（AGPL-3.0）等依赖，数据为 CC BY-NC-SA 4.0。没有下载或运行，不对其效果下结论。
- **Inkzi 已淘汰**，本轮未调用；Bimo/PenGPT 仅用于汉字。Bimo 汉字比 PenGPT 更易读；PenGPT 更草写，二者与公式都是本线外部拼排，不是模型原生混排。
- **Java PaperFormula 现有基线**：矩阵/分段不支持。隔离调用 7/9 通过，matrix 与 piecewise 均在 `\begin` 处抛出 `包含暂不支持的命令，请改用数学符号或拆开公式。`；正式渲染器未改。

### 2.2 逐项核对（本机目检，96 px 名义字号）

| 项 | Md2Handwriting 默认字体 | Java PaperFormula | hfmath |
|---|---|---|---|
| 0.08 小数点/数字 | 可辨；m 紧贴数字 | 清楚 | 清楚 |
| 负号 | 可见但等号/负号紧贴，近似三横 | 清楚 | 清楚 |
| 上下标 | 可辨；积分上下限偏挤 | 清楚 | 清楚 |
| 根号范围 | 覆盖整个 m/k 分数，有手写抖动 | 正确 | 正确 |
| 希腊字母 | ω、φ、π、Δ 可辨 | 正确 | 正确 |
| 括号/矩阵 | 普通括号可读；pmatrix 丢括号 | pmatrix/cases 环境不支持 | pmatrix、\left/\right 正常；\bigl 未映射 |
| 分数歧义 | 内外分数线可区分；分母偏小 | 清楚 | 清楚 |
| 分段函数 | 花括号、两行、≥ 可读 | 不支持 \begin | 花括号/两行正确；\ge 画成字面 |
| 笔宽/基线 | 粗细/基线有手写抖动 | 手写印刷感、基线稳定 | 单线等宽、基线规整 |

## 3. 运行、资源与输入指纹

环境：Windows 11 x64；Intel Core Ultra 7 155H（16 核/22 线程）、31.5 GB RAM、无 NVIDIA GPU；Python 3.13.5、Node v26.15.0、Java 25.0.1、Edge 159.0.4402.78；XeLaTeX/Pandoc/ImageMagick/Poppler 缺失。R12 CPU venv 被复用但未修改；R13 仅新建 `pydeps/`（Pillow 10.4.0、handright 8.2.0，7.13 MiB），无系统级安装。

| 运行 | 墙钟 | 峰值 RSS | 结果 |
|---|---:|---:|---|
| hfmath 统一 9 式 | 0.250 s | 65.0 MiB | 9/9 SVG；第 9 式 \ge 字面 |
| hfmath 作者 26 样例（HEAD） | 2.005 s | 87.0 MiB | 26/26 字节一致 |
| hfmath 作者 26 样例（npm 0.0.2） | 1.965 s | 86.9 MiB | 25/26；025.svg 不同 |
| Md2 默认字体 9 式 | 2.814 s | 107.4 MiB | 9/9 返回；matrix 丢括号 |
| Md2 系统字体回退 9 式 | 3.419 s | 86.8 MiB | 9/9 返回；matrix 仍丢括号 |
| Md2 作者 sample.md 原生页 | 4.429 s | 315.5 MiB | 1 页 2480×3508 |
| Md2 统一公式整页 | 2.189 s | 206.1 MiB | 1 页 2480×3508 |
| Java PaperFormula 隔离 | 6.562 s | 193.7 MiB | 7/9；matrix/piecewise 拒绝 |
| Bimo 中文 5 行 CLI | 26.013 s | 314.8 MiB | 1400×1800 SVG；第 4 行额外红笔迹 |
| PenGPT 中文 5 行 | 65.608 s | 338.1 MiB | 5 个单行 PNG；逐字提示 |

时间为单次实测（含启动/加载），只在本机有意义。纯文档验证为 L2 本线独立实验，不是全工程构建或应用集成。

关键输入/版本指纹：

- 统一公式输入 `tools/p0/formula-r13/inputs/unified-formulas.json` SHA-256 `3C35BB04B4E4A74760869F604DF0EECDA86A1B880205FB0F38EEC0DAA2DBA09C`；9 条精确 LaTeX 在 HTML/研究稿中逐条列出。
- 混排中文 `inputs/mixed-note.txt` SHA-256 `78294F8F3B2A75E51F5E5C82B8A9016B02DF70D785E7FC45C61A20A63295EA43`；Md2 整页输入 `inputs/unified-sheet.md` SHA-256 `61ABCDFD063E3B44F867775A64A109BDF2D9300FEDA5CB9F25D4E4294CC0F44D`；hfmath 失败探针 `inputs/hfmath-failure-probes.json` SHA-256 `16A29A07DF6A3457B240B5BCAC059B03ED1BF010BDD1B238794998205CDA42D9`。
- hfmath 仓库 HEAD `dist/hfmath.js` SHA-256 `6E6E59802BDE83AFFB4C5670F3FB41EFD9C0207384759CFDEB69E9111AD13563`；npm tarball SHA-256 `4125B94D5C23B0A30E3D89E4A29ECE99656DED7B7B7A37B5FC8C0B0D36594C71`。
- Md2Handwriting 源码 `d6a2260e494faa0d9f9d00eef690ac4268c7e5a0`；主字体 SHA `631158842EC3821BD1141A25BA513CE5947B5765F92D56DC980D249A7058A8CC`；PhotoHandMath SHA `FF2BABB356D1AEBD3C5F72FAE6729B9E0F406450BAE64328C2CFE4A4ADEF3B8F`；二者均没有独立字体许可文件。
- Java `PaperFormula.java` 从 HEAD 读取的 SHA-256 `D789BAE07634C1FADADC9E5029EAE3F0DA7794D9A98687CAE0173B23E1CB474D`；隔离编译，未写回工程。
- 沿用 R12 权重：Bimo HF revision `542d77e85394d3f308589e56c58b58c09b2003be`；PenGPT checkpoint SHA-256 `EC54AE49450AC64FDB26D6B39E26C7BF2D615B7D06113D7BBA86F9E3C23BEC80`。未重新下载或扩大许可。
- 最终交付：HTML 77,303 B，SHA-256 `3B2631E3C55A01ABCB458AAE570409666B92EB5FC1F518C71B6695C066D54BEF`；`report/assets-manifest.json` 23,699 B，SHA-256 `83F7AD200C30C21EE2EEBF040F5C9862E1F3B1B993F92583D6F3447A6DA819BD`（57 个资产，全部存在且哈希一致）；研究稿 SHA-256 `87407E1FFA1385B6D8537F8A10A3977A5215D67B636C467D83750541A442E8AF`；工具 README SHA-256 `26327878D63FBFE876C752091CB429CEBFC803478F63F92F71B5201979D633B5`。

## 4. 复现步骤

完整命令、固定路径、依赖和输入在 [tools/p0/formula-r13/README.md](../../../../tools/p0/formula-r13/README.md)。最小步骤：

1. 核对 `docs/agents/round13/README.md` 的 `STATE=RUNNING`、`BASE=09a5c5c36ce5317851c08452d9aae33f73bfbe0b` 与 `git rev-parse HEAD` 相同；检查 `git status --short` 保留其他线改动。
2. 在 `target-round13/E/run-001/source/` 固定克隆并用 `git rev-parse HEAD` 核对候选提交；安装小型依赖到 `target-round13/E/run-001/pydeps/`（Pillow 10.4.0、handright 8.2.0），不写系统环境。
3. 运行 `node tools/p0/formula-r13/Run-Hfmath.cjs`、`node tools/p0/formula-r13/Reproduce-Hfmath-Samples.cjs`、`target-round12/E/venv/Scripts/python.exe tools/p0/formula-r13/Render-Md2Handwriting.py --base-size 96 --seed 0`、`target-round12/E/venv/Scripts/python.exe tools/p0/formula-r13/Run-Java-Baseline.py --size 96`。
4. 用官方 Bimo CLI 生成 5 行中文笔记（命令见 README）；用 `Render-PenGPT-Lines.py --seed 0 --temperature 0.7` 生成 PenGPT 5 行；Bimo SVG 经 Edge 无头模式光栅化后用 `Compose-Mixed-Page.py` 外部拼排，布局记录在 `outputs/mixed/meta.json`。
5. 运行 `Prepare-Report-Assets.py` 与 `Build-Report.py` 重建 `report/assets/`、manifest 和离线 HTML；用无头 Edge 检查各区块、点击放大与静态引用。

## 5. 许可、限制和未验

- Md2Handwriting 代码 MIT；字体权利未明确，不能把随仓库字体当作可再分发内容。hfmath 只有 `package.json` 的 ISC、仓库/包无独立 LICENSE 文件；属于结构/单线回退，不是手写模型。
- Holograph 代码 MIT、预设数据/符号 CC BY-NC-SA 4.0、PyMuPDF AGPL-3.0、pandoc GPL，未安装/未下载/未运行。InkWrite 当前复合许可包含非商业与额外限制；无 LICENSE 的候选未复制/运行/再分发。Bimo/PenGPT 权重仍仅限 R12 研究用途。
- 只使用公开仓库、公开 npm 包、公开作者样例、合成稿和既有本机研究权重；没有真实作业、账号、聊天、题面或个人笔迹，没有训练、上传、付费调用、在线编译或系统级安装。无个人隐私数据进入报告。
- 未验：OCR/DTW/风格分类、用户/教师问卷、真实作业质量、GPU/CUDA、显存、跨机器/跨版本复现、其他 seed/温度、长文/更多字体、商业及再分发许可、与正式 QuietCampus 渲染器的集成。
- 上游测试口径：hfmath 的 `tools/run_tests.js` 是生成 SVG/PDF 调试图的脚本、没有断言；Md2Handwriting 没有专门自动化测试套件，只有作者 sample.md/outputs；Holograph 的 tests/ 未因缺依赖而运行。本轮以作者样例、统一输入、Java 隔离调用和失败探针为证据，不声称上游完整测试通过。
- 本线没有修改正式渲染器、POM、公共接口或其他线文件。Md2Handwriting 作者页 1.1–1.3 没有对应的固定输入，本机只运行作者 `sample.md`，不把两件事混称同输入复现；Bimo/PenGPT 混排明确标为外部拼排。

## 6. 停写与隔离结果

- 当前没有运行中的后台作业。早先为候选文件树做 `git ls-tree -l` 时触发部分克隆的懒加载，两个只读任务被主动取消（未继续扩大下载，未使用其结果）；所有候选许可/依赖结论来自已读取的元数据、README/LICENSE 或显式检出的文件。
- 本线只写入 `tools/p0/formula-r13/`、`docs/research/formula-r13.md`、`docs/agents/round13/agent-e/REPORT.md` 和忽略目录 `target-round13/E/`。结束时这三处非忽略路径均为未跟踪新增；Git 暂存区为空，HEAD=BASE，`STATE=RUNNING` 未改。未切分支、未暂存、未提交、未推送、未重置/清理仓库、未派子任务。
- 结束时 `git status --short` 仍显示其他线既有的修改和新增；本线未修改、清理、暂存或回退它们。未改正式渲染器/POM/公共接口。
- 封版后 E 线停止写入；后续若继续，应由用户/A 决定是否批准 Holograph 的 TeX、210 MB 数据与其他依赖许可，或另立 Md2Handwriting 字体/解析补丁任务。
