# 雨课堂 P0 · 学生任务只读入口

**结论**　指定课程的课堂日志首屏只加载 20 条，滚动到末行后加载到 30 条。两次启动结果一致。已与微信小程序核对一条样本。个人作业截止、提交状态、全部历史及长期登录尚未验证。

## 课堂日志滚动加载与重启去重

[增量探针](../../tools/p0/yuketang/YuketangAudit.java)复用专用登录，两次分别启动和关闭无头 Chrome。每轮都只把最后一个已加载的日志标题滚动到视野内一次，等待 2.5 秒，再次检查页面、标签页数和课堂筛选。没有进入课堂、详情或执行签到。

| 观测 | 第一次 | 重启后 |
| --- | --- | --- |
| 初始记录数 / 滚动后 | 20 / 30 | 20 / 30 |
| 保留首批 / 新出现 | 20 / 10 | 20 / 10 |
| 完整且互异 / 其中继承日期 | 30 / 3 | 30 / 3 |
| 匹配列表结束提示 | 滚动后出现 | 滚动后出现 |

两轮都没找到明确总条数或常见分页控件。只读首屏会漏掉本次可见记录的三分之一。结束提示来自页面文字匹配，无法独立证明服务器历史总数。后续采集应限制滚动次数和时长，未见结束证据时标记覆盖范围未知，不因一次无新增就判定全量。

在同一课程、同一学期内用月日、时刻、去除首尾空白的标题做临时匹配，顺序和出勤状态不参与键。重启前后 30 条均匹配，状态变化、单侧出现、冲突及不完整记录均为 0。仅在内存比较两次浏览器结果，未验证 Java 进程重启后的持久化去重。无年份或稳定平台 ID，不可跨学期合并。重复键、星期冲突或字段缺失均需单独复核，单侧缺失不代表删除。

按下文编译时包含新增类。无参数运行 `YuketangAudit` 只做 8 项离线检查，覆盖乱序、状态变更、重复、星期冲突、缺失及分页提示。原有 41 项与新增 8 项均通过。仅在已有授权的同一课程上追加 `--live "$course"` 才运行两轮实测。实测时使用固定课程，随后改为命令行传入以免把课程名写入源码。

## 2026-12-30 跨午夜复验

| 项目 | 实际观测 | 边界 |
| --- | --- | --- |
| 登录恢复 | 首次试验第 14 秒出现登录提示即停止，修正等待逻辑后一次新启动在第 25 秒识别学生课程列表，无需重新扫码 | 不能把刚打开入口时出现的二维码直接判作登录过期。两次为不同启动，时间不能相减推断准确跳转耗时 |
| 学生页观察 | 首轮 460 秒内导航 2 次、观察 15 次。日志核对结束后重启，100 秒内导航 1 次、观察 3 次。18 次均未命中上课提示 | 没有真实开课样本。18 次观察只包含 3 次入口导航，未验证点名、课堂提问或课内推送 |
| 结构化日志 | 两轮各得到 20 个不同的完整记录，标题、月日、时刻、状态和顺序逐条相同。17 个日期标题直接对应 17 条，其余 3 条沿用同组上方日期 | 只验证首屏。日期继承为基于页面顺序的推断，未推断年份，未逐条人工校准 |
| 分类 | 试卷显示明确未发布，切回课堂有记录；线上学习同样显示明确未发布，再次切回课堂仍有记录 | 只能说明指定课程在本次网页筛选下的结果，不能外推至所有课程 |

[日志解析器](../../tools/p0/yuketang/YuketangLog.java)按可见二级标题切分，检查前置日期、时刻及后置状态。字段冲突时保留未知，标题顺序不一致时停止。[分类探针](../../tools/p0/yuketang/YuketangCategories.java)在两个预期为空的筛选之间切回课堂，以免沿用上一个标签的空提示。输出只含计数与检查状态。

## 微信扫码后的网页只读检查

登录后默认选中“我教的课”，该页为空。切换“我听的课”后，当前非归档列表展示 1 门课程。窄窗口中“我的归档”与学生页签重叠，自动化应明确检查页签选中状态。课程内“学习日志”按类别切换，课堂栏本次加载 20 条含日期、时间、标题与出勤标签的记录。没有验证历史总量。试卷、线上学习均提示尚未发布活动。空列表仅限该课程的对应分类，不能据此判定平台没有作业能力。未进入课堂、点击补齐日志、签到或答题。未记录个人出勤明细。

用户已核对微信小程序中的同一课程、班级和一条具体日期的课堂记录，样本一致。未对比所有历史记录。

## 独立探针复验

两轮独立无界面 Chrome 均读取 20 个课堂标题，按顺序比较完全一致。每轮可见 17 个日期标签、20 个时间标签、20 个出勤状态标签。日期数量与课程条数不同，未验证每条记录与日期的精确映射。时间和状态仅核对数量。没有打开任何课堂条目。早期测试遇到页面加载超时、点击后未切换和未过滤隐藏元素导致的重复计数。改用跳转检查、限定重试及可见内容计数。仅验证短时重启，未建立定时任务。

[YuketangRead.java](../../tools/p0/yuketang/YuketangRead.java) 使用项目已有的 Playwright Java 依赖。由用户本人完成微信扫码，按授权将专用浏览器会话保留在 `%LOCALAPPDATA%\QuietCampus\Yuketang-P0\Chrome`。该目录含敏感会话信息，不能分享或提交。与日常浏览器、MOOC 会话分开。课程标题仅作命令参数，输出仅包含阶段和统计值。

在 Windows 项目根目录运行。首次登录或登录失效时才需要 `--login`。课程名称需唯一。

```powershell
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD='1'
$bin='C:\Program Files\Java\jdk-25\bin'
$out='.local/mooc-p0/classes'
$cp="$out;.local/mooc-p0/lib/*"
New-Item -ItemType Directory -Force $out | Out-Null
$files=(Get-ChildItem tools/p0/yuketang/*.java).FullName
& "$bin\javac.exe" -encoding UTF-8 -cp $cp -d $out @files
& "$bin\java.exe" -cp $cp YuketangAudit
# 以下按需执行，已有专用登录则跳过 --login
# & "$bin\java.exe" -cp $cp YuketangRead --login
# $course='已授权课程完整名称'
# & "$bin\java.exe" -cp $cp YuketangRead "$course"
# & "$bin\java.exe" -cp $cp YuketangAudit --live "$course"
```

## 第三方项目静态审阅

审阅 [Yuketang-Helper-Web 固定版本](https://github.com/dvdsanyi/Yuketang-Helper-Web/tree/25602183dadffa1bc5fe3b42f5780c562ed994b2)，未安装、运行或交付登录信息。以下是源码观察，未实测其服务端兼容性。

- [课程缓存](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/auth.py#L72-L86)按班级标识区分课程、班级与教师。可借鉴此建模方式。当前审阅未发现足以证明能同步个人课后作业和互评状态的实现。
- [登录流程](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/auth.py#L128-L134)会启动监控。[课堂轮询](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/monitor.py#L109-L117)发现进行中的课堂后，对启用的课程启动处理。[课堂启动](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/lesson.py#L127-L144)先尝试签到再建立事件连接。不能直接作为只读监听器。
- [课程默认值](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/config.py#L82-L96)包含自动弹幕和自动抢红包。[账号配置](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/config.py#L128-L136)包含会话标识，[写盘逻辑](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/config.py#L167-L174)以 JSON 保存。后续独立实现应隔离会话，默认禁用输出能力。仓库本次所见文件树未见独立许可证文件，未复制代码。

## 只读监测边界与离线复验

开源助手的[轮询逻辑](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/monitor.py#L89-L123)先发现正在上课的班级，再把活动交给课堂线程。其[课堂线程](https://github.com/dvdsanyi/Yuketang-Helper-Web/blob/25602183dadffa1bc5fe3b42f5780c562ed994b2/backend/monitor.py#L208-L220)调用的启动方法含签到。因此能发现上课与能被动接收课内事件需分别验收。本项目未复用该调用链。

[只读监测](../../tools/p0/yuketang/YuketangWatch.java)仅检查“我听的课”的可见文字。选定课程须唯一匹配；页面上任何可能的上课或签到提示都会停止观察，避免操作正在进行的课堂。CLEAR 仅表示本次可见区域没有命中提示，无法证明没有课堂。多课程面板的提示不能直接断言属于某一门课。未登录、弹窗、列表缺失均不得记作无活动。每 30 秒左右检查页面，约三分钟才重新导航，不保证网站主动刷新或捕捉两次间的事件。

[离线规则测试](../../tools/p0/yuketang/YuketangChecks.java)覆盖 19 个监测场景、16 个课堂日志场景和 6 个分类场景。[无网浏览器样本](../../tools/p0/yuketang/YuketangFixture.java)使用空白临时配置，实测 13 项断言通过、页面请求数为 0，3 条可见记录和 18 条隐藏副本只计入前者。模拟提示仅证明规则对这些文字生效。

项目根目录下用 PowerShell 7 运行以下命令。默认模式只测试本地样本，浏览器样本需要本机 Chrome。其余三个模式复用已授权专用用户目录，不能同时启动。

```powershell
& ./tools/p0/Run-PlatformChecks.ps1 -Offline -BrowserFixture
& ./tools/p0/Run-PlatformChecks.ps1 -Watch -Course '课程完整名称' -Seconds 460
& ./tools/p0/Run-PlatformChecks.ps1 -Logs -Course '课程完整名称'
& ./tools/p0/Run-PlatformChecks.ps1 -Categories -Course '课程完整名称'
```

## 前期匿名实测记录

在 Windows 项目根目录使用 [YuketangPublicProbe.java](../../tools/p0/yuketang/YuketangPublicProbe.java) 请求[雨课堂网页版](https://www.yuketang.cn/web)。受限环境首次连接失败，获准访问公开网络后匿名 GET 成功。探针不携带 Cookie，不执行脚本，不跟随重定向，不打印或保存网页。

```powershell
& 'C:\Program Files\Java\jdk-25\bin\java.exe' tools/p0/yuketang/YuketangPublicProbe.java
```

```text
HTTP=200
brand=true login=true deadline=false submission=false
```

静态 HTML 过滤脚本等标签后匹配到“雨课堂”和“登录”，没有找到“截止”“已提交”“未提交”或“已交卷”。这只反映一次匿名页面的文字，不能据此判断登录后页面的字段或学生权限。适配器收到此类登录页时，应显示需要认证，不能当成任务列表为空。

## 渠道与证据

- [雨课堂使用帮助](https://www.yuketang.cn/static/html/faq.html)说明班级可通过邀请码或二维码加入，教师可将试卷作为课后作业发布到班级。需要区分课后作业和课堂实时考试。
- [中国矿业大学（北京）发布的雨课堂指南，第 17 页](https://bkzxjx.cumtb.edu.cn/xgwj/xsjxzn.pdf#page=17)给出学生微信接收作业提醒的场景。建议将此类通知作为发现任务的补充线索。提醒中缺少精确时间时应保留未知，收到通知不能证明已提交或未提交。
- [雨课堂网页版](https://www.yuketang.cn/web)和[荷塘雨课堂网页版](https://pro.yuketang.cn/web/)分别提供入口。开发前需核对学生实际使用的入口及其可见班级。此次未确认普通学生可申请用于个人任务同步的官方只读 API 或日历订阅，不据此断言平台不提供。

## 后续验收条件

用户授权后，由用户本人通过日常使用的官方入口登录，并指定一门已加入的课程。只读查看任务列表，分别核对一项未完成任务和一项已交任务的标题、课程、截止时刻、状态和来源入口。列表缺少状态时记为未知，不点击开始、继续作答或提交按钮。

同一任务两次读取应只产生一条记录，截止时间变化应更新原提醒。单独检验凭据失效、不同班级重名任务和页面分页。只有在用户不手动打开页面时仍能自动获取有效记录，才能计入自动采集验收。
