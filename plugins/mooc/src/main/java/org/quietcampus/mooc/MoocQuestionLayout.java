package org.quietcampus.mooc;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import org.quietcampus.api.InputFailure;
import org.quietcampus.mooc.MoocReview.Part;
import org.quietcampus.mooc.MoocReview.Question;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.quietcampus.mooc.MoocConnector.require;

/** Reflow the verified fields in a disposable offline context, never the live page. */
final class MoocQuestionLayout {
    private MoocQuestionLayout() {}

    private static final String HEAD = """
            <!doctype html><html lang="zh-CN"><meta charset="utf-8">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; style-src 'unsafe-inline'">
            <style>
            *{box-sizing:border-box}
            body{background:white;margin:0;font:21px/1.75 "Microsoft YaHei",Arial;color:#161616}
            section{padding:24px;width:960px;background:white}
            li,header{display:flex;align-items:baseline;gap:12px}
            li{margin-top:15px;min-width:0}
            span{min-width:30px}
            div{flex:1;min-width:0;overflow-wrap:anywhere}
            img{display:inline-block;max-width:100%;height:auto;vertical-align:middle}
            ul{padding:0;margin:14px 0 0}
            ul.grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));column-gap:20px}
            ul.grid li{align-items:flex-start}
            </style><body>
            """;

    private static int field(StringBuilder html, List<Part> parts) throws InputFailure {
        int images = 0;
        for (var part : parts) {
            if (part.text().isEmpty()) {
                html.append("<img alt='' src='data:image/png;base64,")
                        .append(Base64.getEncoder().encodeToString(part.png())).append("'>");
                images++;
            } else {
                require(!part.text().isBlank());
                html.append(part.text().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"));
            }
        }
        return images;
    }

    static List<Part> render(Playwright driver, List<Question> questions) throws InputFailure, InterruptedException {
        require(questions.size() == 10);
        var html = new StringBuilder(HEAD);
        int count = 0;
        for (var q : questions) {
            html.append("<section><header><span>Q").append(q.index() + 1).append(".</span><div>");
            count += field(html, q.prompt());
            boolean grid = q.choices().stream().allMatch(c -> c.size() == 1 && c.getFirst().text().isEmpty());
            html.append("</div></header>").append(grid ? "<ul class='grid'>" : "<ul>");
            for (int i = 0; i < 4; i++) {
                html.append("<li><span>").append((char) ('A' + i)).append(".</span><div>");
                count += field(html, q.choices().get(i));
                html.append("</div></li>");
            }
            html.append("</ul></section>");
        }

        try (var browser = driver.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome")
                     .setHeadless(true).setArgs(List.of("--disable-background-networking", "--disable-sync")));
             var context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                     .setServiceWorkers(ServiceWorkerPolicy.BLOCK).setViewportSize(1100, 1700).setDeviceScaleFactor(1.25))) {
            context.route("**/*", route -> route.abort());
            var page = context.newPage();
            page.setDefaultTimeout(4500);
            page.setContent(html.toString());
            require(Boolean.TRUE.equals(page.evaluate("""
                    async count => {
                        await document.fonts.ready;
                        await Promise.all([...document.images].map(img => img.decode()));
                        const rows = [...document.querySelectorAll('section')];
                        return document.images.length === count && rows.length === 10 && rows.every(row => {
                            const b = row.getBoundingClientRect();
                            return b.height <= 2500 && row.scrollWidth <= row.clientWidth + 1 &&
                                row.querySelectorAll('li').length === 4 && [...row.querySelectorAll('img')].every(img => {
                                    const r = img.getBoundingClientRect();
                                    return r.width && r.height && r.left >= b.left && r.top >= b.top &&
                                        r.right <= b.right + 1 && r.bottom <= b.bottom + 1;
                                });
                        });
                    }
                    """, count)));
            var result = new ArrayList<Part>();
            int bytes = 0;
            for (int i = 0; i < questions.size(); i++) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                byte[] png = page.locator("section").nth(i).screenshot();
                bytes += png.length;
                require(bytes <= 35 * 1024 * 1024);
                result.add(new Part("", png));
            }
            return List.copyOf(result);
        }
    }
}
