# 从小测题面到浏览器草稿的离线回放

这次回放在本机 Chrome 的空白页中完成。五题来自[原结构化预览](../../tools/p0/taskflow/TaskFlowStructuredChecks.java)，所有账号、课程和题目均为合成样本。浏览器上下文离线，关闭脚本和下载，拦截所有页面请求。页面没有表单或提交按钮，内容安全策略也禁止提交。脚本不访问真实网站、登录配置或外部模型。

## 复现

在项目根目录运行 PowerShell 7。脚本使用本机 JDK 25、Chrome 和 `.local/mooc-p0/lib` 中已有的 Playwright 1.55.0 与 Gson 2.12.1，用 `javac --release 21` 将三个模块的主源码与探针编译到独立临时目录，运行后清理。

```powershell
& ./tools/p0/taskflow/verify-fill.ps1
```

内置回放实测 `TASKFLOW_FILL_OK checks=43 pageRequests=0`。`markdownSha256` 为 `ff1320003e1e8397be0a6c2d28d003abe6d417c99453166f8aee2321c8adfb89`。校验值覆盖 `QuizExchange.markdown()` 的完整 UTF-8 字节，包括固定请求号、空行、缩进和末尾换行。01 可在发送合成题面前对相同字节取 SHA-256 进行比对。此值只核对题面，不证明外部模型收到或处理了请求。

## 回填前后的检查

1. [浏览器回放](../../tools/p0/taskflow/TaskFlowFillChecks.java)通过 `PluginCatalog.readQuiz` 读取 `DEMO` 来源。题面与独立编写的 `QuizInput.Sheet` 逐项相等，Markdown 只使用请求号、题序、题型、题干及选项字母和文字。
2. 模拟模型返回结构化 JSON。写入前重新读取页面，[QuizExchange.decode](../../core/src/main/java/org/quietcampus/core/QuizExchange.java) 核对请求号和整份有序题面，包括账号、课程、练习、修订、批次、题号及选项标识。换序、改题、隐藏项、脚本、缺控件、只读或已作答均阻止写入。
3. 固定题面的前四题还必须通过下表核对。只有预设标识可用于定位控件。模型提供的文字只传给文本框，不解释为代码、网页、路径或操作指令。第五题可明确留给人工复核。
4. 每次勾选或填写前后同时核对原始页面结构与全部控件的当前值，包括预期未勾选和留空的控件。页面切换或已写内容丢失都会立即停止，保留当时的浏览器状态。已开始的同一次尝试不会重发或自动修正，即使重新出现空白原页。

| 题序 | 固定题号 | 回答 | 预期回读 |
| --- | --- | --- | --- |
| Q1 | `q19` | B | `c2` |
| Q2 | `q3` | A、C | `n9`、`n6` |
| Q3 | `q12` | B | `no` |
| Q4 | `q5` | 5 | 文本 `5` |
| Q5 | `q1` | 简答或明确复核 | 逐字一致或留空 |

## 仅回放这五题的单行回复

可通过 PowerShell 管道传入一行 JSON。脚本不接受命令行参数，不能替换题目、网页或请求号。以下回复由测试手工构造。

```powershell
$reply = '{"version":1,"requestId":"7e51226b-1134-435b-ab27-7f66b42b813d","answers":[{"question":"Q1","choices":["B"]},{"question":"Q2","choices":["A","C"]},{"question":"Q3","choices":["B"]},{"question":"Q4","text":"5"},{"question":"Q5","text":"因为 2 加 3 等于 5。"}]}'
$reply | & ./tools/p0/taskflow/verify-fill.ps1
```

两次管道回放均通过 5 项检查，页面请求均为零。`TASKFLOW_FILL_REPLAY_OK result=DRAFT` 表示五题的浏览器本地值已核对。将最后一项改成 `{"question":"Q5","review":true}` 时，`PARTIAL` 表示只填写并核对了前四题。将第四题改成 `4` 后，脚本返回 `TASKFLOW_FILL_REPLAY_REJECTED`。输出不含题干或答案。两种成功结果均附相同的题面校验值。

## 真实模型与本地回读

12 月 30 日，用 [verify-model-roundtrip.ps1](../../tools/p0/taskflow/verify-model-roundtrip.ps1) 比对浏览器提取和固定虚构题的摘要。第一次付费回复被回放拒绝，未保存原始内容，原因未定位。第二次由相同开发工具获取答复，原样交给回放脚本，得到 `TASKFLOW_FILL_REPLAY_OK result=DRAFT checks=5 pageRequests=0`。默认不联网，显式选择开发预算才触发这一脚本的固定题请求。工作台另外两份样卷也用真实 Flash 试答过，合计 8 道客观题均匹配预期，两道简答有回复，未作正确性评分。

## 验证边界

本次只确认固定静态页面的本地控件值，没有点击提交、验证受理回执或改变任务状态。防重只覆盖同一测试尝试，不跨进程保存。真实页面的读取可能开始计时，勾选或填写可能立即上传。本探针不提供真实页面入口，也不据此判断真实平台可以安全回填。
