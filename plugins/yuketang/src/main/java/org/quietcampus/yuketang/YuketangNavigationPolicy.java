package org.quietcampus.yuketang;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Read-only navigation and request policy for the official web entry. The selectors and
 * visible labels used by the live adapter remain unverified until a separate read-only run.
 */
final class YuketangNavigationPolicy {
    static final String OFFICIAL_ORIGIN = "https://www.yuketang.cn";
    static final String OFFICIAL_WEB = OFFICIAL_ORIGIN + "/web";
    static final String STUDENT_WEB = OFFICIAL_ORIGIN + "/v2/web";
    static final String STUDENT_WEB_INDEX = OFFICIAL_ORIGIN + "/v2/web/index";
    static final String USER_META = OFFICIAL_ORIGIN + "/v/course_meta/user_info";
    static final String BINDING_PROBE = OFFICIAL_ORIGIN + "/api/web/checkin/pro_bind?user_id=";
    static final String USER_INFO = OFFICIAL_ORIGIN + "/v2/api/web/userinfo";
    static final String STUDENT_COURSE_LIST =
            OFFICIAL_ORIGIN + "/v2/api/web/courses/list?identity=2";
    private static final String WEB_STATIC_BASE =
            "https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/";
    private static final Set<String> WEB_ENTRY_SCRIPTS = Set.of(
            WEB_STATIC_BASE + "js/manifest.535be0da.js",
            WEB_STATIC_BASE + "js/vendors.22e487ed.js",
            WEB_STATIC_BASE + "js/pc.6007c53f.js",
            WEB_STATIC_BASE + "js/lang-zh_CN-js.dd90445e.js");
    private static final Set<String> STUDENT_LOG_SCRIPTS = Set.of(
            WEB_STATIC_BASE + "js/923.b8caa175.js",
            WEB_STATIC_BASE + "js/79381.620422ee.js",
            WEB_STATIC_BASE + "js/81350.6a16ebe1.js",
            WEB_STATIC_BASE + "js/26656.56c40bf5.js",
            WEB_STATIC_BASE + "js/67970.31cd6815.js",
            WEB_STATIC_BASE + "js/9220.a82273cb.js",
            WEB_STATIC_BASE + "js/95534.e8ab32e3.js",
            WEB_STATIC_BASE + "js/48456.d40db138.js",
            WEB_STATIC_BASE + "js/73419.f20c49be.js",
            WEB_STATIC_BASE + "js/14124.a5c2f649.js",
            WEB_STATIC_BASE + "js/72237.902fc712.js",
            WEB_STATIC_BASE + "js/44304.ecc28952.js");
    private static final Set<String> STUDENT_LOG_STYLES = Set.of(
            WEB_STATIC_BASE + "css/44304.e2cbc65a.css");
    private static final Set<String> STUDENT_HOME_STYLES = Set.of(
            WEB_STATIC_BASE + "css/pc.a6f15c93.css",
            WEB_STATIC_BASE + "css/vendors.263866e2.css");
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

    /**
     * Exact read-only requests observed from the public student entry. Each rule is bound
     * to one URL, GET, one resource type and a direct (non-redirect) request. Other
     * requests, including every other checkin path, remain under the existing denial.
     */
    static boolean exactReadOnlyRequest(String url, String method, String type, boolean navigation,
                                        boolean redirected) {
        if (url == null || method == null || redirected || !"GET".equalsIgnoreCase(method)) {
            return false;
        }
        if (BINDING_PROBE.equals(url)) {
            return !navigation && "xhr".equals(type);
        }
        if (STUDENT_WEB.equals(url)) {
            return navigation && "document".equals(type);
        }
        return WEB_ENTRY_SCRIPTS.contains(url) && !navigation && "script".equals(type);
    }

    /** Exact post-binding student-log resources; enabled by the guard only after verification. */
    static boolean logResource(String url, String method, String type, boolean navigation,
                               boolean redirected) {
        if (url == null || method == null || redirected || navigation
                || !"GET".equalsIgnoreCase(method)) {
            return false;
        }
        if (STUDENT_LOG_SCRIPTS.contains(url)) {
            return "script".equals(type);
        }
        return STUDENT_LOG_STYLES.contains(url) && "stylesheet".equals(type);
    }

    /** Two exact styles loaded by the student home before the log page is opened. */
    static boolean homeStyle(String url, String method, String type, boolean navigation,
                             boolean redirected) {
        return url != null && method != null && !redirected && !navigation
                && "GET".equalsIgnoreCase(method) && STUDENT_HOME_STYLES.contains(url)
                && "stylesheet".equals(type);
    }

    static boolean logClassroomSummary(String url, String classroomId) {
        if (url == null || classroomId == null || classroomId.isBlank()) {
            return false;
        }
        URI uri = parse(url);
        if (uri == null || !officialHost(uri) || uri.getRawQuery() == null
                || uri.getRawFragment() != null) {
            return false;
        }
        String path = uri.getPath();
        return path != null && path.equals("/v2/api/web/classrooms/" + classroomId)
                && "role=5".equals(uri.getRawQuery())
                && !dangerousRoute(uri) && !deniedPath(path);
    }

    static boolean logLearnRequest(String url, String classroomId) {
        return logLearnQuery(url, classroomId) != null;
    }

    static Map<String, String> logLearnQuery(String url, String classroomId) {
        if (url == null || classroomId == null || classroomId.isBlank()) {
            return null;
        }
        URI uri = parse(url);
        if (uri == null || !officialHost(uri) || uri.getRawQuery() == null
                || uri.getRawFragment() != null) {
            return null;
        }
        String path = uri.getPath();
        if (path == null || !path.equals("/v2/api/web/logs/learn/" + classroomId)
                || dangerousRoute(uri) || deniedPath(path)) {
            return null;
        }
        Map<String, String> params = query(uri.getRawQuery());
        if (params == null || params.size() != 4) {
            return null;
        }
        String actype = params.get("actype");
        String page = params.get("page");
        if (!("-1".equals(actype) || "14".equals(actype))
                || page == null || !page.matches("[0-9]{1,4}")
                || !"20".equals(params.get("offset")) || !"-1".equals(params.get("sort"))) {
            return null;
        }
        return java.util.Collections.unmodifiableMap(params);
    }

    static int logLearnActype(String url, String classroomId) {
        Map<String, String> params = logLearnQuery(url, classroomId);
        return params == null ? Integer.MIN_VALUE : Integer.parseInt(params.get("actype"));
    }

    static int logLearnPage(String url, String classroomId) {
        Map<String, String> params = logLearnQuery(url, classroomId);
        return params == null ? -1 : Integer.parseInt(params.get("page"));
    }

    static boolean logPageLocation(String url, YuketangOfficialDirectory.Course target) {
        if (url == null || target == null || target.classroomId().isBlank()) {
            return false;
        }
        URI uri = parse(url);
        if (uri == null || !officialHost(uri) || uri.getRawQuery() == null
                || uri.getRawFragment() != null) {
            return false;
        }
        if (uri.getRawQuery().contains("%") || uri.getRawQuery().contains("://")) {
            return false;
        }
        String path = uri.getPath();
        if (path == null || !path.equals("/v2/web/studentLog/" + target.classroomId())
                || deniedPath(path)) {
            return false;
        }
        Map<String, String> params = queryAllowEmpty(uri.getRawQuery());
        if (params == null) {
            return false;
        }
        for (String key : params.keySet()) {
            if (!Set.of("university_id", "platform_id", "classroom_id", "content_url", "agent_id")
                    .contains(key)) {
                return false;
            }
        }
        if (!target.universityId().equals(params.get("university_id"))
                || !target.platformId().equals(params.get("platform_id"))
                || !target.classroomId().equals(params.get("classroom_id"))
                || !"".equals(params.get("content_url"))) {
            return false;
        }
        String agent = params.get("agent_id");
        return agent == null
                || (!target.agentId().isBlank() && target.agentId().equals(agent));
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
        if (studentPageLocation(url)) {
            return true;
        }
        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
        return !deniedPath(path) && (path.equals("/web") || path.startsWith("/web/")
                || path.equals("/login") || path.startsWith("/web/login"));
    }

    /**
     * SPA page location only. The public student page jumps to /v2/web/index without a
     * request; this is never used to allow a navigation request or a subframe.
     */
    static boolean studentPageLocation(String url) {
        if (url == null) {
            return false;
        }
        URI uri = parse(url);
        if (uri == null || !"https".equalsIgnoreCase(uri.getScheme())
                || !"www.yuketang.cn".equalsIgnoreCase(uri.getHost()) || uri.getUserInfo() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)) {
            return false;
        }
        String path = uri.getPath() == null ? "" : uri.getPath();
        boolean student = path.equals("/v2/web") || path.equals("/v2/web/index");
        return student
                && uri.getRawQuery() == null && uri.getRawFragment() == null
                && !dangerousRoute(uri) && !deniedPath(path);
    }

    private static boolean officialHost(URI uri) {
        return "https".equalsIgnoreCase(uri.getScheme())
                && "www.yuketang.cn".equalsIgnoreCase(uri.getHost())
                && uri.getUserInfo() == null
                && (uri.getPort() == -1 || uri.getPort() == 443);
    }

    private static Map<String, String> query(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return null;
        }
        Map<String, String> result = new java.util.LinkedHashMap<>();
        for (String pair : rawQuery.split("&", -1)) {
            int separator = pair.indexOf('=');
            if (separator <= 0 || separator == pair.length() - 1) {
                return null;
            }
            String key = pair.substring(0, separator);
            if (result.putIfAbsent(key, pair.substring(separator + 1)) != null) {
                return null;
            }
        }
        return result;
    }

    private static Map<String, String> queryAllowEmpty(String rawQuery) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return null;
        }
        Map<String, String> result = new java.util.LinkedHashMap<>();
        for (String pair : rawQuery.split("&", -1)) {
            int separator = pair.indexOf('=');
            if (separator <= 0) {
                return null;
            }
            String key = pair.substring(0, separator);
            if (result.putIfAbsent(key, pair.substring(separator + 1)) != null) {
                return null;
            }
        }
        return result;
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
