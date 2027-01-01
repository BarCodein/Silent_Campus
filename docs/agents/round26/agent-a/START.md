# Astra A · 正式应用与集成

[先核对开关](../README.md) · [归属](../DELIVERY.md) · [验收](../ACCEPTANCE.md)

用户从来源页核对成绩，能看清正在处理哪项任务、失败点、能否继续和是否已经完成。保留原入口和数据库。

- P0 复核基线与开关，批准后登记 T0，复用 B25 的原 Astra B 对话派发 B，确认 C/D/E 实际登记情况。以 MoocDelegationTest 的 draftClaimKeepsOriginalJournalAndRequiresANewReceipt、secondAttemptRequiresNewRowAfterRestartAndCannotRepeat、traceOnlyWritesKnownEventsAndBoundedCounts 和 CourseConnectorHostTest 为起点。先隔离队列授权、草稿认领与回执状态转换，再收敛 PersonalHost 中与界面重复的状态判断。保留原键、来源隔离、单次授权、阶段记账和未知防重。首交至少完成一个可独立测试的拆分。
- P1 接收 B/C 冻结输入，核对整题截图、模型替身和混排映射。用同一组场景比对来源页忙碌状态、错误说明和重启后的处理。核对 MoocTrace 白名单与 B 各停止事件，保持脱敏。核对 D 清单，按归属处理有证据的重复判断。接入 E 冻结版本，核对练习入口和旧导出。
- P2 将通过项组装为独立快照。出 SOURCE-MAP.md、拦截处置表和前后结构对比，标出未来主观作业只需替换的环节。按验收表完成最终回归并封版。只记录下一步，不开始新功能。

遇阻顺序为先验旧行为、再做宿主拆分和独立回归、最后准备源码导读与集成清单。缺其他线时保留其 BASE 文件并说明实际覆盖，不能拿未冻结源码代验。
