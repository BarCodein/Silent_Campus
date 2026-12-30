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
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.teaching.ChromeTeachingReader.*;
import static org.quietcampus.teaching.TeachingInputTest.*;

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
            var input = new YuketangInput(binding, b -> collect(context, b), CLOCK);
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
}
