import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.WaitUntilState;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.time.Duration;
import java.util.regex.Pattern;

/** Single previously verified student course. No classroom, question, assignment or review clicks. */
final class YuketangQuizList {
    private static final String HOST = URI.create(YuketangRead.SITE).getHost();
    private static final Pattern REVIEW = Pattern.compile("^(?:查看解析|查看答卷|查看试卷|查看试题|查看答案|查看错题|试卷回顾|作业回顾|查看批改|查看结果|课后回顾|查看详情)$");
    private static final Pattern CLOSED = Pattern.compile("^(?:已结束|已截止|已过期|已批改|已交卷|已公布答案|已公布解析|已完成)$");
    private static final Pattern START = Pattern.compile("^(?:限时|开始考试|开始作答|进入考试|开始答题|交卷|重新作答|继续作答|去作答|去完成|进入课堂|立即签到)$");
    private static final Pattern END = Pattern.compile("^(?:没有更多(?:数据|内容)?了?|已加载全部|已全部加载|已到底|到底了)$");
    private static final Pattern TASK = Pattern.compile("习题|作业|测验|试题|试卷|课后练习|随堂题|考试|答题|小测");
    private static final Pattern HISTORY = Pattern.compile("回顾|回看|回放|查看解析|查看试题|查看答案|已截止|查看答卷|课后复习|试卷分析|课堂报告|课堂小结");
    private static String stage = "profile";

    private static void require(boolean ok) {
        if (!ok) throw new IllegalStateException();
    }

    private static boolean official(URI uri) {
        return "https".equals(uri.getScheme()) && HOST.equals(uri.getRawAuthority());
    }

    private static void safe(Page page) {
        require(official(URI.create(page.url())) && !YuketangWatch.hasPrompt(page));
        YuketangRead.safe(page);
    }

    private static int hits(Locator panel, Pattern label) {
        return YuketangCourseCheck.visible(panel.getByText(label));
    }

    private static boolean endHint(Page log) {
        // The footer can be a bare text node next to other text in its element.
        return log.locator("body").innerText().lines().map(String::strip).anyMatch(END.asMatchPredicate());
    }

    private static int namedControls(Locator panel) {
        Pattern named = Pattern.compile(HISTORY.pattern() + "|" + TASK.pattern());
        var names = new Locator.GetByRoleOptions().setName(named);
        int count = panel.getByRole(AriaRole.BUTTON, names).count()
                + panel.getByRole(AriaRole.LINK, names).count();
        for (var field : panel.locator("[title]:visible, [aria-label]:visible").all()) {
            for (String attr : new String[]{"title", "aria-label"}) {
                String hint = field.getAttribute(attr);
                if (hint != null && named.matcher(hint).find()) {
                    count++;
                    break;
                }
            }
        }
        return count;
    }

    private static void scan(Page page, String label, String key) {
        stage = "filter-" + key;
        safe(page);
        var filter = page.getByRole(AriaRole.RADIOGROUP);
        var choice = filter.getByText(label, new Locator.GetByTextOptions().setExact(true));
        if (choice.count() == 0) {
            System.out.println(key + "=ABSENT");
            return;
        }
        require(choice.count() == 1 && choice.isVisible());
        var content = page.getByRole(AriaRole.TABPANEL).last();
        boolean selected = YuketangCategories.selected(page, label);
        if (!selected) choice.click(new Locator.ClickOptions().setTimeout(5000));
        try {
            page.waitForCondition(() -> YuketangCategories.selected(page, label)
                    && YuketangCategories.current(page, label) != YuketangCategories.Result.NOT_READY,
                    new Page.WaitForConditionOptions().setTimeout(10000));
        } catch (TimeoutError incomplete) {
            System.out.println(key + "=NOT_READY");
            return;
        }
        page.waitForTimeout(1800);
        safe(page);
        require(YuketangCategories.selected(page, label));
        var mode = YuketangCategories.current(page, label);
        int rows = content.getByRole(AriaRole.HEADING, new Locator.GetByRoleOptions().setLevel(2)).count();
        System.out.printf("%s=%s rows=%d closedHints=%d reviewHints=%d startHints=%d%n",
                key, mode, rows, hits(content, CLOSED), hits(content, REVIEW), hits(content, START));
    }

    private static void confirmLog(Page log, String course, String group) {
        safe(log);
        var heading = log.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setLevel(1));
        require(heading.count() == 1 && heading.isVisible());
        var parts = heading.innerText().lines().map(String::strip).filter(s -> !s.isEmpty()).toList();
        require(parts.contains(course) && parts.contains(group)
                && YuketangCourseCheck.visible(YuketangRead.label(log, "学习日志")) == 1);
    }

    private static void auditVisibleHistory(Page log, String course, String group) {
        stage = "history-list";
        confirmLog(log, course, group);
        require(YuketangCategories.current(log, "课堂") == YuketangCategories.Result.PUBLISHED);
        var panel = log.getByRole(AriaRole.TABPANEL).last();
        var rows = panel.getByRole(AriaRole.HEADING, new Locator.GetByRoleOptions().setLevel(2));
        int first = rows.count();
        require(first > 0);
        String before = log.url();
        int tabs = log.context().pages().size();
        int scrolls = 0;
        while (scrolls < 3 && !endHint(log)) {
            int prior = rows.count();
            rows.last().scrollIntoViewIfNeeded(new Locator.ScrollIntoViewIfNeededOptions().setTimeout(4000));
            scrolls++;
            log.waitForTimeout(3000);
            confirmLog(log, course, group);
            require(before.equals(log.url()) && tabs == log.context().pages().size()
                    && YuketangCategories.current(log, "课堂") == YuketangCategories.Result.PUBLISHED);
            if (rows.count() <= prior) break;
        }
        System.out.printf("historyFirst=%d historyLoaded=%d scrolls=%d endHint=%b taskHints=%d recapHints=%d "
                        + "namedHints=%d explicitReview=%d closedHints=%d%n",
                first, rows.count(), scrolls, endHint(log),
                hits(panel, TASK), hits(panel, HISTORY), namedControls(panel), hits(panel, REVIEW), hits(panel, CLOSED));
    }

    private void inspect(BrowserContext context, String course, String group, boolean historyOnly) {
        stage = "home";
        context.setDefaultTimeout(12000);
        var page = context.pages().isEmpty() ? context.newPage() : context.pages().getFirst();
        require(context.pages().size() == 1 && page.url().equals("about:blank"));
        page.navigate(YuketangRead.SITE + "web", new Page.NavigateOptions()
                .setWaitUntil(WaitUntilState.DOMCONTENTLOADED).setTimeout(45000));
        System.out.println("homeLoaded=" + official(URI.create(page.url())));
        stage = "session";
        var signal = YuketangWatch.awaitStudent(page, course, System.nanoTime() + Duration.ofSeconds(85).toNanos(),
                () -> official(URI.create(page.url())));
        System.out.println("studentList=" + signal);
        if (signal != YuketangWatch.Signal.CLEAR) {
            System.out.printf("studentTab=%d loginPrompt=%b emptyView=%b%n", YuketangWatch.student(page).count(),
                    YuketangWatch.hasPrompt(page), page.locator("body").innerText().isBlank());
            return;
        }
        stage = "course";
        safe(page);
        var evidence = YuketangCourseCheck.inspect(page, course, group);
        System.out.println("courseAndGroup=" + evidence.adjacent());
        require(context.pages().size() == 1 && evidence.adjacent() && evidence.pageHints() == 0);
        var title = YuketangWatch.title(page, course);
        require(title.count() == 1 && title.isVisible());
        stage = "learning-log";
        title.click(new Locator.ClickOptions().setTimeout(8000).setPosition(8, 8));
        page.waitForCondition(() -> context.pages().size() == 2 || page.getByRole(AriaRole.RADIOGROUP).count() == 1,
                new Page.WaitForConditionOptions().setTimeout(15000));
        require(context.pages().size() <= 2);
        var log = context.pages().getLast();
        log.getByRole(AriaRole.RADIOGROUP).waitFor(new Locator.WaitForOptions().setTimeout(35000));
        confirmLog(log, course, group);
        System.out.printf("scopeConfirmed=true workTabHints=%d reviewHints=%d%n",
                hits(log.locator("body"), Pattern.compile("^(?:作业|课后作业|作业列表|学习任务|习题|习题回顾|试题回顾)$")),
                hits(log.locator("body"), REVIEW));
        scan(log, "课堂", "class");
        auditVisibleHistory(log, course, group);
        if (!historyOnly) {
            scan(log, "试卷", "paper");
            scan(log, "课堂", "class");
            scan(log, "线上学习", "online");
            scan(log, "课堂", "class");
            scan(log, "作业", "homework");
        }
        stage = "done";
    }

    private static void session(BrowserContext context) {
        stage = "session-only";
        var page = context.pages().isEmpty() ? context.newPage() : context.pages().getFirst();
        require(context.pages().size() == 1 && page.url().equals("about:blank"));
        page.navigate(YuketangRead.SITE + "web", new Page.NavigateOptions()
                .setWaitUntil(WaitUntilState.DOMCONTENTLOADED).setTimeout(60000));
        var tab = YuketangWatch.student(page);
        try {
            tab.waitFor(new Locator.WaitForOptions().setTimeout(60000));
        } catch (TimeoutError pending) {
            // A QR prompt can precede a restored tab. Do not click or reload.
        }
        require(context.pages().size() == 1 && official(URI.create(page.url())));
        var login = page.getByText(Pattern.compile("扫码登录|账号登录|登录已失效|请重新登录"));
        boolean prompt = login.all().stream().anyMatch(Locator::isVisible);
        boolean ready = tab.count() == 1 && tab.isVisible() && !YuketangWatch.hasPrompt(page);
        System.out.printf("homeOnly=true studentTab=%b loginPrompt=%b%n", ready, prompt);
        stage = "done";
    }

    public static void main(String[] args) {
        var probe = new YuketangQuizList();
        try {
            boolean sessionOnly = args.length == 1 && args[0].equals("--session");
            boolean historyOnly = args.length == 3 && args[2].equals("--history");
            require(sessionOnly || ((args.length == 2 || historyOnly) && !args[0].isBlank() && !args[1].isBlank()));
            var profile = YuketangRead.PROFILE;
            require(Files.isDirectory(profile, LinkOption.NOFOLLOW_LINKS) && profile.toRealPath().equals(profile)
                    && Files.isDirectory(profile.resolve("Default"), LinkOption.NOFOLLOW_LINKS));
            stage = "launch";
            var options = new BrowserType.LaunchPersistentContextOptions().setChannel("chrome").setHeadless(true)
                    .setAcceptDownloads(false).setLocale("zh-CN").setTimezoneId("Asia/Shanghai").setViewportSize(1600, 960);
            try (var pw = Playwright.create(); var context = pw.chromium().launchPersistentContext(profile, options)) {
                if (sessionOnly) session(context);
                else probe.inspect(context, args[0], args[1], historyOnly);
            }
        } catch (Exception failure) {
            System.out.printf("stopped=%s category=%s%n", stage, failure.getClass().getSimpleName());
            System.exit(2);
        }
        if (!stage.equals("done")) System.exit(2);
    }
}
