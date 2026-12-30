package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.quietcampus.api.ActionOutput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.api.ActionOutput.Outcome;
import static org.quietcampus.api.ActionOutput.Request;
import static org.quietcampus.core.ActionCommands.Receipt;
import static org.quietcampus.core.ActionJournal.Status.*;
import static org.quietcampus.domain.Task.Handler.AGENT_CANDIDATE;
import static org.quietcampus.domain.Task.Status.OPEN;

class ActionCommandsTest extends RuleFixture {
    static final String ACTION = "offline.archive";
    static final String SECRET = "synthetic-private-content";
    static final Instant END = Instant.EPOCH.plusSeconds(120);
    static final Map<SourceKey, Set<String>> ALLOWED = Map.of(FIRST, Set.of(ACTION));
    final SyncFixture.TestClock clock = new SyncFixture.TestClock();
    final MemoryTasks tasks = new MemoryTasks();
    final MemoryActionJournal journal = new MemoryActionJournal();
    final Request request = request(A, UUID.randomUUID());
    final TaskStore.Snapshot snapshot = tasks.save(new Task(UUID.randomUUID(), SECRET, Optional.empty(), OPEN,
            Task.Urgency.BRIEFING, AGENT_CANDIDATE, List.of(A)), 0);
    final DemoOutput plugin = new DemoOutput();
    final PluginCatalog catalog = new PluginCatalog(List.of(plugin));
    final ActionCommands commands = service();
    Optional<Receipt> receipt = Optional.of(receipt(Outcome.CONFIRMED));

    private final class DemoOutput implements ActionOutput {
        final AtomicInteger calls = new AtomicInteger();
        Origin origin = Origin.DEMO;
        Set<String> actions = Set.of(ACTION);
        boolean interrupt;
        boolean fail;
        Outcome outcome = Outcome.CONFIRMED;

        public String id() { return FIRST.pluginId(); }
        public Origin origin() { return origin; }
        public int apiMajor() { return API_MAJOR; }
        public Set<String> supportedActions() { return actions; }

        public Outcome execute(Request request) throws InterruptedException {
            assertEquals(PENDING, journal.find(request.operationId()).orElseThrow().status());
            calls.incrementAndGet();
            if (interrupt) throw new InterruptedException(SECRET);
            if (fail) throw new IllegalStateException(SECRET);
            return outcome;
        }
    }

    @Test
    void demoStillRequiresExplicitScopeAndLiveIsNeverPermitted() {
        var deny = new ActionCommands(catalog, tasks, journal, clock);
        assertThrows(SecurityException.class, () -> deny.authorize(snapshot, request, END));
        var second = new DemoOutput();
        second.origin = ActionOutput.Origin.LIVE;
        try (var live = new PluginCatalog(List.of(second))) {
            live.enable(second.id());
            var service = new ActionCommands(live, tasks, journal, clock, ALLOWED, id -> receipt);
            assertThrows(SecurityException.class, () -> service.authorize(snapshot, request, END));
            assertEquals(0, second.calls.get());
        }
        assertEquals(0, plugin.calls.get());
    }

    @Test
    void grantBindsExactAccountScopeEvidenceActionTaskAndService() {
        var account = new ItemKey(new SourceKey(FIRST.pluginId(), "b", FIRST.scope()), A.localId());
        for (var key : List.of(account, B, new ItemKey(FIRST, "different"))) {
            assertThrows(SecurityException.class, () -> commands.authorize(snapshot, request(key, UUID.randomUUID()), END));
        }
        var foreign = new Request(UUID.randomUUID(), A, "other", Map.of());
        assertThrows(SecurityException.class, () -> commands.authorize(snapshot, foreign, END));
        var human = tasks.save(new Task(UUID.randomUUID(), SECRET, Optional.empty(), OPEN,
                Task.Urgency.BRIEFING, Task.Handler.HUMAN, List.of(A)), 0);
        assertThrows(SecurityException.class, () -> commands.authorize(human, request, END));
        var grant = grant();
        assertThrows(SecurityException.class, () -> service().execute(grant));
        plugin.actions = Set.of();
        assertThrows(SecurityException.class, () -> commands.execute(grant));
        plugin.actions = Set.of(ACTION);
        new LocalTaskActions(tasks).setStatus(snapshot.task(), Task.Status.COMPLETED);
        assertThrows(ConcurrentModificationException.class, () -> commands.execute(grant));
        assertTrue(journal.find(request.operationId()).isEmpty());
        assertEquals(0, plugin.calls.get());
    }

    @Test
    void revokedExpiredDisabledAndReenabledGrantsCannotFire() {
        var revoked = grant();
        assertTrue(commands.revoke(revoked));
        assertThrows(SecurityException.class, () -> commands.execute(revoked));
        var disabled = grant();
        catalog.disable(plugin.id());
        assertThrows(SecurityException.class, () -> commands.execute(disabled));
        catalog.enable(plugin.id());
        assertThrows(SecurityException.class, () -> commands.execute(disabled));
        var expired = grant();
        clock.advance(Duration.ofSeconds(120));
        assertThrows(SecurityException.class, () -> commands.execute(expired));
        assertThrows(SecurityException.class, this::grant);
        assertEquals(0, plugin.calls.get());
    }

    @Test
    void revocationDuringReservationPreventsDispatchAndOnlyFreshOperationCanRetry() throws Exception {
        var grant = grant();
        journal.afterReserve = () -> commands.revoke(grant);
        assertThrows(SecurityException.class, () -> commands.execute(grant));
        assertEquals(NOT_SENT, saved().status());
        assertFalse(saved().blocksDispatch());
        assertEquals(0, plugin.calls.get());
        journal.afterReserve = () -> {};
        var other = request(A, UUID.randomUUID());
        receipt = Optional.of(new Receipt(other.operationId(), A, ACTION, Outcome.CONFIRMED));
        assertEquals(CONFIRMED, commands.execute(commands.authorize(snapshot, other, END)).status());
        assertEquals(1, plugin.calls.get());
    }

    @Test
    void taskVersionIsRecheckedAfterReservationAndPreDispatchInterruptNeverCallsPlugin() {
        journal.afterReserve = () -> new LocalTaskActions(tasks).setStatus(snapshot.task(), Task.Status.COMPLETED);
        var grant = grant();
        assertThrows(ConcurrentModificationException.class, () -> commands.execute(grant));
        assertEquals(NOT_SENT, saved().status());
        var reopened = new LocalTaskActions(tasks).setStatus(tasks.find(snapshot.task().id()).orElseThrow().task(), OPEN);
        var again = commands.authorize(tasks.find(reopened.id()).orElseThrow(), request(A, UUID.randomUUID()), END);
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, () -> commands.execute(again));
        } finally {
            Thread.interrupted();
        }
        assertEquals(0, plugin.calls.get());
    }

    @Test
    void duplicateAndParameterSubstitutionNeverExecuteTwiceOrExposeTheRequest() throws Exception {
        var grant = grant();
        var result = commands.execute(grant);
        assertEquals(CONFIRMED, result.status());
        assertEquals(result, commands.execute(grant));
        assertFalse(commands.revoke(grant));
        var restart = service();
        assertEquals(result, restart.execute(restart.authorize(snapshot, request, END)));
        var changed = new Request(request.operationId(), A, ACTION, Map.of("name", "different"));
        assertThrows(ConcurrentModificationException.class,
                () -> commands.execute(commands.authorize(snapshot, changed, END)));
        assertThrows(ConcurrentModificationException.class,
                () -> commands.execute(commands.authorize(snapshot, request(A, UUID.randomUUID()), END)));
        assertEquals(1, plugin.calls.get());
        assertEquals(OPEN, tasks.find(snapshot.task().id()).orElseThrow().task().status());
        for (Object value : List.of(result, grant, receipt.get(), request)) {
            assertFalse(value.toString().contains(SECRET));
        }
    }

    @ParameterizedTest
    @EnumSource(Outcome.class)
    void terminalStateNeedsMatchingIndependentReceipt(Outcome outcome) throws Exception {
        plugin.outcome = outcome;
        receipt = Optional.of(receipt(outcome));
        assertEquals(outcome.name(), commands.execute(grant()).status().name());
        assertThrows(IllegalArgumentException.class, () -> saved().transition(PENDING));
        assertEquals(1, plugin.calls.get());
    }

    @Test
    void wrongReceiptIdentityAndStatusRemainUnknownUntilMatchingReadOnlyLookup() throws Exception {
        receipt = Optional.of(receipt(Outcome.REJECTED));
        assertEquals(UNKNOWN, commands.execute(grant()).status());
        for (var wrong : List.of(new Receipt(UUID.randomUUID(), A, ACTION, Outcome.CONFIRMED),
                new Receipt(request.operationId(), B, ACTION, Outcome.CONFIRMED),
                new Receipt(request.operationId(), A, "other", Outcome.CONFIRMED),
                receipt(Outcome.UNKNOWN))) {
            receipt = Optional.of(wrong);
            assertEquals(UNKNOWN, service().reconcile(request.operationId()).status());
        }
        receipt = Optional.empty();
        assertEquals(UNKNOWN, service().reconcile(request.operationId()).status());
        receipt = Optional.of(receipt(Outcome.CONFIRMED));
        assertEquals(CONFIRMED, service().reconcile(request.operationId()).status());
        assertEquals(1, plugin.calls.get());
    }

    @Test
    void interruptedExecutionBlocksRetryAcrossRestartAndPreservesInterrupt() throws Exception {
        plugin.interrupt = true;
        try {
            var failure = assertThrows(InterruptedException.class, () -> commands.execute(grant()));
            assertTrue(Thread.currentThread().isInterrupted());
            assertFalse(failure.getMessage().contains(SECRET));
        } finally {
            Thread.interrupted();
        }
        assertEquals(UNKNOWN, saved().status());
        var restarted = service();
        assertEquals(UNKNOWN, restarted.execute(restarted.authorize(snapshot, request, END)).status());
        assertEquals(1, plugin.calls.get());
    }

    @Test
    void journalFailureBeforeOrAfterPluginFailsClosedAndLeavesRecoveryEvidence() throws Exception {
        var grant = grant();
        journal.unavailable = true;
        assertThrows(IllegalStateException.class, () -> commands.execute(grant));
        assertEquals(0, plugin.calls.get());
        journal.unavailable = false;
        journal.beforeTransition = () -> { throw new IllegalStateException("full"); };
        assertThrows(IllegalStateException.class, () -> commands.execute(grant));
        assertEquals(PENDING, saved().status());
        journal.beforeTransition = () -> {};
        var restarted = service();
        assertEquals(PENDING, restarted.execute(restarted.authorize(snapshot, request, END)).status());
        receipt = Optional.empty();
        assertEquals(PENDING, restarted.reconcile(request.operationId()).status());
        receipt = Optional.of(receipt(Outcome.CONFIRMED));
        assertEquals(CONFIRMED, restarted.reconcile(request.operationId()).status());
        assertEquals(1, plugin.calls.get());
    }

    @Test
    void processCrashAfterReservationDoesNotPermitReplay() throws Exception {
        journal.afterReserve = () -> { throw new IllegalStateException("ack lost"); };
        assertThrows(IllegalStateException.class, () -> commands.execute(grant()));
        assertEquals(PENDING, saved().status());
        var restart = service();
        assertEquals(PENDING, restart.execute(restart.authorize(snapshot, request, END)).status());
        assertEquals(0, plugin.calls.get());
    }

    @Test
    void unexpectedPluginOrLookupFailureNeverCountsAsSuccess() throws Exception {
        plugin.fail = true;
        assertEquals(UNKNOWN, commands.execute(grant()).status());
        var broken = new ActionCommands(catalog, tasks, journal, clock, ALLOWED,
                id -> { throw new IllegalStateException(SECRET); });
        assertEquals(UNKNOWN, broken.reconcile(request.operationId()).status());
        assertEquals(1, plugin.calls.get());
    }

    @Test
    void concurrentHostsContendForOneReservationAndMetadataCasCannotOverwriteReceipt() throws Exception {
        var pending = new ActionJournal.Entry(request.operationId(), UUID.randomUUID(), UUID.randomUUID(), PENDING);
        var wrong = new ActionJournal.Entry(request.operationId(), pending.effectKey(), UUID.randomUUID(), PENDING);
        var futures = new ArrayList<Future<ActionJournal.Entry>>();
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 40; i++) {
                futures.add(pool.submit(() -> {
                    var host = service();
                    return host.execute(host.authorize(snapshot, request, END));
                }));
            }
            for (var future : futures) {
                var result = future.get(5, TimeUnit.SECONDS);
                assertTrue(result.status() == PENDING || result.status() == CONFIRMED);
            }
        }
        assertEquals(1, plugin.calls.get());
        assertEquals(CONFIRMED, saved().status());
        assertThrows(ConcurrentModificationException.class, () -> journal.transition(wrong, UNKNOWN));
        assertThrows(IllegalArgumentException.class, () -> saved().transition(REJECTED));
    }

    @Test
    void copiedAllowlistAndPluginCatalogCloseDoNotIntroduceNewAuthority() {
        var actions = new HashSet<>(Set.of(ACTION));
        var service = new ActionCommands(catalog, tasks, journal, clock, Map.of(FIRST, actions), id -> receipt);
        actions.clear();
        var grant = service.authorize(snapshot, request, END);
        catalog.close();
        assertThrows(SecurityException.class, () -> service.execute(grant));
        assertEquals(0, plugin.calls.get());
    }

    private ActionCommands service() {
        return new ActionCommands(catalog, tasks, journal, clock, ALLOWED, id -> receipt);
    }

    private Receipt receipt(Outcome result) {
        return new Receipt(request.operationId(), A, ACTION, result);
    }

    private Request request(ItemKey target, UUID id) {
        return new Request(id, target, ACTION, Map.of("name", SECRET));
    }

    private ActionCommands.Grant grant() {
        return commands.authorize(snapshot, request, END);
    }

    private ActionJournal.Entry saved() {
        return journal.find(request.operationId()).orElseThrow();
    }
}
