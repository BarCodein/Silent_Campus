package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizRehearsal;
import org.quietcampus.core.MessageDecision;
import org.quietcampus.core.QuizExchange;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncScheduler;
import org.quietcampus.desktop.WorkspaceCommand;
import org.quietcampus.desktop.WorkspaceSnapshot;
import org.quietcampus.desktop.WorkspaceStudy;
import org.quietcampus.dingtalk.HistoryReader;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;
import org.quietcampus.mooc.MoocPractice;
import org.quietcampus.yuketang.YuketangPractice;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.spec.SecretKeySpec;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class CourseWorkspaceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T01:30:00Z"), ZoneId.of("Asia/Shanghai"));
    private static final Instant BASE = CLOCK.instant().minusSeconds(60);
    private static final SourceKey ONE = new SourceKey("course.sample", "a", "same");
    private static final SourceKey TWO = new SourceKey("course.sample", "b", "same");
    @TempDir Path dir;

    private static final class Recording implements PersonalHost.Screen {
        private final LinkedBlockingQueue<WorkspaceSnapshot> frames = new LinkedBlockingQueue<>();
        private final AtomicInteger notices = new AtomicInteger();
        private final LinkedBlockingQueue<String> lessonAlerts = new LinkedBlockingQueue<>();
        @Override public void publish(WorkspaceSnapshot snapshot) { frames.add(snapshot); }
        @Override public void message(String eventId, ItemKey item) {
            notices.incrementAndGet();
            if (item.source().equals(YuketangPractice.SOURCE)) lessonAlerts.add(eventId);
        }
        @Override public void task(String eventId, UUID task) { notices.incrementAndGet(); }

        WorkspaceSnapshot settled() throws Exception {
            for (int i = 0; i < 32; i++) {
                var frame = frames.poll(5, TimeUnit.SECONDS);
                assertNotNull(frame, "No workspace update");
                if (frame.activity().values().stream().noneMatch(s -> s.syncing())) return frame;
            }
            throw new AssertionError("Refresh did not finish");
        }
    }

    private enum Mode { OK, LOGIN, BAD_PAGE, TIMEOUT, REVISED }

    private static final class Adapter implements PullInput, QuizDiscovery {
        volatile Mode mode = Mode.OK;
        volatile Function<UUID, String> example;
        volatile Origin origin = Origin.DEMO;
        volatile boolean noPreview;
        volatile InputFailure.Reason previewFailure;
        volatile boolean reversed;
        volatile String batch = "preview-a";
        volatile CountDownLatch hold;
        final CountDownLatch entered = new CountDownLatch(1);
        final AtomicInteger calls = new AtomicInteger();
        final AtomicInteger secondReads = new AtomicInteger();
        final AtomicInteger rehearsals = new AtomicInteger();
        volatile QuizDraft last;

        public String id() { return ONE.pluginId(); }
        public int apiMajor() { return API_MAJOR; }
        public Origin origin() { return origin; }

        public Page pull(SourceKey source, Optional<String> cursor) throws InputFailure, InterruptedException {
            if (source.equals(TWO)) secondReads.incrementAndGet();
            if (source.equals(ONE)) {
                if (mode == Mode.LOGIN) throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
                if (mode == Mode.TIMEOUT) Thread.sleep(8000);
                if (mode == Mode.BAD_PAGE) source = TWO;
            }
            long revision = mode == Mode.REVISED && source.equals(ONE) ? 3 : 2;
            var raw = new RawItem(new ItemKey(source, "quiz-7"), revision, RawItem.Kind.QUIZ, "数学小测",
                    "仅用于本地练习", BASE, Optional.of(BASE.plusSeconds(86400)), RawItem.Progress.OPEN);
            return new Page(List.of(raw), Optional.of("cursor." + source.account()), false);
        }

        public Optional<Target> locate(RawItem selected) {
            calls.incrementAndGet();
            return noPreview ? Optional.empty() : Optional.of(new Target(selected.key(), selected.revision(), batch));
        }

        public Sheet read(Target target) throws InterruptedException, InputFailure {
            entered.countDown();
            if (previewFailure != null) throw new InputFailure(previewFailure);
            var latch = hold;
            if (latch != null && !latch.await(5, TimeUnit.SECONDS)) throw new AssertionError("Stuck preview");
            var a = new Choice("c8", "四");
            var b = new Choice("c1", "五");
            return new Sheet(target, List.of(new Question("q9", Kind.SINGLE, "二加三等于多少？",
                    reversed ? List.of(b, a) : List.of(a, b))));
        }

        CourseSources sources() {
            return new CourseSources(new CourseSources.Provider(this, Map.of(ONE, "班一", TWO, "班二"),
                    Optional.of(draft -> {
                        last = draft;
                        rehearsals.incrementAndGet();
                        return new QuizDraft(draft.requestId(), draft.source(), List.of(new QuizDraft.Review("q9")));
                    }), Optional.ofNullable(example)));
        }
    }

    private PrivateWorkspace openDb() {
        return new PrivateWorkspace(dir.resolve("sealed.qc"), new SecretKeySpec(new byte[32], "AES"));
    }

    private PersonalHost start(Recording recording, Adapter adapter) throws Exception {
        var db = openDb();
        var samples = WorkspaceApplication.samples();
        var limits = new SyncScheduler.Limits(2, Duration.ofMillis(800), 0,
                Duration.ofMillis(5), Duration.ofMillis(10));
        var sync = adapter == null ? WorkspaceApplication.practice(db, CLOCK, BASE)
                : PersonalSync.practice(query -> new HistoryReader.Batch(query.source(), List.of(),
                        HistoryReader.Coverage.COMPLETE, Optional.empty()), samples.keySet(), db, CLOCK,
                        adapter.sources(), limits);
        var host = new PersonalHost(db, dir.resolve("local.db"), samples, CLOCK, sync, onApp -> {
            throw new AssertionError("Unexpected capture");
        }, null);
        await(host.attach(recording));
        return host;
    }

    private static <T> T await(CompletionStage<T> value) throws Exception {
        return value.toCompletableFuture().get(6, TimeUnit.SECONDS);
    }

    private static WorkspaceSnapshot enable(PersonalHost host, Recording recording) throws Exception {
        recording.settled();
        var study = host.study().orElseThrow();
        assertTrue(study.offersCourses());
        assertTrue(await(study.enableCourses()));
        assertFalse(study.offersCourses());
        return recording.settled();
    }

    private static RawItem item(WorkspaceSnapshot snapshot, SourceKey source) {
        return snapshot.items().stream().filter(i -> i.key().source().equals(source)).findFirst().orElseThrow();
    }

    private static Task task(WorkspaceSnapshot snapshot, SourceKey source) {
        return snapshot.tasks().stream().filter(t -> t.evidence().contains(item(snapshot, source).key()))
                .findFirst().orElseThrow();
    }

    private static WorkspaceStudy.CourseQuiz quiz(PersonalHost host, WorkspaceSnapshot snapshot, SourceKey source) {
        return host.study().orElseThrow().courseQuiz(task(snapshot, source), item(snapshot, source)).orElseThrow();
    }

    private static RawItem assessment(WorkspaceSnapshot data, SourceKey source) {
        return data.items().stream().filter(row -> row.key().source().equals(source)
                && row.kind() == RawItem.Kind.QUIZ).findFirst().orElseThrow();
    }

    private static Task linked(WorkspaceSnapshot data, RawItem row) {
        return data.tasks().stream().filter(task -> task.evidence().equals(List.of(row.key())))
                .findFirst().orElseThrow();
    }

    private static WorkspaceStudy.CourseQuiz openQuiz(PersonalHost host, WorkspaceSnapshot data, SourceKey source) {
        var raw = assessment(data, source);
        return host.study().orElseThrow().courseQuiz(linked(data, raw), raw).orElseThrow();
    }

    private static UUID saveAndCheck(PersonalHost host, WorkspaceSnapshot data, SourceKey source) throws Exception {
        var study = host.study().orElseThrow();
        var raw = assessment(data, source);
        var task = linked(data, raw);
        var preview = openQuiz(host, data, source);
        var first = await(preview.read());
        var answers = List.of("B", "AC", "");
        assertEquals(new WorkspaceStudy.Readback(2, 1, true),
                await(preview.rehearse(first.fingerprint(), first.questions(), List.of("", "", ""), true)));
        assertEquals(new WorkspaceStudy.Readback(2, 1, false),
                await(preview.rehearse(first.fingerprint(), first.questions(), answers, false)));
        var draft = new WorkspaceStudy.Draft("本机练习", "", WorkspaceStudy.Paper.PLAIN, false,
                org.quietcampus.core.StudyQuiz.format(first.questions()), answers, "", List.of(),
                Optional.of(first.fingerprint()));
        await(study.save(Optional.of(task.id()), 0, draft));
        return task.id();
    }

    @Test void installedMoocHasIndependentStatesDraftsAndOptInAcrossRestarts() throws Exception {
        var main = MoocPractice.COURSE.source();
        var branch = MoocPractice.CLASS.source();
        var record = new Recording();
        UUID slot;
        try (var host = start(record, null)) {
            var original = record.settled();
            var study = host.study().orElseThrow();
            assertTrue(study.platformExamples().containsKey("mooc"));
            assertThrows(ExecutionException.class, () -> await(study.enablePlatformExample("not-installed")));
            assertEquals(2, original.states().size());
            await(study.enablePlatformExample("mooc"));
            var data = record.settled();
            assertFalse(study.platformExamples().containsKey("mooc"));
            assertTrue(study.offersCourses());
            assertEquals(4, data.states().size());
            assertEquals(13, data.items().size());
            assertNotEquals(data.states().get(main).cursor(), data.states().get(branch).cursor());
            for (var source : List.of(main, branch)) {
                assertEquals(SourceState.Status.CURRENT, data.states().get(source).status());
                var assignment = data.items().stream().filter(i -> i.key().source().equals(source)
                        && i.key().localId().endsWith("report-2.SUBMISSION")).findFirst().orElseThrow();
                assertEquals(source.equals(main) ? RawItem.Progress.DONE : RawItem.Progress.OPEN, assignment.progress());
                assertEquals(RawItem.Progress.UNKNOWN, assessment(data, source).progress());
            }
            slot = saveAndCheck(host, data, main);
            var id = linked(data, assessment(data, branch)).id();
            assertNotEquals(slot, id);
            assertTrue(await(study.load(Optional.of(id))).draft().isEmpty());
            await(host.setPaused(branch, true));
            assertTrue(record.settled().activity().get(branch).paused());
        }
        try (var host = start(record, null)) {
            var data = record.settled();
            assertEquals(13, data.items().size());
            assertTrue(data.activity().get(branch).paused());
            var draft = await(host.study().orElseThrow().load(Optional.of(slot))).draft().orElseThrow();
            assertEquals(draft.quizFingerprint().orElseThrow(), await(openQuiz(host, data, main).read()).fingerprint());
            assertThrows(ExecutionException.class, () -> await(openQuiz(host, data, branch).read()));
            await(host.setPaused(branch, false));
            var current = record.settled();
            assertThrows(ExecutionException.class, () -> await(openQuiz(host, current, branch).rehearse(
                    draft.quizFingerprint().orElseThrow(), await(openQuiz(host, current, main).read()).questions(),
                    draft.answers(), false)));
            assertEquals(13, current.items().size());
        }
    }

    @Test void activationPreservesMessagesAndLessonIsNeverAnAssignment() throws Exception {
        var record = new Recording();
        try (var host = start(record, null)) {
            var plain = record.settled();
            assertEquals(2, plain.states().size());
            assertEquals(5, plain.items().size());
            var study = host.study().orElseThrow();
            assertTrue(await(study.enableCourses()));
            var full = record.settled();
            assertEquals(4, full.states().size());
            assertEquals(7, full.items().size());
            assertEquals(3, full.tasks().size());
            var lesson = item(full, PracticeCourses.LESSON);
            assertEquals(RawItem.Kind.LESSON, lesson.kind());
            assertEquals(MessageDecision.Delivery.BRIEFING, full.flags().get(lesson.key()).delivery());
            assertFalse(full.tasks().stream().anyMatch(t -> t.evidence().contains(lesson.key())));
            assertEquals(List.of(item(full, PracticeCourses.COURSE).key()), task(full, PracticeCourses.COURSE).evidence());
            assertFalse(full.activity().get(PracticeCourses.COURSE).canLabelContact());
            assertTrue(await(study.enableCourses()));
            int reminders = record.notices.get();
            await(host.execute(new WorkspaceCommand.Refresh()));
            var repeated = record.settled();
            assertEquals(full.tasks(), repeated.tasks());
            assertEquals(reminders, record.notices.get());
            assertEquals(7, repeated.items().size());
        }
    }

    @Test void passiveHomeworkAcceptsWrittenDraftsButAnActiveSubmissionIsNotOpened() throws Exception {
        var record = new Recording();
        try (var host = start(record, null)) {
            record.settled();
            var study = host.study().orElseThrow();
            await(study.enablePlatformExample("mooc"));
            var data = record.settled();
            var items = data.items().stream().filter(i -> i.key().source().equals(MoocPractice.CLASS.source())
                    && i.kind() == RawItem.Kind.ASSIGNMENT).toList();
            var written = items.stream().filter(i -> i.title().equals("等差数列作业")).findFirst().orElseThrow();
            var preview = study.courseQuiz(linked(data, written), written).orElseThrow();
            var fresh = await(preview.read());
            assertFalse(preview.hasExample());
            assertEquals(new WorkspaceStudy.Readback(2, 0, false), await(preview.rehearse(fresh.fingerprint(),
                    fresh.questions(), List.of("14", "第十项为 2 + 9 × 3。\n结果是 29。"), false)));
            var restricted = items.stream().filter(i -> i.title().equals("数列观察报告")).findFirst().orElseThrow();
            var unsafe = study.courseQuiz(linked(data, restricted), restricted).orElseThrow();
            var failed = assertThrows(ExecutionException.class, () -> await(unsafe.read()));
            assertEquals(WorkspaceStudy.NoPreview.Reason.NO_ENTRY,
                    assertInstanceOf(WorkspaceStudy.NoPreview.class, failed.getCause()).reason());
        }
    }

    @Test void classroomRebuildsItsDirectoryAndDoesNotResendAcknowledgedEvents() throws Exception {
        var record = new Recording();
        var source = YuketangPractice.SOURCE;
        UUID slot;
        try (var host = start(record, null)) {
            record.settled();
            var study = host.study().orElseThrow();
            assertTrue(await(study.enablePlatformExample("yuketang")));
            var data = record.settled();
            assertEquals(SourceState.Status.CURRENT, data.states().get(source).status());
            assertEquals(3, data.states().size());
            var observations = data.items().stream().filter(i -> i.key().source().equals(source)).toList();
            assertEquals(4, observations.size());
            assertEquals(1, observations.stream().filter(i -> i.kind() == RawItem.Kind.LESSON).count());
            assertEquals(2, observations.stream().filter(i -> i.kind() == RawItem.Kind.ANNOUNCEMENT).count());
            assertTrue(observations.stream().allMatch(i -> i.progress() == RawItem.Progress.UNKNOWN));
            assertEquals(3, data.tasks().size());
            var alert = record.lessonAlerts.poll(3, TimeUnit.SECONDS);
            assertNotNull(alert);
            await(host.execute(new WorkspaceCommand.Reminder(alert, Optional.empty())));
            record.settled();
            slot = saveAndCheck(host, data, source);
            await(host.execute(new WorkspaceCommand.Refresh()));
            var repeated = record.settled();
            assertEquals(data.tasks(), repeated.tasks());
            assertEquals(data.items(), repeated.items());
            assertTrue(record.lessonAlerts.isEmpty());
        }
        try (var host = start(record, null)) {
            var data = record.settled();
            assertEquals(9, data.items().size());
            var study = host.study().orElseThrow();
            var draft = await(study.load(Optional.of(slot))).draft().orElseThrow();
            assertEquals(draft.quizFingerprint().orElseThrow(), await(openQuiz(host, data, source).read()).fingerprint());
            assertEquals(List.of("B", "AC", ""), draft.answers());
            assertTrue(await(study.enablePlatformExample("mooc")));
            var all = record.settled();
            assertEquals(5, all.states().size());
            assertEquals(17, all.items().size());
            var mooc = openQuiz(host, all, MoocPractice.COURSE.source());
            var quiz = await(mooc.read());
            assertEquals(quiz.questions(), await(openQuiz(host, all, source).read()).questions());
            assertThrows(ExecutionException.class, () -> await(mooc.rehearse(draft.quizFingerprint().orElseThrow(),
                    quiz.questions(), draft.answers(), false)));
            assertTrue(study.platformExamples().isEmpty());
            await(host.setPaused(source, true));
            record.settled();
        }
        try (var host = start(record, null)) {
            var data = record.settled();
            assertEquals(17, data.items().size());
            assertTrue(data.activity().get(source).paused());
            assertThrows(ExecutionException.class, () -> await(openQuiz(host, data, source).read()));
            assertEquals(3, await(openQuiz(host, data, MoocPractice.CLASS.source()).read()).questions().size());
            await(host.setPaused(source, false));
            var restored = record.settled();
            assertEquals(3, await(openQuiz(host, restored, source).read()).questions().size());
            assertEquals(slot, linked(restored, assessment(restored, source)).id());
            assertTrue(record.lessonAlerts.isEmpty());
        }
    }

    @Test void commonFixtureUsesStableIdsAndLeavesTheThirdControlUntouchedAcrossRestart() throws Exception {
        var record = new Recording();
        UUID taskId;
        try (var host = start(record, null)) {
            var data = enable(host, record);
            taskId = task(data, PracticeCourses.COURSE).id();
            var quiz = quiz(host, data, PracticeCourses.COURSE);
            var first = await(quiz.read());
            assertTrue(first.markdown().contains("选出偶数"));
            assertFalse(first.markdown().contains("preview-a"));
            var request = UUID.fromString("843195ab-19e9-4ce5-a0cc-f9739bd7f9b8");
            var exchange = new QuizExchange(first, request);
            assertEquals("requestId: " + request + "\n\n" + first.markdown(), exchange.markdown());
            var binding = PracticeCourses.examples(BASE).preview(PracticeCourses.COURSE).orElseThrow();
            String json = binding.exampleReply().orElseThrow().apply(request);
            assertTrue(json.indexOf("Q2") < json.indexOf("Q3") && json.indexOf("Q3") < json.indexOf("Q1"));
            var proposed = exchange.draft(json, await(quiz.read()));
            assertEquals(List.of(new QuizDraft.Select("q9", List.of("c1")),
                    new QuizDraft.Select("q2", List.of("n5", "n3")), new QuizDraft.Review("q6")), proposed.values());
            assertEquals(new QuizRehearsal.Counts(2, 1),
                    QuizRehearsal.checked(binding.rehearsal().orElseThrow(), proposed));
            var selections = List.of("B", "AC", "");
            assertEquals(new WorkspaceStudy.Readback(2, 1, true),
                    await(quiz.rehearse(first.fingerprint(), first.questions(), List.of("", "", ""), true)));
            assertEquals(new WorkspaceStudy.Readback(2, 1, false),
                    await(quiz.rehearse(first.fingerprint(), first.questions(), selections, false)));
            var mapped = first.reviewSaved(first.fingerprint(), first.questions(), selections);
            assertEquals(List.of("c1"), mapped.get(0).selectedIds());
            assertEquals(List.of("n5", "n3"), mapped.get(1).selectedIds());
            assertFalse(mapped.get(2).filled());
            var draft = new WorkspaceStudy.Draft("小测", "", WorkspaceStudy.Paper.PLAIN, false,
                    org.quietcampus.core.StudyQuiz.format(first.questions()), selections, "", List.of(),
                    Optional.of(first.fingerprint()));
            await(host.study().orElseThrow().save(Optional.of(taskId), 0, draft));
        }
        try (var host = start(record, null)) {
            var data = record.settled();
            assertEquals(Task.Status.OPEN, task(data, PracticeCourses.COURSE).status());
            assertEquals(taskId, task(data, PracticeCourses.COURSE).id());
            var saved = await(host.study().orElseThrow().load(Optional.of(taskId))).draft().orElseThrow();
            var fresh = await(quiz(host, data, PracticeCourses.COURSE).read());
            assertEquals(fresh.fingerprint(), saved.quizFingerprint().orElseThrow());
            assertEquals(List.of("B", "AC", ""), saved.answers());
            assertTrue(await(host.study().orElseThrow().load(Optional.empty())).draft().isEmpty());
        }
    }

    @Test void loginBadPageAndTimeoutKeepEarlierRecordsWhileSiblingAdvances() throws Exception {
        var record = new Recording();
        var adapter = new Adapter();
        try (var host = start(record, adapter)) {
            var full = enable(host, record);
            var before = full.states().get(ONE);
            var previous = item(full, ONE);
            assertEquals(2, full.tasks().size());
            int progress = adapter.secondReads.get();
            for (var mode : List.of(Mode.LOGIN, Mode.BAD_PAGE, Mode.TIMEOUT)) {
                adapter.mode = mode;
                await(host.execute(new WorkspaceCommand.Refresh()));
                var result = record.settled();
                var state = result.states().get(ONE);
                assertEquals(switch (mode) {
                    case LOGIN -> SourceState.Status.LOGIN_REQUIRED;
                    case BAD_PAGE -> SourceState.Status.INVALID_DATA;
                    default -> SourceState.Status.UNAVAILABLE;
                }, state.status());
                assertTrue(before.lastSuccess().isPresent());
                assertEquals(before.lastSuccess(), state.lastSuccess());
                assertEquals(before.cursor(), state.cursor());
                assertEquals(previous, item(result, ONE));
                assertEquals(++progress, adapter.secondReads.get());
                assertEquals(SourceState.Status.CURRENT, result.states().get(TWO).status());
                assertThrows(ExecutionException.class, () -> await(quiz(host, result, ONE).read()));
            }
            assertEquals(0, adapter.calls.get());
        }
        adapter.mode = Mode.LOGIN;
        try (var host = start(record, adapter)) {
            var restored = record.settled();
            assertEquals(SourceState.Status.LOGIN_REQUIRED, restored.states().get(ONE).status());
            assertEquals(2, restored.tasks().size());
            adapter.mode = Mode.OK;
            await(host.execute(new WorkspaceCommand.Refresh()));
            assertEquals(SourceState.Status.CURRENT, record.settled().states().get(ONE).status());
        }
    }

    @Test void independentPauseInvalidatesDelayedReadAndPersistsByAccount() throws Exception {
        var record = new Recording();
        var adapter = new Adapter();
        try (var host = start(record, adapter)) {
            var data = enable(host, record);
            adapter.hold = new CountDownLatch(1);
            var late = quiz(host, data, ONE).read();
            assertTrue(adapter.entered.await(3, TimeUnit.SECONDS));
            var paused = await(host.setPaused(ONE, true));
            assertTrue(paused.activity().get(ONE).paused());
            assertFalse(paused.activity().get(TWO).paused());
            adapter.hold.countDown();
            assertThrows(ExecutionException.class, () -> await(late));
            assertTrue(host.study().orElseThrow().courseQuiz(task(data, ONE), item(data, TWO)).isEmpty());
            assertEquals(TWO, await(quiz(host, data, TWO).read()).target().item().source());
            record.settled();
        }
        try (var host = start(record, adapter)) {
            var restored = record.settled();
            assertTrue(restored.activity().get(ONE).paused());
            assertFalse(restored.activity().get(TWO).paused());
            assertThrows(ExecutionException.class, () -> await(quiz(host, restored, ONE).read()));
        }
    }

    @Test void restoringTheSameBindingDoesNotReviveAnOldWindowOrAPausedSelection() throws Exception {
        var record = new Recording();
        var adapter = new Adapter();
        try (var host = start(record, adapter)) {
            var first = quiz(host, enable(host, record), ONE);
            var review = await(first.read());
            await(host.setPaused(ONE, true));
            var disabled = quiz(host, record.settled(), ONE);
            await(host.setPaused(ONE, false));
            var current = record.settled();
            assertThrows(ExecutionException.class, () -> await(first.read()));
            assertThrows(ExecutionException.class, () -> await(disabled.read()));
            assertThrows(ExecutionException.class, () -> await(first.rehearse(review.fingerprint(),
                    review.questions(), List.of("B"), false)));
            assertEquals(1, adapter.calls.get());
            assertEquals(0, adapter.rehearsals.get());
            assertEquals(review.fingerprint(), await(quiz(host, current, ONE).read()).fingerprint());
        }
    }

    @Test void mismatchedRequestAndIncompleteReplyNeverTouchControls() throws Exception {
        var adapter = new Adapter();
        var incomplete = new java.util.concurrent.atomic.AtomicBoolean();
        adapter.example = id -> """
                {"version":1,"requestId":"%s","answers":[%s]}
                """.formatted(incomplete.get() ? id : new UUID(0, 0),
                        incomplete.get() ? "" : "{\"question\":\"Q1\",\"choices\":[\"B\"]}");
        var record = new Recording();
        try (var host = start(record, adapter)) {
            var quiz = quiz(host, enable(host, record), ONE);
            var fresh = await(quiz.read());
            for (boolean missing : List.of(false, true)) {
                incomplete.set(missing);
                var failure = assertThrows(ExecutionException.class, () -> await(quiz.rehearse(
                        fresh.fingerprint(), fresh.questions(), List.of(""), true)));
                assertInstanceOf(IllegalArgumentException.class, failure.getCause());
                assertEquals(0, adapter.rehearsals.get());
            }
        }
    }

    @Test void liveDuplicateOrMislabeledProvidersCannotBeAddedToPractice() {
        var adapter = new Adapter();
        var provider = adapter.sources().preview(ONE).orElseThrow();
        assertThrows(IllegalArgumentException.class, () -> new CourseSources(provider, provider));
        assertThrows(IllegalArgumentException.class, () -> new CourseSources.Provider(adapter,
                Map.of(PracticeCourses.LESSON, "错课"), Optional.empty()));
        adapter.origin = CampusPlugin.Origin.LIVE;
        assertThrows(IllegalArgumentException.class, adapter::sources);
        assertEquals(0, adapter.calls.get());
    }

    @Test void noPreviewStaleRevisionReorderedOptionsAndIncorrectReadbackCannotSucceed() throws Exception {
        var record = new Recording();
        var adapter = new Adapter();
        try (var host = start(record, adapter)) {
            var data = enable(host, record);
            var quiz = quiz(host, data, ONE);
            adapter.noPreview = true;
            assertInstanceOf(WorkspaceStudy.NoPreview.class, assertThrows(ExecutionException.class,
                    () -> await(quiz.read())).getCause());
            adapter.noPreview = false;
            var first = await(quiz.read());
            adapter.reversed = true;
            assertThrows(ExecutionException.class, () -> await(quiz.rehearse(first.fingerprint(),
                    first.questions(), List.of("B"), false)));
            adapter.reversed = false;
            adapter.batch = "preview-b";
            assertThrows(ExecutionException.class, () -> await(quiz.rehearse(first.fingerprint(),
                    first.questions(), List.of("B"), false)));
            adapter.batch = "preview-a";
            assertThrows(ExecutionException.class, () -> await(quiz(host, data, TWO).rehearse(first.fingerprint(),
                    first.questions(), List.of("B"), false)));
            assertEquals(0, adapter.rehearsals.get());
            assertThrows(ExecutionException.class, () -> await(quiz.rehearse(first.fingerprint(),
                    first.questions(), List.of("B"), false)));
            assertEquals(1, adapter.rehearsals.get());
            assertEquals(new QuizDraft.Select("q9", List.of("c1")), adapter.last.values().getFirst());
            adapter.mode = Mode.REVISED;
            await(host.execute(new WorkspaceCommand.Refresh()));
            assertEquals(3, item(record.settled(), ONE).revision());
            assertThrows(ExecutionException.class, () -> await(quiz.read()));
        }
    }

    @Test void missingEntryLoginAndUnreadableSheetsHaveDifferentUserFeedback() throws Exception {
        var adapter = new Adapter();
        var record = new Recording();
        try (var host = start(record, adapter)) {
            var data = enable(host, record);
            var quiz = quiz(host, data, ONE);
            for (var reason : InputFailure.Reason.values()) {
                adapter.previewFailure = reason;
                var failure = assertThrows(ExecutionException.class, () -> await(quiz.read()));
                var feedback = assertInstanceOf(WorkspaceStudy.NoPreview.class, failure.getCause());
                assertEquals(reason.name(), feedback.reason().name());
            }
            adapter.previewFailure = null;
            adapter.noPreview = true;
            var missing = assertThrows(ExecutionException.class, () -> await(quiz.read()));
            assertEquals(WorkspaceStudy.NoPreview.Reason.NO_ENTRY,
                    assertInstanceOf(WorkspaceStudy.NoPreview.class, missing.getCause()).reason());
            assertEquals(0, adapter.rehearsals.get());
            assertTrue(await(host.study().orElseThrow().load(Optional.of(task(data, ONE).id()))).draft().isEmpty());
        }
    }
}
