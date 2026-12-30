import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.AriaRole;

import java.net.URI;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * P0 only. Scope and DOM baseline: docs/research/mooc-p0.md and MoocDualRead.
 * Only a course-level statement can be established. Never transfer task or submission identity.
 * No background execution. Only 01 may invoke the explicit read-only entry points.
 */
final class MoocSourceRelation {
    private static final Pattern KEYWORD = Pattern.compile("近代物理");
    private static final Pattern TASK = Pattern.compile("作业|测验|测试");
    private static final Pattern PATH = Pattern.compile("/(?:learn|course|spoc/learn)/[A-Za-z0-9_-]{1,128}/?");
    private static final Pattern PARAM = Pattern.compile("(termId|sourceTermId|tid|cid|courseId|classId)=([1-9][0-9]{0,23})");
    private static String stage = "scope";

    enum Relation { EXPLICIT_SOURCE, DTO_MATCH_ONLY, SAME_TERM, SIMILAR_ONLY, CONFLICT }
    enum Observation { NOT_CHECKED, NO_MOOC_TERM, ABSENT, UNSUPPORTED, MATCH, DIFFERENT, TID_MATCH, TID_DIFFERENT }
    enum Scope { CARDS, TERMS, LISTS }
    enum Submission { SUBMITTED, NOT_SUBMITTED, UNKNOWN, CONFLICT }
    enum Side { MOOC, SPOC }
    record Entry(Side side, boolean termId, boolean sourceTermId, boolean tid, Observation dto, boolean listRead,
                 List<Submission> submissions) {
        Entry { submissions = List.copyOf(submissions); }
    }
    record Report(Relation relation, Entry mooc, Entry spoc, boolean tidSourceHint,
                  int uniqueTitleDuePairs, int differentSubmissionPairs) {}

    // The sensitive values are process-local and never part of Report, an exception, or a log.
    private static final class Evidence {
        private final Map<String, String> ids = new HashMap<>();
        private final Map<MoocDualRead.Item, List<Submission>> rows = new HashMap<>();
        private final List<Submission> order = new ArrayList<>();
        private final Side side;
        private boolean contradictory;
        private boolean listRead;
        private Observation dto = Observation.NOT_CHECKED;

        Evidence(Side side) { this.side = side; }

        boolean has(String key) { return ids.containsKey(key); }
        boolean matches(String key, Evidence other, String otherKey) {
            return has(key) && ids.get(key).equals(other.ids.get(otherKey));
        }
        Entry safe() { return new Entry(side, has("termId"), has("sourceTermId"), has("tid"), dto, listRead, order); }

        void link(String address) {
            URI uri;
            try {
                uri = URI.create(address);
            } catch (IllegalArgumentException malformed) {
                throw stopped();
            }
            if (!stage.equals("scope")) System.out.printf("RELATION_LINK section=%s pathKnown=%b tid=%b term=%b hash=%b%n",
                    side,PATH.matcher(uri.getRawPath()).matches(),address.contains("tid="),address.contains("termId="),
                    uri.getRawFragment()!=null);
            check("https".equals(uri.getScheme()) && "www.icourse163.org".equals(uri.getRawAuthority())
                    && PATH.matcher(uri.getRawPath()).matches() && !address.contains("%") && address.length() <= 2048);
            String fragment = uri.getRawFragment() == null ? "" : uri.getRawFragment();
            String[] pane = fragment.split("\\?", 2);
            check(pane[0].matches("(?:/(?:spoc/)?learn/(?:quizlist|announce|content|quiz|homework))?/?"));
            var seen = new HashSet<String>();
            if (uri.getRawQuery() != null) parse(uri.getRawQuery(), seen);
            if (pane.length == 2) parse(pane[1], seen);
        }

        // For an already open and independently verified course document only. A renderer URL
        // is not a link candidate. Only term identifiers, never the address, feed comparison.
        void observedDocument(String address) {
            URI uri=URI.create(address);
            check("https".equals(uri.getScheme()) && "www.icourse163.org".equals(uri.getRawAuthority()));
            if(uri.getRawQuery()==null) return;
            var seen=new HashSet<String>();
            for(String field:uri.getRawQuery().split("&",-1)) {
                if(field.matches("(?:tid|termId|sourceTermId)=.*")) parse(field,seen);
            }
            check(!contradictory);
        }

        private void parse(String query, Set<String> seen) {
            for (var field : query.split("&", -1)) {
                var match = PARAM.matcher(field);
                check(match.matches());
                String name = match.group(1);
                String value = match.group(2);
                if (!seen.add(name)) contradictory = true;
                if (name.equals("termId") || name.equals("sourceTermId") || name.equals("tid")) {
                    var previous = ids.putIfAbsent(name, value);
                    if (previous != null && !previous.equals(value)) contradictory = true;
                }
            }
        }
    }

    private static IllegalStateException stopped() { return new IllegalStateException("Unverified course relation"); }
    private static void check(boolean valid) { if (!valid) throw stopped(); }

    static Entry observedEntry(String address) {
        var current=new Evidence(Side.MOOC);
        try { current.observedDocument(address); }
        catch (RuntimeException invalid) { throw stopped(); }
        return current.safe();
    }

    private static Report compare(Evidence primary, Evidence secondary) {
        check(primary.side == Side.MOOC && secondary.side == Side.SPOC && primary.listRead == secondary.listRead);
        boolean explicit = primary.matches("termId", secondary, "sourceTermId");
        boolean sameTerm = primary.matches("termId", secondary, "termId");
        boolean conflict = primary.contradictory || secondary.contradictory
                || primary.dto == Observation.DIFFERENT
                || (explicit && secondary.dto == Observation.DIFFERENT)
                || (primary.has("termId") && secondary.has("sourceTermId") && !explicit)
                || (primary.has("sourceTermId") && secondary.has("sourceTermId")
                    && !primary.matches("sourceTermId", secondary, "sourceTermId"));
        Relation relation = conflict ? Relation.CONFLICT : explicit ? Relation.EXPLICIT_SOURCE
                : secondary.dto == Observation.MATCH ? Relation.DTO_MATCH_ONLY
                : sameTerm ? Relation.SAME_TERM : Relation.SIMILAR_ONLY;
        int pairs = 0, different = 0;
        for (var item : primary.rows.entrySet()) {
            var other = secondary.rows.get(item.getKey());
            if (item.getValue().size() != 1 || other == null || other.size() != 1) continue;
            pairs++;
            Submission a = item.getValue().getFirst(), b = other.getFirst();
            if ((a == Submission.SUBMITTED && b == Submission.NOT_SUBMITTED)
                    || (b == Submission.SUBMITTED && a == Submission.NOT_SUBMITTED)) different++;
        }
        return new Report(relation, primary.safe(), secondary.safe(),
                primary.matches("tid", secondary, "sourceTermId"), pairs, different);
    }

    // Test only a direct data property of the already matched course page. No script source,
    // object traversal, accessor invocation, storage, network traffic or returned identifier.
    private static void compareDto(Page page, Evidence target, Evidence primary) {
        check(page.url().equals("about:blank") || page.url().startsWith(MoocSession.HOME));
        if ((!primary.has("termId") && !primary.has("tid")) || primary.contradictory) {
            target.dto = Observation.NO_MOOC_TERM;
            return;
        }
        String result = (String) page.evaluate("""
                expected => {
                  if (location.href !== 'about:blank' && location.origin !== 'https://www.icourse163.org')
                    return 'UNSUPPORTED';
                  const holder = Object.getOwnPropertyDescriptor(window, 'moocTermDto');
                  if (!holder) return 'ABSENT';
                  if (!('value' in holder) || !holder.value || typeof holder.value !== 'object') return 'UNSUPPORTED';
                  const id = Object.getOwnPropertyDescriptor(holder.value, 'id');
                  if (!id) return 'ABSENT';
                  if (!('value' in id)) return 'UNSUPPORTED';
                  const value = id.value;
                  if (!(typeof value === 'number' && Number.isSafeInteger(value) && value > 0)
                      && !(typeof value === 'string' && /^[1-9][0-9]{0,23}$/.test(value))) return 'UNSUPPORTED';
                  return String(value) === expected ? 'MATCH' : 'DIFFERENT';
                }
                """, primary.ids.getOrDefault("termId", primary.ids.get("tid")));
        if (!primary.has("termId") && (result.equals("MATCH") || result.equals("DIFFERENT"))) {
            result="TID_"+result;
        }
        target.dto = Observation.valueOf(result);
        if (!page.url().equals("about:blank")) System.out.printf("RELATION_DTO section=%s state=%s%n",target.side,target.dto);
    }

    // Only use visible labels from the verified card, never infer a target from page-wide course counts.
    private static Locator titles(Page center) {
        return center.getByText(KEYWORD).filter(new Locator.FilterOptions().setVisible(true))
                .locator("xpath=ancestor-or-self::a[1]");
    }

    private static String absolute(Locator link) {
        return (String) link.evaluate("""
                a => new URL(a.getAttribute('href'), location.href === 'about:blank'
                    ? 'https://www.icourse163.org/' : document.baseURI).href
                """);
    }

    private static String card(Page center, Evidence target) {
        Locator link = titles(center);
        if (!center.url().equals("about:blank")) System.out.printf("RELATION_CARD section=%s matches=%d%n",target.side,link.count());
        check(link.count() == 1 && link.isVisible() && link.isEnabled()
                && KEYWORD.matcher(link.innerText()).find());
        Locator parent = link.locator("xpath=../..");
        String label = parent.innerText();
        if (!center.url().equals("about:blank")) System.out.printf("RELATION_CARD phaseKnown=%b ended=%b%n",
                label.contains("学期结束"),label.contains("已结束")||label.contains("已结课"));
        check(label.contains("学期结束") && !label.contains("已结束") && !label.contains("已结课"));
        if (!center.url().equals("about:blank")) stage=target.side+"-course-link";
        String raw=link.getAttribute("href");
        if (raw==null || raw.isBlank()) {
            // Some course titles are client-side links. Keep a local text fingerprint until the
            // second check, then require the correct official path on the newly opened tab.
            check(center.url().startsWith(MoocSession.HOME));
            return link.innerText().strip();
        }
        String address = absolute(link);
        target.link(address);
        return address;
    }

    private static Submission status(String text) {
        boolean yes = false, no = false;
        var counts = MoocRead.COUNT.matcher(text);
        while (counts.find()) {
            int used = Integer.parseInt(counts.group(1)), total = Integer.parseInt(counts.group(2));
            if (used > total) return Submission.CONFLICT;
            yes |= used > 0;
            no |= used == 0;
        }
        for (String line : text.lines().map(String::strip).toList()) {
            yes |= line.equals("已提交") || line.equals("本人已提交");
            no |= line.equals("未提交") || line.equals("本人未提交");
        }
        return yes && no ? Submission.CONFLICT : yes ? Submission.SUBMITTED
                : no ? Submission.NOT_SUBMITTED : Submission.UNKNOWN;
    }

    private static Locator items(Page page, Side side) {
        return side == Side.MOOC ? page.getByRole(AriaRole.ARTICLE)
                : page.getByRole(AriaRole.HEADING, new Page.GetByRoleOptions().setLevel(4))
                    .filter(new Locator.FilterOptions().setHasText(TASK));
    }

    private static void readRows(Page list, Evidence target) {
        var rows = items(list, target.side);
        int total = rows.count();
        check(total > 0 && total <= 80);
        for (var title : rows.all()) {
            String heading = title.innerText().strip().lines().findFirst().orElse("").strip();
            check(TASK.matcher(heading).find());
            var block = target.side == Side.MOOC ? title
                    : title.locator("xpath=ancestor::*[contains(.,'截止时间')][1]");
            check(block.count() == 1 && block.isVisible());
            if (target.side == Side.SPOC) {
                check(block.locator("h4:visible").filter(new Locator.FilterOptions().setHasText(TASK)).count() == 1);
            }
            String text = block.innerText();
            var dates = MoocRead.times(text);
            check(dates.size() == 1 && !text.contains("正在读取"));
            Submission status = status(text);
            var item = new MoocDualRead.Item(heading, dates.getFirst());
            target.rows.computeIfAbsent(item, k -> new ArrayList<>()).add(status);
            target.order.add(status);
        }
        check(total == rows.count() && total == target.order.size());
        target.listRead = true;
    }

    /** No navigation. Supply the two already verified card panes and optionally both task lists. */
    static Report inspect(Page mooc, Page spoc, Page moocList, Page spocList) {
        try {
            check(mooc != spoc && mooc.context() == spoc.context() && (moocList == null) == (spocList == null));
            boolean synthetic = mooc.url().equals("about:blank");
            check(synthetic ? spoc.url().equals("about:blank") : mooc.url().startsWith(MoocSession.HOME)
                    && spoc.url().startsWith(MoocSession.HOME));
            var primary = new Evidence(Side.MOOC);
            var secondary = new Evidence(Side.SPOC);
            card(mooc, primary);
            card(spoc, secondary);
            if (moocList != null) {
                check(moocList != spocList && moocList.context() == mooc.context() && spocList.context() == mooc.context());
                if (synthetic) {
                    check(moocList.url().equals("about:blank") && spocList.url().equals("about:blank"));
                } else {
                    primary.link(moocList.url());
                    secondary.link(spocList.url());
                }
                compareDto(moocList, primary, primary);
                compareDto(spocList, secondary, primary);
                readRows(moocList, primary);
                readRows(spocList, secondary);
            }
            return compare(primary, secondary);
        } catch (RuntimeException invalid) {
            throw stopped();
        }
    }

    private static String select(Page center, Evidence entry, boolean switching) {
        stage = entry.side + "-card";
        check(center.url().startsWith(MoocSession.HOME) && !MoocSession.loginVisible(center));
        var category = MoocDualRead.category(center, entry.side.name());
        check(category.count() == 1 && category.isVisible());
        var before = titles(center);
        var old = before.count() == 1 ? before.elementHandle() : null;
        String previous = old == null ? null : old.getAttribute("href");
        String original = old == null ? null : old.innerText();
        if (switching) category.click();
        if (switching) {
            if (old != null) center.waitForCondition(() -> !old.isVisible() || !original.equals(old.innerText())
                    || !java.util.Objects.equals(previous, old.getAttribute("href")));
        }
        titles(center).first().waitFor();
        check(!"false".equals(category.getAttribute("aria-selected")));
        return card(center, entry);
    }

    private static void visit(Page center, String expected, Evidence entry, Evidence primary, Scope scope) {
        stage = entry.side + "-course";
        check(expected.equals(card(center, entry)) && !entry.contradictory);
        Page tab = center.context().waitForPage(() -> center.getByText(KEYWORD)
                .filter(new Locator.FilterOptions().setVisible(true)).click());
        try {
            tab.setDefaultTimeout(25000);
            var nav = MoocRead.role(tab, entry.side == Side.MOOC ? AriaRole.LINK : AriaRole.MENUITEM, "测验与作业");
            nav.waitFor();
            stage=entry.side+"-term";
            check(tab.url().startsWith(MoocSession.HOME));
            check(!entry.contradictory && !MoocSession.loginVisible(tab) && nav.count() == 1);
            check(Boolean.TRUE.equals(tab.evaluate("""
                    () => document.title.includes('近代物理') || document.body.innerText.includes('近代物理')
                    """)));
            entry.observedDocument(tab.url());
            compareDto(tab, entry, primary);
            if (scope == Scope.TERMS) return;
            var href = nav.getAttribute("href");
            if (href != null && !href.isBlank() && !href.equals("#") && !href.matches("javascript:void\\(0\\);?")) {
                var current=URI.create(tab.url());
                var destination=URI.create(absolute(nav));
                boolean localPane=current.getScheme().equals(destination.getScheme())
                        && current.getRawAuthority().equals(destination.getRawAuthority())
                        && current.getRawPath().equals(destination.getRawPath())
                        && java.util.Objects.equals(current.getRawQuery(),destination.getRawQuery())
                        && destination.getRawFragment()!=null
                        && destination.getRawFragment().matches("/(?:spoc/)?learn/(?:quizlist|quiz|homework)/?");
                if (!localPane) entry.link(absolute(nav));
                check(!entry.contradictory);
            }
            stage = entry.side + "-list";
            nav.click();
            items(tab, entry.side).first().waitFor();
            tab.getByText(Pattern.compile("截止时间")).first().waitFor();
            check(!MoocSession.loginVisible(tab));
            entry.observedDocument(tab.url());
            if (entry.dto == Observation.ABSENT || entry.dto == Observation.NO_MOOC_TERM) {
                compareDto(tab, entry, primary);
            }
            readRows(tab, entry);
        } finally {
            tab.close();
        }
    }

    static Report authorized(Page center, Scope scope) {
        try {
            check(scope != null);
            var primary = new Evidence(Side.MOOC);
            var secondary = new Evidence(Side.SPOC);
            String left = select(center, primary, false);
            if (scope!=Scope.CARDS) visit(center, left, primary, primary, scope);
            String right = select(center, secondary, true);
            if (scope!=Scope.CARDS) visit(center, right, secondary, primary, scope);
            return compare(primary, secondary);
        } catch (RuntimeException invalid) {
            throw stopped();
        }
    }

    public static void main(String[] args) {
        try {
            check(args.length == 1 && Set.of("--cards", "--terms", "--lists").contains(args[0]));
            check(Files.isDirectory(MoocSession.PROFILE) && System.getenv("PWDEBUG") == null
                    && System.getenv("DEBUG") == null);
            stage = "center";
            try (var pw = Playwright.create(); var ctx = MoocSession.open(pw, false)) {
                var scope = Scope.valueOf(args[0].substring(2).toUpperCase(java.util.Locale.ROOT));
                var result = authorized(MoocDualRead.center(ctx), scope);
                System.out.printf("MOOC_RELATION evidence=%s primary=%s secondary=%s pairs=%d different=%d%n",
                        result.relation(),result.mooc().dto(),result.spoc().dto(),
                        result.uniqueTitleDuePairs(),result.differentSubmissionPairs());
            }
        } catch (RuntimeException failure) {
            System.err.println("MOOC_RELATION_STOPPED stage=" + stage);
            System.exit(2);
        }
    }
}
