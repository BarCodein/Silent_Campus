package org.quietcampus.core;

import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;

import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.Collection;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.zip.CRC32;

/**
 * 收件箱本地状态。宿主从同一用户的私有加密库读取并原子比较、更新，不能用普通偏好或日志代替。
 * 每批至多读写 64 个分片，不为每条消息打开一次事务。只保存来源键摘要、修订和本地状态。
 */
public final class InboxMarks {
    public enum Action { READ, UNREAD, ARCHIVE, RESTORE }

    public record Mark(ItemKey key, long revision, long version, boolean read, boolean archived) {
        public Mark {
            Objects.requireNonNull(key);
            if (revision < 0 || version < 1) throw new IllegalArgumentException("Invalid message mark");
        }

        @Override public String toString() { return "InboxMark[redacted]"; }
    }

    public record Batch(long version, Map<String, String> values) {
        public Batch {
            if (version < 0) throw new IllegalArgumentException("Invalid metadata version");
            values = Map.copyOf(values);
        }

        @Override public String toString() { return "InboxBatch[size=" + values.size() + "]"; }
    }

    @FunctionalInterface
    public interface Reader {
        Batch read(Set<String> keys);
    }

    @FunctionalInterface
    public interface Writer {
        /** 必须原子比较整批版本。并发写入抛 ConcurrentModificationException，返回提交后的元数据版本。 */
        long update(long expectedVersion, Map<String, String> changes);
    }

    private record State(long revision, long version, boolean read, boolean archived) {
        static State from(Mark mark) {
            return new State(mark.revision(), mark.version(), mark.read(), mark.archived());
        }

        State apply(Action action) {
            boolean nextRead = switch (action) {
                case READ -> true;
                case UNREAD -> false;
                default -> read;
            };
            boolean nextArchived = switch (action) {
                case ARCHIVE -> true;
                case RESTORE -> false;
                default -> archived;
            };
            return read == nextRead && archived == nextArchived ? this
                    : new State(revision, Math.incrementExact(version), nextRead, nextArchived);
        }
    }

    private static final int FORMAT = 0x51494d01;
    private static final int ROW_BYTES = 33;
    private static final int MAX_ROWS = (786432 - 12) / ROW_BYTES; // 每个编码后的值至多 1 MiB
    private final Reader reader;
    private final Writer writer;

    public InboxMarks(Reader reader, Writer writer) {
        this.reader = Objects.requireNonNull(reader);
        this.writer = Objects.requireNonNull(writer);
    }

    /** 仅传已提交记录。高修订恢复未读且未归档。已过时的单独快照必须刷新。 */
    public synchronized Map<ItemKey, Mark> observe(Collection<RawItem> committed) {
        var revisions = new HashMap<ItemKey, RawItem>();
        for (var item : committed) {
            revisions.merge(item.key(), item, (old, next) -> {
                if (next.revision() == old.revision()) TaskFacts.Stamp.from(next).supersedes(TaskFacts.Stamp.from(old));
                return next.revision() > old.revision() ? next : old;
            });
        }
        return mutate(revisions.keySet(), (key, before) -> {
            long revision = revisions.get(key).revision();
            if (before == null) return new State(revision, 1, false, false);
            if (revision < before.revision()) throw conflict();
            if (revision == before.revision()) return before;
            return new State(revision, Math.incrementExact(before.version()), false, false);
        });
    }

    public Mark change(Mark expected, Action action) {
        return change(Set.of(expected), action).get(expected.key());
    }

    /** 操作按用户实际看到的 Mark 比较并整批提交。恢复仅解除归档，保留之前的阅读状态。 */
    public synchronized Map<ItemKey, Mark> change(Collection<Mark> displayed, Action action) {
        Objects.requireNonNull(action);
        var expected = new HashMap<ItemKey, State>();
        for (var mark : displayed) {
            var value = State.from(mark);
            var previous = expected.putIfAbsent(mark.key(), value);
            if (previous != null && !previous.equals(value)) throw conflict();
        }
        return mutate(expected.keySet(), (key, before) -> {
            var old = expected.get(key);
            var desired = old.apply(action);
            if (desired.equals(before)) return before;
            if (!old.equals(before)) throw conflict();
            return desired;
        });
    }

    private interface Edit {
        State next(ItemKey key, State before);
    }

    private Map<ItemKey, Mark> mutate(Set<ItemKey> keys, Edit edit) {
        if (keys.isEmpty()) return Map.of();
        var identities = new HashMap<ItemKey, UUID>();
        var names = new HashSet<String>();
        for (var key : keys) {
            UUID id = TaskFacts.key(key);
            names.add(name(id));
            identities.put(key, id);
        }
        var batch = reader.read(Set.copyOf(names));
        if (!names.containsAll(batch.values().keySet())) throw invalid();
        var buckets = new HashMap<String, Map<UUID, State>>();
        for (String name : names) {
            var value = batch.values().get(name);
            buckets.put(name, value == null ? new TreeMap<>() : decode(name, value));
        }
        var result = new HashMap<ItemKey, Mark>();
        var dirty = new HashSet<String>();
        identities.forEach((key, id) -> {
            String name = name(id);
            var bucket = buckets.get(name);
            State before = bucket.get(id);
            State next = edit.next(key, before);
            if (!next.equals(before)) {
                bucket.put(id, next);
                dirty.add(name);
            }
            result.put(key, new Mark(key, next.revision(), next.version(), next.read(), next.archived()));
        });
        if (!dirty.isEmpty()) {
            var changes = new HashMap<String, String>();
            for (var name : dirty) changes.put(name, encode(buckets.get(name)));
            if (writer.update(batch.version(), Map.copyOf(changes)) <= batch.version()) throw conflict();
        }
        return Map.copyOf(result);
    }

    private static String name(UUID id) {
        return "inbox.marks.v1." + (id.getMostSignificantBits() >>> 58);
    }

    private static String encode(Map<UUID, State> bucket) {
        if (bucket.size() > MAX_ROWS) throw new IllegalStateException("Inbox mark bucket full");
        var data = ByteBuffer.allocate(12 + bucket.size() * ROW_BYTES);
        data.putInt(FORMAT).putInt(bucket.size());
        bucket.forEach((id, value) -> {
            data.putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits());
            data.putLong(value.revision()).putLong(value.version());
            data.put((byte) ((value.read() ? 1 : 0) | (value.archived() ? 2 : 0)));
        });
        var crc = new CRC32();
        crc.update(data.array(), 0, data.position());
        data.putInt((int) crc.getValue());
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data.array());
    }

    private static Map<UUID, State> decode(String name, String value) {
        if (value.length() > 1048576) throw invalid();
        byte[] bytes;
        try {
            bytes = Base64.getUrlDecoder().decode(value);
        } catch (IllegalArgumentException malformed) {
            throw invalid();
        }
        var data = ByteBuffer.wrap(bytes);
        if (bytes.length < 12 || data.getInt() != FORMAT) throw invalid();
        int count = data.getInt();
        if (count < 1 || count > MAX_ROWS || bytes.length != 12 + count * ROW_BYTES) throw invalid();
        var crc = new CRC32();
        crc.update(bytes, 0, bytes.length - 4);
        if ((int) crc.getValue() != data.getInt(bytes.length - 4)) throw invalid();
        var bucket = new TreeMap<UUID, State>();
        for (int i = 0; i < count; i++) {
            var id = new UUID(data.getLong(), data.getLong());
            long revision = data.getLong();
            long version = data.getLong();
            byte flags = data.get();
            if (!name.equals(name(id)) || revision < 0 || version < 1 || flags < 0 || flags > 3) throw invalid();
            var previous = bucket.put(id, new State(revision, version, (flags & 1) != 0, (flags & 2) != 0));
            if (previous != null) throw invalid();
        }
        return bucket;
    }

    private static ConcurrentModificationException conflict() {
        return new ConcurrentModificationException("Inbox mark changed since display");
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid inbox mark state");
    }
}
