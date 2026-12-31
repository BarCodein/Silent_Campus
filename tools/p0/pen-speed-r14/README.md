# D · PenGPT-Chinese CPU 吞吐与多字形轨迹缓存

第十四轮 D 线独立实验。状态：**READY**（完成指定实测；3～5 字/秒冷生成探索目标未达到，热缓存长稿达到 50 字/秒目标；详见[研究稿](../../../docs/research/pen-speed-r14.md)）。

## 范围与固定资产

- 仅使用共同合成输入、既有本机 PenGPT-Chinese 5.2M 权重和标准笔画、既有 Python 环境。**不下载、不训练、不上传、不打包、不接正式应用、不读取真实作业/账号/个人材料。**
- 代码 Apache-2.0；PenGPT-Chinese 权重沿用 R12 的 research-only 约定，本目录与产物不分发权重。来源和许可见[研究稿](../../../docs/research/pen-speed-r14.md)。
- 旧实验/权重/环境在 `target-round12/E/runs/run-001/` 下只读；本轮所有输出在 `target-round14/D/run-002/`。`run-001` 是首次尝试，因新渲染器纵轴方向反了而整批作废，保留作首个失败记录。

## 文件

- `inputs/five-lines.txt`：共同合成的五行固定稿（48 个汉字，40 个唯一字）。
- `inputs/variant-repeat.txt`：同字重复的辅助变体样张输入（两行：一行 8 个「简」、一行 8 个「谐」）。
- `pen_speed.py`：官方逐行基线、按字轨迹缓存（冷/部分/全热）、实际 Pillow 栅格化和 PNG 导出；另有批量、线程/并发探针。
- `measure_run.py`：外部 wall、进程树 CPU/峰值 RSS 采样；把阶段指标合并成 `metrics.json`。
- `cache_tools.py`：只在测试副本上做前 20 个唯一字子集、单条目损坏、键分离检查。
- `run_fixture.py`：在新运行目录按顺序生成全部最终实验与 `metrics.json`；拒绝覆盖已有目录。
- `assemble_metrics.py`：汇总 15 个子运行的顶层 `metrics.json`（顶层标量取 `cache-cold`，全部运行在 `runs`）。

## 复现

在仓库根目录运行；使用上轮已有但只读的 CPU 环境和本地权重，不需要网络：

```powershell
$py = (Resolve-Path 'target-round12/E/venv/Scripts/python.exe').Path
$env:PYTHONDONTWRITEBYTECODE = '1'
$env:PYTHONUTF8 = '1'
$env:PYTHONNOUSERSITE = '1'
$env:HF_HUB_OFFLINE = '1'
$env:TRANSFORMERS_OFFLINE = '1'
& $py tools/p0/pen-speed-r14/run_fixture.py --run target-round14/D/repro-001
```

脚本会创建新目录（不要覆盖已有运行），顺序运行基线、冷缓存、热缓存、长稿、部分命中、坏缓存回退、缺字、变体、批量、线程和两进程并发。预计约 5.5 分钟，仅启动短生命周期 Python 进程，受控并发最多两进程、每个两计算线程（正常路径四个 intra-op 线程），不启动服务。

只复跑一条路径时也通过 `measure_run.py`，例如：

```powershell
& $py tools/p0/pen-speed-r14/measure_run.py `
  --phase target-round14/D/newrun/warm/phase.json `
  --metrics target-round14/D/newrun/warm/metrics.json `
  --stdout target-round14/D/newrun/warm/stdout.log `
  --stderr target-round14/D/newrun/warm/stderr.log -- `
  $py tools/p0/pen-speed-r14/pen_speed.py --mode cache --label warm-reopen `
  --input tools/p0/pen-speed-r14/inputs/five-lines.txt `
  --out target-round14/D/newrun/warm --phase target-round14/D/newrun/warm/phase.json `
  --cache-dir target-round14/D/newrun/cache-main
```

热路径脚本不导入 torch、不加载权重，但会读取校验缓存并实际把轨迹绘制成 PNG。冷生成由官方 `write_paragraph` 单字调用逐字完成；批量探针另用一次模型调用并行多行，仅用于吞吐可行性，不用于填充按字缓存（其共享随机流不等同于单字官方调用）。

## 结果入口

- 顶层指标：[metrics.json](../../../target-round14/D/run-002/metrics.json)；15 个子运行的 `metrics.json`、`phase.json`、stdout/stderr 在 `target-round14/D/run-002/<运行名>/`。
- 冷/热页面：`target-round14/D/run-002/cold/page.png`、`warm/page.png`、`warm-long/page.png`。
- 变体：`variant-pair/page.png`（上半部两行 seed 0、下半部两行 seed 1）；缺字、坏缓存、部分命中和批量页面在同一运行目录。
- 完整数值、阶段耗时、内存/CPU/磁盘、失败与建议见[研究稿](../../../docs/research/pen-speed-r14.md)。

## 不能外推的事

- 输出是调用方把逐字轨迹排在固定网格后由 Pillow 画出的页面，**不是 PenGPT 原生整页**；没有做 OCR、质量评分或审美结论。
- 每次配置单次运行，共享主机负载会影响墙钟；没有 GPU、不同硬件或正式应用性能数据。
- 缓存是文件式轨迹缓存，不是正式应用的持久化层；未接入 QuietCampus。权重仍只限本轮授权的本地研究用途。
