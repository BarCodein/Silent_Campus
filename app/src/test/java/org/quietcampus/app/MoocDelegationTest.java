package org.quietcampus.app;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.app.MoocDelegation.Result.*;

final class MoocDelegationTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-31T10:00:00Z"), ZoneOffset.UTC);
    private final RawItem quiz = new RawItem(new ItemKey(CourseConnectorHost.Slot.PUBLIC.source, "item-private"),
            3, RawItem.Kind.QUIZ, "第二周单元测验", "课程", clock.instant(),
            Optional.of(clock.instant().minusSeconds(60)), RawItem.Progress.UNKNOWN);
    private final SecretKeySpec key = new SecretKeySpec(new byte[32], "AES");
    private final MoocDelegation.Permit permit = new MoocDelegation.Permit(quiz.key(), 3, clock.instant().plusSeconds(60));
    @TempDir Path root;
    private int sends;

    @Test void thirdWeekLookupIsNotAnExecutionPermit() throws Exception {
        assertFalse(BoundExerciseCheck.thirdWeek(quiz));
        for (String title : List.of("第三周单元测试", "第３周：单元测验", "第 3 周 单元测试")) {
            var item = named(quiz.key(), RawItem.Kind.QUIZ, title);
            assertTrue(BoundExerciseCheck.thirdWeek(item));
            assertFalse(MoocDelegation.eligible(item));
        }
        var spoc = new ItemKey(CourseConnectorHost.Slot.CLASS.source, "other");
        assertFalse(BoundExerciseCheck.thirdWeek(named(spoc, RawItem.Kind.QUIZ, "第三周单元测试")));
        assertFalse(BoundExerciseCheck.thirdWeek(named(quiz.key(), RawItem.Kind.ASSIGNMENT, "第三周单元测试")));
        assertFalse(BoundExerciseCheck.thirdWeek(named(quiz.key(), RawItem.Kind.QUIZ, "第三周单元测试补考")));
        try (var db = create()) {
            var history = queue(db);
            assertTrue(history.previous(quiz).isEmpty());
            var item = named(quiz.key(), RawItem.Kind.QUIZ, "第三周单元测试");
            assertEquals(MANUAL, history.run(item, null, () -> true, () -> fail()).result());
            assertEquals(MANUAL, history.run(item, permit, () -> true, () -> fail()).result());
            var specific = MoocDelegation.Permit.forThirdWeek(item, permit.until());
            assertEquals(MANUAL, history.run(quiz, specific, () -> true, () -> fail()).result());
            assertThrows(IllegalArgumentException.class, () -> MoocDelegation.Permit.forThirdWeek(quiz, permit.until()));
            assertTrue(history.previous(item).isEmpty());
            assertEquals(0, sends);
        }
    }

    @Test void loginRequiredBeforeOpeningIsReportedWithoutAnAttemptRecord() throws Exception {
        try (var db = create()) {
            var history = queue(db);
            var login = new MoocDelegation.Decision(LOGIN_REQUIRED, false);
            assertEquals(login, history.run(quiz, permit, () -> true, () -> {
                throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            }));
            assertTrue(history.previous(quiz).isEmpty());
            assertEquals(0, sends);
            assertEquals(Optional.empty(), history.previous(quiz));
        }
    }

    private RawItem named(ItemKey key, RawItem.Kind kind, String title) {
        return new RawItem(key, quiz.revision(), kind, title, quiz.body(),
                quiz.observedAt(), quiz.dueAt(), quiz.progress());
    }

    private PrivateWorkspace create() throws Exception {
        java.nio.file.Files.writeString(root.resolve("reviews-v1.json"),
                "{\"version\":1,\"count\":0,\"microYuan\":0,\"uncertain\":0}");
        var db = new PrivateWorkspace(root.resolve("demo.qc"), key);
        db.inbox().commit(quiz.key().source(), new SourceState(1, Optional.of("cursor"),
                SourceState.Status.CURRENT, Optional.of(clock.instant())), List.of(quiz));
        return db;
    }

    private MoocDelegation queue(PrivateWorkspace db) {
        var model = new DeepSeekStudy(root, (dir, bytes) -> {
            var text = new String(bytes, StandardCharsets.UTF_8);
            assertFalse(text.contains("private"));
            String markdown = JsonParser.parseString(text).getAsJsonObject().getAsJsonArray("messages")
                    .get(1).getAsJsonObject().get("content").getAsString();
            String id = markdown.lines().findFirst().orElseThrow().substring("requestId: ".length());
            return () -> {
                sends++;
                return StudyModelSamples.envelope("""
                        {"version":1,"requestId":"%s","answers":[{"question":"Q1","choices":["B"]}]}
                        """.formatted(id)).getBytes(StandardCharsets.UTF_8);
            };
        });
        return new MoocDelegation(db, clock, model::solveExercise, (label, count) -> {});
    }

    @Test void thirdWeekStopsAtAnUnverifiedPaperAndDoesNotReopenAfterRestart() throws Exception {
        var item = new RawItem(new ItemKey(quiz.key().source(), "other-week"), 2, RawItem.Kind.QUIZ,
                "第三周单元测试", "课程", clock.instant(), quiz.dueAt(), RawItem.Progress.UNKNOWN);
        var specific = MoocDelegation.Permit.forThirdWeek(item, permit.until());
        try (var db = create()) {
            db.inbox().commit(item.key().source(), new SourceState(2, Optional.of("updated"),
                    SourceState.Status.CURRENT, Optional.of(clock.instant())), List.of(quiz, item));
            var history = queue(db);
            var owner = MoocDelegation.Permit.forOwnerClick(item, permit.until());
            assertEquals(MANUAL, history.run(item, owner, () -> true, () -> fail()).result());
            var page = new Page(); // returns a target belonging to the previous week
            assertEquals(MANUAL, history.run(item, specific, () -> true, () -> page).result());
            assertEquals(1, page.starts);
            assertEquals(0, sends);
            assertEquals(0, page.writes);
            assertTrue(history.previous(quiz).isEmpty());
        }
        try (var db = PrivateWorkspace.openExisting(root.resolve("demo.qc"), key)) {
            var history = queue(db);
            assertEquals(Optional.of(MANUAL), history.previous(item));
            assertEquals(MANUAL, history.run(item, specific, () -> true, () -> fail()).result());
            var assisted = new Page();
            var owner = MoocDelegation.Permit.forOwnerClick(item, permit.until());
            assertEquals(MANUAL, history.run(item, owner, () -> true, () -> assisted).result());
            assertEquals(1, assisted.starts);
            assertEquals(0, sends);
            assertEquals(0, assisted.writes);
        }
        try (var db = PrivateWorkspace.openExisting(root.resolve("demo.qc"), key)) {
            var history = queue(db);
            var owner = MoocDelegation.Permit.forOwnerClick(item, permit.until());
            assertEquals(MANUAL, history.run(item, owner, () -> true, () -> fail()).result());
            assertEquals(MANUAL, history.run(item, specific, () -> true, () -> fail()).result());
            assertEquals(Optional.of(MANUAL), history.previous(item));
        }
    }

    @Test void renewedThirdWeekAttemptNeedsEveryPriorRecordNotSent() throws Exception {
        var item = new RawItem(new ItemKey(quiz.key().source(), "other-week"), 2, RawItem.Kind.QUIZ,
                "第三周单元测试", "课程", clock.instant(), quiz.dueAt(), RawItem.Progress.UNKNOWN);
        try (var db = create()) {
            db.inbox().commit(item.key().source(), new SourceState(2, Optional.of("updated"),
                    SourceState.Status.CURRENT, Optional.of(clock.instant())), List.of(quiz, item));
            var history = queue(db);
            var first = new Page(item);
            first.stop = Optional.of(START_PAGE);
            assertEquals(START_PAGE, history.run(item, MoocDelegation.Permit.forThirdWeek(item, permit.until()),
                    () -> true, () -> first).result());
            assertEquals(Optional.of(START_PAGE), history.previous(item));
            assertEquals(0, sends);

            var renewed = new Page(item);
            var generationOne = MoocDelegation.Permit.forThirdWeekRenewal(item, permit.until(), 1);
            assertEquals(CHECK_PLATFORM, history.run(item, generationOne, () -> true, () -> renewed).result());
            assertEquals(1, sends);
            assertEquals(1, renewed.starts);
            assertEquals(1, renewed.writes);
            assertEquals(Optional.of(CHECK_PLATFORM), history.previous(item, 1));

            var blocked = new Page(item);
            var generationTwo = MoocDelegation.Permit.forThirdWeekRenewal(item, permit.until(), 2);
            assertEquals(CHECK_PLATFORM, history.run(item, generationTwo, () -> true, () -> blocked).result());
            assertEquals(0, blocked.starts);
            assertEquals(1, sends);
            assertEquals(1, renewed.writes);
            assertThrows(IllegalArgumentException.class,
                    () -> MoocDelegation.Permit.forThirdWeekRenewal(item, permit.until(), 0));
        }
    }

    @Test void detailsOnlySessionCannotConsumeAnAttemptEvenWhenAnExecutionPermitExists() throws Exception {
        try (var db = create()) {
            var history = queue(db);
            var page = new Page();
            page.readOnly = true;
            assertEquals(MANUAL, history.run(quiz, permit, () -> true, () -> page).result());
            assertTrue(history.previous(quiz).isEmpty());
            assertEquals(0, page.starts);
            assertEquals(0, sends);
            assertEquals(0, page.writes);
        }
    }

    @Test void aCheckedPledgeIsReportedAfterRestartWithoutReadingOrWritingAnswers() throws Exception {
        var reason = MoocDelegation.Result.PLEDGE_AND_GRADE;
        try (var db = create()) {
            var page = new Page();
            page.stop = Optional.of(reason);
            assertEquals(reason, queue(db).run(quiz, permit, () -> true, () -> page).result());
            assertEquals(0, page.reads);
            assertEquals(0, sends);
            assertEquals(0, page.writes);
        }
        try (var db = PrivateWorkspace.openExisting(root.resolve("demo.qc"), key)) {
            assertEquals(Optional.of(reason), queue(db).previous(quiz));
            assertEquals(reason, queue(db).run(quiz, permit, () -> true, () -> fail()).result());
        }
    }

    @Test void oneUseAndUnknownSurviveRestartAndOnlyIndependentReceiptReportsOnce() throws Exception {
        var page = new Page();
        try (var db = create()) {
            var queue = queue(db);
            assertEquals(MANUAL, queue.run(quiz, null, () -> true, () -> fail()).result());
            assertEquals(MANUAL, queue.run(quiz, new MoocDelegation.Permit(quiz.key(), 2, permit.until()),
                    () -> true, () -> fail()).result());
            assertEquals(CHECK_PLATFORM, queue.run(quiz, permit, () -> true, () -> page).result());
            assertEquals(1, sends);
            assertEquals(1, page.starts);
            assertEquals(1, page.writes);
        }
        try (var db = PrivateWorkspace.openExisting(root.resolve("demo.qc"), key)) {
            var queue = queue(db);
            assertEquals(CHECK_PLATFORM, queue.run(quiz, permit, () -> true, () -> fail()).result());
            page.verified = true;
            assertEquals(new MoocDelegation.Decision(COMPLETED, true), queue.reconcile(quiz, () -> page));
            assertEquals(new MoocDelegation.Decision(COMPLETED, false), queue.reconcile(quiz, () -> fail()));
            assertEquals(1, sends);
            assertEquals(1, page.writes);
        }
    }

    @Test void changedOptionsStopBeforeWritingAndNeverRestartAttempt() throws Exception {
        try (var db = create()) {
            var page = new Page();
            page.change = true;
            var queue = queue(db);
            assertEquals(MANUAL, queue.run(quiz, permit, () -> true, () -> page).result());
            assertEquals(MANUAL, queue.run(quiz, permit, () -> true, () -> fail()).result());
            assertEquals(1, sends);
            assertEquals(0, page.writes);
        }
    }

    @Test void noExternalCallForImageOrSensitiveText() throws Exception {
        try (var db = create()) {
            var page = new Page();
            page.prompt = "如图所示，选出适当的答案";
            assertEquals(MANUAL, queue(db).run(quiz, permit, () -> true, () -> page).result());
            assertEquals(0, sends);
            assertEquals(0, page.writes);
        }
    }

    @Test void progressShowsOnlyFixedStagesAndNeverOverridesUncertainSubmission() {
        var progress = new LiveMoocExercise.Progress();
        progress.accept("SPOC_DETAIL", 1);
        progress.accept("untrusted text", 1);
        progress.accept("DETAIL_STOP", 1);
        assertEquals("停止时正在读取 SPOC 截止时间和有效提交次数。",
                progress.explain(new MoocDelegation.Decision(MoocDelegation.Result.MANUAL, false)).receipt());
        var unknown = new MoocDelegation.Decision(CHECK_PLATFORM, false);
        assertSame(unknown, progress.explain(unknown));
        progress.accept("TARGET_VERIFIED", 1);
        progress.accept("LIVE_BLOCKER", 2);
        progress.accept("LIVE_FAILED_ROW", 3);
        progress.accept("LIVE_FAILED_FIELD", 2);
        progress.accept("EXERCISE_STOP", 1);
        assertEquals("停止时正在匹配题目与选项控件（第 4 题）选项 B。",
                progress.explain(new MoocDelegation.Decision(MANUAL, false)).receipt());
        progress.accept("MODEL_PREPARE", 10);
        assertTrue(progress.explain(new MoocDelegation.Decision(MANUAL, false)).receipt().contains("模型输入"));
        progress.accept("MODEL_REQUEST", 1);
        progress.accept("MODEL_STOP_INVALID", 1);
        assertTrue(progress.explain(new MoocDelegation.Decision(MANUAL, false)).receipt().contains("无法解析"));
        progress.accept("MODEL_INVALID_SELECTION", 2);
        progress.accept("MODEL_STOP_INVALID", 1);
        assertTrue(progress.explain(new MoocDelegation.Decision(MANUAL, false)).receipt().contains("第 2 题"));
        progress = new LiveMoocExercise.Progress();
        progress.accept("FILL_TOTAL", 10);
        progress.accept("READ_BACK", 9);
        progress.accept("FILL_VERIFY", 10);
        progress.accept("FILL_CLICK", 10);
        progress.accept("WRITE_TIMEOUT", 1);
        assertEquals("已读回 9/10 题。停止时正在点击第 10 题的选项。网页操作超时。",
                progress.explain(unknown).receipt());
        progress.accept("SUBMIT_ISSUED", 1);
        assertSame(unknown, progress.explain(unknown));
    }

    @Test void supervisedGrantOnlyFollowsUnsentIntroAndReconcilesItsOwnOperation() throws Exception {
        var item = new RawItem(new ItemKey(quiz.key().source(), "week-six"), 1, RawItem.Kind.QUIZ,
                "第六周单元测试", "课程", clock.instant(), Optional.of(clock.instant().plusSeconds(3600)),
                RawItem.Progress.UNKNOWN);
        String url = "https://www.icourse163.org/spoc/learn/sample-3?tid=9#/learn/testlist";
        var once = MoocDelegation.Permit.spoc(item, permit.until(), url, false);
        var supervised = once.supervised();
        try (var db = create()) {
            db.inbox().commit(item.key().source(), new SourceState(2, Optional.of("updated"),
                    SourceState.Status.CURRENT, Optional.of(clock.instant())), List.of(quiz, item));
            var history = queue(db);
            assertFalse(history.canResume(item));
            var intro = new Page(item);
            intro.stop = Optional.of(MoocDelegation.Result.PLEDGE_AND_GRADE);
            assertEquals(MoocDelegation.Result.PLEDGE_AND_GRADE, history.run(item, once, () -> true, () -> intro).result());
            assertEquals(0, intro.writes);
            assertTrue(history.canResume(item));
        }
        try (var db = PrivateWorkspace.openExisting(root.resolve("demo.qc"), key)) {
            var history = queue(db);
            assertTrue(history.canResume(item));
            var page = new Page(item);
            page.beforeSubmit = () -> history.checkpoint(item, supervised, () -> true).accept(clock.instant(), 2);
            assertEquals(CHECK_PLATFORM, history.run(item, supervised, () -> true, () -> page).result());
            assertEquals(1, page.writes);
            assertTrue(history.recoveryHint(item).contains("核对 SPOC"));
            assertFalse(history.canResume(item));
            assertEquals(CHECK_PLATFORM, history.run(item, supervised, () -> true, () -> fail()).result());
            var record = new org.quietcampus.mooc.SpocReceipt.Record(1, 2, clock.instant(),
                    java.math.BigDecimal.TEN, java.math.BigDecimal.TEN);
            var lookup = MoocDelegation.Permit.spoc(item, permit.until(), url, true);
            assertEquals(COMPLETED, history.observeReceipt(item, lookup, record, () -> true).result());
            assertEquals(Optional.of(COMPLETED), history.previous(item));
            assertFalse(history.canResume(item));
        }
    }

    @Test void newUnitWithPossibleDraftSurvivesRestartWithoutReopening() throws Exception {
        var item = new RawItem(new ItemKey(quiz.key().source(), "unit-21"), 1, RawItem.Kind.QUIZ,
                "第21单元测验", "课程", clock.instant(), Optional.of(clock.instant().plusSeconds(3600)),
                RawItem.Progress.UNKNOWN);
        assertTrue(MoocDelegation.paired(item));
        assertFalse(MoocDelegation.paired(named(item.key(), RawItem.Kind.ASSIGNMENT, item.title())));
        var grant = MoocDelegation.Permit.spoc(item, permit.until(),
                "https://www.icourse163.org/spoc/learn/sample-3?tid=9#/learn/testlist", false);
        try (var db = create()) {
            db.inbox().commit(item.key().source(), new SourceState(2, Optional.of("updated"),
                    SourceState.Status.CURRENT, Optional.of(clock.instant())), List.of(quiz, item));
            var page = new Page(item);
            page.beforeSubmit = () -> { throw new IllegalStateException(); };
            assertEquals(CHECK_PLATFORM, queue(db).run(item, grant, () -> true, () -> page).result());
            assertEquals(0, page.writes);
        }
        try (var db = PrivateWorkspace.openExisting(root.resolve("demo.qc"), key)) {
            var history = queue(db);
            assertTrue(history.recoveryHint(item).contains("自动保存"));
            assertTrue(history.stoppedBeforeDispatch(item));
            assertFalse(history.canResume(item));
            assertEquals(CHECK_PLATFORM, history.run(item, grant, () -> true, () -> fail()).result());
        }
    }

    @Test void secondAttemptCanBeReauthorizedAfterStoppingBeforeFill() throws Exception {
        var item = new RawItem(new ItemKey(quiz.key().source(), "retake-before-fill"), 1, RawItem.Kind.QUIZ,
                "第四周单元测试", "课程", clock.instant(), Optional.of(clock.instant().plusSeconds(3600)),
                RawItem.Progress.UNKNOWN);
        String url = "https://www.icourse163.org/spoc/learn/sample-3?tid=9#/learn/testlist";
        var grant = MoocDelegation.Permit.spoc(item, permit.until(), url, false);
        var lookup = MoocDelegation.Permit.spoc(item, permit.until(), url, true);
        var first = new org.quietcampus.mooc.SpocReceipt.Record(1, 2, clock.instant(),
                java.math.BigDecimal.TEN, java.math.BigDecimal.TEN);
        try (var db = create()) {
            db.inbox().commit(item.key().source(), new SourceState(2, Optional.of("updated"),
                    SourceState.Status.CURRENT, Optional.of(clock.instant())), List.of(quiz, item));
            var history = queue(db);
            var prior = history.retakePermit(item, grant);
            var stopped = new Page(item);
            stopped.failBeforeFill = true;
            assertEquals(MANUAL, history.run(item, prior, () -> true, () -> stopped).result());
            assertEquals(0, stopped.writes);
            assertEquals(MANUAL, history.run(item, prior, () -> true, () -> fail()).result());
            assertTrue(history.observeReceipt(item, lookup, first, () -> true).retakeAvailable());
            var anotherStop = history.retakePermit(item, grant);
            assertEquals(MANUAL, history.run(item, anotherStop, () -> true, () -> stopped).result());
            assertEquals(MANUAL, history.run(item, anotherStop, () -> true, () -> fail()).result());
            assertTrue(history.observeReceipt(item, lookup, first, () -> true).retakeAvailable());
            var renewed = history.retakePermit(item, grant);
            var page = new Page(item);
            page.beforeSubmit = () -> history.checkpoint(item, renewed, () -> true).accept(clock.instant(), 2);
            assertEquals(CHECK_PLATFORM, history.run(item, renewed, () -> true, () -> page).result());
            assertFalse(history.observeReceipt(item, lookup, first, () -> true).retakeAvailable());
            assertEquals(CHECK_PLATFORM, history.run(item, renewed, () -> true, () -> fail()).result());
            var second = new org.quietcampus.mooc.SpocReceipt.Record(2, 2, clock.instant(),
                    java.math.BigDecimal.ONE, java.math.BigDecimal.TEN);
            assertEquals(COMPLETED, history.observeReceipt(item, lookup, second, () -> true).result());
        }
    }

    @Test void draftClaimKeepsOriginalJournalAndRequiresANewReceipt() throws Exception {
        var item = new RawItem(new ItemKey(quiz.key().source(), "draft"), 1, RawItem.Kind.QUIZ,
                "第四周单元测试", "课程", clock.instant(), Optional.of(clock.instant().plusSeconds(3600)),
                RawItem.Progress.UNKNOWN);
        String url = "https://www.icourse163.org/spoc/learn/sample-3?tid=9#/learn/testlist";
        var grant = MoocDelegation.Permit.spoc(item, permit.until(), url, false);
        var lookup = MoocDelegation.Permit.spoc(item, permit.until(), url, true);
        var first = new org.quietcampus.mooc.SpocReceipt.Record(1, 2, clock.instant(),
                java.math.BigDecimal.TEN, java.math.BigDecimal.TEN);
        var second = new org.quietcampus.mooc.SpocReceipt.Record(2, 2, clock.instant(),
                java.math.BigDecimal.ONE, java.math.BigDecimal.TEN);
        try (var db = create()) {
            db.inbox().commit(item.key().source(), new SourceState(2, Optional.of("updated"),
                    SourceState.Status.CURRENT, Optional.of(clock.instant())), List.of(quiz, item));
            var history = queue(db);
            var page = new Page(item);
            page.beforeSubmit = () -> { throw new IllegalStateException(); };
            assertEquals(CHECK_PLATFORM, history.run(item, grant.retake(), () -> true, () -> page).result());
            assertTrue(history.stoppedBeforeDispatch(item));
            assertEquals(0, page.writes);
        }
        try (var db = PrivateWorkspace.openExisting(root.resolve("demo.qc"), key)) {
            var history = queue(db);
            assertFalse(history.observeReceipt(item, lookup, second, () -> true).retakeAvailable());
            assertTrue(history.observeReceipt(item, lookup, first, () -> true).retakeAvailable());
            var resume = history.retakePermit(item, grant);
            assertTrue(resume.resumeDraft());
            var page = new Page(item);
            page.beforeSubmit = () -> history.checkpoint(item, resume, () -> true).accept(clock.instant(), 2);
            assertEquals(CHECK_PLATFORM, history.run(item, resume, () -> true, () -> page).result());
            assertEquals(1, page.writes);
            assertFalse(history.observeReceipt(item, lookup, first, () -> true).retakeAvailable());
            assertEquals(CHECK_PLATFORM, history.run(item, resume, () -> true, () -> fail()).result());
            assertTrue(history.observeReceipt(item, lookup, second, () -> true).newReport());
            assertEquals(COMPLETED, history.previous(item).orElseThrow());
        }
    }

    @Test void verifiedFirstRowAfterIntroAllowsSecondAndInterruptedFillingPreservesOnlyOneClaim() throws Exception {
        var item = new RawItem(new ItemKey(quiz.key().source(), "interrupted"), 1, RawItem.Kind.QUIZ,
                "第四周单元测试", "课程", clock.instant(), Optional.of(clock.instant().plusSeconds(3600)),
                RawItem.Progress.UNKNOWN);
        String url = "https://www.icourse163.org/spoc/learn/sample-3?tid=9#/learn/testlist";
        var grant = MoocDelegation.Permit.spoc(item, permit.until(), url, false);
        var lookup = MoocDelegation.Permit.spoc(item, permit.until(), url, true);
        var first = new org.quietcampus.mooc.SpocReceipt.Record(1, 2, clock.instant(),
                java.math.BigDecimal.TEN, java.math.BigDecimal.TEN);
        try (var db = create()) {
            db.inbox().commit(item.key().source(), new SourceState(2, Optional.of("updated"),
                    SourceState.Status.CURRENT, Optional.of(clock.instant())), List.of(quiz, item));
            var history = queue(db);
            var intro = new Page(item);
            intro.stop = Optional.of(START_PAGE);
            assertEquals(START_PAGE, history.run(item, grant, () -> true, () -> intro).result());
            assertTrue(history.observeReceipt(item, lookup, first, () -> true).retakeAvailable());
            assertEquals(0, intro.writes);
            var beforeFill = new Page(item);
            beforeFill.interruptBeforeFill = true;
            var initial = history.retakePermit(item, grant);
            try {
                assertEquals(CHECK_PLATFORM, history.run(item, initial, () -> true, () -> beforeFill).result());
                assertTrue(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
            assertEquals(0, beforeFill.writes);
            assertEquals(MANUAL, history.run(item, initial, () -> true, () -> fail()).result());
            assertTrue(history.observeReceipt(item, lookup, first, () -> true).retakeAvailable());
            assertFalse(history.retakePermit(item, grant).resumeDraft());
            var second = new Page(item);
            second.interrupt = true;
            try {
                assertEquals(CHECK_PLATFORM, history.run(item, history.retakePermit(item, grant),
                        () -> true, () -> second).result());
                assertTrue(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
            assertEquals(0, second.writes);
        }
        try (var db = PrivateWorkspace.openExisting(root.resolve("demo.qc"), key)) {
            var history = queue(db);
            assertTrue(history.observeReceipt(item, lookup, first, () -> true).retakeAvailable());
            var resume = history.retakePermit(item, grant);
            assertTrue(resume.resumeDraft());
            var page = new Page(item);
            page.beforeSubmit = () -> history.checkpoint(item, resume, () -> true).accept(clock.instant(), 2);
            page.interrupt = true;
            try {
                assertEquals(CHECK_PLATFORM, history.run(item, resume, () -> true, () -> page).result());
            } finally {
                Thread.interrupted();
            }
            assertFalse(history.stoppedBeforeDispatch(item));
            assertFalse(history.observeReceipt(item, lookup, first, () -> true).retakeAvailable());
            assertEquals(CHECK_PLATFORM, history.run(item, resume, () -> true, () -> fail()).result());
        }
    }

    @Test void interruptedResumeWithoutDispatchNeverReclaimsTheSameDraft() throws Exception {
        var item = new RawItem(new ItemKey(quiz.key().source(), "draft-stop"), 1, RawItem.Kind.QUIZ,
                "第四周单元测试", "课程", clock.instant(), Optional.of(clock.instant().plusSeconds(3600)),
                RawItem.Progress.UNKNOWN);
        String url = "https://www.icourse163.org/spoc/learn/sample-3?tid=9#/learn/testlist";
        var grant = MoocDelegation.Permit.spoc(item, permit.until(), url, false);
        var lookup = MoocDelegation.Permit.spoc(item, permit.until(), url, true);
        var first = new org.quietcampus.mooc.SpocReceipt.Record(1, 2, clock.instant(),
                java.math.BigDecimal.ONE, java.math.BigDecimal.TEN);
        MoocDelegation.Permit resume;
        try (var db = create()) {
            db.inbox().commit(item.key().source(), new SourceState(2, Optional.of("updated"),
                    SourceState.Status.CURRENT, Optional.of(clock.instant())), List.of(quiz, item));
            var history = queue(db);
            var page = new Page(item);
            page.beforeSubmit = () -> { throw new IllegalStateException(); };
            assertEquals(CHECK_PLATFORM, history.run(item, grant.retake(), () -> true, () -> page).result());
            resume = history.retakePermit(item, grant);
            assertTrue(resume.resumeDraft());
            var early = new Page(item);
            early.failBeforeFill = true;
            assertEquals(CHECK_PLATFORM, history.run(item, resume, () -> true, () -> early).result());
            assertEquals(0, early.writes);
        }
        try (var db = PrivateWorkspace.openExisting(root.resolve("demo.qc"), key)) {
            var history = queue(db);
            assertTrue(history.stoppedBeforeDispatch(item));
            assertFalse(history.observeReceipt(item, lookup, first, () -> true).retakeAvailable());
            assertEquals(CHECK_PLATFORM, history.run(item, resume, () -> true, () -> fail()).result());
            assertEquals(CHECK_PLATFORM, history.run(item, history.retakePermit(item, grant),
                    () -> true, () -> fail()).result());
        }
    }

    @Test void traceOnlyWritesKnownEventsAndBoundedCounts() throws Exception {
        var folder = root.resolve("trace");
        try (var trace = new MoocTrace(folder)) {
            trace.accept("READ_BACK", 10);
            trace.accept("WRITE_STOP_PHASE_SPOC_FRESH", 1);
            trace.accept("ATTEMPT_CHECKBOXES", 4);
            trace.accept("TIMEOUT_ROLE_RADIOS", 2);
            trace.accept("MODEL_STOP_INVALID", 1);
            trace.accept("ATTEMPT_PRIVATE", 1);
            trace.accept("WRITE_STOP_PHASE_PRIVATE", 1);
            trace.accept("READ_BACK", 123456789);
            trace.accept("https://private.example\nSUBMIT_CLICK", 1);
        }
        try (var files = java.nio.file.Files.list(folder)) {
            var lines = java.nio.file.Files.readAllLines(files.findFirst().orElseThrow());
            assertEquals(List.of("READ_BACK=10", "WRITE_STOP_PHASE_SPOC_FRESH=1",
                            "ATTEMPT_CHECKBOXES=4", "TIMEOUT_ROLE_RADIOS=2", "MODEL_STOP_INVALID=1", "RUN_END=1"),
                    lines.stream().map(line -> line.split(" ")[1]).toList());
        }
    }

    @Test void secondAttemptRequiresNewRowAfterRestartAndCannotRepeat() throws Exception {
        var item = new RawItem(new ItemKey(quiz.key().source(), "retake"), 1, RawItem.Kind.QUIZ,
                "第四周单元测试", "课程", clock.instant(), Optional.of(clock.instant().plusSeconds(3600)),
                RawItem.Progress.DONE);
        String url = "https://www.icourse163.org/spoc/learn/sample-3?tid=9#/learn/testlist";
        var once = MoocDelegation.Permit.spoc(item, permit.until(), url, false).retake();
        var lookup = MoocDelegation.Permit.spoc(item, permit.until(), url, true);
        var first = new org.quietcampus.mooc.SpocReceipt.Record(1, 2, clock.instant(),
                java.math.BigDecimal.TEN, java.math.BigDecimal.TEN);
        var second = new org.quietcampus.mooc.SpocReceipt.Record(2, 2, clock.instant(),
                java.math.BigDecimal.ONE, java.math.BigDecimal.TEN);
        try (var db = create()) {
            db.inbox().commit(item.key().source(), new SourceState(2, Optional.of("updated"),
                    SourceState.Status.CURRENT, Optional.of(clock.instant())), List.of(quiz, item));
            var history = queue(db);
            assertEquals(MANUAL, history.run(item, MoocDelegation.Permit.spoc(item, permit.until(), url, false),
                    () -> true, () -> fail("An existing submission is not a first attempt")).result());
            assertTrue(history.observeReceipt(item, lookup, first, () -> true).retakeAvailable());
            var page = new Page(item);
            page.beforeSubmit = () -> history.checkpoint(item, once, () -> true).accept(clock.instant(), 2);
            assertEquals(CHECK_PLATFORM, history.run(item, once, () -> true, () -> page).result());
            assertEquals(1, page.writes);
        }
        try (var db = PrivateWorkspace.openExisting(root.resolve("demo.qc"), key)) {
            var history = queue(db);
            assertEquals(CHECK_PLATFORM, history.observeReceipt(item, lookup, first, () -> true).result());
            assertFalse(history.stoppedBeforeDispatch(item));
            assertFalse(history.observeReceipt(item, lookup, first, () -> true).observedSubmission());
            assertEquals(CHECK_PLATFORM, history.run(item, once, () -> true, () -> fail()).result());
            assertTrue(history.observeReceipt(item, lookup, second, () -> true).newReport());
            assertEquals(COMPLETED, history.run(item, once, () -> true, () -> fail()).result());
        }
    }

    @Test void gradedRestartUsesOnlyCheckpointAndMatchingSpocRecord() throws Exception {
        var item = new RawItem(new ItemKey(quiz.key().source(), "new-week"), 1, RawItem.Kind.QUIZ,
                "第五周单元测验", "课程", clock.instant(), Optional.of(clock.instant().plusSeconds(3600)),
                RawItem.Progress.UNKNOWN);
        String url = "https://www.icourse163.org/spoc/learn/sample-3?tid=9#/learn/testlist";
        var once = MoocDelegation.Permit.spoc(item, permit.until(), url, false);
        var lookup = MoocDelegation.Permit.spoc(item, permit.until(), url, true);
        var record = new org.quietcampus.mooc.SpocReceipt.Record(1, 2, clock.instant(),
                java.math.BigDecimal.TEN, java.math.BigDecimal.TEN);
        try (var db = create()) {
            db.inbox().commit(item.key().source(), new SourceState(2, Optional.of("updated"),
                    SourceState.Status.CURRENT, Optional.of(clock.instant())), List.of(quiz, item));
            var history = queue(db);
            var manualRecord = history.observeReceipt(item, lookup, record, () -> true);
            assertEquals(RECORDED, manualRecord.result());
            assertFalse(manualRecord.newReport());
            assertTrue(history.previous(item).isEmpty());
            var page = new Page(item);
            page.beforeSubmit = () -> history.checkpoint(item, once, () -> true).accept(clock.instant(), 2);
            assertEquals(CHECK_PLATFORM, history.run(item, once, () -> true, () -> page).result());
            assertEquals(1, page.writes);
        }
        try (var db = PrivateWorkspace.openExisting(root.resolve("demo.qc"), key)) {
            var history = queue(db);
            assertEquals(CHECK_PLATFORM, history.run(item, once, () -> true, () -> fail()).result());
            var wrong = MoocDelegation.Permit.spoc(item, permit.until(), url.replace("tid=9","tid=8"), true);
            assertEquals(CHECK_PLATFORM, history.observeReceipt(item, wrong, record, () -> true).result());
            var success = history.observeReceipt(item, lookup, record, () -> true);
            assertEquals(COMPLETED, success.result());
            assertTrue(success.newReport());
            assertFalse(history.observeReceipt(item, lookup, record, () -> true).newReport());
            assertEquals(COMPLETED, history.run(item, once, () -> true, () -> fail()).result());
        }
    }

    @Test void ownerConfirmationClosesTaskOnlyAfterPositiveReadOnlyRecord() throws Exception {
        var item = new RawItem(new ItemKey(quiz.key().source(), "manual-week"), 1, RawItem.Kind.QUIZ,
                "第五周单元测验", "课程", clock.instant(), Optional.of(clock.instant().plusSeconds(3600)),
                RawItem.Progress.UNKNOWN);
        String url = "https://www.icourse163.org/spoc/learn/sample-3?tid=9#/learn/testlist";
        var once = MoocDelegation.Permit.spoc(item, permit.until(), url, false);
        var lookup = MoocDelegation.Permit.spoc(item, permit.until(), url, true);
        var confirm = MoocDelegation.Permit.spocConfirm(item, permit.until(), url);
        var record = new org.quietcampus.mooc.SpocReceipt.Record(1, 2, clock.instant(),
                java.math.BigDecimal.TEN, java.math.BigDecimal.TEN);
        try (var db = create()) {
            db.inbox().commit(item.key().source(), new SourceState(2, Optional.of("updated"),
                    SourceState.Status.CURRENT, Optional.of(clock.instant())), List.of(quiz, item));
            var history = queue(db);
            var page = new Page(item);
            page.beforeSubmit = () -> history.checkpoint(item, once, () -> true).accept(clock.instant(), 2);
            assertEquals(CHECK_PLATFORM, history.run(item, once, () -> true, () -> page).result());
            var old = new org.quietcampus.mooc.SpocReceipt.Record(1, 2, clock.instant().minusSeconds(3600),
                    java.math.BigDecimal.TEN, java.math.BigDecimal.TEN);
            var observed = history.observeReceipt(item, lookup, old, () -> true);
            assertEquals(CHECK_PLATFORM, observed.result());
            assertTrue(observed.observedSubmission());
            assertEquals(Optional.of(CHECK_PLATFORM), history.previous(item));
            assertTrue(ExerciseClosure.find(db, item).isEmpty());
            assertThrows(InputFailure.class, () -> history.ownerConfirm(item, lookup, record, () -> true));
            assertThrows(InputFailure.class, () -> history.ownerConfirm(item, confirm,
                    new org.quietcampus.mooc.SpocReceipt.Record(0, 2, clock.instant(),
                            java.math.BigDecimal.ZERO, java.math.BigDecimal.TEN), () -> true));
            assertTrue(ExerciseClosure.find(db, item).isEmpty());
            var closed = history.ownerConfirm(item, confirm, old, () -> true);
            assertEquals(OWNER_CONFIRMED, closed.result());
            assertFalse(closed.newReport());
            assertEquals(Optional.of(CHECK_PLATFORM), history.previous(item));
            assertFalse(history.canResume(item));
            assertEquals(0, sends);
            assertEquals(OWNER_CONFIRMED, history.run(item, once, () -> true, () -> fail()).result());
            assertEquals(record.used(), ExerciseClosure.find(db, item).orElseThrow().used());
            assertEquals(record.total(), ExerciseClosure.find(db, item).orElseThrow().total());
        }
        try (var db = PrivateWorkspace.openExisting(root.resolve("demo.qc"), key)) {
            var history = queue(db);
            assertEquals(Optional.of(CHECK_PLATFORM), history.previous(item));
            assertTrue(ExerciseClosure.find(db, item).isPresent());
            var later = history.observeReceipt(item, lookup, record, () -> true);
            assertEquals(OWNER_CONFIRMED, later.result());
            assertFalse(later.newReport());
            assertEquals(Optional.of(CHECK_PLATFORM), history.previous(item));
            assertEquals(OWNER_CONFIRMED, history.ownerConfirm(item, confirm, record, () -> true).result());
        }
    }

    private final class Page implements MoocDelegation.Session {
        private final Target target;
        private boolean verified, change, readOnly, failBeforeFill;
        private Optional<MoocDelegation.Result> stop = Optional.empty();
        Page() { this(quiz); }
        Page(RawItem item) { target = new Target(item.key(), item.revision(), "attempt-private"); }
        public Optional<MoocDelegation.Result> entryStop() { return stop; }
        private int starts, reads, writes;
        private String prompt = "一加一等于多少";
        private UUID staged;
        public String id() { return "mooc"; }
        public int apiMajor() { return API_MAJOR; }
        public Origin origin() { return Origin.LIVE; }
        public void begin(Runnable guard) { guard.run(); starts++; }
        public Optional<Target> locate(RawItem item) { return Optional.of(target); }
        public Sheet read(Target expected) {
            assertEquals(target, expected);
            var a = new Choice("private-first", "一");
            var b = new Choice("private-second", "二");
            return new Sheet(target, List.of(new Question("private-question", Kind.SINGLE, prompt,
                    change && reads++ > 0 ? List.of(b, a) : List.of(a, b))));
        }
        public Set<String> supportedActions() { return readOnly ? Set.of() : Set.of(MoocDelegation.SUBMIT); }
        public void stage(UUID operation, QuizDraft draft, Runnable guard) {
            guard.run();
            staged = operation;
            assertEquals(List.of(new QuizDraft.Select("private-question", List.of("private-second"))), draft.values());
        }
        private Runnable beforeSubmit = () -> {};
        private boolean interruptBeforeFill;
        public void solveAndStage(UUID operation, Runnable guard) throws InterruptedException {
            guard.run();
            if (interruptBeforeFill) throw new InterruptedException();
            if (failBeforeFill) throw new IllegalStateException();
            staged = operation;
        }
        private boolean interrupt;
        public Outcome execute(Request request) throws InterruptedException {
            beforeSubmit.run();
            if (interrupt) throw new InterruptedException();
            assertEquals(staged, request.operationId());
            writes++;
            return Outcome.CONFIRMED;
        }
        public Outcome receipt(Request request) {
            assertEquals(staged, request.operationId());
            return verified ? Outcome.CONFIRMED : Outcome.UNKNOWN;
        }
        public void close() {}
    }
}
