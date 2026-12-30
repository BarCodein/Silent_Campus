import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ServiceWorkerPolicy;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** No browser profile, site navigation, account, model or external data. */
final class MoocSourceRelationChecks {
    private static final String HEADER = """
            <!doctype html><meta charset=utf-8>
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; form-action 'none'">
            """;
    private static final String M = "/learn/fixture?termId=61001";
    private static final String S = "/spoc/learn/fixture?termId=62002&sourceTermId=61001";
    private static int checks;

    private static void check(boolean value) {
        if (!value) throw new AssertionError();
        checks++;
    }

    private static String card(String href, String name) {
        return "<div><div><a href='" + href + "'><span>" + name + "</span></a></div><p>学期结束时间</p></div>";
    }

    private static String row(boolean spoc, String title, String state) {
        String contents = "<h4>" + title + "</h4><p>截止时间：2027/01/10 12:00</p><p>" + state + "</p>";
        return spoc ? "<section>" + contents + "</section>" : "<article>" + contents + "</article>";
    }

    private static void reject(Runnable run) {
        try {
            run.run();
            throw new AssertionError();
        } catch (IllegalStateException safe) {
            check(safe.getCause() == null && safe.getMessage().equals("Unverified course relation"));
        }
    }

    private static void cases(BrowserContext context) {
        String observed="https://www.icourse163.org/fixture/render?tid=61001";
        var opaque=MoocSourceRelation.observedEntry(observed);
        check(opaque.tid() && !opaque.termId() && !opaque.toString().contains("61001"));
        reject(()->MoocSourceRelation.observedEntry(observed+"&tid=61002"));
        reject(()->MoocSourceRelation.observedEntry(observed.replace("61001","invalid")));
        reject(()->MoocSourceRelation.observedEntry(observed.replace(".org",".org.invalid")));
        reject(()->MoocSourceRelation.observedEntry(observed.replace("https:","http:")));
        Page left = context.newPage(), right = context.newPage();
        String a = card(M, "近代物理（示例）"), b = card(S, "合成班近代物理");
        left.setContent(HEADER + a + "<aside hidden>" + a + "</aside>");
        right.setContent(HEADER + b + card("/course/unrelated?sourceTermId=88888", "其他课程"));
        var initial = MoocSourceRelation.inspect(left, right, null, null);
        check(initial.relation() == MoocSourceRelation.Relation.EXPLICIT_SOURCE);
        check(initial.mooc().termId() && initial.spoc().sourceTermId() && !initial.mooc().listRead());
        check(!initial.toString().matches("(?s).*(61001|62002|fixture|近代物理|https?://).*"));
        for (String test : List.of("/spoc/learn/fixture?termId=62002#/learn/quizlist?sourceTermId=61001",
                "https://www.icourse163.org/course/fixture?sourceTermId=61001")) {
            right.setContent(HEADER + card(test, "近代物理"));
            check(MoocSourceRelation.inspect(left, right, null, null).relation()
                    == MoocSourceRelation.Relation.EXPLICIT_SOURCE);
        }
        for (String test : List.of("/spoc/learn/fixture?termId=62002", "/course/fixture?tid=61001", "/course/fixture")) {
            right.setContent(HEADER + card(test, "近代物理"));
            check(MoocSourceRelation.inspect(left, right, null, null).relation()
                    == MoocSourceRelation.Relation.SIMILAR_ONLY);
        }
        right.setContent(HEADER + a);
        check(MoocSourceRelation.inspect(left, right, null, null).relation() == MoocSourceRelation.Relation.SAME_TERM);
        for (String test : List.of(S + "&sourceTermId=61001", S + "#/learn/quizlist?sourceTermId=91000",
                S.replace("61001", "61002"), S + "&termId=61001")) {
            right.setContent(HEADER + card(test, "近代物理"));
            check(MoocSourceRelation.inspect(left, right, null, null).relation() == MoocSourceRelation.Relation.CONFLICT);
        }
        right.setContent(HEADER + b);
        left.setContent(HEADER + card("/course/fixture?tid=61001", "近代物理"));
        var alias = MoocSourceRelation.inspect(left, right, null, null);
        check(alias.tidSourceHint() && alias.relation() == MoocSourceRelation.Relation.SIMILAR_ONLY);
        left.setContent(HEADER + a);
        for (String test : List.of("http://www.icourse163.org" + S, "https://www.icourse163.org.invalid" + S,
                "https://name@www.icourse163.org" + S, "/learn/x?termId=0", "/learn/x?termId=abc",
                "/learn/x?sourceTermId=60%31", S + "#/learn/start", S + "&submit=1", "javascript:void(0)")) {
            right.setContent(HEADER + card(test, "近代物理"));
            reject(() -> MoocSourceRelation.inspect(left, right, null, null));
        }
        for (String bad : List.of(b + b, b.replace("近代物理", "其他课程"), b.replace("学期结束时间", "已结束"),
                "<main hidden>" + b + "</main>", b.replace("学期结束时间", ""))) {
            right.setContent(HEADER + bad);
            reject(() -> MoocSourceRelation.inspect(left, right, null, null));
        }
        right.setContent(HEADER + b);
        left.setContent(HEADER + a + a);
        reject(() -> MoocSourceRelation.inspect(left, right, null, null));
        left.setContent(HEADER + a);
        Page one = context.newPage(), two = context.newPage();
        var primary = new StringBuilder(HEADER);
        var secondary = new StringBuilder(HEADER).append("<p>老师还没有发布测试和作业</p><h3>源课程内容</h3>");
        for (int i = 0; i < 12; i++) {
            String name = "合成第" + i + "周作业";
            primary.append(row(false, name, switch (i) {
                case 0 -> "有效提交次数 1 / 3";
                case 1 -> "有效提交次数 0 / 2";
                case 2 -> "作业提交阶段";
                case 3 -> "已完成";
                case 4 -> "有效提交次数 3 / 1";
                default -> "无记录";
            }));
            secondary.append(row(true, name, switch (i) {
                case 0 -> "未提交";
                case 1 -> "已提交";
                case 2 -> "已提交<br>未提交";
                default -> "已结束";
            }));
        }
        one.setContent(primary.toString());
        two.setContent(secondary.toString());
        var report = MoocSourceRelation.inspect(left, right, one, two);
        check(report.relation() == MoocSourceRelation.Relation.EXPLICIT_SOURCE && report.uniqueTitleDuePairs() == 12);
        check(report.mooc().listRead() && report.spoc().listRead() && report.differentSubmissionPairs() == 2);
        check(report.mooc().submissions().get(0) == MoocSourceRelation.Submission.SUBMITTED);
        check(report.spoc().submissions().get(0) == MoocSourceRelation.Submission.NOT_SUBMITTED);
        check(report.mooc().submissions().get(2) == MoocSourceRelation.Submission.UNKNOWN);
        check(report.mooc().submissions().get(3) == MoocSourceRelation.Submission.UNKNOWN);
        check(report.mooc().submissions().get(4) == MoocSourceRelation.Submission.CONFLICT);
        check(report.spoc().submissions().get(2) == MoocSourceRelation.Submission.CONFLICT);
        check(!report.toString().matches("(?s).*(61001|62002|2027|fixture|作业|近代物理).*"));
        two.setContent(secondary + row(true, "合成第0周作业", "已提交"));
        check(MoocSourceRelation.inspect(left, right, one, two).uniqueTitleDuePairs() == 11);
        reject(() -> MoocSourceRelation.inspect(left, right, one, null));
        two.setContent(HEADER + "<p>老师还没有发布测试和作业</p>");
        reject(() -> MoocSourceRelation.inspect(left, right, one, two));
        two.setContent(secondary.toString().replace("2027/01/10", "2027/02/30"));
        reject(() -> MoocSourceRelation.inspect(left, right, one, two));

        // Deliberately model only the in-memory numeric property. No source-text parsing.
        one.setContent(HEADER + row(false, "合成测验", "提交阶段"));
        two.setContent(HEADER + row(true, "合成测验", "提交阶段"));
        right.setContent(HEADER + card("/spoc/learn/fixture?termId=62002", "近代物理"));
        var absent = MoocSourceRelation.inspect(left, right, one, two);
        check(absent.spoc().dto() == MoocSourceRelation.Observation.ABSENT
                && absent.relation() == MoocSourceRelation.Relation.SIMILAR_ONLY);
        one.evaluate("() => {window.moocTermDto={id:61001}}");
        two.evaluate("() => {window.moocTermDto={id:'61001',get unrelated(){throw Error()}}}");
        var matches = MoocSourceRelation.inspect(left, right, one, two);
        check(matches.mooc().dto() == MoocSourceRelation.Observation.MATCH
                && matches.spoc().dto() == MoocSourceRelation.Observation.MATCH);
        check(matches.relation() == MoocSourceRelation.Relation.DTO_MATCH_ONLY);
        check(!matches.toString().contains("61001"));
        left.setContent(HEADER + card("/learn/fixture?tid=61001", "近代物理"));
        var viaTid = MoocSourceRelation.inspect(left, right, one, two);
        check(viaTid.spoc().dto()==MoocSourceRelation.Observation.TID_MATCH);
        check(viaTid.relation()==MoocSourceRelation.Relation.SIMILAR_ONLY);
        check(!viaTid.toString().contains("61001"));
        left.setContent(HEADER + a);
        two.evaluate("() => {window.moocTermDto={id:62002}}");
        var different = MoocSourceRelation.inspect(left, right, one, two);
        check(different.spoc().dto() == MoocSourceRelation.Observation.DIFFERENT
                && different.relation() == MoocSourceRelation.Relation.SIMILAR_ONLY);
        right.setContent(HEADER + b);
        check(MoocSourceRelation.inspect(left, right, one, two).relation() == MoocSourceRelation.Relation.CONFLICT);
        for (String value : List.of("{id:1.5}", "{id:'61001 '}", "{id:9007199254740992}",
                "{get id(){throw Error()}}", "{id:{valueOf(){throw Error()}}}")) {
            two.evaluate("() => {window.moocTermDto=" + value + "}");
            check(MoocSourceRelation.inspect(left, right, one, two).spoc().dto()
                    == MoocSourceRelation.Observation.UNSUPPORTED);
        }
        two.evaluate("() => {Object.defineProperty(window,'moocTermDto',{get(){throw Error()}})}");
        check(MoocSourceRelation.inspect(left, right, one, two).spoc().dto() == MoocSourceRelation.Observation.UNSUPPORTED);
        left.setContent(HEADER + card("/learn/fixture?tid=61001", "近代物理"));
        check(MoocSourceRelation.inspect(left, right, one, two).spoc().dto() == MoocSourceRelation.Observation.UNSUPPORTED);
        left.setContent(HEADER + card("/learn/fixture", "近代物理"));
        check(MoocSourceRelation.inspect(left, right, one, two).spoc().dto() == MoocSourceRelation.Observation.NO_MOOC_TERM);
    }

    public static void main(String[] args) {
        if (args.length != 0) throw new IllegalArgumentException("Offline checks only");
        var requests = new AtomicInteger();
        try (var pw = Playwright.create();
             var browser = pw.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome").setHeadless(true)
                     .setArgs(List.of("--disable-background-networking", "--disable-sync", "--host-resolver-rules=MAP * ~NOTFOUND")));
             var context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                     .setJavaScriptEnabled(false).setServiceWorkers(ServiceWorkerPolicy.BLOCK).setAcceptDownloads(false))) {
            context.route("**/*", route -> route.abort());
            context.onRequest(request -> requests.incrementAndGet());
            context.setDefaultTimeout(2500);
            cases(context);
            check(requests.get() == 0 && context.pages().stream().allMatch(p -> p.url().equals("about:blank")));
            System.out.printf("MOOC_SOURCE_RELATION_OK checks=%d pageRequests=0%n", checks);
        } catch (RuntimeException | AssertionError failure) {
            System.err.printf("RELATION_FAILED after=%d type=%s%n", checks, failure.getClass().getSimpleName());
            System.exit(1);
        }
    }
}
