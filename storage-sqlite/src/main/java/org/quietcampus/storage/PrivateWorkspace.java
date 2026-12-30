package org.quietcampus.storage;

import org.quietcampus.core.InboxStore;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.TaskStore;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.sqlite.SQLiteConnection;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/** 本地独占工作区。所有访问在同一个内存连接上串行执行，调用方负责密钥保管。 */
public final class PrivateWorkspace implements AutoCloseable {
    public static final int MAX_SNAPSHOT_BYTES = 128 * 1024 * 1024;
    public static final int MAX_PROCESSOR_BYTES = 24 * 1024 * 1024;
    private static final String LEGACY_PROCESSOR = "rules.state.v1";
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_.:-]{1,128}");
    private final Object cursorOwner = new Object();
    private final Session session;
    private final SqliteDatabase database;
    private final InboxStore inbox;
    private final TaskStore tasks;
    private final SqliteHistory history;

    /** 首次初始化可建库。已有授权绑定恢复时优先使用 openExisting。 */
    public PrivateWorkspace(Path encryptedFile, SecretKey key) {
        this(encryptedFile, key, false);
    }

    /** 必须存在可验证的密文，不能把文件缺失解释为空白工作区。 */
    public static PrivateWorkspace openExisting(Path encryptedFile, SecretKey key) {
        return new PrivateWorkspace(encryptedFile, key, true);
    }

    public static final class CapacityExceededException extends IllegalStateException {
        private CapacityExceededException() {
            super("Private workspace snapshot limit exceeded");
        }
    }

    private PrivateWorkspace(Path encryptedFile, SecretKey key, boolean existingOnly) {
        Path file = encryptedFile.toAbsolutePath().normalize();
        session = new Session(file, key, null, existingOnly);
        database = new SqliteDatabase(session);
        inbox = new SqliteInboxStore(database);
        tasks = new SqliteTaskRepository(file, database);
        history = new SqliteHistory(file, database);
    }

    SqliteDatabase database() {
        return database;
    }

    public InboxStore inbox() {
        return inbox;
    }

    public record InboxPage(SourceKey source, SourceState next, List<RawItem> items) {
        public InboxPage {
            Objects.requireNonNull(source);
            Objects.requireNonNull(next);
            items = List.copyOf(items);
        }

        @Override public String toString() {
            return "InboxPage[size=" + items.size() + "]";
        }
    }

    /** 仅供已完整取得的离线批次。全部代次按列表顺序校验，整批持久化一次后才可确认。 */
    public void commitPages(List<InboxPage> pages) {
        var batch = List.copyOf(pages);
        if (batch.isEmpty() || batch.size() > 256) {
            throw new IllegalArgumentException("Expected 1 to 256 pages");
        }
        database.write(connection -> {
            for (var page : batch) {
                SqliteInboxStore.writePage(connection, page.source(), page.next(),
                        SqliteInboxStore.orderedPage(page.items()));
            }
            return null;
        });
    }

    public TaskStore tasks() {
        return tasks;
    }

    public SqliteHistory history() {
        return history;
    }

    /** 由用户明确发起。目标必须尚不存在，密钥由宿主单独保管。 */
    public void exportBackup(Path destination) {
        session.exportBackup(destination.toAbsolutePath().normalize());
    }

    /** 仅读取指定密文，校验认证标签、结构、完整性与外键，不创建库或锁文件。 */
    public static void verifyBackup(Path file, SecretKey key) {
        inspect(file, key);
    }

    public record Health(long encryptedBytes, long sources, long items, long tasks, long evidence,
                         long metadata, long actions, long unresolvedActions) {}

    /** 校验已落盘密文与当前会话指纹，一致时返回持久化记录数。 */
    public Health health() {
        return session.health();
    }

    /** 只读检查。不需要打开工作区，旧格式只在内存中兼容。 */
    public static Health inspect(Path file, SecretKey key) {
        return inspectSnapshot(readSnapshot(file), key);
    }

    private static byte[] readSnapshot(Path file) {
        try {
            return EncryptedSnapshot.readFile(file.toAbsolutePath().normalize());
        } catch (IOException failure) {
            throw new IllegalStateException("Cannot read snapshot", failure);
        }
    }

    static Health inspectSnapshot(byte[] data, SecretKey key) {
        try (var verified = new Session(null, key, data, true);
             var sql = verified.memory.createStatement();
             var row = sql.executeQuery("""
                     SELECT (SELECT count(*) FROM sources), (SELECT count(*) FROM items),
                            (SELECT count(*) FROM tasks), (SELECT count(*) FROM task_evidence),
                            (SELECT count(*) FROM private_metadata), (SELECT count(*) FROM private_actions),
                            (SELECT count(*) FROM private_actions WHERE status IN ('PENDING','UNKNOWN'))""")) {
            if (!row.next()) throw new IllegalStateException("Snapshot counts unavailable");
            return new Health(data.length, row.getLong(1), row.getLong(2), row.getLong(3), row.getLong(4),
                    row.getLong(5), row.getLong(6), row.getLong(7));
        } catch (SQLException failure) {
            throw new IllegalStateException("Snapshot inspection failed", failure);
        }
    }

    /** 只发布刚刚通过验证的同一份密文，拒绝覆盖。恢复后由宿主决定何时切换。 */
    public static Health restoreBackup(Path backup, SecretKey key, Path destination) {
        if (Thread.currentThread().isInterrupted()) {
            throw new java.util.concurrent.CancellationException("Restore interrupted");
        }
        var data = readSnapshot(backup);
        var health = inspectSnapshot(data, key);
        try {
            EncryptedSnapshot.publish(data, destination.toAbsolutePath().normalize());
            return health;
        } catch (IOException failure) {
            throw new IllegalStateException("Snapshot restore failed", failure);
        }
    }

    public record Metadata(long version, Map<String, String> values) {
        public Metadata {
            values = Map.copyOf(values);
        }

        @Override public String toString() {
            return "Metadata[version=" + version + ", count=" + values.size() + "]";
        }
    }

    public static final class MetadataCursor {
        private final Object owner;
        private final String prefix;
        private final String last;
        private final long version;

        private MetadataCursor(Object owner, String prefix, String last, long version) {
            this.owner = owner;
            this.prefix = prefix;
            this.last = last;
            this.version = version;
        }

        @Override public String toString() {
            return "MetadataCursor[opaque]";
        }
    }

    public record MetadataPage(long version, Map<String, String> values, Optional<MetadataCursor> next) {
        public MetadataPage {
            values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
        }

        @Override public String toString() {
            return "MetadataPage[version=" + version + ", count=" + values.size() + "]";
        }
    }

    /** 旧版本把规则状态放在普通元数据里。读取不触发迁移。 */
    public Optional<String> processorState() {
        return database.read(connection -> {
            try (var sql = connection.createStatement();
                 var row = sql.executeQuery("SELECT state FROM private_processor WHERE singleton=1")) {
                if (row.next()) {
                    byte[] bytes = row.getBytes(1);
                    try {
                        return Optional.of(StandardCharsets.UTF_8.newDecoder()
                                .decode(java.nio.ByteBuffer.wrap(bytes)).toString());
                    } catch (java.nio.charset.CharacterCodingException invalid) {
                        throw new IllegalStateException("Invalid processor state");
                    } finally {
                        Arrays.fill(bytes, (byte) 0);
                    }
                }
            }
            try (var query = connection.prepareStatement("SELECT value FROM private_metadata WHERE name=?")) {
                query.setString(1, LEGACY_PROCESSOR);
                try (var row = query.executeQuery()) {
                    return row.next() ? Optional.of(row.getString(1)) : Optional.empty();
                }
            }
        });
    }

    /** 由同一工作区唯一的 TaskProcessor 写入。以不透明 UTF-8 保存，不解读业务格式。 */
    public void putProcessorState(String state) {
        if (state.isEmpty() || state.length() > MAX_PROCESSOR_BYTES || !StandardCharsets.UTF_8.newEncoder().canEncode(state)) {
            throw new IllegalArgumentException("Invalid processor state");
        }
        byte[] bytes = state.getBytes(StandardCharsets.UTF_8);
        try {
            if (bytes.length > MAX_PROCESSOR_BYTES) throw new IllegalArgumentException("Processor state too large");
            database.write(connection -> {
                try (var save = connection.prepareStatement("""
                        INSERT INTO private_processor(singleton,state) VALUES (1,?)
                        ON CONFLICT(singleton) DO UPDATE SET state=excluded.state""");
                     var remove = connection.prepareStatement("DELETE FROM private_metadata WHERE name=?")) {
                    save.setBytes(1, bytes);
                    save.executeUpdate();
                    remove.setString(1, LEGACY_PROCESSOR);
                    if (remove.executeUpdate() == 1) advanceMetadata(connection, metadataVersion(connection));
                }
                return null;
            });
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    public Optional<String> metadata(String key) {
        return Optional.ofNullable(metadataBatch(Set.of(key)).values().get(key));
    }

    public Metadata metadataBatch(Set<String> keys) {
        var names = Set.copyOf(keys);
        if (names.size() > 64) {
            throw new IllegalArgumentException("Too many metadata keys");
        }
        names.forEach(PrivateWorkspace::validateName);
        return database.read(connection -> {
            var values = new HashMap<String, String>();
            try (var query = connection.prepareStatement("SELECT value FROM private_metadata WHERE name=?")) {
                for (String name : names) {
                    query.setString(1, name);
                    try (var row = query.executeQuery()) {
                        if (row.next()) {
                            values.put(name, row.getString(1));
                        }
                    }
                }
            }
            return new Metadata(metadataVersion(connection), values);
        });
    }

    public MetadataPage metadataPage(String prefix, Optional<MetadataCursor> after, int limit) {
        if (!prefix.isEmpty()) {
            validateName(prefix);
        }
        if (limit < 1 || limit > 64) {
            throw new IllegalArgumentException("Expected 1 to 64 metadata keys");
        }
        var cursor = after.orElse(null);
        if (cursor != null && !cursor.prefix.equals(prefix)) {
            throw new IllegalArgumentException("Metadata prefix changed");
        }
        return database.read(connection -> {
            long version = metadataVersion(connection);
            if (cursor != null && (cursor.owner != cursorOwner || version != cursor.version)) {
                throw new ConcurrentModificationException("Reload metadata");
            }
            var values = new LinkedHashMap<String, String>();
            Optional<MetadataCursor> next = Optional.empty();
            try (var query = connection.prepareStatement("""
                    SELECT name,value FROM private_metadata
                    WHERE name>=? AND name<? AND name>? ORDER BY name LIMIT ?""")) {
                query.setString(1, prefix);
                query.setString(2, prefix + (char) 127);
                query.setString(3, cursor == null ? "" : cursor.last);
                query.setInt(4, limit + 1);
                try (var rows = query.executeQuery()) {
                    while (rows.next()) {
                        if (values.size() == limit) {
                            next = Optional.of(new MetadataCursor(cursorOwner, prefix, values.lastEntry().getKey(), version));
                            break;
                        }
                        values.put(rows.getString(1), rows.getString(2));
                    }
                }
            }
            return new MetadataPage(version, values, next);
        });
    }

    /** 仅限本地业务决议与处理上下文，登录材料不得写入。 */
    public void putMetadata(String key, String value) {
        changeMetadata(-1, Map.of(key, value), Set.of());
    }

    public long updateMetadata(long expectedVersion, Map<String, String> changes, Set<String> removals) {
        if (expectedVersion < 0) {
            throw new IllegalArgumentException("Negative metadata version");
        }
        return changeMetadata(expectedVersion, Map.copyOf(changes), Set.copyOf(removals));
    }

    private long changeMetadata(long expected, Map<String, String> changes, Set<String> removals) {
        if (changes.size() + removals.size() > 64 || !Collections.disjoint(changes.keySet(), removals)) {
            throw new IllegalArgumentException("Invalid metadata patch");
        }
        removals.forEach(PrivateWorkspace::validateName);
        changes.forEach((key, value) -> {
            validateName(key);
            if (value.length() > 1048576 || value.getBytes(StandardCharsets.UTF_8).length > 1048576) {
                throw new IllegalArgumentException("Metadata too large");
            }
        });
        return database.write(connection -> {
            long version = metadataVersion(connection);
            if (expected >= 0 && expected != version) {
                throw new ConcurrentModificationException("Metadata changed");
            }
            if (changes.containsKey(LEGACY_PROCESSOR) && hasProcessor(connection)) {
                throw new IllegalStateException("Use putProcessorState for migrated state");
            }
            boolean changed = false;
            try (var remove = connection.prepareStatement("DELETE FROM private_metadata WHERE name=?");
                 var write = connection.prepareStatement("""
                    INSERT INTO private_metadata(name,value) VALUES (?,?)
                    ON CONFLICT(name) DO UPDATE SET value=excluded.value WHERE value<>excluded.value""")) {
                for (var key : removals) {
                    remove.setString(1, key);
                    changed |= remove.executeUpdate() == 1;
                }
                for (var pair : changes.entrySet()) {
                    write.setString(1, pair.getKey());
                    write.setString(2, pair.getValue());
                    changed |= write.executeUpdate() == 1;
                }
            }
            if (!changed) {
                return version;
            }
            return advanceMetadata(connection, version);
        });
    }

    private static long advanceMetadata(Connection connection, long version) throws SQLException {
        long next = Math.incrementExact(version);
        try (var update = connection.prepareStatement("UPDATE metadata_version SET version=? WHERE singleton=1")) {
            update.setLong(1, next);
            if (update.executeUpdate() != 1) throw new IllegalStateException("Missing metadata version");
        }
        return next;
    }

    private static boolean hasProcessor(Connection connection) throws SQLException {
        try (var sql = connection.createStatement();
             var row = sql.executeQuery("SELECT 1 FROM private_processor WHERE singleton=1")) {
            return row.next();
        }
    }

    private static long metadataVersion(Connection connection) throws SQLException {
        try (var sql = connection.createStatement();
             var row = sql.executeQuery("SELECT version FROM metadata_version WHERE singleton=1")) {
            if (!row.next()) {
                throw new IllegalStateException("Missing metadata version");
            }
            return row.getLong(1);
        }
    }

    private static void validateName(String key) {
        if (!NAME.matcher(key).matches()) {
            throw new IllegalArgumentException("Invalid metadata key");
        }
    }

    @Override public void close() {
        session.close();
    }

    private static final class Session implements SqliteDatabase.Backend, AutoCloseable {
        private SQLiteConnection memory;
        private EncryptedSnapshot disk;
        private boolean failed;

        Session(Path file, SecretKey key, byte[] snapshot, boolean existingOnly) {
            try {
                if (snapshot == null) {
                    disk = new EncryptedSnapshot(file, key);
                }
                memory = DriverManager.getConnection("jdbc:sqlite::memory:").unwrap(SQLiteConnection.class);
                try (var sql = memory.createStatement()) {
                    sql.execute("PRAGMA temp_store=MEMORY");
                    sql.execute("PRAGMA foreign_keys=ON");
                    sql.execute("PRAGMA trusted_schema=OFF");
                }
                byte[] bytes = snapshot == null ? disk.load() : EncryptedSnapshot.decrypt(snapshot, key);
                if (bytes == null) {
                    if (existingOnly) throw new IllegalStateException("Missing private workspace");
                    SqliteDatabase.transaction(memory, "BEGIN IMMEDIATE", connection -> {
                        Schema.migrate(connection);
                        try (var sql = connection.createStatement()) {
                            sql.execute("CREATE TABLE private_metadata(name TEXT PRIMARY KEY,value TEXT NOT NULL) STRICT");
                        }
                        return null;
                    });
                    prepareExtensions();
                    persist();
                } else {
                    try {
                        memory.deserialize("main", bytes);
                    } finally {
                        Arrays.fill(bytes, (byte) 0);
                    }
                    verify();
                    prepareExtensions();
                }
            } catch (IOException | SQLException | GeneralSecurityException | RuntimeException failure) {
                try {
                    close();
                } catch (RuntimeException cleanup) {
                    failure.addSuppressed(cleanup);
                }
                throw new IllegalStateException("Cannot open private workspace", failure);
            }
        }

        private void prepareExtensions() throws SQLException {
            prepareMetadata();
            PrivateActionJournal.prepare(memory);
            PrivateMessageStore.prepare(memory);
            try (var sql = memory.createStatement()) {
                sql.execute("""
                        CREATE TABLE IF NOT EXISTS private_processor (
                            singleton INTEGER PRIMARY KEY CHECK(singleton=1),
                            state BLOB NOT NULL CHECK(length(state) BETWEEN 1 AND %d)
                        ) STRICT""".formatted(MAX_PROCESSOR_BYTES));
                sql.executeQuery("SELECT singleton,state FROM private_processor LIMIT 0").close();
            }
            if (hasProcessor(memory)) {
                try (var query = memory.prepareStatement("SELECT 1 FROM private_metadata WHERE name=?")) {
                    query.setString(1, LEGACY_PROCESSOR);
                    try (var row = query.executeQuery()) {
                        if (row.next()) throw new IllegalStateException("Conflicting processor states");
                    }
                }
            }
        }

        // 兼容最初只有 private_metadata 的密文，下一次正常写入才更新磁盘格式。
        private void prepareMetadata() throws SQLException {
            try (var sql = memory.createStatement()) {
                try (var row = sql.executeQuery("SELECT 1 FROM sqlite_schema WHERE name='metadata_version'")) {
                    if (row.next()) {
                        metadataVersion(memory);
                        return;
                    }
                }
                sql.execute("""
                        CREATE TABLE metadata_version (
                            singleton INTEGER PRIMARY KEY CHECK(singleton=1),
                            version INTEGER NOT NULL CHECK(version>=0)
                        ) STRICT""");
                sql.execute("INSERT INTO metadata_version SELECT 1, EXISTS(SELECT 1 FROM private_metadata)");
            }
        }

        private void verify() throws SQLException {
            if (!Schema.ready(memory)) {
                throw new IllegalStateException("Incompatible private workspace");
            }
            try (var sql = memory.createStatement()) {
                sql.executeQuery("SELECT name,value FROM private_metadata LIMIT 0").close();
                try (var check = sql.executeQuery("PRAGMA integrity_check")) {
                    if (!check.next() || !"ok".equals(check.getString(1)) || check.next()) {
                        throw new IllegalStateException("Invalid private workspace");
                    }
                }
                try (var check = sql.executeQuery("PRAGMA foreign_key_check")) {
                    if (check.next()) {
                        throw new IllegalStateException("Invalid workspace references");
                    }
                }
            }
        }

        @Override public synchronized <T> T execute(String begin, SqliteDatabase.Operation<T> operation) {
            if (failed || memory == null) {
                throw new IllegalStateException("Private workspace unavailable");
            }
            boolean write = begin.equals("BEGIN IMMEDIATE");
            T result = SqliteDatabase.transaction(memory, begin, connection -> {
                T value = operation.run(connection);
                if (write) {
                    // 序列化包含空闲页。可预知的容量不足必须在内存 COMMIT 之前撤销。
                    try (var sql = connection.createStatement();
                         var row = sql.executeQuery(
                                 "SELECT page_count * page_size FROM pragma_page_count, pragma_page_size")) {
                        if (!row.next()) throw new IllegalStateException("Cannot determine workspace size");
                        if (row.getLong(1) > MAX_SNAPSHOT_BYTES) throw new CapacityExceededException();
                    }
                }
                return value;
            });
            if (write) {
                // 内存已提交。替换密文成功之前不向上游确认，失败后要求关闭重开。
                persist();
            }
            return result;
        }

        synchronized Health health() {
            if (failed || memory == null) throw new IllegalStateException("Private workspace unavailable");
            try {
                return disk.health();
            } catch (IOException | GeneralSecurityException failure) {
                throw new IllegalStateException("Workspace inspection failed", failure);
            }
        }

        synchronized void exportBackup(Path destination) {
            if (failed || memory == null) {
                throw new IllegalStateException("Private workspace unavailable");
            }
            try {
                disk.exportBackup(destination);
            } catch (IOException | GeneralSecurityException e) {
                throw new IllegalStateException("Backup export failed", e);
            }
        }

        private void persist() {
            failed = true;
            try {
                byte[] bytes = memory.serialize("main");
                try {
                    disk.save(bytes);
                } finally {
                    Arrays.fill(bytes, (byte) 0);
                }
                failed = false;
            } catch (IOException | SQLException | GeneralSecurityException e) {
                throw new IllegalStateException("Private workspace snapshot failed", e);
            }
        }

        @Override public synchronized void close() {
            failed = true;
            try (var snapshot = disk; var connection = memory) {
                disk = null;
                memory = null;
            } catch (SQLException | IOException e) {
                throw new IllegalStateException("Cannot close private workspace", e);
            }
        }
    }
}
