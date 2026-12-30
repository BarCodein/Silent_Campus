package org.quietcampus.core;

import org.quietcampus.domain.Task;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.zip.CRC32;

import static org.quietcampus.core.TaskFacts.*;

/** 宿主转存用的版本化状态，无 Java 对象反序列化。校验和只检查传输损坏，加密认证交由宿主。 */
final class ProcessorState {
    private static final int INITIAL_FORMAT = 0x51435001;
    private static final int FORMAT = 0x51435002;
    private static final int MAX_BYTES = 16 * 1024 * 1024;
    final Map<UUID, History> tasks = new HashMap<>();
    final Map<UUID, UUID> owners = new HashMap<>();
    // 尚未产生任务就已撤销或完成的证据，阻止乱序重放将其重新创建。
    final Map<UUID, Stamp> inactive = new HashMap<>();
    // 规则变更时的历史修订水位。它与任务修订、提醒队列的送达回执彼此独立。
    final Map<UUID, Long> quietThrough = new HashMap<>();
    private String exported;

    void suppress(UUID key, long revision) {
        if (quietThrough.getOrDefault(key, -1L) < revision) {
            quietThrough.put(key, revision);
            exported = null;
        }
    }

    void retire(UUID key, Stamp stamp) {
        inactive.put(key, stamp);
        exported = null;
    }

    void remember(UUID id, History history) {
        exported = null;
        tasks.put(id, history);
        for (UUID key : history.facts().keySet()) {
            owners.put(key, id);
            inactive.remove(key);
        }
    }

    String export() {
        if (exported != null) return exported;
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            out.writeInt(FORMAT);
            out.writeInt(tasks.size());
            for (var entry : new TreeMap<>(tasks).entrySet()) {
                uuid(out, entry.getKey());
                var history = entry.getValue();
                out.writeLong(history.version());
                uuid(out, history.fields());
                out.writeUTF(history.status().name());
                out.writeBoolean(history.resolution().isPresent());
                if (history.resolution().isPresent()) {
                    var due = history.resolution().get().dueAt();
                    out.writeBoolean(due.isPresent());
                    if (due.isPresent()) instant(out, due.get());
                }
                out.writeInt(history.facts().size());
                for (var evidence : new TreeMap<>(history.facts()).entrySet()) {
                    uuid(out, evidence.getKey());
                    var fact = evidence.getValue();
                    stamp(out, fact.stamp());
                    out.writeUTF(fact.state().name());
                    out.writeBoolean(fact.uncertain());
                    out.writeBoolean(fact.urgent());
                    out.writeBoolean(fact.candidate());
                    out.writeInt(fact.dates().size());
                    for (var date : fact.dates()) instant(out, date);
                }
                checkSize(bytes);
            }
            out.writeInt(inactive.size());
            for (var entry : new TreeMap<>(inactive).entrySet()) {
                uuid(out, entry.getKey());
                stamp(out, entry.getValue());
                checkSize(bytes);
            }
            out.writeInt(quietThrough.size());
            for (var entry : new TreeMap<>(quietThrough).entrySet()) {
                uuid(out, entry.getKey());
                out.writeLong(entry.getValue());
                checkSize(bytes);
            }
            var crc = new CRC32();
            crc.update(bytes.toByteArray());
            out.writeInt((int) crc.getValue());
            checkSize(bytes);
            exported = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray());
            return exported;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    static ProcessorState restore(String encoded) {
        try {
            if (encoded.length() > 4 * ((MAX_BYTES + 2) / 3)) throw invalid();
            var bytes = Base64.getUrlDecoder().decode(encoded);
            if (bytes.length < 16 || bytes.length > MAX_BYTES) throw invalid();
            int length = bytes.length - Integer.BYTES;
            var crc = new CRC32();
            crc.update(bytes, 0, length);
            if ((int) crc.getValue() != ByteBuffer.wrap(bytes).getInt(length)) throw invalid();
            var in = new DataInputStream(new ByteArrayInputStream(bytes, 0, length));
            int format = in.readInt();
            if (format != INITIAL_FORMAT && format != FORMAT) throw invalid();
            var result = new ProcessorState();
            for (int i = count(in); i > 0; i--) {
                UUID id = uuid(in);
                long version = in.readLong();
                if (version < 1 || result.tasks.containsKey(id)) throw invalid();
                var fields = uuid(in);
                var status = Task.Status.valueOf(in.readUTF());
                Optional<Resolution> resolution = Optional.empty();
                if (in.readBoolean()) {
                    resolution = Optional.of(new Resolution(in.readBoolean() ? Optional.of(instant(in)) : Optional.empty()));
                }
                var facts = new HashMap<UUID, Fact>();
                for (int j = count(in); j > 0; j--) {
                    UUID key = uuid(in);
                    if (facts.containsKey(key) || result.owners.containsKey(key)) throw invalid();
                    var stamp = stamp(in);
                    var state = State.valueOf(in.readUTF());
                    boolean uncertain = in.readBoolean();
                    boolean urgent = in.readBoolean();
                    boolean candidate = in.readBoolean();
                    var dates = new ArrayList<Instant>();
                    for (int k = count(in); k > 0; k--) dates.add(instant(in));
                    facts.put(key, new Fact(stamp, state, List.copyOf(dates), uncertain, urgent, candidate));
                }
                if (facts.isEmpty()) throw invalid();
                result.remember(id, new History(version, fields, status, resolution, facts));
            }
            for (int i = count(in); i > 0; i--) {
                UUID key = uuid(in);
                if (result.owners.containsKey(key) || result.inactive.put(key, stamp(in)) != null) throw invalid();
            }
            if (format == FORMAT) {
                for (int i = count(in); i > 0; i--) {
                    UUID key = uuid(in);
                    long revision = in.readLong();
                    if (revision < 0 || result.quietThrough.put(key, revision) != null) throw invalid();
                }
            }
            if (in.available() != 0) throw invalid();
            if (format == FORMAT) result.exported = encoded;
            return result;
        } catch (IOException | DateTimeException | IllegalArgumentException badState) {
            throw invalid();
        }
    }

    private static void checkSize(ByteArrayOutputStream bytes) {
        if (bytes.size() > MAX_BYTES) throw new IllegalStateException("Task state exceeds limit");
    }

    private static int count(DataInputStream in) throws IOException {
        int count = in.readInt();
        if (count < 0 || count > in.available()) throw invalid();
        return count;
    }

    private static void stamp(DataOutputStream out, Stamp stamp) throws IOException {
        out.writeLong(stamp.revision());
        uuid(out, stamp.fingerprint());
    }

    private static Stamp stamp(DataInputStream in) throws IOException {
        long revision = in.readLong();
        if (revision < 0) throw invalid();
        return new Stamp(revision, uuid(in));
    }

    private static void uuid(DataOutputStream out, UUID id) throws IOException {
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
    }

    private static UUID uuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }

    private static void instant(DataOutputStream out, Instant value) throws IOException {
        out.writeLong(value.getEpochSecond());
        out.writeInt(value.getNano());
    }

    private static Instant instant(DataInputStream in) throws IOException {
        long seconds = in.readLong();
        int nano = in.readInt();
        if (nano < 0 || nano > 999_999_999) throw invalid();
        return Instant.ofEpochSecond(seconds, nano);
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid or unsupported task processor state");
    }
}
