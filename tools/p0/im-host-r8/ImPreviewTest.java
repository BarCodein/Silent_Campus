package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.SourceState;
import org.quietcampus.desktop.WorkspaceCommand;
import org.quietcampus.domain.ItemKey;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.app.ImEvent.*;
import static org.quietcampus.app.ImGateTest.item;

class ImPreviewTest {
    @TempDir Path scratch;
    private final Clock now = Clock.fixed(Instant.parse("2025-01-01T10:00:00Z"), ZoneOffset.UTC);

    static class Delivery implements PersonalReminders.Sink {
        final LinkedHashMap<String, ItemKey> received = new LinkedHashMap<>();

        @Override public void task(String id, UUID task) { fail("Unexpected task"); }
        @Override public void message(String id, ItemKey key) {
            assertNotNull(key);
            assertNull(received.put(id, key), "Duplicate notification");
        }
    }

    @Test void approvedSameNumberTwoSourcesAndReopen() {
        var delivery = new Delivery();
        var event = item(App.QQ, 1, 2, Event.ARRIVE, "e1");
        try (var first = new ImPreview(scratch, now)) {
            for (App app : App.values()) {
                first.receive(item(app, 1, 1, Event.BASELINE, ""));
                first.receive(item(app, 1, 2, Event.ARRIVE, "e1"));
                first.receive(item(app, 1, 3, Event.UPDATE, "e1"));
            }
            var view = first.snapshot();
            assertEquals(2, view.items().size());
            assertTrue(view.items().stream().allMatch(row -> row.body().isEmpty()));
            assertTrue(view.tasks().isEmpty());
            first.deliver(delivery);
            first.deliver(delivery);
            assertEquals(2, delivery.received.size());
            for (String id : delivery.received.keySet()) {
                first.execute(new WorkspaceCommand.Reminder(id, Optional.empty())).toCompletableFuture().join();
            }
            assertEquals(2, first.receipts());
        }
        try (var reopened = new ImPreview(scratch, Clock.offset(now, java.time.Duration.ofHours(1)))) {
            reopened.receive(item(App.QQ, 1, 1, Event.BASELINE, ""));
            reopened.receive(event); // 甚至把旧信号当作新到时，持久回执仍应挡住。
            reopened.receive(item(App.WEIXIN, 2, 1, Event.BASELINE, ""));
            reopened.receive(item(App.WEIXIN, 2, 1, Event.UPDATE, "e1"));
            reopened.receive(item(App.WEIXIN, 2, 2, Event.ARRIVE, "e1"));
            reopened.snapshot();
            assertEquals(now.instant(), reopened.snapshot().items().getFirst().observedAt());
            reopened.deliver(delivery);
            assertEquals(2, delivery.received.size());
            reopened.receive(item(App.WEIXIN, 2, 3, Event.ARRIVE, "e2"));
            reopened.snapshot();
            reopened.deliver(delivery);
            assertEquals(3, delivery.received.size());
        }
    }

    @Test void gapRequiresNewBaselineAndRevocationCancelsOutstanding() {
        try (var host = new ImPreview(scratch, now)) {
            var delivery = new Delivery();
            host.receive(item(App.QQ, 1, 1, Event.BASELINE, ""));
            host.receive(item(App.QQ, 1, 1, Event.ARRIVE, "e1"));
            host.snapshot();
            host.receive(item(App.QQ, 1, 2, Event.GAP, ""));
            host.receive(item(App.QQ, 1, 3, Event.ARRIVE, "e2"));
            var unavailable = host.snapshot();
            assertTrue(unavailable.states().values().stream().anyMatch(s -> s.status() == SourceState.Status.UNAVAILABLE));
            assertTrue(unavailable.items().isEmpty());
            host.deliver(delivery);
            assertTrue(delivery.received.isEmpty());
            host.receive(item(App.QQ, 1, 4, Event.BASELINE, ""));
            host.receive(item(App.QQ, 1, 5, Event.ARRIVE, "e3"));
            host.snapshot();
            host.deliver(delivery);
            assertEquals(1, delivery.received.size());
            host.receive(item(App.QQ, 1, 6, Event.REVOKE, ""));
            assertTrue(host.snapshot().items().isEmpty());
            assertThrows(IllegalStateException.class, () -> host.execute(
                    new WorkspaceCommand.Reminder(delivery.received.firstEntry().getKey(), Optional.empty())));
            assertEquals(ImGate.Result.CLOSED, host.receive(item(App.QQ, 1, 7, Event.ARRIVE, "e4")));
        }
    }

    @Test void deletedOrClosedNoDispatch() {
        var delivery = new Delivery();
        var host = new ImPreview(scratch, now);
        try (host) {
            host.receive(item(App.QQ, 1, 1, Event.BASELINE, ""));
            host.receive(item(App.QQ, 1, 1, Event.ARRIVE, "e1"));
            host.snapshot();
            host.receive(item(App.QQ, 1, 2, Event.REMOVE, "e1"));
            host.snapshot();
            host.deliver(delivery);
            host.receive(item(App.QQ, 1, 3, Event.ARRIVE, "e2"));
            host.snapshot();
        }
        host.deliver(delivery);
        assertTrue(delivery.received.isEmpty());
        assertEquals(ImGate.Result.CLOSED, host.receive(item(App.QQ, 1, 4, Event.ARRIVE, "e3")));
    }

    @Test void revokeBetweenSnapshotAndDeliveryDoesNotLeakOrSilenceOtherPlatform() {
        try (var host = new ImPreview(scratch, now)) {
            var delivery = new Delivery();
            for (var app : App.values()) {
                host.receive(item(app, 1, 1, Event.BASELINE, ""));
                host.receive(item(app, 1, 2, Event.ARRIVE, "e1"));
            }
            host.snapshot();
            host.receive(item(App.QQ, 1, 3, Event.REVOKE, ""));
            host.deliver(delivery);
            assertEquals(1, delivery.received.size());
            assertEquals("synthetic.weixin", delivery.received.firstEntry().getValue().source().pluginId());
        }
    }

    @Test void newSessionRejectsOldReceiptEvenBeforeAnotherUiRefresh() {
        try (var host = new ImPreview(scratch, now)) {
            var delivery = new Delivery();
            host.receive(item(App.QQ, 1, 1, Event.BASELINE, ""));
            host.receive(item(App.QQ, 1, 2, Event.ARRIVE, "e1"));
            host.snapshot();
            host.deliver(delivery);
            var id = delivery.received.firstEntry().getKey();
            host.receive(item(App.QQ, 2, 1, Event.BASELINE, ""));
            assertThrows(IllegalStateException.class, () ->
                    host.execute(new WorkspaceCommand.Reminder(id, Optional.empty())));
            assertEquals(0, host.receipts());
            assertTrue(host.snapshot().items().isEmpty());
            host.receive(item(App.QQ, 2, 2, Event.ARRIVE, "e1"));
            host.snapshot();
            host.deliver(delivery);
            assertEquals(2, delivery.received.size());
        }
    }

    @Test void explicitNewGrantAfterStopRetainsReceipts() {
        var delivery = new Delivery();
        try (var original = new ImPreview(scratch, now)) {
            original.receive(item(App.QQ, 6, 1, Event.BASELINE, ""));
            original.receive(item(App.QQ, 6, 2, Event.ARRIVE, "e1"));
            original.snapshot();
            original.deliver(delivery);
            var id = delivery.received.firstEntry().getKey();
            original.execute(new WorkspaceCommand.Reminder(id, Optional.empty())).toCompletableFuture().join();
            original.receive(item(App.QQ, 6, 3, Event.REVOKE, ""));
            original.receive(item(App.QQ, 6, 4, Event.ARRIVE, "e2"));
            original.receive(item(App.QQ, 6, 5, Event.CLOSE, ""));
            assertEquals(ImGate.Result.CLOSED, original.receive(item(App.QQ, 6, 6, Event.BASELINE, "")));
            original.snapshot();
            original.deliver(delivery);
            assertEquals(1, delivery.received.size());
        }
        // 独立生成授权对象，输入文件不能自行重启关闭的监听。
        try (var permitted = new ImPreview(scratch, Clock.offset(now, java.time.Duration.ofMinutes(1)))) {
            permitted.receive(item(App.QQ, 6, 6, Event.BASELINE, ""));
            permitted.receive(item(App.QQ, 6, 7, Event.ARRIVE, "e3"));
            permitted.receive(item(App.QQ, 6, 8, Event.ARRIVE, "e1"));
            permitted.snapshot();
            permitted.deliver(delivery);
            assertEquals(2, delivery.received.size());
            assertEquals("UIA-6-e3", delivery.received.lastEntry().getValue().localId());
        }
    }
}
