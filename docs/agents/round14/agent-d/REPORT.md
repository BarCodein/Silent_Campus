# DPSK D · 第十四轮交付

- STARTED　2026-12-31 18:17:47 北京时间；`docs/agents/round14/README.md` 为 `STATE=RUNNING`，HEAD 与 BASE 均为 `134e9c6f30f570cb7bbbf291ae1e0ef3606106d7`；开工前已查 `git status --short`，保留其他线既有修改。范围仅 PenGPT-Chinese CPU 吞吐与多字形缓存探索，写入 `tools/p0/pen-speed-r14/`、`docs/research/pen-speed-r14.md` 与本 REPORT；临时文件、缓存、脚本输出和指标产物只写 `target-round14/D/` 下新运行号。复用本机已有 PenGPT 权重、标准笔画和 Python 环境，只使用[共同合成稿](../FIXTURE.md)的五行中文，重复组用于缓存；不下载、不训练、不上传、不打包、不改系统或旧环境、不接真实平台、不读私人资料、不调用模型服务，不派子任务，不切分支、暂存、提交或推送。

- READY　2026-12-31 18:43:52 北京时间；从 STARTED 起约 26 分 05 秒，等待本人 0，无阻塞挂起。最终复核时 `docs/agents/round14/README.md` 仍为 `STATE=RUNNING`，HEAD 与 BASE 仍为 `134e9c6f30f570cb7bbbf291ae1e0ef3606106d7`。**交付结论：D 线离线实验完成；冷生成 3～5 字/秒探索目标未达到，热缓存达到 50 字/秒目标但单组接近边界，并发没有稳定加速证据。** 这不是正式手写引擎接入或产品质量验收。

## 结论摘要

- **冷生成：** 同稿官方逐行基线 48 字全部重新采样，61.649 秒、0.779 可用字/秒；空轨迹缓存首跑 48 请求字中实际生成 40 个唯一字、8 次同页重复复用，56.938 秒、0.843 可用字/秒、真实生成率 0.754 字/秒。四线程 8 字批量的真实生成率为 1.100 字/秒（端到端 0.715 字/秒）。未达到 3～5 字/秒探索目标，已如实交付实测，没有以查表或删失败字充数。
- **热缓存：** 新进程不导入 torch、不加载权重，只读取并校验缓存轨迹、实际重绘为 PNG：单组 48 字 **63.542 字/秒**，三组重复长稿 144 字 **175.086 字/秒**，均高于 50 字/秒探索目标；在首次方向作废的 run-001 中同类单组为 49.172 字/秒，说明单组落在目标边界且受主机波动影响，不能承诺稳定达到。缓存命中的字不计入新推理。
- **缓存与失效：** 冷缓存、预置 20/40 键的部分命中、重开全热、1 个损坏条目回退后，四张 48 字页面均为 **1600×844、210,072 字节、SHA-256 `D400FCD67ED2E08D4DA8677D5571C3DA2773D13CE5B32DA3E94F69E775C4057D`**。损坏条目被识别并只重生成该字（1 次真实推理），其余 47 次命中；改变版本、权重/笔画哈希、风格、温度、种子或变体后，40/40 个查找键全部未命中。缺字 `鼀`（U+9F00）明确计 1 个失败字；请求第 3 个变体时 16 字失败、未借用 seed 0/1。
- **并发/线程：** 8 字批量 1/2/4 线程的端到端为 0.362/0.499/0.715 字/秒，4 线程明显快于 1 线程但未线性利用 4 核；两进程×2 线程的 16 字墙钟 19.938 秒，对比单进程 4 线程的 21.176 秒，仅约 6% 差（前一轮为 0%）；两进程峰值 RSS 731.47 MiB，对比单进程 361.90 MiB。**不能证明稳定并发加速，默认建议单进程 4 线程。** 40 字批量为 0.776 字/秒，不比 8 字批量更快。
- **瓶颈：** 外部整进程墙钟中官方基线的逐笔自回归生成占 58.098/61.649 秒（94.2%），冷缓存生成占 53.059/56.938 秒（93.2%）；模型加载仅 0.34～0.39 秒，布局/绘制/写 PNG 约 0.15～0.23 秒。热缓存把生成降为 0 后，整进程时间主要落在进程/导入、缓存读取校验和绘制上。这是单次共享主机实测，不是多重复基准或 SLA。

## 交付范围与证据

- 新增代码/说明在 [tools/p0/pen-speed-r14/](../../../../tools/p0/pen-speed-r14/README.md)：`pen_speed.py`、`measure_run.py`、`cache_tools.py`、`assemble_metrics.py`、`run_fixture.py`、README、两份合成输入。新增研究稿 [docs/research/pen-speed-r14.md](../../../../docs/research/pen-speed-r14.md)。仅另写本 REPORT 与 `target-round14/D/` 产物；未改正式手写引擎、POM、公共接口、其他线或旧实验/权重/venv，未暂存、提交或推送。
- 最终证据运行 [run-002](../../../../target-round14/D/run-002/)：完整编排墙钟 **318.81 秒**（5 分 18.81 秒），顺序 15 个子运行全部退出 0。入口为 [metrics.json](../../../../target-round14/D/run-002/metrics.json)：顶层字段对应 `cache-cold`，`runs` 含 `baseline`、`cold`、`partial`、`warm`、`warm-long`、`corrupt-fallback`、`missing`、`variant-pair`、`variant-missing`、`batch-full`、`batch-single-16`、`batch-t1`、`batch-t2`、`batch-t4`、`concurrency`，每项含 `mode`、`inputSha256`、`seed`、`threads`、`requestedChars`、`uniqueChars`、`renderedChars`、`failedChars`、`cacheHits`、`elapsedSeconds`、`peakRssMiB`、`outputBytes` 以及加载/首次生成/生成/查询/写入/绘制分阶段耗时。
- 最终样张是模型原始轨迹的调用方网格排版，不是 PenGPT 原生整页： [冷缓存页](../../../../target-round14/D/run-002/cold/page.png)、[全热页](../../../../target-round14/D/run-002/warm/page.png)、[三组重复长稿](../../../../target-round14/D/run-002/warm-long/page.png)、[变体重复段](../../../../target-round14/D/run-002/variant-pair/page.png)、[缺字页](../../../../target-round14/D/run-002/missing/page.png)、[变体缺失严格页](../../../../target-round14/D/run-002/variant-missing/page.png)、[坏缓存回退页](../../../../target-round14/D/run-002/corrupt-fallback/page.png)、[官方逐行基线](../../../../target-round14/D/run-002/baseline/page.png)、[批量 40 字页](../../../../target-round14/D/run-002/batch-full/page.png)。已目检基线、热长稿、变体、变体缺失和缺字页，方向正确、无裁切；冷/热/部分/坏回退四张以 SHA-256 逐字节一致核验。
- 主要文件与缓存：缓存 `cache-main` 40 条、72,507 字节（平均 1,812.7 字节/唯一字），变体缓存 4 条、7,990 字节；输入五行稿 48 汉字、40 唯一字。容量外推约 12.44 MB（11.87 MiB）/单变体、35.6 MiB/三变体，以及 6,864 字单变体冷生成约 2.53 小时，均已在研究稿明确标为**估计而非全表实测**。

## 方法与实现

- `pen_speed.py --mode baseline`：复用上游 `write_paragraph` 按行生成，`seed=0`、`temperature=0.7`、`max_tokens=511`、`n_at_a_time=1`、`burn_in=0`；把生成、模型加载和绘制分开。`--mode cache`：使用官方单字 `write_paragraph` 逐字生成，键由缓存版本、源码 commit、checkpoint SHA-256、标准笔画 SHA-256、风格、汉字、seed、variant 及采样参数组成；轨迹以压缩 NPZ 存 `points`、`offsets`、`meta`，写临时文件后原子替换，读取禁止 pickle 并核对结构/内容哈希。首次/部分/全热/坏条目都按真实缓存状态统计。
- 冷生成不使用批量采样回填缓存：临时按行独立种子探针发现同一 seed 下“谐”与官方单字逐 token 一致、“简”在批内变长到 98（单字 82），说明批量数值/计算路径会改变采样轨迹。因此批量仅作吞吐可行性测量，使用共享 `torch.Generator`，明确不声称与按字同种子等价。该探针记录在 `target-round14/D/run-001/probe-rowseed.log`。
- `measure_run.py` 以 `psutil` 每 0.02 秒采样进程树 RSS 和 CPU，最终给出外部子进程墙钟、峰值 RSS、CPU 秒与利用率、最大进程数和逻辑线程；不把并行子进程耗时相加。正常路径 1 进程×4 intra-op 线程（interop=1），受控并发 2 进程×2 线程，总计算线程预算 4，未超过两进程。
- `run_fixture.py` 在新运行目录顺序重建全部实验；`cache_tools.py` 只在副本上准备 20 键子集和单条目损坏并做 7 种键改变检查；`assemble_metrics.py` 生成顶层聚合。页面由 1600 px 宽、104×132 px 网格、360 px/单位、2× 超采样、1.8 px 墨线的 Pillow 折线栅格化后导出，**不是系统字体或模型原生页面**。

## 关键实测表

| 运行 | 配置 | 请求 / 实际绘制 / 新生成 / 命中 / 失败字 | 墙钟 s | 峰值 RSS MiB | CPU s / 利用率 | 可用字/秒 |
|---|---|---|---:|---:|---:|---:|
| `baseline` | 官方逐行，4 线程 | 48 / 48 / 48 / 0 / 0 | 61.649 | 314.09 | 227.891 / 369.7% | 0.779 |
| `cold` | 空缓存、按字单生成，4 线程 | 48 / 48 / 40 / 8 / 0 | 56.938 | 317.11 | 207.391 / 364.2% | 0.843 |
| `partial` | 预置 20 个唯一键 | 48 / 48 / 20 / 28 / 0 | 29.670 | 318.77 | 104.406 / 351.9% | 1.618 |
| `warm` | 新进程全热，不导入 torch | 48 / 48 / 0 / 48 / 0 | 0.755 | 71.89 | 0.562 / 74.5% | 63.542 |
| `warm-long` | 新进程全热，五行重复三组 | 144 / 144 / 0 / 144 / 0 | 0.822 | 129.51 | 0.734 / 89.3% | 175.086 |
| `corrupt-fallback` | 1 个条目截断后回退生成 | 48 / 48 / 1 / 47 / 0 | 5.884 | 328.13 | 13.156 / 223.6% | 8.158 |
| `missing` | 追加缺笔画汉字 `鼀` | 49 / 48 / 0 / 48 / 1 | 3.741 | 319.06 | 4.141 / 110.7% | 12.829 |
| `variant-pair` | 「简」「谐」× seed 0/1 | 32 / 32 / 4 / 28 / 0 | 11.856 | 324.61 | 35.469 / 299.2% | 2.699 |
| `variant-missing` | 请求第 3 个变体、严格不替换 | 48 / 32 / 0 / 32 / 16 | 0.618 | 75.31 | 0.453 / 73.3% | 51.752（仅成功部分） |
| `batch-t1` | 1 线程×批量 8 | 8 / 8 / 8 / 0 / 0 | 22.123 | 349.71 | 21.094 / 95.3% | 0.362 |
| `batch-t2` | 2 线程×批量 8 | 8 / 8 / 8 / 0 / 0 | 16.024 | 351.98 | 26.875 / 167.7% | 0.499 |
| `batch-t4` | 4 线程×批量 8 | 8 / 8 / 8 / 0 / 0 | 11.191 | 355.09 | 33.344 / 298.0% | 0.715 |
| `batch-full` | 4 线程×批量 8，5 批 | 40 / 40 / 40 / 0 / 0 | 51.556 | 381.25 | 184.641 / 358.1% | 0.776 |
| `batch-single-16` | 单进程 4 线程，16 字 | 16 / 16 / 16 / 0 / 0 | 21.176 | 361.90 | 66.906 / 316.0% | 0.756 |
| `concurrency` | 两进程×2 线程，16 字 | 16 / 16 / 16 / 0 / 0 | 19.938 | 731.47 | 63.016 / 316.1% | 0.802 |

更细的阶段耗时、真实生成字/秒、每张页面尺寸与字节数、全部页面哈希见 [研究稿第 4 节](../../../../docs/research/pen-speed-r14.md) 与各子运行的 `metrics.json`。`variant-pair` 与 `variant-missing` 的 `uniqueChars=2` 只数两个不同汉字，变体区别另在 `variantOrder`/键中；`missing` 的 `uniqueChars=41` 包含未覆盖的 `鼀`。

## 失败、界限与修正

- **首个实质失败及修复：** run-001 首版新栅格器把 y 方向在 Pillow 中写反，首轮所有页面上下颠倒。对照 R13 已验收的 `line-01.png` 确认模型缓存轨迹正确后，只修绘制映射；在全新的 **run-002** 完整重跑 15 个子运行后才作为最终交付。run-001 的旧页面、旧指标保留作失败记录（[旧基线页](../../../../target-round14/D/run-001/baseline/page.png)），未挑选其数值冒充最终结果。另有一次 shell 的 `Join-Path` 参数错误在任何 Python/模型运行之前退出，修正后继续，不是模型失败。
- **失败闭环：** 缺笔画汉字被明确拒绝并保留空白格；截断 NPZ 被校验识别并只重生成 1 字；变体失效严格返回失败而非借用其它变体；版本/参数键全部换键不命中。未发现自动重试、伪造完成或把命中当新推理的代码路径。
- **未达目标：** 冷生成 3～5 字/秒没有配置达到；热缓存长稿达到 50 字/秒，单组在最终为 63.54、在已作废的 prelim 为 49.17，处于边界且受主机负载影响。批量共享 RNG 与按字官方调用不等价，不能拿批量数字充当缓存同键复现。
- **未验：** 未跑全表 6,864 字形预暖、多用户并发写缓存、磁盘介质损坏/断电、不同 CPU/Windows、PyTorch 版本、真实页面或正式渲染器；未做 OCR/字形正确性/审美/用户偏好。权重 research-only，不进入正式产品或分发。页面是合成稿与调用方布局，不能称为模型原生整页。
- **最小后续动作：** A 若要继续，只用本线可复核脚本/结果评估“按需懒缓存 + 单进程 4 线程”；如未来考虑产品集成，另行核对权重许可、实际业务调用频次和重复字比例后再决定，不改正式渲染器。需要稳定 3～5 字/秒或并发收益时必须扩大为多重复、更多机器和推理路径实验，本轮不预支结论。

## 输入摘要与复现

- 固定五行稿：[five-lines.txt](../../../../tools/p0/pen-speed-r14/inputs/five-lines.txt)，149 字节文件 SHA-256 `BF7E0E41017B078DBFBD2F7EE23D684B523A534C79CD375EA36F79C09DA2E27A`；规范化五行文本（LF、无末尾换行）SHA-256 `406B04A853FB497AA64DC006EADECFC61C3C1EAEC81996850062900DD393E7A1`。48 汉字、40 唯一字；共同样板来源 [FIXTURE.md](../FIXTURE.md)。
- 权重/标准笔画 SHA-256 与大小见前文；`variant-repeat.txt` 50 字节 SHA-256 `6AC1615446EB6961A57F6F8B4A4AF07370A30A90C26EDCF2682A67F1D4C09291`；缺字测试输入在 `run-002/missing-input.txt`（追加 `鼀` U+9F00）。
- 脚本 SHA-256：`pen_speed.py` `8A186C7A0003A1F252A13C8C6CEA7F13F4036CE5652D76695FCDCABBFFCC0E7F`；`measure_run.py` `CBD6EEEAAC21E3DA91C7C3C816AC777158F0695AD722553087B7036156CB2C64`；`cache_tools.py` `D0F007273D0D2209DDBE620883BD373C7AC142D69362D7FCF60C1BD9C9B974F1`；`assemble_metrics.py` `9A7D719F6108076B69E702F4AF35A12E6555138272038346C81F17864253A285`；`run_fixture.py` `7B939CB4FAF5BF5CDDFAA0A7C0A047BD1727353AE8B90969E9F8A7C06C76F55D`。顶层 `metrics.json` SHA-256 `FF1F517C63A9B33986ACCB50A7287A5A8341EC0DC5CA6F53FC43F56A8F2979D2`；最终研究稿 24,923 字节、工具 README 4,669 字节。
- 复现（从仓库根、使用已有只读 venv；新目录不覆盖已有运行）：

```powershell
$py = (Resolve-Path 'target-round12/E/venv/Scripts/python.exe').Path
$env:PYTHONDONTWRITEBYTECODE='1'
$env:PYTHONUTF8='1'
$env:PYTHONNOUSERSITE='1'
$env:HF_HUB_OFFLINE='1'
$env:TRANSFORMERS_OFFLINE='1'
& $py tools/p0/pen-speed-r14/run_fixture.py --run target-round14/D/repro-001
```

  `run_fixture.py` 顺序运行全部 15 组并生成 `metrics.json`；也可用 [README](../../../../tools/p0/pen-speed-r14/README.md) 中的单条 `measure_run.py` 命令复跑冷/热路径。它不使用 C、不联网、不下载，不覆盖旧运行。

## 释放与停写

run-002 的 15 个子运行均退出 0，所有 `run_fixture.py` / `measure_run.py` / `pen_speed.py` 进程已结束；受控并发最多同时两个子进程，完成后无后台服务、监听端口、锁文件进程或待释放权限。未下载任何字节，未安装/升级软件、系统字体、注册表或永久环境，未访问真实账号、网站或私人资料；旧 `target-round12/E/` 环境只读，最终检查未见本轮新写 `.pyc`。保留 `target-round14/D/run-001/`（首个方向错误失败记录）、`run-002/`（最终 15 组指标、缓存、日志、样张与输入副本）供 A 复核；不提交/暂存/推送。开工和结束均保留其他线既有修改；本线变更只在 `tools/p0/pen-speed-r14/`、`docs/research/pen-speed-r14.md` 和本 REPORT。最终再次核对开关为 `RUNNING`、HEAD=BASE；报告完成后立即停写，停写时间 **2026-12-31 18:43:52 北京时间**，后续仅做只读复核。
