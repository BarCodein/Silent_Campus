package org.quietcampus.app;

import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.SourceKey;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.quietcampus.desktop.WorkspaceCourses.*;

/** A cancellable request is registered before dispatch. No late answer survives cancellation. */
final class CourseRequests {
    @FunctionalInterface interface Read<T> { T fetch() throws InputFailure, InterruptedException; }

    private record Running(Optional<SourceKey> source, FutureTask<Void> task, Runnable cancel) {}
    private final ConcurrentHashMap<UUID, Running> pending = new ConcurrentHashMap<>();
    private final ExecutorService workers;
    private final CourseConnectorHost host;
    private boolean closed;

    CourseRequests(ExecutorService workers, CourseConnectorHost host) {
        this.workers = workers;
        this.host = host;
    }

    static Problem reason(InputFailure problem) {
        return switch (problem.reason()) {
            case INVALID_DATA -> Problem.MISMATCH;
            case LOGIN_REQUIRED -> Problem.LOGIN_REQUIRED;
            case UNAVAILABLE -> Problem.UNAVAILABLE;
        };
    }

    <T> CompletionStage<Result<T>> start(UUID id, Optional<SourceKey> source, Read<T> action) {
        return start(id, source, CourseConnectorHost.LIMIT, action);
    }

    synchronized <T> CompletionStage<Result<T>> start(UUID id, Optional<SourceKey> source,
                                                      java.time.Duration timeout, Read<T> action) {
        if (closed || pending.size() >= 2 || pending.containsKey(id)) {
            return CompletableFuture.completedStage(Result.failed(Problem.UNAVAILABLE));
        }
        var receipt = new CompletableFuture<Result<T>>();
        var work = new FutureTask<Void>(() -> {
            try {
                var value = action.fetch();
                if (!receipt.complete(Result.ok(value))) host.cancel(id);
            } catch (MissingPreview inactive) {
                receipt.complete(Result.failed(Problem.NO_PREVIEW));
            } catch (InputFailure failure) {
                receipt.complete(Result.failed(reason(failure)));
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                receipt.complete(Result.failed(Problem.CANCELLED));
            } catch (RuntimeException | LinkageError badPage) {
                receipt.complete(Result.failed(Problem.UNAVAILABLE));
            }
            return null;
        });
        var request = new Running(source, work, () -> receipt.complete(Result.failed(Problem.CANCELLED)));
        pending.put(id, request);
        receipt.orTimeout(timeout.toSeconds() + 1, TimeUnit.SECONDS)
                .whenComplete((value, error) -> {
                    pending.remove(id, request);
                    if (error != null) {
                        work.cancel(true);
                        host.cancel(id);
                    }
                });
        workers.execute(work);
        return receipt.exceptionally(error -> Result.failed(Problem.UNAVAILABLE)).minimalCompletionStage();
    }

    void cancel(UUID id) {
        var call = pending.remove(id);
        if (call != null) {
            call.cancel().run();
            call.task().cancel(true);
        }
        host.cancel(id);
    }

    void cancelSource(SourceKey source) {
        pending.forEach((id, call) -> {
            if (call.source().filter(source::equals).isPresent()) cancel(id);
        });
    }

    synchronized void cancelAll() {
        closed = true;
        pending.keySet().forEach(this::cancel);
    }

    static final class MissingPreview extends IllegalStateException {}
}
