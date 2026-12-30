package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncScheduler;
import org.quietcampus.core.SyncService;
import org.quietcampus.dingtalk.DingTalkInput;
import org.quietcampus.dingtalk.HistoryReader;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.SqliteInboxStore;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.dingtalk.HistoryReader.*;

class DingTalkSchedulerTest {
    private static final SourceKey SOURCE = new SourceKey(DingTalkInput.ID, "synthetic", "group");
    private static final Instant NOW = Instant.parse("2026-01-10T00:00:00Z");

    @TempDir Path directory;

    private SqliteInboxStore reopen() {
        return new SqliteInboxStore(directory.resolve("scheduler.db"));
    }

    private SyncScheduler.Result run(HistoryReader reader, int maxPages) throws Exception {
        var clock = Clock.fixed(NOW, ZoneOffset.UTC);
        var input = new DingTalkInput(reader, Set.of(SOURCE), clock, CampusPlugin.Origin.DEMO);
        try (var plugins = new PluginCatalog(List.of(input));
             var scheduler = new SyncScheduler(new SyncService(plugins, reopen(), clock, CampusPlugin.Origin.DEMO))) {
            var limits = new SyncScheduler.Limits(maxPages, Duration.ofSeconds(15), 2,
                    Duration.ofMillis(1), Duration.ofMillis(5));
            return scheduler.start(SOURCE, limits).toCompletableFuture().get(20, TimeUnit.SECONDS);
        }
    }

    @Test
    void rotatingEmptyPagesStopAtCycleWithoutSkippingFailedPage() throws Exception {
        var round = run(q -> {
            var next = q.pageToken().orElse("").equals("one") ? "two" : "one";
            return new Batch(SOURCE, List.of(), Coverage.MORE, Optional.of(next));
        }, 10);
        assertEquals(SyncScheduler.Stop.INVALID_DATA, round.stop());
        assertEquals(2, round.pages());
        assertEquals(SourceState.Status.INVALID_DATA, reopen().state(SOURCE).status());
        var recovery = run(q -> {
            assertEquals(Optional.of("two"), q.pageToken());
            return new Batch(SOURCE, List.of(), Coverage.COMPLETE, Optional.empty());
        }, 2);
        assertEquals(SyncScheduler.Stop.CURRENT, recovery.stop());
    }

    @Test
    void loginRequiredDoesNotConsumeRetryBudget() throws Exception {
        var round = run(q -> { throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED); }, 10);
        assertEquals(SyncScheduler.Stop.LOGIN_REQUIRED, round.stop());
        assertEquals(0, round.retries());
        assertTrue(reopen().state(SOURCE).lastSuccess().isEmpty());
    }

    @Test
    void replayManyRevisionsAcrossPageLimitRestartAndTransportRetry() throws Exception {
        var messages = new ArrayList<Message>();
        for (int i = 0; i < 500; i++) {
            for (int revision = 0; revision < 4; revision++) {
                var message = new Message(SOURCE, "msg-" + i, NOW.minusSeconds(100),
                        Optional.of(NOW.minusSeconds(90 - revision)), Type.INTERACTIVE_CARD, "v" + revision);
                messages.add(message);
                messages.add(message);
            }
        }
        Collections.shuffle(messages, new Random(31));
        var failures = new AtomicInteger();
        HistoryReader reader = q -> {
            int start = q.pageToken().map(Integer::parseInt).orElse(0);
            if (start == 1000 && failures.getAndIncrement() == 0) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            int end = Math.min(start + 100, messages.size());
            boolean more = end < messages.size();
            return new Batch(SOURCE, messages.subList(start, end), more ? Coverage.MORE : Coverage.COMPLETE,
                    more ? Optional.of(String.valueOf(end)) : Optional.empty());
        };
        var first = run(reader, 10);
        assertEquals(SyncScheduler.Stop.PAGE_LIMIT, first.stop());
        assertEquals(10, first.pages());
        var second = run(reader, 40);
        assertEquals(SyncScheduler.Stop.CURRENT, second.stop());
        assertEquals(30, second.pages());
        assertEquals(1, second.retries());
        var rows = reopen().items(SOURCE);
        assertEquals(500, rows.size());
        assertTrue(rows.stream().allMatch(row -> row.body().equals("v3")));
        assertEquals(41, reopen().state(SOURCE).generation());
    }
}
