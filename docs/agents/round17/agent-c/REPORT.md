# C · 第十七轮交付记录

- STARTED　2027-01-01 01:08（北京时间）。唯一开关 `STATE=RUNNING`，`BASE=HEAD=724f8951660f157541f6ceb29a8031965b17aba3`；开工前已查 `git status --short`，保留其他线既有修改。根规范、本轮 README/DELIVERY/ACCEPTANCE/FIXTURE 与 agent-c TASKS 已读。仅写本报告、`tools/handwriting/engine/` 与 `target-round17/C/` 新运行号内的构建/缓存/合成产物；临时构建、缓存与合成产物不写旧目录或他线。只读复用本轮许可的本机 Holograph/PenGPT/笔画/Md2Handwriting 与便携依赖，仅本机合成稿；不下载、安装、上传、训练、打包第三方资产、不操作实站、不调用外部模型、不读私人材料、不派新任务、不改共享索引/分支/HEAD、不覆盖他线。接口冻结后在本报告写 READY_API、路径与摘要；每批核对开关与基线，不轮询。

## READY_API · 2027-01-01 01:18（北京时间）

- **入口：** `tools/handwriting/engine/render.py`。接口冻结时 44,264 字节、SHA-256 `534755491344AB33D3488055D9E97D7519A6EFB0F258E1F97535264ECA38C3A9`；样式配置 `tools/handwriting/engine/styles.json`（1,096 字节，SHA-256 `68B2C7670718E49B7EEB1AE0C41CAC7F20C0603B5534AEC3F14AD220B27A6EF4`）。01:18:13 只读检查发现 D/E 已先后公布 READY_API，随后完成 D 接入并复验；**当前最终入口为 47,251 字节、SHA-256 `619421BC34CB9C4A2B2E68C0A5A105BFE0C14F198F2F9090CD6574E4D0321E6E`**。CLI 参数与 manifest 必填字段名未变；实现变更见下方“READY_API 后实现更新”。
- **调用：** `render.py --input 稿件.md --out 新目录 --seed 0 --style C --cache 可写缓存目录`。`--style` 允许 `A`/`C`/`E`，默认 `C`；`--seed` 默认 `0`；`--cache` 可选（A 传入可写目录；不传时不持久缓存）；`--runtime` 可选，默认 `target-round17/C/runtime-001` 或环境变量 `QC_HOLOGRAPH_RUNTIME`。`--out` 必须不存在；成功退出 0，失败非零并给 stage/line，不覆盖旧目录。
- **样式配置：** A = `neatest_r16c2`（neatest+C2 选样，盲评 A）；C = `neatest` 原生（盲评 C，默认）；E = `neatest_r16f2`（neatest+F2 选样，盲评 E）。三者都为 Holograph 0.1.0 真实预设，同一纸 `ruled_cream`、look `ipad pdf`、XeLaTeX 数学与 `gel` 笔，不换字体；不替换为 PenGPT/Md2Handwriting。R17 默认 seed 0，R16 盲评样张用 seed 20261231，故随机取到的真实变体/摆放细节不同但样式预设与观感保持。
- **输出（根目录常规文件）：** `page-1.png` 起连续编号（1536×2048，3:4）、`document.pdf`（576×768 pt，3:4，页序一致）、`manifest.json`。manifest 必填字段：`engine`、`style`、`seed`、`inputSha256`、`pages`（有序 PNG 文件名）、`hanCount`、`formulaCount`、`imageCount`、`fallbacks`（`{line, reason}` 数组）、`cacheHits`、`cacheMisses`、`wallSeconds`；另有 `pageDetails`、`pdf`、`sections`、`styleConfig`、`timings`、`limitations` 等扩展字段。
- **当前引擎实现与边界：** 用 Holograph 原生 CLI 按 `##` 分节整页渲染（H1 在首节首张，H2 强制另起节/页），再以居中纵向 3:4 裁切并等比归一化到 1536×2048。**尚未消费 E 的 `layout.document` 布局**，也未做透明 PNG 块缓存/独立块渲染/块级拆行；D 缓存现作为章节级归一化 PDF 缓存接入（见下）。当前不是“汉字/公式/插图独立块 + D 块缓存 + E 布局”的三件套总装版本，此项是已知缺口。
- **本机运行前提：** 用只读 R14 便携解释器 `target-round14/E/run-001/venv/Scripts/python.exe -B` 调用；隔离 runtime 为 `target-round17/C/runtime-001/`（Holograph 源码/三套预设与 TeX 的只读复制加本线可写副本；在该运行目录内；复制时不含旧公式缓存）；子进程环境把 HOME/TEMP/XDG/Python 缓存写入本次输出 `_work`，`HOLOGRAPH_HOME`/TeX 指向该 runtime。`--out` 不得已存在，成功后自动清理 `_work`。

### READY_API 后实现更新（参数与必填字段名未变）

- 01:18:13 一次性只读核对 D/E 已公布接口后，按 DELIVERY 从 `tools/handwriting` 根导入 D 的冻结接口 `from cache.store import Cache`。`SectionCache` 在 `cache/store.py` 存在时使用 D `quietcampus-cache/1`，否则回退引擎本地章节缓存；当前走 D。
- 缓存键补齐 `rendererSha256` 与 `styleConfigSha256`（仍含 style/preset/预设资产摘要/seed/位置/内容与图片摘要/尺寸/参数）；章节记录扩展字段由 `cachePath` 改为 `cacheEntry`（D 键摘要）并加 `cacheBackend`；manifest 的 `cache` 对象改为 `cache.describe(hits, misses)` 结果；`limitations` 改为如实说明“D 章节级 PDF 缓存已用、E 布局未用、不是透明块缓存”。
- 仅修改 `tools/handwriting/engine/render.py`；未改 D/E 文件。更新后以全新 `run-002` 全量重跑，未再做实现改动。

## 交付 · PARTIAL · STOPPED 2027-01-01 01:24（北京时间）

- **状态：PARTIAL。** 已达成：用户选中的原生 C（默认）与 A、E 两套真实选样三种样式都能输出完整多页 PNG/PDF 与清单；Holograph 原生观感与 XeLaTeX 数学保持；D 章节缓存已真实接入并完成冷/暖/改稿端到端验证。未达成：C 任务的“汉字、公式、插图绘为独立块、按实测宽度拆行、稳定位置键、透明 PNG 块缓存、接入 E 布局总装”。因此不报 READY，不把原生整页渲染冒充 E/A/C 三件套总装；已达成部分与缺口均在下文逐项给出证据。开始 01:08、结束 01:24，等待 0 分钟，连续有效工作约 16 分钟；无轮询。写后只读复核见末尾；本报告写入后停写。
- **范围与文件摘要：**
  - [`render.py`](../../../../tools/handwriting/engine/render.py)：47,251 字节，SHA-256 `619421BC34CB9C4A2B2E68C0A5A105BFE0C14F198F2F9090CD6574E4D0321E6E`。
  - [`styles.json`](../../../../tools/handwriting/engine/styles.json)：1,096 字节，SHA-256 `68B2C7670718E49B7EEB1AE0C41CAC7F20C0603B5534AEC3F14AD220B27A6EF4`。
  - [`README.md`](../../../../tools/handwriting/engine/README.md)：13,286 字节，SHA-256 `AD343AFB4CC7AF76BD44242F91D9834D41A4BED7C179910F3E52A4C1C8AED6C7`（CLI、输入子集、manifest、D 接入、复现、限制）。
  - 本 REPORT；证据在 [`target-round17/C/run-002/`](../../../../target-round17/C/run-002/)（最终）与 `run-001/`（D 接入前开发验证）、隔离 runtime `target-round17/C/runtime-001/`（23,499 文件、约 1,057.4 MB 初始副本）。
  - 未改旧 P0、旧轮、D/E 文件、他线、共享索引、POM、正式应用或旧环境；未提交/切分支/派子任务。
- **输入：** 共同样稿 [`docs/agents/round16/sample.md`](../../round16/sample.md)（748 字节，SHA-256 `9583942C65DA0325F9F62396A058F906773A2C9B83A73D0A7BBF5441D255A382`，只读）；改稿 [`run-002/sample-edited.md`](../../../../target-round17/C/run-002/sample-edited.md)（803 字节，SHA-256 `F39B75533476BF6C2C89D56635900FB6FDB739794429DF10D4DF7195A62F2CD2`，末词「最后」→「随后」）；长稿 [`run-002/long/long.md`](../../../../target-round17/C/run-002/long/long.md)（2,071 字节，SHA-256 `DC3352C4A509D8C3F3732DC7A825ABD63E2A13DA99CADC95D1BD4AC936776295`，第一节正文首段重复 40 段并在第二节前插入图片行）与合成简谐波 [`figure.png`](../../../../target-round17/C/run-002/long/figure.png)（800×400，6,370 字节，SHA-256 `C5CAB4831208A296FE07DD19F95555CA628E86FB2AEB0F42EF9767E551A8CF23`）。
- **最终交付入口（run-002）：** 默认 C [冷跑目录](../../../../target-round17/C/run-002/style-C-cold/)（`page-1.png`、`page-2.png`、`document.pdf`、`manifest.json`）· [暖重开](../../../../target-round17/C/run-002/style-C-warm/) · [改稿](../../../../target-round17/C/run-002/style-C-edit/) · [样式 A](../../../../target-round17/C/run-002/style-A-cold/) · [样式 E](../../../../target-round17/C/run-002/style-E-cold/) · [含图长稿 C](../../../../target-round17/C/run-002/long-C/)。独立复核 [`verify.json`](../../../../target-round17/C/run-002/verify.json)（SHA-256 `C624D0DC5603D84F7D1611BF3E17CBDABB57A6FCDFA9092409D6CA7F4739937F`）与 `verify.py`；外部计时/峰值在 `run-002/{cold,warm,edit,A,E,long}-measure.json`，stdout/stderr 与全部 manifest 均在运行目录。

### D/E 接口与真实接入

- **D：** 只读核对其 READY_API（2027-01-01 01:12:17）：`tools/handwriting/cache/store.py` 12,105 字节，SHA-256 `980F495AAA3E91280CEB35C6A91E2B0D78B07A6810AD9E506040C1925A0D5D94`；`Cache(root)`、`get(key)->bytes|None`、`put(key,data)`；key 为规范化 JSON dict。最终引擎直接导入并实际使用该版本；manifest `cache.backend = "D cache.store.Cache (quietcampus-cache/1)"`，`cache.unit = "section normalized PDF bytes (not transparent glyph/block PNG bytes)"`，`sections[].cacheEntry` 为 D 键摘要（例：冷跑第 1/2 节 `08e28549…5d459` / `ebdbf5f8…d44d7`，`run-002/cache/entries/` 下对应 `.bin` 实际存在）。缓存单位是章节归一化 PDF，不是透明 PNG 块，这是与 D 任务书单位的差异，已如实标注。
- D 线于 01:16 以 STOPPED、STATUS=PARTIAL 停写，其报告停写时记录“尚无 C 冻结 `render.py`/READY_API，实际引擎联测未做”。本线在 01:20:16–01:21:15 用其 01:12:17 冻结的 `store.py` 独立完成真实引擎冷/暖/改稿联测（证据即 `run-002`），未改 D 报告或代码。
- **E：** 只读核对其 READY_API（2027-01-01 01:13:44）：接口版本 `round17-layout-v1`，`tools/handwriting/layout/document.py` 25,440 字节，SHA-256 `9E66EFFE4C99830208ECF293A360BF61CD11B74BB9272FBB03E2E15D133B0910`；`parse`/`paginate`。**本引擎未消费 E 布局**：原生 Holograph 采用自身整页排版，E 的坐标行框/分页未接入，故交付状态保留 PARTIAL；未在 E 目录写补丁。

### 实测证据（2027-01-01，外部墙钟与峰值 RSS 来自 `Measure-Process.py`；manifest 时间来自入口自身）

| 运行 | 缓存条件 | 外部墙钟 | 峰值 RSS | manifest wallSeconds | 命中/未命中 | 页/汉字/公式/图 | fallbacks |
|---|---|---|---|---|---|---|---|
| C 冷 `style-C-cold` | D `cache` 空；本线 runtime 的 Holograph 公式缓存在冷跑前清空 | 19.092 s | 645.0 MiB | 18.978 s | 0/2 | 2/110/9/0 | `[]` |
| C 暖 `style-C-warm` | 同稿、同缓存、新进程 | 0.800 s | 69.1 MiB | 0.664 s | 2/0 | 2/110/9/0 | `[]` |
| C 改稿 `style-C-edit` | 末词变化，同缓存 | 8.334 s | 665.2 MiB | 8.205 s | 1/1 | 2/110/9/0 | `[]` |
| A 冷 `style-A-cold` | 独立 `cache-A` 空 | 14.304 s | 661.2 MiB | 14.167 s | 0/2 | 2/110/9/0 | `[]` |
| E 冷 `style-E-cold` | 独立 `cache-E` 空 | 13.693 s | 679.1 MiB | 13.560 s | 0/2 | 2/110/9/0 | `[]` |
| 长稿 `long-C` | 共用 C `cache` | 13.071 s | 1,959.9 MiB | 12.942 s | 1/1 | 2/470/9/1 | `[]` |

- **冷跑前提与预热：** 开工首跑 `run-001` 时本线 runtime 无 `source/holograph/data/p6/texmath_cache.pkl`（01:16:18 首跑 20.8 s）；最终 `run-002` 冷跑前再次删除本线 runtime 内该文件并确认为不存在，使“C 冷”同时为空 D 缓存 + 空 Holograph 公式缓存；首跑后 Holograph 在 01:20:12 于本线 runtime 重建（21,908 字节）。该内部缓存独立于 D 的 `--cache`；暖/改稿复用两者。R16 E 源未写。
- **页面哈希（SHA-256，大写）：** C 冷/暖第 1 页 `2EFE8E9CE4B84B6AAFCAC1185B796AB6976A86F412EDCBB58DC294236A77F714`、第 2 页 `301464D540376C2273BBE7C487FFE12D593426C09056BC8A087C2A77EE5F3AE2`；暖与冷两页相同；改稿第 1 页相同、第 2 页变化（`run-002/verify.json` 含全部哈希）。A 第 1/2 页 `3A9EA5C1…58801`/`E7BEB1B5…B5627`；E 第 1/2 页 `D80B61B5…32763`/`42895F97…D8E9A`，A/E 与 C 各不相同。长稿第 1 页 `F8048880D80F9B0441167DA17E85D54B2F8D34B643F4F63E26C73AFFC963982F`，第 2 页与 C 第 2 页相同。
- **独立复核：** [`verify.py`](../../../../target-round17/C/run-002/verify.py) 对 6 次运行检查 **123 项、全部通过**：manifest 必填字段/输入摘要/D 后端/计数、PNG 尺寸 1536×2048、PDF 页数与每页 MediaBox 576×768 pt、PDF 按 192 dpi 渲染的像素与 PNG 逐字节一致、页序与页明细摘要、冷=暖、改稿仅第 2 页变化、A/E 与 C 页面不同、长稿第 2 页复用、章节页码合计、缓存条目（C `cache` 4、A `cache-A` 2、E `cache-E` 2 个 `.bin`，共 856,360/192,531/192,313 字节）。最终 C 两页与 D 接入前 `run-001` 对应页哈希相同，证明缓存层不改变画面。
- **回退与缺字：** 6 次成功运行 `fallbacks=[]`；缺字负向 `鼀` 被入口识别为 `ERROR stage=render line=3: … 哪套字迹里都没有，先跳过：鼀`，退出 2、约 29 s，无输出目录、D 缓存 0 条目，没有静默跳过或缺字成图。行内公式、图片目录逃逸（`../../`）、未知 TeX 命令 3 例均在 `stage=parse` 退出 2，输出目录不存在，缓存 0 条目；负向证据在 `run-002/negative/`。
- **目检：** 已目检 `run-001` 的 C 两页与长稿含图第 1 页（与 `run-002` 对应页逐字节相同）：Holograph 原生 ruled_cream 观感、标题下划线、按 H2 分页、矩阵括号/分段条件/根号等完整，40 段加 800×400 插图实际排入、未裁切/重叠。A/E 只做摘要、计数与哈希核对，未逐页目检。PDF 已由 `verify.py` 做结构/像素一致性校验，本轮未在图形 PDF 阅读器重开目视。
- **失败与修正：** 最终实现冷跑一次通过，未出现渲染失败。过程中修正：READY_API 拼写 `HOLOGRAH_HOME` → `HOLOGRAPH_HOME`；D 接入后补齐缓存键的 renderer/styles 摘要并把 manifest 旧硬编码缓存描述替换为 D `describe()`；验证脚本自身一处冷跑期望的命中/未命中顺序写反，修正后 123/123 重跑通过（非产品缺陷）。首次负向脚本因目录未创建而未真正执行，重建目录后 4 例均有效复测，不采用无效结果。
- **测试投入：** 有效工作约 16 分钟；测试、独立复核与目检约 4–5 分钟（约 25–31%，**略高于 20% 目标**），因覆盖三种样式、真实冷/暖/改稿、D 端到端、PDF/PNG 逐像素与负向 4 例，属必要正确性验证；未做全量回归或无关扩展。

### 复现、未验与资源释放

- **复现：** 统一命令、隔离前提与冷/暖/改稿/A/E 的完整调用见 [`tools/handwriting/engine/README.md`](../../../../tools/handwriting/engine/README.md) 第 7 节（用全新 `--out` 与全新缓存目录；输出已存在即拒绝）。独立复核：`& 'target-round14/E/run-001/venv/Scripts/python.exe' -B 'target-round17/C/run-002/verify.py'`，应输出 `CHECKS 123 PASSED 123 FAILED 0`。输入改稿与长稿由 `run-002/prepare-inputs.py` 生成；外部计量为 `Measure-Process.py` 包装同一入口。所有复用均限定本机合成稿与本线 runtime。
- **未验/缺口：** ① E `layout.document.parse/paginate` 未接入，无块级坐标/按实测宽度拆行/稳定位置键/标题随首行等 E 总装；② 汉字、公式、插图未绘为独立块，D 缓存不是透明 PNG 块缓存；③ 任意 Markdown/TeX、其他字体/预设/seed、跨很多页的极端长稿未验（当前 40 段 + 图由 Holograph 原生双栏装入 2 页）；④ 宿主应用/Java 调用、取消与失败不覆盖旧成品由 A 联调验证，本线只验命令行；⑤ A/E 未逐页目检、未用图形 PDF 阅读器重开；⑥ 长稿峰值约 2 GiB 未做性能优化。未把本机依赖当成已打包。
- **资源释放与边界：** 本线仅新增 `tools/handwriting/engine/{render.py,styles.json,README.md}` 与本 REPORT，运行产物/日志/缓存/runtime 均在 `target-round17/C/`；未改 D/E 文件、他线、旧轮、旧环境、共享索引、POM、HEAD 或正式应用；未提交/切分支/派子任务；未下载/安装/训练/上传/打包/调用外部模型/读私人资料。所有 Holograph/TeX/Python 子进程由入口同步执行并已退出；无后台作业、无服务、无残留进程；工具目录无 `__pycache__`；旧 R14 venv 仅以 `-B` 只读使用。runtime 的 `texmath_cache.pkl` 是本线目录内的预期构建缓存，D 缓存位于 `run-002/cache*`；合成稿、字体、模型与缓存不打包、不再分发。
- **STOPPED　2027-01-01 01:24（北京时间）。** 写本报告前复核：`STATE=RUNNING`、`HEAD==BASE=724f8951660f157541f6ceb29a8031965b17aba3`、本线 `git status --short` 仅 `?? docs/agents/round17/agent-c/REPORT.md` 与 `?? tools/handwriting/engine/`；本线文件 UTF-8 无 BOM/尾随空白、相对链接存在、源码与报告摘要一致、无 `__pycache__`、无本线 Python/Chrome 残留。已停写，不再运行实验或写文件；后续由 A 决定是否接受原生引擎交付并补 E 布局总装或另行立项。
