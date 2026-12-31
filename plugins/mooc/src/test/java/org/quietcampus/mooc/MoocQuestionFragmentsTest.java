package org.quietcampus.mooc;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.api.InputFailure.Reason.INVALID_DATA;

class MoocQuestionFragmentsTest {
    private static final SourceKey SOURCE = new SourceKey("mooc", "demo", "sample13");
    private static final ItemKey QUIZ = new ItemKey(SOURCE, "quiz-13");
    private static final ItemKey WORK = new ItemKey(SOURCE, "work-13");
    private static final QuizInput.Target QUIZ_TARGET = new QuizInput.Target(QUIZ, 3, "copy-13");
    private static final QuizInput.Target WORK_TARGET = new QuizInput.Target(WORK, 3, "text-13");
    private static final String COMMON_QUIZ = """
            <main data-plugin="mooc" data-account="demo" data-scope="sample13" data-item="quiz-13" data-revision="3" data-attempt="copy-13">
              <section data-q="q7" data-kind="SINGLE"><p data-prompt>二加三等于多少？</p><span data-choice="v8">四</span><span data-choice="v1">五</span></section>
              <section data-q="q2" data-kind="MULTIPLE"><p data-prompt>选出偶数。</p><span data-choice="c6">二</span><span data-choice="c4">三</span><span data-choice="c1">四</span></section>
              <section data-q="q9" data-kind="FILL"><p data-prompt>一分钟有多少秒？</p></section>
              <section data-q="q1" data-kind="OPEN"><p data-prompt>写出路程关系。</p></section>
            </main>
            """;
    private static final String COMMON_WORK = """
            <main data-plugin="mooc" data-account="demo" data-scope="sample13" data-item="work-13" data-revision="3" data-attempt="text-13">
              <div data-requirements>用一句话写出匀速直线运动的路程关系。</div>
            </main>
            """;

    private static Playwright driver;
    private static Browser browser;

    @BeforeAll static void open() {
        driver = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        browser = driver.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome")
                .setHeadless(true).setArgs(List.of("--disable-background-networking", "--disable-sync",
                        "--disable-extensions")));
    }

    @AfterAll static void close() {
        if (browser != null) browser.close();
        if (driver != null) driver.close();
    }

    @Test void attemptWaitSeparatesHiddenNativeInputsFromVisibleChoicesAndFrames() {
        try (var offline = new OfflinePage("""
                <div class="j-title j-richTxt">合成题干<svg></svg></div>
                <label><input type=radio hidden>甲</label><input type=radio hidden id=b><label for=b>乙</label>
                <input type=radio hidden><iframe srcdoc="<input type=radio>"></iframe>
                """)) {
            var page = offline.page;
            assertEquals(0, page.locator("input[type=radio]:visible").count());
            assertEquals(MoocExercise.Arrival.READY, MoocExercise.arrival(page));
            var counts = new java.util.HashMap<String, Integer>();
            MoocExercisePaper.describe(page, "", counts::put);
            assertEquals(3, counts.get("RADIOS"));
            assertEquals(0, counts.get("VISIBLE_RADIOS"));
            assertEquals(2, counts.get("HIDDEN_LABELED"));
            assertEquals(1, counts.get("FRAMES"));
            assertEquals(1, counts.get("MEDIA"));
            assertEquals(0, page.locator(":checked").count());
            page.setContent("<button>登录/注册</button>");
            assertEquals(MoocExercise.Arrival.LOGIN, MoocExercise.arrival(page));
            page.setContent("<dialog open>确认</dialog>");
            assertEquals(MoocExercise.Arrival.DIALOG, MoocExercise.arrival(page));
            page.setContent("<p>安全验证</p><input type=radio>");
            assertEquals(MoocExercise.Arrival.CHALLENGE, MoocExercise.arrival(page));
            page.setContent("<iframe></iframe>");
            assertEquals(MoocExercise.Arrival.WAIT, MoocExercise.arrival(page));
            for (String blocker : List.of("本次计分", "诚信承诺", "限时作答", "<iframe></iframe>")) {
                page.setContent("<h1>合成标题</h1>" + blocker);
                var paper = new MoocExercisePaper(page, QUIZ_TARGET, "合成标题", (k,v) -> fail());
                invalid(paper::verifyDocument);
            }
            assertEquals(0, offline.requests.get());
        }
    }

    @Test void commonFixturePreservesQuestionOrderStableIdsAndExactPlainText() throws Exception {
        try (var offline = new OfflinePage(COMMON_QUIZ)) {
            var sheet = MoocQuestionFragments.read(offline.page, QUIZ_TARGET);
            assertEquals(QUIZ_TARGET, sheet.target());
            assertEquals(List.of("q7", "q2", "q9", "q1"),
                    sheet.questions().stream().map(QuizInput.Question::id).toList());
            assertEquals(List.of(QuizInput.Kind.SINGLE, QuizInput.Kind.MULTIPLE,
                    QuizInput.Kind.FILL, QuizInput.Kind.OPEN),
                    sheet.questions().stream().map(QuizInput.Question::kind).toList());

            var q7 = sheet.questions().get(0);
            assertEquals("二加三等于多少？", q7.prompt());
            assertEquals(List.of("v8", "v1"), q7.choices().stream().map(QuizInput.Choice::id).toList());
            assertEquals(List.of("四", "五"), q7.choices().stream().map(QuizInput.Choice::text).toList());
            var q2 = sheet.questions().get(1);
            assertEquals("选出偶数。", q2.prompt());
            assertEquals(List.of("c6", "c4", "c1"), q2.choices().stream().map(QuizInput.Choice::id).toList());
            assertEquals(List.of("二", "三", "四"),
                    q2.choices().stream().map(QuizInput.Choice::text).toList());
            assertEquals("一分钟有多少秒？", sheet.questions().get(2).prompt());
            assertTrue(sheet.questions().get(2).choices().isEmpty());
            assertEquals("写出路程关系。", sheet.questions().get(3).prompt());
            assertTrue(sheet.questions().get(3).choices().isEmpty());

            var material = new StringBuilder();
            for (var question : sheet.questions()) {
                material.append(question.prompt());
                for (var choice : question.choices()) material.append(choice.text());
            }
            assertFalse(material.toString().contains("copy-13"));
            assertFalse(material.toString().contains("quiz-13"));
            assertFalse(material.toString().contains("sample13"));
            assertFalse(material.toString().contains("data-"));
            assertFalse(material.toString().contains("http"));
            assertEquals(0, offline.requests.get());
            assertEquals("about:blank", offline.page.url());
        }
    }

    @Test void requirementsUseInnerHtmlOnlyAndRejectMismatchedTarget() throws Exception {
        try (var offline = new OfflinePage(COMMON_WORK)) {
            assertEquals("用一句话写出匀速直线运动的路程关系。",
                    MoocQuestionFragments.requirements(offline.page, WORK_TARGET));
            invalid(() -> MoocQuestionFragments.requirements(offline.page, QUIZ_TARGET));
            assertEquals(0, offline.requests.get());
            assertEquals("about:blank", offline.page.url());
        }
    }

    @Test void rootIdentityRevisionAndAttemptAreCheckedExactly() throws Exception {
        try (var offline = new OfflinePage(COMMON_QUIZ)) {
            var wrongTargets = List.of(
                    new QuizInput.Target(new ItemKey(
                            new SourceKey("other", "demo", "sample13"), "quiz-13"), 3, "copy-13"),
                    new QuizInput.Target(new ItemKey(
                            new SourceKey("mooc", "other", "sample13"), "quiz-13"), 3, "copy-13"),
                    new QuizInput.Target(new ItemKey(
                            new SourceKey("mooc", "demo", "other"), "quiz-13"), 3, "copy-13"),
                    new QuizInput.Target(new ItemKey(SOURCE, "other-13"), 3, "copy-13"),
                    new QuizInput.Target(QUIZ, 4, "copy-13"),
                    new QuizInput.Target(QUIZ, 3, "copy-other"));
            for (var wrong : wrongTargets) {
                invalid(() -> MoocQuestionFragments.read(offline.page, wrong));
            }
            invalid(() -> MoocQuestionFragments.read(offline.page, null));
            invalid(() -> MoocQuestionFragments.read(null, QUIZ_TARGET));
            invalid(() -> MoocQuestionFragments.requirements(offline.page, null));
            invalid(() -> MoocQuestionFragments.requirements(null, QUIZ_TARGET));
        }
        try (var duplicateRoot = new OfflinePage(COMMON_QUIZ.replace("</main>", "</main><main></main>"))) {
            invalid(() -> MoocQuestionFragments.read(duplicateRoot.page, QUIZ_TARGET));
        }
        try (var noRoot = new OfflinePage("<body><p>合成题面</p></body>")) {
            invalid(() -> MoocQuestionFragments.read(noRoot.page, QUIZ_TARGET));
        }
    }

    @Test void hiddenAnswersControlsScriptsAndZeroWidthMarksDoNotEnterMaterial() throws Exception {
        String html = quizPage("quiz-13", "copy-13", """
                <section data-q="q7" data-kind="SINGLE"><p data-prompt>可见题干<span hidden>隐藏答案A</span><span style="display:none">隐藏答案B</span><span data-answer="v1">隐藏答案C</span><input type="hidden" value="v1"><script>隐藏答案D</script>。</p><span data-choice="v1">五</span><span data-choice="v8">四</span><input type="radio" name="answer" value="v1" checked></section>
                """.replace("\n", "")
                + "<section data-q=\"lines\" data-kind=\"FILL\"><p data-prompt>第一行\n第二行&#x200B;结束</p></section>");
        try (var offline = new OfflinePage(html)) {
            var sheet = MoocQuestionFragments.read(offline.page, QUIZ_TARGET);
            assertEquals(List.of("q7", "lines"),
                    sheet.questions().stream().map(QuizInput.Question::id).toList());
            assertEquals("可见题干。", sheet.questions().get(0).prompt());
            assertEquals(List.of("v1", "v8"), sheet.questions().get(0).choices().stream()
                    .map(QuizInput.Choice::id).toList());
            assertEquals(List.of("五", "四"), sheet.questions().get(0).choices().stream()
                    .map(QuizInput.Choice::text).toList());
            assertEquals("第一行 第二行结束", sheet.questions().get(1).prompt());
            assertFalse(sheet.questions().get(0).prompt().contains("答案"));
            assertFalse(sheet.questions().get(0).prompt().contains("v1"));
            assertFalse(sheet.questions().get(0).prompt().contains("hidden"));
            assertFalse(sheet.questions().get(0).prompt().contains("script"));
            assertFalse(sheet.questions().get(1).prompt().contains("\u200B"));
            assertFalse(sheet.questions().get(1).prompt().contains("\n"));
            assertEquals(0, offline.requests.get());
        }
    }

    @Test void externalTargetsAreDroppedAndExplicitLatexRemainsAuthoritative() throws Exception {
        String html = quizPage("quiz-13", "copy-13",
                "<section data-q=\"q7\" data-kind=\"SINGLE\"><div data-prompt>"
                + "<p>阅读 <a href=\"https://example.invalid/private?token=SECRET\">国际单位</a> 后回答。</p>"
                + "<span data-latex=\"\\frac{a}{b}\">a/b</span>"
                + "<img src=\"data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==\" "
                + "alt=\"一个圆形被两条直线分割\">"
                + "<img src=\"data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==\" "
                + "alt=\"https://example.invalid/private.png\"></div>"
                + "<span data-choice=\"v1\"><span data-latex=\"\\frac{a}{b}\">a/b</span></span>"
                + "<span data-choice=\"v8\">其他</span></section>");
        try (var offline = new OfflinePage(html)) {
            var sheet = MoocQuestionFragments.read(offline.page, QUIZ_TARGET);
            String prompt = sheet.questions().get(0).prompt();
            assertTrue(prompt.contains("<a>国际单位</a>"));
            assertTrue(prompt.contains("<span data-latex=\"\\frac{a}{b}\"></span>"));
            assertTrue(prompt.contains("<img alt=\"一个圆形被两条直线分割\">"));
            assertTrue(prompt.contains("<img alt=\"\">"));
            assertFalse(prompt.contains("https"));
            assertFalse(prompt.contains("SECRET"));
            assertFalse(prompt.contains("example.invalid"));
            assertFalse(prompt.contains("token"));
            assertFalse(prompt.contains("href"));
            assertFalse(prompt.contains("data:image"));
            assertTrue(prompt.indexOf('\n') < 0 && prompt.indexOf('\r') < 0 && prompt.indexOf('\t') < 0);
            assertEquals("<span data-latex=\"\\frac{a}{b}\"></span>",
                    sheet.questions().get(0).choices().get(0).text());
            assertEquals("其他", sheet.questions().get(0).choices().get(1).text());
            assertFalse(sheet.questions().get(0).choices().get(0).text().contains("a/b"));
        }
    }

    @Test void mixedStemFormulaImageAndTrueFalseFixturesKeepSingleLineFragments() throws Exception {
        String html = quizPage("quiz-extra", "copy-extra", """
                <section data-q="f1" data-kind="SINGLE"><div data-prompt><p>已知 <span data-latex="\\frac{1}{2}mv^2">二分之一 m v 平方</span> 与 <span data-latex="\\sqrt{a^2+b^2}">根号</span>。</p><p>H<sub>2</sub>O 与 x<sup>2</sup>，并观察图。</p><div data-latex="s = v_0 t + \\frac{1}{2} a t^2">位移公式</div><img src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==" alt="一个物体沿光滑斜面下滑的示意图"></div><span data-choice="f1a"><span data-latex="\\frac{1}{2}mv^2">二分之一</span></span><span data-choice="f1b">图像乙 <img src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==" alt="一个开口向上的抛物线图像"> </span></section>
                <section data-q="tf1" data-kind="TRUE_FALSE"><p data-prompt>圆有四条边。</p><span data-choice="tf-t">正确</span><span data-choice="tf-f">错误</span></section>
                <section data-q="amb" data-kind="SINGLE"><p data-prompt>歧义公式 <span data-latex="\\href{javascript:alert(1)}{x}">x</span>。</p><span data-choice="amb-a">甲</span><span data-choice="amb-b">乙</span></section>
                <section data-q="missing" data-kind="FILL"><div data-prompt><p>第一段文字。</p><p>第二段文字。</p><img src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw=="></div></section>
                """);
        var target = new QuizInput.Target(new ItemKey(SOURCE, "quiz-extra"), 3, "copy-extra");
        try (var offline = new OfflinePage(html)) {
            var sheet = MoocQuestionFragments.read(offline.page, target);
            assertEquals(target, sheet.target());
            assertEquals(List.of("f1", "tf1", "amb", "missing"),
                    sheet.questions().stream().map(QuizInput.Question::id).toList());
            assertEquals(List.of(QuizInput.Kind.SINGLE, QuizInput.Kind.TRUE_FALSE,
                    QuizInput.Kind.SINGLE, QuizInput.Kind.FILL),
                    sheet.questions().stream().map(QuizInput.Question::kind).toList());

            var f1 = sheet.questions().get(0);
            assertEquals("<p>已知 <span data-latex=\"\\frac{1}{2}mv^2\"></span> 与 "
                    + "<span data-latex=\"\\sqrt{a^2+b^2}\"></span>。</p>"
                    + "<p>H<sub>2</sub>O 与 x<sup>2</sup>，并观察图。</p>"
                    + "<div data-latex=\"s = v_0 t + \\frac{1}{2} a t^2\"></div>"
                    + "<img alt=\"一个物体沿光滑斜面下滑的示意图\">", f1.prompt());
            assertFalse(f1.prompt().contains("二分之一 m v 平方"));
            assertFalse(f1.prompt().contains("位移公式"));
            assertEquals("<span data-latex=\"\\frac{1}{2}mv^2\"></span>", f1.choices().get(0).text());
            assertEquals("图像乙 <img alt=\"一个开口向上的抛物线图像\">",
                    f1.choices().get(1).text());

            var tf = sheet.questions().get(1);
            assertEquals(List.of("tf-t", "tf-f"), tf.choices().stream().map(QuizInput.Choice::id).toList());
            assertEquals(List.of("正确", "错误"), tf.choices().stream().map(QuizInput.Choice::text).toList());
            assertTrue(sheet.questions().get(2).prompt().contains(
                    "<span data-latex=\"\\href{javascript:alert(1)}{x}\"></span>"));
            assertEquals("<p>第一段文字。</p><p>第二段文字。</p><img alt=\"\">",
                    sheet.questions().get(3).prompt());
            assertFalse(sheet.questions().get(3).prompt().contains("data:image"));

            for (var question : sheet.questions()) {
                assertTrue(question.prompt().indexOf('\n') < 0);
                for (var choice : question.choices()) assertTrue(choice.text().indexOf('\n') < 0);
            }
        }
    }

    @Test void formulaBearingRequirementsUseTheSameFragmentRules() throws Exception {
        String html = """
                <main data-plugin="mooc" data-account="demo" data-scope="sample13" data-item="work-13" data-revision="3" data-attempt="text-13"><div data-requirements><p>说明 <span data-latex="s=vt">s=vt</span> 的图像。</p><img src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==" alt="一辆小车做匀速直线运动的示意图"></div></main>
                """;
        try (var offline = new OfflinePage(html)) {
            assertEquals("<p>说明 <span data-latex=\"s=vt\"></span> 的图像。</p>"
                            + "<img alt=\"一辆小车做匀速直线运动的示意图\">",
                    MoocQuestionFragments.requirements(offline.page, WORK_TARGET));
        }
    }

    @Test void partialSheetCannotLoseAnUnlabelledOrNestedQuestion() throws Exception {
        for (String mutated : List.of(COMMON_QUIZ.replace("data-choice=\"c1\"", "data-choice=\"c1\" hidden"),
                COMMON_QUIZ.replace("data-q=\"q9\"", ""),
                COMMON_QUIZ.replace("data-q=\"q9\"", "data-q=\"q9\" hidden"),
                COMMON_QUIZ.replace("<section data-q=\"q9\"", "<div><section data-q=\"q9\"")
                        .replace("秒？</p></section>", "秒？</p></section></div>"))) {
            try (var offline = new OfflinePage(mutated)) {
                invalid(() -> MoocQuestionFragments.read(offline.page, QUIZ_TARGET));
            }
        }
    }

    @Test void malformedIdentityKindsIdsAndUnsupportedVisibleMarkupFailClosed() throws Exception {
        var badSections = List.of(
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>甲</p></section>"
                        + "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>乙</p></section>",
                "<section data-q=\"q\" data-kind=\"SINGLE\"><p data-prompt>题</p>"
                        + "<span data-choice=\"v1\">甲</span><span data-choice=\"v1\">乙</span></section>",
                "<section data-q=\"q\" data-kind=\"SINGLE\"><p data-prompt>题</p>"
                        + "<span data-choice=\"a\">同</span><span data-choice=\"b\">同</span></section>",
                "<section data-q=\"q\" data-kind=\"SINGLE\"><p data-prompt>题</p>"
                        + "<span data-choice=\"a\">甲</span></section>",
                "<section data-q=\"q\" data-kind=\"TRUE_FALSE\"><p data-prompt>题</p>"
                        + "<span data-choice=\"a\">是</span><span data-choice=\"b\">否</span></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>题</p>"
                        + "<span data-choice=\"a\">甲</span></section>",
                "<section data-q=\"q\" data-kind=\"ESSAY\"><p data-prompt>题</p></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>甲</p><p data-prompt>乙</p></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt hidden>甲</p></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>看<math><mi>x</mi></math>。</p></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>看<span class=\"katex\">x</span>。</p></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>看<span data-latex=\"\">x</span>。</p></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><div data-prompt><p data-latex=\"x\">x</p></div></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>看 x<sup><b>2</b></sup>。</p></section>",
                "<section data-q=\"q\" data-kind=\"FILL\"><p data-prompt>题干&#x202E;内容</p></section>",
                "<section data-q=\" \" data-kind=\"FILL\"><p data-prompt>甲</p></section>",
                "<section data-q=\"q\"><p data-prompt>甲</p></section>");
        for (String sections : badSections) {
            try (var offline = new OfflinePage(quizPage("quiz-13", "copy-13", sections))) {
                invalid(() -> MoocQuestionFragments.read(offline.page, QUIZ_TARGET));
            }
        }
        try (var malformedRequirements = new OfflinePage("""
                <main data-plugin="mooc" data-account="demo" data-scope="sample13" data-item="work-13" data-revision="3" data-attempt="text-13"><div data-requirements><script>答案</script></div></main>
                """)) {
            invalid(() -> MoocQuestionFragments.requirements(malformedRequirements.page, WORK_TARGET));
        }
        try (var multipleRequirements = new OfflinePage("""
                <main data-plugin="mooc" data-account="demo" data-scope="sample13" data-item="work-13" data-revision="3" data-attempt="text-13"><div data-requirements>甲</div><div data-requirements>乙</div></main>
                """)) {
            invalid(() -> MoocQuestionFragments.requirements(multipleRequirements.page, WORK_TARGET));
        }
    }

    @Test void interruptionIsPropagatedAndClosedPageIsUnavailable() throws Exception {
        try (var offline = new OfflinePage(COMMON_QUIZ)) {
            Thread.currentThread().interrupt();
            try {
                assertThrows(InterruptedException.class,
                        () -> MoocQuestionFragments.read(offline.page, QUIZ_TARGET));
            } finally {
                Thread.interrupted();
            }
        }
        try (var offline = new OfflinePage(COMMON_QUIZ)) {
            offline.page.close();
            invalid(() -> MoocQuestionFragments.read(offline.page, QUIZ_TARGET));
        }
    }

    private static String quizPage(String item, String attempt, String sections) {
        return "<main data-plugin=\"mooc\" data-account=\"demo\" data-scope=\"sample13\" data-item=\""
                + item + "\" data-revision=\"3\" data-attempt=\"" + attempt + "\">" + sections + "</main>";
    }

    private static void invalid(Executable call) {
        var failure = assertThrows(InputFailure.class, call);
        assertEquals(INVALID_DATA, failure.reason());
        assertNull(failure.getCause());
        assertFalse(failure.getMessage().contains("demo"));
        assertFalse(failure.getMessage().contains("q7"));
    }

    private static final class OfflinePage implements AutoCloseable {
        final BrowserContext context;
        final Page page;
        final AtomicInteger requests = new AtomicInteger();

        OfflinePage(String html) {
            context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                    .setJavaScriptEnabled(false).setAcceptDownloads(false)
                    .setServiceWorkers(ServiceWorkerPolicy.BLOCK));
            context.onRequest(request -> requests.incrementAndGet());
            context.route("**/*", route -> route.abort());
            page = context.newPage();
            page.setDefaultTimeout(3000);
            page.setContent(html);
        }

        @Override public void close() {
            context.close();
        }
    }
}
