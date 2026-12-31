# C · 第十四轮交付记录

- STARTED　2026-12-31 18:19（北京时间）。唯一开关 `STATE=RUNNING`，`BASE=HEAD=134e9c6f30f570cb7bbbf291ae1e0ef3606106d7`；开工前已查 `git status --short`，保留其他线既有修改。根规范、本轮 README/DELIVERY/ACCEPTANCE/FIXTURE 与 agent-c TASKS 已读。仅写 `tools/p0/pen-mix-r14/`、`docs/research/pen-mix-r14.md` 与本 REPORT；临时输出、依赖引用缓存和产物只写 `target-round14/C/` 新运行号。仅用本机已核准 PenGPT-Chinese 5.2M、标准笔画、Md2Handwriting 字体/依赖和合成稿；不下载、不训练、不上传、不打包、不调用模型服务、不访问真实作业/账号/个人资料、不依赖 D/E、不改正式渲染器或旧环境，不切分支、暂存、提交、推送，不派子任务。

## 交付 · READY · 2026-12-31 18:31（北京时间）

- **状态：** **READY**（本机离线合成对照完成；审美由用户盲选决定，不是正式渲染器切换）。开始 18:19、结束 18:31，等待 0 分钟，连续有效工作约 12 分钟，未空等。停写；所有 Python 进程和本地 Chrome 无头预览进程已退出，无后台作业。旧资产只读，未释放或修改外部资源。

- **范围：** `BASE=HEAD=134e9c6f30f570cb7bbbf291ae1e0ef3606106d7` 全程一致。新增 `tools/p0/pen-mix-r14/`（六个脚本、两个合成输入与 README）、`docs/research/pen-mix-r14.md`、本 REPORT。删除项：无。未修改正式渲染器、POM、公共接口、旧轮源码/输出、权重、字体、旧环境或其他线。

- **产物入口（忽略目录，内部相对引用）：** [preview/index.html](../../../../target-round14/C/run-001/preview/index.html) 为离线盲选、揭晓、参数与压力对照主页；`pages/{original,coordA,coordB}.png` 为三张 1500×1714 整页；`pages/details/*-detail1-{1x,2x}.png`、`*-detail2-{1x,2x}.png` 为相同裁切框局部；`pages/stress-*.png` 为剩余四式；`params.json`、`metrics.json`、`preview/blind-key.json`、`logs/` 均在 `target-round14/C/run-001/`。独立复现与峰值内存运行在 `target-round14/C/run-002/`，不替换 run-001 样张。

- **输入与摘要：** 五行中文 `tools/p0/pen-mix-r14/inputs/mixed-note.txt` SHA-256 `BF7E0E41017B078DBFBD2F7EE23D684B523A534C79CD375EA36F79C09DA2E27A`（48 字次、**40 唯一汉字**，无跳过字）；统一九式 `inputs/unified-formulas.json` SHA-256 `3C35BB04B4E4A74760869F604DF0EECDA86A1B880205FB0F38EEC0DAA2DBA09C`（与前一轮共同输入逐字节相同）。PenGPT-Chinese 5.2M checkpoint SHA-256 `EC54AE49450AC64FDB26D6B39E26C7BF2D615B7D06113D7BBA86F9E3C23BEC80`；Md2Handwriting 提交 `d6a2260e494faa0d9f9d00eef690ac4268c7e5a0`；字体 `香蕉闻雪灵感体.otf`/`PhotoHandMath.ttf` SHA-256 `631158842EC3821BD1141A25BA513CE5947B5765F92D56DC980D249A7058A8CC`/`FF2BABB356D1AEBD3C5F72FAE6729B9E0F406450BAE64328C2CFE4A4ADEF3B8F`。轨迹档案 `pengpt/trajectories.npz` SHA-256 `14A3A80976AC3DCB432C92DC02C3770AB056B7F86DE22CAC10B48EC9E64826B2`。

- **方案与外部排版：** 1500×1714、背景 `#faf9f3`、左 100、上 70、行高 142、间隙 16（行距 158）；十行顺序为中文 1/2/3 → 前四式 → 中文 4 → 周期式 → 中文 5；三页共用同一组汉字轨迹与公式输入，**属外部拼排，不是模型原生混排**。原样：原始行图 1.60/缩放 0.85，公式 `scale/stroke/math-bold/opacity=1.0/1.0/1.0/100`，原墨色，公式缩进 220/偏移 0。协调甲：原始行图 1.60/0.83（仅缩放着色），公式 `0.86/0.6/0.0/100`，统一蓝黑 `#26394A`，缩进 246/上移 3px。协调乙：同一轨迹以 2.40 重绘/0.88，公式 `0.95/1.0/0.9/100`，统一暖黑 `#1B1A18`，缩进 205/下移 2px。汉字协调方案未重新采样模型；公式三档均由 Md2Handwriting 自身 `render_formula_image` 以同输入、seed 0、base 96 生成，未手工描字或改符号。

- **客观量测（最终页 px；alpha≥128，3×3 距离脊线 2×EDT；约 ±0.5–1px 近似误差，非物理笔宽）：** 汉字五行 / 主样五式的 中位 / 均值 / p90 为：原样 **4.00/4.63/6.00** 与 **6.00/5.99/10.00**；协调甲 **4.00/4.59/6.00** 与 **4.00/4.63/8.00**；协调乙 **6.00/7.06/10.00** 与 **6.00/5.78/8.49**。原样中位差 2.00px，协调甲、乙分别对齐 4px、6px。字号代理（墨迹高度范围）：汉字原样 95–118、甲 93–115、乙 99–122px；公式原样 57–138、甲 50–113、乙 54–130px。行框中线偏移：汉字 −0.5～0px；公式原样 −0.5～0px、甲 −3.5～−3px、乙 +1.5～+2px。逐项坐标与采样在 `metrics.json`，完整解释见[研究记录](../../../research/pen-mix-r14.md)。

- **盲选与揭晓：** 页面先显示匿名 A/B/C 整页、两组同裁切框 1×/2× 细节，点击“揭晓映射与参数”后再显示参数/量测/压力样本。映射在 `preview/blind-key.json`：**A = 原样，B = 协调乙·暖黑重汉字，C = 协调甲·蓝黑轻公式**。这是本地自觉盲选，映射仍在本页脚本中，不做受控实验防作弊；审美留用户。`Verify-PenMix.py` 通过 **193 项检查、42 个本地预览引用**；无 http(s)/远程资源，`logs/verify.json` 与 `preview-top.png` 为证据。

- **压力对照（不进入盲选）：** 三档均 9/9 返回；`nested-fraction`、`definite-integral` 结构可见；`matrix` 仍缺外围括号；`piecewise` 花括号/两行/比较符号可读，负号贴近等号。均为 Md2Handwriting 既有一致行为（三档都保留），未手工修补或隐藏，不能写作已修复。

- **复现与时间/内存：** 逐步命令见 [tools/p0/pen-mix-r14/README.md](../../../../tools/p0/pen-mix-r14/README.md)。PenGPT 轨迹 run-001 冷启动脚本墙钟 63.307s（加载 0.320s；逐行 6.23/10.84/14.66/11.24/17.65s，含采样、调用方排版、PNG 写入）；run-002 复现脚本 76.074s/包装 76.982s、峰值 RSS **335.6 MiB**。Md2Handwriting 三档新进程脚本时间 1.496/1.358/1.584s，run-002 测量 1.655/1.818/1.853s、峰值 RSS 107.6/105.3/106.1 MiB。同一轨迹重绘 5 档线宽 1.864s/77.2 MiB；拼排 2.519s/96.6 MiB（脚本内部 1.643s）；构建预览 0.222s/21.5 MiB；校验 0.447s/25.1 MiB。run-002 的 PenGPT 5 张行图、轨迹档案与三档 27 张公式 PNG 均与 run-001 **逐字节一致**。单次值，不是吞吐基准；峰值记录见 `run-001/logs/measure-*.json`。

- **修正与已知问题：** 最终运行无脚本退出失败。初版协调甲用 2.00 汉字线宽，量测为汉字 5.66px、公式 4.00px，不配对；改为 1.60/0.83 后为 4.00/4.00px。制作期预览曾把唯一汉字数硬编码为 39，核对元数据实际 40 后已改为动态读取并重建。`matrix`/`piecewise` 上游限制保留；未做 OCR、DTW、自动评分、用户问卷、其他 seed/字体/页面、真实作业或正式渲染接入。字体/权重仍仅本机研究使用，未打包。

- **交付源码摘要（SHA-256）：** `Render-PenGPT-Trajectories.py` `7B6414A9DCEA50786DB3AF4BA0D812B0DEC29207E4DF65290E1B6FF54E3FFA66`；`Render-PenGPT-Styles.py` `FB780EEF0F71EF26357B4253D2374AC8C2BFFDE2528E4B335691D25459D9E28C`；`Render-Md2Handwriting.py` `FAC92463316DF1E2C31FA81A01F7E8EC9F6E94A7F189792828EE9C72F3A18031`；`Compose-PenMix.py` `D578B357CD99B6C36D9E1F151B6FAB8EA95A7551022046199878F5517D7784FA`；`Build-Preview.py` `BE9C11D120EE8F0DF733AC9B37502EEEF443DCA7A1EB99CE2071D0C52C9FFC2D`；`Verify-PenMix.py` `82C5DCECC3B92BA57E9F586332860BA3753B6A1CCE0145E562572D740D22CBA5`；`README.md` `0116396F0E5E35E9A5A81295753C221C9FA33021C3AED4472114C08C683D15F9`；`docs/research/pen-mix-r14.md` `0C5741425804BD0B88BCEFE052CA367322E0C969A7BFCFFC725FE8F2D4C5432A`。输入摘要与页面摘要见上及研究记录。

- **资源与停写：** 只读复用 R12 CPU venv、PenGPT 权重/源码与 R13 Md2Handwriting 源码/pydeps；检查旧 `__pycache__` 时间仍为开工前，未改旧环境/权重/字体/旧输出。新产物只在 `target-round14/C/run-001`、`run-002`；无下载、安装、上传、模型服务调用、付费或系统设置变更。**下一项最小动作：** 用户打开 `preview/index.html` 完成盲选并揭晓后决定是否采用某档继续产品实验；C 线已完成并停写。
