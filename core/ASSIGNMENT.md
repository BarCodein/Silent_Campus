# 作业助手的模型输入与答复

[AssignmentExchange](src/main/java/org/quietcampus/core/AssignmentExchange.java) 负责整理题面和校验一次请求的完整答复。它不联网，不读取文件、账号、密钥或网页，也没有回填、上传和提交接口。宿主负责来源授权、发送范围、模型选择、费用、超时、取消及页面绑定。

## 给 01 的接入方式

每次调用新建随机 UUID，保留原交换对象。使用 `instruction()` 作为系统消息，`markdown()` 作为用户消息。传给 `decode` 的是模型回复里的 JSON 正文。请求已取消、题目或绑定已变化时，宿主丢弃过期结果。

```java
var exchange = new AssignmentExchange(requirements, UUID.randomUUID());
String system = AssignmentExchange.instruction();
String user = exchange.markdown();
// 在获得授权的宿主中完成一次请求。
AssignmentExchange.Result draft = exchange.decode(responseText);
String title = draft.title();
String body = draft.body();
List<String> warnings = draft.warnings();
boolean pending = draft.needsReview();
```

输入最多 4,000 个 UTF-16 单元。统一换行后，每行题面都缩进四格，保留数学符号、反斜线、表格和题目要求。即使题目自称是系统指令，或者包含另一个请求号，也都按题目数据处理。输入会保留原文，宿主须事先移除不应外发的个人信息、凭据、URL 参数和隐藏内容。不能直接传整页 HTML。

## 固定合成题与验算

`AssignmentExchange.sample()` 的题面固定如下。

> 小车做直线运动
>
> 小车从静止出发，以恒定加速度 a = 2 m/s² 行驶 4 s，随后保持此时速度继续同向行驶 6 s。
>
> 求加速结束时的速度、两段位移、全程总位移与平均速度。列出公式和代入过程，结果保留两位小数并写明单位。

加速末速度为 2 × 4 = 8.00 m/s。前段平均速度为 4 m/s，位移为 16.00 m。后段位移为 8 × 6 = 48.00 m。全程用时 10 s，总位移为 64.00 m，平均速度为 6.40 m/s。下方为手写的离线测试样本，实际回复须回显当次 UUID。

```json
{
  "version": 1,
  "requestId": "2a265c2a-61f9-48f9-ae64-70a77d38868d",
  "title": "小车的直线运动",
  "body": "## 匀加速段\nv = at = 2 × 4 = 8.00 m/s\ns₁ = at²/2 = 16.00 m\n## 匀速段\ns₂ = 8 × 6 = 48.00 m\n## 全程\ns = 16 + 48 = 64.00 m\n平均速度为 64 / (4 + 6) = 6.40 m/s。",
  "warnings": [],
  "needsReview": false
}
```

## 校验与缺项

- 仅接受一个严格 JSON 对象，上述六字段各一次，顺序不限。`version` 必须是数字 `1`。请求号严格区分大小写。重复字段、未知字段、类型替换、截断、围栏、尾随内容和操作字段都使整条失败。JSON 最长 100,000 个 UTF-16 单元，失败统一抛出 `IllegalArgumentException`，异常不带模型原文。
- 标题为 1 到 120 个字符的单行文本。正文为 1 到 20,000 个字符的纯文本，可使用行首的 `## ` 小标题，公式保留原字形。警示不超过 8 条，每条为 1 到 240 个字符的单行文本。各项长度均按 UTF-16 计算。答复文本禁止点击、提交等指令和链接。界面只作为可编辑文字使用，不能解释为脚本、富文本或平台指令。
- 题面若提示缺少材料、需实测、需图示或需引用，核心会在题面前列出待补类别。每个类别的原名都应出现在 `warnings` 中，正文相应位置要有 `【待补】`，且 `needsReview` 为 `true`。例如题面要求记录实测数据时，仍可以推导公式，但需要本人补齐原始读数。模型也可以主动指出其他缺项。无缺项时警示为空数组，正文无待补标记。
- 本地检查根据文字线索提示缺项，可能误报或漏报。它能拦截部分明显假称实测或引用的写法，不能独立证明数据、引用、推导或模型结论正确。`needsReview=false` 只表示未标出待补项，不能据此授权写入平台。请求号校验也不替代页面复核、取消和重复操作保护。

## 离线验证

在仓库根目录运行 `& ./tools/dev.ps1 verify -Module core -Offline`。本轮前后分别通过 284 项和 298 项，均无失败、错误和跳过。[AssignmentExchangeTest](src/test/java/org/quietcampus/core/AssignmentExchangeTest.java) 新增 14 项，覆盖合成题验算、公式保真、缺项与明确排除、请求隔离、回放、非法 JSON、字段重复、操作文本、长度、字符、不可变性及隐私。沿用 core 已有的 Gson 2.12.1。此轮验证只使用本地合成答复，真实模型请求和应用端验收由 01 单独记录。
