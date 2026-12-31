package org.quietcampus.app;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizInput;
import org.quietcampus.core.AssignmentExchange;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.QuizExchange;
import org.quietcampus.core.StudyQuiz;
import org.quietcampus.core.material.html.HtmlMaterial;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class BackgroundSolverTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-31T08:00:00Z"), ZoneOffset.UTC);
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final String ASSIGNMENT_TITLE = "匀速直线运动的路程";
    private static final String ASSIGNMENT_BODY = """
            已知小车的速度 v = 3 m/s，时间 t = 4 s。

            由匀速直线运动公式 s = vt 得 s = 3 × 4 = 12 m。

            答：路程为 12 米。""";
    private static final String REVIEW_WARNING = "图示需根据题意绘制";
    private static final String REVIEW_BODY = """
            已知小车的速度 v = 3 m/s，时间 t = 4 s。

            由 s = vt 得 s = 12 m。

            【待补】图示需根据题意绘制。""";

    @Test void passesModelAndInputsSeparatelyAndReturnsExactContent() throws Exception {
        String content = "\n{\"version\":1,\"body\":\"第一行\\n第二行\"}\n";
        String instruction = "原系统要求\n第二行";
        String markdown = "requestId: synthetic\n\n# 小测\n\n    A. 选项";
        var capture = new Capture();
        var solver = new BackgroundSolver((model, sentInstruction, sentMarkdown) -> {
            capture.calls.incrementAndGet();
            capture.model = model;
            capture.instruction = sentInstruction;
            capture.markdown = sentMarkdown;
            return envelope(content);
        });

        assertEquals(content, solver.answer(instruction, markdown));
        assertEquals(1, capture.calls.get());
        assertEquals("deepseek-flash", capture.model);
        assertEquals(instruction, capture.instruction);
        assertEquals(markdown, capture.markdown);
        assertNotEquals(capture.instruction, capture.markdown);
    }

    @Test void invalidOrIncompleteOuterRepliesFailGenericallyExactlyOnce() {
        String marker = "SENSITIVE-MARKER";
        String sensitiveContent = "{\"requestId\":\"" + marker + "\"}";
        String missingUsage = "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\","
                + "\"content\":\"" + marker + "\"}}]}";
        String errorField = "{\"error\":{\"message\":\"" + marker + "\"},"
                + "\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\",\"content\":\"{}\"}}],"
                + "\"usage\":{\"prompt_tokens\":120,\"completion_tokens\":40,\"total_tokens\":160}}";
        String twoChoices = "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\","
                + "\"content\":\"" + marker + "\"}},{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\","
                + "\"content\":\"{}\"}}],\"usage\":{\"prompt_tokens\":120,\"completion_tokens\":40,\"total_tokens\":160}}";
        byte[] valid = envelope(sensitiveContent);
        var cases = List.of(
                new BadReply("null bytes", null),
                new BadReply("malformed JSON", "{".getBytes(StandardCharsets.UTF_8)),
                new BadReply("missing usage", missingUsage.getBytes(StandardCharsets.UTF_8)),
                new BadReply("error field", errorField.getBytes(StandardCharsets.UTF_8)),
                new BadReply("two choices", twoChoices.getBytes(StandardCharsets.UTF_8)),
                new BadReply("empty content", envelope("")),
                new BadReply("blank content", envelope(" \n\t ")),
                new BadReply("missing content", envelope(null)),
                new BadReply("length finish reason", envelope(sensitiveContent, "length")),
                new BadReply("null finish reason", envelope(sensitiveContent, null)),
                new BadReply("invalid UTF-8", new byte[] {(byte) 0xff, (byte) 0xfe}),
                new BadReply("trailing data", new String(valid, StandardCharsets.UTF_8)
                        .concat("{}").getBytes(StandardCharsets.UTF_8)),
                new BadReply("oversized envelope", envelope("x".repeat(DeepSeekReply.MAX_BYTES))));

        for (var bad : cases) {
            byte[] bytes = bad.bytes();
            var calls = new AtomicInteger();
            var solver = new BackgroundSolver((model, instruction, markdown) -> {
                calls.incrementAndGet();
                return bytes;
            });
            var failure = assertThrows(IllegalArgumentException.class,
                    () -> solver.answer("指令", "题面"), bad.name());
            assertEquals("Invalid model reply", failure.getMessage(), bad.name());
            assertFalse(failure.getMessage().contains(marker), bad.name());
            assertNull(failure.getCause(), bad.name());
            assertEquals(1, calls.get(), bad.name());
        }
        assertTrue(envelope(sensitiveContent).length < DeepSeekReply.MAX_BYTES);
        assertTrue(envelope("x".repeat(DeepSeekReply.MAX_BYTES)).length > DeepSeekReply.MAX_BYTES);
    }

    @Test void transportRuntimeFailureBecomesContentFreeArgumentException() {
        var calls = new AtomicInteger();
        var solver = new BackgroundSolver((model, instruction, markdown) -> {
            calls.incrementAndGet();
            throw new IllegalStateException("SENSITIVE-MARKER");
        });
        var failure = assertThrows(IllegalArgumentException.class, () -> solver.answer("指令", "题面"));
        assertEquals("Invalid model reply", failure.getMessage());
        assertFalse(failure.getMessage().contains("SENSITIVE-MARKER"));
        assertNull(failure.getCause());
        assertEquals(1, calls.get());
    }

    @Test void interruptionBeforeCallIsPropagatedWithoutRequest() {
        var calls = new AtomicInteger();
        var solver = new BackgroundSolver((model, instruction, markdown) -> {
            calls.incrementAndGet();
            return envelope("{}");
        });
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, () -> solver.answer("指令", "题面"));
            assertFalse(Thread.currentThread().isInterrupted(), "the interruption is reported once");
        } finally {
            Thread.interrupted();
        }
        assertEquals(0, calls.get());
    }

    @Test void interruptionFromTransportIsPropagatedUnchangedWithoutRetry() {
        var stop = new InterruptedException("stop");
        var calls = new AtomicInteger();
        var solver = new BackgroundSolver((model, instruction, markdown) -> {
            calls.incrementAndGet();
            throw stop;
        });
        var thrown = assertThrows(InterruptedException.class, () -> solver.answer("指令", "题面"));
        assertSame(stop, thrown);
        assertEquals(1, calls.get());
    }

    @Test void interruptionDuringTransportPreventsReturningAnAnswer() {
        var calls = new AtomicInteger();
        var solver = new BackgroundSolver((model, instruction, markdown) -> {
            calls.incrementAndGet();
            Thread.currentThread().interrupt();
            return envelope("{}");
        });
        try {
            assertThrows(InterruptedException.class, () -> solver.answer("指令", "题面"));
            assertFalse(Thread.currentThread().isInterrupted(), "the interruption is reported once");
        } finally {
            Thread.interrupted();
        }
        assertEquals(1, calls.get());
    }

    @Test void practiceQuizReachesExistingDecodersWithOriginalIdentityAndRequestBatch() throws Exception {
        try (var fixture = new PracticeFixture()) {
            var item = fixture.item("quiz");
            var capture = new Capture();
            var solver = solver(capture, markdown -> practiceQuizAnswer(requestId(markdown)));
            var preparation = fixture.preparation(solver);
            UUID operation = UUID.randomUUID();
            var staged = preparation.stage(item, operation, () -> {});
            assertNotNull(staged);
            var draft = fixture.port.quizDraft;
            assertNotNull(draft);

            assertEquals(UUID.fromString(requestId(capture.markdown)), draft.requestId());
            assertEquals(item.key(), draft.source().target().item());
            assertEquals(item.revision(), draft.source().target().revision());
            assertEquals("exercise-1", draft.source().target().attemptId());
            assertEquals(2, draft.source().questions().size());
            var firstQuestion = draft.source().questions().get(0);
            assertEquals("speed", firstQuestion.id());
            assertEquals(QuizInput.Kind.SINGLE, firstQuestion.kind());
            assertEquals(List.of("distance-5", "distance-6"),
                    firstQuestion.choices().stream().map(QuizInput.Choice::id).toList());
            assertTrue(firstQuestion.prompt().contains("速度恒为 2 m/s"));
            assertEquals("time", draft.source().questions().get(1).id());
            assertEquals(QuizInput.Kind.FILL, draft.source().questions().get(1).kind());

            assertTrue(draft.values().get(0) instanceof QuizDraft.Select);
            var select = (QuizDraft.Select) draft.values().get(0);
            assertEquals("speed", select.questionId());
            assertEquals(List.of("distance-6"), select.optionIds());
            assertTrue(draft.values().get(1) instanceof QuizDraft.Write);
            var write = (QuizDraft.Write) draft.values().get(1);
            assertEquals("time", write.questionId());
            assertEquals("60", write.text());

            assertEquals("deepseek-flash", capture.model);
            assertEquals(QuizExchange.instruction(), capture.instruction);
            assertEquals(1, capture.calls.get());
            assertTrue(capture.markdown.contains("[Q1]"));
            assertTrue(capture.markdown.contains("[Q2]"));
            assertTrue(capture.markdown.contains("6 m"));
            assertTrue(capture.markdown.contains("一分钟"));
            assertFalse(capture.markdown.contains("distance-6"));
            assertFalse(capture.markdown.contains("<p>"));

            try (staged) {
                assertEquals(ActionOutput.Outcome.CONFIRMED, fixture.campus.execute(new ActionOutput.Request(
                        operation, item.key(), DelegationStore.action(item.kind()), Map.of())));
            }
            assertEquals(1, fixture.campus.confirmed());
        }
    }

    @Test void practiceAssignmentReturnsExistingDecodedBodyAndEmptyWarnings() throws Exception {
        try (var fixture = new PracticeFixture()) {
            var item = fixture.item("assignment");
            var capture = new Capture();
            var solver = solver(capture, markdown -> assignmentAnswer(requestId(markdown),
                    ASSIGNMENT_TITLE, ASSIGNMENT_BODY, List.of(), false));
            var preparation = fixture.preparation(solver);
            UUID operation = UUID.randomUUID();
            var staged = preparation.stage(item, operation, () -> {});
            assertNotNull(staged);
            var draft = fixture.port.assignmentDraft;
            assertNotNull(draft);
            assertEquals(ASSIGNMENT_TITLE, draft.title());
            assertEquals(ASSIGNMENT_BODY, draft.body());
            assertTrue(draft.warnings().isEmpty());
            assertFalse(draft.needsReview());

            assertEquals("deepseek-flash", capture.model);
            assertEquals(AssignmentExchange.instruction(), capture.instruction);
            assertEquals(1, capture.calls.get());
            assertTrue(capture.markdown.contains("requestId: "));
            assertTrue(capture.markdown.contains("小车"));
            assertTrue(capture.markdown.contains("4 秒"));
            assertFalse(capture.markdown.contains("<p>"));

            try (staged) {
                assertEquals(ActionOutput.Outcome.CONFIRMED, fixture.campus.execute(new ActionOutput.Request(
                        operation, item.key(), DelegationStore.action(item.kind()), Map.of())));
            }
            assertEquals(1, fixture.campus.confirmed());
        }
    }

    @Test void reviewRepliesStopBeforePortExecution() throws Exception {
        try (var fixture = new PracticeFixture()) {
            var capture = new Capture();
            var solver = solver(capture, markdown -> practiceQuizAnswer(requestId(markdown), true));
            var staged = fixture.preparation(solver).stage(fixture.item("quiz"), UUID.randomUUID(), () -> {});
            assertNull(staged);
            assertEquals(1, capture.calls.get());
            assertNull(fixture.port.quizDraft);
            assertEquals(0, fixture.campus.confirmed());
        }
        try (var fixture = new PracticeFixture()) {
            var item = fixture.item("assignment");
            var capture = new Capture();
            var solver = solver(capture, markdown -> assignmentAnswer(requestId(markdown),
                    "需补图的作业", REVIEW_BODY, List.of(REVIEW_WARNING), true));
            var staged = fixture.preparation(solver).stage(item, UUID.randomUUID(), () -> {});
            assertNull(staged);
            assertEquals(1, capture.calls.get());
            assertNull(fixture.port.assignmentDraft);
            assertEquals(0, fixture.campus.confirmed());

            UUID requestId = UUID.fromString(requestId(capture.markdown));
            var exchange = new AssignmentExchange(
                    HtmlMaterial.render(fixture.campus.requirements(item)).markdown(), requestId);
            var decoded = exchange.decode(assignmentAnswer(requestId.toString(),
                    "需补图的作业", REVIEW_BODY, List.of(REVIEW_WARNING), true));
            assertEquals(REVIEW_BODY, decoded.body());
            assertEquals(List.of(REVIEW_WARNING), decoded.warnings());
            assertTrue(decoded.needsReview());
        }
    }

    @Test void reviewRequiredMaterialStopsBeforeAnyModelRequest() throws Exception {
        try (var fixture = new PracticeFixture()) {
            var calls = new AtomicInteger();
            var solver = new BackgroundSolver((model, instruction, markdown) -> {
                calls.incrementAndGet();
                return envelope("{}");
            });
            var preparation = new SubmissionPreparation(fixture.catalog, fixture.port, solver,
                    ignored -> HtmlMaterial.render("<img src='missing'>"));
            assertNull(preparation.stage(fixture.item("quiz"), UUID.randomUUID(), () -> {}));
            assertNull(preparation.stage(fixture.item("assignment"), UUID.randomUUID(), () -> {}));
            assertEquals(0, calls.get());
            assertNull(fixture.port.quizDraft);
            assertNull(fixture.port.assignmentDraft);
            assertEquals(0, fixture.campus.confirmed());
        }
    }

    @Test void businessRejectionsStayDistinctFromOuterReplyFailures() throws Exception {
        try (var fixture = new PracticeFixture()) {
            List<Function<String, String>> replies = List.of(
                    markdown -> practiceQuizAnswer(UUID.randomUUID().toString()),
                    markdown -> practiceQuizWithoutSecond(requestId(markdown)),
                    markdown -> "```json\n" + practiceQuizAnswer(requestId(markdown)) + "\n```");
            for (var reply : replies) {
                var capture = new Capture();
                var stage = fixture.preparation(solver(capture, reply));
                var failure = assertThrows(IllegalArgumentException.class,
                        () -> stage.stage(fixture.item("quiz"), UUID.randomUUID(), () -> {}));
                assertEquals("Invalid quiz reply", failure.getMessage());
                assertEquals(1, capture.calls.get());
                assertNull(fixture.port.quizDraft);
                assertEquals(0, fixture.campus.confirmed());
            }
        }
        try (var fixture = new PracticeFixture()) {
            var capture = new Capture();
            var solver = solver(capture, markdown -> assignmentAnswer(requestId(markdown),
                    "待审作业", ASSIGNMENT_BODY, List.of(REVIEW_WARNING), true));
            var failure = assertThrows(AssignmentExchange.Rejected.class,
                    () -> fixture.preparation(solver).stage(fixture.item("assignment"), UUID.randomUUID(), () -> {}));
            assertEquals(AssignmentExchange.Issue.INCOMPLETE, failure.issue());
            assertEquals(1, capture.calls.get());
            assertNull(fixture.port.assignmentDraft);
            assertEquals(0, fixture.campus.confirmed());
        }
    }

    @Test void practiceCampusRejectsTruncatedAssignmentInsteadOfConfirming() throws Exception {
        String longBody = "解：" + "根据匀速直线运动公式计算，路程为 12 米。".repeat(300);
        assertTrue(longBody.length() > 4096 && longBody.length() < 20_000);
        try (var fixture = new PracticeFixture()) {
            var item = fixture.item("assignment");
            var capture = new Capture();
            var solver = solver(capture, markdown -> assignmentAnswer(requestId(markdown),
                    ASSIGNMENT_TITLE, longBody, List.of(), false));
            UUID operation = UUID.randomUUID();
            var staged = fixture.preparation(solver).stage(item, operation, () -> {});
            assertNotNull(staged);
            assertEquals(longBody, fixture.port.assignmentDraft.body());
            try (staged) {
                assertEquals(ActionOutput.Outcome.REJECTED, fixture.campus.execute(new ActionOutput.Request(
                        operation, item.key(), DelegationStore.action(item.kind()), Map.of())));
            }
            assertEquals(0, fixture.campus.confirmed());
            assertEquals(1, capture.calls.get());
        }
    }

    @Test void changedOptionOrderInvalidatesTheQuizSnapshot() throws Exception {
        UUID requestId = UUID.randomUUID();
        var plugin = new OrderedQuizPlugin();
        try (var catalog = new PluginCatalog(List.of(plugin))) {
            var original = catalog.readQuiz(plugin.target, CampusPlugin.Origin.DEMO);
            var exchange = new QuizExchange(original, requestId);
            String answer = singleAnswer(requestId, "B");
            var accepted = exchange.reply(answer, original);
            assertEquals(List.of("o-6"), accepted.answers().get(0).selectedIds());

            plugin.reverse();
            var changed = catalog.readQuiz(plugin.target, CampusPlugin.Origin.DEMO);
            var failure = assertThrows(ConcurrentModificationException.class,
                    () -> exchange.reply(answer, changed));
            assertEquals("Quiz changed", failure.getMessage());
        }
    }

    @Test void syntheticFormulaQuizUsesExistingStructuredDecoder() throws Exception {
        UUID requestId = UUID.randomUUID();
        var questions = List.of(
                new StudyQuiz.Question(StudyQuiz.Kind.SINGLE,
                        "质量 m = 2 kg 的物块在光滑水平面上从静止开始受恒力 F = 6 N，3 s 末速度是多少？",
                        List.of("2 m/s", "6 m/s", "9 m/s")),
                new StudyQuiz.Question(StudyQuiz.Kind.MULTIPLE,
                        "下列哪些式子的值等于 6？", List.of("2 × 3", "√36", "18 ÷ 2", "9 − 2")),
                new StudyQuiz.Question(StudyQuiz.Kind.FILL,
                        "已知 v₀ = 2 m/s、a = 3 m/s²，t = 4 s 时的速度是多少（填数值，单位 m/s）？",
                        List.of()));
        var exchange = QuizExchange.practice(questions, requestId);
        var capture = new Capture();
        var solver = solver(capture, markdown -> syntheticQuizAnswer(requestId.toString()));
        String response = solver.answer(QuizExchange.instruction(), exchange.markdown());

        assertEquals("deepseek-flash", capture.model);
        assertEquals(QuizExchange.instruction(), capture.instruction);
        assertEquals(exchange.markdown(), capture.markdown);
        assertTrue(capture.markdown.lines().count() >= 12);
        assertTrue(capture.markdown.contains("A. 2 × 3"));
        assertTrue(capture.markdown.contains("v₀ = 2 m/s"));
        assertEquals(List.of("C", "AB", "14"), exchange.practiceSuggestions(response));
        assertEquals("9 m/s", questions.get(0).options().get(2));
        assertEquals(1, capture.calls.get());
    }

    @Test void syntheticMultilineFormulaAssignmentRoundTripsThroughExistingDecoder() throws Exception {
        UUID requestId = UUID.randomUUID();
        String requirements = """
                质量 m = 2 kg 的物块在光滑水平面上从静止开始运动。
                它受到水平恒力 F = 6 N，持续 t = 3 s。
                求加速度 a、末速度 v 与位移 s，列公式、代入并写明单位。""";
        String body = """
                由牛顿第二定律得 a = F/m = 6/2 = 3 m/s²。
                由运动学公式 v = at = 3 × 3 = 9 m/s。
                由 s = ½at² 得 s = ½ × 3 × 3² = 13.5 m。""";
        var exchange = new AssignmentExchange(requirements, requestId);
        var capture = new Capture();
        var solver = solver(capture, markdown -> assignmentAnswer(requestId(markdown),
                "牛顿第二定律与匀加速直线运动", body, List.of(), false));
        String response = solver.answer(AssignmentExchange.instruction(), exchange.markdown());
        var decoded = exchange.decode(response);

        assertEquals("牛顿第二定律与匀加速直线运动", decoded.title());
        assertEquals(body, decoded.body());
        assertTrue(decoded.warnings().isEmpty());
        assertFalse(decoded.needsReview());
        assertEquals("deepseek-flash", capture.model);
        assertEquals(AssignmentExchange.instruction(), capture.instruction);
        assertEquals(exchange.markdown(), capture.markdown);
        assertTrue(capture.markdown.lines().count() >= 6);
        assertTrue(capture.markdown.contains("F = 6 N"));
        assertEquals(1, capture.calls.get());
    }

    /** Synthetic provider envelope for one complete assistant choice with valid accounting. */
    static byte[] envelope(String content) {
        return envelope(content, "stop");
    }

    /** The finish reason is a parameter so negative tests can vary only that field. */
    static byte[] envelope(String content, String finishReason) {
        String body = """
                {"choices":[{"finish_reason":%s,"message":{"role":"assistant","content":%s}}],
                 "usage":{"prompt_tokens":120,"completion_tokens":40,"total_tokens":160}}
                """.formatted(JSON.toJson(finishReason), JSON.toJson(content));
        return body.getBytes(StandardCharsets.UTF_8);
    }

    static String requestId(String markdown) {
        String firstLine = markdown.lines().findFirst().orElseThrow();
        assertTrue(firstLine.startsWith("requestId: "), "missing requestId line");
        return UUID.fromString(firstLine.substring("requestId: ".length())).toString();
    }

    private static BackgroundSolver solver(Capture capture, Function<String, String> reply) {
        return new BackgroundSolver((model, instruction, markdown) -> {
            capture.calls.incrementAndGet();
            capture.model = model;
            capture.instruction = instruction;
            capture.markdown = markdown;
            return envelope(reply.apply(markdown));
        });
    }

    private static String practiceQuizAnswer(String requestId) {
        return practiceQuizAnswer(requestId, false);
    }

    private static String practiceQuizAnswer(String requestId, boolean reviewSecond) {
        JsonArray answers = new JsonArray();
        answers.add(select("Q1", "B"));
        answers.add(reviewSecond ? review("Q2") : write("Q2", "60"));
        return quizJson(requestId, answers);
    }

    private static String practiceQuizWithoutSecond(String requestId) {
        JsonArray answers = new JsonArray();
        answers.add(select("Q1", "B"));
        return quizJson(requestId, answers);
    }

    private static String syntheticQuizAnswer(String requestId) {
        JsonArray answers = new JsonArray();
        answers.add(select("Q1", "C"));
        answers.add(select("Q2", "A", "B"));
        answers.add(write("Q3", "14"));
        return quizJson(requestId, answers);
    }

    private static String quizJson(String requestId, JsonArray answers) {
        JsonObject json = new JsonObject();
        json.addProperty("version", 1);
        json.addProperty("requestId", requestId);
        json.add("answers", answers);
        return JSON.toJson(json);
    }

    private static String assignmentAnswer(String requestId, String title, String body,
                                           List<String> warnings, boolean needsReview) {
        JsonObject json = new JsonObject();
        json.addProperty("version", 1);
        json.addProperty("requestId", requestId);
        json.addProperty("title", title);
        json.addProperty("body", body);
        JsonArray list = new JsonArray();
        warnings.forEach(list::add);
        json.add("warnings", list);
        json.addProperty("needsReview", needsReview);
        return JSON.toJson(json);
    }

    private static JsonObject select(String question, String... letters) {
        JsonObject answer = new JsonObject();
        answer.addProperty("question", question);
        JsonArray choices = new JsonArray();
        for (String letter : letters) choices.add(letter);
        answer.add("choices", choices);
        return answer;
    }

    private static JsonObject write(String question, String text) {
        JsonObject answer = new JsonObject();
        answer.addProperty("question", question);
        answer.addProperty("text", text);
        return answer;
    }

    private static JsonObject review(String question) {
        JsonObject answer = new JsonObject();
        answer.addProperty("question", question);
        answer.addProperty("review", true);
        return answer;
    }

    private static String singleAnswer(UUID requestId, String letter) {
        JsonArray answers = new JsonArray();
        answers.add(select("Q1", letter));
        return quizJson(requestId.toString(), answers);
    }

    private record BadReply(String name, byte[] bytes) {}

    private static final class Capture {
        final AtomicInteger calls = new AtomicInteger();
        String model;
        String instruction;
        String markdown;
    }

    private static final class PracticeFixture implements AutoCloseable {
        final PracticeCampus campus;
        final RecordingPort port;
        final PluginCatalog catalog;

        PracticeFixture() {
            campus = new PracticeCampus(CLOCK);
            port = new RecordingPort(campus);
            catalog = new PluginCatalog(List.of(campus));
        }

        RawItem item(String localId) {
            return campus.pull(PracticeCampus.SOURCE, Optional.empty()).items().stream()
                    .filter(item -> item.key().localId().equals(localId)).findFirst().orElseThrow();
        }

        SubmissionPreparation preparation(BackgroundSolver solver) {
            return new SubmissionPreparation(catalog, port, solver, HtmlMaterial::render);
        }

        @Override public void close() {
            catalog.close();
        }
    }

    private static final class RecordingPort implements SubmissionPreparation.Port {
        final PracticeCampus campus;
        QuizDraft quizDraft;
        AssignmentExchange.Result assignmentDraft;

        RecordingPort(PracticeCampus campus) {
            this.campus = campus;
        }

        @Override public QuizInput.Target target(RawItem item) {
            return campus.target(item);
        }

        @Override public String requirements(RawItem item) {
            return campus.requirements(item);
        }

        @Override public BackgroundTasks.Preparation quiz(UUID operation, QuizDraft draft, Runnable guard) {
            quizDraft = draft;
            return campus.quiz(operation, draft, guard);
        }

        @Override public BackgroundTasks.Preparation assignment(UUID operation, RawItem item, String original,
                                                                 AssignmentExchange.Result draft, Runnable guard) {
            assignmentDraft = draft;
            return campus.assignment(operation, item, original, draft, guard);
        }
    }

    private static final class OrderedQuizPlugin implements QuizInput {
        private static final SourceKey SOURCE = new SourceKey("practice.ordered", "demo", "physics");
        final Target target = new Target(new ItemKey(SOURCE, "ordered-quiz"), 1, "attempt-ordered");
        private boolean reversed;

        void reverse() {
            reversed = !reversed;
        }

        @Override public Sheet read(Target requested) {
            if (!target.equals(requested)) throw new IllegalArgumentException("Unexpected quiz target");
            var choices = reversed
                    ? List.of(new Choice("o-9", "9 m/s"), new Choice("o-6", "6 m/s"), new Choice("o-2", "2 m/s"))
                    : List.of(new Choice("o-2", "2 m/s"), new Choice("o-6", "6 m/s"), new Choice("o-9", "9 m/s"));
            return new Sheet(target, List.of(new Question("q-speed", Kind.SINGLE,
                    "质量 m = 2 kg 的物块在光滑水平面上受恒力 F = 6 N，3 s 末速度是多少？", choices)));
        }

        @Override public String id() {
            return SOURCE.pluginId();
        }

        @Override public int apiMajor() {
            return API_MAJOR;
        }

        @Override public Origin origin() {
            return Origin.DEMO;
        }
    }
}
