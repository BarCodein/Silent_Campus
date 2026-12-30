package org.quietcampus.app;

import org.quietcampus.dingtalk.AttendanceCard;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** In-memory comparison for a bounded group observation. No card values leave this object. */
final class GroupCardObservation {
    enum Change { NEW, UPDATED, DUPLICATE, OLD, CONFLICT }
    record Result(Change change, AttendanceCard hint) {}
    private final SourceKey source;
    private final Instant start;
    private final Instant end;
    private final Map<ItemKey, RawItem> latest = new HashMap<>();
    private final Map<ItemKey, Instant> created = new HashMap<>();
    private final Map<ItemKey, Long> conflicts = new HashMap<>();

    GroupCardObservation(SourceKey source, Instant start, Instant end) {
        this.source = Objects.requireNonNull(source);
        if (!start.isBefore(end)) throw new IllegalArgumentException();
        this.start = start;
        this.end = end;
    }

    boolean active(Instant now) {
        return !now.isBefore(start) && now.isBefore(end);
    }

    int count() { return latest.size(); }

    Result observe(RawItem item, Instant sent) {
        if (!item.key().source().equals(source) || !active(sent) || sent.isAfter(item.observedAt())) {
            throw new IllegalArgumentException("Outside observation scope");
        }
        var hint = AttendanceCard.classify(item, DwsBinding.Kind.GROUP);
        var old = latest.get(item.key());
        if (old == null) {
            created.put(item.key(), sent);
            latest.put(item.key(), item);
            return new Result(Change.NEW, hint);
        }
        if (item.revision() < old.revision()) return new Result(Change.OLD, hint);
        if (!sent.equals(created.get(item.key())) || (old.revision() == item.revision()
                && !(item.title().equals(old.title()) && item.body().equals(old.body())))) {
            var previous = conflicts.put(item.key(), item.revision());
            return new Result(Objects.equals(previous, item.revision()) ? Change.DUPLICATE : Change.CONFLICT, hint);
        }
        if (old.revision() == item.revision()) return new Result(Change.DUPLICATE, hint);
        latest.put(item.key(), item);
        return new Result(Change.UPDATED, hint);
    }
}
