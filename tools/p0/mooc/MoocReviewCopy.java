import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.ElementHandle;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ServiceWorkerPolicy;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Local rendering for one reviewed, ordinary choice. Never passes a browser or page to the
 * caller. No platform identifiers, scores, existing selections, URLs or user values are copied.
 */
final class MoocReviewCopy {
    private static final Pattern PRIVATE = Pattern.compile(
            "(?i)https?[:：]|www[.]|mailto:|javascript:|file:|data:|@|(?:token|secret|password|userId)\\s*="
            + "|(?:学号|账号|用户名|姓名|手机号|身份证|班级|得分|满分|成绩|正确答案|你的答案|您的答案|参考答案|答案解析|解析[:：])"
            + "|(?:\\d[ -]?){10}\\d|[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]");
    private static final String HEADER = """
            <!doctype html><meta charset="UTF-8">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; form-action 'none'; base-uri 'none'">
            """;
    private static final String UNSUPPORTED = "img,svg,math,canvas,iframe,a,button,textarea,select,script,style,"
            + "video,audio,[hidden],[aria-hidden],[inert],[contenteditable],input[type=hidden],sup,sub,table";
    private static int checks;

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Unverified ordinary choice");
    }

    private static String plain(String raw) {
        String text = raw.strip();
        require(!text.isBlank() && text.length() <= 1200 && StandardCharsets.UTF_8.newEncoder().canEncode(text)
                && !PRIVATE.matcher(Normalizer.normalize(text, Normalizer.Form.NFKC)).find());
        return text;
    }

    record Question(String prompt, List<String> options, boolean multiple) {
        Question {
            prompt = plain(prompt);
            options = List.copyOf(options).stream().map(MoocReviewCopy::plain).toList();
            require(options.size() >= 2 && options.size() <= 8);
            var labels = new HashSet<String>();
            for (String option : options) {
                require(labels.add(Normalizer.normalize(option, Normalizer.Form.NFKC).replaceAll("[\\s\\p{Z}]", "")));
            }
        }
        @Override public String toString() { return "Question[options=" + options.size() + "]"; }
    }

    static String visible(ElementHandle root, String selector) {
        var nodes = root.querySelectorAll(selector);
        require(nodes.size() == 1);
        var node = nodes.getFirst();
        require(node.isVisible() && node.querySelectorAll("*").isEmpty());
        return plain(node.innerText());
    }

    // Only read the supplied question element. A list of controls does not grant access to sibling questions.
    static Question readFieldset(ElementHandle root, boolean locked) {
        require(root.isVisible() && root.querySelector(UNSUPPORTED) == null);
        String prompt = visible(root, ":scope > legend");
        var labels = root.querySelectorAll(":scope > label");
        require(root.querySelectorAll("input").size() == labels.size() && labels.size() >= 2 && labels.size() <= 8);
        var options = new ArrayList<String>();
        String type = null;
        for (var label : labels) {
            require(label.isVisible() && label.querySelectorAll(":scope > input").size() == 1);
            var input = label.querySelector(":scope > input");
            require(input.isVisible() && input.isDisabled() == locked);
            String current = input.getAttribute("type");
            require(("radio".equals(current) || "checkbox".equals(current)) && (type == null || type.equals(current)));
            type = current;
            options.add(visible(label, ":scope > span"));
        }
        return new Question(prompt, options, "checkbox".equals(type));
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String copy(Question question, boolean locked) {
        String type = question.multiple() ? "checkbox" : "radio";
        var html = new StringBuilder(HEADER).append("<main><fieldset><legend>")
                .append(escape(question.prompt())).append("</legend>");
        for (int i = 0; i < question.options().size(); i++) {
            html.append("<label><input type=\"").append(type).append("\" name=\"local\" value=\"v")
                    .append(i).append("\"").append(locked ? " disabled" : "").append("><span>")
                    .append(escape(question.options().get(i))).append("</span></label>");
        }
        return html.append("</fieldset></main>").toString();
    }

    private static final class Mirror {
        private final Page page;
        private final Question approved;
        private final String baseline;
        private boolean attempted;

        private Mirror(Page page, Question approved) {
            this.page = page;
            this.approved = approved;
            page.setContent(copy(approved, false));
            baseline = page.content();
        }

        private void verify() {
            require("about:blank".equals(page.url()) && page.frames().size() == 1 && baseline.equals(page.content()));
            require(page.locator("fieldset").count() == 1 && page.locator("input").count() == approved.options().size());
            require(approved.equals(readFieldset(page.locator("fieldset").elementHandle(), false)));
        }

        void apply(int index, boolean paused) {
            require(!paused && !Thread.currentThread().isInterrupted() && !attempted && index == 1);
            verify();
            require(page.locator("input:checked").count() == 0);
            Locator option = page.locator("input").nth(index);
            require(option.isVisible() && option.isEnabled() && ("v" + index).equals(option.getAttribute("value")));
            attempted = true;
            option.check();
            verify();
            require(page.locator("input:checked").count() == 1 && option.isChecked());
            require(approved.options().get(index).equals(page.locator("label:has(input:checked) > span").innerText()));
        }
    }

    /** Always launches a NEW, temporary, offline Chrome unrelated to the profile used for the list. */
    static void verifyLocal(Question question) {
        var requests = new AtomicInteger();
        int index = ReviewRound.choose("mooc", question.prompt(), question.options(), question.multiple());
        require(index == 1);
        try (var pw = Playwright.create();
             var browser = pw.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true).setChannel("chrome")
                     .setArgs(List.of("--disable-background-networking", "--disable-sync", "--host-resolver-rules=MAP * ~NOTFOUND")));
             var context = browser.newContext(new Browser.NewContextOptions().setJavaScriptEnabled(false)
                     .setServiceWorkers(ServiceWorkerPolicy.BLOCK).setAcceptDownloads(false).setOffline(true))) {
            context.setDefaultTimeout(3000);
            context.onRequest(request -> requests.incrementAndGet());
            context.route("**/*", route -> route.abort());
            var page = context.newPage();
            var mirror = new Mirror(page, question);
            mirror.apply(index, false);
            require(requests.get() == 0 && context.pages().size() == 1 && page.url().equals("about:blank"));
        }
        System.out.printf("MOOC_COPY_OK choices=%d multiple=%b markdown=true secondMapped=true pageRequests=0%n",
                question.options().size(), question.multiple());
    }

    private static void test(boolean success) {
        if (!success) throw new AssertionError("Check " + (checks + 1));
        checks++;
    }

    private static void reject(Runnable bad) {
        try {
            bad.run();
            throw new AssertionError("Unsafe case " + (checks + 1));
        } catch (IllegalArgumentException rejected) {
            checks++;
        }
    }

    private static void verifySynthetic(Page page, Question sample) {
        String locked = copy(sample, true);
        page.setContent(locked);
        var root = page.locator("fieldset").elementHandle();
        Question read = readFieldset(root, true);
        test(sample.equals(read));
        int index = ReviewRound.choose("mooc", read.prompt(), read.options(), read.multiple());
        test(index == 1 && sample.equals(readFieldset(root, true)) && page.locator("input:checked").count() == 0);
        for (String invalid : List.of(locked.replaceFirst(" disabled", ""),
                locked.replaceFirst("<legend>", "<legend hidden>"),
                locked.replaceFirst("</legend>", "<img alt='图'></legend>"),
                locked.replaceFirst("</span>", "<sup>2</sup></span>"),
                locked.replaceFirst("<legend>", "<legend>重复</legend><legend>"),
                locked.replaceFirst("<label>", "<label aria-hidden=true>"),
                locked.replaceFirst("<label>", "<input type=hidden><label>"),
                locked.replaceFirst("type=\"[a-z]+\"", "type=text"))) {
            page.setContent(invalid);
            reject(() -> readFieldset(page.locator("fieldset").elementHandle(), true));
        }
        var mirror = new Mirror(page, sample);
        var original = copy(sample, false);
        reject(() -> mirror.apply(index, true));
        reject(() -> mirror.apply(0, false));
        for (var changed : List.of(original.replace("v1", "v3"), original.replace("<legend>", "<legend>变更"),
                copy(new Question(sample.prompt(), sample.options().reversed(), sample.multiple()), false),
                original + "<button>提交</button>", original + "<form></form>")) {
            page.setContent(changed);
            reject(() -> mirror.apply(index, false));
            test(page.locator("input:checked").count() == 0);
        }
        page.setContent(original);
        page.locator("input").first().check();
        reject(() -> mirror.apply(index, false));
        test(page.locator("input").first().isChecked() && page.locator("input:checked").count() == 1);
        page.setContent(original);
        mirror.apply(index, false);
        test(page.locator("input").nth(index).isChecked());
        page.setContent(original);
        reject(() -> mirror.apply(index, false));
        test(page.locator("input:checked").count() == 0);
    }

    public static void main(String[] args) {
        if (args.length != 0) throw new IllegalArgumentException("Fixtures only");
        var single = new Question("哪个图形的边数更少？", List.of("三角形", "正方形", "五边形"), false);
        var multiple = new Question("比较 0 < t < 3 与 t > 4", List.of("A & B", "C", "D"), true);
        for (String text : List.of("https://example.invalid", "姓名", "学号", "用户@example.invalid", "得分",
                "正确答案", "成绩", "解析：", "12345678901", "隐藏\u200b字符", "重复\n行")) {
            reject(() -> new Question(text, single.options(), false));
        }
        reject(() -> new Question("问题", List.of("甲", "甲 "), false));
        reject(() -> new Question("问题", List.of("甲"), true));
        var requests = new AtomicInteger();
        try (var pw = Playwright.create();
             var browser = pw.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true).setChannel("chrome")
                     .setArgs(List.of("--disable-background-networking", "--disable-sync", "--host-resolver-rules=MAP * ~NOTFOUND")));
             var context = browser.newContext(new Browser.NewContextOptions().setJavaScriptEnabled(false)
                     .setServiceWorkers(ServiceWorkerPolicy.BLOCK).setAcceptDownloads(false).setOffline(true))) {
            context.setDefaultTimeout(3000);
            context.onRequest(request -> requests.incrementAndGet());
            context.route("**/*", route -> route.abort());
            var page = context.newPage();
            verifySynthetic(page, single);
            verifySynthetic(page, multiple);
            test(requests.get() == 0 && context.pages().size() == 1 && page.url().equals("about:blank"));
        }
        verifyLocal(single);
        System.out.printf("MOOC_SYNTHETIC_OK checks=%d pageRequests=%d%n", checks, requests.get());
    }
}
