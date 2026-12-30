package org.quietcampus.yuketang;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.Route;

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
    private static final Set<String> BLOCKED_RESOURCE_TYPES = Set.of("image", "media", "eventsource",
            "websocket", "beacon", "ping");
    private static final Set<String> DATA_RESOURCE_TYPES = Set.of("xhr", "fetch", "eventsource",
            "websocket", "beacon", "ping");

    private final YuketangDiagnostics diagnostics;
    private final Set<Request> aborted = Collections.synchronizedSet(
            Collections.newSetFromMap(new IdentityHashMap<>()));
    private final Set<Request> loadFailed = Collections.synchronizedSet(
            Collections.newSetFromMap(new IdentityHashMap<>()));
    private final AtomicInteger blockedDataSameSite = new AtomicInteger();
    private final AtomicInteger blockedDataOtherSource = new AtomicInteger();

    YuketangRequestGuard(YuketangDiagnostics diagnostics) {
        this.diagnostics = java.util.Objects.requireNonNull(diagnostics);
    }

    void install(BrowserContext context) {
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

    private void onResponse(Response response) {
        try {
            if (response.status() >= 400) {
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
        }
    }

    private void handle(Route route) {
        Request request = route.request();
        if (!YuketangNavigationPolicy.allowedMethod(request.method())) {
            aborted.add(request);
            classifyBlockedData(request);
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
        if (YuketangNavigationPolicy.entryBundle(request.url(), request.method(),
                request.resourceType(), request.isNavigationRequest())
                || YuketangNavigationPolicy.allowedRequest(request.url(), request.method(),
                request.isNavigationRequest())) {
            route.resume();
            return;
        }
        aborted.add(request);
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
        return YuketangNavigationPolicy.entryBundle(request.url(), request.method(),
                request.resourceType(), request.isNavigationRequest())
                || YuketangNavigationPolicy.allowedRequest(request.url(), request.method(),
                request.isNavigationRequest());
    }
}
