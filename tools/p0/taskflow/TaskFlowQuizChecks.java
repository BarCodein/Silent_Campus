import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.quietcampus.core.StudyQuiz;
import org.quietcampus.core.StudyQuiz.Kind;
import org.quietcampus.core.StudyQuiz.Question;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Optional one-way check from synthetic HTML into the compiled local quiz parser. No page actions. */
final class TaskFlowQuizChecks {
    private static final String HEADER = """
            <!doctype html><meta charset="utf-8">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; form-action 'none'">
            <header>示例账号 · 示例课程 · 示例练习 · 第一次</header>
            """;
    private static final String SHEET = HEADER + """
            <main>
            <fieldset><legend>单选</legend><p>（２＋３）×４＝？</p>
              <label><input type=radio>14</label><label><input type=radio>20</label>
              <label hidden><input type=radio>隐藏选项</label></fieldset>
            <fieldset><legend>多选</legend><p>下列哪些式子等于 6？</p>
              <label><input type=checkbox>18÷3</label><label><input type=checkbox>2^3</label>
              <label><input type=checkbox>√36</label></fieldset>
            <fieldset><legend>判断</legend><p>0.1 + 0.2 = 0.3</p>
              <label><input type=radio>正确</label><label><input type=radio>错误</label></fieldset>
            <fieldset><legend>填空</legend><p>−2^2 = ____</p><input type=text></fieldset>
            <fieldset><legend>简答</legend><p>说明计算顺序。</p><textarea></textarea></fieldset>
            <fieldset hidden><legend>其他题</legend></fieldset>
            </main>
            """;
    private static final String EXPECTED = """
            [单选] （２＋３）×４＝？
            A. 14
            B. 20

            [多选] 下列哪些式子等于 6？
            A. 18÷3
            B. 2^3
            C. √36

            [判断] 0.1 + 0.2 = 0.3

            [填空] −2^2 = ____

            [简答] 说明计算顺序。""";
    private static final List<String> MANUAL = List.of("B", "AC", "A", "-4", "示例说明");
    private static final String HISTORY = HEADER + "<output>已提交</output><pre>" + EXPECTED + """
            </pre><ol><li>B</li><li>AC</li><li>A</li><li>-4</li><li>示例说明</li></ol>
            """;
    private static int tests;

    private record Sheet(String scope, String text) {}

    private static String one(Locator scope) {
        if (scope.count() != 1) throw new IllegalArgumentException("Ambiguous visible field");
        return scope.innerText().strip();
    }

    private static Sheet export(Page page) {
        // A canvas can be invisible when scripts are disabled, and innerText flattens superscripts.
        if (!page.url().equals("about:blank")
                || page.locator("img, canvas, svg, math, sup, sub, iframe, dialog:visible").count() > 0) {
            throw new IllegalArgumentException("Unrecognized page");
        }
        String scope = one(page.locator("header:visible"));
        var questions = new ArrayList<Question>();
        for (Locator card : page.locator("main:visible > fieldset:visible").all()) {
            Kind kind = switch (one(card.locator("legend:visible"))) {
                case "单选" -> Kind.SINGLE;
                case "多选" -> Kind.MULTIPLE;
                case "判断" -> Kind.TRUE_FALSE;
                case "填空" -> Kind.FILL;
                case "简答" -> Kind.OPEN;
                default -> throw new IllegalArgumentException("Unknown type");
            };
            var options = card.locator("label:visible").allInnerTexts();
            String control = switch (kind) {
                case SINGLE, TRUE_FALSE -> "label:visible > input[type=radio]";
                case MULTIPLE -> "label:visible > input[type=checkbox]";
                case FILL -> "input[type=text]";
                case OPEN -> "textarea";
            };
            int expected = switch (kind) {
                case OPEN, FILL -> 1;
                case TRUE_FALSE -> 2;
                default -> options.size();
            };
            if (card.locator(control + ":visible").count() != expected
                    || card.locator("input:visible, textarea:visible").count() != expected) {
                throw new IllegalArgumentException("Control mismatch");
            }
            questions.add(new Question(kind, one(card.locator("p:visible")), options));
        }
        return new Sheet(scope, StudyQuiz.format(questions));
    }

    private static boolean matches(Sheet reviewed, Sheet current, Page history) {
        if (!reviewed.equals(current)) return false;
        try {
            return one(history.locator("header:visible")).equals(reviewed.scope())
                    && one(history.locator("output:visible")).equals("已提交")
                    && StudyQuiz.parse(one(history.locator("pre:visible"))).equals(StudyQuiz.parse(reviewed.text()))
                    && history.locator("ol:visible > li:visible").allInnerTexts().equals(MANUAL);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        tests++;
    }

    private static void reject(Page page, String changed) {
        page.setContent(changed);
        try {
            export(page);
            throw new AssertionError("Unexpected export");
        } catch (IllegalArgumentException expected) {
            tests++;
        }
    }

    public static void main(String[] args) {
        if (args.length != 0) throw new IllegalArgumentException("Fixtures only");
        try (var pw = Playwright.create();
             var browser = pw.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome").setHeadless(true));
             var context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                     .setJavaScriptEnabled(false).setAcceptDownloads(false))) {
            var requests = new AtomicInteger();
            context.setDefaultTimeout(3000);
            context.onRequest(request -> requests.incrementAndGet());
            context.route("**/*", route -> route.abort());
            Page page = context.newPage();
            Page history = context.newPage();
            page.setContent(SHEET);
            history.setContent(HISTORY);
            Sheet reviewed = export(page);
            check(reviewed.text().equals(EXPECTED), "canonical visible material");
            var parsed = StudyQuiz.parse(reviewed.text());
            check(parsed.stream().map(q -> StudyQuiz.suggest(q).answer().orElse("-")).toList()
                    .equals(List.of("B", "AC", "A", "-4", "-")), "local suggestions");
            check(matches(reviewed, export(page), history), "exact manual receipt");
            check(page.locator("input:checked").count() == 0 && page.locator("input[type=text]").inputValue().isEmpty()
                    && page.locator("textarea").inputValue().isEmpty(), "no auto-fill");
            for (String changed : List.of(SHEET.replace("示例账号", "另一个账号"), SHEET.replace("３", "５"),
                    SHEET.replace(">14<", ">temp<").replace(">20<", ">14<").replace(">temp<", ">20<"))) {
                page.setContent(changed);
                check(!matches(reviewed, export(page), history), "stale material");
            }
            page.setContent(SHEET);
            Sheet current = export(page);
            for (String changed : List.of(HISTORY.replace("第一次", "第二次"), HISTORY.replace("已提交", "草稿"),
                    HISTORY.replace("√36", "√49"), HISTORY.replace("<li>AC</li>", "<li>A</li>"),
                    HISTORY + "<output>已提交</output>")) {
                history.setContent(changed);
                check(!matches(reviewed, current, history), "unreliable receipt");
            }
            reject(page, SHEET.replace("多选", "单选"));
            reject(page, SHEET.replace(">14<", ">14<br>[填空] 1 + 1<"));
            reject(page, SHEET.replace("正确", "错误"));
            reject(page, SHEET.replace("简答", "其他"));
            reject(page, SHEET + "<canvas></canvas>");
            reject(page, SHEET.replace("^2", "<sup>2</sup>"));
            check(requests.get() == 0 && context.pages().stream().allMatch(p -> p.url().equals("about:blank")),
                    "no requests or navigation");
            System.out.printf("TASKFLOW_QUIZ_OK checks=%d pageRequests=%d%n", tests, requests.get());
        }
    }
}
