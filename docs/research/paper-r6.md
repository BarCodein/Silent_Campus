# 手写风格文档的软换行重排实验

第六轮 D 线的独立离线实验：不修改 `desktop`，只对照现有 `StudyPaper`、`PaperFormula`、`StudyExport` 和 `StudyPdf`，用同一份合成材料验证一个可观察的改进，并实际回读 PNG 与 PDF。正式身份、真实作业、真实账号、专用会话和私有材料均未接触。

## D61 · 现有实现与本机基线

- [`StudyPaper`](../../desktop/src/main/java/org/quietcampus/desktop/StudyPaper.java) 固定生成 1240×1754 的 A4 页面，按行读取草稿，保留 `#`/`##` 标题、`- ` 列表项、空行和显示公式，再按纸宽对单行 token 换行。普通段落的每一个源码换行都被当作一行独立显示，这是本次实验选择的改进点。
- [`PaperFormula`](../../desktop/src/main/java/org/quietcampus/desktop/PaperFormula.java) 是有限命令集合的本地排版器，支持分式、根式、上下标、希腊字母和数学符号；禁止文件、宏、命令执行和子进程。字体按 `Segoe Print`、`STXingkai`、`KaiTi`、`STKaiti`、`Cambria Math`、`Noto Sans CJK SC`、`Microsoft YaHei`、Serif 的顺序从本机字体中选择；缺少字形或命令时抛出带源码行号的错误，不调用 TeX，不访问网络。
- [`StudyExport`](../../desktop/src/main/java/org/quietcampus/desktop/StudyExport.java) 先把所有页写入临时目录，再一次发布；同一秒重复导出使用 `-2`、`-3` 目录，不覆盖已有文件或目录。
- [`StudyPdf`](../../desktop/src/main/java/org/quietcampus/desktop/StudyPdf.java) 输出图像型 PDF 1.4，页面 MediaBox 为 595.275591×841.889764 PDF 点，内容引用每页 1240×1754 的 RGB 图像；不写入纯文本元数据。
- [`WorkspaceStudy.Draft`](../../desktop/src/main/java/org/quietcampus/desktop/WorkspaceStudy.java) 约束标题、正文和纸张模式；[`StudyPaperExample`](../../desktop/src/test/java/org/quietcampus/desktop/StudyPaperExample.java) 提供手工生成样张的入口。
- 既有测试 [`StudyPaperTest`](../../desktop/src/test/java/org/quietcampus/desktop/StudyPaperTest.java) 和 [`StudyPdfTest`](../../desktop/src/test/java/org/quietcampus/desktop/StudyPdfTest.java) 已覆盖公式失败、页边界、PNG/PDF 像素一致、取消与重复导出；本轮没有修改这些实现或测试。

## 开源对照与许可

调查对象是 [commonmark-java](https://github.com/commonmark/commonmark-java) 的 `0.33.0`（GitHub release `commonmark-parent-0.33.0`，2026-11-21；Maven Central 元数据最新版本同为 `0.33.0`）。核对结果：

- 许可证：BSD-2-Clause，[仓库 LICENSE.txt](https://raw.githubusercontent.com/commonmark/commonmark-java/commonmark-parent-0.33.0/LICENSE.txt) 明确允许再分发与修改，须保留版权和许可声明。
- 依赖：核心 `commonmark` POM 没有运行期第三方依赖；测试范围使用内部的 `commonmark-test-util` 和 JMH 基准测试依赖。README 声明支持 Java 11 及以上。
- 测试：项目说明其核心以 CommonMark 规范附件和 `spec_tests.py` 对照，并维护 CI；本轮只读公开文档，未下载、运行或复制该项目代码。
- 字体：解析库不打包或选择字体，字体属于下游渲染器；本次实验继续只使用本机已经安装的字体，没有安装字体、下载字体或改字体配置。
- 可借鉴的设计：[CommonMark 0.31.2 的软换行](https://spec.commonmark.org/0.31.2/#soft-line-breaks)把段落中的普通换行与空行分隔段落区分开；commonmark-java 将软换行保留为可供渲染器处理的节点。本实验只借用“段落内软换行不是段落边界”的观点，不把该库加入依赖，也不声称实现了完整 CommonMark。

## D62 · 同一材料的基线/候选

入口为 [`Test-Paper.ps1`](../../tools/p0/paper-r6/Test-Paper.ps1)，默认无参：

```powershell
& ./tools/p0/paper-r6/Test-Paper.ps1
```

脚本显式编译以下既有类型：`StudyPaper`、`PaperFormula`、`StudyExport`、`StudyPdf`、`WorkspaceStudy`、`StudyAssistant`、`QuizReview`、`StudyQuiz`、`QuizInput`、`AssignmentExchange`、`StudyQuizText`、`StudyQuizMath`、`ItemKey`、`SourceKey`、`RawItem`、`Task`、`CampusPlugin` 和 `InputFailure`；不编译 `core` 的新包，不依赖其他工作线的输出。`WorkspaceStudy` 的方法签名使 `StudyAssistant`/`AssignmentExchange` 进入编译闭包，脚本只读取本机已缓存的 Gson 2.12.1 作为类路径，不下载依赖、不修改 POM。临时类文件只写入 `target-round6/D/classes`。

同一份内置合成笔记（7 个小节，中文和英文混排，包含分式、根式、上下标、行内和显示公式，正文和公式跨页）分别经过：

1. **基线**：原始正文交给 `StudyPaper.compose`；普通源码行的每次换行都保留为单独显示行。
2. **候选**：[`ParagraphReflow`](../../tools/p0/paper-r6/src/org/quietcampus/desktop/ParagraphReflow.java) 在进入现有排版器之前，只合并连续的普通正文行；空行、标题、列表、缩进块、HTML/表格起始行、显示公式块和带两空格/反斜杠结尾的硬换行都保持块边界。合并时中文与全角标点内部不插空格，中文与拉丁文字/公式的边界及英文词间补一个空格。

候选先让原始正文通过严格排版检查，再做重排，因此不支持的命令和缺失字形仍报告原始源码行号，不会在预处理阶段被吞掉。`StudyPaper` 本身、`PaperFormula`、`StudyExport` 和 `StudyPdf` 均未改动；PDF 回读器 [`PaperPdfReadback`](../../tools/p0/paper-r6/src/org/quietcampus/desktop/PaperPdfReadback.java) 也只是实验侧读取器。

## D63 · 实测结果

固定时钟为 `2026-12-31T00:00:00Z`（Asia/Shanghai），最终脚本仅输出一行成功统计：

```text
PAPER_R6_OK checks=94 baselinePages=4 candidatePages=3 paragraphs=12 proseLines=53 softBreaksJoined=41 duplicateExports=4 faults=2 missingGlyph=U+1F9FF samples=target-round6/D/samples
```

最终样张（全部在 `target-round6/D/` 下）：

- 基线 PNG：`target-round6/D/samples/baseline/作业图片-20261231-080000/`，4 页；候选 PNG：`target-round6/D/samples/candidate/作业图片-20261231-080000/`，3 页。
- 基线 PDF：[作业.pdf](../../target-round6/D/samples/baseline/作业文档-20261231-080000/作业.pdf)；候选 PDF：[作业.pdf](../../target-round6/D/samples/candidate/作业文档-20261231-080000/作业.pdf)。
- 从 PDF 实际解码出的回读页：[基线回读目录](../../target-round6/D/samples/baseline/作业文档-20261231-080000/readback/)与[候选回读目录](../../target-round6/D/samples/candidate/作业文档-20261231-080000/readback/)。
- 同一固定时钟下各重复导出两次，位于 `target-round6/D/samples/repeat-baseline/` 与 `repeat-candidate/`，第二次得到带 `-2` 的新目录；原 PNG 与 PDF 字节未变。

脚本的程序检查共 94 项：

- PNG 可解码、尺寸 1240×1754、逐像素等于该页重新渲染的结果；PDF 回读页与对应 PNG 逐像素一致。
- PDF 目录、页树、交叉引用、对象偏移、间接长度、A4 MediaBox、每页图像流和 Flate 解码均通过；PDF 页数分别为 4 和 3。
- 每页正文区有可见墨迹；左右和底部页边距内没有内容像素，未发现越界。
- 同一合成正文的 53 条普通正文源码行被合并为 12 个段落，去掉 41 处软换行；候选页数比基线少 1 页。标题、列表和公式边界的单元测试、混合中文/英文/标点边界测试、两空格硬换行测试均通过。
- 重复导出检查验证新目录、原文件字节不变、第二次完整页数；脚本未自行删除或覆盖任何样张。
- 故障负例：第 2 行未支持命令 `\unknown` 在基线和候选中都报 `第 2 行 · 包含暂不支持的命令`；第 2 行合成缺字 `🧿`（U+1F9FF）在基线和候选中都报第 2 行、缺少字形和该码点，均未进入导出。

人工目检（本地合成样张）：

- 基线 4 页把中文段落切成大量短行，长段落每行都留下提前的换行；候选 3 页把同一段连续排入纸宽，英文词间空格、中文与英文/公式边界的空格、中文标点没有断在行首的异常。
- 基线和候选中的分式、根式、嵌套根式、上下标、行内公式、显示公式、页眉、页码和横线纸均可见；候选没有增加缺字或错误公式。
- PDF 回读页由脚本实际解码生成，与 PNG 的像素一致；正式 A/B 复核仍可用系统 PDF 阅读器打开两份原始 PDF 抽查。

程序检查能证明文件结构、图像尺寸、像素一致性、页数、页边距和源行合并统计；它不能替代 OCR 或人工判断字体美观、行距舒适度和中文断行是否最优。人工目检是本地合成材料的观察，不是实站验收。

## 预期收益与最小接入方案

**收益**：普通 Markdown 段落不会因源码软换行被拆成许多半行；相同内容在本合成样本中从 4 页降到 3 页，长段落阅读更连续。没有新增 Markdown 语法，也没有把不支持的命令变成空白或猜测公式。

**最小接入方案（本轮未实施）**：把 `ParagraphReflow` 这种只处理普通正文行的步骤放到 `StudyPaper.Builder` 读取源码之前或与现有 `StudyPaper.compose` 同级，保留一份“重排后行号 → 原始行号”的映射，以原始行号继续报告公式和缺字错误；需要增加与脚本相同的块边界、CJK/英文空格和硬换行回归测试，再由产品决定是否开启。正式接入不能修改本轮 P0 的样张生成路径，也不能扩大真实作业的读取或写出权限。

## 限制与待验

- 这是独立实验，不是已接入功能；正式桌面程序、宿主、真实作业、真实账号和平台上传均未验证。
- 仅覆盖现有渲染器支持的 Markdown 子集；加粗、斜体、表格、HTML 和完整 CommonMark 未实现，候选对非普通行只保持块边界。
- PDF 是图像型文件，不含可提取的正文文本；回读器是为本实现生成的 PDF 结构而写，不能替代通用 PDF 阅读器或数字签名验证。
- 字体只来自本机；不同电脑的字体回退可能不同。本轮没有安装字体，缺字负例使用本机实际的 U+1F9FF 失败结果。
- 候选只证明了软换行重排在当前合成材料上的收益和回归范围，未做真实用户阅读效果或无障碍统计。

## 交付

本轮只写 `tools/p0/paper-r6/`、本文件和 D 线 REPORT；实际样张与编译产物位于 `target-round6/D/`，未修改其他模块、POM、共享接口或 Git 索引。
