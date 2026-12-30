import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ServiceWorkerPolicy;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** No live entry point. Exercise a single disabled review card and a freshly built offline copy. */
final class YuketangQuizMirror {
    private static final String HEADER = """
            <!doctype html><meta charset="utf-8">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; base-uri 'none'; form-action 'none'">
            """;
    private static final String FIRST = "<label><input type=radio name=item value=opt-nine>丁</label>";
    private static final String SECOND = "<label><input type=radio name=item value=opt-two>甲</label>";
    private static final String LAST = "<label><input type=radio name=item value=opt-six>乙</label>";
    private static final String SAMPLE = HEADER + """
            <main><header><span>已结束</span><span>只读回顾</span></header>
            <fieldset disabled><legend>单选题</legend><p>选择一个示例标记。</p>
            """ + FIRST + SECOND + LAST + "</fieldset></main>";
    private static int checks;

    private record Option(String control, String text) {
        @Override public String toString() { return "Option[redacted]"; }
    }

    private record Question(String group, String prompt, boolean multiple, List<Option> options) {
        Question { options = List.copyOf(options); }
        @Override public String toString() { return "Question[redacted]"; }
    }

    private static void require(boolean ok) {
        if (!ok) throw new IllegalArgumentException("Unsupported review");
    }

    private static String one(Locator field) {
        require(field.count() == 1 && field.isVisible());
        var value = field.innerText().strip();
        require(!value.isBlank() && value.codePoints().noneMatch(c -> Character.isISOControl(c)
                || Character.getType(c) == Character.FORMAT));
        return value;
    }

    // This shape belongs to the synthetic test. A platform-specific selector requires a separate observation.
    private static Question capture(Page source) {
        require(source.url().equals("about:blank") && source.locator("fieldset").count() == 1
                && source.locator("form, button, script, style, [style], [hidden], [inert], [aria-hidden],"
                        + "[onclick], [onchange], [oninput], [onsubmit], body *:not(:visible)").count() == 0);
        require(source.locator("main > header > span").allInnerTexts().equals(List.of("已结束", "只读回顾")));
        var card = source.locator("main > fieldset[disabled]");
        require(card.count() == 1 && card.isVisible()
                && card.locator("css=*:not(legend, p, label, input)").count() == 0);
        boolean multiple = switch (one(card.locator("legend"))) {
            case "单选题" -> false;
            case "多选题" -> true;
            default -> throw new IllegalArgumentException("Unknown question type");
        };
        String prompt = one(card.locator("p"));
        var labels = card.locator("label").all();
        require(labels.size() >= 2 && labels.size() <= 26 && labels.size() == card.locator("input").count());
        String group = null;
        var options = new ArrayList<Option>();
        var seen = new HashSet<String>();
        var texts = new HashSet<String>();
        for (var label : labels) {
            var input = label.locator(multiple ? "input[type=checkbox]" : "input[type=radio]");
            require(input.count() == 1 && input.isVisible() && input.isDisabled());
            var id = input.getAttribute("value");
            var name = input.getAttribute("name");
            var text = one(label);
            if (group == null) group = name;
            require(id != null && !id.isBlank() && seen.add(id) && texts.add(text)
                    && name != null && !name.isBlank() && name.equals(group));
            options.add(new Option(id, text));
        }
        return new Question(group, prompt, multiple, options);
    }

    private static BrowserContext offline(Browser browser, AtomicInteger requests) {
        var context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                .setJavaScriptEnabled(false).setAcceptDownloads(false).setServiceWorkers(ServiceWorkerPolicy.BLOCK));
        context.setDefaultTimeout(2500);
        context.onRequest(request -> requests.incrementAndGet());
        context.route("**/*", route -> route.abort());
        return context;
    }

    private static String literal(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Fresh aliases only. Never copy source attributes, handlers, IDs or HTML into the editable context. */
    private static final class Mirror {
        private final Page copy;
        private final Question original;
        private final List<String> aliases;
        private final int chosen;
        private final String markup;
        private boolean attempted;

        private Mirror(BrowserContext isolated, Question original) {
            this.original = original;
            chosen = ReviewRound.choose("yuketang", original.prompt(),
                    original.options().stream().map(Option::text).toList(), original.multiple());
            require(chosen == 1);
            var html = new StringBuilder(HEADER).append("<main><p>").append(literal(original.prompt())).append("</p>");
            var keys = new ArrayList<String>();
            String kind = original.multiple() ? "checkbox" : "radio";
            for (var option : original.options()) {
                String alias = "copy-" + UUID.randomUUID();
                keys.add(alias);
                html.append("<label><input type=").append(kind).append(" name=copy value=").append(alias)
                        .append(">").append(literal(option.text())).append("</label>");
            }
            aliases = List.copyOf(keys);
            copy = isolated.newPage();
            copy.setContent(html.append("</main>").toString());
            markup = copy.content();
            require(one(copy.locator("main > p")).equals(original.prompt())
                    && copy.locator("main > label").allInnerTexts().equals(original.options().stream().map(Option::text).toList())
                    && copy.locator("script,form,button,a,img,iframe").count() == 0);
        }

        private String verify(Question fresh) {
            require(!attempted && original.equals(fresh) && copy.url().equals("about:blank")
                    && markup.equals(copy.content()) && copy.locator("input:checked").count() == 0);
            String alias = aliases.get(chosen);
            var control = copy.locator("main > label > input[value='" + alias + "']");
            require(control.count() == 1 && control.isVisible() && control.isEnabled());
            attempted = true;
            control.check();
            var checked = copy.locator("main > label > input:checked");
            require(markup.equals(copy.content()) && checked.count() == 1 && checked.inputValue().equals(alias));
            return original.options().get(aliases.indexOf(checked.inputValue())).control();
        }
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Check failed");
        checks++;
    }

    private static void reject(Runnable action) {
        try {
            action.run();
            throw new AssertionError("Unexpected acceptance");
        } catch (IllegalArgumentException expected) {
            checks++;
        }
    }

    public static void main(String[] args) {
        require(args.length == 0);
        var requests = new AtomicInteger();
        try (var pw = Playwright.create();
             var browser = pw.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome").setHeadless(true));
             var source = offline(browser, requests);
             var isolated = offline(browser, requests)) {
            var view = source.newPage();
            for (var sample : List.of(SAMPLE, SAMPLE.replace("单选题", "多选题").replace("type=radio", "type=checkbox"),
                    SAMPLE.replace("甲", "&lt;img&gt;&amp;甲"))) {
                view.setContent(sample);
                var original = capture(view);
                var mirror = new Mirror(isolated, original);
                check(mirror.verify(capture(view)).equals("opt-two"));
                check(view.locator("input:checked").count() == 0 && original.equals(capture(view)));
                reject(() -> mirror.verify(original));
                mirror.copy.close();
            }
            for (var changed : List.of(SAMPLE.replace("已结束", "进行中"), SAMPLE.replace("只读回顾", "开始答题"),
                    SAMPLE.replace("disabled", ""), SAMPLE.replace("单选题", "判断题"), SAMPLE.replace("opt-six", "opt-two"),
                    SAMPLE.replace("value=opt-nine", ""), SAMPLE.replace("name=item value=opt-two", "name=other value=opt-two"),
                    SAMPLE.replace("乙", "甲"), SAMPLE.replace("甲", ""), SAMPLE.replace("甲", "<sup>甲</sup>"),
                    SAMPLE.replace(SECOND, SECOND.replace("<label>", "<label hidden>")),
                    SAMPLE.replace("type=radio", "type=radio onchange='void 0'"), SAMPLE + "<fieldset></fieldset>")) {
                view.setContent(changed);
                reject(() -> capture(view));
            }
            view.setContent(SAMPLE);
            var original = capture(view);
            var mirror = new Mirror(isolated, original);
            for (var changed : List.of(SAMPLE.replace("opt-two", "other"), SAMPLE.replace("示例", "新"),
                    SAMPLE.replace("甲", "丙"), SAMPLE.replace(FIRST + SECOND, SECOND + FIRST))) {
                view.setContent(changed);
                reject(() -> mirror.verify(capture(view)));
            }
            check(!mirror.attempted && mirror.copy.locator("input:checked").count() == 0);
            mirror.copy.setContent(HEADER + "<button>其他控件</button>");
            reject(() -> mirror.verify(original));
            check(!mirror.attempted && requests.get() == 0 && source.pages().size() == 1 && isolated.pages().size() == 1);
            System.out.printf("YUKETANG_QUIZ_MIRROR_OK syntheticChecks=%d pageRequests=0%n", checks);
        } catch (Exception | AssertionError rejected) {
            System.err.printf("YUKETANG_QUIZ_MIRROR_FAILED after=%d category=%s%n", checks, rejected.getClass().getSimpleName());
            System.exit(1);
        }
    }
}
