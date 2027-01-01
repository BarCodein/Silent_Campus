package org.quietcampus.app;

import org.quietcampus.core.CampusRules;
import org.quietcampus.core.InboxMarks;
import org.quietcampus.core.LocalTaskActions;
import org.quietcampus.core.LocalGroups;
import org.quietcampus.core.LocalTaskEditor;
import org.quietcampus.core.TaskStore;
import org.quietcampus.core.MessageContext;
import org.quietcampus.core.MessageDecision.Delivery;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.TaskProcessor;
import org.quietcampus.desktop.FocusStats;
import org.quietcampus.desktop.GroupMode;
import org.quietcampus.desktop.InboxMark;
import org.quietcampus.desktop.MessageFlags;
import org.quietcampus.dingtalk.AttendanceCard;
import org.quietcampus.desktop.RulePreview;
import org.quietcampus.desktop.SourceActivity;
import org.quietcampus.desktop.SourcePreferences;
import org.quietcampus.desktop.WorkspaceCommand;
import org.quietcampus.desktop.WorkspaceSettings;
import org.quietcampus.desktop.WorkspaceSnapshot;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.PrivateWorkspace;
import org.quietcampus.storage.PrivateMessageStore;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Serial background projection of durable source pages into local tasks and desktop snapshots. */
final class PersonalTimeline {
    private static final String GROUPS = "workspace.labels";
    private final PrivateWorkspace db;
    private final Clock clock;
    private Map<SourceKey, DwsBinding> bindings;
    private final boolean chatRules;
    private final Map<SourceKey, GroupMode> modes = new HashMap<>();
    private Map<SourceKey, String> courses = Map.of();
    private final Map<SourceKey, Long> projected = new HashMap<>();
    private final Map<SourceKey, List<RawItem>> pages = new HashMap<>();
    private final Map<ItemKey, MessageFlags> flags = new HashMap<>();
    private final PrivateMessageStore messages;
    private final Map<ItemKey, PrivateMessageStore.Facts> metadata = new HashMap<>();
    private WorkspaceSettings settings;
    private final TaskUpdates updates;
    private final LocalTaskEditor editor;
    private final InboxMarks marks;
    private final Map<ItemKey, InboxMarks.Mark> seen = new HashMap<>();
    private final Map<ItemKey, RawItem> originals = new HashMap<>();
    private Map<ItemKey, InboxMark> displayed = Map.of();
    private LocalGroups groups;
    private TaskProcessor processor;
    private String saved;
    private long revision;

    PersonalTimeline(PrivateWorkspace db, Map<SourceKey, DwsBinding> bindings, Clock clock) {
        this(db, bindings, clock, false);
    }

    PersonalTimeline(PrivateWorkspace db, Map<SourceKey, DwsBinding> bindings, Clock clock, boolean chatRules) {
        this.chatRules = chatRules;
        this.db = db;
        this.messages = new PrivateMessageStore(db);
        this.bindings = Map.copyOf(bindings);
        this.clock = clock;
        this.updates = new TaskUpdates(db.tasks());
        this.saved = db.processorState().orElse(null);
        this.editor = new LocalTaskEditor(db.tasks());
        marks = new InboxMarks(keys -> {
            var batch = db.metadataBatch(keys);
            return new InboxMarks.Batch(batch.version(), batch.values());
        }, (version, changes) -> db.updateMetadata(version, changes, Set.of()));
        groups = db.metadata(GROUPS).map(LocalGroups::new).orElseGet(LocalGroups::new);
        configure(WorkspacePreferences.load(db));
        if (chatRules) {
            bindings.forEach((key, chat) -> {
                if (chat.kind() == DwsBinding.Kind.GROUP) {
                    modes.put(key, db.metadata(modeKey(key)).map(GroupMode::valueOf).orElse(GroupMode.NORMAL));
                }
            });
            // Upgrade old workspaces without ringing again for the historical inbox.
            if (db.metadata("dingtalk.rules.v1").isEmpty()) {
                bindings.keySet().forEach(key -> processor.suppressHistory(db.inbox().items(key)));
                persist();
                db.putMetadata("dingtalk.rules.v1", "1");
            }
        }
    }

    private static String modeKey(SourceKey source) {
        return "chat.mode." + UUID.nameUUIDFromBytes(String.join("\0", source.pluginId(), source.account(),
                source.scope()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    void setGroupMode(SourceKey source, GroupMode expected, GroupMode desired) {
        if (expected == null || expected != modes.get(source)) throw new ConcurrentModificationException();
        if (desired == expected) return;
        processor.suppressHistory(db.inbox().items(source));
        persist();
        db.putMetadata(modeKey(source), desired.name());
        modes.put(source, desired);
        projected.remove(source);
    }

    void replaceChats(ChatScope.Change change) {
        var next = change.next().bindings();
        var labels = new LocalGroups(groups.exportState());
        change.names().forEach((key, name) -> {
            if (!name.isBlank() && name.length() <= 128) {
                labels.assign(key, Optional.empty(), new LocalGroups.Labels(false, false, Optional.of(name)));
            }
        });
        var version = db.metadataBatch(Set.of(GROUPS, ChatScope.KEY)).version();
        db.updateMetadata(version, Map.of(GROUPS, labels.exportState(), ChatScope.KEY, change.next().encode()), Set.of());
        groups = labels;
        for (var source : bindings.keySet()) {
            if (next.containsKey(source)) continue;
            for (var item : pages.getOrDefault(source, List.of())) {
                seen.remove(item.key());
                flags.remove(item.key());
                originals.remove(item.key());
                metadata.remove(item.key());
            }
            projected.remove(source);
            pages.remove(source);
            modes.remove(source);
        }
        bindings = next;
        next.forEach((key, b) -> {
            if (b.kind() == DwsBinding.Kind.GROUP) modes.putIfAbsent(key, GroupMode.NORMAL);
        });
    }

    private Delivery delivery(SourceKey key, PrivateMessageStore.Facts facts, Delivery fallback) {
        if (outgoing(facts)) return Delivery.SILENT;
        if (!chatRules || !bindings.containsKey(key)) return fallback;
        if (bindings.get(key).kind() == DwsBinding.Kind.DIRECT) return Delivery.URGENT;
        return switch (modes.get(key)) {
            case IMPORTANT -> Delivery.URGENT;
            case NORMAL -> Delivery.BRIEFING;
            case MUTED -> Delivery.SILENT;
        };
    }

    boolean priorityChat(SourceKey key) {
        var binding = bindings.get(key);
        return binding != null && (binding.kind() == DwsBinding.Kind.DIRECT || modes.get(key) == GroupMode.IMPORTANT);
    }

    WorkspaceSettings settings() {
        return settings;
    }

    void addCourses(Map<SourceKey, String> labels) {
        if (!java.util.Collections.disjoint(courses.keySet(), labels.keySet())
                || !java.util.Collections.disjoint(bindings.keySet(), labels.keySet())) {
            throw new IllegalStateException("Duplicate workspace source");
        }
        var combined = new HashMap<>(courses);
        combined.putAll(labels);
        courses = Map.copyOf(combined);
    }

    void requirePreview(Task task, RawItem item) {
        var source = item.key().source();
        if (!courses.containsKey(source) || !task.evidence().contains(item.key())
                || task.status() == Task.Status.CANCELLED
                || db.inbox().state(source).status() != SourceState.Status.CURRENT) {
            throw new ConcurrentModificationException();
        }
        requireCurrent(task);
        requireOriginal(item);
    }

    RulePreview preview(WorkspaceSettings draft) {
        // Evaluate both rules at the same instant, even when a large inbox crosses midnight.
        var fixed = Clock.fixed(clock.instant(), clock.getZone());
        var current = new CampusRules(fixed, WorkspacePreferences.rules(settings));
        var proposed = new CampusRules(fixed, WorkspacePreferences.rules(draft));
        int total = 0, urgentBefore = 0, urgentAfter = 0, silentBefore = 0, silentAfter = 0, changed = 0;
        for (var source : pages.values()) {
            for (var item : source) {
                if (lessonLog(item) || classroomNotice(item)) {
                    total++;
                    if (classroomNotice(item) && activeNotice(item)) {
                        urgentBefore++;
                        urgentAfter++;
                    }
                    continue;
                }
                var facts = metadata.get(item.key());
                var context = context(item, facts);
                var before = delivery(item.key().source(), facts, current.evaluate(item, context).delivery());
                var after = delivery(item.key().source(), facts, proposed.evaluate(item, context).delivery());
                total++;
                if (before == Delivery.URGENT) urgentBefore++;
                if (after == Delivery.URGENT) urgentAfter++;
                if (before == Delivery.SILENT) silentBefore++;
                if (after == Delivery.SILENT) silentAfter++;
                if (before != after) changed++;
            }
        }
        return new RulePreview(total, urgentBefore, urgentAfter, silentBefore, silentAfter, changed);
    }

    private void configure(WorkspaceSettings value) {
        var next = new CampusRules(clock, WorkspacePreferences.rules(value));
        processor = saved == null ? new TaskProcessor(db.tasks(), next) : new TaskProcessor(db.tasks(), next, saved);
        settings = value;
        projected.clear();
    }

    void apply(WorkspaceCommand.Settings command) {
        var value = command.settings();
        if (!WorkspacePreferences.rules(value).equals(WorkspacePreferences.rules(settings))
                || chatRules && value.remindersEnabled() != settings.remindersEnabled()) {
            pages.values().forEach(processor::suppressHistory);
            persist();
        }
        WorkspacePreferences.save(db, value);
        configure(value);
    }

    boolean allowsImmediate(RawItem item) {
        if (chatRules && bindings.containsKey(item.key().source())) return !processor.historySuppressed(item);
        return processor.allowsImmediate(item);
    }

    private SourcePreferences preferences(SourceKey source) {
        var labels = groups.labels(source, Optional.empty());
        return new SourcePreferences(labels.courseAlias().orElse(""), labels.importantContact(), labels.teacher());
    }

    void configureSource(SourceKey source, SourcePreferences expected, SourcePreferences desired) {
        var binding = bindings.get(source);
        if (binding == null || !preferences(source).equals(expected)) throw new ConcurrentModificationException();
        if (binding.kind() == DwsBinding.Kind.GROUP && (desired.teacher() || desired.importantContact())) {
            throw new IllegalArgumentException("Group membership does not establish identity");
        }
        var next = new LocalGroups(groups.exportState());
        next.assign(source, Optional.empty(), new LocalGroups.Labels(desired.importantContact(), desired.teacher(),
                Optional.of(desired.displayName()).filter(value -> !value.isBlank())));
        if (desired.teacher() != expected.teacher() || desired.importantContact() != expected.importantContact()) {
            processor.suppressHistory(pages.getOrDefault(source, List.of()));
            persist();
        }
        db.putMetadata(GROUPS, next.exportState());
        groups = next;
        projected.remove(source);
    }

    void create(UUID id, String title, Optional<Instant> dueAt) {
        editor.create(id, title, dueAt);
    }

    private TaskStore.Snapshot requireCurrent(Task task) {
        requireVisible(task);
        var current = db.tasks().find(task.id()).orElseThrow(ConcurrentModificationException::new);
        if (!current.task().equals(task)) throw new ConcurrentModificationException();
        return current;
    }

    void edit(Task expected, String title, Optional<Instant> dueAt) {
        editor.edit(requireCurrent(expected), title, dueAt);
    }

    void cancel(Task expected) {
        editor.cancel(requireCurrent(expected));
    }

    private void requireOriginal(RawItem item) {
        var source = item.key().source();
        if ((!bindings.containsKey(source) && !courses.containsKey(source)) || !item.equals(originals.get(item.key()))) {
            throw new ConcurrentModificationException();
        }
        // A background transport may have committed a revision before its UI callback arrived.
        if (!Long.valueOf(db.inbox().state(source).generation()).equals(projected.get(source))
                && !db.inbox().items(source).contains(item)) throw new ConcurrentModificationException();
    }

    void updateInbox(RawItem item, InboxMark expected, boolean read, boolean archived) {
        requireOriginal(item);
        var key = item.key();
        if (!expected.equals(displayed.get(key))) throw new ConcurrentModificationException();
        if (read != expected.read() && archived != expected.archived()) {
            throw new IllegalArgumentException("One inbox change per operation");
        }
        if (read == expected.read() && archived == expected.archived()) return;
        InboxMarks.Action action;
        if (read != expected.read()) action = read ? InboxMarks.Action.READ : InboxMarks.Action.UNREAD;
        else action = archived ? InboxMarks.Action.ARCHIVE : InboxMarks.Action.RESTORE;
        seen.put(key, marks.change(seen.get(key), action));
    }

    void followUp(RawItem item, String title, Optional<Instant> dueAt) {
        requireOriginal(item);
        var result = processor.followUp(item, context(item, metadata.get(item.key())), title, dueAt);
        if (result.created()) processor.suppressHistory(List.of(item));
        persist();
    }

    void editFollowUp(Task task, String title, Optional<Instant> dueAt) {
        processor.editFollowUp(requireCurrent(task), title, dueAt);
        persist();
    }

    Optional<TaskStore.Snapshot> exerciseTask(RawItem item) {
        var matches = updates.snapshot().stream().filter(task -> task.status() == Task.Status.OPEN
                && task.evidence().equals(List.of(item.key())) && !processor.isFollowUp(task)).limit(2).toList();
        return matches.size() == 1 ? Optional.of(requireCurrent(matches.getFirst())) : Optional.empty();
    }

    // Remember the exact open task before dispatch. A later user edit or reopening changes its version.
    private static String exerciseLink(RawItem item) {
        return "mooc.task.v1." + UUID.nameUUIDFromBytes(DelegationStore.key(item.key())
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static String exerciseVersion(RawItem item, TaskStore.Snapshot task) {
        return item.revision() + "|" + task.task().id() + "|" + task.version();
    }

    void linkExercise(RawItem item, TaskStore.Snapshot expected) {
        db.putMetadata(exerciseLink(item), exerciseVersion(item, expected));
    }

    void restoreExercise(RawItem item) {
        db.metadata(exerciseLink(item)).ifPresent(version -> exerciseTask(item)
                .filter(task -> version.equals(exerciseVersion(item, task))).ifPresent(this::completeExercise));
    }

    void completeExercise(TaskStore.Snapshot expected) {
        if (db.tasks().find(expected.task().id()).filter(expected::equals).isPresent()) {
            new LocalTaskActions(db.tasks()).setStatus(expected.task(), Task.Status.COMPLETED);
        }
    }

    void apply(WorkspaceCommand.Status command) {
        requireVisible(command.task());
        new LocalTaskActions(db.tasks()).setStatus(command.task(), command.target());
    }

    private void requireVisible(Task task) {
        if (task.evidence().stream().anyMatch(k -> !bindings.containsKey(k.source()) && !courses.containsKey(k.source()))) {
            throw new ConcurrentModificationException();
        }
    }

    void apply(WorkspaceCommand.Deadline command) {
        processor.resolve(requireCurrent(command.task()), Optional.of(command.dueAt()));
        persist();
    }

    private void persist() {
        String state = processor.exportState();
        if (!state.equals(saved)) {
            db.putProcessorState(state);
            saved = state;
        }
    }

    private static boolean outgoing(PrivateMessageStore.Facts facts) {
        return facts != null && facts.outgoing().orElse(false);
    }

    private MessageContext context(RawItem item, PrivateMessageStore.Facts facts) {
        if (courses.containsKey(item.key().source())) return MessageContext.empty();
        var binding = bindings.get(item.key().source());
        boolean direct = binding.kind() == DwsBinding.Kind.DIRECT && !outgoing(facts);
        // An old row may contain only the update time, which is unsafe for relative deadlines.
        var sent = facts == null ? Optional.<Instant>empty() : Optional.of(facts.sentAt());
        boolean mentioned = facts != null && !outgoing(facts) && facts.mentioned().orElse(false);
        var sender = facts == null || outgoing(facts) ? Optional.<String>empty() : facts.senderAlias();
        var base = new MessageContext(direct, mentioned, false, false, Optional.empty(), sent, Optional.empty());
        return groups.resolve(item.key().source(), sender, base).context();
    }

    private boolean lessonLog(RawItem item) {
        return courses.containsKey(item.key().source()) && item.kind() == RawItem.Kind.LESSON;
    }

    static boolean classroomNotice(RawItem item) {
        return item.kind() == RawItem.Kind.ANNOUNCEMENT
                && CourseConnectorHost.Slot.LESSON.source.equals(item.key().source());
    }

    private boolean activeNotice(RawItem item) {
        var now = clock.instant();
        return item.progress() != RawItem.Progress.DONE && !item.observedAt().isAfter(now)
                && item.dueAt().map(now::isBefore).orElseGet(() -> item.observedAt().isAfter(now.minusSeconds(600)));
    }

    private void project(SourceKey source, SourceState state) {
        if (Long.valueOf(state.generation()).equals(projected.get(source))) return;
        var history = courses.containsKey(source)
                ? new PrivateMessageStore.History(db.inbox().items(source), Map.of()) : messages.history(source);
        var items = history.items();
        var changes = new HashMap<ItemKey, MessageFlags>();
        for (var item : items) {
            // A log can mention quizzes or check-ins without assigning either to this user.
            if (lessonLog(item) || classroomNotice(item)) {
                var delivery = classroomNotice(item) && activeNotice(item) ? Delivery.URGENT : Delivery.BRIEFING;
                changes.put(item.key(), new MessageFlags(false, false, false, delivery));
                continue;
            }
            var facts = history.facts().get(item.key());
            var hint = courses.containsKey(source) ? MessageFlags.CardHint.NONE
                    : switch (AttendanceCard.classify(item, bindings.get(source).kind())) {
                case GROUP_SUMMARY_CANDIDATE -> MessageFlags.CardHint.ATTENDANCE_SUMMARY;
                case MEMBER_RECEIPT_CANDIDATE -> MessageFlags.CardHint.MEMBER_RECEIPT;
                case UNCLASSIFIED -> MessageFlags.CardHint.NONE;
            };
            boolean managed = chatRules && bindings.containsKey(source);
            var sentAt = facts == null ? Optional.<Instant>empty() : Optional.of(facts.sentAt());
            if (outgoing(facts)) {
                boolean direct = managed && bindings.get(source).kind() == DwsBinding.Kind.DIRECT;
                changes.put(item.key(), new MessageFlags(direct, false, false, Delivery.SILENT, hint, managed, sentAt));
                continue;
            }
            var context = context(item, facts);
            var result = processor.project(item, context);
            changes.put(item.key(), new MessageFlags(context.privateChat(), context.mentioned(),
                    context.importantContact() || context.teacher(), delivery(source, facts, result.delivery()),
                    hint, managed, sentAt));
        }
        persist();
        seen.putAll(marks.observe(items));
        for (var item : items) {
            originals.put(item.key(), item);
            metadata.remove(item.key());
        }
        metadata.putAll(history.facts());
        pages.put(source, items);
        flags.putAll(changes);
        projected.put(source, state.generation());
    }

    WorkspaceSnapshot snapshot(Set<SourceKey> paused, Set<SourceKey> busy, FocusStats focus,
                               Map<SourceKey, SourceActivity.Live> live) {
        var states = new HashMap<SourceKey, SourceState>();
        var activity = new HashMap<SourceKey, SourceActivity>();
        var items = new ArrayList<RawItem>();
        var included = new java.util.HashSet<>(bindings.keySet());
        included.addAll(courses.keySet());
        for (var source : included) {
            var state = db.inbox().state(source);
            project(source, state);
            states.put(source, state);
            boolean course = courses.containsKey(source);
            var label = course ? new SourcePreferences(courses.get(source), false, false) : preferences(source);
            activity.put(source, new SourceActivity(paused.contains(source), busy.contains(source), true,
                    live.getOrDefault(source, SourceActivity.Live.OFF), label, !course,
                    !course && bindings.get(source).kind() == DwsBinding.Kind.DIRECT, Optional.ofNullable(modes.get(source))));
            items.addAll(pages.get(source));
        }
        items.sort(Comparator.comparingLong(RawItem::revision).reversed()
                .thenComparing(item -> item.key().source().scope()).thenComparing(item -> item.key().localId()));
        var tasks = updates.snapshot().stream()
                .filter(task -> task.evidence().stream().allMatch(key -> included.contains(key.source())))
                .filter(task -> task.evidence().isEmpty() || processor.isFollowUp(task)
                        || task.evidence().stream().anyMatch(key -> modes.get(key.source()) != GroupMode.MUTED))
                .toList();
        var candidates = new HashMap<UUID, List<Instant>>();
        var editable = new HashMap<ItemKey, UUID>();
        for (var task : tasks) {
            if (processor.isFollowUp(task)) {
                task.evidence().forEach(key -> editable.put(key, task.id()));
            }
            if (task.status() == Task.Status.NEEDS_CONFIRMATION) {
                candidates.put(task.id(), processor.deadlineCandidates(task.id()));
            }
        }
        var inbox = new HashMap<ItemKey, InboxMark>();
        seen.forEach((key, mark) -> inbox.put(key, new InboxMark(mark.read(), mark.archived(),
                Optional.ofNullable(editable.get(key)), mark.version())));
        displayed = Map.copyOf(inbox);
        return new WorkspaceSnapshot(++revision, items, tasks, states, settings, focus, activity, flags,
                candidates, displayed);
    }
}
