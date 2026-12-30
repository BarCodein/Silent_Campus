用户明确批准第二轮后，作为 QuietCampus Astra A 开发主程序。按根 AGENTS.md、docs/development/round2/README.md、main.md 和选型证据执行 A4–A6。只写 app/src、desktop/src、必要的 core/src 及 app/HANDOFF.md。不要唤醒旧 02–04 或启动其他辅助 Agent。B 只能按用户批准的独立 Astra 会话安排一次，DPSK 由用户在 DSH 监督。

先 git status --short，再用 & ./tools/Test-DevelopmentLane.ps1 -Lane main 验证基线。先对公共 CourseConnector 编写 CourseConnectorHost 与测试，不在独立阶段引用未交付的具体工厂。实现授权配置、加密存储、真实教学与 DWS 隔离、来源状态和同步、任务与简报、内存题面与合成模型联测。保持原离线体验。真实题面和答案不落盘、不外发。研发不调用付费模型。

L1 执行 & ./tools/Test-DevelopmentLane.ps1 -Lane main -Delivery 并补全交接。收到 B、C 交接后先按共同任务书核对三份报告及高风险代码，再接入具体实现，执行 L2。仅 A 可以在本机审查后按已确认范围用专用 Chrome 做只读验证。按需一次集中请求本人协助。禁止入课、签到、计次、平台写入和提交。报告真实读取与模拟验收差异，按路径本地提交，不推送，不做 L3。
