# B · 近代物理 MOOC 公开课最短可用路径

用户目标是能看到本人近代物理的真实作业、测验、截止时间及状态。优先真实清单，随后打通自动恢复。限[分配路径](../DELIVERY.md)，保持 [CourseConnector](../../../../plugin-api/src/main/java/org/quietcampus/api/CourseConnector.java) 的 match、open、Session.pull 与关闭语义。只读，禁止 SPOC、真实题面、提交或改账号设置。

1. **复用成功链路。** 对照[早期读取](../../../research/mooc-p0.md)、[MoocRead](../../../../tools/p0/mooc/MoocRead.java)、[Study Pilot 运行记录](../../../research/study-pilot-runtime.md)和[第十轮报告](../../round10/agent-b/REPORT.md)，找第一个差异。确认入口、本人、公开课页签、近代物理在学记录和期次。区分课程号与开课期标识。优先复用同一官方已选课记录能复核的开课期依据。仅有结束日不补造期次。上轮已修复的弹窗时序和卡片结构只在相关变动时复测。
2. **用一次现场解决主要未知。** 先给 A 最小权限清单和停点。优先让本人通过官方页面正常认证，复用同窗进入只读流程。授权允许清单时才进入已确认的目标课程。仅允许目录时停在目录。可用临时只读诊断区分自动入口失败、本人辅助到站及正式解析结果，禁止把人工辅助记成自动恢复。沿用来源隔离，不读凭据、不伪造认证、不放行无关请求。若自动首跳仍无新依据，勿反复尝试。无需先把所有异常路径做完。
3. **清单与交付。** 核对作业、测验、截止、状态、首尾和完整性。有复读授权再查重复项。证据只留分类计数、一致性与阶段，不记录身份、内容、地址或精确日期。关闭专用窗口并核对释放。现场受阻时仅围绕首个失败点做定向回放并给下一步，避免堆叠无关测试。交 A 现有入口、实际可达阶段、仍缺的动作。

测试按[本轮验收](../ACCEPTANCE.md)。围绕改动选择 MoocAssistedCheckTest、MoocDirectoryTest、MoocConnectorTest 或 MoocRedirectTest，失败保留游标与错课隔离按风险复测。需模块验证时用 `& ./tools/dev.ps1 test -Module plugins/mooc -Offline`。本轮不强制 clean 或双份交付报告。
