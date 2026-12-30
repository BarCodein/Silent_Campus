package org.quietcampus.app;

import org.quietcampus.core.CampusRules;
import org.quietcampus.core.LocalTaskActions;
import org.quietcampus.core.LocalGroups;
import org.quietcampus.core.LocalTaskEditor;
import org.quietcampus.core.TaskStore;
import org.quietcampus.core.MessageContext;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.TaskProcessor;
import org.quietcampus.desktop.FocusStats;
import org.quietcampus.desktop.MessageFlags;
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
    private final Map<SourceKey, DwsBinding> bindings;
    private final Map<SourceKey, Long> projected = new HashMap<>();
    private final Map<SourceKey, List<RawItem>> pages = new HashMap<>();
    private final Map<ItemKey, MessageFlags> flags = new HashMap<>();
    private WorkspaceSettings settings;
    private final TaskUpdates updates;
    private final LocalTaskEditor editor;
    private LocalGroups groups;
    private TaskProcessor processor;
    private String saved;
    private long revision;

    PersonalTimeline(PrivateWorkspace db, Map<SourceKey, DwsBinding> bindings, Clock clock) {
        this.db = db;
        this.bindings = Map.copyOf(bindings);
        this.clock = clock;
        this.updates = new TaskUpdates(db.tasks());
        this.saved = db.processorState().orElse(null);
        this.editor = new LocalTaskEditor(db.tasks());
        groups = db.metadata(GROUPS).map(LocalGroups::new).orElseGet(LocalGroups::new);
        configure(WorkspacePreferences.load(db));
    }

    WorkspaceSettings settings() {
        return settings;
    }

    private void configure(WorkspaceSettings value) {
        var next = new CampusRules(clock, WorkspacePreferences.rules(value));
        processor = saved == null ? new TaskProcessor(db.tasks(), next) : new TaskProcessor(db.tasks(), next, saved);
        settings = value;
        projected.clear();
    }

    void apply(WorkspaceCommand.Settings command) {
        var value = command.settings();
        if (!WorkspacePreferences.rules(value).equals(WorkspacePreferences.rules(settings))) {
            pages.values().forEach(processor::suppressHistory);
            persist();
        }
        WorkspacePreferences.save(db, value);
        configure(value);
    }

    boolean allowsImmediate(RawItem item) {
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

    void apply(WorkspaceCommand.Status command) {
        new LocalTaskActions(db.tasks()).setStatus(command.task(), command.target());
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

    private MessageContext context(RawItem item) {
        var binding = bindings.get(item.key().source());
        boolean direct = binding.kind() == DwsBinding.Kind.DIRECT;
        // DWS uses the remote timestamp as revision. Never substitute the time we pulled a page.
        var base = new MessageContext(direct, false, false, false, Optional.empty(),
                Optional.of(Instant.ofEpochMilli(item.revision())), Optional.empty());
        return groups.resolve(item.key().source(), Optional.empty(), base).context();
    }

    private void project(SourceKey source, SourceState state) {
        if (Long.valueOf(state.generation()).equals(projected.get(source))) return;
        var items = db.inbox().items(source);
        var changes = new HashMap<ItemKey, MessageFlags>();
        for (var item : items) {
            var context = context(item);
            var result = processor.project(item, context);
            changes.put(item.key(), new MessageFlags(context.privateChat(), context.mentioned(),
                    context.importantContact() || context.teacher(), result.delivery()));
        }
        persist();
        pages.put(source, items);
        flags.putAll(changes);
        projected.put(source, state.generation());
    }

    WorkspaceSnapshot snapshot(Set<SourceKey> paused, Set<SourceKey> busy, FocusStats focus,
                               Map<SourceKey, SourceActivity.Live> live) {
        var states = new HashMap<SourceKey, SourceState>();
        var activity = new HashMap<SourceKey, SourceActivity>();
        var items = new ArrayList<RawItem>();
        for (var source : bindings.keySet()) {
            var state = db.inbox().state(source);
            project(source, state);
            states.put(source, state);
            activity.put(source, new SourceActivity(paused.contains(source), busy.contains(source), true,
                    live.getOrDefault(source, SourceActivity.Live.OFF), preferences(source), true,
                    bindings.get(source).kind() == DwsBinding.Kind.DIRECT));
            items.addAll(pages.get(source));
        }
        items.sort(Comparator.comparingLong(RawItem::revision).reversed()
                .thenComparing(item -> item.key().source().scope()).thenComparing(item -> item.key().localId()));
        var tasks = updates.snapshot();
        var candidates = new HashMap<UUID, List<Instant>>();
        for (var task : tasks) {
            if (task.status() == Task.Status.NEEDS_CONFIRMATION) {
                candidates.put(task.id(), processor.deadlineCandidates(task.id()));
            }
        }
        return new WorkspaceSnapshot(++revision, items, tasks, states, settings, focus, activity, flags, candidates);
    }
}
