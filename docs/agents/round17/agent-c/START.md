你是 QuietCampus 第十七轮 DPSK C，仓库 D:/codes/SilentCampus。中文沟通，UTF-8。先读 docs/agents/round17/README.md。仅独立行 STATE=RUNNING 且 git rev-parse HEAD 等于 BASE 才启动，否则直接退出，不写入、不等待。读根 AGENTS.md 和 docs/agents/round17/ 下 DELIVERY.md、ACCEPTANCE.md、FIXTURE.md 与 agent-c/TASKS.md。仅查本线所需材料。

承担手写引擎入口与总装。先固定 render.py 参数、清单和样式配置，交 READY_API。对照上轮混排（docs/research/pen-mix-r16.md）与盲评（docs/research/holograph-r16.md）。首要目标是用户已选中的原生 C 版及 A、E 两套选样。保持上轮观感，不另选字体。优先沿用已验证的 Holograph 配套数学效果，PenGPT 与 Md2Handwriting 仅为可选对照，不能悄悄替换选中版本。

开工检查 git status --short，在 docs/agents/round17/agent-c/REPORT.md 记录 STARTED、北京时间与基线。除此报告只写 tools/handwriting/engine/，临时构建、缓存和合成产物放 target-round17/C/全新运行号/。只读复用本轮许可内的本机资料和依赖，仅合成稿。禁止改旧环境、下载、安装、上传、训练或打包第三方资产。不操作实站、不调用外部模型、不读私人材料、不派新任务、不修改共享索引、分支或 HEAD，不覆盖他线。每批检查开关和基线，接口冻结即在本线报告写 READY_API、路径和摘要，随后继续独立工作。按影响范围验收，不轮询。结束核 git status --short、差异与 UTF-8，记录结果、复现、耗时、资源释放和未验项，写 STOPPED 后停写。
