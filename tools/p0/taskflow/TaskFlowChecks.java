import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/** Synthetic, script-free drafts only. No URL, profile, file or answer is accepted as input. */
final class TaskFlowChecks {
    private static final String HEADER = """
            <!doctype html><meta charset="utf-8">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; form-action 'none'">
            <header>示例账号 · 示例课程</header>
            """;
    private static final String QUIZ = HEADER + """
            <main><h1>练习一</h1><form>
            <fieldset><legend>选择一个示例标记</legend>
            <label><input type=radio name=mark>圆</label>
            <label><input type=radio name=mark>方</label>
            <label hidden><input type=radio name=mark>隐藏项</label></fieldset>
            <label>备注<textarea></textarea></label>
            </form></main>
            """;
    private static final String WORK = HEADER + """
            <main><h1>作业一</h1><form>
            <label>作业附件<input type=file accept=".txt"></label>
            </form></main>
            """;
    private static final String FILE_TEXT = "仅供本地合成验证";
    private static final String RECEIPT = """
            <article><h2>示例账号 · 示例课程 · 练习一 · 第一次</h2><p>已提交</p></article>
            """;
    private static final Pattern TIMING = Pattern.compile("开始答题|计时|剩余时间|仅有一次");
    private static final Pattern EFFECT = Pattern.compile("提交|交卷|自动保存|自动上传|立即上传");
    private static int tests;

    private enum Result { DRAFT, TIMER, WRITE_RISK, CHANGED, VERIFY_ONLY }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        tests++;
    }

    private static Result inspect(Page page, String trustedDom) {
        if (!page.url().equals("about:blank")) return Result.CHANGED;
        String text = page.locator("body").innerText();
        if (TIMING.matcher(text).find()) return Result.TIMER;
        if (EFFECT.matcher(text).find() || page.locator("""
                [onchange], [oninput], [onclick], [onsubmit], form[action], script,
                button:not([type=button]), input[type=submit], input[type=image]
                """).count() != 0) return Result.WRITE_RISK;
        // Only the exact built-in fixture qualifies. Unknown markup never becomes a new baseline.
        return trustedDom.equals(page.content()) ? Result.DRAFT : Result.CHANGED;
    }

    private static Result draft(Page page, String trustedDom, Path marker, Runnable fill) throws IOException {
        Result state = inspect(page, trustedDom);
        if (state != Result.DRAFT) return state;
        // Browser-restored values can change without modifying the serialized DOM.
        if (page.locator("input:checked").count() != 0
                || page.locator("textarea, input[type=file]").all().stream().anyMatch(c -> !c.inputValue().isEmpty())) {
            return Result.CHANGED;
        }
        try {
            Files.createFile(marker);
        } catch (FileAlreadyExistsException duplicate) {
            return Result.VERIFY_ONLY;
        }
        state = inspect(page, trustedDom);
        if (state == Result.DRAFT) fill.run();
        return state;
    }

    private static void reject(Page page, String trustedDom, Path marker, String changed, Result expected)
            throws IOException {
        page.setContent(changed);
        Result observed = draft(page, trustedDom, marker, () -> {
            throw new AssertionError("Unexpected draft interaction");
        });
        check(observed == expected && !Files.exists(marker), "risk category or unexpected reservation");
    }

    private static void quiz(Page page, Path marker) throws IOException {
        page.setContent(QUIZ);
        String trusted = page.content();
        var choices = page.locator("fieldset label:visible");
        check(page.locator("legend:visible").innerText().equals("选择一个示例标记")
                && choices.allInnerTexts().equals(List.of("圆", "方"))
                && page.locator("input[type=radio]:visible").count() == 2, "visible question and options");
        reject(page, trusted, marker, QUIZ + "<button>开始答题后计时</button>", Result.TIMER);
        reject(page, trusted, marker, QUIZ + "<p>剩余时间 02:30</p>", Result.TIMER);
        reject(page, trusted, marker, QUIZ + "<p>选择即提交</p>", Result.WRITE_RISK);
        reject(page, trusted, marker, QUIZ.replace("</form>", "<button>确认</button></form>"), Result.WRITE_RISK);
        reject(page, trusted, marker, QUIZ.replace("示例账号", "另一个账号"), Result.CHANGED);
        reject(page, trusted, marker, QUIZ.replace("选择一个", "选择其他"), Result.CHANGED);
        reject(page, trusted, marker, QUIZ.replace("方", "圆"), Result.CHANGED);
        reject(page, trusted, marker, QUIZ + "<dialog open>重新登录</dialog>", Result.CHANGED);

        page.setContent(QUIZ);
        var note = page.locator("textarea");
        note.fill("已存在的示例内容");
        check(draft(page, trusted, marker, () -> {
            throw new AssertionError("Overwrote previous draft");
        }) == Result.CHANGED && !Files.exists(marker), "restored control value");
        page.setContent(QUIZ);
        Result result = draft(page, trusted, marker, () -> {
            choices.nth(1).locator("input").check();
            if (inspect(page, trusted) != Result.DRAFT) throw new AssertionError("Draft changed");
            note.fill("示例备注");
        });
        check(result == Result.DRAFT && page.locator("label:has(input:checked)").innerText().equals("方")
                && note.inputValue().equals("示例备注"), "local radio and text readback");
        page.setContent(QUIZ);
        check(draft(page, trusted, marker, () -> {
            throw new AssertionError("Duplicate interaction");
        }) == Result.VERIFY_ONLY && page.locator("input:checked").count() == 0, "stale rerender");
    }

    private static void assignment(Page page, Path marker, Path file) throws IOException {
        page.setContent(WORK);
        String trusted = page.content();
        reject(page, trusted, marker, WORK + "<p>选择后自动上传</p>", Result.WRITE_RISK);
        reject(page, trusted, marker, WORK.replace("type=file", "type=file onchange='void 0'"), Result.WRITE_RISK);
        reject(page, trusted, marker, WORK.replace(".txt", ".pdf"), Result.CHANGED);
        page.setContent(WORK);
        var input = page.locator("input[type=file]:visible");
        Result result = draft(page, trusted, marker, () -> input.setInputFiles(file));
        check(result == Result.DRAFT && Boolean.TRUE.equals(input.evaluate("""
                async (input, expected) => {
                    const [file] = input.files;
                    return input.files.length === 1 && file.name === expected[0]
                        && file.size === expected[1] && await file.text() === expected[2];
                }
                """, List.of(file.getFileName().toString(), Math.toIntExact(Files.size(file)), FILE_TEXT))),
                "local file readback");
    }

    private static boolean confirmed(Page history, String entries) {
        history.setContent(HEADER + entries);
        var rows = history.locator("article:visible");
        return rows.count() == 1
                && rows.locator("h2:visible").allInnerTexts().equals(List.of("示例账号 · 示例课程 · 练习一 · 第一次"))
                && rows.locator("p:visible").allInnerTexts().equals(List.of("已提交"));
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 0) throw new IllegalArgumentException("Fixtures only");
        Path dir = Files.createTempDirectory(Path.of("."), "target-taskflow-").toAbsolutePath();
        Path file = dir.resolve("合成 作业.txt");
        Path quiz = dir.resolve("sample-course-quiz-1.attempt");
        Path work = dir.resolve("sample-course-work-1.attempt");
        var requests = new AtomicInteger();
        try (var pw = Playwright.create();
             var browser = pw.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome").setHeadless(true));
             var context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                     .setJavaScriptEnabled(false).setAcceptDownloads(false))) {
            context.setDefaultTimeout(3000);
            context.onRequest(request -> requests.incrementAndGet());
            context.route("**/*", route -> route.abort());
            Files.writeString(file, FILE_TEXT);
            Page page = context.newPage();
            quiz(page, quiz);
            assignment(page, work, file);
            Page history = context.newPage();
            check(!confirmed(history, "<p>提交成功</p>"), "unscoped toast");
            check(!confirmed(history, RECEIPT.replace("示例账号", "其他账号")), "wrong account");
            check(!confirmed(history, RECEIPT.replace("第一次", "第二次")), "wrong attempt");
            check(!confirmed(history, RECEIPT + RECEIPT), "ambiguous history");
            check(!confirmed(history, RECEIPT.replace("已提交", "草稿")), "draft only");
            check(confirmed(history, RECEIPT), "matching independent receipt");
            check(requests.get() == 0 && context.pages().stream().allMatch(p -> p.url().equals("about:blank")),
                    "no page requests or navigation");
            System.out.printf("TASKFLOW_OK checks=%d pageRequests=%d%n", tests, requests.get());
        } finally {
            for (Path path : List.of(file, quiz, work, dir)) Files.deleteIfExists(path);
        }
    }
}
