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

    @Test void exerciseIsExplicitAndDoesNotTurnOldHistoryIntoAReceipt() throws Exception {
        exerciseLifecycle(2);
    }

    @Test void thirdWeekNeedsAnExplicitAttemptAndFreshReceipt() throws Exception {
        exerciseLifecycle(3);
    }

    private void exerciseLifecycle(int week) throws Exception {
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

    @Test void exerciseRejectsAmbiguousEvidence() throws Exception {
        for (var phrase : List.of("有效提交次数 1/2 计分", "不计入排名 有效提交次数 1/2",
                "不计分 有效提交次数 2/2", "不计分 有效提交次数 1/2 诚信承诺", "不计分")) {
            assertFalse(MoocExercise.eligible(MoocExercise.Details.parse(phrase), phrase));
        }
        assertFalse(MoocExercise.secondWeek("第一周单元测试"));
        assertFalse(MoocExercise.secondWeek("第二周单元作业"));
        var now = Samples.CLOCK.instant();
        var zone = ZoneId.of("Asia/Shanghai");
        String receipt = "已提交 提交时间：2026/12/30 12:00:00";
        assertTrue(MoocExercise.matchesReceipt(receipt, now, now, zone));
        assertFalse(MoocExercise.matchesReceipt(receipt, now.plusSeconds(1), now.plusSeconds(2), zone));
        assertFalse(MoocExercise.matchesReceipt("未提交成功 " + receipt, now, now, zone));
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
