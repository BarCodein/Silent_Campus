package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.dingtalk.HistoryReader;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.app.ChatTrace.Trigger.*;
import static org.quietcampus.core.SyncScheduler.Stop.*;

class ChatPollsTest {
    @TempDir Path root;

    private SourceKey key(int i) {
        return new SourceKey("dingtalk", "school", "chat-" + i);
    }

    @Test void firstRealEventOvertakesStartupAndManualReadsWithoutLosingItsReason() {
        for (var initial : List.of(STARTUP, MANUAL, RECONNECT)) {
            var clock = new ChatFixture(root);
            var polls = new ChatPolls(clock);
            for (int i = 0; i < 64; i++) polls.wake(key(i), initial);
            clock.advance(1);
            polls.wake(key(63), EVENT);
            polls.wake(key(63), MANUAL);
            var event = polls.next(k -> true, k -> k.equals(key(63))).orElseThrow();
            assertEquals(new ChatPolls.Start(key(63), EVENT), event);
        }
    }

    @Test void aLiveEventCanJumpTheBacklogButCannotStarveRecoveryOrOrdinaryReads() {
        var clock = new ChatFixture(root);
        var polls = new ChatPolls(clock);
        var target = key(63);
        var ordinary = key(62);
        var background = new HashSet<SourceKey>();
        int lastSignal = -1;
        int events = 0;
        int ordinaryStart = -1;
        for (int i = 0; i < 64; i++) polls.wake(key(i), STARTUP);
        for (int tick = 0; tick < 160; tick++, clock.advance(1)) {
            if (tick > 0) polls.wake(target, EVENT);
            var start = polls.next(k -> !k.equals(ordinary), target::equals).orElseThrow();
            if (start.source().equals(ordinary) && ordinaryStart == -1) ordinaryStart = tick;
            if (start.source().equals(target)) {
                assertEquals(EVENT, start.trigger());
                assertTrue(tick - lastSignal <= 4, "missed event until " + tick);
                lastSignal = tick;
                events++;
            } else background.add(start.source());
            polls.complete(start.source(), CURRENT);
        }
        assertTrue(ordinaryStart >= 0 && ordinaryStart <= 3);
        assertEquals(63, background.size());
        assertTrue(events >= 40 && lastSignal >= 155);
    }

    @Test void incompleteHistoryContinuesInsteadOfGoingQuietForTwoMinutes() {
        var clock = new ChatFixture(root);
        var polls = new ChatPolls(clock);
        var source = key(0);
        polls.wake(source, STARTUP);
        assertEquals(STARTUP, polls.next(k -> false, k -> true).orElseThrow().trigger());
        polls.complete(source, PAGE_LIMIT);
        assertTrue(polls.next(k -> false, k -> true).isEmpty());
        clock.advance(1);
        assertEquals(TIMER, polls.next(k -> false, k -> true).orElseThrow().trigger());
        polls.complete(source, PAGE_LIMIT);
        polls.wake(source, EVENT);
        clock.advance(1);
        assertEquals(EVENT, polls.next(k -> true, k -> true).orElseThrow().trigger());
        polls.complete(source, CURRENT);
        clock.advance(1);
        assertTrue(polls.next(k -> true, k -> true).isEmpty());
    }

    @Test void twoDirectTwoGroupsAcrossRotation() throws Exception {
        var clock = new ChatFixture(root);
        var polls = new ChatPolls(clock);
        var direct = key(0);
        var peer = key(1);
        var white = key(2);
        var normal = key(3);
        var all = List.of(direct, peer, white, normal);
        all.forEach(k -> polls.wake(k, STARTUP));
        var arrivals = List.of(22, 77);
        var epoch = clock.instant();
        for (int time : arrivals) {
            clock.rows.add(new HistoryReader.Message(white, "id-" + time, epoch.plusSeconds(time),
                    java.util.Optional.empty(), HistoryReader.Type.TEXT, "合成"));
        }
        int overlap = 0;
        var captured = new HashMap<Integer, Integer>();
        var old = new HashMap<Integer, Integer>();
        int lastWhite = 0;
        int worstGap = 0;
        int reads = 0;
        int oldReads = 0;
        int ordinary = 0;
        for (int t = 0; t <= 120; t++, clock.advance(1)) {
            // Equal silent event streams. The private slot changes hands halfway through.
            var live = t < 60 ? direct : peer;
            if (t % 120 == 0) {
                oldReads += all.size();
                for (var key : all) {
                    var page = clock.read(new HistoryReader.Query(key, epoch.minusSeconds(1), clock.instant(),
                            java.util.Optional.empty()));
                    for (var row : page.messages()) {
                        int sent = (int) java.time.Duration.between(epoch, row.createdAt()).getSeconds();
                        old.putIfAbsent(sent, t - sent);
                    }
                }
            }
            var next = polls.next(k -> !k.equals(normal), k -> k.equals(live) || k.equals(normal));
            if (next.isEmpty()) continue;
            var source = next.get().source();
            reads++;
            if (source.equals(normal)) ordinary++;
            if (source.equals(white)) {
                worstGap = Math.max(worstGap, t - lastWhite);
                lastWhite = t;
            }
            var page = clock.read(new HistoryReader.Query(source, epoch.minusSeconds(1), clock.instant(),
                    java.util.Optional.empty()));
            for (var row : page.messages()) {
                int sent = (int) java.time.Duration.between(epoch, row.createdAt()).getSeconds();
                if (captured.putIfAbsent(sent, t - sent) != null) overlap++;
            }
            polls.complete(source, CURRENT);
        }
        assertEquals(8, oldReads);
        assertEquals(List.of(98, 43), arrivals.stream().map(old::get).toList());
        assertEquals(2, captured.size());
        assertTrue(captured.values().stream().allMatch(delay -> delay <= 3));
        assertTrue(ordinary >= 1);
        assertTrue(worstGap <= 5);
        assertTrue(reads <= 64);
        assertTrue(overlap > 0);
        System.out.println("CHAT_REPLAY reads=" + reads + " worstSeconds="
                + java.util.Collections.max(captured.values()) + " captures=" + captured.size() + " overlappingRows=" + overlap + " maxGap=" + worstGap);
    }

    @Test void slowStartupReservesOpportunitiesForBothClasses() {
        var white = slowStarts(1, 0);
        var normal = slowStarts(63, 63);
        assertEquals(0, white.getFirst());
        assertTrue(white.get(1) <= 12, "Second priority query at " + white.get(1));
        assertTrue(normal.getFirst() <= 3);
        assertTrue(normal.get(1) <= normal.getFirst() + 128);
    }

    private List<Integer> slowStarts(int urgentCount, int target) {
        var clock = new ChatFixture(root);
        var polls = new ChatPolls(clock);
        var keys = IntStream.range(0, 64).mapToObj(this::key).toList();
        keys.forEach(k -> polls.wake(k, STARTUP));
        var urgent = new HashSet<>(keys.subList(0, urgentCount));
        var running = new HashMap<Integer, SourceKey>();
        var starts = new ArrayList<Integer>();
        var served = new HashSet<SourceKey>();
        int reads = 0;
        for (int t = 0; t <= 300; t++, clock.advance(1)) {
            var finished = running.remove(t);
            if (finished != null) polls.complete(finished, CURRENT);
            var next = polls.next(urgent::contains, k -> false);
            if (next.isEmpty()) continue;
            var source = next.get().source();
            assertNotEquals(finished, source, "Slow read immediately restarted");
            assertFalse(running.containsValue(source));
            running.put(t + 8, source);
            assertTrue(running.size() <= 4);
            assertTrue(polls.next(urgent::contains, k -> false).isEmpty());
            served.add(source);
            if (source.equals(keys.get(target))) starts.add(t);
            if (t <= 120) reads++;
        }
        assertTrue(starts.size() >= 2, "Insufficient scheduling opportunities: " + starts);
        System.out.println("CHAT_SLOW priority=" + urgentCount + " readsThrough120=" + reads
                + " first=" + starts.getFirst() + " second=" + starts.get(1));
        assertEquals(64, served.size());
        assertTrue(reads <= 61);
        return starts;
    }

    @Test void boundedFairAndRevocableEvenWithContinuousEvents() {
        var clock = new ChatFixture(root);
        var polls = new ChatPolls(clock);
        var keys = IntStream.range(0, 64).mapToObj(this::key).toList();
        keys.forEach(k -> polls.wake(k, STARTUP));
        var active = new HashSet<SourceKey>();
        for (int i = 0; i < 4; i++, clock.advance(1)) {
            assertTrue(active.add(polls.next(k -> true, k -> false).orElseThrow().source()));
            assertTrue(polls.next(k -> true, k -> false).isEmpty());
        }
        assertTrue(polls.next(k -> true, k -> false).isEmpty());
        active.forEach(k -> polls.complete(k, CURRENT));
        var calls = new HashMap<SourceKey, Integer>();
        for (int i = 0; i < 300; i++, clock.advance(1)) {
            polls.wake(keys.getFirst(), EVENT);
            polls.next(k -> !k.equals(keys.getLast()), k -> false).ifPresent(start -> {
                calls.merge(start.source(), 1, Integer::sum);
                polls.complete(start.source(), CURRENT);
            });
        }
        assertEquals(64, calls.size());
        assertTrue(calls.values().stream().allMatch(count -> count >= 2));
        assertTrue(calls.values().stream().mapToInt(i -> i).sum() <= 300);
    }

    @Test void removalAndFailureFreeCapacityWithoutBypassingCooldown() {
        var clock = new ChatFixture(root);
        var polls = new ChatPolls(clock);
        var keys = IntStream.range(0, 6).mapToObj(this::key).toList();
        keys.forEach(k -> polls.wake(k, STARTUP));
        for (int i = 0; i < 4; i++, clock.advance(1)) {
            assertEquals(keys.get(i), polls.next(k -> true, k -> false).orElseThrow().source());
        }
        assertTrue(polls.next(k -> true, k -> false).isEmpty());
        polls.remove(keys.getFirst());
        polls.complete(keys.getFirst(), CURRENT);
        assertEquals(keys.get(4), polls.next(k -> true, k -> false).orElseThrow().source());
        clock.advance(1);
        polls.complete(keys.get(1), TIME_LIMIT);
        polls.wake(keys.get(1), EVENT);
        assertEquals(keys.get(5), polls.next(k -> true, k -> false).orElseThrow().source());
        clock.advance(4);
        polls.complete(keys.get(2), PAGE_LIMIT);
        assertTrue(polls.next(k -> true, k -> false).isEmpty());
        clock.advance(1);
        assertTrue(polls.next(k -> true, k -> false).isPresent());
    }

    @Test void failuresDeferEvenWakeupsAndRemovalDropsLateCompletion() {
        var clock = new ChatFixture(root);
        var polls = new ChatPolls(clock);
        var source = key(0);
        polls.wake(source, STARTUP);
        for (int delay : List.of(5, 10, 20, 40, 80, 120, 120)) {
            assertTrue(polls.next(k -> true, k -> false).isPresent());
            polls.complete(source, RETRY_LIMIT);
            polls.wake(source, EVENT);
            clock.advance(delay - 1);
            assertTrue(polls.next(k -> true, k -> false).isEmpty());
            clock.advance(1);
        }
        assertTrue(polls.next(k -> true, k -> false).isPresent());
        polls.complete(source, CURRENT);
        clock.advance(1);
        assertEquals(RECONNECT, polls.next(k -> true, k -> true).orElseThrow().trigger());
        polls.wake(source, EVENT);
        polls.remove(source);
        polls.complete(source, CURRENT);
        clock.advance(200);
        assertTrue(polls.next(k -> true, k -> false).isEmpty());
    }
}
