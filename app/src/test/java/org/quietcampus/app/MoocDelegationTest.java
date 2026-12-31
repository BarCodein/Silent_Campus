package org.quietcampus.app;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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

    private final class Page implements MoocDelegation.Session {
        private final Target target = new Target(quiz.key(), quiz.revision(), "attempt-private");
        private boolean verified, change;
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
        public Set<String> supportedActions() { return Set.of(MoocDelegation.SUBMIT); }
        public void stage(UUID operation, QuizDraft draft, Runnable guard) {
            guard.run();
            staged = operation;
            assertEquals(List.of(new QuizDraft.Select("private-question", List.of("private-second"))), draft.values());
        }
        public Outcome execute(Request request) {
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
