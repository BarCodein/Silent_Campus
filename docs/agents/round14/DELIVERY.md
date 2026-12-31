# 接口、写入范围和交付

仅[本轮入口](README.md)的开关、基线和登记有效。每条线只改下列路径及自己的 agent-*/REPORT.md。临时输出一律在根目录 target-round14/大写线名/新运行号/，不覆盖旧运行。各线读取必要的基线代码、本轮文档和明确允许的本地材料。旧模型、工具、实验输出只读，缓存与临时文件也写入自己的运行目录。

| 线 | 可写范围 |
|---|---|
| A | app 的 CourseConnectorHost、CourseRequests、LiveCoursePort、CourseSources、PersonalHost、WorkspaceApplication 及必要的同包导入适配和测试。desktop 的 WorkspaceCourses、CourseWindow、WorkspaceView 及测试。管理本轮文档和最终集成 |
| B | plugins/mooc/src 的目录、本人交接、清单、状态、只读题面及对应测试，新增 MoocOwnerList。保留断网模拟输出边界，勿改 OfflineSubmission 等模拟提交实现 |
| C | tools/p0/pen-mix-r14/、docs/research/pen-mix-r14.md |
| D | tools/p0/pen-speed-r14/、docs/research/pen-speed-r14.md |
| E | tools/p0/holograph-r14/、docs/research/holograph-r14.md |

公共契约、POM、构建工具、数据结构、正式手写引擎和其余平台冻结。本轮不新增服务、真实提交或自动解题能力。不暂存、提交、推送、切分支、清理他线文件。全部写入者停止后仅 A 可按审核路径本地分批提交。

## A 与 B 的接线

[CourseConnector](../../../plugin-api/src/main/java/org/quietcampus/api/CourseConnector.java) 的 match 仍只查目录。保留第十三轮 withOwnerArrival 和无人值守 open/pull。另设显式的本人同窗读取，避免“刚核对就另开浏览器重新认证”。B 提供 org.quietcampus.mooc 包下的下列公开签名，A 按相同参数和顺序定义应用内可注入适配，不提前依赖 B 的编译输出。只有合并时接入方法引用。无需新 Maven 依赖。

~~~java
public final class MoocOwnerList {
    public record Result(CourseConnector.Match match, PullInput.Page page) {}
    public static Result read(CourseConnector.Selection selection, SourceKey source,
            Optional<String> cursor, BiConsumer<String,Integer> diagnostics,
            Predicate<String> confirm) throws InputFailure, InterruptedException;
}
~~~

- A 仅在用户显式点击「本人打开并读取清单」后才调用。selection 为既有 PUBLIC，source 为 SourceKey("mooc","courses","mooc")，首次无游标。已有绑定传预期完整账号、期次、原游标并复核课程；无效或暂停时拒绝。一次调用限一个专用会话，时限沿用 Selection 上限 5 分钟。现场授权的总窗口上限另计。自动调度不得触发人工引导。
- B 在工作线程按顺序调用 HOME_READY、DIRECTORY_READY、LIST_READY 三次。A 在 JavaFX 线程显示提示，回调在工作线程等待。用户先确认已登录官网首页再点我的课程，保留个人中心，确认目录中的目标卡片，再自行进入该课「测验与作业」，保持折叠并确认。B 第三步前须确认本人、唯一目标与同一开课期。第三步后只断开该专用上下文，按既有正式识别与 MoocSnapshot.page 读取并原地复读。不得在首次确认前观察登录。取消返回 false，B 释放资源，按 InterruptedException 结束；其余失败遵循 InputFailure。只输出匿名计数，结果对象不得在日志暴露内容。
- 返回当前身份和同期开课的完整末页，hasMore=false，保留稳定游标。缺行、换账号/期次或复读冲突不得提交部分结果，明确空态按现有规则处理。清单内容与题面严格分开。A 暂存于单个有时限的内存候选，关闭、过期、取消立即丢弃。首次绑定沿用显示名和二次确认。批准后才把结果交给现有同步、加密存储与投影路径。避免再次联网取首屏。持久化失败必须保留可恢复状态，分别显示绑定和清单结果，未成功不可宣称同步完成。
- 离线解耦。A 用自己的合成返回值完成交互和存储，B 用假确认和本机断网页面复现完整路径。B 优先固定入口，交付时附签名、受影响文件指纹、合成复现命令和实站分类。A 在独立副本接合，除阻塞或实站结果外无需来回同步。

## C、D、E 的交接

使用[共同样例](FIXTURE.md)。C 不依赖 D 的优化，D 不修改 C 的脚本，E 不阻塞 C。交付 preview/index.html（D 可用 metrics.json + Markdown 表），附输入、版本、参数、产物、峰值内存、耗时、警告和失败。标出原始输出、外部混排与后处理。仅脚本、合成文本、研究文档入库。第三方源码、字体、权重、依赖、生成物和缓存不进 Git。

## 验证和停写

1. 开工检查开关、git status --short、HEAD 与 BASE、写入范围，先记 STARTED 和北京时间。复用既有调研，技术路径变化先审原实现、依赖、许可、风险与最小复现。未通过的步骤保留首个可复现失败和对照。
2. A/B 用 git archive 指定 BASE 导出所需 POM、模块 src 和 examples/campus-extension/src/main，各在自己的运行目录覆盖本线文件。根 mvnw.cmd 离线，已有 .local/m2，-f 隔离副本/pom.xml，-pl app 或 plugins/mooc -am test，-Dqc.buildDir=target-r14-A 或 B，-Dtest=所选类或方法，-Dsurefire.failIfNoSpecifiedTests=false。A 用 -Pcourse-web。验证实际执行数和零跳过。Chrome 禁下载，合成只用临时空白配置。C/D/E 用自己的验证入口，不跑整仓 Java 构建。
3. 按[验收表](ACCEPTANCE.md)一次性交付。报告写 READY / PARTIAL / BLOCKED，含开始、结束、等待时间、实际复现步骤、输入摘要、证据路径、未验项及资源释放。结束复查 git status --short、git diff --check HEAD -- 本线范围，新增文件另查 UTF-8、隐私与源码摘要。停写后不自动继续。
