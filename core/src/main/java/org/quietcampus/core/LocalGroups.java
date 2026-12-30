package org.quietcampus.core;

import org.quietcampus.domain.SourceKey;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.zip.CRC32;

/**
 * 用户本机标签。发送者只能是上游独立核实的匿名别名，没有可靠标识时传空。
 * 不接受消息正文或显示名推断身份。一个用户使用一个实例，按完整来源隔离。
 */
public final class LocalGroups {
    private static final int FORMAT = 0x51434701;
    private static final Labels EMPTY = new Labels(false, false, Optional.empty());
    private final Map<UUID, Labels> groups = new HashMap<>();

    public record Labels(boolean importantContact, boolean teacher, Optional<String> courseAlias) {
        public Labels {
            courseAlias = courseAlias.map(value -> {
                String cleaned = value.strip();
                if (cleaned.isEmpty() || cleaned.length() > 128 || cleaned.codePoints().anyMatch(Character::isISOControl)) {
                    throw new IllegalArgumentException("Invalid local course alias");
                }
                return cleaned;
            });
        }

        @Override
        public String toString() {
            return "Labels[redacted]";
        }
    }

    /** courseAlias 仅用于本机展示，绝不替代 context 中可用于自动合并的课程标识。 */
    public record Match(MessageContext context, Optional<String> courseAlias) {
        public Match {
            Objects.requireNonNull(context);
            Objects.requireNonNull(courseAlias);
        }

        @Override
        public String toString() {
            return "GroupMatch[redacted]";
        }
    }

    public LocalGroups() {}

    /** 只恢复同一用户解密并验证过的状态。损坏、重复或不兼容时拒绝整份状态。 */
    public LocalGroups(String state) {
        try {
            var bytes = Base64.getUrlDecoder().decode(state);
            if (bytes.length < 12) throw invalid();
            int length = bytes.length - Integer.BYTES;
            var crc = new CRC32();
            crc.update(bytes, 0, length);
            if ((int) crc.getValue() != ByteBuffer.wrap(bytes).getInt(length)) throw invalid();
            var in = new DataInputStream(new ByteArrayInputStream(bytes, 0, length));
            if (in.readInt() != FORMAT) throw invalid();
            int count = in.readInt();
            if (count < 0 || count > in.available() / 19) throw invalid();
            for (int i = 0; i < count; i++) {
                var key = new UUID(in.readLong(), in.readLong());
                int flags = in.readUnsignedByte();
                if (flags > 3) throw invalid();
                var alias = in.readUTF();
                var labels = new Labels((flags & 1) != 0, (flags & 2) != 0,
                        alias.isEmpty() ? Optional.empty() : Optional.of(alias));
                if (labels.equals(EMPTY) || groups.put(key, labels) != null) throw invalid();
            }
            if (in.available() != 0) throw invalid();
        } catch (IOException | IllegalArgumentException badState) {
            throw invalid();
        }
    }

    /** 空发送者用于私聊对端和来源级课程别名。无标签等同于删除当前绑定。 */
    public synchronized void assign(SourceKey source, Optional<String> verifiedSender, Labels labels) {
        var key = key(source, verifiedSender);
        if (Objects.requireNonNull(labels).equals(EMPTY)) groups.remove(key);
        else groups.put(key, labels);
    }

    public synchronized void remove(SourceKey source, Optional<String> verifiedSender) {
        groups.remove(key(source, verifiedSender));
    }

    /** 编辑页取当前绑定，不包含来源级继承或上游已有的标签。 */
    public synchronized Labels labels(SourceKey source, Optional<String> verifiedSender) {
        return groups.getOrDefault(key(source, verifiedSender), EMPTY);
    }

    public synchronized Match resolve(SourceKey source, Optional<String> verifiedSender, MessageContext base) {
        var channel = labels(source, Optional.empty());
        var sender = verifiedSender.isEmpty() ? EMPTY : labels(source, verifiedSender);
        // 群聊中的某一个重要联系人不能让同群其他发送者获得相同角色。
        boolean teacher = base.teacher() || sender.teacher() || base.privateChat() && channel.teacher();
        boolean important = base.importantContact() || sender.importantContact()
                || base.privateChat() && channel.importantContact();
        var context = new MessageContext(base.privateChat(), base.mentioned(), teacher, important,
                base.courseId(), base.sentAt(), base.trustedTaskId());
        return new Match(context, sender.courseAlias().or(channel::courseAlias));
    }

    /** 只存绑定摘要、标签和课程别名。编码和校验和不加密，须由宿主按用户加密认证后持久化。 */
    public synchronized String exportState() {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            out.writeInt(FORMAT);
            out.writeInt(groups.size());
            for (var entry : new TreeMap<>(groups).entrySet()) {
                out.writeLong(entry.getKey().getMostSignificantBits());
                out.writeLong(entry.getKey().getLeastSignificantBits());
                var labels = entry.getValue();
                out.writeByte((labels.importantContact() ? 1 : 0) | (labels.teacher() ? 2 : 0));
                out.writeUTF(labels.courseAlias().orElse(""));
            }
            var crc = new CRC32();
            crc.update(bytes.toByteArray());
            out.writeInt((int) crc.getValue());
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray());
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static UUID key(SourceKey source, Optional<String> verifiedSender) {
        if (verifiedSender.filter(String::isBlank).isPresent()) {
            throw new IllegalArgumentException("Expected verified sender alias");
        }
        return TaskFacts.digest("local-group-v1", source.pluginId(), source.account(), source.scope(),
                verifiedSender.orElse(""));
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid local group state");
    }
}
