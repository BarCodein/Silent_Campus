package org.quietcampus.desktop;

import javafx.application.Platform;
import org.quietcampus.core.ActionJournal.Status;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** 不打开文件、不加载代码。仅回放会话层的固定结果。 */
final class SyntheticExtension implements WorkspaceExtensions {
    final Review review = new Review("example.jar", "0123456789abcdef".repeat(4), 12345);
    final AtomicInteger inspections = new AtomicInteger();
    final AtomicInteger openings = new AtomicInteger();
    final AtomicInteger syncs = new AtomicInteger();
    final AtomicInteger attempts = new AtomicInteger();
    final AtomicInteger reads = new AtomicInteger();
    volatile Proposal plan;
    volatile Instant expires;
    volatile String action = "offline.archive";
    volatile String selected;
    volatile Status status;

    SyntheticExtension(Instant expires) {
        this.expires = expires;
    }

    public CompletionStage<Review> inspect(Path jar) {
        assertFalse(Platform.isFxApplicationThread());
        assertEquals(Path.of("example.jar").toAbsolutePath(), jar);
        inspections.incrementAndGet();
        return CompletableFuture.completedFuture(review);
    }

    public CompletionStage<Snapshot> openConfirmed(Review reviewed) {
        assertFalse(Platform.isFxApplicationThread());
        assertSame(review, reviewed);
        openings.incrementAndGet();
        return snapshot();
    }

    private Provider provider(String id, boolean input, boolean output) {
        var result = id.equals(selected) ? Optional.ofNullable(status) : Optional.<Status>empty();
        return new Provider(id, input, output, input && syncs.get() > 0 ? 1 : 0, result.map(s -> plan.operationId()), result);
    }

    public CompletionStage<Snapshot> snapshot() {
        assertFalse(Platform.isFxApplicationThread());
        return CompletableFuture.completedFuture(new Snapshot(List.of(provider("sample.in", true, false),
                provider("sample.out", false, true), provider("sample.both", true, true))));
    }

    public CompletionStage<Snapshot> sync() {
        assertFalse(Platform.isFxApplicationThread());
        syncs.incrementAndGet();
        return snapshot();
    }

    public CompletionStage<Proposal> prepare(String id) {
        assertFalse(Platform.isFxApplicationThread());
        assertNotEquals("sample.in", id);
        plan = new Proposal(id, action, "material-1", UUID.randomUUID(), expires);
        return CompletableFuture.completedFuture(plan);
    }

    public CompletionStage<Snapshot> executeConfirmed(Proposal proposal) {
        assertFalse(Platform.isFxApplicationThread());
        assertSame(plan, proposal);
        selected = proposal.pluginId();
        attempts.incrementAndGet();
        return CompletableFuture.failedFuture(new IllegalStateException("private-path"));
    }

    public CompletionStage<Snapshot> reconcile(String id) {
        assertFalse(Platform.isFxApplicationThread());
        assertEquals(selected, id);
        status = reads.incrementAndGet() == 1 ? Status.UNKNOWN : Status.CONFIRMED;
        return snapshot();
    }
}
