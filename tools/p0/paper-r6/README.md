# D 线 · 手写风格文档实验

这是第六轮 D 线的独立离线实验，不接入正式应用，也不修改 `desktop`。

## 运行

在仓库根目录使用 PowerShell 7.2+：

```powershell
& ./tools/p0/paper-r6/Test-Paper.ps1
```

脚本没有参数。成功时只输出一行：

```text
PAPER_R6_OK checks=... baselinePages=4 candidatePages=3 ...
```

失败或编译/运行异常返回非零。脚本不接收网址、账号、路径或真实作业，不启动浏览器，不调用网络服务。

## 输入与输出

- 输入是脚本内置的合成笔记，包含中文和英文、分式、根式、上下标以及跨页内容。
- 基线直接调用现有 `StudyPaper.compose`、`render`、`StudyExport.png/pdf`。
- 候选只在送入现有排版器前，对普通 Markdown 段落的软换行做合并；公式、标题、列表和空行保持块边界。
- 实际 PNG、PDF 和从 PDF 解码出的回读页写入 `target-round6/D/samples/`。重复运行由现有 `StudyExport` 自动使用新目录，不覆盖已有样张。
- 临时类文件写入 `target-round6/D/classes/`。

脚本显式列出要编译的既有基础类型，不编译 `core` 的新包，不读取其他线的构建输出。`WorkspaceStudy` 的方法签名需要 `StudyAssistant`、`QuizInput` 与 `AssignmentExchange`，因此编译类路径只读本机已缓存的 Gson 2.12.1；没有下载依赖，也没有修改 POM。

## 对照内容

基线保留源码中每个普通行的换行；候选把连续普通行合并为段落，再交给既有按纸宽换行逻辑。相同合成材料下，脚本检查：

- PNG 尺寸、页面像素与重新渲染一致、页面边距和每页可见墨迹；
- PDF 页数、A4 MediaBox、交叉引用、间接长度、解压像素与 PNG 一致；
- 同一固定时钟下重复导出的目录、原文件字节和完整性；
- 未支持公式命令、缺失字形都在原行号处失败，候选不会静默改写；
- 普通 Markdown 块与显示公式不被合并，中文/英文混合边界的空格规则。

实现取舍、外部资料核对和人工目检结果见 [实验记录](../../../docs/research/paper-r6.md)。
