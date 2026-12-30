import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ServiceWorkerPolicy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicInteger;

final class MoocListChecks {
    private static final Clock NOW = Clock.fixed(Instant.parse("2027-01-01T06:00:00Z"), ZoneId.of("Asia/Shanghai"));
    private static final String QUIZ = "第一周单元测试";
    private static final String WORK = "第五周作业";
    private static final String REVIEW = "<a href='#'>查看答卷</a>";
    private static final String PAGE = page();
    private static int checks;

    private static String page() {
        var html = new StringBuilder("""
                <!doctype html><meta charset="UTF-8">
                <meta http-equiv="Content-Security-Policy" content="default-src 'none'; form-action 'none'">
                <h1>测验与作业</h1>
                """);
        for (int i = 1; i <= 6; i++) {
            String quiz = i == 1 ? QUIZ : "第" + i + "周单元测试";
            String work = i == 5 ? WORK : "第" + i + "周作业";
            html.append("<article><h2>").append(quiz).append("</h2><p>截止时间：2026/12/28 10:00</p>")
                    .append(i == 1 ? "<p>已截止</p>" + REVIEW : "<button>开始测验</button>").append("</article>");
            html.append("<article><h2>").append(work).append("</h2><p>截止时间：2027/01/02 23:00</p>")
                    .append("<button>前往作答</button></article>");
        }
        return html.toString();
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("List guard check " + (checks + 1));
        checks++;
    }

    private static void rejectList(Page page, String html) {
        page.setContent(html);
        try {
            MoocQuizMetadata.entries(page);
            throw new AssertionError("Unexpected list");
        } catch (IllegalStateException expected) {
            checks++;
        }
    }

    private static String mockReview() {
        var html = new StringBuilder("""
                <!doctype html><meta charset="UTF-8">
                <meta http-equiv="Content-Security-Policy" content="default-src 'none'; form-action 'none'">
                <h1>第一周单元测试</h1><div class="j-list">
                """);
        for (int i = 0; i < 10; i++) {
            html.append("<section><div class='j-title'><div class='j-richTxt f-richEditorText'><p>")
                    .append(i < 2 ? "<img alt='图片题'>" : "&#8203;合成测试" + i + "&#8203;")
                    .append("</p></div></div><ol>");
            for (int k = 0; k < 4; k++) {
                html.append("<li><input type=radio disabled name='group").append(i)
                        .append("'").append(k == 0 ? " checked" : "")
                        .append("><label><span class='f-richEditorText'>")
                        .append(i == 2 && k > 0 ? "<img alt='图示选项'>" : "合成选项" + k)
                        .append("</span></label></li>");
            }
            html.append("</ol><aside>学生姓名、参考答案与得分不进入题面。</aside></section>");
        }
        return html.append("</div>").toString();
    }

    private static void rejectReview(Page page, String html) {
        page.setContent(html);
        try {
            MoocFirstWeek.synthetic(page, true, false);
            throw new AssertionError("Unexpected review");
        } catch (IllegalArgumentException expected) {
            checks++;
        }
    }

    private static void reviewChecks(Page page) {
        String template = mockReview();
        page.setContent(template);
        var approved = MoocFirstWeek.synthetic(page, true, false);
        check(approved.size() == 7 && approved.getFirst().ordinal() == 3 && approved.getLast().ordinal() == 9);
        check(approved.getFirst().question().prompt().equals("合成测试3"));
        check(approved.getFirst().question().options().equals(java.util.List.of("合成选项0", "合成选项1", "合成选项2", "合成选项3")));
        check(MoocFirstWeek.synthetic(page, true, true).equals(approved.subList(0, 1)));
        check(page.locator("input:checked").count() == 10);
        for (var item : approved) {
            check(ReviewRound.choose("mooc", item.question().prompt(), item.question().options(), false) == 1);
        }
        page.setContent(template.replace(" checked", ""));
        check(MoocFirstWeek.synthetic(page, true, false).equals(approved));
        page.setContent(template.replace("合成测试3", "合&#8203;&#8204;&#8205;成&#8206;&#8207;测&#8288;&#65279;试3"));
        check(MoocFirstWeek.synthetic(page, true, false).equals(approved));
        for (String rejected : new String[]{"题目&#8238;隐藏", "姓名", "https://example.invalid", "见图", "学生学号",
                "<sub>2</sub>", "<img alt='缺图'>", "答案解析：", "资料附件", "&#8203;"}) {
            page.setContent(template.replace("合成测试3", rejected));
            var ordinary = MoocFirstWeek.synthetic(page, true, false);
            check(ordinary.size() == 6 && ordinary.getFirst().ordinal() == 4);
        }
        page.setContent(template.replace(" disabled", ""));
        check(MoocFirstWeek.synthetic(page, false, false).equals(approved));
        rejectReview(page, template.replaceFirst(" disabled", ""));
        rejectReview(page, template.replace("第一周单元测试", "第二周单元测试"));
        rejectReview(page, template.replaceFirst("class='f-richEditorText'", "class='unknown'"));
        rejectReview(page, template.replaceFirst("<label>", "<span>"));
        page.setContent(template.replace("合成测试3", "新题目"));
        check(!MoocFirstWeek.synthetic(page, true, false).equals(approved));
        page.setContent(template.replace("合成选项1", "另一选项"));
        check(!MoocFirstWeek.synthetic(page, true, false).equals(approved));
    }

    public static void main(String[] args) {
        if (args.length != 0) throw new IllegalArgumentException("Fixtures only");
        var requests = new AtomicInteger();
        try (var pw = Playwright.create();
             var browser = pw.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true).setChannel("chrome"));
             var context = browser.newContext(new Browser.NewContextOptions().setJavaScriptEnabled(false)
                     .setServiceWorkers(ServiceWorkerPolicy.BLOCK).setAcceptDownloads(false).setOffline(true))) {
            context.setDefaultTimeout(3000);
            context.onRequest(request -> requests.incrementAndGet());
            context.route("**/*", route -> route.abort());
            var page = context.newPage();
            page.setContent(PAGE);
            var entries = MoocQuizMetadata.entries(page);
            check(entries.size() == 2 && entries.getFirst().target() == MoocQuizMetadata.Target.QUIZ
                    && entries.getLast().target() == MoocQuizMetadata.Target.WORK);
            check(MoocQuizMetadata.readOnlyReview(entries.getFirst(), NOW));
            check(!MoocQuizMetadata.readOnlyReview(entries.getLast(), NOW));
            for (String changed : new String[]{
                    PAGE.replace("已截止", "已完成"), PAGE.replace("已截止", "正在读取"),
                    PAGE.replace("已截止", "已截止，自动提交"), PAGE.replace("已截止", "已截止，倒计时"),
                    PAGE.replace("2026/12/28", "2027/01/02"), PAGE.replace(REVIEW, REVIEW + REVIEW),
                    PAGE.replace(REVIEW, "<button disabled>查看答卷</button>"),
                    PAGE.replace(REVIEW, "<button>开始测试</button>"),
                    PAGE.replace(REVIEW, REVIEW + "<button>重新作答</button>"),
                    PAGE.replace(REVIEW, REVIEW + "<input type=radio>")}) {
                page.setContent(changed);
                check(!MoocQuizMetadata.readOnlyReview(MoocQuizMetadata.entries(page).getFirst(), NOW));
            }
            page.setContent(PAGE.replace(QUIZ, "十一周单元测试"));
            check(MoocQuizMetadata.entries(page).size() == 1);
            page.setContent(PAGE.replace(WORK, "第五周作业补交"));
            check(MoocQuizMetadata.entries(page).size() == 1);
            rejectList(page, PAGE.replace("第2周单元测试", QUIZ));
            rejectList(page, PAGE.replace("第2周单元测试", "第１周单元测试"));
            rejectList(page, PAGE.replaceFirst("截止时间：2026/12/28 10:00", "截止日期待定"));
            reviewChecks(page);
            check(requests.get() == 0 && context.pages().size() == 1 && page.url().equals("about:blank"));
        }
        System.out.printf("MOOC_LIST_SYNTHETIC_OK checks=%d pageRequests=%d%n", checks, requests.get());
    }
}
