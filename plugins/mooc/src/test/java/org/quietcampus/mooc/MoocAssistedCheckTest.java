package org.quietcampus.mooc;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Route;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.CourseConnector.Selection;
import org.quietcampus.api.InputFailure;

import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.mooc.MoocAssistedCheck.*;
import static org.quietcampus.mooc.MoocAssistedCheck.Check.*;
import static org.quietcampus.mooc.MoocDirectoryTest.panel;

class MoocAssistedCheckTest {
    private static final String CENTER = "https://www.icourse163.org/home.htm?userId=1";
    private static final String SHELL = """
            <script>window.webUser={id:1,nickName:'合成本人'}</script>
            <h2>合成本人</h2><button aria-selected=true aria-controls=list>MOOC课程</button>
            """;
    private static final String NUMBER = "<span class=term>第1期</span>";
    private static final String VALID = panel(NUMBER);
    private static final String END_ONLY = panel("");
    private static final String LINKED = "<section><a href='/learn/sample?cid=2&tid=7'>合成近代物理</a>"
            + "2027年1月1日学期结束" + NUMBER + "</section>";
    private static Playwright driver;
    private static Browser browser;
    @TempDir Path profile;

    @BeforeAll static void open() {
        driver = Playwright.create(new Playwright.CreateOptions().setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        browser = driver.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome")
                .setHeadless(true).setArgs(List.of("--disable-background-networking", "--disable-sync", "--disable-extensions")));
    }

    @AfterAll static void close() {
        if (browser != null) browser.close();
        if (driver != null) driver.close();
    }

    private Selection query() {
        return new Selection(profile, "mooc", "近代物理", Optional.empty(), Optional.empty(),
                Samples.CLOCK.withZone(ZoneId.of("Asia/Shanghai")), Duration.ofSeconds(20));
    }

    private Page arrived(String body) {
        var context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                .setServiceWorkers(ServiceWorkerPolicy.BLOCK).setAcceptDownloads(false));
        context.route("**/*", Route::abort);
        var page = context.newPage();
        page.route(CENTER, r -> r.fulfill(new Route.FulfillOptions().setContentType("text/html; charset=utf-8")
                .setBody(SHELL + "<main id=list>" + body + "</main>")));
        page.navigate(CENTER + "#/home/course");
        page.unroute(CENTER);
        return page;
    }

    private Report observe(String body, Consumer<Page> change) {
        var page = arrived(body);
        var result = inspect(page.context(), query(), change);
        assertTrue(page.isClosed());
        return result;
    }

    private static final String LIST = """
            <script>window.webUser={id:1}</script><h1>合成近代物理</h1>
            <a href="#/learn/quizlist">测验与作业</a><h2>测验与作业</h2>
            <article><h4>合成测验</h4><div>截止时间：2026/12/01 08:00</div><span>有效提交次数 1/3</span></article>
            <article><h4>合成作业</h4><div>提交截止时间：2026/12/02 08:00</div><div>本人未提交</div>
                <div>学生互评</div><div>互评截止时间：2026/12/03 08:00</div></article>
            """;

    static final String ENROLLMENT = "/web/j/learnerCourseRpcBean.getMyLearnedCoursePanelList.rpc";
    static final String RECORD = """
            {"id":2,"name":"合成近代物理","mode":0,"schoolPanel":{"shortName":"sample"},
             "termPanel":{"id":7,"courseId":2,"mode":0,"startTime":1788192000000,"endTime":1798819140000}}
            """;

    static String enrolledPanel() {
        return END_ONLY.replace("</div></div>\n<script>", """
                </div><div class=menu hidden><div><a href="/course/sample-2">查看课程介绍</a></div></div></div>
                <script>""");
    }

    private String fromHome(String path, String record) throws InputFailure {
        try (var context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                .setServiceWorkers(ServiceWorkerPolicy.BLOCK).setAcceptDownloads(false))) {
            context.route("**/*", Route::abort);
            var home = context.newPage();
            String root = "https://www.icourse163.org/";
            home.route(root, r -> r.fulfill(new Route.FulfillOptions().setContentType("text/html; charset=utf-8")
                    .setBody("<button>我的课程</button>")));
            home.navigate(root);
            var watch = MoocEnrollment.afterHome(context);
            var center = context.newPage();
            center.route(CENTER, r -> r.fulfill(new Route.FulfillOptions().setContentType("text/html; charset=utf-8")
                    .setBody(SHELL + "<main id=list>" + enrolledPanel() + "</main>")));
            center.route(root + ENROLLMENT.substring(1), r -> r.fulfill(new Route.FulfillOptions()
                    .setContentType("application/json").setBody("{\"code\":0,\"result\":{\"list\":[" + record + "]}}")));
            center.navigate(CENTER + "#/home/course");
            center.evaluate("path => fetch(path, {method:'POST'}).then(r => r.ok)", ENROLLMENT);
            return MoocAssistedList.inspect(context, query(), watch, () -> {
                var tab = context.newPage();
                tab.route("**/*", r -> r.fulfill(new Route.FulfillOptions().setContentType("text/html; charset=utf-8")
                        .setBody(LIST.substring(0, LIST.indexOf("<article>")) + MoocDirectoryTest.mixedArticles())));
                tab.navigate(root + path);
                return true;
            });
        }
    }

    @Test void ownerHandoffPairsOnlyTheSelectedEnrollmentWithItsOwnList() throws InputFailure {
        String path = "mooc/learn/sample-2/assessments?tid=7";
        String actual = fromHome(path, RECORD);
        for (String expected : List.of("STAGE=STABLE", "PANEL_RESPONSES=1", "RECORD_DATES=1", "OFFERING_MATCH=1",
                "TERM_ID_MATCH=1", "READ=12", "UNKNOWN=12", "HEAD_MATCH=1", "TAIL_MATCH=1", "REREAD=1")) {
            assertTrue(actual.contains(expected), actual);
        }
        assertFalse(actual.matches(".*(合成|近代物理|2026|tid=|https|userId|sample-2).*"));
        assertTrue(fromHome(path.replace("tid=7", "tid=8"), RECORD).contains("STOP_ADDRESS_TERM"));
        assertTrue(fromHome(path.replace("sample-2", "sample-3"), RECORD).contains("STOP_ENROLLMENT_LIST"));
        String ambiguous = fromHome(path, RECORD + "," + RECORD.replace("\"id\":7", "\"id\":8"));
        assertTrue(ambiguous.contains("OFFERING=0") && ambiguous.contains("STAGE=STABLE"), ambiguous);
    }

    private String handoff(String panel, String path, String html) {
        var center = arrived(panel);
        var context = center.context();
        String report = MoocAssistedList.inspect(context, query(), () -> {
            var tab = context.newPage();
            tab.route("**/*", r -> r.fulfill(new Route.FulfillOptions().setContentType("text/html; charset=utf-8")
                    .setBody(html)));
            tab.navigate("https://www.icourse163.org/" + path
                    + (path.contains("#") || path.startsWith("mooc/") ? "" : "#/learn/quizlist"));
            return true;
        });
        assertTrue(center.isClosed());
        assertFalse(report.matches(".*(合成|近代物理|2026|tid=|https|userId|学期).*"));
        return report;
    }

    @Test void userOpenedListIsSeparateFromBindingAndPersonalCompletion() {
        String report = handoff(END_ONLY, "learn/sample?tid=7", LIST);
        for (var expected : List.of("STAGE=STABLE", "TERM=0", "LIST_TERM_ID=1", "SAME_OWNER=1",
                "ROWS=2", "QUIZ=1", "ASSIGNMENT=1", "DUE=2", "PEER_DUE=1", "ATTEMPTS=1",
                "DONE=0", "OPEN=1", "UNKNOWN=1", "HEAD_MATCH=1", "TAIL_MATCH=1", "REREAD=1")) {
            assertTrue(report.contains(expected), report);
        }
    }

    @Test void rendererMetadataDoesNotTurnAnObservedDocumentIntoANavigationTarget() {
        String path = "learn/sample?tid=7&from=directory#/learn/quizlist?view=all&tid=7";
        String summary = handoff(END_ONLY, path, LIST);
        assertTrue(summary.contains("STAGE=STABLE"), summary);
        assertTrue(summary.contains("LIST_TERM_ID=1"));
        assertFalse(summary.contains("TERM_ID_MATCH"));
        assertThrows(IllegalArgumentException.class,
                () -> MoocBrowser.courseKey("https://www.icourse163.org/" + path));
    }

    @Test void confirmedAssessmentPageSupportsGroupedRowsWithoutAuthorizingNavigation() {
        String path = "mooc/learn/sample-2/assessments?tid=7";
        String grouped = """
                <script>window.webUser={id:1}</script><header>合成近代物理</header>
                <aside>测验与作业</aside><main><h2>测验与作业</h2>
                <section><h3>第一周</h3>
                  <div><span>第一周 单元测验</span><span>截止时间：2026/12/01 08:00</span></div>
                  <div><span>第一周 单元作业</span><span>截止时间：2026/12/01 09:00</span></div>
                </section>
                <section><h3>第二周</h3>
                  <div><span>第二周 单元测试</span><span>截止时间：2026/12/03 08:00</span></div>
                </section></main>
                """;
        String result = handoff(END_ONLY, path, grouped);
        for (String flag : List.of("STAGE=STABLE", "TERM=0", "LIST_TERM_ID=1", "ROWS=3", "QUIZ=2",
                "ASSIGNMENT=1", "DUE=3", "UNKNOWN=3", "HEAD_MATCH=1", "TAIL_MATCH=1", "REREAD=1")) {
            assertTrue(result.contains(flag), result);
        }
        assertFalse(result.contains("TERM_ID_MATCH"));
        assertThrows(IllegalArgumentException.class,
                () -> MoocBrowser.courseKey("https://www.icourse163.org/" + path));
        assertTrue(handoff(END_ONLY, path.replace("assessments", "assessments/quiz"), grouped)
                .contains("STOP_ADDRESS_SCOPE"));
        assertTrue(handoff(END_ONLY, path + "#/learn/quiz?id=1", grouped).contains("STOP_ADDRESS"));
    }

    @Test void weeklyCheckComparesVisibleDeadlinesAndStopsAtTheFirstIncompleteRow() {
        String path = "mooc/learn/sample-2/assessments?tid=7";
        String list = LIST.substring(0, LIST.indexOf("<article>")) + MoocDirectoryTest.WEEKLY;
        String report = handoff(END_ONLY, path, list);
        for (String flag : List.of("STAGE=STABLE", "UNITS=4", "ROWS=4", "QUIZ=2", "ASSIGNMENT=2",
                ", DUE=4,", "PEER_DUE=1", ", DONE=1,", ", UNKNOWN=3,", "PEER_OPEN=1",
                "HEAD_MATCH=1", "TAIL_MATCH=1", "REREAD=1")) {
            assertTrue(report.contains(flag), report);
        }
        String missing = handoff(END_ONLY, path, list.replaceFirst("截止时间：2026/12/01 08:00", "待定"));
        assertTrue(missing.contains("STOP_METADATA") && missing.contains("UNPAIRED=1"), missing);
        assertFalse(missing.contains("REREAD="));
    }

    @Test void everyAssessmentArticleIsCountedEvenWithoutUnitPrefix() {
        String list = LIST.substring(0, LIST.indexOf("<article>")) + MoocDirectoryTest.mixedArticles();
        String report = handoff(END_ONLY, "mooc/learn/sample-2/assessments?tid=7", list);
        for (String flag : List.of("STAGE=STABLE", "ARTICLE=12", "UNITS=10", "ROWS=12", "READ=12",
                "QUIZ=6", "ASSIGNMENT=6", ", DUE=12,", ", UNKNOWN=12,", "REREAD=1")) {
            assertTrue(report.contains(flag), report);
        }
        String orphan = handoff(END_ONLY, "mooc/learn/sample-2/assessments?tid=7", list
                + "<div>其他作业<span>截止时间：2026/12/12 11:00</span></div>");
        assertTrue(orphan.contains("STOP_METADATA") && orphan.contains("UNPAIRED=1"), orphan);
    }

    @Test void assessmentMetadataExcludesHiddenProgressAndRejectsReversedDeadlines() {
        String path = "mooc/learn/sample-2/assessments?tid=7";
        String hidden = LIST.replace("有效提交次数 1/3</span>", """
                有效提交次数 1/3</span><p aria-hidden=true>本人已提交</p>
                <div class=j-richTxt>已提交</div><div style="opacity:0">已提交</div>
                """);
        String report = handoff(END_ONLY, path, hidden);
        assertTrue(report.contains("STAGE=STABLE") && report.contains(", DONE=0,")
                && report.contains(", UNKNOWN=1,"), report);
        String reversed = handoff(END_ONLY, path, LIST.replace("2026/12/03", "2026/11/30"));
        assertTrue(reversed.contains("STOP_METADATA") && reversed.contains("CONFLICT=1"), reversed);
    }

    @Test void earlyConfirmationKeepsTheSameWindowUntilTheOwnerArrives() {
        try (var context = browser.newContext(new Browser.NewContextOptions().setOffline(true))) {
            context.route("**/*", Route::abort);
            var page = context.newPage();
            assertFalse(MoocAssistedList.arrived(context));
            assertFalse(page.isClosed());
            assertEquals("about:blank", page.url());
            assertEquals(List.of(page), context.pages());
            page.route(CENTER, r -> r.fulfill(new Route.FulfillOptions().setBody("<p>合成占位</p>")));
            page.navigate(CENTER + "#/home/course");
            assertTrue(MoocAssistedList.arrived(context));
            assertSame(page, MoocAssistedCheck.center(context));
        } catch (InputFailure failure) {
            fail(failure);
        }
    }

    @Test void userOpenedListRequiresTheSameOwnerTargetAndOffering() {
        String path = "learn/sample?tid=7";
        assertTrue(handoff(END_ONLY, path, LIST.replace("id:1", "id:2")).contains("STOP_OWNER"));
        assertTrue(handoff(END_ONLY, path, LIST.replace("合成近代物理", "合成异课")).contains("STOP_COURSE"));
        String noTerm = handoff(END_ONLY, "learn/sample?cid=7", LIST);
        assertTrue(noTerm.contains("STAGE=STABLE") && noTerm.contains("LIST_TERM_ID=0"));
        assertTrue(handoff(LINKED, "learn/sample?cid=2&tid=8", LIST).contains("STOP_ADDRESS_TERM"));
        assertTrue(handoff(END_ONLY, "learn/sample?tid=7&termId=9", LIST).contains("STOP_ADDRESS_TERM"));
        assertTrue(handoff(END_ONLY, path + "#/learn/quizlist?tid=9", LIST).contains("STOP_ADDRESS_TERM"));
        assertTrue(handoff(END_ONLY, "spoc/" + path, LIST).contains("STOP_ADDRESS_SCOPE"));
        assertTrue(handoff(END_ONLY, path + "#/learn/quiz?id=1", LIST).contains("STOP_ADDRESS_TASK"));
        assertTrue(handoff(END_ONLY, path, LIST + "<div class=pagination>下一页</div>").contains("STOP_COMPLETE"));
        var page = arrived(END_ONLY);
        assertTrue(MoocAssistedList.inspect(page.context(), query(), () -> false).contains("CANCELLED"));
        assertTrue(page.isClosed());
    }

    @Test void assistedResultCannotTurnAnAutomaticLoginFailureIntoAMatch() {
        var starts = new AtomicInteger();
        var connector = new MoocConnector(() -> new MoocBrowser(route -> {
            starts.incrementAndGet();
            route.fulfill(new Route.FulfillOptions().setContentType("text/html; charset=utf-8")
                    .setBody("<button>登录/注册</button>"));
        }));
        var failure = assertThrows(InputFailure.class, () -> connector.match(query()));
        assertEquals(InputFailure.Reason.LOGIN_REQUIRED, failure.reason());
        var report = observe(VALID, ignored -> {});
        assertEquals(Result.STABLE_CANDIDATE, report.result());
        assertTrue(report.summary().startsWith("MODE=ASSISTED"));
        assertEquals(1, starts.get());
    }

    @Test void assistedGuardOverridesAnEarlierPageHandler() {
        var page = arrived(VALID);
        var reached = new AtomicInteger();
        page.route("**/*", route -> {
            reached.incrementAndGet();
            route.fulfill(new Route.FulfillOptions().setBody("synthetic"));
        });
        var report = inspect(page.context(), query(), p ->
                assertEquals(false, p.evaluate("fetch('/synthetic').then(() => true, () => false)")));
        assertTrue(page.isClosed());
        assertEquals(0, reached.get());
        assertEquals(Result.STABLE_CANDIDATE, report.result());
    }

    @Test void handoffReportsOnlyCheckedStagesWithoutOpeningTheCard() {
        var page = arrived(VALID);
        var calls = new java.util.ArrayList<Integer>();
        page.context().onRequest(r -> calls.add(1));
        page.context().onPage(p -> calls.add(1));
        // The synthetic context still aborts every request. Only the online indicator changes.
        page.context().setOffline(false);
        assertEquals(true, page.evaluate("navigator.onLine"));
        var report = inspect(page.context(), query());
        assertTrue(page.isClosed());
        assertEquals(List.of(), calls);
        assertEquals(Result.STABLE_CANDIDATE, report.result());
        assertEquals(Map.of(OWNER, 1, TAB, 1, TARGETS, 1, BOUNDARY, 1, TITLE_COVER, 1, TERM, 1, COMPLETE, 1),
                report.first());
        assertEquals(report.first(), report.second());
        assertTrue(report.summary().matches("[A-Z0-9_= \\n]+"));
        assertFalse(report.summary().contains("2027"));
    }

    @Test void onlySameCardVisibleEvidenceCanSupplyTheTerm() {
        for (String body : List.of(END_ONLY, END_ONLY.replace("查看进度", "第3期"),
                END_ONLY + "<section><span class=term>第4期</span></section>",
                panel("<span hidden class=term>第3期</span>"), LINKED.replace(NUMBER, ""),
                LINKED.replace(NUMBER, "").replace("&tid=7", ""))) {
            var report = observe(body, page -> {});
            assertEquals(Result.MISSING_TERM, report.result());
            assertEquals(0, report.first().get(TERM));
            assertEquals(1, report.first().get(COMPLETE));
            assertEquals(report.first(), report.second());
        }
    }

    @Test void everyChangeOfOfferingInvalidatesTheRepeatedRead() throws Exception {
        for (String mutation : List.of("document.querySelector('.term').textContent='第2期'",
                "document.querySelector('.course-status').textContent='2027年2月1日学期结束'")) {
            var report = observe(VALID, page -> page.evaluate(mutation));
            assertEquals(Result.CHANGED, report.result());
            assertEquals(report.first(), report.second());
        }
        var report = observe(LINKED, page -> page.locator("a").evaluate("a=>a.href='/learn/sample?cid=2&tid=8'"));
        assertEquals(Result.CHANGED, report.result());
        var moved = observe(LINKED, page -> page.locator("section").evaluate(
                "s=>s.childNodes[1].textContent='2027年2月1日学期结束'"));
        assertEquals(Result.CHANGED, moved.result());
        var equivalent = observe(VALID, page -> page.locator(".course-status").evaluate(
                "s=>s.textContent='2027-01-01 学期结束'"));
        assertEquals(Result.STABLE_CANDIDATE, equivalent.result());
        var page = arrived(VALID);
        try (var ignored = page.context()) {
            var first = MoocBrowser.cards(page, query());
            page.locator(".course-status").evaluate("e=>e.textContent='2027-01-01 学期结束'");
            assertEquals(first, MoocBrowser.cards(page, query()));
            page.locator(".course-status").evaluate("e=>e.textContent='2027年2月1日学期结束'");
            var second = MoocBrowser.cards(page, query());
            assertEquals(first.unique(query(), false).group(), second.unique(query(), false).group());
            assertNotEquals(first, second);
        }
    }

    @Test void rejectionLeavesLaterChecksUnknown() {
        var outside = observe(VALID.replace("class=box", "class=other"), page -> fail());
        assertEquals(0, outside.first().get(BOUNDARY));
        assertFalse(outside.first().containsKey(TITLE_COVER));
        assertTrue(outside.second().isEmpty());
        assertTrue(outside.summary().contains("TITLE_COVER=UNKNOWN"));
        assertTrue(outside.summary().contains("REREAD=UNKNOWN"));
        var wrong = observe(VALID.replace("alt=合成近代物理", "alt=其他"), page -> fail());
        assertEquals(1, wrong.first().get(BOUNDARY));
        assertEquals(0, wrong.first().get(TITLE_COVER));
        assertFalse(wrong.first().containsKey(TERM));
        var duplicate = observe(VALID + VALID, page -> fail());
        assertEquals(2, duplicate.first().get(TARGETS));
        assertFalse(duplicate.first().containsKey(BOUNDARY));
        var identity = observe(VALID, page -> page.evaluate("window.webUser.id=2"));
        assertEquals(0, identity.second().get(OWNER));
        assertFalse(identity.second().containsKey(TAB));
        var tab = observe(VALID, page -> page.evaluate("document.querySelector('button').setAttribute('aria-selected','false')"));
        assertEquals(0, tab.second().get(TAB));
        assertFalse(tab.second().containsKey(TARGETS));
        var more = observe(VALID, page -> page.evaluate("document.querySelector('main').className='pagination'"));
        assertEquals(0, more.second().get(COMPLETE));
        assertEquals(Result.REJECTED, more.result());
    }

    @Test void cancellationOrLossOfSessionCannotProduceACandidate() {
        for (String html : List.of("<button>登录/注册</button>", "<p>安全验证</p>")) {
            var stopped = observe(VALID, page -> page.evaluate("s=>document.body.insertAdjacentHTML('beforeend',s)", html));
            assertEquals(Result.REJECTED, stopped.result());
            assertTrue(stopped.second().isEmpty());
        }
        try {
            var cancelled = observe(VALID, ignored -> Thread.currentThread().interrupt());
            assertEquals(Result.CANCELLED, cancelled.result());
            assertTrue(cancelled.second().isEmpty());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }
}
