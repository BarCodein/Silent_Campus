package org.quietcampus.mooc;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Route;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.CourseConnector.Selection;
import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.time.Duration;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.mooc.MoocAssistedCheckTest.*;

class MoocOwnerListTest {
    private static final SourceKey SOURCE = new SourceKey("mooc", "courses", "mooc");
    private static final String HOME = "https://www.icourse163.org/";
    private static final String CENTER = HOME + "home.htm?userId=1";
    private static final String LIST = HOME + "mooc/learn/sample-2/assessments?tid=7";
    private static final String PANEL = HOME + ENROLLMENT.substring(1);
    private static final String HEADER = """
            <script>window.webUser={id:1}</script><h1>合成近代物理</h1>
            <a href="/never">测验与作业</a><h2>测验与作业</h2>
            """;
    private static final String DIRECTORY = """
            <script>window.webUser={id:1,nickName:'合成本人'}</script>
            <h2>合成本人</h2><button aria-selected=true aria-controls=list>MOOC课程</button>
            <main id=list>%s</main>
            <script>window.loaded=fetch('%s',{method:'POST'}).then(r => r.json())</script>
            """.formatted(enrolledPanel(), ENROLLMENT);
    private static final List<String> STAGES = List.of("HOME_READY", "DIRECTORY_READY", "LIST_READY");
    @TempDir Path profile;
    private final List<String> prompts = new CopyOnWriteArrayList<>();
    private final List<String> signals = new CopyOnWriteArrayList<>();
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private Page center;
    private String record = RECORD;
    private String html = HEADER + rows();
    private String address = LIST;
    private String home = "<button>我的课程</button>";
    private String cancel = "";
    private String directory = DIRECTORY;

    private static String rows() {
        var blocks = new StringBuilder();
        for (int week = 1; week <= 6; week++) {
            String due = "<p>截止时间：2026/12/0" + week + " 08:00</p>";
            blocks.append("<section><h3>第").append(week).append("周</h3>");
            for (boolean quiz : new boolean[]{true, false}) {
                String type = quiz ? "quiz" : "homework";
                String title = quiz ? "单元测验" : week < 5 ? "单元作业" : "综合作业";
                blocks.append("<article data-").append(type).append("-id=").append(week).append(">")
                        .append("<h4>第").append(week).append("周 ").append(title).append("</h4>")
                        .append(due).append("<button aria-expanded=false>展开详情</button></article>");
            }
            blocks.append("</section>");
        }
        return blocks.toString();
    }

    private void serve(Route route) {
        String url = route.request().url();
        requests.add(url);
        String body;
        if (url.equals(HOME)) body = home;
        else if (url.equals(CENTER)) body = directory;
        else if (url.equals(PANEL)) body = "{\"code\":0,\"result\":{\"list\":[" + record + "]}}";
        else if (url.equals(address)) body = html;
        else throw new AssertionError("Unexpected synthetic navigation");
        route.fulfill(new Route.FulfillOptions().setContentType(url.equals(PANEL)
                ? "application/json" : "text/html; charset=utf-8").setBody(body));
    }

    private boolean arrive(String stage, BrowserContext browser) {
        assertEquals(STAGES.get(prompts.size()), stage);
        prompts.add(stage);
        if (stage.equals(cancel)) return false;
        switch (stage) {
            case "HOME_READY" -> {
                assertTrue(requests.isEmpty());
                browser.newPage().navigate(HOME);
            }
            case "DIRECTORY_READY" -> {
                center = browser.newPage();
                center.navigate(CENTER + "#/home/course");
                center.evaluate("window.loaded.then(() => true)");
            }
            case "LIST_READY" -> {
                assertEquals(List.of(HOME, CENTER, PANEL), requests);
                var list = center.waitForPopup(() -> center.evaluate("url => {window.open(url)}", address));
                list.waitForLoadState();
            }
            default -> throw new AssertionError();
        }
        return true;
    }

    private Selection selection(MoocOwnerList.Result prior) {
        var previous = Optional.ofNullable(prior).map(MoocOwnerList.Result::match);
        return new Selection(profile, "mooc", previous.map(m -> m.course()).orElse("近代物理"),
                previous.map(m -> m.group()), previous.map(m -> m.accountLabel()),
                Samples.CLOCK.withZone(ZoneId.of("Asia/Shanghai")), Duration.ofSeconds(30));
    }

    private MoocOwnerList.Result read(MoocOwnerList.Result prior) throws Exception {
        prompts.clear();
        signals.clear();
        requests.clear();
        center = null;
        try {
            return MoocOwnerList.readInWindow(selection(prior), SOURCE,
                    prior == null ? Optional.empty() : prior.page().nextCursor(),
                    (key, count) -> signals.add(key + "=" + count),
                    () -> MoocBrowser.ownerList(this::serve, this::arrive));
        } finally {
            assertEquals(1, Collections.frequency(signals, "LAUNCH=1"));
            assertEquals(1, Collections.frequency(signals, "CLOSE=1"));
            if (center != null) assertTrue(center.isClosed());
            assertTrue(signals.stream().allMatch(s -> s.matches("[A-Z0-9_]+=[0-9]+")));
        }
    }

    @Test void oneWindowYieldsTheCompletePageThenRejectsAMissingRow() throws Exception {
        // The new assessments view can show two labels without semantic link/heading roles.
        html = HEADER.replace("<a href=\"/never\">", "<span>").replace("</a>", "</span>")
                .replace("h2>", "div>") + rows().replace(" aria-expanded=false", "");
        var first = read(null);
        assertEquals(STAGES, prompts);
        assertEquals(List.of(HOME, CENTER, PANEL, LIST), requests);
        assertEquals("MoocOwnerList.Result[redacted]", first.toString());
        assertTrue(first.match().group().startsWith("2026-09-01 至 2027-01-01 · 开课 "));
        assertFalse(first.page().hasMore());
        assertTrue(first.page().nextCursor().isPresent());
        var items = first.page().items();
        assertEquals(12, items.size());
        assertEquals(6, items.stream().filter(i -> i.kind() == RawItem.Kind.QUIZ).count());
        assertEquals(6, items.stream().filter(i -> i.kind() == RawItem.Kind.ASSIGNMENT).count());
        assertEquals(10, items.stream().filter(i -> i.title().contains("单元")).count());
        assertTrue(items.stream().allMatch(i -> i.key().source().equals(SOURCE) && i.revision() == 1
                && i.progress() == RawItem.Progress.UNKNOWN && i.dueAt().isPresent()));
        html = html.replaceFirst("<article.*?</article>", "");
        assertThrows(InputFailure.class, () -> read(first));
        assertEquals(STAGES, prompts);
    }

    @Test void repeatedCourseCaptionNeedsTheSameCourseInTheDocumentTitle() throws Exception {
        String duplicate = HEADER + "<span>合成近代物理</span>" + rows();
        html = "<title>合成近代物理_中国大学MOOC</title>" + duplicate;
        var first = read(null);
        assertEquals(12, first.page().items().size());
        assertEquals(first, read(first));
        html = "<title>合成近代物理实验_中国大学MOOC</title>" + duplicate;
        assertThrows(InputFailure.class, () -> read(first));
        html = duplicate;
        assertThrows(InputFailure.class, () -> read(first));
    }

    private CourseConnector.Session background(MoocOwnerList.Result prior) throws InputFailure {
        var match = prior.match();
        var binding = new CourseConnector.Binding(SOURCE, "mooc", match.course(), match.group(),
                Set.of(CourseConnector.Access.TASKS, CourseConnector.Access.PREVIEW));
        var connector = MoocConnector.forWorkspace((key, n) -> signals.add(key + "=" + n), this::serve);
        home = "<button onclick=\"window.open('" + CENTER + "#/home/course')\">我的课程</button>";
        requests.clear();
        prompts.clear();
        return connector.open(new CourseConnector.Context(profile, match.accountLabel(), List.of(binding),
                selection(prior).clock(), Duration.ofSeconds(30)));
    }

    @Test void thirdWeekOnlyReportsBoundDetailsAndCannotStart() throws Exception {
        var prior = read(null);
        var items = prior.page().items();
        var selected = items.stream().filter(i -> i.title().equals("第3周 单元测验")).findFirst().orElseThrow();
        var assignment = items.stream().filter(i -> i.title().equals("第3周 单元作业")).findFirst().orElseThrow();
        var match = prior.match();
        var access = Set.of(CourseConnector.Access.TASKS, CourseConnector.Access.PREVIEW);
        var binding = new CourseConnector.Binding(SOURCE, "mooc", match.course(), match.group(), access);
        var other = new CourseConnector.Binding(SOURCE, "mooc", "合成其他课", match.group(), access);
        var context = new CourseConnector.Context(profile, match.accountLabel(), List.of(binding),
                selection(prior).clock(), Duration.ofSeconds(30));
        var wrong = new CourseConnector.Context(profile, match.accountLabel(), List.of(other),
                selection(prior).clock(), Duration.ofSeconds(30));
        requests.clear();
        assertThrows(InputFailure.class, () -> MoocExercise.open(wrong, selected, (k,v) -> fail(), this::serve));
        assertThrows(InputFailure.class, () -> MoocExercise.open(context, assignment, (k,v) -> fail(), this::serve));
        var second = items.stream().filter(i -> i.title().equals("第2周 单元测验")).findFirst().orElseThrow();
        assertThrows(InputFailure.class, () -> MoocExercise.open(context, second, (k,v) -> fail(), this::serve, true));
        assertTrue(requests.isEmpty());
        home = "<button onclick=\"window.open('" + CENTER + "#/home/course')\">我的课程</button>";
        html += """
                <script>
                let b=document.querySelector('article[data-quiz-id="3"] button');
                b.onclick=()=>{b.outerHTML='<p>有效提交次数 0/2 截止后不计分</p><a href="/forbidden">前往作答</a>'};
                </script>
                """;
        var recording = new ArrayList<String>();
        try (var status = MoocExercise.open(context, selected, (k,v) -> recording.add(k + "=" + v), this::serve)) {
            assertTrue(recording.containsAll(List.of("ATTEMPTS_KNOWN=1", "USED=0", "TOTAL=2", "REMAINING=2",
                    "SCORE_KNOWN=1", "NO_SCORE_HINT=1", "DETAIL_VERIFIED=1")));
            assertTrue(status.supportedActions().isEmpty());
            assertTrue(status.locate(selected).isEmpty());
            assertThrows(InputFailure.class, () -> status.begin(() -> fail()));
            var request = new ActionOutput.Request(UUID.randomUUID(), selected.key(), "mooc.quiz.submit", Map.of());
            assertEquals(ActionOutput.Outcome.REJECTED, status.execute(request));
        }
        assertEquals(List.of(HOME, CENTER, PANEL, LIST), requests);
    }

    @Test void thirdWeekAndScoringRequireExplicitEvidence() throws Exception {
        for (String title : List.of("第三周 单元测试", "第３周：单元测验", "第 3 周　单元 测试"))
            assertTrue(MoocExercise.thirdWeek(title));
        for (String title : List.of("第十三周单元测验", "第3周单元作业", "第3周单元测试补考", "第二周单元测验"))
            assertFalse(MoocExercise.thirdWeek(title));
        assertEquals(-1, MoocExercise.Details.parse("测验已关闭").used());
        assertEquals(MoocExercise.Scoring.UNGRADED, MoocExercise.scoring("不再计入课程总成绩"));
        assertEquals(MoocExercise.Scoring.GRADED, MoocExercise.scoring("本次计入课程成绩"));
        for (String hint : List.of("已截止", "不计入排名", "不计分，仍计分", "是否计入成绩"))
            assertEquals(MoocExercise.Scoring.UNKNOWN, MoocExercise.scoring(hint));
        for (String hint : List.of("限时", "倒计时", "已有草稿", "诚信声明", "签署", "仍计分", "将计入总分", "继续作答")) {
            String visible = "有效提交次数 1/2 截止后不计分 " + hint;
            assertFalse(MoocExercise.thirdEligible(MoocExercise.Details.parse(visible), visible));
        }
    }

    @Test void gradedEligibilityIgnoresDeclarationButKeepsDraftAndTimerGuards() {
        var clean = new MoocExercise.Details(0, 2, false, false, false, false);
        assertTrue(MoocExercise.gradedEligible(clean, "有效提交次数 0/2 独立完成"));
        assertTrue(MoocExercise.gradedEligible(clean, "有效提交次数 0/2 我承诺诚信作答"));
        assertTrue(MoocExercise.gradedEligible(
                new MoocExercise.Details(0, 2, false, false, false, true), "有效提交次数 0/2 诚信声明"));
        assertFalse(MoocExercise.gradedEligible(clean, "有效提交次数 0/2 已保存"));
        assertFalse(MoocExercise.gradedEligible(clean, "有效提交次数 0/2 开始计时"));
        assertFalse(MoocExercise.gradedEligible(
                new MoocExercise.Details(0, 2, false, true, false, false), "有效提交次数 0/2"));
        assertFalse(MoocExercise.gradedEligible(
                new MoocExercise.Details(1, 2, false, false, false, false), "有效提交次数 1/2"));
    }

    @Test void gradedRecoveryRejectsResetAndDraftStates() {
        var clean = new MoocExercise.Details(0, 2, false, false, false, false);
        assertTrue(MoocExercise.gradedResumeEligible(clean, "有效提交次数 0/2 继续作答"));
        assertTrue(MoocExercise.gradedResumeEligible(clean, "有效提交次数 0/2 已作答"));
        assertTrue(MoocExercise.gradedResumeEligible(clean, "有效提交次数 0/2 前往作答"));
        assertFalse(MoocExercise.gradedResumeEligible(clean, "有效提交次数 0/2 重新作答"));
        assertFalse(MoocExercise.gradedResumeEligible(clean, "有效提交次数 0/2 已保存"));
        assertFalse(MoocExercise.gradedResumeEligible(
                new MoocExercise.Details(0, 2, false, true, false, false), "有效提交次数 0/2 继续作答"));
    }

    @Test void exerciseIsExplicitAndDoesNotTurnOldHistoryIntoAReceipt() throws Exception {
        exerciseLifecycle(2);
    }

    @Test void thirdWeekNeedsAnExplicitAttemptAndFreshReceipt() throws Exception {
        exerciseLifecycle(3);
    }

    @Test void introductionStopsBeforeTheSecondButtonWithoutTimingOut() throws Exception {
        exerciseLifecycle(3, true);
    }

    @Test void ownerCanEnterThePaperWithoutDelegatingAnAttempt() throws Exception {
        var prior = read(null);
        try (var unused = background(prior)) {
            assertTrue(requests.isEmpty());
        }
        var selected = prior.page().items().stream().filter(i -> i.title().equals("第3周 单元测验"))
                .findFirst().orElseThrow();
        var match = prior.match();
        var binding = new CourseConnector.Binding(SOURCE, "mooc", match.course(), match.group(),
                Set.of(CourseConnector.Access.TASKS, CourseConnector.Access.PREVIEW));
        var context = new CourseConnector.Context(profile, match.accountLabel(), List.of(binding),
                selection(prior).clock(), Duration.ofSeconds(30));
        html += """
                <script>
                let b=document.querySelector('article[data-quiz-id="3"] button');
                b.onclick=()=>{b.outerHTML='<p>有效提交次数 1/2 截止后不计分</p><a target="_blank" rel=opener href="/attempt">前往作答</a>'};
                </script>
                """;
        var events = new ArrayList<String>();
        var list = new Page[1];
        var quiz = new Page[1];
        MoocExercise.observeThirdWeekEntry(context, selected, (key, count) -> {
            events.add(key);
            if (key.equals("OWNER_READY")) {
                assertNotNull(list[0]);
                list[0].getByText("前往作答").click();
            }
            if (key.equals("OWNER_START_READY")) {
                quiz[0] = list[0].context().pages().getLast();
                assertTrue(quiz[0].locator("#pledge").isChecked());
                assertEquals(0, quiz[0].locator("input[type=radio]").count());
                quiz[0].getByText("开始测验").click();
            }
            if (key.equals("OWNER_PAPER_VISIBLE")) {
                assertEquals(0, quiz[0].locator(":checked").count());
                assertEquals(1, quiz[0].evaluate("window.starts"));
            }
        }, () -> {}, route -> {
            if (route.request().url().equals(address)) list[0] = route.request().frame().page();
            if (!route.request().url().equals(HOME + "attempt")) { serve(route); return; }
            route.fulfill(new Route.FulfillOptions().setContentType("text/html; charset=utf-8").setBody("""
                    <script>window.webUser={id:1}; window.starts=0</script><h1>第3周 单元测验</h1>
                    <main>取最高得分作为最终成绩
                    <label><input id=pledge type=checkbox checked>我保证独立完成</label>
                    <button>开始测验</button></main>
                    <script>
                    document.querySelector('button').onclick=()=>{
                        window.starts++;
                        document.querySelector('main').innerHTML='<div class="j-title j-richTxt">合成题干</div>'
                            +'<ul><li><input type=radio>甲</li><li><input type=radio>乙</li></ul><button>提交</button>';
                    };
                    </script>
                    """));
        });
        assertTrue(events.containsAll(List.of("OWNER_CLICK", "OWNER_INTRO_PLEDGE_AND_GRADE",
                "OWNER_START_READY", "OWNER_START_CLICK", "OWNER_PAPER_VISIBLE", "CLOSE")));
        assertTrue(Collections.disjoint(events, List.of("START_CLICK", "ACTIVE_VERIFIED", "SUBMIT_CLICK")));
        assertTrue(quiz[0].isClosed());
    }

    private void exerciseLifecycle(int week) throws Exception {
        exerciseLifecycle(week, false);
    }

    private void exerciseLifecycle(int week, boolean intro) throws Exception {
        var prior = read(null);
        String title = "第" + week + "周 单元测验";
        var selected = prior.page().items().stream().filter(i -> i.title().equals(title)).findFirst().orElseThrow();
        try (var unused = background(prior)) {
            assertTrue(requests.isEmpty());
        }
        var match = prior.match();
        var binding = new CourseConnector.Binding(SOURCE, "mooc", match.course(), match.group(),
                Set.of(CourseConnector.Access.TASKS, CourseConnector.Access.PREVIEW));
        var context = new CourseConnector.Context(profile, match.accountLabel(), List.of(binding),
                selection(prior).clock(), Duration.ofSeconds(30));
        html += """
                <script>
                let b=document.querySelector('article[data-quiz-id="%d"] button');
                b.onclick=()=>{b.outerHTML='<p>有效提交次数 1/2 截止后不计分</p><a target="_blank" href="/attempt">前往作答</a>'};
                </script>
                """.formatted(week);
        var recording = new ArrayList<String>();
        try (var session = MoocExercise.open(context, selected, (k,v) -> recording.add(k + "=" + v), route -> {
            if (!route.request().url().equals(HOME + "attempt")) { serve(route); return; }
            if (intro) {
                route.fulfill(new Route.FulfillOptions().setContentType("text/html; charset=utf-8").setBody("""
                        <script>window.webUser={id:1}</script><h1>%s</h1>
                        <p>取最高得分作为最终成绩</p><p>共10个单选题</p>
                        <label><input type=checkbox checked>我保证独立完成</label>
                        <button onclick="document.body.remove()">开始测验</button>
                        """.formatted(title)));
                return;
            }
            route.fulfill(new Route.FulfillOptions().setContentType("text/html; charset=utf-8").setBody("""
                    <script>window.webUser={id:1}</script><h1>%s</h1>共1题
                    <section><div class="j-title j-richTxt">合成题干</div><ul>
                    <li><input type=radio name=r><span class=f-richEditorText>甲</span></li>
                    <li><input type=radio name=r><span class=f-richEditorText>乙</span></li>
                    <li><input type=radio name=r><span class=f-richEditorText>丙</span></li>
                    <li><input type=radio name=r><span class=f-richEditorText>丁</span></li></ul></section>
                    <button>提交</button>
                    """.formatted(title)));
        }, week == 3)) {
            assertTrue(session.locate(selected).isEmpty());
            assertTrue(recording.contains("REMAINING=1"));
            if (intro) {
                assertThrows(InputFailure.class, () -> session.begin(() -> {}));
                assertEquals(MoocExercise.EntryStop.PLEDGE_AND_GRADE, session.entryStop());
                assertTrue(recording.containsAll(List.of("ATTEMPT_INTRO=1", "ATTEMPT_OWNER=1",
                        "ATTEMPT_TITLE=1", "ENTRY_STOP_PLEDGE_AND_GRADE=1")));
                assertFalse(recording.contains("ATTEMPT_TIMEOUT=1"));
                assertTrue(session.locate(selected).isEmpty());
                assertThrows(InputFailure.class, () -> session.begin(() -> fail()));
                return;
            }
            session.begin(() -> {});
            assertTrue(recording.contains("NEW_TABS=1"));
            assertTrue(recording.contains("ATTEMPT_WAIT=1"));
            assertTrue(recording.contains("ATTEMPT_OWNER=1"));
            assertTrue(recording.containsAll(List.of("ATTEMPT_TITLE=1", "ATTEMPT_VISIBLE_RADIOS=4", "ATTEMPT_MEDIA=0")));
            assertThrows(InputFailure.class, () -> session.begin(() -> fail()));
            var sheet = session.read(session.locate(selected).orElseThrow());
            var q = sheet.questions().getFirst();
            var op = UUID.randomUUID();
            var request = new ActionOutput.Request(op, selected.key(), "mooc.quiz.submit", Map.of());
            var review = new QuizDraft(op, sheet, List.of(new QuizDraft.Review(q.id())));
            assertThrows(InputFailure.class, () -> session.stage(op, review, () -> fail()));
            var answer = new QuizDraft.Select(q.id(), List.of(q.choices().get(2).id()));
            session.stage(op, new QuizDraft(op, sheet, List.of(answer)), () -> recording.add("GUARD"));
            assertFalse(recording.contains("GUARD"));
            assertEquals(ActionOutput.Outcome.UNKNOWN, session.execute(request));
            assertTrue(recording.contains("READ_BACK=1"));
            assertEquals(ActionOutput.Outcome.UNKNOWN, session.execute(request));
            assertEquals(1, Collections.frequency(recording, "SUBMIT_CLICK=1"));
            assertEquals(2, Collections.frequency(recording, "GUARD"));
            assertEquals(ActionOutput.Outcome.UNKNOWN, session.receipt(request));
            assertTrue(recording.contains("RECEIPT_RECHECK=1"));
        }
    }

    @Test void gradedAttemptConfirmsExactlyOnceAgainstFreshSpocRow() throws Exception {
        gradedAttempt(Scenario.SINGLE);
    }

    @Test void mixedAttemptReadsBackEveryGroupAndConfirmsOnce() throws Exception {
        gradedAttempt(Scenario.MIXED);
    }

    @Test void resumeRetakeReusesNineAndOnlyFillsTheGap() throws Exception {
        gradedAttempt(Scenario.RESUME);
    }

    @Test void resumeRetakeLeavesConflictingDraftUntouched() throws Exception {
        gradedAttempt(Scenario.CONFLICT);
    }

    @Test void freshRetakeStartsWithoutReusingADraft() throws Exception {
        gradedAttempt(Scenario.RETAKE);
    }

    private enum Scenario { SINGLE, MIXED, RETAKE, RESUME, CONFLICT }

    private void gradedAttempt(Scenario scenario) throws Exception {
        boolean mixed = scenario == Scenario.MIXED || scenario == Scenario.RETAKE;
        boolean resume = scenario == Scenario.RESUME || scenario == Scenario.CONFLICT;
        boolean second = resume || scenario == Scenario.RETAKE;
        html = html.replace("2026/12/05", "2026/12/31");
        if (scenario == Scenario.RETAKE)
            html = html.replace("第5周 单元测验</h4>", "第5周 单元测验</h4><p>本人已提交</p>");
        var prior = read(null);
        var item = prior.page().items().stream().filter(q -> q.title().equals("第5周 单元测验")).findFirst().orElseThrow();
        if (scenario == Scenario.RETAKE) assertEquals(RawItem.Progress.DONE, item.progress());
        try (var unused = background(prior)) { assertTrue(requests.isEmpty()); }
        var match = prior.match();
        var binding = new CourseConnector.Binding(SOURCE, "mooc", match.course(), match.group(),
                Set.of(CourseConnector.Access.TASKS, CourseConnector.Access.PREVIEW));
        var context = new CourseConnector.Context(profile, match.accountLabel(), List.of(binding),
                selection(prior).clock(), Duration.ofSeconds(90));
        html += """
                <script>let b=document.querySelector('article[data-quiz-id="5"] button');
                b.onclick=()=>{b.outerHTML='<p id="attempts">截止后不计分 独立完成 诚信声明</p><a target="_blank" href="/learn/sample-2?hiddenMenu=1&amp;tid=7#/learn/quiz?id=5">前往作答</a>';
                    setTimeout(()=>document.getElementById('attempts').prepend('有效提交次数 0/2 '), 650);}</script>
                """;
        if (second) html = html.replace("有效提交次数 0/2", "有效提交次数 1/2")
                .replace("前往作答", resume ? "继续作答" : "再次作答");
        String list = HOME + "spoc/learn/sample-3?tid=9#/learn/testlist";
        var recording = new ArrayList<String>();
        var submissions = new java.util.concurrent.atomic.AtomicInteger();
        var paper = new StringBuilder("<h1>第5周单元测试</h1>");
        if (mixed) paper.append("<p>共3题</p>");
        var widths = mixed ? List.of(3, 4, 5) : Collections.nCopies(10, 4);
        for (int i = 0; i < widths.size(); i++) {
            boolean multi = mixed && i == 1;
            paper.append("<section>");
            if (mixed) paper.append("<span class=j-type>").append(multi ? "多选题" : "单选题").append("</span>");
            paper.append("<div class='j-title j-richTxt'>合成题").append(i).append("</div><ul>");
            for (int k = 0; k < widths.get(i); k++)
                paper.append("<li><input type=").append(multi ? "checkbox" : "radio").append(" name=r").append(i)
                        .append(resume && i < 9 && k == 0 ? " checked" : "")
                        .append("><span class=f-richEditorText>").append("甲乙丙丁戊".charAt(k)).append("</span></li>");
            paper.append("</ul></section>");
        }
        paper.append("""
                <p id="progress"></p>
                <button onclick="document.querySelector('dialog').showModal()">提交答案</button>
                <dialog>确认提交答案吗？<button onclick="fetch('/accept');this.parentNode.close()">确定</button></dialog>
                """);
        var start = new StringBuilder("<script>window.webUser={id:1};window.starts=0</script>")
                .append("<h1>第5周单元测试</h1><p>本人承诺独立完成</p>")
                .append("<label><input type=checkbox id=pledge>我已阅读并独立完成</label>")
                .append("<button id=start>开始测验</button>")
                .append("<template id=paper>").append(paper).append("</template>")
                .append("<script>document.getElementById('start').onclick=()=>{window.starts++;document.body.innerHTML=document.getElementById('paper').innerHTML;"
                        + "document.body.onchange=()=>document.getElementById('progress').textContent='已作答'+"
                        + "document.querySelectorAll('input:checked').length;};</script>");
        MoocBrowser.Replay replay = route -> {
            String url = route.request().url();
            String body;
            if (url.equals(HOME+"learn/sample-2?hiddenMenu=1&tid=7")) body = resume
                    ? "<script>window.webUser={id:1};window.changes=[];document.onchange=e=>changes.push(e.target.name)</script>"
                            + paper.toString().replace("fetch('/accept')", "if(changes.join() === 'r9') fetch('/accept')")
                    : !mixed ? start.toString() :
                    start.toString().replace("fetch('/accept')",
                            "if ([...document.querySelectorAll('li input')].map(e=>+e.checked).join('')==='010101000001') fetch('/accept')");
            else if (url.equals(HOME+"accept")) { submissions.incrementAndGet(); body = "ok"; }
            else if (url.equals(list.split("#")[0])) {
                boolean done = submissions.get() == 1;
                body = """
                        <title>合成近代物理</title><script>window.webUser={id:1};window.moocTermDto={id:7}</script>
                        <section><h4 onclick="this.nextElementSibling.hidden=false">第五周单元测试</h4>
                        <div hidden>截止时间 2026/12/31 08:00 <p>有效提交次数 %s/2</p>%s</div></section>
                        """.formatted((second ? 1 : 0) + (done ? 1 : 0), second || done ? """
                        <p>有效分数 35.00/50.00</p>
                        <table><tr><th>次数</th><th>测试时间</th><th>得分</th><th>操作</th></tr>
                        <tr><td>1</td><td>2026/12/30 %s</td><td>35.00（最终）</td><td>查看</td></tr>%s</table>
                        """.formatted(second ? "11:00" : "12:00", second && done ?
                        "<tr><td>2</td><td>2026/12/30 12:00</td><td>30.00</td><td>查看</td></tr>" : "") : "");
            } else { serve(route); return; }
            route.fulfill(new Route.FulfillOptions().setContentType("text/html; charset=utf-8").setBody(body));
        };
        java.util.function.BiConsumer<String,Integer> log = (k,v) -> recording.add(k+"="+v);
        java.util.function.BiConsumer<java.time.Instant,Integer> mark = (sent,total) -> recording.add("checkpoint="+total);
        try (var session = switch (scenario) {
            case RESUME, CONFLICT -> MoocExercise.resumeRetake(context, item, log, list, mark, replay);
            case RETAKE -> MoocExercise.openRetake(context, item, log, list, mark, replay);
            default -> MoocExercise.openGraded(context, item, log, list, mark, replay);
        }) {
            assertThrows(InputFailure.class, () -> MoocExercise.openGraded(context, item, (k,v) -> {},
                    list, (sent,total) -> {}, replay));
            assertThrows(InputFailure.class, () -> MoocConnector.acquire(profile));
            session.begin(() -> {});
            if (resume) assertTrue(recording.contains("GRADED_RECOVERY_CHECKED=9"));
            else assertTrue(recording.containsAll(List.of("GRADED_INTRO_START_PAGE=1",
                    "GRADED_START_CHECKBOXES=1", "GRADED_START_BOX_CLICK=1",
                    "GRADED_START_BUTTONS=1", "GRADED_START_CLICK=1")));
            var questions = session.currentQuestions();
            var op = UUID.randomUUID();
            var request = new ActionOutput.Request(op, item.key(), "mooc.quiz.submit", Map.of());
            if (mixed) {
                assertEquals(widths, questions.stream().map(q -> q.choices().size()).toList());
                var screenshots = session.questionScreenshots(questions);
                assertEquals(questions.size(), new HashSet<>(screenshots).size());
                assertTrue(screenshots.stream().allMatch(shot -> shot.text().isEmpty() && shot.png().length > 0));
                assertEquals(List.of("SINGLE", "MULTIPLE", "SINGLE"),
                        questions.stream().map(q -> q.kind().name()).toList());
                assertThrows(InputFailure.class, () -> session.stageSelections(op,
                        List.of(Set.of(0, 2), Set.of(1), Set.of(4)), () -> {}));
                session.stageSelections(op, List.of(Set.of(1), Set.of(0, 2), Set.of(4)), () -> {});
            } else {
                var shots = session.questionScreenshots(questions);
                assertEquals(10, new java.util.HashSet<>(shots).size());
                for (var shot : shots) {
                    assertTrue(shot.text().isEmpty());
                    var bitmap = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(shot.png()));
                    assertEquals(1200, bitmap.getWidth());
                    assertTrue(bitmap.getHeight() > 300);
                }
                var answers = new ArrayList<>(Collections.nCopies(10, 0));
                if (scenario == Scenario.CONFLICT) answers.set(8, 1);
                session.stageVisual(op, answers, () -> {});
            }
            if (scenario == Scenario.CONFLICT) {
                assertEquals(ActionOutput.Outcome.REJECTED, session.execute(request));
                assertTrue(recording.contains("DRAFT_CONFLICT=1"));
                assertFalse(recording.stream().anyMatch(e -> e.startsWith("FILL_CLICK=")
                        || e.startsWith("checkpoint=") || e.startsWith("SUBMIT_ISSUED=")));
                assertEquals(0, submissions.get());
                return;
            }
            assertEquals(ActionOutput.Outcome.UNKNOWN, session.execute(request));
            assertEquals(ActionOutput.Outcome.UNKNOWN, session.execute(request));
            assertEquals(ActionOutput.Outcome.CONFIRMED, session.receipt(request), recording::toString);
            assertEquals(1, submissions.get());
            assertEquals(widths.size(), recording.stream().filter(k -> k.startsWith("READ_BACK=")).count());
            int last = widths.size();
            assertTrue(recording.containsAll(List.of("FILL_TOTAL=" + last, "FILL_VERIFY=" + last,
                    "FILL_COMPARE=" + last, "FILL_CLICK=" + last, "FILL_CHECK=" + last, "READ_BACK=" + last)));
            assertTrue(recording.indexOf("READ_BACK=" + last) < recording.indexOf("checkpoint=2"));
            if (mixed) assertTrue(recording.containsAll(List.of("LIVE_QUESTIONS=3", "LIVE_SINGLE=2",
                    "LIVE_MULTIPLE=1", "LIVE_CHOICES=12", "SELECT_CHECKED=4")));
            assertEquals(2, Collections.frequency(recording, "SPOC_COUNTS_MATCH=1")); // before entry and submission
            assertEquals(1, Collections.frequency(recording, "checkpoint=2"));
            assertEquals(1, Collections.frequency(recording, "SUBMIT_CONFIRM_CLICK=1"));
            assertTrue(recording.indexOf("checkpoint=2") < recording.indexOf("SUBMIT_CLICK=1"));
            assertTrue(recording.indexOf("SUBMIT_CLICK=1") < recording.indexOf("SUBMIT_CONFIRM_CLICK=1"));
            assertTrue(recording.indexOf("SUBMIT_CONFIRM_CLICK=1") < recording.indexOf("RECEIPT_RECHECK=1"));
            assertEquals(resume ? 9 : 0, recording.stream().filter(e -> e.startsWith("REUSED_SELECTION=")).count());
            assertTrue(session.verifiedReceipt().orElseThrow().display().contains(second ? "30.00/50.00" : "35.00/50.00"));
        }
        MoocConnector.acquire(profile);
        MoocConnector.release(profile);
    }

    @Test void gradedDryRunHoldsAfterPostFillSnapshotChangeWithoutCheckpointOrClick() throws Exception {
        html = html.replace("2026/12/05", "2026/12/31");
        var prior = read(null);
        var item = prior.page().items().stream().filter(q -> q.title().equals("第5周 单元测验")).findFirst().orElseThrow();
        try (var unused = background(prior)) { assertTrue(requests.isEmpty()); }
        var match = prior.match();
        var binding = new CourseConnector.Binding(SOURCE, "mooc", match.course(), match.group(),
                Set.of(CourseConnector.Access.TASKS, CourseConnector.Access.PREVIEW));
        var context = new CourseConnector.Context(profile, match.accountLabel(), List.of(binding),
                selection(prior).clock(), Duration.ofSeconds(90));
        html += """
                <script>let b=document.querySelector('article[data-quiz-id="5"] button');
                b.onclick=()=>{b.outerHTML='<p id="attempts">截止后不计分 独立完成 诚信声明</p><a target="_blank" href="/learn/sample-2?hiddenMenu=1&amp;tid=7#/learn/quiz?id=5">前往作答</a>';
                    setTimeout(()=>document.getElementById('attempts').prepend('有效提交次数 0/2 '), 650);}</script>
                """;
        String list = HOME + "spoc/learn/sample-3?tid=9#/learn/testlist";
        var recording = new ArrayList<String>();
        var checkpoints = new java.util.concurrent.atomic.AtomicInteger();
        var submissions = new java.util.concurrent.atomic.AtomicInteger();
        String first = MoocQuestionFragmentsTest.pixelPng(0xffffffff);
        String second = MoocQuestionFragmentsTest.pixelPng(0xff000000);
        var paper = new StringBuilder("<h1>第5周单元测试</h1>");
        for (int i = 0; i < 10; i++) {
            paper.append("<section><div class='j-title j-richTxt'>合成题").append(i)
                    .append(i == 0 ? "<img width=3 height=3 src='" + first + "'>" : "").append("</div><ul>");
            String mutation = i == 9
                    ? " onchange=\"document.querySelector('img').src='" + second + "'\""
                    : "";
            for (String choice : List.of("甲", "乙", "丙", "丁"))
                paper.append("<li><input type=radio name=r").append(i)
                        .append(i == 0 && choice.equals("乙") ? " checked" : "").append(mutation)
                        .append("><span class=f-richEditorText>").append(choice).append("</span></li>");
            paper.append("</ul></section>");
        }
        paper.append("""
                <button onclick="fetch('/accept')">提交答案</button>
                """);
        var start = new StringBuilder("<script>window.webUser={id:1};window.starts=0</script>")
                .append("<h1>第5周单元测试</h1><p>本人承诺独立完成</p>")
                .append("<label><input type=checkbox id=pledge>我已阅读并独立完成</label>")
                .append("<button id=start>继续测验</button>")
                .append("<template id=paper>").append(paper).append("</template>")
                .append("<script>document.getElementById('start').onclick=()=>{window.starts++;document.body.innerHTML=document.getElementById('paper').innerHTML;};</script>");
        MoocBrowser.Replay replay = route -> {
            String url = route.request().url();
            String body;
            if (url.equals(HOME + "learn/sample-2?hiddenMenu=1&tid=7")) body = start.toString();
            else if (url.equals(HOME + "accept")) {
                submissions.incrementAndGet();
                body = "ok";
            } else if (url.equals(list.split("#")[0])) {
                body = """
                        <title>合成近代物理</title><script>window.webUser={id:1};window.moocTermDto={id:7}</script>
                        <section><h4 onclick="this.nextElementSibling.hidden=false">第五周单元测试</h4>
                        <div hidden>截止时间 2026/12/31 08:00 <p>有效提交次数 0/2</p></div></section>
                        """;
            } else {
                serve(route);
                return;
            }
            route.fulfill(new Route.FulfillOptions().setContentType("text/html; charset=utf-8").setBody(body));
        };
        try (var session = MoocExercise.openGradedRecoveryDryRun(context, item, (key, value) -> recording.add(key + "=" + value),
                list, (sent, total) -> checkpoints.incrementAndGet(), replay)) {
            session.begin(() -> {});
            assertEquals(10, session.currentQuestions().size());
            var operation = UUID.randomUUID();
            var request = new ActionOutput.Request(operation, item.key(), "mooc.quiz.submit", Map.of());
            session.stageVisual(operation, Collections.nCopies(10, 0), () -> {});
            assertTrue(recording.contains("GRADED_RECOVERY_CHECKED=1"), recording::toString);
            assertEquals(ActionOutput.Outcome.UNKNOWN, session.execute(request));
            assertTrue(recording.contains("PRESUBMIT_DRY_RUN_HELD=1"), recording::toString);
            assertTrue(recording.contains("PRESUBMIT_DISPATCH_SELECTIONS_OK=1"), recording::toString);
            assertTrue(recording.contains("SELECT_MATCH=1"), recording::toString);
            assertTrue(recording.contains("PRESUBMIT_WRITE_OK=1"), recording::toString);
            assertTrue(recording.contains("GRADED_QUESTIONS_CHANGED=1"), recording::toString);
            assertTrue(recording.contains("GRADED_QUESTIONS_PROMPTS_CHANGED=1"), recording::toString);
            assertTrue(recording.contains("GRADED_QUESTIONS_IMAGE_PARTS_CHANGED=1"), recording::toString);
            assertTrue(recording.contains("GRADED_QUESTIONS_MATCH=0"), recording::toString);
            assertTrue(recording.contains("GRADED_QUESTIONS_UNBLOCKED_CHANGED=1"), recording::toString);
            assertFalse(recording.contains("WRITE_STOP=1"), recording::toString);
            assertFalse(recording.stream().anyMatch(event -> event.startsWith("SUBMIT_ISSUED")
                    || event.startsWith("SUBMIT_CLICK")), recording::toString);
            assertEquals(0, checkpoints.get());
            assertEquals(0, submissions.get());
        } catch (InputFailure failure) {
            throw new AssertionError("Setup events: " + recording, failure);
        }
    }

    @Test void lookupChecksOwnerAndStableTaskAndReleasesOnFailure() throws Exception {
        var prior = read(null);
        var item = prior.page().items().stream().filter(q -> q.title().equals("第5周 单元测验")).findFirst().orElseThrow();
        try (var unused = background(prior)) { assertTrue(requests.isEmpty()); }
        var match = prior.match();
        var binding = new CourseConnector.Binding(SOURCE, "mooc", match.course(), match.group(),
                Set.of(CourseConnector.Access.TASKS));
        var context = new CourseConnector.Context(profile, match.accountLabel(), List.of(binding),
                selection(prior).clock(), Duration.ofSeconds(60));
        String list = HOME + "spoc/learn/sample-3?tid=9#/learn/testlist";
        var owner = new java.util.concurrent.atomic.AtomicInteger(1);
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        MoocBrowser.Replay replay = route -> {
            if (!route.request().url().equals(list.split("#")[0])) {
                serve(route);
                return;
            }
            reads.incrementAndGet();
            route.fulfill(new Route.FulfillOptions().setContentType("text/html; charset=utf-8").setBody("""
                    <title>测验与作业</title><script>window.webUser={id:%d};window.moocTermDto={id:7}</script>
                    <section><h4>第五周单元测试</h4><p>截止时间 2026/12/05 08:00 有效提交次数 1/2</p>
                    <p>有效分数 35.00/50.00</p>
                    <table><tr><th>次数</th><th>测试时间</th><th>得分</th><th>操作</th></tr>
                    <tr><td>1</td><td>2026/12/05 07:30</td><td>35.00（最终）</td><td>查看</td></tr></table></section>
                    """.formatted(owner.get())));
        };
        var result = MoocExercise.lookup(context, item, list, null, (k,v) -> {}, replay);
        assertEquals(1, result.used());
        assertFalse(result.confirms(2, Samples.CLOCK.instant(), Samples.CLOCK.instant()));
        owner.set(2);
        assertThrows(InputFailure.class, () -> MoocExercise.lookup(context, item, list, null, (k,v) -> {}, replay));
        owner.set(1);
        html = html.replace("data-quiz-id=5", "data-quiz-id=55");
        assertThrows(InputFailure.class, () -> MoocExercise.lookup(context, item, list, null, (k,v) -> {}, replay));
        assertEquals(2, reads.get());
        html = html.replace("data-quiz-id=55", "data-quiz-id=5").replace("article", "div");
        assertEquals(result, MoocExercise.lookup(context, item, list, null, (k,v) -> {}, replay));
        MoocConnector.acquire(profile);
        MoocConnector.release(profile);
    }

    @Test void receiptRequiresSameAttemptMinuteAndScore() throws Exception {
        var detail = new MoocExercise.Details(1, 2, false, false, false, false);
        assertTrue(MoocExercise.retakeEligible(detail, "有效提交次数 1/2 前往作答"));
        var declared = MoocExercise.Details.parse("有效提交次数 1/2 诚信声明 独立完成");
        assertTrue(declared.commitment());
        assertTrue(MoocExercise.retakeEligible(declared, "诚信声明 独立完成"));
        assertFalse(MoocExercise.retakeEligible(detail, "限时 15 分钟"));
        assertTrue(SpocReceipt.supportsTitle("第 １２ 单元测试"));
        assertTrue(SpocReceipt.heading("第十二周单元测试").matcher("第十二周 单元测验").matches());
        assertTrue(SpocReceipt.heading("第7单元测试").matcher("第七单元测验").matches());
        assertFalse(SpocReceipt.heading("第7单元测试").matcher("第七周单元测验").matches());
        assertFalse(SpocReceipt.supportsTitle("第七单元作业"));
        var time = Samples.CLOCK.instant();
        var record = SpocReceipt.parse(List.of("1","2","0","50","1","2026/12/30 12:00","0.00(最终)"));
        assertTrue(record.confirms(2, time.plusSeconds(40), time.plusSeconds(50)));
        assertFalse(record.confirms(1, 2, time, time));
        var second = SpocReceipt.parse(List.of("2","2","40","50","2","2026/12/30 12:00","20.00",
                "1","2026/12/30 11:00","40.00(最终)"));
        assertTrue(second.confirms(1, 2, time, time));
        assertFalse(second.confirms(2, time, time));
        assertEquals("20.00", second.points().toPlainString());
        assertThrows(InputFailure.class, () -> SpocReceipt.parse(List.of("2","2","40","50",
                "1","2026/12/30 11:00","40","1","2026/12/30 12:00","20")));
        assertFalse(record.confirms(2, time.plusSeconds(60), time.plusSeconds(90)));
        assertFalse(record.confirms(2, time.minusSeconds(180), time));
        assertFalse(record.confirms(1, time, time));
        assertThrows(InputFailure.class, () -> SpocReceipt.parse(List.of("1","2","50","50","1","2026/12/30 12:00","5")));
        assertThrows(InputFailure.class, () -> SpocReceipt.parse(List.of("1","2","50","50","2","2026/12/30 12:00","50")));
        assertFalse(SpocReceipt.validAddress(HOME+"spoc/learn/sample-3?tid=9#/learn/quiz"));
        assertFalse(MoocExercise.submitPrompt("还有1题未答，确定提交？"));
        assertFalse(MoocExercise.submitPrompt("确认离开？"));
        assertTrue(MoocExercise.submitPrompt("确定提交答案吗？"));
    }

    @Test void exerciseRejectsAmbiguousEvidence() throws Exception {
        for (var phrase : List.of("有效提交次数 1/2 计分", "不计入排名 有效提交次数 1/2",
                "不计分 有效提交次数 2/2", "不计分 有效提交次数 1/2 诚信承诺", "不计分")) {
            assertFalse(MoocExercise.eligible(MoocExercise.Details.parse(phrase), phrase));
        }
        assertFalse(MoocExercise.secondWeek("第一周单元测试"));
        assertFalse(MoocExercise.secondWeek("第二周单元作业"));
        assertTrue(MoocExercise.fourthWeek("第四周单元测试"));
        assertFalse(MoocExercise.fourthWeek("第四周单元作业"));
        assertTrue(MoocExercise.gradedEligible(new MoocExercise.Details(0, 2, false, false, false, false),
                "有效提交次数 0/2 计分"));
        assertFalse(MoocExercise.gradedEligible(new MoocExercise.Details(2, 2, false, false, false, false),
                "有效提交次数 2/2"));
        assertTrue(MoocExercise.gradedResumeEligible(new MoocExercise.Details(0, 2, false, false, false, false),
                "有效提交次数 0/2 继续作答"));
        var now = Samples.CLOCK.instant();
        var zone = ZoneId.of("Asia/Shanghai");
        String receipt = "已提交 提交时间：2026/12/30 12:00:00";
        assertTrue(MoocExercise.matchesReceipt(receipt, now, now, zone));
        assertFalse(MoocExercise.matchesReceipt(receipt, now.plusSeconds(1), now.plusSeconds(2), zone));
        assertFalse(MoocExercise.matchesReceipt("未提交成功 " + receipt, now, now, zone));
        var before = new MoocExercise.Details(1, 2, true, false, false, false);
        var unchanged = new MoocExercise.Details(1, 2, true, false, false, false);
        var incremented = new MoocExercise.Details(2, 2, true, false, false, false);
        assertTrue(MoocExercise.receiptCountsAllow(before, unchanged, true));
        assertFalse(MoocExercise.receiptCountsAllow(before, unchanged, false));
        assertTrue(MoocExercise.receiptCountsAllow(before, incremented, false));
    }

    @Test void backgroundRefreshReusesTheImportedCursorAndSkipsContent() throws Exception {
        var prior = read(null);
        html = "<title>合成近代物理_中国大学MOOC</title><span>合成近代物理</span>" + html;
        try (var session = background(prior)) {
            var next = session.pull(SOURCE, prior.page().nextCursor());
            assertEquals(prior.page(), next);
            assertEquals(List.of(HOME, CENTER, PANEL, LIST), requests);
            requests.clear();
            html = html.replaceFirst("2026/12/01 08:00", "2026/12/09 13:00");
            var changed = session.pull(SOURCE, next.nextCursor());
            assertEquals(12, changed.items().size());
            assertEquals(1, changed.items().stream().filter(item -> item.revision() == 2).count());
            assertEquals(List.of(HOME, CENTER, PANEL, LIST), requests);
            assertTrue(prompts.isEmpty());
        }
    }

    @Test void backgroundRefreshStopsBeforeTheListOnWrongIdentityTermOrLogin() throws Exception {
        var prior = read(null);
        try (var session = background(prior)) {
            directory = DIRECTORY.replace("id:1", "id:3");
            assertThrows(InputFailure.class, () -> session.pull(SOURCE, prior.page().nextCursor()));
            assertEquals(List.of(HOME, CENTER, PANEL), requests);
            requests.clear();
            directory = DIRECTORY;
            record = RECORD.replace("\"id\":7", "\"id\":8");
            assertThrows(InputFailure.class, () -> session.pull(SOURCE, prior.page().nextCursor()));
            assertEquals(List.of(HOME, CENTER, PANEL), requests);
            requests.clear();
            home = "<button>登录/注册</button>";
            var error = assertThrows(InputFailure.class, () -> session.pull(SOURCE, prior.page().nextCursor()));
            assertEquals(InputFailure.Reason.LOGIN_REQUIRED, error.reason());
            assertEquals(List.of(HOME), requests);
            assertTrue(prompts.isEmpty());
        }
    }

    @Test void revisionsAndPeerReviewUseTheOriginalStableIds() throws Exception {
        var first = read(null);
        html = html.replaceFirst("2026/12/01 08:00", "2026/12/09 13:00")
                .replace("第2周 单元作业</h4>", "第2周 单元作业</h4><p>本人已提交</p>")
                .replace("第3周 单元作业</h4><p>截止时间：2026/12/03 08:00</p>",
                        "第3周 单元作业</h4><p>截止时间：2026/12/03 08:00</p><p>互评截止时间：2026/12/10 15:00</p>");
        var changed = read(first);
        assertEquals(first.match(), changed.match());
        var updates = changed.page().items();
        assertEquals(13, updates.size());
        assertEquals(2, updates.stream().filter(item -> item.revision() == 2).count());
        assertEquals(1, updates.stream().filter(item -> item.progress() == RawItem.Progress.DONE).count());
        assertEquals(12, updates.stream().filter(item -> item.progress() == RawItem.Progress.UNKNOWN).count());
        for (var original : first.page().items()) {
            var fresh = updates.stream().filter(item -> item.key().equals(original.key())).findFirst().orElseThrow();
            if (original.title().equals("第1周 单元测验")) {
                assertNotEquals(original.dueAt(), fresh.dueAt());
                assertEquals(2, fresh.revision());
            } else if (original.title().equals("第2周 单元作业")) {
                assertEquals(RawItem.Progress.DONE, fresh.progress());
                assertEquals(2, fresh.revision());
            } else assertEquals(original, fresh);
        }
        var peer = updates.stream().filter(item -> item.title().endsWith(" · 互评")).findFirst().orElseThrow();
        assertEquals("第3周 单元作业 · 互评", peer.title());
        assertEquals("2026-12-10T07:00:00Z", peer.dueAt().orElseThrow().toString());
        assertEquals(RawItem.Progress.UNKNOWN, peer.progress());
        assertEquals(1, peer.revision());
        assertEquals(changed, read(changed));
    }

    @Test void cancelAtEachPromptClosesTheWindowWithoutTheNextStep() {
        for (int i = 0; i < STAGES.size(); i++) {
            cancel = STAGES.get(i);
            assertThrows(InterruptedException.class, () -> read(null));
            assertEquals(STAGES.subList(0, i + 1), prompts);
            assertEquals(i == 0 ? List.of() : i == 1 ? List.of(HOME) : List.of(HOME, CENTER, PANEL), requests);
            assertFalse(signals.contains("RECORDS=1"));
        }
    }

    @Test void otherCourseSectionOrUnboundCursorCannotStartAWindow() {
        var selection = selection(null);
        for (var source : List.of(new SourceKey("mooc", "elsewhere", "mooc"),
                new SourceKey("mooc", "courses", "spoc"), new SourceKey("other", "courses", "mooc"))) {
            assertThrows(InputFailure.class, () -> MoocOwnerList.read(selection, source, Optional.empty(),
                    (k, n) -> fail(), step -> fail()));
        }
        assertThrows(InputFailure.class, () -> MoocOwnerList.read(selection, SOURCE, Optional.of("old"),
                (k, n) -> fail(), step -> fail()));
    }

    @Test void changedAccountOrTermNeverOffersAListPrompt() throws Exception {
        var first = read(null);
        record = RECORD.replace("\"id\":7", "\"id\":8");
        assertThrows(InputFailure.class, () -> read(first));
        assertEquals(STAGES.subList(0, 2), prompts);
        record = RECORD;
        directory = DIRECTORY.replace("合成本人", "合成其他人");
        assertThrows(InputFailure.class, () -> read(first));
        assertEquals(STAGES.subList(0, 2), prompts);
        directory = DIRECTORY.replace("id:1", "id:2");
        assertThrows(InputFailure.class, () -> read(null));
        assertEquals(STAGES.subList(0, 2), prompts);
    }

    @Test void anotherListOrAnExpandedTaskDoesNotProduceAnyRows() {
        address = LIST.replace("sample-2", "other-2");
        assertThrows(InputFailure.class, () -> read(null));
        address = LIST.replace("tid=7", "tid=8");
        assertThrows(InputFailure.class, () -> read(null));
        address = LIST;
        html = HEADER.replace("id:1", "id:2") + rows();
        assertThrows(InputFailure.class, () -> read(null));
        html = HEADER + rows().replaceFirst("aria-expanded=false", "aria-expanded=true");
        assertThrows(InputFailure.class, () -> read(null));
        html = HEADER + rows().replaceFirst("<button.*?</button>", "");
        assertThrows(InputFailure.class, () -> read(null));
        html = HEADER.replace("<h2>测验与作业</h2>", "") + rows();
        assertThrows(InputFailure.class, () -> read(null));
    }

    @Test void emptyMustBeExplicitAndComplete() throws Exception {
        html = HEADER;
        assertThrows(InputFailure.class, () -> read(null));
        html += "<p>老师还没有发布测试和作业</p>";
        var empty = read(null);
        assertTrue(empty.page().items().isEmpty());
        assertTrue(empty.page().nextCursor().isPresent());
        html += "<p>截止时间：2026/12/15 08:00</p>";
        assertThrows(InputFailure.class, () -> read(null));
    }

    @Test void incompleteFirstReadOrChangedSecondReadDoesNotReachTheHost() {
        html = HEADER + rows().replaceFirst("截止时间：2026/12/01 08:00", "待定");
        assertThrows(InputFailure.class, () -> read(null));
        // Simulate a view update just after the first projection reads visible fields.
        html = HEADER + rows() + """
                <script>
                    const block = document.querySelector('article'), ids = block.dataset;
                    Object.defineProperty(block, 'dataset', {get() {
                        block.querySelector('p').textContent = '截止时间：2026/12/27 11:00';
                        return ids;
                    }});
                </script>
                """;
        assertThrows(InputFailure.class, () -> read(null));
        assertFalse(signals.contains("ROW_COUNT=12"));
    }

    @Test void hiddenOrContradictoryProgressIsNeverReportedAsComplete() throws Exception {
        html = HEADER + rows()
                .replace("第1周 单元测验</h4>", "第1周 单元测验</h4><b hidden>本人已提交</b><span>有效提交次数 1/2</span>")
                .replace("第1周 单元作业</h4>", "第1周 单元作业</h4><p>已提交</p><p>提交结果未知</p>")
                .replace("第2周 单元作业</h4>", "第2周 单元作业</h4><p>本人未提交</p><p>本人已互评</p>"
                        + "<p>互评结果未知</p><p>互评截止时间：2026/12/04 08:00</p>")
                .replace("第3周 单元作业</h4>", "第3周 单元作业</h4><p>本人已提交</p><p>本人未互评</p>")
                .replace("第4周 单元作业</h4>", "第4周 单元作业</h4><p>互评结果未知</p>");
        var page = read(null).page();
        assertEquals(15, page.items().size());
        assertTrue(page.items().stream().anyMatch(i -> i.title().equals("第4周 单元作业 · 互评")
                && i.dueAt().isEmpty() && i.progress() == RawItem.Progress.UNKNOWN));
        for (var row : page.items()) {
            var expected = switch (row.title()) {
                case "第2周 单元作业", "第3周 单元作业 · 互评" -> RawItem.Progress.OPEN;
                case "第3周 单元作业" -> RawItem.Progress.DONE;
                default -> RawItem.Progress.UNKNOWN;
            };
            assertEquals(expected, row.progress(), row.title());
        }
    }
}
