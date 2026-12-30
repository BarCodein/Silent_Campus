# Astra B · 中国大学 MOOC 和 SPOC

**交付目标**　从两个入口的合成课程资料生成可重复读取的测验与作业清单。选择已结束的纯文字练习，准确映射到断网副本，在未访问实站的条件下能核对逐项回读。

## 起点与边界

- 只写 `plugins/mooc/src` 和 [plugins/mooc/HANDOFF.md](../../plugins/mooc/HANDOFF.md)。包 `org.quietcampus.mooc`。已提供 plugin-api、domain、Playwright Java 1.55.0 和 JUnit。单个 `mooc` 实例按授权范围分别处理 MOOC 与 SPOC。`src/main` 编写真正可注入数据的解析和映射，测试输入、假传输、断网浏览器夹具放 `src/test`。不要修改构建或依赖原教学模块。
- 先读[共同约定](README.md)、[选型](references.md)、[Study Pilot 回放](../research/study-pilot-runtime.md)、[真实课程证据](../research/mooc-practice-p0.md)、[作业编辑器](../research/mooc-editor-p0.md)、[控件回放](../research/quiz-fill-p0.md)和[插件协议](../architecture/plugins.md)。可以只读 `plugins/teaching` 中 `TeachingBatch`、`MoocInput`、`TeachingProjection` 的源文件了解早期限制。不要把旧标题与截止拼接键升级为稳定任务 ID。
- 本轮只接合成输入。可用内存页面或独立临时、禁网、禁用脚本及下载的 Chrome 测试上下文。若浏览器不可用，继续做数据层和内存对照，明确记录浏览器未验。不得接管专用浏览器、打开新尝试、点击真实控件、操作声明、发送题面或重试未知提交。

## 连续任务与验收

| 编号 | 交付 | 必须覆盖 |
| --- | --- | --- |
| B1 | `PullInput` 和注入式只读快照。区分入口、内容学期、课程、任务、阶段、尝试。列表失败与明确空清单分开 | 构造 6 个测验和 6 个作业，双入口各 12 条，交换读取顺序、两次重建、独立学期同名、引用冲突、缺号、改期、部分失败、同号跨账号。不同入口保持各自状态和恢复点。提交与互评分开。单凭到期、剩余次数或分数不推定已交 |
| B2 | 同一个插件实例可提供 `QuizDiscovery`。定位明确结束、不会开始计时的预览，生成完整 `QuizInput.Sheet` | 纯文字样本覆盖单选、多选、判断、填空或简答，保留稳定题号与选项 ID。加入混合图文、重复选项、禁用历史、未知公式、隐藏题、无稳定批次和换课反例。无法无损表达时保留任务和缺项原因，不删题冒充完整试卷，不把历史页当成本次作答页 |
| B3 | 独立 `QuizRehearsal` 只在隔离空白副本应用固定 `QuizDraft`，核对每个控件前后值和完整回读 | 覆盖选择和文字、人工跳过、旧答案、换序、过期批次、预先勾选的承诺、隐藏粘贴框、中断和同请求重放。对照 10 组四选一、仅 6 项给答案另 4 项 Review 的**纯合成**情形。另做 3 个可见编辑器和 3 个隐藏缓冲区，只有指定可见项改变。拒绝时报告已改动范围，不自动重发。页面外联、保存、提交均为 0 |

B2 的缺图整卷拒绝与 B3 的已知完整试卷主动跳题是两个测试。不要用占位文字捏造图片内容。HTML 与固定答复只在测试中构造，避免引入新资源白名单依赖。独立的可执行验收示例应从作业列表返回的实际 `ItemKey` 进入试题，经过 `QuizDiscovery.checked`、`read`、固定草稿、`QuizRehearsal.checked`，验证选项 ID 和副本读回。模型调用及宿主 Markdown 映射归 A。

```powershell
git status --short
& ./tools/Test-DevelopmentLane.ps1 -Lane mooc
# 完成修改后
& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Delivery
git diff --check HEAD -- plugins/mooc
git status --short
```

按 B1 至 B3 给出 JUnit 方法、断网回放入口、读写计数、失败条件、课程旧键兼容建议、构造与关闭示例。不能用测试中构造的题代替实站结果。
