# DPSK E · 整题截图和图文对照 · 运行记录

- STARTED：2027-01-01 17:21:00 +08:00（北京时间；开工文件首批写入约 17:24）。
- 开工核对：`docs/agents/round20/README.md` 独立行 `STATE=RUNNING`；主仓 `HEAD=BASE=724f8951660f157541f6ceb29a8031965b17aba3`；`.local/research/study-pilot` `HEAD=SP_BASE=3b1d08c8edf0e51658f45ec15ca0fe113db3c31d`。Study Pilot 既有未跟踪 `.qc/` 未动；原仓/旧缓存只读。
- 开工 `git status --short` 已查：工作树已有其他对话/其他线修改与未跟踪文件（含 app/插件/旧轮文档等），本线保留全部已有改动，不覆盖、不暂存、不提交、不切分支、不改索引。
- 输入摘要复核：`docs/research/study-pilot-runtime.md` SHA-256 `100163ccd86be2d8f2d2e1bf223cd82ed05eef86fac07d994f9947882357b296`；`docs/agents/round19/agent-a/REPORT.md` SHA-256 `352fa10dac5576fb97ba7e0c3a0b02eb0c638b8af57116ee99930ce7cc84978c`，与第二十轮 BASELINE 一致。
- 工具：本机 Chrome `C:\Program Files\Google\Chrome\Application\chrome.exe`；只读 R12 venv Python 3.13.5、Pillow 13.0.0（后续仅本地渲染/裁切/校验，不安装、不联网）。
- 本线范围：只写 `target-round20/E/run-001/`（全新）与本文 REPORT；生成自编 10 题（2 纯文本 + 8 混排）的 F 碎片图文、P 单题完整截图、T 截图加可见文本，首交 `samples.json` 与 `preview.html`，独立 `answer-key.json` 仅供本地评分；不调用模型。禁止联网、系统安装、实站/个人资料/旧题图、导出会话、外发、平台写入、主程序修改、暂存提交或派子任务。

## FIRST_DELIVERY

- 时间：2027-01-01 17:31:00 +08:00（北京时间；首题 q01 三种呈现先单独渲染检查，全量渲染于约 17:30 完成）。核对时 `STATE=RUNNING`，`HEAD=BASE=724f8951…`，Study Pilot `HEAD=SP_BASE=3b1d08c8…`。
- 交付目录：`target-round20/E/run-001/`。
- 首交文件：
  - `samples.json`，11,194 字节，SHA-256 `29d173d521405e25e7b5d6785fc45ec0478de04ff8b52ddbc4b8b0048fde8c4b`；顶层仅 `version="round20-e-v1"` 与 `items`；10 项按 q01–q10 排序，每项有 `F`/`P`/`T` 三个有序块数组。所有块只含 `text` 或 `png` 一个键；`P` 均为 1 个相对 PNG 块；`T` 均为与 P 相同的单题截图 + 浏览器可见文本。
  - `preview.html`，16,388 字节，SHA-256 `a52e8c3a9039a654bf7c4c7d2ebb3c6d9efcbadbd1ad96b11666570692b9b137`；纯本地单页、内联 CSS/JS、无外链、无脚本以外资源；可逐题（q01–q10 按钮/上一题/下一题）并排查看 F/P/T 三栏，并点击图片放大；内嵌数据与 `samples.json` 完全一致，不含 answer-key 路径或答案/验算字段。
  - `answer-key.json`（本地评分专用；独立于 samples/preview），4,177 字节，SHA-256 `24c09648b06fa56e5369b6ce473e3d12227e291e31265f08462486a44bc573ff`；按 id 保存正确选项、选项文字与推导/验算；未链接进 preview，未进入 samples，不提供给被测模型。
- 内容：自编 10 道单选物理题、每题 4 个选项；纯文本为 q06、q09（F 无 PNG），其余 8 题为混排。覆盖整段图（q01 条件段整段为单张 PNG）、行内量值与单位（q02/q03/q07 等）、负指数（q01/q02/q03）、希腊字母（q03 的 λ、q07 的 ε/Ω、q08 的 Ω）、图片选项（q04 四个 v–t 图像选项）以及斜面/电路/U–I 图和分数公式碎片。答案键含数值与推导验算（如 q01 求导、q03 波速、q07 欧姆定律、q08 图像截距、q10 库仑定律），未调用模型。
- 渲染：19 个碎片 PNG、10 张单题完整截图（`images/fragments/`、`images/full/`）。全部由本机 Chrome 无头渲染本地 HTML 后按设置目标的 DOM 矩形裁剪（含 2px 白边余量；所有对象矩形完整落在视口内）；Chrome 启动时使用运行目录内独立 profile、临时目录与 `--host-resolver-rules=MAP * ~NOTFOUND`；页面只引用本目录图片/内联样式，Chrome 资源记录无 http(s)。F 块数 q01–q10：8/10/10/12/10/6/14/10/6/8；P 均为 1 张；T 文本 96/94/108/63/108/95/87/122/83/131 字符。预览已实际用无头 Chrome 打开并目检三栏并排、q01 题号/选项/公式/文字显示正常。
- 当前阻塞：无。模型对照按约定由 A 另行决定与执行，本线不调用、不等待；完整校验、尺寸/字节/耗时/缺漏报告与最终交付继续独立完成。

## FINAL_DELIVERY

**STATUS=PASS（E 线本地样本与验证完成；A 的模型对照未执行、不属本线结果）。** FINAL_DELIVERY：2027-01-01 17:36:00 +08:00。首交 `samples.json` 与 `preview.html` 自 17:31 后哈希未变；最终校验、阅读材料与清理于 17:33–17:36 完成。

### 最终交付路径

- [samples.json](../../../../target-round20/E/run-001/samples.json)（10 项，顶层 `version="round20-e-v1"`、`items`；每项 `id/F/P/T`；每个块只有 `text` 或 `png` 一键）
- [preview.html](../../../../target-round20/E/run-001/preview.html)（离线逐题并排切换、图片放大/Esc 关闭；纯本地资源，无答案）
- [answer-key.json](../../../../target-round20/E/run-001/answer-key.json)（仅本地评分；答案、选项文字、推导/验算）
- [validation.json](../../../../target-round20/E/run-001/validation.json)（结构、顺序、泄漏、尺寸/字节/耗时/裁切及预览浏览器交互证据）
- [运行目录 README](../../../../target-round20/E/run-001/README.md)（交付说明、构造与复现）
- [目检记录](../../../../target-round20/E/run-001/logs/visual-review.md) · [构建日志](../../../../target-round20/E/run-001/logs/build-log.json) · [数值验算日志](../../../../target-round20/E/run-001/logs/numeric-checks.json)
- 图片：`target-round20/E/run-001/images/fragments/`（19 个 PNG）与 `images/full/q01.png`–`q10.png`（10 张 PNG）；F 块共 94 个，F 引用 PNG 块 19 次；图像总计 424,863 字节。
- 无答案进入被测材料：samples/preview 扫描均未发现 `answer`/`answer-key`/`verification`/“答案”/“验算”/`correct` 等答案键内容，且未出现答案键的验算文本片段；`answer-key.json` 未链接进 preview。预览内嵌数据与 samples.json 完全一致。

### 尺寸、耗时与结构汇总

| 题 | 类型 | F 块 | P 宽×高 | P 字节 | T 可见文本字符 |
|---|---|---:|---|---:|---:|
| q01 | 混排（整段图） | 8 | 962×518 | 36542 | 96 |
| q02 | 混排（行内量值/单位） | 10 | 962×459 | 32262 | 94 |
| q03 | 混排（负指数/λ） | 10 | 962×450 | 29806 | 108 |
| q04 | 混排（图片选项） | 12 | 962×820 | 42056 | 63 |
| q05 | 混排（斜面图/分式） | 10 | 962×826 | 46174 | 108 |
| q06 | 纯文本 | 6 | 962×442 | 33480 | 95 |
| q07 | 混排（电路图/ε、Ω） | 14 | 962×774 | 32786 | 87 |
| q08 | 混排（U–I 图） | 10 | 962×759 | 41545 | 122 |
| q09 | 纯文本 | 6 | 962×442 | 32798 | 83 |
| q10 | 混排（库仑定律分式） | 8 | 962×509 | 39239 | 131 |

- 全量构建：19 个碎片 + 10 张整题截图 = **29 张 Chrome 无头截图**；`build-log.json` 总墙钟 **43.1116 s**（包含每张图的度量、截图与保存；其中截图调用时间碎片合计 17.3935 s、整题 9.0543 s）。首题 q01 独立探测另计 2.9402 s（`logs/first-q01-build.json`）。
- 裁切/缺漏：所有截图从 1000×4000 窗口截取后按目标 DOM 矩形外扩 2px 白边裁剪；Chrome 内部视口 974×3844；目标矩形和全部图片均落在截图边界内；无邻题；`validation.json` 中各题 `missing=[]`、`content_clipped=false`。未发现图片、选项、公式或文本缺漏。
- 结构校验：`verify_samples.py` 共 **794 项断言通过**（exit 0）：10 项顶层/块 schema、id 与顺序、P/T 同图、F 与单一内容源一致、纯文本恰为 q06/q09、混排 8 题、图片存在/非链接/PNG/尺寸/字节、题号与 A–D 顺序、T 文本与浏览器 `innerText` 快照一致、T 不含图片内公式/图形文字、无答案泄漏、无远程 URL、所有浏览器资源记录均为本地、预览交互等。
- 数值验算：`verify_questions.py` 共 **34 项通过**（exit 0）：答案键与内容源 id/选项文字一致、四个选项标签互异，并对 q01 数值求导、q02 速度、q03 波速及指数、q05 动能定理、q06 等温气体、q07 闭合电路、q08 图像截距、q09 电容器、q10 库仑定律做了独立计算；`model_calls=0`，参考答案未用模型生成。
- 预览交互（无头 Chrome 实际执行）：q01 初始（上一题禁用）、下一题到 q02、点 q04 显示 12 个 F 块且 5 张碎片 + P/T 共 7 张图全部加载、上一题回到 q03、点击 P 图打开放大层、Esc 关闭；P 与 T 的 q04 图同为 `images/full/q04.png`；所有资源为 `file://`。全部通过（见 `validation.json.preview_qa`）。
- 题面同源：F 块由 `scripts/build_samples.py` 的同一题目内容模型生成；P 由同一内容模型生成的单题 HTML 截图；T 复用 P 的同一张 PNG，并只追加该题卡浏览器 `innerText`。F 纯文本块由题面/选项原序拆出，未手改题面。
- OCR：本机未找到 `tesseract`，Python 环境无 `pytesseract`/`easyocr`/`rapidocr_onnxruntime`/`paddleocr`；未做 OCR 对照，也未新增下载/安装。

### 已知排版瑕疵（均未截断、未遮挡、未漏项）

1. q02：行内公式 `a = 2.0 m·s⁻²` 后的全角逗号落在下一行行首（“，经过…”）。
2. q04：题干“速度—时间图像”的“速度”被普通中文断行拆开（“…下列速 / 度—时间图像…”）。
3. q05：题干“高度为 h。”中的变量 `h。` 单独起一行。

以上均在 `logs/visual-review.md` 与运行 README 记录，未通过改题、补字或手工重排修正。其余 q01、q03、q06–q10 逐张目检题号/题干/选项顺序、负指数、上/下标、单位、希腊字母、分数、图选项和遮挡情况正常；9 式-like 公式碎片与图形整体可辨。q04 四个 v–t 图中 A/B/C/D 顺序正确，B 为过原点恒定正斜率；q07 电路开关、R、ε/r 标签与 q08 U–I 截距均可见。

### 失败、修复与验证投入

- 探测阶段：Chrome 窗口宽 300px 时截图未产生（后确认 Chrome 有最小内部宽）；改用 1000×4000 固定视口 + DOM 矩形裁剪，并等待输出文件稳定后成功。另一次调试脚本内联引号语法错误（未执行、未写文件）；均不影响最终产物。
- 内容/图片的初始版本与最终版本一致：没有发现需要修改题面或答案的缺陷；`answer-key.json` 中 q08 的验算措辞由口语化 `I短` 改为 `I_sc`（不改变答案）。
- 测试/验证投入约 5–6 分钟（Chrome 首题探测、独立数值校验、结构/泄漏/预览交互校验、尺寸/裁切核对与逐题目检、清理），约占本线有效工时约 15 分钟的 35%–40%，超过根规范 20% 目标；原因是首交需覆盖 10 题 × 3 种呈现 × 29 图的结构、顺序、重复、泄漏、交互与边界，并逐题目检。未做重复全量渲染或无关测试。

### 资源释放与最终状态

- 清理：删除 `work/probe`、`work/tmp`、`work/chrome-env`、`work/chrome-profile`、`work/raw`、`work/mpl`（原 Chrome profile 202 文件、约 7.0 MB）；保留 `work/html`（19 个碎片 + 10 个整题 HTML 源页，作为同源渲染证据）。运行目录最终 **74 文件、718,756 字节**。
- 未留下 Chrome 进程（按 `target-round20` 命令行筛选为 0）；未遗留临时 QA 页面；未联网、未下载/安装/上传/训练/调用模型、未接触密钥/个人资料/实站或旧题图；未改主仓旧文件、未暂存/提交/切分支/改索引。R12 只读环境 `site-packages` 29,846 文件在 STARTED 后修改数为 **0**。
- 结束核对：主仓 `STATE=RUNNING`，`HEAD=BASE=724f8951660f157541f6ceb29a8031965b17aba3`；Study Pilot `HEAD=SP_BASE=3b1d08c8edf0e51658f45ec15ca0fe113db3c31d`；SP 工作树仅保留开工前既有未跟踪 `.qc/`。`git status --short` 的其余修改/未跟踪项为并行其他线或既有工作，本线只新增本 REPORT 与 `target-round20/E/run-001/`（忽略目录）。本线未修改任何旧轮记录、正式源码、主程序或他线文件。

### 复现

见运行目录 [README](../../../../target-round20/E/run-001/README.md) 的完整命令。最小入口（仓库根目录；使用既有只读 R12 venv Python -B）：

```powershell
$py = (Resolve-Path 'target-round12\E\venv\Scripts\python.exe').Path
$env:PYTHONDONTWRITEBYTECODE = '1'
$env:PYTHONNOUSERSITE = '1'
$env:PYTHONUTF8 = '1'
& $py -B 'target-round20\E\run-001\scripts\build_samples.py'
& $py -B 'target-round20\E\run-001\scripts\verify_questions.py'
& $py -B 'target-round20\E\run-001\scripts\verify_samples.py'
```

`build_samples.py` 固定使用本机 Chrome 无头（路径 `C:\Program Files\Google\Chrome\Application\chrome.exe`）；运行时自动创建运行目录内 `work/` 浏览器隔离配置与临时目录，页面只用本地相对图片/内联样式/脚本。`--only q01` 可先只重建第一题探测。重跑后重新产生的 `work/chrome-*` 临时项应按运行 README 清理，保留 `work/html`、日志、图片与 JSON。

### 证据边界与未验项

- 本线只证明：10 道自编题、2 纯文本 + 8 混排、F/P/T 同源与字段/顺序/可见文本规则、图片完整可读、本地预览可操作、无答案泄漏、数值验算正确。**不证明**被测模型在三种输入下的准确率、错误类型、耗时或用量；该对照由 A 按登记决定与执行，本线未调用模型、未等待结果、没有模型输出或准确率结论。
- 不做真实课程/测验、个人材料、实站或旧题图；不把本合成样张等同于真实平台页面或其他字体/设备。抽样目检为人工观察，q02/q04/q05 的换行瑕疵已保留并公开；不保证所有视角下十全十美。OCR 不可用，因此未做 OCR 与原文差异。
- 预览仅在 Chrome 159 桌面 1500×1400 无头环境实测；移动端、其他浏览器、辅助技术未验。截图以 Chrome 159 无头、DSF=1、1000×4000 外部窗口（内部 974×3844）生成；其他 DPI/字体环境可复现但未逐一验证。
- 代码与生成脚本为本线一次性实验脚本，未并入正式工程、未修改旧轮 P0 或主程序；无外部依赖安装。

**STOPPED：2027-01-01 17:36:00 +08:00（北京时间）。此后本线不再写入文件。**
