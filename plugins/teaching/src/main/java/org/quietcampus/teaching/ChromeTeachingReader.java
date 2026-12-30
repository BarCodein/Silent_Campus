package org.quietcampus.teaching;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.WebSocketRoute;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import com.microsoft.playwright.options.WaitUntilState;
import org.quietcampus.api.InputFailure;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.quietcampus.teaching.TeachingDom.*;
import static org.quietcampus.teaching.TeachingInput.checkInterrupted;
import static org.quietcampus.teaching.TeachingInput.require;

/** 仅显式启用。专用配置登录由宿主负责，不提供凭据或课堂操作接口。 */
public final class ChromeTeachingReader implements TeachingReader {
    static final String MOOC = "https://www.icourse163.org/";
    static final String RAIN = "https://www.yuketang.cn/web";
    private static final Pattern ACTION = Pattern.compile(
            "lesson|enter|signin|check.?in|attendance|submit|chat|message|answer|exam|join|live|logout|register|delete",
            Pattern.CASE_INSENSITIVE);
    private final Path profile;

    public ChromeTeachingReader(Path dedicatedProfile) {
        profile = dedicatedProfile.toAbsolutePath().normalize();
        require(profile.getParent() != null && profile.getParent().getParent() != null
                && !profile.getFileName().toString().equalsIgnoreCase("User Data")
                && !profile.getFileName().toString().equalsIgnoreCase("Default"));
    }

    @Override
    public synchronized View read(CourseBinding binding) throws InputFailure, InterruptedException {
        checkInterrupted();
        if (!Files.isDirectory(profile, LinkOption.NOFOLLOW_LINKS)) {
            throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        }
        try (var playwright = driver();
             var context = playwright.chromium().launchPersistentContext(profile, options())) {
            return collect(context, binding);
        } catch (InputFailure failure) {
            // Browser shutdown errors can include local paths or page data.
            throw new InputFailure(failure.reason());
        } catch (RuntimeException failure) {
            checkInterrupted();
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
    }

    static Playwright driver() {
        return Playwright.create(new Playwright.CreateOptions().setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
    }

    static BrowserType.LaunchPersistentContextOptions options() {
        return new BrowserType.LaunchPersistentContextOptions().setChannel("chrome").setHeadless(true)
                .setAcceptDownloads(false).setServiceWorkers(ServiceWorkerPolicy.BLOCK)
                .setLocale("zh-CN").setTimezoneId("Asia/Shanghai").setTimeout(30000);
    }

    static boolean allowed(String url, boolean mooc, boolean navigation) {
        try {
            URI uri = URI.create(url);
            if (!"https".equals(uri.getScheme()) || !(mooc ? "www.icourse163.org" : "www.yuketang.cn")
                    .equals(uri.getRawAuthority()) || ACTION.matcher(url).find()) return false;
            String path = uri.getRawPath();
            if (path.contains("%") || path.contains("..") || path.contains("//")) return false;
            if (!navigation) return uri.getQuery() == null || !ACTION.matcher(uri.getQuery()).find();
            if (url.contains("%") || uri.getRawQuery() != null
                    && !uri.getRawQuery().matches("(?:userId|tid|cid|courseId|classId)=[0-9]{1,24}")) return false;
            String hash = uri.getFragment() == null ? "" : uri.getFragment();
            if (mooc) {
                return path.matches("/(?:home[.]htm|learn/[a-zA-Z0-9_-]+)?")
                        && hash.matches("(?:/learn/(?:quizlist|announce)|/home/(?:course|study))?");
            }
            return path.matches("/web(?:/(?:log|study-log)(?:/[0-9]+)?)?/?")
                    && hash.matches("(?:/(?:log|study-log)(?:/[0-9]+)?)?");
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    static View collect(BrowserContext context, CourseBinding binding) throws InputFailure, InterruptedException {
        boolean mooc = MoocInput.ID.equals(binding.source().pluginId());
        try {
            require(mooc || YuketangInput.ID.equals(binding.source().pluginId()));
            require(context.pages().size() <= 1);
            context.setDefaultTimeout(12000);
            context.routeWebSocket("**/*", WebSocketRoute::close);
            context.route("**/*", route -> {
                var request = route.request();
                if ("GET".equals(request.method()) && allowed(request.url(), mooc, request.isNavigationRequest())) {
                    route.fallback();
                } else {
                    route.abort();
                }
            });
            Page home = context.pages().isEmpty() ? context.newPage() : context.pages().getFirst();
            require(home.url().equals("about:blank"));
            home.navigate(mooc ? MOOC : RAIN,
                    new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED).setTimeout(30000));
            var page = mooc ? moocList(home, binding) : rainLog(home, binding);
            check(page, binding);
            if (!mooc) return new View(binding, allLessons(page, binding));
            var rows = mooc(page, binding);
            check(page, binding);
            require(rows.equals(mooc(page, binding)));
            check(page, binding);
            return new View(binding, rows);
        } catch (IllegalArgumentException invalid) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        } catch (PlaywrightException unavailable) {
            checkInterrupted();
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
    }

    private static List<Row> allLessons(Page page, CourseBinding binding)
            throws InputFailure, InterruptedException {
        var rows = rain(page, binding);
        for (int scrolls = 0; scrolls <= 8; scrolls++) {
            check(page, binding);
            var panel = logPanel(page, binding);
            if (complete(panel)) {
                require(rows.equals(rain(page, binding)) && complete(panel));
                check(page, binding);
                return rows;
            }
            require(scrolls < 8);
            panel.getByRole(AriaRole.HEADING, new Locator.GetByRoleOptions().setLevel(2))
                    .last().scrollIntoViewIfNeeded();
            page.waitForTimeout(2500);
            check(page, binding);
            var expanded = rain(page, binding);
            require(expanded.size() >= rows.size() && expanded.subList(0, rows.size()).equals(rows));
            require(expanded.size() > rows.size() || complete(logPanel(page, binding)));
            rows = expanded;
        }
        throw new InputFailure(InputFailure.Reason.INVALID_DATA);
    }

    private static Page moocList(Page home, CourseBinding binding) throws InputFailure, InterruptedException {
        var courses = role(home, AriaRole.BUTTON, "我的课程").or(role(home, AriaRole.LINK, "个人中心"));
        landing(home, binding, courses);
        var center = follow(home, binding, only(courses));
        var title = text(center.locator("body"), binding.course());
        ready(center, binding, title);
        only(center.getByText(Pattern.compile("^MOOC课程(?:\\s*[（(]?\\d+[)）]?)?$"))
                .filter(new Locator.FilterOptions().setVisible(true)));
        var target = courseCard(center.locator("body"), binding, true);
        var link = only(target.locator("xpath=ancestor-or-self::a[1]"));
        var page = follow(center, binding, link);
        var nav = role(page, AriaRole.LINK, "测验与作业");
        ready(page, binding, nav);
        courseHeading(page, binding);
        page = follow(page, binding, only(nav));
        ready(page, binding, role(page, AriaRole.HEADING, "测验与作业"));
        return page;
    }

    private static Page rainLog(Page home, CourseBinding binding) throws InputFailure, InterruptedException {
        var student = role(home, AriaRole.TAB, "我听的课");
        landing(home, binding, student);
        if (!"true".equals(only(student).getAttribute("aria-selected"))) {
            require(follow(home, binding, student) == home);
        }
        var panel = role(home, AriaRole.TABPANEL, "我听的课");
        ready(home, binding, text(panel, binding.course()));
        require("true".equals(only(student).getAttribute("aria-selected")));
        var title = courseCard(only(panel), binding, false);
        var log = follow(home, binding, title);
        ready(log, binding, log.getByRole(AriaRole.RADIOGROUP));
        courseHeading(log, binding);
        only(text(log.locator("body"), "学习日志"));
        var radio = classroom(log);
        if (!radio.isChecked()) {
            var previous = only(log.getByRole(AriaRole.TABPANEL)).innerText();
            require(follow(log, binding, radio) == log);
            log.waitForCondition(() -> login(log) || radio.isChecked()
                    && !previous.equals(log.getByRole(AriaRole.TABPANEL).first().innerText()));
        }
        check(log, binding);
        return log;
    }

    private static void landing(Page page, CourseBinding binding, Locator expected)
            throws InputFailure, InterruptedException {
        try {
            page.waitForCondition(() -> expired(page) || (!login(page) && expected.first().isVisible()),
                    new Page.WaitForConditionOptions().setTimeout(45000));
        } catch (TimeoutError timeout) {
            checkInterrupted();
            if (login(page)) throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            throw timeout;
        }
        check(page, binding);
    }

    private static void ready(Page page, CourseBinding binding, Locator expected)
            throws InputFailure, InterruptedException {
        page.waitForCondition(() -> login(page) || expected.first().isVisible());
        check(page, binding);
    }

    private static void check(Page page, CourseBinding binding) throws InputFailure, InterruptedException {
        checkInterrupted();
        require(allowed(page.url(), MoocInput.ID.equals(binding.source().pluginId()), true));
        verify(page, binding);
    }

    private static Page follow(Page page, CourseBinding binding, Locator target)
            throws InputFailure, InterruptedException {
        check(page, binding);
        only(target);
        var link = target.locator("xpath=ancestor-or-self::a[1]");
        if (link.count() != 0) {
            String href = link.getAttribute("href");
            require(href != null && !href.isBlank() && allowed(URI.create(page.url()).resolve(href).toString(),
                    MoocInput.ID.equals(binding.source().pluginId()), true));
        }
        require(target.locator("xpath=ancestor-or-self::form").count() == 0);
        List<Page> before = page.context().pages();
        target.click(new Locator.ClickOptions().setTimeout(5000));
        var opened = page.context().pages().stream().filter(candidate -> !before.contains(candidate)).toList();
        require(opened.size() <= 1);
        return opened.isEmpty() ? page : opened.getFirst();
    }
}
