package org.quietcampus.yuketang;

import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Frame;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.Route;
import org.quietcampus.api.InputFailure;

import java.net.URI;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Read-only request policy shared by the production browser session and offline Chrome
 * tests. Blocked requests are counted both in a total category and in a type sub-count;
 * the two kinds of counters must not be added together. Only fixed keys are emitted.
 */
final class YuketangRequestGuard {
    private static final double EXACT_FETCH_TIMEOUT_MILLIS = 15_000.0;
    private static final Set<String> BLOCKED_RESOURCE_TYPES = Set.of("image", "media", "eventsource",
            "websocket", "beacon", "ping");
    private static final Set<String> DATA_RESOURCE_TYPES = Set.of("xhr", "fetch", "eventsource",
            "websocket", "beacon", "ping");

    private enum RequestKind {
        IDENTITY,
        COURSE,
        OTHER
    }

    private enum RequestOutcome {
        SEEN,
        BLOCKED,
        LOAD_FAILED,
        RESPONSE_OK
    }

    private final YuketangDiagnostics diagnostics;
    private final Set<Request> aborted = Collections.synchronizedSet(
            Collections.newSetFromMap(new IdentityHashMap<>()));
    private final Set<Request> loadFailed = Collections.synchronizedSet(
            Collections.newSetFromMap(new IdentityHashMap<>()));
    private final AtomicInteger blockedDataSameSite = new AtomicInteger();
    private final AtomicInteger blockedDataOtherSource = new AtomicInteger();
    private volatile String verifiedClassroomId = "";
    private volatile YuketangOfficialDirectory.Course verifiedCourse;
    private volatile boolean logPagePrepared;
    private volatile boolean studentPageActive;
    private final java.util.Map<Integer, Integer> nextLogPage = new java.util.HashMap<>();

    YuketangRequestGuard(YuketangDiagnostics diagnostics) {
        this.diagnostics = java.util.Objects.requireNonNull(diagnostics);
    }

    void install(BrowserContext context) {
        context.onRequest(request -> count(requestKind(request.url()), RequestOutcome.SEEN));
        context.routeWebSocket("**/*", socket -> {
            diagnostics.increment(YuketangDiagnostics.Count.BLOCK_SOCKET, 1);
            socket.close();
        });
        context.onRequestFailed(request -> {
            if (!aborted.contains(request) && allowedForLoading(request)) {
                markLoadFailed(request);
            }
        });
        context.onResponse(this::onResponse);
        context.route("**/*", this::handle);
    }

    boolean prepareForClassroom(YuketangOfficialDirectory.Course course) {
        if (course == null || course.classroomId().isBlank()) {
            return false;
        }
        verifiedCourse = course;
        verifiedClassroomId = course.classroomId();
        synchronized (nextLogPage) {
            nextLogPage.clear();
        }
        logPagePrepared = true;
        return true;
    }

    private void onResponse(Response response) {
        try {
            int status = response.status();
            if (status >= 200 && status < 300) {
                Request request = response.request();
                if (request != null && allowedForLoading(request)) {
                    count(requestKind(request.url()), RequestOutcome.RESPONSE_OK);
                }
            } else if (status >= 400) {
                Request request = response.request();
                if (request != null && allowedForLoading(request)) {
                    markLoadFailed(request);
                }
            }
        } catch (RuntimeException ignored) {
            // A diagnostic observer cannot change the page's request handling.
        }
    }

    private void markLoadFailed(Request request) {
        if (loadFailed.add(request)) {
            diagnostics.increment(YuketangDiagnostics.Count.LOAD_FAILED, 1);
            count(requestKind(request.url()), RequestOutcome.LOAD_FAILED);
        }
    }

    private void handle(Route route) {
        Request request = route.request();
        if (!YuketangNavigationPolicy.allowedMethod(request.method())) {
            aborted.add(request);
            classifyBlockedData(request);
            count(requestKind(request.url()), RequestOutcome.BLOCKED);
            diagnostics.increment(YuketangDiagnostics.Count.BLOCK_METHOD, 1);
            if ("POST".equalsIgnoreCase(request.method())) {
                diagnostics.increment(YuketangDiagnostics.Count.BLOCK_POST, 1);
            }
            route.abort();
            return;
        }
        if (Thread.currentThread().isInterrupted()
                || BLOCKED_RESOURCE_TYPES.contains(request.resourceType())) {
            blockResource(route, request, request.resourceType());
            return;
        }
        String initiator = topLevelPageUrl(request);
        boolean studentStage = YuketangNavigationPolicy.studentPageLocation(initiator)
                || logPageInitiator(initiator);
        if (studentStage) {
            studentPageActive = true;
            if (explicitAllowed(request)) {
                fetchWithoutRedirects(route, request, aborted, this::markLoadFailed);
            } else {
                blockUnallowed(route, request);
            }
            return;
        }
        if (studentPageActive && initiator.isEmpty()) {
            blockUnallowed(route, request);
            return;
        }
        boolean exactRedirect = followsExactRedirect(request);
        if (!exactRedirect && (exactAllowed(request) || loginStageAllowed(request))) {
            fetchWithoutRedirects(route, request, aborted, this::markLoadFailed);
            return;
        }
        if (localScheme(request.url())) {
            route.resume();
            return;
        }
        blockUnallowed(route, request);
    }

    boolean explicitAllowed(Request request) {
        if (exactAllowed(request)) {
            return true;
        }
        if (YuketangNavigationPolicy.homeStyle(request.url(), request.method(),
                request.resourceType(), request.isNavigationRequest(),
                request.redirectedFrom() != null)
                && YuketangNavigationPolicy.studentPageLocation(topLevelPageUrl(request))) {
            return true;
        }
        if (explicitStudentData(request)) {
            return true;
        }
        return logPagePrepared && logRequestAllowed(request);
    }

    private static boolean explicitStudentData(Request request) {
        if (request.redirectedFrom() != null || request.isNavigationRequest()
                || !"GET".equalsIgnoreCase(request.method())
                || !"xhr".equals(request.resourceType())) {
            return false;
        }
        String url = request.url();
        return YuketangNavigationPolicy.USER_INFO.equals(url)
                || YuketangNavigationPolicy.STUDENT_COURSE_LIST.equals(url);
    }

    boolean logRequestAllowed(Request request) {
        if (!logPagePrepared || verifiedClassroomId.isBlank()
                || request.redirectedFrom() != null || request.isNavigationRequest()
                || !"GET".equalsIgnoreCase(request.method())) {
            return false;
        }
        String url = request.url();
        String initiator = topLevelPageUrl(request);
        if (YuketangNavigationPolicy.logResource(url, request.method(), request.resourceType(),
                false, false)
                && YuketangNavigationPolicy.STUDENT_WEB_INDEX.equals(initiator)) {
            return true;
        }
        if (!"xhr".equals(request.resourceType())) {
            return false;
        }
        if (!YuketangNavigationPolicy.studentPageLocation(initiator)
                && !logPageInitiator(initiator)) {
            return false;
        }
        if (YuketangNavigationPolicy.logClassroomSummary(url, verifiedClassroomId)) {
            return true;
        }
        java.util.Map<String, String> params =
                YuketangNavigationPolicy.logLearnQuery(url, verifiedClassroomId);
        if (params == null) {
            return false;
        }
        int actype = Integer.parseInt(params.get("actype"));
        int page = Integer.parseInt(params.get("page"));
        synchronized (nextLogPage) {
            int expected = nextLogPage.getOrDefault(actype, 0);
            if (page != expected) {
                return false;
            }
            nextLogPage.put(actype, page + 1);
        }
        return true;
    }

    private boolean logPageInitiator(String initiator) {
        return logPagePrepared && verifiedCourse != null
                && YuketangNavigationPolicy.logPageLocation(initiator, verifiedCourse);
    }

    private static boolean loginStageAllowed(Request request) {
        if (request.redirectedFrom() != null) {
            return false;
        }
        String url = request.url();
        String method = request.method();
        String type = request.resourceType();
        boolean navigation = request.isNavigationRequest();
        if (YuketangNavigationPolicy.OFFICIAL_WEB.equals(url)) {
            return "GET".equalsIgnoreCase(method) && navigation && "document".equals(type);
        }
        String initiator = topLevelPageUrl(request);
        if (!YuketangNavigationPolicy.OFFICIAL_WEB.equals(initiator)) {
            return false;
        }
        if (YuketangNavigationPolicy.entryBundle(url, method, type, navigation)) {
            return true;
        }
        if (YuketangNavigationPolicy.USER_META.equals(url)) {
            return "GET".equalsIgnoreCase(method) && !navigation
                    && ("xhr".equals(type) || "fetch".equals(type));
        }
        return false;
    }

    private static boolean localScheme(String url) {
        return url != null && (url.startsWith("data:") || url.startsWith("blob:")
                || url.equals("about:blank"));
    }

    /**
     * Fetches one pre-verified exact request and never follows a redirect. Only a direct
     * 200 response is passed through; redirects and all other statuses abort the request.
     */
    static void fetchWithoutRedirects(Route route, Request request, Set<Request> aborted) {
        fetchWithoutRedirects(route, request, aborted, failed -> {
        });
    }

    static void fetchWithoutRedirects(Route route, Request request, Set<Request> aborted,
                                      java.util.function.Consumer<Request> onFailure) {
        APIResponse response = null;
        try {
            response = route.fetch(new Route.FetchOptions().setMaxRedirects(0)
                    .setTimeout(EXACT_FETCH_TIMEOUT_MILLIS));
            if (response.status() == 200) {
                route.fulfill(new Route.FulfillOptions().setResponse(response));
                return;
            }
            if (response.status() >= 200 && response.status() < 400) {
                aborted.add(request);
            }
            if (response.status() == 0 || response.status() >= 400) {
                onFailure.accept(request);
            }
            route.abort();
        } catch (RuntimeException failure) {
            onFailure.accept(request);
            try {
                route.abort();
            } catch (RuntimeException ignored) {
                // The transport failure stays classified by the request failure event.
            }
        } finally {
            if (response != null) {
                try {
                    response.dispose();
                } catch (RuntimeException ignored) {
                    // Disposing a completed synthetic response cannot change the decision.
                }
            }
        }
    }

    private void blockUnallowed(Route route, Request request) {
        aborted.add(request);
        count(requestKind(request.url()), RequestOutcome.BLOCKED);
        if (request.isNavigationRequest()) {
            diagnostics.increment(YuketangDiagnostics.Count.BLOCK_DOCUMENT, 1);
        } else {
            diagnostics.increment(YuketangDiagnostics.Count.BLOCK_RESOURCE, 1);
            resourceSubtype(request.resourceType());
            classifyBlockedData(request);
        }
        route.abort();
    }

    private void blockResource(Route route, Request request, String resourceType) {
        aborted.add(request);
        count(requestKind(request.url()), RequestOutcome.BLOCKED);
        diagnostics.increment(YuketangDiagnostics.Count.BLOCK_RESOURCE, 1);
        resourceSubtype(resourceType);
        classifyBlockedData(request);
        route.abort();
    }

    int blockedDataTotal() {
        return blockedDataSameSite.get() + blockedDataOtherSource.get();
    }

    private void classifyBlockedData(Request request) {
        if (!DATA_RESOURCE_TYPES.contains(request.resourceType())) {
            return;
        }
        boolean sameSite = sameSite(request.url());
        diagnostics.increment(sameSite
                ? YuketangDiagnostics.Count.BLOCK_DATA_SAME_SITE
                : YuketangDiagnostics.Count.BLOCK_DATA_OTHER_SOURCE, 1);
        if (sameSite) {
            blockedDataSameSite.incrementAndGet();
        } else {
            blockedDataOtherSource.incrementAndGet();
        }
        String method = request.method() == null ? "" : request.method().toUpperCase(java.util.Locale.ROOT);
        YuketangDiagnostics.Count category = switch (method) {
            case "GET" -> YuketangDiagnostics.Count.BLOCK_DATA_GET;
            case "POST" -> YuketangDiagnostics.Count.BLOCK_DATA_POST;
            default -> YuketangDiagnostics.Count.BLOCK_DATA_OTHER_METHOD;
        };
        diagnostics.increment(category, 1);
    }

    private static boolean sameSite(String url) {
        try {
            return "www.yuketang.cn".equalsIgnoreCase(URI.create(url).getHost());
        } catch (IllegalArgumentException failure) {
            return false;
        }
    }

    private void count(RequestKind kind, RequestOutcome outcome) {
        YuketangDiagnostics.Count count = switch (kind) {
            case IDENTITY -> switch (outcome) {
                case SEEN -> YuketangDiagnostics.Count.IDENTITY_REQUEST_SEEN;
                case BLOCKED -> YuketangDiagnostics.Count.IDENTITY_REQUEST_BLOCKED;
                case LOAD_FAILED -> YuketangDiagnostics.Count.IDENTITY_REQUEST_LOAD_FAILED;
                case RESPONSE_OK -> YuketangDiagnostics.Count.IDENTITY_REQUEST_RESPONSE_OK;
            };
            case COURSE -> switch (outcome) {
                case SEEN -> YuketangDiagnostics.Count.COURSE_REQUEST_SEEN;
                case BLOCKED -> YuketangDiagnostics.Count.COURSE_REQUEST_BLOCKED;
                case LOAD_FAILED -> YuketangDiagnostics.Count.COURSE_REQUEST_LOAD_FAILED;
                case RESPONSE_OK -> YuketangDiagnostics.Count.COURSE_REQUEST_RESPONSE_OK;
            };
            case OTHER -> switch (outcome) {
                case SEEN -> YuketangDiagnostics.Count.OTHER_REQUEST_SEEN;
                case BLOCKED -> YuketangDiagnostics.Count.OTHER_REQUEST_BLOCKED;
                case LOAD_FAILED -> YuketangDiagnostics.Count.OTHER_REQUEST_LOAD_FAILED;
                case RESPONSE_OK -> YuketangDiagnostics.Count.OTHER_REQUEST_RESPONSE_OK;
            };
        };
        diagnostics.increment(count, 1);
    }

    private static RequestKind requestKind(String url) {
        if (url == null) {
            return RequestKind.OTHER;
        }
        try {
            URI uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || !"www.yuketang.cn".equalsIgnoreCase(uri.getHost())
                    || uri.getUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)) {
                return RequestKind.OTHER;
            }
            String path = uri.getPath() == null ? "" : uri.getPath();
            if (path.equals("/api/v3/user/basic-info") && uri.getRawQuery() == null) {
                return RequestKind.IDENTITY;
            }
            if (path.equals("/v2/api/web/courses/list") && "identity=2".equals(uri.getRawQuery())) {
                return RequestKind.COURSE;
            }
        } catch (IllegalArgumentException ignored) {
            // Malformed URLs are counted as other requests only.
        }
        return RequestKind.OTHER;
    }

    static boolean exactAllowed(Request request) {
        if (request.redirectedFrom() != null) {
            return false;
        }
        if (!YuketangNavigationPolicy.exactReadOnlyRequest(request.url(), request.method(),
                request.resourceType(), request.isNavigationRequest(), false)) {
            return false;
        }
        String initiator = topLevelPageUrl(request);
        if (initiator.isEmpty()) {
            return false;
        }
        if (YuketangNavigationPolicy.BINDING_PROBE.equals(request.url())
                || YuketangNavigationPolicy.STUDENT_WEB.equals(request.url())) {
            return YuketangNavigationPolicy.OFFICIAL_WEB.equals(initiator);
        }
        return YuketangNavigationPolicy.studentPageLocation(initiator);
    }

    private static String topLevelPageUrl(Request request) {
        try {
            Frame frame = request.frame();
            if (frame == null || frame.parentFrame() != null) {
                return "";
            }
            String url = frame.url();
            return url == null ? "" : url;
        } catch (RuntimeException failure) {
            return "";
        }
    }

    private static boolean followsExactRedirect(Request request) {
        Request previous = request.redirectedFrom();
        while (previous != null) {
            if (YuketangNavigationPolicy.exactReadOnlyRequest(previous.url(), previous.method(),
                    previous.resourceType(), previous.isNavigationRequest(),
                    previous.redirectedFrom() != null)) {
                return true;
            }
            previous = previous.redirectedFrom();
        }
        return false;
    }

    private void resourceSubtype(String resourceType) {
        switch (resourceType == null ? "" : resourceType) {
            case "script" -> diagnostics.increment(YuketangDiagnostics.Count.BLOCK_SCRIPT, 1);
            case "stylesheet" -> diagnostics.increment(YuketangDiagnostics.Count.BLOCK_STYLE, 1);
            case "xhr", "fetch", "eventsource", "websocket", "beacon", "ping" ->
                    diagnostics.increment(YuketangDiagnostics.Count.BLOCK_DATA, 1);
            default -> diagnostics.increment(YuketangDiagnostics.Count.BLOCK_OTHER, 1);
        }
    }

    private static boolean allowedForLoading(Request request) {
        if (!YuketangNavigationPolicy.allowedMethod(request.method())
                || BLOCKED_RESOURCE_TYPES.contains(request.resourceType())) {
            return false;
        }
        if (YuketangNavigationPolicy.exactReadOnlyRequest(request.url(), request.method(),
                request.resourceType(), request.isNavigationRequest(),
                request.redirectedFrom() != null)) {
            return true;
        }
        if (followsExactRedirect(request)) {
            return false;
        }
        return YuketangNavigationPolicy.entryBundle(request.url(), request.method(),
                request.resourceType(), request.isNavigationRequest())
                || YuketangNavigationPolicy.allowedRequest(request.url(), request.method(),
                request.isNavigationRequest());
    }
}
