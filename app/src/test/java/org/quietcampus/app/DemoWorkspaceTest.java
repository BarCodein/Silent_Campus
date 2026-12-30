package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.SqliteInboxStore;
import org.quietcampus.storage.SqliteTaskStore;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DemoWorkspaceTest {
    @TempDir Path directory;

    @Test
    void opensEarlyV2DemoWithExistingMessagesAndNoCatalogThenRestarts() throws Exception {
        Path path = directory.resolve("inbox.db");
        var inbox = new SqliteInboxStore(path);
        var previous = Main.syncDemo(inbox);
        var originalKeys = inbox.items(Main.DEMO).stream().map(RawItem::key).toList();
        assertEquals(3, originalKeys.size());
        // The first v2 demo synced the inbox before task materialization was introduced.
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + path.toUri().toASCIIString());
             var statement = connection.createStatement()) {
            statement.execute("DROP TABLE task_catalog");
        }

        var migrated = DemoWorkspace.load(path);
        assertEquals(SourceState.Status.CURRENT, migrated.state().status());
        assertTrue(migrated.state().generation() > previous.generation());
        // The demo plugin refreshes dates at local midnight. Compare stable identities here.
        assertEquals(originalKeys, migrated.items().stream().map(RawItem::key).toList());
        assertEquals(2, migrated.tasks().size());
        assertEquals(2, migrated.tasks().stream().flatMap(task -> task.evidence().stream()).distinct().count());

        var restarted = DemoWorkspace.load(path);
        assertEquals(originalKeys, restarted.items().stream().map(RawItem::key).toList());
        assertEquals(migrated.tasks().stream().map(Task::id).toList(),
                restarted.tasks().stream().map(Task::id).toList());
        assertEquals(migrated.tasks().stream().map(Task::evidence).toList(),
                restarted.tasks().stream().map(Task::evidence).toList());
    }

    @Test
    void reconstructsLinkedTasksAndKeepsReplaysIdempotent() throws Exception {
        Path path = directory.resolve("workspace.db");
        var first = DemoWorkspace.load(path);
        assertEquals(SourceState.Status.CURRENT, first.state().status());
        assertEquals(3, first.items().size());
        assertEquals(2, first.tasks().size());
        var expected = first.items().stream().filter(i -> i.kind() != RawItem.Kind.ANNOUNCEMENT)
                .map(RawItem::key).toList();
        for (var task : first.tasks()) {
            assertEquals(1, task.evidence().size());
            assertTrue(expected.contains(task.evidence().getFirst()));
            assertTrue(task.dueAt().isPresent());
        }
        assertEquals(2, first.tasks().stream().flatMap(t -> t.evidence().stream()).distinct().count());
        var second = DemoWorkspace.load(path);
        assertEquals(first.tasks(), second.tasks());
        var tasks = new SqliteTaskStore(path);
        for (var task : second.tasks()) {
            assertEquals(1, tasks.find(task.id()).orElseThrow().version());
        }
    }

    @Test
    void localCompletionAndDeadlineOverrideSurviveResync() throws Exception {
        Path path = directory.resolve("workspace.db");
        var initial = DemoWorkspace.load(path);
        var tasks = new SqliteTaskStore(path);
        var assignment = initial.tasks().getFirst();
        var done = new Task(assignment.id(), assignment.title(), assignment.dueAt(),
                Task.Status.COMPLETED, assignment.urgency(), assignment.handler(), assignment.evidence());
        tasks.save(done, 1);
        var quiz = initial.tasks().getLast();
        var changed = new Task(quiz.id(), quiz.title(), Optional.empty(),
                Task.Status.OPEN, Task.Urgency.URGENT, quiz.handler(), quiz.evidence());
        tasks.save(changed, 1);
        var next = DemoWorkspace.load(path);
        assertTrue(next.tasks().containsAll(List.of(done, changed)));
        assertTrue(next.items().stream().noneMatch(i -> i.progress() == RawItem.Progress.DONE));
    }

    @Test
    void doesNotDropManualTasksPastTheFirstPage() throws Exception {
        Path path = directory.resolve("workspace.db");
        var tasks = new SqliteTaskStore(path);
        for (int i = 1; i <= 101; i++) {
            tasks.save(new Task(new UUID(0, i), "手动事项 " + i, Optional.empty(), Task.Status.OPEN,
                    Task.Urgency.BRIEFING, Task.Handler.HUMAN, List.of()), 0);
        }
        var workspace = DemoWorkspace.load(path);
        assertEquals(103, workspace.tasks().size());
        assertEquals(103, workspace.tasks().stream().map(Task::id).distinct().count());
    }
}
