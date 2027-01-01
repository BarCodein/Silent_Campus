# Astra B · 双入口与回执审查

STARTED · 2027-01-01 17:21:11 北京时间。QuietCampus 724f8951660f157541f6ceb29a8031965b17aba3，Study Pilot 3b1d08c8edf0e51658f45ec15ca0fe113db3c31d。本线 8 项 SHA-256 与基线一致，上游已跟踪文件无差异。离线审查原版安装后首次访问是否能限于双入口，核对第四周历史状态能否关联单次提交。产物位于 target-round20/B/run-001。

首交 · 17:23:54 北京时间。target-round20/B/run-001/scope.md，SHA-256 C4B58A3299ADBB49316B4F60F7EB4E18CD67F3503EA64B33976C02E4D01E7F17。空配置启动未见自动扫课或任务写入，会写动态规则。目录拉取两类并保存，勾选触发整课组合读取，同步来源和评阅详情无法在界面预先限定，建议止于可核实的范围。

## PASS · 源码审查与离线边界验证

- **允许判断到哪一步**　固定版本空配置启动不自动扫全站或运行任务，但动态网络规则不按发起者隔离，打开弹窗会探测登录。刷新目录读取两类并存本地，新项未启用。勾选即触发所选整课结构、新考试列表和条件性评阅详情，同步课另跟随页面来源。仅凭单课开关无法担保限定到某个开课来源或第四周。图标菜单和设置页也不是无请求展示。已提前向 A 提醒。参见 [scope.md](../../../../target-round20/B/run-001/scope.md)。
- **双入口归属**　只有 mode 10 解析同步来源。只选同步课时内容任务挂在同步入口，同源双选时优先归源课，另一侧空数组不表示删除或已完成。部分失败可能直接缺行。详情见 [fields.md](../../../../target-round20/B/run-001/fields.md)，含目录、学期、测验、新旧考试、作业与课件对照表。旧 12 对任务、学期匹配及历史回放证据来自[旧研究](../../../research/study-pilot-runtime.md)，不计作本轮新增实测。
- **第四周边界**　[第十九轮](../../round19/agent-a/REPORT.md)记录平台受理且程序逐条匹配数为零。[本轮验收表](../ACCEPTANCE.md)记载用户在 SPOC 看见相符的一行。原版快照有汇总成绩和次数，无专门最高分或逐次行投影。测验信息消息可有单份 targetAnswerform，字段可空，时间单位、精度、挑选规则、与第四周原尝试是否一致均未证实。返回成功和尝试次数增加不足以自动解除 UNKNOWN。详见 [receipt.md](../../../../target-round20/B/run-001/receipt.md)。本轮不重开第四周。
- **选型**　只读计算优先评估目录、结构及状态派生函数，另验身份和双入口映射。不要直接复用组合扫描、执行返回和确认逻辑。保留宿主按人、课期、任务、阶段与尝试核验的职责。若未来另批验证，A 应在来源可预先限定且不进卷的条件下核对独立逐次行；仅有汇总继续保持未确认。

### 测试 L0 · 单一证据缺口

只研究同一可选对象在课程快照与扩展消息中是否留存。Windows、PowerShell 7.7、Node 26.15.0。git archive 自 SP_BASE 仅取 LICENSE、packages 下 core、transport、application、platform-mooc 的 src TypeScript 文件和扩展 quiz-helper.ts。解包 79 个文件逐个核对一致。没有修改上游文件或安装依赖。用 Node 模块映射指向同提交源码，运行原版 inspect、quizInfoCommand 及其 getQuizInfo；RPC 和消息接收器为内存替身。无扩展安装、真实会话或 CLI 运行。复现命令从仓库根执行。

~~~powershell
Push-Location target-round20/B/run-001
try {
    node --permission --allow-fs-read=. projection.mjs
} finally {
    Pop-Location
}
~~~

只执行一次，退出码 0，约 234 毫秒。3 组合成输入，1 个空值与 2 个时间不同的对象。三份课程快照完全一致，消息层保留差异，9 次内存调用，网络为 0。没有运行既有套件。含编写、执行和核对投入约 45 秒，未另等用户。一次实验不能证明真实平台会下发这些字段。B 未验证登录恢复、平台零副作用、原版现场读取、真实成绩行、原版写入或平台独立回执。本线无新增现场需求。

### 本地交付摘要

以下路径相对 target-round20/B/run-001，均为 SHA-256。

~~~text
scope.md        C4B58A3299ADBB49316B4F60F7EB4E18CD67F3503EA64B33976C02E4D01E7F17
fields.md       870DAF09CAA5F729FA3FF781B289B3795A54DC599CCEB2E77D01A2C1F9414C1D
receipt.md      954BB5A19BAEC4C5818D5FAED94F766E7E89DAA384DC5A033C3BB8CB24370A30
projection.mjs  653D767D7AAA22837A9BFD7EE70A2CEDD8B0A9C11D6B1C62B3B813C2885E9BFD
input.tar       0CCEF1F07B53613F75D761593024507BD71BF5885559A2E50A1DCA9D5588D800
~~~

已核开关、两仓提交、UTF-8、输入与产物。保留工作区其他修改。未操作浏览器、账号、个人文件、模型、平台或防重状态。Node 已退出，无占用。

STOPPED · 17:29:00 北京时间。有效历时 7 分 49 秒，含上述验证。
