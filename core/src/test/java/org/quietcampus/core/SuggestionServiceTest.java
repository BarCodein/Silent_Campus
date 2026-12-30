package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.core.SuggestionService.Hint;
import static org.quietcampus.core.SuggestionService.Status.*;

class SuggestionServiceTest extends RuleFixture {
    private final AtomicInteger calls = new AtomicInteger();
    private final RawItem sample = work(A, 1, "synthetic-private-title", NOW.plusSeconds(600));
    private final SuggestionService.Advisor advisor = features -> {
        calls.incrementAndGet();
        return Optional.of(Hint.REVIEW_MANUALLY);
    };

    @Test
    void ruleTrialShowsExplainableDifferencesWithoutChangingLiveRules() {
        var proposed = new RuleSettings(Duration.ofHours(1), Duration.ofMinutes(20), false, false, false,
                Set.of("领材料"), Set.of("领材料"), Set.of(), Set.of("领材料"));
        var trial = new RuleTrial(CLOCK, RuleSettings.defaults());
        var item = message("去领材料");
        var preview = trial.compare(item, EMPTY, proposed);
        assertEquals(RULES.evaluate(item, EMPTY), preview.current());
        assertFalse(preview.current().createTask());
        assertTrue(preview.proposed().createTask());
        assertEquals(Task.Handler.AGENT_CANDIDATE, preview.proposed().handler());
        assertEquals(Set.of(RuleTrial.Change.TASK, RuleTrial.Change.CATEGORY, RuleTrial.Change.DELIVERY,
                RuleTrial.Change.REASONS, RuleTrial.Change.HANDLER), preview.changes());
        assertFalse(preview.proposed().reasons().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> preview.changes().clear());
        assertFalse(preview.toString().contains("领材料"));
        assertTrue(trial.compare(item, EMPTY, RuleSettings.defaults()).changes().isEmpty());
    }

    @Test
    void trialReadsTimeOnlyOnceEvenAtBoundary() {
        var clock = new Clock() {
            public ZoneId getZone() { return ZONE; }
            public Clock withZone(ZoneId zone) { return Clock.fixed(NOW, zone); }
            public Instant instant() { return NOW.plusSeconds(calls.getAndIncrement()); }
        };
        var trial = new RuleTrial(clock, RuleSettings.defaults());
        assertTrue(trial.compare(work(A, 1, "作业", NOW.plusSeconds(7201)), EMPTY,
                RuleSettings.defaults()).changes().isEmpty());
        assertEquals(1, calls.get());
    }

    @Test
    void noAdvisorCallByDefaultForOtherAccountsOrAfterPermissionIsRevoked() {
        assertEquals(DISABLED, new SuggestionService(RULES).evaluate(sample, TEACHER).status());
        var sources = new HashSet<>(Set.of(SECOND));
        var service = new SuggestionService(RULES, sources, advisor, 2);
        sources.add(FIRST);
        assertEquals(UNAUTHORIZED, service.evaluate(sample, TEACHER).status());
        var foreign = new ItemKey(new SourceKey(SECOND.pluginId(), "another", SECOND.scope()), A.localId());
        assertEquals(UNAUTHORIZED, service.evaluate(work(foreign, 1, "作业", NOW), TEACHER).status());
        service.revoke(SECOND);
        assertEquals(UNAUTHORIZED, service.evaluate(work(B, 1, "作业", NOW), TEACHER).status());
        service.close();
        assertEquals(DISABLED, service.evaluate(sample, TEACHER).status());
        assertEquals(0, calls.get());
    }

    @Test
    void screeningExcludesPrivateMessagesCheckInsQuizzesRepliesAndClosedTasks() {
        var service = service(advisor);
        var direct = new MessageContext(true, false, false, false, Optional.empty(), Optional.of(NOW), Optional.empty());
        assertEquals(FILTERED, service.evaluate(sample, direct).status());
        for (var body : List.of("收到", "签到成功", "请立即签到", "随堂测验已发布", "请提交作业，已取消", "你好")) {
            assertEquals(FILTERED, service.evaluate(message(body), EMPTY).status());
        }
        assertEquals(0, calls.get());
    }

    @Test
    void onlyEnumsAndBooleansLeaveTheBoundaryAndSuggestionsNeverChangeLocalJudgment() {
        var seen = new AtomicReference<SuggestionService.Features>();
        var service = service(features -> {
            seen.set(features);
            return Optional.of(Hint.PREPARE_MATERIALS);
        });
        var result = service.evaluate(sample, TEACHER);
        assertEquals(ADVISED, result.status());
        assertEquals(Optional.of(Hint.PREPARE_MATERIALS), result.hint());
        assertEquals(new SuggestionService.Features(MessageDecision.Category.ASSIGNMENT, true, true, false), seen.get());
        for (var field : SuggestionService.Features.class.getRecordComponents()) {
            assertTrue(field.getType().isEnum() || field.getType() == boolean.class);
        }
        assertEquals(RULES.evaluate(sample, TEACHER), result.local());
        assertEquals(Task.Handler.HUMAN, result.local().handler());
        assertFalse(result.toString().contains("synthetic-private"));
    }

    @Test
    void duplicatesConflictsAndCapacityDegradeLocallyButNewerRevisionsCanProgress() {
        var service = service(advisor);
        assertEquals(ADVISED, service.evaluate(sample, EMPTY).status());
        assertEquals(DUPLICATE, service.evaluate(sample, EMPTY).status());
        assertEquals(CONFLICT, service.evaluate(work(A, 1, "changed", NOW), EMPTY).status());
        assertEquals(ADVISED, service.evaluate(work(A, 2, "updated", NOW), EMPTY).status());
        assertEquals(STALE, service.evaluate(sample, EMPTY).status());
        var full = service.evaluate(work(new ItemKey(FIRST, "extra"), 1, "作业", NOW), EMPTY);
        assertEquals(CAPACITY, full.status());
        assertTrue(full.local().createTask());
        assertEquals(2, calls.get());
    }

    @Test
    void exceptionEmptyOrInvalidResultFailsClosedWithoutRetryOrDiagnostics() {
        for (var advisor : List.<SuggestionService.Advisor>of(
                features -> { throw new IllegalStateException("synthetic-private-title"); },
                features -> Optional.empty(), features -> null)) {
            var service = service(advisor);
            var result = service.evaluate(sample, TEACHER);
            assertEquals(UNAVAILABLE, result.status());
            assertTrue(result.hint().isEmpty());
            assertEquals(RULES.evaluate(sample, TEACHER), result.local());
            assertFalse(result.toString().contains(sample.title()));
            assertEquals(DUPLICATE, service.evaluate(sample, TEACHER).status());
        }
    }

    @Test
    void interruptedAdvisorRestoresFlagAndRetainsLocalResult() {
        var service = service(features -> { throw new InterruptedException("synthetic-private"); });
        try {
            var result = service.evaluate(sample, TEACHER);
            assertEquals(INTERRUPTED, result.status());
            assertTrue(result.local().createTask());
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(INTERRUPTED, service(advisor).evaluate(sample, TEACHER).status());
            assertEquals(0, calls.get());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void revocationDuringAdviceDiscardsResultAndDuplicateRequestsDoNotStartAnotherCall() throws Exception {
        var started = new CountDownLatch(1);
        var done = new CountDownLatch(1);
        var service = service(features -> {
            calls.incrementAndGet();
            started.countDown();
            if (!done.await(5, TimeUnit.SECONDS)) throw new AssertionError();
            return Optional.of(Hint.REVIEW_DEADLINE);
        });
        try (var worker = Executors.newSingleThreadExecutor()) {
            var pending = worker.submit(() -> service.evaluate(sample, TEACHER));
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS));
                assertEquals(DUPLICATE, service.evaluate(sample, TEACHER).status());
                service.revoke(FIRST);
            } finally {
                done.countDown();
            }
            var result = pending.get(5, TimeUnit.SECONDS);
            assertEquals(REVOKED, result.status());
            assertTrue(result.hint().isEmpty());
            assertEquals(1, calls.get());
        }
    }

    @Test
    void higherRevisionWithdrawalInvalidatesAnInFlightSuggestion() {
        var holder = new AtomicReference<SuggestionService>();
        holder.set(service(features -> {
            var cancelled = new RawItem(A, 2, RawItem.Kind.MESSAGE, "作业", "作业已取消",
                    NOW, Optional.empty(), RawItem.Progress.UNKNOWN);
            assertEquals(FILTERED, holder.get().evaluate(cancelled, TEACHER).status());
            return Optional.of(Hint.PREPARE_MATERIALS);
        }));
        var stale = holder.get().evaluate(sample, TEACHER);
        assertEquals(STALE, stale.status());
        assertTrue(stale.hint().isEmpty());
    }

    private static SuggestionService service(SuggestionService.Advisor advisor) {
        return new SuggestionService(RULES, Set.of(FIRST), advisor, 1);
    }
}
