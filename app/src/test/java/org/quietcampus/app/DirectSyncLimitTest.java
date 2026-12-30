package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncScheduler;
import org.quietcampus.desktop.WorkspaceCommand;
import org.quietcampus.desktop.WorkspaceSnapshot;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.dingtalk.HistoryReader;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.storage.PrivateMessageStore;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.spec.SecretKeySpec;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.app.DirectWindowCheck.SOURCE;
import static org.quietcampus.dingtalk.HistoryReader.*;

/** Synthetic readers, throwaway encrypted storage and an in-memory screen. No CLI or JavaFX startup. */
@Timeout(20)
class DirectSyncLimitTest {
    @TempDir Path directory;
    private final SecretKeySpec key = new SecretKeySpec(new byte[32], "AES");
    private final PersonalHostTest.TestClock clock = new PersonalHostTest.TestClock();

    private PrivateWorkspace workspace() {
        return new PrivateWorkspace(directory.resolve("sample.qc"), key);
    }

    private static Message message(Query query) {
        return new Message(SOURCE, "sample", query.fromInclusive(), Optional.empty(), Type.TEXT, "合成私聊");
    }

    private static Batch complete(Message... messages) {
        return new Batch(SOURCE, List.of(messages), Coverage.COMPLETE, Optional.empty());
    }

    private static Batch more(Message... messages) {
        return new Batch(SOURCE, List.of(messages), Coverage.MORE, Optional.of("synthetic-next"));
    }

    private static SyncScheduler.Result request(PersonalSync sync) throws Exception {
        return sync.request(SOURCE).toCompletableFuture().get(6, TimeUnit.SECONDS);
    }

    private static void skipped(PersonalSync sync) throws Exception {
        var result = request(sync);
        assertEquals(SyncScheduler.Stop.CANCELLED, result.stop());
        assertEquals(0, result.pages());
        assertTrue(result.lastCommit().isEmpty());
    }

    private void start(PersonalSync sync, DirectWindowCheck.Gate gate) {
        sync.setEnabled(SOURCE, true);
        gate.arm();
        clock.advance(3);
    }

    @Test void startupAndWindowBoundaryDoNotPollAndMoreSurvivesRepeatedSignalsAndReopen() throws Exception {
        var calls = new AtomicInteger();
        var start = clock.instant().plusSeconds(1);
        var gate = new DirectWindowCheck.Gate(query -> {
            calls.incrementAndGet();
            assertEquals(SOURCE, query.source());
            assertEquals(start, query.fromInclusive());
            assertTrue(query.pageToken().isEmpty());
            return more(message(query));
        }, clock);
        SourceState committed;
        try (var db = workspace(); var sync = gate.connect(db, null); gate) {
            sync.setEnabled(SOURCE, true);
            skipped(sync);
            assertEquals(start, gate.arm());
            clock.advance(1);
            skipped(sync);
            assertEquals(SourceState.initial(), db.inbox().state(SOURCE));
            clock.advance(1);
            var first = request(sync);
            assertEquals(SyncScheduler.Stop.PAGE_LIMIT, first.stop());
            assertEquals(1, first.pages());
            assertEquals(0, first.retries());
            committed = first.lastCommit().orElseThrow();
            assertEquals(SourceState.Status.MORE, committed.status());
            assertEquals(1, committed.generation());
            assertTrue(committed.cursor().isPresent());
            for (int i = 0; i < 10; i++) skipped(sync);
            assertEquals(1, calls.get());
            assertEquals(committed, db.inbox().state(SOURCE));
        }
        try (var db = PrivateWorkspace.openExisting(directory.resolve("sample.qc"), key)) {
            assertEquals(committed, db.inbox().state(SOURCE));
            var history = new PrivateMessageStore(db).history(SOURCE);
            assertEquals(1, history.items().size());
            assertEquals(start, history.facts().get(history.items().getFirst().key()).sentAt());
        }
    }

    @Test void signalsDuringReadCannotQueueAnotherRoundAfterCurrent() throws Exception {
        var reading = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var gate = new DirectWindowCheck.Gate(query -> {
            calls.incrementAndGet();
            reading.countDown();
            assertTrue(release.await(5, TimeUnit.SECONDS));
            return complete(message(query));
        }, clock);
        try (var db = workspace(); var sync = gate.connect(db, null); gate) {
            start(sync, gate);
            var first = sync.request(SOURCE);
            try {
                assertTrue(reading.await(5, TimeUnit.SECONDS));
                for (int i = 0; i < 50; i++) skipped(sync);
            } finally {
                release.countDown();
            }
            assertEquals(SyncScheduler.Stop.CURRENT, first.toCompletableFuture().get(5, TimeUnit.SECONDS).stop());
            skipped(sync);
            assertEquals(1, calls.get());
            assertEquals(1, db.inbox().state(SOURCE).generation());
        }
    }

    @Test void emptyCompleteAllowsPollingButAnEmptyContinuationNeverAdvancesToPageTwo() throws Exception {
        var calls = new AtomicInteger();
        var gate = new DirectWindowCheck.Gate(query -> calls.incrementAndGet() == 1 ? complete() : more(), clock);
        try (var db = workspace(); var sync = gate.connect(db, null); gate) {
            start(sync, gate);
            assertEquals(SyncScheduler.Stop.CURRENT, request(sync).stop());
            clock.advance(9);
            assertEquals(SyncScheduler.Stop.PAGE_LIMIT, request(sync).stop());
            skipped(sync);
            assertEquals(2, calls.get());
            assertEquals(SourceState.Status.MORE, db.inbox().state(SOURCE).status());
            assertTrue(db.inbox().items(SOURCE).isEmpty());
        }
    }

    @Test void genuineOutageCanRetryBeforeReceivingTheSingleMessage() throws Exception {
        var calls = new AtomicInteger();
        var gate = new DirectWindowCheck.Gate(query -> {
            if (calls.incrementAndGet() == 1) throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            return more(message(query));
        }, clock);
        try (var db = workspace(); var sync = gate.connect(db, null); gate) {
            start(sync, gate);
            var result = request(sync);
            assertEquals(SyncScheduler.Stop.PAGE_LIMIT, result.stop());
            assertEquals(1, result.retries());
            assertEquals(2, db.inbox().state(SOURCE).generation());
            assertEquals(SourceState.Status.MORE, db.inbox().state(SOURCE).status());
            skipped(sync);
            assertEquals(2, calls.get());
        }
    }

    @Test void loginFailureIsReportedOnceAndDoesNotStartAnotherPoll() throws Exception {
        var gate = new DirectWindowCheck.Gate(query -> {
            throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        }, clock);
        try (var db = workspace(); var sync = gate.connect(db, null); gate) {
            start(sync, gate);
            var result = request(sync);
            assertEquals(SyncScheduler.Stop.LOGIN_REQUIRED, result.stop());
            assertEquals(0, result.retries());
            skipped(sync);
            assertEquals(1, db.inbox().state(SOURCE).generation());
            assertEquals(SourceState.Status.LOGIN_REQUIRED, db.inbox().state(SOURCE).status());
        }
    }

    @Test void readStartedNearTheDeadlineCannotCommitLateTransportErrors() throws Exception {
        var gate = new DirectWindowCheck.Gate(query -> {
            clock.advance(2);
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }, clock);
        try (var db = workspace(); var sync = gate.connect(db, null); gate) {
            start(sync, gate);
            clock.advance(126);
            skipped(sync);
            assertEquals(SourceState.initial(), db.inbox().state(SOURCE));
        }
    }

    @Test void expiredReadCannotCommitLateResults() throws Exception {
        var gate = new DirectWindowCheck.Gate(query -> {
            clock.advance(130);
            return complete(message(query));
        }, clock);
        try (var db = workspace(); var sync = gate.connect(db, null); gate) {
            start(sync, gate);
            skipped(sync);
            skipped(sync);
            assertEquals(SourceState.initial(), db.inbox().state(SOURCE));
            assertTrue(db.inbox().items(SOURCE).isEmpty());
        }
    }

    @Test void cancellationInterruptsTheReaderEvenIfItReturnsACompletePage() throws Exception {
        var reading = new CountDownLatch(1);
        var gate = new DirectWindowCheck.Gate(query -> {
            reading.countDown();
            try {
                Thread.sleep(10_000);
                return fail("Reader was not cancelled");
            } catch (InterruptedException expected) {
                return complete(message(query));
            }
        }, clock);
        try (var db = workspace(); var sync = gate.connect(db, null); gate) {
            start(sync, gate);
            var running = sync.request(SOURCE);
            assertTrue(reading.await(5, TimeUnit.SECONDS));
            gate.close();
            assertEquals(SyncScheduler.Stop.CANCELLED, running.toCompletableFuture().get(5, TimeUnit.SECONDS).stop());
            skipped(sync);
            assertEquals(SourceState.initial(), db.inbox().state(SOURCE));
        }
    }

    @Test void transportCannotReturnTwoRowsEvenWithTheSameId() throws Exception {
        var gate = new DirectWindowCheck.Gate(query -> complete(message(query), message(query)), clock);
        try (var db = workspace(); var sync = gate.connect(db, null); gate) {
            start(sync, gate);
            assertEquals(SyncScheduler.Stop.INVALID_DATA, request(sync).stop());
            skipped(sync);
            assertTrue(db.inbox().items(SOURCE).isEmpty());
        }
    }

    @Test void regularSyncKeepsSixPageBudgetAndResumesOnNextRequest() throws Exception {
        var calls = new AtomicInteger();
        HistoryReader reader = query -> {
            int page = calls.incrementAndGet();
            assertEquals(page == 1 ? Optional.empty() : Optional.of("next" + (page - 1)), query.pageToken());
            return page == 7 ? complete() : new Batch(SOURCE, List.of(), Coverage.MORE, Optional.of("next" + page));
        };
        try (var db = workspace(); var sync = PersonalSync.messages(reader, Set.of(SOURCE), db, clock,
                CampusPlugin.Origin.DEMO, clock.instant().minusSeconds(10), null)) {
            sync.setEnabled(SOURCE, true);
            var first = request(sync);
            assertEquals(SyncScheduler.Stop.PAGE_LIMIT, first.stop());
            assertEquals(6, first.pages());
            assertEquals(SyncScheduler.Stop.CURRENT, request(sync).stop());
            assertEquals(7, calls.get());
        }
    }

    @Test void hostStartsWithoutFalseOutageAndRepeatedRefreshPublishesOneSyntheticNotice() throws Exception {
        var gate = new DirectWindowCheck.Gate(query -> more(message(query)), clock);
        var bindings = Map.of(SOURCE, new DwsBinding("org", "local", DwsBinding.Kind.DIRECT, "peer", "cid-sample"));
        var settled = new LinkedBlockingQueue<WorkspaceSnapshot>();
        var notices = new LinkedBlockingQueue<ItemKey>();
        var screen = new PersonalHost.Screen() {
            public void publish(WorkspaceSnapshot value) {
                if (!value.activity().get(SOURCE).syncing()) settled.add(value);
            }
            public void message(String event, ItemKey key) { notices.add(key); }
            public void task(String event, UUID task) { fail("Unexpected task"); }
        };
        try (var db = workspace(); var sync = gate.connect(db, null);
             var host = new PersonalHost(db, directory.resolve("state.db"), bindings, clock, sync,
                     ignored -> { throw new AssertionError("No foreground sampling"); }); gate) {
            host.attach(screen).toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(SourceState.initial(), settled.poll(5, TimeUnit.SECONDS).states().get(SOURCE));
            gate.arm();
            clock.advance(3);
            for (int i = 0; i < 3; i++) {
                host.execute(new WorkspaceCommand.Refresh()).toCompletableFuture().get(5, TimeUnit.SECONDS);
                var snapshot = settled.poll(5, TimeUnit.SECONDS);
                assertEquals(SourceState.Status.MORE, snapshot.states().get(SOURCE).status());
                assertEquals(1, snapshot.states().get(SOURCE).generation());
                assertEquals(1, snapshot.items().size());
            }
            assertEquals(new ItemKey(SOURCE, "sample"), notices.poll(5, TimeUnit.SECONDS));
            assertTrue(notices.isEmpty());
        }
    }
}
