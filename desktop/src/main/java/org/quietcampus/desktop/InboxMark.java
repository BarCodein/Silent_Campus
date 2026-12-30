package org.quietcampus.desktop;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** 已读和归档仅在本地生效。followUp 只填处理器确认可编辑的人工跟进，自动关联从任务证据读取。 */
public record InboxMark(boolean read, boolean archived, Optional<UUID> followUp, long version) {
    public InboxMark {
        Objects.requireNonNull(followUp);
        if (version < 0) {
            throw new IllegalArgumentException("Invalid inbox mark version");
        }
    }

    public InboxMark(boolean read, boolean archived, Optional<UUID> followUp) {
        this(read, archived, followUp, 0);
    }

    public InboxMark(boolean read, boolean archived) {
        this(read, archived, Optional.empty());
    }

    public static InboxMark unread() { return new InboxMark(false, false); }

    @Override
    public String toString() { return "InboxMark[redacted]"; }
}
