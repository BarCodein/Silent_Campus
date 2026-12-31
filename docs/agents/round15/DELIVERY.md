# 版本隔离与接口

[本轮登记](README.md)优先。共享工作树，HEAD 固定，禁止暂存、提交、推送、切分支、改他线文件或清理旧目录。只写本线范围和自己的 agent-*/REPORT.md。每条线输出在 target-round15/大写线名/全新运行号/。构建用各自独立副本和输出目录。A 联调只取 B 标明可用的文件及摘要，不能用旧未跟踪产物替代。公共 API、数据库结构、POM、构建工具、其他平台和正式手写引擎冻结。

| 线 | 可写范围 |
|---|---|
| A | app/src 中个人工作区、任务代理、模型适配及对应测试，必要的 desktop/src 名单开关和现有通知接线，本轮文档及集成 |
| B | plugins/mooc/src 下公开课进度、单份练习适配及定向测试 |
| C | tools/p0/pen-mix-r15/ 和 docs/research/pen-mix-r15.md |
| D | tools/p0/pen-cache-r15/ 和 docs/research/pen-cache-r15.md |
| E | tools/p0/holograph-r15/ 和 docs/research/holograph-r15.md |

## A 与 B

已有 [CourseConnector](../../../plugin-api/src/main/java/org/quietcampus/api/CourseConnector.java) 和 MoocConnector.forWorkspace 继续只读同步。先从已有清单补真实进度。不能将 UNKNOWN 改作 OPEN，不能把 TASKS 或 PREVIEW 当成写权限。演示 MoocPlugin、BackgroundTasks、SubmissionPreparation、PluginCatalog.demoOutput 及 offline.quiz 保留原有演示边界。A 在应用内用可注入的单项适配接真实路径，复用已有队列决策、名单和持久防重能力，禁止全局放行 LIVE。若既有存储无法安全区分两者，先停在写入前再协调。

以下为约定的新插件私有接线面，Java 包 org.quietcampus.mooc。B 实现，A 先按方法形状定义宿主端口，联调时绑定。只读部分一可用就交接。未证实的能力不注册。平台细节不传入公共层。

~~~java
public final class MoocExercise implements QuizDiscovery, ActionOutput, AutoCloseable {
    public static MoocExercise open(CourseConnector.Context context, RawItem selected,
            BiConsumer<String,Integer> diagnostics) throws InputFailure, InterruptedException;
    // 继承 locate(RawItem)、read(QuizInput.Target)、execute(ActionOutput.Request)
    public void stage(UUID operation, QuizDraft draft, Runnable guard) throws InputFailure, InterruptedException;
    public ActionOutput.Outcome receipt(ActionOutput.Request request) throws InterruptedException;
    public void close();
}
~~~

- id 为 mooc，Origin.LIVE。每次只接受一个已核实的绑定和一个完整 ItemKey、revision。locate 仅在允许后定位当前 attemptId，不能隐式开考。按 [QuizInput](../../../plugin-api/src/main/java/org/quietcampus/api/QuizInput.java) 读取原题及稳定选项 ID。缺题、缺图或身份不清不拼凑。A 用现有 Markdown 和结构化答案校验恢复 [QuizDraft](../../../plugin-api/src/main/java/org/quietcampus/api/QuizDraft.java)。仅在内存使用题号映射，模型不接触页面、身份或控制权。
- stage 仅内存暂存并核对，不碰控件。guard 由 A 提供，失效抛异常。A 在任何可能写入前持久记录唯一 operationId 和任务关联，失败不能放行。请求使用 [ActionOutput.Request](../../../plugin-api/src/main/java/org/quietcampus/api/ActionOutput.java)，参数为空。动作 mooc.quiz.fill 仅回填和读回，mooc.quiz.submit 包含回填读回及至多一次交卷。一次只选一种路径，不先 fill 再重发 submit。若只准填，控件一致性仅记匿名计数，不能标为完成。
- B 在首次控件变更、交卷前分别调用 guard 并复核同人、课期、任务、尝试、版本和原选项。receipt 只读，可凭原请求恢复核对，独立平台记录可关联本次提交才 CONFIRMED。明确拒绝才 REJECTED，其他 UNKNOWN。重启丢失关联证据就保留 UNKNOWN。A 只对已核验的 submit 报完成一次。close 释放窗和内存，不重试。首批联调交付标明可用方法、输入版本、源码摘要和第一处真实缺口。

## C 与 D

D 在 tools/p0/pen-cache-r15/glyphs.py 实现本地命令，C 以子进程调用。参数 --input input.txt --cache cache目录 --out 新目录 --seed 0。UTF-8 输入按行给出[同稿](FIXTURE.md)纯汉字，不含公式或标点。固定温度 0.7、基准风格和变体 0。D 只写调用方显式传入且位于本轮该调用方运行目录的缓存及新输出。C 使用独立缓存，不改 D 目录。

返回 0 后读取 meta.json 和 trajectories.npz，沿用[第十四轮逐行格式](../../../tools/p0/pen-mix-r14/Render-PenGPT-Trajectories.py)。items 按输入行保留 line、text、chars、skipped、placedArrays。每行按原书写方向排好，键 L01_00_x、L01_00_y 起，配对等长有限 float32 数组，禁止 pickle。清单附本次汉字总数、命中、新生成、缺字和生成耗时。失败非零，不用旧结果。D 在报告写 READY_API、脚本及依赖摘要和运行例。C 之前用旧轨迹开发，之后只读已交付版本跑同稿一次，若到交付时仍未提供则交独立成品、由 A 补联调。E 无此依赖。
