package org.quietcampus.mooc;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizRehearsal;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.api.QuizInput.*;
import static org.quietcampus.api.QuizRehearsal.checked;
import static org.quietcampus.mooc.MoocPluginTest.invalid;
import static org.quietcampus.mooc.MoocSource.*;
import static org.quietcampus.mooc.Samples.*;

class MoocRehearsalTest {
    private static Playwright driver;
    private static Browser browser;

    @BeforeAll static void open() {
        driver = Playwright.create(new Playwright.CreateOptions().setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        browser = driver.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome")
                .setHeadless(true).setArgs(List.of("--disable-background-networking", "--disable-sync")));
    }

    @AfterAll static void close() {
        if (browser != null) browser.close();
        if (driver != null) driver.close();
    }

    private Sheet read(List<Block> blocks, boolean assignment) throws Exception {
        var source = new Samples();
        source.blocks = blocks;
        var plugin = source.plugin();
        var page = plugin.pull(MAIN.source(), Optional.empty());
        String task = assignment ? "work-1" : "quiz-7";
        var item = page.items().stream().filter(i -> i.key().localId().endsWith("." + task + ".SUBMISSION"))
                .findFirst().orElseThrow();
        assertEquals(assignment ? RawItem.Kind.ASSIGNMENT : RawItem.Kind.QUIZ, item.kind());
        assertEquals(RawItem.Progress.UNKNOWN, item.progress());
        var target = QuizDiscovery.checked(plugin, item).orElseThrow();
        assertEquals(item.key(), target.item());
        assertEquals(2, target.revision());
        assertEquals("preview-a", target.attemptId());
        assertEquals(0, source.reads);
        return plugin.read(target);
    }

    @Test void twoChoicesReadBackByIdAndRejectChangedControlsBeforeAnyWrite() throws Exception {
        var sheet = read(THREE.subList(0, 2), false);
        var proposal = new QuizDraft(REQUEST, sheet, List.of(
                new QuizDraft.Select("q9", List.of("c1")), new QuizDraft.Select("q2", List.of("n5", "n3"))));
        var none = new OfflineForm.Effects(0, 0, 0);
        try (var form = new OfflineForm(browser, sheet)) {
            form.observeActions();
            assertEquals(new QuizRehearsal.Counts(2, 0), checked(new MoocRehearsal(REQUEST, form), proposal));
            assertEquals(3, form.writes);
            assertEquals(3, form.selected());
            assertEquals(none, form.effects());
        }
        for (boolean changed : List.of(true, false)) {
            try (var form = new OfflineForm(browser, sheet)) {
                form.observeActions();
                if (changed) form.revisePrompt();
                else form.reorderOptions();
                invalid(() -> checked(new MoocRehearsal(REQUEST, form), proposal));
                assertEquals(0, form.writes);
                assertEquals(0, form.selected());
                assertEquals(none, form.effects());
            }
        }
    }

    @Test void commonThreeFromListToOfflineCopy() throws Exception {
        var sheet = read(THREE, false);
        assertEquals("MOOC.course.term.term.QUIZ.quiz-7.SUBMISSION", sheet.target().item().localId());
        assertEquals(List.of("q9", "q2", "q6"), sheet.questions().stream().map(Question::id).toList());
        var proposed = draft(sheet);
        var fresh = read(THREE, false);
        assertEquals(sheet, fresh);
        var counts = new QuizRehearsal.Counts(2, 1);
        assertEquals(counts, checked(new MoocRehearsal(REQUEST, fresh), proposed));
        try (var form = new OfflineForm(browser, fresh)) {
            var adapter = new MoocRehearsal(REQUEST, form);
            assertEquals(counts, checked(adapter, proposed));
            assertEquals(8, form.scans);
            assertEquals(3, form.writes);
            assertEquals(3, form.selected());
            assertEquals(List.of(1, 2, 2), adapter.report().verifiedWrites());
            invalid(() -> checked(adapter, proposed));
            assertEquals(3, form.writes);
            var values = form.scan().values();
            assertEquals("1", values.get(new MoocRehearsal.Field("q9", "c1")));
            assertEquals("1", values.get(new MoocRehearsal.Field("q2", "n5")));
            assertEquals("1", values.get(new MoocRehearsal.Field("q2", "n3")));
            assertEquals("", values.get(new MoocRehearsal.Field("q6", "yes")));
            assertEquals("", values.get(new MoocRehearsal.Field("q6", "no")));
        }
    }

    @Test void staleIdentityOrderOrOldAnswerStopsBeforeFirstChange() throws Exception {
        var original = read(THREE, false);
        var proposed = draft(original);
        var item = original.target().item();
        var other = new ItemKey(new SourceKey("mooc", "other", "class-a"), item.localId());
        var reordered = new ArrayList<>(THREE);
        var q = reordered.getFirst();
        reordered.set(0, new Block(q.id(), q.kind(), q.material(), q.prompt(), q.options().reversed()));
        for (var fresh : List.of(new Sheet(new Target(other, 2, "preview-a"), original.questions()),
                new Sheet(new Target(item, 2, "preview-b"), original.questions()),
                new Sheet(new Target(item, 3, "preview-a"), original.questions()),
                read(reordered, false), read(THREE.reversed(), false))) {
            try (var form = new OfflineForm(browser, fresh)) {
                invalid(() -> checked(new MoocRehearsal(REQUEST, form), proposed));
                assertEquals(0, form.writes);
            }
        }
        try (var form = new OfflineForm(browser, original)) {
            invalid(() -> checked(new MoocRehearsal(new UUID(0, 1), form), proposed));
            form.seedAnswer();
            invalid(() -> checked(new MoocRehearsal(REQUEST, form), proposed));
            assertEquals(0, form.writes);
            assertEquals(1, form.selected());
        }
    }

    @Test void mixedTenMapsUnorderedValuesByIdAndRejectsReusedQuestion() throws Exception {
        var blocks = new ArrayList<>(THREE);
        blocks.addAll(TEXT);
        for (int i = 0; i < 4; i++) {
            blocks.add(new Block("extra" + i, Kind.SINGLE, Material.TEXT, "合成题" + i,
                    List.of(opt("x", "甲"), opt("y", "乙"))));
        }
        var sheet = read(blocks, true);
        var responses = new ArrayList<>(draft(new Sheet(sheet.target(), sheet.questions().subList(0, 3))).values());
        responses.add(new QuizDraft.Select("judge", List.of("t")));
        responses.add(new QuizDraft.Write("fill", "0"));
        responses.add(new QuizDraft.Write("explain", "示例"));
        for (int i = 0; i < 4; i++) responses.add(new QuizDraft.Select("extra" + i, List.of("y")));
        var byId = new java.util.HashMap<String, QuizDraft.Value>();
        for (var answer : responses.reversed()) assertNull(byId.put(answer.questionId(), answer));
        var proposed = new QuizDraft(REQUEST, sheet, sheet.questions().stream().map(q -> byId.get(q.id())).toList());
        try (var form = new OfflineForm(browser, sheet)) {
            assertEquals(new QuizRehearsal.Counts(9, 1), checked(new MoocRehearsal(REQUEST, form), proposed));
            var values = form.scan().values();
            assertEquals("", values.get(new MoocRehearsal.Field("q6", "yes")));
            assertEquals("", values.get(new MoocRehearsal.Field("q6", "no")));
            assertEquals("1", values.get(new MoocRehearsal.Field("q9", "c1")));
            assertEquals("0", values.get(new MoocRehearsal.Field("fill", "")));
            assertEquals("示例", values.get(new MoocRehearsal.Field("explain", "")));
        }
        var old = blocks.getFirst();
        blocks.set(0, new Block(old.id(), old.kind(), old.material(), "改卷", old.options()));
        try (var form = new OfflineForm(browser, read(blocks, true))) {
            invalid(() -> checked(new MoocRehearsal(REQUEST, form), proposed));
            assertEquals(0, form.writes);
        }
    }

    @Test void bothOfflineTemplatesUseTheLiveSnapshotParser(@org.junit.jupiter.api.io.TempDir java.nio.file.Path profile)
            throws Exception {
        try (var context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                .setJavaScriptEnabled(false).setAcceptDownloads(false))) {
            int[] requests = {0};
            context.onRequest(r -> requests[0]++);
            context.route("**/*", route -> route.abort());
            var page = context.newPage();
            for (boolean spoc : List.of(false, true)) {
                String tag = spoc ? "section" : "article";
                var html = new StringBuilder(spoc ? "<p>老师还没有发布测试和作业</p><p>源课程内容</p>" : "");
                for (int i = 1; i <= 12; i++) {
                    html.append("<").append(tag).append("><h4>").append(i <= 6 ? "测验" : "作业").append(i)
                            .append("</h4><div>截止时间：<span>2026/12/01 08:00</span></div>")
                            .append(spoc ? "<p>未提交</p>" : "<p>本人已提交</p>").append("</").append(tag).append(">");
                }
                page.setContent(html.toString());
                var rows = new ArrayList<MoocSnapshot.Row>();
                for (var block : MoocBrowser.blocks(page, spoc).all()) {
                    rows.add(MoocBrowser.row(block, MoocBrowser.title(block, spoc)));
                }
                String section = spoc ? "spoc" : "mooc";
                var binding = new org.quietcampus.api.CourseConnector.Binding(new SourceKey("mooc", "demo", section),
                        section, "合成课", "第1期", java.util.Set.of(org.quietcampus.api.CourseConnector.Access.TASKS));
                var config = new org.quietcampus.api.CourseConnector.Context(profile, "本人", List.of(binding),
                        CLOCK, java.time.Duration.ofSeconds(10));
                var snapshot = new MoocSnapshot("term", rows, false);
                var result = snapshot.page(config, binding, Optional.empty());
                assertEquals(12, result.items().size());
                assertTrue(result.items().stream().allMatch(item -> item.progress() ==
                        (spoc ? RawItem.Progress.OPEN : RawItem.Progress.DONE)));
                assertEquals(result, snapshot.page(config, binding, result.nextCursor()));
            }
            assertEquals(0, requests[0]);
        }
    }

    @Test void publicEvidenceMustSurviveTheReadThatCollectedIt() throws Exception {
        try (var context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                .setAcceptDownloads(false))) {
            context.route("**/*", r -> r.abort());
            var page = context.newPage();
            var query = new org.quietcampus.api.CourseConnector.Selection(java.nio.file.Path.of(".").toAbsolutePath().normalize(),
                    "mooc", "合成", Optional.empty(), Optional.empty(), CLOCK, java.time.Duration.ofSeconds(10));
            String center = "https://www.icourse163.org/home.htm?userId=1";
            page.route(center, route -> route.fulfill(new com.microsoft.playwright.Route.FulfillOptions()
                    .setContentType("text/html; charset=utf-8").setBody("""
                    <span class=j-userName>本人</span><button aria-selected=true>MOOC课程</button>
                    <section><a href='/learn/demo?tid=1'>合成课</a><time class=term>第1期</time>距学期结束</section>
                    <script>
                    window.webUser={id:1,nickName:'本人'};
                    window.duringRead = (selector, change) => {
                        const element = document.querySelector(selector);
                        const original = element.innerText;
                        Object.defineProperty(element, 'innerText', {get() {
                            delete element.innerText;
                            queueMicrotask(change);
                            return original;
                        }, configurable:true});
                    };
                    </script>
                    """)));
            page.navigate(center);
            assertEquals("第1期", MoocBrowser.cards(page, query).unique(query, false).group());
            page.evaluate("duringRead('.j-userName', () => document.body.append(document.querySelector('span').cloneNode(true)))");
            invalid(() -> MoocIdentity.read(page, true, Optional.empty(), ignored -> {}));
            assertEquals(2, page.locator(".j-userName").count());
            for (String change : List.of("document.querySelector('a').href='/learn/other?tid=2'",
                    "location.hash='/home/course/other'",
                    "window.webUser.id=2", "document.querySelector('button').setAttribute('aria-selected','false')",
                    "document.querySelector('button').setAttribute('aria-hidden','true')",
                    "document.querySelector('section').className='pagination'")) {
                page.reload();
                page.evaluate("duringRead('.term', () => {" + change + "})");
                var failure = assertThrows(InputFailure.class, () -> MoocBrowser.cards(page, query).unique(query, false),
                        change);
                assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
            }
        }
    }

    @Test void panelControlsCannotSupplyIdentityOrPeriodAndCoversNeedDirectEvidence() throws Exception {
        try (var context = browser.newContext(new Browser.NewContextOptions().setOffline(true).setAcceptDownloads(false))) {
            context.route("**/*", r -> r.abort());
            var page = context.newPage();
            var query = new org.quietcampus.api.CourseConnector.Selection(java.nio.file.Path.of(".").toAbsolutePath().normalize(),
                    "mooc", "近代物理", Optional.empty(), Optional.empty(), CLOCK, java.time.Duration.ofSeconds(10));
            String center = "https://www.icourse163.org/home.htm?userId=1";
            String owner = "<script>window.webUser={id:1,nickName:'本人'}</script><h2>本人</h2>"
                    + "<button aria-selected=true>MOOC课程</button>";
            page.route(center, r -> r.fulfill(new com.microsoft.playwright.Route.FulfillOptions()
                    .setContentType("text/html; charset=utf-8").setBody(owner)));
            page.navigate(center + "#/home/course");
            String range = "<p class=term>2026-09-01 至 2027-01-01</p>";
            String panel = MoocDirectoryTest.panel(range);
            page.setContent(owner + panel);
            assertEquals(4, page.locator("a:visible").count());
            var parsed = MoocBrowser.cards(page, query).unique(query, false);
            assertEquals("合成近代物理", parsed.name());
            assertEquals("2026-09-01 至 2027-01-01", parsed.group());
            assertEquals("", parsed.link());
            String cover = "<section><a href='/learn/demo?tid=7'><img width=20 height=20 alt=合成近代物理></a>"
                    + "<a href='/learn/demo?tid=7'>合成近代物理</a>距学期结束" + range + "</section>";
            page.setContent(owner + cover);
            assertEquals("2026-09-01 至 2027-01-01", MoocBrowser.cards(page, query).unique(query, false).group());
            for (String invalid : List.of(
                    panel.replace(range, "").replace("查看进度", "第3期"),
                    panel.replace("class=term", "class=term hidden"),
                    panel.replace("2027-01-01", "2027-02-01"),
                    panel.replace(range, "") + "<section>" + range + "</section>",
                    panel.replace(range, range + "<span class=term>第1期</span>"),
                    panel.replace("alt=合成近代物理", "alt=其他课"),
                    panel.replace("class=school", "class=other"),
                    panel.replace("class=school", "class=j-course-card-box"),
                    panel.replace(range, "<span class=term>已结束</span>"),
                    panel.replace("class=box", "class=other"),
                    panel + panel.replace(range, "<span class=term>第2期</span>"),
                    cover.replaceFirst("tid=7", "tid=8"), cover.replaceFirst("tid=7", "termId=7"),
                    cover.replace("?tid=7", ""), cover.replace("<img", "<img hidden"),
                    cover.replace("<img", "另一门课<img"), cover.replace("<img", "<img onclick='return false'"))) {
                page.setContent(owner + invalid);
                invalid(() -> MoocBrowser.cards(page, query).unique(query, false));
            }
        }
    }

    @Test void publicTermMustBelongToOneVisibleUnambiguousCard() throws Exception {
        try (var context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                .setJavaScriptEnabled(false).setAcceptDownloads(false))) {
            var requests = new ArrayList<String>();
            context.route("**/*", r -> r.abort());
            var page = context.newPage();
            page.onRequest(r -> requests.add(r.resourceType()));
            var query = new org.quietcampus.api.CourseConnector.Selection(java.nio.file.Path.of(".").toAbsolutePath().normalize(),
                    "mooc", "合成", Optional.empty(), Optional.empty(), CLOCK, java.time.Duration.ofSeconds(20));
            String center = "https://www.icourse163.org/home.htm?userId=1";
            page.route(center, route -> route.fulfill(new com.microsoft.playwright.Route.FulfillOptions()
                    .setContentType("text/html; charset=utf-8").setBody("""
                    <span class=j-userName>本人</span><button aria-selected=true>MOOC课程</button>
                    <main></main>
                    """)));
            page.navigate(center);
            page.evaluate("window.webUser={id:1,nickName:'本人'}");
            String title = "<div><a href='/learn/demo?tid=7'>合成课</a></div>";
            String start = "<section>" + title + "距学期结束";
            String dates = "2026-09-01 至 2027-01-01";
            String end = "</section>";
            String label = "<span class=term>第3期</span>";
            List<String> invalid = List.of(
                    start + "<div aria-hidden=true>" + label + "</div>" + end,
                    start + label + "<b>第4期</b>" + end,
                    start + "<div><a href='/learn/other?tid=8'>邻课</a></div><p>" + dates + "</p>" + end,
                    start + "<i style='opacity:0'>第3期</i>" + end,
                    start + "<p>2026-09-01 至</p><p>2027-01-01</p>" + end,
                    start + "<p>开课时间：2026-09-01</p>" + end,
                    start + "<p>第3期作业即将截止</p>" + end,
                    start + label + "<p>" + dates + "</p>" + end,
                    start + "<p>2026-09-01 至 <b hidden>2027-01-01</b></p>" + end,
                    "<section>" + title + label + "<span aria-hidden=true>距学期结束</span>" + end,
                    "<div>" + title + label + "距学期结束</div>",
                    start + "<article><p>" + dates + "</p></article>" + end);
            var accepted = new ArrayList<Integer>();
            for (int i = 0; i < invalid.size(); i++) {
                page.locator("main").evaluate("(e, s) => e.innerHTML = s", invalid.get(i));
                try {
                    MoocBrowser.cards(page, query).unique(query, false);
                    accepted.add(i);
                } catch (InputFailure expected) {
                    assertEquals(InputFailure.Reason.INVALID_DATA, expected.reason());
                }
            }
            assertEquals(List.of(), accepted, "indeterminate cards accepted");
            for (String markup : List.of("<p>开课时间：2026年9月1日<br>至 2027年1月1日</p>",
                    "<span class=term>2026-09-01 至<br>2027-01-01</span>",
                    "<p><span>2026/9/1</span>—<span>2027.1.1</span></p>")) {
                page.locator("main").evaluate("(e, s) => e.innerHTML = s", start + markup + end);
                assertEquals(dates, MoocBrowser.cards(page, query).unique(query, false).group());
            }
            page.locator("main").evaluate("(e, s) => e.innerHTML = s",
                    "<article>" + start + label + end + "<section><p>" + dates + "</p></section></article>");
            assertEquals("第3期", MoocBrowser.cards(page, query).unique(query, false).group());
            assertEquals(List.of("document"), requests);
        }
    }

    @Test void offlineDirectoryListAndOnePassiveQuestion() throws Exception {
        try (var context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                .setJavaScriptEnabled(false).setAcceptDownloads(false))) {
            int[] requests = {0};
            context.onRequest(r -> requests[0]++);
            context.route("**/*", r -> r.abort());
            var page = context.newPage();
            var query = new org.quietcampus.api.CourseConnector.Selection(java.nio.file.Path.of(".").toAbsolutePath().normalize(),
                    "mooc", "合成", Optional.empty(), Optional.empty(), CLOCK, java.time.Duration.ofSeconds(3));
            String center = "https://www.icourse163.org/home.htm?userId=1";
            page.route(center, route -> route.fulfill(new com.microsoft.playwright.Route.FulfillOptions()
                    .setContentType("text/html; charset=utf-8").setBody("""
                    <span class=j-userName>本人</span><button aria-selected=true>MOOC课程</button>
                    <section><div><a href="/learn/demo?tid=12">合成课</a></div>第1期 距学期结束</section>
                    <section><div><a href="/learn/demo?tid=10">合成课</a></div>第1期 已结束</section>
                    """)));
            page.navigate(center);
            page.evaluate("window.webUser={id:1,nickName:'本人'}");
            assertEquals("第1期", MoocBrowser.cards(page, query).unique(query, false).group());
            assertEquals(1, requests[0]);
            requests[0] = 0;
            page.unroute(center);
            page.navigate("about:blank");
            page.setContent("<div class=pagination>第 2 页，共 1 页</div>");
            invalid(() -> MoocBrowser.complete(page));
            String html = """
                    <article data-quiz-id=23><h4>合成测验</h4><p>截止时间：2026/12/01 08:00</p><p>已结束</p>
                    <section data-review-id=batch data-status=ended aria-readonly=true data-question-id=q data-choice-count=2>
                    <div class="j-title j-richTxt">合成题</div>
                    <ul><li><input type=radio disabled checked data-option-id=y><span class=f-richEditorText>乙</span></li>
                    <li><input type=radio disabled data-option-id=x><span class=f-richEditorText>甲</span></li></ul>
                    <p>解析略</p></section></article>
                    """;
            page.setContent(html);
            var block = MoocBrowser.blocks(page, false);
            var row = MoocBrowser.row(block, MoocBrowser.title(block, false));
            assertEquals("batch", row.passiveBatch());
            assertFalse(row.details().contains("解析"));
            assertEquals("合成测验", MoocBrowser.title(MoocBrowser.blocks(page, true), true));
            var question = MoocBrowser.one(block, "batch");
            assertEquals("合成题", question.prompt());
            assertEquals(List.of("y", "x"), question.choices().stream().map(Choice::id).toList());
            page.evaluate("document.querySelector('ul').prepend(document.querySelector('li:last-child'))");
            var shuffled = MoocBrowser.one(block, "batch");
            assertEquals(question.choices().reversed(), shuffled.choices());
            var original = read(THREE, false);
            var sheet = new Sheet(original.target(), List.of(new Question(shuffled.id(), shuffled.kind(),
                    shuffled.prompt(), shuffled.choices())));
            try (var form = new OfflineForm(browser, sheet)) {
                var draft = new QuizDraft(REQUEST, sheet, List.of(new QuizDraft.Select("q", List.of("y"))));
                checked(new MoocRehearsal(REQUEST, form), draft);
                var values = form.scan().values();
                assertEquals("1", values.get(new MoocRehearsal.Field("q", "y")));
                assertEquals("", values.get(new MoocRehearsal.Field("q", "x")));
                assertEquals(1, form.writes);
            }
            for (String invalid : List.of(html.replace("合成题", "<img>"), html.replace("合成题", "<math>1</math>"),
                    html.replace("合成题", ""), html.replace("合成题", "合成\u202e题"), html.replace("disabled checked", "checked"),
                    html.replace("合成题", "<b hidden>题</b>"), html.replace("data-choice-count=2", "data-choice-count=3"))) {
                page.setContent(invalid);
                assertThrows(InputFailure.class, () -> MoocBrowser.one(block, "batch"));
            }
            for (var changed : List.of(html.replace("甲", "乙"),
                    html.replace("data-option-id=x", "data-option-id=y"))) {
                page.setContent(changed);
                assertThrows(IllegalArgumentException.class, () -> {
                    var q = MoocBrowser.one(block, "batch");
                    new Question(q.id(), q.kind(), q.prompt(), q.choices());
                });
            }
            assertEquals(0, requests[0]);
        }
    }

    @Test void tenGroupsSixSelectedFourReviewed() throws Exception {
        var options = List.of(opt("a", "甲"), opt("b", "乙"), opt("c", "丙"), opt("d", "丁"));
        var blocks = IntStream.range(0, 10).mapToObj(i -> new Block("g" + i, Kind.SINGLE,
                Material.TEXT, "练习" + i, options)).toList();
        var values = new ArrayList<QuizDraft.Value>();
        for (int i = 0; i < 10; i++) {
            values.add(i % 3 == 0 ? new QuizDraft.Review("g" + i)
                    : new QuizDraft.Select("g" + i, List.of(options.get(i % 4).id())));
        }
        var sheet = read(blocks, false);
        try (var form = new OfflineForm(browser, sheet)) {
            assertEquals(new QuizRehearsal.Counts(6, 4),
                    checked(new MoocRehearsal(REQUEST, form), new QuizDraft(REQUEST, sheet, values)));
            assertEquals(6, form.selected());
            assertEquals(6, form.writes);
            assertEquals(14, form.scans);
        }
    }

    @Test void assignmentJudgmentFillAndLiteralText() throws Exception {
        var sheet = read(TEXT, true);
        var draft = new QuizDraft(REQUEST, sheet, List.of(new QuizDraft.Select("judge", List.of("t")),
                new QuizDraft.Write("fill", "0"), new QuizDraft.Write("explain", "<零> & 偶数")));
        try (var form = new OfflineForm(browser, read(TEXT, true))) {
            assertEquals(new QuizRehearsal.Counts(3, 0), checked(new MoocRehearsal(REQUEST, form), draft));
            assertEquals(List.of("<零> & 偶数"), form.editors());
            assertEquals(8, form.scans);
            assertEquals(3, form.writes);
        }
    }

    @Test void onlyMiddleEditorChangesAndHiddenBuffersStayBlank() throws Exception {
        var blocks = IntStream.range(1, 4).mapToObj(i -> new Block("e" + i, Kind.OPEN,
                Material.TEXT, "简答" + i, List.of())).toList();
        var sheet = read(blocks, true);
        var proposed = new QuizDraft(REQUEST, sheet, List.of(new QuizDraft.Review("e1"),
                new QuizDraft.Write("e2", "第二题"), new QuizDraft.Review("e3")));
        try (var form = new OfflineForm(browser, sheet)) {
            assertEquals(new QuizRehearsal.Counts(1, 2), checked(new MoocRehearsal(REQUEST, form), proposed));
            assertEquals(List.of("", "第二题", ""), form.editors());
            assertEquals(List.of("", "", ""), form.buffers());
            assertEquals(4, form.scans);
            assertEquals(1, form.writes);
        }
        try (var form = new OfflineForm(browser, sheet)) {
            form.hideEditor();
            invalid(() -> checked(new MoocRehearsal(REQUEST, form), proposed));
            assertEquals(0, form.writes);
        }
    }

    @Test void accidentalChangeToReviewStopsRemainingWrites() throws Exception {
        var sheet = read(THREE, false);
        var proposed = draft(sheet);
        try (var form = new OfflineForm(browser, sheet)) {
            var adapter = new MoocRehearsal(REQUEST, new MoocRehearsal.Copy() {
                @Override public MoocRehearsal.State scan() throws InputFailure { return form.scan(); }
                @Override public void change(MoocRehearsal.Field field, String value) {
                    form.change(field, value);
                    form.change(new MoocRehearsal.Field("q6", "yes"), "1");
                }
            });
            invalid(() -> checked(adapter, proposed));
            assertEquals(new MoocRehearsal.Report(List.of(), 1, List.of(3)), adapter.report());
            assertEquals(2, form.selected());
            assertEquals(2, form.writes);
        }
    }

    @Test void interruptedAfterSecondWriteNeverResends() throws Exception {
        var sheet = read(THREE, false);
        var proposed = draft(sheet);
        try (var form = new OfflineForm(browser, sheet)) {
            var adapter = new MoocRehearsal(REQUEST, new MoocRehearsal.Copy() {
                @Override public MoocRehearsal.State scan() throws InputFailure { return form.scan(); }
                @Override public void change(MoocRehearsal.Field field, String value) {
                    form.change(field, value);
                    if (form.writes == 2) Thread.currentThread().interrupt();
                }
            });
            try {
                assertThrows(InterruptedException.class, () -> checked(adapter, proposed));
            } finally {
                Thread.interrupted();
            }
            assertEquals(new MoocRehearsal.Report(List.of(1), 2, List.of()), adapter.report());
            invalid(() -> checked(adapter, proposed));
            assertEquals(2, form.writes);
            assertEquals(2, form.selected());
        }
    }
}
