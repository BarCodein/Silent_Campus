# 第一阶段（第 24 轮）DPSK E · 手写导出接入准备 · 运行记录

- STARTED：2027-01-01 22:38:00 +08:00（北京时间；22:38:17–22:38:45 完成开工核对与目录创建）。
- 开工核对：`docs/agents/round24/README.md` 独立行 `STATE=RUNNING`；主仓 `git rev-parse HEAD=BASE=62f8289e4e3690244a50df23d0bd6ddfa8248802`。周余 86%（入口登记，A 维护）。
- 开工 `git status --short` 已查：`M AGENTS.md`、`M docs/tasks/README.md`、未跟踪 `docs/agents/round24/`、`docs/architecture/source-guide.md`、`人类日志.txt`。全部保留；不清理、不回退、不覆盖、不暂存、不提交、不推送。未读取 `人类日志.txt`、个人库或旧实验资产。
- 输入摘要（SHA-256，开工 22:38:45 核对）：
  - `docs/agents/round24/README.md` `beb344f7aba12c20547b9da33c7ee54f7353704f1f2e871bbd23ad9344a32cde`
  - `docs/agents/round24/BASELINE.md` `711229069fe1ff9ef07ac6a328060fe0beb99e1a5186990126434f66c16026f4`
  - `docs/agents/round24/DELIVERY.md` `3e375ecab3c004eec29fd68813969aa72c50b837557270807b24f6c072be3a2a`
  - `docs/agents/round24/ACCEPTANCE.md` `168ef756b7102908a2b19d903a0e7c9829e832e725c8fd8d7d0db445230e9367`
  - `AGENTS.md` `6eb7501a09bfb387424f83e156da385dbd13232d60151a270ed7d90d531e97d9`
  - `docs/architecture/p1.md` `3a092785ef7f5574bf71c95b2165cd2b837f3ea6f0ddbf0c2e9ff59f315280af`
  - `docs/tasks/README.md` `60a609f491bcd80cc91eb0acb6dff3c77fe92520457e12815dc3be0778f10ff3`
  - `docs/agents/round17/agent-a/REPORT.md` `8294a230c8274b5b41710603bd2de88b208777e97cb487e7d0988438e29e40a5`
  - `app/src/main/java/org/quietcampus/app/HandwritingRenderer.java` `bbcfaed77348b1b5c166682f12749adea521b856dad394d1fba04926e6f04d8a`
  - `app/src/test/java/org/quietcampus/app/HandwritingRendererTest.java` `e2e9857034e7d2015f716e122b8bad4d4db7c4a0a164a75cb46d43b1254ae87e`
  - `app/src/main/handwriting/layout_render.py` `21f0397191ed488dd556510395a1f259d8b20438b6f5f19285ee821bf9b2963d`
  - `desktop/src/main/java/org/quietcampus/desktop/StudyExport.java` `a62fe1fec9a0bb0dfc762359a2d76964bf8af9316d40f887d39d68735111f872`
  - `desktop/src/main/java/org/quietcampus/desktop/StudyPaperPane.java` `68bed15205fe494c95079a4466984970b1a87526884f75872f1950b0867afeb8`
  - `desktop/src/main/java/org/quietcampus/desktop/WorkspaceStudy.java` `c10ca64addd049bc99746e38aa142b120e8ffdcaed51d0bb91269cf741d07368`
- 范围：只写 `target-round24/E/run-001/` 新目录与本 REPORT。只读已跟踪源码和文档；不运行应用、构建、测试、脚本、模型或字体；不读真实作业、个人库、旧实验资产或 `人类日志.txt`；不改源码/界面，不做界面接入；不联网、不安装、不访问实站/账号、不模型外发、不真实写入、不派生代理、不暂存/提交/推送。
- 队列：① 只读追踪 `HandwritingRenderer.render`、桌面导出调用点、`app/src/main/handwriting/` 脚本与第 17 轮验收，先交“已接入/缺失”状态文档；② 交 `export-plan.md`（合成 Markdown → A/C/E 三样式 → Future<Export> PNG/PDF/manifest 的最短桌面流程，取消、缺依赖、输出查看、原导出保留、下阶段最小验收与所需许可）；③ 静态交叉核对引用、版本、限制与报告；不设计新引擎。

## FIRST_DELIVERY

- 时间：2027-01-01 22:43:00 +08:00（北京时间）。核对时 `STATE=RUNNING`，`HEAD=BASE=62f8289e4e3690244a50df23d0bd6ddfa8248802`。
- [status.md](../../../../target-round24/E/run-001/status.md)：19,717 字节，SHA-256 `3a6b7c572c74f8c9e38ed9efc1eb909c0c3deb49d2bd7f41258442304770dbfa`。先交“已接入与缺失”。
- 关键结论：
  - **已有宿主级实现**：`HandwritingRenderer` 在 app（A/C/E、`render(input,job,cache,style,seed,timeout) → Future<Export>`、新作业目录、输入摘要与输出验证、超时/中断强制终止）；`layout_render.py` 提供对应工作脚本（Holograph 墨迹、D Cache、E parse/paginate、Pillow 排版、PyMuPDF 合成、manifest）；第 17 轮 A 报告记录了三样式/缓存/分页/取消历史联测。
  - **尚无产品级接入**：按 BASE 全仓只有 `HandwritingRenderer` 自身与其单测引用它；桌面 `StudyPaperPane` 的旧 `study-export`/`study-export-pdf` 走 `StudyExport`（旧 1240×1754 A4），`study-hand` 只是旧字体布尔值，与手写渲染器无关。无 `WorkspaceStudy`/`WorkspaceHost` 能力、无配置、无按钮/样式选择/进度/取消/输出查看/新测试。
  - **关键限制**：Java 丢弃脚本 stderr，只留固定 `IOException`；`QC_HOLOGRAPH_RUNTIME` 仅由脚本读环境（默认回退旧 ignored 目录），app/launcher 无配置；`layout_render.py` 依赖仓库相对 `tools/handwriting`、Pillow、PyMuPDF、Holograph/TeX/pandoc；组合 Markdown 子集很窄（先导 H1、汉字正文/标题、独立 `$$`、相对 PNG，不支持行内 `$…$`、ASCII 正文、列表/表格等）。第 17 轮报告明确该组件未接桌面、未打包第三方依赖、未验真实作业/自动清理。
  - **当前工作树变化**：他线已并行修改 `PersonalHost.java`、`WorkspaceView.java` 等；本线引用这些装配点时仅取 `git show HEAD:` 的 BASE 行号并明确标注，未读未提交差异以外的内容、未覆盖或回退他线文件。与本线手写/导出相关的源码文件核对时均与 BASE 一致。
- 当前阻塞：无。未运行应用、模型、字体或脚本；未下载/安装；下一步交 `export-plan.md`（最短桌面接入、取消/缺依赖/输出查看/旧导出保留、最小验收与资源许可），随后做静态核对并封版。

## FINAL_DELIVERY

**STATUS=PASS（手写导出接入准备文档完成；只读静态设计，未实现、未运行、未接界面）。** FINAL_DELIVERY：2027-01-01 22:47:00 +08:00。

### 最终核对与输入版本

- 封版前 22:46:32–22:46:39 复核：入口独立行 `STATE=RUNNING`；主仓 `git rev-parse HEAD=BASE=62f8289e4e3690244a50df23d0bd6ddfa8248802`。
- 入口 `README.md` 在执行期间由 A 并行更新实站/使用登记（新增“配对”行、修订历史卷/新测验条件等），摘要由 `beb344f7…` 变为 `aae5d1e6…`；只读复核确认 E 线仍为“现有手写导出宿主的接入准备”，`STATE=RUNNING`，无停止通知。`BASELINE.md`、`DELIVERY.md`、`ACCEPTANCE.md`、`AGENTS.md`、`docs/architecture/p1.md`、`docs/tasks/README.md`、第 17 轮 A 报告及手写/导出相关源码摘要与开工核对一致。本线未修改入口或这些文件。
- 结束 `git status --short` 共 18 行：他线的未提交修改（`CourseConnectorHost`、`LiveMoocExercise`、`PersonalHost`、`WorkspaceCourses`、`WorkspaceView`、插件与测试等）、并行更新、既有未跟踪基线与 `docs/agents/round24/`。`target-*/` 由既有 `.gitignore:12` 忽略；本线运行目录不出现在 `git status`。全部既有/并行改动保留，未暂存、提交、推送、切分支或回退。

### 最终产物

| 产物 | 字节 | SHA-256 |
|---|---:|---|
| [status.md](../../../../target-round24/E/run-001/status.md) | 19,859 | `e1047a93ef154d7ce4f67bbb1e34ea4b61af217af9e4953d5e309da31f289341` |
| [export-plan.md](../../../../target-round24/E/run-001/export-plan.md) | 35,113 | `4370e34621bec9b98aea50bfe26052940867359aa7844e79f72038594f9c13dd` |

- `status.md` 先交（22:43；首版 19,717 字节、SHA-256 `3a6b7c57…`），随后只修正了 `HandwritingRenderer` 提及范围与精确证据表述，最终摘要如上。它给出已接入/存在的 `HandwritingRenderer`、`layout_render.py`、旧 `StudyExport/StudyPaper` 与模块装配，逐项列 M1–M9 缺失与影响、组合 Markdown/运行/隐私边界。
- `export-plan.md` 为静态接入计划（文件名与接口名为建议）：保留现有 `HandwritingRenderer.render(input, job, cache, style, seed, timeout) → Future<Export>` 不新设计引擎；desktop 定义窄 `StudyHandwriting`（Style A/C/E、Export、Job、available/start），`WorkspaceStudy` 增加默认 `handwriting()`，app 侧薄适配器在后台把标题/正文写成 Markdown 临时文件并调用现有 renderer；`StudyPaperPane` 追加式控件、样式选择、异步结果、取消与查看；详细说明输入子集、取消/超时/缺依赖/输出查看/旧导出保留/清理边界；列下一步改动清单、本机依赖与许可未知项（Holograph 代码 MIT、预设/符号数据 CC BY-NC-SA 4.0、PyMuPDF AGPL-3.0、pandoc GPL、TinyTeX/TeX/字体与 Pillow 等未全审计、未打包）、V1–V10 最小验收、所需许可。**本次没有源码或界面接入。**

### 验证、复现与实耗

- **验证级别：静态文档核对**。本轮不允许运行应用、模型、字体或脚本；未编译、未运行任何测试/引擎/脚本、未做真实输出。检查了逐文件 SHA、`git grep`/BASE 引用、Markdown 相对链接与 UTF-8：`status.md` 21 个本地链接、`export-plan.md` 15 个本地链接均可达（内联代码中的 `![说明](相对.png)` 示例不计为链接），无替换字符 U+FFFD；所有断言以 BASE 源码行号/第 17 轮报告为据。
- **复现（只读）**：在仓库根用 `Get-FileHash` 核对上表摘要；读取两份产物；蓝图/源码证据可按 status.md 的显式行号重读。下一阶段的 Java/Python 验收命令与断言见 export-plan.md §8；本轮没有可执行复现（也不应有）。
- **实耗**：STARTED 22:38:00；FIRST_DELIVERY 22:43:00；FINAL_DELIVERY 22:47:00，连续有效约 9 分钟；无等待、无轮询、无实站/模型/构建耗时。没有运行测试，故无测试工时占比；文档链接/哈希核对为秒级。

### 限制、未验与失败边界

- **不越界声明**：本线只完成接入准备与边界盘点；没有实现可直接运行的桌面功能，没有验证编译、运行、真实导出、视觉质量或用户可用路径。第 17 轮报告的本机 A/C/E/D/E 布局/取消证据是历史记录，不是当前桌面接入或新测试的证据。
- **关键未决**：① 桌面模块不能 import app，需 A 批准并合并上述窄桥；`PersonalHost.java`、`WorkspaceView.java` 等已有并行改动，实施须以当时版本重读、追加，不覆盖。② 现有 `Future` 取消只立即可见取消，不暴露工作线程/子进程彻底退出；首版计划因此保守限制取消后在该窗口不再发新手写任务，进程退出须下阶段实测。③ Java 丢弃脚本 stderr，缺依赖与不支持输入只能给固定失败提示，精确分类需另批宿主改进。④ 脚本子集窄于当前编辑器（ASCII/行内公式/列表/表格等会拒绝或需引擎拒绝），首版只对符合子集的合成稿验证，不静默改写。⑤ 未确认当前本机 R14 venv/R17 runtime 的可用性与完整来源；依赖许可按已审历史文档整理，仍存在 Pillow/TeX/部分 Python 包的许可不清与非商业/AGPL/GPL 分发风险，不是法律意见。⑥ 未打包、未下载、未处理真实作业、未做缓存/临时文件自动清理；真实使用前还需资源许可（见 export-plan §9）。
- **失败边界**：没有运行失败可报；静态核对中曾发现并修正文档笔误/引用范围，不涉及源码或运行结果。若后续实现与计划接口/行为不符，先按 A 的现场证据修正计划并报告，不将本计划当作实现完成。

### 资源释放与 STOPPED

- 本线仅写入 `target-round24/E/run-001/`（`status.md`、`export-plan.md` 两个文件）与本 REPORT；运行目录被既有 `target-*/` Git 忽略规则忽略。未写主程序、插件、POM、公共接口、数据库、旧轮或他线文件；未暂存/提交/推送/切分支；未派生子代理。
- 未联网、下载、安装、运行应用/模型/字体/脚本，未访问个人库、真实作业、旧实验资产或 `人类日志.txt`；只读使用本机已跟踪源码/文档与第 17 轮报告，旧 runtime 路径只做存在性元数据检查（未读内容）。无后台作业、进程、服务、临时文件或缓存生成。
- 下一阶段必须先获得 A 对新实现范围、运行引擎/写隔离目录、本机依赖复用、界面测试、真实内容保留与打包/许可的分别许可（export-plan §9）；本 REPORT 与两份文档封版，等待 A 决定后续。

**STOPPED：2027-01-01 22:47:00 +08:00（北京时间）。此后本线不再写入文件。**
