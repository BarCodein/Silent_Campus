package org.quietcampus.mooc;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.TimeoutError;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.CourseConnector.Selection;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

class MoocRedirectTest {
    @Test void homeRedirectHintsNeverTrustQueryTextOrAnUnverifiedOrigin() {
        var counts = new HashMap<String, Integer>();
        for (String location : List.of("/member/login.htm?next=challenge", "/auth/login", "/verify/login",
                "/home.htm?next=login", "//elsewhere.example/member/login.htm",
                "https://user@www.icourse163.org/member/login.htm", "http://www.icourse163.org/member/login.htm",
                "https://www.icourse163.org:8443/member/login.htm", "/%")) {
            MoocRedirectGuard.describeHomeRedirect(location, (key, n) -> counts.merge(key, n, Integer::sum));
            assertTrue(MoocRedirectGuard.redirectOutcome("https://www.icourse163.org/", location)
                    .name().endsWith("_BLOCKED"));
        }
        assertEquals(Map.of("MEMBER_LOGIN_PATH", 1, "OTHER_AUTH_PATH", 1, "CHALLENGE_HINT", 1), counts);
    }

    private static void respond(HttpExchange exchange, int status, String location, String body) throws IOException {
        respond(exchange, status, location, body, "text/html; charset=utf-8");
    }

    private static void respond(HttpExchange exchange, int status, String location, String body,
                                String contentType) throws IOException {
        if (location != null) exchange.getResponseHeaders().set("Location", location);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        if (bytes.length == 0) exchange.sendResponseHeaders(status, -1);
        else {
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
        exchange.close();
    }

    private static HttpServer server() throws IOException {
        return HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    }

    private static String base(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static String path(String url) {
        try {
            String path = URI.create(url).getPath();
            return path == null ? "" : path;
        } catch (IllegalArgumentException invalid) {
            return "";
        }
    }

    private static final class Fixture implements AutoCloseable {
        final Playwright playwright;
        final Browser browser;
        final BrowserContext context;
        final Map<String, MoocRedirectGuard.Outcome> outcomes = new ConcurrentHashMap<>();
        final Set<String> failedPaths = ConcurrentHashMap.newKeySet();

        Fixture(Collection<String> localBases) {
            playwright = Playwright.create(new Playwright.CreateOptions()
                    .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
            browser = playwright.chromium().launch(new BrowserType.LaunchOptions()
                    .setChannel("chrome").setHeadless(true)
                    .setArgs(List.of("--disable-background-networking", "--disable-sync",
                            "--disable-extensions", "--disable-component-update")));
            context = browser.newContext();
            context.route("**/*", route -> {
                String url = route.request().url();
                if (localBases.stream().noneMatch(url::startsWith)) {
                    route.abort();
                    return;
                }
                outcomes.put(path(url), MoocRedirectGuard.handle(route));
            });
        }

        Page page() {
            Page page = context.newPage();
            page.setDefaultTimeout(5000);
            page.setDefaultNavigationTimeout(5000);
            page.onRequestFailed(request -> {
                String path = path(request.url());
                if (!path.isEmpty()) failedPaths.add(path);
            });
            return page;
        }

        @Override public void close() {
            context.close();
            browser.close();
            playwright.close();
        }
    }

    private static void await(Page page, BooleanSupplier condition, String message) {
        try {
            page.waitForCondition(condition, new Page.WaitForConditionOptions().setTimeout(8000));
        } catch (TimeoutError timeout) {
            fail(message);
        }
    }

    private static void navigateIgnoringAborted(Page page, String url) {
        try {
            page.navigate(url);
        } catch (PlaywrightException expected) {
            // A blocked redirect aborts the navigation before the forbidden target.
        }
    }

    @Test void publicBrowserDeniesLateResponsesAndNativeTrafficAfterGuardLoss(@TempDir Path profile)
            throws Exception {
        var active = new AtomicBoolean(true);
        var hits = new ConcurrentHashMap<String, Integer>();
        var server = server();
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            hits.merge(path, 1, Integer::sum);
            exchange.getResponseHeaders().add("Cache-Control", "no-store");
            switch (path) {
                case "/main" -> respond(exchange, 200, null, """
                        <link rel=icon href="data:,"><script src="/script.js"></script>
                        <a id=first target=_blank href="/popup">first</a>
                        <a id=second target=_blank href="/late-popup">second</a>
                        """);
                case "/popup", "/script.js", "/document" -> respond(exchange, 302, "/forbidden", null);
                case "/in-flight" -> {
                    active.set(false);
                    respond(exchange, 200, null, "stale");
                }
                default -> respond(exchange, 200, null, "unexpected");
            }
        });
        server.start();
        var query = new Selection(profile, "mooc", "合成", Optional.empty(), Optional.empty(),
                Samples.CLOCK.withZone(ZoneId.of("Asia/Shanghai")), Duration.ofSeconds(20));
        String origin = base(server);
        try (var driver = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
             var context = driver.chromium().launchPersistentContext(profile, MoocBrowser.browserOptions(query, false))) {
            context.setDefaultTimeout(8000);
            var outcomes = new ConcurrentHashMap<String, MoocRedirectGuard.Outcome>();
            var failed = ConcurrentHashMap.<String>newKeySet();
            context.onRequestFailed(r -> failed.add(path(r.url())));
            context.route("**/*", route -> {
                String url = route.request().url();
                if (!url.startsWith(origin + "/")) route.abort();
                else outcomes.put(path(url), MoocRedirectGuard.handle(route, (k, n) -> {}, active::get));
            });
            var page = context.newPage();
            assertEquals(200, page.navigate(origin + "/main").status());
            page.locator("#first").click();
            navigateIgnoringAborted(context.newPage(), origin + "/document");
            var redirects = List.of("/popup", "/script.js", "/document");
            await(page, () -> failed.containsAll(redirects), "not all redirect sources were aborted");
            for (String path : redirects) assertEquals(MoocRedirectGuard.Outcome.REDIRECT_BLOCKED, outcomes.get(path));
            String fetch = "path => fetch(path).then(() => true, () => false)";
            for (String path : List.of("/in-flight", "/cancelled")) {
                assertEquals(false, page.evaluate(fetch, path));
                assertEquals(MoocRedirectGuard.Outcome.FAILED, outcomes.get(path));
            }
            context.unroute("**/*");
            page.locator("#second").click();
            assertEquals(false, page.evaluate(fetch, "/late-fetch"));
            navigateIgnoringAborted(context.newPage(), origin + "/late-document");
            await(page, () -> failed.containsAll(List.of("/late-popup", "/late-fetch", "/late-document")),
                    "native requests did not fail closed");
        } finally {
            server.stop(0);
        }
        assertEquals(Map.of("/main", 1, "/popup", 1, "/script.js", 1, "/document", 1, "/in-flight", 1), hits);
    }

    @Test void realHttp302IsBlockedBeforeAnyNextHop() throws Exception {
        AtomicInteger targetHits = new AtomicInteger();
        AtomicInteger courseHits = new AtomicInteger();
        AtomicInteger homeHits = new AtomicInteger();
        AtomicInteger loginHits = new AtomicInteger();
        AtomicInteger secondHits = new AtomicInteger();
        AtomicInteger thirdHits = new AtomicInteger();
        AtomicInteger crossHits = new AtomicInteger();

        HttpServer cross = server();
        cross.createContext("/cross-target", exchange -> {
            crossHits.incrementAndGet();
            respond(exchange, 200, null, "cross");
        });
        cross.start();

        HttpServer main = server();
        main.createContext("/to-target", exchange -> respond(exchange, 302, "/target", null));
        main.createContext("/to-course", exchange -> respond(exchange, 302, "/learn/other", null));
        main.createContext("/to-home", exchange -> respond(exchange, 302, "/home.htm?userId=1", null));
        main.createContext("/to-mixed", exchange -> respond(exchange, 302, "/home.htm?userId=1&next=2", null));
        main.createContext("/to-encoded", exchange ->
                respond(exchange, 302, "/home.htm?userId=1%26next=2", null));
        main.createContext("/to-duplicate", exchange ->
                respond(exchange, 302, "/home.htm?userId=1&userId=2", null));
        main.createContext("/to-login", exchange -> respond(exchange, 302, "/member/login.htm?userId=1", null));
        main.createContext("/to-login-query", exchange ->
                respond(exchange, 302, "/home.htm?userId=1&next=login", null));
        main.createContext("/to-login-extra", exchange ->
                respond(exchange, 302, "/member/login.htm?userId=1&next=2&return=x", null));
        main.createContext("/to-chain", exchange -> respond(exchange, 302, "/chain-second", null));
        main.createContext("/to-cross", exchange -> respond(exchange, 302, base(cross) + "/cross-target", null));
        main.createContext("/target", exchange -> { targetHits.incrementAndGet(); respond(exchange, 200, null, "target"); });
        main.createContext("/learn/other", exchange -> { courseHits.incrementAndGet(); respond(exchange, 200, null, "course"); });
        main.createContext("/home.htm", exchange -> { homeHits.incrementAndGet(); respond(exchange, 200, null, "home"); });
        main.createContext("/member/login.htm", exchange -> { loginHits.incrementAndGet(); respond(exchange, 200, null, "login"); });
        main.createContext("/chain-second", exchange -> {
            secondHits.incrementAndGet();
            respond(exchange, 302, "/chain-third", null);
        });
        main.createContext("/chain-third", exchange -> { thirdHits.incrementAndGet(); respond(exchange, 200, null, "third"); });
        main.start();
        try (var fixture = new Fixture(List.of(base(main), base(cross)))) {
            Map<String, MoocRedirectGuard.Outcome> expected = new LinkedHashMap<>();
            expected.put("/to-target", MoocRedirectGuard.Outcome.REDIRECT_BLOCKED);
            expected.put("/to-course", MoocRedirectGuard.Outcome.REDIRECT_BLOCKED);
            expected.put("/to-home", MoocRedirectGuard.Outcome.REDIRECT_BLOCKED);
            expected.put("/to-mixed", MoocRedirectGuard.Outcome.QUERY_REDIRECT_BLOCKED);
            expected.put("/to-encoded", MoocRedirectGuard.Outcome.QUERY_REDIRECT_BLOCKED);
            expected.put("/to-duplicate", MoocRedirectGuard.Outcome.QUERY_REDIRECT_BLOCKED);
            expected.put("/to-login", MoocRedirectGuard.Outcome.LOGIN_REDIRECT_BLOCKED);
            expected.put("/to-login-query", MoocRedirectGuard.Outcome.LOGIN_QUERY_REDIRECT_BLOCKED);
            expected.put("/to-login-extra", MoocRedirectGuard.Outcome.LOGIN_QUERY_REDIRECT_BLOCKED);
            expected.put("/to-chain", MoocRedirectGuard.Outcome.REDIRECT_BLOCKED);
            expected.put("/to-cross", MoocRedirectGuard.Outcome.REDIRECT_BLOCKED);
            for (var entry : expected.entrySet()) {
                try (Page page = fixture.page()) {
                    navigateIgnoringAborted(page, base(main) + entry.getKey());
                }
                assertEquals(entry.getValue(), fixture.outcomes.get(entry.getKey()), entry.getKey());
            }
            assertEquals(0, targetHits.get());
            assertEquals(0, courseHits.get());
            assertEquals(0, homeHits.get());
            assertEquals(0, loginHits.get());
            assertEquals(0, secondHits.get());
            assertEquals(0, thirdHits.get());
            assertEquals(0, crossHits.get());
        } finally {
            main.stop(0);
            cross.stop(0);
        }
    }

    @Test void realHttp200PathAnd304ClassificationAreDistinguished() throws Exception {
        AtomicInteger okHits = new AtomicInteger();
        AtomicInteger notModifiedHits = new AtomicInteger();
        AtomicInteger notModifiedTargetHits = new AtomicInteger();
        HttpServer server = server();
        server.createContext("/ok", exchange -> {
            okHits.incrementAndGet();
            respond(exchange, 200, null, "<p id='ok'>SYNTHETIC_OK</p>");
        });
        server.createContext("/not-modified", exchange -> {
            notModifiedHits.incrementAndGet();
            respond(exchange, 304, null, null);
        });
        server.createContext("/not-modified-with-location", exchange ->
                respond(exchange, 304, "/not-modified-target", null));
        server.createContext("/not-modified-target", exchange -> {
            notModifiedTargetHits.incrementAndGet();
            respond(exchange, 200, null, "target");
        });
        server.start();
        try (var fixture = new Fixture(List.of(base(server)))) {
            try (Page page = fixture.page()) {
                var response = page.navigate(base(server) + "/ok");
                assertEquals(200, response.status());
                assertEquals("SYNTHETIC_OK", page.locator("#ok").innerText());
                assertEquals(1, okHits.get());
                assertEquals(MoocRedirectGuard.Outcome.FOLLOWED, fixture.outcomes.get("/ok"));
            }
            try (Page page = fixture.page()) {
                navigateIgnoringAborted(page, base(server) + "/not-modified");
                assertEquals(MoocRedirectGuard.Outcome.NOT_MODIFIED,
                        fixture.outcomes.get("/not-modified"));
                assertEquals(1, notModifiedHits.get());
            }
            try (Page page = fixture.page()) {
                navigateIgnoringAborted(page, base(server) + "/not-modified-with-location");
                assertEquals(MoocRedirectGuard.Outcome.REDIRECT_BLOCKED,
                        fixture.outcomes.get("/not-modified-with-location"));
                assertEquals(0, notModifiedTargetHits.get());
            }
        } finally {
            server.stop(0);
        }
    }

    @Test void realHttp302OnAllowedResourcesStopsBeforeEveryNextHop() throws Exception {
        AtomicInteger styleSources = new AtomicInteger();
        AtomicInteger scriptSources = new AtomicInteger();
        AtomicInteger dataSources = new AtomicInteger();
        AtomicInteger styleTargets = new AtomicInteger();
        AtomicInteger scriptTargets = new AtomicInteger();
        AtomicInteger dataTargets = new AtomicInteger();
        HttpServer server = server();
        server.createContext("/resource-redirects", exchange -> respond(exchange, 200, null,
                "<!doctype html><link rel=stylesheet href='/to-style.css'>"
                        + "<script src='/to-script.js'></script><p id=ok>SYNTHETIC_OK</p>"
                        + "<script>fetch('/to-data').catch(() => {});</script>"));
        server.createContext("/to-style.css", exchange -> {
            styleSources.incrementAndGet();
            respond(exchange, 302, "/blocked-style-target", null);
        });
        server.createContext("/to-script.js", exchange -> {
            scriptSources.incrementAndGet();
            respond(exchange, 302, "/blocked-script-target", null);
        });
        server.createContext("/to-data", exchange -> {
            dataSources.incrementAndGet();
            respond(exchange, 302, "/blocked-data-target", null);
        });
        server.createContext("/blocked-style-target", exchange -> {
            styleTargets.incrementAndGet();
            respond(exchange, 200, null, "#ok { color: red; }", "text/css");
        });
        server.createContext("/blocked-script-target", exchange -> {
            scriptTargets.incrementAndGet();
            respond(exchange, 200, null, "document.title = 'FORBIDDEN';", "application/javascript");
        });
        server.createContext("/blocked-data-target", exchange -> {
            dataTargets.incrementAndGet();
            respond(exchange, 200, null, "FORBIDDEN", "text/plain");
        });
        server.start();
        try (var fixture = new Fixture(List.of(base(server)))) {
            try (Page page = fixture.page()) {
                page.navigate(base(server) + "/resource-redirects");
                List<String> sources = List.of("/to-style.css", "/to-script.js", "/to-data");
                await(page, () -> fixture.outcomes.keySet().containsAll(sources),
                        "resource redirect responses were not observed");
                await(page, () -> fixture.failedPaths.containsAll(sources),
                        "blocked resources were not closed");
                for (String source : sources) {
                    assertEquals(MoocRedirectGuard.Outcome.REDIRECT_BLOCKED,
                            fixture.outcomes.get(source), source);
                }
                assertEquals(1, styleSources.get());
                assertEquals(1, scriptSources.get());
                assertEquals(1, dataSources.get());
                assertEquals(0, styleTargets.get());
                assertEquals(0, scriptTargets.get());
                assertEquals(0, dataTargets.get());
                assertEquals("SYNTHETIC_OK", page.locator("#ok").innerText());
            }
        } finally {
            server.stop(0);
        }
    }

    @Test void realHttp200OnAllowedResourcesIsDelivered() throws Exception {
        AtomicInteger styleHits = new AtomicInteger();
        AtomicInteger scriptHits = new AtomicInteger();
        AtomicInteger dataHits = new AtomicInteger();
        AtomicInteger postHits = new AtomicInteger();
        AtomicReference<String> postedMethod = new AtomicReference<>();
        AtomicReference<String> postedBody = new AtomicReference<>();
        HttpServer server = server();
        server.createContext("/ok-resources", exchange -> respond(exchange, 200, null,
                "<!doctype html><link rel=stylesheet href='/ok-style.css'>"
                        + "<p id=ok>SYNTHETIC_OK</p><script src='/ok-script.js'></script>"
                        + "<p id=data>pending</p><p id=post>pending</p><script>"
                        + "fetch('/ok-data').then(r => r.text()).then(t => "
                        + "document.getElementById('data').textContent = t);"
                        + "fetch('/ok-data-post', {method: 'POST', "
                        + "headers: {'Content-Type': 'text/plain'}, body: 'SYNTHETIC_POST'})"
                        + ".then(r => r.text()).then(t => "
                        + "document.getElementById('post').textContent = t);</script>"));
        server.createContext("/ok-style.css", exchange -> {
            styleHits.incrementAndGet();
            respond(exchange, 200, null, "#ok { color: rgb(17, 34, 51); }", "text/css");
        });
        server.createContext("/ok-script.js", exchange -> {
            scriptHits.incrementAndGet();
            respond(exchange, 200, null,
                    "document.getElementById('ok').dataset.script = 'loaded';",
                    "application/javascript");
        });
        server.createContext("/ok-data", exchange -> {
            dataHits.incrementAndGet();
            respond(exchange, 200, null, "SYNTHETIC_DATA", "text/plain");
        });
        server.createContext("/ok-data-post", exchange -> {
            postHits.incrementAndGet();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            postedMethod.set(exchange.getRequestMethod());
            postedBody.set(body);
            if ("POST".equals(exchange.getRequestMethod()) && "SYNTHETIC_POST".equals(body)) {
                respond(exchange, 200, null, "SYNTHETIC_POST_OK", "text/plain");
            } else {
                respond(exchange, 400, null, "bad synthetic post", "text/plain");
            }
        });
        server.start();
        try (var fixture = new Fixture(List.of(base(server)))) {
            try (Page page = fixture.page()) {
                page.navigate(base(server) + "/ok-resources");
                await(page, () -> page.locator("#data").innerText().equals("SYNTHETIC_DATA")
                                && page.locator("#post").innerText().equals("SYNTHETIC_POST_OK"),
                        "allowed resources did not deliver their 200 responses");
                assertEquals("loaded", page.locator("#ok").getAttribute("data-script"));
                assertEquals("rgb(17, 34, 51)",
                        page.locator("#ok").evaluate("element => getComputedStyle(element).color"));
                for (String resource : List.of("/ok-style.css", "/ok-script.js", "/ok-data", "/ok-data-post")) {
                    assertEquals(MoocRedirectGuard.Outcome.FOLLOWED,
                            fixture.outcomes.get(resource), resource);
                }
                assertEquals(1, styleHits.get());
                assertEquals(1, scriptHits.get());
                assertEquals(1, dataHits.get());
                assertEquals(1, postHits.get());
                assertEquals("POST", postedMethod.get());
                assertEquals("SYNTHETIC_POST", postedBody.get());
            }
        } finally {
            server.stop(0);
        }
    }

    @Test void realHttp200ResourceFetchKeepsSyntheticSessionCookie() throws Exception {
        AtomicReference<String> sessionCookie = new AtomicReference<>();
        HttpServer server = server();
        server.createContext("/session-page", exchange -> {
            exchange.getResponseHeaders().add("Set-Cookie",
                    "synthetic_session=ok; Path=/; HttpOnly; SameSite=Lax");
            respond(exchange, 200, null,
                    "<!doctype html><p id=data>pending</p><script>"
                            + "fetch('/session-data').then(r => r.text()).then(t => "
                            + "document.getElementById('data').textContent = t);</script>");
        });
        server.createContext("/session-data", exchange -> {
            String cookie = exchange.getRequestHeaders().getFirst("Cookie");
            sessionCookie.set(cookie);
            if (cookie != null && cookie.contains("synthetic_session=ok")) {
                respond(exchange, 200, null, "SYNTHETIC_COOKIE_OK", "text/plain");
            } else {
                respond(exchange, 403, null, "synthetic session cookie missing", "text/plain");
            }
        });
        server.start();
        try (var fixture = new Fixture(List.of(base(server)))) {
            try (Page page = fixture.page()) {
                page.navigate(base(server) + "/session-page");
                await(page, () -> page.locator("#data").innerText().equals("SYNTHETIC_COOKIE_OK"),
                        "allowed fetch did not preserve the synthetic session cookie");
                assertEquals(MoocRedirectGuard.Outcome.FOLLOWED,
                        fixture.outcomes.get("/session-data"));
                assertNotNull(sessionCookie.get());
                assertTrue(sessionCookie.get().contains("synthetic_session=ok"));
            }
        } finally {
            server.stop(0);
        }
    }

    @Test void realHttp304WithoutLocationOnAllowedResourcesIsNotARedirect() throws Exception {
        AtomicInteger styleHits = new AtomicInteger();
        AtomicInteger scriptHits = new AtomicInteger();
        AtomicInteger dataHits = new AtomicInteger();
        HttpServer server = server();
        server.createContext("/not-modified-resources", exchange -> respond(exchange, 200, null,
                "<!doctype html><link rel=stylesheet href='/not-modified-style.css'>"
                        + "<script src='/not-modified-script.js'></script><p id=ok>SYNTHETIC_OK</p>"
                        + "<script>fetch('/not-modified-data').catch(() => {});</script>"));
        server.createContext("/not-modified-style.css", exchange -> {
            styleHits.incrementAndGet();
            respond(exchange, 304, null, null);
        });
        server.createContext("/not-modified-script.js", exchange -> {
            scriptHits.incrementAndGet();
            respond(exchange, 304, null, null);
        });
        server.createContext("/not-modified-data", exchange -> {
            dataHits.incrementAndGet();
            respond(exchange, 304, null, null);
        });
        server.start();
        try (var fixture = new Fixture(List.of(base(server)))) {
            try (Page page = fixture.page()) {
                page.navigate(base(server) + "/not-modified-resources");
                List<String> resources = List.of("/not-modified-style.css", "/not-modified-script.js",
                        "/not-modified-data");
                await(page, () -> fixture.outcomes.keySet().containsAll(resources),
                        "not-modified resource responses were not observed");
                for (String resource : resources) {
                    assertEquals(MoocRedirectGuard.Outcome.NOT_MODIFIED,
                            fixture.outcomes.get(resource), resource);
                }
                assertEquals(1, styleHits.get());
                assertEquals(1, scriptHits.get());
                assertEquals(1, dataHits.get());
                assertEquals("SYNTHETIC_OK", page.locator("#ok").innerText());
            }
        } finally {
            server.stop(0);
        }
    }

    @Test void realHttp304WithLocationOnAllowedResourcesIsRejectedAndClosed() throws Exception {
        AtomicInteger styleSources = new AtomicInteger();
        AtomicInteger scriptSources = new AtomicInteger();
        AtomicInteger dataSources = new AtomicInteger();
        AtomicInteger styleTargets = new AtomicInteger();
        AtomicInteger scriptTargets = new AtomicInteger();
        AtomicInteger dataTargets = new AtomicInteger();
        HttpServer server = server();
        server.createContext("/located-not-modified-resources", exchange -> respond(exchange, 200, null,
                "<!doctype html><link rel=stylesheet href='/located-style.css'>"
                        + "<script src='/located-script.js'></script><p id=ok>SYNTHETIC_OK</p>"
                        + "<script>fetch('/located-data').catch(() => {});</script>"));
        server.createContext("/located-style.css", exchange -> {
            styleSources.incrementAndGet();
            respond(exchange, 304, "/located-style-target", null);
        });
        server.createContext("/located-script.js", exchange -> {
            scriptSources.incrementAndGet();
            respond(exchange, 304, "/located-script-target", null);
        });
        server.createContext("/located-data", exchange -> {
            dataSources.incrementAndGet();
            respond(exchange, 304, "/located-data-target", null);
        });
        server.createContext("/located-style-target", exchange -> {
            styleTargets.incrementAndGet();
            respond(exchange, 200, null, "#ok { color: red; }", "text/css");
        });
        server.createContext("/located-script-target", exchange -> {
            scriptTargets.incrementAndGet();
            respond(exchange, 200, null, "document.title = 'FORBIDDEN';", "application/javascript");
        });
        server.createContext("/located-data-target", exchange -> {
            dataTargets.incrementAndGet();
            respond(exchange, 200, null, "FORBIDDEN", "text/plain");
        });
        server.start();
        try (var fixture = new Fixture(List.of(base(server)))) {
            try (Page page = fixture.page()) {
                page.navigate(base(server) + "/located-not-modified-resources");
                List<String> sources = List.of("/located-style.css", "/located-script.js", "/located-data");
                await(page, () -> fixture.outcomes.keySet().containsAll(sources),
                        "located not-modified responses were not observed");
                await(page, () -> fixture.failedPaths.containsAll(sources),
                        "located not-modified resources were not closed");
                for (String source : sources) {
                    assertEquals(MoocRedirectGuard.Outcome.REDIRECT_BLOCKED,
                            fixture.outcomes.get(source), source);
                }
                assertEquals(1, styleSources.get());
                assertEquals(1, scriptSources.get());
                assertEquals(1, dataSources.get());
                assertEquals(0, styleTargets.get());
                assertEquals(0, scriptTargets.get());
                assertEquals(0, dataTargets.get());
                assertEquals("SYNTHETIC_OK", page.locator("#ok").innerText());
            }
        } finally {
            server.stop(0);
        }
    }
}
