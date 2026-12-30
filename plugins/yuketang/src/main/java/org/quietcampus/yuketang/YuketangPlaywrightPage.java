package org.quietcampus.yuketang;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.AriaRole;
import org.quietcampus.api.InputFailure;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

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
            "[class*='course-item']", "[class*='courseItem']", "[class*='my-course']", "[class*='myCourse']",
            "article", "[role='listitem']", "li"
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
    private static final String[] TASK_ITEM_SELECTORS = {
            "[data-task-id]", "[class*='exam-item']", "[class*='assignment-item']", "[class*='homework-item']"
    };
    private static final String[] PANEL_SELECTORS = {
            "#pane-log", "[data-classroom-panel]", "[data-log-panel]", "[class*='classroom-panel']",
            "[class*='classroomPanel']", "[class*='log-panel']", "[class*='logPanel']",
            "[role='tabpanel']"
    };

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
        return directoryView(courseHint, 3_000.0);
    }

    YuketangDirectoryView directoryView(String courseHint, double timeoutMillis) throws InputFailure {
        if (PlaywrightPageSupport.loginVisible(page, diagnostics)) {
            return new YuketangDirectoryView(YuketangPageState.LOGIN_REQUIRED, "", "", List.of());
        }
        PlaywrightPageSupport.shellVisible(page, diagnostics);
        boolean ready = awaitDirectoryReady(timeoutMillis, true);
        if (PlaywrightPageSupport.loginVisible(page, diagnostics)) {
            return new YuketangDirectoryView(YuketangPageState.LOGIN_REQUIRED, "", "", List.of());
        }
        diagnostics.enter(YuketangDiagnostics.Stage.IDENTITY);
        String account = accountLabel();
        String deployment = deploymentLabel();
        if (account.isBlank() || deployment.isBlank()) {
            return new YuketangDirectoryView(YuketangPageState.INVALID, account, deployment, List.of());
        }
        if (!ready || !PlaywrightPageSupport.directoryTabSelected(page)) {
            return new YuketangDirectoryView(YuketangPageState.UNAVAILABLE, account, deployment, List.of());
        }
        return directoryContent(courseHint, account, deployment);
    }

    /**
     * Uses the identity parsed from the official userinfo/course-list responses, while
     * keeping the existing DOM card extraction and its uniqueness checks.
     */
    YuketangDirectoryView directoryViewWithIdentity(String courseHint, double timeoutMillis,
                                                    String officialAccount, String officialDeployment)
            throws InputFailure {
        if (PlaywrightPageSupport.loginVisible(page, diagnostics)) {
            return new YuketangDirectoryView(YuketangPageState.LOGIN_REQUIRED, "", "", List.of());
        }
        PlaywrightPageSupport.shellVisible(page, diagnostics);
        boolean ready = awaitDirectoryReady(timeoutMillis, false);
        if (PlaywrightPageSupport.loginVisible(page, diagnostics)) {
            return new YuketangDirectoryView(YuketangPageState.LOGIN_REQUIRED, "", "", List.of());
        }
        String account = officialAccount == null ? "" : officialAccount;
        String deployment = officialDeployment == null ? "" : officialDeployment;
        if (account.isBlank() || deployment.isBlank()) {
            return new YuketangDirectoryView(YuketangPageState.INVALID, account, deployment, List.of());
        }
        String visibleAccount = accountLabel();
        String visibleDeployment = deploymentLabel();
        if ((!visibleAccount.isBlank() && !visibleAccount.equals(account))
                || (!visibleDeployment.isBlank() && !visibleDeployment.equals(deployment))) {
            return new YuketangDirectoryView(YuketangPageState.INVALID, account, deployment, List.of());
        }
        if (!ready || !PlaywrightPageSupport.directoryTabSelected(page)) {
            return new YuketangDirectoryView(YuketangPageState.UNAVAILABLE, account, deployment, List.of());
        }
        return directoryContent(courseHint, account, deployment);
    }

    private YuketangDirectoryView directoryContent(String courseHint, String account, String deployment)
            throws InputFailure {
        Locator panel = PlaywrightPageSupport.directoryPanel(page);
        if (panel == null) {
            return new YuketangDirectoryView(YuketangPageState.UNAVAILABLE, account, deployment, List.of());
        }
        boolean emptyVisible = PlaywrightPageSupport.emptyCourseListVisible(panel);
        List<CardHandle> handles = cardHandles(courseHint, panel);
        List<YuketangCourseCardView> cards = new ArrayList<>();
        for (CardHandle handle : handles) {
            cards.add(handle.view());
        }
        if (!handles.isEmpty()) {
            diagnostics.increment(YuketangDiagnostics.Count.LIST_VISIBLE, 1);
        } else if (emptyVisible) {
            diagnostics.increment(YuketangDiagnostics.Count.EMPTY_VISIBLE, 1);
        }
        if (cards.isEmpty() && !emptyVisible) {
            return new YuketangDirectoryView(YuketangPageState.UNAVAILABLE, account, deployment, List.of());
        }
        return new YuketangDirectoryView(YuketangPageState.READY, account, deployment, cards);
    }

    private boolean courseListVisible(Locator panel) {
        for (String selector : CARD_SELECTORS) {
            try {
                if (PlaywrightPageSupport.firstVisible(panel.locator(selector)) != null) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // Try the next bounded selector.
            }
        }
        try {
            if (PlaywrightPageSupport.firstVisible(panel.getByRole(AriaRole.HEADING)) != null) {
                return true;
            }
        } catch (RuntimeException ignored) {
            // A heading-free layout can still use an explicit card selector.
        }
        return false;
    }

    List<CardHandle> cardHandles(String courseHint) throws InputFailure {
        if (!PlaywrightPageSupport.directoryTabSelected(page)) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
        Locator panel = PlaywrightPageSupport.directoryPanel(page);
        if (panel == null) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
        return cardHandles(courseHint, panel);
    }

    boolean awaitDirectoryReady(double timeoutMillis) {
        return awaitDirectoryReady(timeoutMillis, true);
    }

    private boolean awaitDirectoryReady(double timeoutMillis, boolean requireVisibleIdentity) {
        try {
            page.waitForCondition(() -> Thread.currentThread().isInterrupted()
                            || PlaywrightPageSupport.loginPromptVisible(page)
                            || directoryReady(requireVisibleIdentity),
                    new Page.WaitForConditionOptions().setTimeout(Math.max(1.0, timeoutMillis)));
            return true;
        } catch (TimeoutError failure) {
            diagnostics.increment(YuketangDiagnostics.Count.TIMEOUT, 1);
            return false;
        }
    }

    private boolean directoryReady(boolean requireVisibleIdentity) {
        if (!PlaywrightPageSupport.directoryTabSelected(page)) {
            return false;
        }
        if (requireVisibleIdentity
                && (accountLabel().isBlank() || deploymentLabel().isBlank())) {
            return false;
        }
        Locator panel = PlaywrightPageSupport.directoryPanel(page);
        return panel != null
                && (courseListVisible(panel) || PlaywrightPageSupport.emptyCourseListVisible(panel));
    }

    private List<CardHandle> cardHandles(String courseHint, Locator panel) throws InputFailure {
        diagnostics.enter(YuketangDiagnostics.Stage.CANDIDATE);
        List<CardHandle> headingCards = headingCardHandles(panel);
        List<CardHandle> selectorCards = selectorCardHandles(panel, !headingCards.isEmpty());
        List<CardHandle> result = new ArrayList<>(headingCards);
        result.addAll(selectorCards);
        emitMatchCount(result, courseHint);
        return List.copyOf(result);
    }

    /**
     * The verified live layout exposes the course title as a heading inside the selected
     * tabpanel. The card is the nearest bounded ancestor that still contains exactly one
     * heading and an independent class label. Never ascend into a shared list or tabpanel.
     */
    private List<CardHandle> headingCardHandles(Locator panel) throws InputFailure {
        try {
            Locator headings = panel.getByRole(AriaRole.HEADING)
                    .filter(new Locator.FilterOptions().setVisible(true));
            int count = headings.count();
            if (count > 500) {
                throw new IllegalStateException("Incomplete directory");
            }
            List<CardHandle> result = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                Locator heading = headings.nth(index);
                if (!heading.isVisible()) {
                    continue;
                }
                String title = PlaywrightPageSupport.safeInnerText(heading).strip();
                if (title.isEmpty()) {
                    continue;
                }
                Locator root = heading;
                String classLabel = "";
                for (int depth = 0; depth < 3; depth++) {
                    Locator parent = root.locator("xpath=..");
                    if (parent.count() != 1) {
                        break;
                    }
                    root = parent;
                    if (!root.isVisible()
                            || "tabpanel".equalsIgnoreCase(
                            PlaywrightPageSupport.attribute(root, "role"))
                            || root.locator("[role='tabpanel']").count() > 0
                            || root.getByRole(AriaRole.HEADING).count() != 1) {
                        break;
                    }
                    classLabel = classLabel(root, title);
                    if (!classLabel.isBlank()) {
                        break;
                    }
                }
                if (classLabel.isBlank()) {
                    throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
                }
                result.add(cardHandle(root, heading, title, classLabel));
            }
            return List.copyOf(result);
        } catch (RuntimeException failure) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
    }

    private List<CardHandle> selectorCardHandles(Locator panel, boolean skipHeadingCards)
            throws InputFailure {
        Locator cards = null;
        for (String selector : CARD_SELECTORS) {
            try {
                Locator candidate = panel.locator(selector);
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
                if (skipHeadingCards && PlaywrightPageSupport.firstVisible(
                        card.getByRole(AriaRole.HEADING)) != null) {
                    continue;
                }
                String title = PlaywrightPageSupport.firstVisibleText(card, CARD_TITLE_SELECTORS);
                String classLabel = PlaywrightPageSupport.firstVisibleText(card, CARD_CLASS_SELECTORS);
                String inner = PlaywrightPageSupport.safeInnerText(card);
                List<String> lines = PlaywrightPageSupport.nonBlankLines(inner);
                if (title.isBlank() && !lines.isEmpty()) {
                    title = lines.getFirst();
                }
                List<String> titleLines = PlaywrightPageSupport.nonBlankLines(title);
                List<String> afterTitle = lines.stream()
                        .filter(line -> !titleLines.contains(line)).toList();
                if (classLabel.isBlank() && !afterTitle.isEmpty()) {
                    classLabel = afterTitle.getFirst();
                }
                String notice = noticeText(lines, title, classLabel);
                String noticeKey = firstNonBlank(
                        PlaywrightPageSupport.attribute(card, "data-lesson-id"),
                        PlaywrightPageSupport.attribute(card, "data-notice-id"));
                long revision = PlaywrightPageSupport.revision(card);
                Locator titleLocator = PlaywrightPageSupport.firstVisibleIn(card, CARD_TITLE_SELECTORS);
                result.add(new CardHandle(card, titleLocator,
                        new YuketangCourseCardView(title, classLabel, noticeKey, revision, notice)));
            }
        } catch (RuntimeException incomplete) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
        return List.copyOf(result);
    }

    private CardHandle cardHandle(Locator root, Locator titleLocator, String title,
                                  String classLabel) {
        List<String> lines = PlaywrightPageSupport.nonBlankLines(
                PlaywrightPageSupport.safeInnerText(root));
        String notice = noticeText(lines, title, classLabel);
        String noticeKey = firstNonBlank(
                PlaywrightPageSupport.attribute(root, "data-lesson-id"),
                PlaywrightPageSupport.attribute(root, "data-notice-id"),
                PlaywrightPageSupport.attribute(titleLocator, "data-lesson-id"),
                PlaywrightPageSupport.attribute(titleLocator, "data-notice-id"));
        long revision = PlaywrightPageSupport.revision(root);
        return new CardHandle(root, titleLocator,
                new YuketangCourseCardView(title, classLabel, noticeKey, revision, notice));
    }

    private String classLabel(Locator root, String title) {
        String selected = PlaywrightPageSupport.firstVisibleText(root, CARD_CLASS_SELECTORS).strip();
        if (!selected.isBlank()) {
            return selected;
        }
        String remainder = PlaywrightPageSupport.safeInnerText(root);
        if (!title.isBlank()) {
            remainder = remainder.replaceFirst(Pattern.quote(title), "");
            String normalized = title.replaceAll("\\s+", " ").strip();
            if (!normalized.isBlank()) {
                remainder = remainder.replaceFirst(Pattern.quote(normalized), "");
            }
        }
        List<String> lines = PlaywrightPageSupport.nonBlankLines(remainder).stream()
                .filter(line -> !isNoticeLine(line)).toList();
        return String.join(" ", lines);
    }

    private String noticeText(List<String> lines, String title, String classLabel) {
        List<String> metadata = new ArrayList<>(PlaywrightPageSupport.nonBlankLines(title));
        metadata.addAll(PlaywrightPageSupport.nonBlankLines(classLabel));
        return lines.stream().filter(line -> !metadata.contains(line))
                .filter(this::isNoticeLine)
                .reduce((left, right) -> left + " " + right).orElse("");
    }

    /** The learning-log page carries the bound course and class as visible H1 lines. */
    List<String> logHeadingLines() {
        try {
            Locator headings = page.getByRole(AriaRole.HEADING,
                            new Page.GetByRoleOptions().setLevel(1))
                    .filter(new Locator.FilterOptions().setVisible(true));
            if (headings.count() != 1) {
                return List.of();
            }
            return PlaywrightPageSupport.nonBlankLines(
                    PlaywrightPageSupport.safeInnerText(headings.first()));
        } catch (RuntimeException failure) {
            return List.of();
        }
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
        if (PlaywrightPageSupport.anyClassroomFilter(page)) {
            try {
                if (!PlaywrightPageSupport.classroomFilterSelected(page)) {
                    throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
                }
                Locator panel = PlaywrightPageSupport.associatedClassroomPanel(page);
                if (panel == null) {
                    throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
                }
                return panel;
            } catch (InputFailure failure) {
                throw failure;
            } catch (RuntimeException failure) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
        }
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
        return YuketangLiveParser.activeOpenNotice(line);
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
