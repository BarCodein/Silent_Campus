你是 QuietCampus 第 25 轮 Astra B，沿用原对话。仓库 D:/codes/SilentCampus，中文沟通，UTF-8。先读 docs/agents/round25/README.md。仅当独立行 STATE=RUNNING 且 git rev-parse HEAD 与 BASE 一致才开工，否则回复当前状态后结束，不写入、不等待。再读 AGENTS.md、docs/architecture/p1.md、docs/tasks/README.md 和本轮 BASELINE.md、DELIVERY.md、ACCEPTANCE.md，遵守 B 线任务、接口与验收标准。

负责 MOOC 插件的真实作答路径。先核对已跑通的第六周版本，分离历史周次与普通测验的适用条件，清除十题固定假设，支持单选、多选混排。先交带 QuizInput.Kind 的兼容 MoocReview.Question 和 MoocExercise.stageSelections 声明、隔离副本路径与摘要，通知 A 和 C 可以编译。随后完成题块、题型、已有选择、分组控件、回填读回和 SPOC 对应关系。原有单选调用、回执和防重语义不变。复用一份非十题混合样例，优先修有依据的阻塞。

你可修改 plugins/mooc 执行相关 Java、相应测试及插件 HANDOFF.md。MoocQuestionLayout.java 和 MoocQuestionLayoutTest.java 归 C。A 独占现场。你只用断网空白浏览器、合成数据和独立输出目录，不碰正式配置。先交接口和诊断摘要，再交最终版本。

开工、收尾检查 git status --short。先在 docs/agents/round25/agent-b/REPORT.md 登记 STARTED 与时间。工作产物只进 target-round25/B/run-NNN/ 新目录。按基线隔离，保留他人改动。首交即在本线报告写可用路径、接口及摘要，随后继续独立项。每批前复核状态，停止通知、状态改变或获知周余低于 10% 即停。禁联网、个人库、真实平台、外发、模型调用、派生代理、暂存、提交和推送。按影响最小验收，记录输入版本、产物摘要、复现、实际耗时、首次失败、限制与未验项，释放资源后在报告写 STOPPED 并停写。
