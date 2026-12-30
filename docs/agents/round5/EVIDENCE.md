# 第五轮定位依据 · 先比较再修改

本轮准备仅重读本机固定版源码、已归档运行记录和 QuietCampus 当前代码，没有运行第三方程序或访问账号。以下为两组可共享的去标识化材料。上游观察只用于提出假设。未将其视为本机官方网页的接口保证。

## 雨课堂

- [Yuketang-Helper-Web 8.0.1](https://github.com/dvdsanyi/Yuketang-Helper-Web/tree/25602183dadffa1bc5fe3b42f5780c562ed994b2) 固定版。用户反馈他人已运行成功，部署差异未知。[既有运行记录](../../research/yuketang-helper-runtime.md)含依赖、官方帮助、上游 39 项和补充 43 项离线检查。未确认代码再分发许可，独立实现。禁止将账号交给助手或运行其登录、落盘、监听和课堂流程。
- [auth.py 第 29–30、56–75 行](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/auth.py#L29-L75) 把身份和学生课程列表分开，参考路径是 GET `/api/v3/user/basic-info` 与 GET `/v2/api/web/courses/list?identity=2`。这两种请求在当前官方同源、非导航、普通 GET 条件下按 [YuketangNavigationPolicy](../../../plugins/yuketang/src/main/java/org/quietcampus/yuketang/YuketangNavigationPolicy.java) 静态判断应通过。此判断待断网用例及现场互证。上游 [monitor.py](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/monitor.py) 另查活跃课次，[lesson.py](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/lesson.py) 可能触发签到。两者不用于目录和学习日志。
- 本机 [P0 导航](../../../tools/p0/yuketang/YuketangRead.java) 曾经通过专用 Chrome 到达学生页签及课堂筛选。第四轮正常专用窗口能自动登录，插件见登录提示，同站数据 GET 和 POST 各一项受阻。插件的同站计数只看主机，具体拒绝理由可能是方法、路由、查询参数或资源类型。两个受阻请求不等于上游两条 GET，也不能直接判登录过期。
- **首个判别实验**。用断网样本先判断两个 GET 的决策，再只观察授权网页自身产生的请求。按固定类别记录身份、目录、其他，以及未出现、被拦、加载失败、成功响应、界面就绪。C 对照策略与等待顺序，A 比较同一专用目录下的浏览器模式、入口、时限和稳定登录证据，每轮只改一个因素。身份或目录缺失先查上一步；若两者可用而页面不出现，先查前端资源、可见面板与班级解析。只有独立证据指向某一必要只读请求才讨论精确例外。

## 中国大学 MOOC 公开课

- [Study Pilot 0.3.16](https://github.com/RyanRuiLiu/study-pilot/tree/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d) 固定版。[既有运行记录](../../research/study-pilot-runtime.md)含官方资料、依赖及本机离线预演。MIT 代码许可仍需保留声明，本轮只参考设计，插件独立实现。作者的端点标注和离线运行不能代替本机真实证据。
- [courses.ts](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/courses.ts#L137-L160) 使用课程类型及分页读取列表。[endpoints.ts](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/endpoints.ts#L34-L41) 区分目录 `getMyLearnedCoursePanelList` 与学期结构 `getLastLearnedMocTermDto`。[rpc.ts](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/transport/src/rpc.ts#L136-L149) 的读取可使用 POST。[inspect.ts](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/policy/read/inspect.ts#L118-L161) 区分学期与读取失败。只借鉴阶段划分，禁止整套调用、双入口遍历、取卷或执行器。方法名也不能独立证明无副作用。
- 本机 [P0 单入口](../../../tools/p0/mooc/MoocRead.java) 曾经通过「我的课程」或「个人中心」访问课程，两次读到 12 项。数量只是历史参照。[正式 MoocBrowser](../../../plugins/mooc/src/main/java/org/quietcampus/mooc/MoocBrowser.java) 在 essential、route 与首页等待之间有共享 blocked 标志，非已知可选脚本失败可能直接终止等待。上轮停于 HOME，未证明已经触发目录请求。两条待判脚本分别归为静态主机路径未匹配和其他来源。公开页面中编码问号和字面查询两种形式都曾出现，D06 仅识别前者。静态分析发现统计及推送候选，未确认与实站对应。
- **首个判别实验**。D 离线固定相同请求拒绝集合，比较「未知脚本触发终止」与「保持拦截，仅在有限时间内等待可见合法入口」的结果。B 仅在首页观察阶段做对照，遇不明依赖不点击、不当成功。若入口已经存在而流程判失败，修正错误归因与等待；若始终无入口，先查必要资源；只有已抵达个人中心才调查列表请求。脚本、身份、页签、期次与任务清单独立给证据。任何结果都不自动授权放行。

两组优先修复自有浏览器只读实现。若页面数据已由官方界面自然获取但展示不稳定，可提交最小的内存字段映射提案，经本组验收人核实用途、权限和测试后再定。不得靠手工拼装、复制或重放登录凭据、遍历账号数据或打开其他课程来补证据。
