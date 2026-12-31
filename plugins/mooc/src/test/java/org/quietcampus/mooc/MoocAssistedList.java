package org.quietcampus.mooc;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.AriaRole;
import org.quietcampus.api.CourseConnector.Selection;
import org.quietcampus.api.InputFailure;

import java.net.URI;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

import static org.quietcampus.mooc.MoocAssistedCheck.*;
import static org.quietcampus.mooc.MoocConnector.require;

/** Single handoff. The owner alone navigates. Only counts leave this object. */
final class MoocAssistedList {
    private static final Pattern TERM = Pattern.compile("(?:^|&)(?:tid|termId)=([1-9][0-9]{0,23})(?:&|$)");
    private final Map<Check, Integer> directory = new EnumMap<>(Check.class);
    private final Map<String, Integer> counts = new LinkedHashMap<>();
    private String stage = "CENTER";

    private MoocAssistedList() {}

    // Call only on an explicit "I have arrived". No login DOM or navigation is observed.
    // A premature confirmation leaves the same window under the owner's control.
    static boolean arrived(BrowserContext context) {
        try {
            context.waitForCondition(() -> context.pages().stream().anyMatch(MoocAssistedCheck::isCenter),
                    new BrowserContext.WaitForConditionOptions().setTimeout(1200));
            return true;
        } catch (TimeoutError missing) {
            return false;
        }
    }

    static String inspect(BrowserContext owned, Selection query, BooleanSupplier confirm) {
        return inspect(owned, query, null, confirm);
    }

    static String inspect(BrowserContext owned, Selection query, MoocEnrollment enrollment, BooleanSupplier confirm) {
        var test = new MoocAssistedList();
        try (owned) {
            test.run(owned, query, enrollment, confirm);
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            test.stage = "CANCELLED";
        } catch (InputFailure | RuntimeException failure) {
            test.stage = "STOP_" + test.stage;
        }
        return "MODE=ASSISTED STAGE=" + test.stage + " DIRECTORY=" + test.directory + " LIST=" + test.counts;
    }

    private static void check() throws InterruptedException {
        if (Thread.interrupted()) throw new InterruptedException();
    }

    private void run(BrowserContext context, Selection query, MoocEnrollment enrollment, BooleanSupplier confirm)
            throws InputFailure, InterruptedException {
        check();
        context.setDefaultTimeout(Math.min(query.timeout().toMillis(), 4000));
        require(arrived(context));
        counts.put("CENTERS", (int) context.pages().stream().filter(MoocAssistedCheck::isCenter).count());
        Page center = center(context);
        stage = "DIRECTORY";
        var selected = directory(center, query, query.expectedAccount(), directory);
        var before = Set.copyOf(context.pages());
        var card = selected.card();
        String knownTerm = card.link().isEmpty() ? "" : term(card.link());
        var title = MoocBrowser.links(center, query.courseHint());
        String attribute = (String) title.evaluate("""
                e => {
                    const ids = ['data-tid','data-term-id'].map(a => e.getAttribute(a)).filter(x => x !== null);
                    return ids.length === 0 ? '' : ids.every(x => /^[1-9][0-9]{0,23}$/.test(x) && x === ids[0])
                        ? ids[0] : 'CONFLICT';
                }
                """);
        require(!attribute.equals("CONFLICT") && (attribute.isBlank() || knownTerm.isBlank() || attribute.equals(knownTerm)));
        if (knownTerm.isEmpty()) knownTerm = attribute;
        counts.put("CARD_TERM_ID", knownTerm.isEmpty() ? 0 : 1);
        Optional<MoocEnrollment.Offering> offering = Optional.empty();
        if (enrollment != null) {
            stage = "ENROLLMENT";
            try (enrollment) {
                offering = enrollment.resolve(center, title, card.name(), card.displayedEnd(), query.clock(), counts);
            } catch (InputFailure | RuntimeException missing) {
                // An unverified enrollment cannot be used as a match. An independent
                // owner-confirmed list comparison is still possible within this window.
                counts.put("RECORD_REJECTED", 1);
            }
            counts.put("OFFERING", offering.isPresent() ? 1 : 0);
            if (offering.isPresent()) {
                var value = offering.get();
                require(knownTerm.isEmpty() || knownTerm.equals(value.termId()));
                knownTerm = value.termId();
            }
        }
        check();
        if (!confirm.getAsBoolean()) {
            stage = "CANCELLED";
            return;
        }
        stage = "ISOLATE";
        context.setOffline(true);
        context.route("**/*", Route::abort);
        context.routeWebSocket("**/*", socket -> socket.close());
        check();
        stage = "WINDOW";
        var added = context.pages().stream().filter(p -> !before.contains(p)).toList();
        counts.put("NEW_PAGES", added.size());
        require(added.size() == 1 && center(context) == center);
        Page page = added.getFirst();
        require(page.opener() == null || page.opener() == center);
        page.route("**/*", Route::abort);
        center.route("**/*", Route::abort);
        String address = page.url();
        observedDocument(address, knownTerm, card.link());
        if (offering.isPresent()) {
            stage = "ENROLLMENT_LIST";
            var value = offering.get();
            require(value.assessment(address) && value.slug().equals(MoocEnrollment.slug(title)));
            counts.put("OFFERING_MATCH", 1);
        }
        stage = "OFFLINE";
        require(Boolean.FALSE.equals(page.evaluate("navigator.onLine")));
        stage = "CENTER_AGAIN";
        require(selected.equals(directory(center, query, Optional.of(selected.owner()), new EnumMap<>(Check.class))));
        counts.put("CENTER_STABLE", 1);
        counts.put("OPENER", page.opener() == center ? 1 : 0);
        try (var first = rows(page, address, selected, query)) {
            check();
            try (var second = rows(page, address, selected, query)) {
                stage = "COMPARE";
                var matches = first.compare(second);
                counts.put("HEAD_MATCH", matches.first() ? 1 : 0);
                counts.put("TAIL_MATCH", matches.last() ? 1 : 0);
                counts.put("REREAD", matches.all() ? 1 : 0);
                require(matches.all());
            }
        }
        check();
        stage = "STABLE";
    }

    private static String term(String address) {
        var matcher = TERM.matcher(Objects.toString(URI.create(address).getRawQuery(), ""));
        return matcher.find() ? matcher.group(1) : "";
    }

    // This is an observation of the owner's already open offline tab. Never construct
    // a navigation target, request, session binding or term label from this evidence.
    private void observedDocument(String address, String known, String link) throws InputFailure {
        stage = "ADDRESS_ORIGIN";
        URI uri = URI.create(address);
        require("https".equals(uri.getScheme()) && "www.icourse163.org".equals(uri.getRawAuthority()));
        counts.put("OFFICIAL", 1);
        stage = "ADDRESS_SCOPE";
        String path = uri.getRawPath();
        String fragment = Objects.toString(uri.getFragment(), "");
        String view = fragment.split("[?]", 2)[0].toLowerCase(Locale.ROOT);
        String query = Objects.toString(uri.getQuery(), "");
        require(!path.contains("%") && !path.contains("..") && !view.contains("..")
                && !(path + "#" + fragment + "&" + query).toLowerCase(Locale.ROOT).contains("spoc"));
        boolean assessments = path.matches("/mooc/learn/[A-Za-z0-9_-]{1,128}/assessments/?");
        require(assessments || path.matches("/(?:learn|course)/[A-Za-z0-9_-]{1,128}/?"));
        counts.put("ASSESSMENTS", assessments ? 1 : 0);
        stage = "ADDRESS_TASK";
        if (assessments) require(fragment.isEmpty());
        require(!view.matches(".*(?:^|/)(?:quiz|hw|homework|exam[^/]*|paper|question|answer|review|test)(?:/.*)?"));
        require(!Pattern.compile("(?i)(?:^|[?&])(?:eid|testId|quizId|homeworkId|questionId|examId|paperId|classId|sourceTermId)=")
                .matcher(query + "&" + fragment).find());
        boolean listView = view.matches("/learn/quizlist/?");
        require(listView || !Pattern.compile("(?i)[?&](?:id|tid|termId)=").matcher(fragment).find());
        counts.put("LIST_FRAGMENT", listView ? 1 : 0);
        stage = "ADDRESS_TERM";
        var ids = new HashMap<String, String>();
        for (String pair : query.split("&", -1)) {
            String name = pair.split("=", 2)[0];
            if (!Set.of("tid", "termId", "courseId", "cid").contains(name)) continue;
            require(pair.matches("[a-zA-Z]+=[1-9][0-9]{0,23}") && ids.put(name, pair.substring(name.length() + 1)) == null);
        }
        String observed = ids.getOrDefault("tid", ids.getOrDefault("termId", ""));
        require(observed.equals(ids.getOrDefault("termId", observed)));
        var fragmentTerm = Pattern.compile("[?&](?:tid|termId)=([^&]*)").matcher(fragment);
        while (fragmentTerm.find()) {
            require(fragmentTerm.group(1).matches("[1-9][0-9]{0,23}"));
            require(observed.isEmpty() || observed.equals(fragmentTerm.group(1)));
            require(known.isEmpty() || known.equals(fragmentTerm.group(1)));
        }
        counts.put("LIST_TERM_ID", observed.isEmpty() ? 0 : 1);
        if (!known.isEmpty() && !observed.isEmpty()) {
            require(known.equals(observed));
            counts.put("TERM_ID_MATCH", 1);
        }
        stage = "ADDRESS_COURSE";
        if (!link.isEmpty()) {
            MoocBrowser.courseKey(link);
            var original = URI.create(link);
            String slug = path.split("/")[assessments ? 3 : 2];
            require(slug.equals(original.getRawPath().split("/")[2]));
            for (String pair : Objects.toString(original.getRawQuery(), "").split("&")) {
                String[] parts = pair.split("=", 2);
                if (parts.length == 2 && ids.containsKey(parts[0])) require(ids.get(parts[0]).equals(parts[1]));
            }
        }
    }

    private MoocAssessmentRows rows(Page page, String address, Evidence selected, Selection query)
            throws InputFailure, InterruptedException {
        stage = "OWNER";
        require(page.url().equals(address) && Boolean.FALSE.equals(page.evaluate("navigator.onLine")));
        // Compare the authenticated list owner to the already verified center. No account data is reported.
        int marker = ((Number) page.evaluate("""
                async tag => {
                    if (window.webUser == null) return 0;
                    const id = window.webUser?.id;
                    if (!(typeof id === 'string' || Number.isSafeInteger(id)) || !/^[1-9][0-9]{0,23}$/.test(String(id)))
                        return -1;
                    const bytes = new TextEncoder().encode('mooc-account:' + id);
                    const data = new Uint8Array(await crypto.subtle.digest('SHA-256', bytes));
                    return window.webUser?.id === id &&
                        [...data.slice(0,16)].map(n => n.toString(16).padStart(2,'0')).join('') === tag ? 1 : -1;
                }
                """, selected.owner().substring(selected.owner().lastIndexOf(' ') + 1))).intValue();
        require(marker == 1 || marker == 0 && counts.get("OPENER") == 1);
        counts.put("SAME_OWNER", marker);
        stage = "COURSE";
        var card = selected.card();
        var title = page.getByText(card.name(), new Page.GetByTextOptions().setExact(true))
                .filter(new Locator.FilterOptions().setVisible(true));
        boolean titled = title.count() == 1 || Boolean.TRUE.equals(page.evaluate("""
                name => document.title.split(/[_|]| - /).some(s => s.trim() === name)
                """, card.name()));
        require(titled);
        counts.put("SAME_COURSE", 1);
        var field = page.locator(".term:visible,.semester:visible,[data-role=term]:visible");
        counts.put("TERM_FIELDS", field.count());
        if (!card.group().isEmpty() && field.count() > 0) {
            require(field.count() == 1 && MoocPublicCard.detail(field, query.clock()).equals(card.group()));
            counts.put("TERM_LABEL_MATCH", 1);
        }
        stage = "LIST";
        var label = new Page.GetByRoleOptions().setName("测验与作业").setExact(true);
        counts.put("LIST_LINK", page.getByRole(AriaRole.LINK, label).count());
        counts.put("LIST_HEADING", page.getByRole(AriaRole.HEADING, label).count());
        boolean assessments = counts.get("ASSESSMENTS") == 1;
        if (assessments) {
            int labels = page.getByText("测验与作业", new Page.GetByTextOptions().setExact(true))
                    .filter(new Locator.FilterOptions().setVisible(true)).count();
            counts.put("LIST_LABELS", labels);
            require(labels == 2);
        } else {
            require(counts.get("LIST_LINK") == 1 && page.getByRole(AriaRole.MENUITEM, label).count() == 0
                    && counts.get("LIST_HEADING") == 1);
        }
        require(page.getByText("源课程").count() == 0);
        require(page.getByText(Pattern.compile("^(登录\\s*[|/]\\s*注册|安全验证|请完成安全验证)$"))
                .filter(new Locator.FilterOptions().setVisible(true)).count() == 0);
        stage = "COMPLETE";
        MoocBrowser.complete(page);
        var layout = MoocAssessmentRows.layout(page);
        counts.put("ARTICLE", layout.articles());
        counts.put("UNITS", layout.units());
        require(assessments || layout.articles() > 0);
        int n = layout.size();
        counts.put("ROWS", n);
        require(n > 0 && n <= 80);
        stage = "METADATA";
        var snapshot = MoocAssessmentRows.observe(page, layout);
        try {
            counts.putAll(snapshot.counts());
            snapshot.verify(n);
            require(page.url().equals(address) && layout.equals(MoocAssessmentRows.layout(page)));
            MoocBrowser.complete(page);
            return snapshot;
        } catch (InputFailure | RuntimeException failure) {
            snapshot.close();
            throw failure;
        }
    }
}
