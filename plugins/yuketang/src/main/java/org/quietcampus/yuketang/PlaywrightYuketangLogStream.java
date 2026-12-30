package org.quietcampus.yuketang;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.TimeoutError;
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
    private final Map<String, YuketangLogRowView> seen = new HashMap<>();
    private boolean firstRead = true;
    private boolean finished;
    private boolean closed;
    private int idleAttempts;

    PlaywrightYuketangLogStream(Page page, Locator panel, YuketangLogHeaderView header,
                                YuketangDiagnostics diagnostics) {
        this.page = java.util.Objects.requireNonNull(page);
        this.panel = java.util.Objects.requireNonNull(panel);
        this.header = java.util.Objects.requireNonNull(header);
        this.diagnostics = java.util.Objects.requireNonNull(diagnostics);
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
                panel.evaluate("el => { el.scrollTop = el.scrollHeight; }");
                page.waitForTimeout(250.0);
            }
            firstRead = false;
            List<Locator> rows = visibleRows();
            List<YuketangLogRowView> newRows = new ArrayList<>();
            for (Locator row : rows) {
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
                YuketangLogRowView value = new YuketangLogRowView(key,
                        PlaywrightPageSupport.revision(row), title, "课堂日志");
                YuketangLogRowView existing = seen.putIfAbsent(key, value);
                if (existing == null) {
                    newRows.add(value);
                } else if (!existing.equals(value)) {
                    throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                }
            }
            if (!newRows.isEmpty()) {
                diagnostics.increment(YuketangDiagnostics.Count.ROW_COUNT, newRows.size());
            }
            boolean endMarker = PlaywrightPageSupport.endMarkerVisible(panel);
            if (endMarker) {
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
        } catch (InputFailure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
    }

    @Override
    public void close() {
        closed = true;
    }

    private List<Locator> visibleRows() throws InputFailure {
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
        List<Locator> result = new ArrayList<>();
        try {
            Locator visible = rows.filter(new Locator.FilterOptions().setVisible(true));
            int count = visible.count();
            if (count > 2_000) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            for (int index = 0; index < count; index++) {
                result.add(visible.nth(index));
            }
        } catch (InputFailure failure) {
            throw failure;
        } catch (RuntimeException incomplete) {
            throw new IllegalStateException("Incomplete rows");
        }
        return result;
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
