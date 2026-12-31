package org.quietcampus.mooc;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.microsoft.playwright.*;
import com.microsoft.playwright.options.AriaRole;
import org.quietcampus.api.InputFailure;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Consumer;

import static org.quietcampus.mooc.MoocConnector.require;

/** One directory load. No request generation, headers, login observation or cross-page cache. */
final class MoocEnrollment implements AutoCloseable {
    private static final String SITE = "https://www.icourse163.org/";
    private static final String DIRECTORY = SITE + "web/j/learnerCourseRpcBean.getMyLearnedCoursePanelList.rpc";
    private final BrowserContext context;
    private final Consumer<Response> listener = this::observe;
    private final List<Response> pending = new ArrayList<>();

    record Offering(String slug, String termId, LocalDate start, LocalDate end) {
        String range() { return start + " 至 " + end; }

        // An identical date interval can be offered again under another course or term.
        String group() {
            return range() + " · 开课 " + MoocSnapshot.hash("mooc-enrollment", slug, termId).substring(0, 20);
        }

        boolean content(String url) {
            return url.equals(SITE + "mooc/learn/" + slug + "/content?tid=" + termId);
        }

        String assessmentUrl() { return SITE + "mooc/learn/" + slug + "/assessments?tid=" + termId; }

        boolean assessment(String url) { return assessmentUrl().equals(url); }

        @Override public String toString() { return "Offering[redacted]"; }
    }

    private MoocEnrollment(BrowserContext context) {
        this.context = context;
        context.onResponse(listener);
    }

    // Install only after reaching the signed-in homepage, before opening the directory.
    static MoocEnrollment afterHome(BrowserContext context) throws InputFailure {
        var pages = context.pages().stream().filter(page -> page.url().equals(SITE)
                || page.url().equals(SITE + "index.htm")).toList();
        require(pages.size() == 1);
        var page = pages.getFirst();
        require(page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("我的课程")
                .setExact(true)).count() == 1);
        return new MoocEnrollment(context);
    }

    static MoocEnrollment listen(BrowserContext context) { return new MoocEnrollment(context); }

    private void observe(Response response) {
        String url = response.url();
        if (!url.equals(DIRECTORY) && !url.startsWith(DIRECTORY + "?")) return;
        var request = response.request();
        if (request.method().equals("POST") && Set.of("xhr", "fetch").contains(request.resourceType())
                && pending.size() < 2) pending.add(response);
    }

    // Resolve only after checking the owner, public tab, scope and unique visible card.
    Optional<Offering> resolve(Page center, Locator link, String title, Optional<LocalDate> displayedEnd,
                               Clock clock, Map<String, Integer> counts) throws InputFailure {
        context.offResponse(listener);
        counts.put("PANEL_RESPONSES", pending.size());
        if (pending.isEmpty()) return Optional.empty();
        require(pending.size() == 1);
        Response response = pending.getFirst();
        require(response.frame() == center.mainFrame() && response.status() == 200
                && response.request().redirectedFrom() == null && !response.fromServiceWorker());
        counts.put("PANEL_SOURCE", 1);
        String slug = slug(link);
        counts.put("CARD_COURSE", slug.isEmpty() ? 0 : 1);
        if (slug.isEmpty() || displayedEnd.isEmpty()) return Optional.empty();
        try {
            return select(JsonParser.parseString(response.text()).getAsJsonObject(), slug, title,
                    displayedEnd.get(), clock, counts);
        } catch (RuntimeException invalid) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
    }

    // The panel's own information link identifies the course, never the offering.
    // Never click this menu or inspect any progress, score or deletion control.
    static String slug(Locator link) throws InputFailure {
        String value = (String) link.evaluate("""
                a => {
                    if (!a.matches('.course-card-wrapper > .box > a.j-course-card-box')) return '';
                    const info = [...a.parentElement.parentElement.querySelectorAll(':scope > .menu a[href]')]
                        .filter(e => e.textContent.trim() === '查看课程介绍');
                    if (!info.length) return '';
                    if (info.length !== 1) return '!';
                    const url = new URL(info[0].href);
                    const match = /^\\/course\\/([a-zA-Z0-9_-]+-[1-9][0-9]{0,23})$/.exec(url.pathname);
                    return match && url.href === 'https://www.icourse163.org' + url.pathname ? match[1] : '!';
                }
                """);
        require(!value.equals("!") && value.length() <= 128);
        return value;
    }

    static Optional<Offering> select(JsonObject envelope, String slug, String title, LocalDate end,
                                     Clock clock, Map<String, Integer> counts) throws InputFailure {
        if (envelope.has("code")) require(Set.of("0", "200").contains(field(envelope, "code")));
        if (envelope.has("success")) require("true".equals(field(envelope, "success")));
        JsonElement records = envelope.has("result") ? envelope.get("result") : envelope;
        if (records.isJsonObject()) {
            JsonObject page = records.getAsJsonObject();
            records = page.has("list") ? page.get("list") : page.get("result");
        }
        if (records == null || !records.isJsonArray()) return Optional.empty();
        counts.put("PANEL_LIST", 1);
        JsonObject selected = null;
        for (JsonElement row : records.getAsJsonArray()) {
            if (!row.isJsonObject()) continue;
            var course = row.getAsJsonObject();
            if (!title.equals(field(course, "name"))) continue;
            require(selected == null);
            selected = course;
        }
        counts.put("RECORD_TARGET", selected == null ? 0 : 1);
        if (selected == null) return Optional.empty();
        String courseId = field(selected, "id");
        if (!selected.has("schoolPanel") || !selected.has("termPanel")) return Optional.empty();
        var school = selected.getAsJsonObject("schoolPanel");
        var panel = selected.getAsJsonObject("termPanel");
        require(courseId.matches("[1-9][0-9]{0,23}") && slug.equals(field(school, "shortName") + "-" + courseId));
        counts.put("RECORD_COURSE", 1);
        require("0".equals(field(selected, "mode")) && (!panel.has("mode") || "0".equals(field(panel, "mode")))
                && (!panel.has("courseId") || courseId.equals(field(panel, "courseId"))));
        counts.put("PUBLIC_MODE", 1);
        String termId = field(panel, "id");
        require(termId.matches("[1-9][0-9]{0,23}"));
        counts.put("RECORD_TERM", 1);
        Instant start = time(panel, "startTime");
        Instant finish = time(panel, "endTime");
        var now = clock.instant();
        require(!now.isBefore(start) && now.isBefore(finish));
        var first = LocalDate.ofInstant(start, clock.getZone());
        require(first.isBefore(end) && end.equals(LocalDate.ofInstant(finish, clock.getZone())));
        counts.put("RECORD_DATES", 1);
        return Optional.of(new Offering(slug, termId, first, end));
    }

    private static String field(JsonObject data, String name) {
        var value = data.get(name);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    private static Instant time(JsonObject data, String name) throws InputFailure {
        String value = field(data, name);
        require(value.matches("[1-9][0-9]{12}"));
        return Instant.ofEpochMilli(Long.parseLong(value));
    }

    @Override public void close() {
        context.offResponse(listener);
        pending.clear();
    }
}
