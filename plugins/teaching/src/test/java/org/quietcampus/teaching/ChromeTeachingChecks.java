package org.quietcampus.teaching;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Route;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.teaching.ChromeTeachingReader.*;
import static org.quietcampus.teaching.TeachingInputTest.*;
import static org.quietcampus.teaching.TeachingDiagnostics.Counter.*;
import static org.quietcampus.teaching.TeachingDiagnostics.Outcome;

/** Browser-level checks use local, synthetic route responses and an offline temporary profile. */
class ChromeTeachingChecks {
    private static final String BANNER = "<header><span>示例用户</span></header>";
    private static final String HEADING = "<h1>合成力学<br>甲班</h1>";
    private static final String CARD = "<article><h2>合成力学</h2><span>甲班</span></article>";
    private static final String LOG = """
            <h3>学习日志</h3>
            <div role="radiogroup"><div role="radio" aria-checked="true">课堂</div></div>
            <section role="tabpanel">
            <div>12-30 周三</div><div>09:00</div><h2>模拟单元一</h2><div>已签到</div>
            <div>07:54</div><h2>模拟单元二</h2><div>正在上课</div><div>没有更多了</div>
            <div hidden>08:00<h2>隐藏副本</h2>未签到</div></section>
            """;
    private static final String TASKS = """
            <h2>测验与作业</h2>
            <article><h3>单元作业</h3><div>提交截止时间：2027/01/02 08:15</div>
            <div>互评截止时间：2027/01/09 08:15</div><button>前往作答</button></article>
            <article hidden>第二次作业</article>
            """;

    @TempDir Path directory;

    private static void fixture(BrowserContext context, Map<String, String> pages, ArrayList<String> visited) {
        context.route("**/*", route -> {
            var request = route.request();
            if (!request.isNavigationRequest() || !pages.containsKey(request.url())) {
                route.abort();
                return;
            }
            visited.add(request.url());
            route.fulfill(new Route.FulfillOptions().setContentType("text/html; charset=utf-8")
                    .setBody("<!doctype html><meta charset=utf-8>" + pages.get(request.url())));
        });
    }

    private PullInput.Page runMooc(Optional<String> cursor) throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            var visited = new ArrayList<String>();
            fixture(context, Map.of(
                    ChromeTeachingReader.MOOC, BANNER + "<a href='/home.htm'>个人中心</a>",
                    ChromeTeachingReader.MOOC + "home.htm", BANNER + "<div>MOOC课程</div>"
                            + "<article><a href='/learn/demo'><span>合成力学</span></a><span>甲班</span></article>",
                    ChromeTeachingReader.MOOC + "learn/demo", BANNER + HEADING
                            + "<a href='/learn/demo?tid=1'>测验与作业</a>",
                    ChromeTeachingReader.MOOC + "learn/demo?tid=1", BANNER + HEADING + TASKS), visited);
            var binding = TeachingInputTest.MOOC;
            var input = new MoocInput(binding, b -> collect(context, b), CLOCK);
            var page = input.pull(binding.source(), cursor);
            assertEquals(4, visited.size());
            return page;
        }
    }

    @Test
    void restartAndDeadlines() throws Exception {
        var first = runMooc(Optional.empty());
        assertEquals(1, first.items().size());
        assertEquals("2027-01-02T00:15:00Z", first.items().getFirst().dueAt().orElseThrow().toString());
        assertEquals(first.items(), runMooc(first.nextCursor()).items());
    }

    @Test
    void rainLogOnly() throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            var visited = new ArrayList<String>();
            String start = ChromeTeachingReader.RAIN;
            String panel = "<div role='tab' aria-selected='true'>我听的课</div>"
                    + "<div role='tabpanel' aria-label='我听的课'><article><a href='/web/log/1'>"
                    + "<h2>合成力学</h2></a><span>甲班</span></article></div>";
            String lazy = """
                    <h3>学习日志</h3>
                    <div role="radiogroup"><div role="radio" aria-checked="true">课堂</div></div>
                    <section role="tabpanel">
                    <div>12-30 周三</div><div>09:00</div><h2 style="margin-top:1500px">模拟单元一</h2>
                    <div>已签到</div><div style="height:800px"></div>
                    </section>
                    <script>
                    window.addEventListener("scroll", () => {
                      document.querySelector("section").insertAdjacentHTML("beforeend",
                        "<div>07:54</div><h2>模拟单元二</h2><div>正在上课</div><div>没有更多了</div>");
                    }, {once:true});
                    </script>
                    """;
            fixture(context, Map.of(start, BANNER + panel, start + "/log/1", BANNER + HEADING + lazy), visited);
            var binding = TeachingInputTest.RAIN;
            var current = java.time.Clock.fixed(java.time.Instant.parse("2026-12-30T01:05:00Z"), CLOCK.getZone());
            var input = new YuketangInput(binding, b -> collect(context, b), current);
            var result = input.pull(binding.source(), Optional.empty());
            assertEquals(2, result.items().size());
            assertTrue(result.items().getFirst().body().contains("已签到"));
            assertTrue(result.items().getLast().body().contains("正在上课"));
            assertFalse(result.items().getLast().body().contains("已签到"));
            assertEquals(2, visited.size());
        }
    }

    @Test
    void refuseExpiredSessionWithoutClicking() throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            var visited = new ArrayList<String>();
            fixture(context, Map.of(ChromeTeachingReader.MOOC, BANNER + "<div role='dialog'>请重新登录</div>"
                    + "<a href='/home.htm'>个人中心</a>"), visited);
            var error = assertThrows(InputFailure.class, () -> collect(context, TeachingInputTest.MOOC));
            assertEquals(InputFailure.Reason.LOGIN_REQUIRED, error.reason());
            assertEquals(1, visited.size());
        }
    }

    @Test
    void wrongCardWrongAccountAndInvalidRows() throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            Page page = context.pages().getFirst();
            var binding = TeachingInputTest.RAIN;
            for (var cards : new String[]{CARD + CARD, CARD.replace("甲班", "乙班"),
                    "<article><h2>合成力学</h2></article><article>甲班</article>",
                    CARD.replace("</article>", "<button>进入课堂</button></article>")}) {
                page.setContent(BANNER + "<div role='tabpanel'>" + cards + "</div>");
                assertThrows(IllegalArgumentException.class,
                        () -> TeachingDom.courseCard(page.locator("[role=tabpanel]"), binding, false));
            }
            page.setContent(BANNER.replace("示例用户", "其他人") + "<div>示例用户</div>");
            assertThrows(IllegalArgumentException.class, () -> TeachingDom.verify(page, binding));
            page.setContent(BANNER + HEADING + LOG);
            assertEquals(2, TeachingDom.rain(page, binding).size());
            assertTrue(TeachingDom.complete(TeachingDom.logPanel(page, binding)));
            page.setContent(BANNER + HEADING + LOG.replace("没有更多了", "下一页"));
            assertFalse(TeachingDom.complete(TeachingDom.logPanel(page, binding)));
            page.setContent(BANNER + HEADING.replace("甲班", "乙班") + LOG);
            assertThrows(IllegalArgumentException.class, () -> TeachingDom.rain(page, binding));
            page.setContent(BANNER + HEADING + LOG.replace("已签到", "已签到<br>缺勤"));
            assertThrows(IllegalArgumentException.class, () -> TeachingDom.rain(page, binding));
            page.setContent(BANNER + HEADING + LOG.replace("12-30 周三", ""));
            assertThrows(IllegalArgumentException.class, () -> TeachingDom.rain(page, binding));
            page.setContent(BANNER + HEADING + TASKS.replace("互评", "提交"));
            assertThrows(IllegalArgumentException.class, () -> TeachingDom.mooc(page, TeachingInputTest.MOOC));
            page.setContent(BANNER + HEADING + "<h2>测验与作业</h2>");
            assertThrows(IllegalArgumentException.class, () -> TeachingDom.mooc(page, TeachingInputTest.MOOC));
        }
    }

    @Test
    void delayedPopupAndSameNamedTermsChooseOnlyTheActiveMatchingCard() throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            String site = ChromeTeachingReader.MOOC;
            var visited = new ArrayList<String>();
            var heading = "<section><h1>合成力学</h1><div>甲班</div></section>";
            fixture(context, Map.of(
                    site, BANNER + "<button onclick=\"setTimeout(()=>window.open('/home.htm'),180)\">我的课程</button>"
                            + "<a href='/home.htm'>个人中心</a>",
                    site + "home.htm", BANNER + "<div>MOOC课程（3）</div>"
                            + "<article><a href='/learn/old'>合成力学</a><div>甲班</div><span>学期已结束</span></article>"
                            + "<article><a href='/learn/wrong'>合成力学</a><div>乙班</div></article>"
                            + "<article><a target='_blank' href='/course/demo-1'>合成力学</a><div>甲班</div>"
                            + "<div>距离学期结束还有10天</div></article>",
                    site + "course/demo-1", BANNER + heading + "<a href='/learn/demo?tid=1'>测验与作业</a>",
                    site + "learn/demo?tid=1", BANNER + heading + TASKS), visited);
            var reader = new ChromeTeachingReader(directory);
            var view = reader.offline(context, TeachingInputTest.MOOC);
            assertEquals(1, view.rows().size());
            assertEquals(List.of(site, site + "home.htm", site + "course/demo-1", site + "learn/demo?tid=1"), visited);
            var stats = reader.diagnostics();
            assertEquals(Outcome.SUCCESS, stats.outcome());
            assertEquals(2, stats.count(POPUPS));
            assertEquals(3, stats.count(COURSE_TITLES));
            assertEquals(1, stats.count(INACTIVE_CARDS));
            assertEquals(1, stats.count(TARGET_CARDS));
            assertEquals(1, stats.count(DEADLINES));
            assertThrows(UnsupportedOperationException.class, () -> stats.counts().clear());
        }
    }

    @Test
    void spocSelectsOnlyExplicitSectionAndReadsSourceTasksWithUnpublishedBanner() throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            String site = ChromeTeachingReader.MOOC;
            var visited = new ArrayList<String>();
            String center = """
                    <div>MOOC课程</div>
                    <button role="tab" aria-selected="false" onclick="this.setAttribute('aria-selected','true');
                    document.querySelector('article').hidden=false">SPOC课程 (1)</button>
                    <article hidden><a href="/learn/demo">合成力学</a><span>甲班</span></article>
                    """;
            var menu = "<a role='menuitem' href='/learn/demo?tid=2'>测验与作业</a>";
            String list = """
                    <div>老师还没有发布测试和作业</div><div>源课程内容</div>
                    <section><h4>第一单元测验</h4><div>截止时间</div><div>2027-01-02 08:15</div>
                    <button onclick="throw Error()">开始作答</button></section>
                    <section><h4>第二单元作业</h4><div>提交截止时间：2027/01/03 08:15（北京时间）</div>
                    <div>互评截止时间：2027/01/06 08:15</div><span>未提交</span></section>
                    <section hidden><h4>隐藏单元作业</h4></section>
                    """;
            fixture(context, Map.of(site, BANNER + "<a href='/home.htm'>个人中心</a>",
                    site + "home.htm", BANNER + center, site + "learn/demo", BANNER + HEADING + menu,
                    site + "learn/demo?tid=2", BANNER + HEADING + menu + list), visited);
            var reader = new ChromeTeachingReader(directory, Section.SPOC, Set.of());
            var input = new MoocInput(TeachingInputTest.MOOC, binding -> reader.offline(context, binding), CLOCK);
            var result = input.pull(TeachingInputTest.MOOC.source(), Optional.empty());
            assertEquals(2, result.items().size());
            assertEquals("2027-01-02T00:15:00Z", result.items().getFirst().dueAt().orElseThrow().toString());
            assertEquals("2027-01-03T00:15:00Z", result.items().getLast().dueAt().orElseThrow().toString());
            assertEquals(2, reader.diagnostics().count(TASK_HEADINGS));
            assertEquals(2, reader.diagnostics().count(ROWS));
            assertEquals(4, visited.size());
        }
    }

    @Test
    void logUsesOnlyCheckedFilterAndVisiblePanelWithCombinedDateTime() throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            var visited = new ArrayList<String>();
            String home = ChromeTeachingReader.RAIN;
            String tabs = """
                    <button role="tab" aria-selected="false" onclick="this.setAttribute('aria-selected','true');
                    document.querySelector('article').hidden=false">我听的课</button>
                    <div role="tabpanel" aria-label="我听的课"><article hidden>
                    <a href="/v2/web/studentLog/123"><h2>合成力学</h2></a><span>甲班</span></article></div>
                    """;
            String log = """
                    <h3>学习日志</h3><div role="radiogroup">
                    <button role="radio" aria-checked="false" onclick="this.setAttribute('aria-checked','true');
                    document.querySelector('#empty').hidden=true;document.querySelector('#rows').hidden=false">课堂</button></div>
                    <section aria-label="学习日志"><div id="empty">老师还没有发布教学活动</div>
                    <div id="rows" hidden><div>12-30 周三 09:00</div><h2>资料回顾</h2>
                    <div>已签到</div><div>12-28</div><div>周一</div><div>07:54</div><h2>讨论课</h2>
                    <div>未签到</div><div>没有更多数据了</div></div></section>
                    <section hidden role="tabpanel"><h2>隐藏副本</h2></section>
                    """;
            fixture(context, Map.of(home, BANNER + tabs, "https://www.yuketang.cn/v2/web/studentLog/123",
                    BANNER + HEADING + log), visited);
            var reader = new ChromeTeachingReader(directory);
            var view = reader.offline(context, TeachingInputTest.RAIN);
            assertEquals(List.of("12-30 周三 09:00", "12-28 周一 07:54"),
                    view.rows().stream().map(TeachingReader.Row::time).toList());
            assertEquals(2, reader.diagnostics().count(LOG_HEADINGS));
            assertEquals(1, reader.diagnostics().count(END_MARKERS));
            assertEquals(2, visited.size());
        }
    }

    @Test
    void staticHostAndBlockedRequestsAreCountedWithoutLeakingPageData() throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            var reader = new ChromeTeachingReader(directory, Section.MOOC, Set.of("fixture.icourse163.org"));
            String site = ChromeTeachingReader.MOOC;
            var accepted = new ArrayList<String>();
            context.route("**/*", route -> {
                var request = route.request();
                accepted.add(request.url());
                if (request.url().equals(site)) {
                    route.fulfill(new Route.FulfillOptions().setContentType("text/html; charset=utf-8").setBody(
                            BANNER + "<script src='https://fixture.icourse163.org/static/template.js'></script>"
                            + "<img src='https://unapproved.invalid/a.png'><script>fetch('/api/send',{method:'POST'})"
                            + ".catch(()=>{});</script><a href='/home.htm'>个人中心</a>"));
                } else if (request.url().endsWith("template.js")) {
                    route.fulfill(new Route.FulfillOptions().setContentType("application/javascript").setBody(""));
                } else if (request.url().equals(site + "home.htm")) {
                    route.fulfill(new Route.FulfillOptions().setContentType("text/html; charset=utf-8")
                            .setBody(BANNER + "<div>MOOC课程</div><article><a href='/learn/x'>合成力学</a>"
                                    + "<span>甲班</span><strong>课程已结束</strong></article>"));
                } else {
                    route.abort();
                }
            });
            var failure = assertThrows(InputFailure.class, () -> reader.offline(context, TeachingInputTest.MOOC));
            assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
            var stats = reader.diagnostics();
            assertEquals(TeachingDiagnostics.Stage.COURSE_CARD, stats.stage());
            assertEquals(1, stats.count(INACTIVE_CARDS));
            assertEquals(0, stats.count(TARGET_CARDS));
            assertTrue(stats.count(BLOCKED_METHOD) >= 1);
            assertTrue(stats.count(BLOCKED_RESOURCE) >= 1);
            assertTrue(stats.count(STATIC_RESOURCES) >= 1);
            assertTrue(accepted.stream().noneMatch(url -> url.contains("send") || url.contains("unapproved")));
            assertEquals(Outcome.INVALID_DATA, stats.outcome());
            for (String privateText : List.of("示例用户", "合成力学", "甲班", "www.", "fixture.", directory.toString())) {
                assertFalse(stats.toString().contains(privateText));
            }
        }
    }
}
