package org.quietcampus.mooc;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.JSHandle;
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
        var test = new MoocAssistedList();
        try (owned) {
            test.run(owned, query, confirm);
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

    private void run(BrowserContext context, Selection query, BooleanSupplier confirm)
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
        stage = "OFFLINE";
        require(Boolean.FALSE.equals(page.evaluate("navigator.onLine")));
        stage = "CENTER_AGAIN";
        require(selected.equals(directory(center, query, Optional.of(selected.owner()), new EnumMap<>(Check.class))));
        counts.put("CENTER_STABLE", 1);
        counts.put("OPENER", page.opener() == center ? 1 : 0);
        var first = rows(page, address, selected, query);
        try {
            check();
            var second = rows(page, address, selected, query);
            try {
                stage = "COMPARE";
                var matches = (List<?>) first.evaluate("""
                        (a, b) => [a.rows[0] === b.rows[0], a.rows.at(-1) === b.rows.at(-1),
                            a.rows.length === b.rows.length && a.rows.every((row, i) => row === b.rows[i])]
                        """, second);
                counts.put("HEAD_MATCH", Boolean.TRUE.equals(matches.get(0)) ? 1 : 0);
                counts.put("TAIL_MATCH", Boolean.TRUE.equals(matches.get(1)) ? 1 : 0);
                counts.put("REREAD", Boolean.TRUE.equals(matches.get(2)) ? 1 : 0);
                require(counts.get("REREAD") == 1);
            } finally {
                second.dispose();
            }
        } finally {
            first.dispose();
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

    private JSHandle rows(Page page, String address, Evidence selected, Selection query)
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
        var blocks = MoocBrowser.blocks(page, false);
        counts.put("ARTICLE", blocks.count());
        var units = page.getByText(Pattern.compile("单元\\s*(?:测验|测试|作业)"))
                .filter(new Locator.FilterOptions().setVisible(true));
        boolean grouped = assessments && units.count() > 0;
        if (grouped) blocks = units;
        int n = blocks.count();
        counts.put("ROWS", n);
        require(n > 0 && n <= 80);
        // Keep the two projections as remote handles. Titles, dates and counts of
        // individual attempts stay inside the renderer until the handles are disposed.
        stage = "METADATA";
        var snapshot = page.evaluateHandle(READ_ROWS, Map.of("grouped", grouped, "nodes", blocks.elementHandles()));
        try {
            var summary = (Map<?, ?>) snapshot.evaluate("x => x.summary");
            for (var key : METRICS) counts.put(key, ((Number) summary.get(key)).intValue());
            require(counts.get("READ") == n && counts.get("UNIQUE") == n && counts.get("UNCLASSIFIED") == 0);
            require(page.url().equals(address) && blocks.count() == n);
            MoocBrowser.complete(page);
            return snapshot;
        } catch (InputFailure | RuntimeException failure) {
            snapshot.dispose();
            throw failure;
        }
    }

    private static final List<String> METRICS = List.of("READ", "UNIQUE", "UNCLASSIFIED", "QUIZ", "ASSIGNMENT",
            "DUE", "PEER_DUE", "ATTEMPTS", "DONE", "OPEN", "UNKNOWN", "PEER_DONE", "PEER_OPEN", "PEER_UNKNOWN",
            "COLLAPSED", "CONFLICT");

    private static final String READ_ROWS = """
            ({grouped, nodes}) => {
                const summary = {READ:0, UNIQUE:0, UNCLASSIFIED:0, QUIZ:0, ASSIGNMENT:0, DUE:0, PEER_DUE:0,
                    ATTEMPTS:0, DONE:0, OPEN:0, UNKNOWN:0, PEER_DONE:0, PEER_OPEN:0, PEER_UNKNOWN:0,
                    COLLAPSED:0, CONFLICT:0};
                const names = new Set(), rows = [];
                const visible = e => e.checkVisibility({checkOpacity:true,checkVisibilityCSS:true})
                    && !e.closest('[aria-hidden=true],[inert],[hidden]') && e.getClientRects().length;
                const valid = s => {
                    const [y,m,d,h,n] = s.split(/[ /:]/).map(Number);
                    const date = new Date(Date.UTC(y,m-1,d,h,n));
                    return date.getUTCFullYear() === y && date.getUTCMonth() === m-1 &&
                        date.getUTCDate() === d && h < 24 && n < 60;
                };
                // The new week groups do not have to expose an article role. Use the
                // smallest visible container with one unit title and its own deadline.
                const headings = nodes.filter(visible);
                for (const heading of headings) {
                    let block = heading;
                    if (grouped) {
                        while (block && !block.innerText.includes('截止时间')) block = block.parentElement;
                        if (!block || block === document.body || headings.filter(h => block.contains(h)).length !== 1)
                            continue;
                    }
                    const lines = block.innerText.trim().split(/\\n/).map(s => s.trim());
                    const name = heading.innerText.trim().split(/\\n|截止时间/)[0].trim();
                    const quiz = /测验|测试/.test(name), work = name.includes('作业');
                    if (!name || quiz === work) summary.UNCLASSIFIED++;
                    else summary[quiz ? 'QUIZ' : 'ASSIGNMENT']++;
                    const text = lines.join('\\n');
                    const dates = [...new Set([...text.matchAll(/截止时间[：:\\s]+(\\d{4}\\/\\d{2}\\/\\d{2} \\d{2}:\\d{2})(?![:\\d])/g)]
                        .map(m => m[1]))];
                    const peer = work && text.includes('互评');
                    if (name) names.add(JSON.stringify([name, dates[0]]));
                    const validDates = dates.length <= (peer ? 2 : 1) && dates.every(valid) &&
                        (dates.length !== 2 || dates[0] < dates[1]);
                    if (!validDates) summary.CONFLICT++;
                    if (validDates && dates.length && !(dates.length === 1 && /互评\\s*截止时间/.test(text))) summary.DUE++;
                    if (validDates && dates.length === 2) summary.PEER_DUE++;
                    const attempts = [...text.matchAll(/有效提交次数[：:\\s]*(\\d+)\\s*\\/\\s*(\\d+)/g)];
                    if (quiz && attempts.length === 1 && +attempts[0][1] <= +attempts[0][2]) summary.ATTEMPTS++;
                    const status = kind => {
                        const yes = lines.includes('本人已'+kind) || lines.includes('已'+kind);
                        const no = lines.includes('本人未'+kind) || lines.includes('未'+kind);
                        if (yes && no) summary.CONFLICT++;
                        if (yes === no || text.includes('提交结果未知')) return 'UNKNOWN';
                        return yes ? 'DONE' : 'OPEN';
                    };
                    const progress = status('提交'), review = status('互评');
                    summary[progress]++;
                    if (work) summary['PEER_'+review]++;
                    const collapsed = lines.includes('展开详情');
                    if (collapsed) summary.COLLAPSED++;
                    rows.push(JSON.stringify([name, dates, attempts.map(m => m[0]), progress, review, collapsed]));
                }
                summary.READ = rows.length;
                summary.UNIQUE = names.size;
                return {rows, summary};
            }
            """;
}
