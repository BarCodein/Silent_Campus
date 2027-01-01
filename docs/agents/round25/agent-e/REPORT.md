# 第 25 轮 E · 练习工作区手写导出接入 · 运行记录

- STARTED：2027-01-01 23:11:00 +08:00（北京时间；23:11:28 复核开关，23:11:43 建目录与输入摘要）。
- 开工核对：`docs/agents/round25/README.md` 独立行 `STATE=RUNNING`；`HEAD=BASE=7465a927d4a7b9a35174fb29c3e3008d5787e0bc`；周余 86%（入口登记）。
- 开工 `git status --short`：`M AGENTS.md`、`M docs/tasks/README.md`、未跟踪 `docs/agents/round25/`、`docs/architecture/source-guide.md`、`人类日志.txt`（未读）。全部保留，不清理/回退/覆盖/暂存/提交/推送。
- 输入摘要（SHA-256）：
  - `docs/agents/round25/README.md` `f0eb3c9e…`；`BASELINE.md` `16c43360…`；`DELIVERY.md` `f83d7085…`；`ACCEPTANCE.md` `b819cd82…`；`agent-e/START.md` `4eec1cb0…`
  - `docs/agents/round24/agent-e/REPORT.md` `bb902ecf…`；`target-round24/E/run-001/export-plan.md` `4370e346…`
  - `app/src/main/java/org/quietcampus/app/HandwritingRenderer.java` `bbcfaed7…`；`app/src/main/handwriting/layout_render.py` `21f03971…`
  - `desktop/src/main/java/org/quietcampus/desktop/StudyPaperPane.java` `68bed152…`；`StudyWindow.java` `b90db581…`；`WorkspaceStudy.java` `c10ca64a…`；`StudyPaper.java` `1aef5b04…`；`StudyExport.java` `a62fe1fe…`
  - `app/pom.xml` `479dbbd7…`；`desktop/pom.xml` `bbda528f…`；`AGENTS.md` `3118910d…`
- 本轮 E 写入白名单：desktop 的 `WorkspaceStudy.java`、`StudyPaperPane.java`、`StudyWindow.java`、新 `StudyHandwriting.java` 及专属 UI 组件；app 的新 `StudyHandwritingAdapter.java` 与专属测试；本 REPORT；`target-round25/E/run-001/` 新目录。**不修改 `PersonalHost.java`**；不重做字库/引擎/排版，不改 `HandwritingRenderer`。
- 许可：本轮允许复用本机已有手写引擎、A/C/E 预设、字体及便携依赖，仅在独立目录使用合成稿；禁止联网、下载、安装、上传、训练、打包、改系统设置、真实平台/个人库/账号/模型调用、派生代理、暂存/提交/推送。
- 队列：① 接口 `StudyHandwriting`、`WorkspaceStudy.handwriting()`、`StudyHandwritingAdapter.configured()` 与 A 最小接线示例；② 在原「作业与小测」增加独立手写导出（A/C/E、异步、取消、PNG/PDF 查看、保留旧导出/旧手写复选框）；③ 独立临时练习宿主与合成中英公式稿三样式对照、分页/取消/缺依赖/旧导出验证；④ 操作说明、样张、运行结果、未验项与 STOPPED。

## FIRST_DELIVERY

- 时间：2027-01-01 23:16:00 +08:00。核对 `STATE=RUNNING`、`HEAD=BASE=7465a927…`。
- 新增/修改（均为 E 白名单）：
  - [StudyHandwriting.java](../../../../desktop/src/main/java/org/quietcampus/desktop/StudyHandwriting.java)（1,144 B，`6289a203…`）：`Style {A,C,E}`、`Export(pages,pdf,manifest)`、`available()`、`start(title,body,folder,style,seed,timeout)`、`Job.done()/cancel()`。
  - [WorkspaceStudy.java](../../../../desktop/src/main/java/org/quietcampus/desktop/WorkspaceStudy.java)（6,179 B，`c1aaf487…`）：追加 `default Optional<StudyHandwriting> handwriting() { Optional.empty(); }`。
  - [StudyHandwritingAdapter.java](../../../../app/src/main/java/org/quietcampus/app/StudyHandwritingAdapter.java)（11,457 B，`e81841c1…`）：`configured()` 只读部署环境 `QUIETCAMPUS_HANDWRITING_PYTHON`、`QUIETCAMPUS_HANDWRITING_SCRIPT`、`QC_HOLOGRAPH_RUNTIME`（缓存/暂存可选 `QUIETCAMPUS_HANDWRITING_CACHE`/`STAGING`，默认 `%LOCALAPPDATA%\\QuietCampus\\Handwriting\\...`）；`available()` 只查文件存在，不启动进程；`start` 在虚拟线程写仅含标题+正文的 UTF-8 Markdown，选择不存在的 `手写导出-<时间>` 目录，调用现有 `HandwritingRenderer.render(input,job,cache,Style.valueOf(style.name()),seed,timeout)`；输出映射成 `Export`，取消转 `Future.cancel(true)`；输入摘要不改写，标题仅汉字、正文非空、拒绝首版图片行。
  - UI：[StudyHandwritingPane.java](../../../../desktop/src/main/java/org/quietcampus/desktop/StudyHandwritingPane.java)（11,152 B，`5659f047…`）；[StudyPaperPane.java](../../../../desktop/src/main/java/org/quietcampus/desktop/StudyPaperPane.java)（13,693 B，`236b85f9…`）追加独立组件并保留旧导出；[StudyWindow.java](../../../../desktop/src/main/java/org/quietcampus/desktop/StudyWindow.java)（19,347 B，`bfa481e8…`）暴露 `handwriting()`，在 `dispose/invalidateCourse` 取消活动任务。控件 ID：`study-handwriting-style`、`study-handwriting-export`、`study-handwriting-cancel`、`study-handwriting-open-pdf`、`study-handwriting-open-folder`、`study-handwriting-status`。旧 `study-export`/`study-export-pdf`/`study-hand` 不改。
  - 专属测试：[StudyHandwritingAdapterTest.java](../../../../app/src/test/java/org/quietcampus/app/StudyHandwritingAdapterTest.java)（2,049 B，`38769eb2…`）。
- A 的最小接线（**A 自行修改 `PersonalHost.study()` 的匿名 `WorkspaceStudy`**；E 未改 PersonalHost）：
  ```java
  @Override public java.util.Optional<StudyHandwriting> handwriting() {
      return StudyHandwritingAdapter.configured();
  }
  ```
  确认用户未选中其他来源/工作区时，适配器不暴露解释器/脚本路径给桌面。部署方需在启动环境设置上述三个必需变量；未配置时 `configured()` 为空，桌面显示不可用手写区，旧导出仍可用。
- 验证：隔离 BASE 副本（`target-round25/E/run-001/build/repo`）离线构建 `mvnw -o -pl app -am test -Dtest=StudyHandwritingAdapterTest -Dsurefire.failIfNoSpecifiedTests=false` → **BUILD SUCCESS，2/2 pass**（17.419 s；日志 `logs/build-adapter-test.log`）。首次构建失败为多模块 surefire 参数写法（`-DfailIfNoTests` 不适用），改用 `-Dsurefire.failIfNoSpecifiedTests=false` 后通过。
- 当前阻塞：无。下一步：独立运行时副本与临时练习桌面宿主跑真实 A/C/E 合成稿，核对旧导出/缺依赖/取消，并完成操作说明与最终报告。

## FINAL_DELIVERY

**STATUS=PASS（E 线范围：接口、适配器、独立桌面 UI、临时练习宿主真实手写导出、缺依赖/取消与旧导出保留均完成；正式 `PersonalHost` 接线与 A 的真实应用验收未执行）。** FINAL_DELIVERY：2027-01-01 23:21:00 +08:00。

### 最终核对、产物与摘要

- 23:20:50 核对：`STATE=RUNNING`，`HEAD=BASE=7465a927d4a7b9a35174fb29c3e3008d5787e0bc`。入口 README 摘要由 `f0eb3c9e…` 变为 `f9fe6ba9…`（A 并行维护），开关仍 RUNNING；本线未改入口。结束 `git status --short` 中他线的 app/plugins/docs 改动全部保留；本线只改 E 白名单源码并在运行目录/REPORT 写入。**未改 `PersonalHost.java`**。
- 正式源码（SHA-256，均与首交时一致）：[StudyHandwriting.java](../../../../desktop/src/main/java/org/quietcampus/desktop/StudyHandwriting.java) 1,144 B `6289a203…`；[StudyHandwritingPane.java](../../../../desktop/src/main/java/org/quietcampus/desktop/StudyHandwritingPane.java) 11,152 B `5659f047…`；[WorkspaceStudy.java](../../../../desktop/src/main/java/org/quietcampus/desktop/WorkspaceStudy.java) 6,179 B `c1aaf487…`；[StudyWindow.java](../../../../desktop/src/main/java/org/quietcampus/desktop/StudyWindow.java) 19,347 B `bfa481e8…`；[StudyPaperPane.java](../../../../desktop/src/main/java/org/quietcampus/desktop/StudyPaperPane.java) 13,693 B `236b85f9…`；[StudyHandwritingAdapter.java](../../../../app/src/main/java/org/quietcampus/app/StudyHandwritingAdapter.java) 11,457 B `e81841c1…`；[StudyHandwritingAdapterTest.java](../../../../app/src/test/java/org/quietcampus/app/StudyHandwritingAdapterTest.java) 2,049 B `38769eb2…`。
- 交付说明：[DESKTOP.md](../../../../target-round25/E/run-001/DESKTOP.md)（7,696 B，`266c48aa…`）含 A 最小接线、部署环境变量、桌面操作、支持子集、验证与未验。样张：`samples/{A,C,E}/` 各 5 张 `page-N.png`（1536×2048）、`document.pdf`、`manifest.json`；[samples/index.html](../../../../target-round25/E/run-001/samples/index.html)（2,682 B，`c6460ea1…`）可本地浏览三样式对照；合成源 [samples/source.md](../../../../target-round25/E/run-001/samples/source.md)（2,584 B，SHA `34b84ee5…`，与三份 manifest `inputSha256` 完全一致）。PDF 摘要：A `0dc95af5…`、C `7382f90c…`、E `f9eccc9e…`。临时宿主源码在 `harness/StudyHandwritingCheck.java`，日志 `logs/`。清理后运行目录 35 个文件、15,643,883 字节；`build/` 与 `work/`（runtime 副本、缓存、暂存、UI 输出）已删除。

### 验证结果（实际本机、合成稿）

- **构建/测试（L0/L1，隔离 BASE 副本）**：离线 `mvnw -pl app -am test -Dtest=StudyHandwritingAdapterTest -Dsurefire.failIfNoSpecifiedTests=false` → BUILD SUCCESS、2/2；最终 `StudyHandwritingAdapterTest` 2/2、原有 `HandwritingRendererTest` 2/2、原有 `StudyPaperTest` 14/14 全过（`logs/build-tests-final.log`，总 10.211 s；首次适配构建 17.419 s）。`HandwritingRendererTest`/`StudyPaperTest` 是未改动旧能力的回归；旧“手写风格”复选框本身未单独点击，但旧 `StudyPaper` 笔迹字体与旧导出的测试通过。
- **真实桌面临时练习宿主（L1/临时宿主，非正式 PersonalHost）**：`StudyWindow` + 真实 `StudyHandwritingAdapter.configured()` + `layout_render.py` 经原「作业与小测」窗口，A/C/E 同稿各 5 页（`logs/ui-A/C/E.log`），逐页 PNG 1536×2048、PDF 5 页、manifest 页序一致（`logs/verify-samples.log`，`VERIFY_OK`）；三套首图 SHA 前缀 `a962ba36…`/`193b2a7d…`/`6fc619be…` 不同；manifest `style`、`seed=0`、`inputSha256`、`han=824`、`formula=2`、`image=0`、`fallbacks=0` 已核对；`wallSeconds` 约 A 24.64、C 35.03、E 22.63 s。目检 A/C/E 第 1 页及 C 第 2 页，中文手写、标题、分页与 `x²+y²=z²` 清楚、未越界。
- **旧导出与异常场景**：C 运行中同一窗口实际点击旧「排版预览」→「导出 PNG」→「导出 PDF」成功（1240×1754 PNG 与 `%PDF-`，`old_export=true`）；未设部署环境时新控件显示“不可用”并禁用，旧 PNG/PDF 仍成功；慢作业桩下点击取消后状态含取消、无手写输出目录、新导出禁用，旧 PNG/PDF 仍成功（`logs/ui-missing.log`、`ui-cancel.log`）。打开 PDF/文件夹按钮在成功后启用，但本轮未点击默认系统打开器，也未触发 Desktop 不可用分支。
- **首次失败**：① Maven 第一次因 `-DfailIfNoTests=false` 不识别多模块 surefire 过滤而失败，改为 `-Dsurefire.failIfNoSpecifiedTests=false` 后通过；② 首次 JavaFX 调用因 PowerShell 将 `-Dfile.encoding=UTF-8` 拆作错误参数导致 `ClassNotFoundException`，去掉该参数后通过。两次均为命令写法问题，不是产品代码失败；成功日志覆盖了对应的早期失败输出，失败原因在此保留。

### 实耗、限制与释放

- STARTED 23:11:00，FINAL 23:21:00，连续有效约 10 分钟（实现/隔离构建/真实运行/验证/说明与补记）；无等待、无联网、无模型调用、无外部平台；测试与构建为秒级至 20 秒级，未做全量回归。真实 runtime 副本从已有 `target-round17/C/runtime-001` 复制到本线 work 后使用，已随 work 删除；旧 runtime、旧环境、个人库未改。
- **限制/未验**：未在正式 `PersonalHost`/个人工作区运行（A 修改后需按 DESKTOP §1 接线并复验）；未运行完整 `StudyWindowCheck`；取消仅用慢作业桩验证 UI，真实引擎中途取消的进程/暂存清理未验；深层依赖逐项缺失、真实用户 Markdown/图片/任意 TeX、其他字体/DPI/移动端未验；打开 PDF/文件夹默认系统 opener 未点击；本轮只改 E 白名单，POM/公共接口/数据库/引擎/旧导出逻辑未改；未打包第三方资产。入口 README 已由 A 并行更新；工作树其他改动全部保留。
- 本轮无后台任务/服务；5 次临时 JavaFX 测试进程均正常返回退出码 0；未启用或接入正式个人工作区。仅本线运行目录与 REPORT 被写入，未暂存、提交、推送或派生代理。

**STOPPED：2027-01-01 23:21:00 +08:00（北京时间）。此后本线不再写入文件。**
