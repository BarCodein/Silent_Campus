# 第十五轮 D · PenGPT 按需字库与逐行轨迹

状态：**READY_API 已固定**（`2026-12-31 20:00:01` 北京时间）；共同十行合成稿的冷启动、跨进程热重开、末段改一字与定向健壮性验证已完成。完整方法、数据与限制见[研究稿](../../../docs/research/pen-cache-r15.md)，最终交接见 [D 线 REPORT](../../../docs/agents/round15/agent-d/REPORT.md)。

## 范围

- 仅处理本轮登记的合成稿和纯汉字；复用的 PenGPT-Chinese 5.2M 研究权重、标准笔画、上游代码和 Python 环境均在本机只读使用。**不下载、不安装、不训练、不上传、不打包、不调用外部模型、不访问平台或私人资料，不改旧环境。**
- 向 C 交付的本地入口是 `glyphs.py`：按需补齐轨迹缓存，输出 `meta.json` 与逐行放置的 `trajectories.npz`。它不生成 PNG。
- `render_pages.py` 是 D 线内部证据页辅助脚本，不是 C 的必需 API，也不是 C 含公式成品页。D 纯汉字页统一 1536×2048 竖版，第 1～5 行与第 6～10 行分页。
- 所有正式运行产物、缓存、日志和测试副本在 [`target-round15/D/run-001/`](../../../target-round15/D/run-001/)；仓库不跟踪这些本地资料。

## 文件

| 文件 | 用途 |
|---|---|
| `glyphs.py` | C 可调用的按需生成与轨迹缓存入口，`API_VERSION=round15-glyphs-v1`。 |
| `render_pages.py` | 只读 `glyphs.py` 产物，绘制 D 纯汉字证据页；不导入模型。 |
| `inputs/first-two.txt` | 两行方向/API 冒烟输入（13 汉字次、12 唯一字）。 |
| `inputs/fixture-10.txt` | 本轮共同十行原稿（110 汉字次、79 唯一字）。 |
| `inputs/fixture-10-changed.txt` | 原稿末行「最后」改「随后」（只新增「随」）。 |
| `inputs/fixture-10-missing.txt` | 第 2 行末尾附加标准笔画中不存在的 `鼀`（U+9F00），用于缺字报告。 |

## 固定版本与环境

- `glyphs.py`：19,901 字节，SHA-256 `80BCFBA5A513B582A0C26806A6179854C08838F102EEB8B75604EFD29E137A67`；`API_VERSION=round15-glyphs-v1`。
- `render_pages.py`：11,615 字节，SHA-256 `77615B5E05CBBF74D647E3DB273F49AE5034536FDF8952F88F44D6D85B476BEF`。
- Python：只读环境 `target-round12/E/venv/Scripts/python.exe`，Python 3.13.5、NumPy 2.5.5、torch 2.11.0+cpu、Pillow 13、psutil 7.2.2。命中路径只依赖 Python 标准库与 NumPy；有未命中时才导入 torch 和本机 PenGPT 上游代码。
- 本地只读资产：PenGPT-Chinese 5.2M 权重 SHA-256 `EC54AE49450AC64FDB26D6B39E26C7BF2D615B7D06113D7BBA86F9E3C23BEC80`，标准笔画 `glyph_kai.hand.parquet` SHA-256 `9E5E131810DE9DCFE86A7C127BF3D031BDF0807C9C71DB93D7E694F3D30241A2`；上游提交 `3301a43bbdb733d6afcf4a3d29294de259289cb7`。
- 固定采样：温度 `0.7`、基准风格、变体 `0`、CPU、torch 4 线程。调用方传入的 `--seed` 用于逐字生成（本轮示例为 0）；同稿重复字复用首次结果，不重新采样。

## 调用契约

```powershell
$py = (Resolve-Path 'target-round12/E/venv/Scripts/python.exe').Path
$env:PYTHONDONTWRITEBYTECODE = '1'
$env:PYTHONUTF8 = '1'
$env:PYTHONNOUSERSITE = '1'
$env:HF_HUB_OFFLINE = '1'
$env:TRANSFORMERS_OFFLINE = '1'

& $py tools/p0/pen-cache-r15/glyphs.py `
  --input target-round15/D/repro-001/input.txt `
  --cache target-round15/D/repro-001/glyph-cache `
  --out   target-round15/D/repro-001/glyphs-out `
  --seed 0
```

- `--input`：UTF-8、逐行纯汉字合成稿。`--cache`：调用方独占的缓存目录，可不存在；脚本只写这个目录。`--out`：必须不存在的输出目录。
- 成功退出 0；输出已存在、输入/模型/写出异常等失败非零。缺字是正常计数并退出 0，不伪造字形，不用其它字替代。
- `glyphs.py` 只向输出根目录写 `meta.json` 与 `trajectories.npz`；D 的证据渲染器可在其 `pages/` 新子目录另写页面，C 不需要运行该辅助脚本。读取清单的 `items`（`line`、`text`、`chars`、`skipped`、`placedArrays`）和轨迹摘要；`trajectories.npz` 必须用 `np.load(..., allow_pickle=False)` 读取。
- 键从 `L01_00_x`、`L01_00_y` 起，每对等长、有限 `float32`；x 已按原书写方向排好，y 保留模型原始方向（增大向下）。每笔末尾保留显式 pen-up 重复点；渲染时应以相邻重复点切分笔段，不要跨间隙连线。该格式与第十四轮逐行数组一致。
- **计数口径：** `totalChars/requestedChars` 是请求汉字次数，`renderedChars` 是实际放置数，`uniqueChars` 是实际放置的唯一字数，`newlyGenerated/generatedGlyphs` 是真实生成唯一字数，`cacheHits` 是实际放置且未造成新模型调用的次数（包含同进程首次生成后的重复字复用），`failedChars = requestedChars - renderedChars`，`cacheHitKeys` 是启动时直接命中现有缓存的唯一键数。`generationSeconds` 只含模型逐字生成；整进程成本另计。`corruptCacheEntries`、`missingShapeChars` 与逐行 `skipped` 用于故障和缺字审计。

### 缓存

- 沿用 `pencache-r14-v1` 键和条目格式：`entries/<keyHash>.npz`，含 `points`、`offsets`、`meta`；键覆盖缓存格式、模型、上游提交、权重 SHA-256、标准笔画 SHA-256、风格、字、种子、变体及采样参数。
- 单条写入使用同目录临时文件、`fsync`、原子替换；损坏或校验失败条目按未命中处理，只重新生成受影响字。
- 与第十四轮 D 的 40 个重叠字条目比较，缓存键和轨迹摘要均 **40/40** 一致。可将 R14 缓存条目复制到 C 自己的缓存目录预热；禁止改动旧缓存或 D 的缓存。
- **不要用 R14 C 的旧轨迹数组作逐值基线。** 旧 C 曾按整行多字上下文生成，本接口按唯一字独立种子生成并复用同字；两者键名和格式兼容，但同一字的采样长度/点值不必相同。C 应以本次交付的 `trajectories.npz` 绘制。

## 实测摘要

共同十行为 110 字次、79 唯一字；改末字后为 80 唯一字、仅「随」新增。

| 场景 | 字次 | 真实生成 | cacheHits | 缺字 | 轨迹进程墙钟 | 出图进程墙钟 | 端到端字/秒 | 峰值 RSS（轨迹/出图） |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| 空缓存首次 | 110 | 79 | 31 | 0 | 108.579 s | 1.372 s | 1.00 | 295.38 / 130.36 MiB |
| 热重开（并行负载下） | 110 | 0 | 110 | 0 | 1.059 s | 1.355 s | 45.57 | 35.93 / 133.21 MiB |
| 热重开（较低负载） | 110 | 0 | 110 | 0 | 0.434 s | 1.312 s | 63.00 | 35.75 / 131.29 MiB |
| 末段改一字 | 110 | 1 | 109 | 0 | 5.255 s | 1.244 s | 16.93 | 294.55 / 130.28 MiB |

- 冷运行的真实生成率为 `79 / 104.6917 s = 0.755` 字/秒，模型加载约 `0.355 s`；生成是冷成本主体。可用字吞吐（含同稿重复复用）为 `110 / 108.579 s = 1.013` 字/秒。
- 纯出图（只读轨迹）约 80～88 字/秒，不加载模型；热重开的端到端包含第二个 Python 进程的启动和 NPZ 校验/写出。并行 C 混排/读取进程活跃时观测到 45.57 字/秒；相关进程空闲时同法为 63.00 字/秒（50 字/秒只是探索目标，不承诺稳定达到）。
- 改一字只新增缓存条目「随」、只增加 1 次真实生成：`1 / 1.7392 s = 0.575` 字/秒生成阶段；前 9 行逐键数组完全不变，第 1 页 PNG 字节不变；第 10 行因首字换形、字宽变化导致首字数组与后续 x 平移，第 2 页相应变化。
- 缺字测试（`鼀`）：111 请求、110 放置、`failedChars=1`、`missingShapeChars=["鼀"]`，其所在行 `skipped` 明确记录，未生成假字；其余数组与冷页一致。
- 损坏回退：测试副本把「简」条目从 1,648 字节截断到 64 字节；只重生成该字（1 次新生成、109 次命中、`corruptCacheEntries=1`），数组摘要和两页 SHA-256 恢复为冷页。主缓存未被破坏。
- 已存在输出目录测试：退出码 2，明确报错且不覆盖原结果。首次实现曾因临时文件名拼接错误在写出阶段报 `TypeError`（两行冷运行），输出已清理；修正后以新缓存和新输出完整重验。详[研究稿](../../../docs/research/pen-cache-r15.md)。

## 复现

下面的命令只写 `target-round15/D/repro-001/` 新目录，不触碰旧缓存、其他线或正式应用。冷、热、改字三次共用一个新缓存，输入分别是原稿和改字稿；渲染命令对三个运行分别执行，`--out` 均为全新目录。

```powershell
$py = (Resolve-Path 'target-round12/E/venv/Scripts/python.exe').Path
$env:PYTHONDONTWRITEBYTECODE = '1'
$env:PYTHONUTF8 = '1'
$env:PYTHONNOUSERSITE = '1'
$env:HF_HUB_OFFLINE = '1'
$env:TRANSFORMERS_OFFLINE = '1'
$env:OMP_NUM_THREADS = '4'
$env:MKL_NUM_THREADS = '4'

$run = 'target-round15/D/repro-001'
$fixture = 'tools/p0/pen-cache-r15/inputs/fixture-10.txt'
& $py tools/p0/pen-cache-r15/glyphs.py --input $fixture `
  --cache "$run/cache" --out "$run/cold" --seed 0

& $py tools/p0/pen-cache-r15/glyphs.py --input $fixture `
  --cache "$run/cache" --out "$run/warm" --seed 0

& $py tools/p0/pen-cache-r15/glyphs.py `
  --input 'tools/p0/pen-cache-r15/inputs/fixture-10-changed.txt' `
  --cache "$run/cache" --out "$run/changed" --seed 0

& $py tools/p0/pen-cache-r15/render_pages.py --meta "$run/cold/meta.json" --out "$run/cold-pages"
& $py tools/p0/pen-cache-r15/render_pages.py --meta "$run/warm/meta.json" --out "$run/warm-pages"
& $py tools/p0/pen-cache-r15/render_pages.py --meta "$run/changed/meta.json" --out "$run/changed-pages"
```

若要与本报告的外部进程墙钟、峰值 RSS、CPU 同一口径，请为测量另起一个全新运行号，并用既有只读测量器包住每条命令；例如（输出目录仍须不存在）：

```powershell
& $py tools/p0/pen-speed-r14/measure_run.py `
  --phase "$run/cold-phase.json" --metrics "$run/cold-metrics.json" `
  --stdout "$run/cold-stdout.log" --stderr "$run/cold-stderr.log" -- `
  $py tools/p0/pen-cache-r15/glyphs.py --input $fixture --cache "$run/cache" --out "$run/cold" --seed 0
```

## 边界

- 页面是模型逐字轨迹经调用方固定网格和 Pillow 真实绘制，不是 PenGPT 原生整页；D 页不含公式或标点，不能当作 C 的最终含公式成品。
- 未做完整 6,864 字预热、全字库生成、OCR、审美或质量评分、正式手写引擎/POM 接入、真实作业或跨机性能；未在 D 线运行 C 的最终混排集成。
- 权重与字体沿用第十四轮研究使用约定，不随本轮文档或产物再分发；代码与说明只引用本机合成证据。

完整证据组织、逐项限制与图像路径见[研究稿](../../../docs/research/pen-cache-r15.md)。
