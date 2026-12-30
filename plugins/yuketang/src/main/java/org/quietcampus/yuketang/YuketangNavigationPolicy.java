package org.quietcampus.yuketang;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * Read-only navigation and request policy for the official web entry. The selectors and
 * visible labels used by the live adapter remain unverified until a separate read-only run.
 */
final class YuketangNavigationPolicy {
    static final String OFFICIAL_ORIGIN = "https://www.yuketang.cn";
    static final String OFFICIAL_WEB = OFFICIAL_ORIGIN + "/web";
    private static final Set<String> ALLOWED_METHODS = Set.of("GET", "HEAD", "OPTIONS");
    private static final Set<String> DENIED_SEGMENTS = Set.of("lesson", "quiz", "exam", "homework",
            "assignment", "checkin", "live", "classroom", "enter", "join", "start", "sign", "signin",
            "submit", "save", "delete", "attendance", "heartbeat", "answer", "logout", "vote");
    private static final Set<String> ALLOWED_CONTROLS = Set.of("我听的课", "课堂", "学习日志");

    private YuketangNavigationPolicy() {
    }

    static boolean entryBundle(String url, String method, String type, boolean document) {
        return !document && "GET".equals(method) && "script".equals(type) && url != null
                && url.matches("https://fe-static-yuketang\\.yuketang\\.cn/fe/static/vue/[0-9]+\\.[0-9]+\\.[0-9]+/login\\.js");
    }

    static boolean allowedRequest(String url, String method, boolean navigation) {
        if (url == null || method == null || !ALLOWED_METHODS.contains(method.toUpperCase(Locale.ROOT))) {
            return false;
        }
        URI uri = parse(url);
        if (uri == null) {
            return false;
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!navigation && (scheme.equals("data") || scheme.equals("blob")
                || (scheme.equals("about") && "blank".equalsIgnoreCase(uri.getSchemeSpecificPart())))) {
            return true;
        }
        if (!"https".equals(scheme) || !"www.yuketang.cn".equalsIgnoreCase(uri.getHost())
                || (uri.getPort() != -1 && uri.getPort() != 443) || uri.getUserInfo() != null) {
            return false;
        }
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
        if (deniedPath(path) || dangerousRoute(uri)) {
            return false;
        }
        return !navigation || path.equals("/web") || path.startsWith("/web/")
                || path.equals("/login") || path.startsWith("/web/login");
    }

    static boolean allowedPageUrl(String url) {
        URI uri = parse(url);
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme())
                || !"www.yuketang.cn".equalsIgnoreCase(uri.getHost()) || uri.getUserInfo() != null
                || (uri.getPort() != -1 && uri.getPort() != 443) || dangerousRoute(uri)) {
            return false;
        }
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
        return !deniedPath(path) && (path.equals("/web") || path.startsWith("/web/")
                || path.equals("/login") || path.startsWith("/web/login"));
    }

    static boolean allowedMethod(String method) {
        return method != null && ALLOWED_METHODS.contains(method.toUpperCase(Locale.ROOT));
    }

    static boolean allowedClick(String visibleLabel, String verifiedCourse) {
        if (visibleLabel == null || visibleLabel.isBlank()) {
            return false;
        }
        return ALLOWED_CONTROLS.contains(visibleLabel)
                || (verifiedCourse != null && !verifiedCourse.isBlank() && visibleLabel.equals(verifiedCourse));
    }

    private static boolean dangerousRoute(URI uri) {
        String target = (java.util.Objects.toString(uri.getQuery(), "") + "/"
                + java.util.Objects.toString(uri.getFragment(), "")).toLowerCase(Locale.ROOT);
        return target.contains("%") || target.contains("://") || deniedPath(target);
    }

    private static boolean deniedPath(String path) {
        if (path.contains("..") || path.contains("%") || path.contains("\\")) return true;
        for (String segment : path.split("[^a-z0-9]+")) {
            if (DENIED_SEGMENTS.contains(segment)) {
                return true;
            }
        }
        return false;
    }

    private static URI parse(String url) {
        try {
            return URI.create(url);
        } catch (IllegalArgumentException failure) {
            return null;
        }
    }
}
