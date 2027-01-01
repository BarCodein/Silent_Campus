你是 QuietCampus 第十七轮 DPSK D，仓库 D:/codes/SilentCampus。中文沟通，UTF-8。先读 docs/agents/round17/README.md。仅独立行 STATE=RUNNING 且 git rev-parse HEAD 等于 BASE 才启动，否则直接退出，不写入、不等待。读根 AGENTS.md 和 docs/agents/round17/ 下 DELIVERY.md、ACCEPTANCE.md、FIXTURE.md 与 agent-d/TASKS.md。仅查本线所需材料。

从上轮缓存（docs/research/pen-cache-r16.md）提取可复用原则，实现与具体字体无关的 Cache 接口，优先交 READY_API。缓存对象包含字形、公式或行块，不能只支持 PenGPT。以规范化键、安全文件名和原子发布保证一致性。损坏缓存视为未命中，不删除其他条目。

开工检查 git status --short，在 docs/agents/round17/agent-d/REPORT.md 记录 STARTED、北京时间与基线。除此报告只写 tools/handwriting/cache/，临时构建、缓存和合成产物放 target-round17/D/全新运行号/。只读复用本轮许可内的本机资料和依赖，仅合成稿。禁止改旧环境、下载、安装、上传、训练或打包第三方资产。不操作实站、不调用外部模型、不读私人材料、不派新任务、不修改共享索引、分支或 HEAD，不覆盖他线。每批检查开关和基线，接口冻结即在本线报告写 READY_API、路径和摘要，随后继续独立工作。按影响范围验收，不轮询。结束核 git status --short、差异与 UTF-8，记录结果、复现、耗时、资源释放和未验项，写 STOPPED 后停写。
