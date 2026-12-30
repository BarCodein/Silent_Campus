package org.quietcampus.yuketang;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.AriaRole;
import org.quietcampus.api.InputFailure;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Scrolls the selected classroom panel itself and accepts end evidence only inside that
 * panel. The page-wide "没有更多" text cannot end a read.
 */
final class PlaywrightYuketangLogStream implements YuketangLogStream {
    private static final String[] ROW_SELECTORS = {
            "[data-lesson-id]", "[data-log-id]", "[class*='log-item']", "[class*='logItem']",
            "[class*='log-record']", "[class*='classroom-log']", "[class*='record-item']"
    };

    private final Page page;
    private final Locator panel;
    private final YuketangLogHeaderView header;
    private final YuketangDiagnostics diagnostics;
    private final double scrollWaitMillis;
    @FunctionalInterface
    private interface Completion {
        boolean complete(List<YuketangLogRowView> rows, int distinct) throws InputFailure;
    }
    private final Completion completion;
    private final Map<String, YuketangLogRowView> seen = new HashMap<>();
    private boolean firstRead = true;
    private boolean finished;
    private boolean closed;
    private int idleAttempts;
    private boolean headingMode;

    PlaywrightYuketangLogStream(Page page, Locator panel, YuketangLogHeaderView header,
                                YuketangDiagnostics diagnostics) {
        this(page, panel, header, diagnostics, 1_500.0);
    }

    PlaywrightYuketangLogStream(Page page, Locator panel, YuketangLogHeaderView header,
                                YuketangDiagnostics diagnostics, double scrollWaitMillis) {
        this(page, panel, header, diagnostics, scrollWaitMillis, () -> -2, () -> 0);
    }

    PlaywrightYuketangLogStream(Page page, Locator panel, YuketangLogHeaderView header,
                                YuketangDiagnostics diagnostics, double scrollWaitMillis,
                                java.util.function.IntSupplier hasMoreState) {
        this(page, panel, header, diagnostics, scrollWaitMillis, hasMoreState, () -> 0);
    }

    PlaywrightYuketangLogStream(Page page, Locator panel, YuketangLogHeaderView header,
                                YuketangDiagnostics diagnostics, double scrollWaitMillis,
                                java.util.function.IntSupplier hasMoreState,
                                java.util.function.IntSupplier requiredRows) {
        this(page, panel, header, diagnostics, scrollWaitMillis, (rows, distinct) -> switch (hasMoreState.getAsInt()) {
            case -2 -> PlaywrightPageSupport.endMarkerVisible(panel);
            case 0 -> YuketangLogReceipts.matchesCount(rows, distinct, requiredRows.getAsInt());
            default -> false;
        });
    }

    PlaywrightYuketangLogStream(Page page, Locator panel, YuketangLogHeaderView header,
                                YuketangDiagnostics diagnostics, double scrollWaitMillis,
                                YuketangLogReceipts receipts) {
        this(page, panel, header, diagnostics, scrollWaitMillis, receipts::complete);
    }

    private PlaywrightYuketangLogStream(Page page, Locator panel, YuketangLogHeaderView header,
                                       YuketangDiagnostics diagnostics, double scrollWaitMillis,
                                       Completion completion) {
        this.page = java.util.Objects.requireNonNull(page);
        this.panel = java.util.Objects.requireNonNull(panel);
        this.header = java.util.Objects.requireNonNull(header);
        this.diagnostics = java.util.Objects.requireNonNull(diagnostics);
        this.scrollWaitMillis = Math.max(1.0, scrollWaitMillis);
        this.completion = completion;
    }

    @Override
    public YuketangLogHeaderView header() throws InputFailure {
        if (closed) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
        return header;
    }

    @Override
    public YuketangLogBatchView next() throws InputFailure, InterruptedException {
        if (closed || finished) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
        try {
            if (!firstRead) {
                scrollToEnd();
                page.waitForTimeout(scrollWaitMillis);
            }
            firstRead = false;
            List<YuketangLogRowView> rows = readRows();
            List<YuketangLogRowView> newRows = new ArrayList<>();
            for (YuketangLogRowView value : rows) {
                YuketangLogRowView existing = seen.putIfAbsent(value.lessonKey(), value);
                if (existing == null) {
                    newRows.add(value);
                } else if (!existing.equals(value)) {
                    throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                }
            }
            if (!newRows.isEmpty()) {
                diagnostics.increment(YuketangDiagnostics.Count.ROW_COUNT, newRows.size());
            }
            boolean pendingPanel = PlaywrightPageSupport.logPanelErrorOrLoading(panel);
            if (!pendingPanel && completion.complete(rows, seen.size())) {
                finished = true;
                return new YuketangLogBatchView(YuketangPageState.READY, newRows, true);
            }
            if (!newRows.isEmpty()) {
                idleAttempts = 0;
                return new YuketangLogBatchView(YuketangPageState.READY, newRows, false);
            }
            idleAttempts++;
            if (idleAttempts <= 1) {
                return new YuketangLogBatchView(YuketangPageState.PENDING, List.of(), false);
            }
            return new YuketangLogBatchView(YuketangPageState.UNAVAILABLE, List.of(), false);
        } catch (PlaywrightException failure) {
            if (failure instanceof TimeoutError) {
                diagnostics.increment(YuketangDiagnostics.Count.TIMEOUT, 1);
            }
            if (PlaywrightPageSupport.loginPromptVisible(page)) {
                throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            }
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        } catch (RuntimeException failure) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
    }

    @Override
    public void close() {
        closed = true;
    }

    private List<YuketangLogRowView> readRows() throws InputFailure {
        if (PlaywrightPageSupport.anyClassroomFilter(page)) {
            List<YuketangLogRowView> headingRows = headingRows();
            if (!headingRows.isEmpty()) {
                headingMode = true;
                return headingRows;
            }
        }
        List<YuketangLogRowView> selectorRows = selectorRows();
        if (!selectorRows.isEmpty()) {
            headingMode = false;
            return selectorRows;
        }
        List<YuketangLogRowView> headingRows = headingRows();
        headingMode = !headingRows.isEmpty();
        return headingRows;
    }

    private List<YuketangLogRowView> selectorRows() throws InputFailure {
        Locator rows = null;
        for (String selector : ROW_SELECTORS) {
            try {
                Locator candidate = panel.locator(selector);
                if (PlaywrightPageSupport.firstVisible(candidate) != null) {
                    rows = candidate;
                    break;
                }
            } catch (RuntimeException ignored) {
                // Try the next bounded selector.
            }
        }
        if (rows == null) {
            return List.of();
        }
        List<YuketangLogRowView> result = new ArrayList<>();
        try {
            Locator visible = rows.filter(new Locator.FilterOptions().setVisible(true));
            int count = visible.count();
            if (count > 2_000) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            for (int index = 0; index < count; index++) {
                Locator row = visible.nth(index);
                String text = PlaywrightPageSupport.safeInnerText(row);
                List<String> lines = PlaywrightPageSupport.nonBlankLines(text);
                if (lines.isEmpty()) {
                    throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
                }
                String title = lines.getFirst();
                // A list row can include answer snippets. Retain only the classroom title.
                String key = firstNonBlank(
                        PlaywrightPageSupport.attribute(row, "data-lesson-id"),
                        PlaywrightPageSupport.attribute(row, "data-log-id"),
                        PlaywrightPageSupport.attribute(row, "data-id"));
                if (key.isEmpty()) {
                    key = "content-" + YuketangLiveKeys.sha256(text).substring(0, 32);
                }
                result.add(new YuketangLogRowView(key, PlaywrightPageSupport.revision(row),
                        title, "课堂日志"));
            }
        } catch (InputFailure failure) {
            throw failure;
        } catch (RuntimeException incomplete) {
            throw new IllegalStateException("Incomplete rows");
        }
        return result;
    }

    private List<YuketangLogRowView> headingRows() throws InputFailure {
        try {
            Locator headings = panel.getByRole(AriaRole.HEADING,
                            new Locator.GetByRoleOptions().setLevel(2))
                    .filter(new Locator.FilterOptions().setVisible(true));
            int count = headings.count();
            if (count == 0) {
                return List.of();
            }
            if (count > 2_000) {
                throw new IllegalStateException("Incomplete rows");
            }
            List<Locator> elements = new ArrayList<>();
            List<String> titles = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                Locator heading = headings.nth(index);
                if (!heading.isVisible()) {
                    continue;
                }
                String title = PlaywrightPageSupport.safeInnerText(heading).strip();
                if (title.isEmpty()) {
                    throw new IllegalStateException("Incomplete rows");
                }
                elements.add(heading);
                titles.add(title);
            }
            if (titles.isEmpty()) {
                return List.of();
            }
            List<YuketangLogContext.Row> parsed = YuketangLogContext.parse(
                    panel.ariaSnapshot(), titles);
            List<YuketangLogRowView> result = new ArrayList<>();
            for (int index = 0; index < parsed.size(); index++) {
                Locator heading = elements.get(index);
                YuketangLogContext.Row row = parsed.get(index);
                String key = firstNonBlank(
                        PlaywrightPageSupport.attribute(heading, "data-lesson-id"),
                        PlaywrightPageSupport.attribute(heading, "data-log-id"),
                        PlaywrightPageSupport.attribute(heading, "data-id"),
                        row.key());
                result.add(new YuketangLogRowView(key, PlaywrightPageSupport.revision(heading),
                        row.title(), "课堂日志"));
            }
            return List.copyOf(result);
        } catch (RuntimeException failure) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
    }

    private void scrollToEnd() {
        try {
            Locator containers = panel.locator("xpath=ancestor-or-self::*[contains(concat(' ', "
                    + "normalize-space(@class), ' '), ' viewContainer ')]");
            if (containers.count() > 0) {
                containers.first().evaluate("el => { el.scrollTop = el.scrollHeight; }");
                return;
            }
        } catch (RuntimeException ignored) {
            // Fall through to the bounded heading/panel scroll.
        }
        if (headingMode) {
            try {
                Locator headings = panel.getByRole(AriaRole.HEADING,
                                new Locator.GetByRoleOptions().setLevel(2))
                        .filter(new Locator.FilterOptions().setVisible(true));
                if (headings.count() > 0) {
                    headings.last().scrollIntoViewIfNeeded(
                            new Locator.ScrollIntoViewIfNeededOptions().setTimeout(scrollWaitMillis));
                    return;
                }
            } catch (RuntimeException ignored) {
                // Fall back to scrolling the bounded panel container.
            }
        }
        panel.evaluate("el => { el.scrollTop = el.scrollHeight; }");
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
