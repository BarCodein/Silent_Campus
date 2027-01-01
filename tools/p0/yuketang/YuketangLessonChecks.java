import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.Clock;
import java.time.ZoneOffset;
import java.nio.file.Files;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import java.util.List;

/** Only synthetic observations. The timeline is fixed so the checks are reproducible at any hour. */
final class YuketangLessonChecks {
    private static final Instant START = Instant.parse("2026-03-02T00:00:00Z");
    private static final Instant END = START.plusSeconds(3300);
    private static final YuketangLesson.Slot SLOT = new YuketangLesson.Slot("示例课", "乙班", START, END);
    private static final YuketangLesson.Card CARD = new YuketangLesson.Card("示例课", "乙班", true, false, "L1");
    private static final YuketangLesson.Card ROOM = new YuketangLesson.Card("示例课", "乙班", true, true, "L1");
    private static int checks;

    private static void expect(Object actual, Object expected) {
        checks++;
        if (!expected.equals(actual)) throw new AssertionError("check " + checks + " expected " + expected + " got " + actual);
    }

    private static YuketangLesson.View ready(YuketangLesson.Card... cards) {
        return new YuketangLesson.View(YuketangLesson.Access.READY, List.of(cards));
    }

    private static YuketangLesson.Question question(String id) {
        return new YuketangLesson.Question("L1", id, YuketangLesson.Activity.IN_CLASS,
                START.plusSeconds(40), true, YuketangLesson.Receipt.UNKNOWN);
    }

    private static void listing() {
        expect(YuketangWatch.shouldNavigate(0, Duration.ofSeconds(12).toNanos(), true), true);
        expect(YuketangWatch.shouldNavigate(1, Duration.ofSeconds(70).toNanos(), true), false);
        expect(YuketangWatch.shouldNavigate(1, Duration.ofSeconds(71).toNanos(), false), false);
        expect(YuketangWatch.shouldNavigate(0, 0, true), false);
        var probe = new YuketangLesson(SLOT);
        var login = new YuketangLesson.View(YuketangLesson.Access.LOGIN_FORM, List.of());
        expect(probe.observe(START.minusSeconds(90), login), YuketangLesson.Step.RECOVER_LOGIN);
        expect(probe.observe(START.minusSeconds(65), ready(CARD)), YuketangLesson.Step.WAIT);
        expect(probe.observe(START.minusSeconds(55), login), YuketangLesson.Step.RECOVER_LOGIN);
        expect(probe.observe(START.minusSeconds(10), login), YuketangLesson.Step.NEED_LOGIN);
        expect(probe.observe(START, ready()), YuketangLesson.Step.UNVERIFIED);
        expect(probe.observe(START, ready(CARD, CARD)), YuketangLesson.Step.UNVERIFIED);
        var other = new YuketangLesson.Card("示例课", "甲班", true, true, "L0");
        var inactive = new YuketangLesson.Card("示例课", "乙班", false, false, "");
        expect(probe.observe(START, ready(other)), YuketangLesson.Step.UNVERIFIED);
        expect(probe.observe(START, ready(other, inactive)), YuketangLesson.Step.WAIT);
        expect(probe.observe(START, ready(other, CARD)), YuketangLesson.Step.LIVE);
        expect(probe.check(START, question("1")), YuketangLesson.Decision.SKIP);
        expect(probe.observe(START, ready(ROOM)), YuketangLesson.Step.IN_ROOM);
        expect(probe.observe(START, new YuketangLesson.View(YuketangLesson.Access.BLOCKED,
                List.of(ROOM))), YuketangLesson.Step.UNVERIFIED);
        expect(probe.reserve(START, question("1")), false);
    }

    private static void receipts() {
        expect(YuketangLesson.attendance(List.of("进入课堂", "已有 3 人签到")), YuketangLesson.Receipt.UNKNOWN);
        expect(YuketangLesson.attendance(List.of("未签到")), YuketangLesson.Receipt.FAILED);
        expect(YuketangLesson.attendance(List.of("已签到", "缺勤")), YuketangLesson.Receipt.CONFLICT);
        expect(YuketangLesson.attendance(List.of(" 签到成功 ")), YuketangLesson.Receipt.CONFIRMED);
        expect(YuketangLesson.submission(List.of("提交", "其他同学已提交")), YuketangLesson.Receipt.UNKNOWN);
        expect(YuketangLesson.submission(List.of("提交失败")), YuketangLesson.Receipt.FAILED);
        expect(YuketangLesson.submission(List.of("已提交", "未提交")), YuketangLesson.Receipt.CONFLICT);
        expect(YuketangLesson.submission(List.of("提交成功")), YuketangLesson.Receipt.CONFIRMED);
    }

    private static void interruption() {
        var probe = new YuketangLesson(SLOT);
        probe.observe(START, ready(ROOM));
        var one = question("1");
        expect(probe.reserve(START, one), true);
        expect(probe.reserve(START, one), false);
        var outage = new YuketangLesson.View(YuketangLesson.Access.OFFLINE, List.of(ROOM));
        expect(probe.observe(START.plusSeconds(2), outage), YuketangLesson.Step.RECONNECT);
        expect(probe.reserve(START.plusSeconds(2), question("2")), false);
        var resumed = new YuketangLesson(SLOT, probe.checkpoint());
        var now = START.plusSeconds(5);
        expect(resumed.reserve(now, question("2")), false);
        var different = new YuketangLesson.Card("示例课", "乙班", true, true, "L2");
        expect(resumed.observe(now, ready(different)), YuketangLesson.Step.UNVERIFIED);
        expect(resumed.observe(now, ready(ROOM)), YuketangLesson.Step.IN_ROOM);
        expect(resumed.check(now, one), YuketangLesson.Decision.VERIFY_ONLY);
        expect(resumed.reserve(now, question("2")), true);
        expect(resumed.checkpoint().attemptedQuestions().size(), 2);
        expect(resumed.reserve(now.plusSeconds(16), question("3")), false);
        expect(resumed.observe(END, ready(ROOM)), YuketangLesson.Step.STOP);
        expect(resumed.observe(START, ready(ROOM)), YuketangLesson.Step.STOP);
        expect(resumed.reserve(START, question("4")), false);
    }

    private static void scope() {
        var probe = new YuketangLesson(SLOT);
        probe.observe(START, ready(ROOM));
        for (var activity : YuketangLesson.Activity.values()) {
            if (activity == YuketangLesson.Activity.IN_CLASS) continue;
            var q = new YuketangLesson.Question("L1", "3", activity, END, true, YuketangLesson.Receipt.UNKNOWN);
            expect(probe.reserve(START, q), false);
        }
        expect(probe.reserve(START, question(" ")), false);
        var kind = YuketangLesson.Activity.IN_CLASS;
        var unknown = YuketangLesson.Receipt.UNKNOWN;
        expect(probe.reserve(START, new YuketangLesson.Question("L2", "3", kind, END, true, unknown)), false);
        expect(probe.reserve(START, new YuketangLesson.Question("L1", "3", kind, END, false, unknown)), false);
        expect(probe.reserve(START, new YuketangLesson.Question("L1", "3", kind, null, true, unknown)), false);
        expect(probe.reserve(START, new YuketangLesson.Question("L1", "3", kind, START, true, unknown)), false);
        expect(probe.check(START, new YuketangLesson.Question("L1", "3", kind, END, true,
                YuketangLesson.Receipt.CONFIRMED)), YuketangLesson.Decision.VERIFY_ONLY);
        expect(probe.reserve(START, new YuketangLesson.Question("L1", "3", kind, END, true,
                YuketangLesson.Receipt.CONFIRMED)), false);
        expect(probe.reserve(START, question("3")), false);
        expect(probe.observe(START.minusSeconds(1), ready(ROOM)), YuketangLesson.Step.STOP);
    }

    private static void ledger() throws Exception {
        var directory = Files.createTempDirectory("qc-replay-");
        try (var pool = Executors.newFixedThreadPool(4)) {
            var ledger = new YuketangAttemptLedger(directory);
            var race = IntStream.range(0, 16).mapToObj(index ->
                    pool.submit(() -> ledger.claim("demo", "L1", "示例一"))).toList();
            int wins = 0;
            for (var result : race) if (result.get()) wins++;
            expect(wins, 1);
            var reopened = new YuketangAttemptLedger(directory);
            expect(reopened.claim("demo", "L1", "示例一"), false);
            expect(reopened.claim("demo", "L1", "示例二"), true);
            expect(reopened.claim("demo", "L2", "示例一"), true);
            expect(reopened.claim("demo2", "L1", "示例一"), true);
            expect(reopened.claim("a", "bc", "d"), true);
            expect(reopened.claim("ab", "c", "d"), true);
            try (var files = Files.list(directory)) {
                for (var path : files.toList()) {
                    expect(Files.size(path), 0L);
                    expect(path.getFileName().toString().matches("[a-f0-9]{64}[.]attempt"), true);
                }
            }
        } finally {
            try (var files = Files.list(directory)) {
                for (var path : files.toList()) Files.delete(path);
            }
            Files.delete(directory);
        }
    }

    private static void guard() throws Exception {
        var directory = Files.createTempDirectory("qc-guard-");
        try {
            var ledger = new YuketangAttemptLedger(directory);
            var clock = Clock.fixed(START, ZoneOffset.UTC);
            var first = new YuketangQuestionGuard("demo", clock, SLOT, ledger);
            var q = question("Q1");
            var another = question("Q2");
            var room = ready(ROOM);
            var visible = new YuketangQuestionGuard.Snapshot("demo", START, room, List.of(q));
            var changed = new YuketangQuestionGuard.Snapshot("demo", START, room, List.of(another));
            var multiple = new YuketangQuestionGuard.Snapshot("demo", START, room, List.of(q, q));
            var offline = new YuketangLesson.View(YuketangLesson.Access.OFFLINE, List.of(ROOM));
            var stale = new YuketangQuestionGuard.Snapshot("demo", START, offline, List.of(q));
            var foreign = new YuketangQuestionGuard.Snapshot("other", START, room, List.of(q));
            var unconfirmed = new YuketangQuestionGuard.Snapshot(null, START, room, List.of(q));
            expect(first.prepare(q, foreign), YuketangQuestionGuard.Result.SKIP);
            expect(first.prepare(q, unconfirmed), YuketangQuestionGuard.Result.SKIP);
            expect(first.prepare(q, multiple), YuketangQuestionGuard.Result.SKIP);
            expect(first.prepare(q, changed), YuketangQuestionGuard.Result.SKIP);
            expect(first.prepare(q, stale), YuketangQuestionGuard.Result.SKIP);
            expect(first.prepare(q, visible), YuketangQuestionGuard.Result.RESERVED);
            expect(first.prepare(q, visible), YuketangQuestionGuard.Result.VERIFY_ONLY);
            var second = new YuketangQuestionGuard("demo", clock, SLOT, new YuketangAttemptLedger(directory));
            expect(second.prepare(q, visible), YuketangQuestionGuard.Result.VERIFY_ONLY);
            var different = new YuketangLesson.Question("L2", "Q1", YuketangLesson.Activity.IN_CLASS,
                    END, true, YuketangLesson.Receipt.UNKNOWN);
            var otherRoom = ready(new YuketangLesson.Card(SLOT.course(), SLOT.group(), true, true, "L2"));
            var afterRestart = new YuketangQuestionGuard("demo", clock, SLOT, new YuketangAttemptLedger(directory));
            var switchLesson = new YuketangQuestionGuard.Snapshot("demo", START, otherRoom, List.of(different));
            expect(afterRestart.prepare(different, switchLesson), YuketangQuestionGuard.Result.SKIP);
            expect(ledger.bindLesson("other", SLOT, "L2"), true);
            expect(ledger.bindLesson("demo", SLOT, "L1"), true);
            var seen = new YuketangLesson.Question("L1", "Q2", YuketangLesson.Activity.IN_CLASS,
                    END, false, YuketangLesson.Receipt.CONFIRMED);
            expect(second.prepare(seen, changed), YuketangQuestionGuard.Result.VERIFY_ONLY);
            expect(first.prepare(another, changed), YuketangQuestionGuard.Result.VERIFY_ONLY);
            var expiredClock = Clock.fixed(START.plusSeconds(16), ZoneOffset.UTC);
            var old = new YuketangQuestionGuard("demo", expiredClock, SLOT, ledger);
            expect(old.prepare(q, visible), YuketangQuestionGuard.Result.SKIP);
            var missing = directory.resolve("unavailable");
            var failed = new YuketangQuestionGuard("demo", clock, SLOT, new YuketangAttemptLedger(missing));
            Files.delete(missing);
            var damaged = new YuketangAttemptLedger(missing);
            expect(damaged.bindLesson("demo", SLOT, "L1"), true);
            try (var files = Files.list(missing)) {
                var marker = files.findFirst().orElseThrow();
                expect(Files.readString(marker).matches("[a-f0-9]{64}"), true);
                Files.writeString(marker, "");
                expect(damaged.bindLesson("demo", SLOT, "L1"), false);
                Files.delete(marker);
            }
            Files.delete(missing);
            expect(failed.prepare(q, visible), YuketangQuestionGuard.Result.STORAGE_ERROR);
            Files.createDirectory(missing);
            expect(failed.prepare(q, visible), YuketangQuestionGuard.Result.VERIFY_ONLY);
            try (var files = Files.list(missing)) {
                for (var path : files.toList()) Files.delete(path);
            }
            Files.delete(missing);
        } finally {
            try (var files = Files.list(directory)) {
                for (var path : files.toList()) Files.delete(path);
            }
            Files.delete(directory);
        }
    }

    private static void reservationBoundaries() throws Exception {
        var directory = Files.createTempDirectory("qc-reservation-");
        try {
            var ledger = new YuketangAttemptLedger(directory);
            var live = ready(ROOM);
            var regular = Clock.fixed(START.plusSeconds(4), ZoneOffset.UTC);
            var stable = new YuketangQuestionGuard("sample", regular, SLOT, ledger);
            var untouched = question("untouched");
            var sample = new YuketangQuestionGuard.Snapshot("sample", START, live, List.of(untouched));
            Thread.currentThread().interrupt();
            try {
                expect(stable.prepare(untouched, sample), YuketangQuestionGuard.Result.SKIP);
                expect(Thread.currentThread().isInterrupted(), true);
            } finally {
                Thread.interrupted();
            }
            expect(stable.prepare(untouched, sample), YuketangQuestionGuard.Result.RESERVED);

            // Each pair models the readings just before and after marker creation.
            for (String event : List.of("backwards", "expires", "cancel", "stale", "lesson-end")) {
                var read = new AtomicInteger();
                Instant before = event.equals("lesson-end") ? END.minusSeconds(1) : START.plusSeconds(4);
                var clock = ((InstantSource) () -> {
                    if (read.incrementAndGet() == 1) return before;
                    return switch (event) {
                        case "backwards" -> START.plusSeconds(3);
                        case "expires" -> START.plusSeconds(5);
                        case "stale" -> START.plusSeconds(16);
                        case "lesson-end" -> END;
                        default -> {
                            Thread.currentThread().interrupt();
                            yield before;
                        }
                    };
                }).withZone(ZoneOffset.UTC);
                var guard = new YuketangQuestionGuard("sample", clock, SLOT, ledger);
                var expiry = event.equals("expires") ? START.plusSeconds(5) : END.plusSeconds(10);
                var q = new YuketangLesson.Question("L1", event, YuketangLesson.Activity.IN_CLASS, expiry,
                        true, YuketangLesson.Receipt.UNKNOWN);
                var visible = new YuketangQuestionGuard.Snapshot("sample",
                        event.equals("lesson-end") ? before : START, live, List.of(q));
                try {
                    expect(guard.prepare(q, visible), YuketangQuestionGuard.Result.SKIP);
                    expect(Thread.currentThread().isInterrupted(), event.equals("cancel"));
                } finally {
                    Thread.interrupted();
                }
                expect(read.get(), 2);
                var reopened = new YuketangQuestionGuard("sample", Clock.fixed(before, ZoneOffset.UTC), SLOT,
                        new YuketangAttemptLedger(directory));
                expect(reopened.prepare(q, visible), YuketangQuestionGuard.Result.VERIFY_ONLY);
            }
        } finally {
            try (var files = Files.list(directory)) {
                for (var path : files.toList()) Files.delete(path);
            }
            Files.delete(directory);
        }
    }

    public static void main(String[] args) throws Exception {
        listing();
        receipts();
        interruption();
        scope();
        ledger();
        guard();
        reservationBoundaries();
        System.out.println("lessonChecks=" + checks + " PASS");
    }
}
