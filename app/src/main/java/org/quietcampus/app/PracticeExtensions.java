package org.quietcampus.app;

import javafx.application.Platform;
import org.quietcampus.app.extensions.ExtensionDemo;
import org.quietcampus.desktop.WorkspaceExtensions;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** The window invokes this one-session adapter on its background queue. */
final class PracticeExtensions implements WorkspaceExtensions, AutoCloseable {
    private final Path directory;
    private final PersonalVault.Protection protection;
    private final Clock clock;
    private ExtensionDemo.Review inspected;
    private Review selected;
    private ExtensionDemo demo;
    private ExtensionDemo.Proposal pending;
    private Proposal prompt;
    private boolean closed;

    PracticeExtensions(Path directory, PersonalVault.Protection protection, Clock clock) {
        this.directory = Objects.requireNonNull(directory);
        this.protection = Objects.requireNonNull(protection);
        this.clock = Objects.requireNonNull(clock);
    }

    private synchronized <T> CompletionStage<T> invoke(Callable<T> operation) {
        if (closed || Platform.isFxApplicationThread()) {
            return CompletableFuture.failedStage(new IllegalStateException("Unavailable extension session"));
        }
        try {
            return CompletableFuture.completedStage(operation.call());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return CompletableFuture.failedStage(interrupted);
        } catch (Exception | LinkageError failure) {
            return CompletableFuture.failedStage(failure);
        }
    }

    @Override public CompletionStage<Review> inspect(Path jar) {
        return invoke(() -> {
            if (demo != null) throw new IllegalStateException("An extension is already open");
            selected = null;
            inspected = null;
            var file = ExtensionDemo.inspect(jar);
            selected = new Review(file.fileName(), file.sha256(), file.bytes());
            inspected = file;
            return selected;
        });
    }

    @Override public CompletionStage<Snapshot> openConfirmed(Review review) {
        return invoke(() -> {
            // Identical bytes or filenames do not authorize replacing a later selection.
            if (selected == null || selected != review || demo != null) {
                throw new IllegalStateException("Review this file again");
            }
            var file = inspected;
            selected = null;
            inspected = null;
            var key = PracticeKey.obtain(directory, protection);
            demo = ExtensionDemo.openConfirmed(file, directory, key, clock);
            return convert(demo.snapshot());
        });
    }

    private ExtensionDemo opened() {
        if (demo == null) throw new IllegalStateException("No confirmed extension");
        return demo;
    }

    private static Snapshot convert(ExtensionDemo.Snapshot value) {
        return new Snapshot(value.providers().stream().map(p -> new Provider(
                p.id(), p.input(), p.output(), p.items(), p.operationId(), p.status())).toList());
    }

    private void discardProposal() {
        prompt = null;
        pending = null;
    }

    @Override public CompletionStage<Snapshot> snapshot() {
        return invoke(() -> {
            discardProposal();
            return convert(opened().snapshot());
        });
    }

    @Override public CompletionStage<Snapshot> sync() {
        return invoke(() -> {
            discardProposal();
            return convert(opened().sync());
        });
    }

    @Override public CompletionStage<Proposal> prepare(String pluginId) {
        return invoke(() -> {
            discardProposal();
            pending = opened().prepare(pluginId);
            prompt = new Proposal(pending.pluginId(), pending.action(), pending.target(),
                    pending.operationId(), pending.expiresAt());
            return prompt;
        });
    }

    @Override public CompletionStage<Snapshot> executeConfirmed(Proposal proposal) {
        return invoke(() -> {
            if (prompt == null || proposal != prompt) throw new IllegalStateException("Stale proposal");
            var action = pending;
            discardProposal();
            if (!clock.instant().isBefore(action.expiresAt())) throw new IllegalStateException("Expired proposal");
            return convert(opened().executeConfirmed(action));
        });
    }

    @Override public CompletionStage<Snapshot> reconcile(String pluginId) {
        return invoke(() -> {
            discardProposal();
            return convert(opened().reconcile(pluginId));
        });
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        selected = null;
        inspected = null;
        discardProposal();
        if (demo != null) demo.close();
    }
}
