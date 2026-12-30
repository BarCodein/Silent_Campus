package org.quietcampus.core;

import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;

class RuleFixture {
    static final Instant NOW = Instant.parse("2026-12-30T02:00:00Z");
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    static final Clock CLOCK = Clock.fixed(NOW, ZONE);
    static final SourceKey FIRST = new SourceKey("offline", "a", "class");
    static final SourceKey SECOND = new SourceKey("offline", "a", "course");
    static final ItemKey A = new ItemKey(FIRST, "card");
    static final ItemKey B = new ItemKey(SECOND, "card");
    static final MessageContext EMPTY = MessageContext.empty();
    static final MessageContext TEACHER = new MessageContext(false, false, true, false, Optional.of("math"),
            Optional.of(NOW), Optional.of("week1"));
    static final CampusRules RULES = new CampusRules(CLOCK);

    static RawItem message(String text) {
        return new RawItem(A, 1, RawItem.Kind.MESSAGE, "群消息", text, NOW, Optional.empty(), RawItem.Progress.UNKNOWN);
    }

    static RawItem work(ItemKey key, long revision, String title, Instant due) {
        return new RawItem(key, revision, RawItem.Kind.ASSIGNMENT, title, "请完成作业", NOW,
                Optional.ofNullable(due), RawItem.Progress.UNKNOWN);
    }
}
