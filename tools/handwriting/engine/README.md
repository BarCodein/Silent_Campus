# 第十七轮 C · 手写引擎入口（原生 Holograph A/C/E）

本目录是第十七轮 C 线的独立入口、样式配置与复现说明。入口直接读取 Markdown 合成稿，用用户在上轮选中的 Holograph 原生 C 版及 A、E 两套选样输出多页 PNG、PDF 和清单；不替换为 PenGPT/Md2Handwriting。

**实际到达状态：PARTIAL。** 三种样式的原生整页引擎、默认版多页 PNG/PDF、清单与章节级 D 缓存均已实测；**独立字形/公式/插图块渲染、按实测宽度拆行、稳定位置键、透明 PNG 块缓存和 E `layout.document` 分页总装未完成**。E 的布局接口已冻结但本引擎不消费，详见“已知缺口”。

## 1. 文件与入口

- `render.py`（47,251 字节，SHA-256 `619421BC34CB9C4A2B2E68C0A5A105BFE0C14F198F2F9090CD6574E4D0321E6E`）：唯一命令入口。
- `styles.json`（1,096 字节，SHA-256 `68B2C7670718E49B7EEB1AE0C41CAC7F20C0603B5534AEC3F14AD220B27A6EF4`）：A/C/E 样式、纸张、页面参数与默认值。
- 最新实跑证据在 `target-round17/C/run-002/`，接口冻结声明与交接在 `docs/agents/round17/agent-c/REPORT.md`。

```powershell
render.py --input 稿件.md --out 全新输出目录 --seed 0 --style C --cache 可写缓存目录
```

| 参数 | 语义 |
|---|---|
| `--input` | 必填，Markdown 稿件；只读。 |
| `--out` | 必填，必须不存在；成功退出 0，失败非零并删除本次新目录，不覆盖旧结果。 |
| `--seed` | 默认 0（R17 FIXTURE）。R16 盲评样张用 20261231，故随机变体/摆放细节不同，样式与观感不变。 |
| `--style` | `A` / `C` / `E`，默认 `C`（styles.json 的 `default`）。 |
| `--cache` | 可选；传入可写目录时使用 D 的缓存；不传则不持久缓存。 |
| `--runtime` | 可选；默认 `target-round17/C/runtime-001`，也可用环境变量 `QC_HOLOGRAPH_RUNTIME`。 |

## 2. 样式映射（不换字体）

| 盲评/入口 | 预设目录 | 含义 |
|---|---|---|
| A | `preset_neatest_r16c2` | neatest + C2 选样（盲评 A） |
| C（默认） | `preset_neatest` | neatest 原生（盲评 C） |
| E | `preset_neatest_r16f2` | neatest + F2 选样（盲评 E） |

三套共用 Holograph 0.1.0（上游提交 `7fbcc3b5f348efe24975d41db6e64ebba867b465`）、XeLaTeX 数学、纸 `ruled_cream`、look `ipad pdf`、笔 `gel`。A/C/E 是同一预设的真实轨迹选样，不是三套不同字库；本入口不调用 PenGPT/Md2Handwriting，也不复制或改写预设。

## 3. 输入子集与失败行为

仅接受共同样稿所需 Markdown 子集：

- 首个内容块必须是 `# ` 一级标题；`## ` 二级标题开启新节，渲染时强制另起页；仅支持 `#`/`##` 标题。
- 空行分段的中文/ASCII 普通正文行；独立 `$$` 公式块（单行 `$$...$$` 或多行 `$$` 包围）。
- 独立行 PNG 图片 `![说明](相对路径.png)`；仅允许输入目录内普通相对 `.png` 文件，禁止绝对路径、`..`、URL、链接/重解析点、非 PNG。
- 公式仅允许内置白名单命令、符号与环境（含 `pmatrix`/`cases`/`aligned`、`\left`/`\right` 等）；拒绝未知命令、文件读写/宏定义/宏包等原语、注释 `%`、未闭合环境或花括号、`$...$` 行内数学。
- 列表、表格、引用、代码块、分隔线、HTML、标题外的反斜线命令均明确报错。

失败时 stderr 输出 `ERROR stage=<preflight|parse|render|normalize|cache|internal> line=<源行>: 原因`，退出 2；空页（无暗墨）、3:4 居中裁切会切到暗墨、Holograph 非零退出、TeX 错误/公式回退、缺字/借用、图片缺失都按致命错误处理，不静默降级、不保留输出目录。

Holograph 日志中的 `warning:` 记录到 `fallbacks`；TeX 公式回退、`cannot write:`、缺字/借用等直接失败。`hanCount` 为正文与标题汉字字次，`formulaCount` 为显示公式数，`imageCount` 为输入图片数。

## 4. 渲染与输出

1. `render.py` 自行解析 Markdown，按 `##` 拆成独立原生 Holograph 作业（H1 在首节首张，H2 另起节/页），避免空页。
2. 调用本机 Holograph 原生 CLI `python -B -m holograph render ... --hand preset:<预设> --paper ruled_cream --look ipad pdf --seed <seed>`；文字、公式、插图与原生排版全部由 Holograph 负责。原生 CLI 无自定义页宽参数，故排版不是 E 的坐标分页。
3. 每张原生页按居中纵向裁成 3:4（只裁上下余边，不横向裁切），等比归一到 576×768 pt；裁切前以暗墨检测拒绝切墨与空页。
4. 合并为 `document.pdf`，再按 192 dpi 输出 1536×2048 的 `page-N.png`（连续页序）。

输出根目录：`page-1.png ...`、`document.pdf`、`manifest.json`。成功后删除 `_work` 临时目录。

### 清单 schema

必填字段：`engine`、`style`、`seed`、`inputSha256`、`pages`（有序 PNG 文件名）、`hanCount`、`formulaCount`、`imageCount`、`fallbacks`（`{line, reason}` 数组）、`cacheHits`、`cacheMisses`、`wallSeconds`。

扩展字段：`schema`、`engineVersion`、`upstreamCommit`、`mathEngine`、`styleConfig`（含 styles.json 摘要与预设映射）、`input`、`output`、`generatedAt`、`internalWallSeconds`、`timings`、`page`、`pageDetails`（尺寸/字节/逐页 SHA-256）、`pdf`（页数/MediaBox/摘要）、`sections`（章节起始行、缓存命中、`cacheEntry`、`cacheBackend`、公式行等）、`cache`（D 描述/目录/命中计数/单位）、`runtime`（源码/TeX 路径与资产摘要）、`limitations`。命中缓存的章节 `sections[].pages` 为空（页明细以顶层 `pageDetails` 为准）。

## 5. D 缓存接入（章节级归一化 PDF）

本入口按 DELIVERY 从 `tools/handwriting` 根导入已冻结的 D 接口：

```python
from cache.store import Cache
cache = Cache(root)
blob = cache.get(key)   # bytes | None
cache.put(key, bytes)
```

调用的是 D 于 2027-01-01 01:12:17 公布的 `tools/handwriting/cache/store.py`（12,105 字节，SHA-256 `980F495AAA3E91280CEB35C6A91E2B0D78B07A6810AD9E506040C1925A0D5D94`，缓存格式 `quietcampus-cache/1`）。仅在 `store.py` 不存在时回退引擎本地章节缓存；当前仓库使用 D 后端（manifest `cache.backend = D cache.store.Cache (quietcampus-cache/1)`）。

**缓存单位是章节归一化 PDF 字节，不是透明字形/公式/行块 PNG 字节。** 稳定 JSON 键包含：schema/版本、引擎/上游提交、style 与 preset、预设资产摘要（holograph/p1/p2/p3/p6/p9 的 `.py`、pyproject 与该预设全部文件）、renderer 自身 SHA-256、styles.json SHA-256、seed、章节位置、章节内容摘要、图片路径/摘要/尺寸、目标 PNG 尺寸、PDF 尺寸、dpi、paper/looks/mathEngine/归一化参数。`cacheHits/cacheMisses` 统计章节级查找，不是逐字/逐公式计数；D 的 `put` 原子落盘、`get` 校验失败按未命中处理。A/E/C 样式 key 包含样式与资产摘要，不能串用结果。

## 6. 隔离运行前提

- 解释器只读复用 R14 便携环境：`target-round14/E/run-001/venv/Scripts/python.exe -B`；Pandoc 取其 `Lib/site-packages/pypandoc/files/pandoc.exe`，由入口校验后经 `FN_PANDOC` 传给子进程。
- Holograph 源码/三套预设与 TeX 为 R16 E 已宣布的只读副本之本线副本，位于 `target-round17/C/runtime-001/`（用户主目录、TEMP、XDG、Python 缓存、HOLOGRAPH_HOME/TeX 可写目录均隔离到本次输出 `_work` 或本线 runtime）；没有下载、安装、训练或打包。
- 设置 `PYTHONDONTWRITEBYTECODE=1`、`PYTHONNOUSERSITE=1`、`PYTHONUTF8=1`；子进程使用最小构造环境并带 `HOLOGRAPH_HOME`、`FN_TEXBIN`、`TEXMF*`、`FN_PANDOC`。首次运行或清理本线 runtime 的 `source/holograph/data/p6/texmath_cache.pkl` 后，Holograph 会自行重建公式缓存；该内部缓存独立于 D 的 `--cache`。

## 7. 复现

用全新输出目录与全新缓存目录（下面以 `run-003` 为例；`verify.py` 固定读 `run-002`，直接复核已有证据时无需重跑）：

```powershell
$py = 'target-round14/E/run-001/venv/Scripts/python.exe'
$env:PYTHONDONTWRITEBYTECODE='1'; $env:PYTHONNOUSERSITE='1'; $env:PYTHONUTF8='1'

# C 冷（空 D 缓存）
& $py -B tools/handwriting/engine/render.py --input docs/agents/round16/sample.md `
  --out target-round17/C/run-003/style-C-cold --seed 0 --style C --cache target-round17/C/run-003/cache
# C 暖（同一缓存）
& $py -B tools/handwriting/engine/render.py --input docs/agents/round16/sample.md `
  --out target-round17/C/run-003/style-C-warm --seed 0 --style C --cache target-round17/C/run-003/cache
# C 改稿（复用 run-002 的改稿：末行「最后」改为「随后」）
& $py -B tools/handwriting/engine/render.py --input target-round17/C/run-002/sample-edited.md `
  --out target-round17/C/run-003/style-C-edit --seed 0 --style C --cache target-round17/C/run-003/cache
# A / E（各自独立缓存）
& $py -B tools/handwriting/engine/render.py --input docs/agents/round16/sample.md `
  --out target-round17/C/run-003/style-A-cold --seed 0 --style A --cache target-round17/C/run-003/cache-A
& $py -B tools/handwriting/engine/render.py --input docs/agents/round16/sample.md `
  --out target-round17/C/run-003/style-E-cold --seed 0 --style E --cache target-round17/C/run-003/cache-E
```

长稿与含图样稿的构造脚本、输入与独立复核脚本在 `target-round17/C/run-002/`（`prepare-inputs.py`、`long/long.md`、`long/figure.png`、`verify.py`）。外部墙钟与峰值 RSS 用既有 `tools/p0/handwriting-r12/Measure-Process.py` 记录；本目录实现不依赖 `tools/p0`。复核命令：

```powershell
& $py -B target-round17/C/run-002/verify.py
```

## 8. 实测结果（2027-01-01，`run-002`，D 缓存为空/预热条件如实列出）

| 运行 | 外部墙钟 | 峰值 RSS | manifest wallSeconds | 缓存 命中/未命中 | 页/汉字/公式/图 | fallbacks |
|---|---|---|---|---|---|---|
| C 冷（全新 `cache`，Holograph 公式缓存预热前清空本线 runtime） | 19.092 s | 645.0 MiB | 18.978 s | 0/2 | 2/110/9/0 | `[]` |
| C 暖（同稿、同缓存、新进程） | 0.800 s | 69.1 MiB | 0.664 s | 2/0 | 2/110/9/0 | `[]` |
| C 改稿（末词「最后」→「随后」，同缓存） | 8.334 s | 665.2 MiB | 8.205 s | 1/1 | 2/110/9/0 | `[]` |
| A 冷（`cache-A` 空） | 14.304 s | 661.2 MiB | 14.167 s | 0/2 | 2/110/9/0 | `[]` |
| E 冷（`cache-E` 空） | 13.693 s | 679.1 MiB | 13.560 s | 0/2 | 2/110/9/0 | `[]` |
| 长稿 C（40 段重复 + 800×400 示意图，共用 C 缓存） | 13.071 s | 1959.9 MiB | 12.942 s | 1/1 | 2/470/9/1 | `[]` |

页面 SHA-256（大写）：

- C：第 1 页 `2EFE8E9CE4B84B6AAFCAC1185B796AB6976A86F412EDCBB58DC294236A77F714`，第 2 页 `301464D540376C2273BBE7C487FFE12D593426C09056BC8A087C2A77EE5F3AE2`；冷=暖，改稿仅第 2 页变化。
- A：`3A9EA5C18637E188BC985F2DD942F08745DC314AEC8588D40F71FDDA44858801` / `E7BEB1B5A7C015859953D69F3E9ED89E1618C457B0BE1AC0EDD2E3C3795B5627`。
- E：`D80B61B5921175BBA34DCA30569CBD80D9DC4A7FEE1E3D1BB7CE3F7066E32763` / `42895F97C9E522C3981E87DC5C7DA345C4557FABE895FEBFA426F1E5A55D8E9A`。
- 长稿第 1 页 `F8048880D80F9B0441167DA17E85D54B2F8D34B643F4F63E26C73AFFC963982F`，第 2 页与 C 第 2 页相同。

`verify.py` **123 项全部通过**：必填字段、输入摘要、D 后端、PNG 尺寸、PDF 页数/MediaBox、PDF 192 dpi 渲染像素与 PNG 逐字节一致、页序、冷/暖/改稿与样式隔离的页面哈希、章节页码合计与缓存条目数（C 4、A 2、E 2）。最终 C 页面与 D 接入前 `run-001` 对应页逐字节相同（缓存层不改变画面）。目检了 `run-001` 的 C 两页与长稿含图第 1 页（同字节即 `run-002` 对应页）：两节分页、图未裁切/重叠、公式矩阵括号/分段条件/根号等完整；A/E 仅做摘要与哈希核对，未逐页目检。

负向 4 例（`run-002/negative/`）：行内 `$x$`、图片 `../../` 逃逸、未知命令 `\evilcommand` 均在 `stage=parse` 退出 2；缺字 `鼀` 在 `stage=render` 被识别退出 2（约 29 s）；四例均无输出目录、D 缓存 0 条目。

## 9. 已知缺口与未验

- **未接入 E 布局**：`layout.document.parse/paginate`（`round17-layout-v1`，2027-01-01 01:13:44 READY_API，`document.py` SHA-256 `9E66EFFE4C99830208ECF293A360BF61CD11B74BB9272FBB03E2E15D133B0910`）未消费。本入口由 Holograph 原生整页排版；没有块级坐标/行框/分页或按 E 的 120/112 边距、16 px 间隙总装。
- **未实现独立块与透明块缓存**：汉字、公式、插图未分别绘为独立块，未按实测宽度拆行，未建立稳定位置键或透明 PNG 块缓存；D 缓存只落在章节归一化 PDF 上。
- **未验**：任意 Markdown/TeX、其他字体或预设、其他 seed、超长稿件极限分页（长稿原生双栏一页承载 40 段 + 图）、A/E 逐页目检、图形 PDF 阅读器重开、宿主应用/Java 集成调用、取消与失败不覆盖旧成品（本入口自身已保证 `--out` 必须不存在、失败清理新目录，但宿主层由 A 验证）。约 2 GiB 的长稿峰值（1,959.9 MiB）未做性能优化。
- 本目录与运行产物不打包、不再分发；合成稿、字体、预设、模型均不提交。
