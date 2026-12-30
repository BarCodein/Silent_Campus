package org.quietcampus.app;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.core.QuizReview;
import org.quietcampus.core.InboxStore;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.SourceRefresh;
import org.quietcampus.core.SyncScheduler;
import org.quietcampus.core.SyncService;
import org.quietcampus.dingtalk.DingTalkInput;
import org.quietcampus.dingtalk.DwsEvents;
import org.quietcampus.dingtalk.DwsHistoryReader;
import org.quietcampus.dingtalk.HistoryReader;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.storage.PrivateWorkspace;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** One refresh owner per selected source. Live plugins are constructed only after decrypting consent. */
final class PersonalSync implements AutoCloseable {
    private static final SyncScheduler.Limits LIMITS = new SyncScheduler.Limits(
            6, Duration.ofSeconds(95), 1, Duration.ofSeconds(1), Duration.ofSeconds(4));
    private final InboxStore inbox;
    private static ChatTrace diagnostics() {
        return new ChatTrace(Boolean.getBoolean("quietcampus.chatDiagnostics") ? System.err::println : null);
    }

    final ChatTrace trace;
    private final PluginCatalog catalog;
    private final SyncScheduler scheduler;
    private final SyncScheduler.Limits limits;
    private final Predicate<SourceKey> admission;
    private final Set<SourceKey> running = new HashSet<>();
    private final Map<SourceKey, SourceRefresh> active = new ConcurrentHashMap<>();
    private final Set<SourceKey> sources;
    private final ManagedChatInput chats;
    private ChatDirectory directory;
    private final CourseSources courses;
    private final CourseConnectorHost teaching;
    private final Set<SourceKey> reading = new HashSet<>();
    private final DwsEvents events;
    private final boolean practice;
    private final AtomicLong signals = new AtomicLong();
    private Consumer<SourceKey> listener;
    private boolean closed;

    static PersonalSync live(Path executable, PersonalVault.Profile profile, PrivateWorkspace db, Clock clock) {
        return live(executable, profile, db, clock, null);
    }

    static PersonalSync live(Path executable, PersonalVault.Profile profile, PrivateWorkspace db, Clock clock,
                             CourseConnectorHost teaching) {
        var scope = ChatScope.read(db, profile);
        var inbox = new DingTalkInbox(db);
        var input = new ManagedChatInput(scope, rows -> new DwsHistoryReader(executable, rows), clock, inbox);
        var directory = ChatDirectory.live(executable, clock, profile.bindings().values().iterator().next(), input::scope);
        return managed(input, inbox, clock, new DwsEvents(executable, scope.bindings()), teaching, directory);
    }

    static PersonalSync managed(ManagedChatInput input, DingTalkInbox inbox, Clock clock, DwsEvents events,
                                CourseConnectorHost teaching, ChatDirectory directory) {
        return managed(input, inbox, clock, events, teaching, directory, diagnostics());
    }

    static PersonalSync managed(ManagedChatInput input, DingTalkInbox inbox, Clock clock, DwsEvents events,
                                CourseConnectorHost teaching, ChatDirectory directory, ChatTrace trace) {
        var sync = new PersonalSync(input, input.scope().entries().keySet(), inbox, clock, events,
                LIMITS, null, CourseSources.NONE, teaching, trace);
        sync.directory = Objects.requireNonNull(directory);
        return sync;
    }

    ChatDirectory directory() { return directory; }
    ChatScope chatScope() { return chats.scope(); }

    synchronized void replaceChats(ChatScope next, Runnable save) {
        if (closed) throw new IllegalStateException("Closed workspace");
        var old = chatScope().entries().keySet();
        chats.replace(next, save);
        for (var key : old) {
            if (!next.entries().containsKey(key)) {
                setEnabled(key, false);
                sources.remove(key);
            }
        }
        if (events != null) events.replaceBindings(next.bindings());
        sources.addAll(next.entries().keySet());
    }

    static PersonalSync connected(HistoryReader reader, Set<SourceKey> sources, PrivateWorkspace db,
                                  Clock clock, Instant since, DwsEvents events, CourseConnectorHost teaching) {
        var inbox = new DingTalkInbox(db);
        var input = new DingTalkInput(reader, sources, clock, CampusPlugin.Origin.LIVE, since, inbox);
        return new PersonalSync(input, sources, inbox, clock, events, LIMITS, null, CourseSources.NONE, teaching);
    }

    static PersonalSync messages(HistoryReader reader, Set<SourceKey> sources, PrivateWorkspace db, Clock clock,
                                 CampusPlugin.Origin mode, Instant since, DwsEvents events) {
        return messages(reader, sources, db, clock, mode, since, events, LIMITS, null);
    }

    /** A bounded read can decline a new round before the scheduler touches the source state. */
    static PersonalSync messages(HistoryReader reader, Set<SourceKey> sources, PrivateWorkspace db, Clock clock,
                                 CampusPlugin.Origin mode, Instant since, DwsEvents events,
                                 SyncScheduler.Limits limits, Predicate<SourceKey> admission) {
        return messages(reader, sources, db, clock, mode, since, events, limits, admission, CourseSources.NONE);
    }

    static PersonalSync practice(HistoryReader reader, Set<SourceKey> sources, PrivateWorkspace db, Clock clock,
                                 CourseSources courses) {
        return practice(reader, sources, db, clock, courses, LIMITS);
    }

    static PersonalSync practice(HistoryReader reader, Set<SourceKey> sources, PrivateWorkspace db, Clock clock,
                                 CourseSources courses, SyncScheduler.Limits limits) {
        return messages(reader, sources, db, clock, CampusPlugin.Origin.DEMO, null, null, limits, null, courses);
    }

    private static PersonalSync messages(HistoryReader reader, Set<SourceKey> sources, PrivateWorkspace db, Clock clock,
                                         CampusPlugin.Origin mode, Instant since, DwsEvents events,
                                         SyncScheduler.Limits limits, Predicate<SourceKey> admission, CourseSources courses) {
        var inbox = new DingTalkInbox(db);
        var input = new DingTalkInput(reader, sources, clock, mode, since, inbox);
        return new PersonalSync(input, sources, inbox, clock, events, limits, admission, courses, null);
    }

    PersonalSync(DingTalkInput input, Set<SourceKey> sources, InboxStore inbox, Clock clock) {
        this(input, sources, inbox, clock, null, LIMITS, null, CourseSources.NONE, null);
    }

    private PersonalSync(org.quietcampus.api.PullInput input, Set<SourceKey> sources, InboxStore inbox, Clock clock,
                         DwsEvents events, SyncScheduler.Limits limits, Predicate<SourceKey> admission, CourseSources courses,
                         CourseConnectorHost teaching) {
        this(input, sources, inbox, clock, events, limits, admission, courses, teaching, diagnostics());
    }

    private PersonalSync(org.quietcampus.api.PullInput input, Set<SourceKey> sources, InboxStore inbox, Clock clock,
                         DwsEvents events, SyncScheduler.Limits limits, Predicate<SourceKey> admission, CourseSources courses,
                         CourseConnectorHost teaching, ChatTrace trace) {
        this.trace = trace;
        this.inbox = inbox;
        this.limits = Objects.requireNonNull(limits);
        this.admission = admission;
        this.events = events;
        this.practice = input.origin() == CampusPlugin.Origin.DEMO;
        this.courses = courses;
        this.teaching = teaching;
        if (practice && teaching != null) throw new IllegalArgumentException("Live provider in practice");
        if (!practice && !courses.labels().isEmpty()) throw new IllegalArgumentException("Offline courses only");
        var all = new HashSet<>(sources);
        all.addAll(courses.labels().keySet());
        if (teaching != null) all.addAll(teaching.scopes());
        this.chats = input instanceof ManagedChatInput managed ? managed : null;
        this.sources = all;
        var providers = new java.util.ArrayList<CampusPlugin>();
        providers.add(input);
        providers.addAll(courses.inputs());
        if (teaching != null) providers.addAll(teaching.inputs());
        catalog = new PluginCatalog(providers);
        catalog.enable(input.id());
        scheduler = new SyncScheduler(new SyncService(catalog, inbox, clock, input.origin()),
                practice ? Math.max(4, all.size()) : teaching == null ? 4 : 7);
    }

    CourseSources courses() { return courses; }

    CourseConnectorHost teaching() { return teaching; }

    boolean isCourse(SourceKey key) {
        return courses.labels().containsKey(key) || teaching != null && teaching.scopes().contains(key);
    }

    /** Nonblocking identity snapshot for a UI capability. Never hold a monitor during rendering. */
    Optional<SourceRefresh> selectedInterval(SourceKey key) {
        return Optional.ofNullable(active.get(key));
    }

    /** Identity of the enabled interval. A pause followed by a resume invalidates the old reader. */
    synchronized SourceRefresh interval(SourceKey key) {
        var owner = active.get(key);
        if (closed || owner == null || !(practice ? courses.preview(key).isPresent()
                : teaching != null && teaching.canPreview(key))) {
            throw new IllegalStateException("Inactive course");
        }
        return owner;
    }

    Optional<QuizReview> preview(RawItem selected, SourceRefresh expected) throws InterruptedException, InputFailure {
        var source = selected.key().source();
        QuizDiscovery provider = practice ? (QuizDiscovery) courses.preview(source).orElseThrow().input()
                : teaching.inputs().stream().filter(port -> port.canPreview(source)).findFirst().orElseThrow();
        synchronized (this) {
            if (interval(source) != expected || !reading.add(source)) throw new IllegalStateException("Course busy");
        }
        try {
            var target = QuizDiscovery.checked(provider, selected);
            if (interval(source) != expected) throw new InterruptedException();
            if (target.isEmpty()) return Optional.empty();
            var review = catalog.readQuiz(target.get(), practice ? CampusPlugin.Origin.DEMO : CampusPlugin.Origin.LIVE);
            if (interval(source) != expected) throw new InterruptedException();
            return Optional.of(review);
        } finally {
            synchronized (this) { reading.remove(source); }
        }
    }

    synchronized void listen(Consumer<SourceKey> signal) {
        if (closed || listener != null) throw new IllegalStateException("Inactive subscription owner");
        listener = source -> {
            signals.incrementAndGet();
            signal.accept(source);
        };
        if (events != null) active.keySet().stream().filter(key -> !isCourse(key))
                .forEach(key -> events.start(key, listener));
    }

    long signals() { return signals.get(); }

    boolean canListen() {
        return events != null;
    }

    boolean practice() {
        return practice;
    }

    DwsEvents.State state(SourceKey source) {
        return events == null || isCourse(source) ? DwsEvents.State.STOPPED : events.state(source);
    }

    synchronized void setEnabled(SourceKey source, boolean enabled) {
        if (closed || !sources.contains(source)) throw new IllegalStateException("Unknown or closed source");
        if (enabled) {
            if (isCourse(source)) {
                if (teaching != null && !teaching.labels().containsKey(source)) {
                    throw new IllegalStateException("Unconfirmed teaching source");
                }
                catalog.enable(source.pluginId());
            }
            active.computeIfAbsent(source, key -> new SourceRefresh(scheduler, key, limits));
            if (events != null && listener != null && !isCourse(source)) events.start(source, listener);
        } else {
            if (events != null && !isCourse(source)) events.stop(source);
            var prior = active.remove(source);
            if (prior != null) prior.close();
        }
    }

    synchronized CompletionStage<SyncScheduler.Result> request(SourceKey source, ChatTrace.Trigger trigger) {
        if (!isCourse(source)) trace.start(source, trigger, inbox);
        return request(source);
    }

    synchronized CompletionStage<SyncScheduler.Result> request(SourceKey source) {
        var worker = active.get(source);
        if (worker == null) return CompletableFuture.failedStage(new IllegalStateException("Inactive source"));
        if (reading.contains(source)) return CompletableFuture.completedStage(new SyncScheduler.Result(
                SyncScheduler.Stop.CANCELLED, 0, 0, Optional.empty()));
        if (admission == null) return worker.request();
        // A pending SourceRefresh request would otherwise start immediately after CURRENT,
        // without rechecking whether the preceding read consumed the one-off allowance.
        if (!admission.test(source) || !running.add(source)) {
            return CompletableFuture.completedStage(new SyncScheduler.Result(
                    SyncScheduler.Stop.CANCELLED, 0, 0, Optional.empty()));
        }
        return worker.request().whenComplete((result, failure) -> {
            synchronized (PersonalSync.this) {
                running.remove(source);
            }
        });
    }

    synchronized void cancel(SourceKey source) {
        if (active.containsKey(source)) scheduler.cancel(source);
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        if (directory != null) directory.discard();
        if (events != null) events.close();
        active.values().forEach(SourceRefresh::close);
        active.clear();
        scheduler.close();
        try (courses; teaching) { catalog.close(); }
    }
}
