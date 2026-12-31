package org.quietcampus.mooc;

import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.Route;

import java.net.URI;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/**
 * Fetches one already-allowed response without following redirects. A 304
 * without Location is delivered as cache revalidation. Every other 3xx,
 * including 304 with Location, is blocked before a next hop is requested;
 * nothing here allows a target. The login-like and query classifications are
 * diagnostic only.
 */
final class MoocRedirectGuard {
    enum Outcome {
        FOLLOWED, NOT_MODIFIED, REDIRECT_BLOCKED, LOGIN_REDIRECT_BLOCKED,
        QUERY_REDIRECT_BLOCKED, LOGIN_QUERY_REDIRECT_BLOCKED, HTTP_ERROR, FAILED
    }

    private static final Pattern LOGIN_HINT = Pattern.compile(
            "(?:^|[/_.?=&-])(?:login|signin|sign-in|sign_in|passport|auth|authorize|authentication|sso|urs)"
                    + "(?:$|[/_.?=&-])");

    private MoocRedirectGuard() {}

    static Outcome handle(Route route) {
        return handle(route, (key, value) -> {}, () -> true);
    }

    static Outcome handle(Route route, BiConsumer<String, Integer> sink, BooleanSupplier active) {
        if (!active.getAsBoolean()) {
            abort(route);
            return Outcome.FAILED;
        }
        APIResponse response;
        try {
            response = route.fetch(new Route.FetchOptions().setMaxRedirects(0));
        } catch (PlaywrightException failure) {
            abort(route);
            return Outcome.FAILED;
        }
        if (!active.getAsBoolean()) {
            closeAndAbort(response, route);
            return Outcome.FAILED;
        }
        int status = response.status();
        String location = location(response);
        if (status == 304 && location == null) return deliver(route, response, Outcome.NOT_MODIFIED);
        if (status >= 300 && status < 400) {
            Outcome outcome = redirectOutcome(route.request().url(), location);
            closeAndAbort(response, route);
            if (route.request().isNavigationRequest() && status == 302
                    && "https://www.icourse163.org/".equals(route.request().url())) {
                MoocConnector.Signal.HOME_302.emit(sink, 1);
                describeHomeRedirect(location, sink);
            }
            return outcome;
        }
        return deliver(route, response, status >= 400 ? Outcome.HTTP_ERROR : Outcome.FOLLOWED);
    }

    // Only diagnostic hints. An official-looking path never grants permission to follow it.
    static void describeHomeRedirect(String location, BiConsumer<String, Integer> sink) {
        if (location == null || location.isBlank()) return;
        URI target;
        try {
            target = URI.create("https://www.icourse163.org/").resolve(location.strip());
        } catch (IllegalArgumentException invalid) {
            return;
        }
        if (!"https".equalsIgnoreCase(target.getScheme()) || !"www.icourse163.org".equalsIgnoreCase(target.getHost())
                || target.getRawUserInfo() != null || effectivePort(target) != 443) return;
        String path = target.getRawPath();
        if (path.matches("(?i).*(captcha|challenge|verify|securitycheck).*")) {
            MoocConnector.Signal.CHALLENGE_HINT.emit(sink, 1);
        } else if ("/member/login.htm".equals(path)) {
            MoocConnector.Signal.MEMBER_LOGIN_PATH.emit(sink, 1);
        } else if (LOGIN_HINT.matcher(path.toLowerCase(Locale.ROOT)).find()) {
            MoocConnector.Signal.OTHER_AUTH_PATH.emit(sink, 1);
        }
    }

    private static Outcome deliver(Route route, APIResponse response, Outcome outcome) {
        try {
            route.fulfill(new Route.FulfillOptions().setResponse(response));
            return outcome;
        } catch (PlaywrightException failure) {
            closeAndAbort(response, route);
            return Outcome.FAILED;
        }
    }

    private static void closeAndAbort(APIResponse response, Route route) {
        try {
            response.dispose();
        } catch (RuntimeException ignored) {
            // Aborting the route still closes the blocked response path.
        } finally {
            abort(route);
        }
    }

    private static void abort(Route route) {
        try {
            route.abort();
        } catch (RuntimeException ignored) {
            // The route may already be finished; the original refusal stands.
        }
    }

    static Outcome redirectOutcome(String base, String location) {
        boolean login = loginLike(base, location);
        boolean query = nonSingleUserQuery(base, location);
        if (login && query) return Outcome.LOGIN_QUERY_REDIRECT_BLOCKED;
        if (login) return Outcome.LOGIN_REDIRECT_BLOCKED;
        if (query) return Outcome.QUERY_REDIRECT_BLOCKED;
        return Outcome.REDIRECT_BLOCKED;
    }

    static String location(APIResponse response) {
        for (var entry : response.headers().entrySet()) {
            if (entry.getKey().equalsIgnoreCase("location")) return entry.getValue();
        }
        return null;
    }

    static boolean loginLike(String base, String location) {
        if (location == null || location.isBlank()) return false;
        try {
            URI target = URI.create(base).resolve(location.strip());
            String surface = (target.getRawPath() + "?"
                    + Objects.toString(target.getRawQuery(), "")).toLowerCase(Locale.ROOT);
            return LOGIN_HINT.matcher(surface).find();
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static boolean nonSingleUserQuery(String base, String location) {
        if (location == null || location.isBlank()) return false;
        try {
            URI source = URI.create(base);
            URI target = source.resolve(location.strip());
            if (!Objects.equals(lower(source.getScheme()), lower(target.getScheme()))
                    || !Objects.equals(lower(source.getHost()), lower(target.getHost()))
                    || effectivePort(source) != effectivePort(target)) return false;
            String query = target.getRawQuery();
            return query != null && !query.matches("userId=[0-9]+");
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static String lower(String value) {
        return value == null ? null : value.toLowerCase(Locale.ROOT);
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() != -1) return uri.getPort();
        if ("http".equalsIgnoreCase(uri.getScheme())) return 80;
        if ("https".equalsIgnoreCase(uri.getScheme())) return 443;
        return -1;
    }
}
