# 第十六轮 E · Holograph 同预设真实轨迹选样（工具与复现说明）

- 线：DPSK E；日期：2026-12-31。
- 基线／提交：`BASE=HEAD=def000a4d5bfc030f1ea52b4169b055ae87fe2cb`；上游 Holograph 固定提交 `7fbcc3b5f348efe24975d41db6e64ebba867b465`。
- 独立运行根：[target-round16/E/run-001](../../../target-round16/E/run-001/)。本轮新建，未写旧环境。
- 用户入口：[盲评页](../../../target-round16/E/run-001/report/index.html) · [单独答案表](../../../target-round16/E/run-001/report/key.json) · [研究稿](../../../docs/research/holograph-r16.md) · [本线 REPORT](../../../docs/agents/round16/agent-e/REPORT.md)。
- 范围：只回答“同一预设内存在多个真实轨迹时，用规则选样能否在保持连笔与公式清晰的同时改善字形”的 E 线问题。不是通用导出器，不接入正式手写引擎，不改公共接口、上游源码或预设原件。

## 1. 隔离与只读复用

`holograph_r16.py` 是从 R15 路径守卫脚本适配的一次性运行包装：只接受固定的新运行根 `target-round16/E/run-001`，写入前检查本轮 `STATE=RUNNING`、`HEAD=BASE`；复制前扫描 R14 源、TeX、venv 的重解析点。

1. **源与 TeX 工作副本**：从 R14 只读复制 `source/holograph`（325 个文件）与整套 `tex/`（TinyTeX、texhome、texmf-config、texmf-var、texmf-cache，23194 个文件）。明确排除 `data/p6/texmath_cache.pkl`，首次渲染前不存在。
2. **依赖复用**：只读使用 `target-round14/E/run-001/venv/Scripts/python.exe`（内含指向 R12 的 `.pth` 站点包）。所有调用加 `-B`，并设置 `PYTHONDONTWRITEBYTECODE=1`、`PYTHONNOUSERSITE=1`；本次全部对照渲染与探针渲染的日志、派生预设、PNG/PDF、分析结果都在运行根内。
3. **可写环境**：Python/TeX 子进程由包装器显式构造最小环境；`HOME`、`USERPROFILE`、`APPDATA`、`LOCALAPPDATA`、`TEMP/TMP/TMPDIR`、`MPLCONFIGDIR`、`XDG_*`、`PYTHONPYCACHEPREFIX`、`PYTHONUSERBASE`、`HOLOGRAPH_HOME`、`TEXMF*`、`FN_TEXBIN` 全部指向运行根。
4. **守卫与审计**：`guard-check` 用合成 `..` 逃逸与错误输出子树验证拒绝逻辑，`all_rejected=true`，未创建合成目标；最终 `audit` 输出 `r14_all_unchanged=true`、`run_reparse_free=true`、`synthetic_escape_absent=true`、`inputs_unchanged=true`，退出码 0。结果见 [final-audit.json](../../../target-round16/E/run-001/results/final-audit.json)。
5. **额外只读核验**：R12 `site-packages` 共 29846 个文件，开工时间 2026-12-31 20:48:15 之后修改数为 0。R14 source/tex/venv 最新文件修改时间仍为开工前（18:32–18:40 左右）。
6. **临时 QA 清理**：盲评浏览器 QA 的 Chrome 配置、截图与自检副本均位于运行根 `qa/`，检查后已删除；首次审计发现其中 Windows `Content.IE5` 重解析点，保留首次失败记录后单独移除 junction，再删除整个 `qa/`，最终审计通过。未改系统策略、未使用用户浏览器配置。

## 2. 固定输入

| 输入 | 字节 | SHA-256 |
|---|---:|---|
| [inputs/sample.md](inputs/sample.md)（[docs/agents/round16/sample.md](../../../docs/agents/round16/sample.md) 原样副本） | 748 | `9583942C65DA0325F9F62396A058F906773A2C9B83A73D0A7BBF5441D255A382` |
| [inputs/section1.md](inputs/section1.md) | 316 | `6D7F8E3D5A948C3278FCCEE2CC4A5FCDC99173FA435E7D2C3486E9EC2375F231` |
| [inputs/section2.md](inputs/section2.md) | 431 | `31AB9874101505629DC40DF707393769F57EF5BAB99C283E9258B8A3BB05BA20` |

逐字节分节：section1 为题首到前五式（第 1–5 行中文 + 前五式）；section2 从 `## 计算与检验` 开始（第 6–10 行中文 + 后四式）。全书 10 行、110 汉字字次、79 个唯一汉字、9 式；section1 48 字次 / 40 唯一字（5 式），section2 62 字次 / 51 唯一字（4 式）；交集 12 字，仅 section1 28 字，仅 section2 39 字。未修改稿件内容、标题级别或公式。

## 3. 上游真实轨迹与绘制路径（只读核对）

| 文件／函数 | 作用 | 对本轮的意义 |
|---|---|---|
| `p3/auto.py:63-73` `Paths` | 把预设/档案定位到 `data/p3/<name>/{kit,gen,calib,targets}` | 三款预设及两份派生预设都可按目录读取 |
| `p3/write.py:385` `Profile.__init__`、`:483` `Profile.page` | 载入 `gen.pkl`/`kit.pkl`/`calib.json`；创建页对象 | 渲染走真实预设轨迹与校准 |
| `p2/demo.py:206` `new_page` | 以 seed 初始化 RNG 与页对象 | 同 seed 固定的是整套渲染随机流 |
| `p2/page.py:100-115` `Source.__init__`、`_pick` | `_pick` 用 `rng.integers(len(pool))` 选择 `gen["cjk"][ch]` 的一个真实变体，并记录 `self.last` | 每个汉字候选池确实包含不同轨迹；索引可探针观察 |
| `p2/page.py:117-137` `Source.sample` | CJK 分支返回 `_pick(self.g["cjk"][ch]), "sdt_zh"` | 中文主要来源；预设 `own_cjk={}`，不会走自有字迹分支 |
| `p2/page.py:276-340` `StylePage.place` | 最大边归一化到字框，按 RNG 调整尺寸、倾角、位置和抖动，`src=(origin,ch,self.src.last)` | 换 seed 同时影响“选哪个变体”和“怎么摆放”，两者可区分 |
| `p1/page.py:167` `Pen.stroke`（`Pen` 从 :118 起） | 用笔宽与墨色绘制选中的笔画数组 | 变体差异不是简单旋转/缩放/字体替换 |

另外核对：Holograph 版本为 0.1.0；预设渲染为 CPU 查表、选样、绘制与位置扰动，只有自建字迹需要 GPU。上游 README 说明每套预设混合了多位写手，因此本报告中的“同写手”严格指**同一预设内部**，不跨预设、不拼接其他写手或预设的笔画，也不宣称为某个真实个人。上游没有强制分页语法，本轮按 FIXTURE 允许的两节分别渲染再合成。

## 4. 本目录文件

| 文件 | 用途 |
|---|---|
| [holograph_r16.py](holograph_r16.py) | 隔离、复制、渲染、PDF/PNG 归一化与审计包装。实际使用 `prepare`、`guard-check`、`render`、`audit`；脚本中 R15 沿用下来但本轮未使用的 screening/candidate 命令保留未删，不参与结果 |
| [variant_study.py](variant_study.py) | 真实变体统计 `analyze`、重点字原轨迹表 `sheets`、派生预设 `select`、换种子探针 `probe`；只写运行根 |
| [render_probe.py](render_probe.py) | 运行时内存中挂接 `p2.page.Source.sample`，记录每次中文取样的变体索引；不改上游文件 |
| [build_review.py](build_review.py) | 生成匿名 A–E 资产、`report/index.html` 与独立 `report/key.json` |
| [review_template.html](review_template.html) | 盲评页模板（中性标签 A–E，无预设/规则/种子映射） |
| [inputs/](inputs/) | 固定样稿与按节副本、SHA 校验 |

## 5. 复现命令

以下命令从仓库根目录执行。`$py` 指 R14 已安装的只读解释器；渲染子进程由包装器改用运行根内 TeX 与最小环境。

```powershell
$py = (Resolve-Path 'target-round14\E\run-001\venv\Scripts\python.exe').Path
$env:PYTHONDONTWRITEBYTECODE = '1'
$env:PYTHONNOUSERSITE = '1'
$env:PYTHONIOENCODING = 'utf-8'
```

准备与守卫（本轮已执行；`prepare` 拒绝已有运行根，重做请使用全新运行号并修改 `RUN_ID`）：

```powershell
& $py -B tools\p0\holograph-r16\holograph_r16.py prepare
& $py -B tools\p0\holograph-r16\holograph_r16.py guard-check
```

10 次对照渲染（三款原生各两节；`neatest` 派生 C2/F2 各两节）；另有 2 次换种子探针渲染，见下：

```powershell
foreach ($p in 'neatest','neat_round','neat') {
  foreach ($s in 's1','s2') {
    $input = if ($s -eq 's1') { 'section1.md' } else { 'section2.md' }
    & $py -B tools\p0\holograph-r16\holograph_r16.py render --preset $p --input $input --name "base-$p-$s"
  }
}
foreach ($v in 'c2','f2') {
  foreach ($s in 's1','s2') {
    $input = if ($s -eq 's1') { 'section1.md' } else { 'section2.md' }
    & $py -B tools\p0\holograph-r16\holograph_r16.py render --preset "neatest_r16$v" --input $input --name "$v-neatest-$s"
  }
}
```

固定渲染参数：`--paper ruled_cream --look ipad --seed 20261231`（`render` 的默认值；原生日志在 `logs/renders/*.json`），`--engine tex`。两节各出一页，统一为 1536×2048、3:4、PDF 576×768 pt 的显示规格；原生 A4 原件保留在 `outputs/native/`。

归一化（本轮用内联 Python 调用包装器的 `normalise_pages`；结果已存 `results/baseline-layout.json` 与 `results/selected-layout.json`）：

```python
import sys
from pathlib import Path
sys.path.insert(0, r"D:/codes/SilentCampus/tools/p0/holograph-r16")
import holograph_r16 as hr
run = hr.RUN
for p in ["neatest", "neat_round", "neat"]:
    s1 = run / "outputs/native" / f"base-{p}-s1" / f"base-{p}-s1.pdf"
    s2 = run / "outputs/native" / f"base-{p}-s2" / f"base-{p}-s2.pdf"
    out = run / "outputs/comparison" / f"base-{p}"
    out.mkdir(parents=True, exist_ok=True)
    hr.normalise_pages([(s1, 0), (s2, 0)], out / "document.pdf",
                       [out / "page1.png", out / "page2.png"])
for v in ["c2", "f2"]:
    s1 = run / "outputs/native" / f"{v}-neatest-s1" / f"{v}-neatest-s1.pdf"
    s2 = run / "outputs/native" / f"{v}-neatest-s2" / f"{v}-neatest-s2.pdf"
    out = run / "outputs/comparison" / f"{v}-neatest"
    out.mkdir(parents=True, exist_ok=True)
    hr.normalise_pages([(s1, 0), (s2, 0)], out / "document.pdf",
                       [out / "page1.png", out / "page2.png"])
```

轨迹统计、原轨迹表、派生预设与选样：

```powershell
& $py -B tools\p0\holograph-r16\variant_study.py analyze
& $py -B tools\p0\holograph-r16\variant_study.py sheets
& $py -B tools\p0\holograph-r16\variant_study.py select --base neatest --rules C2 F2
```

换种子探针（neatest section1，两次）：

```powershell
& $py -B tools\p0\holograph-r16\variant_study.py probe --preset neatest --input section1.md --label seed-20261231 --seed 20261231
& $py -B tools\p0\holograph-r16\variant_study.py probe --preset neatest --input section1.md --label seed-20261232 --seed 20261232
```

盲评页重建与最终审计：

```powershell
& $py -B tools\p0\holograph-r16\build_review.py --force
& $py -B tools\p0\holograph-r16\holograph_r16.py audit
```

盲评页实际打开验证：Chrome 159 无头浏览器（隔离配置在运行根内，QA 后删除）检查了 25 张页面/局部资源与 2 张对比图、等宽等高的并排面板、视图切换、左右换样、交换、放大层及 Esc 关闭；`logs/review-ui-qa.json` 记录全部通过、脚本错误为空。未把该临时 QA 目录留作交付资产。

## 6. 规则、结果与证据

### 6.1 三款预设的真实变体与覆盖

三款 `gen.pkl` 各含 3872 个汉字，`own_cjk={}`；样稿 79 字全部存在，10 次对照渲染的 `chinese_not_in_any_library`、`chinese_borrowed`、`cannot_write`、`missing_handwriting` 均为空。

| 预设 | 样本 79 字变体数直方图（变体数: 字数） | 最少/最多 | 均值 | ≥3 变体的字 | 字内两两 IoU 中位 | 相同掩膜对 |
|---|---|---:|---:|---:|---:|---:|
| neatest | 2:36, 3:7, 4:4, 5:5, 6:3, 7:3, 8:21 | 2/8 | 4.316 | 43 | 0.2035 | 0 |
| neat_round | 2:34, 3:5, 4:8, 5:5, 6:6, 7:6, 8:4, 9:2, 10:4, 11:1, 13:2, 15:2 | 2/15 | 4.747 | 45 | 0.2171 | 0 |
| neat | 2:33, 3:7, 4:11, 5:7, 6:3, 7:6, 8:2, 9:6, 11:2, 12:2 | 2/12 | 4.329 | 46 | 0.1764 | 0 |

- 变体表 [analysis/variant-sheets/](../../../target-round16/E/run-001/analysis/variant-sheets/) 列出重点字全部原始轨迹；重点字变体数：neatest 衡 8/速 2/量 2/移 2/质 8；neat_round 衡 5/速 2/量 2/移 6/质 8；neat 衡 4/速 2/量 2/移 5/质 4。
- 三款的“速、量”都只有 2 个变体，无法选样产生变化；neatest 的“移”也只有 2 个。`neat_round` 的衡有 7 笔异常少变体（其余 11 笔），质有 6/7/8 笔变体；neatest 质有 7/8 笔变体。不能只看笔数判断部件完整性。
- 指标定义（`variant_study.py:70-176`）：把每份变体按最大边归一到 120 px 跨度，绘入 160×160 栅格（2× 超采样、线宽 5 px、降采样阈值 96）。IoU 为字内两两栅格 IoU；重心为墨迹像素质心相对格中心、以 120 归一化的 L2 偏移，并取相对该字变体中位的距离；长宽为原始包围盒 `w/h`，取相对中位的绝对差；端点邻接为笔画端点落在其他笔画 4% 最大边范围内的比例（几何代理，不是语义裁判）。有 ≥3 变体时另算多数墨迹覆盖率 `consensus_recall`，仅作补充观察，未进入最终规则。
- 换种子探针（运行时记录，非改写上游）：neatest section1 在 seed 20261231 与 20261232 下均 48 次字次、字序相同，**28/48 次取到不同变体索引，涉及 25 个字**。例子（池大小）：质 8 个池 `0→5`；衡 8 个池 `4→6`；简 7 个池 `4→5`；点 7 个池 `4→0`。这说明换种子确实换真实样本，不只是移动或抖动。探针日志：[seed 20261231](../../../target-round16/E/run-001/logs/probe-seed-20261231.json)、[seed 20261232](../../../target-round16/E/run-001/logs/probe-seed-20261232.json)。

### 6.2 两条冻结规则与前半/后半检验

规则均由 **section1（前半稿 40 字）** 的统计结果确定，之后不再按字或按稿件手调；仅用 section2 中未参与规则制定的 **39 个新字** 检验。每个字最多保留 2 个真实变体；原本只有 2 个变体的字原样保留。

- **C2**：对每字的每个变体，按四项指标分别排名并求和（平均字内两两 IoU 越高越好；重心相对中位偏差越低越好；长宽相对中位偏差越低越好；端点邻接越高越好）；取秩次和最小的 2 个，平局依次比较平均 IoU、重心偏差、原索引。
- **F2**：先保留端点邻接不低于该字变体中位的变体（若不足 2 个则回退全体），再按平均 IoU（平局比较重心偏差、端点邻接、原索引）取前 2。

| 统计域（neatest） | 规则 | 字数 | 发生选择变化的字数 | 平均 IoU（全体→选中） | 重心偏差 | 端点邻接 |
|---|---|---:|---:|---|---|---|
| section1 唯一字 | C2 | 40 | 20 | 0.220 → 0.229 | 0.028 → 0.023 | 0.105 → 0.106 |
| section1 唯一字 | F2 | 40 | 20 | 0.220 → 0.230 | 0.028 → 0.025 | 0.105 → 0.112 |
| **section2 新字（39 字）** | C2 | 39 | 23 | 0.209 → **0.229** | 0.031 → **0.023** | 0.061 → **0.089** |
| **section2 新字（39 字）** | F2 | 39 | 23 | 0.209 → **0.231** | 0.031 → **0.024** | 0.061 → **0.092** |
| section2 全部唯一字 | C2 | 51 | 28 | 0.212 → 0.230 | 0.030 → 0.022 | 0.072 → 0.102 |
| section2 全部唯一字 | F2 | 51 | 28 | 0.212 → 0.232 | 0.030 → 0.023 | 0.072 → 0.104 |

规则投影来自 [selection-projection.json](../../../target-round16/E/run-001/results/selection-projection.json)；该表是“按选区统计”的投影，不等于整页像素效果。`neat_round`、`neat` 也计算了投影（例如 neat_round section2 新字 C2/F2 的 IoU 0.210→约 0.226/0.228），但本轮未生成它们的派生整稿，避免扩大范围。

派生方式（`variant_study.py:293-309`）：只从 **neatest 自身**的 `gen.pkl` 取变体。79 字中 43 字（即变体数 >2 的字）候选池被改：选中变体保留在原槽位，其余槽位只用选中变体按出现次数均衡填充，**池长度保持不变**，不新建笔画，不跨预设取轨迹，最终池中的每一项都是选中的真实变体。重点字选中的原索引：

| 字 | 原变体数 | C2 选中 | F2 选中 |
|---|---:|---|---|
| 衡 | 8 | [0, 4] | [0, 5] |
| 速 | 2 | [0, 1]（不变） | [0, 1]（不变） |
| 量 | 2 | [0, 1]（不变） | [0, 1]（不变） |
| 移 | 2 | [0, 1]（不变） | [0, 1]（不变） |
| 质 | 8 | [0, 2] | [0, 3] |

### 6.3 渲染与像素差异

10 次对照渲染全部 exit 0、各报告 1 页，`tex_errors=0`、`mathtext_fallback=0`、`mathtext_left_out=0`，缺字/借用/不能写/缺符号列表均为空。单次 wall time 范围 5.757–10.652 s（CPU，含固定公式排版；不是用户改稿端到端时延）。完整元数据在 `logs/renders/`；另有 2 次探针渲染只用于记录变体索引（产物在 `outputs/probes/`，记录在 `logs/probe-seed-*.json`），不计入对照渲染或像素 IoU。汇总：

| 整页（3:4，1536×2048） | 墨迹 IoU 对 neatest 原生 p1 / p2 | C2/F2 与 neatest 的行带、分页 |
|---|---|---|
| base neat_round | 0.1365 / 0.0672 | 三份原生彼此字形显著不同；各自一页/节 |
| base neat | 0.1284 / 0.1167 | 同上 |
| **C2（A）** | **0.6500 / 0.5844** | 行带位置最多相差约 1 px，无新增换行或分页 |
| **F2（E）** | **0.6252 / 0.5661** | 行带位置最多相差约 1 px，无新增换行或分页 |
| C2 对 F2 | 0.6662 / 0.7051 | 两者共享同一基础预设与行布局 |

解释：选样版与 neatest 原生的页差远小于三款原生彼此的差异（自然，因为选样只动部分字的候选池）；同时它们与原生确实不是同一幅墨迹。视觉上两套选样都是很细的变化，并没有跨预设换风格那么显眼。**是否更成熟、更自然、更好认，不能由这些代理指标代替，必须由用户看盲评稿决定。**

### 6.4 盲评页与答案

- [盲评页](../../../target-round16/E/run-001/report/index.html)：五份匿名样本 A–E、整页两页、第二页的三个同坐标局部（705 px 宽、1:1，不拉伸）、可切换视图与左右交换的并排放大、点击放大/Esc 关闭。页面及脚本不含预设名、规则名、种子或输入摘要；仅用相对本地资源，无外链/网络。
- [单独答案表](../../../target-round16/E/run-001/report/key.json)：查看盲评并记录偏好后再读。映射：

| 标签 | 来源 | 规则 |
|---|---|---|
| A | neatest 派生 | C2 |
| B | neat_round 原生 | 无 |
| C | neatest 原生 | 无 |
| D | neat 原生 | 无 |
| E | neatest 派生 | F2 |

- 局部窗口（均从 page2 裁切，宽 705）：上 `y=60–300`（高 240）；中 `y=300–663`（高 363）；下 `y=663–860`（高 197），x 均为 55–760。各预设行距不同：例如 neat_round 的正文末行落在中组底部，下组只含分段函数；页面说明和答案表均已注明，未按字重排或逐字裁图。
- 盲评页构建后检查：25 张资产全部存在且宽高与 HTML 标注一致；无重复 id；无远程 URL；内联 JS 通过 Node 语法检查；无头浏览器自检全部通过。映射以 `report/key.json` 与 `results/review-manifest.json` 为准，盲评页 HTML 的 SHA-256 为 `AD0F89B3D15B9E37C3C236669E0D47C80440896058C84D1B4EF5E41C6B257DF5`。

## 7. 结论口径与限制

- 本线结论：**同预设内真实变体选样在自动指标上可行，且对后半稿新字有效；但视觉成熟度没有在无用户盲评的情况下被证实。** 建议先做一次用户盲评：若偏好 A/E 且差异稳定，才值得继续小范围拓展规则；若偏好 B/C/D 或没有稳定偏好，沿用户已经认可的现有预设，不继续自动选样。自建个人字库只作为另一次授权评估，不在本轮实施。
- 自建字迹条件（只读上游文档，未采集、未训练、未下载、未安装）：需 NVIDIA GPU + CUDA PyTorch；SDT 代码/中英文模型及 content 文件；`holograph-models-v1` 中两个识别器与字频表；中文需几百个本人手写字符才像本人；可来自 iPad 作业 PDF、打印填写后扫描/拍照的收集单或浏览器 JSON；短收集单约 5 分钟（15 个汉字），长约 15 分钟（30 个汉字）；`--mode quality` 为微调，README 称 <30 分钟。输入须包含本人授权的手写，不得把他人填写内容用于本人档案；档案默认留在本机。
- 许可：代码 MIT；预设字迹与符号字形 CC BY-NC-SA 4.0（非商业、署名、相同方式共享）；识别器与字频表为非商业研究用途；SDT 代码 MIT；CASIA 数据库研究用途且不可再分发；本机下游库另有各自许可（含 PyMuPDF AGPL-3.0）。本轮未下载任何数据/模型。
- 未验：只对 neatest 做了两份派生整稿；只用一个种子（20261231）、一种纸张（ruled_cream）、一种 look（ipad/pdf）与 tex 引擎；未测其他种子/纸张/笔迹档案/GPU/真实平台；未把选样扩展到全部 3872 字；未证明公式可读性的主观提升；没有接入正式引擎、没有通用导出；没有进行端到端改稿耗时测试（非 E 线目标）。

## 8. 证据索引与失败记录

- 起止与状态、范围、验收：[REPORT](../../../docs/agents/round16/agent-e/REPORT.md)；研究稿：[holograph-r16.md](../../../docs/research/holograph-r16.md)。
- 失败、修复与未采用尝试：[logs/failure-notes.md](../../../target-round16/E/run-001/logs/failure-notes.md)。
- 隔离：[isolation.json](../../../target-round16/E/run-001/isolation.json)、[prepared.json](../../../target-round16/E/run-001/prepared.json)、[guard-check 控制台](../../../target-round16/E/run-001/logs/guard-check-console.txt)、[final-audit.json](../../../target-round16/E/run-001/results/final-audit.json)、[首次审计失败记录](../../../target-round16/E/run-001/logs/final-audit-first-attempt.json)。
- 统计：[trajectory-metrics.json](../../../target-round16/E/run-001/results/trajectory-metrics.json)、[selection-projection.json](../../../target-round16/E/run-001/results/selection-projection.json)、[selection-neatest-C2.json](../../../target-round16/E/run-001/results/selection-neatest-C2.json)、[selection-neatest-F2.json](../../../target-round16/E/run-001/results/selection-neatest-F2.json)、[selection-manifests.json](../../../target-round16/E/run-001/results/selection-manifests.json)。
- 渲染：[baseline-layout.json](../../../target-round16/E/run-001/results/baseline-layout.json)、[selected-layout.json](../../../target-round16/E/run-001/results/selected-layout.json)、`logs/renders/*.json`、`outputs/comparison/*/page1.png|page2.png|document.pdf`。
- 盲评：[report/index.html](../../../target-round16/E/run-001/report/index.html)、[report/key.json](../../../target-round16/E/run-001/report/key.json)、[review-manifest.json](../../../target-round16/E/run-001/results/review-manifest.json)、[review-ui-qa.json](../../../target-round16/E/run-001/logs/review-ui-qa.json)。
