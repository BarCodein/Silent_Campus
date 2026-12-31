# DPSK C · 默认字体优先

仅写 tools/p0/paper-r8、docs/research/paper-r8.md 和本线 REPORT。产物全在 target-round8/C。Java 正式渲染器、纸张和排版均只读。读[前轮排版](../../../research/paper-r7.md)、StudyPaper、PaperFormula、StudyExport、StudyPdf 和 tools/p0/paper-r7 下 R7Sample.note()。当前基线是 bd59448 后的华文楷体。原项目和字体未获准执行前只做静态审阅及既有资源实验。

1. **C81 复现前核对。** 首选 [handwriting-engine 91fbdb215](https://github.com/8-321/handwriting-engine/tree/91fbdb21573f4af73505b79e4467d605db543468)，检查 hw_engine.py、命令入口、字体路径、依赖、默认文件读写与联网。未见明确许可，不复制代码进项目。对照 [Handright 7a52cb0ee](https://github.com/Gsllchb/Handright/tree/7a52cb0ee) 与 [Md2Handwriting d6a2260e4](https://github.com/PlyusWang/Md2Handwriting/tree/d6a2260e4)，后者要求 Handright 8.2.0，分清仓库与安装包版本。预检看到 Python 3.13、Pillow 13，前轮核对 Handright 要求 Pillow <11，先查对应版本依赖。不得变更全局环境。
2. **C82 先比字体。** 用固定 Java 基线、相同内容和可见字号，分别试 [悠哉字体 Light](https://github.com/lxgw/yozai-font)、[霞鹜文楷 Light](https://github.com/lxgw/LxgwWenKai)，保留华文楷体对照，条件允许加两款 Regular。用实际字形文件确认字重和回退，禁用系统假粗细。重点看水笔感、笔画粗细、高频重复字和小字断笔。公式布局保持原样。
3. **C83 再比算法。** 仅当入口有 C_EXTERNAL 的单独批准记录才可获取官方资源并运行。核对固定版本、哈希、许可证、依赖与脚本，临时独立 Python 环境，使用已核验二进制依赖，禁全局安装、执行未知安装脚本、传用户材料或联网渲染。仅使用获准的公开字体，不用仓库中许可不明的捆绑字体。三个原项目分别实际运行同一合成正文与相同 Light 字体，单列支持的公式子集。上游缺文件或需改动时写明原因，不能将修改版标原版。外部条件不足先做本机基线、样张索引与离线检查。
4. **C84 最后测选配。** 只用合成占位字形验证无库、部分命中、空白或坏图、同字多样本、同一种子稳定、缺字回到默认字体。按字匹配，避免缓存让变体失效。核对字号、基线、墨色跳变和公式不受影响。禁止采集或训练个人字迹。只给出后续接口建议。

无参 Test-Paper.ps1 默认仅离线、无安装。记录上游运行的独立命令。交付 index.md、整页 PNG、同区域 3:4 对照、PDF 及回读结果和缺字、重叠、耗时记录。3:4 仅指局部比较图，不拉伸字形。区分生成器原生输出与二次封装。先给出无字库最佳组合与限制，再评价可选字库。
