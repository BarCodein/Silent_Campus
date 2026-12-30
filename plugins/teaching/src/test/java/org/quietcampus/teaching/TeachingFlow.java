package org.quietcampus.teaching;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.core.CampusRules;
import org.quietcampus.core.DailyBriefing;
import org.quietcampus.core.InboxMarks;
import org.quietcampus.core.MessageContext;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.ReminderPlan;
import org.quietcampus.core.ReminderPlanner;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncService;
import org.quietcampus.core.TaskProcessor;
import org.quietcampus.core.TaskStore;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;

/** 只给离线验收使用的宿主。临时密钥仅在内存，使用真实仓储、任务处理器与简报。 */
final class TeachingFlow implements AutoCloseable {
    final Path file;
    final Clock clock;
    final SecretKey key;
    PrivateWorkspace db;
    TaskProcessor processor;
    InboxMarks marks;

    TeachingFlow(Path directory, Clock clock) throws GeneralSecurityException {
        this.clock = clock;
        file = directory.resolve("teaching.qc");
        var generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        key = generator.generateKey();
        attach(new PrivateWorkspace(file, key));
    }

    void reopen() {
        db.close();
        attach(PrivateWorkspace.openExisting(file, key));
    }

    private void attach(PrivateWorkspace workspace) {
        db = workspace;
        var rules = new CampusRules(clock);
        processor = db.processorState().map(state -> new TaskProcessor(db.tasks(), rules, state))
                .orElseGet(() -> new TaskProcessor(db.tasks(), rules));
        marks = new InboxMarks(keys -> {
            var batch = db.metadataBatch(keys);
            return new InboxMarks.Batch(batch.version(), batch.values());
        }, (version, changes) -> db.updateMetadata(version, changes, Set.of()));
    }

    SourceState pull(CourseBinding binding, TeachingReader reader) throws InterruptedException {
        PullInput input = switch (binding.source().pluginId()) {
            case MoocInput.ID -> new MoocInput(binding, reader, clock);
            case YuketangInput.ID -> new YuketangInput(binding, reader, clock);
            default -> throw new IllegalArgumentException();
        };
        try (var catalog = new PluginCatalog(List.of(input))) {
            assertFalse(catalog.capabilities().get(input.id()).enabled());
            catalog.enable(input.id());
            return new SyncService(catalog, db.inbox(), clock, CampusPlugin.Origin.LIVE).pullOnce(binding.source());
        }
    }

    void importList(CourseBinding binding, String table) throws InputFailure, InterruptedException {
        var before = db.inbox().state(binding.source());
        var page = new VisibleTaskImport(binding, clock).parse(table, before.cursor());
        commit(binding.source(), before, page);
    }

    void commit(SourceKey source, SourceState before, PullInput.Page page) {
        assertFalse(page.hasMore());
        var after = new SourceState(Math.incrementExact(before.generation()), page.nextCursor(),
                SourceState.Status.CURRENT, Optional.of(clock.instant()));
        db.inbox().commit(source, after, page.items());
    }

    List<RawItem> rows(SourceKey source) {
        return db.inbox().items(source);
    }

    List<TaskStore.Snapshot> tasks() {
        var page = db.tasks().page(TaskStore.Query.all(), Optional.empty(), 200);
        assertFalse(page.next().isPresent());
        return page.entries();
    }

    record View(int changed, DailyBriefing.Report daily, ReminderPlan plan, TeachingProjection selection) {}

    View project(SourceKey source, boolean focus) {
        var rows = rows(source);
        var observed = marks.observe(rows);
        var selection = TeachingProjection.select(source, rows);
        int changes = 0;
        var messages = new ArrayList<DailyBriefing.Message>();
        for (var item : rows) {
            if (!selection.readyKeys().contains(item.key())) {
                messages.add(new DailyBriefing.Message(item, observed.get(item.key()), false));
                continue;
            }
            var context = MessageContext.empty();
            var result = processor.process(item, context);
            if (result.changed()) changes++;
            messages.add(new DailyBriefing.Message(item, observed.get(item.key()), context, result.decision()));
        }
        db.putProcessorState(processor.exportState());
        var tasks = tasks().stream().filter(row -> row.task().evidence().stream()
                .anyMatch(selection.readyKeys()::contains)).toList();
        var daily = new DailyBriefing(clock).build(messages, tasks.stream().map(TaskStore.Snapshot::task).toList());
        var plan = new ReminderPlanner(clock).plan(tasks, focus);
        return new View(changes, daily, plan, selection);
    }

    @Override public void close() {
        db.close();
    }
}
