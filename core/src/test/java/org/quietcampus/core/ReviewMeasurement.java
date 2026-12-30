package org.quietcampus.core;

import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.quietcampus.core.RuleFixture.*;

public final class ReviewMeasurement {
    static final MessageContext COURSE = new MessageContext(false, false, false, false,
            Optional.of("course-mapping"), Optional.of(NOW), Optional.empty());
    static final String TITLE = "数据结构实验报告第一章";
    final Map<ItemKey, DuplicateReview.Evidence> evidence = new HashMap<>();
    final List<TaskStore.Snapshot> rows = new ArrayList<>();
    final DuplicateReview review = new DuplicateReview(RULES);
    final TaskStore.Snapshot selected = add(FIRST, TITLE, NOW, COURSE);

    TaskStore.Snapshot add(SourceKey source, String title, Instant due, MessageContext context) {
        long n = rows.size() + 1;
        var key = new ItemKey(source, "synthetic-" + n);
        var item = work(key, 1, title, due);
        return addItem(n, item, context, Task.Status.OPEN);
    }

    TaskStore.Snapshot addItem(long n, RawItem item, MessageContext context, Task.Status status) {
        evidence.put(item.key(), new DuplicateReview.Evidence(item, context));
        var task = new Task(new UUID(0, n), item.title(), item.dueAt(), status,
                Task.Urgency.BRIEFING, Task.Handler.HUMAN, List.of(item.key()));
        var row = new TaskStore.Snapshot(task, 1);
        rows.add(row);
        return row;
    }

    void populate() {
        for (int i = 0; i < 1999; i++) {
            var source = i % 4 == 0 ? new SourceKey("offline", "foreign", "class") : SECOND;
            add(source, TITLE, NOW.plusSeconds(i + 1L), COURSE);
        }
    }

    List<DuplicateReview.Suggestion> suggestions() {
        return review.suggest(selected, rows, evidence, 20);
    }

    public static void main(String[] args) {
        var fixture = new ReviewMeasurement();
        fixture.populate();
        for (int i = 0; i < 4; i++) fixture.suggestions();
        long[] elapsed = new long[11];
        for (int i = 0; i < elapsed.length; i++) {
            long begin = System.nanoTime();
            var suggestions = fixture.suggestions();
            elapsed[i] = System.nanoTime() - begin;
            if (suggestions.size() != 20 || suggestions.stream().anyMatch(s ->
                    !s.candidate().task().evidence().getFirst().source().equals(SECOND))) {
                throw new AssertionError("Review isolation failed");
            }
        }
        Arrays.sort(elapsed);
        System.out.printf(Locale.ROOT, "2000 tasks | same title | 500 foreign | top 20 | 4 warmup + 11 runs"
                + " | median %.2f ms%n", elapsed[5] / 1_000_000.0);
    }
}
