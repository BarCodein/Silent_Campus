package org.quietcampus.yuketang;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.Route;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Real headless Chrome replay of the production selectors and extraction code against
 * synthetic pages. Every request is aborted by the test route; no real platform is visited.
 */
class YuketangDirectoryTest {
    private static final String IDENTITY_ENDPOINT =
            "https://www.yuketang.cn/api/v3/user/basic-info";
    private static final String STUDENT_COURSE_ENDPOINT =
            "https://www.yuketang.cn/v2/api/web/courses/list?identity=2";
    private static final String TEACHER_COURSE_ENDPOINT =
            "https://www.yuketang.cn/v2/api/web/courses/list?identity=1";
    private static Playwright playwright;
    private static Browser browser;

    @TempDir
    Path profile;

    @BeforeAll
    static void startOfflineChrome() {
        Map<String, String> environment = new HashMap<>();
        for (String name : List.of("SystemRoot", "PATH", "TEMP", "TMP", "USERPROFILE", "APPDATA",
                "LOCALAPPDATA", "HOMEDRIVE", "HOMEPATH", "ComSpec", "WINDIR", "OS",
                "PROCESSOR_ARCHITECTURE", "NUMBER_OF_PROCESSORS", "SystemDrive", "ProgramFiles",
                "ProgramFiles(x86)", "ProgramData")) {
            String value = System.getenv(name);
            if (value != null) {
                environment.put(name, value);
            }
        }
        environment.put("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1");
        playwright = Playwright.create(new Playwright.CreateOptions().setEnv(environment));
        browser = playwright.chromium().launch(new BrowserType.LaunchOptions()
                .setChannel("chrome")
                .setHeadless(true)
                .setArgs(List.of("--disable-background-networking", "--disable-extensions",
                        "--disable-sync", "--disable-notifications",
                        "--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1")));
    }

    @AfterAll
    static void stopOfflineChrome() {
        if (browser != null) {
            browser.close();
        }
        if (playwright != null) {
            playwright.close();
        }
    }

    @Test
    void productionSelectorsReadScopedCardsAndWrappedLabels() throws Exception {
        String html = panelDirectoryPage(false,
                card("c1", "光学<br>基础", "光电<br>1 班", "")
                        + card("c2", "光学<br>基础", "光电<br>2 班", ""), "");
        withPage(html, (page, blocked) -> {
            assertTrue(PlaywrightPageSupport.openDirectoryTab(page));
            assertEquals(1, ((Number) page.evaluate("window.clicks")).intValue());
            assertTrue(PlaywrightPageSupport.directoryTabSelected(page));
            Map<String, Integer> diagnostics = new LinkedHashMap<>();
            YuketangPlaywrightPage view = new YuketangPlaywrightPage(page,
                    new YuketangDiagnostics((key, value) -> diagnostics.merge(key, value, Integer::sum)));
            YuketangDirectoryView directory = view.directoryView("光学");
            assertEquals(YuketangPageState.READY, directory.state());
            assertEquals("sample", YuketangLiveParser.visibleText(directory.accountLabel(), 256));
            assertEquals("示例大学", YuketangLiveParser.visibleText(directory.deployment(), 256));
            List<YuketangLiveParser.NormalizedCard> cards = YuketangLiveParser.normalizedCards(directory);
            assertEquals(List.of("光学 基础", "光学 基础"),
                    cards.stream().map(YuketangLiveParser.NormalizedCard::title).toList());
            assertEquals(List.of("光电 1 班", "光电 2 班"),
                    cards.stream().map(YuketangLiveParser.NormalizedCard::classLabel).toList());

            CourseConnector.Selection exact = ConnectorTestSupport.selection(profile,
                    Optional.of("光电 1 班"), Optional.of("sample"));
            CourseConnector.Match match = YuketangLiveParser.match(directory, exact);
            assertEquals("光学 基础", match.course());
            assertEquals("光电 1 班", match.group());
            assertThrows(InputFailure.class, () -> YuketangLiveParser.match(directory,
                    ConnectorTestSupport.selection(profile, Optional.empty(), Optional.of("sample"))));
            assertThrows(InputFailure.class, () -> YuketangLiveParser.match(directory,
                    ConnectorTestSupport.selection(profile, Optional.of("光电 3 班"),
                            Optional.of("sample"))));

            assertTrue(diagnostics.getOrDefault("IDENTITY", 0) >= 1);
            assertTrue(diagnostics.getOrDefault("CANDIDATE", 0) >= 1);
            assertEquals(2, diagnostics.getOrDefault("MATCH_COUNT", 0));
            assertEquals(1, diagnostics.getOrDefault("SHELL_VISIBLE", 0));
            assertEquals(1, diagnostics.getOrDefault("LIST_VISIBLE", 0));
            assertEquals(0, diagnostics.getOrDefault("EMPTY_VISIBLE", 0));
            assertTrue(blocked.get() >= 1);
        });
    }

    @Test
    void loginMissingIdentityEmptyDirectoryAndMissingTabAreDistinct() throws Exception {
        withPage("<html><body><div>扫码登录</div><div>请登录</div>"
                        + "<img src='https://offline.invalid/login.png'></body></html>",
                (page, blocked) -> {
                    Map<String, Integer> diagnostics = new LinkedHashMap<>();
                    assertTrue(PlaywrightPageSupport.loginVisible(page, new YuketangDiagnostics(
                            (key, value) -> diagnostics.merge(key, value, Integer::sum))));
                    assertEquals(1, diagnostics.getOrDefault("LOGIN_VISIBLE", 0));
                });
        withPage("<html><body><div>普通页面</div></body></html>", (page, blocked) -> {
            page.navigate("data:text/html,<html><body><div>plain</div></body></html>#login");
            Map<String, Integer> diagnostics = new LinkedHashMap<>();
            assertTrue(PlaywrightPageSupport.loginPromptVisible(page));
            assertTrue(PlaywrightPageSupport.loginVisible(page, new YuketangDiagnostics(
                    (key, value) -> diagnostics.merge(key, value, Integer::sum))));
            assertEquals(0, diagnostics.getOrDefault("LOGIN_VISIBLE", 0));
        });
        withPage("<html><body><div>登录已失效，请重新登录</div></body></html>", (page, blocked) -> {
            Map<String, Integer> diagnostics = new LinkedHashMap<>();
            YuketangDirectoryView directory = new YuketangPlaywrightPage(page,
                    new YuketangDiagnostics((key, value) -> diagnostics.merge(key, value, Integer::sum)))
                    .directoryView("光学", 100.0);
            assertEquals(YuketangPageState.LOGIN_REQUIRED, directory.state());
            assertEquals(1, diagnostics.getOrDefault("LOGIN_VISIBLE", 0));
        });
        withPage("<html><body><div data-deployment>示例大学</div>"
                        + "<div role='tab'>我听的课</div></body></html>",
                (page, blocked) -> {
                    Map<String, Integer> diagnostics = new LinkedHashMap<>();
                    YuketangPlaywrightPage view = new YuketangPlaywrightPage(page,
                            new YuketangDiagnostics((key, value) -> diagnostics.merge(key, value, Integer::sum)));
                    assertEquals(YuketangPageState.INVALID, view.directoryView("光学", 100.0).state());
                    assertEquals(1, diagnostics.getOrDefault("SHELL_VISIBLE", 0));
                    assertEquals(0, diagnostics.getOrDefault("LIST_VISIBLE", 0));
                });
        withPage("<html><body><div data-account-label>a</div><div data-account-label>b</div>"
                        + "<div data-deployment>示例大学</div></body></html>",
                (page, blocked) -> {
                    YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop());
                    assertEquals(YuketangPageState.INVALID, view.directoryView("光学", 100.0).state());
                });
        withPage(directoryPage("<div class='empty-state'>暂无课程</div>"), (page, blocked) -> {
            Map<String, Integer> diagnostics = new LinkedHashMap<>();
            YuketangPlaywrightPage view = new YuketangPlaywrightPage(page,
                    new YuketangDiagnostics((key, value) -> diagnostics.merge(key, value, Integer::sum)));
            YuketangDirectoryView directory = view.directoryView("光学");
            assertEquals(YuketangPageState.READY, directory.state());
            assertTrue(directory.cards().isEmpty());
            assertEquals(1, diagnostics.getOrDefault("SHELL_VISIBLE", 0));
            assertEquals(1, diagnostics.getOrDefault("EMPTY_VISIBLE", 0));
            assertEquals(0, diagnostics.getOrDefault("LIST_VISIBLE", 0));
            assertThrows(InputFailure.class, () -> YuketangLiveParser.match(directory,
                    ConnectorTestSupport.selection(profile, Optional.of("光电 1 班"), Optional.of("sample"))));
        });
        withPage("<html><body><div>没有页签</div></body></html>", (page, blocked) ->
                assertFalse(PlaywrightPageSupport.openDirectoryTab(page)));
        withPage("<html><body><div>我听的课</div></body></html>", (page, blocked) ->
                assertFalse(PlaywrightPageSupport.openDirectoryTab(page)));
    }

    @Test
    void classroomPanelScrollIsScopedAndPageWideDecoyEndMarkerIsIgnored() throws Exception {
        StringBuilder html = new StringBuilder("<!doctype html><html><head><style>"
                + "#panel{height:70px;overflow-y:auto;} .log-item{height:18px;}</style></head><body>");
        html.append("<div data-account-label>sample</div><div data-deployment>示例大学</div>");
        html.append("<div id='decoy'>没有更多了</div>");
        html.append("<div data-classroom-panel id='panel'>");
        for (int index = 1; index <= 20; index++) {
            html.append(logRow(index));
        }
        String extraRows = logRows(18, 31) + "<div class='end'>没有更多了</div>";
        html.append("</div><script>const panel=document.getElementById('panel');let appended=false;"
                + "panel.addEventListener('scroll',()=>{if(appended)return;appended=true;"
                + "panel.insertAdjacentHTML('beforeend', `" + extraRows + "`);});</script>");
        html.append("<img src='https://offline.invalid/panel.png'></body></html>");

        withPage(html.toString(), (page, blocked) -> {
            Map<String, Integer> diagnostics = new LinkedHashMap<>();
            YuketangPlaywrightPage view = new YuketangPlaywrightPage(page,
                    new YuketangDiagnostics((key, value) -> diagnostics.merge(key, value, Integer::sum)));
            Locator panel = view.classroomPanel();
            PlaywrightYuketangLogStream stream = new PlaywrightYuketangLogStream(page, panel,
                    ConnectorTestSupport.header(), new YuketangDiagnostics(
                    (key, value) -> diagnostics.merge(key, value, Integer::sum)));
            YuketangLogBatchView first = stream.next();
            assertEquals(YuketangPageState.READY, first.state());
            assertEquals(20, first.rows().size());
            assertFalse(first.endMarkerSeen());
            YuketangLogBatchView second = stream.next();
            assertEquals(YuketangPageState.READY, second.state());
            assertEquals(11, second.rows().size());
            assertTrue(second.endMarkerSeen());
            assertEquals(31, diagnostics.getOrDefault("ROW_COUNT", 0));
            assertTrue(blocked.get() >= 1);
        });
    }

    @Test
    void lateRecordsAfterScrollAreRecoveredWithoutShorteningTheRead() throws Exception {
        StringBuilder html = new StringBuilder("<!doctype html><html><head><style>"
                + "#panel{height:70px;overflow-y:auto;} .log-item{height:18px;}</style></head><body>");
        html.append("<div data-account-label>sample</div><div data-deployment>示例大学</div>");
        html.append("<div data-classroom-panel id='panel'>");
        for (int index = 1; index <= 20; index++) {
            html.append(logRow(index));
        }
        String extraRows = logRows(21, 31) + "<div class='end'>没有更多了</div>";
        html.append("</div><script>const panel=document.getElementById('panel');let scheduled=false;"
                + "panel.addEventListener('scroll',()=>{if(scheduled)return;scheduled=true;"
                + "setTimeout(()=>panel.insertAdjacentHTML('beforeend', `" + extraRows + "`),1200);});"
                + "</script></body></html>");
        withPage(html.toString(), (page, blocked) -> {
            YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop());
            PlaywrightYuketangLogStream stream = new PlaywrightYuketangLogStream(page,
                    view.classroomPanel(), ConnectorTestSupport.header(), YuketangDiagnostics.noop());
            YuketangLogBatchView first = stream.next();
            assertEquals(YuketangPageState.READY, first.state());
            assertEquals(20, first.rows().size());
            YuketangLogBatchView second = stream.next();
            assertEquals(YuketangPageState.READY, second.state());
            assertEquals(11, second.rows().size());
            assertTrue(second.endMarkerSeen());
        });
    }

    @Test
    void classroomFilterUsesExplicitlyAssociatedPanelAndHeadingRowsUseContextKeys() throws Exception {
        String html = "<!doctype html><html><body>"
                + "<div data-account-label>sample</div><div data-deployment>示例大学</div>"
                + "<div role='radiogroup' aria-label='日志筛选'>"
                + "<label><input type='radio' name='filter'>试卷</label>"
                + "<label><input type='radio' name='filter' checked>课堂</label>"
                + "<label><input type='radio' name='filter'>线上学习</label></div>"
                + "<section role='tabpanel' aria-label='试卷' id='paper'>"
                + "<h2>试卷记录</h2><div>没有更多了</div></section>"
                + "<section role='tabpanel' aria-label='课堂' id='classroom'>"
                + "<div>12-30 周二 09:00</div><h2>课堂上午</h2><div>已签到</div>"
                + "<div>09:30</div><h2>课堂上午</h2><div>未签到</div></section>"
                + "</body></html>";
        withPage(html, (page, blocked) -> {
            YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop());
            Locator panel = view.classroomPanel();
            assertEquals("classroom", panel.getAttribute("id"));
            PlaywrightYuketangLogStream stream = new PlaywrightYuketangLogStream(page, panel,
                    ConnectorTestSupport.header(), YuketangDiagnostics.noop());
            YuketangLogBatchView batch = stream.next();
            assertEquals(YuketangPageState.READY, batch.state());
            assertEquals(2, batch.rows().size());
            assertEquals("课堂上午", batch.rows().get(0).title());
            assertEquals("课堂上午", batch.rows().get(1).title());
            assertNotEquals(batch.rows().get(0).lessonKey(), batch.rows().get(1).lessonKey());
            assertFalse(batch.endMarkerSeen());
        });
        String mixed = html.replace("09:30</div><h2>", "</div><h2 data-id='stable'>");
        withPage(mixed, (page, blocked) -> {
            try (var stream = new PlaywrightYuketangLogStream(page, page.locator("#classroom"),
                    ConnectorTestSupport.header(), YuketangDiagnostics.noop())) {
                var rows = stream.next().rows();
                assertEquals(2, rows.size());
                assertTrue(rows.getFirst().lessonKey().startsWith("logctx-"));
                assertEquals("stable", rows.getLast().lessonKey());
            }
        });
        withPage(mixed.replace(" data-id='stable'", ""), (page, blocked) -> {
            try (var stream = new PlaywrightYuketangLogStream(page, page.locator("#classroom"),
                    ConnectorTestSupport.header(), YuketangDiagnostics.noop())) {
                assertThrows(InputFailure.class, stream::next);
            }
        });
        String wrongFilter = html.replace("<label><input type='radio' name='filter'>试卷</label>",
                        "<label><input type='radio' name='filter' checked>试卷</label>")
                .replace("<label><input type='radio' name='filter' checked>课堂</label>",
                        "<label><input type='radio' name='filter'>课堂</label>");
        withPage(wrongFilter, (page, blocked) -> {
            YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop());
            assertThrows(InputFailure.class, view::classroomPanel);
            assertTrue(PlaywrightPageSupport.selectClassroomFilter(page, 1_000.0,
                    YuketangDiagnostics.noop()));
            assertTrue(PlaywrightPageSupport.classroomFilterSelected(page));
            assertEquals("classroom", view.classroomPanel().getAttribute("id"));
        });
        String wrongPanel = html.replace("aria-label='课堂'", "aria-label='其他面板'");
        withPage(wrongPanel, (page, blocked) -> assertThrows(InputFailure.class,
                new YuketangPlaywrightPage(page, YuketangDiagnostics.noop())::classroomPanel));
        String singleWrongPanel = "<!doctype html><html><body>"
                + "<div role='radiogroup'>"
                + "<label><input type='radio' name='filter'>试卷</label>"
                + "<label><input type='radio' name='filter' checked>课堂</label></div>"
                + "<section role='tabpanel' aria-label='试卷'>试卷记录</section>"
                + "</body></html>";
        withPage(singleWrongPanel, (page, blocked) -> assertThrows(InputFailure.class,
                new YuketangPlaywrightPage(page, YuketangDiagnostics.noop())::classroomPanel));
        String incomplete = html.replace("<div>09:30</div>", "");
        withPage(incomplete, (page, blocked) -> {
            YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop());
            PlaywrightYuketangLogStream stream = new PlaywrightYuketangLogStream(page,
                    view.classroomPanel(), ConnectorTestSupport.header(), YuketangDiagnostics.noop());
            InputFailure failure = assertThrows(InputFailure.class, stream::next);
            assertEquals(InputFailure.Reason.UNAVAILABLE, failure.reason());
        });
    }

    @Test
    void aNewCourseTabCanBeAdoptedWithoutClosingTheOriginalPage() throws Exception {
        withPage("<html><body><div>课程页</div></body></html>", (page, blocked) -> {
            BrowserContext context = page.context();
            int before = context.pages().size();
            Page opened = context.newPage();
            assertSame(opened, PlaywrightPageSupport.currentCoursePage(context, page, before));
            assertSame(page, PlaywrightPageSupport.currentCoursePage(context, page, context.pages().size()));
        });
    }

    @Test
    void shortLoginTransitionIsNotReportedAsStableLoginFailure() throws Exception {
        String html = panelDirectoryPage(true, card("c1", "光学<br>基础", "光电 1 班", ""), "")
                .replace("<body>", "<body><div id='login-transition'>扫码登录</div>"
                        + "<script>setTimeout(() => document.getElementById('login-transition').remove(), 200);"
                        + "</script>");
        withPage(html, (page, blocked) -> {
            Map<String, Integer> diagnostics = new LinkedHashMap<>();
            YuketangDiagnostics sink = new YuketangDiagnostics(
                    (key, value) -> diagnostics.merge(key, value, Integer::sum));
            PlaywrightPageSupport.DirectoryTabObservation observation =
                    PlaywrightPageSupport.awaitStableDirectoryTab(page, 2_000.0, sink, () -> 0);
            assertEquals(PlaywrightPageSupport.DirectoryTabState.READY, observation.state());
            assertTrue(observation.loginSeen());
            assertEquals(1, diagnostics.getOrDefault("LOGIN_VISIBLE", 0));
            assertEquals(1, diagnostics.getOrDefault("LOGIN_TRANSIENT", 0));
            assertEquals(0, diagnostics.getOrDefault("LOGIN_PERSISTENT", 0));
            YuketangDirectoryView directory = new YuketangPlaywrightPage(page, sink)
                    .directoryView("光学", 1_000.0);
            assertEquals(YuketangPageState.READY, directory.state());
            assertEquals(1, directory.cards().size());
        });
    }

    @Test
    void persistentLoginConflictAndBlockedDataUseDistinctFixedEnums() throws Exception {
        withPage("<html><body><div>扫码登录</div></body></html>", (page, blocked) -> {
            Map<String, Integer> diagnostics = new LinkedHashMap<>();
            YuketangDiagnostics sink = new YuketangDiagnostics(
                    (key, value) -> diagnostics.merge(key, value, Integer::sum));
            PlaywrightPageSupport.DirectoryTabObservation observation =
                    PlaywrightPageSupport.awaitStableDirectoryTab(page, 150.0, sink, () -> 0);
            assertEquals(PlaywrightPageSupport.DirectoryTabState.LOGIN, observation.state());
            assertEquals(1, diagnostics.getOrDefault("LOGIN_PERSISTENT", 0));
            assertEquals(1, diagnostics.getOrDefault("LOGIN_VISIBLE", 0));
        });
        String conflict = panelDirectoryPage(true, card("c1", "光学<br>基础", "光电<br>1 班", ""), "")
                .replace("<body>", "<body><div>扫码登录</div>");
        withPage(conflict, (page, blocked) -> {
            Map<String, Integer> diagnostics = new LinkedHashMap<>();
            PlaywrightPageSupport.DirectoryTabObservation observation =
                    PlaywrightPageSupport.awaitStableDirectoryTab(page, 150.0,
                            new YuketangDiagnostics(
                                    (key, value) -> diagnostics.merge(key, value, Integer::sum)),
                            () -> 0);
            assertEquals(PlaywrightPageSupport.DirectoryTabState.CONFLICT, observation.state());
            assertEquals(1, diagnostics.getOrDefault("LOGIN_CONFLICT", 0));
        });
        withPage("<html><body><div>扫码登录</div></body></html>", (page, blocked) -> {
            Map<String, Integer> diagnostics = new LinkedHashMap<>();
            PlaywrightPageSupport.DirectoryTabObservation observation =
                    PlaywrightPageSupport.awaitStableDirectoryTab(page, 150.0,
                            new YuketangDiagnostics(
                                    (key, value) -> diagnostics.merge(key, value, Integer::sum)),
                            () -> 1);
            assertEquals(PlaywrightPageSupport.DirectoryTabState.DATA_BLOCKED, observation.state());
            assertEquals(1, diagnostics.getOrDefault("LOGIN_DATA_BLOCKED", 0));
        });
        withPage("<html><body><div>登录已失效，请重新登录</div></body></html>", (page, blocked) -> {
            Map<String, Integer> diagnostics = new LinkedHashMap<>();
            PlaywrightPageSupport.DirectoryTabObservation observation =
                    PlaywrightPageSupport.awaitStableDirectoryTab(page, 150.0,
                            new YuketangDiagnostics(
                                    (key, value) -> diagnostics.merge(key, value, Integer::sum)),
                            () -> 1);
            assertEquals(PlaywrightPageSupport.DirectoryTabState.LOGIN, observation.state());
            assertEquals(1, diagnostics.getOrDefault("LOGIN_PERSISTENT", 0));
            assertEquals(0, diagnostics.getOrDefault("LOGIN_DATA_BLOCKED", 0));
        });
    }

    @Test
    void missingEndAmbiguousPanelAndEmptyPanelAreHandledExplicitly() throws Exception {
        withPage("<div data-classroom-panel id='panel'>"
                        + logRow(1) + logRow(2) + logRow(3) + "</div>",
                (page, blocked) -> {
                    YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop());
                    Locator panel = view.classroomPanel();
                    PlaywrightYuketangLogStream stream = new PlaywrightYuketangLogStream(page, panel,
                            ConnectorTestSupport.header(), YuketangDiagnostics.noop());
                    assertEquals(3, stream.next().rows().size());
                    assertEquals(YuketangPageState.PENDING, stream.next().state());
                    assertEquals(YuketangPageState.UNAVAILABLE, stream.next().state());
                });
        withPage("<div data-classroom-panel id='one'></div><div data-classroom-panel id='two'></div>",
                (page, blocked) -> {
                    YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop());
                    InputFailure failure = assertThrows(InputFailure.class, view::classroomPanel);
                    assertEquals(InputFailure.Reason.UNAVAILABLE, failure.reason());
                });
        withPage("<div data-classroom-panel id='hidden-panel' class='hidden'>"
                        + "<div data-lesson-id='decoy'>错误面板</div><div>没有更多了</div></div>"
                        + "<style>.hidden{display:none}</style>"
                        + "<div data-classroom-panel id='real'>"
                        + logRow(1) + "<div>没有更多了</div></div>",
                (page, blocked) -> {
                    YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop());
                    Locator panel = view.classroomPanel();
                    assertEquals("real", panel.getAttribute("id"));
                });
        withPage("<div data-classroom-panel id='empty'><div>没有更多了</div></div>",
                (page, blocked) -> {
                    YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop());
                    PlaywrightYuketangLogStream stream = new PlaywrightYuketangLogStream(page,
                            view.classroomPanel(), ConnectorTestSupport.header(), YuketangDiagnostics.noop());
                    YuketangLogBatchView empty = stream.next();
                    assertEquals(YuketangPageState.READY, empty.state());
                    assertTrue(empty.rows().isEmpty());
                    assertTrue(empty.endMarkerSeen());
                });
        withPage("<div data-classroom-panel id='error'><div>加载失败，请重试</div>"
                        + "<div>没有更多了</div></div>",
                (page, blocked) -> {
                    YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop());
                    PlaywrightYuketangLogStream stream = new PlaywrightYuketangLogStream(page,
                            view.classroomPanel(), ConnectorTestSupport.header(), YuketangDiagnostics.noop());
                    assertEquals(YuketangPageState.PENDING, stream.next().state());
                    assertEquals(YuketangPageState.UNAVAILABLE, stream.next().state());
                });
    }

    @Test
    void taskAvailabilityUsesOnlyExplicitVisibleMarkers() throws Exception {
        withPage("<div>未发布</div>", (page, blocked) -> assertEquals(
                YuketangTaskAvailability.UNPUBLISHED,
                new YuketangPlaywrightPage(page, YuketangDiagnostics.noop()).taskAvailability()));
        withPage("<div>暂无试卷</div>", (page, blocked) -> assertEquals(
                YuketangTaskAvailability.EMPTY_CONFIRMED,
                new YuketangPlaywrightPage(page, YuketangDiagnostics.noop()).taskAvailability()));
        withPage("<div data-task-id='task-1'>独立任务</div>", (page, blocked) -> assertEquals(
                YuketangTaskAvailability.PRESENT,
                new YuketangPlaywrightPage(page, YuketangDiagnostics.noop()).taskAvailability()));
        withPage("<div>普通页面</div>", (page, blocked) -> assertEquals(
                YuketangTaskAvailability.UNKNOWN,
                new YuketangPlaywrightPage(page, YuketangDiagnostics.noop()).taskAvailability()));
    }

    @Test
    void logPageHeadingUsesExactVisibleLevelOneLines() throws Exception {
        withPage("<html><body><h1>光学 基础<br>光电 1 班</h1></body></html>", (page, blocked) ->
                assertEquals(List.of("光学 基础", "光电 1 班"),
                        new YuketangPlaywrightPage(page, YuketangDiagnostics.noop()).logHeadingLines()));
        withPage("<html><body><h1>光学 基础</h1><h1>光电 1 班</h1></body></html>", (page, blocked) ->
                assertTrue(new YuketangPlaywrightPage(page, YuketangDiagnostics.noop())
                        .logHeadingLines().isEmpty()));
    }

    @Test
    void activeCardExtractionNeverClicksTheLessonEntry() throws Exception {
        String html = panelDirectoryPage(false,
                card("c1", "光学<br>基础", "光电<br>1 班", "正在上课，进入课堂"), "");
        withPage(html, (page, blocked) -> {
            assertTrue(PlaywrightPageSupport.openDirectoryTab(page));
            assertEquals(1, ((Number) page.evaluate("window.clicks")).intValue());
            YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop());
            List<YuketangPlaywrightPage.CardHandle> cards = view.cardHandles("光学");
            assertEquals(1, cards.size());
            assertTrue(cards.getFirst().view().openNotice().contains("正在上课"));
            assertEquals(0, ((Number) page.evaluate("window.cardClicks || 0")).intValue());
        });
    }

    @Test
    void endedNoticeIsIgnoredAndMissingStableNoticeKeyIsNotPromoted() throws Exception {
        withPage(panelDirectoryPage(false,
                card("ended", "光学<br>基础", "光电<br>1 班", "已结束"), ""),
                (page, blocked) -> {
                    assertTrue(PlaywrightPageSupport.openDirectoryTab(page));
                    YuketangPlaywrightPage view = new YuketangPlaywrightPage(page,
                            YuketangDiagnostics.noop());
                    List<YuketangPlaywrightPage.CardHandle> cards = view.cardHandles("光学");
                    assertEquals(1, cards.size());
                    assertTrue(cards.getFirst().view().openNotice().isEmpty());
                });
        withPage(panelDirectoryPage(false,
                card("missing-key", "光学<br>基础", "光电<br>1 班", "正在上课"), ""),
                (page, blocked) -> {
                    assertTrue(PlaywrightPageSupport.openDirectoryTab(page));
                    YuketangPlaywrightPage view = new YuketangPlaywrightPage(page,
                            YuketangDiagnostics.noop());
                    List<YuketangPlaywrightPage.CardHandle> cards = view.cardHandles("光学");
                    assertEquals(1, cards.size());
                    assertEquals("", cards.getFirst().view().noticeKey());
                    assertTrue(cards.getFirst().view().openNotice().contains("正在上课"));
                    assertEquals(0, ((Number) page.evaluate("window.cardClicks || 0")).intValue());
                });
        withPage(panelDirectoryPage(false,
                card("attendance", "光学<br>基础", "光电<br>1 班", "已签到"), ""),
                (page, blocked) -> {
                    assertTrue(PlaywrightPageSupport.openDirectoryTab(page));
                    List<YuketangPlaywrightPage.CardHandle> cards = new YuketangPlaywrightPage(page,
                            YuketangDiagnostics.noop()).cardHandles("光学");
                    assertEquals(1, cards.size());
                    assertTrue(cards.getFirst().view().openNotice().isEmpty());
                });
    }

    @Test
    void noticeNegationReplayPreviewAndTitleWordsDoNotCreateSignals() throws Exception {
        assertTrue(YuketangLiveParser.activeOpenNotice("正在上课"));
        assertTrue(YuketangLiveParser.activeOpenNotice("正在直播"));
        assertFalse(YuketangLiveParser.activeOpenNotice("直播运营基础"));
        assertFalse(YuketangLiveParser.activeOpenNotice("上课提醒"));
        for (String notice : List.of("直播已取消", "直播回放", "未开始上课", "直播预告",
                "已结束", "已签到")) {
            assertFalse(YuketangLiveParser.activeOpenNotice(notice));
            withPage(panelDirectoryPage(false,
                    card("denied", "光学<br>基础", "光电<br>1 班", notice), ""),
                    (page, blocked) -> {
                        assertTrue(PlaywrightPageSupport.openDirectoryTab(page));
                        List<YuketangPlaywrightPage.CardHandle> cards = new YuketangPlaywrightPage(page,
                                YuketangDiagnostics.noop()).cardHandles("光学");
                        assertEquals(1, cards.size());
                        assertTrue(cards.getFirst().view().openNotice().isEmpty());
                        assertEquals(0, ((Number) page.evaluate("window.cardClicks || 0")).intValue());
                    });
        }
        withPage(panelDirectoryPage(false,
                card("live-title", "直播运营基础", "光电<br>1 班", ""), ""),
                (page, blocked) -> {
                    assertTrue(PlaywrightPageSupport.openDirectoryTab(page));
                    List<YuketangPlaywrightPage.CardHandle> cards = new YuketangPlaywrightPage(page,
                            YuketangDiagnostics.noop()).cardHandles("光学");
                    assertEquals(1, cards.size());
                    assertTrue(cards.getFirst().view().openNotice().isEmpty());
                    assertEquals(0, ((Number) page.evaluate("window.cardClicks || 0")).intValue());
                });
        withPage(panelDirectoryPage(false, headingCard("上课提醒", "光电 1 班"), ""),
                (page, blocked) -> {
                    assertTrue(PlaywrightPageSupport.openDirectoryTab(page));
                    List<YuketangPlaywrightPage.CardHandle> cards = new YuketangPlaywrightPage(page,
                            YuketangDiagnostics.noop()).cardHandles("光学");
                    assertEquals(1, cards.size());
                    assertTrue(cards.getFirst().view().openNotice().isEmpty());
                    assertEquals(0, ((Number) page.evaluate("window.cardClicks || 0")).intValue());
                });
    }

    @Test
    void cardNoticeKeysRequireLessonOrNoticeIdNotCourseId() throws Exception {
        String legacyDataId = panelDirectoryPage(false,
                card("legacy", "光学<br>基础", "光电<br>1 班", "正在上课")
                        .replace("data-course-id='legacy'",
                                "data-course-id='legacy' data-id='course-only'"), "");
        withPage(legacyDataId, (page, blocked) -> {
            assertTrue(PlaywrightPageSupport.openDirectoryTab(page));
            List<YuketangPlaywrightPage.CardHandle> cards = new YuketangPlaywrightPage(page,
                    YuketangDiagnostics.noop()).cardHandles("光学");
            assertEquals(1, cards.size());
            assertEquals("", cards.getFirst().view().noticeKey());
            assertTrue(cards.getFirst().view().openNotice().contains("正在上课"));
        });
        String headingDataId = panelDirectoryPage(false,
                "<div class='course-unit' data-id='course-only'><h3>光学<br>基础</h3>"
                        + "<div>光电 1 班</div><div>正在上课</div></div>", "");
        withPage(headingDataId, (page, blocked) -> {
            assertTrue(PlaywrightPageSupport.openDirectoryTab(page));
            List<YuketangPlaywrightPage.CardHandle> cards = new YuketangPlaywrightPage(page,
                    YuketangDiagnostics.noop()).cardHandles("光学");
            assertEquals(1, cards.size());
            assertEquals("", cards.getFirst().view().noticeKey());
            assertTrue(cards.getFirst().view().openNotice().contains("正在上课"));
        });
        String legacyLessonId = panelDirectoryPage(false,
                card("legacy", "光学<br>基础", "光电<br>1 班", "正在上课")
                        .replace("data-course-id='legacy'",
                                "data-course-id='legacy' data-lesson-id='lesson-1'"), "");
        withPage(legacyLessonId, (page, blocked) -> {
            assertTrue(PlaywrightPageSupport.openDirectoryTab(page));
            List<YuketangPlaywrightPage.CardHandle> cards = new YuketangPlaywrightPage(page,
                    YuketangDiagnostics.noop()).cardHandles("光学");
            assertEquals("lesson-1", cards.getFirst().view().noticeKey());
        });
        String headingNoticeId = panelDirectoryPage(false,
                "<div class='course-unit' data-notice-id='notice-1'><h3>光学<br>基础</h3>"
                        + "<div>光电 1 班</div><div>正在上课</div></div>", "");
        withPage(headingNoticeId, (page, blocked) -> {
            assertTrue(PlaywrightPageSupport.openDirectoryTab(page));
            List<YuketangPlaywrightPage.CardHandle> cards = new YuketangPlaywrightPage(page,
                    YuketangDiagnostics.noop()).cardHandles("光学");
            assertEquals("notice-1", cards.getFirst().view().noticeKey());
        });
    }

    @Test
    void directorySmokeDefaultEntryRunsOnlyTheSyntheticSelfCheck() {
        assertEquals(0, DirectorySmoke.run(new String[0]));
        assertEquals(2, DirectorySmoke.run(new String[] {"--unexpected"}));
    }

    @Test
    void directorySmokeWhitelistAcceptsOnlyContractKeys() {
        for (String key : List.of("PROFILE", "LAUNCH", "HOME", "DIRECTORY", "IDENTITY", "CANDIDATE",
                "DETAIL", "RECORDS", "CLOSE", "BLOCK_DOCUMENT", "BLOCK_METHOD", "BLOCK_POST",
                "BLOCK_RESOURCE", "BLOCK_SCRIPT", "BLOCK_STYLE", "BLOCK_DATA", "BLOCK_DATA_SAME_SITE",
                "BLOCK_DATA_OTHER_SOURCE", "BLOCK_DATA_GET", "BLOCK_DATA_POST", "BLOCK_DATA_OTHER_METHOD",
                "BLOCK_OTHER", "BLOCK_SOCKET", "LOAD_FAILED", "LOGIN_VISIBLE", "LOGIN_TRANSIENT",
                "IDENTITY_REQUEST_SEEN", "IDENTITY_REQUEST_BLOCKED", "IDENTITY_REQUEST_LOAD_FAILED",
                "IDENTITY_REQUEST_RESPONSE_OK", "COURSE_REQUEST_SEEN", "COURSE_REQUEST_BLOCKED",
                "COURSE_REQUEST_LOAD_FAILED", "COURSE_REQUEST_RESPONSE_OK", "OTHER_REQUEST_SEEN",
                "OTHER_REQUEST_BLOCKED", "OTHER_REQUEST_LOAD_FAILED", "OTHER_REQUEST_RESPONSE_OK",
                "LOGIN_PERSISTENT", "LOGIN_CONFLICT", "LOGIN_DATA_BLOCKED", "SHELL_VISIBLE", "LIST_VISIBLE",
                "EMPTY_VISIBLE", "MATCH_COUNT", "ROW_COUNT", "TIMEOUT")) {
            assertTrue(DirectorySmoke.isDiagnosticKey(key));
        }
        assertFalse(DirectorySmoke.isDiagnosticKey("UNKNOWN"));
        assertFalse(DirectorySmoke.isDiagnosticKey("url"));
        assertFalse(DirectorySmoke.isDiagnosticKey(null));
    }

    @Test
    void directorySmokeSummarizesLoginAndBlockedDataWithFixedEnums() {
        Map<String, Integer> transientLogin = new LinkedHashMap<>();
        transientLogin.put("LOGIN_VISIBLE", 1);
        transientLogin.put("LOGIN_TRANSIENT", 1);
        assertEquals("TRANSIENT", DirectorySmoke.loginOutcome(transientLogin));
        Map<String, Integer> persistent = Map.of("LOGIN_VISIBLE", 1, "LOGIN_PERSISTENT", 1);
        assertEquals("PERSISTENT", DirectorySmoke.loginOutcome(persistent));
        assertEquals("CONFLICT", DirectorySmoke.loginOutcome(Map.of("LOGIN_CONFLICT", 1)));
        assertEquals("DATA_BLOCKED", DirectorySmoke.loginOutcome(Map.of("LOGIN_DATA_BLOCKED", 1)));
        assertEquals("UNRESOLVED", DirectorySmoke.loginOutcome(Map.of("LOGIN_VISIBLE", 1)));
        assertEquals("NONE", DirectorySmoke.loginOutcome(Map.of()));
        assertEquals("SAME_SITE", DirectorySmoke.blockedDataSource(Map.of("BLOCK_DATA_SAME_SITE", 1)));
        assertEquals("OTHER_SOURCE", DirectorySmoke.blockedDataSource(Map.of("BLOCK_DATA_OTHER_SOURCE", 1)));
        assertEquals("BOTH", DirectorySmoke.blockedDataSource(Map.of(
                "BLOCK_DATA_SAME_SITE", 1, "BLOCK_DATA_OTHER_SOURCE", 1)));
        assertEquals("NONE", DirectorySmoke.blockedDataSource(Map.of()));
        assertEquals("GET", DirectorySmoke.blockedDataMethods(Map.of("BLOCK_DATA_GET", 1)));
        assertEquals("POST", DirectorySmoke.blockedDataMethods(Map.of("BLOCK_DATA_POST", 1)));
        assertEquals("OTHER", DirectorySmoke.blockedDataMethods(Map.of("BLOCK_DATA_OTHER_METHOD", 1)));
        assertEquals("MIXED", DirectorySmoke.blockedDataMethods(Map.of(
                "BLOCK_DATA_GET", 1, "BLOCK_DATA_POST", 1)));
        assertEquals("NONE", DirectorySmoke.blockedDataMethods(Map.of()));
        assertEquals("NOT_SEEN", DirectorySmoke.endpointOutcome(Map.of(), "IDENTITY_REQUEST"));
        assertEquals("BLOCKED", DirectorySmoke.endpointOutcome(Map.of(
                "IDENTITY_REQUEST_SEEN", 1, "IDENTITY_REQUEST_BLOCKED", 1), "IDENTITY_REQUEST"));
        assertEquals("LOAD_FAILED", DirectorySmoke.endpointOutcome(Map.of(
                "COURSE_REQUEST_SEEN", 1, "COURSE_REQUEST_LOAD_FAILED", 1), "COURSE_REQUEST"));
        assertEquals("RESPONSE_OK", DirectorySmoke.endpointOutcome(Map.of(
                "OTHER_REQUEST_SEEN", 1, "OTHER_REQUEST_RESPONSE_OK", 1), "OTHER_REQUEST"));
        assertEquals("PENDING", DirectorySmoke.endpointOutcome(Map.of(
                "OTHER_REQUEST_SEEN", 1), "OTHER_REQUEST"));
    }

    @Test
    void delayedLoginAndDirectoryTimeoutProduceDistinctVisibilityEvidence() throws Exception {
        String delayedLogin = "<!doctype html><html><body><script>"
                + "setTimeout(() => { document.body.innerHTML = '<div>扫码登录</div>'; }, 200);"
                + "</script></body></html>";
        withPage(delayedLogin, (page, blocked) -> {
            Map<String, Integer> diagnostics = new LinkedHashMap<>();
            YuketangDiagnostics sink = new YuketangDiagnostics(
                    (key, value) -> diagnostics.merge(key, value, Integer::sum));
            assertTrue(PlaywrightPageSupport.awaitDirectoryOrLogin(page, 2_000.0, sink));
            YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, sink);
            assertEquals(YuketangPageState.LOGIN_REQUIRED, view.directoryView("光学").state());
            assertEquals(1, diagnostics.getOrDefault("LOGIN_VISIBLE", 0));
            assertEquals(0, diagnostics.getOrDefault("TIMEOUT", 0));
        });
        withPage("<!doctype html><html><body></body></html>", (page, blocked) -> {
            Map<String, Integer> diagnostics = new LinkedHashMap<>();
            YuketangDiagnostics sink = new YuketangDiagnostics(
                    (key, value) -> diagnostics.merge(key, value, Integer::sum));
            assertFalse(PlaywrightPageSupport.awaitDirectoryOrLogin(page, 50.0, sink));
            assertEquals(1, diagnostics.getOrDefault("TIMEOUT", 0));
        });
    }

    @Test
    void requestGuardClassifiesBlockedResourcesAndMethods() throws Exception {
        Map<String, Integer> diagnostics = new LinkedHashMap<>();
        YuketangDiagnostics sink = new YuketangDiagnostics(
                (key, value) -> diagnostics.merge(key, value, Integer::sum));
        BrowserContext context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                .setProxy("http://127.0.0.1:9"));
        try {
            new YuketangRequestGuard(sink).install(context);
            Page page = context.newPage();
            page.setContent("<!doctype html><html><head>"
                    + "<link rel='stylesheet' href='https://evil.invalid/blocked.css'>"
                    + "</head><body>"
                    + "<script src='https://evil.invalid/blocked.js'></script>"
                    + "<img src='https://evil.invalid/blocked.png'>"
                    + "<script>"
                    + "setTimeout(() => { fetch('https://evil.invalid/data.json', {mode: 'no-cors'})"
                    + ".catch(() => {}); }, 0);"
                    + "setTimeout(() => { fetch('https://www.yuketang.cn/api/write',"
                    + " {method: 'POST', body: 'x', mode: 'no-cors'}).catch(() => {}); }, 0);"
                    + "</script></body></html>");
            page.waitForTimeout(700.0);
            assertTrue(diagnostics.getOrDefault("BLOCK_SCRIPT", 0) >= 1);
            assertTrue(diagnostics.getOrDefault("BLOCK_STYLE", 0) >= 1);
            assertTrue(diagnostics.getOrDefault("BLOCK_DATA", 0) >= 1);
            assertTrue(diagnostics.getOrDefault("BLOCK_OTHER", 0) >= 1);
            assertTrue(diagnostics.getOrDefault("BLOCK_RESOURCE", 0) >= 4);
            assertEquals(diagnostics.getOrDefault("BLOCK_RESOURCE", 0),
                    diagnostics.getOrDefault("BLOCK_SCRIPT", 0)
                            + diagnostics.getOrDefault("BLOCK_STYLE", 0)
                            + diagnostics.getOrDefault("BLOCK_DATA", 0)
                            + diagnostics.getOrDefault("BLOCK_OTHER", 0));
            assertEquals(1, diagnostics.getOrDefault("BLOCK_DATA_SAME_SITE", 0));
            assertEquals(1, diagnostics.getOrDefault("BLOCK_DATA_OTHER_SOURCE", 0));
            assertEquals(1, diagnostics.getOrDefault("BLOCK_DATA_GET", 0));
            assertEquals(1, diagnostics.getOrDefault("BLOCK_DATA_POST", 0));
            assertEquals(0, diagnostics.getOrDefault("BLOCK_DATA_OTHER_METHOD", 0));
            assertEquals(1, diagnostics.getOrDefault("BLOCK_METHOD", 0));
            assertEquals(1, diagnostics.getOrDefault("BLOCK_POST", 0));
            assertEquals(0, diagnostics.getOrDefault("LOAD_FAILED", 0));
        } finally {
            context.close();
        }
    }

    @Test
    void referenceIdentityAndCourseGetsPassFormalPolicyAndCountByEndpoint() throws Exception {
        assertTrue(YuketangNavigationPolicy.allowedRequest(IDENTITY_ENDPOINT, "GET", false));
        assertTrue(YuketangNavigationPolicy.allowedRequest(STUDENT_COURSE_ENDPOINT, "GET", false));
        assertTrue(YuketangNavigationPolicy.allowedRequest(TEACHER_COURSE_ENDPOINT, "GET", false));
        assertFalse(YuketangNavigationPolicy.allowedRequest(IDENTITY_ENDPOINT, "POST", false));
        assertFalse(YuketangNavigationPolicy.allowedRequest(
                "https://www.yuketang.cn/api/v3/user/basic-info/lesson", "GET", false));
        assertFalse(YuketangNavigationPolicy.allowedRequest(
                "https://www.yuketang.cn/v2/api/web/courses/list/lesson?identity=2", "GET", false));

        Sink sink = newSink();
        BrowserContext context = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            new YuketangRequestGuard(sink.diagnostics()).install(context);
            context.route("**/*", route -> {
                String url = route.request().url();
                if (url.startsWith(IDENTITY_ENDPOINT)
                        || url.startsWith("https://www.yuketang.cn/v2/api/web/courses/list?")) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("application/json").setBody("{}"));
                } else {
                    route.fallback();
                }
            });
            Page page = context.newPage();
            page.setContent(referenceFetchPage());
            page.waitForFunction("window.done === true");
            page.waitForTimeout(300.0);
            Map<String, Integer> totals = sink.totals();
            assertEquals(1, totals.getOrDefault("IDENTITY_REQUEST_SEEN", 0));
            assertEquals(1, totals.getOrDefault("IDENTITY_REQUEST_RESPONSE_OK", 0));
            assertEquals(1, totals.getOrDefault("COURSE_REQUEST_SEEN", 0));
            assertEquals(1, totals.getOrDefault("COURSE_REQUEST_RESPONSE_OK", 0));
            assertTrue(totals.getOrDefault("OTHER_REQUEST_SEEN", 0) >= 1);
            assertTrue(totals.getOrDefault("OTHER_REQUEST_RESPONSE_OK", 0) >= 1);
            assertEquals(0, totals.getOrDefault("IDENTITY_REQUEST_BLOCKED", 0));
            assertEquals(0, totals.getOrDefault("COURSE_REQUEST_BLOCKED", 0));
            assertEquals(0, totals.getOrDefault("OTHER_REQUEST_BLOCKED", 0));
            assertEquals(0, totals.getOrDefault("IDENTITY_REQUEST_LOAD_FAILED", 0));
            assertEquals(0, totals.getOrDefault("COURSE_REQUEST_LOAD_FAILED", 0));
            assertEquals(0, totals.getOrDefault("BLOCK_METHOD", 0));
            assertEquals(0, totals.getOrDefault("BLOCK_RESOURCE", 0));
            assertEquals(0, totals.getOrDefault("LOAD_FAILED", 0));
            assertEquals("RESPONSE_OK", DirectorySmoke.endpointOutcome(totals, "IDENTITY_REQUEST"));
            assertEquals("RESPONSE_OK", DirectorySmoke.endpointOutcome(totals, "COURSE_REQUEST"));
        } finally {
            context.close();
        }
    }

    @Test
    void blockedMethodPathAndResourceTypeAreAttributedPerEndpoint() throws Exception {
        Sink methodSink = newSink();
        BrowserContext methodContext = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            new YuketangRequestGuard(methodSink.diagnostics()).install(methodContext);
            Page page = methodContext.newPage();
            page.setContent(scriptPage("Promise.allSettled(["
                    + "fetch('" + IDENTITY_ENDPOINT
                    + "', {method: 'POST', body: 'x', mode: 'no-cors'}),"
                    + "fetch('" + STUDENT_COURSE_ENDPOINT
                    + "', {method: 'POST', body: 'x', mode: 'no-cors'})"
                    + "]).then(() => { window.done = true; });"));
            page.waitForFunction("window.done === true");
            page.waitForTimeout(300.0);
            Map<String, Integer> totals = methodSink.totals();
            assertEquals(1, totals.getOrDefault("IDENTITY_REQUEST_SEEN", 0));
            assertEquals(1, totals.getOrDefault("COURSE_REQUEST_SEEN", 0));
            assertEquals(1, totals.getOrDefault("IDENTITY_REQUEST_BLOCKED", 0));
            assertEquals(1, totals.getOrDefault("COURSE_REQUEST_BLOCKED", 0));
            assertEquals(2, totals.getOrDefault("BLOCK_METHOD", 0));
            assertEquals(2, totals.getOrDefault("BLOCK_POST", 0));
            assertEquals(0, totals.getOrDefault("BLOCK_RESOURCE", 0));
            assertEquals(0, totals.getOrDefault("LOAD_FAILED", 0));
            assertEquals("BLOCKED", DirectorySmoke.endpointOutcome(totals, "IDENTITY_REQUEST"));
            assertEquals("BLOCKED", DirectorySmoke.endpointOutcome(totals, "COURSE_REQUEST"));
        } finally {
            methodContext.close();
        }

        Sink pathSink = newSink();
        BrowserContext pathContext = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            new YuketangRequestGuard(pathSink.diagnostics()).install(pathContext);
            Page page = pathContext.newPage();
            page.setContent(scriptPage("Promise.allSettled(["
                    + "fetch('" + IDENTITY_ENDPOINT + "/lesson', {mode: 'no-cors'}),"
                    + "fetch('https://www.yuketang.cn/v2/api/web/courses/list/lesson?identity=2',"
                    + " {mode: 'no-cors'})"
                    + "]).then(() => { window.done = true; });"));
            page.waitForFunction("window.done === true");
            page.waitForTimeout(300.0);
            Map<String, Integer> totals = pathSink.totals();
            assertEquals(0, totals.getOrDefault("IDENTITY_REQUEST_SEEN", 0));
            assertEquals(0, totals.getOrDefault("COURSE_REQUEST_SEEN", 0));
            assertEquals(0, totals.getOrDefault("IDENTITY_REQUEST_BLOCKED", 0));
            assertEquals(0, totals.getOrDefault("COURSE_REQUEST_BLOCKED", 0));
            assertEquals(2, totals.getOrDefault("OTHER_REQUEST_SEEN", 0));
            assertEquals(2, totals.getOrDefault("OTHER_REQUEST_BLOCKED", 0));
            assertEquals(2, totals.getOrDefault("BLOCK_RESOURCE", 0));
            assertEquals(2, totals.getOrDefault("BLOCK_DATA", 0));
            assertEquals(2, totals.getOrDefault("BLOCK_DATA_SAME_SITE", 0));
            assertEquals(2, totals.getOrDefault("BLOCK_DATA_GET", 0));
            assertEquals(0, totals.getOrDefault("BLOCK_METHOD", 0));
            assertEquals(0, totals.getOrDefault("LOAD_FAILED", 0));
            assertEquals("NOT_SEEN", DirectorySmoke.endpointOutcome(totals, "IDENTITY_REQUEST"));
            assertEquals("NOT_SEEN", DirectorySmoke.endpointOutcome(totals, "COURSE_REQUEST"));
        } finally {
            pathContext.close();
        }

        Sink typeSink = newSink();
        BrowserContext typeContext = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            new YuketangRequestGuard(typeSink.diagnostics()).install(typeContext);
            Page page = typeContext.newPage();
            page.setContent("<!doctype html><html><body>"
                    + "<img src='" + IDENTITY_ENDPOINT + "'>"
                    + "<img src='" + STUDENT_COURSE_ENDPOINT + "'>"
                    + "</body></html>");
            page.waitForTimeout(400.0);
            Map<String, Integer> totals = typeSink.totals();
            assertTrue(totals.getOrDefault("IDENTITY_REQUEST_SEEN", 0) >= 1);
            assertTrue(totals.getOrDefault("COURSE_REQUEST_SEEN", 0) >= 1);
            assertTrue(totals.getOrDefault("IDENTITY_REQUEST_BLOCKED", 0) >= 1);
            assertTrue(totals.getOrDefault("COURSE_REQUEST_BLOCKED", 0) >= 1);
            assertTrue(totals.getOrDefault("BLOCK_RESOURCE", 0) >= 2);
            assertTrue(totals.getOrDefault("BLOCK_OTHER", 0) >= 2);
            assertEquals(0, totals.getOrDefault("BLOCK_METHOD", 0));
            assertEquals(0, totals.getOrDefault("BLOCK_DATA", 0));
            assertEquals(0, totals.getOrDefault("LOAD_FAILED", 0));
            assertEquals("BLOCKED", DirectorySmoke.endpointOutcome(totals, "IDENTITY_REQUEST"));
            assertEquals("BLOCKED", DirectorySmoke.endpointOutcome(totals, "COURSE_REQUEST"));
        } finally {
            typeContext.close();
        }
    }

    @Test
    void explicitStudentDirectoryGetsCountLoadFailedWithoutBeingBlocked() throws Exception {
        String index = YuketangNavigationPolicy.STUDENT_WEB_INDEX;
        Sink sink = newSink();
        BrowserContext context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                .setProxy("http://127.0.0.1:9"));
        try {
            new YuketangRequestGuard(sink.diagnostics()).install(context);
            context.route("**/*", route -> {
                if (route.request().url().equals(index)) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("text/html; charset=utf-8")
                            .setBody("<!doctype html><html><body><script>"
                                    + "const a = new XMLHttpRequest();"
                                    + "a.open('GET','" + YuketangNavigationPolicy.USER_INFO + "');"
                                    + "a.onloadend = () => { window.a = true; }; a.send();"
                                    + "const b = new XMLHttpRequest();"
                                    + "b.open('GET','" + YuketangNavigationPolicy.STUDENT_COURSE_LIST + "');"
                                    + "b.onloadend = () => { window.b = true; }; b.send();"
                                    + "const timer = setInterval(() => {"
                                    + "if (window.a && window.b) { clearInterval(timer); window.done = true; }"
                                    + "}, 10);</script></body></html>"));
                } else {
                    route.fallback();
                }
            });
            Page page = context.newPage();
            page.navigate(index);
            page.waitForFunction("window.done === true");
            page.waitForTimeout(300.0);
            Map<String, Integer> totals = sink.totals();
            assertEquals(1, totals.getOrDefault("COURSE_REQUEST_SEEN", 0));
            assertEquals(1, totals.getOrDefault("OTHER_REQUEST_LOAD_FAILED", 0));
            assertEquals(1, totals.getOrDefault("COURSE_REQUEST_LOAD_FAILED", 0));
            assertTrue(totals.getOrDefault("LOAD_FAILED", 0) >= 2);
            assertEquals(0, totals.getOrDefault("OTHER_REQUEST_BLOCKED", 0));
            assertEquals(0, totals.getOrDefault("COURSE_REQUEST_BLOCKED", 0));
            assertEquals(0, totals.getOrDefault("OTHER_REQUEST_RESPONSE_OK", 0));
            assertEquals(0, totals.getOrDefault("COURSE_REQUEST_RESPONSE_OK", 0));
            assertEquals(0, totals.getOrDefault("BLOCK_METHOD", 0));
            assertEquals(0, totals.getOrDefault("BLOCK_RESOURCE", 0));
            assertEquals("LOAD_FAILED", DirectorySmoke.endpointOutcome(totals, "COURSE_REQUEST"));
        } finally {
            context.close();
        }
    }

    @Test
    void httpFailureAndDelayedDomKeepEndpointCountersAndStableDirectoryDistinct() throws Exception {
        Sink failureSink = newSink();
        BrowserContext failureContext = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            new YuketangRequestGuard(failureSink.diagnostics()).install(failureContext);
            failureContext.route("**/*", route -> {
                String url = route.request().url();
                if (url.startsWith(IDENTITY_ENDPOINT)
                        || url.startsWith("https://www.yuketang.cn/v2/api/web/courses/list?")) {
                    route.fulfill(new Route.FulfillOptions().setStatus(500)
                            .setContentType("application/json").setBody("{}"));
                } else {
                    route.fallback();
                }
            });
            Page page = failureContext.newPage();
            page.setContent(scriptPage("Promise.allSettled(["
                    + "fetch('" + IDENTITY_ENDPOINT + "', {mode: 'no-cors'}),"
                    + "fetch('" + STUDENT_COURSE_ENDPOINT + "', {mode: 'no-cors'})"
                    + "]).then(() => { window.done = true; });"));
            page.waitForFunction("window.done === true");
            page.waitForTimeout(300.0);
            Map<String, Integer> totals = failureSink.totals();
            assertEquals(1, totals.getOrDefault("IDENTITY_REQUEST_SEEN", 0));
            assertEquals(1, totals.getOrDefault("COURSE_REQUEST_SEEN", 0));
            assertEquals(1, totals.getOrDefault("IDENTITY_REQUEST_LOAD_FAILED", 0));
            assertEquals(1, totals.getOrDefault("COURSE_REQUEST_LOAD_FAILED", 0));
            assertTrue(totals.getOrDefault("LOAD_FAILED", 0) >= 2);
            assertEquals(0, totals.getOrDefault("IDENTITY_REQUEST_RESPONSE_OK", 0));
            assertEquals(0, totals.getOrDefault("COURSE_REQUEST_RESPONSE_OK", 0));
            assertEquals(0, totals.getOrDefault("IDENTITY_REQUEST_BLOCKED", 0));
            assertEquals(0, totals.getOrDefault("COURSE_REQUEST_BLOCKED", 0));
            assertEquals(0, totals.getOrDefault("BLOCK_METHOD", 0));
            assertEquals(0, totals.getOrDefault("BLOCK_RESOURCE", 0));
            assertEquals("LOAD_FAILED", DirectorySmoke.endpointOutcome(totals, "IDENTITY_REQUEST"));
            assertEquals("LOAD_FAILED", DirectorySmoke.endpointOutcome(totals, "COURSE_REQUEST"));
        } finally {
            failureContext.close();
        }

        Sink delayedSink = newSink();
        BrowserContext delayedContext = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            new YuketangRequestGuard(delayedSink.diagnostics()).install(delayedContext);
            delayedContext.route("**/*", route -> {
                String url = route.request().url();
                if (url.startsWith(IDENTITY_ENDPOINT)
                        || url.startsWith("https://www.yuketang.cn/v2/api/web/courses/list?")) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("application/json").setBody("{}"));
                } else {
                    route.fallback();
                }
            });
            String late = "<div data-account-label>sample</div>"
                    + "<div data-deployment>示例大学</div>"
                    + "<div role='tab' aria-selected='true'>我听的课</div>"
                    + "<section role='tabpanel' aria-label='我听的课'>"
                    + card("late", "光学<br>基础", "光电<br>1 班", "")
                    + "</section>";
            Page page = delayedContext.newPage();
            page.setContent("<!doctype html><html><head><meta charset='utf-8'></head><body>"
                    + "<template id='late'>" + late + "</template>"
                    + "<script>"
                    + "Promise.allSettled(["
                    + "fetch('" + IDENTITY_ENDPOINT + "', {mode: 'no-cors'}),"
                    + "fetch('" + STUDENT_COURSE_ENDPOINT + "', {mode: 'no-cors'})"
                    + "]).then(() => setTimeout(() => {"
                    + "document.body.innerHTML = document.getElementById('late').innerHTML;"
                    + "window.domReady = true;"
                    + "}, 300));"
                    + "</script></body></html>");
            PlaywrightPageSupport.DirectoryTabObservation observation =
                    PlaywrightPageSupport.awaitStableDirectoryTab(page, 2_000.0,
                            delayedSink.diagnostics(), () -> 0);
            assertEquals(PlaywrightPageSupport.DirectoryTabState.READY, observation.state());
            YuketangDirectoryView directory = new YuketangPlaywrightPage(page,
                    delayedSink.diagnostics()).directoryView("光学", 1_000.0);
            assertEquals(YuketangPageState.READY, directory.state());
            assertEquals(1, directory.cards().size());
            assertEquals("光学 基础",
                    YuketangLiveParser.visibleText(directory.cards().getFirst().title(), 256));
            page.waitForTimeout(200.0);
            Map<String, Integer> totals = delayedSink.totals();
            assertEquals(1, totals.getOrDefault("IDENTITY_REQUEST_SEEN", 0));
            assertEquals(1, totals.getOrDefault("IDENTITY_REQUEST_RESPONSE_OK", 0));
            assertEquals(1, totals.getOrDefault("COURSE_REQUEST_SEEN", 0));
            assertEquals(1, totals.getOrDefault("COURSE_REQUEST_RESPONSE_OK", 0));
            assertEquals(1, totals.getOrDefault("LIST_VISIBLE", 0));
            assertEquals(0, totals.getOrDefault("LOGIN_VISIBLE", 0));
            assertEquals(0, totals.getOrDefault("LOGIN_PERSISTENT", 0));
            assertEquals(0, totals.getOrDefault("LOAD_FAILED", 0));
            assertEquals(0, totals.getOrDefault("IDENTITY_REQUEST_BLOCKED", 0));
            assertEquals(0, totals.getOrDefault("COURSE_REQUEST_BLOCKED", 0));
        } finally {
            delayedContext.close();
        }
    }

    @Test
    void stableLoginWithoutReferenceRequestsKeepsEndpointCountersNotSeen() throws Exception {
        Sink sink = newSink();
        BrowserContext context = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            new YuketangRequestGuard(sink.diagnostics()).install(context);
            Page page = context.newPage();
            page.setContent("<!doctype html><html><body><div>扫码登录</div></body></html>");
            PlaywrightPageSupport.DirectoryTabObservation observation =
                    PlaywrightPageSupport.awaitStableDirectoryTab(page, 150.0,
                            sink.diagnostics(), () -> 0);
            assertEquals(PlaywrightPageSupport.DirectoryTabState.LOGIN, observation.state());
            Map<String, Integer> totals = sink.totals();
            assertEquals(1, totals.getOrDefault("LOGIN_VISIBLE", 0));
            assertEquals(1, totals.getOrDefault("LOGIN_PERSISTENT", 0));
            assertEquals(0, totals.getOrDefault("IDENTITY_REQUEST_SEEN", 0));
            assertEquals(0, totals.getOrDefault("COURSE_REQUEST_SEEN", 0));
            assertEquals(0, totals.getOrDefault("OTHER_REQUEST_SEEN", 0));
            assertEquals("NOT_SEEN", DirectorySmoke.endpointOutcome(totals, "IDENTITY_REQUEST"));
            assertEquals("NOT_SEEN", DirectorySmoke.endpointOutcome(totals, "COURSE_REQUEST"));
        } finally {
            context.close();
        }
    }

    @Test
    void officialResponsesUseFixedPathsAndSingleElementUserInfo() throws Exception {
        String userMeta = "{\"success\":true,\"data\":{\"user_profile\":{\"user_id\":11,"
                + "\"name\":\"甲\",\"school\":\"校\"}}}";
        String userInfo = "{\"errcode\":0,\"data\":[{\"user_id\":11,\"name\":\"甲\"}]}";
        String courses = "{\"errcode\":0,\"data\":{\"list\":["
                + "{\"classroom_id\":22,\"name\":\"班\",\"course\":{\"name\":\"课\"}},"
                + "{\"classroom_id\":23,\"name\":\"二班\",\"course\":{\"name\":\"课\"}}]}}";
        YuketangOfficialDirectory.Snapshot snapshot =
                YuketangOfficialDirectory.merge(userMeta, userInfo, courses);
        assertEquals("11", snapshot.userId());
        assertEquals("甲", snapshot.name());
        assertEquals("校", snapshot.school());
        assertEquals(2, snapshot.courses().size());
        assertEquals("22", snapshot.courses().getFirst().classroomId());
        assertEquals("23", snapshot.courses().get(1).classroomId());
        assertEquals("22", YuketangOfficialDirectory.officialTarget(snapshot, "课", "班")
                .classroomId());
        assertEquals("23", YuketangOfficialDirectory.officialTarget(snapshot, "课", "二班")
                .classroomId());

        assertThrows(InputFailure.class, () -> YuketangOfficialDirectory.merge(
                userMeta, userInfo.replace("\"user_id\":11", "\"user_id\":12"), courses));
        assertThrows(InputFailure.class, () -> YuketangOfficialDirectory.merge(
                userMeta, userInfo.replace("\"name\":\"甲\"", "\"name\":\"乙\""), courses));
        assertThrows(InputFailure.class, () -> YuketangOfficialDirectory.merge(
                userMeta, userInfo.replace("[{\"user_id\":11,\"name\":\"甲\"}]",
                        "[{\"user_id\":11,\"name\":\"甲\"},{\"user_id\":11,\"name\":\"甲\"}]"),
                courses));
        assertThrows(InputFailure.class, () -> YuketangOfficialDirectory.merge(
                userMeta, userInfo.replace("[{\"user_id\":11,\"name\":\"甲\"}]", "[]"), courses));
        assertThrows(InputFailure.class, () -> YuketangOfficialDirectory.merge(
                userMeta.replace("user_profile", "profile"), userInfo, courses));
        assertThrows(InputFailure.class, () -> YuketangOfficialDirectory.merge(
                userMeta.replace("\"school\":\"校\"", "\"school\":\"\""), userInfo, courses));
        assertThrows(InputFailure.class, () -> YuketangOfficialDirectory.merge(
                userMeta, userInfo, courses.replace("\"name\":\"班\"", "\"name\":\"\"")));

        String duplicateTarget = courses.replace(
                "{\"classroom_id\":23,\"name\":\"二班\",\"course\":{\"name\":\"课\"}}",
                "{\"classroom_id\":23,\"name\":\"班\",\"course\":{\"name\":\"课\"}}");
        YuketangOfficialDirectory.Snapshot duplicate =
                YuketangOfficialDirectory.merge(userMeta, userInfo, duplicateTarget);
        assertThrows(InputFailure.class, () -> YuketangOfficialDirectory.officialTarget(
                duplicate, "课", "班"));
        assertThrows(InputFailure.class, () -> YuketangOfficialDirectory.officialTarget(
                snapshot, "另一课", "班"));
    }

    @Test
    void matchUsesOfficialTargetUniquenessAndIgnoresNonTargetDisplayDifferences() throws Exception {
        String account = ConnectorTestSupport.ACCOUNT;
        String deployment = ConnectorTestSupport.DEPLOYMENT;
        String course = ConnectorTestSupport.COURSE;
        String group = ConnectorTestSupport.GROUP;
        YuketangOfficialDirectory.Course target =
                new YuketangOfficialDirectory.Course("22", course, group);
        CourseConnector.Selection selection = ConnectorTestSupport.selection(profile,
                Optional.of(group), Optional.of(account));
        YuketangDirectoryView view = new YuketangDirectoryView(YuketangPageState.READY,
                account, deployment,
                List.of(ConnectorTestSupport.card(course, group, "", 1, "")),
                List.of(target));
        CourseConnector.Match match = YuketangLiveParser.match(view, selection);
        assertEquals(course, match.course());
        assertEquals(group, match.group());

        YuketangDirectoryView extra = new YuketangDirectoryView(YuketangPageState.READY,
                account, deployment,
                List.of(ConnectorTestSupport.card(course, group, "", 1, ""),
                        ConnectorTestSupport.card("", "", "", 1, "")),
                List.of(target));
        assertEquals(course, YuketangLiveParser.match(extra, selection).course());

        YuketangDirectoryView duplicateOfficial = new YuketangDirectoryView(YuketangPageState.READY,
                account, deployment,
                List.of(ConnectorTestSupport.card(course, group, "", 1, "")),
                List.of(target, new YuketangOfficialDirectory.Course("23", course, group)));
        assertThrows(InputFailure.class, () -> YuketangLiveParser.match(duplicateOfficial, selection));

        YuketangDirectoryView duplicateDom = new YuketangDirectoryView(YuketangPageState.READY,
                account, deployment,
                List.of(ConnectorTestSupport.card(course, group, "", 1, ""),
                        ConnectorTestSupport.card(course, group, "", 1, "")),
                List.of(target));
        assertThrows(InputFailure.class, () -> YuketangLiveParser.match(duplicateDom, selection));
    }

    @Test
    void studentPageExplicitAllowlistAndLogGateStayNarrow() throws Exception {
        String index = YuketangNavigationPolicy.STUDENT_WEB_INDEX;
        String staticBase = "https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/";
        Map<String, Boolean> decisions = new java.util.concurrent.ConcurrentHashMap<>();
        YuketangRequestGuard guard = new YuketangRequestGuard(YuketangDiagnostics.noop());
        BrowserContext context = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            context.route("**/*", route -> {
                var request = route.request();
                String url = request.url();
                if (url.equals(index)) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("text/html; charset=utf-8")
                            .setBody("<!doctype html><html><head><link rel='icon' href='data:,'></head>"
                                    + "<body></body></html>"));
                    return;
                }
                decisions.put(url, guard.explicitAllowed(request));
                route.fulfill(new Route.FulfillOptions().setStatus(200)
                        .setContentType(url.endsWith(".css") ? "text/css" : "application/javascript")
                        .setBody(""));
            });
            Page page = context.newPage();
            page.navigate(index);
            page.evaluate("() => {"
                    + "const a = new XMLHttpRequest();"
                    + "a.open('GET','" + YuketangNavigationPolicy.USER_INFO + "');a.send();"
                    + "const b = new XMLHttpRequest();"
                    + "b.open('GET','https://www.yuketang.cn/api/course/list');b.send();"
                    + "const c = new XMLHttpRequest();"
                    + "c.open('GET','" + YuketangNavigationPolicy.BINDING_PROBE + "');c.send();"
                    + "const d = document.createElement('script');"
                    + "d.src='" + staticBase + "js/923.b8caa175.js';"
                    + "document.head.appendChild(d);"
                    + "const e = document.createElement('link');"
                    + "e.rel='stylesheet';e.href='" + staticBase + "css/pc.a6f15c93.css';"
                    + "document.head.appendChild(e);"
                    + "}");
            page.waitForTimeout(300.0);
            assertEquals(Boolean.TRUE, decisions.get(YuketangNavigationPolicy.USER_INFO));
            assertEquals(Boolean.FALSE, decisions.get("https://www.yuketang.cn/api/course/list"));
            assertEquals(Boolean.FALSE, decisions.get(YuketangNavigationPolicy.BINDING_PROBE));
            assertEquals(Boolean.FALSE, decisions.get(staticBase + "js/923.b8caa175.js"));
            assertEquals(Boolean.TRUE, decisions.get(staticBase + "css/pc.a6f15c93.css"));

            assertTrue(guard.prepareForClassroom(new YuketangOfficialDirectory.Course(
                    "123", "课", "班", "19", "3", "")));
            page.evaluate("() => {"
                    + "const a = new XMLHttpRequest();"
                    + "a.open('GET','https://www.yuketang.cn/v2/api/web/classrooms/123?role=5');a.send();"
                    + "const b = new XMLHttpRequest();"
                    + "b.open('GET','https://www.yuketang.cn/v2/api/web/logs/learn/123"
                    + "?actype=14&page=0&offset=20&sort=-1');b.send();"
                    + "const c = new XMLHttpRequest();"
                    + "c.open('GET','https://www.yuketang.cn/v2/api/web/logs/learn/123"
                    + "?actype=100&page=0&offset=20&sort=-1');c.send();"
                    + "const d = document.createElement('script');"
                    + "d.src='" + staticBase + "js/79381.620422ee.js';"
                    + "document.head.appendChild(d);"
                    + "const e = document.createElement('link');"
                    + "e.rel='stylesheet';e.href='" + staticBase + "css/44304.e2cbc65a.css';"
                    + "document.head.appendChild(e);"
                    + "const f = document.createElement('script');"
                    + "f.src='" + staticBase + "js/923.b8caa175.js?x=1';"
                    + "document.head.appendChild(f);"
                    + "}");
            page.waitForTimeout(300.0);
            assertEquals(Boolean.TRUE, decisions.get(
                    "https://www.yuketang.cn/v2/api/web/classrooms/123?role=5"));
            assertEquals(Boolean.TRUE, decisions.get(
                    "https://www.yuketang.cn/v2/api/web/logs/learn/123"
                            + "?actype=14&page=0&offset=20&sort=-1"));
            assertEquals(Boolean.FALSE, decisions.get(
                    "https://www.yuketang.cn/v2/api/web/logs/learn/123"
                            + "?actype=100&page=0&offset=20&sort=-1"));
            assertEquals(Boolean.TRUE, decisions.get(staticBase + "js/79381.620422ee.js"));
            assertEquals(Boolean.TRUE, decisions.get(staticBase + "css/44304.e2cbc65a.css"));
            assertEquals(Boolean.FALSE, decisions.get(staticBase + "js/923.b8caa175.js?x=1"));
            page.evaluate("() => {"
                    + "const a = new XMLHttpRequest();"
                    + "a.open('GET','https://www.yuketang.cn/v2/api/web/logs/learn/123"
                    + "?actype=14&page=2&offset=20&sort=-1');a.send();"
                    + "}");
            page.waitForTimeout(200.0);
            assertEquals(Boolean.FALSE, decisions.get(
                    "https://www.yuketang.cn/v2/api/web/logs/learn/123"
                            + "?actype=14&page=2&offset=20&sort=-1"));
        } finally {
            context.close();
        }
    }

    @Test
    void paneLogPanelAndViewContainerScrollDriveNextPage() throws Exception {
        StringBuilder html = new StringBuilder("<!doctype html><html><head><style>"
                + ".viewContainer{height:70px;overflow-y:auto;} h2{height:18px;}</style></head><body>");
        html.append("<div data-account-label>sample</div><div data-deployment>示例大学</div>");
        html.append("<div role='radiogroup'>"
                + "<label><input type='radio' name='filter'>试卷</label>"
                + "<label><input type='radio' name='filter' checked>课堂</label></div>");
        html.append("<div class='viewContainer' id='container'><section id='pane-log'>");
        for (int index = 1; index <= 20; index++) {
            html.append("<div>12-30 周二 09:").append(String.format("%02d", index))
                    .append("</div><h2>课堂 ").append(index).append("</h2><div>已签到</div>");
        }
        html.append("</section></div>");
        StringBuilder extra = new StringBuilder();
        for (int index = 21; index <= 31; index++) {
            extra.append("<div>12-30 周二 09:").append(String.format("%02d", index))
                    .append("</div><h2>课堂 ").append(index).append("</h2><div>已签到</div>");
        }
        extra.append("<div>没有更多了</div>");
        html.append("<script>const container=document.getElementById('container');"
                + "let appended=false;container.addEventListener('scroll',()=>{if(appended)return;"
                + "if(container.scrollTop>0){appended=true;"
                + "document.getElementById('pane-log').insertAdjacentHTML('beforeend', `"
                + extra + "`);}});</script></body></html>");
        withPage(html.toString(), (page, blocked) -> {
            YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop());
            Locator panel = view.classroomPanel();
            assertEquals("pane-log", panel.getAttribute("id"));
            PlaywrightYuketangLogStream stream = new PlaywrightYuketangLogStream(page, panel,
                    ConnectorTestSupport.header(), YuketangDiagnostics.noop(), 100.0);
            YuketangLogBatchView first = stream.next();
            assertEquals(YuketangPageState.READY, first.state());
            assertEquals(20, first.rows().size());
            assertFalse(first.endMarkerSeen());
            YuketangLogBatchView second = stream.next();
            assertEquals(YuketangPageState.READY, second.state());
            assertEquals(11, second.rows().size());
            assertTrue(second.endMarkerSeen());
        });
    }

    @Test
    void terminalReceiptRejectsExtraRowsEvenIfThePageSaysFinished() throws Exception {
        withPage(logPanel("09:00", "09:10"), (page, blocked) -> {
            var receipts = new YuketangLogReceipts("test");
            receipts.accept(0, """
                    {"data":{"has_more":false,"activities":[{"title":"同名课堂"}]}}
                    """);
            var stream = new PlaywrightYuketangLogStream(page, page.locator("#pane-log"),
                    ConnectorTestSupport.header(), YuketangDiagnostics.noop(), 20, receipts);
            assertEquals(InputFailure.Reason.INVALID_DATA,
                    assertThrows(InputFailure.class, stream::next).reason());
        });
    }

    @Test
    void replacedPanelCannotCompleteFromAnAccumulatedCount() throws Exception {
        withPage(logPanel("09:00"), (page, blocked) -> {
            var more = new AtomicInteger(1);
            var stream = new PlaywrightYuketangLogStream(page, page.locator("#pane-log"),
                    ConnectorTestSupport.header(), YuketangDiagnostics.noop(), 20, more::get, () -> 2);
            assertFalse(stream.next().endMarkerSeen());
            page.setContent(logPanel("09:10"));
            more.set(0);
            assertFalse(stream.next().endMarkerSeen());
            assertEquals(YuketangPageState.PENDING, stream.next().state());
            assertEquals(YuketangPageState.UNAVAILABLE, stream.next().state());
        });
    }

    @Test
    void terminalPanelNeedsDistinctRowsAndCanRecoverAfterLateRender() throws Exception {
        withPage(logPanel("09:00"), (page, blocked) -> {
            var receipts = new YuketangLogReceipts("test");
            receipts.accept(0, """
                    {"data":{"has_more":true,"activities":[{"title":"同名课堂"}]}}
                    """);
            var stream = new PlaywrightYuketangLogStream(page, page.locator("#pane-log"),
                    ConnectorTestSupport.header(), YuketangDiagnostics.noop(), 20, receipts);
            var first = stream.next();
            assertFalse(first.endMarkerSeen());
            receipts.accept(1, """
                    {"data":{"has_more":false,"activities":[{"title":"同名课堂"}]}}
                    """);
            page.setContent(logPanel("09:10", "09:10"));
            var transientFrame = stream.next();
            assertFalse(transientFrame.endMarkerSeen());
            assertEquals(1, transientFrame.rows().size());
            assertNotEquals(first.rows().getFirst().lessonKey(), transientFrame.rows().getFirst().lessonKey());
            page.setContent(logPanel("09:00", "09:10"));
            var complete = stream.next();
            assertTrue(complete.endMarkerSeen());
            assertTrue(complete.rows().isEmpty());
        });
    }

    private static String logPanel(String... times) {
        var html = new StringBuilder("<!doctype html><html><body>"
                + "<div role='radiogroup'><label><input type='radio' checked>课堂</label></div>"
                + "<section id='pane-log'>");
        for (String time : times) {
            html.append("<div>12-30 周二 ").append(time).append("</div><h2>同名课堂</h2>");
        }
        return html.append("</section></body></html>").toString();
    }

    @Test
    void logStreamUsesHasMoreToEndAndTreatsMissingNextPageAsIncomplete() throws Exception {
        String html = "<!doctype html><html><body>"
                + "<div data-account-label>sample</div><div data-deployment>示例大学</div>"
                + "<div role='radiogroup'><label><input type='radio' checked>课堂</label></div>"
                + "<section id='pane-log'>"
                + "<div>12-30 周二 09:00</div><h2>课堂 1</h2><div>已签到</div>"
                + "</section></body></html>";
        withPage(html, (page, blocked) -> {
            YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop());
            Locator panel = view.classroomPanel();
            PlaywrightYuketangLogStream ended = new PlaywrightYuketangLogStream(page, panel,
                    ConnectorTestSupport.header(), YuketangDiagnostics.noop(), 20.0, () -> 0, () -> 1);
            YuketangLogBatchView batch = ended.next();
            assertEquals(YuketangPageState.READY, batch.state());
            assertEquals(1, batch.rows().size());
            assertTrue(batch.endMarkerSeen());

            PlaywrightYuketangLogStream waiting = new PlaywrightYuketangLogStream(page, panel,
                    ConnectorTestSupport.header(), YuketangDiagnostics.noop(), 20.0, () -> 0, () -> 2);
            YuketangLogBatchView partial = waiting.next();
            assertEquals(1, partial.rows().size());
            assertFalse(partial.endMarkerSeen());
            assertEquals(YuketangPageState.PENDING, waiting.next().state());
            assertEquals(YuketangPageState.UNAVAILABLE, waiting.next().state());

            PlaywrightYuketangLogStream incomplete = new PlaywrightYuketangLogStream(page, panel,
                    ConnectorTestSupport.header(), YuketangDiagnostics.noop(), 20.0, () -> 1);
            assertEquals(1, incomplete.next().rows().size());
            assertEquals(YuketangPageState.PENDING, incomplete.next().state());
            assertEquals(YuketangPageState.UNAVAILABLE, incomplete.next().state());

            PlaywrightYuketangLogStream unknown = new PlaywrightYuketangLogStream(page, panel,
                    ConnectorTestSupport.header(), YuketangDiagnostics.noop(), 20.0, () -> -1, () -> 0);
            YuketangLogBatchView unknownFirst = unknown.next();
            assertEquals(1, unknownFirst.rows().size());
            assertFalse(unknownFirst.endMarkerSeen());
            assertEquals(YuketangPageState.PENDING, unknown.next().state());
            assertEquals(YuketangPageState.UNAVAILABLE, unknown.next().state());
        });
    }

    @Test
    void exactC52ReadOnlyRequestsPassOnlyTheirExactShape() throws Exception {
        String probe = YuketangNavigationPolicy.BINDING_PROBE;
        String landing = YuketangNavigationPolicy.STUDENT_WEB;
        String web = YuketangNavigationPolicy.OFFICIAL_WEB;
        List<String> scripts = List.of(
                "https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/js/manifest.535be0da.js",
                "https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/js/vendors.22e487ed.js",
                "https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/js/pc.6007c53f.js",
                "https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/js/lang-zh_CN-js.dd90445e.js");
        assertTrue(YuketangNavigationPolicy.exactReadOnlyRequest(probe, "GET", "xhr", false, false));
        assertTrue(YuketangNavigationPolicy.exactReadOnlyRequest(landing, "GET", "document", true, false));
        for (String script : scripts) {
            assertTrue(YuketangNavigationPolicy.exactReadOnlyRequest(script, "GET", "script", false, false));
        }
        assertFalse(YuketangNavigationPolicy.allowedRequest(landing + "/index", "GET", true));

        Sink allowed = newSink();
        BrowserContext allowedContext = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            new YuketangRequestGuard(allowed.diagnostics()).install(allowedContext);
            allowedContext.route("**/*", route -> {
                String url = route.request().url();
                if (web.equals(url)) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("text/html; charset=utf-8")
                            .setBody("<!doctype html><html><head><link rel='icon' href='data:,'></head><body>"
                                    + "<script>const x = new XMLHttpRequest();"
                                    + "x.open('GET','" + probe + "');"
                                    + "x.onloadend = () => { window.done = true; }; x.send();"
                                    + "</script></body></html>"));
                } else if (probe.equals(url)) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("application/json")
                            .setHeaders(Map.of("Access-Control-Allow-Origin", "*")).setBody("{}"));
                } else if (landing.equals(url)) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("text/html; charset=utf-8")
                            .setBody("<!doctype html><html><head><link rel='icon' href='data:,'></head><body>"
                                    + "<script>history.pushState({}, '', '/v2/web/index');</script>"
                                    + "<script src='" + scripts.get(0) + "'></script>"
                                    + "<script src='" + scripts.get(1) + "'></script>"
                                    + "<script src='" + scripts.get(2) + "'></script>"
                                    + "<script src='" + scripts.get(3) + "'></script>"
                                    + "<script>"
                                    + "const a = new XMLHttpRequest();"
                                    + "a.open('GET','https://www.yuketang.cn/v2/api/web/courses/list?identity=2');"
                                    + "a.onloadend = () => { window.courseDone = true; }; a.send();"
                                    + "const b = new XMLHttpRequest();"
                                    + "b.open('GET','https://www.yuketang.cn/v2/api/web/userinfo');"
                                    + "b.onloadend = () => { window.userDone = true; }; b.send();"
                                    + "</script></body></html>"));
                } else if (scripts.contains(url)) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("application/javascript")
                            .setBody("window.loaded=(window.loaded||0)+1;"));
                } else if (url.equals("https://www.yuketang.cn/v2/api/web/courses/list?identity=2")
                        || url.equals("https://www.yuketang.cn/v2/api/web/userinfo")) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("application/json").setBody("{}"));
                } else {
                    route.fallback();
                }
            });
            Page page = allowedContext.newPage();
            page.navigate(web);
            page.waitForFunction("window.done === true");
            Response response = page.navigate(landing);
            assertTrue(response != null && response.status() == 200);
            page.waitForFunction("window.loaded === 4");
            page.waitForFunction("window.courseDone === true && window.userDone === true");
            assertEquals("https://www.yuketang.cn/v2/web/index", page.url());
            assertTrue(YuketangNavigationPolicy.allowedPageUrl(page.url()));
            page.waitForTimeout(200.0);
            Map<String, Integer> totals = allowed.totals();
            assertEquals(1, totals.getOrDefault("COURSE_REQUEST_SEEN", 0));
            assertEquals(1, totals.getOrDefault("COURSE_REQUEST_RESPONSE_OK", 0));
            assertTrue(totals.getOrDefault("OTHER_REQUEST_SEEN", 0) >= 8);
            assertTrue(totals.getOrDefault("OTHER_REQUEST_RESPONSE_OK", 0) >= 8);
            assertEquals(0, totals.getOrDefault("BLOCK_METHOD", 0));
            assertEquals(0, totals.getOrDefault("BLOCK_RESOURCE", 0));
            assertEquals(0, totals.getOrDefault("BLOCK_SCRIPT", 0));
            assertEquals(0, totals.getOrDefault("BLOCK_DATA", 0));
            assertEquals(0, totals.getOrDefault("LOAD_FAILED", 0));
            assertEquals(0, totals.getOrDefault("IDENTITY_REQUEST_SEEN", 0));
        } finally {
            allowedContext.close();
        }

        Sink denied = newSink();
        BrowserContext deniedContext = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            new YuketangRequestGuard(denied.diagnostics()).install(deniedContext);
            deniedContext.route("**/*", route -> {
                String url = route.request().url();
                if (web.equals(url)) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("text/html; charset=utf-8")
                            .setBody("<!doctype html><html><body>"
                                    + "<script src='" + scripts.get(0) + "'></script>"
                                    + "<script>"
                                    + "function xhr(url, method) { return new Promise(resolve => {"
                                    + "const x = new XMLHttpRequest(); x.open(method, url);"
                                    + "x.onloadend = () => resolve(); x.send(); }); }"
                                    + "Promise.allSettled(["
                                    + "fetch('" + probe + "', {mode: 'no-cors'}),"
                                    + "xhr('https://www.yuketang.cn/api/web/checkin/pro_bind?user_id=1', 'GET'),"
                                    + "xhr('https://www.yuketang.cn/api/web/checkin/pro_bind', 'GET'),"
                                    + "xhr('https://www.yuketang.cn/api/web/checkin/pro_bind?user_id=&x=1', 'GET'),"
                                    + "xhr('https://www.yuketang.cn/api/web/checkin/other?user_id=', 'GET'),"
                                    + "xhr('" + probe + "', 'POST')"
                                    + "]).then(() => { window.done = true; });"
                                    + "</script></body></html>"));
                } else if (landing.equals(url)) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("text/html; charset=utf-8")
                            .setBody("<!doctype html><html><body>"
                                    + "<script>history.pushState({}, '', '/v2/web/index');</script>"
                                    + "<script src='" + scripts.get(0) + "?x=1'></script>"
                                    + "<script src='https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/js/other.js'></script>"
                                    + "<script src='https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.401/js/pc.6007c53f.js'></script>"
                                    + "</body></html>"));
                } else {
                    route.fallback();
                }
            });
            Page page = deniedContext.newPage();
            page.navigate(web);
            page.waitForFunction("window.done === true");
            page.waitForTimeout(300.0);
            Map<String, Integer> webTotals = denied.totals();
            assertTrue(webTotals.getOrDefault("BLOCK_SCRIPT", 0) >= 1);
            assertTrue(webTotals.getOrDefault("BLOCK_DATA_GET", 0) >= 5);
            assertEquals(1, webTotals.getOrDefault("BLOCK_METHOD", 0));
            assertEquals(1, webTotals.getOrDefault("BLOCK_POST", 0));
            assertEquals(0, webTotals.getOrDefault("LOAD_FAILED", 0));

            page.navigate(landing);
            page.waitForTimeout(300.0);
            Map<String, Integer> totals = denied.totals();
            assertEquals(0, totals.getOrDefault("IDENTITY_REQUEST_SEEN", 0));
            assertEquals(0, totals.getOrDefault("COURSE_REQUEST_SEEN", 0));
            assertTrue(totals.getOrDefault("OTHER_REQUEST_BLOCKED", 0) >= 10);
            assertTrue(totals.getOrDefault("BLOCK_SCRIPT", 0) >= 4);
            assertEquals(0, totals.getOrDefault("LOAD_FAILED", 0));
        } finally {
            deniedContext.close();
        }

        Sink navigationDenied = newSink();
        BrowserContext navigationContext = browser.newContext(
                new Browser.NewContextOptions().setOffline(true));
        try {
            new YuketangRequestGuard(navigationDenied.diagnostics()).install(navigationContext);
            Page page = navigationContext.newPage();
            for (String url : List.of(landing + "?x=1", landing + "/", landing + "/index")) {
                try {
                    page.navigate(url);
                } catch (RuntimeException expected) {
                    // A blocked synthetic navigation must not reach the site.
                }
            }
            page.waitForTimeout(200.0);
            Map<String, Integer> totals = navigationDenied.totals();
            assertTrue(totals.getOrDefault("BLOCK_DOCUMENT", 0) >= 3);
            assertTrue(totals.getOrDefault("OTHER_REQUEST_BLOCKED", 0) >= 3);
            assertEquals(0, totals.getOrDefault("LOAD_FAILED", 0));
        } finally {
            navigationContext.close();
        }
    }

    @Test
    void exactC52InitiatingPageMustBeTopLevelWebOrStudentPage() throws Exception {
        String probe = YuketangNavigationPolicy.BINDING_PROBE;
        String landing = YuketangNavigationPolicy.STUDENT_WEB;
        String web = YuketangNavigationPolicy.OFFICIAL_WEB;
        String login = "https://www.yuketang.cn/login";
        List<String> scripts = List.of(
                "https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/js/manifest.535be0da.js",
                "https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/js/vendors.22e487ed.js",
                "https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/js/pc.6007c53f.js",
                "https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/js/lang-zh_CN-js.dd90445e.js");
        Map<String, Boolean> decisions = new java.util.concurrent.ConcurrentHashMap<>();
        BrowserContext context = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            context.route("**/*", route -> {
                String url = route.request().url();
                String frameUrl;
                try {
                    frameUrl = route.request().frame() == null || route.request().frame().url() == null
                            ? "" : route.request().frame().url();
                } catch (RuntimeException failure) {
                    frameUrl = "";
                }
                if (url.equals(landing) || url.equals(probe) || scripts.contains(url)) {
                    decisions.put(url + "@" + frameUrl,
                            YuketangRequestGuard.exactAllowed(route.request()));
                }
                if (web.equals(url)) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("text/html; charset=utf-8")
                            .setBody("<!doctype html><html><body>"
                                    + "<script src='" + scripts.get(0) + "'></script>"
                                    + "<script>const x = new XMLHttpRequest();"
                                    + "x.open('GET','" + probe + "');"
                                    + "x.onloadend = () => { window.done = true; }; x.send();"
                                    + "</script></body></html>"));
                } else if (login.equals(url)) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("text/html; charset=utf-8")
                            .setBody("<!doctype html><html><body>"
                                    + "<script>const x = new XMLHttpRequest();"
                                    + "x.open('GET','" + probe + "');"
                                    + "x.onloadend = () => { window.done = true; }; x.send();"
                                    + "</script></body></html>"));
                } else if (landing.equals(url)) {
                    if (web.equals(frameUrl)) {
                        route.fulfill(new Route.FulfillOptions().setStatus(200)
                                .setContentType("text/html; charset=utf-8")
                                .setBody("<!doctype html><html><body>"
                                        + "<script>history.pushState({}, '', '/v2/web/index');</script>"
                                        + "<script src='" + scripts.get(0) + "'></script>"
                                        + "<script src='" + scripts.get(1) + "'></script>"
                                        + "<script src='" + scripts.get(2) + "'></script>"
                                        + "<script src='" + scripts.get(3) + "'></script>"
                                        + "<script>"
                                        + "const a = new XMLHttpRequest();"
                                        + "a.open('GET','https://www.yuketang.cn/v2/api/web/courses/list?identity=2');"
                                        + "a.onloadend = () => { window.courseDone = true; }; a.send();"
                                        + "const b = new XMLHttpRequest();"
                                        + "b.open('GET','https://www.yuketang.cn/v2/api/web/userinfo');"
                                        + "b.onloadend = () => { window.userDone = true; }; b.send();"
                                        + "</script></body></html>"));
                    } else {
                        route.fulfill(new Route.FulfillOptions().setStatus(200)
                                .setContentType("text/html; charset=utf-8")
                                .setBody("<!doctype html><html><body>错误发起页</body></html>"));
                    }
                } else if (probe.equals(url)) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("application/json")
                            .setHeaders(Map.of("Access-Control-Allow-Origin", "*")).setBody("{}"));
                } else if (scripts.contains(url)) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("application/javascript")
                            .setBody("window.loaded=(window.loaded||0)+1;"));
                } else if (url.startsWith("https://www.yuketang.cn/v2/api/web/")) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("application/json").setBody("{}"));
                } else {
                    route.fallback();
                }
            });
            Page loginPage = context.newPage();
            loginPage.navigate(login);
            loginPage.waitForFunction("window.done === true");
            loginPage.navigate(landing);
            loginPage.waitForTimeout(200.0);
            loginPage.close();

            Page page = context.newPage();
            page.navigate(web);
            page.waitForFunction("window.done === true && window.loaded === 1");
            page.navigate(landing);
            page.waitForFunction("window.loaded === 4");
            page.waitForFunction("window.courseDone === true && window.userDone === true");
            page.waitForTimeout(200.0);

            assertEquals(Boolean.TRUE, decisions.get(probe + "@" + web));
            assertEquals(Boolean.FALSE, decisions.get(probe + "@" + login));
            assertEquals(Boolean.FALSE, decisions.get(scripts.get(0) + "@" + web));
            assertEquals(Boolean.FALSE, decisions.get(landing + "@" + login));
            assertEquals(Boolean.TRUE, decisions.get(landing + "@" + web));
            for (String script : scripts) {
                assertEquals(Boolean.TRUE,
                        decisions.get(script + "@https://www.yuketang.cn/v2/web/index"));
            }
        } finally {
            context.close();
        }
    }

    @Test
    void exactC52SubframesCannotTriggerExactRequests() throws Exception {
        String probe = YuketangNavigationPolicy.BINDING_PROBE;
        String landing = YuketangNavigationPolicy.STUDENT_WEB;
        String web = YuketangNavigationPolicy.OFFICIAL_WEB;
        String script = "https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/js/pc.6007c53f.js";
        Sink sink = newSink();
        BrowserContext context = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            new YuketangRequestGuard(sink.diagnostics()).install(context);
            String subdocument = "<script src='" + script + "'></" + "script>"
                    + "<script>const x = new XMLHttpRequest();"
                    + "x.open('GET','" + probe + "');x.send();</" + "script>";
            String escaped = subdocument.replace("&", "&amp;").replace("\"", "&quot;")
                    .replace("<", "&lt;").replace(">", "&gt;");
            context.route("**/*", route -> {
                if (web.equals(route.request().url())) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("text/html; charset=utf-8")
                            .setBody("<!doctype html><html><body>"
                                    + "<iframe src='" + landing + "'></iframe>"
                                    + "<iframe srcdoc=\"" + escaped + "\"></iframe>"
                                    + "</body></html>"));
                } else {
                    route.fallback();
                }
            });
            Page page = context.newPage();
            page.navigate(web);
            page.waitForTimeout(700.0);
            Map<String, Integer> totals = sink.totals();
            assertTrue(totals.getOrDefault("BLOCK_DOCUMENT", 0) >= 1);
            assertTrue(totals.getOrDefault("BLOCK_SCRIPT", 0) >= 1);
            assertTrue(totals.getOrDefault("BLOCK_DATA_GET", 0) >= 1);
            assertTrue(totals.getOrDefault("OTHER_REQUEST_BLOCKED", 0) >= 3);
            assertEquals(0, totals.getOrDefault("LOAD_FAILED", 0));
        } finally {
            context.close();
        }
    }

    @Test
    void lateAccountAndDeploymentAfterTabAreWaitedForBeforeDirectoryIsAccepted() throws Exception {
        String html = "<!doctype html><html><body>"
                + "<div role='tab' id='student-tab' aria-selected='true'>我听的课</div>"
                + "<section role='tabpanel' aria-label='我听的课'>"
                + card("late", "光学<br>基础", "光电<br>1 班", "")
                + "</section>"
                + "<script>setTimeout(() => {"
                + "document.body.insertAdjacentHTML('afterbegin',"
                + " \"<div data-account-label>sample</div><div data-deployment>示例大学</div>\");"
                + "}, 200);</script></body></html>";
        withPage(html, (page, blocked) -> {
            YuketangDirectoryView directory = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop())
                    .directoryView("光学", 1_000.0);
            assertEquals(YuketangPageState.READY, directory.state());
            assertEquals("sample", YuketangLiveParser.visibleText(directory.accountLabel(), 256));
            assertEquals("示例大学", YuketangLiveParser.visibleText(directory.deployment(), 256));
            assertEquals(1, directory.cards().size());
        });
    }

    @Test
    void studentTabStableIdAcceptsVisibleLabelWithCountSuffix() throws Exception {
        String html = "<!doctype html><html><body>"
                + "<div data-account-label>sample</div>"
                + "<div data-deployment>示例大学</div>"
                + "<div role='tab' id='tab-student' aria-selected='true'>我听的课 3</div>"
                + "<section role='tabpanel' aria-label='我听的课'>"
                + card("c1", "光学<br>基础", "光电<br>1 班", "")
                + "</section></body></html>";
        withPage(html, (page, blocked) -> {
            assertTrue(PlaywrightPageSupport.directoryTabVisible(page));
            assertTrue(PlaywrightPageSupport.directoryTabSelected(page));
            YuketangDirectoryView directory = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop())
                    .directoryView("光学", 1_000.0);
            assertEquals(YuketangPageState.READY, directory.state());
            assertEquals(1, directory.cards().size());
        });
        withPage("<!doctype html><html><body>"
                        + "<div role='tab' id='tab-student' aria-selected='true'>我听的课表</div></body></html>",
                (page, blocked) -> assertFalse(PlaywrightPageSupport.directoryTabVisible(page)));
    }

    @Test
    void exactC52RedirectTargetsAreNotCountedAsSuccess() throws Exception {
        String probe = YuketangNavigationPolicy.BINDING_PROBE;
        String landing = YuketangNavigationPolicy.STUDENT_WEB;

        Sink probeSink = newSink();
        BrowserContext probeContext = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            new YuketangRequestGuard(probeSink.diagnostics()).install(probeContext);
            probeContext.route("**/*", route -> {
                if (probe.equals(route.request().url())) {
                    route.fulfill(new Route.FulfillOptions().setStatus(302)
                            .setHeaders(Map.of("Location", IDENTITY_ENDPOINT,
                                    "Access-Control-Allow-Origin", "*"))
                            .setBody(""));
                } else {
                    route.fallback();
                }
            });
            Page page = probeContext.newPage();
            page.setContent(scriptPage("const x = new XMLHttpRequest();"
                    + "x.open('GET','" + probe + "');"
                    + "x.onloadend = () => { window.done = true; }; x.send();"));
            page.waitForFunction("window.done === true");
            page.waitForTimeout(300.0);
            Map<String, Integer> totals = probeSink.totals();
            assertEquals(1, totals.getOrDefault("OTHER_REQUEST_SEEN", 0));
            assertEquals(0, totals.getOrDefault("OTHER_REQUEST_RESPONSE_OK", 0));
            assertEquals(1, totals.getOrDefault("IDENTITY_REQUEST_SEEN", 0));
            assertEquals(0, totals.getOrDefault("IDENTITY_REQUEST_BLOCKED", 0));
            assertEquals(0, totals.getOrDefault("IDENTITY_REQUEST_RESPONSE_OK", 0));
            assertEquals(0, totals.getOrDefault("BLOCK_RESOURCE", 0));
            assertEquals(0, totals.getOrDefault("LOAD_FAILED", 0));
        } finally {
            probeContext.close();
        }

        Sink landingSink = newSink();
        BrowserContext landingContext = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            new YuketangRequestGuard(landingSink.diagnostics()).install(landingContext);
            landingContext.route("**/*", route -> {
                if (landing.equals(route.request().url())) {
                    route.fulfill(new Route.FulfillOptions().setStatus(302)
                            .setHeaders(Map.of("Location", YuketangNavigationPolicy.OFFICIAL_WEB))
                            .setBody(""));
                } else {
                    route.fallback();
                }
            });
            Page page = landingContext.newPage();
            try {
                page.navigate(landing);
            } catch (RuntimeException expected) {
                // A redirected synthetic page must not be credited as an allowed success.
            }
            page.waitForTimeout(200.0);
            Map<String, Integer> totals = landingSink.totals();
            assertTrue(totals.getOrDefault("OTHER_REQUEST_SEEN", 0) >= 2);
            assertEquals(0, totals.getOrDefault("OTHER_REQUEST_RESPONSE_OK", 0));
            assertEquals(0, totals.getOrDefault("BLOCK_DOCUMENT", 0));
            assertEquals(0, totals.getOrDefault("LOAD_FAILED", 0));
        } finally {
            landingContext.close();
        }
    }

    @Test
    void endpointClassificationRequiresSameOriginExactPathAndSingleIdentity() throws Exception {
        Sink sink = newSink();
        BrowserContext context = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            new YuketangRequestGuard(sink.diagnostics()).install(context);
            context.route("**/*", route -> {
                if (route.request().url().startsWith("https://www.yuketang.cn/")) {
                    route.fulfill(new Route.FulfillOptions().setStatus(200)
                            .setContentType("application/json").setBody("{}"));
                } else {
                    route.fallback();
                }
            });
            Page page = context.newPage();
            page.setContent(scriptPage("Promise.allSettled(["
                    + "fetch('" + IDENTITY_ENDPOINT + "', {mode: 'no-cors'}),"
                    + "fetch('" + IDENTITY_ENDPOINT + "?x=1', {mode: 'no-cors'}),"
                    + "fetch('" + STUDENT_COURSE_ENDPOINT + "', {mode: 'no-cors'}),"
                    + "fetch('https://www.yuketang.cn/v2/api/web/courses/list?identity=2&identity=2',"
                    + " {mode: 'no-cors'}),"
                    + "fetch('https://www.yuketang.cn/v2/api/web/courses/list?identity=2&x=1',"
                    + " {mode: 'no-cors'}),"
                    + "fetch('https://www.yuketang.cn/v2/api/web/courses/list?identity=1',"
                    + " {mode: 'no-cors'}),"
                    + "fetch('https://evil.invalid/api/v3/user/basic-info', {mode: 'no-cors'})"
                    + "]).then(() => { window.done = true; });"));
            page.waitForFunction("window.done === true");
            page.waitForTimeout(300.0);
            Map<String, Integer> totals = sink.totals();
            assertEquals(1, totals.getOrDefault("IDENTITY_REQUEST_SEEN", 0));
            assertEquals(1, totals.getOrDefault("IDENTITY_REQUEST_RESPONSE_OK", 0));
            assertEquals(1, totals.getOrDefault("COURSE_REQUEST_SEEN", 0));
            assertEquals(1, totals.getOrDefault("COURSE_REQUEST_RESPONSE_OK", 0));
            assertEquals(5, totals.getOrDefault("OTHER_REQUEST_SEEN", 0));
            assertEquals(4, totals.getOrDefault("OTHER_REQUEST_RESPONSE_OK", 0));
            assertEquals(1, totals.getOrDefault("OTHER_REQUEST_BLOCKED", 0));
            assertEquals(0, totals.getOrDefault("IDENTITY_REQUEST_BLOCKED", 0));
            assertEquals(0, totals.getOrDefault("COURSE_REQUEST_BLOCKED", 0));
            assertEquals(0, totals.getOrDefault("LOAD_FAILED", 0));
        } finally {
            context.close();
        }
    }

    @Test
    void threeXxResponsesAreNotCountedAsEndpointSuccess() throws Exception {
        Sink sink = newSink();
        BrowserContext context = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            new YuketangRequestGuard(sink.diagnostics()).install(context);
            context.route("**/*", route -> {
                if (IDENTITY_ENDPOINT.equals(route.request().url())) {
                    route.fulfill(new Route.FulfillOptions().setStatus(302)
                            .setHeaders(Map.of("Location", "https://evil.invalid/next"))
                            .setBody(""));
                } else {
                    route.fallback();
                }
            });
            Page page = context.newPage();
            page.setContent("<!doctype html><html><body>"
                    + "<script src='" + IDENTITY_ENDPOINT + "' "
                    + "onerror='window.done = true;'></script></body></html>");
            page.waitForFunction("window.done === true");
            page.waitForTimeout(300.0);
            Map<String, Integer> totals = sink.totals();
            assertEquals(1, totals.getOrDefault("IDENTITY_REQUEST_SEEN", 0));
            assertEquals(0, totals.getOrDefault("IDENTITY_REQUEST_RESPONSE_OK", 0));
            assertEquals(0, totals.getOrDefault("IDENTITY_REQUEST_BLOCKED", 0));
            assertEquals(0, totals.getOrDefault("OTHER_REQUEST_RESPONSE_OK", 0));
        } finally {
            context.close();
        }
    }

    @Test
    void exactEntryFetchDoesNotFollowRedirectsAndSharesContextCookies() throws Exception {
        java.util.concurrent.atomic.AtomicReference<String> receivedCookie =
                new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicInteger targetRequests = new java.util.concurrent.atomic.AtomicInteger();
        com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().add("Location", "/target");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/target", exchange -> {
            byte[] body = "<!doctype html><html><body>target</body></html>"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/ok", exchange -> {
            receivedCookie.set(exchange.getRequestHeaders().getFirst("Cookie"));
            byte[] body = "<!doctype html><html><body>ok</body></html>"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            BrowserContext context = browser.newContext();
            java.util.Set<com.microsoft.playwright.Request> aborted = new java.util.HashSet<>();
            context.addCookies(List.of(new com.microsoft.playwright.options.Cookie("ctx", "1")
                    .setUrl(base + "/")));
            context.onRequest(request -> {
                if (request.url().endsWith("/target")) {
                    targetRequests.incrementAndGet();
                }
            });
            context.route("**/*", route -> {
                String url = route.request().url();
                if (url.equals(base + "/redirect") || url.equals(base + "/ok")) {
                    YuketangRequestGuard.fetchWithoutRedirects(route, route.request(), aborted);
                } else {
                    route.resume();
                }
            });
            Page page = context.newPage();
            try {
                page.navigate(base + "/redirect");
            } catch (RuntimeException expected) {
                // A redirect response is aborted by the guarded fetch.
            }
            page.waitForTimeout(200.0);
            assertFalse(page.url().endsWith("/target"));
            page.navigate(base + "/ok");
            assertEquals("ok", page.textContent("body"));
            assertEquals("ctx=1", receivedCookie.get());
            assertEquals(1, aborted.size());
            assertEquals(0, targetRequests.get());
            context.close();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void httpErrorPageIsNotAnEmptyDirectoryAndCountsAllowedLoadFailure() throws Exception {
        Map<String, Integer> diagnostics = new LinkedHashMap<>();
        YuketangDiagnostics sink = new YuketangDiagnostics(
                (key, value) -> diagnostics.merge(key, value, Integer::sum));
        BrowserContext context = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            new YuketangRequestGuard(sink).install(context);
            String html = "<!doctype html><html><head><link rel='icon' href='data:,'></head><body>"
                    + "<div data-account-label>sample</div>"
                    + "<div data-deployment>示例大学</div>"
                    + "<div role='tab' aria-selected='true'>我听的课</div>"
                    + "<section role='tabpanel' aria-label='我听的课'></section>"
                    + "</body></html>";
            context.route("https://www.yuketang.cn/web", route -> route.fulfill(
                    new Route.FulfillOptions().setStatus(500)
                            .setContentType("text/html; charset=utf-8").setBody(html)));
            Page page = context.newPage();
            Response response = page.navigate("https://www.yuketang.cn/web");
            assertEquals(500, response.status());
            YuketangDirectoryView directory = new YuketangPlaywrightPage(page, sink)
                    .directoryView("光学", 150.0);
            assertEquals(YuketangPageState.UNAVAILABLE, directory.state());
            assertEquals(1, diagnostics.getOrDefault("LOAD_FAILED", 0));
            assertEquals(1, diagnostics.getOrDefault("TIMEOUT", 0));
            assertEquals(0, diagnostics.getOrDefault("EMPTY_VISIBLE", 0));
            assertEquals(0, diagnostics.getOrDefault("LIST_VISIBLE", 0));
            assertEquals(0, diagnostics.getOrDefault("BLOCK_DOCUMENT", 0));
            assertEquals(0, diagnostics.getOrDefault("BLOCK_RESOURCE", 0));
        } finally {
            context.close();
        }
    }

    @Test
    void diagnosticCallbackFailureDoesNotChangeDirectoryEvidence() throws Exception {
        String html = directoryPage(card("c1", "光学<br>基础", "光电<br>1 班", ""));
        withPage(html, (page, blocked) -> {
            YuketangDiagnostics throwing = new YuketangDiagnostics((key, value) -> {
                throw new IllegalStateException("synthetic callback failure");
            });
            assertTrue(PlaywrightPageSupport.awaitDirectoryOrLogin(page, 2_000.0, throwing));
            YuketangDirectoryView directory = new YuketangPlaywrightPage(page, throwing)
                    .directoryView("光学");
            assertEquals(YuketangPageState.READY, directory.state());
            assertEquals(1, directory.cards().size());
            assertEquals("光学 基础",
                    YuketangLiveParser.visibleText(directory.cards().getFirst().title(), 256));
        });
    }

    @Test
    void delayedCardsAfterStudentTabClickRequireWaitingForSelectedPanel() throws Exception {
        String target = card("c1", "光学<br>基础", "光电<br>1 班", "");
        String script = "<script>setTimeout(() => {"
                + "if (document.getElementById('student-tab').getAttribute('aria-selected') === 'true') {"
                + "document.getElementById('student-panel').innerHTML = `" + target + "`;}"
                + "}, 600);</script>";
        String html = panelDirectoryPage(false, "", "").replace("</body>", script + "</body>");
        withPage(html, (page, blocked) -> {
            Map<String, Integer> diagnostics = new LinkedHashMap<>();
            YuketangDiagnostics sink = new YuketangDiagnostics(
                    (key, value) -> diagnostics.merge(key, value, Integer::sum));
            assertTrue(PlaywrightPageSupport.awaitDirectoryOrLogin(page, 2_000.0, sink));
            assertTrue(PlaywrightPageSupport.openDirectoryTab(page));
            YuketangDirectoryView directory = new YuketangPlaywrightPage(page, sink)
                    .directoryView("光学");
            assertEquals(YuketangPageState.READY, directory.state());
            assertEquals(1, directory.cards().size());
            assertEquals(1, diagnostics.getOrDefault("LIST_VISIBLE", 0));
        });
    }

    @Test
    void archivedPanelDoesNotContributeDuplicateTargetCards() throws Exception {
        String current = card("current", "光学<br>基础", "光电<br>1 班", "");
        String archived = card("archived", "光学<br>基础", "光电<br>1 班", "");
        String extra = "<section role='tabpanel' aria-label='我的归档' id='archive'>"
                + archived + "</section>";
        String html = panelDirectoryPage(true, current, extra);
        withPage(html, (page, blocked) -> {
            assertTrue(PlaywrightPageSupport.openDirectoryTab(page));
            assertEquals(0, ((Number) page.evaluate("window.clicks || 0")).intValue());
            YuketangDirectoryView directory = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop())
                    .directoryView("光学");
            assertEquals(YuketangPageState.READY, directory.state());
            assertEquals(1, directory.cards().size());
            CourseConnector.Match match = YuketangLiveParser.match(directory,
                    ConnectorTestSupport.selection(profile, Optional.of("光电 1 班"),
                            Optional.of("sample")));
            assertEquals("光学 基础", match.course());
            assertEquals("光电 1 班", match.group());
        });
    }

    @Test
    void headingCardsInsideStudentPanelAreReadAndClassIsScoped() throws Exception {
        String html = panelDirectoryPage(true,
                headingCard("光学<br>基础", "光电 1 班")
                        + headingCard("光学<br>基础", "光电 2 班"), "");
        withPage(html, (page, blocked) -> {
            Map<String, Integer> diagnostics = new LinkedHashMap<>();
            YuketangDiagnostics sink = new YuketangDiagnostics(
                    (key, value) -> diagnostics.merge(key, value, Integer::sum));
            YuketangDirectoryView directory = new YuketangPlaywrightPage(page, sink)
                    .directoryView("光学", 1_000.0);
            assertEquals(YuketangPageState.READY, directory.state());
            assertEquals(2, directory.cards().size());
            assertEquals("光学 基础",
                    YuketangLiveParser.visibleText(directory.cards().getFirst().title(), 256));
            assertEquals("光电 1 班",
                    YuketangLiveParser.visibleText(directory.cards().getFirst().classLabel(), 256));
            CourseConnector.Match match = YuketangLiveParser.match(directory,
                    ConnectorTestSupport.selection(profile, Optional.of("光电 1 班"),
                            Optional.of("sample")));
            assertEquals("光学 基础", match.course());
            assertEquals("光电 1 班", match.group());
            assertThrows(InputFailure.class, () -> YuketangLiveParser.match(directory,
                    ConnectorTestSupport.selection(profile, Optional.of("光电 3 班"),
                            Optional.of("sample"))));
            assertEquals(1, diagnostics.getOrDefault("LIST_VISIBLE", 0));
        });
    }

    @Test
    void duplicateCardsInStudentPanelAreRejectedWhileActivePanelStaysScoped() throws Exception {
        String html = panelDirectoryPage(true,
                card("first", "光学<br>基础", "光电<br>1 班", "")
                        + card("second", "光学<br>基础", "光电<br>1 班", ""), "");
        withPage(html, (page, blocked) -> {
            YuketangDirectoryView directory = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop())
                    .directoryView("光学", 1_000.0);
            assertEquals(YuketangPageState.READY, directory.state());
            assertEquals(2, directory.cards().size());
            assertThrows(InputFailure.class, () -> YuketangLiveParser.match(directory,
                    ConnectorTestSupport.selection(profile, Optional.of("光电 1 班"),
                            Optional.of("sample"))));
        });
    }

    @Test
    void mixedHeadingAndLegacyCardsCannotHideADuplicate() throws Exception {
        String html = panelDirectoryPage(true,
                headingCard("光学<br>基础", "光电 1 班")
                        + card("legacy", "光学<br>基础", "光电<br>1 班", ""), "");
        withPage(html, (page, blocked) -> {
            YuketangDirectoryView directory = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop())
                    .directoryView("光学", 1_000.0);
            assertEquals(YuketangPageState.READY, directory.state());
            assertEquals(2, directory.cards().size());
            assertThrows(InputFailure.class, () -> YuketangLiveParser.match(directory,
                    ConnectorTestSupport.selection(profile, Optional.of("光电 1 班"),
                            Optional.of("sample"))));
        });
    }

    @Test
    void ambiguousOrMissingOrganizationLabelIsRejected() throws Exception {
        String base = panelDirectoryPage(true, card("c1", "光学<br>基础", "光电<br>1 班", ""), "");
        String twoOrganizations = base.replace("<div data-deployment>示例大学</div>",
                "<div data-deployment>示例大学</div><div data-deployment>另一组织</div>");
        withPage(twoOrganizations, (page, blocked) -> {
            Map<String, Integer> diagnostics = new LinkedHashMap<>();
            YuketangDirectoryView directory = new YuketangPlaywrightPage(page,
                    new YuketangDiagnostics((key, value) -> diagnostics.merge(key, value, Integer::sum)))
                    .directoryView("光学", 100.0);
            assertEquals(YuketangPageState.INVALID, directory.state());
            assertEquals(1, diagnostics.getOrDefault("SHELL_VISIBLE", 0));
        });
        String missingOrganization = base.replace("<div data-deployment>示例大学</div>", "");
        withPage(missingOrganization, (page, blocked) -> assertEquals(YuketangPageState.INVALID,
                new YuketangPlaywrightPage(page, YuketangDiagnostics.noop())
                        .directoryView("光学", 100.0).state()));
    }

    @Test
    void emptyStudentPanelWithoutExplicitEmptyStateTimesOutInsteadOfReadyEmpty() throws Exception {
        String html = panelDirectoryPage(true, "", "");
        withPage(html, (page, blocked) -> {
            Map<String, Integer> diagnostics = new LinkedHashMap<>();
            YuketangDirectoryView directory = new YuketangPlaywrightPage(page,
                    new YuketangDiagnostics((key, value) -> diagnostics.merge(key, value, Integer::sum)))
                    .directoryView("光学", 150.0);
            assertEquals(YuketangPageState.UNAVAILABLE, directory.state());
            assertEquals(1, diagnostics.getOrDefault("TIMEOUT", 0));
            assertEquals(0, diagnostics.getOrDefault("EMPTY_VISIBLE", 0));
            assertEquals(0, diagnostics.getOrDefault("LIST_VISIBLE", 0));
        });
    }

    private void withPage(String html, PageAction action) throws Exception {
        BrowserContext context = browser.newContext();
        AtomicInteger blocked = new AtomicInteger();
        context.route("**/*", route -> {
            blocked.incrementAndGet();
            route.abort();
        });
        context.routeWebSocket("**/*", socket -> socket.close());
        Page page = context.newPage();
        try {
            page.setContent(html);
            action.run(page, blocked);
        } finally {
            context.close();
        }
    }

    private static Sink newSink() {
        Map<String, Integer> totals = new LinkedHashMap<>();
        return new Sink(new YuketangDiagnostics(
                (key, value) -> totals.merge(key, value, Integer::sum)), totals);
    }

    private static String referenceFetchPage() {
        return scriptPage("Promise.allSettled(["
                + "fetch('" + IDENTITY_ENDPOINT + "', {mode: 'no-cors'}),"
                + "fetch('" + STUDENT_COURSE_ENDPOINT + "', {mode: 'no-cors'}),"
                + "fetch('" + TEACHER_COURSE_ENDPOINT + "', {mode: 'no-cors'})"
                + "]).then(() => { window.done = true; });");
    }

    private static String scriptPage(String script) {
        return "<!doctype html><html><body><script>" + script + "</script></body></html>";
    }

    private record Sink(YuketangDiagnostics diagnostics, Map<String, Integer> totals) {
    }

    private static String directoryPage(String cards) {
        return panelDirectoryPage(true, cards, "");
    }

    private static String panelDirectoryPage(boolean selected, String cards, String extra) {
        return "<!doctype html><html><head><meta charset='utf-8'></head><body>"
                + "<div data-account-label>sample</div>"
                + "<div data-deployment>示例大学</div>"
                + "<div role='tab' id='student-tab' aria-selected='" + selected + "' "
                + "onclick=\"window.clicks=(window.clicks||0)+1;"
                + "this.setAttribute('aria-selected','true')\">我听的课</div>"
                + "<div role='tab' aria-selected='" + (!selected) + "'>我教的课</div>"
                + "<section role='tabpanel' aria-label='我听的课' id='student-panel'>"
                + cards + "</section>"
                + extra
                + "<img src='https://offline.invalid/pixel.png'></body></html>";
    }

    private static String card(String id, String title, String classLabel, String notice) {
        return "<article data-course-id='" + id + "' data-revision='1' "
                + "onclick=\"window.cardClicks=(window.cardClicks||0)+1\">"
                + "<div class='course-title'>" + title + "</div>"
                + "<div class='class-label'>" + classLabel + "</div>"
                + (notice.isBlank() ? "" : "<div class='notice'>" + notice + "</div>")
                + "</article>";
    }

    private static String headingCard(String title, String classLabel) {
        return "<div class='course-unit'><h3>" + title + "</h3><div>" + classLabel + "</div></div>";
    }

    private static String logRow(int index) {
        return "<div class='log-item' data-lesson-id='lesson-" + index
                + "' data-revision='1'>课堂 " + index + "</div>";
    }

    private static String logRows(int fromInclusive, int toInclusive) {
        StringBuilder rows = new StringBuilder();
        for (int index = fromInclusive; index <= toInclusive; index++) {
            rows.append(logRow(index));
        }
        return rows.toString();
    }

    @FunctionalInterface
    private interface PageAction {
        void run(Page page, AtomicInteger blocked) throws Exception;
    }
}
