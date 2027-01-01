package org.quietcampus.mooc;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ServiceWorkerPolicy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** Rebuild blank controls from safe text and ordinal positions. No profile, links or platform HTML. */
public final class MoocHistoryRehearsal {
    private MoocHistoryRehearsal() {}

    public record Counts(int filled, int untouched, int requests) {}

    private static void check(boolean valid) {
        if (!valid) throw new IllegalStateException("Review copy mismatch");
    }

    public static Counts replay(List<MoocExercise.ReviewQuestion> questions, List<String> suggestions) {
        check(questions.size() == suggestions.size());
        var expected = new HashMap<Integer,Integer>();
        for (int i = 0; i < questions.size(); i++) {
            var answer = suggestions.get(i);
            check(answer.matches("[A-D]?"));
            check(expected.putIfAbsent(questions.get(i).index(), answer.isEmpty() ? -1 : answer.charAt(0)-'A') == null);
        }
        var requests = new AtomicInteger();
        try (var driver = Playwright.create(new Playwright.CreateOptions().setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
             var browser = driver.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome")
                     .setHeadless(true).setArgs(List.of("--disable-background-networking", "--disable-sync", "--disable-extensions")));
             var ctx = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                     .setServiceWorkers(ServiceWorkerPolicy.BLOCK).setAcceptDownloads(false))) {
            ctx.route("**/*", route -> { requests.incrementAndGet(); route.abort(); });
            var page = ctx.newPage();
            page.setDefaultTimeout(3500);
            page.setContent("<meta charset=UTF-8><meta http-equiv=Content-Security-Policy content=\"default-src 'none'; form-action 'none'; base-uri 'none'\"><main></main>");
            page.evaluate("""
                    items => {
                        for (let i=0; i<10; ++i) {
                            const q = items.find(q=>q.index===i);
                            const group = document.createElement('fieldset');
                            group.disabled = !q;
                            const title = document.createElement('legend');
                            title.textContent = q ? q.prompt : '';
                            group.append(title);
                            for(let j=0; j<4; ++j) {
                                const option = document.createElement('label');
                                const radio = document.createElement('input');
                                radio.type='radio'; radio.name='q'+i;
                                option.append(radio, document.createTextNode(q ? q.choices[j] : ''));
                                group.append(option);
                            }
                            document.querySelector('main').append(group);
                        }
                    }
                    """, questions.stream().map(q -> Map.of("index", q.index(), "prompt", q.prompt(), "choices", q.choices())).toList());
            var groups = page.locator("fieldset");
            check(groups.count() == 10 && page.locator(":checked").count() == 0);
            int filled = 0;
            for (var q : questions) {
                var row = groups.nth(q.index());
                check(row.locator("legend").textContent().equals(q.prompt()));
                check(row.locator("label").allTextContents().equals(q.choices()));
                int target = expected.get(q.index());
                if (target < 0) continue;
                row.locator("input").nth(target).check();
                filled++;
            }
            var read = (List<?>) page.evaluate("""
                    () => [...document.querySelectorAll('fieldset')].map(f =>
                        [...f.querySelectorAll('input')].findIndex(r=>r.checked))
                    """);
            for (int i = 0; i < 10; i++) check(expected.getOrDefault(i, -1).equals(read.get(i)));
            check(requests.get() == 0 && page.url().equals("about:blank") && page.locator(":checked").count() == filled);
            return new Counts(filled, 10 - filled, requests.get());
        }
    }
}
