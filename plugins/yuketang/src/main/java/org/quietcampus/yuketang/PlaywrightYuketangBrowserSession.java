package org.quietcampus.yuketang;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.TimeoutError;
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
import java.util.Set;

/**
 * Real Playwright transport for the official read-only path. Selectors and visible labels
 * are intentionally fail-closed and still require a separate authorized live read-only run;
 * offline tests use the same production selectors through {@link YuketangPlaywrightPage}.
 */
final class PlaywrightYuketangBrowserSession implements YuketangBrowserSession {
    private static final Set<String> BLOCKED_RESOURCE_TYPES = Set.of("image", "media", "eventsource",
            "websocket", "beacon", "ping");
    /** Names only; no titles, identities, addresses or request bodies are emitted. */
    private final YuketangDiagnostics diagnostics;
    private final Playwright playwright;
    private final BrowserContext context;
    private final Page page;
    private final YuketangPlaywrightPage pageView;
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
            launched.routeWebSocket("**/*", socket -> {
                diagnostics.increment(YuketangDiagnostics.Count.BLOCK_SOCKET, 1);
                socket.close();
            });
            launched.route("**/*", route -> {
                Request request = route.request();
                if (Thread.currentThread().isInterrupted()
                        || BLOCKED_RESOURCE_TYPES.contains(request.resourceType())) {
                    diagnostics.increment(YuketangDiagnostics.Count.BLOCK_RESOURCE, 1);
                    route.abort();
                    return;
                }
                if (YuketangNavigationPolicy.entryBundle(request.url(), request.method(),
                        request.resourceType(), request.isNavigationRequest())
                        || YuketangNavigationPolicy.allowedRequest(request.url(), request.method(),
                        request.isNavigationRequest())) {
                    route.resume();
                } else {
                    if (!YuketangNavigationPolicy.allowedMethod(request.method())) {
                        diagnostics.increment(YuketangDiagnostics.Count.BLOCK_METHOD, 1);
                    } else if (request.isNavigationRequest()) {
                        diagnostics.increment(YuketangDiagnostics.Count.BLOCK_DOCUMENT, 1);
                    } else {
                        diagnostics.increment(YuketangDiagnostics.Count.BLOCK_RESOURCE, 1);
                    }
                    route.abort();
                }
            });
            Page first = launched.pages().isEmpty() ? launched.newPage() : launched.pages().getFirst();
            first.setDefaultTimeout(timeoutMillis);
            first.setDefaultNavigationTimeout(timeoutMillis);
            this.playwright = created;
            this.context = launched;
            this.page = first;
            this.pageView = new YuketangPlaywrightPage(first, diagnostics);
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
            diagnostics.enter(YuketangDiagnostics.Stage.DIRECTORY);
            // The application renders its tabs after the initial navigation finishes.
            page.waitForCondition(() -> Thread.currentThread().isInterrupted()
                            || PlaywrightPageSupport.loginPromptVisible(page)
                            || PlaywrightPageSupport.firstVisible(page.getByText("我听的课",
                                    new Page.GetByTextOptions().setExact(true))) != null,
                    new Page.WaitForConditionOptions().setTimeout(5500));
            checkInterrupted();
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
            return pageView.directoryView(courseHint);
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
        try {
            navigateHome();
            diagnostics.enter(YuketangDiagnostics.Stage.DIRECTORY);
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
            diagnostics.enter(YuketangDiagnostics.Stage.IDENTITY);
            String account = YuketangLiveParser.visibleText(pageView.accountLabel(), 256);
            String deployment = YuketangLiveParser.visibleText(pageView.deploymentLabel(), 256);
            if (!expectedAccount.equals(account)) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            List<YuketangPlaywrightPage.CardHandle> matching = new ArrayList<>();
            for (YuketangPlaywrightPage.CardHandle handle : pageView.cardHandles(binding.course())) {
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
            card.titleLocator().click();
            page.waitForTimeout(400.0);
            checkInterrupted();
            if (!YuketangNavigationPolicy.allowedPageUrl(page.url())) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            Locator learningLog = page.getByText("学习日志", new Page.GetByTextOptions().setExact(true))
                    .filter(new Locator.FilterOptions().setVisible(true));
            if (learningLog.count() != 1) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            checkInterrupted();
            learningLog.click();
            page.waitForTimeout(300.0);
            if (!YuketangNavigationPolicy.allowedPageUrl(page.url())) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            String headingCourse = pageView.headingCourse();
            String headingClass = pageView.headingClass();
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
            Locator panel = pageView.classroomPanel();
            YuketangTaskAvailability tasks = pageView.taskAvailability();
            YuketangLogHeaderView header = new YuketangLogHeaderView(YuketangPageState.READY, account,
                    deployment, headingCourse, headingClass, entryPresent, tasks);
            return new PlaywrightYuketangLogStream(page, panel, header, diagnostics);
        } catch (InputFailure failure) {
            throw failure;
        } catch (PlaywrightException failure) {
            if (failure instanceof TimeoutError) {
                diagnostics.increment(YuketangDiagnostics.Count.TIMEOUT, 1);
            }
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

    private static void checkInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
    }
}
