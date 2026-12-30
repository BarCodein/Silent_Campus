package org.quietcampus.storage;

import org.quietcampus.core.RevisionConflictException;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static org.quietcampus.storage.SqliteInboxStore.bindSource;

/** Message facts are optional on old rows and valid only for the exact stored revision. */
public final class PrivateMessageStore {
    private final SqliteDatabase db;

    public PrivateMessageStore(PrivateWorkspace workspace) {
        db = workspace.database();
    }

    public record Facts(Instant sentAt, Optional<Boolean> outgoing, Optional<Boolean> mentioned,
                        Optional<String> senderAlias) {
        public Facts {
            Objects.requireNonNull(sentAt);
            Objects.requireNonNull(outgoing);
            Objects.requireNonNull(mentioned);
            senderAlias.ifPresent(alias -> {
                if (!alias.matches("[a-zA-Z0-9_-]{1,128}")) throw new IllegalArgumentException("Invalid alias");
            });
        }

        private Facts merge(Facts incoming) {
            if (!sentAt.equals(incoming.sentAt)) throw new RevisionConflictException();
            return new Facts(sentAt, combine(outgoing, incoming.outgoing), combine(mentioned, incoming.mentioned),
                    combine(senderAlias, incoming.senderAlias));
        }

        private static <T> Optional<T> combine(Optional<T> saved, Optional<T> incoming) {
            if (saved.isPresent() && incoming.isPresent() && !saved.equals(incoming)) {
                throw new RevisionConflictException();
            }
            return saved.isPresent() ? saved : incoming;
        }

        @Override public String toString() { return "Facts[redacted]"; }
    }

    public record Message(RawItem item, Facts facts) {
        public Message {
            if (item.kind() != RawItem.Kind.MESSAGE || facts.sentAt().isAfter(item.observedAt())) {
                throw new IllegalArgumentException("Invalid message facts");
            }
        }
        @Override public String toString() { return "Message[redacted]"; }
    }

    public record History(List<RawItem> items, Map<ItemKey, Facts> facts) {
        public History {
            items = List.copyOf(items);
            facts = Map.copyOf(facts);
        }
        @Override public String toString() { return "History[count=" + items.size() + "]"; }
    }

    static void prepare(Connection connection) throws SQLException {
        try (var sql = connection.createStatement()) {
            sql.execute("""
                    CREATE TABLE IF NOT EXISTS private_message_facts (
                        plugin TEXT NOT NULL, account TEXT NOT NULL, scope TEXT NOT NULL, local_id TEXT NOT NULL,
                        revision INTEGER NOT NULL, sent_at TEXT NOT NULL,
                        outgoing INTEGER CHECK(outgoing IN (0,1)), mentioned INTEGER CHECK(mentioned IN (0,1)),
                        sender_alias TEXT,
                        PRIMARY KEY(plugin, account, scope, local_id),
                        FOREIGN KEY(plugin, account, scope, local_id)
                            REFERENCES items(plugin, account, scope, local_id)
                    ) STRICT""");
            sql.executeQuery("""
                    SELECT plugin,account,scope,local_id,revision,sent_at,outgoing,mentioned,sender_alias
                    FROM private_message_facts LIMIT 0""").close();
        }
    }

    public History history(SourceKey source) {
        return db.read(connection -> {
            var items = SqliteInboxStore.loadItems(connection, source);
            var facts = new HashMap<ItemKey, Facts>();
            try (var query = connection.prepareStatement("""
                    SELECT local_id,sent_at,outgoing,mentioned,sender_alias
                    FROM private_message_facts JOIN items USING(plugin,account,scope,local_id,revision)
                    WHERE plugin=? AND account=? AND scope=?""")) {
                bindSource(query, source);
                try (var rows = query.executeQuery()) {
                    while (rows.next()) facts.put(new ItemKey(source, rows.getString("local_id")), decode(rows));
                }
            }
            return new History(items, facts);
        });
    }

    private static Optional<Boolean> flag(ResultSet row, String name) throws SQLException {
        int value = row.getInt(name);
        if (row.wasNull()) return Optional.empty();
        if (value != 0 && value != 1) throw new IllegalStateException("Invalid stored flag");
        return Optional.of(value == 1);
    }

    private static Facts decode(ResultSet row) throws SQLException {
        return new Facts(Instant.parse(row.getString("sent_at")), flag(row, "outgoing"), flag(row, "mentioned"),
                Optional.ofNullable(row.getString("sender_alias")));
    }

    private record Version(ItemKey key, long revision) {}

    /** Cursor, items and facts are confirmed together. No stale or conflicting metadata can advance the cursor. */
    public void commit(SourceKey source, SourceState next, List<Message> page) {
        var entries = List.copyOf(page);
        var details = new HashMap<Version, Facts>();
        for (var entry : entries) {
            var item = entry.item();
            if (!source.equals(item.key().source())) throw new IllegalArgumentException("Mixed sources");
            details.merge(new Version(item.key(), item.revision()), entry.facts(), Facts::merge);
        }
        var ordered = SqliteInboxStore.orderedPage(entries.stream().map(Message::item).toList());
        db.write(connection -> {
            SqliteInboxStore.writePage(connection, source, next, ordered);
            try (var check = connection.prepareStatement("""
                    SELECT i.revision AS current_revision, f.revision AS recorded_revision,
                           f.sent_at, f.outgoing, f.mentioned, f.sender_alias
                    FROM items i LEFT JOIN private_message_facts f USING(plugin,account,scope,local_id)
                    WHERE i.plugin=? AND i.account=? AND i.scope=? AND i.local_id=?""");
                 var save = connection.prepareStatement("""
                    INSERT INTO private_message_facts
                        (plugin,account,scope,local_id,revision,sent_at,outgoing,mentioned,sender_alias)
                    VALUES (?,?,?,?,?,?,?,?,?)
                    ON CONFLICT(plugin,account,scope,local_id) DO UPDATE SET revision=excluded.revision,
                        sent_at=excluded.sent_at,outgoing=excluded.outgoing,mentioned=excluded.mentioned,
                        sender_alias=excluded.sender_alias""")) {
                bindSource(check, source);
                bindSource(save, source);
                for (var item : ordered) {
                    var facts = details.get(new Version(item.key(), item.revision()));
                    check.setString(4, item.key().localId());
                    try (var row = check.executeQuery()) {
                        if (!row.next()) throw new IllegalStateException("Missing message");
                        if (row.getLong("recorded_revision") == item.revision() && !row.wasNull()) {
                            var existing = decode(row);
                            facts = existing.merge(facts);
                            if (existing.equals(facts)) continue;
                        }
                        if (row.getLong("current_revision") != item.revision()) continue;
                    }
                    save.setString(4, item.key().localId());
                    save.setLong(5, item.revision());
                    save.setString(6, facts.sentAt().toString());
                    bindFlag(save, 7, facts.outgoing());
                    bindFlag(save, 8, facts.mentioned());
                    save.setString(9, facts.senderAlias().orElse(null));
                    if (save.executeUpdate() != 1) throw new IllegalStateException("Missing message facts");
                }
            }
            return null;
        });
    }

    private static void bindFlag(PreparedStatement sql, int index, Optional<Boolean> value) throws SQLException {
        if (value.isEmpty()) sql.setNull(index, java.sql.Types.INTEGER);
        else sql.setInt(index, value.get() ? 1 : 0);
    }
}
