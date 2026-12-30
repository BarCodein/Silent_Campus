package org.quietcampus.teaching;

import java.net.URI;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** 页面和资源分开校验。没有显式许可的跨站静态域不能加载，不能借静态白名单导航。 */
final class TeachingRoutes {
    private static final Pattern ACTION = Pattern.compile(
            "lesson|(?:^|[/#?&=])enter|signin|check.?in|attendance|submit|chat|message|answer|exam|join|live"
                    + "|logout|register|delete|publish|upload|enroll|startquiz|starttest|handin|redirect|callback"
                    + "|begin(?:quiz|test|homework)|open(?:quiz|test|room)|question|attempt|classroom|punch.?in|clock.?in"
                    + "|(?:^|[/#?&=])(?:save|update|write|create|remove|send|commit|mark|start|finish|post|attend|launch|play)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern STATIC_PATH = Pattern.compile(
            "/[a-zA-Z0-9_@./~-]+\\.(?:js|mjs|css|woff2?|ttf|png|jpg|jpeg|webp|gif|ico|svg)", Pattern.CASE_INSENSITIVE);
    private static final Pattern STATIC_QUERY = Pattern.compile("(?:[a-zA-Z0-9._-]{1,80}|(?:v|ver|version|hash|t)=[a-zA-Z0-9._-]{1,80})");
    private static final Pattern NUMBER_PARAM = Pattern.compile("(?:userId|tid|cid|courseId|classId)=[0-9]{1,24}");
    private static final Pattern MOOC = Pattern.compile("/(?:home[.]htm|(?:learn|course|spoc/learn)/[a-zA-Z0-9_-]{1,128}/?)?");
    private static final Pattern MOOC_HASH = Pattern.compile("(?:/learn/(?:quizlist|announce)|/home/(?:course|study|spoc))?/?");
    private static final String LOG = "(?:log|study-log|studentLog)(?:/[0-9]{1,24})?";
    private static final Pattern RAIN = Pattern.compile("/(?:v2/)?web(?:/" + LOG + ")?/?");
    private static final Pattern RAIN_HASH = Pattern.compile("(?:/" + LOG + ")?/?");
    private static final Pattern STATIC_HOST = Pattern.compile(
            "(?:[a-z0-9][a-z0-9-]{0,61}[a-z0-9]?\\.)+(?:icourse163\\.org|127\\.net|126\\.net|yuketang\\.cn|xuetangx\\.com)");

    private TeachingRoutes() {}

    static Set<String> staticHosts(Set<String> hosts) {
        var copy = Set.copyOf(hosts);
        for (String host : copy) {
            TeachingInput.require(host.length() <= 253 && STATIC_HOST.matcher(host).matches());
        }
        return copy;
    }

    static boolean allowed(String url, boolean mooc, boolean navigation, Set<String> hosts) {
        try {
            URI uri = URI.create(url);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null
                    || !uri.getHost().equals(uri.getRawAuthority())) return false;
            String path = uri.getRawPath();
            if (url.length() > 2048 || path.contains("%") || path.contains("..")
                    || path.contains("//") || path.contains(";")) return false;
            String host = uri.getHost();
            boolean firstParty = (mooc ? "www.icourse163.org" : "www.yuketang.cn").equals(host);
            var query = uri.getRawQuery();
            if (!navigation && STATIC_PATH.matcher(path).matches()) {
                if (!firstParty && !hosts.contains(host)) return false;
                if (!firstParty && (mooc ? host.endsWith(".yuketang.cn") || host.endsWith(".xuetangx.com")
                        : !host.endsWith(".yuketang.cn") && !host.endsWith(".xuetangx.com"))) return false;
                return uri.getRawFragment() == null && !ACTION.matcher(path).find()
                        && (query == null || STATIC_QUERY.matcher(query).matches());
            }
            if (!firstParty || url.contains("%") || ACTION.matcher(url).find()) return false;
            if (!navigation) {
                // 同站只读数据请求，拒绝无关路径、脚本式参数和嵌套网址。
                return path.matches("/(?:api|web|v2|dwr|webapi|course|learn)/[a-zA-Z0-9_./-]+")
                        && uri.getFragment() == null && (query == null || query.matches("[a-zA-Z0-9_=&.-]{1,512}"));
            }
            if (query != null && !parameters(query)) return false;
            String hash = uri.getRawFragment() == null ? "" : uri.getRawFragment();
            return mooc ? MOOC.matcher(path).matches() && MOOC_HASH.matcher(hash).matches()
                    : RAIN.matcher(path).matches() && RAIN_HASH.matcher(hash).matches();
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static boolean parameters(String query) {
        var fields = query.split("&", -1);
        if (fields.length > 3) return false;
        var names = new HashSet<String>();
        for (var field : fields) {
            if (!NUMBER_PARAM.matcher(field).matches() || !names.add(field.substring(0, field.indexOf('=')))) return false;
        }
        return true;
    }
}
