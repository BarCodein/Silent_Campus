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
