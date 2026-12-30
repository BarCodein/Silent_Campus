# 04 数据存储交接

平台持久化须记录凭据与状态隔离、恢复路径和未决写操作的防重。 平台开发前执行根 AGENTS.md 的调研与验证要求，交接附[验收清单](../docs/tasks/coordination.md#平台调研与集成验收)所列证据和后续任务。

## R · 挂载与增长审查

- 已有工作区重开可改用 `PrivateWorkspace.openExisting(path,key)`，在取得同一把独占锁后复查文件存在性。文件缺失时报错，不会新建空白库，可能保留空锁文件。首次合法建库仍用原构造器；宿主必须区分真正首次初始化和历史数据遗失，尤其不能仅凭文件缺失自动重建。空白但有效的加密库能正常打开。已有零字节文件、截短、错误密钥和认证损坏均拒绝且保留原件。
- `WorkspaceMountTest` 临时库实测两个首次启动者和两个重开者都只有一个所有者，释放后能再次打开并读到胜者写入。此项为同一 JVM 竞争，未模拟其他程序不遵循文件锁协议的并发替换。
- 复现 129 条各 1 MiB 的消息使快照超限，旧实现写入在内存提交后失败，导致本会话连原游标都无法再读。现于写事务内计算页数乘页大小，超过 `MAX_SNAPSHOT_BYTES`（128 MiB）即抛出 `PrivateWorkspace.CapacityExceededException` 并回滚。可读旧记录、导出备份并在容量允许时缩小批次重试。真实磁盘替换失败仍按原规则停用会话，禁止确认进度。文件大小包含空闲页，分批不能突破总容量，未启用自动删除。保存前校验旧密文从整份读取改成最大 64 KiB 分块，常规读取在同一文件句柄上核对大小并限制分配。
- `& ./storage-sqlite/src/test/verify-load.ps1` 2 项通过，超限后原密文逐字节不变、无需重开即可小页重试、重启复核一致。合成万条库首次 319 ms，追加 32 条逐页 2186 ms、事务合批 94 ms、单页 74 ms。此轮共享机器计时仅作参考。未测长期实际增长率或断电。
- `& ./tools/dev.ps1 verify -Module storage-sqlite -Offline` 本轮前 core 215、存储 105，最终 core 220、存储 107，均为零失败、错误和跳过。P7 已验收的 app/target-app 快照早于 R，更新宿主后应重新生成及复验交付包。

## K · TaskProcessor 大状态

- 01 将 PersonalTimeline 原来的 `db.metadata("rules.state.v1")` 和 `db.putMetadata("rules.state.v1", state)` 分别换成 `db.processorState()` 与 `db.putProcessorState(state)`。一个工作区只配一个串行写入的处理器，使用返回的 Optional<String> 初始化 TaskProcessor。处理器导出的字符串内容不由存储解析。恢复失败须停下核对，不可悄悄丢弃旧决议。
- 使用独立加密工作区内的单行 BLOB，UTF-8 最多 24 MiB，覆盖当前核心 16 MiB 原始数据经 Base64 编码后的尺寸。普通元数据仍限制每值 1 MiB。加密整库快照上限仍为 128 MiB，表空间和其他数据也计入。未在整库极限下做压力测试。
- 读取兼容旧密文及元数据中的旧值。首次写入同一事务删除旧键、更新元数据版本、保存新状态。已迁移库不再允许按普通元数据写回同名键，禁止用旧应用继续写入。状态替换为独立提交，与任务的各次保存不构成跨调用事务。状态超限或 UTF-8 非法时保留原值，持久化故障则会话失效，关闭并从磁盘重开核对。
- PrivateProcessorTest 和 PrivateMetadataTest 共 6 项通过。用核心 TaskProcessor 的 34000 条合成提醒水位生成超过 1 MiB 的实际状态，重开与备份恢复后重新构造处理器，导出结果相同且首尾提醒仍被抑制。验证旧表缺失、迁移、失败恢复、越界、多字节和代理字符异常。
- I–K 最终运行 `& ./tools/dev.ps1 verify -Module storage-sqlite -Offline`，core 209 项、storage-sqlite 105 项全部通过，无错误、失败或跳过。教学交接单列在 `plugins/teaching/HANDOFF.md`。仅使用临时合成库，应用端接线、真实数据和整机故障由 01 统一安排。

## J · 健康检查与另存恢复

- `db.health()` 先核对打开会话的密文指纹，`PrivateWorkspace.inspect(path,key)` 可脱离会话读取指定文件。均在独立内存库验证认证、表结构、完整性与外键，返回 Health 的字节数和来源、收件、任务、证据、元数据、操作、防重待核对数量。失败抛出异常，检查不建文件、不写源库。原 verifyBackup 签名保留。
- `PrivateWorkspace.restoreBackup(backup,key,destination)` 只发布刚验证的同一份密文，沿用原密钥，返回 Health。指定已存在目标、损坏、错误密钥和中断均不得覆盖旧库。只适合在本机由用户主动恢复到新路径，宿主核对来源绑定和外部操作后再切换。不是云同步或回滚保护。
- PrivateRestoreTest 与 PrivateBackupTest 共 6 项通过，含并发恢复竞争、恢复后独立打开和防重记录保留。

## I · 操作防重

- 01 在同一加密工作区构造 `new PrivateActionJournal(db)` 注入 ActionCommands。reserve 仅接受 PENDING，操作号主键与阻止重复派发的 effect 部分唯一索引同事务生效，首次落盘才返回 true。find 缺失返回空，错误抛出。transition 必须完全匹配原四字段并遵循核心状态机。只有 NOT_SENT 允许换操作号再预约。没有到期删除、后台执行或自动重发。
- 最多 65536 项，包含 NOT_SENT，达到容量后仍可查重和确认，新增抛出异常。只保存三项 UUID 及状态，旧库在内存补表，随下一次写入持久化。提交异常时停止派发，重开检查真实状态。恢复过期副本可能缺失其后发生的操作，恢复后须由宿主暂停输出并核对外部结果。
- 开发前 `& ./tools/dev.ps1 verify -Module storage-sqlite -Offline` 通过，core 195、存储 93。PrivateActionJournalTest 离线 5 项通过，覆盖重开、并发、状态机、密文、落盘失败、容量与恢复。

## H · 2026-12-30 大批量与恢复实测

- 新增 `workspace.commitPages(List<PrivateWorkspace.InboxPage>)`，1 至 256 页整批按原顺序逐页检查代次和同版内容，全部通过后只保存一次。任一页失败则整批回滚。仅用于已完整取得且可以一起确认的页面，原 SyncService 仍逐页确认。首选把同批消息装入同一页。不要逐条写入或在界面线程运行。
- `& ./storage-sqlite/src/test/verify-load.ps1` 1 项通过。临时合成库使用 10,000 条 192 字节正文，首次入库 714 ms。追加相同 32 条，逐页 4458 ms，32 页合并提交 145 ms，直接一页 131 ms。累计快照大小分别为 105931904、3317796、3317796 字节，非硬盘实际写入量。三组关闭重开 144 至 155 ms，查询两页 202 至 252 ms，均核对 10032 条和各自的代次。共享机器单轮计时仅供参考。每次提交成本仍随整库增长，128 MiB 是快照硬上限，尚未验证接近上限的性能。
- `& ./storage-sqlite/src/test/verify-recovery.ps1` 临时子进程恢复 4 项通过。`& ./tools/dev.ps1 verify -Module storage-sqlite -Offline` 开发前后均成功，最终 core 168 项、storage-sqlite 93 项通过，零失败、错误和跳过。保留早期 v2 修复，补测未认领提醒同任务版本调整提前量。未操作实际或演示库。

## G · 显式加密备份

- 用户指定未占用目标后在后台调用 `workspace.exportBackup(destination)`，复制已持久化且与打开时指纹匹配的最新密文。原工作区后续更新不影响副本。密钥不随备份导出，恢复仍需要原 AES-256 密钥。未配置任何自动导出。
- `PrivateWorkspace.verifyBackup(file,key)` 仅读取，无需现存工作区，不建库或锁文件。验证格式和认证标签，内存恢复后核对表结构、完整性及外键。异常抛出，禁止用空库替代。
- 先在目标同目录创建密文临时文件，完成并强制写出后才发布。Windows 在受限目录不能创建硬链接，改用同目录不覆盖移动，其他文件系统采用新建硬链接，无法支持时明确失败。3 项专项测试通过，含错误密钥、文件损坏、重开、竞争同一目标、已占用路径和预先中断。未模拟备份发布瞬间断电。

## F · 工作区元数据

- 原 metadata/putMetadata 继续可用。批量读取 `metadataBatch(Set<String> keys)` 返回 Metadata(version,values)，空集合可读版本；`updateMetadata(long expectedVersion, Map<String,String> changes, Set<String> removals)` 返回当前版本。全局元数据版本初值 0，内容变化加一，旧版冲突拒绝整批，收件箱和任务更新不影响版本。最多 64 个键，单值上限 1 MiB。先前无版本表的加密库在内存补建，有旧值从版本 1 开始，正常写入后持久化。
- `metadataPage(String prefix,Optional<MetadataCursor> after,int limit)` 按键有序，前缀按字面匹配，空前缀查全部。每页 1 至 64 项，游标只在当前打开实例和同一前缀有效。2 项专项测试通过，含原子增删、重开、过期版本、并发写、旧签名和分页。

## D · 多来源历史

- `new SqliteHistory(inboxFile)` 按 SQLite mode=ro 打开已有 v1/v2，不建库、迁移或修复。私有库用 `workspace.history()` 复用内存连接。传 `new SqliteHistory.Query(sources,fromInclusive,untilExclusive,search)` 和 `page(query,Optional.empty(),limit)`，使用返回的 next 续页。明确选择 1 至 128 个来源，每页 1 至 200 条，时间按 observedAt 最新优先，再按来源三元组和 localId 升序。标题正文按字面子串检索，SQLite lower 只对 ASCII 作大小写折叠。
- 比较 `generations(sources)` 与 Page.generations()，仅刷新变化来源，包含迟到记录与更正。相关来源代次变动使旧游标失效。未保存历史修订链，不能用 observedAt 当增量水位。4 项测试通过。EXPLAIN 验证候选扫描用联合主键前三列，正文回查用全键。每页只在 JVM 保留 limit+1 个候选，仍需扫描选中来源的时间键，关键词检索还需访问正文。未向只读库追加索引。

## E · 加密工作区

- `try (var workspace = new PrivateWorkspace(encryptedFile, key)) { ... }`。父目录由 01 建立、限制权限并按授权环境隔离。01 负责 Windows DPAPI、AES-256 密钥及来源授权绑定，凭据禁止入库。仓储入口为 `inbox()` 与 `tasks()`。用 `metadata(name)`、`putMetadata(name,value)` 访问决议或处理上下文，名称限 1 至 128 个英文字母、数字、点、冒号、横线和下划线，值 UTF-8 至多 1 MiB。各调用单独提交。
- 原 SQLite JDBC 版本不变，改为编译期可见。实测 serialize/deserialize 到另一内存连接后可扩容、写入并再次序列化。单连接串行，temp_store=MEMORY，主库和临时 SQL 数据均留在内存。新建及每次写提交后以 AES/GCM/NoPadding、随机 12 字节 nonce、128 位标签保存整个快照。版本头作为 AAD，同目录密文临时文件强制写出后原子替换。独占空 .lock 文件不删，关闭释放。异常库、错误密钥和检测到的外部变化均拒绝覆盖。保存失败则禁止继续读写，应关闭并重新打开，以真实已持久内容为准。
- 快照上限 128 MiB，读写需后台执行，内存峰值高于库大小。未覆盖硬件断电、系统分页或转储、旧合法密文整体替换、DPAPI 和 Windows 权限。无真实数据。4 项临时工作区实测通过，覆盖错误密钥、密文及版本损坏、重复打开、并发保存、重开、失败保护、主库隔离，文件未发现合成明文标记或 SQLite 头。

## C · 专注与应用时长

- `SqliteActivityStore(stateFile)` 用 `recordSession(id,start,end)` 或 `recordUsage(id,appAlias,start,end)` 记已结束的半开区间。应用仅用预先映射的本机别名，禁止标题、文件名和路径。UUID 全局独立，同内容重放返回 false，冲突抛 ConcurrentModificationException。
- `daily(fromDay,untilDay,zone)` 每次 1 至 366 天，返回含零值日期的 Day(date,focus,usage)。按当地日界切割，按真实经过时间计算。专注及每个应用内部合并重叠区间，应用间互不抵扣。`sessions(from,until)` 查询相交的完整保留会话。`purgeBefore(cutoff)` 返回删除和截短的条数，保留边界只前移，过期样本重放无法恢复已清理时长。逻辑删除不保证物理擦除。
- 存储 78 项通过，含跨午夜、夏令时、重叠、截断重放、别名限制和 SQLite 内存快照扩容实测。

## B · 提醒队列与回执

- `SqliteReminderStore(stateFile, clock)`。只传匿名业务键与 `Ref.task(uuid)` 或 `Ref.source(sourceKey)`。启动和任务修改后 `rescan(taskStore, lead)`，有截止的 OPEN、NEEDS_CONFIRMATION 按任务 ID 与版本补偿，终态或改期撤销旧待发。自动项使用 auto: 前缀。跨文件非原子，读取任务期间若分页失效请重扫，投递前应复核任务现状。
- 手动 `enqueue(key, ref, at)` 同键同参数重放返回 false，冲突拒绝。后台 `claim(duration)` 返回 Optional<Lease>，按可投递时间和键领取。租期至多一天。使用 `acknowledge(lease)`、`snooze(lease, until)`、`fail(lease)`，过期或已被接管返回 false。失败按领取次数从 30 秒指数退避至 1 小时。按键 `cancel(key)` 或 `receipt(key)`。保留终态回执防重。外部通知与本地回执之间仍可能重复投递，使用 lease.key() 作幂等键。
- 存储 74 项通过，含并发领取、超时接管、旧回执拒绝、重开、退避、改期、取消、重扫和失败回滚。

## A · 本地偏好和来源绑定

- 10:00 早期 v2 修复与测试均保留。开发前离线 verify 存储 66 项、core 99 项通过。A 阶段存储测试 70 项通过。A/B/C 共用单独状态文件，例如各自环境目录下的 local-state.db。传入主库会被拒绝，demo 与真实环境须由 01 传不同路径。未改主库结构。
- `SqlitePreferences(Path file)` 提供 `read(namespace)`、`replace(namespace, version, values)`、`update(namespace, version, changes, removals)`，返回不可变 Snapshot。初版 0，旧版本抛 ConcurrentModificationException。绑定独占命名空间，`bind(namespace, version, Optional<SourceKey>)` 配合静态 `binding(snapshot)`。清除后仍保留版本。
- 键、命名空间和绑定别名为 ASCII 字母起始，限字母数字点横线下划线共 64 字符。每空间至多 128 项，每值 UTF-8 至多 1024 字节。禁止控制字符和明显凭据。适合以匿名 ID 分空间保存决议状态。明文库不接收实际消息、身份或凭据，格式检查不能识别任意秘密，调用方只传已筛选的非敏感值。

## 2026-12-30 早期 v2 演示库兼容修复

- 早期 v2 与现行库同为 `user_version=2`，缺少分页标记表 `task_catalog`。此前构造仓储即报 `Incompatible SQLite table: task_catalog`。本轮只改存储层、测试及本交接文件，不改公共接口。
- `SqliteInboxStore(Path)` 和任务仓储共用原初始化入口。只读检查发现表完全不存在时，在 `BEGIN IMMEDIATE` 内重新核对版本、表和主键。缺表时再比对已知四张表和三个索引的建表语句，允许空白差异。匹配后补建单行随机标记，沿用 v2。既有来源、游标、条目、任务、版本和证据均保留。新的任务分页标记使早前保存的分页游标失效，重读任务首页即可。健康库重开时不更换标记。
- 未知结构、缺失其他必需对象、同名视图、字段不兼容或已有空标记表均拒绝自动修复。仅在迁移时严格匹配既有 DDL，不对业务记录做全库修复。若当前 v2 仅丢失了此元数据表，其余结构和早期 v2 完全一致，也会走同一补建流程。
- 前后执行 `& ./tools/dev.ps1 verify -Module storage-sqlite -Offline`。存储 62 → 66 项、上游 core 99 项均通过，0 失败、0 错误、0 跳过。补丁前用新回归复现了普通及并发打开异常。新增 4 项分别覆盖重开、任务及有序证据和游标保护，并发首次打开，拒绝不完整库和拒绝覆盖同名对象。仅用临时合成库，01 负责旧演示库副本和应用验收。没有待用户参与的阻塞。

2026-12-30 北京时间 01:55，原任务书及三批联调均已完成。开发前后均执行 `& ./tools/dev.ps1 verify -Module storage-sqlite -Offline`，第三批联调后常规构建成功，存储 62 项、上游 core 93 项，均为 0 失败、0 错误、0 跳过。阶段检查使用 `& ./tools/dev.ps1 test -Module storage-sqlite -Offline`。工作树仅改本模块，未暂存、未提交。

## 第三批联调 · 跨进程事务恢复

- 本轮前后常规离线 `verify` 均通过，存储均为 62 项，core 从 83 项增至 93 项。确认默认构建不会选中 `ProcessRecoveryChecks` 或启动其中的子进程。独立 4 项不计入上述 62 项。只新增了测试代码和显式测试脚本，更新本交接，未改自动化状态。
- 独立入口为 `& ./storage-sqlite/src/test/verify-recovery.ps1`，在仓库根目录用 PowerShell 7 执行。与模块构建共用 `target-storage-sqlite`，请串行运行。脚本只为本次进程设置测试筛选并恢复原值，清理旧构建报告后明确核对四项通过。实测输出 `STORAGE_RECOVERY_OK tests=4`，0 失败、0 错误、0 跳过。
- 临时测试 JVM 调用原 `SqliteInboxStore.commit` 或 `SqliteTaskRepository.save`。只在子 JVM 内代理 JDBC 语句，用同一连接核对写入完成。两个中断点分别在真正执行 COMMIT 前和 SQLite 成功提交但 JDBC 尚未返回仓储时。子进程写入独立阶段标记后自行立即终止，父测试同时检查标记和约定退出码。每个子进程最多等待 20 秒，异常清理仅针对本次启动的子进程，另限 5 秒。
- 提交前场景使用仅对子连接生效的小页缓存，确认临时库文件已经变化且回滚日志非空，再重开并核对旧状态。提交后场景确认新状态全部可见。两种场景都验证收件箱修订、新增行、来源代次、游标、状态、成功时刻，或任务版本、字段、证据顺序、翻页标记。核对另一来源或另一仓储没有被误改。每次恢复和重试后均通过 `integrity_check`、`foreign_key_check`。
- 收件箱确认丢失后旧代次被拒绝，重读后以新代次重放不会重复条目。任务按原版本重试返回相同快照，不重复写证据或推进版本。测试仅覆盖本机临时合成库、SQLite 默认回滚日志和子进程异常退出，未测试物理断电、硬盘故障、WAL 模式、真实库或真实窗口。两类提交各自原子，未跨两个事务提供联合提交。无正式代码、表结构、外部依赖或系统配置修改。

## 第二批联调 · 同版冲突

- 原有收件箱写入只核对了修订号。现在按完整来源键和本地键检查被跳过的写入。同版仅允许采集时间变化，继续保留首次采集时刻。类型、标题、正文、截止时刻或进度不同均整页回滚，直接调用 `InboxStore.commit` 得到脱敏的 `RevisionConflictException`。已有更高修订时仍可忽略旧记录。
- 同键多次出现时在当前页内按修订号稳定升序处理，防止高版本先写入覆盖待比对的旧版本。只在未写入时按完整联合主键回查，不读取全量收件箱。代次冲突优先按并发错误处理。回滚或资源清理失败时改抛存储异常，避免误认已可靠回滚。
- `SyncService` 在确认回滚后独立提交 `INVALID_DATA`，代次加一，沿用原游标和上次成功时间。重试仍有冲突则继续保留原进度，可信高版本到达后可恢复。任务和证据不受冲突页影响。保留 v2 结构，未修改已有测试断言。
- 接续前离线 `verify` 通过，存储 47 项、core 70 项。针对性测试修复前复现 9 项失败，修复后离线 `test` 通过，存储 60 项、core 80 项。合成数据覆盖跨页重开、乱序、各业务字段、同键跨来源、失败重试及高版本恢复。
- 最终离线 `verify` 通过，存储 62 项、core 83 项。新增 14 项存储冲突测试和 1 项同步恢复测试。`EXPLAIN QUERY PLAN` 确认回查使用联合索引全部四列。已验证同页先插入或先更新其他条目时均回滚，修正内容后能重试。未运行应用侧钉钉合成集成测试，交由 01 统一验收。实际平台同版内容变化仍须适配器提供可信新修订或恢复一致内容，存储不自行生成修订号。

## 第一批联调接续

- 01 已采纳公共接口建议，02 提供 `core.TaskStore`，04 通过 `org.quietcampus.storage.SqliteTaskRepository(Path file)` 接入。原有具体仓储保留，数据库仍为 v2，无额外迁移。
- 接续前离线 `verify` 通过，存储 37 项、core 46 项。适配阶段离线 `test` 通过，存储 42 项、core 49 项。新增 5 项覆盖新旧入口互读、重放和冲突、条件续页、跨库及临时文件副本隔离、失败回滚、游标脱敏与错误类型。
- `LocalTaskActionsSqliteTest` 新增 5 项，使用临时库与合成任务，覆盖完成、重复操作、重开、双窗口同时完成、证据编辑和完成竞争、同一目标但证据已变、待确认或取消及缺失任务保护。收件箱进度与来源未知状态保持不变。双窗口相同完成仅增加一个版本，不同编辑只保留一份完整提交。
- 01 现有 `DemoWorkspace`、`TaskUpdates` 的仓储接线与接口一致。状态切换使用 `new LocalTaskActions(tasks).setStatus(displayedTask, target)`，传入界面原先显示的完整任务。仅支持 OPEN 和 COMPLETED 互切，冲突时重新加载，不使用新版本强制覆盖。

## 01 集成入口

- 现有 `SqliteInboxStore(Path)` 和 `InboxStore` 签名不变。`SqliteTaskStore(Path)`、`TaskQuery`、`TaskPage` 均在 `org.quietcampus.storage`。已对照 `app.DemoWorkspace` 的调用，01 可沿用同路径双仓储、读版本再保存、游标失效后重读首页的方式。创建和访问仓储均有阻塞 I/O，应在后台线程进行。
- 通过 `TaskStore` 传递仓储。使用 `TaskStore.Snapshot`、`TaskStore.Query`、`TaskStore.Page` 和 `TaskStore.Cursor`，调用方只原样传递返回的游标。适配器在内部绑定规范化绝对路径，旧库复制出的副本也拒绝原游标。在同一路径重开可继续分页。数据库切换或任务集合变化时捕获 `ConcurrentModificationException`，丢弃已加载的旧页，从首页重新读取。错误游标实现或筛选不匹配时抛 `IllegalArgumentException`。
- 每次收件箱提交与任务保存各自原子，二者未合并到一个事务。先持久化来源，重启后可根据已有条目和稳定任务 UUID 恢复未完成的任务写入。任务来自整个本地库，可跨来源引用证据。不同使用环境要使用不同库文件。
- 04 未运行全工程、应用或界面验收，由 01 集成。未启动真实平台、外部模型或早课验证。

## 表结构与迁移风险

- 只使用 JUnit 临时库和合成数据。
- `PRAGMA user_version` 从 0（空库）经过 1（原 `sources`、`items`）到 2。v1 原表不重建，保留来源三元组、代次、游标、失败状态、成功时间、条目修订、正文与时间精度。新增 `tasks`、`task_evidence`、`task_catalog` 与查询索引。
- 迁移在 `BEGIN IMMEDIATE` 后复查版本，DDL 和版本号一起提交。未来版本、非空无版本文件、缺少 v1 必需列的库拒绝升级。DDL 冲突回滚后可排除冲突再重试。每个连接启用外键和 5 秒锁等待，存储错误上抛。
- 旧版程序无法重新打开 v2，未提供降级。集成前应在关闭写入后备份旧库及相关日志文件。此次未操作已有演示库或真实库。SQLite 仍是明文存储。
- 开工前离线 `verify` 通过，存储 4 项。迁移阶段上游 core 两个进行中的并发与事件测试失败，存储被跳过。限定 `org.quietcampus.storage.*Test` 后 9 项通过，含独立 v1 样本的逐字段核对和游标续写。后续模块 `test` 已恢复通过，core 33 项、存储 14 项。

## 任务与证据

`new SqliteTaskRepository(path)` 和收件箱传同一路径。通过 `save(task, 0)` 新建，`find(uuid)` 得到 `Optional<Snapshot>`，`save(edited, snapshot.version())` 更新。任务 UUID 独立，`tasks.version` 从 1 递增。相同版本或前一版本重试相同内容返回既有快照，不额外写证据。其他版本不匹配抛 `ConcurrentModificationException`，需重新读取并选择是否合并。

`task_evidence` 以任务 UUID 和从 0 开始的位置为主键，按列表原序保存完整 `ItemKey`。引用的 `items` 必须已入同库，缺失任一条会回滚整次任务保存。允许多个任务引用同一条目。证据指向最新条目，不保存历史正文或修订快照。手工任务允许空证据、无截止。任务完成和取消均不改来源进度。已验证创建、重放、编辑、失效版本拒绝、跨库隔离、缺失证据回滚及修复后重试。

## 分页查询

```java
TaskStore tasks = new SqliteTaskRepository(path);
var start = day.atStartOfDay(zone).toInstant();
var end = day.plusDays(1).atStartOfDay(zone).toInstant();
var query = new TaskStore.Query(Optional.of(Task.Status.OPEN), Optional.of(start), Optional.of(end));
var page = tasks.page(query, Optional.empty(), 50);
var visible = page.entries().stream().map(TaskStore.Snapshot::task).toList();
if (page.next().isPresent()) {
    var nextPage = tasks.page(query, page.next(), 50);
}
```

- 传入 `LocalDate day` 和 `ZoneId zone`。左右边界均可单独省略，区间左闭右开。任一时间边界存在时排除无截止任务。使用 `TaskStore.Query.all()` 查询全部状态和时间。每页 1 至 200 项，按秒、纳秒、UUID 标准文本升序，无截止排在所有确定时刻之后。
- `tasks.due_second` 可空，`due_nano` 无截止时为 0。生成列 `sort_second` 将空值映射到大于 `Instant.MAX` 的排序值。按状态和全局时间查询分别使用 `tasks_by_status_due` 和 `tasks_by_due`。先在索引上选取一页加一条，再关联证据。无偏移量分页。
- `task_catalog` 单行随机标记随任务变动同事务更新。读标记和取页共用快照。跨库或任务集合已变时拒绝旧游标并抛 `ConcurrentModificationException`，请重读首页。筛选改变时主动丢弃游标。重开、原样重试、失败回滚和单独的收件箱写入不使游标过期。
- 分页阶段离线 `test` 通过，core 37 项、存储 20 项。实测同截止、无截止、跨日、纳秒、极值、重开续页、筛选与跨库保护。通过 `EXPLAIN QUERY PLAN` 验证两种任务选择均检索对应索引，无全量临时排序。

## 并发与故障恢复

- 两个独立实例同时首次建库并提交同一任务、并发升级 v1 后读取条目及关联任务、竞争同代收件箱页及同版本任务编辑均通过。冲突只保留一份完整提交，失败方可重读再提交。
- 触发器模拟第二条记录 SQL 失败，前一条的修订和游标一起回滚。事务中断时读取方只能看到上次提交，写入方保留中断标记并抛 `CancellationException`，重开后能继续写入。中断检查位于事务边界，不保证立即打断进行中的 SQLite 原生调用。
- 并发阶段离线 `test` 通过，core 41 项、存储 26 项。此阶段测试为同进程多连接，跨进程退出另见第三批联调。

## 打开和版本保护

- 复现并修复了列名相同但缺少联合主键的 v1 误升级、v2 缺表误打开和已持有的实例继续读写未来版本三个问题。构造时核对必需列与主键，后续在每个读写事务内核对版本。未做全库内容扫描。
- 并发建库曾出现一次 Windows `SQLITE_CANTOPEN`。本机驱动对普通新路径会先创建、删除探测文件。使用路径生成的编码 `file:` URI，直接由 SQLite 处理首次建库。已用含中文、空格、百分号和井号的临时路径验证，旧式连接仍读到同一文件。离线 `test` 通过，core 43 项、存储 30 项。

## 模块内联调

- 八个独立来源同时首开同一临时库，使用相同范围名和条目本地键，各自写入后逐条核对来源进度和任务证据。使用 `core.SyncService.pullOnce`、固定时钟和合成输入跑通首次分页、登录失效、拉取中断、重新打开和重叠补拉，来源新修订不覆盖本地完成状态。离线 `test` 通过，core 43 项、存储 32 项。

## 页容量与部分写入

- 用 201 条任务核对每页上限 200 的续页和多种状态、大量相同截止时刻的筛选，结果与 Java 内存排序一致。
- 临时触发器复现 SQLite 忽略证据行但未报错的情形。核对任务、证据增删受影响行数，无变化的证据不重写。收件箱仅在已存在内容一致的同版或更新版本时允许跳过，其他忽略写入连同游标回滚。离线 `test` 通过，core 46 项、存储 36 项。
- 提交失败验证使用独立读事务持有共享锁，仅在测试写连接将等待设为零。确认写入已执行且最终提交返回 `SQLITE_BUSY`，原快照保持不变，释放读锁后重试成功。生产连接仍等待最多 5 秒的锁竞争，整次调用没有固定时限。

## 待协调

无阻塞，无需用户参与。


## 12 月 30 日 · 私聊与群聊的原始发送时间

- 01 将 PrivateMessageStore 接入 PrivateWorkspace。history(source) 一致读取当前修订及其事实。commit(source, next, entries) 将一页消息、该修订的发送时间和可选标记、同步游标放入同一事务，随后加密保存。旧密文在内存补表，明文演示库不增加该表。
- 同版已知事实冲突抛 RevisionConflictException，整页回滚。缺失标记保持未知，未采集到发送时间的旧记录不使用编辑时间推算。消息持久化和后续任务投影仍分两步。
- 离线核对包含旧库、重开与备份、同版冲突、乱序修订和来源隔离。存储模块 111 项通过。
