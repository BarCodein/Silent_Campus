import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;
import org.quietcampus.api.QuizInput.Choice;
import org.quietcampus.api.QuizInput.Kind;
import org.quietcampus.api.QuizInput.Question;
import org.quietcampus.api.QuizInput.Sheet;
import org.quietcampus.api.QuizInput.Target;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/** A fixed offline preview. No navigation, page actions, answers or registration as a provider. */
final class TaskFlowStructuredChecks {
    private static final String HEADER = """
            <!doctype html><meta charset="utf-8">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; form-action 'none'; base-uri 'none'">
            <header>账号 <code>student-a</code> 课程 <code>course-x</code> 练习 <code>quiz-p</code>
            修订 <code>7</code> 批次 <code>preview-a</code></header>
            """;
    private static final String FIRST = "<label><input type=radio value=c8><code>c8</code><span>圆</span></label>";
    private static final String SECOND = "<label><input type=radio value=c2><code>c2</code><span>方</span></label>";
    private static final String SINGLE = """
            <fieldset data-id=q19><legend><code>q19</code><span>单选</span></legend><p>哪个图形有四条边？</p>
            """ + FIRST + SECOND + "</fieldset>";
    private static final String MULTIPLE = """
            <fieldset data-id=q3><legend><code>q3</code><span>多选</span></legend><p>哪些是偶数？</p>
              <label><input type=checkbox value=n9><code>n9</code><span>4</span></label>
              <label><input type=checkbox value=n1><code>n1</code><span>7</span></label>
              <label><input type=checkbox value=n6><code>n6</code><span>8</span></label></fieldset>
            """;
    static final String HTML = HEADER + "<main>" + SINGLE + MULTIPLE + """
            <fieldset data-id=q12><legend><code>q12</code><span>判断</span></legend><p>圆有四条边。</p>
              <label><input type=radio value=yes><code>yes</code><span>正确</span></label>
              <label><input type=radio value=no><code>no</code><span>错误</span></label></fieldset>
            <fieldset data-id=q5><legend><code>q5</code><span>填空</span></legend><p>2 + 3 = ____</p>
              <input type=text></fieldset>
            <fieldset data-id=q1><legend><code>q1</code><span>简答</span></legend><p>解释你的思路。</p>
              <textarea></textarea></fieldset>
            </main>
            """;

    // This independent expectation deliberately uses non-sequential, non-alphabetical identifiers.
    private static final Target TARGET = new Target(new ItemKey(
            new SourceKey("taskflow.preview", "student-a", "course-x"), "quiz-p"), 7, "preview-a");
    static final Sheet EXPECTED = new Sheet(TARGET, List.of(
            new Question("q19", Kind.SINGLE, "哪个图形有四条边？", List.of(new Choice("c8", "圆"), new Choice("c2", "方"))),
            new Question("q3", Kind.MULTIPLE, "哪些是偶数？", List.of(
                    new Choice("n9", "4"), new Choice("n1", "7"), new Choice("n6", "8"))),
            new Question("q12", Kind.TRUE_FALSE, "圆有四条边。", List.of(new Choice("yes", "正确"), new Choice("no", "错误"))),
            new Question("q5", Kind.FILL, "2 + 3 = ____", List.of()),
            new Question("q1", Kind.OPEN, "解释你的思路。", List.of())));
    private static final Pattern RISK = Pattern.compile("开始答题|计时|剩余时间|仅有一次|提交|交卷|自动保存|自动上传");
    private static int checks;

    private static void require(boolean ok) throws InputFailure {
        if (!ok) throw new InputFailure(InputFailure.Reason.INVALID_DATA);
    }

    private static String text(Locator field) throws InputFailure {
        require(field.count() == 1 && field.isVisible());
        return field.innerText();
    }

    private static Question question(Locator card) throws InputFailure {
        String id = text(card.locator("legend > code"));
        require(id.equals(card.getAttribute("data-id")));
        Kind kind = switch (text(card.locator("legend > span"))) {
            case "单选" -> Kind.SINGLE;
            case "多选" -> Kind.MULTIPLE;
            case "判断" -> Kind.TRUE_FALSE;
            case "填空" -> Kind.FILL;
            case "简答" -> Kind.OPEN;
            default -> throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        };
        var choices = new ArrayList<Choice>();
        if (kind == Kind.FILL || kind == Kind.OPEN) {
            String control = kind == Kind.FILL ? "input[type=text]" : "textarea";
            require(card.locator("label").count() == 0 && card.locator(control).count() == 1
                    && card.locator("textarea, input").count() == 1 && card.locator(control).inputValue().isEmpty());
        } else {
            String control = kind == Kind.MULTIPLE ? "input[type=checkbox]" : "input[type=radio]";
            for (Locator label : card.locator("label").all()) {
                String option = text(label.locator("code"));
                require(label.locator(control).count() == 1 && option.equals(label.locator(control).getAttribute("value")));
                choices.add(new Choice(option, text(label.locator("span"))));
            }
            require(card.locator("input, textarea").count() == choices.size());
        }
        return new Question(id, kind, text(card.locator("p")), choices);
    }

    record Preview(Page page) implements QuizInput {
        public String id() { return TARGET.item().source().pluginId(); }
        public int apiMajor() { return API_MAJOR; }
        public Origin origin() { return Origin.DEMO; }

        @Override
        public Sheet read(Target target) throws InputFailure, InterruptedException {
            if (Thread.interrupted()) throw new InterruptedException();
            require(TARGET.equals(target));
            try {
                require(page.url().equals("about:blank") && page.locator("header").count() == 1
                        && page.locator("main").count() == 1 && page.locator("""
                        script, style, link, [style], [hidden], [aria-hidden], [inert], [onclick], [oninput], [onchange],
                        [onsubmit], input:checked, body *:not(:visible),
                        body *:not(body > header, header > code, body > main, main > fieldset, fieldset > legend,
                            legend > code, legend > span, fieldset > p, fieldset > label, label > code, label > span,
                            label > input[type=radio], label > input[type=checkbox], fieldset > input[type=text],
                            fieldset > textarea)
                        """).count() == 0 && !RISK.matcher(page.locator("body").innerText()).find());
                var header = page.locator("body > header > code").allInnerTexts();
                require(header.size() == 5);
                var source = new SourceKey(id(), header.get(0), header.get(1));
                Target actual = new Target(new ItemKey(source, header.get(2)), Long.parseLong(header.get(3)), header.get(4));
                require(actual.equals(target));
                var cards = page.locator("body > main > fieldset").all();
                require(cards.size() == page.locator("fieldset").count());
                var questions = new ArrayList<Question>();
                for (Locator card : cards) {
                    if (Thread.interrupted()) throw new InterruptedException();
                    questions.add(question(card));
                }
                return new Sheet(actual, questions);
            } catch (IllegalArgumentException invalid) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            } catch (PlaywrightException unavailable) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
        }
    }

    private static boolean confirmed(Sheet reviewed, QuizInput input) throws InputFailure, InterruptedException {
        // Keep the exact ordered records. Sorting by ID or comparing only the text loses changes.
        return reviewed.equals(input.read(reviewed.target()));
    }

    static String reorderedQuestions() { return HTML.replace(SINGLE + MULTIPLE, MULTIPLE + SINGLE); }
    static String reorderedChoices() { return HTML.replace(FIRST + SECOND, SECOND + FIRST); }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private static void reject(QuizInput input, Target requested) throws InterruptedException {
        try {
            input.read(requested);
            throw new AssertionError("Unexpected read at check " + (checks + 1));
        } catch (InputFailure invalid) {
            check(invalid.reason() == InputFailure.Reason.INVALID_DATA, "expected invalid data");
        }
    }

    private static void invalidPages(Page page, QuizInput input) throws InterruptedException {
        for (String changed : List.of(
                HTML.replace("student-a", "student-b"), HTML.replace("course-x", "course-y"),
                HTML.replace("quiz-p", "quiz-q"), HTML.replace(">7</code>", ">8</code>"),
                HTML.replace("preview-a", "preview-b"), HTML + "<header>另一个账号</header>",
                HTML.replace("账号", "开始答题 账号"), HTML.replace("账号", "剩余时间 00:30 账号"),
                HTML.replace("账号", "选择即自动提交 账号"), HTML + "<button>确认</button>", HTML + "<input type=submit>",
                HTML.replace("type=checkbox", "type=checkbox onchange='void 0'"),
                HTML.replace("data-id=q19", ""), HTML.replace("<code>q19</code>", ""), HTML.replace("q3", "q19"),
                HTML.replace("value=c8", ""), HTML.replace("<code>c8</code>", ""), HTML.replace("c2", "c8"),
                HTML.replace("value=c2", "value=c8"), HTML.replace(">方<", ">圆<"),
                HTML.replace("type=checkbox", "type=radio"), HTML.replace(">正确<", ">错误<"),
                HTML.replace("type=text", "type=text value=draft"), HTML.replace("type=radio", "type=radio checked"),
                HTML.replace("</main>", SINGLE.replace("q19", "q88").replace("<fieldset", "<fieldset hidden") + "</main>"),
                HTML.replace("data-id=q3", "hidden data-id=q3"), HTML.replace(FIRST, FIRST.replace("<label>", "<label hidden>")),
                HTML.replace("解释", "<span aria-hidden=true>隐藏题</span>解释"), HTML + "<canvas></canvas>")) {
            page.setContent(changed);
            reject(input, TARGET);
        }
    }

    public static void main(String[] args) throws InputFailure, InterruptedException {
        if (args.length != 0) throw new IllegalArgumentException("Fixtures only");
        var requests = new AtomicInteger();
        try (var pw = Playwright.create();
             var browser = pw.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome").setHeadless(true));
             var context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                     .setJavaScriptEnabled(false).setAcceptDownloads(false))) {
            context.setDefaultTimeout(3000);
            context.onRequest(request -> requests.incrementAndGet());
            context.route("**/*", route -> route.abort());
            var page = context.newPage();
            page.setContent(HTML);
            var before = page.content();
            QuizInput preview = new Preview(page);
            Sheet reviewed = preview.read(TARGET);
            check(EXPECTED.equals(reviewed), "independent typed expectation");
            check(page.content().equals(before) && page.locator("input:checked").count() == 0
                    && page.locator("input[type=text]").inputValue().isEmpty()
                    && page.locator("textarea").inputValue().isEmpty(), "no page edits");

            var replay = context.newPage();
            QuizInput reread = new Preview(replay);
            replay.setContent(HTML);
            check(confirmed(reviewed, reread), "same sheet in a fresh page");
            // Each of these is individually well formed. Never reuse review across a structural change.
            for (String changed : List.of(
                    reorderedQuestions(), reorderedChoices(),
                    HTML.replace("q19", "q24"), HTML.replace("c8", "c9"), HTML.replace("四条", "三条"),
                    HTML.replace(">方<", ">三角形<"), HTML.replace(MULTIPLE, ""))) {
                replay.setContent(changed);
                check(!confirmed(reviewed, reread), "stale review");
            }
            reject(preview, new Target(TARGET.item(), 7, "preview-b"));
            reject(preview, new Target(TARGET.item(), 8, "preview-a"));
            replay.setContent(HTML.replace("student-a", "student-b"));
            var other = new SourceKey(preview.id(), "student-b", "course-x");
            reject(reread, new Target(new ItemKey(other, "quiz-p"), 7, "preview-a"));
            invalidPages(replay, reread);
            replay.setContent(HTML);
            Thread.currentThread().interrupt();
            try {
                reread.read(TARGET);
                throw new AssertionError("Interrupted read");
            } catch (InterruptedException expected) {
                checks++;
            }
            check(confirmed(reviewed, reread), "fresh read after rejection");
            check(requests.get() == 0 && context.pages().size() == 2
                    && context.pages().stream().allMatch(p -> p.url().equals("about:blank")), "offline only");
            System.out.printf("TASKFLOW_STRUCTURED_OK checks=%d pageRequests=%d%n", checks, requests.get());
        }
    }
}
