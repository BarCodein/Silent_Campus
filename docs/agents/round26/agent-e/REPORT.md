# 第 26 轮 E · 手写引擎与练习导出离线重构 · 运行记录

- STARTED：2027-01-02 01:02:00 +08:00（北京时间；01:01:58 复核开关，01:02:15 建目录与输入摘要）。
- 开工核对：`docs/agents/round26/README.md` 独立行 `STATE=RUNNING`；`HEAD=BASE=f245e85af482a36370a468599ba971426a9c6c2c`。未读取 `人类日志.txt`、个人库或旧实站资料。
- 开工 `git status --short`：`M AGENTS.md`、`M docs/tasks/README.md`、未跟踪 `docs/agents/round26/`、`docs/architecture/source-guide.md`、`人类日志.txt`。全部保留；不暂存、提交、推送、切分支或重置。
- 输入摘要（SHA-256）：`docs/agents/round26/README.md` `e6a09359…`；`BASELINE.md` `d97bb206…`；`DELIVERY.md` `9af2241c…`；`ACCEPTANCE.md` `41f51dfd…`；`agent-e/START.md` `91eaa196…`；`AGENTS.md` `079bbc17…`；`docs/architecture/p1.md` `3a092785…`；`docs/tasks/README.md` `edb27f50…`；`HandwritingRenderer.java` `bbcfaed7…`；`StudyHandwritingAdapter.java` `01de0024…`；`HandwritingRendererTest.java` `e2e98570…`；`StudyHandwritingAdapterTest.java` `38769eb2…`；`layout_render.py` `21f03971…`。
- 本轮 E 写入范围：app 的 `HandwritingRenderer`、`StudyHandwritingAdapter` 及各自测试；新增 `HandwritingExport*` 及其测试；desktop 的 `StudyHandwritingPane`（不改）；桌面契约/第三方脚本/其他导出器只读；`PersonalHost` 不改。构建只在 `target-round26/E/run-001/` 的 BASE 隔离副本。
- 授权：可只读复用本机已有手写引擎、A/C/E 预设与便携依赖；仅自编中文+数学公式合成稿；仅本线新任务取消/超时；禁网络、下载、安装、打包、个人库、实站、模型、代理、暂存/提交/推送。
- 队列：P0 先核对并拆分；P1 三种真实样式同稿与取消/超时；P2 有收益时测缓存与整理部署/主观作业接口，随后冻结、复验、STOPPED。

## READY · P0/P1/P2 交付（STATUS=PARTIAL）

**STATUS=PARTIAL**：P0 拆分、P1 合成稿三样式/旧导出/正常取消与超时（运行中 JVM）均通过，P2 缓存与部署/主观作业说明完成；但发现“取消后宿主立即退出 JVM”会因虚拟线程为守护线程导致本次子进程/暂存清理不保证，本轮未改生命周期实现，需后续处理。

### P0 职责拆分（保留全部现有签名）

| 职责 | 仍由谁负责 | 本轮变化 |
|---|---|---|
| 配置发现/可用性 | `StudyHandwritingAdapter.configured()` 与构造时 `filesAvailable()`（环境变量、runtime/py/脚本/缓存目录检查） | 保留；`configured()` 签名不变，缺配置返回 `Optional.empty()`，旧导出不受影响 |
| 渲染请求 | 新增 `HandwritingExportRequest.markdownFor(title,body)`：只做标题汉字/正文非空/不含图片行检查、H1 拼接与换行规范化 | 从适配器移出；适配器保留 `markdownFor` 委托仅兼容现有 `StudyHandwritingAdapterTest` |
| 进程生命周期 | `HandwritingRenderer.render(input,job,cache,style,seed,timeout)`：配置/输入检查、创建新 job、子进程与环境、超时/中断、子进程树终止、输入摘要复核 | **未改行为/签名**；`verify` 委托给独立产物类；原 `HandwritingRendererTest` 2 项仍然验证 |
| 产物检查 | 新增 `HandwritingExportArtifacts.verify(out,digest,style,seed)`：目录真实父级、manifest ≤1MiB、inputSha/styleseed/page 连续顺序、PNG 1536×2048、PDF `%PDF-` | 从 `HandwritingRenderer` 抽出；`HandwritingRenderer.verify` 保留原 package 签名并委托 |
| 发布/任务状态 | `StudyHandwritingAdapter.AdapterJob`：输入暂存、作业目录命名、Future 映射、取消透传、成功后交付 `pages/pdf/manifest`；`StudyHandwritingPane` 展示与打开按钮 | 未改接口/UI；`StudyHandwriting`、`WorkspaceStudy.handwriting()`、`StudyHandwritingAdapter.configured()`、`HandwritingRenderer.render` 均原样 |

新增源码与测试（冻结副本在 `target-round26/E/run-001/frozen/`，`frozen/SHA256SUMS.txt`）：

- [HandwritingRenderer.java](../../../../app/src/main/java/org/quietcampus/app/HandwritingRenderer.java)（4,795 B，`b88e6d7e…`，约 90 行）；[StudyHandwritingAdapter.java](../../../../app/src/main/java/org/quietcampus/app/StudyHandwritingAdapter.java)（10,784 B，`62c0b703…`，约 217 行）；新增 [HandwritingExportArtifacts.java](../../../../app/src/main/java/org/quietcampus/app/HandwritingExportArtifacts.java)（2,955 B，`52d0503a…`，51 行）；[HandwritingExportRequest.java](../../../../app/src/main/java/org/quietcampus/app/HandwritingExportRequest.java)（1,381 B，`56108792…`，24 行）。
- 复用未改：[HandwritingRendererTest.java](../../../../app/src/test/java/org/quietcampus/app/HandwritingRendererTest.java)（2,625 B，`e2e98570…`）；[StudyHandwritingAdapterTest.java](../../../../app/src/test/java/org/quietcampus/app/StudyHandwritingAdapterTest.java)（2,049 B，`38769eb2…`）。新增 `HandwritingExportArtifactsTest`（1,562 B，`2e01a870…`）与 `HandwritingExportRequestTest`（577 B，`dd74675c…`）。无删除文件。
- 隔离 BASE 副本命令：`mvnw -o -B -ntp -Dmaven.repo.local=D:\codes\SilentCampus\.local\m2 -pl app -am test -Dtest=HandwritingRendererTest,StudyHandwritingAdapterTest,HandwritingExportArtifactsTest,HandwritingExportRequestTest -Dsurefire.failIfNoSpecifiedTests=false` → **BUILD SUCCESS，6/6**（`HandwritingRendererTest` 2、`StudyHandwritingAdapterTest` 2、两个新拆分测试各 1；`logs/build-tests.log`，18.254 s）。`git diff --check` 对两份正式修改文件通过。
- 首次失败仅检查器侧：生命周期 `LifecycleCheck` 第一次在 `start` 后立即 `onlyJob` 遇到目录未建；第二次取消时检查器错误期待 `ExecutionException` 而 `CompletableFuture.get()` 抛 `CancellationException`。日志 `logs/lifecycle-double-first-failure.log`、`logs/lifecycle-double-second-failure.log` 保留；第三次通过。P0 构建/测试无失败。

### P1 真实引擎（合成稿；本线隔离目录）

- 隔离副本 `build/repo` + 桌面临时练习宿主 `harness/StudyHandwritingCheck.java`（从第 25 轮本线测试工具复制，仅作为本线测试，不写入共享源码）；真实 runtime 从已有 `target-round17/C/runtime-001` 复制到本线 `work/runtime`，缓存/暂存/输出均在 `work/`；未写共享缓存或其他任务。使用 `target-round14/E/run-001/venv/Scripts/python.exe` 与现有 `layout_render.py`、A/C/E 预设。
- 合成源 [samples/source.md](../../../../target-round26/E/run-001/samples/source.md)（2,584 B，SHA `34b84ee5…`）：标题「手写练习对照」、30 段汉字合成正文、2 个独立公式（`x^2+y^2=z^2`、`\frac{a}{b}+\sqrt{x}`）；三样式 `seed=0`，输入摘要均与 manifest `inputSha256` 完全一致。
- 结果（`logs/ui-C1.log`、`ui-A.log`、`ui-E.log`、`ui-C2.log`、`verify-samples.log`）：

| 样式/运行 | PNG 页 | PDF 页 | PNG 尺寸 | manifest 页序/输入摘要/style/seed | 汉字/公式/图/fallback | wallSeconds | cacheHits/Misses |
|---|---:|---:|---|---|---|---:|---|
| A | 5 | 5 | 5×1536×2048 | 一致 | 824/2/0/0 | 22.457 | 0/64 |
| C（C1） | 5 | 5 | 5×1536×2048 | 一致 | 824/2/0/0 | 30.726 | 0/64 |
| C（C2 重开） | 5 | 5 | 5×1536×2048 | 一致；首图 SHA 与 C1 相同 | 824/2/0/0 | 16.625 | 64/0 |
| E | 5 | 5 | 5×1536×2048 | 一致 | 824/2/0/0 | 30.837 | 0/64 |

- A/C/E 首图 SHA-256 前缀分别为 `a962ba36…`、`193b2a7d…`、`6fc619be…` 互不相同；与第 25 轮同输入结果一致。C 页 2 已目检 `x^2+y^2=z^2` 完整、无越界；A/C/E 各 5 页中文手写与前几页分页完整。样张在 `samples/{A,C,E}/`（各 5 PNG + `document.pdf` + `manifest.json`），源稿与 `samples/` 共 22 文件；未做任意 Markdown/TeX/图像/移动端目检。
- 旧导出保留：C1、C2 及 `missing`/`cancel` 场景实际点击旧「排版预览」→「导出 PNG」→「导出 PDF」成功（`logs/ui-missing.log`、`ui-cancel.log`，均 `old_export=true`）；缺依赖时新控件禁用、旧导出仍成功。旧“手写风格”复选框未改。

### P1 取消/超时生命周期（测试替身，独立于真实引擎）

- `harness/fake_renderer.py` 是测试替身（非引擎）：在 job/work 写自身与子进程 PID，然后休眠 300 秒。`harness/LifecycleCheck.java` 通过真实 `StudyHandwritingAdapter.configured()` 启动本线 job（输出、缓存、暂存在本线 work），分别以 3 秒超时和立即取消验证。第三次运行（`logs/lifecycle-double.log`，`LIFECYCLE_TEST_DOUBLE_OK`）：
  - 超时：`done` 以 IOException 失败；父子 PID 均不存活；已有 `existing.txt` 内容不变；未发布 `output/manifest.json`；暂存输入目录被清理（staging 0）。
  - 取消：`done` 以 CancellationException 结束；等待后父子 PID 均不存活；已有文件保留；未发布 manifest；暂存输入按设计保留（staging 1 个 `input-*`），不误删其他目录。
- **异常边界发现（未修）**：第二次失败运行中检查器未捕获异常导致测试 JVM 立即退出，留下本线 4 个替身 python 子进程及 `work/lifecycle-2` 临时目录占用；只读定位后仅按 `target-round26/E/run-001` 命令行与 `time.sleep(300)` 精确结束这些本线进程，再删除本线 work。正常存活 JVM 的取消/超时清理通过；但“取消后宿主立刻退出”时，`HandwritingRenderer` 的虚拟线程为 daemon，清理 finally 不保证执行。此风险需后续在宿主层处理（例如可等待的 worker/关闭顺序），本轮未改生命周期实现，也未宣称应用退出时必然无遗留进程。

### P2 缓存、依赖与后续接口

- 同稿重开：C 第二次（C2）`cacheHits=64, cacheMisses=0`，wallSeconds 30.726→16.625 s；首图 SHA 与 C1 相同，5 页与 PDF/清单一致。A/E 各为独立样式键，本线库中未预热各自缓存（hits 0/misses 64）。缓存只写本线 `work/cache`，已随 work 清理，不触碰共享缓存。
- 依赖与可移植部署：沿用已有便携 Python（R14 venv；Pillow/PyMuPDF/pypandoc/Holograph/TeX 等历史环境）、`QC_HOLOGRAPH_RUNTIME` 受控副本与仓库相对 `tools/handwriting` 布局；本轮真实验证只使用上述本线副本。`StudyHandwritingAdapter.configured()` 需要部署环境 `QUIETCAMPUS_HANDWRITING_PYTHON`、`QUIETCAMPUS_HANDWRITING_SCRIPT`、`QC_HOLOGRAPH_RUNTIME`，可选缓存/暂存路径；缺任一则返回空、旧导出保持。便携部署仍需固定脚本/工具/运行副本布局与许可（Holograph 代码 MIT、预设/符号数据 CC BY-NC-SA 4.0、PyMuPDF AGPL-3.0、pandoc GPL、TinyTeX/字体等按第 24 轮清单另行核对），本轮不打包第三方资产、不改系统设置。
- 以后接主观作业的最小接口建议（本轮不实现）：保留 `StudyHandwriting` 不动；新增 `HandwritingExportAssignmentRequest`，输入最小为 `title + List<Block>`，`Block` 仅 `Text(String)`/`Formula(String)`/`Image(String localKey)`，`localImages` 用本线隔离目录中的本地普通文件（拒绝网络/绝对路径/越界）；由它生成受支持的 Markdown 后复用现有 `HandwritingRenderer.render` → `HandwritingExportArtifacts.verify` → `Export(pages,pdf,manifest)` 与 `Job` 取消语义。平台附件上传/交作业不属于该导出接口。

### 冻结清单、实耗与释放

- 冻结副本目录 `target-round26/E/run-001/frozen/` 共 8 个源码/测试副本与 `SHA256SUMS.txt`（1,088 B，`682441d3…`）；上面的 SHA 为当前文件冻结值。工作树只改 E 文件（`HandwritingRenderer.java`、`StudyHandwritingAdapter.java` + 4 个新增类/测试）；新增/删除：新增 4 个文件，删除 0。其它线源码、POM、脚本、PersonalHost、StudyHandwritingPane 未改。
- 运行目录清理后共 46 个文件、15,642,120 字节：`frozen/`、`harness/`、`logs/`、`samples/`、`samples/source.md`；`build/` 与 `work/`（隔离副本、runtime 副本、缓存、暂存、输出）已删除。清理时只结束并确认本线遗留测试替身进程为 0；未改共享缓存或其他任务。未联网、下载、安装、打包、模型或实站访问，未暂存/提交/推送。
- STARTED 01:02，FINAL 01:09（北京时间）；连续有效约 7 分钟（隔离构建 18.254+20.840 s、真实三样式+重开约 2 分钟、普通过程与取消/超时验证/记录约 2 分钟、无等待）。测试与构建为秒级，未做全量回归。
- 未验：正式 `PersonalHost` 接线/个人工作区、真实引擎中途取消（本轮真实引擎只跑正常三样式；生命周期取消/超时用测试替身）、应用关闭顺序下的进程回收、任意 Markdown/TeX/图片/公式变体、桌面打开器点击、完整 `StudyWindowCheck`、其它机器/DPI/字体、打包/许可；这些均保留为待验。

**STOPPED：2027-01-02 01:09:00 +08:00（北京时间）。此后本线不再写入文件。**
