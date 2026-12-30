package org.quietcampus.teaching;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Route;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.RawItem;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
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
    @TempDir Path workspace;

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
                    CARD.replace("<h2>合成力学", "<h2 aria-label='合成力学'>别的课程"),
                    CARD.replace("</article>", "<button>进入课堂</button></article>")}) {
                page.setContent(BANNER + "<div role='tabpanel'>" + cards + "</div>");
                assertThrows(IllegalArgumentException.class,
                        () -> TeachingDom.courseCard(page.locator("[role=tabpanel]"), binding, false));
            }
            page.setContent(BANNER.replace("示例用户", "其他人") + "<div>示例用户</div>");
            assertThrows(IllegalArgumentException.class, () -> TeachingDom.verify(page, binding));
            page.setContent("<header><span>示例用户</span><span>示例用户</span></header>");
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
    void signInOverlayAndIncompleteListCannotReuseTheRenderedRows() throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            Page page = context.pages().getFirst();
            var binding = TeachingInputTest.MOOC;
            for (String text : List.of("登录状态已失效", "请使用微信扫码", "登录后查看")) {
                page.setContent(BANNER + HEADING + TASKS + "<div aria-modal='true'>" + text + "</div>");
                assertEquals(InputFailure.Reason.LOGIN_REQUIRED,
                        assertThrows(InputFailure.class, () -> TeachingDom.verify(page, binding)).reason());
            }
            for (String more : List.of("<button aria-label='下一页'>›</button>", "<div>下拉加载更多</div>",
                    "<div>查看更多</div>", "<div>正在读取</div>", "<div aria-busy='true'>…</div>",
                    "<div>暂无任务</div>", "<div>老师还没有发布测试和作业</div>")) {
                page.setContent(BANNER + HEADING + TASKS + more);
                assertThrows(IllegalArgumentException.class, () -> TeachingDom.mooc(page, binding));
            }
            page.setContent(BANNER + HEADING + TASKS + "<div>网络异常</div>");
            assertEquals(InputFailure.Reason.UNAVAILABLE,
                    assertThrows(InputFailure.class, () -> TeachingDom.verify(page, binding)).reason());
            page.setContent(BANNER + HEADING + TASKS + "<div aria-modal='true'>正在切换账号</div>");
            assertThrows(IllegalArgumentException.class, () -> TeachingDom.verify(page, binding));
        }
    }

    @Test
    void aTransientSignInPromptDoesNotAuthorizeTheRenderedLinkBehindIt() throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            var visited = new ArrayList<String>();
            String site = ChromeTeachingReader.MOOC;
            String loading = """
                    <a href="/home.htm?userId=2">个人中心</a><div role="dialog">请先登录</div>
                    <script>
                    setTimeout(() => {
                      document.querySelector('a').setAttribute('href', '/home.htm');
                      document.querySelector('[role=dialog]').remove();
                    }, 350);
                    </script>
                    """;
            fixture(context, Map.of(site, BANNER + loading, site + "home.htm", BANNER + "<div>MOOC课程</div>"
                            + "<article><a href='/learn/demo'>合成力学</a><span>甲班</span></article>",
                    site + "learn/demo", BANNER + HEADING + "<a href='/learn/demo?tid=1'>测验与作业</a>",
                    site + "learn/demo?tid=1", BANNER + HEADING + TASKS), visited);
            var reader = new ChromeTeachingReader(directory);
            var review = TeachingReview.read(TeachingInputTest.MOOC, b -> reader.offline(context, b),
                    CLOCK, Optional.empty());
            assertEquals(1, review.counts().assignments());
            assertEquals(List.of(site, site + "home.htm", site + "learn/demo", site + "learn/demo?tid=1"), visited);
        }
    }

    @Test
    void typeBadgesDoNotCollapseDifferentTitlesWithTheSameDeadline() throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            var page = context.pages().getFirst();
            var binding = TeachingInputTest.MOOC;
            String card = "<article><div>作业</div><h3>%s</h3><div>截止时间：2027/01/02 10:00</div></article>";
            page.setContent("<header>示例用户</header>" + HEADING
                    + "<div role='progressbar' aria-label='课程进度' aria-valuenow='30'>30%</div>"
                    + "<h2>测验与作业</h2>" + card.formatted("斜面实验") + card.formatted("自由落体实验"));
            TeachingDom.verify(page, binding);
            var review = TeachingReview.read(binding,
                    b -> new TeachingReader.View(b, TeachingDom.mooc(page, b)), CLOCK, Optional.empty());
            assertEquals(2, review.counts().assignments());
            var first = review.page().items().getFirst();
            var last = review.page().items().getLast();
            assertTrue(first.title().contains("斜面实验"));
            assertTrue(last.title().contains("自由落体实验"));
            assertNotEquals(first.key(), last.key());
            assertEquals(first.dueAt(), last.dueAt());
        }
    }

    @Test
    void peerReviewEvidenceCannotSetPersonalSubmissionOrItsDeadline() throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            var page = context.pages().getFirst();
            var binding = TeachingInputTest.MOOC;
            String prefix = BANNER + HEADING + "<h2>测验与作业</h2><article><h3>第一周作业</h3>";
            for (String detail : List.of("<div>互评</div><div>截止时间：2027/01/09 08:15</div>",
                    "<div>学生互评截止时间：2027/01/09 08:15</div>",
                    "<div>互评截止时间：2027/01/09 08:15</div>")) {
                page.setContent(prefix + detail + "</article>");
                assertThrows(IllegalArgumentException.class, () -> TeachingDom.mooc(page, binding));
                page.setContent(prefix + "<div>提交截止时间：2027/01/02 08:15</div>"
                        + detail + "<div>已完成</div></article>");
                var row = TeachingDom.mooc(page, binding).getFirst();
                assertEquals("2027/01/02 08:15", row.time());
                assertNotEquals("已完成", row.status());
            }
        }
    }

    @Test
    void courseSectionCannotUseAnotherSectionsVisibleCard() throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            String site = ChromeTeachingReader.MOOC;
            String center = """
                    <button role="tab" aria-selected="true" aria-controls="primary">MOOC课程</button>
                    <button role="tab" aria-selected="false" aria-controls="other">SPOC课程</button>
                    <section id="primary" role="tabpanel"><article><a href="/learn/term">合成力学</a>
                    <span>乙班</span></article></section>
                    <section id="other" role="tabpanel"><article><a href="/learn/demo">合成力学</a>
                    <span>甲班</span></article></section>
                    """;
            var visited = new ArrayList<String>();
            fixture(context, Map.of(site, BANNER + "<a href='/home.htm'>个人中心</a>",
                    site + "home.htm", BANNER + center,
                    site + "learn/demo", BANNER + HEADING + "<a href='/learn/demo?tid=2'>测验与作业</a>",
                    site + "learn/demo?tid=2", BANNER + HEADING + TASKS), visited);
            var reader = new ChromeTeachingReader(directory);
            var failure = assertThrows(InputFailure.class, () -> reader.offline(context, TeachingInputTest.MOOC));
            assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
            assertEquals(List.of(site, site + "home.htm"), visited);
        }
    }

    @Test
    void lessonStateMustBelongToTheLessonAndNotToAnotherActivity() throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            var page = context.pages().getFirst();
            var binding = TeachingInputTest.RAIN;
            String prefix = BANNER + HEADING + LOG.substring(0, LOG.indexOf("<div>12-30"));
            String suffix = "<div>没有更多了</div></section>";
            for (var rows : List.of(
                    "<article>12-30 周三 07:54<h2>讨论课</h2></article><aside>正在上课</aside>",
                    "<article>12-30 周三 07:54<h2>讨论课</h2><aside>正在上课</aside></article>",
                    "<div>12-30 周三 07:54</div><h2>讨论课</h2><aside>正在上课</aside>",
                    "<div>12-30 周三 07:54</div><h2>讨论课</h2><div>暂无课堂</div><div>正在上课</div>",
                    "<article>12-30 周三 07:54<h2>讨论课</h2><div>作业截止时间：2027/01/02 08:15</div>"
                            + "<div>正在上课</div></article>",
                    "<div>12-30 周三 07:54</div><h2>模拟小测</h2><div>已交卷</div>")) {
                page.setContent(prefix + rows + suffix);
                assertThrows(IllegalArgumentException.class, () -> TeachingDom.rain(page, binding));
            }
            for (var stalePanel : List.of(LOG.replace("role=\"tabpanel\"", "role=\"tabpanel\" aria-label=\"试卷\""),
                    LOG.replace("aria-checked=\"true\"", "aria-checked=\"true\" aria-controls=\"other\""),
                    LOG.replace("课堂</div>", "课堂</div><div role='radio' aria-checked='true'>试卷</div>"))) {
                page.setContent(BANNER + HEADING + stalePanel);
                assertThrows(IllegalArgumentException.class, () -> TeachingDom.rain(page, binding));
            }
        }
    }

    @Test
    void twelveTasksWaitForTheCompleteListWithoutOpeningAnAnswerOrStartingAnAttempt() throws Exception {
        var first = readDailyCourse(Optional.empty());
        assertEquals(new TeachingReview.Counts(6, 6, 0, 6, 3, 3, 0, 0, 0), first.counts());
        var afterRestart = readDailyCourse(first.page().nextCursor());
        assertEquals(new TeachingReview.Comparison(0, 0, 12, 0), afterRestart.compareWith(first));
        assertEquals(first.page().items(), afterRestart.page().items());
        assertEquals(Instant.parse("2027-01-02T09:21:30Z"), first.tasks().getFirst().item().dueAt().orElseThrow());
        var source = TeachingInputTest.MOOC.source();
        var afternoon = Clock.fixed(Instant.parse("2027-01-02T08:00:00Z"), TeachingInput.BEIJING);
        try (var flow = new TeachingFlow(workspace, afternoon)) {
            flow.commit(source, flow.db.inbox().state(source), first.page());
            var view = flow.project(source, true);
            assertEquals(12, flow.db.health().items());
            assertEquals(6, flow.db.health().tasks());
            assertEquals(3, view.daily().today().size());
            assertEquals(3, view.plan().urgent().size());
            assertEquals(3, view.plan().deferred().size());
            var saved = flow.tasks();
            flow.reopen();
            flow.commit(source, flow.db.inbox().state(source), afterRestart.page());
            assertEquals(0, flow.project(source, true).changed());
            assertEquals(saved, flow.tasks());
            assertEquals(6, flow.db.health().evidence());
        }
    }

    private TeachingReview readDailyCourse(Optional<String> cursor) throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            var visited = new ArrayList<String>();
            String site = ChromeTeachingReader.MOOC;
            String center = """
                    <button role="tab" aria-selected="true" aria-controls="courses">MOOC课程（2）</button>
                    <div id="courses" role="tabpanel"><article><a href="/learn/old">合成力学</a>
                    <span>乙班</span></article><article><a href="/learn/current">合成力学</a>
                    <span>甲班</span></article></div>
                    """;
            StringBuilder cards = new StringBuilder();
            for (int unit = 1; unit <= 6; unit++) {
                cards.append("""
                        <article><h3>第%d周小测</h3><div>截止时间：</div>
                        <div>2027年1月2日</div><div>17:21:30</div><div>%s</div>
                        <button onclick="document.body.id='attempted'">开始答题</button></article>
                        <article><h3>第%d周作业</h3><div>作业提交阶段</div>
                        <div>提交截止时间：2027-1-3 18:00</div><div>%s</div>
                        <div>学生互评阶段</div><div>截止时间：2027-1-4 20:00</div>
                        <button onclick="document.body.id='attempted'">前往作答</button></article>
                        """.formatted(unit, unit <= 3 ? "已交卷" : "提交阶段",
                        unit, unit <= 3 ? "已提交" : "未提交"));
            }
            String taskList = """
                    <h2>测验与作业</h2><div id="content" aria-busy="true">
                    <article><h3>旧作业</h3><div>截止时间：2026-01-01 12:00</div></article>
                    <div>正在读取</div></div>
                    <template id="fresh">%s</template>
                    <script>
                    setTimeout(() => {
                      const list = document.getElementById('content');
                      list.replaceChildren(document.getElementById('fresh').content.cloneNode(true));
                      list.setAttribute('aria-busy', 'false');
                    }, 400);
                    </script>
                    """.formatted(cards);
            fixture(context, Map.of(site, BANNER + "<a href='/home.htm'>个人中心</a>",
                    site + "home.htm", BANNER + center,
                    site + "learn/current", BANNER + HEADING + "<a href='/learn/current?tid=7'>测验与作业</a>",
                    site + "learn/current?tid=7", BANNER + HEADING + taskList), visited);
            var reader = new ChromeTeachingReader(directory);
            var result = TeachingReview.read(TeachingInputTest.MOOC, b -> reader.offline(context, b), CLOCK, cursor);
            assertEquals(List.of(site, site + "home.htm", site + "learn/current", site + "learn/current?tid=7"),
                    visited);
            assertEquals(12, reader.diagnostics().count(DEADLINES));
            assertEquals(12, reader.diagnostics().count(ROWS));
            assertEquals(0, context.pages().getFirst().locator("#attempted").count());
            return result;
        }
    }

    @Test
    void thirtyClassroomLogsAcrossTwoScreensProduceOneCurrentHintWithoutEntering() throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            var visited = new ArrayList<String>();
            String home = ChromeTeachingReader.RAIN;
            String tabs = """
                    <div role="tab" aria-selected="true">我听的课</div>
                    <div role="tabpanel" aria-label="我听的课">
                    <article><a href="/web/study-log/77"><h2>合成力学</h2></a><span>甲班</span></article></div>
                    """;
            StringBuilder initial = new StringBuilder();
            StringBuilder extra = new StringBuilder();
            var date = LocalDate.of(2026, 12, 30);
            for (int i = 0; i < 30; i++) {
                boolean inherited = i > 0 && i % 8 == 0;
                if (i > 0 && !inherited) date = date.minusDays(1);
                String day = inherited ? "" : date.getMonthValue() + "-" + date.getDayOfMonth()
                        + " 周" + "一二三四五六日".charAt(date.getDayOfWeek().getValue() - 1) + " ";
                (i < 20 ? initial : extra).append("""
                        <article style="min-height:100px"><div>%s%s</div><h2>讨论课%d</h2>
                        <div onclick="document.body.id='attempted'">%s</div></article>
                        """.formatted(day, inherited ? "07:00" : "07:54", i, i == 0 ? "正在上课" : "已签到"));
            }
            String log = """
                    <h3>学习日志</h3>
                    <div role="radiogroup"><div role="radio" aria-checked="true">课堂</div></div>
                    <section role="tabpanel">%s</section>
                    <template id="more">%s<div>没有更多数据了</div></template>
                    <script>
                    window.addEventListener('scroll', () => {
                      document.querySelector('section').append(document.querySelector('#more').content.cloneNode(true));
                    }, {once:true});
                    </script>
                    """.formatted(initial, extra);
            fixture(context, Map.of(home, BANNER + tabs, home + "/study-log/77", BANNER + HEADING + log), visited);
            var clock = Clock.fixed(Instant.parse("2026-12-29T23:56:19Z"), CLOCK.getZone());
            var reader = new ChromeTeachingReader(directory);
            var review = TeachingReview.read(TeachingInputTest.RAIN, b -> reader.offline(context, b), clock,
                    Optional.empty());
            assertEquals(List.of(home, home + "/study-log/77"), visited);
            assertEquals(30, review.counts().lessons());
            assertTrue(review.tasks().isEmpty());
            assertEquals("讨论课0", review.currentLesson().orElseThrow().item().title());
            assertEquals(1, reader.diagnostics().count(SCROLLS));
            assertEquals(1, reader.diagnostics().count(END_MARKERS));
            assertEquals(0, context.pages().getFirst().locator("#attempted").count());
            var source = TeachingInputTest.RAIN.source();
            try (var flow = new TeachingFlow(workspace, clock)) {
                flow.commit(source, flow.db.inbox().state(source), review.page());
                flow.reopen();
                var projected = flow.project(source, true);
                assertEquals(30, projected.selection().lessons().size());
                assertEquals(0, projected.daily().counts().total());
                assertTrue(projected.plan().urgent().isEmpty());
                assertTrue(flow.tasks().isEmpty());
            }
        }
    }

    @Test
    void selectedVisibleTableProducesRainAssignmentsAndQuizzesWithoutVisitingAnyActivity() throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            var visited = new ArrayList<String>();
            context.route("**/*", route -> {
                visited.add(route.request().method());
                route.abort();
            });
            var page = context.pages().getFirst();
            page.setContent("""
                    <table>
                    <tr><th>雨课堂</th><th>示例用户</th><th>合成力学</th><th>甲班</th></tr>
                    <tr><td>小测</td><td>第一章复习</td><td>2027-1-1 15:45</td><td>未交卷</td></tr>
                    <tr><td>作业</td><td>实验报告</td><td>2027/01/03</td><td>未知</td></tr>
                    <tr hidden><td>作业</td><td>隐藏副本</td><td>2027/01/01</td><td>已完成</td></tr>
                    <tr><td>课后试卷</td><td>模拟练习</td><td>2026/12/31 21:00</td><td>已交卷</td></tr>
                    </table>
                    <div>正在上课</div><button onclick="document.body.id='attempted'">开始答题</button>
                    """);
            var parser = new VisibleTaskImport(binding(VisibleTaskImport.YUKETANG), CLOCK);
            var review = parser.review(page.locator("table").innerText(), Optional.empty());
            assertEquals(new TeachingReview.Counts(1, 2, 0, 1, 1, 1, 0, 1, 1), review.counts());
            assertEquals(RawItem.Kind.QUIZ, review.tasks().getFirst().item().kind());
            assertTrue(review.currentLesson().isEmpty());
            assertTrue(visited.isEmpty());
            assertEquals("about:blank", page.url());
            assertEquals(0, page.locator("#attempted").count());
            var source = binding(VisibleTaskImport.YUKETANG).source();
            try (var flow = new TeachingFlow(workspace, CLOCK.withZone(TeachingInput.BEIJING))) {
                flow.commit(source, flow.db.inbox().state(source), review.page());
                var view = flow.project(source, true);
                assertEquals(3, flow.db.health().items());
                assertEquals(2, flow.db.health().tasks());
                assertEquals(1, view.daily().confirmation().size());
                assertEquals(1, view.daily().today().size());
                assertEquals(2, view.plan().deferred().size());
                flow.reopen();
                assertEquals(0, flow.project(source, true).changed());
            }
        }
    }

    @Test
    void aClassroomActionOnTheParentLinkIsRejectedBeforeTheClick() throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            String home = ChromeTeachingReader.RAIN;
            var visited = new ArrayList<String>();
            String tabs = """
                    <div role="tab" aria-selected="true">我听的课</div>
                    <div role="tabpanel" aria-label="我听的课">
                    <article><a href="/web/log/1" aria-label="进入课堂"><h2>合成力学</h2></a>
                    <span>甲班</span></article></div>
                    """;
            fixture(context, Map.of(home, BANNER + tabs, home + "/log/1", BANNER + HEADING + LOG), visited);
            var reader = new ChromeTeachingReader(directory);
            var failure = assertThrows(InputFailure.class, () -> reader.offline(context, TeachingInputTest.RAIN));
            assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
            assertEquals(List.of(home), visited);
        }
    }

    @Test
    void explicitlyEmptyCoursePageDoesNotCreateAnEmptySuccessOrAdvanceTheSavedCursor() throws Exception {
        try (var driver = driver();
             var context = driver.chromium().launchPersistentContext(directory, options().setOffline(true))) {
            var saved = read(Optional.empty(), FIRST);
            var visited = new ArrayList<String>();
            String site = ChromeTeachingReader.MOOC;
            fixture(context, Map.of(site, BANNER + "<a href='/home.htm'>个人中心</a>",
                    site + "home.htm", BANNER + "<div>MOOC课程</div>"
                            + "<article><a href='/learn/demo'>合成力学</a><span>甲班</span></article>",
                    site + "learn/demo", BANNER + HEADING + "<a href='/learn/demo?tid=1'>测验与作业</a>",
                    site + "learn/demo?tid=1", BANNER + HEADING + "<h2>测验与作业</h2><span>暂无作业</span>"), visited);
            var reader = new ChromeTeachingReader(directory);
            var error = assertThrows(InputFailure.class, () -> TeachingReview.read(TeachingInputTest.MOOC,
                    b -> reader.offline(context, b), CLOCK, saved.nextCursor()));
            assertEquals(InputFailure.Reason.INVALID_DATA, error.reason());
            assertEquals(TeachingDiagnostics.Stage.TASK_LIST, reader.diagnostics().stage());
            assertEquals(0, reader.diagnostics().count(ARTICLES));
            assertEquals(4, visited.size());
            assertEquals(saved.items(), read(saved.nextCursor(), FIRST).items());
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
