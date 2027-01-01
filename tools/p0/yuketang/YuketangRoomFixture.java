import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;

import java.io.IOException;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

/** All data attributes below belong to the in-memory fixture; they are not claims about the live DOM. */
final class YuketangRoomFixture {
    private static final Instant START = Instant.parse("2026-03-02T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(START, ZoneOffset.UTC);
    private static final YuketangLesson.Slot SLOT = new YuketangLesson.Slot(
            "示例课程", "示例班", START, START.plusSeconds(3300));
    private static final String MARKUP = """
            <meta charset="utf-8">
            <main data-account="sample" data-room="lesson" data-class="示例班">
                <h1>示例课程</h1>
                <p role="status">进入课堂</p>
                <section aria-label="其他人的进度">已提交 已签到</section>
                <article data-question="first" data-kind="随堂题">
                    <p>示例活动</p>
                    <button onclick="this.disabled=true;this.nextElementSibling.textContent='提交成功'">选项</button>
                    <output></output>
                </article>
                <article data-question="earlier" data-kind="随堂题" hidden>
                    <button disabled>选项</button><output>已提交</output>
                </article>
            </main>
            """;

    private static YuketangLesson.Question read(Locator card, String lesson) {
        var kind = switch (card.getAttribute("data-kind")) {
            case "随堂题" -> YuketangLesson.Activity.IN_CLASS;
            case "考试" -> YuketangLesson.Activity.EXAM;
            case "课后作业" -> YuketangLesson.Activity.HOMEWORK;
            default -> YuketangLesson.Activity.OTHER;
        };
        var receipt = YuketangLesson.submission(card.locator("output:visible").allInnerTexts());
        return new YuketangLesson.Question(lesson, card.getAttribute("data-question"), kind,
                START.plusSeconds(30), card.getByRole(AriaRole.BUTTON).isEnabled(), receipt);
    }

    private static YuketangQuestionGuard.Snapshot observe(Page page) {
        var room = page.locator("main:visible");
        var key = room.getAttribute("data-room");
        var unit = new YuketangLesson.Card(room.getByRole(AriaRole.HEADING).innerText(),
                room.getAttribute("data-class"), true, true, key);
        var access = YuketangWatch.hasPrompt(page)
                ? YuketangLesson.Access.BLOCKED : YuketangLesson.Access.READY;
        var view = new YuketangLesson.View(access, List.of(unit));
        var cards = room.locator("article:visible").all().stream().map(card -> read(card, key)).toList();
        return new YuketangQuestionGuard.Snapshot(room.getAttribute("data-account"), START, view, cards);
    }

    static void run(Page page) throws IOException {
        if (!"about:blank".equals(page.url())) throw new IllegalStateException("Fixture only");
        var directory = Files.createTempDirectory("qc-room-");
        try {
            var ledger = new YuketangAttemptLedger(directory);
            var guard = new YuketangQuestionGuard("sample", CLOCK, SLOT, ledger);
            page.setContent(MARKUP);
            var q = observe(page).visible().getFirst();
            YuketangFixture.require(q.receipt() == YuketangLesson.Receipt.UNKNOWN, "foreign or hidden receipts");
            var personal = page.locator("main > p[role=status]");
            YuketangFixture.require(YuketangLesson.attendance(personal.allInnerTexts())
                    == YuketangLesson.Receipt.UNKNOWN, "entry alone is not attendance");
            personal.evaluate("e => e.textContent='签到成功'");
            YuketangFixture.require(YuketangLesson.attendance(personal.allInnerTexts())
                    == YuketangLesson.Receipt.CONFIRMED, "scoped personal receipt");

            page.setContent(MARKUP.replace("sample", "other"));
            YuketangFixture.require(guard.prepare(q, observe(page)) == YuketangQuestionGuard.Result.SKIP,
                    "account changed during reconnect");
            page.setContent(MARKUP.replace("data-account", "data-unverified"));
            YuketangFixture.require(guard.prepare(q, observe(page)) == YuketangQuestionGuard.Result.SKIP,
                    "account on resumed page unconfirmed");
            page.setContent(MARKUP.replace("示例班", "其他班"));
            YuketangFixture.require(guard.prepare(q, observe(page)) == YuketangQuestionGuard.Result.SKIP,
                    "changed class");
            page.setContent(MARKUP + "<div role='dialog'>验证</div>");
            YuketangFixture.require(guard.prepare(q, observe(page)) == YuketangQuestionGuard.Result.SKIP,
                    "dialog interrupts a ready room");
            page.setContent(MARKUP + "<div role='alertdialog'>验证</div>");
            YuketangFixture.require(guard.prepare(q, observe(page)) == YuketangQuestionGuard.Result.SKIP,
                    "alert dialog interrupts a ready room");
            page.setContent(MARKUP + "<p>请重新登录</p>");
            YuketangFixture.require(guard.prepare(q, observe(page)) == YuketangQuestionGuard.Result.SKIP,
                    "relogin prompt interrupts a ready room");
            page.setContent(MARKUP.replace("first", "next"));
            YuketangFixture.require(guard.prepare(q, observe(page)) == YuketangQuestionGuard.Result.SKIP,
                    "question changed between reads");
            for (String type : List.of("考试", "课后作业", "未知活动")) {
                page.setContent(MARKUP.replace("随堂题", type));
                YuketangFixture.require(guard.prepare(q, observe(page)) == YuketangQuestionGuard.Result.SKIP,
                        "activity out of scope");
            }
            page.setContent(MARKUP.replace(" hidden", ""));
            YuketangFixture.require(guard.prepare(q, observe(page)) == YuketangQuestionGuard.Result.SKIP,
                    "two simultaneous panels");

            page.setContent(MARKUP);
            var decision = guard.prepare(q, observe(page));
            YuketangFixture.require(decision == YuketangQuestionGuard.Result.RESERVED, "first simulated selection");
            page.getByRole(AriaRole.BUTTON).click();
            var result = observe(page);
            YuketangFixture.require(result.visible().getFirst().receipt() == YuketangLesson.Receipt.CONFIRMED,
                    "selection already caused synthetic acknowledgement");
            YuketangFixture.require(guard.prepare(q, result) == YuketangQuestionGuard.Result.VERIFY_ONLY,
                    "never submit twice");
            page.setContent(MARKUP);
            var restarted = new YuketangQuestionGuard("sample", CLOCK, SLOT, new YuketangAttemptLedger(directory));
            YuketangFixture.require(restarted.prepare(q, observe(page)) == YuketangQuestionGuard.Result.VERIFY_ONLY,
                    "stale unsubmitted page after restart");
        } finally {
            try (var files = Files.list(directory)) {
                for (var path : files.toList()) Files.delete(path);
            }
            Files.delete(directory);
        }
    }
}
