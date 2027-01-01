# 第二十一轮 · 接口与交接

## 工作区和串并行关系

各线开工、每批验证及交付前核 [STATE 和两仓 HEAD](README.md)。A 在主对话维护登记和验收。B 复用原对话，C、D、E 各自用用户启动的 DSH。各自写入新目录 target-round21/X/run-NNN/ 及 docs/agents/round21/agent-x/REPORT.md。A 另管本轮总入口、总报告、阶段索引。先在隔离目录联调，使用本地已审依赖及独立缓存，不改公共签名、主程序源码、POM、个人库、上游仓、旧轮产物或其他线文件。不得派生代理。上游源按固定提交导出所需文件，保留许可。只读复用已有库，不递归扫描账号配置、历史会话或旧实验数据。

B、D 优先交可调用版本，E 先交评分约定，C 独立推进。A 在本人在场、所需组件就绪且经过最小范围检查后再开窗，避免现场等编译。现场只由 A 操作，B–E 无浏览器会话、实站、模型、联网、个人材料权限。A 可以发送匿名计数和结构差异，不能发送真实 DOM、题文、图片、成绩、页面地址、登录信息。只有 A 加载已审核的冻结副本，核实 SHA-256，拒绝带外部动作的脚本。交付方不在对方目录修改。先交先验，接口稳定后继续独立队列，不反复轮询。

## 冻结接口 v1

| 线 | 首交与调用方式 | 最小约定 |
|---|---|---|
| B | receipt.js，单个无依赖的同步函数表达式，供 A 对已限定的第四周详情根元素执行，签名 (root, expected) => result | expected 在内存提供 minute、attempt、score、maxScore、used、limit。时间按北京时间 YYYY-MM-DD HH:mm，数值按十进制等值比较。result 仅 stage、rows、matches、countOk、scoreOk、timeOk、sameRow、ambiguous。阶段限定 MISSING / PARTIAL / CONFLICT / UNIQUE。无文本、定位串或原始值 |
| C | reuse.md、capabilities.csv 和独立离线入口 | CSV 列 stage,export,realCall,stubBoundary,decision,evidence,limit。decision 为 REUSE / ADAPT / KEEP_LOCAL / UNSUPPORTED。只用虚构数据，不把传输替身当平台能力 |
| D | capture.mjs，Node ESM 导出 async capture(question, index)，question 为已限定的单一题块 Playwright Locator，index 为 0–9 | 返回 {index, prompt, choices, png, visible, flags}。prompt 为有序 Part[]，choices 为按 A–D 的 Part[][]，Part 仅 {text} 或 {png:Uint8Array}。顶层 png 为整题 PNG 字节，visible 为不含答案的可见文字串，flags 仅枚举。不能安全隔离则抛固定错误类别，禁止输出页面内容 |
| E | evaluate.mjs，Node ESM 导出 evaluate(rows)，另交本地静态报告生成器 | 按[样本约定](FIXTURE.md)消费匿名行，返回 {groups,pairs,comparable}。每组包含 total、valid、unknown、invalid、comparable、correct、accuracy，accuracy 为 0–1 或 null。报告生成器只读匿名统计和差异类别 |
| A | 独立调试入口、操作说明、冻结输入表、agent-a/REPORT.md | 在同一受控会话中调 B 与 D。宿主独立验证本人、来源和任务。题图、文字、参考答案及模型返回只在 A 内存。A 在本地转换为 E 的匿名结构，发布无题面的结果页。不得向其他线交付含个人数据的参数或结果 |

B 和 D 不导航、不点击、不发请求、不取浏览器存储。D 可在独立断网副本渲染。A 保留同窗原页，以本地方式重读和验证，必要时只替换已审核的解析函数。现场调试不提供开放监听端口、任意命令输入或自动重连。A 的三种模型输入沿用同一题序和选项映射，先核实请求不夹带历史结果。

## 交付

每线在 REPORT.md 标明 STARTED、首版文件和摘要、阻塞或退修、最终 PASS / PARTIAL / BLOCKED 及 STOPPED。写清真实调用和替身边界、输入版本、复现方法、耗时、测试级别、未验项、释放情况。报告和日志只含计数、固定阶段与必要的非敏感版本，不含真实题文、图片、答案、成绩或标识。保留首次失败原因。测试按影响增量执行，复用已有结果，达到目的即停。
