package org.quietcampus.mooc;

import com.microsoft.playwright.*;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import com.microsoft.playwright.options.WaitUntilState;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import static org.quietcampus.api.CourseConnector.*;
import static org.quietcampus.mooc.MoocConnector.*;
import static org.quietcampus.mooc.MoocConnector.Signal.*;

final class MoocBrowser implements Pages {
    private static final String HOME = "https://www.icourse163.org/";
    private static final Pattern LEGACY_TERM = Pattern.compile("第[一二三四五六七八九十百0-9]+(?:次开课|期|学期)|20\\d\\d[-年春秋][^\\n]{0,24}学期");
    private static final Pattern TASK = Pattern.compile("作业|测验|测试");
    private static final Pattern PUBLIC_BOOTSTRAP_URL = Pattern.compile(
            "https://mc\\.stu\\.126\\.net/rc/bootstraps/main/bootstrap\\.js(?:%3Ft=|\\?t=)[0-9]{1,32}");
    private static final double HOME_BLOCK_GRACE_MS = 2000;
    private static final double HOME_LOGIN_STABLE_MS = 2000;
    private static final Pattern STATIC_SCRIPT_HOST = Pattern.compile(
            "(?:[a-zA-Z0-9-]+\\.)*(?:icourse163\\.org|edu-image\\.nosdn\\.127\\.net|"
                    + "edu-cms\\.nosdn\\.127\\.net|edu-ws\\.nosdn\\.127\\.net|"
                    + "edu-common\\.nosdn\\.127\\.net)");
    List<MoocReview.Part> questionScreenshots(List<MoocReview.Question> questions)
            throws InputFailure, InterruptedException {
        return MoocQuestionLayout.render(driver, questions);
    }

    private Playwright driver;
    private BrowserContext browser;
    private Page center;
    private Page course;
    private Path exerciseProfile;
    private Selection query;
    private Directory original;
    private Locator blocks;
    private List<MoocSnapshot.Row> collected;
    private boolean spoc;
    private String expectedCourse;
    private boolean blocked;
    private boolean blockedNavigation;
    private boolean openingCard;
    private boolean clientCard;
    private String assessmentDocument;
    private boolean openingAssessment;
    private BiConsumer<String, Integer> sink = (key, count) -> {};
    private final Set<Signal> recordedVisible = EnumSet.noneOf(Signal.class);
    private final Set<Request> allowedRequests = Collections.synchronizedSet(
            Collections.newSetFromMap(new IdentityHashMap<>()));
    private final Replay replay;
    private final BiPredicate<String, BrowserContext> arrival;
    private final boolean includeOwnerList;
    private final boolean restoring;
    private boolean ownerWindow;
    private BooleanSupplier confirmHome;
    private Page homePage;

    private MoocEnrollment directoryLoad;
    private MoocEnrollment.Offering offering;
    private BooleanSupplier cancelled = () -> false;

    MoocBrowser() { this(null); }

    // Replays run in an offline context. The normal request policy runs before fulfillment.
    interface Replay extends Consumer<Route> {
        default void popup(Page page) {}
    }

    MoocBrowser(Replay replay) { this(replay, null); }

    MoocBrowser(Replay replay, BiPredicate<String, BrowserContext> arrival) {
        this(replay, arrival, false);
    }

    static MoocBrowser ownerList(Replay replay, BiPredicate<String, BrowserContext> arrival) {
        return new MoocBrowser(replay, Objects.requireNonNull(arrival), true);
    }

    static MoocBrowser restore(Replay replay) {
        return restore(replay, false);
    }

    static MoocBrowser restore(Replay replay, boolean visible) {
        var browser = new MoocBrowser(replay, null, true);
        browser.ownerWindow = visible;
        return browser;
    }

    static MoocBrowser assistedRestore(BooleanSupplier confirmHome) {
        var browser = restore(null, true);
        browser.confirmHome = Objects.requireNonNull(confirmHome);
        return browser;
    }

    private MoocBrowser(Replay replay, BiPredicate<String, BrowserContext> arrival, boolean includeOwnerList) {
        this.replay = replay;
        this.arrival = arrival;
        this.includeOwnerList = includeOwnerList;
        this.restoring = includeOwnerList && arrival == null;
    }

    @Override public void cancellation(BooleanSupplier cancelled) { this.cancelled = cancelled; }

    @Override public void diagnostics(BiConsumer<String, Integer> sink) { this.sink = sink; }

    @Override public boolean timedOut(Throwable failure) { return failure instanceof TimeoutError; }

    private void visible(Signal signal) {
        if (recordedVisible.add(signal)) signal.emit(sink, 1);
    }

    private boolean loginVisible(Page page) {
        if (challenge(page)) return false;
        boolean shown = login(page);
        if (shown) visible(LOGIN_VISIBLE);
        return shown;
    }

    private boolean challenge(Page page) {
        if (!publicCourse() || !challengeVisible(page)) return false;
        visible(CHALLENGE_HINT);
        blocked = true;
        return true;
    }

    static boolean challengeVisible(Page page) {
        return page.getByText(Pattern.compile("^(安全验证|请完成安全验证|请完成验证|滑动验证|拖动滑块完成验证)$"))
                .filter(new Locator.FilterOptions().setVisible(true)).count() > 0;
    }

    private boolean stableLogin(Page page, Locator mine, Locator personal) {
        try {
            page.waitForCondition(() -> mine.isVisible() || personal.isVisible() || !login(page),
                    new Page.WaitForConditionOptions().setTimeout(HOME_LOGIN_STABLE_MS));
            return false;
        } catch (TimeoutError stillVisible) {
            return !mine.isVisible() && !personal.isVisible() && login(page);
        }
    }

    private boolean publicCourse() { return query.section().equals("mooc"); }

    private boolean homeAddress(String url) {
        return homeAddress(url, publicCourse());
    }

    static boolean homeAddress(String url, boolean primary) {
        if (!url.startsWith(HOME)) return false;
        if (primary && url.substring(HOME.length()).matches("home\\.htm\\?userId=[1-9][0-9]{0,23}#/home/course")) {
            return true;
        }
        return url.equals(HOME) || url.substring(HOME.length()).matches(
                "(?:home|user|personal)(?:\\.htm|/index\\.htm)?(?:\\?userId=[0-9]+)?"
                        + "(?:#/?(?:home|course|learn|myCourse)?/?)?");
    }

    private static boolean optionalScript(Request request) {
        return request.resourceType().equals("script") && Set.of(
                "https://acstatic-dun.126.net/tool.min.js",
                "https://webzj.netstatic.net/webzj_cdn101/message4.js").contains(request.url());
    }

    private static boolean knownStaticHost(String address) {
        try {
            URI uri = URI.create(address);
            String host = uri.getHost();
            return "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getRawUserInfo() == null && uri.getPort() == -1
                    && host != null
                    && (host.equals("mc.stu.126.net") || STATIC_SCRIPT_HOST.matcher(host).matches());
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private void scriptOutcome(Request request) {
        if (!request.resourceType().equals("script")) return;
        if (optionalScript(request)) {
            OPTIONAL_SCRIPT.emit(sink, 1);
            return;
        }
        REQUIRED_SCRIPT.emit(sink, 1);
        if (PUBLIC_BOOTSTRAP_URL.matcher(request.url()).matches()) {
            BOOTSTRAP_SCRIPT.emit(sink, 1);
        } else if (knownStaticHost(request.url())) {
            STATIC_HOST_UNMATCHED.emit(sink, 1);
        } else {
            OTHER_SOURCE_SCRIPT.emit(sink, 1);
        }
    }

    private void loadFailed(Request request) {
        LOAD_FAILED.emit(sink, 1);
        scriptOutcome(request);
        if (request.isNavigationRequest()) visible(NAVIGATION_FAILED);
    }

    private void navigate(Page page, String address) {
        try {
            page.navigate(address, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
        } catch (TimeoutError timeout) {
            throw timeout;
        } catch (RuntimeException failure) {
            if (!blockedNavigation) visible(NAVIGATION_FAILED);
            throw failure;
        }
    }

    private static boolean publicAddress(String address) {
        try {
            courseKey(address);
            return !address.contains("/spoc/") && !address.contains("sourceTermId=")
                    && !address.contains("classId=");
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private boolean running() {
        return !cancelled.getAsBoolean() && !Thread.currentThread().isInterrupted();
    }

    private void check() throws InterruptedException {
        if (!running()) throw new InterruptedException();
    }

    private static Locator named(Page page, AriaRole role, String name) {
        return page.getByRole(role, new Page.GetByRoleOptions().setName(name).setExact(true));
    }

    private static Locator category(Page page, String section) {
        return page.getByText(Pattern.compile("^" + section.toUpperCase(Locale.ROOT) + "\\s*课程(?:\\s*[（(]?\\d+[)）]?)?$"))
                .filter(new Locator.FilterOptions().setVisible(true));
    }

    static boolean login(Page page) {
        return page.getByText(Pattern.compile("^登录\\s*[|/]\\s*注册$"))
                .filter(new Locator.FilterOptions().setVisible(true)).count() > 0
                || named(page, AriaRole.BUTTON, "登录/注册").count() > 0;
    }

    private void verify(Page page) throws InputFailure, InterruptedException {
        check();
        if (loginVisible(page)) throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        available(!blocked);
        require(page.url().startsWith(HOME));
        complete(page);
    }

    static void complete(Page page) throws InputFailure {
        available(page.locator("[aria-busy=true]:visible,.loading:visible").count() == 0);
        available(page.getByText(Pattern.compile("^(正在读取|加载中|加载失败|暂无权限|源课程已失效|加载更多)"))
                .filter(new Locator.FilterOptions().setVisible(true)).count() == 0);
        require(page.locator(".pagination:visible,.u-pager:visible,[aria-label=分页]:visible").count() == 0);
        available(page.getByText("下一页", new Page.GetByTextOptions().setExact(true))
                .filter(new Locator.FilterOptions().setVisible(true)).count() == 0);
    }

    static String courseKey(String address) {
        var uri = URI.create(address);
        if (!address.startsWith(HOME) || !uri.getRawPath().matches("/(?:learn|course|spoc/learn)/[A-Za-z0-9_-]{1,128}/?")
                || address.length() > 2048) throw new IllegalArgumentException();
        String fragment = Objects.toString(uri.getRawFragment(), "");
        if (!fragment.matches("(?:/(?:spoc/)?learn/(?:announce|content|quizlist|homework)/?)?")) {
            throw new IllegalArgumentException();
        }
        var parameters = new TreeMap<String, String>();
        if (uri.getRawQuery() != null) {
            for (String pair : uri.getRawQuery().split("&", -1)) {
                if (!pair.matches("(?:tid|termId|cid|courseId|classId|sourceTermId)=[1-9][0-9]{0,23}")) {
                    throw new IllegalArgumentException();
                }
                String[] field = pair.split("=");
                if (parameters.put(field[0], field[1]) != null) throw new IllegalArgumentException();
            }
        }
        if (parameters.containsKey("tid") && parameters.containsKey("termId")
                && !parameters.get("tid").equals(parameters.get("termId"))) throw new IllegalArgumentException();
        return uri.getRawPath() + parameters;
    }

    private boolean allowed(String url) {
        if (!url.startsWith(HOME)) return false;
        if (expectedCourse == null) {
            return homeAddress(url);
        }
        if (offering != null) return offering.content(url);
        try {
            return (!publicCourse() || publicAddress(url)) && courseKey(url).equals(expectedCourse);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    // Only the already verified course page can offer this exact list link.
    // It is never a directory target, a new binding or an alternative course key.
    static boolean assessmentLink(String current, String href, String destination) {
        if (!publicAddress(current)) return false;
        var uri = URI.create(current);
        var tid = Pattern.compile("(?:^|&)tid=([1-9][0-9]{0,23})(?:&|$)")
                .matcher(Objects.toString(uri.getRawQuery(), ""));
        if (!tid.find()) return false;
        String path = "mooc/learn/" + uri.getRawPath().split("/")[2] + "/assessments?tid=" + tid.group(1);
        return destination.equals(HOME + path) && (href.equals(destination) || href.equals("/" + path));
    }

    static BrowserType.LaunchPersistentContextOptions browserOptions(Selection query, boolean replay) {
        // Native requests must stay offline even if routing disappears. Only the guarded
        // single-hop fetch below can supply an approved public course response.
        return new BrowserType.LaunchPersistentContextOptions().setChannel("chrome").setHeadless(true)
                .setOffline(replay || query.section().equals("mooc")).setViewportSize(1400, 900)
                .setAcceptDownloads(false).setServiceWorkers(ServiceWorkerPolicy.BLOCK)
                .setArgs(List.of("--disable-background-networking", "--disable-sync", "--disable-extensions"))
                .setLocale("zh-CN").setTimezoneId(query.clock().getZone().getId())
                .setTimeout(query.timeout().toMillis());
    }

    @Override public Directory directory(Selection selection) throws InputFailure, InterruptedException {
        check();
        query = selection;
        available(Files.isDirectory(query.profile()));
        LAUNCH.emit(sink, 1);
        driver = Playwright.create(new Playwright.CreateOptions().setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        check();
        var options = browserOptions(query, replay != null);
        if (arrival != null || restoring) {
            require(publicCourse());
            options.setHeadless(restoring && !ownerWindow || replay != null).setOffline(replay != null);
        }
        browser = driver.chromium().launchPersistentContext(query.profile(), options);
        browser.setDefaultTimeout(Math.min(25000, query.timeout().toMillis()));
        if (arrival != null || restoring) {
            if (replay != null) browser.route("**/*", replay);
            return ownerDirectory();
        }
        browser.routeWebSocket("**/*", socket -> {
            BLOCK_SOCKET.emit(sink, 1);
            socket.close();
        });
        browser.route("**/*", this::route);
        browser.onRequestFailed(request -> {
            if (!allowedRequests.remove(request)) return;
            loadFailed(request);
            if (essential(request)) blocked = true;
        });
        browser.onRequestFinished(request -> allowedRequests.remove(request));
        browser.onResponse(response -> {
            if (response.status() >= 400) {
                if (allowedRequests.remove(response.request())) loadFailed(response.request());
                if (essential(response.request())) blocked = true;
            }
        });
        check();
        Signal.HOME.emit(sink, 1);
        var home = browser.newPage();
        home.onPageError(error -> PAGE_ERROR.emit(sink, 1));
        navigate(home, HOME);
        if (homeAddress(home.url()) && !home.url().equals(HOME)) visible(HOME_REDIRECT);
        var mine = named(home, AriaRole.BUTTON, "我的课程");
        var personal = named(home, AriaRole.LINK, "个人中心");
        while (true) {
            home.waitForCondition(() -> blocked || challenge(home) || mine.isVisible() || personal.isVisible() || login(home));
            available(!challenge(home));
            if (mine.isVisible() || personal.isVisible()) break;
            if (blocked && !login(home)) {
                try {
                    home.waitForCondition(() -> mine.isVisible() || personal.isVisible() || login(home),
                            new Page.WaitForConditionOptions().setTimeout(HOME_BLOCK_GRACE_MS));
                } catch (TimeoutError ignored) {
                    // No legal entry was visible during the bounded grace period.
                }
                if (mine.isVisible() || personal.isVisible()) break;
                if (!login(home)) break;
            }
            if (!mine.isVisible() && !personal.isVisible() && login(home)) {
                if (stableLogin(home, mine, personal)) {
                    visible(LOGIN_VISIBLE);
                    visible(SHELL_VISIBLE);
                    throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
                }
                if (mine.isVisible() || personal.isVisible()) break;
                if (blocked) break;
                continue;
            }
            break;
        }
        if (mine.isVisible() || personal.isVisible()) visible(SHELL_VISIBLE);
        available(!challenge(home));
        available(!blocked);
        require(homeAddress(home.url()));
        DIRECTORY.emit(sink, 1);
        if (publicCourse()) directoryLoad = MoocEnrollment.listen(browser);
        (mine.isVisible() ? mine : personal).click();
        browser.waitForCondition(() -> blocked || browser.pages().stream().anyMatch(p ->
                p.url().startsWith(HOME) && (category(p, "mooc").count() > 0 || loginVisible(p))));
        available(!blocked);
        var centers = browser.pages().stream().filter(p -> p.url().startsWith(HOME)
                && (category(p, "mooc").count() > 0 || loginVisible(p))).toList();
        require(centers.size() == 1);
        center = centers.getFirst();
        require(allowed(center.url()));
        if (loginVisible(center)) throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        var tab = category(center, query.section());
        require(tab.count() == 1);
        if (!publicCourse() && !active(tab)) {
            var old = links(center, query.courseHint()).all().stream().map(Locator::elementHandle).toList();
            check();
            tab.click();
            center.waitForCondition(() -> loginVisible(center) || active(tab) && old.stream().noneMatch(ElementHandle::isVisible));
        }
        String initialAccount = null;
        if (publicCourse()) {
            settle(center);
            verify(center);
            IDENTITY.emit(sink, 1);
            initialAccount = MoocIdentity.read(center, true, query.expectedAccount(), this::visible);
            require(active(tab));
        }
        center.waitForCondition(() -> blocked || links(center, query.courseHint()).count() > 0 || loginVisible(center)
                || center.getByText("学期结束").first().isVisible());
        if (publicCourse() && !blocked && !loginVisible(center)) settle(center);
        verify(center);
        if (!publicCourse()) IDENTITY.emit(sink, 1);
        else require(initialAccount.equals(account(center, query)));
        if (links(center, query.courseHint()).count() > 0) visible(LIST_VISIBLE);
        original = initialDirectory();
        if (publicCourse()) {
            require(initialAccount.equals(original.account()) && active(tab));
            verify(center);
            require(original.equals(currentDirectory()));
            verify(center);
        }
        return original;
    }

    // Use the official homepage for an existing, independently verified enrollment.
    // Never create a binding, handle authentication, visit course content or enter a task.
    private void restoreHome() throws InputFailure, InterruptedException {
        require(publicCourse() && query.courseHint().contains("近代物理")
                && query.expectedAccount().isPresent() && query.groupHint().isPresent());
        check();
        homePage = browser.newPage();
        homePage.navigate(HOME, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
        if (confirmHome != null) {
            homePage.bringToFront();
            if (!confirmHome.getAsBoolean()) throw new InterruptedException();
        }
        var mine = named(homePage, AriaRole.BUTTON, "我的课程");
        homePage.waitForCondition(() -> challenge(homePage) || mine.isVisible() || login(homePage)
                || !(HOME.equals(homePage.url()) || (HOME + "index.htm").equals(homePage.url())));
        check();
        require(HOME.equals(homePage.url()) || (HOME + "index.htm").equals(homePage.url()));
        require(!challenge(homePage));
        if (!mine.isVisible() || login(homePage)) throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        require(mine.count() == 1 && MoocIdentity.ownerMarker(homePage, query.expectedAccount().orElseThrow()) >= 0);
        visible(SHELL_VISIBLE);
    }

    private void restoreDirectory() throws InputFailure, InterruptedException {
        check();
        named(homePage, AriaRole.BUTTON, "我的课程").click();
        browser.waitForCondition(() -> browser.pages().stream().anyMatch(this::ownedCenter));
        var centers = browser.pages().stream().filter(this::ownedCenter).toList();
        require(centers.size() == 1);
        var page = centers.getFirst();
        page.waitForCondition(() -> challenge(page) || loginVisible(page)
                || links(page, query.courseHint()).count() > 0);
        check();
        require(!challenge(page) && ownedCenter(page));
        if (loginVisible(page)) throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        visible(LIST_VISIBLE);
    }

    private Page restoreList(Binding binding) throws InputFailure, InterruptedException {
        check();
        require(query.groupHint().orElseThrow().equals(offering.group())
                && query.courseHint().equals(binding.course())
                && original.account().equals(query.expectedAccount().orElseThrow()));
        var destination = offering.assessmentUrl();
        var page = browser.newPage();
        page.navigate(destination, new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
        require(offering.assessment(page.url()));
        page.waitForCondition(() -> !offering.assessment(page.url()) || challenge(page) || loginVisible(page)
                || assessmentLabels(page) == 2 && (page.getByText("截止时间").first().isVisible()
                || page.getByText("老师还没有发布测试和作业", new Page.GetByTextOptions().setExact(true)).isVisible()));
        check();
        require(offering.assessment(page.url()) && !challenge(page));
        if (loginVisible(page)) throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        // Account for deferred rendering without depending on third-party analytics.
        page.waitForCondition(new BooleanSupplier() {
            private int previous = -1;
            private long since;

            @Override public boolean getAsBoolean() {
                if (!running() || !offering.assessment(page.url()) || challenge(page) || loginVisible(page)) return true;
                int count = blocks(page, false).count();
                if (count != previous) {
                    previous = count;
                    since = System.nanoTime();
                }
                return System.nanoTime() - since >= 800_000_000L;
            }
        });
        check();
        require(offering.assessment(page.url()) && !challenge(page));
        if (loginVisible(page)) throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        return page;
    }

    private void confirmArrival(String stage) throws InputFailure, InterruptedException {
        check();
        boolean confirmed = arrival.test(stage, browser);
        check();
        if (!confirmed && includeOwnerList) throw new InterruptedException();
        available(confirmed);
    }

    private void isolateOwnerWindow() {
        browser.setOffline(true);
        browser.route("**/*", Route::abort);
        browser.routeWebSocket("**/*", socket -> socket.close());
    }

    private boolean ownedCenter(Page page) {
        return page.url().startsWith(HOME + "home.htm?userId=") && homeAddress(page.url());
    }

    private Directory ownerDirectory() throws InputFailure, InterruptedException {
        check();
        Signal.HOME.emit(sink, 1);
        if (restoring) restoreHome();
        else confirmArrival("HOME_READY");
        browser.waitForCondition(() -> browser.pages().stream().anyMatch(p ->
                p.url().equals(HOME) || p.url().equals(HOME + "index.htm")));
        directoryLoad = MoocEnrollment.afterHome(browser);
        DIRECTORY.emit(sink, 1);
        if (restoring) restoreDirectory();
        else confirmArrival("DIRECTORY_READY");
        if (!includeOwnerList) isolateOwnerWindow();
        // The owner can open a new tab while the worker waits for confirmation.
        // Let Playwright dispatch the pending navigation and directory response.
        browser.waitForCondition(() -> browser.pages().stream().anyMatch(this::ownedCenter),
                new BrowserContext.WaitForConditionOptions().setTimeout(4000));
        var centers = browser.pages().stream().filter(this::ownedCenter).toList();
        require(centers.size() == 1);
        center = centers.getFirst();
        if (!includeOwnerList) require(Boolean.FALSE.equals(center.evaluate("navigator.onLine")));
        verify(center);
        IDENTITY.emit(sink, 1);
        original = initialDirectory();
        if (includeOwnerList) require(offering != null);
        verify(center);
        require(original.equals(currentDirectory()));
        verify(center);
        return original;
    }

    private Directory initialDirectory() throws InputFailure {
        if (directoryLoad == null) return currentDirectory();
        try (var load = directoryLoad) {
            verifyPublicCenter(center);
            String owner = account(center, query);
            var tab = verifyPublicTab(center);
            var target = links(center, query.courseHint());
            if (target.count() != 1) return currentDirectory();
            verifyPanelScope(target, tab);
            var card = MoocPublicCard.read(target, query.clock());
            if (card.name().contains(query.courseHint()) && card.term().isBlank()
                    && card.address().isEmpty() && card.displayedEnd().isPresent()
                    && card.status().contains("学期结束") && !card.status().contains("未开课")) {
                complete(center);
                offering = load.resolve(center, target, card.name(), card.displayedEnd(),
                        query.clock(), new HashMap<>()).orElse(null);
            }
            var directory = currentDirectory();
            require(owner.equals(directory.account()));
            if (offering != null) require(directory.cards().size() == 1
                    && directory.cards().getFirst().name().equals(card.name()));
            return directory;
        } finally {
            directoryLoad = null;
        }
    }

    private Directory currentDirectory() throws InputFailure {
        return cards(center, query, this::visible, offering);
    }

    private static void settle(Page page) {
        // Wait for outstanding requests before trusting the first card or an empty placeholder.
        page.waitForLoadState(LoadState.NETWORKIDLE);
    }

    private static boolean essential(Request request) {
        // External sign-in widgets remain blocked. Only an already authenticated page with
        // positive account, tab and term evidence can pass; no login or challenge interaction.
        if (optionalScript(request)) return false;
        if (request.resourceType().equals("stylesheet")) return false;
        return request.resourceType().equals("script")
                || request.url().startsWith(HOME) && Set.of("xhr", "fetch").contains(request.resourceType());
    }

    private static boolean termAddress(String url) {
        return publicAddress(url) && url.matches(".*[?&](tid|termId)=[0-9]+(?:&.*)?");
    }

    private boolean cardDestination(String url) {
        return offering == null ? termAddress(url) : offering.content(url);
    }

    private boolean courseNavigation(Request request) {
        // The first request can precede the popup event. Once the popup exists,
        // neither its opener nor another frame can supply the course navigation.
        if (course == null) return true;
        try {
            return !course.isClosed() && request.frame() == course.mainFrame();
        } catch (PlaywrightException unavailable) {
            return false;
        }
    }

    private void route(Route route) {
        var request = route.request();
        String url = request.url();
        String method = request.method();
        Signal denial = null;
        if (!running() || ((clientCard || assessmentDocument != null) && blocked)) {
            route.abort();
            return;
        }
        if (request.isNavigationRequest()) {
            if (!method.equals("GET")) denial = BLOCK_METHOD;
            else if (assessmentDocument != null) {
                if (!openingAssessment || !assessmentDocument.equals(url) || !courseNavigation(request)) {
                    denial = BLOCK_DOCUMENT;
                }
                openingAssessment = false;
            } else if (clientCard && !courseNavigation(request)) denial = BLOCK_DOCUMENT;
            else if (openingCard) {
                if (expectedCourse == null && cardDestination(url)) {
                    expectedCourse = offering != null ? offering.group() : courseKey(url);
                    openingCard = false;
                } else denial = BLOCK_DOCUMENT;
            } else if (!allowed(url)) denial = BLOCK_DOCUMENT;
            if (denial != null) {
                blocked = true;
                blockedNavigation = true;
            }
        } else if (!Set.of("GET", "HEAD", "POST").contains(method)
                || method.equals("POST") && !readRequest(method, url)) {
            denial = BLOCK_METHOD;
        } else if (!resource(request)) {
            denial = BLOCK_RESOURCE;
        }
        if (denial != null) {
            denial.emit(sink, 1);
            if (denial == BLOCK_RESOURCE) {
                switch (request.resourceType()) {
                    case "script" -> BLOCK_SCRIPT.emit(sink, 1);
                    case "stylesheet" -> BLOCK_STYLE.emit(sink, 1);
                    case "xhr", "fetch" -> BLOCK_DATA.emit(sink, 1);
                    default -> BLOCK_OTHER.emit(sink, 1);
                }
            } else if (denial == BLOCK_METHOD && method.equals("POST")) {
                BLOCK_POST.emit(sink, 1);
            }
            scriptOutcome(request);
            if (essential(request)) blocked = true;
            route.abort();
        } else if (replay != null) {
            allowedRequests.add(request);
            replay.accept(route);
        } else {
            handleNetworkRequest(route);
        }
    }

    private void handleNetworkRequest(Route route) {
        var request = route.request();
        MoocRedirectGuard.Outcome outcome = MoocRedirectGuard.handle(route, sink,
                () -> running() && (!publicCourse() || !blocked));
        switch (outcome) {
            case FOLLOWED -> { }
            case NOT_MODIFIED -> NOT_MODIFIED.emit(sink, 1);
            case REDIRECT_BLOCKED -> blockRedirect(request, false, false);
            case LOGIN_REDIRECT_BLOCKED -> blockRedirect(request, true, false);
            case QUERY_REDIRECT_BLOCKED -> blockRedirect(request, false, true);
            case LOGIN_QUERY_REDIRECT_BLOCKED -> blockRedirect(request, true, true);
            case HTTP_ERROR, FAILED -> {
                loadFailed(request);
                if (essential(request)) blocked = true;
            }
        }
    }

    private void blockRedirect(Request request, boolean login, boolean query) {
        REDIRECT_BLOCKED.emit(sink, 1);
        if (login) LOGIN_REDIRECT_BLOCKED.emit(sink, 1);
        if (query) QUERY_REDIRECT_BLOCKED.emit(sink, 1);
        if (request.isNavigationRequest()) {
            blockedNavigation = true;
        } else {
            BLOCK_RESOURCE.emit(sink, 1);
            switch (request.resourceType()) {
                case "script" -> BLOCK_SCRIPT.emit(sink, 1);
                case "stylesheet" -> BLOCK_STYLE.emit(sink, 1);
                case "xhr", "fetch" -> BLOCK_DATA.emit(sink, 1);
                default -> BLOCK_OTHER.emit(sink, 1);
            }
            scriptOutcome(request);
        }
        if (request.isNavigationRequest() || essential(request)) blocked = true;
    }

    static boolean publishedAsset(String url, String method, String type) {
        if (!"GET".equals(method)) return false;
        var extension = switch (type) {
            case "script" -> "js";
            case "stylesheet" -> "css";
            default -> null;
        };
        return extension != null && url.matches("https://mc\\.stu\\.126\\.net/pub/s/[A-Za-z0-9_.-]+_[0-9a-f]{32}\\."
                + extension) && !url.contains("..");
    }

    private boolean resource(Request request) {
        String url = request.url();
        if (publicCourse() && publishedAsset(url, request.method(), request.resourceType())) return true;
        if (!url.matches("https://(?:[a-zA-Z0-9-]+\\.)*(?:icourse163\\.org|edu-image\\.nosdn\\.127\\.net|edu-cms\\.nosdn\\.127\\.net|edu-ws\\.nosdn\\.127\\.net|edu-common\\.nosdn\\.127\\.net)/.*")
                || !readRequest(request.method(), url)) return false;
        if (!publicCourse()) return !Set.of("image", "media", "eventsource").contains(request.resourceType());
        var uri = URI.create(url);
        if ((uri.getPath() + "?" + uri.getQuery()).toLowerCase(Locale.ROOT).contains("spoc")) return false;
        return switch (request.resourceType()) {
            case "script", "stylesheet", "font" -> request.method().equals("GET")
                    && uri.getPath().matches(".*\\.(js|mjs|css|woff2?|ttf)");
            case "xhr", "fetch" -> readRequest("POST", url) && publicRead(request, uri);
            default -> false;
        };
    }

    private static boolean publicRead(Request request, URI uri) {
        String path = uri.getRawPath();
        if (path.contains("%") || Pattern.compile(
                "attempt|answer|paper|question|exam|playback|progress|enroll|join|review|comment",
                Pattern.CASE_INSENSITIVE).matcher(path).find()) return false;
        if (!request.method().equals("POST")) return true;
        String body = Objects.toString(request.postData(), "");
        if (body.toLowerCase(Locale.ROOT).contains("spoc")) return false;
        if (!path.endsWith(".dwr")) return true;
        // A DWR envelope can batch unrelated operations under one apparently read-only URL.
        String[] operation = path.substring(path.lastIndexOf('/') + 1).split("\\.");
        if (operation.length != 3) return false;
        var lines = body.lines().toList();
        return lines.contains("callCount=1") && lines.contains("c0-scriptName=" + operation[0])
                && lines.contains("c0-methodName=" + operation[1])
                && lines.stream().filter(line -> line.startsWith("callCount=")
                        || line.contains("-scriptName=") || line.contains("-methodName=")).count() == 3;
    }

    static boolean readRequest(String method, String url) {
        var uri = URI.create(url);
        String path = uri.getPath();
        if (path == null || path.contains("%") || path.contains("..") || path.contains("\\")) return false;
        String query = Objects.toString(uri.getQuery(), "");
        if (query.contains("%") || (path + query).chars().anyMatch(Character::isISOControl)
                || (path + "?" + query).matches(
                "(?i).*(submit|save|update|delete|startAttempt|heartbeat|checkin|upload|recordProgress|logout).*")) {
            return false;
        }
        if (method.equals("GET") || method.equals("HEAD")) return true;
        return method.equals("POST") && url.startsWith(HOME)
                && path.matches("/(?:dwr/call/plaincall|web/j|mob/course)/[a-zA-Z0-9_./]*(?:[./])(?:get|list|query|find|load)[A-Za-z0-9_]+\\.(?:dwr|json|rpc|htm)");
    }

    private static boolean active(Locator tab) {
        String selected = tab.getAttribute("aria-selected");
        return selected != null ? selected.equals("true") : Boolean.TRUE.equals(tab.evaluate("""
                e => !!e.closest('.active,.selected,.current,.z-sel,.j-active,[aria-current="page"]')
                """));
    }

    static Locator links(Page center, String hint) {
        return center.locator("a:visible").filter(new Locator.FilterOptions().setHasText(hint));
    }

    private static void verifyTab(Page center, Locator tab, boolean primary) throws InputFailure {
        require(tab.count() == 1 && active(tab));
        if (primary) {
            var other = category(center, "spoc");
            require(other.count() == 0 || other.count() == 1 && !active(other));
            require(Boolean.TRUE.equals(tab.evaluate("""
                    e => {
                        const visible = node => node && node.checkVisibility({checkOpacity:true,checkVisibilityCSS:true})
                            && !node.closest('[aria-hidden="true" i],[inert],[hidden]');
                        if (!visible(e)) return false;
                        const t = e.closest('[aria-controls]');
                        return !t || !!visible(document.getElementById(t.getAttribute('aria-controls')));
                    }
                    """)));
        }
    }

    static void verifyPublicCenter(Page center) throws InputFailure {
        require(homeAddress(center.url(), true));
        available(!challengeVisible(center));
        if (login(center)) throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
    }

    static Locator verifyPublicTab(Page center) throws InputFailure {
        var tab = category(center, "mooc");
        verifyTab(center, tab, true);
        return tab;
    }

    static void verifyPanelScope(Locator link, Locator tab) throws InputFailure {
        require(Boolean.TRUE.equals(link.evaluate("""
                (e, tab) => {
                    const t = tab.closest('[aria-controls]');
                    return !e.closest('[aria-hidden=true],form') &&
                        (!t || document.getElementById(t.getAttribute('aria-controls'))?.contains(e));
                }
                """, tab.elementHandle())));
    }

    static Directory cards(Page center, Selection query) throws InputFailure {
        return cards(center, query, ignored -> {}, null);
    }

    private static Directory cards(Page center, Selection query, Consumer<Signal> diagnostics,
                                   MoocEnrollment.Offering offering) throws InputFailure {
        boolean primary = query.section().equals("mooc");
        // A fragment change does not generate a request for the network guard to inspect.
        if (primary) verifyPublicCenter(center);
        String owner = account(center, query);
        var tab = primary ? verifyPublicTab(center) : category(center, query.section());
        if (!primary) verifyTab(center, tab, false);
        var cards = new ArrayList<Card>();
        var targets = links(center, query.courseHint());
        var initial = targets.all();
        if (offering != null) require(primary && initial.size() == 1);
        for (var link : initial) {
            if (primary) verifyPanelScope(link, tab);
            String name = (primary ? MoocPublicCard.entry(link) : link).innerText().strip();
            if (!name.contains(query.courseHint())) continue;
            var publicCard = primary ? MoocPublicCard.read(link, query.clock()) : null;
            String info = primary ? publicCard.status() : link.locator("xpath=../..").innerText();
            if (info.contains("已结束") || info.contains("已结课")) continue;
            require(info.contains("学期结束") && !info.contains("未开课"));
            String href = link.getAttribute("href");
            String address = "";
            if (href == null || href.isBlank()) {
                require(primary && link.isEnabled());
            } else {
                address = center.url().equals("about:blank") ? URI.create(HOME).resolve(href).toString()
                        : (String) link.evaluate("a => new URL(a.getAttribute('href'), document.baseURI).href");
                if (primary) require(publicAddress(address));
                courseKey(address);
            }
            String label = primary ? publicCard.term() : legacyLabel(link, info.replace(name, ""), address);
            if (primary) {
                if (offering != null) {
                    require(address.isEmpty() && label.isEmpty() && offering.slug().equals(MoocEnrollment.slug(link))
                            && publicCard.displayedEnd().equals(Optional.of(offering.end())));
                    label = offering.group();
                }
                if (label.isBlank()) diagnostics.accept(TERM_MISSING);
                require(!label.isBlank() && name.equals(publicCard.name()) && address.equals(publicCard.address()));
            }
            cards.add(new Card(name, label, false, address, primary ? publicCard.displayedEnd() : Optional.empty()));
        }
        if (primary) {
            require(owner.equals(account(center, query)));
            verifyTab(center, tab, true);
            require(initial.size() == targets.count());
            complete(center);
            verifyPublicCenter(center);
        }
        return new Directory(owner, query.section(), List.copyOf(cards));
    }

    private static String legacyLabel(Locator link, String info, String address) throws InputFailure {
        var group = link.locator("xpath=../..").locator(".term:visible,.semester:visible,[data-role=term]:visible");
        require(group.count() <= 1);
        String label = group.count() == 1 ? group.innerText().strip() : "";
        if (!label.isEmpty()) return label;
        var match = LEGACY_TERM.matcher(info);
        if (match.find()) {
            label = match.group();
            require(!match.find());
            return label;
        }
        var tid = Pattern.compile("[?&](tid|termId)=([0-9]+)").matcher(address);
        return tid.find() ? "学期 " + tid.group(2) : "";
    }

    private static String account(Page page, Selection query) throws InputFailure {
        if (query.section().equals("mooc")) return MoocIdentity.read(page, true, query.expectedAccount(), ignored -> {});
        var labels = legacyAccounts(page);
        require(labels.count() == 1);
        var value = labels.innerText().strip();
        require(!value.isBlank() && query.expectedAccount().orElse(value).equals(value));
        return value;
    }

    private static Locator legacyAccounts(Page page) {
        return page.locator(".j-userName:visible,.u-userInfo .name:visible,.user-info .nickname:visible,"
                + ".m-personInfo .name:visible,.u-navUser .name:visible,.j-nickname:visible,[data-role=account-name]:visible");
    }

    private void openCard(ElementHandle node) throws InputFailure, InterruptedException {
        check();
        available(!blocked);
        clientCard = true;
        openingCard = true;
        try {
            course = center.waitForPopup(node::click);
            if (replay != null) replay.popup(course);
            // Popup creation, route approval and the first committed URL are separate events.
            // Dispatch Playwright events until the guard and this popup agree on the course.
            course.waitForCondition(() -> {
                if (!running() || blocked || course.isClosed()) return true;
                String url = course.url();
                if (url.isEmpty() || url.equals("about:blank")) return false;
                return !openingCard || !cardDestination(url);
            });
            check();
            available(!blocked && !course.isClosed());
            require(!openingCard && expectedCourse != null && allowed(course.url()));
        } finally {
            openingCard = false;
        }
    }

    @Override public MoocSnapshot tasks(Binding binding, Card card) throws InputFailure, InterruptedException {
        verify(center);
        require(original.equals(currentDirectory()));
        DETAIL.emit(sink, 1);
        if (includeOwnerList) return ownerTasks(binding);
        if (card.link().isEmpty()) {
            require(publicCourse());
            var target = links(center, card.name()).filter(new Locator.FilterOptions().setHasNotText(
                    Pattern.compile("已结课|已结束")));
            require(target.count() == 1);
            var current = MoocPublicCard.read(target, query.clock());
            var title = MoocPublicCard.entry(target);
            var node = title.elementHandle();
            if (offering == null) require(current.term().equals(card.group()));
            else require(current.term().isEmpty() && offering.group().equals(card.group())
                    && offering.slug().equals(MoocEnrollment.slug(target)));
            require(current.name().equals(card.name()) && node.innerText().strip().equals(card.name())
                    && current.address().isEmpty()
                    && current.displayedEnd().equals(card.displayedEnd())
                    && current.status().contains("学期结束") && !current.status().contains("未开课"));
            openCard(node);
        } else {
            expectedCourse = courseKey(card.link());
            course = browser.newPage();
            check();
            navigate(course, card.link());
        }
        spoc = binding.section().equals("spoc");
        var nav = named(course, spoc ? AriaRole.MENUITEM : AriaRole.LINK, "测验与作业");
        course.waitForCondition(() -> blocked || nav.count() > 0 || loginVisible(course));
        verifyCourse(binding);
        require(nav.count() == 1 && named(course, spoc ? AriaRole.LINK : AriaRole.MENUITEM, "测验与作业").count() == 0);
        String href = nav.getAttribute("href");
        if (href != null && !href.isBlank() && !href.equals("#") && !href.matches("javascript:void\\(0\\);?")) {
            String destination = (String) nav.evaluate("a => new URL(a.getAttribute('href'), document.baseURI).href");
            String current = course.url();
            require(allowed(current));
            boolean assessment = offering == null ? assessmentLink(current, href, destination)
                    : offering.content(current) && offering.assessment(destination)
                    && (href.equals(destination) || href.equals(destination.substring(HOME.length() - 1)));
            if (!spoc && assessment) {
                require(Boolean.TRUE.equals(nav.evaluate("""
                        a => a.matches('a[href]:not([download],[ping])') && (!a.target || a.target === '_self')
                        """)));
                require(current.equals(course.url()));
                assessmentDocument = destination;
            } else {
                require(allowed(destination));
                if (!spoc) require(Objects.toString(URI.create(destination).getRawFragment(), "")
                        .matches("/learn/(quizlist|homework)/?"));
            }
        }
        require(offering == null || assessmentDocument != null);
        check();
        RECORDS.emit(sink, 1);
        openingAssessment = assessmentDocument != null;
        try {
            nav.click();
        } finally {
            openingAssessment = false;
        }
        blocks = blocks(course, spoc);
        var units = MoocAssessmentRows.units(course);
        var empty = course.getByText("老师还没有发布测试和作业", new Page.GetByTextOptions().setExact(true));
        course.waitForCondition(() -> blocked || loginVisible(course) || (spoc ? blocks.count() > 0 :
                empty.isVisible() || blocks.count() > 0 && course.getByText("截止时间").first().isVisible()
                        || assessmentDocument != null && units.count() > 0));
        if (!spoc && empty.isVisible()) visible(EMPTY_VISIBLE);
        if (!spoc && !blocked && !loginVisible(course)) settle(course);
        verifyCourse(binding);
        if (!spoc) {
            require(course.getByText("源课程").count() == 0);
            require(!empty.isVisible() || blocks.count() == 0);
            if (assessmentDocument != null && (blocks.count() > 0 || units.count() > 0)) {
                require(!empty.isVisible());
                return weekly(binding, empty);
            }
        }
        if (blocks.count() == 0) {
            available(!spoc && empty.isVisible() && course.getByText("源课程").count() == 0);
            ROW_COUNT.emit(sink, 0);
            return new MoocSnapshot(expectedCourse, List.of(), true);
        }
        int size = blocks.count();
        available(size <= 2000);
        if (spoc) require(size == headings(course).count());
        var names = new ArrayList<String>();
        var seen = new HashSet<String>();
        var repeated = new HashSet<String>();
        for (var block : blocks.all()) {
            var heading = title(block, spoc);
            require(TASK.matcher(heading).find());
            if (!seen.add(heading)) {
                require(!spoc);
                repeated.add(heading);
            }
            names.add(heading);
        }
        var ordered = List.copyOf(names);
        var rows = new ArrayList<MoocSnapshot.Row>();
        for (int i = 0; i < size; i++) {
            check();
            var block = blocks.nth(i);
            String title = title(block, spoc);
            require(ordered.get(i).equals(title));
            var entry = row(block, title);
            require(!repeated.contains(title) || !entry.id().isBlank());
            rows.add(entry);
        }
        verifyCourse(binding);
        require(size == blocks.count() && (!spoc || size == headings(course).count()));
        for (int i = 0; i < size; i++) {
            check();
            var block = blocks.nth(i);
            String title = title(block, spoc);
            require(ordered.get(i).equals(title));
            if (!spoc) require(rows.get(i).equals(row(block, title)));
        }
        if (!spoc) {
            verifyCourse(binding);
            require(size == blocks.count() && !empty.isVisible() && course.getByText("源课程").count() == 0);
        }
        ROW_COUNT.emit(sink, size);
        collected = List.copyOf(rows);
        return new MoocSnapshot(expectedCourse, rows, false);
    }

    private MoocSnapshot ownerTasks(Binding binding) throws InputFailure, InterruptedException {
        require(offering != null && offering.group().equals(binding.group()) && binding.section().equals("mooc"));
        var before = Set.copyOf(browser.pages());
        Page requested = restoring ? restoreList(binding) : null;
        if (!restoring) confirmArrival("LIST_READY");
        isolateOwnerWindow();
        check();
        var added = browser.pages().stream().filter(page -> !before.contains(page)).toList();
        require(added.size() == 1 && browser.pages().stream().filter(this::ownedCenter).toList().equals(List.of(center)));
        course = added.getFirst();
        require((restoring ? course == requested : course.opener() == center) && offering.assessment(course.url()));
        course.route("**/*", Route::abort);
        center.route("**/*", Route::abort);
        assessmentDocument = course.url();
        expectedCourse = offering.group();
        RECORDS.emit(sink, 1);
        verifyCourse(binding);
        var empty = course.getByText("老师还没有发布测试和作业", new Page.GetByTextOptions().setExact(true));
        if (!empty.isVisible()) return weekly(binding, empty);
        requireEmptyList();
        verifyCourse(binding);
        require(empty.isVisible());
        requireEmptyList();
        ROW_COUNT.emit(sink, 0);
        return new MoocSnapshot(expectedCourse, List.of(), true);
    }

    private void requireEmptyList() throws InputFailure {
        available(MoocAssessmentRows.layout(course).size() == 0
                && course.getByText("截止时间").filter(new Locator.FilterOptions().setVisible(true)).count() == 0);
    }

    private MoocSnapshot weekly(Binding binding, Locator empty)
            throws InputFailure, InterruptedException {
        var layout = MoocAssessmentRows.layout(course);
        int size = layout.size();
        check();
        try (var first = MoocAssessmentRows.observe(course, layout, includeOwnerList)) {
            first.verify(size);
            verifyCourse(binding);
            try (var second = MoocAssessmentRows.observe(course, layout, includeOwnerList)) {
                require(first.compare(second).all());
                var rows = second.toRows(size);
                verifyCourse(binding);
                require(!empty.isVisible() && layout.equals(MoocAssessmentRows.layout(course))
                        && course.getByText("源课程").count() == 0);
                ROW_COUNT.emit(sink, size);
                return new MoocSnapshot(expectedCourse, rows, false);
            }
        }
    }

    static int assessmentLabels(Page page) {
        return page.getByText("测验与作业", new Page.GetByTextOptions().setExact(true))
                .filter(new Locator.FilterOptions().setVisible(true)).count();
    }

    // Only the explicit single-exercise port can keep its bound list online.
    Page exerciseList(Context context, Binding binding) throws InputFailure, InterruptedException {
        require(restoring && course == null && exerciseProfile == null);
        // The read-only lookup and the writer own the same profile until the driver is closed.
        acquire(context.profile());
        exerciseProfile = context.profile();
        var selection = new Selection(context.profile(), binding.section(), binding.course(),
                Optional.of(binding.group()), Optional.of(context.accountLabel()), context.clock(), context.timeout());
        directory(selection).unique(selection, true, sink);
        course = restoreList(binding);
        assessmentDocument = offering.assessmentUrl();
        verifyExercise(binding);
        return course;
    }

    void verifyExercise(Binding binding) throws InputFailure, InterruptedException {
        require(restoring && offering != null && offering.assessment(course.url()) && !challenge(course));
        verifyCourse(binding, true);
    }

    boolean attemptDestination(Page attempt, Binding b) {
        String address = attempt.url();
        if (!restoring || offering == null || !offering.group().equals(b.group())
                || attempt.context() != browser || !address.startsWith(HOME)
                || address.toLowerCase(Locale.ROOT).contains("spoc")) return false;
        var uri = URI.create(address);
        if (uri.getRawPath().startsWith("/mooc/learn/")
                && !uri.getRawPath().startsWith("/mooc/learn/" + offering.slug() + "/")) return false;
        for (String parameter : Objects.toString(uri.getRawQuery(), "").split("&")) {
            if (parameter.startsWith("tid=") || parameter.startsWith("termId="))
                if (!parameter.substring(parameter.indexOf('=') + 1).equals(offering.termId())) return false;
        }
        return true;
    }

    boolean gradedDestination(Page page, Binding binding) {
        if (!attemptDestination(page, binding)) return false;
        var uri = URI.create(page.url());
        var query = Objects.toString(uri.getRawQuery(), "");
        String term = "tid=" + offering.termId();
        return uri.getRawPath().equals("/learn/" + offering.slug())
                && (query.equals(term) || query.equals("hiddenMenu=1&" + term) || query.equals(term + "&hiddenMenu=1"))
                && Objects.toString(uri.getRawFragment(), "").matches("/learn/quiz\\?id=[1-9][0-9]{0,23}");
    }

    void verifyAttempt(Page attempt, Binding b) throws InputFailure, InterruptedException {
        require(attemptDestination(attempt, b));
        verify(center);
        require(original.equals(currentDirectory()) && !challenge(attempt));
        verify(attempt);
        require(MoocIdentity.ownerMarker(attempt, original.account()) == 1 && attemptDestination(attempt, b));
    }

    void verifyReview(Page page, Binding binding, java.util.function.BiConsumer<String,Integer> log)
            throws InputFailure, InterruptedException {
        log.accept("REVIEW_DESTINATION", attemptDestination(page, binding) ? 1 : 0);
        require(attemptDestination(page, binding));
        verify(center);
        log.accept("REVIEW_CENTER", 1);
        require(original.equals(currentDirectory()) && !challenge(page));
        log.accept("REVIEW_DIRECTORY", 1);
        check();
        require(!loginVisible(page) && !blocked && page.url().startsWith(HOME));
        int owner = MoocIdentity.ownerMarker(page, original.account());
        log.accept("REVIEW_OWNER", owner == 1 ? 1 : 0);
        require(owner == 1 && attemptDestination(page, binding));
        // History has its own ten-question/forty-disabled-control completeness gate.
        require(page.locator("[aria-busy=true]:visible,.loading:visible,.pagination:visible,[aria-label=分页]:visible").count()==0);
    }

    SpocReceipt.Record spocRecord(Binding binding, org.quietcampus.domain.RawItem item, String address)
            throws InputFailure, InterruptedException {
        check();
        verify(center);
        require(restoring && original.equals(currentDirectory()) && offering.group().equals(binding.group())
                && original.account().equals(query.expectedAccount().orElseThrow()));
        var record = SpocReceipt.read(browser, address, original.account(), offering.termId(), item, sink);
        check();
        verify(center);
        require(original.equals(currentDirectory()));
        return record;
    }

    Page receiptList(Binding b) throws InputFailure, InterruptedException {
        verify(center);
        require(original.equals(currentDirectory()) && restoring && offering.group().equals(b.group()));
        course = restoreList(b);
        verifyExercise(b);
        return course;
    }

    private void verifyCourse(Binding b) throws InputFailure, InterruptedException {
        verifyCourse(b, false);
    }

    private void verifyCourse(Binding b, boolean exercise) throws InputFailure, InterruptedException {
        verify(course);
        verify(center);
        require(assessmentDocument == null ? allowed(course.url()) : assessmentDocument.equals(course.url()));
        require(original.equals(currentDirectory()));
        if (includeOwnerList) {
            if (!exercise) require(Boolean.FALSE.equals(course.evaluate("navigator.onLine"))
                    && Boolean.FALSE.equals(center.evaluate("navigator.onLine")));
            require(MoocIdentity.ownerMarker(course, original.account()) == 1);
            // On the exact assessments URL the sidebar and page title may be plain text.
            require(assessmentLabels(course) == 2 && course.getByText("源课程").count() == 0);
            // An expanded task is outside a list read. Never inspect the detail body.
            if (!exercise) require(course.locator("article [aria-expanded=true]:visible,[role=article] [aria-expanded=true]:visible,"
                    + "[role=article][aria-expanded=true]:visible,article[aria-expanded=true]:visible,"
                    + "[data-review-id]:visible,article form:visible,[role=article] form:visible").count() == 0);
        } else if (spoc) {
            var labels = legacyAccounts(course);
            require(labels.count() == 0 || labels.count() == 1 && labels.innerText().strip().equals(original.account()));
        } else {
            MoocIdentity.read(course, false, Optional.of(original.account()), this::visible);
        }
        var title = course.getByText(b.course(), new Page.GetByTextOptions().setExact(true))
                .filter(new Locator.FilterOptions().setVisible(true));
        int captions = title.count();
        // The assessments page can repeat the same course caption. Only the owner flow
        // has already checked the opener, owner and exact enrolled course/term URL.
        require(captions == 1 || includeOwnerList && captions > 1
                && java.util.Arrays.stream(course.title().split("[_|]| - "))
                        .map(String::strip).anyMatch(b.course()::equals));
        if (!spoc) {
            var term = course.locator(".term:visible,.semester:visible,[data-role=term]:visible");
            require(term.count() <= 1);
            if (offering != null) {
                require(offering.group().equals(b.group())
                        && (assessmentDocument == null ? offering.content(course.url()) : offering.assessment(course.url())));
                if (term.count() == 1) require(offering.range().equals(MoocPublicCard.detail(term, query.clock())));
                return;
            }
            if (term.count() == 1) {
                require(MoocPublicCard.detail(term, query.clock()).equals(b.group()));
            }
            if (b.group().contains(" 至 ")) require(term.count() == 1);
            if (!expectedCourse.contains("tid=") && !expectedCourse.contains("termId=")
                    || clientCard) require(term.count() == 1);
        }
    }

    static Locator blocks(Page page, boolean spoc) {
        if (!spoc) return page.getByRole(AriaRole.ARTICLE);
        return headings(page).locator("xpath=ancestor::*[contains(.,'截止时间')][1]");
    }

    private static Locator headings(Page page) {
        return page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setLevel(4))
                .filter(new Locator.FilterOptions().setHasText(TASK));
    }

    static String title(Locator block, boolean spoc) throws InputFailure {
        var node = spoc ? block.locator("h4:visible").filter(new Locator.FilterOptions().setHasText(TASK)) : block;
        require(node.count() == 1);
        return (String) node.evaluate("e => e.innerText.trim().split(/\\n/)[0].trim()");
    }

    static MoocSnapshot.Row row(Locator block, String title) throws InputFailure {
        var meta = (List<?>) block.evaluate("""
                e => {
                    const reviews = e.querySelectorAll('[data-review-id]');
                    const r = reviews.length === 1 ? reviews[0] : null;
                    const batch = r && r.matches('[aria-readonly=true][data-status=ended][data-question-id][data-choice-count]') &&
                        r.checkVisibility({opacityProperty:true,visibilityProperty:true}) && !r.closest('[aria-hidden=true],[hidden]') &&
                        !r.querySelector('button,a,form,input:enabled,[contenteditable=true],textarea,select') &&
                        r.querySelectorAll('.j-title .j-richTxt,.j-title.j-richTxt').length === 1
                        ? r.dataset.reviewId : '';
                    const lines = [];
                    const walker = document.createTreeWalker(e, NodeFilter.SHOW_TEXT);
                    while (walker.nextNode()) {
                        const parent = walker.currentNode.parentElement;
                        if (parent.closest('[data-review-id],.j-richTxt,.f-richEditorText,script,style') ||
                            parent.closest('[aria-hidden=true],[hidden]') ||
                            !parent.checkVisibility({opacityProperty:true, visibilityProperty:true})) continue;
                        const text = walker.currentNode.textContent.trim();
                        if (text) lines.push(text);
                    }
                    const evidence = lines.filter(t => /截止时间|互评|有效提交次数|提交结果未知|正在读取|加载中|^(本人)?(已提交|未提交|已结束)$/.test(t)
                        || /^[0-9/：:\\s]+$/.test(t));
                    return [e.dataset.quizId || e.dataset.homeworkId || '', evidence.join('\\n'), batch];
                }
                """);
        String details = (String) meta.get(1);
        available(!details.contains("正在读取") && !details.contains("加载中"));
        available(!details.contains("学生互评") || details.indexOf("截止时间") != details.lastIndexOf("截止时间"));
        return new MoocSnapshot.Row((String) meta.get(0), title, details, (String) meta.get(2));
    }

    @Override public QuestionData question(int position, String batch) throws InputFailure, InterruptedException {
        verify(course);
        require(allowed(course.url()) && original.equals(currentDirectory()));
        var block = blocks.nth(position);
        require(collected.get(position).equals(row(block, title(block, spoc))));
        check();
        return one(block, batch);
    }

    static QuestionData one(Locator block, String batch) throws InputFailure {
        var data = (List<?>) block.evaluate("""
                (e, batch) => {
                    const roots = e.querySelectorAll('[data-review-id]');
                    const r = roots[0];
                    const visible = n => n && n.checkVisibility({opacityProperty:true,visibilityProperty:true})
                        && !n.closest('[aria-hidden=true],[hidden]') && n.getClientRects().length;
                    const plain = n => visible(n) && [...n.querySelectorAll('*')].every(c =>
                        visible(c) && ['SPAN','P','B','STRONG','EM'].includes(c.tagName) &&
                        !c.attributes.length) && !n.matches('[style],[dir]') && !n.querySelector('img,math,svg')
                        && !/[\\u200b-\\u200f\\u202a-\\u202e\\u2060-\\u206f\\ufeff]/.test(n.textContent)
                        ? n.textContent.trim() : '';
                    if (roots.length !== 1 || !visible(r) || r.dataset.reviewId !== batch ||
                        !r.matches('[aria-readonly=true][data-status=ended]') ||
                        r.querySelector('button,a,form,input:enabled,textarea,select,[contenteditable=true]')) return [];
                    const titles = r.querySelectorAll('.j-title .j-richTxt,.j-title.j-richTxt');
                    const inputs = [...r.querySelectorAll('input')];
                    if (titles.length !== 1 || !inputs.length || inputs.length !== r.querySelectorAll('li').length ||
                        inputs.length !== Number(r.dataset.choiceCount)) return [];
                    const result = [r.dataset.questionId, plain(titles[0]), inputs[0].type];
                    for (const input of inputs) {
                        const li = input.closest('li');
                        if (!visible(input) || !input.disabled || !li || input.type !== inputs[0].type ||
                            li.querySelectorAll('.f-richEditorText').length !== 1) return [];
                        result.push(input.dataset.optionId, plain(li.querySelector('.f-richEditorText')));
                    }
                    return result;
                }
                """, batch);
        require(data != null && data.size() >= 7 && data.stream().allMatch(v -> v instanceof String s && !s.isBlank()));
        require(data.get(2).equals("radio") || data.get(2).equals("checkbox"));
        var choices = new ArrayList<QuizInput.Choice>();
        for (int i = 3; i < data.size(); i += 2) {
            choices.add(new QuizInput.Choice(alias(data.get(i)), (String) data.get(i + 1)));
        }
        return new QuestionData(alias(data.getFirst()), (String) data.get(1), List.copyOf(choices),
                data.get(2).equals("radio") ? QuizInput.Kind.SINGLE : QuizInput.Kind.MULTIPLE);
    }

    private static String alias(Object id) throws InputFailure {
        require(id instanceof String s && s.matches("[A-Za-z0-9_-]{1,80}"));
        return id.toString();
    }

    @Override public void close() {
        cancelled = () -> true;
        boolean interrupted = Thread.interrupted();
        try {
            try {
                if (browser != null) browser.close();
            } finally {
                if (driver != null) driver.close();
            }
        } finally {
            if (exerciseProfile != null) {
                release(exerciseProfile);
                exerciseProfile = null;
            }
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
