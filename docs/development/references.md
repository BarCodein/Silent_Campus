# 平台选型依据与复验记录

2026-12-30，技术准备。先用既有授权记录确定事实，再查公开资料和固定版本实现。本轮重新运行两组离线测试。没有访问用户平台、调用付费模型或批准任何实站操作。探针仅用于研究，生产模块独立编写实现及测试。

## 中国大学 MOOC

- [官方常见问题](https://help.icourse163.org/help-doc/oc-commonProblem.html)说明同步 SPOC 使用源课程内容。[测验与作业设置](https://help.icourse163.org/help-doc/oc-mooc-manual6.html)区分作答与互评等条件。两者不能替代当前账号、试卷和提交状态验证。
- 采用 [Study Pilot 0.3.16](https://github.com/RyanRuiLiu/study-pilot/tree/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d) 的分层思路。已复核固定提交 `3b1d08c8edf0e51658f45ec15ca0fe113db3c31d`。作者提供扩展和 CLI 预演，未取得同校同课的第三方成功记录。MIT 允许在满足版权和许可声明等条件下复用，本轮不导入代码或依赖。安装脚本、会话文件、网络访问和模型配置风险见[完整报告](../research/study-pilot-runtime.md)。
- [spoc-sync.ts](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/spoc-sync.ts) 和 [inspect.ts](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/policy/read/inspect.ts) 先找内容学期，再分组读取。上游可把任务全归给一个入口。QuietCampus 只用这一关系识别候选，保留两个入口、两个提交状态和每个入口的失败证据。
- [规划](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/policy/plan/work.ts)和[执行](https://github.com/RyanRuiLiu/study-pilot/blob/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d/packages/platform-mooc/src/policy/execute/work.ts)分离。回放中缺截止仍可能入自动队列，空返回可被视为成功，原动作重放仍会再次调用。A 维护任务和人工判断，B 只保留输入、题目与控件映射。操作权限和回执绝不由模型推定。
- 本机早前[实站](../research/mooc-practice-p0.md)只证明一次测验 6 题选中并回读、4 题留空。提交和确认各点击一次，未取得新回执，仍为未知。另一项图片作业仅在断网副本回填一题。B 以这两种情况设计负例，严禁重复用户的真实尝试。双入口先前各读到 12 条，源学期匹配，尚无可靠的跨入口任务等价证明。

## 雨课堂

- [官网](https://www.yuketang.cn/)与[官方帮助](https://www.yuketang.cn/static/html/faq.html)描述互动与教学入口。没有据此取得面向本项目的入课、签到或答题授权。
- [Yuketang-Helper-Web v8.0.1](https://github.com/dvdsanyi/Yuketang-Helper-Web/tree/25602183dadffa1bc5fe3b42f5780c562ed994b2) 固定版本 `25602183dadffa1bc5fe3b42f5780c562ed994b2`。作者描述实时课堂功能，用户反馈他人环境已成功。该版本未核准代码分发许可。用独立 Java 实现，不复制脚本、测试、依赖或资源，不让上游服务接触个人数据。
- [auth.py](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/auth.py) 登录后可启动监控，[config.py](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/config.py) 有凭据写盘和默认自动互动。[monitor.py](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/monitor.py) 区分班级和课次，[lesson.py](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/lesson.py) 处理课堂握手、事件、题号与课件页。C 保留后两者的身份关联和去重原则，拆开监控与动作，不继承自动互动、猜答案、凭据落盘或提交重试。
- [本机回放](../research/yuketang-helper-runtime.md)中，业务失败却带课堂令牌仍可触发上游成功事件。独立出勤回执为零。[此前实站](../research/yuketang-quiz-p0.md)日志从 20 条滚到 31 条，未找到可回顾题。用户也核实过一次只有日志访问，没有入课记录。C 要分别记录日志、开课、本人入课、出勤、事件和答题。任一项成功均不自动推导其余几项。

## 本轮离线复验

Windows x64，PowerShell 7.7，使用已审查的固定副本和本地缓存。以下命令由准备阶段执行，开发线无需再次运行或读取缓存目录。

```powershell
& ./tools/p0/reference/mooc/verify-study-pilot.ps1 -Offline -AuthorTests
python -I -S -B ./tools/p0/reference/yuketang/replay.py upstream
python -I -S -B ./tools/p0/reference/yuketang/replay.py events
```

| 项目 | 这次通过 | 仍待验证 |
| --- | --- | --- |
| Study Pilot | 6 份上游文件 93 项，双入口、计划、回执、边界和 CLI 共 5 组回放，模拟共享分组 12 项、独立 24 项 | 同一任务及阶段的可信稳定标识、真实平台独立提交记录 |
| 雨课堂助手 | 原测试 39 项、事件检查 43 项、模拟握手 1 次、事件 7 条、网络连接尝试 0 次 | 正式插件首次真实开课发现、本人入课、本人出勤、可读题面及回执，均需适用的场景和授权 |

本轮启动条件、命令和责任人见[三线任务](README.md)。详尽环境、依赖、安全限制和原测试缺陷保留在上面两份完整报告内。

## 其他候选

仅作公开说明对照，未锁定下列项目的完整代码版本、安装依赖或实测，不能当作本地可用插件。正式选用前须补源码、许可和运行检查。

- [GinsMooc](https://github.com/ginnnnnncc/GinsMooc) 的说明指向 v2.2.2 且明确不支持 SPOC。它不能覆盖本次双入口，题库服务也不接入。
- [AIaanswer](https://github.com/shiyu54/AIaanswer) 区分 MOOC 不同页面模板。借鉴按页面类型验证的思路。禁止用题干相似度复用答案或让模型指定可操作的控件。
- [Elsewhere](https://github.com/peagothedreamer/Elsewhere) 是 iOS 设备工具，涉及单独的设备环境与权限。本阶段不引入设备控制或定位依赖。仅参考可见的连接状态与离线测试模式。离线结果要在本应用明确标记，不因断线变成实站成功。
