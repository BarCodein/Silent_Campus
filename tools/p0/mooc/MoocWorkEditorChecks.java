import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ServiceWorkerPolicy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.ToIntFunction;

/** Only a new, temporary offline browser. No account or platform input. */
final class MoocWorkEditorChecks {
    private static final List<String> ANSWERS = List.of("示例一：2 < 3 且 4 > 1", "示例二\n第二行", "<b>示例三</b>");
    private static final String HEADER = """
            <!doctype html><meta charset=utf-8>
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src data:; form-action 'none'">
            <h1>第五周作业</h1>
            """;
    private static final String FOOTER = """
            <label><input id=pledge type=checkbox>诚信承诺</label>
            <button id=send>提交作业</button>
            """;
    private static int checks;

    private static String picture(int number) {
        var bytes = ("<svg width='340' height='120' xmlns='http://www.w3.org/2000/svg'><text x='2' y='20'>"
                + number + "</text></svg>").getBytes(StandardCharsets.UTF_8);
        return "<img src='data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(bytes) + "'>";
    }

    private static String card(int number, boolean nested) {
        String editor = "<div class=answer id=e" + number + " contenteditable=true><p><br></p></div>";
        if (nested) editor = "<div contenteditable=true>" + editor + "</div>";
        return "<article><div class=j-richTxt>" + picture(number) + "</div>" + editor + "</article>";
    }

    private static String sample(boolean nested) {
        return HEADER + card(1, nested) + card(2, nested) + card(3, nested) + FOOTER;
    }

    private static String paired() {
        String buffer = "<div class=paste-buffer contenteditable=true "
                + "style='position:absolute;left:-9999px;width:0;height:1px'></div>";
        return sample(false).replace("class=answer", "class=answer-editor style='width:778px;height:200px'")
                .replace("</article>", buffer + "</article>").replace("id=pledge", "id=pledge checked");
    }

    private static void load(Page page, String html) {
        page.setContent(html);
        page.waitForCondition(() -> Boolean.TRUE.equals(page.evaluate("() => [...document.images].every(i=>i.complete)")));
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Check " + (checks + 1));
        checks++;
    }

    private static void reject(Runnable action) {
        try {
            action.run();
            throw new AssertionError("Accepted " + (checks + 1));
        } catch (IllegalStateException expected) {
            check(expected.getMessage().matches("Work editor stopped, confirmed=[0-3]") && expected.getCause() == null);
        }
    }

    private static void success(Page page, boolean nested) {
        String fixture = nested ? sample(true).replace("id=pledge", "id=pledge checked") : sample(false);
        load(page, fixture);
        try (var binding = MoocWorkEditor.prepare(page)) {
            binding.fill(ANSWERS);
            binding.verify(ANSWERS);
            check(page.locator("#e1").innerText().equals(ANSWERS.get(0))
                    && page.locator("#e2 p").allInnerTexts().equals(ANSWERS.get(1).lines().toList())
                    && page.locator("#e3").innerText().equals(ANSWERS.get(2)));
            check(page.locator("#pledge").isChecked() == nested && page.locator("#send:focus,b").count() == 0);
            reject(() -> binding.fill(ANSWERS));
            page.locator("#e2").fill("手动改动");
            reject(() -> binding.verify(ANSWERS));
        }
        load(page, sample(nested));
        reject(() -> MoocWorkEditor.fill(page, ANSWERS));
        check(page.locator(".answer").allInnerTexts().stream().allMatch(String::isBlank));
    }

    private static void changedDuringFill(Page page) {
        load(page, sample(false) + "<style>body:not(:has(#e1 br)) #e2{display:none}</style>");
        reject(() -> MoocWorkEditor.fill(page, ANSWERS));
        check(page.locator("#e1").innerText().equals(ANSWERS.get(0)) && !page.locator("#e2").isVisible()
                && page.locator("#e2").textContent().isEmpty() && page.locator("#e3").textContent().isEmpty()
                && !page.locator("#pledge").isChecked());
        load(page, sample(false));
        reject(() -> MoocWorkEditor.fill(page, ANSWERS));
        check(page.locator(".answer").allInnerTexts().stream().allMatch(String::isBlank));
    }

    private static void changedOnFocus(Page page) {
        load(page, paired() + "<style>body:has(#e1:focus) #e2{display:none}</style>");
        reject(() -> MoocWorkEditor.fill(page, ANSWERS));
        check(page.locator("#e1:focus").count() == 1 && page.locator("#pledge").isChecked()
                && page.locator(".answer-editor,.paste-buffer").allTextContents().stream().allMatch(String::isEmpty));
    }

    private static void invalid(Page page) {
        String template = sample(false);
        for (String bad : List.of(
                template.replace("第五周", "第四周"), template + "<h2>第六周作业</h2>",
                template + "<dialog open>提示</dialog>", template + "<p>自动保存</p>", template + "<p>已提交</p>",
                template.replace("id=e3", "id=e3 aria-readonly=true"),
                template.replace("id=e3", "id=e3 aria-disabled=true"),
                template.replace("id=e3 contenteditable=true", "id=e3 contenteditable=false"),
                template.replace("id=e3", "id=e3 hidden"),
                template.replace("id=e3", "id=e3 style='opacity:0'"),
                template.replace("id=e3", "id=e3 style='position:absolute;left:-9999px'"),
                template.replace("<article>", "<article style='opacity:0'>"),
                template.replace("id=e3", "id=e3 style='pointer-events:none'"),
                template + "<div contenteditable=plaintext-only>其他内容</div>",
                template.replace("</article>", "<div contenteditable=true></div></article>"),
                template.replace(picture(2), picture(3)), template.replace(picture(2), ""),
                template.replace(card(3, false), ""), template + card(4, false),
                template.replace("id=e3 contenteditable=true>", "id=e3 contenteditable=true>之前的答案"),
                template.replace("id=e3 contenteditable=true>", "id=e3 contenteditable=true>" + picture(8)),
                template.replace("id=e3 contenteditable=true>", "id=e3 contenteditable=true><span hidden>旧答案</span>"),
                template + "<div contenteditable=true>其他内容</div>")) {
            load(page, bad);
            String before = page.content();
            reject(() -> MoocWorkEditor.fill(page, ANSWERS));
            check(before.equals(page.content()) && !page.locator("#pledge").isChecked());
        }
        load(page, template);
        reject(() -> MoocWorkEditor.fill(page, List.of("a", "b")));
        reject(() -> MoocWorkEditor.fill(page, List.of("", "", "")));
        reject(() -> MoocWorkEditor.fill(page, List.of("a", "b", " ")));
        reject(() -> MoocWorkEditor.fill(page, List.of("a", "b", "\u00a0\u200b")));
        Thread.currentThread().interrupt();
        try {
            reject(() -> MoocWorkEditor.fill(page, ANSWERS));
        } finally {
            check(Thread.interrupted());
        }
        try (var binding = MoocWorkEditor.prepare(page)) {
            page.locator("#e3").fill("其他操作留下的草稿");
            reject(() -> binding.fill(ANSWERS));
            check(page.locator("#e1").innerText().isBlank() && page.locator("#e3").innerText().equals("其他操作留下的草稿"));
        }
        load(page, template);
        try (var binding = MoocWorkEditor.prepare(page)) {
            load(page, HEADER + card(2, false) + card(1, false) + card(3, false) + FOOTER);
            reject(() -> binding.fill(ANSWERS));
            check(page.locator(".answer").allInnerTexts().stream().allMatch(String::isBlank));
        }
        load(page, template);
        try (var binding = MoocWorkEditor.prepare(page)) {
            var unexpected = page.context().newPage();
            reject(() -> binding.fill(ANSWERS));
            unexpected.close();
        }
    }

    private static void rejectAmbiguousPairs(Page page) {
        String source = paired();
        for (var invalid : List.of(source.replace("paste-buffer", "other"),
                source.replace("left:-9999px", "left:10px"),
                source.replace("width:0;", "width:128px;"),
                source.replace("height:1px", "height:200px"),
                source.replace("answer-editor", "other"),
                source.replace("height:1px'>", "height:1px'>旧内容"),
                source.replace("id=e2", "id=e2 aria-readonly=true"),
                source.replace("id=e3 contenteditable=true>", "id=e3 contenteditable=true>旧内容"),
                source.replace("<div class=paste-buffer", "<aside><div class=paste-buffer")
                        .replace("</article>", "</aside></article>"))) {
            load(page, invalid);
            String before = page.content();
            reject(() -> MoocWorkEditor.fill(page, List.of("", ANSWERS.get(1), "")));
            check(before.equals(page.content()) && page.locator("#pledge").isChecked());
        }
    }

    private static int replay(Page page, List<String> answers) {
        load(page, paired());
        try (var editor = MoocWorkEditor.prepare(page)) {
            editor.fill(answers);
            editor.verify(answers);
        }
        if (page.locator(".paste-buffer").count() != 3
                || !page.locator(".paste-buffer").allTextContents().stream().allMatch(String::isEmpty)
                || !page.locator("#pledge").isChecked() || page.locator("#send:focus").count() != 0) {
            throw new IllegalStateException("Editor replay stopped");
        }
        return (int) answers.stream().filter(value -> !value.isEmpty()).count();
    }

    /** Three text slots, empty string skips that slot. Always a new, synthetic, offline context. */
    static int replayOffline(List<String> answers) {
        try {
            var values = List.copyOf(answers);
            return offline(context -> replay(context.newPage(), values));
        } catch (RuntimeException failure) {
            throw new IllegalStateException("Editor replay stopped");
        }
    }

    private static int offline(ToIntFunction<BrowserContext> run) {
        MoocWorkEditor.requirePrivateDriver();
        var requests = new AtomicInteger();
        try (var pw = Playwright.create();
             var browser = pw.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome").setHeadless(true)
                     .setArgs(List.of("--disable-background-networking", "--disable-sync", "--host-resolver-rules=MAP * ~NOTFOUND")));
             var context = browser.newContext(new Browser.NewContextOptions().setJavaScriptEnabled(false)
                     .setServiceWorkers(ServiceWorkerPolicy.BLOCK).setOffline(true).setAcceptDownloads(false))) {
            context.route("**/*", route -> route.abort());
            context.onRequest(request -> requests.incrementAndGet());
            context.setDefaultTimeout(3000);
            int result = run.applyAsInt(context);
            if (requests.get() != 0 || context.pages().stream().anyMatch(p -> !p.url().equals("about:blank"))) {
                throw new IllegalStateException("Unverified browser");
            }
            return result;
        }
    }

    public static void main(String[] args) {
        if (args.length != 0) throw new IllegalArgumentException("Synthetic fixtures only");
        try {
            offline(context -> {
                invalid(context.newPage());
                rejectAmbiguousPairs(context.newPage());
                changedOnFocus(context.newPage());
                changedDuringFill(context.newPage());
                success(context.newPage(), false);
                success(context.newPage(), true);
                check(replay(context.newPage(), ANSWERS) == 3);
                check(replay(context.newPage(), List.of("第一段\n\n第二段\n式子 $\\alpha+\\beta$", "", "")) == 1);
                Page partial = context.newPage();
                check(replay(partial, List.of(ANSWERS.get(0), "", ANSWERS.get(2))) == 2);
                check(partial.locator("#e1").innerText().equals(ANSWERS.get(0))
                        && partial.locator("#e2").textContent().isEmpty()
                        && partial.locator("#e3").innerText().equals(ANSWERS.get(2)));
                return 0;
            });
            check(replayOffline(List.of("", ANSWERS.get(1), "")) == 1);
            System.out.printf("MOOC_WORK_EDITOR_OK checks=%d pageRequests=0%n", checks);
        } catch (RuntimeException | AssertionError failure) {
            String detail = failure.getMessage();
            System.err.printf("EDITOR_FAILED after=%d stage=%s%n", checks,
                    detail != null && detail.matches("Work editor stopped, confirmed=[0-3]") ? detail : failure.getClass().getSimpleName());
            System.exit(1);
        }
    }
}
