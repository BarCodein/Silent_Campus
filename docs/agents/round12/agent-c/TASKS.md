# C · 小测和作业解答适配

只读[本轮接口及文件边界](../DELIVERY.md)、[验收](../ACCEPTANCE.md)、[原有演练](../../round7/agent-a/REPORT.md)相关段和必要源码。正式实现只限 BackgroundSolver，包名 org.quietcampus.app。

1. **C121。** 复核 SubmissionPreparation.Solver、DeepSeekReply.read、QuizExchange、MaterialAnswers、AssignmentExchange 现有格式。实现可注入的 BackgroundSolver。调用模型名 deepseek-flash，分开传递原系统要求和 Markdown。以外层合成字节回包测试完整性、大小与结束原因。未完成、空内容、错误或中断均不得伪造空答案、截取猜测或重试。不要另写解码协议或调用 DeepSeekTransport。
2. **C122。** 在 BackgroundSolverTest 内用受控替身、PracticeCampus 和现有解码器打通小测和作业。使用合成的中文理工题，含多行、公式与选项。验证原题及选项身份、批次、作业正文和警告。复用现有审核逻辑，输入不足就停止。分清外层错误、内层拒绝与内容待审。业务协议问题交给 A，不改其他文件。
3. **C123。** 交一个 A 可直接采用的合成响应构造例和选测记录，说明哪些验证仅证明结构、哪些能检查答案。仅合成，模型调用与费用为零。不得接触真实题面、登录环境、密钥和个人库。
