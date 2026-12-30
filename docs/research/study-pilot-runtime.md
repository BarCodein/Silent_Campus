# Study Pilot 的 MOOC 读取、计划和执行验收

2026-12-30，Windows x64，PowerShell 7.7.0，Node 26.15.0，npm 11.21.3。审查用户指定的 [Study Pilot 0.3.16](https://github.com/RyanRuiLiu/study-pilot/tree/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d)，提交 `3b1d08c8edf0e51658f45ec15ca0fe113db3c31d`。研究副本及依赖只放在 `.local/research/study-pilot`。本轮没有安装浏览器扩展，没有接触浏览器配置、真实账号、平台、模型或用户材料，没有实际提交、上传或外部写入。

**结论**　同步 SPOC 引用源学期可以解释先前观察到的 12 对同名同截止任务。01 在完成上游隔离验证后，使用本项目的只读探针找到了实际学期编号匹配的证据。每项任务及提交记录是否共用仍未证实。保留两侧来源，先列为重复候选。正式插件继续独立实现，保持只读，执行器返回成功不能替代平台独立回执。

## 01 独立实站复核

2026 年 12 月 30 日约 15 时 25 分，Windows、JDK 25 以 Java 21 编译、Playwright Java 1.55.0、已有专用 Chrome 会话。[双入口探针](../../tools/p0/mooc/MoocSourceRelation.java)的学期检查只访问同一授权课程两个入口，不把任何资料交给 Study Pilot。每侧均唯一匹配在学课程，标题和测验与作业入口在进入后复核。没有打开答题页或提交。

- 两侧课程卡片不是普通静态链接，标题也不一定在第一行。初版在卡片和课程地址校验环节停止。修正后限定可见标题，复核同一张卡片，仅在官方域名且已确认的课程文档中比较明确的数字学期参数。不能把当前文档的地址当作下一步可点击的任意链接。
- 官方 MOOC 页面未发现对应引用对象，SPOC 的源学期数字属性与 MOOC 课程地址的 `tid` 相等，报告为 `primary=ABSENT secondary=TID_MATCH`。只比较数值，不保存编号、正文、凭据或完整链接。该页没有提供可独立互证的显式 `sourceTermId`，分类保留 `SIMILAR_ONLY`。没有推定任何一个提交已完成。
- 最终成功的运行范围为 `--terms`，没有读取任务行。这个范围内计数为零不能解释为清单为空。12 对标题与截止对应来自[之前两轮实站清单](mooc-p0.md)。本次原项目合成实验、授权课程的学期匹配及先前清单证据分别记录。
- 断网复现命令为 `& ./tools/p0/mooc/verify-source-relation.ps1`，65 项断言通过，页面请求 0。授权条件满足时在独立临时目录用 Playwright 类路径编译同目录的 MoocSession、MoocRead、MoocDualRead、MoocSourceRelation 四个 Java 文件，学期核对入口为 `MoocSourceRelation --terms`。

后续由 01 核对任务级稳定编号和阶段。验收需要两次重启都能确定一一对应，遇同名独立任务、缺号、改期、冲突或来源失效时保留不同记录。02 的去重规则不能仅凭这次编号相等同步提交状态。

## 证据来源与边界

- **作者声明**　[README](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/README.md) 介绍浏览器扩展与命令行预演，标明部分动作能改写学习记录。[同步课实现注释](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/spoc-sync.ts#L1-L18) 描述作者在 2026-11-08 观察到源学期引用。本轮没有作者的现场原始样本。
- **他人反馈**　匿名查询 [GitHub 公开问题列表，含已关闭记录](https://api.github.com/repos/RyanRuiLiu/study-pilot/issues?state=all&per_page=100)，本次返回 12 条，全部为拉取请求。未找到能独立复现该课双入口或提交回执的用户问题记录。没有据此推断项目普遍可用。
- **官方资料**　[中国大学 MOOC 常见问题](https://help.icourse163.org/help-doc/oc-commonProblem.html) 说明同步 SPOC 的学习发生在源课程。[排课激活说明](https://help.icourse163.org/help-doc/oc-manual11.html) 区分同步、异步和独立 SPOC。[测验与作业设置](https://help.icourse163.org/help-doc/oc-mooc-manual6.html) 区分提交截止、单次限时、尝试次数、抽题及互评窗口。官方说明支持这一解释，未承诺具体内部字段或两个入口共用每一项状态。
- **其他方案**　[GinsMooc 的项目说明](https://github.com/ginnnnnncc/GinsMooc#readme) 链接 v2.2.2 并注明不支持 SPOC。仅作覆盖范围对照，未安装或复用。
- **本项目既有实站只读**　[MOOC 双入口及重启验证](mooc-p0.md) 两次各读到两侧 12 项，标题及提交截止一一对应，列表元素标识未跨重启稳定。此次只重建数量、分组和阶段，未借用任何真实标题、编号、日期或会话。

## 安装、权限与数据流审查

1. [MIT 许可证](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/LICENSE) 允许在保留版权及许可声明等条件下复用。当前仅引用行为和链接，没有把上游实现、依赖或打包产物导入正式工程。依赖另有许可，代码许可也不能授予平台操作权限。
2. [根清单](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/package.json) 指定 pnpm 12.4.2。[扩展清单](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/apps/extension/package.json#L8-L12) 含安装后准备脚本，[工作区配置](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/pnpm-workspace.yaml) 允许 esbuild 构建，[.npmrc](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/.npmrc) 将最低发布年龄设为零。未执行全工作区安装、开发、探针或浏览器端到端命令。只在独立目录准备这 6 份测试所需的 Vitest 5.0.4、Vite 6.4.3 及依赖，禁用安装脚本和审计上报。
3. [扩展配置](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/apps/extension/wxt.config.ts#L26-L115) 可持久保存调试浏览器配置，申请 Cookie、本地存储、请求头调整以及课程站、文档、身份与模型服务等域访问。[隐私说明](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/PRIVACY.md) 说明可选移动登录资料及模型密钥保存在扩展本地，移动会话缓存在内存，讨论生成可向第三方发送内容。[命令行](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/apps/cli/src/main.ts#L201-L246) 会读会话文件，[配置存储](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/adapters-node/src/config-store.ts#L29-L45) 为 JSON。真实配置下预演仍可能联网、刷新课程或会话。QuietCampus 不移植该登录、请求头调整、答案获取、自动评分及批量写入链路。
4. [合成回放](../../tools/p0/reference/mooc/StudyPilotReplay.mjs) 在 Node 权限模式下仅可读指定公开源码及入口，禁网、禁写、禁子进程，覆盖全局 fetch 并统计调用。以固定内存响应代替传输、登录判断和执行结果。上游 Vitest 另在隔离目录运行，清空继承环境并阻断全局 fetch，只选择已审查的合成测试。两者没有使用真实凭据。

## 源码与本机实测

| 环节 | 源码证据 | 合成输入与实际结果 |
| --- | --- | --- |
| 同源判定 | [spoc-sync](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/spoc-sync.ts#L28-L62) 只对模式 10 解析页面引用。[inspect](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/policy/read/inspect.ts#L118-L168) 按内容学期分组，[归属](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/policy/read/inspect.ts#L258-L299) 优先源课 | 六测验、六作业。双入口两种勾选顺序各仅一次结构读取和一次考试列表读取，源课 12、同步课 0。单选同步课时取自源学期的 12 项归到同步课。独立学期或模式未知时同标题同截止仍有 24 项。 |
| 异常与重名 | [结构解析](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/structure.ts#L164-L231) 与 [旧工作项状态](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/work-status.ts#L28-L42) | 两个相冲突的引用取首个，数字接非法尾缀仍取前缀。重复章节输出 24 项，六道缺编号测试被省略。同步入口失败而源课成功只返回一门，无失败清单。全部无法解析、结构为空对象中的学期为 null、整组考试读取失败均抛错。 |
| 状态 | [新考试判据](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/policy/read/inspect.ts#L43-L80) 与 [互评读取](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/policy/read/inspect.ts#L208-L260) | 旧项即使分数为零，或只有一次尝试记录，也可判已交。新版考试分别输入次数未满、用满、上限不明，结果为未交、已交、未交。上游判据不能代替本机明确完成证据。 |
| 规划 | [derivePlan](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/policy/plan/index.ts#L39-L70) 与 [planWork](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/policy/plan/work.ts#L48-L175) | 默认配置自动 0、人工 12。仅以非空占位模拟配置后自动 6、人工 6。允许重做且未满分的测试可再次入列。旧状态在截止相等时未标逾期，规划却按逾期处理。截止缺失也可进入自动计划。已交作业的互评与自评分列，配额及自评状态未知时两项均消失。 |
| 执行 | [逐项运行](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/policy/execute/index.ts#L118-L147)、[测验执行](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/policy/execute/work.ts#L27-L61)、[提交结果](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/quiz.ts#L471-L486) | 事先停止时模拟调用 0。六个替身结果得到 done 2、skipped 2、failed 2，进度回调 6 次。重放首项再调用一次，底层没有阻止重放。仅选同步课时执行参数仍为同步入口学期，与读取学期不同，真实可用性待验。传输返回成功但内容为 null 也可返回成功，仅一次调用，没有独立回读。首项后的进度通知抛错时已经发生一次模拟动作。 |
| 预演 | [CLI 分支](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/apps/cli/src/main.ts#L455-L552) 和 [任务装配](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/policy/tasks.ts#L116-L210) | 首次运行真实 CLI 的无会话保护返回 2。再用内存会话读取替身和原任务规划运行 CLI 的预演分支，退出 0，显示自动 6、人工 6，未增加执行调用，全局 fetch 计数 0。没有调用 CLI 实际执行选项。 |

这里的 done 只证明上游执行结果映射。没有在真实网页做题干读取、选项映射、勾选、回填、提交或获取平台确认。之前本项目独立页面证据见 [MOOC 题面验证](mooc-quiz-p0.md)。

## 复现和故障记录

从项目根运行。已有固定版本副本时跳过下载。仅下载公开仓库和可选测试依赖需要网络。脚本固定核对提交和源文件，默认仅运行无依赖的合成回放。

```powershell
$repo = '.local/research/study-pilot'
$rev = '3b1d08c8edf0e51658f45ec15ca0fe113db3c31d'
$env:GIT_TERMINAL_PROMPT = '0'
git -c credential.helper= -c core.hooksPath=NUL clone --no-checkout --no-recurse-submodules https://github.com/RyanRuiLiu/study-pilot.git $repo
git -C $repo -c core.hooksPath=NUL checkout --detach $rev
& ./tools/p0/reference/mooc/verify-study-pilot.ps1
# 只在测试目录未准备时执行一次。有独立缓存时可追加 -Offline
& ./tools/p0/reference/mooc/verify-study-pilot.ps1 -PrepareTests
& ./tools/p0/reference/mooc/verify-study-pilot.ps1 -AuthorTests
```

- 公开源码及测试包初次下载遇到域名解析限制，随后通过允许的公共下载获得。初版测试副本缺少根 tsconfig，6 份测试均未收集，补齐同版本配置后运行成功。初次直接解析依赖有 11 项归档摘要未在上游锁文件中找到，限定传递版本并重新准备后，当前平台 33 项安装包的锁内摘要都与上游匹配。这里核对的是锁文件摘要，不是逐个已解压文件的完整性。
- 已实跑 `-PrepareTests -Offline` 和 `-AuthorTests`。五个合成阶段均通过，标记为 PAIR_OK、PLAN_OK、RECEIPTS_OK、BOUNDARY_OK、CLI_OK。上游 spoc-sync 4、inspect-auth 9、plan-smoke 1、task-plan 35、execute-work 34、mooc-tasks 10，合计 **93 项通过，0 失败**。未跑无关工作区、扩展、平台登录或在线端到端测试。

## 选型、后续任务与验收条件

- **01 负责授权内只读核对**。只比较已授权入口是否明确指向同一源学期，能否在两次重开后按同一任务及阶段稳定匹配。只输出一致、缺失、冲突数量。不得凭标题、课程名或截止时间合并，不能把分组后非归属侧空列表当成删除。
- **教学插件由 01 安排独立实现**。人工复核前保留两条证据及各自状态。验收包含同源两种顺序、独立学期 24 项、同名改期、重复和缺键、部分失败保留历史、未知互评或截止待确认。
- **01 负责宿主写入验收**。默认保持关闭。单独授权时复核账号、学期、任务、阶段、现有草稿及剩余次数。预演、填写回读、提交和独立确认分开记账。超时、回调丢失和重启后先核验原结果，不重发。缺少可靠回执保持未确认。
