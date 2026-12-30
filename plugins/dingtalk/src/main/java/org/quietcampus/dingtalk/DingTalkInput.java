package org.quietcampus.dingtalk;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static org.quietcampus.dingtalk.HistoryWindow.invalid;

/** Read-only adapter. The host supplies a transport and a snapshot of allowed source aliases. */
public final class DingTalkInput implements PullInput {
    /**
     * Invoked for each distinct version only after the complete page passed validation. This runs
     * before the inbox transaction. Stage by exact key and revision and publish only after commit.
     * A failed or cancelled pull may replay callbacks. Different sources can run concurrently.
     */
    @FunctionalInterface
    public interface MetadataSink {
        void accept(ItemKey key, long revision, HistoryReader.Metadata metadata)
                throws InputFailure, InterruptedException;
    }

    public static final String ID = "dingtalk";
    static final int MAX_LIVE_PAGE = 50;
    static final String CARD_TITLE = "钉钉互动卡片";
    private final HistoryReader reader;
    private final Set<SourceKey> allowed;
    private final Clock clock;
    private final Origin origin;
    private final Instant consentStart;
    private final MetadataSink sink;

    public DingTalkInput(HistoryReader reader, Set<SourceKey> allowed, Clock clock, Origin origin) {
        this(reader, allowed, clock, origin, null);
    }

    /** Personal mode starts at explicit enrollment and never asks for more than 24 hours of catch-up. */
    public DingTalkInput(HistoryReader reader, Set<SourceKey> allowed, Clock clock, Origin origin,
                         Instant consentStart) {
        this(reader, allowed, clock, origin, consentStart, (key, revision, metadata) -> {});
    }

    public DingTalkInput(HistoryReader reader, Set<SourceKey> allowed, Clock clock, Origin origin,
                         Instant consentStart, MetadataSink sink) {
        this.reader = Objects.requireNonNull(reader);
        this.allowed = Set.copyOf(allowed);
        this.clock = Objects.requireNonNull(clock);
        this.origin = Objects.requireNonNull(origin);
        this.consentStart = consentStart;
        this.sink = Objects.requireNonNull(sink);
        if (origin != Origin.LIVE && reader.requiresLiveAccount()) {
            throw new IllegalArgumentException("A live reader cannot supply demo data");
        }
        if (this.allowed.stream().anyMatch(s -> !ID.equals(s.pluginId()))) {
            throw new IllegalArgumentException("Unexpected source plugin");
        }
    }

    @Override
    public String id() { return ID; }

    @Override
    public int apiMajor() { return 1; }

    @Override
    public Origin origin() { return origin; }

    @Override
    public Page pull(SourceKey source, Optional<String> cursor) throws InputFailure, InterruptedException {
        if (!allowed.contains(source)) throw invalid();
        if (Thread.interrupted()) throw new InterruptedException();
        var at = clock.instant();
        long now = (consentStart == null ? at : at.truncatedTo(ChronoUnit.SECONDS)).toEpochMilli();
        var window = HistoryWindow.resume(source, reader.bindingTag(source), cursor, now);
        if (consentStart != null) {
            long start = consentStart.truncatedTo(ChronoUnit.SECONDS).toEpochMilli();
            if (consentStart.getNano() > 0) start += 1000;
            long floor = Math.max(start, now - Duration.ofDays(1).toMillis());
            if (floor >= now) throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            if (window.from() <= now - Duration.ofDays(1).toMillis() || window.from() < floor) {
                // A token is tied to its exact bounds. Never reuse one for an adjusted window.
                // Leave one scheduler budget for paging before the rolling 24-hour limit overtakes us.
                long lower = Math.max(floor, now - Duration.ofDays(1).minusMinutes(2).toMillis());
                window = new HistoryWindow(window.prefix(), lower, now, now, Optional.empty());
            }
        }
        var query = window.query(source);
        var batch = reader.read(query);
        if (Thread.interrupted()) throw new InterruptedException();
        if (batch == null || !source.equals(batch.source())
                || origin == Origin.LIVE && batch.messages().size() > MAX_LIVE_PAGE) throw invalid();
        var next = window.advance(batch);
        if (next.cursor().length() > 16384) throw invalid();
        record Revision(ItemKey key, long number) {}
        record Entry(RawItem item, HistoryReader.Metadata metadata) {}
        // The store compares each revision with persisted content before choosing the newest.
        // Collapsing by message ID here would hide a conflicting replay from an earlier page.
        var versions = new LinkedHashMap<Revision, Entry>();
        Instant observedAt = clock.instant();
        for (var message : batch.messages()) {
            var item = convert(query, message, observedAt);
            var incoming = new Entry(item, message.metadata());
            var version = new Revision(item.key(), item.revision());
            var same = versions.putIfAbsent(version, incoming);
            if (same != null && !same.equals(incoming)) throw invalid();
        }
        var page = new Page(versions.values().stream().map(Entry::item).toList(),
                Optional.of(next.cursor()), next.more());
        for (var entry : versions.values()) {
            if (Thread.interrupted()) throw new InterruptedException();
            try {
                sink.accept(entry.item().key(), entry.item().revision(), entry.metadata());
            } catch (RuntimeException failure) {
                // Never surface storage diagnostics or a platform key from the host's callback.
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
        }
        if (Thread.interrupted()) throw new InterruptedException();
        return page;
    }

    private static RawItem convert(HistoryReader.Query query, HistoryReader.Message message, Instant observedAt)
            throws InputFailure {
        if (!query.source().equals(message.source()) || message.id() == null || message.id().isBlank()
                || message.type() == null || message.text() == null || message.updatedAt() == null
                || message.metadata() == null || !message.metadata().createdAt().equals(message.createdAt())
                || message.createdAt().isBefore(query.fromInclusive())
                || !message.createdAt().isBefore(query.untilExclusive())) {
            throw invalid();
        }
        Instant revision = message.updatedAt().orElse(message.createdAt());
        if (revision.isBefore(message.createdAt()) || revision.isAfter(observedAt)) throw invalid();
        String title = switch (message.type()) {
            case TEXT -> "钉钉消息";
            case IMAGE -> "钉钉图片";
            case FILE -> "钉钉文件";
            case INTERACTIVE_CARD -> CARD_TITLE;
            case UNKNOWN -> "其他钉钉消息";
        };
        // Neither a check-in link nor another user's attendance record proves a personal task.
        return new RawItem(new ItemKey(query.source(), message.id()), revision.toEpochMilli(),
                RawItem.Kind.MESSAGE, title, message.text(), observedAt, Optional.empty(), RawItem.Progress.UNKNOWN);
    }
}
