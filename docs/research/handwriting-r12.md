# 第十二轮 E · 开源手写生成器复现和视觉选型

2026-12-31，北京时间。`BASE=HEAD=8b1b64c75f5607e4ae1a660684b61f89b6dbe29a`，`STATE=RUNNING`。仅使用公开资料、公开权重和本线合成文本；未访问真实作业、题面、账号、聊天、个人笔迹或私有缓存。只写 `tools/p0/handwriting-r12/`、本文件、[本线 REPORT](../agents/round12/agent-e/REPORT.md) 和忽略目录 `target-round12/E/`；没有动正式渲染器、POM、公共接口、其他线源码或 Git 索引。

**交付状态：PARTIAL（独立实验部分完成，不是正式接入推荐）。** 已完成 14 项初筛、8 项深读、3 个项目本机实跑和本地视觉报告；但三个实跑项目均为在线轨迹生成（两条离散 token、一条字符计划 + 连续坐标），未实跑图像扩散、少样本风格迁移等成熟路线，原因与最少所需条件见第 4 条和第 6 节。可直接打开的本地视觉报告是 [target-round12/E/runs/run-001/report/index.html](../../target-round12/E/runs/run-001/report/index.html)（绝对路径 `D:\codes\SilentCampus\target-round12\E\runs\run-001\report\index.html`）。页面只加载本地相对路径资产，不用远程脚本、字体或图片。

## 0. 结论先行

1. **没有一款本轮实跑模型适合直接替换当前整页排版。** 三款都能生成可辨的手写轨迹，均不能同时解决中文、数字、小数、标点、Latin、公式、整页布局和稳定可读性。
2. **实际质量排序：Bimo > PenGPT-Chinese > Inkzi。** Bimo 的中文整句最接近可读手写；PenGPT 单字最稳定、作者样例像素一致；Inkzi 作者短样例很自然，但长句显著退化，短句也可能重复/错字。
3. **三个项目已经实跑，但都属于在线轨迹生成，不能算三种完整技术范式的验证：**
   - **Inkzi**：离散曲线 token 的自回归 Transformer，同一模型处理中英文短句；
   - **Bimo**：12 槽字符计划 + 连续笔尖坐标自回归解码，支持组件结构和官方布局层；
   - **PenGPT-Chinese**：标准笔画条件的小型网格 token Transformer，仅做单字。

   其中 Inkzi 与 PenGPT-Chinese 为离散 token 轨迹模型，Bimo 为字符计划 + 连续坐标；三者都未覆盖图像扩散或真实笔迹少样本风格迁移路线。
4. **“技术成熟”的候选存在真实落差。** SDT（CVPR 2023 风格解耦）、One-DM（ECCV 2024 单样本扩散）、TGC-Diff（ICDAR 2025 中文文本行扩散）更成熟，但在本轮 CPU、无权重预授权、无署名权/许可确认的条件下无法运行：SDT 代码写死 CUDA 且中文权重大；One-DM 中文 checkpoint 被作者明确保留；TGC-Diff 需要 CUDA 环境和未下载的三组权重。DiffBrush 只有英文公开权重。
5. **当前确定性基线仍最适合整页。** R8/R11 的中文字体 + Java 公式排版在整页、数字、分式、根号、上下标和一致性上明显领先；本轮不改正式渲染器。
6. **正式接入前必须有许可确认。** Inkzi 权重明确限非商业研究；PenGPT-Chinese 权重明确 research-only；Bimo 权重基于 CASIA 等上游数据，官方要求核对数据条款。用户已于 2026-12-31 16:01 左右确认仅在 `target-round12/E/` 下载和本地非商业评测三项权重，不训练、不上传、不接入产品。

## 1. E121 初筛和选型

检索日期为 2026-12-31。以 GitHub、Hugging Face、论文官方仓库及其 README 为主，同时检查了 ModelScope 的公开搜索入口；没有发现独立于 UniCalli 镜像之外的成熟中文手写生成项目。所有候选均为独立上游仓库，不把 fork、字体、简单字体扰动或旧轮重排算成新项目。下表共 **14 个独立项目**；带“深读”的项目在后续章节展开（共 8 个）。

| # | 项目与官方入口 | 固定版本 | 类型 / 中文覆盖 | 权重、依赖与运行条件 | 代码 / 权重许可 | 本轮处理 |
|---:|---|---|---|---|---|---|
| 1 | [Inkzi](https://github.com/merc-hecl/Inkzi) | tag `2026-12-09` / `3cf3063` | 曲线 token 自回归；中英数字短句 | 官方 `model-2026-12-09.zip` 14,443,548 字节；PyTorch CPU | 代码 MIT；权重非商业研究 | **实跑 + 深读**：作者样例字节一致；统一稿部分失败 |
| 2 | [Bimo](https://github.com/barium3/Bimo) | 源码 `f8208f8`；HF 权重 `542d77e` | 中文笔画计划 + 连续轨迹；3,876 原生汉字 | HF 14 文件共 55,130,749 字节；CPU；官方布局层 | 代码 MIT；权重受 CASIA 数据条款约束，未见独立商用许可 | **实跑 + 深读**：中文主句可读；数字/公式失败 |
| 3 | [PenGPT-Chinese](https://github.com/AllenReder/PenGPT-Chinese) | tag `v0.1` / `3301a43` | 标准笔画条件的小型单字轨迹 Transformer | 5.2M 权重 20,883,061 字节 + 标准笔画 1,116,098 字节；CPU | 代码 Apache-2.0；权重 research-only / 非商业 | **实跑 + 深读**：作者诗句像素一致；非汉字全跳过 |
| 4 | [SDT](https://github.com/dailenson/SDT) | `ba1da572` | 风格解耦 Transformer；中文/日文/英文在线轨迹 | 官方 `saved_weights/Chinese/` 中文权重（未下载，大小未验）；Python 3.8 + PyTorch 1.13 + CUDA 11.7 | 代码 MIT；权重单独许可见仓库说明 | **深读，未跑**：无 CUDA、中文权重未授权下载、旧环境 |
| 5 | [One-DM](https://github.com/dailenson/One-DM) | `dde2205a` | 单样本扩散 mimicker；论文有中/日/英结果 | 已公开 checkpoint 只有英文（作者 Issue #4/#38）；PyTorch 1.13，多 GPU | 代码 MIT；中文权重不公开 | **深读，未跑**：中文权重被作者保留 |
| 6 | [TGC-Diff](https://github.com/newbie2niubility/TGC-Diff) | `4d4058d2` | 模板引导级联扩散；中文文本行 | 三个 Google Drive/Baidu 模型文件；PyTorch 2.5.1 + CUDA 12.1，`torchrun` | 代码 MIT；权重/数据条款未完整明示 | **深读，未跑**：无 GPU、权重不在批准范围 |
| 7 | [InkFormer](https://github.com/awei669/InkFormer) | `265c9b97` | 字符级在线轨迹，风格变换感知 | 权重需访问申请；推荐 NVIDIA GPU | 代码 MIT；权重学术、非商业 | **深读，未跑**：访问审批 + GPU |
| 8 | [DiffBrush](https://github.com/dailenson/DiffBrush) | `da9addc1` | 英文/中文文本行扩散论文；公开配置/权重只有 IAM 英文 | PyTorch 1.13 + CUDA；Issue #12 无中文权重 | 代码 MIT | **深读，未跑**：公开中文权重缺失，中文输入报 `0it` |
| 9 | [HiGAN+](https://github.com/ganji15/HiGANplus) | `5d37de73` | 英文 IAM 词级 64px GAN；无中文证据 | 官方 Drive `deploy_HiGAN+.pth`；PyTorch 1.11 / 旧 CUDA | README 称学术研究用途；仓库无 SPDX 文件 | 初筛排除：无中文，非标准许可 |
| 10 | [Handwriting Synthesis](https://github.com/sjvasquez/handwriting-synthesis) | `5f58984c` | 英文 Graves LSTM+MDN 轨迹 | 仓库内 TF checkpoint 43,589,184 字节；TensorFlow 1 时代 | 仓库无 LICENSE 文件 | 初筛排除：无中文、旧依赖 |
| 11 | [WordStylist](https://github.com/koninik/WordStylist) | `03bb684e` | 英文 IAM 词级 Latent Diffusion | 三个 `.pt` Google Drive 权重；扩散依赖 | 代码 MIT；IAM 数据条款 | 初筛排除：无中文证据 |
| 12 | [UniCalli](https://github.com/EnVision-Research/UniCalli) | `57fc1849` | 中文书法列级扩散，5 字输入 | 官方模型约 23 GB；4-bit 仍需约 18 GB GPU；FLUX/InternVL | 学术研究、非商业；仓库无 SPDX 文件 | 初筛排除：非现代手写整页，资源远超本机 |
| 13 | [CalliGAN](https://github.com/JeanWU/CalliGAN) | `2559f662` | TF1 中文书法单字 GAN | 未见预训练权重；TF1/GPU config | 无 LICENSE 文件 | 初筛排除：无公开权重 |
| 14 | [HCCG-CycleGAN](https://github.com/changebo/HCCG-CycleGAN) | `674d2196` | Lua/Torch7 印刷字→手写单字 CycleGAN；Python 2.7 | 未见预训练权重；需自行训练 | 无 LICENSE 文件 | 初筛排除：旧栈、无权重 |

不计入独立项目的派生/邻接项：`yumbo2273/Inkzi`（fork）、`ks2n/higanplus`（fork）、`Moonlight-1210/chinese-handwrite-sdt`（SDT 使用示例）、`Bofhy/Font_SDT`（再包装）、Handright/Md2Handwriting（字体扰动，已有 R8/R11 证据）、纯字体/字形候选（FontDiffuser、CalliGen 等）。

## 2. E122 隔离复现

### 2.1 环境与安全边界

- 机器：Windows 11 x64；Intel Core Ultra 7 155H（16 核/22 逻辑线程）；31.5 GB RAM；**无 NVIDIA GPU**（`nvidia-smi` 不存在，VRAM 未测）。启动时 C 盘可用约 27.27 GB。
- 隔离环境：`target-round12/E/venv/`，Python 3.13.5；安装 CPU 版 `torch 2.11.0+cpu`、`torchvision 0.26.0+cpu` 及 numpy/matplotlib/pyarrow/pydantic/ruamel-yaml/safetensors/huggingface_hub/pillow/fastdtw/einops/scipy/psutil；venv 共 **958.26 MiB**。安装耗时 **249.437 s**。
- 依赖/缓存全部留在忽略目录：`target-round12/E/runs/run-001/source/`、`weights/`、`outputs/`、`logs/`、`tmp/`。没有系统级安装、没有修改 PATH、没有写入系统字体表。
- 联网只发生在初始获取公开源码/权重（以及安装包）：`Inkzi` 源码与 14.4 MB 模型 zip；`Bimo` 源码与固定 HF 14 文件（下载 12.038 s）；`PenGPT` 源码、父仓库、5.2M 权重与 `glyph_kai.hand.parquet`。推理时设置 `HF_HUB_OFFLINE=1` / `BIMO_OFFLINE=1`；Bimo 使用 `--offline --assets`。
- 代码审计：Inkzi 推理入口无网络调用，`torch.load(..., weights_only=True)` 并校验 manifest/complete 哈希；Bimo 只有 `hub.py` 可访问 Hub，提供本地资源时离线并校验清单/描述文件 SHA-256，权重用 safetensors；PenGPT 入口只读本地权重/标准笔画，父仓库 `torch.load(..., weights_only=True)`。因此本报告把“初始下载”和“本地推理”分开记录。
- 只使用公开合成文本。没有读取任何真实题面、作业、账号、聊天、个人笔迹、凭据、浏览器配置或私有缓存；没有训练。

### 2.2 实际输入

统一合成稿：

> 质点沿水平直线做简谐振动。振动一次，位移回到原值。初速度为零，振幅为 0.08 m。

另写“振动、速度、平衡位置”，加 `0123456789` 和 `x(t)=A cos(ωt+φ)`。源文本在 `tools/p0/handwriting-r12/inputs/`；命令传参前去掉文件末尾换行。按实际传入字符串（无末尾换行）的 UTF-8 计算：

| 输入 | 字符数 | SHA-256 |
|---|---:|---|
| `unified_main` | 42 | `7F5678735FED5090D81F1251A43F47041094496C198C568B36609384270936C5` |
| `unified_extra` | 10 | `65586E17722998A3E7A98F7400E4A204E378B93CEB6BBD98DFB66B89C91DE146` |
| `unified_digits` | 10 | `84D89877F0D4041EFB6BF91A16F0248F2FD573E6AF05C19F96BEDB9F882F7882` |
| `unified_formula` | 16 | `A29E5BCE4BA7866A2D2EE6BB003367D3232C976D8B103698C7D531D78B0E6AA0` |
| `unified_main_inkzi_fallback`（仅 ASCII 逗号） | 42 | `38D92CFCAEDAB9E54986B6B51A34BC1E227C366D9044EE175B2D2A3AA507EE87` |
| `bimo_author_approx`（两行） | 16 | `5AFD4DA6DFF4DEA7C3DFD51CD3404115C3A6E80FF0649571EAC26E680C94852C` |

人工拆行的 5 个实际传参字符串哈希（同样无末尾换行）：`unified_line1` `29B84614DF02E3A4C18D123301241DAE640D2D7CB80B963F076E6C128EA035AD`；`unified_line2` `90706A853E3F886384F6797D7867E0E2F012F9605D2E490B58C32091FA350F39`；`unified_line3` `FE4470859404F9222CC8A2628EB9397575D675872433D7084299DF675E33EC82`；`unified_line4` `63DF5C40F998BF91FCA839D1914AA25EDF8C3FEDFCD7DA8B23B688D564A1D2EF`；`unified_line5` `E06BCAA74C3A10867FEA308C439865B1EC3FF8F07292B14DAA4E8B8C395DA9F8`。

### 2.3 固定版本、权重和输入哈希

| 项目 | 源码/权重 | 校验与实际值 |
|---|---|---|
| Inkzi | 源码 tag `2026-12-09` / commit `3cf306390b3ac9ab179a0a585156abba9f010f45`；官方 release `model-2026-12-09.zip` | zip 14,443,548 字节，SHA-256 `3ED0657451C2EC2277A57EE84026B104C6E0AA07EA47B8A4340AAA4403D82EC0`；解压模型目录 15,635,644 字节。实际加载时 manifest/complete 校验通过。 |
| Bimo | 源码 `f8208f8aa58ed1a99a95c7a542aaf267aa589859`；HF 固定 revision `542d77e85394d3f308589e56c58b58c09b2003be` | 14 文件共 55,130,749 字节；`bimo.json` 代码内固定 SHA-256 `a2bd1abcbcab64e4d453687b61b34d984ff35d945c515ff7d6ad96ab8fc2e9a1`；五个 pack manifest/依赖校验通过。 |
| PenGPT-Chinese | 源码 `3301a43bbdb733d6afcf4a3d29294de259289cb7`（tag `v0.1`）；父 PenGPT `1f53c20efb2d652c7bba2e7ed80ccfcbdcb6c72c`；应用官方 `pengpt-zh.patch` | checkpoint `pengpt-chinese-5.2M.pt` 20,883,061 字节，SHA-256 `EC54AE49450AC64FDB26D6B39E26C7BF2D615B7D06113D7BBA86F9E3C23BEC80`；`glyph_kai.hand.parquet` 1,116,098 字节，SHA-256 `9E5E131810DE9DCFE86A7C127BF3D031BDF0807C9C71DB93D7E694F3D30241A2`。 |

官方作者样例文件哈希：Inkzi README 图 `DCD2948F0966595F804386565C7C6102ED0B3176ED8607DA452595377333CB04`（52,253 字节）；PenGPT `docs/write_poem.png` 文件字节 SHA-256 `A4D55AE9C80FF3E48E2BB4DC1C93C82C90778910F8D5D23FBECAD02C2B10C7D7`（61,792 字节）。PenGPT 本机输出的 **解码 RGB 像素与官方图相同**（1192×280，逐像素最大差 0、差异像素 0），但 PNG 文件字节哈希不同（本机 50,387 字节，SHA-256 `493BC7564574FD0FC03572BC59C2FFBA1617AB6C7DBE8E464F0CC24B332B8182`），属于编码/元数据差异；报告不把两个哈希混写成相同。

### 2.4 运行结果与耗时

所有时间为本机单次墙钟（含进程启动/模型加载），峰值 RSS 由 `Measure-Process.py` 采样；不能外推为稳定性能基准。GPU 显存全部未测（无 GPU）。

| 项目 | 作者样例输入 / 输出 | 作者样例耗时 / 峰值 RSS | 统一稿方式 / 耗时 / 峰值 RSS | 结论 |
|---|---|---|---|---|
| Inkzi | `中 Hello 新年快乐 "I can write"`；1549×228 PNG | **5.927 s / 287.1 MiB** | 主句拆 5 行逐行生成：各 10.035、5.123、7.036、6.568、6.390 s，合计 **35.152 s**；单行峰值最高 **290.6 MiB**；人工拼版 | 作者样例与官方 **字节相同**；主句原样/公式因词表失败；长句和短语出现错漏/重复；不支持整页排版 |
| Bimo | “山水”或近似“有一刻水不在这杯里/也不在那杯里”；SVG | “山水” **3.933 s / 314.5 MiB**；近似两行 **7.622 s / 313.7 MiB** | 官方 `--continuous --bounds 0 0 1400 1800 --font-size 92 --padding 70 --line-spacing 54` + `--map-punctuation`；**18.289 s / 314.5 MiB**，1400×1800 | 中文主句可读；数字 `0.08` 失真；公式 `x` 缺字；作者 GIF 输入/参数未公开，近似对照 |
| PenGPT-Chinese | 20 字诗句 `床前明月光疑是地上霜举头望明月低头思故乡`，`--width 3.0 --device cpu`，seed 0/temperature 0.7 | **39.873 s / 345.1 MiB** | 28 个唯一汉字统一字表，人工换行；**42.478 s / 348.1 MiB**，1425×466；12 字高温压力样本（T=1.0、seed=1）单次 **27.071 s / 342.3 MiB**，重跑 PNG 哈希一致 | 作者诗句与本机 **像素完全一致**；只支持汉字；公式/数字/标点全跳过；T=1.0 明显退化 |

### 2.5 三个实跑项目各自的结论（均为在线轨迹模型）

#### Inkzi（短混合文本，快，但不是整页）

- 3,863,056 参数、8 层 Transformer、曲线词表 2,051 token、文本 7,368 码点、1,254 个书写者 ID；推理默认无 seed/温度参数、`sample=None` 为确定性解码。
- **本机证据：** 作者四段输入精确复现，PNG 字节/哈希一致。统一主句原样被 `「，」超出当前模型的词表` 拒绝；将中文逗号换 ASCII 逗号后，单段整行生成 1624×133，字被压小且出现错、漏、重复；人工拆 5 行后中文主体可读，但第一行“做简谐振动”附近即使用语不可靠，第三行“平衡位置”尾部出现多余/错形字。数字 0123456789 基本可辨但 4/8/9 形态不稳；公式在 `ω` 处被拒绝。
- **目检：** 笔画细且非常均匀、英文连笔自然、没有软笔/压力变化。作者自报中文整行完整识别 1/48；本机未做 OCR，但长句失败与该限制一致。不是正式的“整页手写引擎”，更适合短句/混合语言演示。

#### Bimo（中文整句最接近，但仍缺数字/公式）

- 主干 13,138,972 + 共享规划器 98,424 参数；3,961 符号（3,876 原生汉字）；12×320 字符计划，128 维风格；官方布局层/连续页面支持；模型卡自报原生命中 436/512（85.2%）、缺失字 115/512（22.5%）、组件 68/128（53.1%），并明确连续、补笔、组合都是实验性，可能缺笔或到 550 点上限。
- **本机证据：** `山水`、近似作者连续 GIF 输入、统一主句均运行成功；统一主句 4 行中文可读，部分数字 `0.08` 的小数点/数字形态明显异常；公式 `x` 在字表外，命令退出 2。`--map-punctuation` 将中文逗号映射为 ASCII 逗号；空格/换行必须通过布局层，不能当作纯模型自动整页。
- **目检：** 最像日常硬笔整句；笔画均匀性中等、有软笔/中性笔感，字内有连笔。Bimo 的性能/内存/体积最适合 CPU 落地，但权重的数据条款和数字/公式缺口是主要产品障碍。

#### PenGPT-Chinese（单字质量最强，但明确只是单字模型）

- 5,203,024 参数（5.2M 配置）；标准笔画来自 Make Me a Hanzi，网格 0.0075、约 29 格/字高；权重由 CASIA-OLHWDB 训练；官方只读本地检查点，非汉字跳过。
- **本机证据：** 作者 20 字诗句与原图解码像素完全相同；28 个唯一汉字同字号表整体可读；温度 1.0/seed 1 的 12 字样本出现明显变形。统一稿中的 `。，。，0.08m。、、` 全部被官方入口跳过；公式不支持；无原生整页，字表由本线调用器换行，不是模型原生页面。
- **目检：** 字形规整、细线硬笔、重复上下文未验证、无软笔/压力。作者自报 Style 11.7（弱风格模仿），Content 98.8%（使用作者识别器）；本机没有 OCR/DTW 验收。适合作为待研究的单字字形引擎，不适合独立承担整页。

### 2.6 作者样例、失败记录和原生输出位置

资产目录：`target-round12/E/runs/run-001/report/assets/`；完整清单与 SHA-256：`report/assets-manifest.json`。

- Inkzi 官方/本机作者样例：`official-inkzi.png`、`local-inkzi-author.png`（与官方字节一致）；原始失败日志：`logs/inkzi-unified_main.log`、`logs/inkzi-unified_formula.log`、`logs/inkzi-unified_extra.log`。
- Bimo 官方动图副本/最佳帧：`official-bimo.gif`、`official-bimo.png`；本机近似：`local-bimo-author-approx.png`；“山水”：`local-bimo-author.png`；统一：`local-bimo-unified.png`、`local-bimo-extra.png`、`local-bimo-digits.png`；公式失败：`logs/bimo-unified_formula.log`。
- PenGPT 官方样例/本机：`official-pengpt.png`、`local-pengpt-author.png`（像素一致）；统一字表：`local-pengpt-unified.png`；高温失败：`local-pengpt-stress.png`；输入跳字符见 `outputs/pengpt/unified_sheet.json`。
- 原始作者图像/权重副本只在忽略目录；许可允许展示的官方样例已复制到 `report/assets/` 并标注来源；没有从其他项目复制代码或权重进版本库。

Bimo 作者动图来自官方 `docs/media/continuous.gif`；我们的近似输入是根据动图可见文字推得，不是作者公开的命令参数。PenGPT 父仓库按 `setup.sh` 官方方式应用了唯一 335 行补丁，没有修改上游逻辑；Inkzi/Bimo 均未改源码。

### 2.7 视觉报告复现

从仓库根目录可直接打开：

```text
D:\codes\SilentCampus\target-round12\E\runs\run-001\report\index.html
```

报告只用本地 `assets/` 图片、内联 CSS/JS；无远程脚本、无远程字体、无远程图片。页面按“官方原例 / 同输入本机 / 统一稿 / 当前基线”四栏展示三款实跑项目，附 1:1 原始像素局部、失败网格、资源与许可表。作者原例的原始仓库/提交链接均可点击但不会被页面加载。

## 3. 深读但未运行的项目及原因

### SDT（最相关的少样本中文轨迹路线）

- [官方仓库](https://github.com/dailenson/SDT)，提交 `ba1da572c5c9947a192672e7de639987b878603f`；CVPR 2023，MIT 代码；官方 README 提供中/日/英数据集与预训练模型 Google Drive/Baidu 入口。作者 [Issue #43](https://github.com/dailenson/SDT/issues/43) 说明中文 checkpoint 在网盘 `saved_weights/Chinese/checkpoint-iter199999.pth`，并给出用风格样本生成 6,763 个中文字符的流程（有 GPU 约 3 分钟，CPU 更慢）；属于作者教程与使用者反馈，不是本机实测。
- 代码证据：[`user_generate.py`](https://github.com/dailenson/SDT/blob/ba1da572c5c9947a192672e7de639987b878603f/user_generate.py) 在模型加载后直接 `.to('cuda')`；`environment.yml` 固定 Python 3.8 / PyTorch 1.13 / CUDA 11.7。当前无 GPU、且本轮只获准三项小权重；未下载这套权重，也没有在无授权情况下修改代码绕过 CUDA。其少数样本/风格迁移价值高于本轮三款，建议下一轮在 GPU 环境并完成权重量级/许可确认后单独复现。

### One-DM（中文 checkpoint 明确未公开）

- [官方仓库](https://github.com/dailenson/One-DM)（`dde2205a`，MIT）是 ECCV 2024 单样本扩散 mimicker；README 展示英/中/日效果并给出英文 checkpoint、OCR/ResNet18 权重链接。但作者在 [Issue #4](https://github.com/dailenson/One-DM/issues/4#issuecomment-2440460696) 明确“最新放出的 checkpoint 是英文版本，不支持中文”，在 [Issue #36](https://github.com/dailenson/One-DM/issues/36) 和 [Issue #38](https://github.com/dailenson/One-DM/issues/38) 说明中文 checkpoint 涉及后续商业计划、暂不便放出。
- 因此中文效果在公开权重层面不可复现；“论文展示过中文”不能作为本机可跑证据。未下载任何 One-DM 权重，未把英文 checkpoint 冒充中文。

### TGC-Diff（中文文本行扩散，GPU/大权重阻塞）

- [官方仓库](https://github.com/newbie2niubility/TGC-Diff)，提交 `4d4058d2`，代码 MIT；ICDAR 2025 最佳论文，做模板引导级联扩散的中文文本行生成。README 给出 Template Generation / VAE+ResNet18 / Finetuned Imitating-Diff 三个模型下载；`environment.yml` 固定 Python 3.10 + PyTorch 2.5.1 + CUDA 12.1，`test_ch.sh` 使用 `torchrun`。
- 本轮无 GPU，且权重未在用户确认的下载列表内；未下载，未运行。它是后续“整行扩散”最值得在 GPU 环境补验的中文项目，但在本机 27 GB 剩余磁盘/无 GPU 的条件下不具备最小可复现路径。

### InkFormer（字符级在线轨迹；访问审批与 GPU）

- [官方仓库](https://github.com/awei669/InkFormer)，提交 `265c9b97`，MIT 代码；TMLR 2026 字符级生成/签名方向。权重通过 Google Drive 访问申请或 Issue 联系提供，仅学术研究、非商业；环境推荐 NVIDIA GPU，Python 3.9/transformers 依赖。未取得权重、未运行；不能把代码可读当作已复现。

### DiffBrush（公开中文权重缺失）

- [官方仓库](https://github.com/dailenson/DiffBrush)，`da9addc1`，代码 MIT；ICCV 2025 文本行扩散。公开网盘只有 `IAM.yml` 和单个英文权重；[Issue #12](https://github.com/dailenson/DiffBrush/issues/12) 报告中文输入直接返回 `0it`，随后有另一位用户同问，无中文权重回复。未下载/未运行；中文路线在本轮被明确排除。

### 其余初筛排除理由

- **HiGAN+**：论文/仓库仅英语 IAM、64px 词图；仓库无 SPDX 文件，README 只称学术研究；无中文。
- **Handwriting Synthesis**：经典但仅英文；源码内 TF1 checkpoint 43.6 MB，无 LICENSE 文件，旧 TensorFlow 生态。
- **WordStylist**：ICDAR 2023 英语 IAM 词级 Latent Diffusion，权重 3 个 `.pt` 在 Google Drive；不覆盖中文。
- **UniCalli**：ICLR 2026 中文书法列级 FLUX 扩散，权重约 23 GB、4-bit 仍约 18 GB GPU；5 字输入、非现代手写整页，本机无 GPU/磁盘不匹配。
- **CalliGAN / HCCG-CycleGAN**：旧 TensorFlow 1 / Lua Torch7，均未给出预训练权重或无许可文件；只能作历史参考，无法满足“有预训练权重、可复现”的本轮门槛。

## 4. E123 视觉质量裁定与选型

### 4.1 统一目检维度

本机目检不是 OCR 准确率，也不是作者评估器；只对应报告页的真实图像。人工观察如下：

| 项目 | 笔画均匀 | 软笔感 | 连笔 | 重复字 | 错漏字 | 公式 | 整页可读性 |
|---|---|---|---|---|---|---|---|
| Inkzi | 好：细而稳定 | 弱：单线硬笔 | 好：英文连笔自然 | 差：短语尾部疑重复/错形 | 高：长句和短语均有；中文逗号缺 | 不支持（ω/φ） | 低：原生整行失败；人工拆句后仍错字 |
| Bimo | 中：细线有自然起伏 | 中：中性笔感 | 中：部分字内连笔 | 主句重复词大体可读，未全量 | 中：中文可读，数字 0.08 失真 | 不支持（x 缺字） | 中上：4 行中文清晰，依赖官方布局层 |
| PenGPT-Chinese | 好：字形规整 | 弱：单线硬笔 | 低：单字独立 | 字表去重，未验证上下文 | 低（默认温度）；T=1.0 明显退化 | 不支持 | 不支持整页；单字表可读 |

### 4.2 排序

1. **Bimo — 最值得继续深研（中文正文）。** 最接近“可读中文整句 + CPU 小权重”；但数字、小数、Latin、公式、许可和数据条款仍未闭合，不能直接接入正式渲染器。
2. **PenGPT-Chinese — 最值得继续深研（单字引擎）。** 单字视觉最稳定、作者样例像素一致；非汉字全不支持、无原生版面、温度敏感；适合作为字形引擎候选而不是整页产品。
3. **Inkzi — 值得研究（短混合文本/速度）。** 作者样例非常自然且 CPU 快；但长句/短语错误、词表限制和缺少整页机制使其不适合作为作业正文来源。
4. **确定性排版基线 — 仍是当前整页首选。** R8/R11 的字体 + Java 公式链在完整页面、公式、数字、可重复性上明显领先。
5. **其余成熟项目 — 本轮暂缓/淘汰。** One-DM 中文权重被作者保留；DiffBrush 无公开中文权重；SDT/InkFormer 受权重/GPU/审批限制；UniCalli 资源过大且非现代手写；旧英文/书法项目无中文或无权重复现。

### 4.3 作者声明、代码证据、他人反馈与本机实测

| 项目 | 作者声明 | 代码/官方证据 | 他人反馈 | 本机实测 |
|---|---|---|---|---|
| Inkzi | 短中文 57/64、短英文 54/64、中文整行 1/48 | `torch.load(weights_only=True)`、manifest 校验、无网络入口 | 上游 README 自身列出整行限制 | 作者样例字节一致；统一稿原样失败；长句差 |
| Bimo | 原生 85.2%、缺字 22.5%、组件 53.1%；连续/补笔实验性 | 固定 HF revision、14 文件校验、safetensors | 暂无独立第三方量化复现 | 主句可读；数字失真；公式失败 |
| PenGPT | Content 98.8%（held-out 98.2%）、Style 11.7；单字 | 标准笔画条件、CPU 写入、官方补丁；权重 research-only | 暂无采信的独立运行反馈 | 作者样例像素一致；字表可读；T=1.0 退化 |
| SDT | CVPR 2023；支持中/日/英；风格解耦 | 官方中文 checkpoint 路径与教程；用户向导硬编码 CUDA | 教程评论称 RTX3090 约 3 分钟/6763 字，CPU 较慢 | 未跑（权重/GPU/许可） |
| One-DM | 论文展示中文；README 称后续支持中文/日文 | 已公开英文 checkpoint；owner 评论明确不支持中文，中文权重不公开 | Issue 用户要求中文 checkpoint 未获 | 未跑（中文权重不可得） |
| TGC-Diff | 中文文本行扩散 SOTA/最佳论文 | CUDA 12.1 + PyTorch 2.5.1；Drive/Baidu 三权重 | 未取得可采信独立复现 | 未跑（GPU/权重） |
| InkFormer | TMLR 2026 字符级生成 | 权重需申请；学术非商业；GPU | 未取得可采信独立复现 | 未跑（审批/GPU） |
| DiffBrush | 文本行扩散，英文+中文实验 | 只有 IAM 英文配置/权重 | Issue #12/#评论报告中文 0it | 未跑（无中文权重） |

## 5. 许可与使用边界

- **Inkzi**：代码 MIT；模型权重明确非商业研究使用，训练数据包括 CASIA-OLHWDB、DeepWriting Extended 和 IAM。不能用于商业产品分发；即使本地实验也应在引用和留存范围内遵守协议。
- **Bimo**：代码 MIT；权重/结构表来自 CASIA-OLHWDB、CJKVI/BabelStone/Yi Bai IDS 等，`THIRD_PARTY.md` 要求在分发前核对 CASIA 条款、署名、研究组范围和商业安排。权重仍未取得明确的商用再分发许可。
- **PenGPT-Chinese**：代码 Apache-2.0；权重因 CASIA-OLHWDB/ICDAR 数据为 research use only、无商业使用。
- **SDT/One-DM/TGC-Diff/InkFormer/DiffBrush/UniCalli**：分别存在权重未单独授权、中文权重 withheld、数据条款、GPU/大文件或访问审批问题；本轮未下载或调用未经确认的权重。
- 本轮用户确认范围仅为 Inkzi、Bimo、PenGPT-Chinese 三项及 CPU 依赖的本地非商业评测；未扩大到正式产品分发、商业使用、模型训练、外部上传或新账号/GPU 操作。

## 6. 测试级别、未验与最小下一步

**测试级别：L2 本线独立实验**（隔离编译/依赖、真实原程序推理、作者样例和统一输入、哈希复跑、资源采样、HTML 离线打开与本地链接检查）。不是 L3 应用集成，不是 L4 全工程，也不是实站/真实作业验证。

已证：

- 固定提交/发行版、权重 SHA 与许可入口；三项目离线推理可运行；
- Inkzi 作者输入字节级一致；PenGPT 作者输入解码像素完全一致；Bimo 同输入重复运行 SVG 哈希一致；
- 统一稿、作者的近似对照、失败与高温样本均有原图/原始 SVG/JSON/日志；
- HTML 页面无远程脚本/样式/图片引用，所有本地引用可达；视觉报告可从 `file:///` 打开；
- 资源、峰值 RSS、输入指纹和路径哈希已记录，临时输出均在忽略目录。

未证：

- 真实用户/真实作业上的观感、语义正确率、OCR、教师/本人偏好；
- 其他随机种子/温度、长篇稳定性、更多字体、不同 CPU/GPU、不同 Windows/Python 版本；
- 真实手写风格迁移（SDT/One-DM/InkFormer 的少样本路线未运行）；离线扩散整行模型未运行；
- 三款权重的商业许可/再分发许可；Bimo 的小数/数字/公式能力；Inkzi 的完整标点/整页能力；
- 与 QuietCampus 正式应用的集成、性能、安装包分发或数据保留策略（本线不接正式渲染器）。

最小下一步（由用户/A 决定，不在本轮自动执行）：

1. 用户先看 [视觉报告](../../target-round12/E/runs/run-001/report/index.html) 的三项目四栏和 R11 基线，决定是否保留 Bimo 作下一轮中文正文候选；不要直接改正式渲染器。
2. 若继续 Bimo：先处理数字/小数点/Latin/标点和公式的边界（或明确只交中文正文并由现有 Java `PaperFormula` 处理公式），并做权重数据条款审查；缺这些能力时只能定位为实验候选。
3. 若继续 PenGPT/Inkzi：只作为单字/短片段引擎另行立项，另建版面层并完成许可确认；不要将人工拼版标为模型原生整页。
4. 若要做成熟路线补验：另行申请 GPU 与 SDT 中文 checkpoint 的下载/许可，或 TGC-Diff 的三组权重；One-DM 中文 checkpoint 已明确不公开，不反复询问/寻找未授权镜像。

## 7. 复现入口

- 无参数/说明脚本：`tools/p0/handwriting-r12/README.md`（含安装、权重、输入、运行命令与路径约定）。
- 本线脚本：`Run-PengPT-Sheet.py`（单字表人工排版）、`Compose-Line-Page.py`（不缩放逐行拼版）、`Measure-Process.py`（墙钟/峰值 RSS）、`Prepare-Report-Assets.py`（报告素材与 1:1 局部）。
- 输入：`tools/p0/handwriting-r12/inputs/`。
- 报告和全部原始产物：`target-round12/E/runs/run-001/report/index.html`、`report/assets/`、`outputs/`、`weights/`、`logs/`。这些都在 `.gitignore` 的 `target-*` 忽略范围内。
- 主要原始日志：`target-round12/E/runs/run-001/logs/`，例如 `inkzi-unified_main.log`、`inkzi-unified_formula.log`、`bimo-unified_formula.log`、`measured-*.json`。
