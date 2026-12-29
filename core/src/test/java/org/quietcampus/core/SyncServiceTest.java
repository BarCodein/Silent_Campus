package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class SyncServiceTest {
    private static final SourceKey SOURCE = new SourceKey("fixture", "test", "group");
    private static final SourceState BEFORE = new SourceState(3, Optional.of("resume"),
            SourceState.Status.MORE, Optional.of(Instant.EPOCH));

    private final MemoryStore store = new MemoryStore();

    private static class MemoryStore implements InboxStore {
        SourceState state = BEFORE;
        boolean failWrite;

        public SourceState state(SourceKey source) { return state; }
        public List<RawItem> items(SourceKey source) { return List.of(); }

        public void commit(SourceKey source, SourceState next, List<RawItem> items) {
            if (failWrite) {
                throw new IllegalStateException("Storage unavailable");
            }
            assertEquals(SOURCE, source);
            assertTrue(items.isEmpty());
            state = next;
        }
    }

    @FunctionalInterface
    interface Sample extends PullInput {
        default String id() { return SOURCE.pluginId(); }
        default Origin origin() { return Origin.DEMO; }
        default int apiMajor() { return 1; }
    }

    private SourceState run(Sample input) throws InterruptedException {
        return new SyncService(new PluginCatalog(List.of(input)), store,
                Clock.fixed(Instant.EPOCH.plusSeconds(10), ZoneOffset.UTC), CampusPlugin.Origin.DEMO)
                .pullOnce(SOURCE);
    }

    @Test
    void loginFailureKeepsCheckpointAndRecovers() throws InterruptedException {
        var failed = run((source, cursor) -> { throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED); });
        assertEquals(SourceState.Status.LOGIN_REQUIRED, failed.status());
        assertEquals(BEFORE.cursor(), failed.cursor());
        assertEquals(BEFORE.lastSuccess(), failed.lastSuccess());
        var recovered = run((source, cursor) -> {
            assertEquals(BEFORE.cursor(), cursor);
            return new PullInput.Page(List.of(), Optional.of("next"), true);
        });
        assertEquals(SourceState.Status.MORE, recovered.status());
        assertEquals(5, recovered.generation());
        assertEquals(Instant.EPOCH.plusSeconds(10), recovered.lastSuccess().orElseThrow());
    }

    @Test
    void stopsOnStalledOrMissingContinuation() throws InterruptedException {
        assertEquals(SourceState.Status.INVALID_DATA,
                run((source, cursor) -> new PullInput.Page(List.of(), cursor, true)).status());
        assertEquals(SourceState.Status.INVALID_DATA,
                run((source, cursor) -> new PullInput.Page(List.of(), Optional.empty(), true)).status());
        assertEquals(BEFORE.cursor(), store.state.cursor());
    }

    @Test
    void rejectsMixedScopesBeforeWriting() throws InterruptedException {
        var other = new ItemKey(new SourceKey("fixture", "test", "other"), "item");
        var item = new RawItem(other, 1, RawItem.Kind.MESSAGE, "示例", "内容",
                Instant.EPOCH, Optional.empty(), RawItem.Progress.UNKNOWN);
        var result = run((source, cursor) -> new PullInput.Page(List.of(item), Optional.empty(), false));
        assertEquals(SourceState.Status.INVALID_DATA, result.status());
        assertEquals(BEFORE.cursor(), store.state.cursor());
    }

    @Test
    void cancellationDoesNotAdvanceState() {
        assertThrows(InterruptedException.class, () -> run((source, cursor) -> {
            throw new InterruptedException();
        }));
        assertEquals(BEFORE, store.state);
    }

    @Test
    void storageFailureIsNotReportedAsSuccessfulOrEmptyInput() {
        store.failWrite = true;
        assertThrows(IllegalStateException.class,
                () -> run((source, cursor) -> new PullInput.Page(List.of(), Optional.empty(), false)));
        assertEquals(BEFORE, store.state);
    }
}
