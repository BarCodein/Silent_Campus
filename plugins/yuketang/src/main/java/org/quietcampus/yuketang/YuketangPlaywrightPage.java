package org.quietcampus.yuketang;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import org.quietcampus.api.InputFailure;

import java.util.ArrayList;
import java.util.List;

/**
 * Selector/extraction production logic shared by the browser adapter and the offline
 * synthetic Chrome replay. Only bounded visible labels, cards and one classroom panel
 * are read; no full page snapshot or account/title is exposed through diagnostics.
 */
final class YuketangPlaywrightPage {
    private static final String[] ACCOUNT_SELECTORS = {
            "[data-account-label]", "[class*='account-name']", "[class*='accountName']",
            "[class*='user-name']", "[class*='userName']", "[class*='nickname']", "[class*='username']"
    };
    private static final String[] DEPLOYMENT_SELECTORS = {
            "[data-deployment]", "[class*='school-name']", "[class*='schoolName']",
            "[class*='tenant']", "[class*='campus']", "[class*='organization']"
    };
    private static final String[] CARD_SELECTORS = {
            "[data-course-id]", "[class*='course-card']", "[class*='courseCard']",
            "[class*='course-item']", "[class*='courseItem']", "[class*='my-course']", "[class*='myCourse']"
    };
    private static final String[] CARD_TITLE_SELECTORS = {
            "[data-course-title]", "[class*='course-title']", "[class*='courseTitle']",
            "[class*='title']", "h3", "h4", "a"
    };
    private static final String[] CARD_CLASS_SELECTORS = {
            "[data-class-label]", "[class*='class-label']", "[class*='classLabel']",
            "[class*='class-name']", "[class*='className']", "[class*='group']", "[class*='tag']",
            "[class*='subtitle']"
    };
    private static final String[] COURSE_HEADING_SELECTORS = {
            "[data-course-heading]", "[class*='course-name']", "[class*='courseName']",
            "[class*='course-title']", "[class*='courseTitle']", "h1", "h2"
    };
    private static final String[] CLASS_HEADING_SELECTORS = {
            "[data-class-label]", "[class*='class-label']", "[class*='classLabel']",
            "[class*='class-name']", "[class*='className']", "[class*='group']", "[class*='subtitle']"
    };
    private static final String[] TASK_ITEM_SELECTORS = {
            "[data-task-id]", "[class*='exam-item']", "[class*='assignment-item']", "[class*='homework-item']"
    };
    private static final String[] PANEL_SELECTORS = {
            "[data-classroom-panel]", "[data-log-panel]", "[class*='classroom-panel']",
            "[class*='classroomPanel']", "[class*='log-panel']", "[class*='logPanel']",
            "[role='tabpanel']"
    };
    private static final List<String> NOTICE_MARKERS = List.of("正在上课", "上课中", "进入课堂", "开始上课",
            "直播", "签到", "上课");

    private final Page page;
    private final YuketangDiagnostics diagnostics;

    YuketangPlaywrightPage(Page page, YuketangDiagnostics diagnostics) {
        this.page = java.util.Objects.requireNonNull(page);
        this.diagnostics = java.util.Objects.requireNonNull(diagnostics);
    }

    record CardHandle(Locator root, Locator titleLocator, YuketangCourseCardView view) {
    }

    String accountLabel() {
        return identity(ACCOUNT_SELECTORS);
    }

    String deploymentLabel() {
        return identity(DEPLOYMENT_SELECTORS);
    }

    YuketangDirectoryView directoryView(String courseHint) throws InputFailure {
        diagnostics.enter(YuketangDiagnostics.Stage.IDENTITY);
        String account = accountLabel();
        String deployment = deploymentLabel();
        if (account.isBlank() || deployment.isBlank()) {
            return new YuketangDirectoryView(YuketangPageState.INVALID, account, deployment, List.of());
        }
        List<YuketangCourseCardView> cards = new ArrayList<>();
        for (CardHandle handle : cardHandles(courseHint)) {
            cards.add(handle.view());
        }
        return new YuketangDirectoryView(YuketangPageState.READY, account, deployment, cards);
    }

    List<CardHandle> cardHandles(String courseHint) throws InputFailure {
        diagnostics.enter(YuketangDiagnostics.Stage.CANDIDATE);
        Locator cards = null;
        for (String selector : CARD_SELECTORS) {
            try {
                Locator candidate = page.locator(selector);
                if (PlaywrightPageSupport.firstVisible(candidate) != null) {
                    cards = candidate;
                    break;
                }
            } catch (RuntimeException ignored) {
                // Try the next bounded selector.
            }
        }
        if (cards == null) {
            return List.of();
        }
        List<CardHandle> result = new ArrayList<>();
        try {
            int count = cards.count();
            if (count > 500) {
                throw new IllegalStateException("Incomplete directory");
            }
            for (int index = 0; index < count; index++) {
                Locator card = cards.nth(index);
                if (!card.isVisible()) {
                    continue;
                }
                String title = PlaywrightPageSupport.firstVisibleText(card, CARD_TITLE_SELECTORS);
                String classLabel = PlaywrightPageSupport.firstVisibleText(card, CARD_CLASS_SELECTORS);
                String inner = PlaywrightPageSupport.safeInnerText(card);
                List<String> lines = PlaywrightPageSupport.nonBlankLines(inner);
                String notice = lines.stream().filter(this::isNoticeLine)
                        .reduce((left, right) -> left + " " + right).orElse("");
                if (title.isBlank() || classLabel.isBlank()) {
                    List<String> plain = lines.stream().filter(line -> !isNoticeLine(line)).toList();
                    if (title.isBlank() && !plain.isEmpty()) {
                        title = plain.getFirst();
                    }
                    if (classLabel.isBlank() && plain.size() > 1) {
                        classLabel = String.join(" ", plain.subList(1, plain.size()));
                    }
                }
                String noticeKey = firstNonBlank(
                        PlaywrightPageSupport.attribute(card, "data-lesson-id"),
                        PlaywrightPageSupport.attribute(card, "data-notice-id"),
                        PlaywrightPageSupport.attribute(card, "data-id"));
                long revision = PlaywrightPageSupport.revision(card);
                Locator titleLocator = PlaywrightPageSupport.firstVisibleIn(card, CARD_TITLE_SELECTORS);
                result.add(new CardHandle(card, titleLocator,
                        new YuketangCourseCardView(title, classLabel, noticeKey, revision, notice)));
            }
        } catch (RuntimeException incomplete) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
        emitMatchCount(result, courseHint);
        return List.copyOf(result);
    }

    String headingCourse() {
        String value = PlaywrightPageSupport.firstVisibleText(page, COURSE_HEADING_SELECTORS);
        if (value.isBlank()) {
            value = PlaywrightPageSupport.firstVisibleText(page, CARD_TITLE_SELECTORS);
        }
        return value;
    }

    String headingClass() {
        String value = PlaywrightPageSupport.firstVisibleText(page, CLASS_HEADING_SELECTORS);
        if (value.isBlank()) {
            value = PlaywrightPageSupport.firstVisibleText(page, CARD_CLASS_SELECTORS);
        }
        return value;
    }

    YuketangTaskAvailability taskAvailability() {
        try {
            if (PlaywrightPageSupport.visibleText(page, "未发布")) {
                return YuketangTaskAvailability.UNPUBLISHED;
            }
            if (PlaywrightPageSupport.visibleText(page, "暂无试卷")
                    || PlaywrightPageSupport.visibleText(page, "暂无作业")
                    || PlaywrightPageSupport.visibleText(page, "暂无任务")) {
                return YuketangTaskAvailability.EMPTY_CONFIRMED;
            }
            if (!PlaywrightPageSupport.firstVisibleText(page, TASK_ITEM_SELECTORS).isBlank()) {
                return YuketangTaskAvailability.PRESENT;
            }
        } catch (RuntimeException ignored) {
            // Unknown task evidence stays unknown.
        }
        return YuketangTaskAvailability.UNKNOWN;
    }

    Locator classroomPanel() throws InputFailure {
        for (String selector : PANEL_SELECTORS) {
            try {
                Locator visible = page.locator(selector)
                        .filter(new Locator.FilterOptions().setVisible(true));
                int count = visible.count();
                if (count == 0) {
                    continue;
                }
                if (count != 1) {
                    throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
                }
                return visible.first();
            } catch (PlaywrightException failure) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            } catch (RuntimeException failure) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
        }
        throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
    }

    private String identity(String[] selectors) {
        try {
            Locator labels = page.locator(String.join(",", selectors))
                    .filter(new Locator.FilterOptions().setVisible(true));
            return labels.count() == 1 ? labels.innerText().strip() : "";
        } catch (RuntimeException failure) {
            return "";
        }
    }

    private void emitMatchCount(List<CardHandle> cards, String courseHint) {
        if (courseHint == null || courseHint.isBlank()) {
            return;
        }
        int matches = 0;
        for (CardHandle handle : cards) {
            try {
                String title = YuketangLiveParser.visibleText(handle.view().title(), 256);
                String hint = YuketangLiveParser.visibleText(courseHint, 256);
                if (title.contains(hint)) {
                    matches++;
                }
            } catch (InputFailure ignored) {
                // A malformed card cannot match the target course.
            }
        }
        diagnostics.increment(YuketangDiagnostics.Count.MATCH_COUNT, matches);
    }

    private boolean isNoticeLine(String line) {
        return NOTICE_MARKERS.stream().anyMatch(line::contains);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }
}
