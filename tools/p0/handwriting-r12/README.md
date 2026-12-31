# 第十二轮 DPSK E · 手写生成复现脚本

本目录只包含本线自有脚本、统一合成输入和说明，不含第三方源码、权重或图片。第三方材料、venv、模型输出和视觉报告都在忽略目录 `target-round12/E/`。完整研究见 [docs/research/handwriting-r12.md](../../../docs/research/handwriting-r12.md)，可直接打开的视觉报告见 [report/index.html](../../../target-round12/E/runs/run-001/report/index.html)。

## 范围与许可

- 仅做独立实验；不改 `PaperFormula`、正式渲染器、POM、公共接口或其他模块。
- 只使用公开仓库、公开权重和本线合成文本；不训练、不上传、不读真实作业/账号/聊天/个人笔迹。
- 三项权重的非商业/研究条款已由用户在 2026-12-31 确认用于本轮本地评测；**这不等于允许随 QuietCampus 分发或商用**。Inkzi 权重明确非商业研究；PenGPT-Chinese 权重 research-only；Bimo 权重受 CASIA 等上游数据条款约束。扩大用途前需重新确认。
- 本机无 NVIDIA GPU；以下已验证路径全部是 CPU。GPU 显存未测。

## 本机已验证的环境

Windows 11 x64，Python 3.13.5，Intel Core Ultra 7 155H（16 核 / 22 逻辑线程），31.5 GB RAM。

```powershell
$run = "target-round12/E/runs/run-001"
$py  = "target-round12/E/venv/Scripts/python.exe"
New-Item -ItemType Directory -Path "$run/source","$run/weights","$run/outputs","$run/logs","$run/tmp" -Force | Out-Null
python -m venv target-round12/E/venv
& $py -m pip install --no-cache-dir torch==2.11.0+cpu torchvision==0.26.0+cpu --index-url https://download.pytorch.org/whl/cpu
& $py -m pip install --no-cache-dir numpy matplotlib pyarrow "pydantic>=2.10,<3" "ruamel-yaml>=0.18,<0.20" "safetensors>=0.5" "huggingface_hub>=1.0,<3" pillow fastdtw einops scipy psutil
```

实际安装（含依赖）耗时 249.437 s，venv 958.26 MiB。未写系统级包缓存或 PATH。

## 固定源码和权重

以下命令对应本轮实际使用的版本；下载前请再次确认公开权重的许可范围。`curl`/`tar` 只访问公开 GitHub/Hugging Face 地址。

```powershell
# Inkzi：源码 tag 2026-12-09，权重发布包（14,443,548 字节）
curl.exe -L --fail --output "$run/source/inkzi-3cf306.zip" https://codeload.github.com/merc-hecl/Inkzi/zip/3cf306390b3ac9ab179a0a585156abba9f010f45
curl.exe -L --fail --output "$run/weights/inkzi-model-2026-12-09.zip" https://github.com/merc-hecl/Inkzi/releases/download/2026-12-09/model-2026-12-09.zip
Expand-Archive "$run/source/inkzi-3cf306.zip" "$run/source/extracted-inkzi-3cf306"
Expand-Archive "$run/weights/inkzi-model-2026-12-09.zip" "$run/weights/extracted-inkzi-model-2026-12-09"
& $py -m pip install --no-deps --no-cache-dir (Get-ChildItem "$run/source/extracted-inkzi-3cf306" -Directory | Select-Object -First 1).FullName

# Bimo：源码 f8208f8，固定 HF revision 542d77e（55,130,749 字节/14 文件）
curl.exe -L --fail --output "$run/source/bimo-f8208f.zip" https://codeload.github.com/barium3/Bimo/zip/f8208f8aa58ed1a99a95c7a542aaf267aa589859
Expand-Archive "$run/source/bimo-f8208f.zip" "$run/source/extracted-bimo-f8208f"
& $py -m pip install --no-deps --no-cache-dir (Get-ChildItem "$run/source/extracted-bimo-f8208f" -Directory | Select-Object -First 1).FullName
$env:HF_HUB_DISABLE_IMPLICIT_TOKEN = "1"   # 不让 Hub 读取用户凭据
$env:HF_HUB_DISABLE_TELEMETRY = "1"
& $py -m bimo --cache-dir "$run/weights/bimo-hf" download
$env:BIMO_HOME = (Get-ChildItem "$run/weights/bimo-hf" -Recurse -Directory -Filter "542d77e85394d3f308589e56c58b58c09b2003be" | Select-Object -First 1).FullName
& $py -m bimo --offline --assets $env:BIMO_HOME verify

# PenGPT-Chinese：源码 v0.1，父 PenGPT 1f53c20，权重 v0.1
curl.exe -L --fail --output "$run/source/pengpt-chinese-3301a4.zip" https://codeload.github.com/AllenReder/PenGPT-Chinese/zip/3301a43bbdb733d6afcf4a3d29294de259289cb7
curl.exe -L --fail --output "$run/source/pengpt-1f53c20.zip" https://codeload.github.com/greydanus/pengpt/zip/1f53c20efb2d652c7bba2e7ed80ccfcbdcb6c72c
Expand-Archive "$run/source/pengpt-chinese-3301a4.zip" "$run/source/extracted-pengpt-chinese-3301a4"
Expand-Archive "$run/source/pengpt-1f53c20.zip" "$run/source/extracted-pengpt-parent"
curl.exe -L --fail --output "$run/weights/pengpt-chinese-5.2M.pt" https://github.com/AllenReder/PenGPT-Chinese/releases/download/v0.1/pengpt-chinese-5.2M.pt
curl.exe -L --fail --output "$run/weights/glyph_kai.hand.parquet" https://github.com/AllenReder/PenGPT-Chinese/releases/download/v0.1/glyph_kai.hand.parquet
$penRepo = (Get-ChildItem "$run/source/extracted-pengpt-chinese-3301a4" -Directory | Select-Object -First 1).FullName
$parent  = (Get-ChildItem "$run/source/extracted-pengpt-parent" -Directory | Select-Object -First 1).FullName
Copy-Item -LiteralPath $parent -Destination (Join-Path $penRepo "pengpt") -Recurse
Push-Location (Join-Path $penRepo "pengpt")
Get-Content ..\pengpt-zh.patch -Raw -Encoding UTF8 | & "C:\Program Files\Git\usr\bin\patch.exe" -p1
Pop-Location
New-Item -ItemType Directory -Path (Join-Path $penRepo "data") -Force | Out-Null
Copy-Item "$run/weights/glyph_kai.hand.parquet" (Join-Path $penRepo "data/glyph_kai.hand.parquet") -Force
```

说明：本机在项目目录中运行 `git apply` 时被 Git 解释为主仓库上下文并跳过补丁，因此实际使用 Git for Windows 的 GNU `patch.exe -p1`；补丁只有 `pengpt.py` 一个目标，应用后 `CharTokenizer` 已存在。权重来源和 SHA-256 在本目录的输入说明与研究稿第 2.3 节列出。

## 统一输入

`inputs/unified_main.txt` 原文：

> 质点沿水平直线做简谐振动。振动一次，位移回到原值。初速度为零，振幅为 0.08 m。

`inputs/unified_extra.txt`、`inputs/unified_digits.txt`、`inputs/unified_formula.txt` 分别为“振动、速度、平衡位置”、0123456789 和公式。文件末尾可有换行，但传给 CLI 前要 `TrimEnd("`r","`n")`；本报告的输入指纹按实际传入字符串（无末尾换行）计算。

## 已实跑命令

### Inkzi

```powershell
$ink = (Get-ChildItem "$run/weights/extracted-inkzi-model-2026-12-09" -Directory | Select-Object -First 1).FullName
$env:HF_HUB_OFFLINE = "1"
# 作者原例（字节级复现）
& $py -m inkzi.inference 中 Hello 新年快乐 "I can write" --run $ink --device cpu --out "$run/outputs/inkzi/author.png"
# 统一主句原样（预期失败：中文逗号不在词表）
& $py -m inkzi.inference "质点沿水平直线做简谐振动。振动一次，位移回到原值。初速度为零，振幅为 0.08 m。" --run $ink --device cpu --out "$run/outputs/inkzi/unified_main.png"
# 5 行人工拆句：inputs/unified_line1.txt ... line5.txt 分别调用，不改字、只删去不支持的中文逗号；然后用 Compose-Line-Page.py 原像素拼版
& $py .\tools\p0\handwriting-r12\Compose-Line-Page.py --out "$run/outputs/inkzi/unified_page_manual.png" --margin 70 --gap 42 `
  "$run/outputs/inkzi/unified_line1.png" "$run/outputs/inkzi/unified_line2.png" "$run/outputs/inkzi/unified_line3.png" "$run/outputs/inkzi/unified_line4.png" "$run/outputs/inkzi/unified_line5.png"
```

### Bimo

```powershell
$env:BIMO_OFFLINE = "1"
$env:HF_HUB_OFFLINE = "1"
$env:BIMO_HOME = (Get-ChildItem "$run/weights/bimo-hf" -Recurse -Directory -Filter "542d77e85394d3f308589e56c58b58c09b2003be" | Select-Object -First 1).FullName
# 作者 quickstart 的“山水”
& $py -m bimo --offline --assets $env:BIMO_HOME write "山水" --svg "$run/outputs/bimo/author.svg" --record "$run/outputs/bimo/author.json"
# 统一主句：官方布局/连续页面；中文逗号按官方 --map-punctuation 映射
& $py -m bimo --offline --assets $env:BIMO_HOME write "质点沿水平直线做简谐振动。振动一次，位移回到原值。初速度为零，振幅为 0.08 m。" `
  --map-punctuation --continuous --bounds 0 0 1400 1800 --font-size 92 --padding 70 --direction horizontal --line-spacing 54 `
  --svg "$run/outputs/bimo/unified_main.svg" --record "$run/outputs/bimo/unified_main.json"
# 公式（预期失败：第 1 单元 x 不在按字字表）
& $py -m bimo --offline --assets $env:BIMO_HOME write "x(t)=A cos(ωt+φ)" --map-punctuation --svg "$run/outputs/bimo/unified_formula.svg"
```

### PenGPT-Chinese

```powershell
$penRepo = (Get-ChildItem "$run/source/extracted-pengpt-chinese-3301a4" -Directory | Select-Object -First 1).FullName
$env:MPLCONFIGDIR = "$run/tmp/mpl"
# 作者诗句；seed 0、temperature 0.7、width 3.0
& $py (Join-Path $penRepo "scripts/write.py") "$run/weights/pengpt-chinese-5.2M.pt" `
  "床前明月光疑是地上霜举头望明月低头思故乡" "$run/outputs/pengpt/author.png" --width 3.0 --device cpu
# 统一 28 个唯一汉字的同字号表；人工换行，不当作原生整页
& $py .\tools\p0\handwriting-r12\Run-PengPT-Sheet.py --source $penRepo `
  --checkpoint "$run/weights/pengpt-chinese-5.2M.pt" `
  --inputs .\tools\p0\handwriting-r12\inputs\unified_main.txt .\tools\p0\handwriting-r12\inputs\unified_extra.txt `
  --out "$run/outputs/pengpt/unified_sheet_w30.png" --meta "$run/outputs/pengpt/unified_sheet_w30.json" `
  --seed 0 --temperature 0.7 --width 3.0 --device cpu
# 失败样本：temperature 1.0，seed 1，12 字
& $py (Join-Path $penRepo "scripts/write.py") "$run/weights/pengpt-chinese-5.2M.pt" "质点沿水平直线做简谐振动" `
  "$run/outputs/pengpt/stress_t1.png" --temperature 1.0 --seed 1 --width 3.0 --device cpu
```

## 资源测量与报告资产

```powershell
# 以作者样例或统一稿命令为例，测量墙钟/峰值 RSS；完整实际命令见研究稿
& $py .\tools\p0\handwriting-r12\Measure-Process.py --log "$run/logs/measured-example.json" -- $py ...

# 生成视觉报告使用的本地副本和 1:1 原始像素局部
& $py .\tools\p0\handwriting-r12\Prepare-Report-Assets.py
```

`Measure-Process.py` 只采样子进程及子进程树 RSS，不能测 GPU 显存；`Prepare-Report-Assets.py` 只复制/裁剪，不拉伸或改字体。报告 `target-round12/E/runs/run-001/report/index.html` 引用本地 `assets/`，不含远程脚本/字体/图片。

## 已知问题与不要外推的事项

- Inkzi：中文逗号 `，`、希腊字母 `ω/φ` 不在公开词表；原生长句会压小并出现错漏；不支持多行/整页。`--out` 是模型原生单行渲染，不是应用排版。
- Bimo：中文数字/小数/Latin 形态不足；公式不在原生字表；连续/组件/补笔属于上游实验功能；`--map-punctuation` 只对官方列出的少数中文标点做 ASCII 映射。
- PenGPT：只接受有标准笔画的汉字；输出是非汉字跳过；需要人工排版；温度/seed 会改变质量，报告展示了 T=1.0 失败样本，不能只报最佳种子。
- 没做 OCR、用户目检问卷、DTW、风格分类、真实作业质量、GPU 性能或跨机器复现；本线只能说“本机可见效果、可复跑和可查证据”，最终视觉接受度由用户决定。
