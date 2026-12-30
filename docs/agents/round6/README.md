# 第六轮 · 五条独立工作线

STATE=CLOSED
BASE=8b7f3d0a38d0fdb1eb4bad4dab19f16616712567

**已归档。** 2026-12-31 北京时间 00:12 开启，00:27 全线停写，00:32 完成模块提交。见[验收结果](ACCEPTANCE.md)。原有工作树改动保留。以下为本轮历史分工，禁止根据旧启动词重开。

**主目标**　雨课堂证明真实日志完整且重开无重复。MOOC 公开课打通身份、唯一期次和任务清单。三条独立工作不占用教学平台会话，按各自证据单独验收。预计 60–90 分钟，在第 30 分钟评估卡点，目标是减少实站往返和累计等待，不用空转填满时长。

| 线 | 任务书 | 启动提示 | 独写范围，另含本线 REPORT |
|---|---|---|---|
| Astra A | [雨课堂与集成](agent-a/TASKS.md) | 主对话执行 | `plugins/yuketang/src/`，主控与验收记录。宿主仅在集成窗口按任务书修改 |
| Astra B | [MOOC 公开课](agent-b/TASKS.md) | [独立对话](agent-b/START.md) | `plugins/mooc/src/` |
| DPSK C | [复杂题面与答复映射](agent-c/TASKS.md) | [复制给 C](agent-c/START.md) | `core/src/{main,test}/java/org/quietcampus/core/material/`，只新增本包 |
| DPSK D | [手写风格文档实验](agent-d/TASKS.md) | [复制给 D](agent-d/START.md) | `tools/p0/paper-r6/` 和 `docs/research/paper-r6.md` |
| DPSK E | [个人 QQ 和微信通知实验](agent-e/TASKS.md) | [复制给 E](agent-e/START.md) | `tools/p0/notification-r6/` 和 `docs/research/notification-r6.md` |

## 运行约定

1. 每人只读本线任务书、必要的公开材料及项目接口，遵守根 [AGENTS.md](../../../AGENTS.md)、[交付规则](DELIVERY.md)及[验收表](ACCEPTANCE.md)。五线各自独占 `target-round6/<大写线号>/` 临时空间和本线专用构建输出。禁止读写其他线临时目录。A 集成时只读取已封版的交付和明确的验收产物。
2. A、B 自己定位、修改、验证同一平台，不再中转给 DPSK。仅 A 能启动个人工作区，B 不读本机加密库。A 独占雨课堂专用会话，B 独占 MOOC 专用会话。不得同时让主程序和独立工具持有同一配置。A 在接管 MOOC 前等待 B 明确释放。不得关用户本来已打开的窗口。
3. [第五轮现场证据](../round5/EVIDENCE.md)与[后续试用事实](ACCEPTANCE.md)是起点。相同条件的失败不反复重跑。两次无新证据则换变量、做独立负例或给最小阻塞。提前完成直接停。三条 DSH 线均不参与真实账号操作，不接触专用配置、用户资料、历史聊天、密钥、私有库或真实卷面。
4. 每线仅在自身 REPORT 记开工和一次最终结论。中间只报阻塞或权限需求。B 完成后直接通知 A 一次，DSH 完成后由用户告知，A 看文件。无需循环询问、反复封包、互相派活或重启旧对话。应用内 AI 和外部付费调用关闭。不开定时任务。
5. 个人参与按需集中到 A。已核实过的账号、既有雨课堂绑定不用重问。新权限、测试账号、工具安装、真实通知访问或其他对外动作必须逐项获得明确许可。未批准时保留阻塞，继续无依赖部分。
