package org.quietcampus.yuketang;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.api.QuizInput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Explicitly constructed, read-only synthetic Yuketang entry point.
 * Construction performs no login, discovery, network access or external action.
 */
public final class YuketangPlugin implements PullInput, QuizDiscovery, AutoCloseable {
    public static final String ID = "yuketang";
    public static final int API_MAJOR = 1;

    private final YuketangTransport transport;
    private final Map<SourceKey, SourceBinding> bindingsBySource;
    private final Clock clock;
    private final ZoneId zone;
    private final EvidenceJournal evidence = new EvidenceJournal(20_000);
    private final LessonTracker lessons;
    private final Map<ItemKey, QuizRecord> quizRecords = new LinkedHashMap<>();
    // Preserve revision history, but only the last complete catalog grants passive preview access.
    private final Set<ItemKey> listed = new HashSet<>();
    private final Map<ItemKey, QuizLayout> quizLayouts = new LinkedHashMap<>();
    private final Map<QuizReadKey, QuizInput.Sheet> quizSheets = new LinkedHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Object lock = new Object();

    public YuketangPlugin(YuketangTransport transport, Collection<SourceBinding> allowedSources,
                          Clock clock, ZoneId zone) {
        this.transport = Objects.requireNonNull(transport);
        Objects.requireNonNull(allowedSources);
        Objects.requireNonNull(clock);
        this.zone = Objects.requireNonNull(zone);
        this.clock = clock.withZone(zone);
        Map<SourceKey, SourceBinding> map = new LinkedHashMap<>();
        for (SourceBinding binding : allowedSources) {
            Objects.requireNonNull(binding);
            if (map.put(binding.source(), binding) != null) {
                throw new IllegalArgumentException("Duplicate allowed source");
            }
        }
        if (map.isEmpty()) {
            throw new IllegalArgumentException("At least one allowed source is required");
        }
        this.bindingsBySource = Map.copyOf(map);
        this.lessons = new LessonTracker(map.values(), this.clock, evidence);
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int apiMajor() {
        return API_MAJOR;
    }

    @Override
    public Origin origin() {
        return Origin.DEMO;
    }

    public ZoneId zone() {
        return zone;
    }

    public List<Evidence> evidence() {
        synchronized (lock) {
            return evidence.snapshot();
        }
    }

    @Override
    public Page pull(SourceKey source, Optional<String> cursor) throws InputFailure, InterruptedException {
        Objects.requireNonNull(source);
        Objects.requireNonNull(cursor);
        synchronized (lock) {
            ensureOpen();
            checkInterrupted();
            SourceBinding binding = bindingsBySource.get(source);
            if (binding == null) {
                record(Evidence.Kind.HISTORY_LOG, Optional.empty(), Evidence.Outcome.REJECTED, 0);
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            Optional<String> pageToken = Optional.empty();
            if (cursor.isPresent()) {
                try {
                    pageToken = Optional.of(CursorCodec.decode(cursor.get(), binding, source));
                } catch (InputFailure invalid) {
                    record(Evidence.Kind.HISTORY_LOG, Optional.empty(), Evidence.Outcome.REJECTED, 0);
                    throw invalid;
                }
            }
            YuketangTransport.HistoryPage historyPage;
            try {
                historyPage = transport.fetchHistory(new YuketangTransport.HistoryRequest(binding, pageToken));
            } catch (InputFailure failure) {
                record(Evidence.Kind.HISTORY_LOG, Optional.empty(), Evidence.Outcome.FAILED, 0);
                throw failure;
            }
            checkInterrupted();
            Instant observedAt = clock.instant();
            HistoryPagePrepared prepared;
            try {
                prepared = prepareHistory(binding, source, pageToken, historyPage, observedAt);
            } catch (InputFailure invalid) {
                record(Evidence.Kind.HISTORY_LOG, Optional.empty(), Evidence.Outcome.REJECTED, 0);
                throw invalid;
            }
            checkInterrupted();
            String discoveryJson;
            try {
                discoveryJson = transport.fetchDiscovery(new YuketangTransport.DiscoveryRequest(binding));
            } catch (InputFailure failure) {
                record(Evidence.Kind.DISCOVERY, Optional.empty(), Evidence.Outcome.FAILED, 0);
                throw failure;
            }
            checkInterrupted();
            DiscoveryParser.Result discovery;
            try {
                discovery = DiscoveryParser.parse(discoveryJson);
            } catch (InputFailure invalid) {
                record(Evidence.Kind.DISCOVERY, Optional.empty(), Evidence.Outcome.REJECTED, 0);
                throw invalid;
            }
            checkInterrupted();
            List<RawItem> discoveryItems = new ArrayList<>();
            for (DiscoveryEntry entry : discovery.entries()) {
                if (binding.covers(entry.lesson())) {
                    discoveryItems.add(discoveryItem(binding, entry, observedAt));
                }
            }
            String catalogJson;
            try {
                catalogJson = transport.fetchQuizCatalog(new YuketangTransport.QuizCatalogRequest(binding));
            } catch (InputFailure failure) {
                record(Evidence.Kind.QUIZ_CATALOG, Optional.empty(), Evidence.Outcome.FAILED, 0);
                throw failure;
            }
            checkInterrupted();
            QuizCatalogParser.Result catalog;
            try {
                catalog = QuizCatalogParser.parse(catalogJson, binding);
            } catch (InputFailure invalid) {
                record(Evidence.Kind.QUIZ_CATALOG, Optional.empty(), Evidence.Outcome.REJECTED, 0);
                throw invalid;
            }
            checkInterrupted();
            QuizCatalogPlan catalogPlan;
            try {
                catalogPlan = planQuizCatalog(binding, catalog, observedAt);
            } catch (InputFailure invalid) {
                record(Evidence.Kind.QUIZ_CATALOG, Optional.empty(), Evidence.Outcome.REJECTED, 0);
                throw invalid;
            }
            checkInterrupted();
            lessons.applyDiscovery(binding, discovery.entries(), discovery.rejected());
            applyQuizPlan(binding, catalogPlan);
            if (prepared.unpublished()) {
                record(Evidence.Kind.HISTORY_LOG, Optional.empty(), Evidence.Outcome.UNPUBLISHED, 0);
            } else {
                record(Evidence.Kind.HISTORY_LOG, Optional.empty(), Evidence.Outcome.OK, prepared.items().size());
                if (prepared.endMarkerSeen()) {
                    record(Evidence.Kind.HISTORY_END_MARKER, Optional.empty(), Evidence.Outcome.OK, 0);
                }
            }
            if (catalogPlan.clearAll()) {
                record(Evidence.Kind.QUIZ_CATALOG, Optional.empty(), Evidence.Outcome.UNPUBLISHED, 0);
            } else {
                record(Evidence.Kind.QUIZ_CATALOG, Optional.empty(), Evidence.Outcome.OK,
                        catalogPlan.items().size());
            }
            if (catalogPlan.unpublishedCount() > 0) {
                record(Evidence.Kind.QUIZ_UNPUBLISHED, Optional.empty(), Evidence.Outcome.UNPUBLISHED,
                        catalogPlan.unpublishedCount());
            }
            if (catalogPlan.skipped() > 0) {
                record(Evidence.Kind.QUIZ_CATALOG, Optional.empty(), Evidence.Outcome.REJECTED,
                        catalogPlan.skipped());
            }
            Optional<String> nextCursor = prepared.nextToken()
                    .map(token -> CursorCodec.encode(token, binding, source));
            List<RawItem> items = new ArrayList<>(prepared.items());
            items.addAll(discoveryItems);
            items.addAll(catalogPlan.items());
            return new Page(items, nextCursor, prepared.hasMore());
        }
    }

    public DiscoveryResult applyDiscoverySnapshot(String json) throws InputFailure, InterruptedException {
        Objects.requireNonNull(json);
        synchronized (lock) {
            ensureOpen();
            checkInterrupted();
            DiscoveryParser.Result parsed;
            try {
                parsed = DiscoveryParser.parse(json);
            } catch (InputFailure invalid) {
                record(Evidence.Kind.DISCOVERY, Optional.empty(), Evidence.Outcome.REJECTED, 0);
                throw invalid;
            }
            checkInterrupted();
            return lessons.applyDiscovery(null, parsed.entries(), parsed.rejected());
        }
    }

    public ClassroomEventResult acceptEvent(String frameJson) throws InputFailure, InterruptedException {
        Objects.requireNonNull(frameJson);
        synchronized (lock) {
            ensureOpen();
            checkInterrupted();
            ClassroomEvent event;
            try {
                event = EventParser.parse(frameJson);
            } catch (InputFailure invalid) {
                record(Evidence.Kind.EVENT_RECEIVED, Optional.empty(), Evidence.Outcome.REJECTED, 1);
                throw invalid;
            }
            checkInterrupted();
            return lessons.acceptEvent(event);
        }
    }

    public Optional<LessonStateSnapshot> lessonState(LessonIdentity identity) {
        Objects.requireNonNull(identity);
        synchronized (lock) {
            return lessons.snapshot(identity);
        }
    }

    public List<Reminder> reminders() {
        synchronized (lock) {
            return lessons.reminders();
        }
    }

    public void connectionLost() {
        synchronized (lock) {
            ensureOpen();
            lessons.connectionLost();
        }
    }

    public void connectionRestored() {
        synchronized (lock) {
            ensureOpen();
            lessons.connectionRestored();
        }
    }

    @Override
    public Optional<QuizInput.Target> locate(RawItem selected) throws InputFailure, InterruptedException {
        Objects.requireNonNull(selected);
        synchronized (lock) {
            ensureOpen();
            checkInterrupted();
            SourceBinding binding = bindingsBySource.get(selected.key().source());
            if (binding == null) {
                record(Evidence.Kind.QUIZ_CATALOG, Optional.empty(), Evidence.Outcome.REJECTED, 1);
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            if (selected.kind() != RawItem.Kind.QUIZ) {
                return Optional.empty();
            }
            QuizRecord record = quizRecords.get(selected.key());
            if (!listed.contains(selected.key()) || record == null || record.entry().revision() != selected.revision()) {
                return Optional.empty();
            }
            if (!sameQuizBusiness(selected, record.item())) {
                record(Evidence.Kind.QUIZ_CATALOG, Optional.of(record.entry().lesson()),
                        Evidence.Outcome.REJECTED, 1);
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            if (!record.entry().previewSafe()) {
                return Optional.empty();
            }
            checkInterrupted();
            return Optional.of(new QuizInput.Target(selected.key(), selected.revision(),
                    record.entry().previewBatchId()));
        }
    }

    @Override
    public QuizInput.Sheet read(QuizInput.Target target) throws InputFailure, InterruptedException {
        Objects.requireNonNull(target);
        synchronized (lock) {
            ensureOpen();
            checkInterrupted();
            SourceBinding binding = bindingsBySource.get(target.item().source());
            if (binding == null) {
                record(Evidence.Kind.QUIZ_READ, Optional.empty(), Evidence.Outcome.REJECTED, 0);
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            QuizRecord record = quizRecords.get(target.item());
            if (!listed.contains(target.item()) || record == null || record.entry().revision() != target.revision()
                    || !record.entry().previewBatchId().equals(target.attemptId())
                    || !record.entry().previewSafe()) {
                Optional<LessonIdentity> lesson = record == null ? Optional.empty()
                        : Optional.of(record.entry().lesson());
                record(Evidence.Kind.QUIZ_READ, lesson, Evidence.Outcome.REJECTED, 0);
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            checkInterrupted();
            YuketangTransport.QuizPreviewPage page;
            try {
                page = transport.fetchQuizPreview(new YuketangTransport.QuizPreviewRequest(binding,
                        record.entry().quizId(), target.attemptId(), target.revision()));
            } catch (InputFailure failure) {
                record(Evidence.Kind.QUIZ_READ, Optional.of(record.entry().lesson()),
                        Evidence.Outcome.FAILED, 0);
                throw failure;
            }
            checkInterrupted();
            QuizPreviewParser.Parsed parsed;
            try {
                parsed = QuizPreviewParser.parse(page.metadataJson(), page.framesJson(), target, binding,
                        record.entry());
            } catch (InputFailure invalid) {
                record(Evidence.Kind.QUIZ_READ, Optional.of(record.entry().lesson()),
                        Evidence.Outcome.REJECTED, 0);
                throw invalid;
            }
            checkInterrupted();
            QuizReadKey readKey = new QuizReadKey(target.item(), target.revision(), target.attemptId());
            QuizInput.Sheet previous = quizSheets.get(readKey);
            if (previous != null && !previous.equals(parsed.sheet())) {
                record(Evidence.Kind.QUIZ_READ, Optional.of(record.entry().lesson()),
                        Evidence.Outcome.REJECTED, 0);
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            quizSheets.put(readKey, parsed.sheet());
            quizLayouts.put(target.item(), new QuizLayout(target.item(), target.revision(),
                    target.attemptId(), parsed.placements()));
            record(Evidence.Kind.QUIZ_READ, Optional.of(record.entry().lesson()), Evidence.Outcome.OK,
                    parsed.sheet().questions().size());
            return parsed.sheet();
        }
    }

    /** Latest successfully read layout for a quiz item; absent until a read succeeds. */
    public Optional<QuizLayout> quizLayout(ItemKey item) {
        Objects.requireNonNull(item);
        synchronized (lock) {
            return Optional.ofNullable(quizLayouts.get(item));
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        synchronized (lock) {
            transport.close();
        }
    }

    private HistoryPagePrepared prepareHistory(SourceBinding binding, SourceKey source,
                                               Optional<String> pageToken,
                                               YuketangTransport.HistoryPage page,
                                               Instant observedAt) throws InputFailure {
        if (page.explicitlyUnpublished()) {
            if (!page.recordsJson().isEmpty() || page.hasMore()) {
                throw WireJson.invalid();
            }
            Optional<String> next = validateNext(page.nextPageToken(), pageToken);
            return new HistoryPagePrepared(List.of(), next, false, true, false);
        }
        LinkedHashMap<String, RawItem> unique = new LinkedHashMap<>();
        for (String recordJson : page.recordsJson()) {
            HistoryLog log = HistoryLogParser.parse(recordJson, binding);
            RawItem item = new RawItem(new ItemKey(source, log.localId()), log.revision(),
                    RawItem.Kind.LESSON, log.title(), log.body(), observedAt, log.dueAt(), log.progress());
            RawItem previous = unique.get(item.key().localId());
            if (previous != null) {
                if (!sameHistoryBusiness(previous, item)) {
                    throw WireJson.invalid();
                }
                continue;
            }
            unique.put(item.key().localId(), item);
        }
        List<RawItem> items = List.copyOf(unique.values());
        if (page.hasMore()) {
            if (page.endMarkerSeen() || page.nextPageToken().isEmpty()
                    || !CursorCodec.isValidToken(page.nextPageToken().get())) {
                throw WireJson.invalid();
            }
            String next = page.nextPageToken().get();
            if (pageToken.isPresent() && next.equals(pageToken.get())) {
                throw WireJson.invalid();
            }
            return new HistoryPagePrepared(items, Optional.of(next), true, false, false);
        }
        if (!page.endMarkerSeen()) {
            throw WireJson.invalid();
        }
        Optional<String> next = validateNext(page.nextPageToken(), pageToken);
        return new HistoryPagePrepared(items, next, false, false, true);
    }

    private static Optional<String> validateNext(Optional<String> next, Optional<String> current)
            throws InputFailure {
        if (next.isEmpty()) {
            return Optional.empty();
        }
        String token = next.get();
        if (!CursorCodec.isValidToken(token)) {
            throw WireJson.invalid();
        }
        if (current.isPresent() && current.get().equals(token)) {
            throw WireJson.invalid();
        }
        return Optional.of(token);
    }

    private static boolean sameHistoryBusiness(RawItem left, RawItem right) {
        return left.kind() == right.kind()
                && left.revision() == right.revision()
                && left.title().equals(right.title())
                && left.body().equals(right.body())
                && left.dueAt().equals(right.dueAt())
                && left.progress() == right.progress();
    }

    private static RawItem discoveryItem(SourceBinding binding, DiscoveryEntry entry, Instant observedAt) {
        String localId = "lesson/" + binding.deployment() + "/" + binding.classId() + "/"
                + entry.lesson().lessonId() + "/discovery";
        return new RawItem(new ItemKey(binding.source(), localId), entry.revision(), RawItem.Kind.LESSON,
                entry.title(), "", observedAt, Optional.empty(), RawItem.Progress.UNKNOWN);
    }

    private QuizCatalogPlan planQuizCatalog(SourceBinding binding, QuizCatalogParser.Result catalog,
                                            Instant observedAt) throws InputFailure {
        if (catalog.unpublished()) {
            return new QuizCatalogPlan(true, List.of(), Map.of(), List.of(), 1, catalog.skipped());
        }
        Map<ItemKey, QuizRecord> upserts = new LinkedHashMap<>();
        List<RawItem> items = new ArrayList<>();
        List<ItemKey> removals = new ArrayList<>();
        int unpublishedCount = 0;
        for (QuizCatalogEntry entry : catalog.entries()) {
            ItemKey key = new ItemKey(binding.source(), entry.quizId());
            QuizRecord existing = quizRecords.get(key);
            if (entry.reviewState() == QuizCatalogEntry.ReviewState.UNPUBLISHED) {
                unpublishedCount++;
                if (existing != null) {
                    removals.add(key);
                }
                continue;
            }
            RawItem item = new RawItem(key, entry.revision(), RawItem.Kind.QUIZ, entry.title(), "",
                    observedAt, entry.dueAt(), entry.progress());
            QuizRecord candidate = new QuizRecord(binding, entry, item);
            if (existing != null) {
                if (!existing.entry().lesson().lessonId().equals(entry.lesson().lessonId())) {
                    throw WireJson.invalid();
                }
                if (entry.revision() < existing.entry().revision()) {
                    throw WireJson.invalid();
                }
                if (entry.revision() == existing.entry().revision()
                        && !existing.sameBusiness(candidate)) {
                    throw WireJson.invalid();
                }
            }
            upserts.put(key, candidate);
            items.add(item);
        }
        return new QuizCatalogPlan(false, removals, upserts, items, unpublishedCount, catalog.skipped());
    }

    private void applyQuizPlan(SourceBinding binding, QuizCatalogPlan plan) {
        listed.removeIf(key -> key.source().equals(binding.source()));
        listed.addAll(plan.upserts().keySet());
        quizLayouts.keySet().removeIf(key -> key.source().equals(binding.source()) && !listed.contains(key));
        if (plan.clearAll()) {
            quizRecords.keySet().removeIf(key -> key.source().equals(binding.source()));
            quizLayouts.keySet().removeIf(key -> key.source().equals(binding.source()));
            quizSheets.keySet().removeIf(key -> key.item().source().equals(binding.source()));
        }
        for (ItemKey key : plan.removals()) {
            quizRecords.remove(key);
            quizLayouts.remove(key);
            quizSheets.keySet().removeIf(readKey -> readKey.item().equals(key));
        }
        for (Map.Entry<ItemKey, QuizRecord> update : plan.upserts().entrySet()) {
            ItemKey key = update.getKey();
            QuizRecord next = update.getValue();
            QuizRecord previous = quizRecords.put(key, next);
            if (previous == null || previous.entry().revision() != next.entry().revision()
                    || !previous.entry().previewBatchId().equals(next.entry().previewBatchId())) {
                quizLayouts.remove(key);
                quizSheets.keySet().removeIf(readKey -> readKey.item().equals(key));
            }
        }
    }

    private static boolean sameQuizBusiness(RawItem selected, RawItem cached) {
        return selected.kind() == cached.kind()
                && selected.revision() == cached.revision()
                && selected.title().equals(cached.title())
                && selected.body().equals(cached.body())
                && selected.dueAt().equals(cached.dueAt())
                && selected.progress() == cached.progress();
    }

    private void record(Evidence.Kind kind, Optional<LessonIdentity> lesson, Evidence.Outcome outcome, int count) {
        evidence.record(new Evidence(kind, clock.instant(), lesson, outcome, count));
    }

    private void ensureOpen() {
        if (closed.get()) {
            throw new IllegalStateException("Yuketang plugin is closed");
        }
    }

    private static void checkInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
    }

    private record HistoryPagePrepared(List<RawItem> items, Optional<String> nextToken, boolean hasMore,
                                       boolean unpublished, boolean endMarkerSeen) {
        private HistoryPagePrepared {
            items = List.copyOf(items);
            Objects.requireNonNull(nextToken);
        }
    }

    private record QuizRecord(SourceBinding binding, QuizCatalogEntry entry, RawItem item) {
        private QuizRecord {
            Objects.requireNonNull(binding);
            Objects.requireNonNull(entry);
            Objects.requireNonNull(item);
        }

        private boolean sameBusiness(QuizRecord other) {
            return binding.equals(other.binding) && entry.equals(other.entry)
                    && sameQuizBusiness(item, other.item);
        }
    }

    private record QuizReadKey(ItemKey item, long revision, String previewId) {
        private QuizReadKey {
            Objects.requireNonNull(item);
            Identifiers.require(previewId, "preview id");
        }
    }

    private record QuizCatalogPlan(boolean clearAll, List<ItemKey> removals,
                                   Map<ItemKey, QuizRecord> upserts, List<RawItem> items,
                                   int unpublishedCount, int skipped) {
        private QuizCatalogPlan {
            removals = List.copyOf(removals);
            upserts = Collections.unmodifiableMap(new LinkedHashMap<>(upserts));
            items = List.copyOf(items);
        }
    }
}
