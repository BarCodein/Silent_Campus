package org.quietcampus.yuketang;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.AriaRole;

import java.util.List;
import java.util.Locale;
import java.util.function.IntSupplier;

/** Small, deliberately bounded locator helpers. Only specific visible labels are read. */
final class PlaywrightPageSupport {
    private static final List<String> LOGIN_MARKERS = List.of("扫码登录", "账号登录", "登录", "请登录", "立即登录");
    private static final List<String> LOGIN_PROMPT_MARKERS = List.of("登录已失效", "请重新登录");
    private static final List<String> END_MARKERS = List.of("没有更多", "已加载全部", "已经到底", "到底了",
            "暂无更多", "加载完毕", "THE END");
    private static final List<String> EMPTY_COURSE_MARKERS = List.of("暂无课程", "暂无课程记录",
            "还没有课程", "暂无已选课程", "暂无课程数据");
    private static final List<String> LOG_PANEL_PENDING_MARKERS = List.of("正在加载", "加载中",
            "加载失败", "网络错误", "请重试");

    private PlaywrightPageSupport() {
    }

    static Locator firstVisible(Locator locator) {
        try {
            int count = Math.min(locator.count(), 200);
            for (int index = 0; index < count; index++) {
                Locator current = locator.nth(index);
                if (current.isVisible()) {
                    return current;
                }
            }
        } catch (RuntimeException ignored) {
            // The caller treats an unreadable locator as absent evidence.
        }
        return null;
    }

    static String firstVisibleText(Page page, String... selectors) {
        for (String selector : selectors) {
            try {
                Locator visible = firstVisible(page.locator(selector));
                if (visible != null) {
                    String text = visible.innerText();
                    if (text != null && !text.isBlank()) {
                        return text;
                    }
                }
            } catch (RuntimeException ignored) {
                // Try the next bounded selector.
            }
        }
        return "";
    }

    static String firstVisibleText(Locator scope, String... selectors) {
        for (String selector : selectors) {
            try {
                Locator visible = firstVisible(scope.locator(selector));
                if (visible != null) {
                    String text = visible.innerText();
                    if (text != null && !text.isBlank()) {
                        return text;
                    }
                }
            } catch (RuntimeException ignored) {
                // Try the next bounded selector.
            }
        }
        return "";
    }

    static Locator firstVisibleIn(Locator scope, String... selectors) {
        for (String selector : selectors) {
            try {
                Locator visible = firstVisible(scope.locator(selector));
                if (visible != null) {
                    return visible;
                }
            } catch (RuntimeException ignored) {
                // Try the next bounded selector.
            }
        }
        return null;
    }

    static String safeInnerText(Locator locator) {
        try {
            String text = locator.innerText();
            return text == null ? "" : text;
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    static List<String> nonBlankLines(String text) {
        if (text == null) {
            return List.of();
        }
        return text.lines().map(String::strip).filter(line -> !line.isEmpty()).toList();
    }

    static String attribute(Locator locator, String name) {
        try {
            String value = locator.getAttribute(name);
            return value == null ? "" : value.strip();
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    static long revision(Locator locator) {
        String raw = attribute(locator, "data-revision");
        if (raw.isEmpty()) {
            return 1L;
        }
        try {
            long value = Long.parseLong(raw);
            return value < 0 ? 1L : value;
        } catch (NumberFormatException ignored) {
            return 1L;
        }
    }

    static boolean loginPromptVisible(Page page) {
        return loginUrl(page) || loginMarkersVisible(page);
    }

    static boolean loginPromptTextVisible(Page page) {
        return loginMarkersVisible(page);
    }

    static boolean loginExpiredVisible(Page page) {
        for (String marker : LOGIN_PROMPT_MARKERS) {
            try {
                if (firstVisible(page.getByText(marker)) != null) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // Continue with the next bounded expired-session prompt.
            }
        }
        return false;
    }

    enum DirectoryTabState {
        READY,
        LOGIN,
        CONFLICT,
        DATA_BLOCKED,
        UNAVAILABLE
    }

    record DirectoryTabObservation(DirectoryTabState state, boolean loginSeen) {
    }

    /**
     * Waits through a transient sign-in form before treating it as a login failure. The
     * classification at timeout uses only visible prompts; URL-only login routes are not
     * persistent visible evidence.
     */
    static DirectoryTabObservation awaitStableDirectoryTab(Page page, double timeoutMillis,
                                                            YuketangDiagnostics diagnostics,
                                                            IntSupplier blockedDataDelta)
            throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
        long deadline = System.nanoTime() + (long) (Math.max(1.0, timeoutMillis) * 1_000_000.0);
        boolean loginSeen = false;
        while (true) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException();
            }
            boolean login = loginMarkersVisible(page);
            if (login && !loginSeen) {
                diagnostics.increment(YuketangDiagnostics.Count.LOGIN_VISIBLE, 1);
                loginSeen = true;
            }
            boolean tab = directoryTabVisible(page);
            if (tab && !login) {
                if (loginSeen) {
                    diagnostics.increment(YuketangDiagnostics.Count.LOGIN_TRANSIENT, 1);
                }
                return new DirectoryTabObservation(DirectoryTabState.READY, loginSeen);
            }
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                break;
            }
            page.waitForTimeout(Math.min(100.0, remaining / 1_000_000.0));
        }
        boolean login = loginMarkersVisible(page);
        boolean tab = directoryTabVisible(page);
        if (login && tab) {
            diagnostics.increment(YuketangDiagnostics.Count.LOGIN_CONFLICT, 1);
            return new DirectoryTabObservation(DirectoryTabState.CONFLICT, loginSeen);
        }
        if (login) {
            if (!loginExpiredVisible(page) && blockedDataDelta.getAsInt() > 0) {
                diagnostics.increment(YuketangDiagnostics.Count.LOGIN_DATA_BLOCKED, 1);
                return new DirectoryTabObservation(DirectoryTabState.DATA_BLOCKED, loginSeen);
            }
            diagnostics.increment(YuketangDiagnostics.Count.LOGIN_PERSISTENT, 1);
            return new DirectoryTabObservation(DirectoryTabState.LOGIN, loginSeen);
        }
        return new DirectoryTabObservation(DirectoryTabState.UNAVAILABLE, loginSeen);
    }

    /**
     * Counts only visible login evidence. A login URL without any visible prompt is not
     * emitted as LOGIN_VISIBLE, because the contract reserves it for page evidence.
     */
    static boolean loginVisible(Page page, YuketangDiagnostics diagnostics) {
        boolean markers = loginMarkersVisible(page);
        if (markers) {
            diagnostics.increment(YuketangDiagnostics.Count.LOGIN_VISIBLE, 1);
        }
        return markers || loginUrl(page);
    }

    private static boolean loginUrl(Page page) {
        String url = page.url();
        if (url != null && url.toLowerCase(Locale.ROOT).contains("login")) {
            return true;
        }
        return false;
    }

    private static boolean loginMarkersVisible(Page page) {
        for (String marker : LOGIN_MARKERS) {
            try {
                Locator locator = page.getByText(marker, new Page.GetByTextOptions().setExact(true));
                if (firstVisible(locator) != null) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // Continue with the next bounded marker.
            }
        }
        for (String marker : LOGIN_PROMPT_MARKERS) {
            try {
                if (firstVisible(page.getByText(marker)) != null) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // Continue with the next bounded expired-session prompt.
            }
        }
        return false;
    }

    static boolean openDirectoryTab(Page page) {
        try {
            if (Thread.currentThread().isInterrupted()
                    || !YuketangNavigationPolicy.allowedClick("我听的课", null)) {
                return false;
            }
            Locator target = directoryTab(page);
            if (target == null) {
                return false;
            }
            if (directoryTabSelected(page)) {
                return true;
            }
            target.click();
            return true;
        } catch (RuntimeException failure) {
            return false;
        }
    }

    static boolean directoryTabVisible(Page page) {
        return directoryTab(page) != null;
    }

    static boolean directoryTabSelected(Page page) {
        Locator tab = directoryTab(page);
        if (tab == null) {
            return false;
        }
        try {
            return "true".equalsIgnoreCase(tab.getAttribute("aria-selected"));
        } catch (RuntimeException failure) {
            return false;
        }
    }

    /** The verified student panel name is required; a page-wide card scan is not sufficient. */
    static Locator directoryPanel(Page page) {
        try {
            Locator panels = page.getByRole(AriaRole.TABPANEL,
                    new Page.GetByRoleOptions().setName("我听的课").setExact(true));
            Locator visible = panels.filter(new Locator.FilterOptions().setVisible(true));
            return visible.count() == 1 ? visible.first() : null;
        } catch (RuntimeException failure) {
            return null;
        }
    }

    static boolean anyClassroomFilter(Page page) {
        try {
            return page.getByRole(AriaRole.RADIOGROUP).count() > 0;
        } catch (RuntimeException failure) {
            return false;
        }
    }

    static Locator learningLogLink(Page page) {
        try {
            return uniqueVisible(page.getByText("学习日志",
                    new Page.GetByTextOptions().setExact(true)));
        } catch (RuntimeException failure) {
            return null;
        }
    }

    static boolean learningLogVisible(Page page) {
        return learningLogLink(page) != null;
    }

    static Page currentCoursePage(BrowserContext context, Page current, int pagesBefore) {
        if (context.pages().size() > pagesBefore) {
            return context.pages().getLast();
        }
        return current;
    }

    static Locator classroomFilterGroup(Page page) {
        return uniqueVisible(page.getByRole(AriaRole.RADIOGROUP));
    }

    static boolean classroomFilterSelected(Page page) {
        Locator group = classroomFilterGroup(page);
        if (group == null) {
            return false;
        }
        try {
            return group.ariaSnapshot().lines()
                    .anyMatch(line -> line.contains("\"课堂\"") && line.contains("[checked]"));
        } catch (RuntimeException failure) {
            return false;
        }
    }

    static boolean selectClassroomFilter(Page page, double timeoutMillis,
                                         YuketangDiagnostics diagnostics) {
        try {
            if (Thread.currentThread().isInterrupted()
                    || !YuketangNavigationPolicy.allowedClick("课堂", null)
                    || classroomFilterGroup(page) == null) {
                return false;
            }
            if (classroomFilterSelected(page)) {
                return true;
            }
            Locator label = uniqueVisible(classroomFilterGroup(page).getByText("课堂",
                    new Locator.GetByTextOptions().setExact(true)));
            if (label == null) {
                return false;
            }
            label.click();
            page.waitForCondition(() -> classroomFilterSelected(page),
                    new Page.WaitForConditionOptions().setTimeout(Math.max(1.0, timeoutMillis)));
            return true;
        } catch (TimeoutError failure) {
            diagnostics.increment(YuketangDiagnostics.Count.TIMEOUT, 1);
            return false;
        } catch (RuntimeException failure) {
            return false;
        }
    }

    /**
     * Never fall back to an arbitrary last tabpanel. Use the visible panel named "课堂",
     * or the only visible unlabeled panel. A differently labeled panel is a conflict.
     */
    static Locator associatedClassroomPanel(Page page) {
        try {
            Locator explicit = page.locator("#pane-log")
                    .filter(new Locator.FilterOptions().setVisible(true));
            if (explicit.count() > 1) {
                return null;
            }
            if (explicit.count() == 1) {
                return explicit.first();
            }
            Locator named = uniqueVisible(page.getByRole(AriaRole.TABPANEL,
                    new Page.GetByRoleOptions().setName("课堂").setExact(true)));
            if (named != null) {
                return named;
            }
            Locator visible = page.getByRole(AriaRole.TABPANEL)
                    .filter(new Locator.FilterOptions().setVisible(true));
            if (visible.count() != 1) {
                return null;
            }
            Locator only = visible.first();
            String ariaLabel = attribute(only, "aria-label").strip();
            if (!ariaLabel.isEmpty()) {
                return "课堂".equals(ariaLabel) ? only : null;
            }
            return attribute(only, "aria-labelledby").isBlank() ? only : null;
        } catch (RuntimeException failure) {
            return null;
        }
    }

    static boolean shellVisible(Page page, YuketangDiagnostics diagnostics) {
        boolean visible = directoryTabVisible(page);
        if (visible) {
            diagnostics.increment(YuketangDiagnostics.Count.SHELL_VISIBLE, 1);
        }
        return visible;
    }

    static boolean emptyCourseListVisible(Page page) {
        for (String marker : EMPTY_COURSE_MARKERS) {
            if (visibleText(page, marker)) {
                return true;
            }
        }
        return false;
    }

    static boolean emptyCourseListVisible(Locator scope) {
        for (String marker : EMPTY_COURSE_MARKERS) {
            try {
                if (firstVisible(scope.getByText(marker)) != null) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // Try the next bounded marker.
            }
        }
        return false;
    }

    static boolean logPanelErrorOrLoading(Locator scope) {
        for (String marker : LOG_PANEL_PENDING_MARKERS) {
            try {
                if (firstVisible(scope.getByText(marker)) != null) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // Try the next bounded loading/error marker.
            }
        }
        return false;
    }

    /** Polls page events, not global page text, for login or the directory tab. */
    static boolean awaitDirectoryOrLogin(Page page, double timeoutMillis,
                                         YuketangDiagnostics diagnostics) {
        try {
            page.waitForCondition(() -> Thread.currentThread().isInterrupted()
                            || loginPromptVisible(page) || directoryTabVisible(page),
                    new Page.WaitForConditionOptions().setTimeout(timeoutMillis));
            return true;
        } catch (TimeoutError failure) {
            diagnostics.increment(YuketangDiagnostics.Count.TIMEOUT, 1);
            return false;
        }
    }

    static boolean endMarkerVisible(Page page) {
        for (String marker : END_MARKERS) {
            try {
                if (firstVisible(page.getByText(marker)) != null) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // Continue with the next bounded marker.
            }
        }
        return false;
    }

    /** End evidence must belong to the verified classroom panel, never an unrelated page node. */
    static boolean endMarkerVisible(Locator scope) {
        for (String marker : END_MARKERS) {
            try {
                if (firstVisible(scope.getByText(marker)) != null) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // Continue with the next bounded marker.
            }
        }
        return false;
    }

    static boolean visibleText(Page page, String text) {
        try {
            return firstVisible(page.getByText(text)) != null;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    static Locator uniqueVisible(Locator locator) {
        try {
            Locator visible = locator.filter(new Locator.FilterOptions().setVisible(true));
            return visible.count() == 1 ? visible.first() : null;
        } catch (RuntimeException failure) {
            return null;
        }
    }

    private static Locator directoryTab(Page page) {
        try {
            Locator stable = page.locator("#tab-student[role='tab']")
                    .filter(new Locator.FilterOptions().setVisible(true));
            if (stable.count() == 1 && safeInnerText(stable.first())
                    .replaceAll("\\s+", " ").strip().matches("我听的课\\s*\\d*")) {
                return stable.first();
            }
            return uniqueVisible(page.getByRole(AriaRole.TAB,
                    new Page.GetByRoleOptions().setName("我听的课").setExact(true)));
        } catch (RuntimeException failure) {
            return null;
        }
    }
}
