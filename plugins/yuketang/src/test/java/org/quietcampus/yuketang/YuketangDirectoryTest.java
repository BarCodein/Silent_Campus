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
                        "--disable-sync", "--disable-notifications")));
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
                    assertEquals(YuketangPageState.INVALID, view.directoryView("光学").state());
                    assertEquals(1, diagnostics.getOrDefault("SHELL_VISIBLE", 0));
                    assertEquals(0, diagnostics.getOrDefault("LIST_VISIBLE", 0));
                });
        withPage("<html><body><div data-account-label>a</div><div data-account-label>b</div>"
                        + "<div data-deployment>示例大学</div></body></html>",
                (page, blocked) -> {
                    YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop());
                    assertEquals(YuketangPageState.INVALID, view.directoryView("光学").state());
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
    void requestGuardClassifiesBlockedResourcesMethodsAndAllowedLoadFailures() throws Exception {
        Map<String, Integer> diagnostics = new LinkedHashMap<>();
        YuketangDiagnostics sink = new YuketangDiagnostics(
                (key, value) -> diagnostics.merge(key, value, Integer::sum));
        BrowserContext context = browser.newContext(new Browser.NewContextOptions().setOffline(true));
        try {
            new YuketangRequestGuard(sink).install(context);
            Page page = context.newPage();
            page.setContent("<!doctype html><html><head>"
                    + "<link rel='stylesheet' href='https://evil.invalid/blocked.css'>"
                    + "</head><body>"
                    + "<script src='https://www.yuketang.cn/web/offline-allowed.js'></script>"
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
            assertEquals(1, diagnostics.getOrDefault("LOAD_FAILED", 0));
        } finally {
            context.close();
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
