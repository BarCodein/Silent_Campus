package org.quietcampus.storage;

import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

final class TaskFixture {
    static final Instant TIME = Instant.parse("2026-12-29T15:59:59.999999999Z");
    static final ItemKey FIRST = new ItemKey(new SourceKey("demo", "a'?", "范围\n一"), "id'1");
    static final ItemKey SECOND = new ItemKey(new SourceKey("demo", "b", "范围\n一"), "id'1");

    private TaskFixture() {}

    static Task task(long id, Instant due, Task.Status status, ItemKey... evidence) {
        return new Task(new UUID(0, id), "样本 '); DROP TABLE tasks; --\n?", Optional.ofNullable(due), status,
                Task.Urgency.UNASSESSED, Task.Handler.HUMAN, List.of(evidence));
    }

    static void addItem(Path file, ItemKey key, long generation) {
        var inbox = new SqliteInboxStore(file);
        var state = new SourceState(generation, Optional.of("page" + generation),
                SourceState.Status.CURRENT, Optional.of(TIME));
        var item = new RawItem(key, generation, RawItem.Kind.MESSAGE, "样本", "", TIME, Optional.empty(),
                RawItem.Progress.UNKNOWN);
        inbox.commit(key.source(), state, List.of(item));
    }
}
