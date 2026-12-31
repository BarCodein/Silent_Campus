# 第十六轮接口与隔离

按[本轮开关和授权](README.md)执行。所有线只写自己的 REPORT.md、下表范围和 target-round16/大写线名/全新运行号/。按路径保存开工快照，已有他人修改不得覆盖。并行期间不动共享索引和 HEAD，不切分支、不清理他线目录。公共 API、POM、数据库、其他平台和正式手写引擎冻结。隔离编译与缓存。不得通过外部模型处理仓库、账号或现场材料。

| 线 | 可写范围 |
|---|---|
| A | app/src 下 MOOC 单项分流、执行、定向测试，必要的 desktop/src 入口和提示，本轮文档及集成 |
| B | plugins/mooc/src 内测验适配与定向测试 |
| C | tools/p0/pen-mix-r16/ 和 docs/research/pen-mix-r16.md |
| D | tools/p0/pen-cache-r16/ 和 docs/research/pen-cache-r16.md |
| E | tools/p0/holograph-r16/ 和 docs/research/holograph-r16.md |

## A 与 B

- 保留 [MoocExercise](../../../plugins/mooc/src/main/java/org/quietcampus/mooc/MoocExercise.java) 的 open(context, selected, diagnostics)、begin(guard)、locate、read、stage、execute、receipt、close 以及 [宿主](../../../app/src/main/java/org/quietcampus/app/LiveMoocExercise.java) 原接口和同线程生命周期。第一份联调按现有签名直接编译。若要改签名先交双方最小差异。
- 新的只读分支统一从 [BoundExerciseCheck](../../../app/src/test/java/org/quietcampus/app/BoundExerciseCheck.java) 的单一参数 `--week3-status-only` 进入。A 从已授权的本地绑定恢复唯一目标原 RawItem，B 用 open 复核，返回后立即 close。两侧仅允许第三周（中文、半角或全角 3）的单元测试或测验，排除作业、第一二周及相似名。标题仅定位，必须另验来源、本人、同期开课、清单项键及修订。禁止用原有只接受第二周的默认参数试探。
- 查询资格和执行资格分开。A 的 MoocDelegation.eligible 与 B 的 WEEK、详情复核目前限第二周。不得只把正则扩大到所有周，或把第三周只读资格接入开始按钮。B 对仅核对详情的第三周会话拒绝 begin，A 不创建执行 Permit、不触发队列、不消耗防重记录。先对齐版本摘要，B 独占调用一次，A 复用结果。
- 日志沿用固定大写阶段和整数计数。区分未出现、明确为零和未知。仅在另获许可后，按记录开放相应步骤。开始前持久防重，先验窗口、同人同课同期与尝试关联，再按题型确认可读控件。清单、题面、原选项、模型答案和平台回执分步核验。缺题、图片无法处理、选项不全或身份变化即停。交卷不明只核验，不重发。保留 DEMO 边界。

## C、D、E 的共同约定

- C 在本线提供 `render.py --input 稿件.md --out 全新目录 --seed 0`，只处理[共同输入](FIXTURE.md)规定的 Markdown 子集。可有可选参数，默认即可出样。成功退出 0，输出 page-1.png 起连续编号、document.pdf、manifest.json。预览、局部对照和日志另存。失败非零，明确停止行号及原因，禁止复用过期成品或静默缺字缺式。
- manifest.json 至少含 engine、inputSha256、seed、pages（按页的 PNG 文件名数组）、hanCount（汉字字次）、formulaCount、fallbacks（行号及原因数组）、wallSeconds。用同一份输入原始字节算摘要，区分内部计时与完整进程耗时。C 和 E 使用相同稿件和画幅，分别保留独立运行目录。
- E 可复用原生实验入口，无须实现 C 的命令和清单。交本地 index.html 匿名对照页、单独的 key.json 对照表和复现说明。三款原生基线及可行的候选按同一顺序展示相同内容，使用中性编号和相同缩放。各有整页 PNG 与同部位局部图，展示第二节复杂公式与未参与选样的汉字。对照表记录编号对应的预设、变更、种子、输入摘要、缺字和回退，盲评页默认不展示这些信息。
- D 提供 `tools/p0/pen-cache-r16/glyphs.py --input 汉字.txt --cache 缓存目录 --out 全新目录 --seed 0`，默认单变体兼容[上版](../../../tools/p0/pen-cache-r15/README.md)的 meta.json、trajectories.npz、逐行 placedArrays 和书写方向。增加可选 `--variants 2` 及 `--prewarm`。预热仅填缓存并输出指标，无须排版。新增指标记录实际采样数、唯一字、复用次数、缺字、变体编号和耗时。数组仅有限数值，禁用 pickle。
- D 的命令仅可写调用方自己位于 target-round16/C 或 D 的新运行目录及其中显式缓存，D 自测只写 D，C 调用时只写 C。D 在 REPORT 发布 READY_API、摘要、运行例后冻结工具。C 先用上轮同稿既有轨迹或独立副本开发，交付前检查一次 READY_API，有则联测，无则注明缺口交 A。不得轮询、共写缓存或要求另一线临时改接口。E 无依赖。
