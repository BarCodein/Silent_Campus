package org.quietcampus.app;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;
import org.quietcampus.app.StudyWindowCheck.SyntheticCourses;
import org.quietcampus.core.ActionJournal;
import org.quietcampus.core.SourceState;
import org.quietcampus.desktop.StudyAssistant;
import org.quietcampus.desktop.WorkspaceCommand;
import org.quietcampus.desktop.WorkspaceCourses;
import org.quietcampus.desktop.WorkspaceSnapshot;
import org.quietcampus.desktop.WorkspaceStudy;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;
import org.quietcampus.mooc.MoocPractice;
import org.quietcampus.storage.PrivateActionJournal;
import org.quietcampus.storage.PrivateWorkspace;
import org.quietcampus.yuketang.YuketangPractice;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.app.CourseConnectorHost.Slot.*;
import static org.quietcampus.desktop.WorkspaceCourses.Problem.*;

class CourseConnectorHostTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T01:30:00Z"), ZoneId.of("Asia/Shanghai"));
    private static final SecretKeySpec KEY = new SecretKeySpec(new byte[32], "AES");
    @TempDir Path dir;
    private final SyntheticCourses mooc = new SyntheticCourses("mooc");
    private final SyntheticCourses lesson = new SyntheticCourses("yuketang");
    private final List<CourseConnector> factories = List.of(mooc, lesson);
    private final Screen screen = new Screen();

    @Test void directoryCountersCannotReplaceStageOrEchoPageData() {
        var trace = new CourseDirectoryCheck.Diagnostics();
        trace.record("HOME", 1);
        trace.record("IDENTITY", 1);
        for (String key : List.of("BLOCK_SCRIPT", "BLOCK_STYLE", "BLOCK_DATA", "BLOCK_OTHER", "BLOCK_POST",
                "LOAD_FAILED", "LOGIN_VISIBLE", "SHELL_VISIBLE", "LIST_VISIBLE", "EMPTY_VISIBLE")) {
            trace.record(key, 1);
            trace.record(key, 2);
            trace.record(key, -1);
            assertTrue(trace.summary().contains(key + "=3"));
        }
        trace.record("unknown", 5);
        trace.record("CLOSE", 1);
        trace.record(null, 3);
        trace.record("DETAIL", null);
        assertTrue(trace.summary().startsWith("last=IDENTITY "));
        assertFalse(trace.summary().contains("unknown"));
    }

    @Test void authorizedDirectoryAndProductionHostSkipPausedSectionEvenWithSavedBinding() throws Exception {
        var requests = new java.util.ArrayList<String>();
        var fake = new SyntheticCourses("mooc") {
            @Override public Match match(Selection selection) {
                requests.add(selection.section());
                return new Match("test", selection.courseHint(), "term");
            }
        };
        java.nio.file.Files.createDirectories(dir.resolve("MOOC-P0/Chrome"));
        CourseDirectoryCheck.check(fake, dir, CLOCK);
        assertEquals(List.of("mooc"), requests);
        try (var db = new PrivateWorkspace(dir.resolve("private.qc"), KEY)) {
            db.putMetadata(CLASS.metadata(), "preserve");
            try (var host = new CourseConnectorHost(db, CLOCK, dir, List.of(fake), false)) {
                assertFalse(host.scopes().contains(CLASS.source));
                assertFalse(host.labels().containsKey(CLASS.source));
                assertTrue(host.options().stream().noneMatch(option -> option.id().equals("spoc")));
                assertThrows(org.quietcampus.api.InputFailure.class, () -> host.find("spoc", UUID.randomUUID()));
                assertEquals(List.of("mooc"), requests);
                assertEquals("preserve", db.metadata(CLASS.metadata()).orElseThrow());
            }
        }
    }

    private static final class Screen implements PersonalHost.Screen {
        final LinkedBlockingQueue<WorkspaceSnapshot> frames = new LinkedBlockingQueue<>();
        final LinkedBlockingQueue<String> alerts = new LinkedBlockingQueue<>();
        final LinkedBlockingQueue<WorkspaceCourses.Exercise> exerciseReports = new LinkedBlockingQueue<>();
        @Override public void exercise(WorkspaceCourses.Exercise status) { exerciseReports.add(status); }
        @Override public void publish(WorkspaceSnapshot snapshot) { frames.add(snapshot); }
        @Override public void message(String id, ItemKey item) { if (item.source().equals(LESSON.source)) alerts.add(id); }
        @Override public void task(String id, UUID task) { }

        WorkspaceSnapshot settled() throws Exception {
            while (true) {
                var frame = frames.poll(7, TimeUnit.SECONDS);
                assertNotNull(frame, "No final workspace frame");
                if (frame.activity().values().stream().noneMatch(s -> s.syncing())) return frame;
            }
        }
    }

    private static <T> T get(CompletionStage<T> work) throws Exception {
        return work.toCompletableFuture().get(8, TimeUnit.SECONDS);
    }

    private static boolean await(java.util.function.BooleanSupplier condition) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < until) {
            if (condition.getAsBoolean()) return true;
            Thread.sleep(20);
        }
        return condition.getAsBoolean();
    }

    private PersonalHost start(List<CourseConnector> supplied) throws Exception {
        var host = StudyWindowCheck.personal(dir, CLOCK, supplied);
        screen.frames.clear();
        get(host.attach(screen));
        return host;
    }

    private WorkspaceSnapshot bind(PersonalHost host, CourseConnectorHost.Slot slot) throws Exception {
        var courses = host.courses().orElseThrow();
        var candidate = get(courses.find(slot.section, UUID.randomUUID())).value().orElseThrow();
        assertFalse(candidate.toString().contains("合成账号"));
        assertTrue(get(courses.confirm(candidate.ticket(), "合成账号")).value().orElseThrow());
        return screen.settled();
    }

    private WorkspaceSnapshot refresh(PersonalHost host) throws Exception {
        screen.frames.clear();
        get(host.execute(new WorkspaceCommand.Refresh()));
        return screen.settled();
    }

    private static RawItem item(WorkspaceSnapshot frame, SourceKey source) {
        return frame.items().stream().filter(i -> i.key().equals(new ItemKey(source, "same"))).findFirst().orElseThrow();
    }

    private static Task task(WorkspaceSnapshot frame, RawItem item) {
        return frame.tasks().stream().filter(t -> t.evidence().equals(List.of(item.key()))).findFirst().orElseThrow();
    }

    @Test void publicLookupExplainsOnlyTheCurrentAttemptAndNeverOverridesLoginOrSuccess() throws Exception {
        var signals = new java.util.concurrent.ConcurrentLinkedQueue<>(List.of(
                "HOME_302", "IDENTITY_MISSING", "TERM_MISSING", "unknown", "HOME_302", "TERM_MISSING"));
        var observed = new CourseConnectorHost.PublicMooc(sink -> {
            sink.accept(signals.remove(), 1);
            sink.accept("CLOSE", 1);
            return mooc;
        });
        try (var host = start(List.of(observed, lesson))) {
            screen.settled();
            var courses = host.courses().orElseThrow();
            mooc.failure = InputFailure.Reason.INVALID_DATA;
            for (var expected : List.of(HOME_REDIRECT, OWNER_UNVERIFIED, TERM_UNVERIFIED, MISMATCH)) {
                assertEquals(expected, get(courses.find("mooc", UUID.randomUUID())).problem().orElseThrow());
            }
            mooc.failure = InputFailure.Reason.LOGIN_REQUIRED;
            assertEquals(LOGIN_REQUIRED, get(courses.find("mooc", UUID.randomUUID())).problem().orElseThrow());
            mooc.failure = null;
            var ticket = get(courses.find("mooc", UUID.randomUUID())).value().orElseThrow().ticket();
            courses.cancel(ticket);
            assertEquals(MISMATCH, get(courses.confirm(ticket, mooc.account)).problem().orElseThrow());
            assertTrue(signals.isEmpty());
            assertNull(mooc.opened);
        }
    }

    @Test void guidedDirectoryIsExplicitAndIsNeverReusedForSyncOrRestart() throws Exception {
        var arrivals = new AtomicInteger();
        var assisted = new SyntheticCourses("mooc") {
            @Override public Match match(Selection query) throws InputFailure, InterruptedException {
                assertEquals("mooc", query.section());
                assertEquals(java.time.Duration.ofMinutes(5), query.timeout());
                return super.match(query);
            }
        };
        var observed = new CourseConnectorHost.PublicMooc(sink -> mooc, (sink, prompt) -> {
            arrivals.incrementAndGet();
            assertTrue(prompt.test("HOME_READY"));
            assertTrue(prompt.test("DIRECTORY_READY"));
            return assisted;
        });
        try (var host = start(List.of(observed, lesson))) {
            screen.settled();
            var courses = host.courses().orElseThrow();
            assertTrue(courses.supportsOwnerArrival());
            var prompts = new java.util.ArrayList<String>();
            var result = get(courses.findWithOwner(UUID.randomUUID(), prompts::add));
            assertEquals(List.of("HOME_READY", "DIRECTORY_READY"), prompts);
            assertNull(mooc.opened);
            assertTrue(get(courses.confirm(result.value().orElseThrow().ticket(), mooc.account)).value().orElseThrow());
            screen.settled();
            assertFalse(courses.supportsOwnerArrival());
            assertEquals(UNAVAILABLE, get(courses.findWithOwner(UUID.randomUUID(), prompts::add)).problem().orElseThrow());
            assertEquals(CourseConnectorHost.LIMIT, mooc.opened.timeout());
            assertNull(assisted.opened);
        }
        mooc.opened = null;
        try (var restarted = start(List.of(observed, lesson))) {
            screen.settled();
            assertFalse(restarted.courses().orElseThrow().supportsOwnerArrival());
            assertNotNull(mooc.opened);
            assertNull(assisted.opened);
            assertEquals(1, arrivals.get());
        }
    }

    @Test void publicCourseConfirmsNicknameButKeepsOwnerFingerprintAfterRestart() throws Exception {
        String label = "合成账号 · " + "af".repeat(16);
        mooc.account = label;
        try (var host = start(factories)) {
            screen.settled();
            bind(host, PUBLIC);
            assertEquals(label, mooc.opened.accountLabel());
        }
        try (var host = start(factories)) {
            screen.settled();
            assertEquals(label, mooc.opened.accountLabel());
            mooc.account = "合成账号 · " + "bc".repeat(16);
            assertEquals(SourceState.Status.INVALID_DATA, refresh(host).states().get(PUBLIC.source).status());
        }
    }

    @Test void explicitAccountCheckUsesSingleUseTicketsAndOnlyApprovedFolders() throws Exception {
        try (var host = start(factories)) {
            assertEquals(WorkspaceApplication.samples().keySet(), screen.settled().states().keySet());
            assertTrue(host.study().isEmpty());
            var courses = host.courses().orElseThrow();
            assertEquals(MISMATCH, get(courses.find("other", UUID.randomUUID())).problem().orElseThrow());
            var ticket = get(courses.find("mooc", UUID.randomUUID())).value().orElseThrow().ticket();
            assertEquals(MISMATCH, get(courses.confirm(ticket, "other")).problem().orElseThrow());
            assertEquals(MISMATCH, get(courses.confirm(ticket, mooc.account)).problem().orElseThrow());
            var next = get(courses.find("mooc", UUID.randomUUID())).value().orElseThrow().ticket();
            courses.cancel(next);
            assertEquals(MISMATCH, get(courses.confirm(next, mooc.account)).problem().orElseThrow());
            assertNull(mooc.opened);
            var initial = bind(host, PUBLIC);
            assertEquals(3, initial.states().size());
            assertEquals(dir.resolve("MOOC-P0/Chrome"), mooc.opened.profile());
            mooc.account = "另一账号";
            assertEquals(MISMATCH, get(courses.find("spoc", UUID.randomUUID())).problem().orElseThrow());
            assertEquals(SourceState.Status.INVALID_DATA, refresh(host).states().get(PUBLIC.source).status());
            assertEquals(1, mooc.opened.bindings().size());
        }
        try (var isolated = StudyWindowCheck.personal(dir.resolve("another"), CLOCK, factories)) {
            assertTrue(isolated.courses().orElseThrow().options().stream()
                    .allMatch(o -> o.state() == WorkspaceCourses.State.AVAILABLE));
        }
    }

    @Test void missingBrowserOrAmbiguousSelectionLeavesDingTalkAndOtherPlatformAvailable() throws Exception {
        try (var host = start(List.of(lesson))) {
            var initial = screen.settled();
            var courses = host.courses().orElseThrow();
            assertEquals(2, courses.options().stream().filter(o -> o.state() == WorkspaceCourses.State.NO_DRIVER).count());
            assertEquals(UNAVAILABLE, get(courses.find("mooc", UUID.randomUUID())).problem().orElseThrow());
            for (var why : InputFailure.Reason.values()) {
                lesson.failure = why;
                assertEquals(CourseRequests.reason(new InputFailure(why)),
                        get(courses.find("classroom", UUID.randomUUID())).problem().orElseThrow());
            }
            lesson.failure = null;
            var current = bind(host, LESSON);
            assertEquals(1, current.items().size());
            assertEquals(Set.of(CourseConnector.Access.TASKS, CourseConnector.Access.LOGS, CourseConnector.Access.OPEN_NOTICE),
                    lesson.opened.bindings().getFirst().access());
            assertEquals(dir.resolve("Yuketang-P0/Chrome"), lesson.opened.profile());
            initial.states().forEach((k, v) -> assertEquals(SourceState.Status.CURRENT, current.states().get(k).status()));
            assertTrue(current.tasks().isEmpty());
        }
        try (var host = start(List.of())) {
            var data = screen.settled();
            assertEquals(SourceState.Status.UNAVAILABLE, data.states().get(LESSON.source).status());
            assertEquals(1, data.items().size());
            assertTrue(data.tasks().isEmpty());
        }
    }

    static final class OwnerList implements CourseConnectorHost.OwnerReader {
        final SyntheticCourses automatic = new SyntheticCourses("mooc");
        final AtomicInteger reads = new AtomicInteger();
        String term = "合成期次 · 开课 " + "a".repeat(20);
        String name = "合成账号 · " + "af".repeat(16);
        String title = "大学物理—近代物理";
        Optional<String> cursor;
        CourseConnector.Selection selection;
        long revision = 1;
        int count = 12;
        boolean partial;
        boolean conflict;
        boolean updateStatus;
        boolean expiredQuiz;
        volatile RawItem fourth;

        CourseConnectorHost.PublicMooc connector() {
            return new CourseConnectorHost.PublicMooc(sink -> automatic, null, this);
        }

        @Override public CourseConnectorHost.Import read(CourseConnector.Selection query, SourceKey source,
                Optional<String> cursor, java.util.function.BiConsumer<String,Integer> sink,
                java.util.function.Predicate<String> confirm) throws InterruptedException {
            this.cursor = cursor;
            this.selection = query;
            reads.incrementAndGet();
            for (String step : List.of("HOME_READY", "DIRECTORY_READY", "LIST_READY")) {
                if (!confirm.test(step)) throw new InterruptedException();
            }
            var rows = new java.util.ArrayList<RawItem>();
            for (int i = 0; i < count; i++) {
                boolean quiz = i % 2 == 0;
                var due = CLOCK.instant().plusSeconds(86400L * (2 + i / 2) + (i == 0 ? revision * 60 : 0));
                if (expiredQuiz && i == 2) due = CLOCK.instant().minusSeconds(60);
                rows.add(new RawItem(new ItemKey(source, "week-" + i), i == 0 ? revision : 1,
                        quiz ? RawItem.Kind.QUIZ : RawItem.Kind.ASSIGNMENT,
                        "第" + (i / 2 + 1) + "周" + (quiz ? "单元测验" : i < 8 ? "单元作业" : "综合作业"),
                        conflict ? "变更" : "提交",
                        CLOCK.instant(), Optional.of(due), RawItem.Progress.UNKNOWN));
            }
            if (updateStatus) {
                var submitted = rows.get(3);
                rows.set(3, new RawItem(submitted.key(), 2, submitted.kind(), submitted.title(), submitted.body(),
                        submitted.observedAt(), submitted.dueAt(), RawItem.Progress.DONE));
                rows.add(new RawItem(new ItemKey(source, "review"), 1, RawItem.Kind.ASSIGNMENT,
                        rows.get(5).title() + " · 互评", "互评", CLOCK.instant(),
                        Optional.of(CLOCK.instant().plusSeconds(86400L * 9)), RawItem.Progress.UNKNOWN));
            }
            if (rows.size() > 6) fourth = rows.get(6);
            return new CourseConnectorHost.Import(new CourseConnector.Match(name, title, term),
                    new org.quietcampus.api.PullInput.Page(rows, Optional.of("saved-" + revision), partial));
        }
    }

    private WorkspaceCourses.Candidate readList(WorkspaceCourses courses) throws Exception {
        var steps = new java.util.ArrayList<String>();
        var read = get(courses.readWithOwner(UUID.randomUUID(), steps::add));
        assertEquals(List.of("HOME_READY", "DIRECTORY_READY", "LIST_READY"), steps);
        assertTrue(read.problem().isEmpty(), read.problem()::toString);
        return read.value().orElseThrow();
    }

    @Test void ownerImportStaysReadOnlyUntilAnExactOneItemEnrollment() throws Exception {
        var reader = new OwnerList();
        reader.expiredQuiz = true;
        var runs = new AtomicInteger();
        var connector = new CourseConnectorHost.PublicMooc(sink -> reader.automatic, null, reader,
                (db, context, item, permit, active) -> {
                    assertTrue(active.getAsBoolean());
                    assertEquals(item.key(), permit.item());
                    assertEquals(item.revision(), permit.revision());
                    assertEquals(List.of(PUBLIC.source), context.bindings().stream().map(CourseConnector.Binding::source).toList());
                    runs.incrementAndGet();
                    return new MoocDelegation.Decision(MoocDelegation.Result.COMPLETED, true);
                });
        try (var host = start(List.of(connector))) {
            screen.settled();
            var api = host.courses().orElseThrow();
            assertTrue(get(api.confirm(readList(api).ticket(), "合成账号")).value().orElseThrow());
            var data = screen.settled();
            var item = data.items().stream().filter(MoocDelegation::eligible).findFirst().orElseThrow();
            assertEquals(WorkspaceCourses.Exercise.ELIGIBLE, api.exercise(item));
            assertTrue(api.supportsExpiredPractice(item));
            assertTrue(api.supportsSpoc(item));
            var third = data.items().stream().filter(BoundExerciseCheck::thirdWeek).findFirst().orElseThrow();
            assertTrue(api.supportsSpoc(third));
            assertFalse(api.supportsExpiredPractice(third));
            assertEquals(WorkspaceCourses.Exercise.ELIGIBLE, api.exercise(third));
            assertFalse(get(api.enrollExercise(third)));
            assertFalse(get(api.enrollExercise(data.items().stream()
                    .filter(i -> i.kind() == RawItem.Kind.ASSIGNMENT).findFirst().orElseThrow())));
            assertEquals(0, runs.get());
            assertTrue(get(api.enrollExercise(item)));
            assertEquals(WorkspaceCourses.Exercise.COMPLETED, screen.exerciseReports.poll(5, TimeUnit.SECONDS));
            assertFalse(get(api.enrollExercise(item)));
            assertEquals(1, runs.get());
            assertEquals(WorkspaceCourses.Exercise.COMPLETED, api.exercise(item));
        }
    }

    @Test void ownerClosureShowsVerifiedWithoutQueueingAnotherAttempt() throws Exception {
        var reader = new OwnerList();
        var attempts = new AtomicInteger();
        var connector = new CourseConnectorHost.PublicMooc(sink -> reader.automatic, null, reader,
                (db, context, item, permit, active) -> {
                    attempts.incrementAndGet();
                    return new MoocDelegation.Decision(MoocDelegation.Result.MANUAL, false);
                });
        Files.createDirectories(dir.resolve("MOOC-P0/Chrome"));
        var closed = new RawItem(new ItemKey(PUBLIC.source, "week-8"), 1, RawItem.Kind.QUIZ,
                "第5周单元测验", "提交", CLOCK.instant(), Optional.empty(), RawItem.Progress.UNKNOWN);
        try (var db = new PrivateWorkspace(dir.resolve("private.qc"), KEY)) {
            ExerciseClosure.confirm(db, CLOCK, closed, 1, 2);
        }
        try (var host = start(List.of(connector))) {
            screen.settled();
            var api = host.courses().orElseThrow();
            assertTrue(get(api.confirm(readList(api).ticket(), "合成账号")).value().orElseThrow());
            var data = screen.settled();
            var item = data.items().stream().filter(i -> i.key().equals(closed.key())).findFirst().orElseThrow();
            assertEquals(WorkspaceCourses.Exercise.OWNER_CONFIRMED, api.exercise(item));
            assertEquals("人工确认时平台显示有效提交 1/2。", api.receipt(item));
            assertFalse(api.canConfirmSpoc(item));
            assertFalse(get(api.spocExercise(item,
                    "https://www.icourse163.org/spoc/learn/sample-3?tid=9#/learn/testlist", false)));
            assertEquals(0, attempts.get());
        }
    }

    @Test void lookupEndsBusyStateAndOnlyFreshEvidenceOffersRetake() throws Exception {
        var reader = new OwnerList();
        String url = "https://www.icourse163.org/spoc/learn/sample-3?tid=9#/learn/testlist";
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var connector = new CourseConnectorHost.PublicMooc(sink -> reader.automatic, null, reader,
                (db, context, item, permit, active) -> {
                    if (!permit.lookup() || calls.incrementAndGet() > 1)
                        throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
                    if (!release.await(5, TimeUnit.SECONDS)) throw new InterruptedException();
                    assertTrue(SpocPairing.remember(db, context, url));
                    return new MoocDelegation.Decision(MoocDelegation.Result.RECORDED, false, "1/2", true, true);
                });
        try (var host = start(List.of(connector))) {
            screen.settled();
            var api = host.courses().orElseThrow();
            assertTrue(get(api.confirm(readList(api).ticket(), "合成账号")).value().orElseThrow());
            var quiz = screen.settled().items().stream().filter(MoocDelegation::paired).findFirst().orElseThrow();
            assertTrue(get(api.spocExercise(quiz, url, true)));
            var running = api.exerciseUpdate().orElseThrow();
            assertEquals(WorkspaceCourses.ExerciseAction.LOOKUP, running.action());
            assertEquals(WorkspaceCourses.Exercise.RUNNING, api.exercise(quiz));
            assertFalse(get(api.retakeSpoc(quiz)));
            release.countDown();
            assertTrue(await(() -> api.canRetakeSpoc(quiz)
                    && api.exerciseUpdate().orElseThrow().receiptRead()));
            var recorded = api.exerciseUpdate().orElseThrow();
            assertEquals(running.request(), recorded.request());
            assertEquals(WorkspaceCourses.Exercise.RECORDED, recorded.status());
            assertFalse(api.canConfirmSpoc(quiz));
            assertTrue(get(api.spocExercise(quiz, url, true)));
            assertTrue(await(() -> api.receipt(quiz).contains("未能核对")
                    && api.exerciseUpdate().orElseThrow().status() == WorkspaceCourses.Exercise.RECORDED));
            assertFalse(api.exerciseUpdate().orElseThrow().receiptRead());
            assertFalse(get(api.retakeSpoc(quiz)));
            assertEquals(2, calls.get());
        } finally {
            release.countDown();
        }
    }

    @Test void verifiedSpocListSurvivesRestartAcrossWeeksButNotAccountOrTermChanges() throws Exception {
        var reader = new OwnerList();
        String url = "https://www.icourse163.org/spoc/learn/sample-3?tid=9#/learn/testlist";
        var calls = new AtomicInteger();
        var connector = new CourseConnectorHost.PublicMooc(sink -> reader.automatic, null, reader,
                (db, context, item, permit, active) -> {
                    calls.incrementAndGet();
                    if (!permit.lookup() || !url.equals(permit.spoc()))
                        throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
                    assertTrue(SpocPairing.remember(db, context, url));
                    return new MoocDelegation.Decision(MoocDelegation.Result.MANUAL, false, "有效提交 0/2");
                });
        try (var host = start(List.of(connector))) {
            screen.settled();
            var api = host.courses().orElseThrow();
            assertTrue(get(api.confirm(readList(api).ticket(), "合成账号")).value().orElseThrow());
            var items = screen.settled().items().stream().filter(MoocDelegation::paired).toList();
            assertEquals(6, items.size());
            assertTrue(api.spocAddress(items.getFirst()).isEmpty());
            assertTrue(get(api.spocExercise(items.getFirst(), url, true)));
            assertTrue(await(() -> api.spocAddress(items.getLast()).equals(Optional.of(url))));
            assertTrue(get(api.spocExercise(items.getLast(), url.replace("tid=9", "tid=8"), true)));
            assertTrue(await(() -> api.receipt(items.getLast()).contains("未能核对")));
            assertEquals(Optional.of(url), api.spocAddress(items.getLast()));
        }
        reader.automatic.failure = InputFailure.Reason.LOGIN_REQUIRED;
        try (var host = start(List.of(connector))) {
            var api = host.courses().orElseThrow();
            var saved = screen.settled().items().stream().filter(MoocDelegation::paired).toList();
            assertEquals(6, saved.size());
            for (var quiz : saved) assertEquals(Optional.of(url), api.spocAddress(quiz));
            assertEquals(2, calls.get());
        }
        try (var db = PrivateWorkspace.openExisting(dir.resolve("private.qc"), KEY)) {
            var binding = db.metadata(PUBLIC.metadata()).orElseThrow();
            db.putMetadata(PUBLIC.metadata(), binding.replace(reader.term, "另一期"));
            assertTrue(SpocPairing.address(db).isEmpty());
            db.putMetadata(PUBLIC.metadata(), binding.replace(reader.name, "另一账号"));
            assertTrue(SpocPairing.address(db).isEmpty());
            db.updateMetadata(db.metadataBatch(Set.of(PUBLIC.metadata())).version(), java.util.Map.of(),
                    Set.of(PUBLIC.metadata()));
            assertTrue(SpocPairing.address(db).isEmpty());
        }
    }

    @Test void shutdownAfterReceiptRestoresOnlyTheUnchangedTaskWithoutReplaying() throws Exception {
        var reader = new OwnerList();
        var calls = new AtomicInteger();
        var started = new CountDownLatch(1);
        String url = "https://www.icourse163.org/spoc/learn/sample-3?tid=9#/learn/testlist";
        var connector = new CourseConnectorHost.PublicMooc(sink -> reader.automatic, null, reader,
                (db, context, item, permit, active) -> {
                    if (calls.incrementAndGet() == 1)
                        return new MoocDelegation.Decision(MoocDelegation.Result.MANUAL, false, "预检停止");
                    var key = DelegationStore.key(item.key());
                    var pending = new ActionJournal.Entry(
                            UUID.nameUUIDFromBytes(("live.mooc.v1/operation/" + key).getBytes(StandardCharsets.UTF_8)),
                            UUID.nameUUIDFromBytes(("live.mooc.v1/effect/" + key).getBytes(StandardCharsets.UTF_8)),
                            UUID.nameUUIDFromBytes(("live.mooc.v1/mooc.quiz.submit/" + item.revision() + "/" + key)
                                    .getBytes(StandardCharsets.UTF_8)), ActionJournal.Status.PENDING);
                    var journal = new PrivateActionJournal(db);
                    assertTrue(journal.reserve(pending));
                    started.countDown();
                    try {
                        new CountDownLatch(1).await(8, TimeUnit.SECONDS);
                        throw new AssertionError("Expected shutdown");
                    } catch (InterruptedException shutdown) {
                        journal.transition(pending, ActionJournal.Status.CONFIRMED);
                        throw shutdown;
                    }
                });
        RawItem quiz;
        try (var host = start(List.of(connector))) {
            screen.settled();
            var api = host.courses().orElseThrow();
            assertTrue(get(api.confirm(readList(api).ticket(), "合成账号")).value().orElseThrow());
            var data = screen.settled();
            quiz = data.items().stream().filter(MoocDelegation::paired).findFirst().orElseThrow();
            assertEquals(Task.Status.OPEN, task(data, quiz).status());
            assertTrue(get(api.spocExercise(quiz, url, false)));
            assertEquals(WorkspaceCourses.Exercise.MANUAL, screen.exerciseReports.poll(5, TimeUnit.SECONDS));
            assertEquals(WorkspaceCourses.Exercise.ELIGIBLE, api.exercise(quiz));
            assertTrue(get(api.spocExercise(quiz, url, false)));
            assertTrue(started.await(5, TimeUnit.SECONDS));
        }
        reader.automatic.failure = InputFailure.Reason.LOGIN_REQUIRED;
        try (var host = start(List.of(connector))) {
            var completed = task(screen.settled(), quiz);
            assertEquals(Task.Status.COMPLETED, completed.status());
            assertEquals(WorkspaceCourses.Exercise.COMPLETED, host.courses().orElseThrow().exercise(quiz));
            get(host.execute(new WorkspaceCommand.Status(completed, Task.Status.OPEN)));
        }
        try (var host = start(List.of(connector))) {
            assertEquals(Task.Status.OPEN, task(screen.settled(), quiz).status());
            assertEquals(2, calls.get());
            assertTrue(screen.exerciseReports.isEmpty());
        }
    }

    @Test void lookupThenOwnerConfirmationCompletesTaskAndKeepsJournalUnknown() throws Exception {
        var reader = new OwnerList();
        var confirmations = new AtomicInteger();
        var connector = new CourseConnectorHost.PublicMooc(sink -> reader.automatic, null, reader,
                (db, context, item, permit, active) -> {
                    if (!permit.lookup()) return new MoocDelegation.Decision(MoocDelegation.Result.MANUAL, false);
                    if (!permit.ownerConfirm())
                        return new MoocDelegation.Decision(MoocDelegation.Result.CHECK_PLATFORM, false,
                                "SPOC 有效提交 1/2", true);
                    confirmations.incrementAndGet();
                    var record = new org.quietcampus.mooc.SpocReceipt.Record(1, 2, context.clock().instant(),
                            java.math.BigDecimal.TEN, java.math.BigDecimal.TEN);
                    var queue = new MoocDelegation(db, context.clock(), (exchange, limit, guard) -> "", (k, v) -> {});
                    return queue.ownerConfirm(item, permit, record, active);
                });
        var item = new RawItem(new ItemKey(PUBLIC.source, "week-8"), 1, RawItem.Kind.QUIZ,
                "第5周单元测验", "提交", CLOCK.instant(), Optional.of(CLOCK.instant().plusSeconds(86400)), RawItem.Progress.UNKNOWN);
        var key = DelegationStore.key(item.key());
        var operation = UUID.nameUUIDFromBytes(("live.mooc.v1/operation/" + key).getBytes(StandardCharsets.UTF_8));
        var effect = UUID.nameUUIDFromBytes(("live.mooc.v1/effect/" + key).getBytes(StandardCharsets.UTF_8));
        var binding = UUID.nameUUIDFromBytes(("live.mooc.v1/mooc.quiz.submit/" + item.revision() + "/" + key)
                .getBytes(StandardCharsets.UTF_8));
        try (var db = new PrivateWorkspace(dir.resolve("private.qc"), KEY)) {
            var journal = new PrivateActionJournal(db);
            var entry = new ActionJournal.Entry(operation, effect, binding, ActionJournal.Status.PENDING);
            assertTrue(journal.reserve(entry));
            journal.transition(entry, ActionJournal.Status.UNKNOWN);
        }
        try (var host = start(List.of(connector))) {
            screen.settled();
            var api = host.courses().orElseThrow();
            assertTrue(get(api.confirm(readList(api).ticket(), "合成账号")).value().orElseThrow());
            var data = screen.settled();
            var selected = data.items().stream().filter(i -> i.key().equals(item.key())).findFirst().orElseThrow();
            assertEquals(WorkspaceCourses.Exercise.CHECK_PLATFORM, api.exercise(selected));
            assertTrue(get(api.spocExercise(selected, "https://www.icourse163.org/spoc/learn/sample-3?tid=9#/learn/testlist", true)));
            assertTrue(await(() -> api.canConfirmSpoc(selected)));
            assertTrue(get(api.confirmSpoc(selected)));
            assertTrue(await(() -> api.exercise(selected) == WorkspaceCourses.Exercise.OWNER_CONFIRMED));
            boolean completed = false;
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
            while (System.nanoTime() < until) {
                var frame = screen.frames.poll(200, TimeUnit.MILLISECONDS);
                if (frame == null) continue;
                var task = frame.tasks().stream().filter(t -> t.evidence().equals(List.of(selected.key())))
                        .findFirst().orElse(null);
                if (task != null && task.status() == Task.Status.COMPLETED) {
                    completed = true;
                    break;
                }
            }
            assertTrue(completed);
            assertFalse(get(api.spocExercise(selected,
                    "https://www.icourse163.org/spoc/learn/sample-3?tid=9#/learn/testlist", false)));
            assertEquals(1, confirmations.get());
        }
        try (var db = PrivateWorkspace.openExisting(dir.resolve("private.qc"), KEY)) {
            assertTrue(ExerciseClosure.find(db, item).isPresent());
            assertEquals(ActionJournal.Status.UNKNOWN,
                    new PrivateActionJournal(db).find(operation).orElseThrow().status());
        }
    }

    @Test void ownerImportOneWindowAndEncryptedReplaySurviveFailedAutomaticLogin() throws Exception {
        var reader = new OwnerList();
        var connector = reader.connector();
        List<RawItem> saved;
        try (var host = start(List.of(connector))) {
            screen.settled();
            var courses = host.courses().orElseThrow();
            var candidate = readList(courses);
            assertTrue(reader.cursor.isEmpty());
            assertEquals(new WorkspaceCourses.Summary(6, 6, 0, 12, 12, false), candidate.summary().orElseThrow());
            assertEquals(WorkspaceCourses.State.AVAILABLE, courses.options().getFirst().state());
            assertTrue(get(courses.confirm(candidate.ticket(), "合成账号")).value().orElseThrow());
            var first = screen.settled();
            assertEquals(12, first.items().size());
            assertEquals(12, first.tasks().size());
            assertEquals(MISMATCH, get(courses.confirm(candidate.ticket(), "合成账号")).problem().orElseThrow());
            var again = readList(courses);
            assertTrue(again.summary().orElseThrow().refresh());
            assertEquals(reader.title, reader.selection.courseHint());
            assertEquals(Optional.of(reader.term), reader.selection.groupHint());
            assertEquals(Optional.of(reader.name), reader.selection.expectedAccount());
            assertEquals(Optional.of("saved-1"), reader.cursor);
            assertTrue(get(courses.confirm(again.ticket(), "合成账号")).value().orElseThrow());
            var repeat = screen.settled();
            assertEquals(first.items(), repeat.items());
            assertEquals(first.tasks(), repeat.tasks());
            reader.revision++;
            assertTrue(get(courses.confirm(readList(courses).ticket(), "合成账号")).value().orElseThrow());
            var changed = screen.settled();
            saved = changed.items();
            assertEquals(12, saved.size());
            assertEquals(12, changed.tasks().size());
            assertEquals(1, saved.stream().filter(row -> row.revision() == 2).count());
            assertNotEquals(repeat.tasks(), changed.tasks());
            assertNull(reader.automatic.opened);
        }
        reader.automatic.failure = InputFailure.Reason.LOGIN_REQUIRED;
        try (var host = start(List.of(connector))) {
            var frame = screen.settled();
            assertEquals(saved, frame.items());
            var state = frame.states().get(PUBLIC.source);
            assertEquals(SourceState.Status.LOGIN_REQUIRED, state.status());
            assertEquals(Optional.of("saved-2"), state.cursor());
            assertEquals(Optional.of(CLOCK.instant()), state.lastSuccess());
            assertEquals(3, reader.reads.get());
        }
    }

    @Test void ownerImportCancelledUnconfirmedOrWrongAccountLeavesStoreUntouched() throws Exception {
        var reader = new OwnerList();
        try (var host = start(List.of(reader.connector()))) {
            screen.settled();
            var courses = host.courses().orElseThrow();
            assertEquals(CANCELLED, get(courses.readWithOwner(UUID.randomUUID(), step -> !step.equals("LIST_READY")))
                    .problem().orElseThrow());
            var ticket = readList(courses).ticket();
            courses.cancel(ticket);
            assertEquals(MISMATCH, get(courses.confirm(ticket, "合成账号")).problem().orElseThrow());
            assertEquals(MISMATCH, get(courses.confirm(readList(courses).ticket(), "其他")).problem().orElseThrow());
            reader.partial = true;
            assertEquals(MISMATCH, get(courses.readWithOwner(UUID.randomUUID(), step -> true)).problem().orElseThrow());
            reader.partial = false;
            readList(courses);
        }
        try (var db = new PrivateWorkspace(dir.resolve("private.qc"), KEY)) {
            assertTrue(db.metadata(PUBLIC.metadata()).isEmpty());
            assertEquals(SourceState.initial(), db.inbox().state(PUBLIC.source));
            assertTrue(db.inbox().items(PUBLIC.source).isEmpty());
        }
    }

    @Test void ownerImportRefreshRejectsDifferentIdentityTermShortListPauseAndConflict() throws Exception {
        var reader = new OwnerList();
        try (var host = start(List.of(reader.connector()))) {
            screen.settled();
            var courses = host.courses().orElseThrow();
            assertTrue(get(courses.confirm(readList(courses).ticket(), "合成账号")).value().orElseThrow());
            var saved = screen.settled();
            String term = reader.term, owner = reader.name;
            reader.term += "2";
            assertEquals(MISMATCH, get(courses.readWithOwner(UUID.randomUUID(), s -> true)).problem().orElseThrow());
            reader.term = term;
            reader.name = "合成账号 · " + "ab".repeat(16);
            assertEquals(MISMATCH, get(courses.readWithOwner(UUID.randomUUID(), s -> true)).problem().orElseThrow());
            reader.name = owner;
            reader.count = 10;
            assertEquals(MISMATCH, get(courses.readWithOwner(UUID.randomUUID(), s -> true)).problem().orElseThrow());
            reader.count = 12;
            reader.conflict = true;
            assertEquals(IMPORT_FAILED, get(courses.confirm(readList(courses).ticket(), "合成账号")).problem().orElseThrow());
            reader.conflict = false;
            assertTrue(get(courses.confirm(readList(courses).ticket(), "合成账号")).value().orElseThrow());
            var stale = readList(courses);
            var paused = get(host.setPaused(PUBLIC.source, true));
            assertEquals(saved.items(), paused.items());
            assertEquals(MISMATCH, get(courses.confirm(stale.ticket(), "合成账号")).problem().orElseThrow());
            assertEquals(BUSY_OR_PAUSED, get(courses.readWithOwner(UUID.randomUUID(), s -> true)).problem().orElseThrow());
            assertNull(reader.automatic.opened);
        }
    }

    @Test void ownerImportKeepsReviewDeadlineSeparateFromPersonalSubmission() throws Exception {
        var reader = new OwnerList();
        try (var host = start(List.of(reader.connector()))) {
            screen.settled();
            var courses = host.courses().orElseThrow();
            assertTrue(get(courses.confirm(readList(courses).ticket(), "合成账号")).value().orElseThrow());
            var before = screen.settled();
            assertEquals(10, before.items().stream().filter(row -> row.title().contains("单元")).count());
            reader.revision++;
            reader.updateStatus = true;
            var next = readList(courses);
            assertEquals(new WorkspaceCourses.Summary(6, 6, 1, 13, 12, true), next.summary().orElseThrow());
            assertTrue(get(courses.confirm(next.ticket(), "合成账号")).value().orElseThrow());
            var after = screen.settled();
            assertEquals(13, after.items().size());
            assertEquals(13, after.tasks().size());
            assertEquals(2, after.items().stream().filter(row -> row.revision() == 2).count());
            assertEquals(1, after.items().stream().filter(row -> row.progress() == RawItem.Progress.DONE).count());
            assertEquals(RawItem.Progress.UNKNOWN, after.items().stream().filter(row -> row.body().equals("互评"))
                    .findFirst().orElseThrow().progress());
        }
    }

    @Test void ownerImportExpiresAtTwoMinutesAndRejectsConcurrentAdvance() throws Exception {
        var reader = new OwnerList();
        var time = new PersonalHostTest.TestClock();
        Files.createDirectories(dir.resolve("MOOC-P0/Chrome"));
        try (var db = new PrivateWorkspace(dir.resolve("private.qc"), KEY);
             var host = new CourseConnectorHost(db, time, dir, List.of(reader.connector()), false)) {
            var hint = new CourseConnectorHost.DirectoryHint();
            var stale = host.readWithOwner(UUID.randomUUID(), hint, s -> true);
            assertTrue(db.metadata(PUBLIC.metadata()).isEmpty());
            assertTrue(db.inbox().items(PUBLIC.source).isEmpty());
            time.advance(120);
            assertThrows(InputFailure.class, () -> host.confirm(stale.ticket(), "合成账号"));
            assertTrue(db.metadata(PUBLIC.metadata()).isEmpty());
            var fresh = host.readWithOwner(UUID.randomUUID(), hint, s -> true);
            var approved = host.confirm(fresh.ticket(), "合成账号");
            assertTrue(approved.list().orElseThrow().save(db.inbox(), time));
            var prior = host.readWithOwner(UUID.randomUUID(), hint, s -> true);
            var old = db.inbox().state(PUBLIC.source);
            var advanced = new SourceState(old.generation() + 1, Optional.of("later"),
                    SourceState.Status.CURRENT, old.lastSuccess());
            db.inbox().commit(PUBLIC.source, advanced, List.of());
            assertThrows(InputFailure.class, () -> host.confirm(prior.ticket(), "合成账号"));
            assertEquals(advanced, db.inbox().state(PUBLIC.source));
        }
    }

    @Test void ownerImportInterruptsTheReaderAndReservesOnlyThePublicSource() throws Exception {
        var reader = new OwnerList();
        try (var host = start(List.of(reader.connector()))) {
            screen.settled();
            var courses = host.courses().orElseThrow();
            assertTrue(get(courses.confirm(readList(courses).ticket(), "合成账号")).value().orElseThrow());
            screen.settled();
            var ticket = UUID.randomUUID();
            var waiting = new CountDownLatch(1);
            var released = new CountDownLatch(1);
            var call = courses.readWithOwner(ticket, step -> {
                waiting.countDown();
                try {
                    new CountDownLatch(1).await(8, TimeUnit.SECONDS);
                } catch (InterruptedException stop) {
                    Thread.currentThread().interrupt();
                } finally {
                    released.countDown();
                }
                return false;
            });
            assertTrue(waiting.await(3, TimeUnit.SECONDS));
            assertEquals(UNAVAILABLE, get(courses.readWithOwner(UUID.randomUUID(), s -> true)).problem().orElseThrow());
            assertEquals(12, refresh(host).items().size());
            assertNull(reader.automatic.opened);
            get(host.setPaused(PUBLIC.source, true));
            assertEquals(CANCELLED, get(call).problem().orElseThrow());
            assertTrue(released.await(2, TimeUnit.SECONDS));
            assertEquals(MISMATCH, get(courses.confirm(ticket, "合成账号")).problem().orElseThrow());
        }
    }

    static SyntheticCourses weeklyCourse(Instant deadline) {
        return new SyntheticCourses("mooc") {
            @Override public Session open(Context context) {
                return new SampleSession(context) {
                    @Override public Page pull(SourceKey key, Optional<String> cursor) throws InputFailure {
                        if (failure != null) throw new InputFailure(failure);
                        return new Page(List.of(
                                new RawItem(new ItemKey(key, "w1-quiz"), 1, RawItem.Kind.QUIZ,
                                        "第一周单元测验", "", CLOCK.instant(), Optional.of(deadline), RawItem.Progress.UNKNOWN),
                                new RawItem(new ItemKey(key, "w1-work"), 1, RawItem.Kind.ASSIGNMENT,
                                        "第一周作业", "", CLOCK.instant(), Optional.of(deadline), RawItem.Progress.OPEN)),
                                Optional.of("week-1"), false);
                    }
                };
            }
        };
    }

    @Test void weeklyAssessmentsKeepSeparateIdentitiesAndUnknownProgressAfterRestart() throws Exception {
        var deadline = CLOCK.instant().plusSeconds(7200);
        var weekly = weeklyCourse(deadline);
        List<RawItem> first;
        try (var host = start(List.of(weekly))) {
            screen.settled();
            assertTrue(host.delegation().isEmpty());
            var snapshot = bind(host, PUBLIC);
            first = snapshot.items();
            assertEquals(2, first.size());
            assertTrue(first.stream().allMatch(i -> i.key().source().equals(PUBLIC.source)
                    && i.dueAt().equals(Optional.of(deadline))));
            assertEquals(1, first.stream().filter(i -> i.progress() == RawItem.Progress.UNKNOWN).count());
            assertEquals(first, refresh(host).items());
        }
        weekly.failure = InputFailure.Reason.LOGIN_REQUIRED;
        try (var host = start(List.of(weekly))) {
            var snapshot = screen.settled();
            assertEquals(SourceState.Status.LOGIN_REQUIRED, snapshot.states().get(PUBLIC.source).status());
            assertEquals(first, snapshot.items());
        }
    }

    @Test void independentEntriesAndPausedScopeSurviveReplayAndRestart() throws Exception {
        List<Task> before;
        try (var host = start(factories)) {
            screen.settled();
            bind(host, PUBLIC);
            var both = bind(host, CLASS);
            assertEquals(2, mooc.opened.bindings().size());
            var left = item(both, PUBLIC.source);
            var right = item(both, CLASS.source);
            assertEquals(RawItem.Progress.OPEN, left.progress());
            assertEquals(RawItem.Progress.DONE, right.progress());
            assertTrue(both.flags().values().stream().noneMatch(f -> f.privateChat() || f.mentioned()));
            assertTrue(both.tasks().stream().allMatch(t -> t.evidence().size() == 1));
            assertTrue(both.tasks().stream().anyMatch(t -> t.title().contains("课程作业")));
            assertEquals(both.tasks(), refresh(host).tasks());
            get(host.setPaused(CLASS.source, true));
            screen.settled();
            mooc.revision = 2;
            var changed = refresh(host);
            assertEquals(1, item(changed, CLASS.source).revision());
            assertEquals(2, item(changed, PUBLIC.source).revision());
            assertNotEquals(task(both, left).dueAt(), task(changed, left).dueAt());
            before = changed.tasks();
        }
        assertTrue(mooc.closed.get() >= 2);
        try (var host = start(factories)) {
            var frame = screen.settled();
            assertEquals(before, frame.tasks());
            assertTrue(frame.activity().get(CLASS.source).paused());
            assertFalse(frame.activity().get(PUBLIC.source).paused());
            get(host.setPaused(CLASS.source, false));
            assertEquals(2, item(screen.settled(), CLASS.source).revision());
        }
    }

    @Test void lastGoodStateSurvivesExpiredCursorWrongScopeLoginAndNetworkFailure() throws Exception {
        try (var host = start(factories)) {
            screen.settled();
            bind(host, LESSON);
            var good = bind(host, PUBLIC);
            var last = good.states().get(PUBLIC.source);
            assertTrue(last.cursor().isPresent());
            for (var reason : InputFailure.Reason.values()) {
                mooc.failure = reason;
                var result = refresh(host);
                var state = result.states().get(PUBLIC.source);
                assertEquals(reason.name(), state.status().name());
                assertEquals(last.cursor(), state.cursor());
                assertEquals(last.lastSuccess(), state.lastSuccess());
                assertEquals(good.items(), result.items());
                assertEquals(good.tasks(), result.tasks());
                assertEquals(SourceState.Status.CURRENT, result.states().get(LESSON.source).status());
            }
            mooc.failure = null;
            mooc.reversed = true;
            assertEquals(SourceState.Status.INVALID_DATA, refresh(host).states().get(PUBLIC.source).status());
            mooc.reversed = false;
            mooc.empty = true;
            var empty = refresh(host);
            assertEquals(SourceState.Status.CURRENT, empty.states().get(PUBLIC.source).status());
            assertEquals(good.items(), empty.items());
            mooc.empty = false;
            mooc.revision = 3;
            var current = refresh(host);
            mooc.revision = 2;
            assertEquals(current.items(), refresh(host).items());
        }
    }

    @Test void classroomNoticeHasOneAcknowledgementAndNeverCreatesAnAttendanceOrQuizTask() throws Exception {
        lesson.notices = true;
        try (var host = start(factories)) {
            screen.settled();
            var data = bind(host, LESSON);
            assertEquals(2, data.items().size());
            assertTrue(data.tasks().isEmpty());
            String receipt = screen.alerts.poll(4, TimeUnit.SECONDS);
            assertNotNull(receipt);
            get(host.execute(new WorkspaceCommand.Reminder(receipt, Optional.empty())));
            lesson.revision++;
            assertTrue(refresh(host).tasks().isEmpty());
            assertTrue(screen.alerts.isEmpty());
        }
        try (var host = start(factories)) {
            screen.settled();
            assertTrue(refresh(host).tasks().isEmpty());
            assertTrue(screen.alerts.isEmpty());
        }
    }

    @Test void passiveReadHasOneDurableReservationAcrossBothEntrancesWithNoDraftOrModel() throws Exception {
        try (var host = start(factories)) {
            screen.settled();
            var frame = bind(host, PUBLIC);
            var item = item(frame, PUBLIC.source);
            var task = task(frame, item);
            var api = host.courses().orElseThrow();
            var bad = new RawItem(item.key(), 18, item.kind(), item.title(), item.body(), item.observedAt(),
                    item.dueAt(), item.progress());
            assertTrue(get(api.preview(task, bad, UUID.randomUUID())).value().isEmpty());
            assertEquals(0, mooc.reads.get());
            var review = get(api.preview(task, item, UUID.randomUUID()));
            assertTrue(review.value().orElseThrow().contains("只在内存中的合成问题"));
            assertFalse(review.toString().contains("合成问题"));
            assertTrue(host.study().isEmpty());
            assertEquals(NO_PREVIEW, get(api.preview(task, item, UUID.randomUUID())).problem().orElseThrow());
        }
        try (var host = start(factories)) {
            var frame = screen.settled();
            var item = item(frame, PUBLIC.source);
            var api = host.courses().orElseThrow();
            assertEquals(NO_PREVIEW, get(api.preview(task(frame, item), item, UUID.randomUUID())).problem().orElseThrow());
            assertEquals(1, mooc.reads.get());
            assertTrue(frame.items().stream().noneMatch(i -> i.body().contains("合成问题")));
        }
        try (var db = new PrivateWorkspace(dir.resolve("private.qc"), KEY)) {
            assertEquals("used", db.metadata("teaching.review.v1.mooc").orElseThrow());
            assertFalse(db.processorState().orElseThrow().contains("合成问题"));
        }
    }

    @Test void pauseInterruptsInFlightReviewAndRejectsLateReply() throws Exception {
        mooc.blockRead = new CountDownLatch(1);
        try (var host = start(factories)) {
            screen.settled();
            var frame = bind(host, PUBLIC);
            var row = item(frame, PUBLIC.source);
            var call = host.courses().orElseThrow().preview(task(frame, row), row, UUID.randomUUID());
            assertTrue(mooc.entered.await(4, TimeUnit.SECONDS));
            get(host.setPaused(PUBLIC.source, true));
            assertEquals(CANCELLED, get(call).problem().orElseThrow());
            mooc.blockRead.countDown();
            assertTrue(screen.settled().activity().get(PUBLIC.source).paused());
        }
    }

    @Test void malformedOrMissingProfileAndUntrustedOriginNeverOpenAUsableReader() throws Exception {
        try (var db = new PrivateWorkspace(dir.resolve("broken.qc"), KEY)) {
            db.putMetadata(LESSON.metadata(), "bad");
            var demo = new SyntheticCourses("mooc") {
                @Override public Session open(Context context) {
                    return new SampleSession(context) {
                        @Override public Origin origin() { return Origin.DEMO; }
                    };
                }
            };
            assertThrows(IllegalArgumentException.class, () -> new CourseConnectorHost(db, CLOCK, dir, List.of(mooc, mooc)));
            try (var host = new CourseConnectorHost(db, CLOCK, dir, List.of(demo, lesson))) {
                assertEquals(WorkspaceCourses.State.INVALID_BINDING, host.options().getLast().state());
                assertEquals(InputFailure.Reason.LOGIN_REQUIRED, assertThrows(InputFailure.class,
                        () -> host.find("mooc", UUID.randomUUID())).reason());
                Files.createDirectories(dir.resolve("MOOC-P0/Chrome"));
                var chosen = host.find("mooc", UUID.randomUUID());
                host.confirm(chosen.ticket(), demo.account);
                var port = host.inputs().stream().filter(p -> p.id().equals("mooc")).findFirst().orElseThrow();
                assertEquals(InputFailure.Reason.INVALID_DATA, assertThrows(InputFailure.class,
                        () -> port.pull(PUBLIC.source, Optional.empty())).reason());
                assertEquals(1, demo.closed.get());
            }
        }
    }

    @Test void classroomRequiresTheExactCourseRatherThanAPrefix() throws Exception {
        var other = new SyntheticCourses("yuketang") {
            @Override public Match match(Selection query) {
                return new Match(account, query.courseHint() + "补修", query.groupHint().orElseThrow());
            }
        };
        try (var host = start(List.of(other))) {
            screen.settled();
            var api = host.courses().orElseThrow();
            assertEquals(MISMATCH, get(api.find("classroom", UUID.randomUUID())).problem().orElseThrow());
            assertNull(other.opened);
        }
    }

    @Test void syntheticFlashChecksRequestAndCompletenessBeforeOfflineControlReadback() throws Exception {
        Files.writeString(dir.resolve("reviews-v1.json"), "{\"version\":1,\"count\":0,\"microYuan\":0,\"uncertain\":0}");
        var counter = new AtomicInteger();
        var service = new DeepSeekStudy(dir, (path, payload) -> () -> {
            var json = JsonParser.parseString(new String(payload, StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals("deepseek-flash", json.get("model").getAsString());
            var md = json.getAsJsonArray("messages").get(1).getAsJsonObject().get("content").getAsString();
            var id = md.lines().findFirst().orElseThrow().substring("requestId: ".length());
            var n = counter.incrementAndGet();
            var answers = n == 1 ? "[]" : """
                    [{"question":"Q3","review":true},{"question":"Q1","choices":["B"]},
                    {"question":"Q2","choices":["C","A"]}]
                    """;
            var response = "{\"version\":1,\"requestId\":\"" + (n == 2 ? UUID.randomUUID() : id)
                    + "\",\"answers\":" + answers + "}";
            return StudyModelSamples.envelope(response).getBytes(StandardCharsets.UTF_8);
        });
        var db = new PrivateWorkspace(dir.resolve("demo.qc"), KEY);
        var sync = WorkspaceApplication.practice(db, CLOCK, CLOCK.instant().minusSeconds(90));
        try (var host = new PersonalHost(db, dir.resolve("demo.db"), WorkspaceApplication.samples(), CLOCK,
                sync, app -> () -> {}, service)) {
            get(host.attach(screen));
            screen.settled();
            var study = host.study().orElseThrow();
            for (var source : List.of(MoocPractice.COURSE.source(), YuketangPractice.SOURCE)) {
                get(study.enablePlatformExample(source.pluginId()));
                var data = screen.settled();
                var row = data.items().stream().filter(i -> i.key().source().equals(source)
                        && i.kind() == RawItem.Kind.QUIZ).findFirst().orElseThrow();
                var access = study.courseQuiz(task(data, row), row).orElseThrow();
                var review = get(access.read());
                if (counter.get() == 0) {
                    for (int i = 0; i < 2; i++) {
                        var rejected = service.quiz(review, access);
                        assertThrows(StudyAssistant.Failure.class, rejected::run);
                    }
                }
                var results = service.quiz(review, access).run().draft();
                assertEquals(List.of("B", "AC", ""), results);
                assertEquals(new WorkspaceStudy.Readback(2, 1, false), get(access.rehearse(
                        review.fingerprint(), review.questions(), results, false)));
            }
            assertEquals(4, counter.get());
        }
    }
}
