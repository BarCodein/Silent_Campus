package org.quietcampus.core;

import org.quietcampus.core.SyncScheduler.Result;
import org.quietcampus.core.SyncScheduler.Stop;
import org.quietcampus.domain.SourceKey;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** 每个授权来源共用一个实例。只合并补拉信号，不保存或转发信号携带的内容。 */
public final class SourceRefresh implements AutoCloseable {
    private static final class Request {
        final CompletableFuture<Result> completion = new CompletableFuture<>();
        final CompletionStage<Result> view = completion.minimalCompletionStage();
        Runnable cancel;

        void complete(Result result, Throwable failure) {
            if (failure == null) {
                completion.complete(result);
            } else {
                completion.completeExceptionally(failure);
            }
        }
    }

    private final SyncScheduler scheduler;
    private final SourceKey source;
    private final SyncScheduler.Limits limits;
    private Request running;
    private Request pending;
    private boolean closed;

    public SourceRefresh(SyncScheduler scheduler, SourceKey source, SyncScheduler.Limits limits) {
        this.scheduler = Objects.requireNonNull(scheduler);
        this.source = Objects.requireNonNull(source);
        this.limits = Objects.requireNonNull(limits);
    }

    /**
     * 空闲时立即启动。当前轮运行期间的所有请求共用一个后续阶段。
     * 仅 CURRENT 自动交接。其他调用方占用来源、容量已满或已关闭时，返回异常阶段。
     */
    public synchronized CompletionStage<Result> request() {
        if (closed) {
            return CompletableFuture.failedStage(new IllegalStateException("Refresh closed"));
        }
        if (running == null) {
            var first = new Request();
            start(first);
            return first.view;
        }
        if (pending == null) {
            pending = new Request();
        }
        return pending.view;
    }

    // 调用时已持有本实例的锁。注册轮次和交接均与 close 互斥。
    private void start(Request request) {
        running = request;
        CompletionStage<Result> outcome;
        try {
            var started = scheduler.startOwned(source, limits);
            request.cancel = started.cancel();
            if (closed) {
                request.cancel.run();
            }
            outcome = started.result();
        } catch (RuntimeException rejected) {
            outcome = CompletableFuture.failedStage(rejected);
        }
        // 已完成的阶段也异步处理，避免极快的连续交接形成递归。
        outcome.whenCompleteAsync((result, failure) -> finish(request, result, failure), Thread::startVirtualThread);
    }

    private void finish(Request request, Result result, Throwable failure) {
        Request next;
        boolean handoff;
        synchronized (this) {
            next = pending;
            pending = null;
            handoff = next != null && failure == null && result.stop() == Stop.CURRENT;
            running = null;
            if (handoff) {
                start(next);
            }
        }

        // 先交接，再通知本轮调用者。任何完成回调都可能重入、关闭或等待另一个阶段。
        if (next != null && !handoff) {
            Thread.startVirtualThread(() -> next.complete(result, failure));
        }
        request.complete(result, failure);
    }

    /** 仅停止本实例的轮次，调度器仍由宿主管理。尚未启动的请求返回零页 CANCELLED。 */
    @Override
    public void close() {
        Runnable cancel;
        Request queued;
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            cancel = running == null ? null : running.cancel;
            queued = pending;
            running = null;
            pending = null;
        }
        if (cancel != null) {
            cancel.run();
        }
        if (queued != null) {
            var cancelled = new Result(Stop.CANCELLED, 0, 0, Optional.empty());
            queued.completion.completeAsync(() -> cancelled, Thread::startVirtualThread);
        }
    }
}
