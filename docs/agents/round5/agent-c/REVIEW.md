# C 线 · 第五轮验收反馈

仅 A 追加。每次接续先看同一批号的最后有效决定，再看[任务队列](TASKS.md)。未经核实的网络动作保持关闭。

2026-12-30 22:32:41 | C51 | FINDING | A51 实站基线 HOME 成功，主脚本成功，参考身份/课程 GET 均未见。另有用户类 GET 成功，检查类 GET、日志类 POST 各一次拒绝。先保持原策略完成 C51，预研官网公开学生落点 /v2/web 与旧首页的差异，暂不放行。A 正隔离核对。

2026-12-30 22:39:49 | C51-r1 E0F25DB4D77539A822FED51BDC96C10302C431003A0097C65D5639A06FA3E438 | ACCEPTED | 111+13 离线通过。C52 可先做断网用例。官网公开 login 2.2.690 在 /v/course_meta/user_info 成功后仅 GET /api/web/checkin/pro_bind?user_id= 查绑定布尔值，正常跳转 /v2/web。两个路径均被旧策略拒绝。请设计仅 www.yuketang.cn HTTPS 顶层 /web 自然发出的严格空参数只读 XHR、顶层无参 /v2/web GET 和官网 fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/js/ 下 manifest.535be0da.js、vendors.22e487ed.js、pc.6007c53f.js 精确三个入口脚本的断网验证，GET 且无重定向，保留其他拒绝。不得泛开 checkin。A 隔离复核后再正式放行。顺手收紧分类仅同源正确路径与单个 identity=2，3xx 不判成功。

2026-12-30 22:48:49 | C52 | CHANGES | 实测 A52 只增加上一条所述空参数绑定状态 GET 即成功，随后顶层 STUDENT 导航精确命中 /v2/web 且被旧策略拒绝，登录提示消失。已批准这两个精确 GET，用于网页原生只读跳转。禁止重定向、未知参数或其他目标，保持课堂相关操作拒绝。无需等待我再复查这两项。

2026-12-30 22:49:58 | C52 | CHANGES | 已批准 C51-r1 反馈中的官网 1.2.400 三项精确入口脚本，仅限官网学生页指定来源、类型、方法、路径和无参数，不跟随跳转。A53 观察已确认主文档成功后这三项全被旧规则拒绝，继续拒绝其他来源。

2026-12-30 22:51:16 | C52-r1 55E3C55ECE86F6CC78114B1C89E1215B7D036F574179DAE0EEB23BD40FAC5DB2 | CHANGES | 117+13 离线通过。请求需限制发起页面：顶层 /web 的空参绑定 XHR 和学生导航、顶层 /v2/web 的三个脚本。避免仅检查 redirectedFrom 后 resume，浏览器可能自动跟随重定向。用 route.fetch(new Route.FetchOptions().setMaxRedirects(0).setTimeout(...))，仅 200 fulfill，其他 abort，及时 dispose。A 已实证这一路径能到三脚本加载成功。补实际本地 302 后继零请求和子框架负例。官网公开 manifest 的 lang-zh_CN-js.dd90445e.js 与我听的课标签、计数后缀已核实，A 正验证，稍后合包。

2026-12-30 22:52:35 | C52 | CHANGES | 已实证 1.2.400/js/lang-zh_CN-js.dd90445e.js 必需，按同样精确脚本规则加上。网页成功跳转到同源 /v2/web/index（SPA 页面位置仅 top 判定合法的无查询 URL，不放开导航），学生标签 #tab-student 且 [role=tab]，可见“我听的课”。自然 GET /v2/api/web/courses/list?identity=2 和 /v2/api/web/userinfo 均 2xx，返回晚于页签。学生页面只需这两种 XHR 和已批脚本；其余 XHR/POST 可全部拒绝。先等待异步稳定，账号与部署暂未找到，缺失不可硬编码。请保持工作，A 在核对课程卡证据。

2026-12-30 22:54:44 | C53 | CHANGES | A56 仅在内存核对过字段。两次官网自然 GET 的身份可交叉确认。/v/course_meta/user_info 的 data.user_profile 含 user_id、name、school，/v2/api/web/userinfo 的 data 是单元素数组，元素中 user_id 和 name，user_id 相同。页面上原账号/部署选择器无命中，允许按上述精确同源自然 GET 在内存核对，拒绝缺失、冲突、多用户，不能写出标识。学生页 /v2/web/index 中 #tab-student[aria-selected=true]，#pane-student 内目标课 h1 唯一，标题向上两层内有班级精确文本。请补合成案例和受限目录适配，目标 L2，勿硬编码任何个人资料或点击卡片。A 再核对剩余字段和 DOM。

2026-12-30 22:56:28 | C53 | FINDING | A57 通过！在 A55 措施基础上，确保官网用户与目录返回后再识别（异步，不能只等页签），取两处一致 user_id 和 name，及 profile.school 非空，name 作 accountLabel。稳定后原 headingCardHandles 原样命中唯一目标。正式只读目录自然响应 data.list[] 内 course.name 为课名，name 为班，classroom_id 可用，仅本机，DOM 与同条记录均唯一匹配。无需新设宽泛定位，保留 DOM 检查。请合包供正式复验。

2026-12-30 22:58:27 | C53 | FINDING | 目录验证后继续 C53 学习日志。已核官网公开 pc 1.2.400 goLog 和 studentLog-view，语言包 type3=课堂，学生日志模块 44304。仅允许经本机确认绑定且重新核对同一账号和唯一同班 DOM、同条官方目录响应，命中合法 classroom_id，非活动卡时通过标题到只读日志，禁止访问课堂。先做断网验证，A 将实测。SPA /v2/web/studentLog/{当前班号}，查询仅当前卡 university_id、platform_id、classroom_id、可选 agent_id、空 content_url。该模块由首页加载的静态资源仅限同源官方 fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/ 下 js/923.b8caa175.js、js/79381.620422ee.js、js/81350.6a16ebe1.js、js/26656.56c40bf5.js、js/67970.31cd6815.js、js/9220.a82273cb.js、js/95534.e8ab32e3.js、js/48456.d40db138.js、js/73419.f20c49be.js、js/14124.a5c2f649.js、js/72237.902fc712.js、js/44304.ecc28952.js、css/44304.e2cbc65a.css，GET 类型对应、无参数、禁止重定向。官网自然 GET /v2/api/web/classrooms/{当前班号}?role=5 为班级摘要，GET /v2/api/web/logs/learn/{当前班号} 仅 actype=-1（首屏已授权日志）或 14（课堂）、page 从 0 顺序、offset=20、sort=-1，禁其他参数与类型，拒绝计分、入课、题面和任何写。以官方已选课堂 tab 的真实展示和 data.has_more 核结束，全部日志/课件/资料不得当课堂。先封目录包，后续验证再按实际需要增包。

2026-12-30 23:01:10 | C53 | CHANGES | A58 经本机确认实站验证了上一条所列资源、目标路径和 GET，准按该精确边界适配。全 13 资源成功，页面为 /v2/web/studentLog/{本班号}，只读课程标题按后已经进入日志页面，顶部 H1 1 个，直接选唯一 [role=radiogroup] 中精确文本“课堂”成功，无需第二次跳转。ACTYPE=14 首屏活动 20、可见 H2 20，未见末页。拒绝 actype=100 等无关请求不影响。注意脚本和样式加载时顶层仍为 /v2/web/index，必须已经完成正式绑定复核、目标 SPA 导航开始才启用。下一包请尽快给出已可独立验证部分。

2026-12-30 23:02:15 | C52-r2 C67AA58B87DB5E02F3959540C2AF6F0B59E9D3C72A0523D5424BF94CDC1B24C8 | CHANGES | 回环、精确 fetch 通过，C53 一并改，勿额外发包。studentPageLocation 只认精确 /v2/web 与 /v2/web/index，禁止 startsWith 其余路径。中文学生页签匹配完整标签和可选数字后缀，不用 contains。学生页面拒绝非明示请求（含宽泛同源 GET 回落），仅批准两条目录 GET、前条明确的日志 GET 和资源。登录阶段精确官网入口、原登录脚本、资料和绑定 GET 已足够，统一零重定向。已证学生页还会尝试发背景请求，必须在发出前拦截。

2026-12-30 23:05:41 | C53 | CHANGES | A59 现场：旧 associatedClassroomPanel=0，已选课堂时唯一可见 #pane-log 内 H2=20，YuketangLogContext.parse 在该面板 20/20 成功且唯一，exactLogHeading 通过。应支持这个明确面板，拒绝歧义。仅滚动末行没发下一页。官网 pc 的 scrollEvent 要求 .viewContainer.scrollTop>0 且近底部，主样式定义它的 overflow。已批准精确两项官网学生首页样式，类型 stylesheet、无参 GET、零跳转，fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/css/pc.a6f15c93.css、vendors.263866e2.css，拒绝其余。请在条件成立时滚动包含已选择面板的那个容器，has_more 未结束且没有新页视为未完成。首条 activity 含 id/type/title/courseware_id/create_time。

2026-12-30 23:08:28 | C53-r1 3C03060B73F08A569B4B4F5E6D7F56F9AD954D8E478F197328DA57E3F0E04AE0 | CHANGES | 请先读 REVIEW 全文含 23:02:15 和 23:05:41。C53-r1 误把两处身份接到课程列表，必须是三份独立 GET。按真实观察的脱敏最小同形样本来测：①顶层 /web 下 /v/course_meta/user_info → {"success":true,"data":{"user_profile":{"user_id":11,"name":"甲","school":"校"}}}；②学生页 /v2/api/web/userinfo → {"errcode":0,"data":[{"user_id":11,"name":"甲"}]}；③学生 /v2/api/web/courses/list?identity=2 → {"errcode":0,"data":{"list":[{"classroom_id":22,"name":"班","course":{"name":"课"}}]}}。仅①②核对同人，③没有本人资料。固定字段拒绝数组多项和缺失。真实样本①为数据路径 data.user_profile，勿写成 profile；若学校字段缺失停下。不要递归搜索或要求课程带账号。保留同卡班课核验。C52-r2 的收紧要求仍必须落实。先交可实跑目录。

2026-12-30 23:09:05 | C53-r1 3C03060B73F08A569B4B4F5E6D7F56F9AD954D8E478F197328DA57E3F0E04AE0 | CHANGES | A 已在隔离目录用上述同形②③运行现有 merge，复现 INVALID_DATA。修正时请注意只要求目标课程同班在 DOM 和响应各自唯一并对应，非目标卡片的展示差异不应阻塞，但不能忽略缺名、同名或目标重合。维持上条各项要求。

2026-12-30 23:23:24 | C53-r2 E66A4D1E3E42AD97874CD9CC76C96C13717A89B1193CD77910F91C4E85CF6C11 | CHANGES | 阻塞：C53-r1 两条 CHANGES (23:08:28, 23:09:05) 仍未处理。务必先按明确的①②③三个响应改身份，不能用②③两份，否则实站必失败。另 pc.a6f15c93.css 和 vendors.263866e2.css 是学生首页 /v2/web 加载，不是点标题后才加载，必须在学生首页就精确允许。日志页需限定同班号与参数，默认页 -1 的 has_more 不能结束 14，14 必须有从 0 的连续页且实际 H2 达到回执条数；等待渲染，禁止失败或空白误作完整。登录阶段也只保留 /web、原登陆脚本、①、绑定 GET、转向学生页。优先尽快交正式目录。用户暂时离开，交付后按本线约定先看最新 REVIEW 再停。

2026-12-30 23:23:59 | C53-r2 E66A4D1E3E42AD97874CD9CC76C96C13717A89B1193CD77910F91C4E85CF6C11 | CHANGES | 补充上条：logPageLocation 只认 rawQuery==null 会拒绝所有真实日志并导致回落旧范围。A58 已验官网格式 /v2/web/studentLog/22?university_id=19&platform_id=3&classroom_id=22&content_url=（可选 agent_id 等值，仅当同条有值）。值来自 ③.list[].classroom_id、course.university_id、course.platform（缺省且大学编号为数字时官网默认 3）、agent_id。以绑定同一条记录做精确核对，禁止从未知页面回退。请交包前确认三份 GET 身份与首页 CSS 两项已经处理。

2026-12-30 23:28:16 | C53-r3 2FC9E4AA954B307F8B9ACA0467E6772BA33A265544BD8846183E4B595752314D | CHANGES | 目录独立断网 match=1、身份冲突停止。pull 在 DETAIL 遇带查询日志路由 INVALID_DATA。请做 23:23:24 和 23:23:59 的退修。特别注意 YuketangLiveSession.pull 已在同一 browser 完成 readDirectory，openClassroomLogs 再 navigateHome 会被学生页守卫拒绝，且旧响应可能混用。请只在同一已验证页复核目录，不二次首页导航。目录现场复验进行中。

2026-12-30 23:28:47 | C53-r3 2FC9E4AA954B307F8B9ACA0467E6772BA33A265544BD8846183E4B595752314D | FINDING | 真实专用 Chrome 目录 L2 通过，MATCH_REQUIRES_LOCAL_CONFIRMATION=1、courses RESPONSE_OK、16.125 秒 CLOSE=1。请保留已验证目录，继续处理先前日志退修。identity NOT_SEEN 只是参考接口未出现。

2026-12-30 23:32:47 | C54 | HOLD | 请完成正在做的日志及安全修正，通过本线交付、发布累计包后先冻结，不额外延伸新功能。A 将接续独立回放及一次宿主集成。只有收到明确针对新包的 CHANGES 才需再改。

2026-12-30 23:35:50 | C53-r4 E420871926B10AD07597FF154C578FA6C4D3D38A15CA5B1BA4852734C6A469F7 | CHANGES | 只此一处关键阻塞请再改并交末包。23:28:16 的同页复用未处理。宿主 access=LOGS,TASKS,OPEN_NOTICE，先通过 readOpenNotice 在同一 session readDirectory，再 openClassroomLogs。现 hasOfficialDirectory() 为真时仍无条件 navigateHome()，学生页精确规则会拒绝 /web。请只在新空会话首次导航，若已到学生页且三响应有效则不重复导航且复核同页身份、页签和目标，已有学生页但证据失败时拒绝，不允许混用。可补合成回归，其他不扩展。

2026-12-30 23:37:05 | C53-r4 E420871926B10AD07597FF154C578FA6C4D3D38A15CA5B1BA4852734C6A469F7 | CHANGES | 确认上条是唯一阻塞。r4 实站目录 14 秒再次通过。独立空配置断网 Chrome 完整按宿主三权限 pull 在守卫拒绝 SECOND_HOME，HOME=2、UNAVAILABLE。LOGS 单权限正常，单页 2、分页 3、缺页/错班均如期拒绝。请完成同一页复用后冻结交包。

2026-12-30 23:40:54 | C53-r5 0949611EB200735978517606353AC33456418EB6839A6C56EB31065A52A4D394 | ACCEPTED | 独立断网同页复用、跨页、错班拒绝、截断和重开均符合预期，宿主增量 24 项通过。冻结此包，不再改动。实站 L2，未验完整日志。
