# C · 雨课堂交付日志

仅 DPSK C（原生 DSH） 追加。当前尚无交付。时间用北京时间。先写证据，再写完整 READY 行。每批写明前置包、改动和删除、复现命令、通过与未测、开发/测试/等待耗时、需 A 核对什么。禁止个人信息、原始响应或地址。

```text
时间 | 批号 | STARTED / BLOCKED / FINDING / WAITING | 进度或恢复点
时间 | 批号 | EVIDENCE | 基线、依赖、改动、测试、耗时、限制、现场 PENDING
时间 | 批号 | READY | zipSHA256=完整64位摘要 | 包路径
```

2026-12-30 20:42 | C01-r1 | EVIDENCE | 基线=68451e7a39a27147f4a19b4019239d2f0e406353；前置包=无（第四轮首包）；依赖=第三轮 C7–C9 已提交实现、第四轮共享契约与冻结公共接口，未依赖 B 当前改动，无公共接口/POM/HANDOFF/工具/他线改动，A 现场复核=PENDING。改动（均在 plugins/yuketang/src，无删除）：新增内部 YuketangRequestGuard，统一执行既有 GET/HEAD/OPTIONS、官方同源及已核实入口脚本边界，不扩大请求范围；YuketangDiagnostics 增加 BLOCK_POST、BLOCK_SCRIPT、BLOCK_STYLE、BLOCK_DATA、BLOCK_OTHER、LOAD_FAILED、LOGIN_VISIBLE、SHELL_VISIBLE、LIST_VISIBLE、EMPTY_VISIBLE 固定计数；PlaywrightYuketangBrowserSession、PlaywrightPageSupport、YuketangPlaywrightPage 接入延迟登录/目录等待、方法/资源细分、允许请求加载失败、可见性与超时、关闭路径；DirectorySmoke 接入同一白名单，丢弃未知键并输出不敏感的 elapsedMs；YuketangDirectoryTest 增加 4 项并强化可见性与策略断言。复现：& ./tools/dev.ps1 test -Module plugins/yuketang -Offline（82 项通过）；& ./tools/Test-DevelopmentLane.ps1 -Lane yuketang -Delivery（ownTests=82 contractTests=13 deliveryChecks=True，机器报告 schema=2、suite=YuketangDirectoryTest、requiredSuite=11、realAccess=NOT_TESTED）。断网 Chrome 11 项走生产选择器/请求守卫：覆盖延迟登录、正确班级与同名错班、脚本/样式/数据/其他资源受阻、方法不允许与 POST 细分、允许请求加载失败、超时、回调异常和关闭资源；浏览器重复请求按实际拦截累计，BLOCK_RESOURCE 等于子类合计，允许的官方同源脚本失败只计 LOAD_FAILED=1，未点课程卡或进入课堂。耗时：2026-12-30 20:32 基线后开发与多轮自测约 10 分钟，最终交付构建约 30 秒，等待 A 0 分钟（未停等，接续 C02）。限制：DSH 未访问真实网站、真实会话或专用 profile，未运行真实模式；上轮 A 现场 DIRECTORY/UNAVAILABLE、BLOCK_METHOD 1、BLOCK_RESOURCE 19、TIMEOUT 1 的根因仍未由 DSH 证明；本包只提供可定位固定计数和离线验证，实站选择器、真实目录、日志、任务和登录状态均未由 DSH 实测。未入课、签到、出勤、答题、提交、发送消息或调用模型。A 核对：先审代码，再在授权专用 profile 上二选一运行统一入口或本线 DirectorySmoke --directory-only；profile 仅经 QUIETCAMPUS_YUKETANG_PROFILE（或系统属性）提供，命令行不传身份/URL/路径。反馈 state、lastStage、closed、elapsedMs 及固定计数即可，不发 DOM/地址/账号/标题；失败后无新证据不重复刷新。阶段判读见下表。

C01-r1 阶段判读表（仅使用固定键，不输出地址、账号、标题或页面内容）：

| 观测 | 判读 |
| --- | --- |
| DIRECTORY 后 LOGIN_VISIBLE>0 | 看到可见登录提示；等待后出现且 TIMEOUT=0 是迟到登录证据，不是实站成功证据 |
| DIRECTORY 后 SHELL_VISIBLE>0 且 LIST_VISIBLE=EMPTY_VISIBLE=0 | “我听的课”页面框架/页签可见，但未识别到可见列表或明确空态 |
| LIST_VISIBLE>0 | 至少识别到一张可见课程卡；还需账号/部署、课程、班级唯一匹配才能确认候选 |
| EMPTY_VISIBLE>0 | 识别到明确空态文案；单凭它不能证明账号或目标班无记录 |
| BLOCK_METHOD / BLOCK_POST | 方法被拒；BLOCK_POST>0 确认被拒方法为 POST，不据此推断具体只读请求 |
| BLOCK_RESOURCE 与 BLOCK_SCRIPT/STYLE/DATA/OTHER | 政策拦截；总计数等于各子类之和，细分与总数不可相加；BLOCK_DOCUMENT 只指被拒文档导航，BLOCK_SOCKET 指被关闭的 WebSocket |
| LOAD_FAILED>0 | 仅允许请求加载失败，和 BLOCK_* 政策拦截分开统计 |
| TIMEOUT>0 | 等待登录提示/目录页签或后续 Playwright 调用超时；需与当时已出现的可见性键一起看 |
| CLOSE>0 | 资源关闭；与最后业务阶段一起看，不能当作读取成功 |

A 的独立入口：在已审查的隔离构建 classpath 运行 `org.quietcampus.yuketang.DirectorySmoke --directory-only`；无参数只跑离线合成自检，不启动真实浏览器。真实模式仅 A 使用授权专用 profile 运行，不进入详情。DirectorySmoke 的 `elapsedMs` 仅辅助判读迟到，不参与宿主回调白名单，也不是成功证据。

2026-12-30 20:42 | C01-r1 | READY | zipSHA256=E8B1643E9B6ED3B26D9BCDA974286BBDCCAE67E6C4E6C69C2CA443EB3CBF036F | target-round4/C01-r1.zip

2026-12-30 20:57 | C02-r1 | EVIDENCE | 基线=68451e7a39a27147f4a19b4019239d2f0e406353；前置包=C01-r1（A 2026-12-30 20:45 离线 ACCEPTED，现场 PENDING，本版未重复访问）；依据=第四轮共享契约、A 关于区分政策拦截/HTTP 加载失败和错误页不得当作空目录的反馈、第三轮及本包 C01 实现；无公共接口/POM/HANDOFF/工具/他线改动。改动（plugins/yuketang/src）：①“我听的课”只按唯一可见 role=tab 精确名匹配，检查 aria-selected；已选中不再点击，未选中只点击一次；目录只读唯一可见、名称为“我听的课”的 role=tabpanel，卡片、空态和可见性均限定在面板内，忽略同时可见的“我的归档”旧卡片；②移除固定 300ms 和 5.5s 等待，改为等待“页签已选中 + 面板内出现卡片或明确空态”，使用 Selection/Context 剩余预算；超时记 TIMEOUT 并返回 UNAVAILABLE，无明确空态不再返回 READY 空清单；③按 P0 核实的 heading 卡片结构提取标题，最多上溯 3 层且不得进入共享列表/tabpanel，班级标签独立提取；保留有界卡片选择器回退；④“登录已失效/请重新登录/账号登录”作为可见登录证据，LOGIN_VISIBLE 仍只按可见文案记录，URL-only 不计；⑤YuketangRequestGuard 增加允许请求的 HTTP 4xx/5xx 响应计数，计入 LOAD_FAILED 且与 BLOCK_* 政策拦截分开，同一请求只计一次，不放宽任何地址/方法/WebSocket。测试：修复前断网 Chrome 复现延迟卡片为 0 张、归档面板重复为 2 张；修复后各为 1 张。新增/强化用例覆盖迟到卡片、正确账号/部署/同名错班唯一匹配、归档旧卡片隔离、重复卡片拒绝、组织标签缺失/歧义拒绝、无明确空态超时、过期登录、回调异常、关闭资源、HTTP 500 错误页（LOAD_FAILED=1、TIMEOUT=1、UNAVAILABLE，EMPTY/LIST/BLOCK 均为 0）、失败不改变宿主已构造绑定。复现：& ./tools/dev.ps1 test -Module plugins/yuketang -Offline（90 项通过）；& ./tools/Test-DevelopmentLane.ps1 -Lane yuketang -Delivery（ownTests=90、contractTests=13、deliveryChecks=True；机器报告 schema=2、suite=YuketangDirectoryTest、requiredSuite=18、realAccess=NOT_TESTED）。YuketangDirectoryTest 18 项，YuketangConnectorTest 22 项。耗时：C02 开发与多轮自测约 12 分钟，最终交付构建约 36 秒，等待 A 0 分钟（读反馈后直接接续）。限制：DSH 未访问真实网站、真实会话或专用 profile，未运行真实模式；role/aria-selected/tabpanel/heading 结构取自仓库既有 P0 公开调研记录，本包未在实站重新验证，真实候选、真实错误页和真实等待时长均 PENDING。Selection/Binding 为冻结接口且没有“期望组织”字段，因此本包只能拒绝组织标签缺失/歧义，并在同一来源会话中拒绝部署变化（已有测试），无法与任意指定组织做字面比对；如需该能力，应由 A 决定是否扩展期望部署字段，本包未擅自扩公共接口或硬编码组织白名单。未进入课堂、未签到、未出勤核对、未读取真实日志或题面、未作答/提交/发送消息、未调用模型。A 核对：用授权专用 profile 二选一运行统一入口或本线 DirectorySmoke --directory-only（不传命令行身份/URL/路径），查看 state、lastStage、closed、elapsedMs 与固定计数；若页面是 HTTP 错误页应出现 LOAD_FAILED 且不被当作 EMPTY_VISIBLE/READY 空目录；若出现组织标签歧义/过期登录/重复卡片应分别拒绝。反馈固定计数和脱敏现象即可，不发 DOM/地址/账号/标题。

2026-12-30 20:57 | C02-r1 | READY | zipSHA256=A4F5E332890F40498CDD3BB8FFE3DD178022FDA347E55AC8AFE7446E97575E4A | target-round4/C02-r1.zip

2026-12-30 21:13 | C03-r1 | EVIDENCE | 基线=68451e7a39a27147f4a19b4019239d2f0e406353；前置包=C02-r1（A 离线 ACCEPTED；现场在 DIRECTORY 为 LOGIN_REQUIRED、LOGIN_VISIBLE 1、BLOCK_SCRIPT 5、BLOCK_DATA 1、BLOCK_OTHER 13、CLOSE 1，未取得课程候选；A 要求保留组织缺失/歧义拒绝、不调整公共契约、不扩大请求范围）。本包收到 C05 新增任务，先收束本包，随后优先处理 C05。改动（plugins/yuketang/src，无删除）：①目录卡标题/班级修复混合结构：heading 卡片全部必须可解析，旧选择器只补无 heading 的卡片，避免“标题/班级跨卡混配”和“heading 与旧选择器混用漏掉重名”；新增混合重复用例；②日志入口按 P0 核实结构：唯一可见 radiogroup 中仅接受选中的“课堂”筛选，等待选中后读取最后一个可见 tabpanel；不再用整页“课堂”文字计数决定入口；③日志行支持课堂面板内二级 heading，按面板 ariaSnapshot 的日期（含继承）/时间/标题生成稳定上下文键，面板内缺少日期或时间时失败关闭；无 heading 时保留有界 CSS 行选择器；④课堂面板显示“正在加载/加载中/加载失败/网络错误/请重试”时禁止用同面板“没有更多”结束读取；⑤滚动等待由 250ms 提升为默认 1500ms（会话按剩余预算取 100–1500ms），heading 模式滚动最后一个二级 heading；⑥点击课程标题后等待学习日志或新标签，若打开新标签则切换并重建页面读取；学习日志与课堂筛选均改为条件等待；学习日志主标题按唯一 H1 的可见文本核对绑定课程/班级；⑦保持 GET/HEAD/OPTIONS、官方同源和原有阻断策略不变，不新增请求范围。修复前断网复现：滚动后 1200ms 迟到记录在旧 250ms 等待下得到 PENDING 而非 READY；错误页“加载失败，请重试 + 没有更多了”在旧逻辑下得到 READY 空清单而非拒绝。修复后均通过。新增/强化测试覆盖同日同标题不同时间 heading 键、继承日期、重排、分页重叠、迟到记录、错误/加载面板、错误筛选未选中、缺失日期时间失败关闭、新标签切换辅助、H1 身份、混合卡片重复拒绝、逐页预期键/修订/游标、失败后续读完整 31 行、重开无重复。复现：& ./tools/dev.ps1 test -Module plugins/yuketang -Offline（98 项通过）；& ./tools/Test-DevelopmentLane.ps1 -Lane yuketang -Delivery（ownTests=98、contractTests=13、deliveryChecks=True；机器报告 schema=2、suite=YuketangDirectoryTest、requiredSuite=23、realAccess=NOT_TESTED）。YuketangDirectoryTest 23 项、YuketangConnectorTest 25 项。耗时：C02 交付后 C03 开发与多轮失败复现/自测约 16 分钟，最终交付构建约 48 秒，等待 A 0 分钟。限制：DSH 未访问真实网站、真实会话或专用 profile；日志 radiogroup/最后 tabpanel/二级 heading/新标签/H1 结构取自仓库既有 P0 公开调研记录，未在实站重新验证；真实日志滚动耗时、新标签切换、结束文案位置和登录恢复仍待 A 现场核对。真实页面没有稳定 data-revision 时，heading 日志行的修订保持默认 1，状态文本不作为修订；日期/时间/标题作为稳定键，以免把状态文本当成功或新建记录。未进入课堂、未签到、未出勤核对、未读取真实题面、未作答/提交/发送消息、未调用模型。A 核对：目录恢复后先读取课堂筛选的选中状态/最后面板与页面 H1，再查日志首屏和滚动加载；若出现 LOGIN_REQUIRED，按 C05 区分瞬时提示与稳定失效，不据第一帧要求重新登录；反馈固定枚举/计数与脱敏现象即可，不发 DOM/地址/账号/标题。

2026-12-30 21:13 | C03-r1 | READY | zipSHA256=CBDCF5AEB425F361527C95DF5FB21CB77CA48CFFDAEF6BF6775F9384C01817D8 | target-round4/C03-r1.zip

2026-12-30 21:26 | C03-r2 | EVIDENCE | 基线=68451e7a39a27147f4a19b4019239d2f0e406353；覆盖 C03-r1 的 CHANGES（A 2026-12-30 21:14；98+13 离线通过但暂缓合入）：①删除 `logHeading.contains(binding.course()/group())` 回填，改为 `YuketangLiveParser.exactLogHeading` 只接受 H1 的独立可见行与绑定课程/班级逐项完全相等；前后缀（如“物理/物理进阶”“1 班/11 班”）、重复行、多个候选和混合超级串均 INVALID，不退回猜测；②筛选“课堂”后重新读取可见账号/部署、H1 行和面板关联，再执行 `logHeader`；筛选前的身份/标题不再直接回填；③日志面板不再取任意最后 tabpanel：必须是唯一可见且可访问名称为“课堂”的面板，或唯一可见且无 aria-label/aria-labelledby 的无标签面板；其他标签或无法明确关联时拒绝；④补前后缀、混合冲突、筛选后换课、错标签/多面板负例。本包同时带入尚未单独封包的 C05 登录过渡实现（TASKS C05 已加入，因 C03-r1 CHANGES 优先，先与 C03-r2 同快照封存）：在 Selection/Context 剩余时限内等待瞬时登录提示消失；持续可见登录、目录与登录冲突、登录持续且出现受阻数据（同站或其他来源）分别输出固定计数；目录完成才继续，歧义/冲突/数据受阻用 UNAVAILABLE，显式“登录已失效/请重新登录”即使有受阻数据仍保留 LOGIN_REQUIRED；新增 `LOGIN_TRANSIENT`、`LOGIN_PERSISTENT`、`LOGIN_CONFLICT`、`LOGIN_DATA_BLOCKED`、`BLOCK_DATA_SAME_SITE/OTHER_SOURCE`、`BLOCK_DATA_GET/POST/OTHER_METHOD`，仅单平台探针使用，宿主可忽略未知键；DirectorySmoke 增加固定字段 `login=`、`blockedData=`、`blockedMethods=`，不输出地址/身份/动态内容。保持 GET/HEAD/OPTIONS、官方同源、原阻断与外部动作限制，不新增请求范围、不放行未知请求、无额外实站访问。测试：& ./tools/dev.ps1 test -Module plugins/yuketang -Offline 102 项通过；& ./tools/Test-DevelopmentLane.ps1 -Lane yuketang -Delivery（ownTests=102、contractTests=13、deliveryChecks=True；机器报告 schema=2、suite=YuketangDirectoryTest、requiredSuite=26、realAccess=NOT_TESTED）。YuketangDirectoryTest 26 项、YuketangConnectorTest 26 项；新增精确 H1/前后缀冲突、错面板、C05 四类等待结果、旧/持续/过期登录、受阻数据来源与方法、探针摘要枚举用例。耗时：C03-r1 反馈后约 13 分钟，最终交付构建约 53 秒，等待 A 0 分钟。限制：DSH 未访问真实网站、真实会话或专用 profile；C03 修复和 C05 登录分类均只在断网合成 Chrome 验证，实站 H1/tabpanel 关联、登录过渡实际时长、受阻数据是否导致登录失败仍 PENDING；C05 新计数未改共享契约，统一宿主可能丢弃，A 需使用本线 DirectorySmoke 查看；C03-r2 同时包含 C05，若 A 要求 C05 单独批号或需要拆分，请按包内源码裁决，本包未单独发布 C05-r1。未进入课堂、未签到、未出勤核对、未读取真实题面、未作答/提交/发送消息、未调用模型。A 核对：C03 用目录已恢复后的日志页，确认“课堂”筛选、明确关联面板和精确课程/班级行，错面板/前后缀/重复必须拒绝；C05 用同一授权专用 profile 运行无参目录自检之外的 `--directory-only`，应看到 `login=TRANSIENT`（若自动登录成功）、`PERSISTENT`（提示持续且无受阻数据）、`DATA_BLOCKED`（提示持续且出现受阻数据）、`CONFLICT`（目录与登录同时可见）之一，不再在第一帧立即要求重新登录；受阻数据字段只报 FIXED 枚举与计数，不发内容。

2026-12-30 21:26 | C03-r2 | READY | zipSHA256=59628ACA9641F32B8E00462A0077A77AD65CF058B2A01CBF3CD2122DA1EB4115 | target-round4/C03-r2.zip

2026-12-30 21:32 | C04-r1 | EVIDENCE | 基线=68451e7a39a27147f4a19b4019239d2f0e406353；前置包=C03-r2（A 2026-12-30 21:27 离线 ACCEPTED，覆盖 C03-r1 与 C05；现场 DIRECTORY 为 UNAVAILABLE/DATA_BLOCKED，同站 GET 1、POST 1 被拒，LOGIN_VISIBLE 1，CLOSE 1，未放行请求）。本包改动（plugins/yuketang/src，无删除）：①删除缺稳定标识时的内容哈希 fallback：开课提示没有稳定 `noticeKey` 时不再生成 ANNOUNCEMENT，只记录 `CONNECTOR_OPEN_NOTICE/UNKNOWN`；②统一 `activeOpenNotice`：只把可见的正在上课/上课中/进入课堂/开始上课/直播/上课类文案作为被动开课提示，明确排除“已结束/已下课/课程结束/直播结束/签到结束/已停止”及出勤类“签到”；卡片页和解析器共用同一规则；③按 A 的 C03-r2 建议，进入“课堂”筛选前和筛选后各读取一次可见账号/部署与 H1 完整课程/班级行，分别执行精确身份与课程核对；④保留只读卡片、绝不点击进入课堂/签到/题目；有开课提示且无独立日志入口时只返回公告、不打开日志、不推进游标。测试：& ./tools/dev.ps1 test -Module plugins/yuketang -Offline 104 项通过；& ./tools/Test-DevelopmentLane.ps1 -Lane yuketang -Delivery（ownTests=104、contractTests=13、deliveryChecks=True；机器报告 schema=2、suite=YuketangDirectoryTest、requiredSuite=27、realAccess=NOT_TESTED）。YuketangDirectoryTest 27 项、YuketangConnectorTest 27 项；新增/强化：两个不同稳定键合成课次分别提示、重复与旧课重现只命中宿主 ItemKey+revision、取消与结束不新增、缺稳定标识不发公告且留 UNKNOWN、结束与已签到文案不作为开课提示、零卡片点击、无独立日志入口时日志未知且不打开、无 QUIZ/ASSIGNMENT 伪造。耗时：C03-r2 交付后 C04 开发与自测约 5 分钟，最终交付构建约 56 秒，等待 A 0 分钟。限制：DSH 未访问真实网站、真实会话或专用 profile；C04 未在实站验证（A 最近现场为目录登录/数据受阻，没有课程候选），真实卡片开课文案/稳定键形态与当前教室是否处于上课状态仍 PENDING；未入课、未签到、未出勤核对、未读取真实题面、未作答/提交/发送消息、未调用模型。A 核对：目录恢复后用同一专用 profile 读取一次；若卡片有稳定 `data-lesson-id`/`data-notice-id`/`data-id` 且开课文案可见，应分别得到开课公告；宿主按 ItemKey+revision 去重，重复、取消、结束、缺稳定键和旧课重现都不应新增提醒；日志、开课、入课、出勤、随堂小测分开记录，后三项不执行。以下为不跨模块的合成样本与复现步骤。

C04-r1 主程序识别用合成样本（全部为合成数据，未访问真实平台）：

```text
输入卡片：
deployment=campus, account=sample, course=光学 基础, group=光电 1 班
课次 1: noticeKey=notice-101, revision=2, openNotice=正在上课
课次 2: noticeKey=notice-102, revision=2, openNotice=正在上课
取消: openNotice 消失；结束: openNotice 变为“已结束”
缺少稳定键: openNotice=正在上课 但没有 noticeKey

预期 RawItem：
kind=ANNOUNCEMENT
title=光学 基础 · 开课提示
body=课程列表显示开课提示；未进入课堂，未验证本人入课、出勤或随堂题内容。
revision=2
key=ItemKey(source, announcementLocalId(deployment, account, course, group, noticeKey))
```

课次 1/2 产生两个不同 ItemKey，各一条；同一课次重复读取、旧课次重现仍是同键同 revision，宿主不得新增提醒；取消/结束不产生公告；缺少稳定键不产生公告，只记录开课证据 UNKNOWN。主程序只按 `RawItem.Kind.ANNOUNCEMENT` 和 `ItemKey/revision` 识别与去重，不能把公告当作入课、出勤或随堂小测，也不能据此生成 QUIZ/ASSIGNMENT。

复现：在项目根目录运行 `& ./tools/dev.ps1 test -Module plugins/yuketang -Offline`；重点用例为 `twoDistinctOpenNoticesPromptOnceAndOldNoticeDoesNotCreateANewHostItem`、`cancelledNoticeProducesNoNewAnnouncementAndRestartKeepsTheSameKey`、`endedNoticeIsIgnoredAndMissingStableNoticeKeyIsNotPromoted`、`openNoticeBecomesOnlyAnnouncementAndNeverProvesAttendance`、`liveCardNeverNavigatesToLogsOrAdvancesTheirCursor`；使用 Report 中 C04 包内源码即可，无需其他模块文件。

2026-12-30 21:32 | C04-r1 | READY | zipSHA256=A8A3C3AC1D1CD7F6F07000FD2DED79DFBB064B6BC34041E0B93CDB120BB5FE44 | target-round4/C04-r1.zip

2026-12-30 21:32 | C04-r1 | WAITING | 本轮 C01–C05 队列已清空：C01-r1、C02-r1、C03-r2（含 C05）已 ACCEPTED，C04-r1 已交付待 A 验收；无更多独立任务，停止本次运行，不轮询。

2026-12-30 21:38 | C04-r2 | EVIDENCE | 基线=68451e7a39a27147f4a19b4019239d2f0e406353；覆盖 C04-r1 的 CHANGES（A 2026-12-30 21:32:48，104+13 离线通过后要求同一修订包）：①`activeOpenNotice` 先判明确否定/结束/回放/预告，再判活动词；“直播已取消”“直播回放”“未开始上课”“直播预告”“已结束”“已签到”均不再生成信号；②活动词收窄为“正在上课/正在直播/正在授课/上课中/直播中/课程进行中/课堂进行中/进入课堂/加入课堂/开始上课/进入直播”，不使用单独的“上课/直播/签到”；③heading 与旧选择器两种卡片提取都先从提示候选中排除标题与班级行，标题中正常出现“直播/上课”不单独生成信号；④两种提取均不再使用只代表课程的 `data-id` 作为课次/公告键，只接受 `data-lesson-id` 或 `data-notice-id`；缺键时卡片仍保留可见开课风险提示，但会话以风险状态返回空公告、不打开日志、不点活跃卡、不推进游标，并保留 `CONNECTOR_OPEN_NOTICE/UNKNOWN` 与 `CONNECTOR_CLASSROOM_LOG/UNKNOWN` 证据；⑤保留取消/结束/缺稳定键/旧课重现/两不同合成课次原用例，并新增“直播已取消”文本取消的会话级用例和可见标题/属性负例。无新增权限、无请求范围变化、未跨模块写文件。验证：& ./tools/dev.ps1 test -Module plugins/yuketang -Offline 106 项通过；& ./tools/Test-DevelopmentLane.ps1 -Lane yuketang -Delivery（ownTests=106、contractTests=13、deliveryChecks=True；机器报告 schema=2、suite=YuketangDirectoryTest、requiredSuite=29、realAccess=NOT_TESTED）。YuketangDirectoryTest 29 项、YuketangConnectorTest 27 项。耗时：收到 C04-r1 CHANGES 后约 6 分钟，最终交付构建约 64 秒，等待 A 0 分钟。限制：DSH 未访问真实网站、真实会话或专用 profile；C04 实站开课提示仍 PENDING（A 最近现场目录层仍为 DATA_BLOCKED，未取得课程候选）；没有入课、签到、出勤核对、题面读取、作答、提交、发送消息或模型调用。A 核对：用可见卡片验证“直播已取消/直播回放/未开始上课/直播预告”不提示，标题正常含“上课/直播”不提示；仅有课程 `data-id` 的卡片不得产生公告或打开活跃卡，带 `data-lesson-id`/`data-notice-id` 的既有合成例仍各提示一次并由宿主按 ItemKey+revision 去重；随后停止验收或反馈，无需转发本报告。

2026-12-30 21:38 | C04-r2 | READY | zipSHA256=8659C63C996BD7568AE5549E24A80BFDFC3E938E3A9B5077C544CEFFF4FF669C | target-round4/C04-r2.zip
