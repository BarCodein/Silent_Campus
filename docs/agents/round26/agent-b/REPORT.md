# 第 26 轮 B · 网页执行和回执

STARTED · 2027-01-02 01:01:30 北京时间。BASE f245e85af482a36370a468599ba971426a9c6c2c。用户从课程核对成绩，只有获准的作答才能写入。先验证原选择不冲突、只补空项、检查点先于提交、确认及独立记录，保留只读、历史入口和取消清理。B 只用离线合成输入。

## P0 保留行为与对照输入

| 入口 | begin 与读取 | stageSelections / execute | receipt / close |
|---|---|---|---|
| openGraded / openSupervised | 0 次、未到期、无计时，核对 SPOC，首次入卷，不接受已有勾选。仅后者显示窗口 | 校验全卷，逐题写回读取、等保存、查旧记录和题面及勾选、检查点、提交、按需确认 | 只认新一条同次记录，释放会话 |
| openRetake | 1/2，明确第二次，允许新开，不复用草稿 | 同正式首次 | 同一任务第二条，释放 |
| resumeRetake | 1/2，无头，只进已有卷，拒绝重开或重置 | 写前全卷核对，冲突不改，匹配只补空。其后同正式 | 同一任务第二条，释放 |
| openGradedRecovery / DryRun | 有头、0 次、明确恢复，允许已有勾选 | 按历史诊断语义回填。DryRun 在最终复核后停止，可能有自动保存，无提交检查点和点击 | 仅确实派发才查，释放 |
| lookup | 仅恢复、核对列表和 SPOC，不进卷 | 无 | 返回独立记录供宿主对照，finally 释放 |

历史周次和本人观察另走原有限制。沿用 MoocOwnerListTest 的 gradedAttemptConfirmsExactlyOnceAgainstFreshSpocRow、mixedAttemptReadsBackEveryGroupAndConfirmsOnce、gradedDryRunHoldsAfterPostFillSnapshotChangeWithoutCheckpointOrClick、receiptRequiresSameAttemptMinuteAndScore、exerciseIsExplicitAndDoesNotTurnOldHistoryIntoAReceipt，及 MoocQuestionFragmentsTest 的 recoveryPaperAllowsExistingAnswersOnlyForExplicitRecovery。缺口为正式续答完整回放。先给原入口加仅包内 Replay 重载，在拆分前用原实现跑九题已有、唯一空项以及冲突反例，复用同一合成页和冻结输入复查。

## P0 对照与首次失败

- 仅包内增加 resumeRetake(..., Replay)，公开入口传 null。复用第 25 轮合成页，脚本只在唯一变更是末题时产生模拟第二条成绩，第二次 30/50 低于第一次 35/50。冲突用例在倒数第二题加入不一致。均检查不重复派发。
- 拆分前 run-001/SHA256SUMS 为 9EF9497F2F26713B7C331BCDD6A9F98B8FCAED57A5949803B3A8F31BB209F4A8，MoocOwnerListTest#resumeRetake* 两项通过，Maven 76 秒。拆分后 run-002 为 AB2C952843F9E94501A7DF608A32848CE7D9A56AD3FEC28A0571871DA765C9B9，MoocOwnerListTest#resumeRetake*+mixedAttemptReadsBackEveryGroupAndConfirmsOnce+receiptRequiresSameAttemptMinuteAndScore 4/4 通过，95 秒。三题 12 项、四勾选与十题续答均读回，检查点早于提交和确认，再读独立记录。原选择冲突时零点击、零检查点。无新增事件。
- 首次失败在 run-003，MoocQuestionFragmentsTest#submissionStopsBeforeClickIfTheCheckpointOrNextGuardFails+nativeConfirmationCannotBeRearmedAfterAWarning 2 项中后者失败（19 秒）。同一提交点击先出现未答警告，关闭后第二个确认仍返回 true，违反需停止的条件。BASE 原生处理只在命中普通确认时撤销接受资格。调整为首次弹窗即消耗资格，前置阻塞后不可再确认。保留普通确认、未到期、同页、guard 和原有 DOM 复核。只在合成页观察到此序列。

### READY P0 · 01:09:28

冻结 target-round26/B/run-004/，SHA256SUMS 的 SHA-256 为 BE56A3B95E664636327AC442296B6FD7080EFF1813A1F649FB2821A9696D376B。新增 MoocSubmission，修改 MoocExercise、MoocOwnerListTest、MoocQuestionFragmentsTest，无删除。原生确认和检查点两项同输入复查 2/2，19 秒。run-002 至此仅原生弹窗撤销时点有变化，DOM、草稿及回执走原路。测试 L1，不代表现场。

复现时从 BASE 导出各 pom.xml、domain/src/main、plugin-api/src/main、plugins/mooc/src 到另一独立目录，按清单相对路径叠加本批文件。使用 JDK 25、Java 21、已缓存 Maven 3.9.11，TEMP、TMP 定向该新目录内 tmp，PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1。运行 mvn -o -B -ntp -Dmaven.repo.local=仓库根/.local/m2 -f 副本/pom.xml -pl plugins/mooc -am "-Dtest=上述对应选择器" -Dsurefire.failIfNoSpecifiedTests=false test。每批 build.log 保留。继续 P1 只查释放、初查与复查、未知结果和 P2 历史入口差异。未触及个人数据、实站或模型。

## READY P1 · 01:15:36

- 冻结 target-round26/B/run-007/，SHA256SUMS 的 SHA-256 为 97988E8715A4A690A6C751741B6DE7EEBAF4E854B17E7FD147804BF671DE4D8E。相对 P0 新增 MoocAttemptRecords 及 Test，改 MoocBrowser、MoocExercise 和 MoocOwnerListTest。无删除。按 P0 离线命令，选择器为 MoocOwnerListTest#lookupChecksOwnerAndStableTaskAndReleasesOnFailure+gradedDryRunHoldsAfterPostFillSnapshotChangeWithoutCheckpointOrClick+gradedAttemptConfirmsExactlyOnceAgainstFreshSpocRow+exerciseIsExplicitAndDoesNotTurnOldHistoryIntoAReceipt,MoocAttemptRecordsTest。L1 定向 5/5，123 秒。首次十题单选、交卷前停止、旧记录未知、SPOC 记录变化和只查归属通过。窗口及驱动同线程关闭后释放配置，未取得占用的失败路径不释放别人的配置。
- 只查反例用 MoocOwnerListTest#lookupChecksOwnerAndStableTaskAndReleasesOnFailure。run-005 首次 47 秒，合成首页未注册我的课程点击，restoreDirectory 等待超时，复用原 background 准备后 run-006 31 秒复现产品缺口。原 lookup 验课程和 SPOC 标题、日期，未比公开课当前稳定键。只把合成页任务编号由 5 改为 55，保持同标题同时间，仍读到原成绩。run-007 复用待作答行两遍只读核对，匹配键、类型、标题和截止，不要求提交后进度或正文不变。不同本人拒绝，换编号时不再打开成绩页，手动查分和自动查分共用。仅内部测试可注入 Replay，不进卷、不创建写入会话。
- records 在开考前保存原记录，交卷前按完整记录复核，同次数但测试分钟变化也停。派发后仅原次数未变才隔 1.5 秒复查一次，仍无新记录为 UNKNOWN。历史路径保留过期不增次的原判断。事件、公开签名和 action 未变。下一项处理入口条件重复和历史隔离。

## P2 结构与审计

读取 [D 线审计](../agent-d/AUDIT.md) 后，保留其列明的草稿、授权、身份、题面、计时、检查点及不同时间的复查。合并同一阶段的重复逻辑，未发现可以直接删除且无调用者的旧入口。没有把合成样例的题数、已有勾选数或复核次数加到生产限制。

- 用命名模式代替 opening 的三个布尔分支，窗口可见性单独传递。canBegin 和 attemptEntry 区分首次、新开第二次、续原第二次、零次诊断及旧周次。收拢首次和诊断共用的可用次数和计时条件、两种第二次共用的 1/2 与支付及自动提交限制，保留不同的草稿、重新开始检查。历史状态、第三周观察和历史十题四选保持原边界。抽取 afterFill、verifySelections 和保留中断的等待逻辑，原五处核验仍在原阶段执行。
- D26-01 中断由 execute 直接转发 InterruptedException，等待被打断时恢复中断标志，遇到运行异常且线程已中断时同样上抛，finally 清理选择计划和 guard。宿主 try-with-resources 关闭后由 MoocBrowser 释放本次实际持有的占用。A 负责记录 FILLING、PENDING/UNKNOWN 与是否已有检查点。D26-02 未派发状态归 A。D26-03 至 06 缺少放宽依据，保留 DONE、草稿提示、动态题面边界及 120 秒时间窗。既有已保存草稿与本次自动保存文案的实站区别未验。
- 与 BASE 加包内回放重载的 run-001 对照，JDK 25 javap -public 对 run-008 的 MoocExercise、SpocReceipt 和 SpocReceipt$Record 输出差异为零，原 19 个 WRITE_PHASE 后缀及顺序一致。没有新增日志键。读取入口不走 begin 或写入，回执丢失不再派发。B 未验证 A 的持久化、认领和重启。
- 物理行按 BASE 对照范围，MoocExercise 1535→1421，MoocBrowser 1382→1391，MoocExercisePaper 548、SpocReceipt 189 不变。新增 MoocSubmission 159、MoocAttemptRecords 102。总计 3654→3810，增加 156 行，包含只查任务键验证、独立事件状态和包内回放入口。MoocExercise 调用两者，前者只处理派发及确认，后者只收集、比对任务及记录，均不读宿主存储。

| 证据 | 来源与用途 |
|---|---|
| 本人、课程、课期、SPOC 地址 | 浏览器在查分前后复核本人和目录归属，成绩页核对原地址、本人、期次标记及课程。地址配对与已授权目标仍由 A 提供 |
| 任务 | 折叠公开课清单保持同一稳定键、标题、类型、截止。SPOC 同题标题和同一详情截止，不能只凭标题代替任务身份 |
| 检查点、点击、确认 | 检查点记录拟派发时间与次数上限。SUBMIT_ISSUED 在点击前，SUBMIT_CLICK 在点击返回后，SUBMIT_DIALOG_ACCEPTED 为原生确认处理，SUBMIT_CONFIRM_CLICK 为网页确认点击。以上都不等于已交 |
| 受理 | 详情提交次数应较基线加一且上限不变，逐次序号唯一，上海时间分钟不早于派发分钟、不晚于观察时刻及派发后 120 秒，同一行取本次得分，满分取该详情有效分数。逐次最高分只校验一致性。迟到、旧行或缺失保留 UNKNOWN |

主观作业需另验富文本或附件的保存状态、文件归属、上传完成、重传和批改状态，不能继承测验的勾选、次数和成绩证据。

### P2 分周只查反例

run-008 的 SHA256SUMS 为 E71BE6D3BBCE46453B6E1CCAAAF680C44591D9D0AA7BAB7CE173707E690B38DD。用 MoocOwnerListTest#lookupChecksOwnerAndStableTaskAndReleasesOnFailure+resumeRetake*+freshRetakeStartsWithoutReusingADraft+mixedAttemptReadsBackEveryGroupAndConfirmsOnce+gradedDryRun*+gradedEligibility*+gradedRecovery*+receiptRequiresSameAttemptMinuteAndScore+exerciseRejectsAmbiguousEvidence+thirdWeekOnlyReportsBoundDetailsAndCannotStart 验证，174 秒，11 项中 10 项通过、1 项错误。正常首答混排、新开第二次混排、九题续一题、冲突、停交、旧入口详情和纯判断通过。只查样例新增无 article 的分周布局触发 MoocAssessmentRows.verify 的 UNAVAILABLE。清单只有十个单元标题却有十二个截止标签，两个综合作业没有单元前缀，全页统计不适合单任务核验。改为按照唯一目标标题、最近带截止的非根祖先和唯一可见截止定位，继续使用折叠状态、两次投影、稳定键和截止时间核验，不扩展写入入口。

## READY FINAL · PASS（B 线离线）

- 交 A 使用 target-round26/B/run-009/，相对路径清单 SHA256SUMS 的 SHA-256 为 82CD56E5E009E7DCF788D9F643BBD83CDBCC532B2787DEC3CC110CA0FA6EDCA4。8 文件中新增 MoocSubmission、MoocAttemptRecords、MoocAttemptRecordsTest，修改 MoocExercise、MoocBrowser、MoocOwnerListTest、MoocQuestionFragmentsTest 和插件 HANDOFF.md，无删除。与 run-008 相比仅改 MoocAttemptRecords 的只查定位并收回同一行核对的私有重复转发，附交接文档。
- L1 最小复验沿用 P0 命令，选择器 MoocOwnerListTest#lookupChecksOwnerAndStableTaskAndReleasesOnFailure,MoocAttemptRecordsTest，2/2 通过，36 秒，0 跳过。相同分周样例、错账号、同名换编号、旧时间和失败释放均通过。其他路径按上述冻结批增量复用，未把多批拼成一次全量。未实测真实多选、原平台确认形式、持久化、模型、应用重启及其他线布局，L3/L4 交 A。合成输入均不接外网。回执无法唯一关联时仍为未知。
- 开工与收尾 git status --short 已查，其他线和原有文件保留。清单与工作树、隔离副本逐项 SHA-256 一致，UTF-8 和 git diff --check 通过。未暂存或提交。Maven、浏览器和测试进程已返回，临时输出留各批次目录，不占用正式配置。
- 无等待用户或排程。九次离线 Maven 墙钟约 620 秒（部分与开发和其他测试重叠），测试超过 20% 目标，原因是前后对照、两个真实代码反例与分组误拦修复，并保留既有自动保存等待。使用受影响选择器，未跑重复全量。

STOPPED · 2027-01-02 01:21:58 北京时间，实耗 20 分 28 秒。
