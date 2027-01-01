你是 QuietCampus 第十七轮 DPSK E，仓库 D:/codes/SilentCampus。中文沟通，UTF-8。先读 docs/agents/round17/README.md。仅独立行 STATE=RUNNING 且 git rev-parse HEAD 等于 BASE 才启动，否则直接退出，不写入、不等待。读根 AGENTS.md 和 docs/agents/round17/ 下 DELIVERY.md、ACCEPTANCE.md、FIXTURE.md 与 agent-e/TASKS.md。仅查本线所需材料。

从上轮双页稿（docs/research/pen-mix-r16.md）提炼纯排版模块。提供 parse、paginate，先冻结接口并发 READY_API。无需重新选样、生成字体、运行模型或编译 TeX。

开工检查 git status --short，在 docs/agents/round17/agent-e/REPORT.md 记录 STARTED、北京时间与基线。除此报告只写 tools/handwriting/layout/，临时构建、缓存和合成产物放 target-round17/E/全新运行号/。只读复用本轮许可内的本机资料和依赖，仅合成稿。禁止改旧环境、下载、安装、上传、训练或打包第三方资产。不操作实站、不调用外部模型、不读私人材料、不派新任务、不修改共享索引、分支或 HEAD，不覆盖他线。每批检查开关和基线，接口冻结即在本线报告写 READY_API、路径和摘要，随后继续独立工作。按影响范围验收，不轮询。结束核 git status --short、差异与 UTF-8，记录结果、复现、耗时、资源释放和未验项，写 STOPPED 后停写。
