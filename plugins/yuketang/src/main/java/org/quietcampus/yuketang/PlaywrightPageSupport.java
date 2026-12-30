package org.quietcampus.yuketang;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;

import java.util.List;
import java.util.Locale;

/** Small, deliberately bounded locator helpers. Only specific visible labels are read. */
final class PlaywrightPageSupport {
    private static final List<String> LOGIN_MARKERS = List.of("扫码登录", "登录", "请登录", "立即登录");
    private static final List<String> END_MARKERS = List.of("没有更多", "已加载全部", "已经到底", "到底了",
            "暂无更多", "加载完毕", "THE END");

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
        String url = page.url();
        if (url != null && url.toLowerCase(Locale.ROOT).contains("login")) {
            return true;
        }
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
        return false;
    }

    static boolean openDirectoryTab(Page page) {
        try {
            if (Thread.currentThread().isInterrupted()
                    || !YuketangNavigationPolicy.allowedClick("我听的课", null)) {
                return false;
            }
            Locator target = uniqueVisible(page.getByRole(AriaRole.TAB,
                    new Page.GetByRoleOptions().setName("我听的课").setExact(true)));
            if (target == null) {
                target = uniqueVisible(page.getByText("我听的课",
                        new Page.GetByTextOptions().setExact(true)));
            }
            if (target == null) {
                return false;
            }
            target.click();
            page.waitForTimeout(300.0);
            return true;
        } catch (RuntimeException failure) {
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

    private static Locator uniqueVisible(Locator locator) {
        try {
            Locator visible = locator.filter(new Locator.FilterOptions().setVisible(true));
            return visible.count() == 1 ? visible.first() : null;
        } catch (RuntimeException failure) {
            return null;
        }
    }
}
