package org.quietcampus.mooc;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import org.quietcampus.api.CourseConnector.Binding;
import org.quietcampus.api.CourseConnector.Context;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.RawItem;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.function.BiConsumer;

import static org.quietcampus.mooc.MoocConnector.require;

/** Keeps the verified pre-entry row across the pre-dispatch read and independent receipt check. */
final class MoocAttemptRecords {
    @FunctionalInterface
    interface Reader {
        SpocReceipt.Record read() throws InputFailure, InterruptedException;
    }

    private final Reader reader;
    private final Clock clock;
    private final BiConsumer<String,Integer> log;
    private SpocReceipt.Record baseline;

    MoocAttemptRecords(Reader reader, Clock clock, BiConsumer<String,Integer> log) {
        this.reader = reader;
        this.clock = clock;
        this.log = log;
    }

    static Locator taskRow(Page list, RawItem selected) throws InputFailure {
        return MoocBrowser.blocks(list, false).filter(new Locator.FilterOptions()
                .setHas(list.getByText(SpocReceipt.heading(selected.title()))));
    }

    /** Verify only this folded task. Other week groups may include non-unit assignments. */
    static void verifyLookup(Page list, Context context, Binding binding, RawItem selected) throws InputFailure {
        Locator row;
        if (MoocBrowser.blocks(list, false).count() > 0) {
            row = taskRow(list, selected);
        } else {
            var visible = new Locator.FilterOptions().setVisible(true);
            var title = list.getByText(SpocReceipt.heading(selected.title())).filter(visible);
            require(title.count() == 1);
            row = title.locator("xpath=ancestor::*[contains(.,'截止')][1]");
            require(row.count() == 1 && Boolean.TRUE.equals(row.evaluate(
                    "e => e !== document.body && e !== document.documentElement")));
            require(row.getByText("截止").filter(visible).count() == 1);
        }
        require(row.count() == 1);
        verifyRow(list, row, context, binding, selected, true);
    }

    static void verifyRow(Page list, Locator row, Context context, Binding binding, RawItem selected,
                          boolean receipt) throws InputFailure {
        try (var a = MoocAssessmentRows.single(list, row); var b = MoocAssessmentRows.single(list, row)) {
            a.verify(1);
            require(a.compare(b).all());
            var snapshot = new MoocSnapshot(binding.group(), b.toRows(1), false);
            var items = snapshot.page(context, binding, Optional.empty()).items();
            require(items.size() == 1);
            var item = items.getFirst();
            require(item.key().equals(selected.key()) && item.kind() == selected.kind()
                    && item.title().equals(selected.title()) && item.dueAt().equals(selected.dueAt())
                    && (receipt || item.body().equals(selected.body()) && item.progress() == selected.progress()));
        }
    }

    void requireFresh(MoocExercise.Details initial, boolean retake, Instant due)
            throws InputFailure, InterruptedException {
        boolean fresh = (retake ? initial.used() == 1 && initial.total() == 2
                : initial.used() == 0 && initial.total() > 0) && !initial.timer() && clock.instant().isBefore(due);
        log.accept("SPOC_PREFLIGHT_INITIAL", fresh ? 1 : 0);
        require(fresh);
        log.accept("SPOC_PREFLIGHT", 1);
        var record = reader.read();
        boolean matches = record.used() == initial.used() && record.total() == initial.total()
                && (baseline == null || baseline.equals(record));
        log.accept("SPOC_COUNTS_MATCH", matches ? 1 : 0);
        require(matches);
        if (baseline == null) baseline = record;
    }

    Optional<SpocReceipt.Record> confirm(Instant sent) throws InputFailure, InterruptedException {
        require(baseline != null && sent != null);
        for (int read = 0; read < 2; read++) {
            if (read > 0) Thread.sleep(1500);
            log.accept("RECEIPT_RECHECK", read + 1);
            var record = reader.read();
            log.accept("RECEIPT_USED", record.used());
            log.accept("RECEIPT_TOTAL", record.total());
            if (record.confirms(baseline.used(), baseline.total(), sent, clock.instant())) return Optional.of(record);
            // A different count is conclusive for this check. Never send another write.
            if (record.used() != baseline.used() || record.total() != baseline.total()) break;
        }
        return Optional.empty();
    }
}
