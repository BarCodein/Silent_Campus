# DPSK D · 手写风格文档可用性实验

只写 `tools/p0/paper-r6/`、`docs/research/paper-r6.md` 和 [REPORT](REPORT.md)。合成样张等输出只放 `target-round6/D/`，不提交字体、图片、归档和生成文件。

### D61 · 先对照已有实现

只读 desktop 中 StudyPaper、PaperFormula、StudyPdf、StudyExport、WorkspaceStudy、StudyPaperExample 及相关测试，参考[已有图文实验](../../../research/assignment-markdown-p0.md)。目前已有 A4、纸张、字体回退、有限公式和 PNG/PDF。调研至少一个相关开源实现，核对版本、许可证、字体来源、依赖和测试，记录哪些仅借鉴设计。禁止下载运行未经审查的外部代码、上传内容或安装字体。若离线无法核实新资料，标明缺口，继续本机对照。

### D62 · 同一合成输入做对照

新增入口 `tools/p0/paper-r6/Test-Paper.ps1`。默认无参使用临时目录、固定时钟、JDK 21 或 JDK 25 的 --release 21，纯离线、无界面。独立编译 P0，不改 desktop。入口实验类可用 org.quietcampus.desktop 同包访问现有包内方法。参考输入 `WorkspaceStudy.Draft`，调用 `StudyPaper.compose`、`render`、`StudyExport.png/pdf`；只编译所需的既有基础类型。不得读取 C 新包或依赖另一线正在构建的输出。

选取至少一处可观察的不足进行独立改进，例如 Markdown 分段和公式保留、中文标点断行、字体缺失提示、跨页标题和超宽公式。相同内容给出基线与候选样张。生成中文和英文混排、分数、根式、上下标及跨两页的样本。缺失字体、未支持命令不得悄悄变成空白或错误公式，给出可识别的人工修正原因。

### D63 · 样张验收

实际导出并回读 PNG 与 PDF，核对页数、纸张尺寸、可见内容、换页、越界、缺字和重复导出不覆盖。选可复现的样张供 A 目检，报告程序检查与人工检查各自边界。默认输出一行固定统计，失败返回非零。写明预期收益和最小接入方案。本轮只验文档生成，不访问真实作业、个人笔迹或平台上传。
