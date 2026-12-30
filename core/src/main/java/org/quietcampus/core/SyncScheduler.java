package org.quietcampus.core;

import org.quietcampus.domain.SourceKey;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;

/** 每次 start 补拉一轮。来源占用贯穿分页和退避，不在调用线程读写存储。 */
public final class SyncScheduler implements AutoCloseable {
    private static final int DEFAULT_MAX_ACTIVE_SOURCES = 8;
    private static final Executor WORKERS = task -> Thread.ofVirtual().name("sync-pull").start(task);

    public record Limits(int maxPages, Duration maxDuration, int maxRetries,
                         Duration initialBackoff, Duration maxBackoff) {
        public Limits {
            if (maxPages < 1 || maxRetries < 0 || !maxDuration.isPositive()
                    || !initialBackoff.isPositive() || maxBackoff.compareTo(initialBackoff) < 0
                    || maxDuration.compareTo(Duration.ofNanos(Long.MAX_VALUE)) > 0) {
                throw new IllegalArgumentException("Invalid sync limits");
            }
        }
    }

    public enum Stop { CURRENT, PAGE_LIMIT, TIME_LIMIT, RETRY_LIMIT, LOGIN_REQUIRED, INVALID_DATA, CANCELLED }

    /** pages 只计已提交的成功页。lastCommit 为空表示本轮没有写入，不能据此推断来源状态。 */
    public record Result(Stop stop, int pages, int retries, Optional<SourceState> lastCommit) {}

    /** 仅工作线程更新。在可中断区间内，取消或超时后不会再提交，计时器可安全读取进度。 */
    private static final class Progress {
        int pages;
        SourceState last;

        Result snapshot(Stop stop, PullSession session) {
            return new Result(stop, pages, session.retries(), Optional.ofNullable(last));
        }
    }

    @FunctionalInterface
    interface Sleeper {
        void sleep(Duration delay) throws InterruptedException;
    }

    private final SyncService service;
    private final int maxActiveSources;
    private final Sleeper sleeper;
    private final Map<SourceKey, PullSession> active = new HashMap<>();
    private final ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1,
            Thread.ofPlatform().daemon().name("sync-timeout").factory());
    private boolean closed;

    public SyncScheduler(SyncService service) {
        this(service, DEFAULT_MAX_ACTIVE_SOURCES);
    }

    /** 单个调度器同时保留的轮次上限，包含退避中及尚未退出的轮次。默认 8 个。 */
    public SyncScheduler(SyncService service, int maxActiveSources) {
        this(service, maxActiveSources, Thread::sleep);
    }

    SyncScheduler(SyncService service, Sleeper sleeper) {
        this(service, DEFAULT_MAX_ACTIVE_SOURCES, sleeper);
    }

    private SyncScheduler(SyncService service, int maxActiveSources, Sleeper sleeper) {
        if (maxActiveSources < 1) {
            throw new IllegalArgumentException("Invalid source limit");
        }
        this.service = Objects.requireNonNull(service);
        this.maxActiveSources = maxActiveSources;
        this.sleeper = Objects.requireNonNull(sleeper);
        timer.setRemoveOnCancelPolicy(true);
    }

    /**
     * 同一目录中的重复来源直接拒绝。存储异常、外部中断通过返回值异常完成。
     * 容量用尽时抛出 RejectedExecutionException，不积压待执行的来源。
     * 主动停止用 cancel(source)。到期时若仍阻塞在插件，将先报告停止，来源在插件退出后才可重用。
     */
    public CompletionStage<Result> start(SourceKey source, Limits limits) {
        return startOwned(source, limits).result();
    }

    /** 取消句柄绑定这一轮，避免旧请求误停已接手同一来源的其他调用方。 */
    record Started(CompletionStage<Result> result, Runnable cancel) {}

    synchronized Started startOwned(SourceKey source, Limits limits) {
        if (closed) {
            throw new IllegalStateException("Scheduler closed");
        }
        Objects.requireNonNull(source);
        Objects.requireNonNull(limits);
        if (active.size() >= maxActiveSources && !active.containsKey(source)) {
            throw new RejectedExecutionException("Active source limit reached");
        }
        var session = service.open(source);
        active.put(source, session);
        try {
            var result = new CompletableFuture<Result>();
            var progress = new Progress();
            // 禁止在计时器线程或锁内执行宿主的阶段回调。
            session.limit(timer, limits.maxDuration(), () -> result.completeAsync(() ->
                    progress.snapshot(session.cancelled() ? Stop.CANCELLED : Stop.TIME_LIMIT, session), WORKERS));
            WORKERS.execute(() -> {
                try {
                    result.complete(run(session, limits, progress));
                } catch (Throwable failure) {
                    result.completeExceptionally(failure);
                }
            });
            return new Started(result.minimalCompletionStage(), session::cancel);
        } catch (RuntimeException | Error failure) {
            release(session);
            throw failure;
        }
    }

    public synchronized void cancel(SourceKey source) {
        var session = active.get(source);
        if (session != null) {
            session.cancel();
        }
    }

    /** 不等待插件退出。关闭存储前应在后台等待各轮完成。目录的生命周期由宿主管理。 */
    @Override
    public synchronized void close() {
        if (!closed) {
            closed = true;
            active.values().forEach(PullSession::cancel);
            // 保留仍卡在插件里的轮次的到期信号。正常退出会立即撤销对应计时器。
            timer.shutdown();
        }
    }

    private synchronized void release(PullSession session) {
        active.remove(session.source(), session);
        session.close();
    }

    private Result run(PullSession session, Limits limits, Progress progress) throws InterruptedException {
        Duration delay = limits.initialBackoff();
        Stop stop = null;
        try {
            while (stop == null) {
                progress.last = service.pullOnce(session);
                switch (progress.last.status()) {
                    case MORE, CURRENT -> {
                        progress.pages++;
                        delay = limits.initialBackoff();
                        if (progress.last.status() == SourceState.Status.CURRENT) {
                            stop = Stop.CURRENT;
                        } else if (progress.pages == limits.maxPages()) {
                            stop = Stop.PAGE_LIMIT;
                        }
                    }
                    case UNAVAILABLE -> {
                        if (session.retries() == limits.maxRetries()) {
                            stop = Stop.RETRY_LIMIT;
                        } else {
                            backoff(session, delay);
                            session.retryNext();
                            delay = delay.compareTo(limits.maxBackoff().dividedBy(2)) > 0
                                    ? limits.maxBackoff() : delay.multipliedBy(2);
                        }
                    }
                    case LOGIN_REQUIRED -> stop = Stop.LOGIN_REQUIRED;
                    case INVALID_DATA -> stop = Stop.INVALID_DATA;
                    case NEVER -> throw new IllegalStateException("Missing commit status");
                }
            }
        } catch (InterruptedException stopped) {
            if (session.timedOut()) {
                stop = Stop.TIME_LIMIT;
            } else if (session.cancelled()) {
                stop = Stop.CANCELLED;
            } else {
                throw stopped;
            }
        } finally {
            release(session);
        }
        return progress.snapshot(stop, session);
    }

    private void backoff(PullSession session, Duration delay) throws InterruptedException {
        session.beginInterruptible();
        try {
            Duration remaining = session.remaining();
            if (remaining.isPositive()) {
                sleeper.sleep(remaining.compareTo(delay) < 0 ? remaining : delay);
            }
        } finally {
            session.endInterruptible();
        }
        session.check();
    }
}
