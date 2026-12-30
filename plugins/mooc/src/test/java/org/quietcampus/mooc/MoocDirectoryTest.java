package org.quietcampus.mooc;

import com.microsoft.playwright.Route;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.api.CourseConnector.*;
import static org.quietcampus.api.InputFailure.Reason.*;

class MoocDirectoryTest {
    private static final String HOME = "https://www.icourse163.org/";

    @Test void onlyVersionedPublicBundlesAreAdditionalResources() {
        String asset = "https://mc.stu.126.net/pub/s/core_" + "a".repeat(32) + ".js";
        assertTrue(MoocBrowser.publishedAsset(asset, "GET", "script"));
        assertTrue(MoocBrowser.publishedAsset(asset.replace(".js", ".css"), "GET", "stylesheet"));
        assertFalse(MoocBrowser.publishedAsset(asset, "POST", "script"));
        assertFalse(MoocBrowser.publishedAsset(asset, "GET", "fetch"));
        for (String blocked : List.of(asset + "?x=1", asset.replace(".net/", ".net.example/"),
                asset.replace("core", "../core"), asset.replace("https:", "http:"), asset.replace("core", "%2e"),
                asset.replace("pub/s", "api"), asset.replace(".js", ".css"))) {
            assertFalse(MoocBrowser.publishedAsset(blocked, "GET", "script"));
        }
    }
    private static final String CENTER = "home.htm?userId=1";
    private static final String COURSE = "learn/sample?tid=7";
    private static final String ACCOUNT = "<span class=j-userName>合成甲</span>";
    private static final String TAB = "<button aria-selected=true aria-controls=list>MOOC 课程 (1)</button>"
            + "<button aria-selected=false onclick=\"location='/spoc/learn/other'\">SPOC课程</button>";
    private static final String CARD = """
            <section><div><a href="/learn/sample?tid=7"><span>合成近代物理</span></a></div>
            <span class=term>第1期</span>距学期结束</section>
            """;
    private static final String CLIENT = CARD.replace("href=\"/learn/sample?tid=7\"",
            "onclick=\"window.open('/learn/sample?tid=7')\"");
    private static final String ROWS = """
            <article><h4>单元测验</h4><div>截止时间：2026/12/01 08:00</div><p>未提交</p>
            <button onclick="location='/forbidden'">展开详情</button></article>
            <article><h4>单元作业</h4><div>截止时间：2026/12/02 09:00</div></article>
            """;
    private static final Clock CLOCK = Samples.CLOCK.withZone(ZoneId.of("Asia/Shanghai"));
    private static final Binding BINDING = new Binding(new SourceKey("mooc", "sample", "physics"),
            "mooc", "合成近代物理", "第1期", Set.of(Access.TASKS));

    @TempDir Path profile;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final Map<String, Integer> counts = new ConcurrentHashMap<>();
    private String home = "<a role=button target=_blank href='/" + CENTER + "'>我的课程</a>";
    private String center = directory(CARD);
    private String identity = ACCOUNT + "<h1>合成近代物理</h1><span class=term>第1期</span>";
    private String rows = ROWS;
    private final MoocConnector connector = new MoocConnector(() -> new MoocBrowser(this::fulfill),
            (key, n) -> counts.merge(key, n, Integer::sum));

    private static String directory(String cards) {
        return ACCOUNT + TAB + "<main id=list>" + cards + "</main>";
    }

    private void fulfill(Route route) {
        String url = route.request().url();
        requests.add(url);
        String body = switch (url.substring(HOME.length())) {
            case "" -> home;
            case CENTER -> center;
            case COURSE -> identity + """
                    <a href="#/learn/quizlist" onclick="document.querySelector('main').hidden=false">测验与作业</a>
                    <main hidden>""" + rows + "</main>";
            default -> throw new AssertionError("Unexpected request");
        };
        route.fulfill(new Route.FulfillOptions().setContentType("text/html; charset=utf-8").setBody(body));
    }

    private void smoke() throws Exception {
        DirectorySmoke.run(new String[]{"--directory-only"}, connector, profile, CLOCK);
    }

    private Session open() throws InputFailure {
        return connector.open(new Context(profile, "合成甲", List.of(BINDING), CLOCK, Duration.ofSeconds(20)));
    }

    private void rejected(String html, InputFailure.Reason reason) {
        requests.clear();
        counts.clear();
        center = html;
        assertEquals(reason, assertThrows(InputFailure.class, this::smoke).reason());
        assertEquals(List.of(HOME, HOME + CENTER), requests);
        assertEquals(1, counts.get("CLOSE"));
        assertFalse(counts.containsKey("DETAIL"));
        assertFalse(counts.containsKey("BLOCK_DOCUMENT"));
    }

    @Test void smokeIsDirectoryOnlyEvenOnClientCardsAndAmbiguity() throws Exception {
        DirectorySmoke.main(new String[0]);
        assertThrows(IllegalArgumentException.class, () -> DirectorySmoke.main(new String[]{"--directory-only", "extra"}));
        center = directory(CLIENT);
        smoke();
        assertEquals(List.of(HOME, HOME + CENTER), requests);
        assertEquals(Map.of("PROFILE", 1, "LAUNCH", 1, "HOME", 1, "DIRECTORY", 1, "IDENTITY", 1,
                "CANDIDATE", 1, "MATCH_COUNT", 1, "CLOSE", 1), counts);
        rejected(directory(CARD + CLIENT), INVALID_DATA);
        assertEquals(2, counts.get("MATCH_COUNT"));
        rejected(directory(CLIENT.replace("第1期", "")), INVALID_DATA);
        rejected(directory(CARD.replace("/learn/", "/spoc/learn/")), INVALID_DATA);
    }

    @Test void identityAndSelectedPanelAreMandatory() {
        rejected(directory(CARD).replace(ACCOUNT, ""), INVALID_DATA);
        rejected(directory(CARD).replace("selected=true", "selected=false"), INVALID_DATA);
        rejected(directory(CARD).replace("selected=false", "selected=true"), INVALID_DATA);
        rejected(directory(CARD).replace("id=list", "id=stale"), INVALID_DATA);
        rejected(directory(CARD.replace("距学期结束", "已结束")), INVALID_DATA);
        rejected(directory(CARD) + "<button>登录/注册</button>", LOGIN_REQUIRED);
    }

    @Test void missingAssetsAndIncompletePagesCannotLookEmpty() {
        rejected(directory(CARD) + "<script src='https://invalid.example/missing.js'></script>", UNAVAILABLE);
        assertEquals(1, counts.get("BLOCK_RESOURCE"));
        rejected(directory(CARD) + "<div class=pagination>2</div>", INVALID_DATA);
        rejected(directory(CARD) + "<span aria-busy=true>加载中</span>", UNAVAILABLE);
    }

    @Test void blockedNavigationNeverReachesReplayOrAnotherSection() {
        home = home.replace(CENTER, "unreviewed");
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, this::smoke).reason());
        assertEquals(List.of(HOME), requests);
        assertEquals(1, counts.get("BLOCK_DOCUMENT"));
        assertEquals(1, counts.get("CLOSE"));
    }

    @Test void blockedDataRequestsCannotProduceAFalseMatch() {
        rejected(directory(CARD) + """
                <script>fetch('/unreviewed', {method:'POST'}).catch(() => {})</script>
                """, UNAVAILABLE);
        assertEquals(1, counts.get("BLOCK_METHOD"));
        rejected(directory(CARD) + """
                <script>fetch('/dwr/call/plaincall/Course.getList.dwr',
                    {method:'POST',body:'callCount=2'}).catch(() => {})</script>
                """, UNAVAILABLE);
        assertEquals(1, counts.get("BLOCK_RESOURCE"));
    }

    @Test void alternateHomeAndDelayedDuplicateUseTheSameDirectoryPath() {
        home = "<a href='/" + CENTER + "'>个人中心</a>";
        rejected(directory(CARD) + """
                <script>setTimeout(() => {
                    const panel = document.getElementById('list');
                    panel.append(panel.firstElementChild.cloneNode(true));
                }, 100)</script>
                """, INVALID_DATA);
        assertEquals(2, counts.get("MATCH_COUNT"));
    }

    @Test void readsOnlyVisibleRowsAndResumesAfterFailureAndReopen() throws Exception {
        center = directory(CLIENT);
        var key = BINDING.source();
        Optional<String> cursor;
        try (var session = open()) {
            var page = session.pull(key, Optional.empty());
            assertEquals(List.of(HOME, HOME + CENTER, HOME + COURSE), requests);
            assertEquals(2, counts.get("ROW_COUNT"));
            assertEquals(2, page.items().size());
            var quiz = page.items().stream().filter(i -> i.kind() == RawItem.Kind.QUIZ).findFirst().orElseThrow();
            assertEquals(Instant.parse("2026-12-01T00:00:00Z"), quiz.dueAt().orElseThrow());
            assertEquals(RawItem.Progress.OPEN, quiz.progress());
            assertTrue(page.items().stream().anyMatch(i -> i.kind() == RawItem.Kind.ASSIGNMENT
                    && i.progress() == RawItem.Progress.UNKNOWN));
            cursor = page.nextCursor();
            assertEquals(page, session.pull(key, cursor));
            rows += "<div class=pagination>下一页</div>";
            assertEquals(INVALID_DATA, assertThrows(InputFailure.class, () -> session.pull(key, cursor)).reason());
        }
        rows = ROWS.replace("未提交", "已提交");
        try (var session = open()) {
            var page = session.pull(key, cursor);
            assertTrue(page.items().stream().anyMatch(i -> i.progress() == RawItem.Progress.DONE && i.revision() == 2));
            assertEquals(4, counts.get("CLOSE"));
            assertFalse(counts.containsKey("BLOCK_DOCUMENT"));
        }
    }

    @Test void courseIdentityRecheckedBeforeListAndOnlyExplicitEmptyAccepted() throws Exception {
        try (var session = open()) {
            String original = identity;
            for (var wrong : List.of(original.replace("甲", "乙"), original.replace(ACCOUNT, ""),
                    original.replace("第1期", "第2期"))) {
                identity = wrong;
                assertEquals(INVALID_DATA, assertThrows(InputFailure.class,
                        () -> session.pull(BINDING.source(), Optional.empty())).reason());
                assertFalse(counts.containsKey("RECORDS"));
            }
            identity = original;
            rows = "<p>老师还没有发布测试和作业</p>";
            assertTrue(session.pull(BINDING.source(), Optional.empty()).items().isEmpty());
            assertEquals(0, counts.get("ROW_COUNT"));
        }
    }

    @Test void diagnosticsFailureDoesNotChangeResult() {
        var factory = MoocConnector.withDiagnostics((key, count) -> { throw new IllegalStateException("secret"); });
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, () ->
                DirectorySmoke.run(new String[]{"--directory-only"}, factory, profile.resolve("missing"), CLOCK)).reason());
    }

    @Test void timeoutRetainsLastStageAndReportsCleanup() {
        home = "<p>等待</p>";
        var query = new Selection(profile, "mooc", "近代物理", Optional.empty(), Optional.empty(),
                CLOCK, Duration.ofSeconds(9));
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, () -> connector.match(query)).reason());
        assertEquals(1, counts.get("TIMEOUT"));
        assertEquals(1, counts.get("HOME"));
        assertFalse(counts.containsKey("DIRECTORY"));
        assertEquals(1, counts.get("CLOSE"));
    }
}
