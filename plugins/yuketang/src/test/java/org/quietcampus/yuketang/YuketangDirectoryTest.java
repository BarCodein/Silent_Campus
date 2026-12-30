package org.quietcampus.yuketang;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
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
        String html = directoryPage(
                card("c1", "光学<br>基础", "光电<br>1 班", "")
                        + card("c2", "光学<br>基础", "光电<br>2 班", ""));
        withPage(html, (page, blocked) -> {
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

            assertTrue(PlaywrightPageSupport.openDirectoryTab(page));
            assertEquals(1, ((Number) page.evaluate("window.clicks")).intValue());
            assertTrue(diagnostics.getOrDefault("IDENTITY", 0) >= 1);
            assertTrue(diagnostics.getOrDefault("CANDIDATE", 0) >= 1);
            assertEquals(2, diagnostics.getOrDefault("MATCH_COUNT", 0));
            assertTrue(blocked.get() >= 1);
        });
    }

    @Test
    void loginMissingIdentityEmptyDirectoryAndMissingTabAreDistinct() throws Exception {
        withPage("<html><body><div>扫码登录</div><img src='https://offline.invalid/login.png'></body></html>",
                (page, blocked) -> assertTrue(PlaywrightPageSupport.loginPromptVisible(page)));
        withPage("<html><body><div data-deployment>示例大学</div>"
                        + "<div role='tab'>我听的课</div></body></html>",
                (page, blocked) -> {
                    YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop());
                    assertEquals(YuketangPageState.INVALID, view.directoryView("光学").state());
                });
        withPage("<html><body><div data-account-label>a</div><div data-account-label>b</div>"
                        + "<div data-deployment>示例大学</div></body></html>",
                (page, blocked) -> {
                    YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop());
                    assertEquals(YuketangPageState.INVALID, view.directoryView("光学").state());
                });
        withPage(directoryPage(""), (page, blocked) -> {
            YuketangPlaywrightPage view = new YuketangPlaywrightPage(page, YuketangDiagnostics.noop());
            YuketangDirectoryView directory = view.directoryView("光学");
            assertEquals(YuketangPageState.READY, directory.state());
            assertTrue(directory.cards().isEmpty());
            assertThrows(InputFailure.class, () -> YuketangLiveParser.match(directory,
                    ConnectorTestSupport.selection(profile, Optional.of("光电 1 班"), Optional.of("sample"))));
        });
        withPage("<html><body><div>没有页签</div></body></html>", (page, blocked) ->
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
    void activeCardExtractionNeverClicksTheLessonEntry() throws Exception {
        String html = directoryPage(card("c1", "光学<br>基础", "光电<br>1 班", "正在上课，进入课堂"));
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
    void directorySmokeDefaultEntryRunsOnlyTheSyntheticSelfCheck() {
        assertEquals(0, DirectorySmoke.run(new String[0]));
        assertEquals(2, DirectorySmoke.run(new String[] {"--unexpected"}));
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
        return "<!doctype html><html><head><meta charset='utf-8'></head><body>"
                + "<div data-account-label>sample</div>"
                + "<div data-deployment>示例大学</div>"
                + "<div role='tab' id='my-tab' onclick=\"window.clicks=(window.clicks||0)+1\">我听的课</div>"
                + "<section id='list'>" + cards + "</section>"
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
