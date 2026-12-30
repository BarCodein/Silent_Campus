# D 线 · 第七轮手写排版对照

这是第七轮 D 线的独立离线实验，不接入正式应用，不修改 `desktop`。它沿用正式 `StudyPaper`、`PaperFormula`、`StudyExport`、`StudyPdf` 和第六轮合成稿，先分离正文与公式的风格控制，再单独检查字体和软换行。

## 运行

在仓库根目录使用 PowerShell 7.2+：

```powershell
& ./tools/p0/paper-r7/Test-Paper.ps1
```

脚本没有参数。成功时只输出一行 `PAPER_R7_OK ...`，失败或编译/运行异常返回非零。脚本不接收网址、账号、路径或真实作业，不启动浏览器，不联网、不下载字体、不调用模型。

每次运行在 `target-round7/D/runs/run-NNN/` 建立新的运行目录，已有运行目录和旧样张不会被覆盖。类文件写入 `target-round7/D/classes/`，可以在下次编译时重建。

## 实验版本

- `A-original`：正式 `StudyPaper`，无变化。
- `B-whole-line`：正文整字扰动加行级位置/基线扰动，公式不扰动。
- `C-body`：只扰动正文整字，行位置与公式不变。
- `C-formula`：只对公式做带安全包围盒的整块微旋转/缩放/位移。
- `Fusion`：正文整字、行级、公式三项同时开启。
- `Seed2`：与 `C-body` 同算法但更换种子，用来验证重复字变化而公式不变。
- `SoftWrap`：关闭全部风格，仅启用第六轮 `ParagraphReflow`，用来隔离软换行对页数和跨页位置的影响。
- `fonts/<slug>`：固定字体样张和固定算法，只改变正文首选字体；公式字体和回退链不变。

所有随机值由文档种子、稳定行标识和字符位置计算，不共享全局绘制顺序。公式扰动先检查增边是否落入预留安全边距，否则退回原公式。

## 输出

每个运行目录包含：

- `samples/<version>/作业图片-*/` 与 `作业文档-*/作业.pdf`：完整页面与 PDF；
- `samples/overview/`：等比例并排总览；
- `samples/zooms/`：重复汉字、混排、嵌套公式、跨页末行、希腊字母、括号、上下标、积分/求和的同区域放大图；
- `samples/fonts/contact-sheet.png` 与各可用字体的整页 PNG/PDF；
- `samples/no-overwrite/`：两种导出链的重复导出不覆盖证据；
- `metrics/`：检查摘要、环境、性能、软换行页界、故障样本和逐页复现哈希；
- `fonts/`：固定候选字体可用性、主字体缺字分类统计和逐字回退位置。

脚本显式列出要编译的既有基础类型，不编译 `core` 的新包，不读取其他线的构建输出。`WorkspaceStudy` 的方法签名需要 `StudyAssistant`、`QuizInput` 与 `AssignmentExchange`，因此编译/运行类路径只读本机已缓存的 Gson 2.12.1；没有下载依赖，也没有修改 POM。

设计取舍、开源复核、完整结果、人工检查边界和最小接入建议见 [实验记录](../../../docs/research/paper-r7.md)。
