package org.quietcampus.mooc;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizInput;
import org.quietcampus.api.QuizRehearsal;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.quietcampus.api.QuizInput.Kind;
import static org.quietcampus.api.QuizInput.Question;

class OfflineSubmissionTest {
    private static final SourceKey SOURCE = new SourceKey("mooc", "demo", "sample13");
    private static final ItemKey ITEM = new ItemKey(SOURCE, "quiz-13");
    private static final QuizInput.Target TARGET = new QuizInput.Target(ITEM, 3, "copy-13");
    private static final UUID REQUEST_ID = UUID.fromString("13000000-0000-4000-8000-000000000001");
    private static final UUID OTHER_REQUEST = UUID.fromString("13000000-0000-4000-8000-000000000002");
    private static final UUID OPERATION = UUID.fromString("13000000-0000-4000-8000-000000001001");
    private static final UUID OTHER_OPERATION = UUID.fromString("13000000-0000-4000-8000-000000001002");
    private static final UUID THIRD_OPERATION = UUID.fromString("13000000-0000-4000-8000-000000001003");

    private static final List<Question> QUESTIONS = List.of(
            new Question("q7", Kind.SINGLE, "二加三等于多少？", List.of(
                    new QuizInput.Choice("v8", "四"), new QuizInput.Choice("v1", "五"))),
            new Question("q2", Kind.MULTIPLE, "选出偶数。", List.of(
                    new QuizInput.Choice("c6", "二"), new QuizInput.Choice("c4", "三"),
                    new QuizInput.Choice("c1", "四"))),
            new Question("q9", Kind.FILL, "一分钟有多少秒？", List.of()),
            new Question("q1", Kind.OPEN, "写出路程关系。", List.of()));
    private static final QuizInput.Sheet SHEET = new QuizInput.Sheet(TARGET, QUESTIONS);
    private static final QuizDraft DRAFT = new QuizDraft(REQUEST_ID, SHEET, List.of(
            new QuizDraft.Select("q7", List.of("v1")),
            new QuizDraft.Select("q2", List.of("c6", "c1")),
            new QuizDraft.Write("q9", "60"),
            new QuizDraft.Write("q1", "路程等于速度乘时间。")));

    private static final String REQUIREMENT = "用一句话写出匀速直线运动的路程关系。";
    private static final String ANSWER_TEXT = "路程等于速度乘时间。";
    private static final String LONG_TEXT = "第一段：路程等于速度乘时间。\n"
            + "第二段：三乘四等于十二；< > & 按原文保留。\n"
            + "第三段：" + "继续写出匀速直线运动的关系。".repeat(110) + "\n末行。";
    private static final QuizInput.Target TEXT_TARGET = new QuizInput.Target(
            new ItemKey(SOURCE, "work-13"), 3, "text-13");
    private static final QuizInput.Sheet TEXT_SHEET = new QuizInput.Sheet(TEXT_TARGET, List.of(
            new Question("answer", Kind.OPEN, REQUIREMENT, List.of())));

    private static Playwright driver;
    private static Browser browser;

    @BeforeAll
    static void open() {
        driver = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        browser = driver.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome")
                .setHeadless(true).setArgs(List.of("--disable-background-networking", "--disable-sync")));
    }

    @AfterAll
    static void close() {
        if (browser != null) browser.close();
        if (driver != null) driver.close();
    }

    @BeforeEach
    void resetPlatform() {
        OfflineReceiptFixture.reset();
    }

    @Test
    void fourAnswersAreReadBackFromControlsAndSubmittedOnce() throws Exception {
        var platform = OfflineReceiptFixture.shared();
        assertNotEquals(OPERATION, REQUEST_ID);
        try (var offline = new OfflineSubmission(browser, SHEET)) {
            assertEquals(0, offline.writes());
            assertEquals(0, offline.submissions());
            assertEquals(0, offline.requests());

            assertEquals(ActionOutput.Outcome.CONFIRMED, offline.submit(OPERATION, DRAFT));
            assertEquals(5, offline.writes());
            assertEquals(1, offline.submissions());
            assertEquals(0, offline.requests());

            var controls = offline.readback();
            assertEquals(7, controls.size());
            assertEquals("", controls.get(new MoocRehearsal.Field("q7", "v8")));
            assertEquals("1", controls.get(new MoocRehearsal.Field("q7", "v1")));
            assertEquals("1", controls.get(new MoocRehearsal.Field("q2", "c6")));
            assertEquals("", controls.get(new MoocRehearsal.Field("q2", "c4")));
            assertEquals("1", controls.get(new MoocRehearsal.Field("q2", "c1")));
            assertEquals("60", controls.get(new MoocRehearsal.Field("q9", "")));
            assertEquals("路程等于速度乘时间。", controls.get(new MoocRehearsal.Field("q1", "")));
            assertEquals(3, controls.values().stream().filter("1"::equals).count());
            assertEquals(2, controls.entrySet().stream()
                    .filter(e -> e.getKey().option().isEmpty() && !e.getValue().isEmpty()).count());

            var submission = platform.find(OPERATION).orElseThrow();
            assertEquals(new OfflineReceiptFixture.Submission(OPERATION, TARGET, REQUEST_ID, DRAFT, controls),
                    submission.submission());
            assertEquals(ActionOutput.Outcome.CONFIRMED, submission.outcome());
            assertEquals(1, platform.received());
            assertEquals(1, platform.records());

            var receipt = offline.lookup(OPERATION).orElseThrow();
            assertEquals(new OfflineSubmission.Receipt(OPERATION, TARGET, REQUEST_ID,
                    ActionOutput.Outcome.CONFIRMED), receipt);
            assertEquals(1, platform.lookups());
            assertEquals(1, offline.submissions());
            assertEquals(0, offline.requests());
        }
        assertEquals(1, OfflineReceiptFixture.shared().records());
    }

    @Test
    void droppedResponseReopensWithLookupOnlyAndNeverResubmits() throws Exception {
        var platform = OfflineReceiptFixture.shared();
        platform.loseResponse(OPERATION);
        try (var first = new OfflineSubmission(browser, SHEET)) {
            assertEquals(ActionOutput.Outcome.UNKNOWN, first.submit(OPERATION, DRAFT));
            assertEquals(1, first.submissions());
            assertEquals(5, first.writes());
            assertEquals(0, first.requests());
        }
        assertEquals(1, platform.received());
        assertEquals(1, platform.records());
        assertEquals(0, platform.lookups());
        assertEquals(ActionOutput.Outcome.CONFIRMED, platform.find(OPERATION).orElseThrow().outcome());

        try (var reopened = new OfflineSubmission(browser, SHEET)) {
            assertEquals(0, reopened.submissions());
            assertEquals(0, reopened.writes());
            assertEquals(0, reopened.requests());
            var receipt = reopened.lookup(OPERATION).orElseThrow();
            assertEquals(OPERATION, receipt.operation());
            assertEquals(TARGET, receipt.target());
            assertEquals(REQUEST_ID, receipt.requestId());
            assertEquals(ActionOutput.Outcome.CONFIRMED, receipt.outcome());
            assertEquals(0, reopened.submissions());
            assertEquals(0, reopened.writes());
            assertEquals(0, reopened.requests());
            assertEquals(1, platform.received());
            assertEquals(1, platform.records());
            assertEquals(1, platform.lookups());
            assertEquals(receipt, reopened.lookup(OPERATION).orElseThrow());
        }
        assertEquals(1, platform.received());
        assertEquals(1, platform.records());
        assertEquals(2, platform.lookups());
    }

    @Test
    void rejectedAndUnknownOutcomesRemainDistinctFromConfirmation() throws Exception {
        var platform = OfflineReceiptFixture.shared();
        platform.plan(OTHER_OPERATION, ActionOutput.Outcome.REJECTED);
        platform.plan(THIRD_OPERATION, ActionOutput.Outcome.UNKNOWN);

        try (var rejected = new OfflineSubmission(browser, SHEET)) {
            assertEquals(ActionOutput.Outcome.REJECTED, rejected.submit(OTHER_OPERATION, DRAFT));
            var receipt = rejected.lookup(OTHER_OPERATION).orElseThrow();
            assertEquals(ActionOutput.Outcome.REJECTED, receipt.outcome());
        }
        try (var unknown = new OfflineSubmission(browser, SHEET)) {
            assertEquals(ActionOutput.Outcome.UNKNOWN, unknown.submit(THIRD_OPERATION, DRAFT));
            var receipt = unknown.lookup(THIRD_OPERATION).orElseThrow();
            assertEquals(ActionOutput.Outcome.UNKNOWN, receipt.outcome());
            assertTrue(unknown.lookup(UUID.randomUUID()).isEmpty());
        }
        assertEquals(2, platform.received());
        assertEquals(2, platform.records());
        assertEquals(ActionOutput.Outcome.REJECTED, platform.find(OTHER_OPERATION).orElseThrow().outcome());
        assertEquals(ActionOutput.Outcome.UNKNOWN, platform.find(THIRD_OPERATION).orElseThrow().outcome());
    }

    @Test
    void duplicateOperationKeepsOneRecordAndChangedContentCannotReplaceIt() throws Exception {
        var platform = OfflineReceiptFixture.shared();
        try (var first = new OfflineSubmission(browser, SHEET)) {
            assertEquals(ActionOutput.Outcome.CONFIRMED, first.submit(OPERATION, DRAFT));
        }
        var saved = platform.find(OPERATION).orElseThrow();
        try (var duplicate = new OfflineSubmission(browser, SHEET)) {
            assertEquals(ActionOutput.Outcome.CONFIRMED, duplicate.submit(OPERATION, DRAFT));
            assertEquals(1, duplicate.submissions());
            assertEquals(5, duplicate.writes());
            assertEquals(0, duplicate.requests());
        }
        assertEquals(2, platform.received());
        assertEquals(1, platform.records());
        assertEquals(saved, platform.find(OPERATION).orElseThrow());

        var changedValues = new ArrayList<QuizDraft.Value>(DRAFT.values());
        changedValues.set(0, new QuizDraft.Select("q7", List.of("v8")));
        var changed = new QuizDraft(REQUEST_ID, SHEET, changedValues);
        try (var conflicting = new OfflineSubmission(browser, SHEET)) {
            assertThrows(IllegalStateException.class, () -> conflicting.submit(OPERATION, changed));
            assertEquals(0, conflicting.requests());
        }
        assertEquals(3, platform.received());
        assertEquals(1, platform.records());
        assertEquals(saved, platform.find(OPERATION).orElseThrow());
    }

    @Test
    void receiptIdentityMustMatchOperationTargetAndRequestId() throws Exception {
        var platform = OfflineReceiptFixture.shared();
        try (var original = new OfflineSubmission(browser, SHEET)) {
            assertEquals(ActionOutput.Outcome.CONFIRMED, original.submit(OPERATION, DRAFT));
        }
        try (var reader = new OfflineSubmission(browser, SHEET)) {
            var receipt = reader.lookup(OPERATION).orElseThrow();
            assertTrue(validFor(receipt, OPERATION, TARGET, REQUEST_ID));
            assertFalse(validFor(receipt, OTHER_OPERATION, TARGET, REQUEST_ID));
            assertFalse(validFor(receipt, OPERATION, TARGET, OTHER_REQUEST));
        }

        var wrongRequest = new QuizDraft(OTHER_REQUEST, SHEET, DRAFT.values());
        try (var conflicting = new OfflineSubmission(browser, SHEET)) {
            assertThrows(IllegalStateException.class, () -> conflicting.submit(OPERATION, wrongRequest));
            var receipt = conflicting.lookup(OPERATION).orElseThrow();
            assertFalse(validFor(receipt, OPERATION, TARGET, OTHER_REQUEST));
            assertTrue(validFor(receipt, OPERATION, TARGET, REQUEST_ID));
        }

        var otherSource = new SourceKey("mooc", "other", "sample13");
        var otherItem = new ItemKey(otherSource, "quiz-13");
        var otherTarget = new QuizInput.Target(otherItem, 3, "copy-13");
        var otherSheet = new QuizInput.Sheet(otherTarget, QUESTIONS);
        var otherDraft = new QuizDraft(REQUEST_ID, otherSheet, DRAFT.values());
        try (var conflicting = new OfflineSubmission(browser, otherSheet)) {
            assertThrows(IllegalStateException.class, () -> conflicting.submit(OPERATION, otherDraft));
            var receipt = conflicting.lookup(OPERATION).orElseThrow();
            assertEquals(TARGET, receipt.target());
            assertFalse(validFor(receipt, OPERATION, otherTarget, REQUEST_ID));
            assertTrue(validFor(receipt, OPERATION, TARGET, REQUEST_ID));
        }
        assertEquals(3, platform.received());
        assertEquals(1, platform.records());
        assertEquals(TARGET, platform.find(OPERATION).orElseThrow().submission().target());
    }

    @Test
    void staleReorderedOrIncompleteDraftStopsBeforeAnyWriteOrDispatch() throws Exception {
        var platform = OfflineReceiptFixture.shared();
        var otherSource = new SourceKey("mooc", "other", "sample13");
        rejected(new QuizInput.Sheet(new QuizInput.Target(new ItemKey(otherSource, "quiz-13"), 3, "copy-13"),
                QUESTIONS), DRAFT);
        rejected(new QuizInput.Sheet(new QuizInput.Target(ITEM, 4, "copy-13"), QUESTIONS), DRAFT);
        rejected(new QuizInput.Sheet(new QuizInput.Target(ITEM, 3, "copy-14"), QUESTIONS), DRAFT);

        var reorderedQuestions = new ArrayList<>(QUESTIONS);
        java.util.Collections.reverse(reorderedQuestions);
        rejected(new QuizInput.Sheet(TARGET, reorderedQuestions), DRAFT);
        var first = QUESTIONS.getFirst();
        var reorderedChoices = new ArrayList<>(QUESTIONS);
        reorderedChoices.set(0, new Question(first.id(), first.kind(), first.prompt(), first.choices().reversed()));
        rejected(new QuizInput.Sheet(TARGET, reorderedChoices), DRAFT);
        var changedPrompt = new ArrayList<>(QUESTIONS);
        changedPrompt.set(0, new Question(first.id(), first.kind(), "改过的题干", first.choices()));
        rejected(new QuizInput.Sheet(TARGET, changedPrompt), DRAFT);

        var incompleteValues = new ArrayList<QuizDraft.Value>(DRAFT.values());
        incompleteValues.set(3, new QuizDraft.Review("q1"));
        rejected(SHEET, new QuizDraft(REQUEST_ID, SHEET, incompleteValues));

        assertEquals(0, platform.received());
        assertEquals(0, platform.records());
        assertEquals(0, platform.lookups());
    }

    @Test
    void assignmentTextKeepsReviewedOriginalAndExactLongMultilineReadback() throws Exception {
        assertTrue(LONG_TEXT.length() > 1500 && LONG_TEXT.length() < 2000);
        try (var text = new LocalTextCopy(browser, assignmentHtml(4096), false)) {
            assertTrue(text.targetMatches());
            var reviewed = text.requirements();
            assertEquals(REQUIREMENT, reviewed);
            fillText(text, reviewed, LONG_TEXT);
            assertEquals(REQUIREMENT, text.requirements());
            assertEquals(LONG_TEXT, text.answer());
            assertEquals(1, text.writes());
            assertEquals(0, text.requests());
        }

        var changed = assignmentHtml(4096).replace(REQUIREMENT, "用两句话写出匀速直线运动的路程关系。");
        try (var text = new LocalTextCopy(browser, changed, false)) {
            assertTrue(text.targetMatches());
            assertNotEquals(REQUIREMENT, text.requirements());
            assertThrows(InputFailure.class, () -> fillText(text, REQUIREMENT, ANSWER_TEXT));
            assertEquals(0, text.writes());
            assertEquals("", text.answer());
            assertEquals(0, text.requests());
        }
        assertEquals(0, OfflineReceiptFixture.shared().received());
        assertEquals(0, OfflineReceiptFixture.shared().records());
    }

    @Test
    void truncatedTextControlIsRejectedBeforeAnyDispatch() throws Exception {
        var proposed = "x".repeat(100);
        try (var text = new LocalTextCopy(browser, assignmentHtml(32), true)) {
            assertTrue(text.targetMatches());
            var draft = new QuizDraft(REQUEST_ID, TEXT_SHEET,
                    List.of(new QuizDraft.Write("answer", proposed)));
            var failure = assertThrows(InputFailure.class,
                    () -> QuizRehearsal.checked(new MoocRehearsal(REQUEST_ID, text), draft));
            assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
            assertEquals(1, text.writes());
            assertEquals(32, text.answer().length());
            assertEquals(proposed.substring(0, 32), text.answer());
            assertEquals(0, text.requests());
        }
        assertEquals(0, OfflineReceiptFixture.shared().received());
        assertEquals(0, OfflineReceiptFixture.shared().records());
    }

    private void rejected(QuizInput.Sheet fresh, QuizDraft draft) throws Exception {
        try (var offline = new OfflineSubmission(browser, fresh)) {
            var failure = assertThrows(InputFailure.class, () -> offline.submit(OPERATION, draft));
            assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
            assertEquals(0, offline.writes());
            assertEquals(0, offline.submissions());
            assertEquals(0, offline.requests());
        }
    }

    private static boolean validFor(OfflineSubmission.Receipt receipt, UUID operation,
                                    QuizInput.Target target, UUID requestId) {
        return operation.equals(receipt.operation()) && target.equals(receipt.target())
                && requestId.equals(receipt.requestId());
    }

    private static String assignmentHtml(int maxLength) {
        return """
                <!doctype html><meta charset="utf-8">
                <meta http-equiv="Content-Security-Policy"
                content="default-src 'none'; style-src 'unsafe-inline'; form-action 'none'; base-uri 'none'">
                <body><main data-plugin="mooc" data-account="demo" data-scope="sample13"
                data-item="work-13" data-revision="3" data-attempt="text-13">
                <section><div data-requirements>%s</div>
                <label for="answer">本地草稿</label>
                <textarea id="answer" name="answer" maxlength="%d"></textarea></section>
                <input id="pledge" type="checkbox" checked></main></body>
                """.formatted(REQUIREMENT, maxLength);
    }

    private static void fillText(LocalTextCopy text, String reviewed, String answer) throws Exception {
        if (!text.targetMatches() || !reviewed.equals(text.requirements())) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
        var draft = new QuizDraft(REQUEST_ID, TEXT_SHEET, List.of(new QuizDraft.Write("answer", answer)));
        assertEquals(new QuizRehearsal.Counts(1, 0), QuizRehearsal.checked(new MoocRehearsal(REQUEST_ID, text), draft));
        if (!reviewed.equals(text.requirements())) throw new InputFailure(InputFailure.Reason.INVALID_DATA);
    }

    /** Test-local assignment text exercise. It adds no public quiz or assignment protocol. */
    private static final class LocalTextCopy implements MoocRehearsal.Copy, AutoCloseable {
        private final BrowserContext context;
        private final Page page;
        private final Locator field;
        private final boolean typing;
        private int requests;
        private int writes;

        LocalTextCopy(Browser browser, String html, boolean typing) {
            this.typing = typing;
            context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                    .setJavaScriptEnabled(false).setAcceptDownloads(false)
                    .setServiceWorkers(ServiceWorkerPolicy.BLOCK));
            context.onRequest(request -> requests++);
            context.route("**/*", route -> route.abort());
            page = context.newPage();
            page.setDefaultTimeout(3000);
            page.setContent(html);
            field = page.locator("#answer");
        }

        @Override public MoocRehearsal.State scan() throws InputFailure {
            if (!"about:blank".equals(page.url()) || requests != 0 || page.locator("#answer").count() != 1
                    || !field.isVisible() || !field.isEditable() || !page.locator("#pledge").isChecked()) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            var values = new LinkedHashMap<MoocRehearsal.Field, String>();
            values.put(new MoocRehearsal.Field("answer", ""), field.inputValue());
            return new MoocRehearsal.State(TEXT_SHEET, values);
        }

        @Override public void change(MoocRehearsal.Field field, String value) {
            writes++;
            if (typing) this.field.pressSequentially(value);
            else this.field.fill(value);
        }

        boolean targetMatches() {
            return "mooc".equals(page.locator("main").getAttribute("data-plugin"))
                    && "demo".equals(page.locator("main").getAttribute("data-account"))
                    && "sample13".equals(page.locator("main").getAttribute("data-scope"))
                    && "work-13".equals(page.locator("main").getAttribute("data-item"))
                    && "3".equals(page.locator("main").getAttribute("data-revision"))
                    && "text-13".equals(page.locator("main").getAttribute("data-attempt"));
        }

        String requirements() {
            return page.locator("[data-requirements]").innerText();
        }

        String answer() {
            return field.inputValue();
        }

        int writes() {
            return writes;
        }

        int requests() {
            return requests;
        }

        @Override public void close() {
            try {
                assertEquals(0, requests);
                assertEquals("about:blank", page.url());
                assertEquals(0, page.locator("form, button, input[type=submit], script, a").count());
                assertTrue(page.locator("#pledge").isChecked());
            } finally {
                context.close();
            }
        }
    }
}
