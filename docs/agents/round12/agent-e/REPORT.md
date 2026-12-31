# E 线 · 第十二轮开源手写生成复现记录

- STARTED　2026-12-31 15:51:01 +08:00；BASE=`8b1b64c75f5607e4ae1a660684b61f89b6dbe29a`；范围 E121–E123：初筛至少 10 个公开项目、深读至少 5 个、争取本机复现 3 条不同技术路线，交付本地 HTML 视觉对照、研究稿与可复现入口。仅用公开资料和合成输入，不训练、不安装系统组件、不读私人资料、不改正式渲染器。
- FINISHED　2026-12-31 16:34:53 +08:00；HEAD=`8b1b64c75f5607e4ae1a660684b61f89b6dbe29a`（等于 BASE），`STATE=RUNNING`（未改）；实际工作约 44 分钟。
- **交付状态：PARTIAL。** 已完成 14 项初筛、8 项深读、3 个项目本机 CPU 实跑，以及离线视觉报告、研究稿和脚本；但三个实跑项目都属于**在线轨迹生成**（Inkzi、PenGPT-Chinese 为离散 token，Bimo 为字符计划 + 连续坐标），没有实跑图像扩散或真实笔迹少样本风格迁移等成熟路线。SDT、One-DM、TGC-Diff 等未跑原因是 GPU、中文权重未公开/未获下载许可或权重未取得确认，不能把“3 个项目”写成“3 种完整技术范式已验证”，也不能把本轮结果当作正式接入推荐。
- 等待与授权：只等待过用户一次集中确认（约 16:01），确认后继续下载并本机评测获准的三项权重与 CPU 依赖；未轮询其他线、未等待外部服务、未再申请扩大范围。该确认仅覆盖 Inkzi、Bimo、PenGPT-Chinese 的本地非商业研究评测，不外推为商用、再分发、训练、上传或集成许可。

## 1. 用户可用交付

- 视觉报告：[打开本地 HTML](../../../../target-round12/E/runs/run-001/report/index.html)（绝对路径 `D:\codes\SilentCampus\target-round12\E\runs\run-001\report\index.html`）。默认页可离线打开，同屏对照三个项目的官方原例、本机同输入、统一稿、当前确定性基线，并附 1:1 原始像素局部、失败样本、候选表、资源和选型结论。
- 研究稿：[第十二轮 E · 开源手写生成器复现和视觉选型](../../../research/handwriting-r12.md)。
- 工具与复现说明：[handwriting-r12/README.md](../../../../tools/p0/handwriting-r12/README.md)。
- 原始运行物料：`target-round12/E/runs/run-001/`（忽略目录），含 `source/`、`weights/`、`outputs/`、`logs/`、`tmp/`、`report/` 和隔离环境 `target-round12/E/venv/`。

## 2. 实际完成情况

| 任务 | 结果 |
|---|---|
| E121 初筛 | **完成 14 个独立项目**：Inkzi、Bimo、PenGPT-Chinese、SDT、One-DM、TGC-Diff、InkFormer、DiffBrush、HiGAN+、handwriting-synthesis、WordStylist、UniCalli、CalliGAN、HCCG-CycleGAN。fork、字体工具、派生仓库和旧轮重排未计为独立项目。 |
| E122 深读 | **完成 8 项**：3 个实跑项目 + SDT、One-DM、TGC-Diff、InkFormer、DiffBrush；记录许可、权重入口、环境、失败证据和未跑原因。 |
| E123 实跑与交付 | **完成 3 个项目实跑和本地视觉交付；未完成成熟图像扩散/少样本风格迁移路线实跑，因此状态 PARTIAL。** 三个项目均使用官方程序或官方补丁、CPU、固定公开版本；未改正式渲染器。 |

## 3. 隔离、环境与验证级别

- 验证级别：**L2 本线独立实验**（隔离安装、真实原程序推理、作者样例与统一稿、哈希复跑、资源采样、HTML 离线打开与本地链接检查）。不是 L3 应用集成或 L4 全工程验收；未运行历史 Lane、全量构建或全量测试。
- 环境：Windows 11 x64；Python 3.13.5；Intel Core Ultra 7 155H（16 核 / 22 逻辑线程）；31.5 GB RAM；本轮无 NVIDIA GPU（GPU 显存未测）；安装时 C 盘可用约 27.27 GB。
- 隔离环境：`target-round12/E/venv/`，包含 `torch 2.11.0+cpu`、`torchvision 0.26.0+cpu` 及依赖；依赖安装日志记录 **249.437 s**，venv **958.26 MiB**。未做系统级安装，未写 PATH，未安装 GPU/CUDA 运行时。
- 第三方源码、权重、venv、输出、日志和报告素材全在忽略目录 `target-round12/E/`；本线自有脚本和合成输入在 `tools/p0/handwriting-r12/`。
- 权限边界：只使用公开资料、公开权重和本线合成输入；未训练、未上传、未访问真实作业/账号/聊天/题面/个人笔迹，未读私人资料；未派生 Agent。

## 4. 本机实际运行、结果与资源

时间均为本机单次墙钟（含进程启动/模型加载），峰值 RSS 由 [Measure-Process.py](../../../../tools/p0/handwriting-r12/Measure-Process.py) 采样子进程树；只用于本轮对照，不是稳定性能基准。

| 项目 / 样本 | 输入或参数 | 结果 | 墙钟 | 峰值 RSS |
|---|---|---|---:|---:|
| Inkzi 作者样例 | `中 Hello 新年快乐 "I can write"` | 1549×228 PNG；与官方 README 图 **字节级同哈希** | 5.927 s | 287.1 MiB |
| Inkzi 统一主句原样 | 完整统一主句 | 被官方入口拒绝：`，` 不在词表 | — | — |
| Inkzi 统一主句改 ASCII 逗号 | 整行单段 | 生成 1624×133，但字明显压小、错漏/重复 | — | — |
| Inkzi 人工拆 5 行 | 按逗号/句号手工拆行后逐行生成，再按原尺度拼版 | 5 个单行 PNG；主体可辨，但仍有错字/疑似重复，**不是模型原生整页** | 10.035 + 5.123 + 7.036 + 6.568 + 6.390 = **35.152 s** | 最高 290.6 MiB |
| Inkzi 公式 | `x(t)=A cos(ωt+φ)` | 被拒绝：`ω` 不在词表 | — | — |
| Bimo 作者样例 | `山水` | SVG，重复运行哈希一致 | 3.933 s | 314.5 MiB |
| Bimo 近似作者 GIF 输入 | `有一刻水不在这杯里\n也不在那杯里`（近似，非作者原始输入） | SVG | 7.622 s | 313.7 MiB |
| Bimo 统一主句 | `--map-punctuation --continuous --bounds 0 0 1400 1800 --font-size 92 --padding 70 --direction horizontal --line-spacing 54` | 1400×1800 SVG；中文主体可读，数字 `0.08` 形态明显失真 | 18.289 s | 314.5 MiB |
| Bimo 公式 | `x(t)=A cos(ωt+φ)` | 退出码 2：`x` 不在按字字表内 | — | — |
| PenGPT 作者样例 | 20 字诗句，`--width 3.0 --device cpu`（官方默认 seed 0 / temperature 0.7） | 1192×280 PNG；与官方 `docs/write_poem.png` **解码像素完全一致** | 39.873 s | 345.1 MiB |
| PenGPT 统一字表 | 28 个唯一汉字，本线调用器人工换行、seed 0、temperature 0.7、width 3.0 | 1425×466 PNG；非汉字 `。，。，0.08m。、、` 全部被官方入口跳过 | 42.478 s | 348.1 MiB |
| PenGPT 高温压力样本 | 12 字短句，`--temperature 1.0 --seed 1 --width 3.0 --device cpu` | 明显变形；重跑 PNG 哈希一致 | 27.071 s | 342.3 MiB |

实际使用的关键命令形态（变量定义、全部命令和固定版本见工具 README；`$main` 为输入文件去掉末尾换行后的字符串）：

```powershell
$run = "target-round12/E/runs/run-001"; $py = "target-round12/E/venv/Scripts/python.exe"

# Inkzi 作者样例；统一稿/公式只需把文本参数换为对应输入
& $py -m inkzi.inference "中" "Hello" "新年快乐" "I can write" `
  --run "$run/weights/extracted-inkzi-model-2026-12-09/model-2026-12-09" --device cpu `
  --out "$run/outputs/inkzi/author.png"

# Bimo 统一主句（$snapshot 为 HF revision 542d77e 快照目录）
& $py -m bimo --offline --assets "$snapshot" write $main --map-punctuation --continuous `
  --bounds 0 0 1400 1800 --font-size 92 --padding 70 --direction horizontal --line-spacing 54 `
  --svg "$run/outputs/bimo/unified_main.svg" --record "$run/outputs/bimo/unified_main.json"

# PenGPT 作者样例与人工字表；字表脚本负责把非汉字记为跳过并拼版
& $py (Join-Path $penRepo "scripts/write.py") "$run/weights/pengpt-chinese-5.2M.pt" `
  "床前明月光疑是地上霜举头望明月低头思故乡" "$run/outputs/pengpt/author.png" --width 3.0 --device cpu
& $py .\tools\p0\handwriting-r12\Run-PengPT-Sheet.py --source $penRepo `
  --checkpoint "$run/weights/pengpt-chinese-5.2M.pt" `
  --inputs .\tools\p0\handwriting-r12\inputs\unified_main.txt .\tools\p0\handwriting-r12\inputs\unified_extra.txt `
  --out "$run/outputs/pengpt/unified_sheet_w30.png" --meta "$run/outputs/pengpt/unified_sheet_w30.json" `
  --seed 0 --temperature 0.7 --width 3.0 --device cpu

# 资源测量：把上面实际命令放在 -- 之后，写入墙钟/峰值 RSS JSON
& $py .\tools\p0\handwriting-r12\Measure-Process.py --log "$run/logs/measured-<case>.json" -- $py ...
```

**质量判断（仅本机可见结果）：Bimo > PenGPT-Chinese > Inkzi。** Bimo 的中文整句最接近日常硬笔手写，但数字和公式能力不足；PenGPT 单字稳定且作者样例像素一致，但仅支持有标准笔画表的汉字、需要人工排版；Inkzi 作者短样例自然、速度最快，但长句压小/重复/错漏，中文标点和希腊字母不在词表。当前 R8/R11 确定性字体 + 公式排版基线在整页、数字、分式、根号、上下标一致性上仍明显领先。三个模型均**未接入** QuietCampus 正式渲染器。

## 5. 复现校验、输入与权重指纹

复现校验：

- Inkzi 作者样例与官方 README 图 SHA-256 均为 `DCD2948F0966595F804386565C7C6102ED0B3176ED8607DA452595377333CB04`；5 个人工拆行样本重跑后 PNG 哈希逐个相同。
- Bimo 作者样例、近似作者输入、统一主句重跑后 SVG 哈希相同；统一主句 SVG SHA-256 为 `0E87BF98ECE50D7F1000E144C35890916CEB20893F9D0C5644383356EC324DD8`。
- PenGPT 作者输出与官方 `docs/write_poem.png` 均为 1192×280，解码 RGB 数组逐像素最大差 **0**、差异像素 **0**；但 PNG **文件**哈希不同（本机 50,387 字节 `493BC7564574FD0FC03572BC59C2FFBA1617AB6C7DBE8E464F0CC24B332B8182`；官方 61,792 字节 `A4D55AE9C80FF3E48E2BB4DC1C93C82C90778910F8D5D23FBECAD02C2B10C7D7`），属于编码/元数据差异，未写成字节相同。高温压力样本重跑哈希一致：`EB6A3DE3E5636940D0953BE5A2D9B2411F8B46B3EEF94E9726D8C01E4D0E3AD6`。

实际传入字符串（均先去掉文件末尾换行）的 UTF-8 SHA-256：

```text
unified_main                  7F5678735FED5090D81F1251A43F47041094496C198C568B36609384270936C5
unified_extra                 65586E17722998A3E7A98F7400E4A204E378B93CEB6BBD98DFB66B89C91DE146
unified_digits                84D89877F0D4041EFB6BF91A16F0248F2FD573E6AF05C19F96BEDB9F882F7882
unified_formula               A29E5BCE4BA7866A2D2EE6BB003367D3232C976D8B103698C7D531D78B0E6AA0
unified_main_inkzi_fallback   38D92CFCAEDAB9E54986B6B51A34BC1E227C366D9044EE175B2D2A3AA507EE87
bimo_author_approx            5AFD4DA6DFF4DEA7C3DFD51CD3404115C3A6E80FF0649571EAC26E680C94852C
unified_line1                 29B84614DF02E3A4C18D123301241DAE640D2D7CB80B963F076E6C128EA035AD
unified_line2                 90706A853E3F886384F6797D7867E0E2F012F9605D2E490B58C32091FA350F39
unified_line3                 FE4470859404F9222CC8A2628EB9397575D675872433D7084299DF675E33EC82
unified_line4                 63DF5C40F998BF91FCA839D1914AA25EDF8C3FEDFCD7DA8B23B688D564A1D2EF
unified_line5                 E06BCAA74C3A10867FEA308C439865B1EC3FF8F07292B14DAA4E8B8C395DA9F8
```

源码与权重：

- **Inkzi**：源码 tag `2026-12-09` / commit `3cf306390b3ac9ab179a0a585156abba9f010f45`；官方 `model-2026-12-09.zip` 14,443,548 字节，SHA-256 `3ED0657451C2EC2277A57EE84026B104C6E0AA07EA47B8A4340AAA4403D82EC0`；解压模型 15,635,644 字节。代码 MIT；权重非商业研究。
- **Bimo**：源码 `f8208f8aa58ed1a99a95c7a542aaf267aa589859`；HF revision `542d77e85394d3f308589e56c58b58c09b2003be`；14 个快照文件共 55,130,749 字节；`bimo.json` descriptor 代码内固定 SHA-256 `a2bd1abcbcab64e4d453687b61b34d984ff35d945c515ff7d6ad96ab8fc2e9a1`，pack manifest/依赖校验通过。代码 MIT；权重受 CASIA 等上游数据条款约束，未见独立商用许可。
- **PenGPT-Chinese**：源码 `3301a43bbdb733d6afcf4a3d29294de259289cb7`（tag `v0.1`）；父 PenGPT `1f53c20efb2d652c7bba2e7ed80ccfcbdcb6c72c` + 官方 `pengpt-zh.patch`；checkpoint 20,883,061 字节 SHA-256 `EC54AE49450AC64FDB26D6B39E26C7BF2D615B7D06113D7BBA86F9E3C23BEC80`；`glyph_kai.hand.parquet` 1,116,098 字节 SHA-256 `9E5E131810DE9DCFE86A7C127BF3D031BDF0807C9C71DB93D7E694F3D30241A2`。代码 Apache-2.0；权重 research-only。

最终交付文件 SHA-256：

| 文件 | SHA-256 |
|---|---|
| `target-round12/E/runs/run-001/report/index.html`（71,503 字节） | `B7756176B7A60989590C822ED621696611932DBD4F2116C203A54868E3D7F051` |
| `target-round12/E/runs/run-001/report/assets-manifest.json` | `BAD079703AA4044836D8E028EED6FCE5A0C85324DC51BBB8E6A75664443F75E6` |
| `docs/research/handwriting-r12.md`（32,420 字节） | `D6AC726787BC4E2EA90D8410B2A4339A04CE504FB00F3C849EFE2B1DF028D2EC` |
| `tools/p0/handwriting-r12/README.md` | `84535DB73B819862D521806F94289935D7394F973B0587864993FC619F9A00CC` |
| `tools/p0/handwriting-r12/Run-PengPT-Sheet.py` | `B219EF81DDC299EE40D651B3F4D5E8508658F51448FB0ADBD42B85FEBA8FD760` |
| `tools/p0/handwriting-r12/Compose-Line-Page.py` | `A2A5B4F998753CB4121D7E83875FAD4E71551A061491EA777209A088081C7C66` |
| `tools/p0/handwriting-r12/Measure-Process.py` | `2B700DF1BFBD7DF9EF7B5AFAC5DCA160AE96FE39A0C45D00E640E17251F2822C` |
| `tools/p0/handwriting-r12/Prepare-Report-Assets.py` | `456F2BD7822746D78A8DD810D5C2C5651E0F0DEB281FE1CF7FD0D94593E2DF91` |

## 6. 成熟路线的真实阻塞

| 候选 | 证据与阻塞 | 本轮处理 |
|---|---|---|
| SDT | 代码 MIT；中文权重在 Google Drive/Baidu `saved_weights/Chinese/`（作者教程 Issue #43）；环境固定 Python 3.8 + PyTorch 1.13 + CUDA 11.7，`user_generate.py` 写死 `.to('cuda')`。未下载、未修改代码绕过 CUDA。 | 深读未跑；需 GPU、权重体积/许可确认和单独授权。 |
| One-DM | 代码 MIT；作者在 Issue #36/#38 明确中文 checkpoint 关系未来商业计划、暂不公开，公开的只有英文权重。 | 深读未跑；不再询问或寻找未授权镜像。 |
| TGC-Diff | 中文文本行扩散，README 给 Template Generation / VAE+ResNet18 / Finetuned Imitating-Diff 三组权重；PyTorch 2.5.1 + CUDA 12.1，`test_ch.sh` 用 `torchrun`。 | 深读未跑；无 GPU，三组权重不在批准下载范围。 |
| InkFormer | 代码 MIT；权重申请、学术非商业、GPU。 | 深读未跑；未取得可采信权重。 |
| DiffBrush | 代码 MIT；公开配置/权重只有 IAM 英文，Issue #12 报告中文输入直接 `0it`，无中文权重回复。 | 深读未跑；无官方中文权重。 |

因此本轮没有对图像扩散或真实笔迹少样本风格迁移的效果下结论；只记录了可核实的阻塞及最少所需条件。其余初筛排除项、固定提交和证据链接见研究稿第 1 节。

## 7. 验证证据与未验事项

已执行：

- 三项目官方程序/官方补丁 CPU 推理；作者样例、统一稿、失败样本和高温样本均有原始输出/日志。
- 哈希复跑：Inkzi 作者与 5 个拆行样本、Bimo 作者/近似输入/统一稿、PenGPT 作者/高温样本、PenGPT 字表重跑一致；PenGPT 作者样例逐像素比较为 0 差异。
- 资源采样：有 `logs/measured-*.json` 的墙钟和峰值 RSS；极端高温样本也已记录为 27.071 s / 342.3 MiB。
- HTML 静态检查：本地引用缺失 **0**、远程嵌入 **0**、远程 CSS URL **0**、远程脚本标签 **0**、远程图片标签 **0**；29 个本地资产均存在，且资产 SHA-256 与 `assets-manifest.json` 全部一致。页面有 20 个普通外部资料链接（仅点击跳转，不自动加载）。
- HTML 实际离线渲染：用无头 Edge 从 `file:///` 打开并截图检查页首、候选表、项目区、尾部失败/资源/方法/结论区；修复过 1:1 局部裁剪溢出和段落挤压后重新截图确认。预览截图、测试 HTML 和浏览器临时 profile 已清理，报告目录最终只有 `index.html`、`assets/` 和 `assets-manifest.json`。
- 文本检查：自有 Markdown、HTML、Python 和输入文件均为严格 UTF-8、LF 行尾、末尾有换行；最终 `git status` 与哈希复验见封版记录。

未验：

- GPU/CUDA 性能、GPU 显存、其他 CPU/Windows/Python 版本和跨机器复现；
- 其他随机种子/温度、更长篇幅、更多字体与真实排版上下文下的稳定性；
- OCR、DTW、风格分类、用户问卷或教师/本人偏好；本线只有目检与作者样例对照；
- 真实作业/真实用户笔迹质量、隐私与数据保留、正式安装包体积和集成性能；
- 三款权重及数据的商用/再分发许可，尤其 Bimo 的 CASIA 上游条款；Inkzi 非商业研究和 PenGPT research-only；
- SDT、TGC-Diff、InkFormer 等未授权或未下载模型的实际质量；One-DM 中文权重未公开；
- 图像扩散、少样本风格迁移、模型原生整页布局等成熟路线；本轮 3 个项目都是在线轨迹模型，不能替代这些验证。

## 8. 实际质量结论

1. **Bimo** 是三个实跑项目中最接近中文整句正文的候选：CPU、小权重、官方布局层、整句可读；但数字/小数点/Latin/标点/公式边界未解，权重上游条款未清，只能列为下一轮研究候选，不能直接接入产品。
2. **PenGPT-Chinese** 单字最稳定且作者样例像素一致，但只支持有标准笔画表的汉字，非汉字被跳过、需人工排版；适合作为单字字形引擎候选，不是整页模型。
3. **Inkzi** 短样例自然、速度最快，但作者样例以外的长句和统一稿出现压小、错漏、重复，且中文标点/希腊字母缺失；质量风险最高，只适合作为短混合文本实验。
4. **当前确定性排版基线仍领先**：R8 STKaiti、R11 Long Cang / Zhi Mang Xing 的现有样张在整页、数字、公式和一致性上明显优于三款生成模型。本轮未修改正式渲染器、POM、公共接口或其他线代码；是否继续 Bimo 由用户/A 在许可与产品边界明确后决定。

## 9. 停止与隔离结果

- 所有本线命令已退出，当前**没有后台作业**；没有长时间等待或重复跑相同实验维持时长。
- 本线只写入：`tools/p0/handwriting-r12/`、`docs/research/handwriting-r12.md`、`docs/agents/round12/agent-e/REPORT.md`、忽略目录 `target-round12/E/`。结束时这 3 个非忽略路径为未跟踪/新增（`??`），**未暂存、未提交**；Git 暂存区为空，HEAD=BASE，`STATE=RUNNING` 未被本线修改。
- 未改正式渲染器、POM、公共接口、构建工具或其他线源码/文档；结束时 `git status --short` 仍显示其他线的既有修改和未跟踪文件，本线未修改、清理、暂存或回退它们。
- 未切分支、未提交、未推送、未重置或清理仓库；未派生 Agent；未训练、未上传、未做系统级安装、未访问真实账号/作业/聊天/个人笔迹或私有缓存。

**封版状态：PARTIAL。** 公开资料、3 个项目实跑、离线视觉报告、研究稿和复现入口已交付；成熟扩散/少样本路线与正式接入所需的 GPU、权重、许可、集成验证仍未完成。
