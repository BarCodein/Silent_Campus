# D · 中国大学 MOOC 公开课交付日志

仅 DPSK D（原生 DSH） 追加。交付按批次追加如下。时间用北京时间。先写证据，再写完整 READY 行。每批写明前置包、改动和删除、复现命令、通过与未测、开发/测试/等待耗时、需 A 核对什么。禁止个人信息、原始响应或地址。

```text
时间 | 批号 | STARTED / BLOCKED / FINDING / WAITING | 进度或恢复点
时间 | 批号 | EVIDENCE | 基线、依赖、改动、测试、耗时、限制、现场 PENDING
时间 | 批号 | READY | zipSHA256=完整64位摘要 | 包路径
```

D01 最小诊断判读表（只用于脱敏计数，不输出地址、身份或正文）：

| 观察 | 判读 |
| --- | --- |
| `LOGIN_VISIBLE=1` 且阶段停在 HOME/DIRECTORY | 看到明确登录控件，才可判登录失效；无此计数不得硬判 |
| `SHELL_VISIBLE=1`、无 `LOGIN_VISIBLE`、无 `DIRECTORY` | 首页外壳已加载但“我的课程”未出现或迟到；结合 HOME/TIMEOUT，不能据此指控账号 |
| `BLOCK_SCRIPT/STYLE/DATA/OTHER/POST` | 旧 `BLOCK_*` 总数仍保留；细分只表示被政策拦下。样式单项失败不阻断，脚本和同站数据仍可阻断 |
| `LOAD_FAILED` | 允许的请求加载失败（网络失败或 HTTP 4xx/5xx），不是政策拦截 |
| `LIST_VISIBLE=1` | 已看到可见候选课程卡片列表；若其后仍失败，可区分列表可用与身份/页签错误 |
| `EMPTY_VISIBLE=1` | 公开课任务清单出现明确空态 |
| 最后 `PROFILE/LAUNCH/HOME/DIRECTORY/IDENTITY/DETAIL/RECORDS` 与 `TIMEOUT/CLOSE` | 定位最后进入的业务阶段；`CLOSE=1` 仅在关闭返回后出现，缺失时不能假定已关闭 |

2026-12-30 20:41 | D01-r1 | EVIDENCE | 基线=68451e7a39a27147f4a19b4019239d2f0e406353；前置=无；改动=MoocBrowser、MoocConnector、DirectorySmoke、MoocDirectoryTest（+145/-20，无删除）；结果=本线 42 项、契约 13 项全部通过，MoocDirectoryTest 16 项通过，Delivery 通过；新增覆盖脚本/样式/数据/其他资源子类、BLOCK_POST、LOAD_FAILED、登录/外壳/列表/空态可见信号、可选样式缺失仍能匹配、未知诊断键丢弃、回调抛异常不改变成功和失败判定；复现=& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Delivery；限制=仅断网合成回放，真实 HOME 原因与目录仍待 A 现场核验，未访问 SPOC、题面或写入；依赖=未改公共接口、POM、其他线或冻结工具；耗时=约 9 分钟（测试/构建 5 分 22 秒，等待 0）
2026-12-30 20:41 | D01-r1 | READY | zipSHA256=108BD99377E01B3AD7FDB82C4729AE66BAB836B1C11C8E0C28C5F53F8B9475FB | target-round4/D01-r1.zip

D02 增量判读（针对 A 的现场反馈；不输出地址）：

| 观察 | 判读 |
| --- | --- |
| `HOME_REDIRECT=1` | 首页最终落在已允许的规范地址变体，不是原始精确地址；仍只认既有首页白名单 |
| `REQUIRED_SCRIPT>0` | 非可选脚本被拦或加载失败；仍阻断，不放行任何新脚本 |
| `OPTIONAL_SCRIPT>0` | 仅代码内既有两条可选登录脚本被拦或加载失败；单项不阻断，仍保留阻断总数 |
| `NAVIGATION_FAILED=1` | 允许的导航请求失败或导航异常，未见策略性导航拦截时记录；与 `TIMEOUT` 分开 |

2026-12-30 20:52 | D02-r1 | EVIDENCE | 基线=68451e7a39a27147f4a19b4019239d2f0e406353；前置=D01-r1（已 ACCEPTED，离线）；改动=在 D01 基础上收紧首页地址规范化并记录 `HOME_REDIRECT`、区分必要/可选脚本、记录 `NAVIGATION_FAILED`；`SHELL_VISIBLE` 改为只在已知可见首页入口或登录控件出现时记录；保持新增负例拒绝样式受阻时同时出现的额外页签和隐藏重复卡片；结果=本线 52 项、契约 13 项全部通过，MoocDirectoryTest 26 项通过，Delivery 通过；新增覆盖第二首页入口成功、延迟“我的课程”、多期次歧义、课程页过期登录、未审核重定向、首页地址规范化、允许导航失败、可选登录脚本不阻断、样式受阻的歧义页签/重复卡片；复现=& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Delivery；限制=仅断网合成回放，A 的实站在 HOME 仍 PENDING；4 个脚本/样式受阻的根因尚未由真实环境确认，未知脚本未放行，未访问 SPOC、题面或写入；依赖=不改公共接口、POM、其他线或冻结工具，宿主需接入四项新增键（旧宿主会忽略）；耗时=约 11 分钟（测试/构建约 5 分 12 秒，等待 0）
2026-12-30 20:52 | D02-r1 | READY | zipSHA256=0F54F721E041F91F9DF4D3DE883CC698F9B615063A4C49635AF5287907285279 | target-round4/D02-r1.zip

2026-12-30 20:56 | D03-r1 | EVIDENCE | 基线=68451e7a39a27147f4a19b4019239d2f0e406353；前置=D02-r1；改动=MoocSnapshot 去掉以标题全局唯一的限制，改为由稳定 ID 或既有“标题+明确截止”证据组成稳定键；同标题不同稳定 ID 不再合并或整页拒绝，同键冲突仍拒绝；MoocConnectorTest 新增同标题独立任务回归；结果=本线 53 项、契约 13 项全部通过，MoocConnectorTest 9 项、MoocDirectoryTest 26 项全部通过，Delivery 通过；覆盖=延期与重排、未知状态、互评与提交分离、无稳定号、部分加载、重复同步、中断换实例重开；复现=& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Delivery；限制=仅合成清单与断网回放，真实数量、真实标题重复与实站恢复仍待 A；未进入题页、未读取题干、未修改旧交卷结论；依赖=无新增公共接口/POM/其他线；耗时=约 4 分钟（测试/构建 2 分 43 秒，等待 0）
2026-12-30 20:56 | D03-r1 | READY | zipSHA256=BD0D6347559CA36CD21A5D5F783823E2CA0AB7C1EB0F4765F3D71981BD74A6BB | target-round4/D03-r1.zip

D04 宿主显示约定（本线离线证据支持的边界）：

| 字段/事件 | 宿主应显示 |
| --- | --- |
| `RawItem.dueAt` 有值 | 按宿主本地时区显示确定截止时间；不要改写为页面提示文案 |
| `RawItem.dueAt` 为空 | 显示“截止未提供/未知”，不得编造日期 |
| `RawItem.Progress.DONE` | 显示已提交或明确完成证据 |
| `RawItem.Progress.OPEN` | 显示未提交/开放；与未知区分 |
| `RawItem.Progress.UNKNOWN` | 显示未知/待核实，不得写成未提交；互评与提交状态分开 |
| `InputFailure.Reason.LOGIN_REQUIRED` | 显示登录失效/需登录，停止该来源，保留已有记录与游标 |
| `InputFailure.Reason.UNAVAILABLE` | 显示来源暂时不可用或覆盖缺口（含超时后映射），不显示空清单，保留旧成功记录与游标 |
| `InputFailure.Reason.INVALID_DATA` | 显示身份、期次、列表或数据不一致，需人工核对；不得推进游标或当作无任务 |
| `InterruptedException` | 表示取消/中断；宿主停止当前操作，不伪装成成功或数据为空 |

2026-12-30 21:00 | D04-r1 | EVIDENCE | 基线=68451e7a39a27147f4a19b4019239d2f0e406353；前置=D03-r1；改动=新增公开工厂惰性打开/身份保持测试，及使用本线 `Pages` 替身的 `match → open → pull → 关闭 → 新实例续读` 完整性测试；结果=本线 55 项、契约 13 项全部通过，MoocConnectorTest 11 项、MoocDirectoryTest 26 项全部通过，Delivery 通过；既有测试覆盖授权标签不符、跨绑定游标拒绝、部分分页失败保留游标、超时后关闭、关闭后调用失败、新实例续读；复现=& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Delivery；限制=公开 `MoocConnector`/`withDiagnostics` 的完整浏览器 match/pull 未在离线测试中运行，真实入口仍由 A 现场 PENDING（D01/D02 反馈为 HOME UNAVAILABLE，未取得目录），不在本线扩到作答助手或 SPOC；依赖=无公共接口/POM/其他线改动，宿主按上表映射状态与失败；耗时=约 4 分钟（测试/构建 2 分 35 秒，等待 0）
2026-12-30 21:00 | D04-r1 | READY | zipSHA256=F282ADF77F9B98EAFAD62CDA291E467AD14E47D8F1D0D1221B5CC0A1E255741A | target-round4/D04-r1.zip

2026-12-30 21:01 | D05-r1 | FINDING | 对公开、免登录官网首页初始 HTML 做匿名静态引用核对（未使用账号、专用会话或客户端）：去重后 15 个外链脚本、3 个样式引用。按现有规则分类：8 个脚本和 1 个样式命中既有版本化静态路径；4 个脚本和 2 个样式命中既有允许主机静态规则（其中一项按文件名呈统计/追踪特征）；2 个脚本是既有可选登录辅助；1 个脚本是带动态时间版本段的 bootstrap 类路径，当前被拦截且未证实必需。没有新的“公开固定静态资源候选”可加入固定枚举，不新增白名单、域名、脚本放行或诊断键。A 现场看到的 4 个受阻样式、2 个 REQUIRED 脚本、2 个 OPTIONAL 脚本中，公开初始 HTML 最多解释 1 个未归类脚本且未出现那 4 个样式；其余可能来自运行期动态请求或不同页面变体，仍为 UNKNOWN。保持修复后的拦截行为：可选登录脚本计数但不阻断，未知/必要脚本计数并阻断。D02 已有断网样例覆盖这一失败行为；因 D05 无新增源码，不封包，也不触发 D04 已验收交付的同截止补充包。D05 FINDING 等待 A 结合单平台探针确认，不新增外网范围。
2026-12-30 21:01 | D05-r1 | WAITING | D01-r1 至 D04-r1 已交付且 A 已接受；D05 已交 FINDING，当前无待开发任务，等待 A 新任务或用户叫停。

D06 脚本来源增量（仅计数，不输出地址、参数、散列或版本片段）：

| 观察 | 判读 |
| --- | --- |
| `BOOTSTRAP_SCRIPT>0` | 既有拦截点遇到非可选脚本，符合已核验公开 bootstrap 家族的主机、路径与纯数字受限版本模式；仍按原规则拒绝 |
| `STATIC_HOST_UNMATCHED>0` | 非可选脚本位于既有静态/版本化资源主机范围，但未匹配既有允许路径；仍拒绝 |
| `OTHER_SOURCE_SCRIPT>0` | 其他来源的非可选脚本；仍拒绝 |
| 三者与 `REQUIRED_SCRIPT`、`BLOCK_SCRIPT` | 每个被拦或加载失败的非可选脚本同时进入 `REQUIRED_SCRIPT` 和三者之一；可选登录脚本仍只计 `OPTIONAL_SCRIPT`；分类不改变原拒绝决定 |

2026-12-30 21:14 | D06-r1 | EVIDENCE | 基线=68451e7a39a27147f4a19b4019239d2f0e406353；前置=D05 FINDING（A 已接受，未交包）；改动=只在既有脚本拦截/加载失败点增加 `BOOTSTRAP_SCRIPT`、`STATIC_HOST_UNMATCHED`、`OTHER_SOURCE_SCRIPT` 三个固定来源计数及目录探针白名单；不放行新脚本、不新增域名/请求、不改变拒绝结果；保留必要/可选分类与拦截总数；结果=本线 59 项、契约 13 项全部通过，MoocDirectoryTest 30 项、MoocConnectorTest 11 项全部通过，Delivery 通过；验收覆盖=纯数字动态版本正例、伪域名、参数注入、非脚本、重复拦截、分类后 UNAVAILABLE 不变；同标题同截止且稳定 ID 不同保留为两条、无稳定 ID 同标题同截止按同键拒绝；复现=& ./tools/Test-DevelopmentLane.ps1 -Lane mooc -Delivery；限制=仅断网合成回放，分类模式不证明脚本必需性也不作为放行依据；实站 HOME/目录仍 PENDING；新键在 A 决定前留本线与 DirectorySmoke，不改宿主公开契约；依赖=无 POM/公共接口/其他线改动；耗时=约 6 分钟（测试/构建约 3 分 13 秒，等待 0）
2026-12-30 21:14 | D06-r1 | READY | zipSHA256=94617ED6A7DC9A5340E04688BE55BF8370057E83EBF5A0C290ED964FFE0C05 | target-round4/D06-r1.zip
2026-12-30 21:14 | D06-r1 | WAITING | D01-r1 至 D04-r1 已验收，D05 FINDING 已验收，D06-r1 待 A 复核；当前队列无新任务，等待 A 反馈或用户叫停。
2026-12-30 21:15 | D06-r1 | READY | zipSHA256=94617ED6A7DC9A5340EAF04688BE55BF8370057E83EBF5A0C290ED964FFE0C05 | target-round4/D06-r1.zip
2026-12-30 21:15 | D06-r1 | WAITING | 原包 READY 已按文件实际 SHA-256 程序化补录，等待 A 复核；未重测、未重建。

2026-12-30 21:22 | D07-r1 | FINDING | 仅静态读取公开免登录官网首页 HTML、初始脚本/样式引用及已引用公开 JS 文本；未执行下载脚本、未启动浏览器、未访问账号或非公开页面。初始 HTML 在普通与 Chrome UA 下均有 15 个外链脚本、3 个样式引用，并含服务端输出的首页文本；公开 bootstrap/core/pt_web_index 文本含动态 createElement(script/style) 与登录组件配置（固定样式域路径前缀 cmc.stu.126.net/u/css/cms/，动态 CSS 文件名）。同一公开 bootstrap 固定路径 mc.stu.126.net/rc/bootstraps/main/bootstrap.js 在不同匿名响应中分别出现编码问号路径和字面查询串；D06 模式只覆盖前者，与实机 BOOTSTRAP_SCRIPT 未命中、STATIC_HOST_UNMATCHED 为 1 一致，说明应先对两种编码形态做固定计数，不能放行。公开首页内联代码无条件动态插入统计/推送脚本 hm.baidu.com/hm.js 与 zz.bdstatic.com/linksubmit/push.js（HTTP 旁支 push.zhanzhang.baidu.com/push.js），是 OTHER_SOURCE_SCRIPT 的候选且可能仅用于统计/收录；实机只少 1 个该计数，无法判定是哪一条。公开 360 登录/通行证脚本位于注释中，不应列为候选。A 看到的 4 个受阻样式不在初始 HTML 中；公开 app bundle 的登录组件配置指向 cmc.stu.126.net/u/css/cms/ 并在初始化中创建 style，因此登录组件 CSS 是优先候选，但无法由静态文本证明四条都属该前缀或是否必需。公开 bootstrap 还含固定前缀 mc.stu.126.net/rc/main/assets/ 下的大量动态 JS 映射，放行它必然扩大执行范围，目前无目录必需证据，继续拒绝。最小下次验证建议：只增加固定分类计数（bootstrap 字面查询变体、已知公开统计/推送族、cmc.stu.126.net/u/css/cms/ 登录样式族），均只计数、不放行；断网分别阻断并用唯一、可见的身份/期次和合法入口验证目录是否仍可用。必须保留拒绝用例：伪域名、参数注入、编码形态串扰、非脚本伪装、重复拦截、样式丢失导致隐藏页签或卡片同时可见、身份/期次缺失或重名；统计和登录样式是否必需不得由文件名猜测。源码、测试与 D06 原包保持冻结。
2026-12-30 21:22 | D07-r1 | WAITING | D07 FINDING 已追加；未改源码、未重跑测试，当前无后续任务，等待 A 反馈或用户叫停。
