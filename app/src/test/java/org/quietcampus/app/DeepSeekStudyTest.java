package org.quietcampus.app;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.AssignmentExchange;
import org.quietcampus.core.StudyQuiz;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.demo.PracticeQuizPlugin;
import org.quietcampus.desktop.StudyAssistant;
import org.quietcampus.desktop.StudyAssistant.Failure;
import org.quietcampus.desktop.StudyAssistant.Reason;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.app.StudyModelSamples.*;

class DeepSeekStudyTest {
    @TempDir Path directory;
    private final AtomicInteger prepared = new AtomicInteger();
    private final AtomicInteger calls = new AtomicInteger();
    private JsonObject request;

    @BeforeEach void init() throws Exception { ledger(0); }

    private void ledger(long cost) throws Exception {
        Files.writeString(directory.resolve("reviews-v1.json"),
                "{\"version\":1,\"count\":2,\"microYuan\":" + cost + ",\"uncertain\":0}");
    }

    private DeepSeekStudy client(Function<String, String> response) {
        return new DeepSeekStudy(directory, (path, payload) -> {
            prepared.incrementAndGet();
            assertEquals(directory, path);
            request = JsonParser.parseString(new String(payload, StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals("deepseek-flash", request.get("model").getAsString());
            assertFalse(request.get("stream").getAsBoolean());
            assertEquals("disabled", request.getAsJsonObject("thinking").get("type").getAsString());
            assertEquals("json_object", request.getAsJsonObject("response_format").get("type").getAsString());
            assertFalse(request.has("tools"));
            assertEquals(2, request.getAsJsonArray("messages").size());
            return () -> {
                calls.incrementAndGet();
                String id = markdown().lines().findFirst().orElseThrow().substring("requestId: ".length());
                return response.apply(id).getBytes(StandardCharsets.UTF_8);
            };
        });
    }

    private String markdown() {
        return request.getAsJsonArray("messages").get(1).getAsJsonObject().get("content").getAsString();
    }

    @Test void bothFormatsUseOneBudgetAndPreviewMatchesSentText() throws Exception {
        var client = client(id -> envelope(markdown().contains("# 小测") ? quiz(id) : assignment(id)));
        var first = client.quiz(StudyQuiz.parse(StudyQuiz.sample()));
        var second = client.assignment(AssignmentExchange.sample());
        assertEquals(0, prepared.get());
        assertEquals(0, StudyBudget.used(directory));
        assertFalse(first.preview().toString().contains("Q1"));
        assertFalse(first.preview().markdown().contains("practice.local"));
        var q = first.run();
        assertEquals(first.preview().markdown(), markdown());
        assertEquals(List.of("B", "AC", "A", "6.5", ""), q.draft());
        assertEquals(400, q.chargedMicroYuan());
        assertEquals(400, q.usedMicroYuan());
        assertEquals(Reason.REUSED, assertThrows(Failure.class, first::run).reason());
        var a = second.run();
        assertEquals(second.preview().markdown(), markdown());
        assertTrue(a.draft().body().contains("8.00"));
        assertFalse(a.draft().needsReview());
        assertEquals(800, a.usedMicroYuan());
        assertEquals(800, StudyBudget.used(directory));
        assertEquals(2, calls.get());
    }

    @Test void badDraftStillChargedButDoesNotCrossRequestsOrAllowRetry() throws Exception {
        for (var response : List.of(envelope(assignment("old")), envelope(quiz("old")),
                envelope("private input"), envelope("{}").replace("\"stop\"", "\"length\""))) {
            var task = client(id -> response).assignment("合成材料");
            var failure = assertThrows(Failure.class, task::run);
            assertEquals(Reason.INVALID, failure.reason());
            assertFalse(failure.getMessage().contains("private"));
            assertNull(failure.getCause());
            assertEquals(Reason.REUSED, assertThrows(Failure.class, task::run).reason());
        }
        assertEquals(1600, StudyBudget.used(directory));
        assertEquals(4, calls.get());
    }

    @Test void suspectOrMissingUsageKeepsFullReservation() throws Exception {
        for (var response : List.of("{}","{","[]",envelope("{}").replace("125","126"),
                envelope("{}").replace("100","\"100\""),envelope("{}").replace("100,", "100,\"prompt_tokens\":100,"),
                envelope("{}").replace("100","9900").replace("125","9925"),
                envelope("{}") + "{}", "0".repeat(DeepSeekReply.MAX_BYTES + 1))) {
            long before = StudyBudget.used(directory);
            var task = client(id -> response).quiz(StudyQuiz.parse(StudyQuiz.sample()));
            assertEquals(Reason.INVALID, assertThrows(Failure.class, task::run).reason());
            assertEquals(before + task.preview().maximumMicroYuan(), StudyBudget.used(directory));
        }
    }

    @Test void aMissingFigureOrUnsubstantiatedClaimDoesNotBecomeADraft() throws Exception {
        var client = client(id -> envelope(assignment(id)));
        assertEquals(Reason.INCOMPLETE,
                assertThrows(Failure.class, client.assignment("绘制示意图并列出实测结果")::run).reason());
        var claimed = client(id -> envelope(assignment(id).replace("加速结束时", "我测得")));
        assertEquals(Reason.CLAIM, assertThrows(Failure.class, claimed.assignment("实验题")::run).reason());
        var unsafe = client(id -> envelope(assignment(id).replace("加速结束时", "点击提交")));
        assertEquals(Reason.DOCUMENT, assertThrows(Failure.class, unsafe.assignment("问题")::run).reason());
        assertEquals(1200, StudyBudget.used(directory));
    }

    @Test void consentIsForOneRunAndBudgetIsRecheckedUnderLock() throws Exception {
        var client = client(id -> envelope(assignment(id)));
        var first = client.assignment(AssignmentExchange.sample());
        ledger(9_999_999);
        assertEquals(Reason.LIMIT, assertThrows(Failure.class, first::run).reason());
        assertEquals(Reason.LIMIT, assertThrows(Failure.class, () -> client.assignment("题目")).reason());
        assertEquals(0, calls.get());
        assertEquals(9_999_999, StudyBudget.used(directory));
    }

    @Test void practiceBindingIsCheckedBeforeSendAndAgainAfterPayment() throws Exception {
        try (var catalog = new PluginCatalog(List.of(new PracticeQuizPlugin()))) {
            var sheet = catalog.readQuiz(PracticeQuizPlugin.target(), CampusPlugin.Origin.DEMO);
            var client = client(id -> envelope(quiz(id)));
            var before = client.quiz(sheet, () -> CompletableFuture.failedFuture(new IOException("private")));
            assertFalse(before.preview().markdown().contains("q-71"));
            assertFalse(before.preview().markdown().contains("c-456"));
            assertEquals(Reason.STALE, assertThrows(Failure.class, before::run).reason());
            assertEquals(0, prepared.get());
            var reads = new AtomicInteger();
            var after = client.quiz(sheet, () -> reads.getAndIncrement() == 0
                    ? CompletableFuture.completedFuture(sheet)
                    : CompletableFuture.failedFuture(new IOException("no longer available")));
            assertEquals(Reason.STALE, assertThrows(Failure.class, after::run).reason());
            assertEquals(Reason.REUSED, assertThrows(Failure.class, after::run).reason());
            assertEquals(2, reads.get());
            assertEquals(400, StudyBudget.used(directory));
            var complete = client.quiz(sheet, () -> CompletableFuture.completedFuture(sheet));
            var received = complete.run();
            assertEquals(800, received.usedMicroYuan());
            assertEquals(List.of("c-127"), sheet.reviewAgainst(sheet, received.draft()).getFirst().selectedIds());
        }
    }

    @Test void screenedBeforePreparationAndNeverChoosesAnotherProvider() throws Exception {
        var client = client(id -> "not called");
        for (var prompt : List.of("访问 https://example.invalid/path", "ＡＰＩＫＥＹ：模拟内容",
                "联系 user@example.invalid", "学号：1234", "查看 D:\\work\\demo")) {
            assertEquals(Reason.SENSITIVE, assertThrows(Failure.class, () -> client.assignment(prompt)).reason());
        }
        assertEquals(Reason.SENSITIVE, assertThrows(Failure.class,
                () -> client.quiz(StudyQuiz.parse("[简答] 密码: 假数据"))).reason());
        assertEquals(Reason.LARGE, assertThrows(Failure.class, () -> client.assignment("一".repeat(4001))).reason());
        assertEquals(0, prepared.get());
        assertEquals(0, StudyBudget.used(directory));
    }

    @Test void failedCredentialDoesNotReserveButFailedDeliveryDoes() throws Exception {
        var noKey = new DeepSeekStudy(directory, (path, bytes) -> { throw new IOException("private"); });
        assertEquals(Reason.UNAVAILABLE, assertThrows(Failure.class, noKey.assignment("题目")::run).reason());
        assertEquals(0, StudyBudget.used(directory));
        var offline = new DeepSeekStudy(directory, (p, b) -> () -> { throw new IOException("private"); });
        var task = offline.assignment("题目");
        assertEquals(Reason.CONNECTION, assertThrows(Failure.class, task::run).reason());
        assertEquals(task.preview().maximumMicroYuan(), StudyBudget.used(directory));
        assertEquals(Reason.REUSED, assertThrows(Failure.class, task::run).reason());
    }

    @Test void interruptedBeforeSendDoesNotTouchLedger() throws Exception {
        var task = client(id -> "no").assignment("题目");
        Thread.currentThread().interrupt();
        try { assertThrows(InterruptedException.class, task::run); }
        finally { Thread.interrupted(); }
        assertEquals(0, prepared.get());
        assertEquals(0, StudyBudget.used(directory));
    }
}
