package org.quietcampus.mooc;

import com.microsoft.playwright.Page;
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
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.api.CourseConnector.*;
import static org.quietcampus.api.InputFailure.Reason.*;

class MoocDirectoryTest {
    private static final String HOME = "https://www.icourse163.org/";
    private static final String BOOTSTRAP = "https://mc.stu.126.net/rc/bootstraps/main/bootstrap.js%3Ft=";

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
    private static final String ASSESSMENTS = "mooc/learn/sample/assessments?tid=7";
    private static final String OFFERING = "mooc/learn/sample-2/content?tid=7";
    private static final String OFFERING_LIST = "mooc/learn/sample-2/assessments?tid=7";
    private static final String PANEL = "web/j/learnerCourseRpcBean.getMyLearnedCoursePanelList.rpc";
    private static final String ACCOUNT = "<span class=j-userName>合成甲</span>";
    private static final String USER = "<script>window.webUser={id:1,nickName:'合成甲'}</script>";
    private static final String LABEL = "合成甲 · e96c486a2f0c4c29643771967abdf0e6";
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
    private final Set<String> unavailableResources = ConcurrentHashMap.newKeySet();
    private final CountDownLatch popupCleanup = new CountDownLatch(1);
    private boolean abortHome;
    private String home = "<a role=button target=_blank href='/" + CENTER + "'>我的课程</a>";
    private String center = directory(CARD);
    private String identity = USER + ACCOUNT + "<h1>合成近代物理</h1><span class=term>第1期</span>";
    private String rows = ROWS;
    private String assessmentLink;
    private String record = MoocAssistedCheckTest.RECORD;
    private final MoocConnector connector = new MoocConnector(() -> new MoocBrowser(this::fulfill),
            (key, n) -> counts.merge(key, n, Integer::sum));

    private static String directory(String cards) {
        return USER + ACCOUNT + TAB + "<main id=list>" + cards + "</main>";
    }

    // Build the inner links after HTML parsing, as the client-rendered panel does.
    static String panel(String term) {
        return """
                <div class=course-card-wrapper><div class=box>
                  <a class=j-course-card-box target=_blank
                     onclick="window.open(event.target.matches('.title span.text') ? '/learn/sample?tid=7' : '/forbidden')">
                    <div class=img><img width=24 height=24 alt=合成近代物理></div>
                    <div class=body>
                      <div class=common-info-wrapper>
                        <div class=title><div class=text><span class=text>合成近代物理</span></div></div>
                        <div class=school><i>合成学校</i></div>
                      </div>
                      <div class=personal-info>
                        <div class=course-progress><div class=status>
                          <div class=text><i>查看进度</i></div><div class=score><i></i></div>
                        </div></div>
                        <div class=course-status>2027年1月1日学期结束</div>
                        @term@
                      </div>
                    </div>
                  </a>
                </div></div>
                <script>
                  for (const marker of document.currentScript.previousElementSibling.querySelectorAll('i')) {
                      const action=document.createElement('a');
                      action.setAttribute('href',marker.closest('.score') ? '/learn/elsewhere?tid=8' : '/forbidden');
                      action.textContent=marker.textContent;
                      action.style='display:inline-block;width:12px;height:12px';
                      marker.replaceWith(action);
                  }
                </script>
                """.replace("@term@", term);
    }

    private void fulfill(Route route) {
        String url = route.request().url();
        if (url.equals(HOME) && abortHome) {
            requests.add(url);
            route.abort();
            return;
        }
        if (unavailableResources.contains(url)) {
            requests.add(url);
            route.fulfill(new Route.FulfillOptions().setStatus(404).setBody(""));
            return;
        }
        requests.add(url);
        String body = switch (url.substring(HOME.length())) {
            case "" -> home;
            case CENTER -> center;
            case PANEL -> "{\"code\":0,\"result\":{\"list\":[" + record + "]}}";
            case OFFERING -> identity + "<a href='/" + OFFERING_LIST + "'>测验与作业</a>";
            case OFFERING_LIST -> identity + "<h2>测验与作业</h2><main>" + rows + "</main>";
            case COURSE -> assessmentLink != null ? identity + assessmentLink : identity + """
                    <a href="#/learn/quizlist" onclick="document.querySelector('main').hidden=false">测验与作业</a>
                    <main hidden>""" + rows + "</main>";
            case ASSESSMENTS -> identity + "<h2>测验与作业</h2><main>" + rows + "</main>";
            default -> throw new AssertionError("Unexpected request");
        };
        route.fulfill(new Route.FulfillOptions().setContentType("text/html; charset=utf-8").setBody(body));
    }

    private void smoke() throws Exception {
        DirectorySmoke.run(new String[]{"--directory-only"}, connector, profile, CLOCK);
    }

    private Session open() throws InputFailure {
        return connector.open(new Context(profile, LABEL, List.of(BINDING), CLOCK, Duration.ofSeconds(20)));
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

    @Test void publicCourseFragmentRequiresTheExactOwnedCenter() throws Exception {
        String approved = HOME + CENTER + "#/home/course";
        assertTrue(MoocBrowser.homeAddress(approved, true));
        assertFalse(MoocBrowser.homeAddress(approved, false));
        for (String fragment : List.of("", "#/home", "#/course", "#/learn", "#/myCourse/")) {
            assertTrue(MoocBrowser.homeAddress(HOME + CENTER + fragment, true));
        }
        for (String invalid : List.of(approved + "/", approved + "s", approved + "?next=1",
                approved + "/other", approved.replace("/home/", "/home%2F"),
                approved.replace("/course", "/%63ourse"),
                approved.replace("#/home", "#/spoc"), approved.replace("www.", "other."),
                approved.replace("https:", "http:"), approved.replace("home.htm", "personal.htm"),
                approved.replace("userId=1", "userId=0"), approved.replace("userId=1", "userId=1&userId=1"),
                approved.replace("userId=1", "userId=1&next=1"), approved.replace("?userId=1", ""))) {
            assertFalse(MoocBrowser.homeAddress(invalid, true), invalid);
        }
        home = home.replace(CENTER, CENTER + "#/home/course");
        smoke();
        assertEquals(List.of(HOME, HOME + CENTER), requests);
        // The browser retains the fragment locally. A script can still change it after a valid request.
        rejected(directory(CARD) + "<script>location.hash='/home/courses'</script>", INVALID_DATA);
    }

    @Test void smokeIsDirectoryOnlyEvenOnClientCardsAndAmbiguity() throws Exception {
        DirectorySmoke.main(new String[0]);
        assertThrows(IllegalArgumentException.class, () -> DirectorySmoke.main(new String[]{"--directory-only", "extra"}));
        center = directory(CLIENT);
        smoke();
        assertEquals(List.of(HOME, HOME + CENTER), requests);
        assertEquals(Map.of("PROFILE", 1, "LAUNCH", 1, "HOME", 1, "DIRECTORY", 1, "IDENTITY", 1,
                "CANDIDATE", 1, "MATCH_COUNT", 1, "SHELL_VISIBLE", 1, "LIST_VISIBLE", 1,
                "CLOSE", 1), counts);
        rejected(directory(CARD + CLIENT), INVALID_DATA);
        assertEquals(2, counts.get("MATCH_COUNT"));
        rejected(directory(CLIENT.replace("第1期", "")), INVALID_DATA);
        rejected(directory(CARD.replace("/learn/", "/spoc/learn/")), INVALID_DATA);
    }

    @Test void identityAndSelectedPanelAreMandatory() {
        rejected(directory(CARD).replace(ACCOUNT, ""), INVALID_DATA);
        assertEquals(1, counts.get("IDENTITY_MISSING"));
        assertFalse(counts.containsKey("LIST_VISIBLE"));
        rejected(directory(CARD).replace("selected=true", "selected=false"), INVALID_DATA);
        rejected(directory(CARD).replace("selected=false", "selected=true"), INVALID_DATA);
        rejected(directory(CARD).replace("id=list", "id=stale"), INVALID_DATA);
        rejected(directory(CARD.replace("距学期结束", "已结束")), INVALID_DATA);
        rejected(directory(CARD) + "<button>登录/注册</button>", LOGIN_REQUIRED);
        assertEquals(1, counts.get("LOGIN_VISIBLE"));
    }

    @Test void currentUserMustOwnCenterEvenWhenDisplayNameMatches() {
        rejected(directory(CARD).replace(USER, ""), INVALID_DATA);
        rejected(directory(CARD).replace("id:1", "id:2"), INVALID_DATA);
        rejected(directory(CARD).replace("nickName:'合成甲'", "nickName:'合成乙'"), INVALID_DATA);
        assertFalse(counts.containsKey("LIST_VISIBLE"));
    }

    @Test void stablePublicOwnerAndVisibleIntervalDoNotNeedLegacySelectors() throws Exception {
        String plain = directory(CLIENT).replace(ACCOUNT, "<h2>合成甲</h2>")
                .replace("<span class=term>第1期</span>", "<p>开课时间：2026年9月1日 至 2027年1月1日</p>");
        center = plain;
        var query = new Selection(profile, "mooc", "近代物理", Optional.empty(), Optional.empty(),
                CLOCK, Duration.ofSeconds(20));
        var match = connector.match(query);
        assertEquals(LABEL, match.accountLabel());
        assertEquals("2026-09-01 至 2027-01-01", match.group());
        assertEquals(List.of(HOME, HOME + CENTER), requests);
        rejected(plain.replace(" 至 2027年1月1日", ""), INVALID_DATA);
        rejected(directory(CARD.replace("第1期", "")), INVALID_DATA);
        rejected(plain.replace("开课时间：2026年9月1日 至 2027年1月1日", "2026年12月31日学期结束"), INVALID_DATA);
    }

    @Test void intervalRejectsImpossibleExpiredFutureAndConflictingDates() throws Exception {
        assertEquals("2026-09-01 至 2027-01-01", MoocTerm.interval("2026/9/1—2027.1.1", CLOCK));
        for (String value : List.of("2026-02-30 至 2027-01-01", "2025-01-01 至 2025-06-30",
                "2027-01-01 至 2027-05-01", "2026-09-01 至 2027-01-01\n2026-10-01 至 2027-03-01")) {
            assertThrows(InputFailure.class, () -> MoocTerm.interval(value, CLOCK));
        }
        assertEquals("", MoocTerm.interval("作业截止 2026-09-01 至 2027-01-01", CLOCK));
    }

    @Test void challengeStopsEvenWithVisibleDirectoryButton() {
        home += "<div>请完成安全验证</div>";
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, this::smoke).reason());
        assertEquals(List.of(HOME), requests);
        assertEquals(1, counts.get("CHALLENGE_HINT"));
        assertFalse(counts.containsKey("DIRECTORY"));
        assertFalse(counts.containsKey("LOGIN_VISIBLE"));
    }

    @Test void duplicateTitlesRequireIdsAndPeerDeadlineSurvivesSplitLabels() throws Exception {
        rows = """
                <article data-homework-id=1><h4>单元作业</h4><div>提交截止时间：2026/12/01 08:00</div>
                <span>提交阶段</span><span aria-hidden=true>未提交</span>
                <div>互评</div><div>截止时间：2026/12/02 08:00</div><p>本人已互评</p></article>
                <article data-homework-id=2><h4>单元作业</h4><div>提交截止时间：2026/12/01 08:00</div>
                <p>有效提交次数：0/3</p></article>
                """;
        try (var session = open()) {
            var page = session.pull(BINDING.source(), Optional.empty());
            assertEquals(3, page.items().size());
            assertEquals(3, page.items().stream().map(RawItem::key).distinct().count());
            assertEquals(2, page.items().stream().filter(item -> item.progress() == RawItem.Progress.UNKNOWN
                    && item.dueAt().orElseThrow().equals(Instant.parse("2026-12-01T00:00:00Z"))).count());
            var peer = page.items().stream().filter(item -> item.title().endsWith("互评")).findFirst().orElseThrow();
            assertEquals(Instant.parse("2026-12-02T00:00:00Z"), peer.dueAt().orElseThrow());
            assertEquals(RawItem.Progress.DONE, peer.progress());
            rows = rows.replace("data-homework-id=2", "");
            assertEquals(INVALID_DATA, assertThrows(InputFailure.class,
                    () -> session.pull(BINDING.source(), page.nextCursor())).reason());
        }
    }

    @Test void incidentalNamesAndConflictingIdentitiesStopBeforeCourseMatching() {
        rejected(directory(CARD).replace(ACCOUNT, "<span class=j-nickname>旁人</span>"
                + "<article>" + ACCOUNT + "</article><div aria-hidden=true>" + ACCOUNT + "</div>"), INVALID_DATA);
        assertEquals(1, counts.get("IDENTITY_MISSING"));
        rejected(directory(CARD) + ACCOUNT.replace("甲", "乙"), INVALID_DATA);
        assertEquals(1, counts.get("IDENTITY_AMBIGUOUS"));
        assertFalse(counts.containsKey("LIST_VISIBLE"));
    }

    @Test void missingAssetsAndIncompletePagesCannotLookEmpty() {
        rejected(directory(CARD) + "<script src='https://invalid.example/missing.js'></script>", UNAVAILABLE);
        assertEquals(1, counts.get("BLOCK_RESOURCE"));
        assertEquals(1, counts.get("BLOCK_SCRIPT"));
        assertEquals(1, counts.get("REQUIRED_SCRIPT"));
        assertFalse(counts.containsKey("OPTIONAL_SCRIPT"));
        assertEquals(1, counts.get("SHELL_VISIBLE"));
        assertFalse(counts.containsKey("LOAD_FAILED"));
        assertFalse(counts.containsKey("LOGIN_VISIBLE"));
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
        assertEquals(1, counts.get("BLOCK_POST"));
        rejected(directory(CARD) + """
                <script>fetch('/dwr/call/plaincall/Course.getList.dwr',
                    {method:'POST',body:'callCount=2'}).catch(() => {})</script>
                """, UNAVAILABLE);
        assertEquals(1, counts.get("BLOCK_RESOURCE"));
        assertEquals(1, counts.get("BLOCK_DATA"));
    }

    @Test void missingAllowedScriptIsLoadFailedNotAPolicyBlock() {
        String script = "https://www.icourse163.org/synthetic/missing.js";
        unavailableResources.add(script);
        home = "<script src='" + script + "'></script><p>等待</p>";
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, () -> smoke()).reason());
        assertEquals(1, counts.get("LOAD_FAILED"));
        assertEquals(1, counts.get("REQUIRED_SCRIPT"));
        assertFalse(counts.containsKey("SHELL_VISIBLE"));
        assertEquals(1, counts.get("HOME"));
        assertEquals(1, counts.get("CLOSE"));
        assertFalse(counts.containsKey("BLOCK_RESOURCE"));
        assertFalse(counts.containsKey("BLOCK_SCRIPT"));
        assertFalse(counts.containsKey("LOGIN_VISIBLE"));
        assertFalse(counts.containsKey("DIRECTORY"));
    }

    @Test void knownOptionalLoginScriptIsCountedWithoutBlocking() throws Exception {
        home = "<script src='https://acstatic-dun.126.net/tool.min.js'></script>" + home;
        smoke();
        assertEquals(1, counts.get("BLOCK_SCRIPT"));
        assertEquals(1, counts.get("OPTIONAL_SCRIPT"));
        assertFalse(counts.containsKey("REQUIRED_SCRIPT"));
        assertFalse(counts.containsKey("LOAD_FAILED"));
        assertEquals(1, counts.get("CANDIDATE"));
    }

    @Test void bootstrapFamilyScriptIsCountedButStillRejected() {
        home = "<script src='" + BOOTSTRAP + "11112222333344'></script><p>等待</p>";
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, () -> smoke()).reason());
        assertEquals(1, counts.get("BLOCK_SCRIPT"));
        assertEquals(1, counts.get("REQUIRED_SCRIPT"));
        assertEquals(1, counts.get("BOOTSTRAP_SCRIPT"));
        assertFalse(counts.containsKey("STATIC_HOST_UNMATCHED"));
        assertFalse(counts.containsKey("OTHER_SOURCE_SCRIPT"));
        assertFalse(counts.containsKey("OPTIONAL_SCRIPT"));
        assertFalse(counts.containsKey("SHELL_VISIBLE"));
        assertFalse(counts.containsKey("DIRECTORY"));
    }

    @Test void bootstrapFamilyLiteralQueryIsClassifiedAndStillRejected() {
        String literal = "https://mc.stu.126.net/rc/bootstraps/main/bootstrap.js?t=111";
        home = "<script src='" + literal + "'></script><p>等待</p>";
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, () -> smoke()).reason());
        assertEquals(1, counts.get("BLOCK_SCRIPT"));
        assertEquals(1, counts.get("REQUIRED_SCRIPT"));
        assertEquals(1, counts.get("BOOTSTRAP_SCRIPT"));
        assertFalse(counts.containsKey("STATIC_HOST_UNMATCHED"));
        assertFalse(counts.containsKey("OTHER_SOURCE_SCRIPT"));
        assertEquals(List.of(HOME), requests);
    }

    @Test void knownAnalyticsAndPushScriptsStayBlockedAsOtherSources() {
        home = "<script src='https://hm.baidu.com/hm.js'></script>"
                + "<script src='https://zz.bdstatic.com/linksubmit/push.js'></script><p>等待</p>";
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, () -> smoke()).reason());
        assertEquals(2, counts.get("BLOCK_SCRIPT"));
        assertEquals(2, counts.get("REQUIRED_SCRIPT"));
        assertEquals(2, counts.get("OTHER_SOURCE_SCRIPT"));
        assertFalse(counts.containsKey("BOOTSTRAP_SCRIPT"));
        assertFalse(counts.containsKey("STATIC_HOST_UNMATCHED"));
        assertFalse(counts.containsKey("SHELL_VISIBLE"));
        assertEquals(List.of(HOME), requests);
    }

    @Test void blockedScriptWaitsForDelayedEntryWithoutClickingIt() {
        home = "<script src='https://invalid.example/missing.js'></script>"
                + "<div id=late></div><script>setTimeout(() => {"
                + "document.getElementById('late').innerHTML = "
                + "\"<a role=button target=_blank href='/" + CENTER + "'>我的课程</a>\";"
                + "}, 300)</script>";
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, () -> smoke()).reason());
        assertEquals(1, counts.get("BLOCK_SCRIPT"));
        assertEquals(1, counts.get("SHELL_VISIBLE"));
        assertFalse(counts.containsKey("DIRECTORY"));
        assertEquals(List.of(HOME), requests);
    }

    @Test void blockedScriptWithNoEntryExitsAfterBoundedWaitWithoutTimeout() {
        home = "<script src='https://invalid.example/missing.js'></script><p>等待</p>";
        var query = new Selection(profile, "mooc", "近代物理", Optional.empty(), Optional.empty(),
                CLOCK, Duration.ofSeconds(6));
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, () -> connector.match(query)).reason());
        assertEquals(1, counts.get("BLOCK_SCRIPT"));
        assertEquals(1, counts.get("CLOSE"));
        assertFalse(counts.containsKey("TIMEOUT"));
        assertFalse(counts.containsKey("SHELL_VISIBLE"));
        assertFalse(counts.containsKey("DIRECTORY"));
        assertEquals(List.of(HOME), requests);
    }

    @Test void blockedScriptWaitsForStableLoginPrompt() {
        home = "<script src='https://invalid.example/missing.js'></script>"
                + "<div id=late></div><script>setTimeout(() => {"
                + "document.getElementById('late').innerHTML = '<button>登录/注册</button>';"
                + "}, 250)</script>";
        assertEquals(LOGIN_REQUIRED, assertThrows(InputFailure.class, () -> smoke()).reason());
        assertEquals(1, counts.get("LOGIN_VISIBLE"));
        assertEquals(1, counts.get("SHELL_VISIBLE"));
        assertEquals(1, counts.get("BLOCK_SCRIPT"));
        assertFalse(counts.containsKey("DIRECTORY"));
        assertEquals(List.of(HOME), requests);
    }

    @Test void delayedEntryReplacingTransientLoginIsNotLoginExpiry() throws Exception {
        home = "<div id=late><button>登录/注册</button></div><script>setTimeout(() => {"
                + "document.getElementById('late').innerHTML = "
                + "\"<a role=button target=_blank href='/" + CENTER + "'>我的课程</a>\";"
                + "}, 300)</script>";
        smoke();
        assertEquals(1, counts.get("SHELL_VISIBLE"));
        assertEquals(1, counts.get("MATCH_COUNT"));
        assertFalse(counts.containsKey("LOGIN_VISIBLE"));
    }

    @Test void blockedScriptTransientLoginReplacementIsNotLoginExpiry() {
        home = "<script src='https://invalid.example/missing.js'></script>"
                + "<div id=late><button>登录/注册</button></div><script>setTimeout(() => {"
                + "document.getElementById('late').innerHTML = "
                + "\"<a role=button target=_blank href='/" + CENTER + "'>我的课程</a>\";"
                + "}, 300)</script>";
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, () -> smoke()).reason());
        assertEquals(1, counts.get("BLOCK_SCRIPT"));
        assertEquals(1, counts.get("SHELL_VISIBLE"));
        assertFalse(counts.containsKey("LOGIN_VISIBLE"));
        assertFalse(counts.containsKey("DIRECTORY"));
        assertEquals(List.of(HOME), requests);
    }

    @Test void blockedScriptPageErrorIsRecordedSeparatelyFromTimeout() {
        home = "<script src='https://invalid.example/missing.js'></script>"
                + "<script>setTimeout(() => { throw new Error('synthetic'); }, 0)</script><p>等待</p>";
        var query = new Selection(profile, "mooc", "近代物理", Optional.empty(), Optional.empty(),
                CLOCK, Duration.ofSeconds(6));
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, () -> connector.match(query)).reason());
        assertEquals(1, counts.get("PAGE_ERROR"));
        assertEquals(1, counts.get("BLOCK_SCRIPT"));
        assertFalse(counts.containsKey("TIMEOUT"));
        assertFalse(counts.containsKey("SHELL_VISIBLE"));
        assertFalse(counts.containsKey("DIRECTORY"));
        assertEquals(1, counts.get("CLOSE"));
    }

    @Test void blockedHomeWithoutKnownEntryDoesNotClickOtherVisibleLinks() {
        home = "<script src='https://invalid.example/missing.js'></script>"
                + "<a href='/unreviewed'>其他入口</a>";
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, () -> smoke()).reason());
        assertEquals(List.of(HOME), requests);
        assertEquals(1, counts.get("BLOCK_SCRIPT"));
        assertFalse(counts.containsKey("SHELL_VISIBLE"));
        assertFalse(counts.containsKey("DIRECTORY"));
    }

    @Test void bootstrapFamilyPatternRejectsFakeHostAndParameterInjection() {
        String fake = "https://mc.stu.126.net.evil.example/rc/bootstraps/main/bootstrap.js%3Ft=111";
        String injected = BOOTSTRAP + "111%26next=1";
        home = "<script src='" + fake + "'></script><script src='" + injected
                + "'></script><p>等待</p>";
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, () -> smoke()).reason());
        assertEquals(2, counts.get("BLOCK_SCRIPT"));
        assertEquals(2, counts.get("REQUIRED_SCRIPT"));
        assertEquals(1, counts.get("STATIC_HOST_UNMATCHED"));
        assertEquals(1, counts.get("OTHER_SOURCE_SCRIPT"));
        assertFalse(counts.containsKey("BOOTSTRAP_SCRIPT"));
    }

    @Test void bootstrapLikeStylesheetIsNotCountedAsScript() throws Exception {
        center = directory(CARD)
                + "<link rel=stylesheet href='" + BOOTSTRAP + "111'></link>";
        smoke();
        assertEquals(1, counts.get("BLOCK_STYLE"));
        assertEquals(1, counts.get("CANDIDATE"));
        assertFalse(counts.containsKey("REQUIRED_SCRIPT"));
        assertFalse(counts.containsKey("BOOTSTRAP_SCRIPT"));
        assertFalse(counts.containsKey("STATIC_HOST_UNMATCHED"));
        assertFalse(counts.containsKey("OTHER_SOURCE_SCRIPT"));
    }

    @Test void repeatedBootstrapFamilyBlocksAreCountedEachTime() {
        home = "<script src='" + BOOTSTRAP + "111'></script><script src='" + BOOTSTRAP
                + "222'></script><p>等待</p>";
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, () -> smoke()).reason());
        assertEquals(2, counts.get("BLOCK_SCRIPT"));
        assertEquals(2, counts.get("REQUIRED_SCRIPT"));
        assertEquals(2, counts.get("BOOTSTRAP_SCRIPT"));
        assertFalse(counts.containsKey("STATIC_HOST_UNMATCHED"));
        assertFalse(counts.containsKey("OTHER_SOURCE_SCRIPT"));
        assertFalse(counts.containsKey("OPTIONAL_SCRIPT"));
    }

    @Test void missingStyleDoesNotDiscardVisibleCourseList() throws Exception {
        String style = "https://www.icourse163.org/synthetic/missing.css";
        unavailableResources.add(style);
        center = directory(CARD) + "<link rel=stylesheet href='" + style + "'>";
        smoke();
        assertEquals(1, counts.get("LOAD_FAILED"));
        assertEquals(1, counts.get("LIST_VISIBLE"));
        assertEquals(1, counts.get("CANDIDATE"));
        assertEquals(1, counts.get("MATCH_COUNT"));
        assertFalse(counts.containsKey("BLOCK_RESOURCE"));
        assertFalse(counts.containsKey("BLOCK_STYLE"));
        assertFalse(counts.containsKey("DETAIL"));
    }

    @Test void blockedOptionalResourcesAreClassifiedWithoutHidingList() throws Exception {
        center = directory(CARD)
                + "<link rel=stylesheet href='https://invalid.example/theme.css'>"
                + "<img src='https://invalid.example/pixel.png'>";
        smoke();
        assertEquals(1, counts.get("BLOCK_STYLE"));
        assertEquals(1, counts.get("BLOCK_OTHER"));
        assertEquals(2, counts.get("BLOCK_RESOURCE"));
        assertEquals(1, counts.get("LIST_VISIBLE"));
        assertFalse(counts.containsKey("LOAD_FAILED"));
        assertFalse(counts.containsKey("DETAIL"));
    }

    @Test void allowedHomeAddressNormalizationIsCounted() throws Exception {
        home = home + "<script>history.replaceState({}, '', '/home.htm')</script>";
        smoke();
        assertEquals(1, counts.get("HOME_REDIRECT"));
        assertEquals(1, counts.get("SHELL_VISIBLE"));
        assertEquals(1, counts.get("DIRECTORY"));
        assertEquals(1, counts.get("CANDIDATE"));
        assertFalse(counts.containsKey("BLOCK_DOCUMENT"));
    }

    @Test void failedAllowedHomeNavigationIsCountedWithoutTimeout() {
        abortHome = true;
        var query = new Selection(profile, "mooc", "近代物理", Optional.empty(), Optional.empty(),
                CLOCK, Duration.ofSeconds(20));
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, () -> connector.match(query)).reason());
        assertEquals(1, counts.get("LOAD_FAILED"));
        assertEquals(1, counts.get("NAVIGATION_FAILED"));
        assertEquals(1, counts.get("CLOSE"));
        assertFalse(counts.containsKey("TIMEOUT"));
        assertFalse(counts.containsKey("SHELL_VISIBLE"));
    }

    @Test void styleBlockedExtraTabIsRejectedAsAmbiguous() {
        center = directory(CARD)
                + "<link rel=stylesheet href='https://invalid.example/theme.css'>"
                + "<button aria-selected=false>MOOC 课程 (1)</button>";
        rejected(center, INVALID_DATA);
        assertEquals(1, counts.get("BLOCK_STYLE"));
        assertFalse(counts.containsKey("CANDIDATE"));
        assertFalse(counts.containsKey("DETAIL"));
    }

    @Test void styleBlockedOutsideDuplicateCardIsRejected() {
        center = directory(CARD)
                + "<link rel=stylesheet href='https://invalid.example/theme.css'>"
                + "<section><div><a href='/learn/other?tid=9'><span>合成近代物理</span></a></div>"
                + "<span class=term>第2期</span></section>";
        rejected(center, INVALID_DATA);
        assertEquals(1, counts.get("BLOCK_STYLE"));
        assertFalse(counts.containsKey("CANDIDATE"));
        assertFalse(counts.containsKey("DETAIL"));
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

    @Test void alternateHomeEntrySucceedsWithoutOpeningDetails() throws Exception {
        home = "<a href='/" + CENTER + "'>个人中心</a>";
        smoke();
        assertEquals(List.of(HOME, HOME + CENTER), requests);
        assertEquals(1, counts.get("CANDIDATE"));
        assertFalse(counts.containsKey("DETAIL"));
    }

    @Test void delayedHomeEntryIsWaitedForWithoutGuessing() throws Exception {
        home = "<div id=late></div><script>setTimeout(() => {"
                + "document.getElementById('late').innerHTML = "
                + "\"<a role=button target=_blank href='/" + CENTER + "'>我的课程</a>\";"
                + "}, 150)</script>";
        smoke();
        assertEquals(List.of(HOME, HOME + CENTER), requests);
        assertEquals(1, counts.get("SHELL_VISIBLE"));
        assertEquals(1, counts.get("DIRECTORY"));
    }

    @Test void multipleOpenTermsAreAmbiguousAndNeverPicked() {
        center = directory(CARD + CARD.replace("tid=7", "tid=8").replace("第1期", "第2期"));
        rejected(center, INVALID_DATA);
        assertFalse(counts.containsKey("DETAIL"));
    }

    @Test void staleLoginOnCoursePageStopsBeforeTaskRecords() throws Exception {
        identity = "<button>登录/注册</button>" + identity;
        try (var session = open()) {
            assertEquals(LOGIN_REQUIRED, assertThrows(InputFailure.class,
                    () -> session.pull(BINDING.source(), Optional.empty())).reason());
        }
        assertEquals(List.of(HOME, HOME + CENTER, HOME + COURSE), requests);
        assertEquals(1, counts.get("LOGIN_VISIBLE"));
        assertFalse(counts.containsKey("RECORDS"));
        assertFalse(counts.containsKey("BLOCK_DOCUMENT"));
    }

    @Test void unreviewedRedirectIsBlockedBeforeAnyOtherSection() {
        home = "<script>location.replace('https://www.icourse163.org/unreviewed')</script>";
        var query = new Selection(profile, "mooc", "近代物理", Optional.empty(), Optional.empty(),
                CLOCK, Duration.ofSeconds(20));
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, () -> connector.match(query)).reason());
        assertEquals(1, counts.get("BLOCK_DOCUMENT"));
        assertEquals(1, counts.get("CLOSE"));
        assertFalse(counts.containsKey("DIRECTORY"));
        assertFalse(counts.containsKey("DETAIL"));
        assertFalse(counts.containsKey("NAVIGATION_FAILED"));
    }

    @Test void secondaryWindowCannotNavigateOutsideTheDirectory() {
        home = "<script>window.open('/unreviewed')</script><p>等待页面</p>";
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, this::smoke).reason());
        assertEquals(List.of(HOME), requests);
        assertEquals(1, counts.get("BLOCK_DOCUMENT"));
        assertEquals(1, counts.get("CLOSE"));
        assertFalse(counts.containsKey("DETAIL"));
        assertFalse(counts.containsKey("TIMEOUT"));
    }

    @Test void publicPanelOpensOnlyItsTitleAfterAnIndependentTermMatch() throws Exception {
        home = home.replace(CENTER, CENTER + "#/home/course");
        center = directory(panel("<span class=term>第1期</span>"));
        try (var session = open()) {
            assertEquals(2, session.pull(BINDING.source(), Optional.empty()).items().size());
            assertEquals(List.of(HOME, HOME + CENTER, HOME + COURSE), requests);
            assertFalse(counts.containsKey("BLOCK_DOCUMENT"));
        }
        rejected(directory(panel("")), INVALID_DATA);
        assertEquals(1, counts.get("TERM_MISSING"));
        assertFalse(counts.containsKey("DETAIL"));
    }

    private void enrollment() {
        center = directory(MoocAssistedCheckTest.enrolledPanel().replace("/learn/sample?tid=7", "/" + OFFERING))
                + "<script>window.loaded=fetch('/" + PANEL + "',{method:'POST'}).then(r => r.json())</script>";
        rows = mixedArticles();
        identity = USER + ACCOUNT + "<h1>合成近代物理</h1>";
    }

    @Test void enrollmentNeedsTheSamePublicCourseAndActiveInterval() throws InputFailure {
        var end = LocalDate.of(2027, 1, 1);
        var record = MoocAssistedCheckTest.RECORD;
        var envelope = "{\"result\":{\"list\":[%s]}}";
        for (String bad : List.of(record.replace("sample", "other"), record.replace("\"mode\":0", "\"mode\":10"),
                record.replace("\"courseId\":2", "\"courseId\":3"), record.replace("1798819140000", "1798719140000"),
                record.replace("1788192000000", "1798819139000"), record.replace("\"id\":7", "\"id\":0"))) {
            var data = com.google.gson.JsonParser.parseString(envelope.formatted(bad)).getAsJsonObject();
            assertThrows(InputFailure.class, () -> MoocEnrollment.select(data, "sample-2", BINDING.course(),
                    end, CLOCK, new HashMap<>()));
        }
        var data = com.google.gson.JsonParser.parseString(envelope.formatted(record)).getAsJsonObject();
        var selected = MoocEnrollment.select(data, "sample-2", BINDING.course(), end, CLOCK, new HashMap<>())
                .orElseThrow();
        assertTrue(selected.assessment(HOME + OFFERING_LIST));
        assertTrue(selected.content(HOME + OFFERING));
        for (String extra : List.of("#", "&tid=7", "&classId=8", "/task")) {
            assertFalse(selected.content(HOME + OFFERING + extra));
            assertFalse(selected.assessment(HOME + OFFERING_LIST + extra));
        }
    }

    @Test void cancelledOwnerArrivalNeverNavigatesOrStartsAutomaticRecovery() {
        var manual = new MoocConnector(() -> new MoocBrowser(this::fulfill, (stage, context) -> {
            assertEquals("HOME_READY", stage);
            return false;
        }), (key, value) -> counts.merge(key, value, Integer::sum));
        var selection = new Selection(profile, "mooc", "近代物理", Optional.empty(), Optional.empty(),
                CLOCK, Duration.ofSeconds(20));
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, () -> manual.match(selection)).reason());
        assertTrue(requests.isEmpty());
        assertFalse(counts.containsKey("DIRECTORY"));
        assertEquals(1, counts.get("CLOSE"));
    }

    @Test void explicitOwnerArrivalUsesOnlyDirectoryAndDoesNotBecomeAPull() throws Exception {
        enrollment();
        List<String> stages = new CopyOnWriteArrayList<>();
        var manual = new MoocConnector(() -> new MoocBrowser(this::fulfill, (stage, context) -> {
            stages.add(stage);
            var page = context.newPage();
            if (stage.equals("HOME_READY")) page.navigate(HOME);
            else {
                page.navigate(HOME + CENTER + "#/home/course");
                page.evaluate("window.loaded.then(() => true)");
            }
            return true;
        }));
        var selection = new Selection(profile, "mooc", "近代物理", Optional.empty(), Optional.empty(),
                CLOCK, Duration.ofSeconds(20));
        var match = manual.match(selection);
        assertEquals(List.of("HOME_READY", "DIRECTORY_READY"), stages);
        assertEquals(LABEL, match.accountLabel());
        assertTrue(match.group().startsWith("2026-09-01 至 2027-01-01 · 开课 "));
        assertEquals(List.of(HOME, HOME + CENTER, HOME + PANEL), requests);

        var single = MoocConnector.withOwnerArrival((k, n) -> {}, s -> fail("No launch"));
        assertThrows(InputFailure.class, () -> single.open(new Context(profile, LABEL, List.of(BINDING),
                CLOCK, Duration.ofSeconds(10))));
        assertThrows(InputFailure.class, () -> single.match(new Selection(profile, "spoc", "近代物理",
                Optional.empty(), Optional.empty(), CLOCK, Duration.ofSeconds(10))));
        var missing = new Selection(profile.resolve("missing"), "mooc", "近代物理", Optional.empty(),
                Optional.empty(), CLOCK, Duration.ofSeconds(10));
        assertThrows(InputFailure.class, () -> single.match(missing));
        assertThrows(InputFailure.class, () -> single.match(selection));
    }

    @Test void matchedEnrollmentAllowsOnlyItsExactCourseAndTerm() throws Exception {
        enrollment();
        var selection = new Selection(profile, "mooc", "近代物理", Optional.empty(), Optional.empty(),
                CLOCK, Duration.ofSeconds(20));
        var matched = connector.match(selection);
        assertEquals(List.of(HOME, HOME + CENTER, HOME + PANEL), requests);
        var binding = new Binding(BINDING.source(), "mooc", matched.course(), matched.group(), Set.of(Access.TASKS));
        var account = new Context(profile, matched.accountLabel(), List.of(binding), CLOCK, Duration.ofSeconds(20));
        try (var session = connector.open(account)) {
            requests.clear();
            var result = session.pull(binding.source(), Optional.empty());
            assertEquals(12, result.items().size());
            assertTrue(result.items().stream().allMatch(i -> i.progress() == RawItem.Progress.UNKNOWN));
            assertEquals(List.of(HOME, HOME + CENTER, HOME + PANEL, HOME + OFFERING, HOME + OFFERING_LIST), requests);
            requests.clear();
            record = record.replace("\"id\":7", "\"id\":8");
            assertThrows(InputFailure.class, () -> session.pull(binding.source(), Optional.empty()));
            assertEquals(List.of(HOME, HOME + CENTER, HOME + PANEL), requests);
            requests.clear();
            record = MoocAssistedCheckTest.RECORD;
            center = center.replace(OFFERING, OFFERING.replace("sample-2", "sample-3"));
            assertThrows(InputFailure.class, () -> session.pull(binding.source(), Optional.empty()));
            assertEquals(List.of(HOME, HOME + CENTER, HOME + PANEL), requests);
        }
    }

    // The fixture cannot dispatch its first navigation until waitForPopup has returned.
    private Session blankPopup(Consumer<Page> action) throws InputFailure {
        center = directory(panel("<span class=term>第1期</span>")
                .replace("? '/learn/sample?tid=7'", "? 'about:blank'"));
        var factory = new MoocConnector(() -> new MoocBrowser(new MoocBrowser.Replay() {
            @Override public void accept(Route route) { fulfill(route); }

            @Override public void popup(Page page) {
                assertEquals("about:blank", page.url());
                assertEquals(List.of(HOME, HOME + CENTER), requests);
                page.onClose(ignored -> counts.merge("POPUP_CLOSED", 1, Integer::sum));
                counts.merge("POPUP_BLANK", 1, Integer::sum);
                action.accept(page);
            }
        }), (key, n) -> {
            counts.merge(key, n, Integer::sum);
            if (key.equals("CLOSE")) popupCleanup.countDown();
        });
        return factory.open(new Context(profile, LABEL, List.of(BINDING), CLOCK, Duration.ofSeconds(20)));
    }

    private static void dispatch(Page page, String path) {
        page.evaluate("url => { location.replace(url) }", HOME + path);
    }

    private void closedPopup(boolean read) {
        assertEquals(1, counts.get("POPUP_BLANK"));
        assertEquals(1, counts.get("POPUP_CLOSED"));
        assertEquals(1, counts.get("CLOSE"));
        assertEquals(read, counts.containsKey("RECORDS"));
    }

    @Test void popupBeforeGuardedNavigationStillRequiresTheCommittedCourse() throws Exception {
        try (var session = blankPopup(page -> dispatch(page, COURSE))) {
            assertEquals(2, session.pull(BINDING.source(), Optional.empty()).items().size());
        }
        assertEquals(List.of(HOME, HOME + CENTER, HOME + COURSE), requests);
        assertFalse(counts.containsKey("BLOCK_DOCUMENT"));
        closedPopup(true);
    }

    private void deniedPopup(Consumer<Page> action, List<String> permitted) throws Exception {
        try (var session = blankPopup(action)) {
            assertEquals(UNAVAILABLE, assertThrows(InputFailure.class,
                    () -> session.pull(BINDING.source(), Optional.empty())).reason());
        }
        assertEquals(permitted, requests);
        assertEquals(1, counts.get("BLOCK_DOCUMENT"));
        assertFalse(counts.containsKey("TIMEOUT"));
        closedPopup(false);
    }

    @Test void wrongPopupTargetNeverReachesReplay() throws Exception {
        deniedPopup(page -> dispatch(page, "learn/sample?cid=7"), List.of(HOME, HOME + CENTER));
    }

    @Test void openerCannotSupplyThePendingPopupNavigation() throws Exception {
        deniedPopup(page -> dispatch(page.opener(), COURSE), List.of(HOME, HOME + CENTER));
    }

    @Test void redirectedPopupCannotReplaceTheApprovedTerm() throws Exception {
        identity = "<script>location.replace('/learn/sample?tid=8')</script>";
        deniedPopup(page -> dispatch(page, COURSE), List.of(HOME, HOME + CENTER, HOME + COURSE));
    }

    @Test void closedPopupStopsWaitingForItsFirstNavigation() throws Exception {
        try (var session = blankPopup(Page::close)) {
            assertEquals(UNAVAILABLE, assertThrows(InputFailure.class,
                    () -> session.pull(BINDING.source(), Optional.empty())).reason());
        }
        assertEquals(List.of(HOME, HOME + CENTER), requests);
        assertFalse(counts.containsKey("TIMEOUT"));
        closedPopup(false);
    }

    @Test void blankPopupExpiresWithoutAdmittingAnotherRequest() throws Exception {
        try (var session = blankPopup(page -> page.setDefaultTimeout(250))) {
            assertEquals(UNAVAILABLE, assertThrows(InputFailure.class,
                    () -> session.pull(BINDING.source(), Optional.empty())).reason());
        }
        assertEquals(List.of(HOME, HOME + CENTER), requests);
        assertEquals(1, counts.get("TIMEOUT"));
        closedPopup(false);
    }

    @Test void cancelledPopupClosesWithoutAdmittingAnotherRequest() throws Exception {
        var ready = new CountDownLatch(1);
        try (var caller = Executors.newSingleThreadExecutor();
             var session = blankPopup(page -> ready.countDown())) {
            var result = caller.submit(() -> session.pull(BINDING.source(), Optional.empty()));
            assertTrue(ready.await(20, TimeUnit.SECONDS));
            session.close();
            var failure = assertThrows(ExecutionException.class, () -> result.get(5, TimeUnit.SECONDS));
            assertEquals(UNAVAILABLE, assertInstanceOf(InputFailure.class, failure.getCause()).reason());
            assertTrue(popupCleanup.await(5, TimeUnit.SECONDS));
        }
        assertEquals(List.of(HOME, HOME + CENTER), requests);
        assertFalse(counts.containsKey("TIMEOUT"));
        closedPopup(false);
    }

    @Test void rescheduleAfterLoginAndTermFailuresKeepsTheCommittedPeerCursor() throws Exception {
        var key = BINDING.source();
        center = directory(panel("<span class=term>第1期</span>"));
        rows = """
                <article data-homework-id=7><h4>单元作业</h4>
                  <div>提交截止时间：2026/12/01 08:00</div><p>本人已提交</p>
                  <div>互评截止时间：2026/12/05 08:00</div><p>本人未互评</p>
                </article>
                """;
        Optional<String> saved;
        List<RawItem> before;
        try (var session = open()) {
            var first = session.pull(key, Optional.empty());
            saved = first.nextCursor();
            before = first.items();
            assertTrue(saved.isPresent());
            assertEquals(2, before.size());
            var validCenter = center;
            center = validCenter.replace("第1期", "第2期");
            assertEquals(INVALID_DATA, assertThrows(InputFailure.class, () -> session.pull(key, saved)).reason());
            assertEquals(1, counts.get("DETAIL"));
            center = validCenter;
            String authorized = identity;
            identity = "<button>登录/注册</button>";
            assertEquals(LOGIN_REQUIRED, assertThrows(InputFailure.class, () -> session.pull(key, saved)).reason());
            assertEquals(1, counts.get("RECORDS"));
            identity = authorized;
        }
        rows = rows.replace("12/01", "12/03");
        try (var session = open()) {
            var changed = session.pull(key, saved);
            assertEquals(2, changed.items().size());
            for (var old : before) {
                var current = changed.items().stream().filter(i -> i.key().equals(old.key())).findFirst().orElseThrow();
                if (old.title().endsWith("互评")) {
                    assertEquals(old, current);
                    assertEquals(RawItem.Progress.OPEN, current.progress());
                } else {
                    assertEquals(2, current.revision());
                    assertEquals(RawItem.Progress.DONE, current.progress());
                    assertEquals(Instant.parse("2026-12-03T00:00:00Z"), current.dueAt().orElseThrow());
                }
            }
            assertEquals(changed, session.pull(key, changed.nextCursor()));
        }
    }

    @Test void paginationAppearingDuringFinalRowReadCannotAdvanceTheCursor() throws Exception {
        rows += """
                <script>
                const quiz = document.querySelector('article');
                let reads = 0;
                Object.defineProperty(quiz, 'dataset', {get() {
                    if (++reads === 2) queueMicrotask(() => {
                        document.body.insertAdjacentHTML('beforeend', '<div class=pagination>2</div>');
                    });
                    return {quizId:'42'};
                }});
                </script>
                """;
        try (var session = open()) {
            assertEquals(INVALID_DATA, assertThrows(InputFailure.class,
                    () -> session.pull(BINDING.source(), Optional.empty())).reason());
            assertFalse(counts.containsKey("ROW_COUNT"));
            assertEquals(List.of(HOME, HOME + CENTER, HOME + COURSE), requests);
        }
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

    @Test void assessmentLinkRequiresAnExplicitBoundTidAndCanonicalDestination() {
        String course = HOME + COURSE;
        String list = HOME + ASSESSMENTS;
        assertTrue(MoocBrowser.assessmentLink(course, list, list));
        assertTrue(MoocBrowser.assessmentLink(course, "/" + ASSESSMENTS, list));
        for (String source : List.of(course.replace("tid=", "cid="), course.replace("tid=", "termId="),
                course.replace("learn/", "spoc/learn/"), course.replace("sample", "other"), course + "&tid=7")) {
            assertFalse(MoocBrowser.assessmentLink(source, list, list));
        }
        for (String other : List.of(list.replace("www.", "other."), list.replace("https:", "http:"),
                list.replace("tid=7", "tid=8"), list.replace("sample", "other"), list + "&tid=7", list + "#",
                list + "&next=other", list.replace("assessments", "assessments/quiz"))) {
            assertFalse(MoocBrowser.assessmentLink(course, other, other));
        }
        assertFalse(MoocBrowser.assessmentLink(course, list.replace("sample", "other/../sample"), list));
        assertThrows(IllegalArgumentException.class, () -> MoocBrowser.courseKey(list));
    }

    static final String WEEKLY = """
            <section><h3>第一周</h3>
              <div><span>第一周 单元测验</span><span>截止时间：2026/12/01 08:00</span>
                <button onclick="location='/forbidden'">展开详情</button></div>
              <div><span>第一周 单元测试</span><span>截止时间：2026/12/01 08:00</span>
                <p>已结束</p><span>有效提交次数 1/3</span></div>
              <div><span>第一周 单元作业</span><span>提交截止时间：2026/12/01 08:00</span>
                <div>本人已提交</div><div>互评截止时间：2026/12/04 09:00</div><div>本人未互评</div></div>
            </section>
            <section><h3>第二周</h3>
              <div><span>第二周 单元作业</span><span>截止时间：2026/12/08 08:00</span></div>
            </section>
            """;

    static String mixedArticles() {
        var html = new StringBuilder();
        for (int i = 1; i <= 6; i++) {
            String heading = "第" + i + "周 ";
            String due = "<span>截止时间：2026/12/0" + i + " 08:00</span>";
            html.append("<section><h3>").append(heading).append("</h3>")
                    .append("<article><h4>").append(heading).append("单元测验</h4>").append(due).append("</article>")
                    .append("<article><h4>").append(heading).append(i < 5 ? "单元作业" : "综合作业")
                    .append("</h4>").append(due).append("</article></section>");
        }
        return html.toString();
    }

    @Test void weeklyAssessmentArticlesIncludeRowsWithoutUnitPrefix() throws Exception {
        assessmentLink = "<a href='/" + ASSESSMENTS + "'>测验与作业</a>";
        rows = mixedArticles();
        try (var session = open()) {
            var page = session.pull(BINDING.source(), Optional.empty());
            assertEquals(12, page.items().size());
            assertEquals(6, page.items().stream().filter(i -> i.kind() == RawItem.Kind.ASSIGNMENT).count());
            assertEquals(2, page.items().stream().filter(i -> i.title().endsWith("综合作业")).count());
            assertTrue(page.items().stream().allMatch(i -> i.progress() == RawItem.Progress.UNKNOWN
                    && i.dueAt().isPresent()));
            assertEquals(12, counts.get("ROW_COUNT"));
        }
    }

    @Test void weeklyAssessmentRowsUseTheirOwnDueAndProgress() throws Exception {
        assessmentLink = "<a href='/" + ASSESSMENTS + "'>测验与作业</a>";
        rows = WEEKLY;
        try (var session = open()) {
            var page = session.pull(BINDING.source(), Optional.empty());
            assertEquals(5, page.items().size());
            assertEquals(2, page.items().stream().filter(i -> i.kind() == RawItem.Kind.QUIZ).count());
            assertEquals(3, page.items().stream().filter(i -> i.dueAt().orElseThrow()
                    .equals(Instant.parse("2026-12-01T00:00:00Z"))).count());
            for (var item : page.items()) {
                if (item.title().endsWith(" · 互评")) {
                    assertEquals(Instant.parse("2026-12-04T01:00:00Z"), item.dueAt().orElseThrow());
                    assertEquals(RawItem.Progress.OPEN, item.progress());
                } else if (item.title().equals("第一周 单元作业")) {
                    assertEquals(RawItem.Progress.DONE, item.progress());
                } else assertEquals(RawItem.Progress.UNKNOWN, item.progress());
            }
            assertEquals(4, counts.get("ROW_COUNT"));
            assertEquals(List.of(HOME, HOME + CENTER, HOME + COURSE, HOME + ASSESSMENTS), requests);
        }
    }

    @Test void verifiedCourseOpensOnlyItsExactAssessmentList() throws Exception {
        assessmentLink = "<a href='/" + ASSESSMENTS + "'>测验与作业</a>";
        try (var session = open()) {
            var page = session.pull(BINDING.source(), Optional.empty());
            assertEquals(2, page.items().size());
            assertTrue(page.items().stream().allMatch(item -> item.dueAt().isPresent()));
            assertEquals(List.of(HOME, HOME + CENTER, HOME + COURSE, HOME + ASSESSMENTS), requests);
            assertEquals(2, counts.get("ROW_COUNT"));
        }
        assertEquals(1, counts.get("CLOSE"));
    }

    @Test void wrongAssessmentLinksNeverStartTheListRead() throws Exception {
        for (String href : List.of(ASSESSMENTS.replace("sample", "other"), ASSESSMENTS.replace("tid=7", "tid=8"),
                ASSESSMENTS.replace("assessments", "assessments/quiz"))) {
            assessmentLink = "<a href='/" + href + "'>测验与作业</a>";
            requests.clear();
            try (var session = open()) {
                assertEquals(INVALID_DATA, assertThrows(InputFailure.class,
                        () -> session.pull(BINDING.source(), Optional.empty())).reason());
                assertEquals(List.of(HOME, HOME + CENTER, HOME + COURSE), requests);
                assertFalse(counts.containsKey("RECORDS"));
            }
        }
        assertEquals(3, counts.get("CLOSE"));
    }

    @Test void assessmentClickCannotSubstituteAnUnapprovedNavigation() throws Exception {
        assessmentLink = "<a href='/" + ASSESSMENTS
                + "' onclick=\"event.preventDefault();location='/mooc/learn/other/assessments?tid=7'\">测验与作业</a>";
        try (var session = open()) {
            assertThrows(InputFailure.class, () -> session.pull(BINDING.source(), Optional.empty()));
            assertEquals(List.of(HOME, HOME + CENTER, HOME + COURSE), requests);
            assertEquals(1, counts.get("BLOCK_DOCUMENT"));
            assertFalse(counts.containsKey("ROW_COUNT"));
        }
        assertEquals(1, counts.get("CLOSE"));
    }

    @Test void courseIdentityRecheckedBeforeListAndOnlyExplicitEmptyAccepted() throws Exception {
        try (var session = open()) {
            String original = identity;
            for (var wrong : List.of(original.replace("甲", "乙"), original.replace(ACCOUNT, ""),
                    original.replace("id:1", "id:2"),
                        original.replace("class=term", "aria-hidden=true class=term"),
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

    @Test void throwingDiagnosticsSinkDoesNotAlterSuccessfulMatch() throws Exception {
        var factory = new MoocConnector(() -> new MoocBrowser(this::fulfill),
                (key, count) -> { throw new IllegalStateException("secret"); });
        var query = new Selection(profile, "mooc", "近代物理", Optional.empty(), Optional.empty(),
                CLOCK, Duration.ofSeconds(20));
        assertNotNull(factory.match(query));
    }

    @Test void timeoutRetainsLastStageAndReportsCleanup() {
        home = "<p>等待</p>";
        var query = new Selection(profile, "mooc", "近代物理", Optional.empty(), Optional.empty(),
                CLOCK, Duration.ofSeconds(9));
        assertEquals(UNAVAILABLE, assertThrows(InputFailure.class, () -> connector.match(query)).reason());
        assertEquals(1, counts.get("TIMEOUT"));
        assertEquals(1, counts.get("HOME"));
        assertFalse(counts.containsKey("SHELL_VISIBLE"));
        assertFalse(counts.containsKey("DIRECTORY"));
        assertFalse(counts.containsKey("LOGIN_VISIBLE"));
        assertEquals(1, counts.get("CLOSE"));
    }

    @Test void directorySmokeDropsUnknownAndNegativeDiagnostics() {
        assertEquals("HOME=1", DirectorySmoke.diagnosticLine("HOME", 1));
        assertEquals("ROW_COUNT=0", DirectorySmoke.diagnosticLine("ROW_COUNT", 0));
        assertEquals("HOME_REDIRECT=1", DirectorySmoke.diagnosticLine("HOME_REDIRECT", 1));
        assertEquals("QUERY_REDIRECT_BLOCKED=1",
                DirectorySmoke.diagnosticLine("QUERY_REDIRECT_BLOCKED", 1));
        assertNull(DirectorySmoke.diagnosticLine("UNKNOWN", 1));
        assertNull(DirectorySmoke.diagnosticLine("HOME", -1));
        assertNull(DirectorySmoke.diagnosticLine("HOME", null));
    }
}
