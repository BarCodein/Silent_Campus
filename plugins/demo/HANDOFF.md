# 离线小测演示插件

## 01 接入

`PracticeQuizPlugin` 仅供离线工作区显式创建，未注册到服务发现机制。原有 `DemoPlugin` 和服务清单保持不变。

```java
QuizInput input = new PracticeQuizPlugin();
QuizInput.Target target = PracticeQuizPlugin.target();
QuizInput.Sheet sheet = input.read(target);
```

目标固定为插件 `practice.quiz`、账号别名 `offline`、范围 `arithmetic`、条目 `practice-sheet`、版本 `1` 和预览批次 `preview-001`。任一字段不一致或目标为空均抛 `InputFailure(INVALID_DATA)`。已有中断时保留标志并抛 `InterruptedException`。问题与选项使用独立稳定 ID，显示字母只对应本张试卷的选项顺序。插件没有提交能力。

| 题型 | 题干 | 预期本地建议 |
| --- | --- | --- |
| 单选 | 18 ÷ 3 × 2 = ? | C，12 |
| 多选 | 以下哪些式子的值是 0.75？ | BD，3 ÷ 4 和 1 − 1/4 |
| 判断 | −3^2 = 9 | B，错误 |
| 填空 | √(49 + 32) − 5 ÷ 4 = ____ | 7.75 |
| 简答 | 请举例说明怎样检查一个分数和一个小数是否相等。 | 人工填写 |

## 验证

`& ./tools/dev.ps1 verify -Module plugins/demo -Offline` 开发前通过，原模块无测试。完成后 6 项全过，覆盖服务发现隔离、五类样题、稳定 ID、不可变性、重读、目标错配和中断。已继承根 JUnit 测试依赖，未修改 POM。

另用已编译的本地类临时核对题型与选项投影、规范文本往返和 `StudyQuiz.suggest`，五题均与原示例不同，四项建议与一项人工处理均符合预期。此核对未增加插件对核心模块的依赖。实际应用接线和界面验收由 01 负责。
