# 第八轮验收表

| 线 | 本轮目标 | 必须分开汇报 |
|---|---|---|
| A | 用合成事件证明两平台各自一次新事件只生成一次提醒，重启、撤权、断流均可恢复或明确告警。获准后按平台实测 | 客户端收到、来源发出信号、程序捕获、界面提醒、停止释放逐项列证。只验证计数不算能显示消息，也不承诺历史补拉 |
| B | 按[既有 L1–L5](../round5/ACCEPTANCE.md)争取公开课正式会话、唯一匹配和完整清单。A 负责工作区与重启 | 自动入口、本人辅助、合成回放三列。手动到站能读清单也须保留自动登录未解。旧的 12 条不作验收常数 |
| C | 默认模式优先。两款 Light 与当前华文楷体同稿对照，逐一核对三个原项目，交整页及 3:4 局部、导出结果、缺字和许可证。再测可选字库 | 原项目实跑、修改后运行、Java 独立复现、作者示例分列。合成字库不代表本人笔迹。通过机械检查不替代用户目检 |
| D | 至少一条离线被动路径真实调用自建 Windows 控件，另一条定位系统能力缺口，给 A 留可重放事件 | 真实自建控件、纯内存、Windows 系统通知、真实个人会话严格分列。每个平台单评，没有能力须说明替代方向 |

## 冻结接口

- A 与 B 只用已有 `CourseConnector.match(Selection)`、`open(Context)`、`Session.pull` 和 close 及现有 InputFailure。插件 ID mooc，入口 mooc。新增辅助只在 B 内部，不能绕过身份、同课期次和宿主本人确认。不得以临时探针替换正式入口。
- D → A 只用合成 UTF-8 JSONL，固定相对路径 `target-round8/D/events.jsonl`，不承载真实数据。A 先按下面样例自建替身，D 完成后跑一次交叉回放。仅为实验交接，不进公共契约。
- C → A 提交 `target-round8/C/index.md`，列相对路径、上游版本、字体真实文件和许可、内容范围、渲染参数、是否修改上游、输出校验与局限。Java 正式代码不依赖该目录。

```json
{"v":1,"platform":"QQ","channel":"UIA","session":1,"seq":1,"event":"ARRIVE","id":"e1","kind":"DIRECT","delayMs":15}
```

平台 QQ / WEIXIN，通道 UIA / TOAST，session、seq 是正整数，delayMs 是非负整数。event 为 BASELINE、ARRIVE、UPDATE、REMOVE、GAP、REVOKE、CLOSE。消息类 id 为合成 e 加数字，kind 为 DIRECT / GROUP / UNKNOWN，控制类 id 为空串且 kind=UNKNOWN。按文件顺序回放，seq 仅用于检查乱序。相同平台、通道和 session 内 id 相同视为同一事件，重新连接先发 BASELINE。不同通道不按编号猜合并，一次只开一个通道。未知字段、正文、账号、路径、控件树、URL 一律拒绝。动态样本身份不足只做缺口统计。
