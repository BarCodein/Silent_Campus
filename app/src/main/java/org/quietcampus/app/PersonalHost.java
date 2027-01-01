package org.quietcampus.app;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.QuizReview;
import org.quietcampus.core.SourceRefresh;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncScheduler;
import org.quietcampus.demo.PracticeQuizPlugin;
import org.quietcampus.desktop.WorkspaceCommand;
import org.quietcampus.desktop.WorkspaceStudy.NoPreview;
import org.quietcampus.desktop.WorkspaceHost;
import org.quietcampus.desktop.WorkspaceExtensions;
import org.quietcampus.desktop.RulePreview;
import org.quietcampus.desktop.WorkspaceSettings;
import org.quietcampus.desktop.WorkspaceHealth;
import org.quietcampus.desktop.WorkspaceSnapshot;
import org.quietcampus.desktop.WorkspaceStudy;
import org.quietcampus.desktop.WorkspaceCourses;
import org.quietcampus.desktop.WorkspaceChats;
import org.quietcampus.desktop.GroupMode;
import org.quietcampus.desktop.StudyAssistant;
import org.quietcampus.desktop.StudyHandwriting;
import org.quietcampus.desktop.WorkspaceWindow;
import org.quietcampus.desktop.SourceActivity;
import org.quietcampus.desktop.SourcePreferences;
import org.quietcampus.desktop.InboxMark;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.PrivateWorkspace;
import org.quietcampus.storage.SqliteActivityStore;
import org.quietcampus.storage.SqliteReminderStore;

import org.quietcampus.app.ChatTrace.Trigger;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Owns a single workspace. I/O and presentation are ordered here, transport runs separately. */
final class PersonalHost implements WorkspaceHost {
    private static final String COURSE_OPT_IN = "practice.courses.v1";
    interface Screen extends PersonalReminders.Sink {
        void publish(WorkspaceSnapshot snapshot);
        default void exercise(WorkspaceCourses.Exercise result) {}
    }

    private final java.util.concurrent.ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().name("quietcampus-workspace").factory());
    private final PrivateWorkspace db;
    private final Clock clock;
    private final PersonalTimeline timeline;
    private final PersonalSync sync;
    private final ChatPolls polls;
    private final StudyAssistant assistant;
    private final Optional<StudyHandwriting> handwriting;
    private final PersonalFocus focus;
    private final PersonalReminders reminders;
    private final PracticeExtensions extensions;
    private final Set<SourceKey> sources;
    private final CourseActions courseActions;
    private final Object exerciseWork = new Object();
    private volatile Set<SourceKey> enabledCourses = Set.of();
    private final java.util.concurrent.ExecutorService previews = Executors.newFixedThreadPool(2,
            Thread.ofPlatform().daemon().name("quietcampus-preview-", 0).factory());
    private final Set<SourceKey> paused = new HashSet<>();
    private final Set<SourceKey> busy = new HashSet<>();
    private final Set<SourceKey> dueAfterRead = new HashSet<>();
    private final Set<SourceKey> signalled = ConcurrentHashMap.newKeySet();
    private Map<SourceKey, SourceActivity.Live> lastConnections = Map.of();
    private Screen screen;
    private Instant lastRefresh;
    private Instant lastPlan;
    private volatile boolean closing;
    private CompletableFuture<Void> cleanup;

    PersonalHost(PrivateWorkspace db, Path localState, Map<SourceKey, DwsBinding> bindings, Clock clock,
                 PersonalSync sync, PersonalFocus.Monitor monitor) {
        this(db, localState, bindings, clock, sync, monitor, sync.practice() ? new DeepSeekStudy() : null);
    }

    PersonalHost(PrivateWorkspace db, Path localState, Map<SourceKey, DwsBinding> bindings, Clock clock,
                 PersonalSync sync, PersonalFocus.Monitor monitor, StudyAssistant assistant) {
        this.assistant = assistant;
        handwriting = sync.practice() ? StudyHandwritingAdapter.configured() : Optional.empty();
        this.db = db;
        this.clock = clock;
        this.sync = sync;
        polls = sync.canListen() && sync.directory() != null ? new ChatPolls(clock) : null;
        extensions = sync.practice() ? new PracticeExtensions(
                localState.toAbsolutePath().normalize().resolveSibling("extensions"), new WindowsProtection(), clock) : null;
        sources = ConcurrentHashMap.newKeySet();
        sources.addAll(bindings.keySet());
        courseActions = sync.teaching() == null ? null : new CourseActions(sync.teaching());
        if (sync.directory() != null && !bindings.equals(sync.chatScope().bindings())) {
            throw new IllegalArgumentException("Conversation scope mismatch");
        }
        timeline = new PersonalTimeline(db, bindings, clock, sync.directory() != null);
        reminders = new PersonalReminders(new SqliteReminderStore(localState, clock), clock, db.tasks());
        focus = new PersonalFocus(clock, db, new SqliteActivityStore(localState), monitor);
        focus.setCollect(timeline.settings().collectUsage());
        for (var source : sources) {
            boolean disabled = paused(db, source);
            if (disabled) paused.add(source);
            sync.setEnabled(source, !disabled);
        }
        if (courseActions != null) {
            addCourses(sync.teaching().labels());
            courseActions.restoreCompletions();
        }
        if (sync.practice()) {
            if (optedIn(COURSE_OPT_IN)) addCourses(sync.courses().basic());
            sync.courses().options().forEach((id, option) -> {
                if (optedIn(optionKey(id))) addCourses(option.labels());
            });
        }
    }

    private static String optionKey(String id) { return "practice.platform.v1." + id; }

    private boolean optedIn(String key) {
        return db.metadata(key).filter("1"::equals).isPresent();
    }

    private boolean activate(String key, Map<SourceKey, String> labels) {
        if (labels.isEmpty()) throw new IllegalArgumentException("Missing platform sample");
        if (enabledCourses.containsAll(labels.keySet())) return true;
        db.putMetadata(key, "1");
        addCourses(labels);
        labels.keySet().forEach(courseKey -> request(courseKey, Trigger.STARTUP));
        publish();
        return true;
    }

    private void addCourses(Map<SourceKey, String> labels) {
        if (labels.isEmpty()) return;
        timeline.addCourses(labels);
        for (var key : labels.keySet()) {
            boolean disabled = paused(db, key);
            if (disabled) paused.add(key);
            sources.add(key);
            sync.setEnabled(key, !disabled);
        }
        var enabled = new HashSet<>(enabledCourses);
        enabled.addAll(labels.keySet());
        enabledCourses = Set.copyOf(enabled);
    }

    private static String pauseKey(SourceKey source) {
        var identity = source.pluginId().length() + ":" + source.pluginId()
                + source.account().length() + ":" + source.account() + source.scope();
        return "paused.v2." + UUID.nameUUIDFromBytes(identity.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    static boolean paused(PrivateWorkspace db, SourceKey source) {
        return db.metadata(pauseKey(source)).or(() -> {
            // Legacy profiles supported a single DWS account only.
            if (!source.pluginId().equals("dingtalk")) return Optional.empty();
            return db.metadata("paused." + source.pluginId() + "." + source.scope());
        }).map(value -> switch (value) {
            case "1" -> true;
            case "0" -> false;
            default -> throw new IllegalStateException("Invalid pause state");
        }).orElse(false);
    }

    WorkspaceWindow.Handle open() {
        return connect(WorkspaceWindow.open(current(), clock, this));
    }

    WorkspaceWindow.Handle connect(WorkspaceWindow.Handle handle) {
        handle.ready().thenRun(() -> attach(new Screen() {
            public void publish(WorkspaceSnapshot value) { handle.publish(value); }
            public void task(String id, UUID task) { handle.notifyUrgent(id, task); }
            public void message(String id, ItemKey key) { handle.notifyUrgent(id, key); }
            // The desktop consumes exerciseUpdate with the same publish as the affected row.
        }));
        return handle;
    }

    CompletionStage<WorkspaceSnapshot> attach(Screen target) {
        return submit(() -> {
            if (screen != null) throw new IllegalStateException("Already connected");
            screen = target;
            if (sync.canListen()) sync.listen(this::signal);
            worker.scheduleWithFixedDelay(this::pulse, 1, 1, TimeUnit.SECONDS);
            refresh(Trigger.STARTUP);
            return publish();
        });
    }

    @Override public Set<WorkspaceCommand.Kind> capabilities() {
        return EnumSet.allOf(WorkspaceCommand.Kind.class);
    }

    private synchronized <T> CompletionStage<T> submit(Supplier<T> action) {
        if (closing) return CompletableFuture.failedStage(new IllegalStateException("Workspace closed"));
        return CompletableFuture.supplyAsync(action, worker).minimalCompletionStage();
    }

    private Map<SourceKey, SourceActivity.Live> connections() {
        var connections = new HashMap<SourceKey, SourceActivity.Live>();
        for (var source : sources) {
            connections.put(source, sync.isCourse(source) ? SourceActivity.Live.POLLING
                    : switch (sync.state(source)) {
                case STOPPED -> SourceActivity.Live.OFF;
                case CONNECTING -> SourceActivity.Live.CONNECTING;
                case LISTENING -> SourceActivity.Live.LISTENING;
                case RETRYING -> SourceActivity.Live.POLLING;
                case LOGIN_REQUIRED -> SourceActivity.Live.LOGIN_REQUIRED;
            });
        }
        return connections;
    }

    private WorkspaceSnapshot current() {
        lastConnections = connections();
        var snapshot = timeline.snapshot(paused, busy, focus.snapshot(), lastConnections);
        if (courseActions != null) courseActions.observeExercise(snapshot.items());
        return snapshot;
    }

    private WorkspaceSnapshot publish() {
        var snapshot = current();
        if (screen != null) {
            screen.publish(snapshot);
            reminders.reconcile(snapshot, timeline::allowsImmediate);
            reminders.deliver(screen, snapshot.settings().remindersEnabled());
            lastPlan = clock.instant();
        }
        return snapshot;
    }

    private void refresh(Trigger trigger) {
        lastRefresh = clock.instant();
        for (var source : sources) {
            if (trigger != Trigger.TIMER || polls == null || sync.isCourse(source)) request(source, trigger);
        }
        drainChats();
    }

    // DWS history has second precision and an exclusive upper bound. Coalesce bursts before polling.
    void signal(SourceKey source) {
        if (closing || !sources.contains(source) || !signalled.add(source)) return;
        try {
            worker.schedule(() -> {
                eventReady(source);
            }, 2, TimeUnit.SECONDS);
        } catch (RejectedExecutionException closed) {
            signalled.remove(source);
        }
    }

    CompletionStage<Void> eventReady(SourceKey source) {
        return submit(() -> {
            signalled.remove(source);
            if (closing || !sources.contains(source) || paused.contains(source)) return null;
            if (polls == null && busy.contains(source)) dueAfterRead.add(source);
            else request(source, Trigger.EVENT);
            return null;
        });
    }

    private void request(SourceKey source, Trigger trigger) {
        if (closing || !sources.contains(source) || paused.contains(source)) return;
        if (courseActions != null && courseActions.reserved(source)) return;
        if (polls != null && !sync.isCourse(source)) {
            polls.wake(source, trigger);
            return;
        }
        start(source, trigger);
    }

    private boolean drainChats() {
        if (polls == null || closing) return false;
        var next = polls.next(timeline::priorityChat,
                key -> sync.state(key) == org.quietcampus.dingtalk.DwsEvents.State.LISTENING);
        next.ifPresent(read -> start(read.source(), read.trigger()));
        return next.isPresent();
    }

    private void start(SourceKey source, Trigger trigger) {
        if (!busy.add(source)) return;
        CompletionStage<SyncScheduler.Result> pending;
        try {
            pending = sync.request(source, trigger);
        } catch (RuntimeException failure) {
            // A synchronous transport rejection must release the same slots as a failed stage.
            pending = CompletableFuture.failedStage(failure);
        }
        pending.whenComplete((result, failure) -> submit(() -> {
            if (!sources.contains(source)) {
                sync.trace.discard(source);
                return null;
            }
            busy.remove(source);
            if (polls != null && !sync.isCourse(source)) {
                polls.complete(source, failure == null ? result.stop() : SyncScheduler.Stop.RETRY_LIMIT);
            }
            if ((sync.isCourse(source) || sync.directory() != null) && !closing && !paused.contains(source)
                    && (failure != null || result.stop() == SyncScheduler.Stop.TIME_LIMIT)) {
                // A timer can finish before the provider exits. Keep the last good cursor and data.
                var old = db.inbox().state(source);
                db.inbox().commit(source, new SourceState(old.generation() + 1, old.cursor(),
                        SourceState.Status.UNAVAILABLE, old.lastSuccess()), List.of());
            }
            try {
                if (failure != null) System.err.println("Workspace sync failed");
                var snapshot = publish();
                sync.trace.finish(source, trigger, snapshot);
                return snapshot;
            } finally {
                sync.trace.discard(source);
                if (dueAfterRead.remove(source)) request(source, Trigger.EVENT);
            }
        }).exceptionally(problem -> {
            if (!closing) System.err.println("Workspace update failed");
            return null;
        }));
    }

    private void pulse() {
        if (closing) return;
        try {
            Instant now = clock.instant();
            boolean changed = focus.tick() || !lastConnections.equals(connections());
            if (lastRefresh == null || now.isBefore(lastRefresh) || !now.isBefore(lastRefresh.plusSeconds(120))) {
                refresh(Trigger.TIMER);
                changed = true;
            }
            changed |= drainChats();
            if (changed || lastPlan == null || now.isBefore(lastPlan) || !now.isBefore(lastPlan.plusSeconds(30))) {
                publish();
            } else {
                reminders.deliver(screen, timeline.settings().remindersEnabled());
            }
        } catch (RuntimeException failure) {
            // A transient read or UI failure must not cancel future scheduler ticks.
            System.err.println("Workspace update failed: " + failure.getClass().getSimpleName());
        }
    }

    @Override public CompletionStage<WorkspaceSnapshot> execute(WorkspaceCommand command) {
        return submit(() -> {
            switch (command) {
                case WorkspaceCommand.Refresh ignored -> refresh(Trigger.MANUAL);
                case WorkspaceCommand.Status status -> timeline.apply(status);
                case WorkspaceCommand.Deadline deadline -> timeline.apply(deadline);
                case WorkspaceCommand.Reminder reminder -> reminders.reply(reminder);
                case WorkspaceCommand.Focus session -> focus.change(session.minutes());
                case WorkspaceCommand.Settings settings -> {
                    timeline.apply(settings);
                    focus.setCollect(settings.settings().collectUsage());
                    if (!settings.settings().remindersEnabled()) reminders.release();
                }
            }
            return publish();
        });
    }

    @Override public CompletionStage<WorkspaceSnapshot> setPaused(SourceKey source, boolean pause) {
        return submit(() -> {
            if (!sources.contains(source) || busy.contains(source) && !(sync.isCourse(source) && !sync.practice() && pause)) {
                throw new IllegalStateException("Unavailable source");
            }
            if (pause != paused.contains(source)) {
                db.putMetadata(pauseKey(source), pause ? "1" : "0");
                sync.setEnabled(source, !pause);
                if (pause) {
                    paused.add(source);
                    if (polls != null) polls.remove(source);
                    if (courseActions != null) courseActions.cancelSource(source);
                }
                else {
                    paused.remove(source);
                    request(source, Trigger.RECONNECT);
                }
            }
            return publish();
        });
    }

    @Override public boolean supportsManualTasks() { return true; }

    @Override public Optional<WorkspaceChats> chats() {
        var directory = sync.directory();
        if (directory == null) return Optional.empty();
        return Optional.of(new WorkspaceChats() {
            public CompletionStage<List<Choice>> load() {
                long token = directory.begin();
                return CompletableFuture.supplyAsync(() -> directory.load(token), previews);
            }

            public void discard() { directory.discard(); }

            public CompletionStage<WorkspaceSnapshot> setGroupMode(SourceKey source, GroupMode expected,
                                                                     GroupMode desired) {
                return submit(() -> {
                    timeline.setGroupMode(source, expected, java.util.Objects.requireNonNull(desired));
                    return publish();
                });
            }

            public CompletionStage<WorkspaceSnapshot> change(Set<SourceKey> expected, Set<SourceKey> stop,
                                                              List<Choice> add) {
                var old = sync.chatScope();
                var removed = Set.copyOf(stop);
                var added = List.copyOf(add);
                if (!old.entries().keySet().equals(Set.copyOf(expected)) || !expected.containsAll(removed)
                        || added.size() + expected.size() - removed.size() > 64) {
                    return CompletableFuture.failedStage(new java.util.ConcurrentModificationException());
                }
                return CompletableFuture.supplyAsync(() -> directory.resolve(added), previews)
                        .thenCompose(verified -> submit(() -> {
                            if (closing || old != sync.chatScope()) throw new java.util.ConcurrentModificationException();
                            var change = old.change(directory.owner, removed, added, verified, clock.instant());
                            sync.replaceChats(change.next(), () -> timeline.replaceChats(change));
                            sources.removeAll(removed);
                            if (polls != null) removed.forEach(polls::remove);
                            paused.removeAll(removed);
                            busy.removeAll(removed);
                            signalled.removeAll(removed);
                            dueAfterRead.removeAll(removed);
                            for (var key : change.names().keySet()) {
                                sources.add(key);
                                sync.setEnabled(key, true);
                                // The upper bound is exclusive; a new consent starts at the next whole second.
                                worker.schedule(() -> { request(key, Trigger.STARTUP); publish(); }, 2, TimeUnit.SECONDS);
                            }
                            return publish();
                        }));
            }
        });
    }

    @Override public Optional<WorkspaceCourses> courses() { return Optional.ofNullable(courseActions); }

    private final class CourseActions implements WorkspaceCourses {
        private final CourseConnectorHost teaching;
        private final CourseRequests requests;
        private final SourceKey mooc = CourseConnectorHost.Slot.PUBLIC.source;
        private volatile UUID ownerRequest;
        private record PairedRow(Exercise state, String receipt, boolean resumable,
                                 boolean confirmable, String address, boolean stoppedBeforeDispatch) {}
        private volatile Map<RawItem, PairedRow> linked = Map.of();
        private volatile Optional<String> pairedList = Optional.empty();

        private void updateLinked(RawItem item, Exercise status, String receipt) {
            updateLinked(item, status, receipt, false, "");
        }

        private void updateLinked(RawItem item, Exercise status, String receipt,
                                  boolean confirmable, String address) {
            var next = new HashMap<>(linked);
            next.put(item, new PairedRow(status, receipt, status != Exercise.RUNNING && status != Exercise.RECORDED
                    && status != Exercise.OWNER_CONFIRMED && history.canResume(item), confirmable, address,
                    status == Exercise.CHECK_PLATFORM && history.stoppedBeforeDispatch(item)));
            linked = Map.copyOf(next);
        }

        @Override public boolean supportsSpoc(RawItem item) { return linked.containsKey(item); }
        @Override public boolean supportsExpiredPractice(RawItem item) {
            var snapshot = linked;
            return snapshot.containsKey(item) && MoocDelegation.eligible(item)
                    && item.dueAt().filter(clock.instant()::isAfter).isPresent()
                    && snapshot.keySet().stream().filter(MoocDelegation::eligible).limit(2).count() == 1;
        }
        @Override public Optional<String> spocAddress(RawItem item) {
            return supportsSpoc(item) ? pairedList : Optional.empty();
        }
        @Override public boolean canResumeSpoc(RawItem item) {
            var row = linked.get(item);
            return row != null && row.resumable();
        }
        @Override public boolean canRetakeSpoc(RawItem item) {
            var row = linked.get(item);
            return row != null && (row.state() == Exercise.RECORDED
                    || row.state() == Exercise.CHECK_PLATFORM && row.stoppedBeforeDispatch() && !row.confirmable())
                    && !row.address().isBlank()
                    && pairedList.filter(row.address()::equals).isPresent()
                    && item.dueAt().filter(clock.instant()::isBefore).isPresent();
        }
        @Override public CompletionStage<Boolean> retakeSpoc(RawItem item) {
            var row = linked.get(item);
            if (row == null || !canRetakeSpoc(item)) return CompletableFuture.completedStage(false);
            return queueExercise(item, row.address(), false, false, true);
        }
        @Override public String receipt(RawItem item) {
            var row = linked.get(item);
            return row == null ? "" : row.receipt();
        }
        @Override public boolean stoppedBeforeDispatch(RawItem item) {
            var row = linked.get(item);
            return row != null && row.stoppedBeforeDispatch();
        }
        @Override public boolean canConfirmSpoc(RawItem item) {
            var row = linked.get(item);
            return row != null && row.confirmable() && row.state() == Exercise.CHECK_PLATFORM;
        }
        @Override public CompletionStage<Boolean> confirmSpoc(RawItem item) {
            if (item == null) return CompletableFuture.completedStage(false);
            var row = linked.get(item);
            if (row == null || !row.confirmable() || row.state() != Exercise.CHECK_PLATFORM
                    || row.address() == null || row.address().isEmpty())
                return CompletableFuture.completedStage(false);
            return queueExercise(item, row.address(), true, true);
        }
        private volatile UUID exerciseRequest;
        private volatile ExerciseUpdate lastExercise;
        @Override public Optional<ExerciseUpdate> exerciseUpdate() {
            return Optional.ofNullable(lastExercise);
        }
        private final MoocDelegation history = new MoocDelegation(db, clock,
                new DeepSeekStudy()::solveExercise, (label, count) -> {});
        private java.util.concurrent.ScheduledFuture<?> expiry;

        CourseActions(CourseConnectorHost teaching) {
            this.teaching = teaching;
            requests = new CourseRequests(previews, teaching);
        }

        @Override public List<Option> options() { return teaching.options(); }

        @Override public boolean supportsOwnerArrival() { return teaching.supportsOwnerArrival(); }

        @Override public boolean supportsOwnerList() { return teaching.supportsOwnerList(); }

        boolean reserved(SourceKey source) {
            return source.equals(mooc) && (ownerRequest != null || exerciseRequest != null);
        }

        void restoreCompletions() {
            if (!teaching.hasPublicExercise()) return;
            for (var item : db.inbox().items(mooc)) {
                if (MoocDelegation.paired(item) && (ExerciseClosure.find(db, item).isPresent()
                        || history.previous(item).orElse(null) == MoocDelegation.Result.COMPLETED))
                    timeline.restoreExercise(item);
            }
        }

        void observeExercise(List<RawItem> items) {
            if (exerciseRequest != null) return;
            pairedList = teaching.hasPublicExercise() ? SpocPairing.address(db) : Optional.empty();
            var next = new HashMap<RawItem,PairedRow>();
            if (teaching.hasPublicExercise()) {
                for (var item : items) {
                    if (!MoocDelegation.paired(item)) continue;
                    var row = linked.get(item);
                    if (row == null) {
                        var closed = ExerciseClosure.find(db, item);
                        if (closed.isPresent()) {
                            var saved = closed.get();
                            row = new PairedRow(Exercise.OWNER_CONFIRMED,
                                    "人工确认时平台显示有效提交 " + saved.used() + "/" + saved.total() + "。",
                                    false, false, "", false);
                        } else {
                            var status = history.previous(item).map(result -> Exercise.valueOf(result.name()))
                                    .orElse(Exercise.ELIGIBLE);
                            row = new PairedRow(status, recoveryHint(item, status), history.canResume(item), false, "",
                                    status == Exercise.CHECK_PLATFORM && history.stoppedBeforeDispatch(item));
                        }
                    }
                    next.put(item, row);
                }
            }
            linked = Map.copyOf(next);
        }

        private String recoveryHint(RawItem item, Exercise state) {
            return state == Exercise.MANUAL || state == Exercise.CHECK_PLATFORM ? history.recoveryHint(item) : "";
        }

        @Override public Exercise exercise(RawItem item) {
            var pair = linked.get(item);
            return pair == null ? Exercise.UNAVAILABLE : pair.state();
        }

        @Override public CompletionStage<Boolean> enrollExercise(RawItem item) {
            return queueExercise(item, null, false);
        }

        @Override public CompletionStage<Boolean> spocExercise(RawItem item, String address, boolean lookup) {
            if (item == null || !supportsSpoc(item) || !org.quietcampus.mooc.SpocReceipt.validAddress(address))
                return CompletableFuture.completedStage(false);
            return queueExercise(item, address, lookup);
        }

        private CompletionStage<Boolean> queueExercise(RawItem item, String address, boolean lookup) {
            return queueExercise(item, address, lookup, false);
        }

        private CompletionStage<Boolean> queueExercise(RawItem item, String address, boolean lookup, boolean confirm) {
            return queueExercise(item, address, lookup, confirm, false);
        }

        private CompletionStage<Boolean> queueExercise(RawItem item, String address, boolean lookup, boolean confirm,
                                                        boolean retake) {
            return submit(() -> {
                var id = UUID.randomUUID();
                boolean paired = address != null;
                if (item == null || !(paired ? supportsSpoc(item) : supportsExpiredPractice(item))) return false;
                var prior = exercise(item);
                if (confirm) {
                    var row = linked.get(item);
                    if (!lookup || prior != Exercise.CHECK_PLATFORM || row == null || !row.confirmable()
                            || row.address() == null || !row.address().equals(address)
                            || history.previous(item).orElse(null) != MoocDelegation.Result.CHECK_PLATFORM
                            || ExerciseClosure.find(db, item).isPresent()) return false;
                }
                var until = clock.instant().plusSeconds(900);
                boolean resume = paired && !lookup && canResumeSpoc(item) && history.canResume(item);
                var grant = paired ? (confirm
                        ? MoocDelegation.Permit.spocConfirm(item, until, address)
                        : MoocDelegation.Permit.spoc(item, until, address, lookup))
                        : new MoocDelegation.Permit(item.key(), item.revision(), until);
                var permit = retake ? history.retakePermit(item, grant) : resume ? grant.supervised() : grant;
                var action = confirm ? ExerciseAction.CONFIRM : lookup ? ExerciseAction.LOOKUP
                        : retake ? ExerciseAction.RETAKE : resume ? ExerciseAction.RESUME : ExerciseAction.AUTOMATE;
                var task = timeline.exerciseTask(item);
                synchronized (PersonalHost.this) {
                    if (closing || reserved(mooc) || busy.contains(mooc) || paused.contains(mooc)
                            || !teaching.hasPublicExercise()
                            || db.inbox().state(mooc).status() != SourceState.Status.CURRENT
                            || !db.inbox().items(mooc).contains(item)) return false;
                    if (confirm && !canConfirmSpoc(item)) return false;
                    if (retake && (!canRetakeSpoc(item) || !address.equals(linked.get(item).address()))) return false;
                    if (!lookup && ExerciseClosure.find(db, item).isPresent()) return false;
                    if (!lookup && ((!retake && !resume && ((prior != Exercise.ELIGIBLE
                                    && prior != Exercise.LOGIN_REQUIRED) || !history.unstarted(item)))
                            || (paired ? item.progress() == RawItem.Progress.DONE
                                || !clock.instant().isBefore(item.dueAt().orElseThrow())
                                : !clock.instant().isAfter(item.dueAt().orElseThrow())))) return false;
                    if (paired && (!lookup || prior == Exercise.CHECK_PLATFORM))
                        task.ifPresent(expected -> timeline.linkExercise(item, expected));
                    exerciseRequest = id;
                    updateLinked(item, Exercise.RUNNING, "");
                    lastExercise = new ExerciseUpdate(id, item, action, Exercise.RUNNING, false);
                }
                CompletableFuture.supplyAsync(() -> {
                    try {
                        synchronized (exerciseWork) {
                            if (closing || !id.equals(exerciseRequest)) return null;
                            return teaching.exercise(item, permit, () -> !closing && id.equals(exerciseRequest)
                                    && task.map(t -> db.tasks().find(t.task().id()).filter(t::equals).isPresent()).orElse(true));
                        }
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return null;
                    } catch (InputFailure | RuntimeException | LinkageError unavailable) {
                        return null;
                    }
                }, previews).whenComplete((decision, failure) -> submit(() -> {
                    if (!id.equals(exerciseRequest)) return null;
                    exerciseRequest = null;
                    var result = decision == null ? history.previous(item).orElse(MoocDelegation.Result.MANUAL)
                            : decision.result();
                    var status = Exercise.valueOf(result.name());
                    boolean nowConfirmable = false;
                    String nextAddress = "";
                    if (confirm) {
                        if (decision == null || decision.result() != MoocDelegation.Result.OWNER_CONFIRMED
                                && decision.result() != MoocDelegation.Result.COMPLETED) status = prior;
                    } else if (lookup) {
                        if (decision == null || !decision.newReport()
                                && decision.result() != MoocDelegation.Result.RECORDED) status = prior;
                        nowConfirmable = status == Exercise.CHECK_PLATFORM && decision != null
                                && decision.observedSubmission();
                        if (nowConfirmable || decision != null && decision.retakeAvailable()) nextAddress = address;
                    }
                    String details = decision != null ? decision.receipt() : "";
                    if (lookup && details.isEmpty()) details = "未能核对 SPOC 成绩，请检查列表地址和登录状态。";
                    // A failed read-only preflight never consumed a grant or entered a paper.
                    if (paired && !lookup && status == Exercise.MANUAL && history.unstarted(item)) {
                        if (details.isBlank()) details = "尚未进入测验，可检查登录或模型配置后重新授权。";
                        updateLinked(item, Exercise.ELIGIBLE, details);
                    } else {
                        if (!lookup) details += recoveryHint(item, status);
                        updateLinked(item, status, details, nowConfirmable, nextAddress);
                    }
                    if (status == Exercise.COMPLETED && decision != null && decision.newReport())
                        task.ifPresent(timeline::completeExercise);
                    if (confirm && status == Exercise.OWNER_CONFIRMED)
                        task.ifPresent(timeline::completeExercise);
                    lastExercise = new ExerciseUpdate(id, item, action, status,
                            lookup && decision != null && !decision.receipt().isBlank());
                    publish();
                    if (screen != null && (!lookup && status != Exercise.COMPLETED
                            || decision != null && decision.newReport() || confirm)) {
                        screen.exercise(status);
                    }
                    return null;
                }));
                publish();
                return true;
            });
        }

        @Override public CompletionStage<Result<Candidate>> readWithOwner(UUID request,
                                                                          java.util.function.Predicate<String> confirm) {
            synchronized (PersonalHost.this) {
                if (closing || request == null || confirm == null || !supportsOwnerList() || reserved(mooc)) {
                    return CompletableFuture.completedStage(Result.failed(Problem.UNAVAILABLE));
                }
                ownerRequest = request;
            }
            return submit(() -> beginRead(request, confirm)).thenCompose(result -> result)
                    .whenComplete((result, failure) -> {
                        synchronized (PersonalHost.this) {
                            if (!request.equals(ownerRequest)) return;
                            if (closing || failure != null || result.problem().isPresent()) cancel(request);
                            else expiry = worker.schedule(() -> cancel(request), 120, TimeUnit.SECONDS);
                        }
                    });
        }

        private CompletionStage<Result<Candidate>> beginRead(UUID request, java.util.function.Predicate<String> confirm) {
            if (busy.contains(mooc) || paused.contains(mooc) || paused(db, mooc)) {
                return CompletableFuture.completedStage(Result.failed(Problem.BUSY_OR_PAUSED));
            }
            synchronized (PersonalHost.this) {
                if (closing || !request.equals(ownerRequest)) {
                    return CompletableFuture.completedStage(Result.failed(Problem.CANCELLED));
                }
                var hint = new CourseConnectorHost.DirectoryHint();
                return requests.start(request, Optional.of(mooc), CourseConnectorHost.ARRIVAL_LIMIT,
                        () -> teaching.readWithOwner(request, hint, confirm)).thenApply(hint::explain);
            }
        }

        @Override public CompletionStage<Result<Candidate>> findWithOwner(UUID request,
                                                                          java.util.function.Predicate<String> confirm) {
            if (confirm == null || !supportsOwnerArrival()) return WorkspaceCourses.super.findWithOwner(request, confirm);
            var hint = new CourseConnectorHost.DirectoryHint();
            return requests.start(request, Optional.empty(), CourseConnectorHost.ARRIVAL_LIMIT,
                    () -> teaching.find("mooc", request, hint, confirm)).thenApply(hint::explain);
        }

        @Override public CompletionStage<Result<Candidate>> find(String id, UUID request) {
            var hint = new CourseConnectorHost.DirectoryHint();
            return requests.start(request, Optional.empty(), () -> teaching.find(id, request, hint))
                    .thenApply(hint::explain);
        }

        @Override public CompletionStage<Result<Boolean>> confirm(UUID ticket, String expectedAccount) {
            return submit(() -> {
                try {
                    if (closing) return Result.failed(Problem.CANCELLED);
                    var approved = teaching.confirm(ticket, expectedAccount);
                    if (approved.list().isPresent()) {
                        try {
                            if (!approved.labels().isEmpty()) addCourses(approved.labels());
                            boolean saved = approved.list().get().save(db.inbox(), clock);
                            publish();
                            return saved ? Result.ok(true) : Result.failed(Problem.IMPORT_FAILED);
                        } catch (RuntimeException failure) {
                            return Result.failed(Problem.IMPORT_FAILED);
                        }
                    }
                    addCourses(approved.labels());
                    approved.labels().keySet().forEach(courseKey -> request(courseKey, Trigger.STARTUP));
                    publish();
                    return Result.ok(true);
                } catch (InputFailure failure) {
                    return Result.failed(CourseRequests.reason(failure));
                } finally {
                    if (ticket.equals(ownerRequest)) cancel(ticket);
                }
            });
        }

        @Override public boolean canPreview(RawItem item) {
            var source = item.key().source();
            return !closing && enabledCourses.contains(source) && teaching.canPreview(source)
                    && item.kind() == RawItem.Kind.QUIZ;
        }

        @Override public CompletionStage<Result<String>> preview(Task task, RawItem item, UUID request) {
            if (!canPreview(item) || !teaching.mayStartPreview(item.key().source())) {
                return CompletableFuture.completedStage(Result.failed(Problem.NO_PREVIEW));
            }
            var source = item.key().source();
            var selected = sync.selectedInterval(source);
            return requests.start(request, Optional.of(source), () -> {
                var interval = submit(() -> validatePreview(task, item, selected)).toCompletableFuture().join();
                var review = sync.preview(item, interval).orElseThrow(CourseRequests.MissingPreview::new);
                submit(() -> validatePreview(task, item, selected)).toCompletableFuture().join();
                return review.markdown();
            });
        }

        @Override public void cancel(UUID request) {
            synchronized (PersonalHost.this) {
                if (request.equals(ownerRequest)) {
                    ownerRequest = null;
                    if (expiry != null) expiry.cancel(false);
                    expiry = null;
                }
                requests.cancel(request);
            }
        }

        void cancelSource(SourceKey source) {
            synchronized (PersonalHost.this) {
                if (source.equals(mooc)) {
                    if (ownerRequest != null) cancel(ownerRequest);
                    exerciseRequest = null;
                    lastExercise = null;
                    linked = Map.of();
                    pairedList = Optional.empty();
                }
                requests.cancelSource(source);
            }
        }
        void cancelAll() {
            exerciseRequest = null;
            lastExercise = null;
            if (ownerRequest != null) cancel(ownerRequest);
            requests.cancelAll();
        }
    }

    @Override public Optional<WorkspaceExtensions> extensions() {
        return Optional.ofNullable(extensions);
    }

    @Override public Optional<Delegation> delegation() {
        if (!sync.practice()) return Optional.empty();
        var demo = new PracticeDelegation(db, clock);
        return Optional.of(new Delegation() {
            @Override public CompletionStage<Summary> inspect() {
                return submit(demo::inspect);
            }
            @Override public CompletionStage<Summary> change(Entry expected, boolean allow) {
                return submit(() -> demo.change(expected, allow));
            }
            @Override public CompletionStage<Summary> simulate() {
                return submit(demo::simulate);
            }
        });
    }

    @Override public Optional<WorkspaceStudy> study() {
        if (!sync.practice()) return Optional.empty();
        var notebooks = new StudyDraftStore(db);
        return Optional.of(new WorkspaceStudy() {
            @Override public Optional<StudyHandwriting> handwriting() {
                return handwriting;
            }

            @Override public boolean offersCourses() {
                return !enabledCourses.containsAll(sync.courses().basic().keySet());
            }

            @Override public CompletionStage<Boolean> enableCourses() {
                return submit(() -> activate(COURSE_OPT_IN, sync.courses().basic()));
            }

            @Override public Map<String, String> platformExamples() {
                var offered = new java.util.TreeMap<String, String>();
                sync.courses().options().forEach((id, option) -> {
                    if (!enabledCourses.containsAll(option.labels().keySet())) offered.put(id, option.title());
                });
                return java.util.Collections.unmodifiableMap(offered);
            }

            @Override public CompletionStage<Boolean> enablePlatformExample(String id) {
                return submit(() -> {
                    var option = sync.courses().options().get(id);
                    if (option == null) throw new IllegalArgumentException("Unknown platform sample");
                    return activate(optionKey(id), option.labels());
                });
            }

            @Override public Optional<CourseQuiz> courseQuiz(Task task, RawItem evidence) {
                if (!enabledCourses.contains(evidence.key().source()) || !task.evidence().contains(evidence.key())
                        || evidence.kind() != RawItem.Kind.QUIZ && evidence.kind() != RawItem.Kind.ASSIGNMENT) {
                    return Optional.empty();
                }
                var source = evidence.key().source();
                return sync.courses().preview(source).map(provider -> {
                    var selected = sync.selectedInterval(source);
                    return new CoursePreview(provider, evidence.kind() == RawItem.Kind.QUIZ,
                            () -> readCourse(task, evidence, selected),
                            () -> submit(() -> validatePreview(task, evidence, selected)));
                });
            }

            @Override public Optional<StudyAssistant> assistant() { return Optional.ofNullable(assistant); }

            @Override public Optional<PracticeQuiz> sampleQuiz() {
                return Optional.of(() -> submit(() -> {
                    try (var catalog = new PluginCatalog(java.util.List.of(new PracticeQuizPlugin()))) {
                        return catalog.readQuiz(PracticeQuizPlugin.target(), CampusPlugin.Origin.DEMO);
                    } catch (InterruptedException cancelled) {
                        Thread.currentThread().interrupt();
                        throw new java.util.concurrent.CancellationException();
                    } catch (InputFailure unavailable) {
                        throw new IllegalStateException("Practice quiz unavailable");
                    }
                }));
            }

            @Override public CompletionStage<Snapshot> load(Optional<UUID> task) {
                return submit(() -> notebooks.read(task));
            }

            @Override public CompletionStage<Snapshot> save(Optional<UUID> task, long expectedVersion, Draft draft) {
                return submit(() -> notebooks.save(task, expectedVersion, draft));
            }
        });
    }

    @Override public boolean supportsRulePreview() { return true; }

    private SourceRefresh validatePreview(Task task, RawItem evidence, Optional<SourceRefresh> selected) {
        var source = evidence.key().source();
        if (closing || busy.contains(source) || paused.contains(source) || selected.isEmpty()
                || selected.get() != sync.interval(source)) throw new NoPreview(NoPreview.Reason.INACTIVE);
        timeline.requirePreview(task, evidence);
        return selected.get();
    }

    private CompletionStage<QuizReview> readCourse(Task task, RawItem evidence, Optional<SourceRefresh> selected) {
        // A slow adapter must not prevent pause, close, reminders or the other sources from progressing.
        return submit(() -> validatePreview(task, evidence, selected)).thenCompose(interval -> {
            var result = new CompletableFuture<QuizReview>();
            var read = previews.submit(() -> {
                try {
                    result.complete(sync.preview(evidence, interval).orElseThrow(NoPreview::new));
                } catch (InterruptedException cancelled) {
                    Thread.currentThread().interrupt();
                    result.completeExceptionally(new NoPreview(NoPreview.Reason.INACTIVE));
                } catch (InputFailure failure) {
                    result.completeExceptionally(new NoPreview(switch (failure.reason()) {
                        case LOGIN_REQUIRED -> NoPreview.Reason.LOGIN_REQUIRED;
                        case INVALID_DATA -> NoPreview.Reason.INVALID_DATA;
                        case UNAVAILABLE -> NoPreview.Reason.UNAVAILABLE;
                    }));
                } catch (RuntimeException failure) {
                    result.completeExceptionally(failure);
                }
            });
            return result.orTimeout(10, TimeUnit.SECONDS).whenComplete((ignored, failure) -> {
                if (failure instanceof java.util.concurrent.TimeoutException) read.cancel(true);
            }).thenCompose(review -> submit(() -> {
                validatePreview(task, evidence, selected);
                return review;
            }));
        });
    }

    @Override public CompletionStage<RulePreview> previewRules(WorkspaceSettings draft) {
        return submit(() -> timeline.preview(draft));
    }

    @Override public boolean supportsWorkspaceHealth() { return true; }

    @Override public CompletionStage<WorkspaceHealth> workspaceHealth() {
        return submit(() -> {
            var report = db.health();
            return new WorkspaceHealth(report.encryptedBytes(), sources.size(), Math.toIntExact(report.tasks()),
                    Math.toIntExact(report.unresolvedActions()));
        });
    }

    @Override public CompletionStage<Void> exportBackup(Path destination) {
        return submit(() -> {
            if (!destination.isAbsolute() || destination.getFileName() == null) {
                throw new IllegalArgumentException("Select an absolute backup file");
            }
            db.exportBackup(destination);
            return null;
        });
    }

    @Override public boolean supportsInboxActions() { return true; }

    @Override public boolean supportsFollowUp() { return true; }

    @Override public boolean supportsFollowUpEditing() { return true; }

    @Override public CompletionStage<WorkspaceSnapshot> updateInbox(RawItem item, InboxMark expected,
                                                                   boolean read, boolean archived) {
        return submit(() -> {
            timeline.updateInbox(item, expected, read, archived);
            return publish();
        });
    }

    @Override public CompletionStage<WorkspaceSnapshot> createFollowUp(RawItem item, UUID id, String title,
                                                                      Optional<Instant> dueAt) {
        return submit(() -> {
            java.util.Objects.requireNonNull(id);
            // The processor deduplicates by evidence even across retries with a new UI request ID.
            timeline.followUp(item, title, dueAt);
            return publish();
        });
    }

    @Override public CompletionStage<WorkspaceSnapshot> editFollowUp(Task expected, String title,
                                                                    Optional<Instant> dueAt) {
        return submit(() -> {
            timeline.editFollowUp(expected, title, dueAt);
            return publish();
        });
    }

    @Override public CompletionStage<WorkspaceSnapshot> createTask(UUID id, String title, Optional<Instant> dueAt) {
        return submit(() -> {
            timeline.create(id, title, dueAt);
            return publish();
        });
    }

    @Override public CompletionStage<WorkspaceSnapshot> editTask(Task expected, String title, Optional<Instant> dueAt) {
        return submit(() -> {
            timeline.edit(expected, title, dueAt);
            return publish();
        });
    }

    @Override public CompletionStage<WorkspaceSnapshot> cancelTask(Task expected) {
        return submit(() -> {
            timeline.cancel(expected);
            return publish();
        });
    }

    @Override public CompletionStage<WorkspaceSnapshot> configureSource(SourceKey source,
            SourcePreferences expected, SourcePreferences desired) {
        return submit(() -> {
            timeline.configureSource(source, expected, desired);
            return publish();
        });
    }

    @Override public void close() {
        synchronized (this) {
            if (!closing) {
                closing = true;
                if (courseActions != null) courseActions.cancelAll();
                previews.shutdownNow();
                cleanup = CompletableFuture.runAsync(() -> {
                    // Allow an interrupted browser operation to finish recording its outcome before db.close().
                    synchronized (exerciseWork) {
                        try (db; focus; sync; extensions) {
                            reminders.release();
                        }
                    }
                }, worker);
                worker.shutdown();
            }
        }
        cleanup.join();
    }
}
