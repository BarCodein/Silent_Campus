package org.quietcampus.storage;

import org.quietcampus.domain.SourceKey;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import static org.quietcampus.storage.LocalStateDatabase.alias;

/** 非敏感偏好。账号和来源使用本机匿名别名，禁止持久化登录材料。 */
public final class SqlitePreferences {
    private static final Pattern SECRET = Pattern.compile(
            "(?i)bearer\\s+|(?:password|token|cookie|secret|api[_-]?key)\\s*[:=]|-----BEGIN .*PRIVATE KEY|://[^/]+@");
    private final LocalStateDatabase database;

    public SqlitePreferences(Path file) {
        database = new LocalStateDatabase(file, """
                CREATE TABLE IF NOT EXISTS namespaces (
                    name TEXT PRIMARY KEY, version INTEGER NOT NULL CHECK(version>0)
                ) STRICT""", """
                CREATE TABLE IF NOT EXISTS preferences (
                    namespace TEXT REFERENCES namespaces(name), key TEXT, value TEXT NOT NULL,
                    PRIMARY KEY(namespace, key)
                ) STRICT, WITHOUT ROWID""");
    }

    public record Snapshot(long version, Map<String, String> values) {
        public Snapshot {
            values = Map.copyOf(values);
        }

        @Override
        public String toString() {
            return "Preferences[version=" + version + ", count=" + values.size() + "]";
        }
    }

    public Snapshot read(String namespace) {
        alias(namespace);
        return database.read(connection -> load(connection, namespace));
    }

    public Snapshot replace(String namespace, long expectedVersion, Map<String, String> values) {
        return save(namespace, expectedVersion, values, Set.of(), true);
    }

    public Snapshot update(String namespace, long expectedVersion, Map<String, String> changes,
                           Set<String> removals) {
        return save(namespace, expectedVersion, changes, removals, false);
    }

    /** 每个绑定独占一个命名空间。清除时传 Optional.empty()，版本仍保留。 */
    public Snapshot bind(String namespace, long expectedVersion, Optional<SourceKey> source) {
        var values = source.map(key -> Map.of("plugin", alias(key.pluginId()), "account", alias(key.account()),
                "scope", alias(key.scope()))).orElse(Map.of());
        return replace(namespace, expectedVersion, values);
    }

    public static Optional<SourceKey> binding(Snapshot snapshot) {
        var values = snapshot.values();
        if (values.isEmpty()) {
            return Optional.empty();
        }
        if (!values.keySet().equals(Set.of("plugin", "account", "scope"))) {
            throw new IllegalStateException("Incomplete source binding");
        }
        return Optional.of(new SourceKey(alias(values.get("plugin")), alias(values.get("account")),
                alias(values.get("scope"))));
    }

    private Snapshot save(String namespace, long expected, Map<String, String> changes,
                          Set<String> removals, boolean replace) {
        alias(namespace);
        if (expected < 0 || changes.size() > 128 || removals.size() > 128) {
            throw new IllegalArgumentException("Invalid preference request");
        }
        var patch = Map.copyOf(changes);
        var removed = Set.copyOf(removals);
        for (var key : removed) {
            if (patch.containsKey(alias(key))) {
                throw new IllegalArgumentException("Conflicting preference update");
            }
        }
        return database.write(connection -> {
            var old = load(connection, namespace);
            if (old.version() != expected) {
                throw new ConcurrentModificationException("Preferences changed");
            }
            var values = new HashMap<String, String>();
            if (!replace) {
                values.putAll(old.values());
                removed.forEach(values::remove);
            }
            values.putAll(patch);
            validate(values);
            if (values.equals(old.values())) {
                return old;
            }
            long version = Math.incrementExact(expected);
            try (var write = connection.prepareStatement("""
                    INSERT INTO namespaces(name, version) VALUES (?, ?)
                    ON CONFLICT(name) DO UPDATE SET version=excluded.version""");
                 var clear = connection.prepareStatement("DELETE FROM preferences WHERE namespace=?");
                 var insert = connection.prepareStatement("INSERT INTO preferences VALUES (?, ?, ?)")) {
                write.setString(1, namespace);
                write.setLong(2, version);
                clear.setString(1, namespace);
                if (write.executeUpdate() != 1 || clear.executeUpdate() != old.values().size()) {
                    throw new IllegalStateException("Incomplete preference write");
                }
                insert.setString(1, namespace);
                for (var entry : values.entrySet()) {
                    insert.setString(2, entry.getKey());
                    insert.setString(3, entry.getValue());
                    if (insert.executeUpdate() != 1) {
                        throw new IllegalStateException("Preference ignored");
                    }
                }
            }
            return new Snapshot(version, values);
        });
    }

    private static void validate(Map<String, String> values) {
        if (values.size() > 128) {
            throw new IllegalArgumentException("Too many preferences");
        }
        values.forEach((key, value) -> {
            alias(key);
            if (value.length() > 1024 || value.getBytes(StandardCharsets.UTF_8).length > 1024
                    || value.chars().anyMatch(Character::isISOControl) || SECRET.matcher(value).find()) {
                throw new IllegalArgumentException("Invalid preference value");
            }
        });
    }

    private static Snapshot load(Connection connection, String namespace) throws SQLException {
        try (var query = connection.prepareStatement("""
                SELECT n.version, p.key, p.value FROM namespaces n
                LEFT JOIN preferences p ON n.name=p.namespace WHERE n.name=?""")) {
            query.setString(1, namespace);
            var values = new HashMap<String, String>();
            long version = 0;
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    version = rows.getLong(1);
                    if (rows.getString(2) != null) {
                        values.put(rows.getString(2), rows.getString(3));
                    }
                }
            }
            return new Snapshot(version, values);
        }
    }
}
