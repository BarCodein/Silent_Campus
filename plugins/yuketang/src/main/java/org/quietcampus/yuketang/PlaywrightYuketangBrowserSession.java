package org.quietcampus.yuketang;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import com.microsoft.playwright.options.LoadState;
import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Real Playwright transport for the official read-only path. Selectors and visible labels
 * are intentionally fail-closed and still require a separate authorized live read-only run;
 * offline tests use the same parser through injected page snapshots.
 */
final class PlaywrightYuketangBrowserSession implements YuketangBrowserSession {
    private static final String[] ACCOUNT_SELECTORS = {
            "[data-account-label]", "[class*='account-name']", "[class*='accountName']",
            "[class*='user-name']", "[class*='userName']", "[class*='nickname']", "[class*='username']"
    };
    private static final String[] DEPLOYMENT_SELECTORS = {
            "[data-deployment]", "[class*='school-name']", "[class*='schoolName']",
            "[class*='tenant']", "[class*='campus']", "[class*='organization']"
    };
    private static final String[] CARD_SELECTORS = {
            "[data-course-id]", "[class*='course-card']", "[class*='courseCard']",
            "[class*='course-item']", "[class*='courseItem']", "[class*='my-course']", "[class*='myCourse']"
    };
    private static final String[] CARD_TITLE_SELECTORS = {
            "[data-course-title]", "[class*='course-title']", "[class*='courseTitle']",
            "[class*='title']", "h3", "h4", "a"
    };
    private static final String[] CARD_CLASS_SELECTORS = {
            "[data-class-label]", "[class*='class-label']", "[class*='classLabel']",
            "[class*='class-name']", "[class*='className']", "[class*='group']", "[class*='tag']",
            "[class*='subtitle']"
    };
    private static final String[] COURSE_HEADING_SELECTORS = {
            "[data-course-heading]", "[class*='course-name']", "[class*='courseName']",
            "[class*='course-title']", "[class*='courseTitle']", "h1", "h2"
    };
    private static final String[] CLASS_HEADING_SELECTORS = {
            "[data-class-label]", "[class*='class-label']", "[class*='classLabel']",
            "[class*='class-name']", "[class*='className']", "[class*='group']", "[class*='subtitle']"
    };
    private static final String[] TASK_ITEM_SELECTORS = {
            "[data-task-id]", "[class*='exam-item']", "[class*='assignment-item']", "[class*='homework-item']"
    };
    private static final List<String> NOTICE_MARKERS = List.of("正在上课", "上课中", "进入课堂", "开始上课",
            "直播", "签到", "上课");

    private final Playwright playwright;
    private final BrowserContext context;
    private final Page page;
    private boolean closed;

    PlaywrightYuketangBrowserSession(Path profile, Duration timeout) {
        Objects.requireNonNull(profile);
        Objects.requireNonNull(timeout);
        double timeoutMillis = Math.clamp(timeout.toMillis(), 1, 20_000);
        Playwright created = Playwright.create(new Playwright.CreateOptions()
                .setEnv(java.util.Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        BrowserContext launched = null;
        try {
            BrowserType.LaunchPersistentContextOptions options = new BrowserType.LaunchPersistentContextOptions()
                    .setChannel("chrome")
                    .setHeadless(true)
                    .setServiceWorkers(ServiceWorkerPolicy.BLOCK)
                    .setTimeout(timeoutMillis)
                    .setAcceptDownloads(false)
                    .setArgs(List.of("--disable-extensions", "--disable-notifications",
                            "--disable-sync", "--disable-background-networking"));
            launched = created.chromium().launchPersistentContext(profile, options);
            launched.setDefaultTimeout(timeoutMillis);
            launched.setDefaultNavigationTimeout(timeoutMillis);
            launched.routeWebSocket("**/*", socket -> socket.close());
            launched.route("**/*", route -> {
                Request request = route.request();
                if (Thread.currentThread().isInterrupted() || java.util.Set.of("image", "media", "eventsource")
                        .contains(request.resourceType())) {
                    route.abort();
                    return;
                }
                if (YuketangNavigationPolicy.allowedRequest(request.url(), request.method(),
                        request.isNavigationRequest())) {
                    route.resume();
                } else {
                    route.abort();
                }
            });
            Page first = launched.pages().isEmpty() ? launched.newPage() : launched.pages().getFirst();
            first.setDefaultTimeout(timeoutMillis);
            first.setDefaultNavigationTimeout(timeoutMillis);
            this.playwright = created;
            this.context = launched;
            this.page = first;
        } catch (RuntimeException failure) {
            if (launched != null) {
                try {
                    launched.close();
                } catch (RuntimeException ignored) {
                    // Keep the launch failure classified by the factory.
                }
            }
            try {
                created.close();
            } catch (RuntimeException ignored) {
                // Keep the launch failure classified by the factory.
            }
            throw failure;
        }
    }

    @Override
    public YuketangDirectoryView readDirectory(String courseHint) throws InputFailure, InterruptedException {
        ensureOpen();
        checkInterrupted();
        try {
            navigateHome();
            if (PlaywrightPageSupport.loginPromptVisible(page)) {
                return new YuketangDirectoryView(YuketangPageState.LOGIN_REQUIRED, "", "", List.of());
            }
            if (!PlaywrightPageSupport.openDirectoryTab(page)) {
                return new YuketangDirectoryView(PlaywrightPageSupport.loginPromptVisible(page)
                        ? YuketangPageState.LOGIN_REQUIRED : YuketangPageState.UNAVAILABLE, "", "", List.of());
            }
            checkInterrupted();
            if (!YuketangNavigationPolicy.allowedPageUrl(page.url())) {
                return new YuketangDirectoryView(YuketangPageState.INVALID, "", "", List.of());
            }
            String account = identity(ACCOUNT_SELECTORS);
            String deployment = identity(DEPLOYMENT_SELECTORS);
            if (account.isBlank() || deployment.isBlank()) {
                return new YuketangDirectoryView(YuketangPageState.INVALID, account, deployment, List.of());
            }
            List<YuketangCourseCardView> cards = new ArrayList<>();
            for (CardHandle handle : cardHandles()) {
                cards.add(handle.view());
            }
            return new YuketangDirectoryView(YuketangPageState.READY, account, deployment, cards);
        } catch (PlaywrightException failure) {
            return new YuketangDirectoryView(YuketangPageState.UNAVAILABLE, "", "", List.of());
        } catch (RuntimeException failure) {
            return new YuketangDirectoryView(YuketangPageState.INVALID, "", "", List.of());
        }
    }

    private String identity(String[] selectors) {
        var labels = page.locator(String.join(",", selectors)).filter(new Locator.FilterOptions().setVisible(true));
        return labels.count() == 1 ? labels.innerText().strip() : "";
    }

    @Override public boolean closeAfterPull() { return true; }

    @Override
    public YuketangLogStream openClassroomLogs(CourseConnector.Binding binding, String expectedAccount)
            throws InputFailure, InterruptedException {
        Objects.requireNonNull(binding);
        ensureOpen();
        checkInterrupted();
        if (!"classroom".equals(binding.section())) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
        try {
            navigateHome();
            if (PlaywrightPageSupport.loginPromptVisible(page)) {
                throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            }
            if (!PlaywrightPageSupport.openDirectoryTab(page)) {
                if (PlaywrightPageSupport.loginPromptVisible(page)) {
                    throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
                }
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            if (!YuketangNavigationPolicy.allowedPageUrl(page.url())) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            String account = YuketangLiveParser.visibleText(identity(ACCOUNT_SELECTORS), 256);
            String deployment = YuketangLiveParser.visibleText(identity(DEPLOYMENT_SELECTORS), 256);
            if (!expectedAccount.equals(account)) throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            List<CardHandle> matching = new ArrayList<>();
            for (CardHandle handle : cardHandles()) {
                try {
                    String title = YuketangLiveParser.visibleText(handle.view().title(), 256);
                    String classLabel = YuketangLiveParser.visibleText(handle.view().classLabel(), 256);
                    if (title.equals(binding.course()) && classLabel.equals(binding.group())) {
                        matching.add(handle);
                    }
                } catch (InputFailure invalid) {
                    throw invalid;
                }
            }
            if (matching.size() != 1) {
                throw new InputFailure(matching.isEmpty()
                        ? InputFailure.Reason.UNAVAILABLE : InputFailure.Reason.INVALID_DATA);
            }
            CardHandle card = matching.getFirst();
            String title = YuketangLiveParser.visibleText(card.view().title(), 256);
            if (card.titleLocator() == null || !card.view().openNotice().isBlank()
                    || !title.equals(card.titleLocator().innerText().strip())
                    || !YuketangNavigationPolicy.allowedClick(title, binding.course())) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            checkInterrupted();
            card.titleLocator().click();
            page.waitForTimeout(400.0);
            checkInterrupted();
            if (!YuketangNavigationPolicy.allowedPageUrl(page.url())) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            Locator learningLog = page.getByText("学习日志", new Page.GetByTextOptions().setExact(true))
                    .filter(new Locator.FilterOptions().setVisible(true));
            if (learningLog.count() != 1) throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            checkInterrupted();
            learningLog.click();
            page.waitForTimeout(300.0);
            if (!YuketangNavigationPolicy.allowedPageUrl(page.url())) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            String headingCourse = PlaywrightPageSupport.firstVisibleText(page, COURSE_HEADING_SELECTORS);
            String headingClass = PlaywrightPageSupport.firstVisibleText(page, CLASS_HEADING_SELECTORS);
            if (headingCourse.isBlank()) {
                headingCourse = PlaywrightPageSupport.firstVisibleText(page, CARD_TITLE_SELECTORS);
            }
            if (headingClass.isBlank()) {
                headingClass = PlaywrightPageSupport.firstVisibleText(page, CARD_CLASS_SELECTORS);
            }
            Locator classroom = page.getByText("课堂", new Page.GetByTextOptions().setExact(true))
                    .filter(new Locator.FilterOptions().setVisible(true));
            boolean entryPresent = classroom.count() == 1;
            YuketangLiveParser.logHeader(new YuketangLogHeaderView(YuketangPageState.READY, account,
                    deployment, headingCourse, headingClass, entryPresent, YuketangTaskAvailability.UNKNOWN),
                    expectedAccount, binding);
            if (entryPresent) {
                if (!YuketangNavigationPolicy.allowedClick("课堂", binding.course())) {
                    throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                }
                checkInterrupted();
                classroom.click();
                page.waitForTimeout(300.0);
                if (!YuketangNavigationPolicy.allowedPageUrl(page.url())) {
                    throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                }
            }
            YuketangTaskAvailability tasks = taskAvailability();
            YuketangLogHeaderView header = new YuketangLogHeaderView(YuketangPageState.READY, account,
                    deployment, headingCourse, headingClass, entryPresent, tasks);
            return new PlaywrightYuketangLogStream(page, header);
        } catch (InputFailure failure) {
            throw failure;
        } catch (PlaywrightException failure) {
            if (PlaywrightPageSupport.loginPromptVisible(page)) {
                throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            }
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        } catch (RuntimeException failure) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            context.close();
        } catch (RuntimeException ignored) {
            // Closing must remain idempotent.
        }
        try {
            playwright.close();
        } catch (RuntimeException ignored) {
            // Closing must remain idempotent.
        }
    }

    private void navigateHome() throws InputFailure {
        page.navigate(YuketangNavigationPolicy.OFFICIAL_WEB);
        page.waitForLoadState(LoadState.DOMCONTENTLOADED);
        if (!YuketangNavigationPolicy.allowedPageUrl(page.url())) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
    }

    private YuketangTaskAvailability taskAvailability() {
        try {
            if (PlaywrightPageSupport.visibleText(page, "未发布")) {
                return YuketangTaskAvailability.UNPUBLISHED;
            }
            if (PlaywrightPageSupport.visibleText(page, "暂无试卷")
                    || PlaywrightPageSupport.visibleText(page, "暂无作业")
                    || PlaywrightPageSupport.visibleText(page, "暂无任务")) {
                return YuketangTaskAvailability.EMPTY_CONFIRMED;
            }
            if (!PlaywrightPageSupport.firstVisibleText(page, TASK_ITEM_SELECTORS).isBlank()) {
                return YuketangTaskAvailability.PRESENT;
            }
        } catch (RuntimeException ignored) {
            // Unknown task evidence stays unknown.
        }
        return YuketangTaskAvailability.UNKNOWN;
    }

    private List<CardHandle> cardHandles() {
        Locator cards = null;
        for (String selector : CARD_SELECTORS) {
            try {
                Locator candidate = page.locator(selector);
                if (PlaywrightPageSupport.firstVisible(candidate) != null) {
                    cards = candidate;
                    break;
                }
            } catch (RuntimeException ignored) {
                // Try the next bounded selector.
            }
        }
        if (cards == null) {
            return List.of();
        }
        List<CardHandle> result = new ArrayList<>();
        try {
            int count = cards.count();
            if (count > 500) throw new IllegalStateException("Incomplete directory");
            for (int index = 0; index < count; index++) {
                Locator card = cards.nth(index);
                if (!card.isVisible()) {
                    continue;
                }
                String title = PlaywrightPageSupport.firstVisibleText(card, CARD_TITLE_SELECTORS);
                String classLabel = PlaywrightPageSupport.firstVisibleText(card, CARD_CLASS_SELECTORS);
                String inner = PlaywrightPageSupport.safeInnerText(card);
                List<String> lines = PlaywrightPageSupport.nonBlankLines(inner);
                String notice = lines.stream().filter(this::isNoticeLine).reduce((left, right) -> left + " " + right)
                        .orElse("");
                if (title.isBlank() || classLabel.isBlank()) {
                    List<String> plain = lines.stream().filter(line -> !isNoticeLine(line)).toList();
                    if (title.isBlank() && !plain.isEmpty()) {
                        title = plain.getFirst();
                    }
                    if (classLabel.isBlank() && plain.size() > 1) {
                        classLabel = String.join(" ", plain.subList(1, plain.size()));
                    }
                }
                String noticeKey = firstNonBlank(
                        PlaywrightPageSupport.attribute(card, "data-lesson-id"),
                        PlaywrightPageSupport.attribute(card, "data-notice-id"),
                        PlaywrightPageSupport.attribute(card, "data-id"));
                long revision = PlaywrightPageSupport.revision(card);
                Locator titleLocator = PlaywrightPageSupport.firstVisibleIn(card, CARD_TITLE_SELECTORS);
                YuketangCourseCardView view = new YuketangCourseCardView(title, classLabel, noticeKey, revision,
                        notice);
                result.add(new CardHandle(card, titleLocator, view));
            }
        } catch (RuntimeException incomplete) {
            throw new IllegalStateException("Incomplete course directory");
        }
        return List.copyOf(result);
    }

    private boolean isNoticeLine(String line) {
        return NOTICE_MARKERS.stream().anyMatch(line::contains);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Yuketang browser session is closed");
        }
    }

    private static void checkInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
    }

    private record CardHandle(Locator root, Locator titleLocator, YuketangCourseCardView view) {
    }
}
