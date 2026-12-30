package org.quietcampus.dingtalk;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.ActionOutput.*;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.dingtalk.GroupCheckIn.*;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.dingtalk.GroupCheckIn.Reason.*;

class GroupCheckInTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final SourceKey SOURCE = new SourceKey("dingtalk", "demo", "group-a");
    private static final ItemKey KEY = new ItemKey(SOURCE, "original");
    private static final DwsBinding OWNER = group("student", "opaque");
    private static final RawItem CARD = card("https://example.invalid/attendance/chatCheckin "
            + "https://example.invalid/attendance/chatDistribution 已签到 3 未签到 4");
    private final Permit permit = new Permit(UUID.randomUUID(), SOURCE, OWNER, NOW.minusSeconds(30), NOW.plusSeconds(30));
    private final Activity activity = activity(OWNER, 1);
    private final Page ready = new Page(activity, PageState.READY, NOW, Location.CURRENT_DEVICE, Optional.of(NOW));
    private final Request request = new Request(UUID.randomUUID(), KEY, CheckInRehearsal.ACTION, Map.of());

    private static DwsBinding group(String user, String key) {
        return new DwsBinding("org", user, DwsBinding.Kind.GROUP, key, key);
    }

    private static RawItem card(String text) {
        return new RawItem(KEY, 1, RawItem.Kind.MESSAGE, "钉钉互动卡片", text, NOW.minusSeconds(1),
                Optional.empty(), RawItem.Progress.UNKNOWN);
    }

    private static Activity activity(DwsBinding group, long revision) {
        return new Activity(group, KEY, revision, UUID.randomUUID(), NOW.minusSeconds(20), NOW.plusSeconds(60));
    }

    private static Observation observation(Page... pages) {
        return new Observation(CARD, NOW.minusSeconds(10), List.of(pages));
    }

    private Reason evaluate(Page... candidates) {
        return GroupCheckIn.evaluate(permit, observation(candidates), NOW);
    }

    private static Page page(Activity activity) {
        return new Page(activity, PageState.READY, NOW, Location.CURRENT_DEVICE, Optional.of(NOW));
    }

    @Test void onlyOneIndependentlyMatchedActivityIsActionable() {
        assertEquals(UNVERIFIED_ACTIVITY, evaluate());
        assertEquals(AMBIGUOUS, evaluate(ready, page(activity(OWNER, 1))));
        assertEquals(READY, evaluate(ready));
        assertEquals(WRONG_SOURCE, evaluate(page(activity(group("other", "opaque"), 1))));
        assertEquals(WRONG_SOURCE, evaluate(page(activity(group("student", "same-name-another-group"), 1))));
        assertEquals(CHANGED, evaluate(page(activity(OWNER, 2))));
        assertThrows(IllegalArgumentException.class, () -> new Permit(UUID.randomUUID(), SOURCE,
                new DwsBinding("org", "student", DwsBinding.Kind.DIRECT, "peer", "chat"), NOW, NOW.plusSeconds(90)));
    }

    @Test void oldCardEditedInWindowAndActivityFromEarlierTodayAreNotNew() {
        assertEquals(PRIOR_CARD, GroupCheckIn.evaluate(permit,
                new Observation(CARD, permit.from().minusSeconds(1), List.of(ready)), NOW));
        assertEquals(EXPIRED, evaluate(page(new Activity(OWNER, KEY, 1, activity.alias(),
                permit.from().minusSeconds(1), activity.end()))));
        assertEquals(EXPIRED, evaluate(page(new Activity(OWNER, KEY, 1, activity.alias(), activity.start(), NOW))));
        assertEquals(OUTSIDE_WINDOW, GroupCheckIn.evaluate(permit, observation(ready), permit.until()));
        assertEquals(OUTSIDE_WINDOW, GroupCheckIn.evaluate(permit, observation(ready), permit.from().minusMillis(1)));
    }

    @Test void receiptsAndChatInstructionsAreNotAnEntry() {
        for (String body : List.of("https://example.invalid/attendance/chatLike 签到时间 签到地点",
                "去签到", "签到成功", "https://example.invalid/attendance/chatCheckin")) {
            assertEquals(WRONG_KIND, GroupCheckIn.evaluate(permit,
                    new Observation(card(body), NOW.minusSeconds(2), List.of(ready)), NOW));
        }
    }

    @Test void staleScreenMissingPositionOrSecondFactorBlocksSubmission() {
        for (var location : Location.values()) {
            if (location == Location.CURRENT_DEVICE) continue;
            assertEquals(LOCATION_UNAVAILABLE, evaluate(new Page(activity, PageState.READY, NOW, location, Optional.of(NOW))));
        }
        for (var fix : List.of(Optional.<Instant>empty(), Optional.of(NOW.minusSeconds(35)), Optional.of(NOW.plusSeconds(1)))) {
            assertEquals(LOCATION_UNAVAILABLE, evaluate(new Page(activity, PageState.READY, NOW, Location.CURRENT_DEVICE, fix)));
        }
        assertEquals(CHANGED, GroupCheckIn.evaluate(permit, observation(ready), NOW.plusSeconds(11)));
        for (var s : List.of(PageState.UNKNOWN, PageState.VERIFICATION_REQUIRED, PageState.SIGNED)) {
            assertEquals(s == PageState.SIGNED ? ALREADY_DONE : USER_REQUIRED,
                    evaluate(new Page(activity, s, NOW, ready.location(), ready.measuredAt())));
        }
    }

    @Test void permitClaimPrecedesAnIrreversibleActionAndIsNeverRecycled() throws Exception {
        var claims = ConcurrentHashMap.<UUID>newKeySet();
        var calls = new AtomicInteger();
        var plugin = new CheckInRehearsal(CLOCK, permit, () -> observation(ready), a -> claims.add(a.permit()), a -> {
            assertTrue(claims.contains(a.permit()));
            calls.incrementAndGet();
            return Outcome.CONFIRMED;
        });
        assertEquals(CampusPlugin.Origin.DEMO, plugin.origin());
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var jobs = IntStream.range(0, 32).mapToObj(i -> executor.submit(() -> plugin.execute(
                    new Request(UUID.randomUUID(), KEY, request.action(), Map.of())))).toList();
            for (var future : jobs) assertEquals(Outcome.UNKNOWN, future.get());
        }
        assertEquals(1, calls.get());
        assertEquals(1, claims.size());
    }

    @Test void changedActivityBetweenPreviewAndFinalReadIsNeverPressed() throws Exception {
        var current = new AtomicReference<>(observation(ready));
        var plugin = new CheckInRehearsal(CLOCK, permit, current::get, a -> {
            current.set(observation(page(activity(OWNER, 1))));
            return true;
        }, a -> fail());
        assertEquals(Outcome.REJECTED, plugin.execute(request));
    }

    @Test void requestCannotProvideLocationOrReplaceScopeAndStorageFailureDoesNotPress() throws Exception {
        var plugin = new CheckInRehearsal(CLOCK, permit, () -> observation(ready),
                a -> { throw new IllegalStateException("storage"); }, a -> fail());
        assertEquals(Outcome.REJECTED, plugin.execute(new Request(UUID.randomUUID(), KEY, request.action(), Map.of("override", "test"))));
        assertEquals(Outcome.REJECTED, plugin.execute(new Request(UUID.randomUUID(),
                new ItemKey(new SourceKey("dingtalk", "other", "group-a"), "original"), request.action(), Map.of())));
        assertThrows(IllegalStateException.class, () -> plugin.execute(request));
    }

    @Test void aCachedPageCannotStandInForASecondCheckAfterReservation() throws Exception {
        var calls = new AtomicInteger();
        var claims = new AtomicInteger();
        var plugin = new CheckInRehearsal(Clock.offset(CLOCK, java.time.Duration.ofMillis(1)),
                permit, () -> observation(ready), a -> claims.incrementAndGet() == 1,
                a -> { calls.incrementAndGet(); return Outcome.CONFIRMED; });
        assertEquals(Outcome.REJECTED, plugin.execute(request));
        assertEquals(Outcome.UNKNOWN, plugin.execute(request));
        assertEquals(0, calls.get());
    }

    @Test void cannotInferOwnSuccessFromPageClosingOrUnrelatedReceipts() {
        var attempt = new Attempt(permit.id(), request.operationId(), activity, NOW);
        assertEquals(Outcome.UNKNOWN, attempt.verify(permit, Optional.empty(), NOW));
        for (var receipt : List.of(
                new Receipt(UUID.randomUUID(), activity, NOW, Outcome.CONFIRMED),
                new Receipt(attempt.operation(), activity(group("other", "opaque"), 1), NOW, Outcome.CONFIRMED),
                new Receipt(attempt.operation(), activity(OWNER, 1), NOW, Outcome.CONFIRMED),
                new Receipt(attempt.operation(), activity, NOW.minusSeconds(1), Outcome.CONFIRMED),
                new Receipt(attempt.operation(), activity, permit.until(), Outcome.CONFIRMED))) {
            assertEquals(Outcome.UNKNOWN, attempt.verify(permit, Optional.of(receipt), NOW.plusSeconds(120)));
        }
        for (Outcome outcome : Outcome.values()) {
            var receipt = new Receipt(attempt.operation(), activity, NOW, outcome);
            assertEquals(outcome, attempt.verify(permit, Optional.of(receipt), NOW.plusSeconds(120)));
        }
        assertFalse(attempt.toString().contains("opaque"));
        assertFalse(observation(ready).toString().contains("example"));
    }
}
