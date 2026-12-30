package org.quietcampus.yuketang;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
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
    private Page page;
    private YuketangPlaywrightPage pageView;
    private final Duration timeout;
    private final double timeoutMillis;
    private final YuketangRequestGuard requestGuard;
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
            return pageView.directoryView(courseHint, remainingMillis(deadlineNanos));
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
        try {
            navigateHome();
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
            String account = YuketangLiveParser.visibleText(pageView.accountLabel(), 256);
            String deployment = YuketangLiveParser.visibleText(pageView.deploymentLabel(), 256);
            if (!expectedAccount.equals(account) || deployment.isBlank()) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            if (!pageView.awaitDirectoryReady(remainingMillis(deadlineNanos))) {
                if (PlaywrightPageSupport.loginVisible(page, diagnostics)) {
                    throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
                }
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            if (PlaywrightPageSupport.loginVisible(page, diagnostics)) {
                throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            }
            Locator directoryPanel = PlaywrightPageSupport.directoryPanel(page);
            if (directoryPanel == null) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            List<YuketangPlaywrightPage.CardHandle> matching = new ArrayList<>();
            List<YuketangPlaywrightPage.CardHandle> handles = pageView.cardHandles(binding.course());
            if (!handles.isEmpty()) {
                diagnostics.increment(YuketangDiagnostics.Count.LIST_VISIBLE, 1);
            } else if (PlaywrightPageSupport.emptyCourseListVisible(directoryPanel)) {
                diagnostics.increment(YuketangDiagnostics.Count.EMPTY_VISIBLE, 1);
            }
            for (YuketangPlaywrightPage.CardHandle handle : handles) {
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
            YuketangPlaywrightPage.CardHandle card = matching.getFirst();
            String title = YuketangLiveParser.visibleText(card.view().title(), 256);
            if (card.titleLocator() == null || !card.view().openNotice().isBlank()
                    || !title.equals(card.titleLocator().innerText().strip())
                    || !YuketangNavigationPolicy.allowedClick(title, binding.course())) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            diagnostics.enter(YuketangDiagnostics.Stage.DETAIL);
            checkInterrupted();
            int pagesBefore = context.pages().size();
            String previousUrl = page.url();
            card.titleLocator().click();
            awaitLearningLogPage(pagesBefore, previousUrl, remainingMillis(deadlineNanos));
            checkInterrupted();
            if (!YuketangNavigationPolicy.allowedPageUrl(page.url())) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            Locator learningLog = PlaywrightPageSupport.learningLogLink(page);
            if (learningLog == null) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            checkInterrupted();
            learningLog.click();
            awaitClassroomFilter(remainingMillis(deadlineNanos));
            checkInterrupted();
            if (!YuketangNavigationPolicy.allowedPageUrl(page.url())) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            boolean radioFilter = PlaywrightPageSupport.anyClassroomFilter(page);
            Locator classroom = page.getByText("课堂", new Page.GetByTextOptions().setExact(true))
                    .filter(new Locator.FilterOptions().setVisible(true));
            boolean entryPresent = radioFilter || classroom.count() == 1;
            account = YuketangLiveParser.visibleText(pageView.accountLabel(), 256);
            deployment = YuketangLiveParser.visibleText(pageView.deploymentLabel(), 256);
            if (!expectedAccount.equals(account)) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            YuketangLiveParser.HeadingFields beforeFilter = YuketangLiveParser.exactLogHeading(
                    pageView.logHeadingLines(), binding.course(), binding.group());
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
                if (!YuketangNavigationPolicy.allowedPageUrl(page.url())) {
                    throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                }
            }
            account = YuketangLiveParser.visibleText(pageView.accountLabel(), 256);
            deployment = YuketangLiveParser.visibleText(pageView.deploymentLabel(), 256);
            if (!expectedAccount.equals(account)) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            YuketangLiveParser.HeadingFields heading = YuketangLiveParser.exactLogHeading(
                    pageView.logHeadingLines(), binding.course(), binding.group());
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
                    scrollWaitMillis());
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
                            || PlaywrightPageSupport.learningLogVisible(page),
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
