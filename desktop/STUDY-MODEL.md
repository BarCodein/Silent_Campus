# 作业与小测的模型确认窗口

## 交接给 01

在工作台后台准备一次性的 `StudyAssistant.Request<T>`。回到 JavaFX 线程后调用

```java
StudyModelDialog.open(owner, subject, request, render, acceptCaption, accept);
```

`owner` 是已显示的工作台窗口。对话框继承其样式表与深色状态，使用窗口级模态，打开后立即返回。预览读取、草稿转纯文本与采用回调都运行在 JavaFX 线程，应只做轻量内存操作。宿主需要保证 `preview()` 和 `run()` 对应同一份不可变内容，采用前再次核对当前题面或要求。

1. 先在本机查看本次要发给 DeepSeek 官方 deepseek-flash 的 Markdown 全文、累计用量和本次预留上限。金额按 1 元等于 1,000,000 微元精确显示。若预览缺字或本次预留将超过 10 元累计预算，发送按钮保持禁用。
2. 勾选授权并点击“确认发送”才会在独立后台线程调用一次 `run()`。关闭窗口或工作台会中断等待并丢弃迟到结果。取消无法撤回已发内容，仍有可能计费。实际预留、并发防重、用量结算与中断后的账本处理由宿主负责。
3. 成功时显示返回草稿的纯文本、本次费用与累计用量。仅点击 `acceptCaption` 对应的按钮才把原始 `draft` 交给 `accept`。失败后不能在原窗口重发。只有 `StudyAssistant.Failure` 的受控消息会直接显示。

窗口标题为“QuietCampus · DeepSeek”。控件 ID 统一以 `study-model-` 开头，根节点后缀为 `dialog`，发送前查找 `preview`、`cost`、`consent` 和 `run`，成功后查找 `result` 和 `accept`，各阶段共用 `status` 和 `cancel`。

## 离线复验

从仓库根目录依次运行，窗口检查需要可显示桌面的独立进程。

```powershell
$previousArgs = $env:MAVEN_ARGS
try {
    foreach ($scale in '1.25', '2.0') {
        $env:MAVEN_ARGS = "-Dtest=StudyModelDialogChecks -DreuseForks=false -Dsurefire.failIfNoSpecifiedTests=false -Dglass.win.uiScale=$scale"
        & ./tools/dev.ps1 test -Module desktop -Offline
    }
} finally {
    $env:MAVEN_ARGS = $previousArgs
}
& ./tools/dev.ps1 verify -Module desktop -Offline
```

125% 和 200% 缩放下分别通过 10 项窗口检查，覆盖预算边界与溢出、授权与重复点击、窄屏深色、预览字符被过滤、两种关闭路径及迟到结果、放弃或采用草稿、受控错误、未知异常和显示失败。最后常规验证通过 core 298 项、desktop 81 项，零失败和跳过。常规验证不会自动运行独立窗口检查。所有请求均为内存合成对象，未读取个人资料，未连接真实模型，未验证宿主账本或实际费用。
