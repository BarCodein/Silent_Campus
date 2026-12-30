package org.quietcampus.core;

import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import static org.quietcampus.core.RuleFixture.*;

/** 可手动重复的合成回放测量。脱离 JUnit 计时，不把机器速度当作断言。 */
public final class ReplayMeasurement {
    static final class CountingTasks extends MemoryTasks {
        int reads;

        @Override
        public synchronized Optional<Snapshot> find(UUID id) {
            reads++;
            return super.find(id);
        }
    }

    record Sample(long nanos, int reads, int writes, int decisions) {}

    private final CountingTasks tasks = new CountingTasks();
    private final List<RawItem> items = new ArrayList<>();
    private final List<MessageDecision> expected = new ArrayList<>();
    private final String checkpoint;

    ReplayMeasurement(int count) {
        var processor = new TaskProcessor(tasks, RULES);
        for (int i = 0; i < count; i++) {
            ItemKey key = new ItemKey(FIRST, "fixture-" + i);
            var item = i % 4 == 0
                    ? new RawItem(key, 1, RawItem.Kind.MESSAGE, "群消息", "收到", NOW, Optional.empty(), RawItem.Progress.UNKNOWN)
                    : work(key, 1, "合成课程作业", NOW.plusSeconds(300L + i));
            items.add(item);
            expected.add(processor.process(item, EMPTY).decision());
        }
        checkpoint = processor.exportState();
    }

    Sample measure(boolean projection) {
        tasks.reads = 0;
        int before = tasks.saves;
        long start = System.nanoTime();
        var processor = new TaskProcessor(tasks, RULES, checkpoint);
        int matches = 0;
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            var result = projection ? processor.project(item, EMPTY) : processor.process(item, EMPTY).decision();
            if (expected.get(i).equals(result)) matches++;
        }
        String exported = processor.exportState();
        long elapsed = System.nanoTime() - start;
        if (matches != expected.size() || !checkpoint.equals(exported) || before != tasks.saves) {
            throw new AssertionError("Replay changed classification, checkpoint or tasks");
        }
        return new Sample(elapsed, tasks.reads, tasks.saves - before, matches);
    }

    public static void main(String[] args) {
        var replay = new ReplayMeasurement(2000);
        for (int i = 0; i < 4; i++) {
            replay.measure(false);
            replay.measure(true);
        }
        long[] full = new long[11];
        long[] projection = new long[11];
        for (int i = 0; i < full.length; i++) {
            var first = replay.measure(i % 2 == 0);
            var second = replay.measure(i % 2 != 0);
            var eager = i % 2 == 0 ? second : first;
            var fast = i % 2 == 0 ? first : second;
            if (eager.reads() != 1500 || fast.reads() != 0) throw new AssertionError("Unexpected lookup count");
            full[i] = eager.nanos();
            projection[i] = fast.nanos();
        }
        Arrays.sort(full);
        Arrays.sort(projection);
        System.out.printf(Locale.ROOT,
                "2000 decisions | 1500 tasks | 4 warmup + 11 paired runs | median process %.2f ms (1500 reads)"
                        + " | project %.2f ms (0 reads) | 0 writes | same decisions + state%n",
                full[5] / 1_000_000.0, projection[5] / 1_000_000.0);
    }
}
