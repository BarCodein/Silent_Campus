package org.quietcampus.app.extensions;

import org.quietcampus.api.ActionOutput;
import org.quietcampus.core.ActionCommands;
import org.quietcampus.core.InboxStore;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncService;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.quietcampus.api.CampusPlugin.Origin.DEMO;
import static org.quietcampus.app.extensions.DemoBundle.BOTH;
import static org.quietcampus.app.extensions.DemoBundle.OUTPUT;

/** 逐次使用空的只读查询缓冲，不复用课程游标或已有回执。最终防重状态由加密日志保存。 */
record DemoReceipts(PluginCatalog catalog, Clock clock) implements ActionCommands.ReceiptLookup {
    @Override public Optional<ActionCommands.Receipt> find(UUID operationId) throws InterruptedException {
        var source = new SourceKey(BOTH, "demo", "receipt-" + operationId);
        var page = new ReceiptPage(source);
        var state = new SyncService(catalog, page, clock, DEMO).pullOnce(source);
        if (state.status() != SourceState.Status.CURRENT || state.cursor().isPresent()
                || page.rows.size() != 1) return Optional.empty();
        var row = page.rows.getFirst();
        if (!operationId.toString().equals(row.key().localId()) || row.revision() != 1
                || row.kind() != RawItem.Kind.OTHER || row.progress() != RawItem.Progress.DONE
                || row.dueAt().isPresent() || !Set.of(BOTH, OUTPUT).contains(row.title())
                || !ExtensionDemo.ACTION.equals(row.body())) return Optional.empty();
        return Optional.of(new ActionCommands.Receipt(operationId, ExtensionDemo.target(row.title()),
                row.body(), ActionOutput.Outcome.CONFIRMED));
    }

    private static final class ReceiptPage implements InboxStore {
        private final SourceKey expected;
        private SourceState state = SourceState.initial();
        private List<RawItem> rows = List.of();

        ReceiptPage(SourceKey expected) {
            this.expected = expected;
        }

        @Override public SourceState state(SourceKey source) {
            return expected.equals(source) ? state : SourceState.initial();
        }

        @Override public List<RawItem> items(SourceKey source) {
            return expected.equals(source) ? rows : List.of();
        }

        @Override public void commit(SourceKey source, SourceState next, List<RawItem> items) {
            if (!expected.equals(source) || state.generation() != 0 || next.generation() != 1) {
                throw new IllegalStateException("Unexpected receipt page");
            }
            rows = List.copyOf(items);
            state = next;
        }
    }
}
