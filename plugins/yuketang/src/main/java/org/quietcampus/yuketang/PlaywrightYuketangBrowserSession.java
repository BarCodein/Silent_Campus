package org.quietcampus.yuketang;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Frame;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Real Playwright transport for the official read-only path. Selectors and visible labels
 * are intentionally fail-closed and still require a separate authorized live read-only run;
 * offline tests use the same production selectors through {@link YuketangPlaywrightPage}.
 */
final class PlaywrightYuketangBrowserSession implements YuketangBrowserSession {
    /** Names only; no titles, identities, addresses or request bodies are emitted. */
    private final YuketangDiagnostics diagnostics;
    private final Playwright playwright;
    private final BrowserContext context;
    private volatile Page page;
    private YuketangPlaywrightPage pageView;
    private final Duration timeout;
    private final double timeoutMillis;
    private final YuketangRequestGuard requestGuard;
    private final Object officialLock = new Object();
    private String officialUserMeta;
    private String officialUserInfo;
    private String officialCourseList;
    private YuketangOfficialDirectory.Snapshot officialDirectory;
    private boolean officialDirectoryFailed;
    private final Object logLock = new Object();
    private String currentClassroomId = "";
    private int expectedLogPage14;
    private int totalLogReceipts14 = -1;
    private Boolean logHasMore14;
    private boolean logState14Failed;
    private boolean closed;

    PlaywrightYuketangBrowserSession(Path profile, Duration timeout, YuketangDiagnostics diagnostics) {
        Objects.requireNonNull(profile);
        Objects.requireNonNull(timeout);
        this.diagnostics = Objects.requireNonNull(diagnostics);
        double timeoutMillis = Math.max(1.0, (double) timeout.toMillis());
        Map<String, String> environment = new HashMap<>();
        for (String name : List.of("SystemRoot", "PATH", "TEMP", "TMP", "USERPROFILE", "APPDATA",
                "LOCALAPPDATA", "HOMEDRIVE", "HOMEPATH", "ComSpec", "WINDIR", "OS",
                "PROCESSOR_ARCHITECTURE", "NUMBER_OF_PROCESSORS", "SystemDrive", "ProgramFiles",
                "ProgramFiles(x86)", "ProgramData")) {
            String value = System.getenv(name);
            if (value != null) {
                environment.put(name, value);
            }
        }
        environment.put("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1");
        Playwright created = Playwright.create(new Playwright.CreateOptions()
                .setEnv(environment));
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
            YuketangRequestGuard guard = new YuketangRequestGuard(diagnostics);
            guard.install(launched);
            launched.onResponse(this::captureOfficialResponse);
            launched.onResponse(this::captureLogResponse);
            this.requestGuard = guard;
            Page first = launched.pages().isEmpty() ? launched.newPage() : launched.pages().getFirst();
            first.setDefaultTimeout(timeoutMillis);
            first.setDefaultNavigationTimeout(timeoutMillis);
        this.playwright = created;
        this.context = launched;
        this.page = first;
        this.pageView = new YuketangPlaywrightPage(first, diagnostics);
        this.timeout = timeout;
        this.timeoutMillis = timeoutMillis;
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
        resetOfficialDirectory();
        long deadlineNanos = System.nanoTime() + timeout.toNanos();
        int blockedDataAtStart = requestGuard.blockedDataTotal();
        try {
            navigateHome();
            diagnostics.enter(YuketangDiagnostics.Stage.DIRECTORY);
            PlaywrightPageSupport.DirectoryTabObservation observation =
                    PlaywrightPageSupport.awaitStableDirectoryTab(page, remainingMillis(deadlineNanos),
                            diagnostics, () -> Math.max(0,
                                    requestGuard.blockedDataTotal() - blockedDataAtStart));
            checkInterrupted();
            if (observation.state() != PlaywrightPageSupport.DirectoryTabState.READY) {
                return new YuketangDirectoryView(observation.state()
                        == PlaywrightPageSupport.DirectoryTabState.LOGIN
                        ? YuketangPageState.LOGIN_REQUIRED : YuketangPageState.UNAVAILABLE,
                        "", "", List.of());
            }
            if (PlaywrightPageSupport.loginPromptTextVisible(page)) {
                diagnostics.increment(YuketangDiagnostics.Count.LOGIN_CONFLICT, 1);
                return new YuketangDirectoryView(YuketangPageState.UNAVAILABLE, "", "", List.of());
            }
            if (!PlaywrightPageSupport.openDirectoryTab(page)) {
                return new YuketangDirectoryView(YuketangPageState.UNAVAILABLE, "", "", List.of());
            }
            checkInterrupted();
            if (!YuketangNavigationPolicy.allowedPageUrl(page.url())) {
                return new YuketangDirectoryView(YuketangPageState.INVALID, "", "", List.of());
            }
            diagnostics.enter(YuketangDiagnostics.Stage.IDENTITY);
            YuketangOfficialDirectory.Snapshot official = awaitOfficialDirectory(deadlineNanos);
            if (official == null) {
                if (PlaywrightPageSupport.loginVisible(page, diagnostics)) {
                    return new YuketangDirectoryView(YuketangPageState.LOGIN_REQUIRED, "", "", List.of());
                }
                return new YuketangDirectoryView(YuketangPageState.UNAVAILABLE, "", "", List.of());
            }
            YuketangDirectoryView domView = pageView.directoryViewWithIdentity(courseHint,
                    remainingMillis(deadlineNanos), official.name(), official.school());
            if (domView.state() != YuketangPageState.READY) {
                return domView;
            }
            return new YuketangDirectoryView(YuketangPageState.READY, official.name(),
                    official.school(), domView.cards(), official.courses());
        } catch (PlaywrightException failure) {
            if (failure instanceof TimeoutError) {
                diagnostics.increment(YuketangDiagnostics.Count.TIMEOUT, 1);
            }
            return new YuketangDirectoryView(YuketangPageState.UNAVAILABLE, "", "", List.of());
        } catch (RuntimeException failure) {
            return new YuketangDirectoryView(YuketangPageState.INVALID, "", "", List.of());
        }
    }

    @Override
    public boolean closeAfterPull() {
        return true;
    }

    @Override
    public YuketangLogStream openClassroomLogs(CourseConnector.Binding binding, String expectedAccount)
            throws InputFailure, InterruptedException {
        Objects.requireNonNull(binding);
        ensureOpen();
        checkInterrupted();
        if (!"classroom".equals(binding.section())) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
        long deadlineNanos = System.nanoTime() + timeout.toNanos();
        int blockedDataAtStart = requestGuard.blockedDataTotal();
        boolean reuseVerifiedPage = hasOfficialDirectory()
                && YuketangNavigationPolicy.studentPageLocation(page.url());
        if (!reuseVerifiedPage) {
            resetOfficialDirectory();
        }
        try {
            if (!reuseVerifiedPage) {
                navigateHome();
            }
            diagnostics.enter(YuketangDiagnostics.Stage.DIRECTORY);
            PlaywrightPageSupport.DirectoryTabObservation observation =
                    PlaywrightPageSupport.awaitStableDirectoryTab(page, remainingMillis(deadlineNanos),
                            diagnostics, () -> Math.max(0,
                                    requestGuard.blockedDataTotal() - blockedDataAtStart));
            checkInterrupted();
            if (observation.state() != PlaywrightPageSupport.DirectoryTabState.READY) {
                throw new InputFailure(observation.state()
                        == PlaywrightPageSupport.DirectoryTabState.LOGIN
                        ? InputFailure.Reason.LOGIN_REQUIRED : InputFailure.Reason.UNAVAILABLE);
            }
            if (PlaywrightPageSupport.loginPromptTextVisible(page)) {
                diagnostics.increment(YuketangDiagnostics.Count.LOGIN_CONFLICT, 1);
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            if (!PlaywrightPageSupport.openDirectoryTab(page)) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            if (!YuketangNavigationPolicy.allowedPageUrl(page.url())) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            PlaywrightPageSupport.shellVisible(page, diagnostics);
            diagnostics.enter(YuketangDiagnostics.Stage.IDENTITY);
            YuketangOfficialDirectory.Snapshot official = awaitOfficialDirectory(deadlineNanos);
            if (official == null) {
                if (PlaywrightPageSupport.loginVisible(page, diagnostics)) {
                    throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
                }
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            if (!expectedAccount.equals(official.name()) || official.school().isBlank()) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            YuketangDirectoryView domView = pageView.directoryViewWithIdentity(binding.course(),
                    remainingMillis(deadlineNanos), official.name(), official.school());
            if (domView.state() == YuketangPageState.LOGIN_REQUIRED) {
                throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            }
            if (domView.state() == YuketangPageState.INVALID) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            if (domView.state() != YuketangPageState.READY) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            Locator directoryPanel = PlaywrightPageSupport.directoryPanel(page);
            if (directoryPanel == null) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            YuketangOfficialDirectory.Course officialTarget =
                    YuketangOfficialDirectory.officialTarget(official, binding.course(), binding.group());
            List<YuketangPlaywrightPage.CardHandle> handles = pageView.cardHandles(binding.course());
            int matchedIndex = -1;
            for (int index = 0; index < handles.size(); index++) {
                String title;
                String classLabel;
                try {
                    title = YuketangLiveParser.visibleText(handles.get(index).view().title(), 256);
                    classLabel = YuketangLiveParser.visibleText(
                            handles.get(index).view().classLabel(), 256);
                } catch (InputFailure unreadableNonTarget) {
                    continue;
                }
                if (title.equals(binding.course()) && classLabel.equals(binding.group())) {
                    if (matchedIndex >= 0) {
                        throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                    }
                    matchedIndex = index;
                }
            }
            if (matchedIndex < 0) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            YuketangPlaywrightPage.CardHandle card = handles.get(matchedIndex);
            String title = YuketangLiveParser.visibleText(card.view().title(), 256);
            if (card.titleLocator() == null || !card.view().openNotice().isBlank()
                    || !title.equals(card.titleLocator().innerText().strip())
                    || !YuketangNavigationPolicy.allowedClick(title, binding.course())) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            String classroomId = officialTarget.classroomId();
            if (classroomId == null || classroomId.isBlank()
                    || !requestGuard.prepareForClassroom(officialTarget)) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            resetLogState(classroomId);
            diagnostics.enter(YuketangDiagnostics.Stage.DETAIL);
            checkInterrupted();
            int pagesBefore = context.pages().size();
            String previousUrl = page.url();
            card.titleLocator().click();
            awaitLearningLogPage(pagesBefore, previousUrl, remainingMillis(deadlineNanos));
            checkInterrupted();
            long logDeadline = Math.min(deadlineNanos, System.nanoTime() + 2_000_000_000L);
            while (!YuketangNavigationPolicy.logPageLocation(page.url(), officialTarget)) {
                checkInterrupted();
                if (PlaywrightPageSupport.loginVisible(page, diagnostics)) {
                    throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
                }
                if (System.nanoTime() >= logDeadline) {
                    throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
                }
                page.waitForTimeout(50.0);
            }
            awaitClassroomFilter(remainingMillis(deadlineNanos));
            checkInterrupted();
            if (!YuketangNavigationPolicy.logPageLocation(page.url(), officialTarget)) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            boolean radioFilter = PlaywrightPageSupport.anyClassroomFilter(page);
            Locator classroom = page.getByText("课堂", new Page.GetByTextOptions().setExact(true))
                    .filter(new Locator.FilterOptions().setVisible(true));
            boolean entryPresent = radioFilter || classroom.count() == 1;
            String account = official.name();
            String deployment = official.school();
            if (!expectedAccount.equals(account) || deployment.isBlank()) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            YuketangLiveParser.HeadingFields beforeFilter = awaitLogHeading(binding, deadlineNanos);
            YuketangLiveParser.logHeader(new YuketangLogHeaderView(YuketangPageState.READY, account,
                    deployment, beforeFilter.course(), beforeFilter.group(), entryPresent,
                    YuketangTaskAvailability.UNKNOWN), expectedAccount, binding);
            if (radioFilter) {
                if (!PlaywrightPageSupport.selectClassroomFilter(page, remainingMillis(deadlineNanos),
                        diagnostics)) {
                    if (PlaywrightPageSupport.loginVisible(page, diagnostics)) {
                        throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
                    }
                    throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
                }
                awaitClassroomPanel(remainingMillis(deadlineNanos));
            } else if (entryPresent) {
                if (!YuketangNavigationPolicy.allowedClick("课堂", binding.course())) {
                    throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                }
                checkInterrupted();
                classroom.click();
                page.waitForTimeout(300.0);
                if (!YuketangNavigationPolicy.logPageLocation(page.url(), officialTarget)) {
                    throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                }
            }
            YuketangLiveParser.HeadingFields heading = awaitLogHeading(binding, deadlineNanos);
            String headingCourse = heading.course();
            String headingClass = heading.group();
            YuketangLiveParser.logHeader(new YuketangLogHeaderView(YuketangPageState.READY, account,
                    deployment, headingCourse, headingClass, entryPresent, YuketangTaskAvailability.UNKNOWN),
                    expectedAccount, binding);
            Locator panel = pageView.classroomPanel();
            YuketangTaskAvailability tasks = pageView.taskAvailability();
            YuketangLogHeaderView header = new YuketangLogHeaderView(YuketangPageState.READY, account,
                    deployment, headingCourse, headingClass, entryPresent, tasks);
            return new PlaywrightYuketangLogStream(page, panel, header, diagnostics,
                    scrollWaitMillis(), logHasMoreState(), logRequiredRows());
        } catch (InputFailure failure) {
            throw failure;
        } catch (PlaywrightException failure) {
            if (failure instanceof TimeoutError) {
                diagnostics.increment(YuketangDiagnostics.Count.TIMEOUT, 1);
            }
            if (PlaywrightPageSupport.loginVisible(page, diagnostics)) {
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
        diagnostics.enter(YuketangDiagnostics.Stage.HOME);
        page.navigate(YuketangNavigationPolicy.OFFICIAL_WEB);
        page.waitForLoadState(LoadState.DOMCONTENTLOADED);
        if (!YuketangNavigationPolicy.allowedPageUrl(page.url())) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
    }

    private void resetOfficialDirectory() {
        synchronized (officialLock) {
            officialUserMeta = null;
            officialUserInfo = null;
            officialCourseList = null;
            officialDirectory = null;
            officialDirectoryFailed = false;
        }
    }

    private boolean hasOfficialDirectory() {
        synchronized (officialLock) {
            return officialDirectory != null;
        }
    }

    private void captureOfficialResponse(Response response) {
        try {
            String url = response.url();
            boolean userMeta = YuketangNavigationPolicy.USER_META.equals(url);
            boolean userInfo = YuketangNavigationPolicy.USER_INFO.equals(url);
            boolean courseList = YuketangNavigationPolicy.STUDENT_COURSE_LIST.equals(url);
            if (!userMeta && !userInfo && !courseList) {
                return;
            }
            Request request = response.request();
            if (request == null || !"GET".equalsIgnoreCase(request.method())) {
                return;
            }
            if (userMeta) {
                if (!"xhr".equals(request.resourceType())
                        && !"fetch".equals(request.resourceType())) {
                    return;
                }
            } else if (!"xhr".equals(request.resourceType())) {
                return;
            }
            Frame frame = request.frame();
            if (frame == null || frame.parentFrame() != null
                    || (page != null && frame.page() != page)) {
                return;
            }
            if (userMeta) {
                if (!YuketangNavigationPolicy.OFFICIAL_WEB.equals(frame.url())) {
                    return;
                }
            } else if (!YuketangNavigationPolicy.studentPageLocation(frame.url())) {
                return;
            }
            String body;
            synchronized (officialLock) {
                if (response.status() < 200 || response.status() >= 300) {
                    officialUserMeta = null;
                    officialUserInfo = null;
                    officialCourseList = null;
                    officialDirectory = null;
                    officialDirectoryFailed = true;
                    return;
                }
                body = response.text();
            }
            synchronized (officialLock) {
                if (userMeta) {
                    officialUserMeta = body;
                } else if (userInfo) {
                    officialUserInfo = body;
                } else {
                    officialCourseList = body;
                }
                if (officialUserMeta != null && officialUserInfo != null
                        && officialCourseList != null) {
                    try {
                        officialDirectory = YuketangOfficialDirectory.merge(
                                officialUserMeta, officialUserInfo, officialCourseList);
                        officialDirectoryFailed = false;
                    } catch (InputFailure invalid) {
                        officialDirectory = null;
                        officialDirectoryFailed = true;
                    }
                }
            }
        } catch (RuntimeException failure) {
            synchronized (officialLock) {
                officialUserMeta = null;
                officialUserInfo = null;
                officialCourseList = null;
                officialDirectory = null;
                officialDirectoryFailed = true;
            }
        }
    }

    private YuketangOfficialDirectory.Snapshot awaitOfficialDirectory(long deadlineNanos)
            throws InterruptedException {
        while (true) {
            checkInterrupted();
            if (PlaywrightPageSupport.loginPromptVisible(page)) {
                return null;
            }
            synchronized (officialLock) {
                if (officialDirectory != null) {
                    return officialDirectory;
                }
                if (officialDirectoryFailed) {
                    return null;
                }
            }
            if (deadlineNanos - System.nanoTime() <= 0) {
                return null;
            }
            page.waitForTimeout(50.0);
        }
    }

    private void resetLogState(String classroomId) {
        synchronized (logLock) {
            currentClassroomId = classroomId == null ? "" : classroomId;
            expectedLogPage14 = 0;
            totalLogReceipts14 = -1;
            logHasMore14 = null;
            logState14Failed = false;
        }
    }

    private java.util.function.IntSupplier logHasMoreState() {
        return () -> {
            synchronized (logLock) {
                if (logState14Failed || logHasMore14 == null || totalLogReceipts14 < 0) {
                    return -1;
                }
                return logHasMore14 ? 1 : 0;
            }
        };
    }

    private java.util.function.IntSupplier logRequiredRows() {
        return () -> {
            synchronized (logLock) {
                return totalLogReceipts14;
            }
        };
    }

    private void captureLogResponse(Response response) {
        try {
            String classroomId;
            synchronized (logLock) {
                classroomId = currentClassroomId;
            }
            if (classroomId == null || classroomId.isBlank()
                    || !YuketangNavigationPolicy.logLearnRequest(response.url(), classroomId)) {
                return;
            }
            Request request = response.request();
            if (request == null || request.redirectedFrom() != null
                    || request.isNavigationRequest() || !"GET".equalsIgnoreCase(request.method())
                    || !"xhr".equals(request.resourceType())) {
                return;
            }
            Frame frame = request.frame();
            if (frame == null || frame.parentFrame() != null
                    || (page != null && frame.page() != page)) {
                return;
            }
            int actype = YuketangNavigationPolicy.logLearnActype(response.url(), classroomId);
            if (actype != 14) {
                return;
            }
            if (response.status() < 200 || response.status() >= 300) {
                synchronized (logLock) {
                    logState14Failed = true;
                }
                return;
            }
            String body = response.text();
            com.google.gson.JsonObject root = WireJson.object(body);
            com.google.gson.JsonObject data = WireJson.objectElement(root.get("data"));
            boolean hasMore = WireJson.bool(data, "has_more");
            com.google.gson.JsonElement items = data.get("activities");
            if (items == null) {
                items = data.get("list");
            }
            if (items == null || !items.isJsonArray()) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            int count = items.getAsJsonArray().size();
            if (count == 0) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            int page = YuketangNavigationPolicy.logLearnPage(response.url(), classroomId);
            synchronized (logLock) {
                if (logState14Failed) {
                    return;
                }
                if (logHasMore14 != null && !logHasMore14) {
                    logState14Failed = true;
                    return;
                }
                if (page != expectedLogPage14) {
                    logState14Failed = true;
                    return;
                }
                totalLogReceipts14 = totalLogReceipts14 < 0 ? count : totalLogReceipts14 + count;
                expectedLogPage14 = page + 1;
                logHasMore14 = hasMore;
            }
        } catch (RuntimeException | InputFailure failure) {
            synchronized (logLock) {
                logState14Failed = true;
            }
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Yuketang browser session is closed");
        }
    }

    private void awaitLearningLogPage(int pagesBefore, String previousUrl, double timeoutMillis)
            throws InputFailure, InterruptedException {
        try {
            page.waitForCondition(() -> Thread.currentThread().isInterrupted()
                            || context.pages().size() > pagesBefore
                            || !page.url().equals(previousUrl)
                            || PlaywrightPageSupport.learningLogVisible(page),
                    new Page.WaitForConditionOptions().setTimeout(timeoutMillis));
        } catch (TimeoutError failure) {
            diagnostics.increment(YuketangDiagnostics.Count.TIMEOUT, 1);
            if (PlaywrightPageSupport.loginVisible(page, diagnostics)) {
                throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            }
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
        checkInterrupted();
        Page coursePage = PlaywrightPageSupport.currentCoursePage(context, page, pagesBefore);
        if (coursePage != page) {
            coursePage.setDefaultTimeout(timeoutMillis);
            coursePage.setDefaultNavigationTimeout(timeoutMillis);
            page = coursePage;
            pageView = new YuketangPlaywrightPage(page, diagnostics);
        }
        try {
            page.waitForCondition(() -> Thread.currentThread().isInterrupted()
                            || PlaywrightPageSupport.learningLogVisible(page)
                            || PlaywrightPageSupport.anyClassroomFilter(page)
                            || PlaywrightPageSupport.uniqueVisible(page.getByText("课堂",
                            new Page.GetByTextOptions().setExact(true))) != null,
                    new Page.WaitForConditionOptions().setTimeout(timeoutMillis));
        } catch (TimeoutError failure) {
            diagnostics.increment(YuketangDiagnostics.Count.TIMEOUT, 1);
            if (PlaywrightPageSupport.loginVisible(page, diagnostics)) {
                throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            }
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
    }

    private void awaitClassroomFilter(double timeoutMillis) throws InputFailure, InterruptedException {
        try {
            page.waitForCondition(() -> Thread.currentThread().isInterrupted()
                            || PlaywrightPageSupport.anyClassroomFilter(page)
                            || PlaywrightPageSupport.uniqueVisible(page.getByText("课堂",
                            new Page.GetByTextOptions().setExact(true))) != null,
                    new Page.WaitForConditionOptions().setTimeout(timeoutMillis));
        } catch (TimeoutError failure) {
            diagnostics.increment(YuketangDiagnostics.Count.TIMEOUT, 1);
            if (PlaywrightPageSupport.loginVisible(page, diagnostics)) {
                throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            }
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
    }

    private void awaitClassroomPanel(double timeoutMillis) throws InputFailure, InterruptedException {
        try {
            page.waitForCondition(() -> Thread.currentThread().isInterrupted()
                            || PlaywrightPageSupport.uniqueVisible(page.locator("#pane-log")) != null
                            || (page.getByRole(AriaRole.TABPANEL).count() > 0
                            && page.getByRole(AriaRole.TABPANEL).last().isVisible()),
                    new Page.WaitForConditionOptions().setTimeout(timeoutMillis));
        } catch (TimeoutError failure) {
            diagnostics.increment(YuketangDiagnostics.Count.TIMEOUT, 1);
            if (PlaywrightPageSupport.loginVisible(page, diagnostics)) {
                throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            }
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
    }

    private double scrollWaitMillis() {
        return Math.min(1_500.0, Math.max(100.0, timeout.toMillis() / 4.0));
    }

    private YuketangLiveParser.HeadingFields awaitLogHeading(CourseConnector.Binding binding,
                                                             long deadlineNanos)
            throws InputFailure, InterruptedException {
        long limit = Math.min(deadlineNanos, System.nanoTime() + 2_000_000_000L);
        while (true) {
            checkInterrupted();
            if (PlaywrightPageSupport.loginVisible(page, diagnostics)) {
                throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            }
            try {
                return YuketangLiveParser.exactLogHeading(pageView.logHeadingLines(),
                        binding.course(), binding.group());
            } catch (InputFailure invalid) {
                if (System.nanoTime() >= limit) {
                    throw invalid;
                }
                page.waitForTimeout(50.0);
            }
        }
    }

    private double remainingMillis(long deadlineNanos) {
        long remaining = deadlineNanos - System.nanoTime();
        return Math.max(1.0, remaining / 1_000_000.0);
    }

    private static void checkInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
    }
}
