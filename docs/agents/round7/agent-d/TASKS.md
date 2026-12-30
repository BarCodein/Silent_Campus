# 第七轮 · D 线手写风格与公式排版对比

按[本轮开关](../README.md)和[交付规则](../DELIVERY.md)执行，不变更[第六轮关闭状态](../../round6/README.md)。用户批准后由用户启动原生 DSH。默认使用现有资源，安装、联网取依赖及运行第三方项目另需批准。禁止修改正式模块。

**决策目标**　用同一份合成物理笔记说明哪些效果值得加入桌面端。让用户先看整页和同一区域细节，再选正文风格、公式风格和字体。任何候选都应能关闭，保留原样式。

| 负责人 | 工作与范围 | 交付边界 |
|---|---|---|
| DPSK D | 独立完成 D71–D74。拟写 `tools/p0/paper-r7/`、`docs/research/paper-r7.md` 和本目录的 REPORT.md | 只读正式排版源码及第六轮实验，自检和样张放 `target-round7/D/`，默认离线。无需等待其他线 |
| Astra A | 审查外部依赖、许可和运行条件，必要时集中申请授权。独立抽验样张、公式与回读结果，向用户展示对照图 | 只复验风险项。待用户选定后再安排正式接线，不与平台接入争用专用浏览器 |

## D71 · 复核基线和调研

先读[第六轮软换行研究](../../../research/paper-r6.md)和[实验说明](../../../../tools/p0/paper-r6/README.md)。正式基线为 [StudyPaper](../../../../desktop/src/main/java/org/quietcampus/desktop/StudyPaper.java)、[PaperFormula](../../../../desktop/src/main/java/org/quietcampus/desktop/PaperFormula.java)、[StudyExport](../../../../desktop/src/main/java/org/quietcampus/desktop/StudyExport.java)、[StudyPdf](../../../../desktop/src/main/java/org/quietcampus/desktop/StudyPdf.java)。前轮合成稿从 4 页变 3 页验证的是段内软换行。第一组对照关闭这项实验，避免分页差异混入字形比较。

以下是侧对话交接的静态审阅线索，尚未运行这些项目。开工先按根协作规范核对官方资料、实际版本、实现、依赖、测试、安装脚本和字体来源。原项目运行前固定完整提交或发行版，登记各自代码和字体的使用条件。不能确认许可的资源不复制、不随包分发。

| 优先资料与审阅版本 | 待验证的设计 | 依赖取舍 |
|---|---|---|
| [Md2Handwriting](https://github.com/PlyusWang/Md2Handwriting/tree/d6a2260e4) · d6a2260e4 | 对照 handwriting_app.py 中 sketch_line、fraction_box、sqrt_box、cases_box、render_hand_char、stable_seed，分离正文、变量、运算符和结构线 | 代码标称 MIT。字体单独审核。Java 独立实现优先 |
| [Handright](https://github.com/Gsllchb/Handright/tree/7a52cb0ee) · 7a52cb0ee | 对照 handright/_core.py 的字位、大小和间距分布。先比较行、整字，再决定是否研究局部形变 | 标称 BSD-3-Clause。连通区域不当作笔顺 |
| [chinese-handwriting-generator](https://github.com/kinrooo/chinese-handwriting-generator/tree/ab160743f) · ab160743f | 查 assets/fonts/fonts-manifest.json 和 tests/test_smoke.py。比较 Xiaolai、Long Cang、Zhi Mang Xing 的中文、符号、数字覆盖与回退 | 自有代码标称 Apache-2.0，清单所列 OFL 字体要逐款查版本、校验值和授权文本 |
| [JLaTeXMath](https://github.com/opencollab/jlatexmath) · 本次只审阅 master | 用 TeXIcon 宽高、深度及基线对照 PaperFormula.Box 的 width、above、below，重点看多层嵌套、矩阵、分段函数 | 先固定发行版、核对代码和字体许可。仅作可选公式对照，不改 POM |

仅作远期参考的还有 [Tex2Hand](https://github.com/lihuss/Tex2Hand)（6acc1aab4，外部编译链）、[hfmath](https://github.com/LingDong-/hfmath)（7a34aa2c1，单线数学字形）、[handwriting-engine](https://github.com/8-321/handwriting-engine)（91fbdb215，同字多样本）、[Make Me a Hanzi](https://github.com/skishore/makemeahanzi)（字典与图形许可分开）及 [InkWrite](https://github.com/Echo-Denia/InkWrite)（9b2630083，使用范围受限）。不采集个人笔迹，不复制许可不明或受限代码。

## D72 · 分组试验

1. 固定合成稿、纸张 1240 × 1754、正文字号 38、字体、边距、渲染环境和种子。稿件包含高频重复汉字、中英文、标点、数字和单位、希腊字母、括号、上下标、嵌套分数、根号、积分和跨页长段。矩阵、分段函数与不支持的命令另设压力样本，无法解析时报告原始行号和原因，不影响普通稿对照。
2. 第一组并排输出 A 原版、B 整字和行级变化、C 正文与公式分别控制的变化。条件具备再加融合版和独立公式引擎。B、C 标清“Java 独立复现”。只在获准并审查后于隔离目录运行第三方原项目，单列环境、命令、支持子集、失败原因与实测样张。任何未运行项标为未测。
3. 第二组固定算法，只换字体。缺少获准字体时先用本机现有字体测覆盖，单列待测字体。记录每类字符缺字数、回退字体和缺字定位。第三组才独立启用软换行，说明它对页数和跨页位置的影响。
4. `StudyPaper.word` 的字号和文本缓存只提供基础几何。文档种子、稳定段落标识和字符位置决定每次绘制的变化，不能依赖全局绘制顺序。预览和导出共用布局。限制正文偏移、旋转和缩放，公式按数学轴单独限幅。分数线、根号、括号、积分上下限和负号保持可辨识，无法保证时退回未扰动公式。

## D73 · 可重复验收

- 固定同一环境、种子和稿件，独立启动两次比较逐页像素。预览源图、PNG 与 PDF 解码图须一致。修改末段后，未重排的前文像素保持一致，页码总数单独核对。换种子要能看到重复字变化，字符顺序、公式含义不变。关闭样式后与 A 回归一致。
- 实测并报告裁切、错误重叠、缺字、数学轴偏差、页数、耗时和峰值内存。固定机器、字体和堆设置，区分首次和预热后至少三次的中位数，说明内存采样方法。按正文、希腊字母、括号、分数线、根号和上下标逐项人工看图。出现静默丢字、公式歧义或裁切的版本不得推荐。
- 默认入口仅生成合成稿，不联网、不扫描个人字体目录、不覆盖旧输出。模型调用、真实作业、个人笔迹和平台提交都不在本任务范围内。不得把实验类加入应用打包。

## D74 · 面向用户的选择

交付离线复现命令、每版整页 PNG 和 PDF、等比例并排总览、同一区域的放大图（重复汉字、混排、嵌套公式、跨页末行），附版本、参数、来源和性能表。由 A 核对可打开、样张同源、公式无误、回读一致后展示。分别给出正文、公式、字体的取舍和未测项。用户选定后再评估正式接入与回退方案。
