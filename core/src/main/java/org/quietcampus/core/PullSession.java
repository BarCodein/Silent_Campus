package org.quietcampus.core;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** 从读取首个检查点到本轮结束一直占用来源。只中断插件和退避，避免打断存储事务。 */
final class PullSession implements AutoCloseable {
    private final PluginCatalog owner;
    private final SourceKey source;
    private final PullInput input;
    private final Clock clock;
    private final Set<String> visited = new HashSet<>();
    private Instant deadline;
    private ScheduledFuture<?> alarm;
    private Thread interruptible;
    private boolean cancelled;
    private boolean timedOut;
    private boolean retryNext;
    private int retries;

    PullSession(PluginCatalog owner, SourceKey source, PullInput input, Clock clock) {
        this.owner = owner;
        this.source = source;
        this.input = input;
        this.clock = clock;
    }

    SourceKey source() {
        return source;
    }

    void retryNext() {
        retryNext = true;
    }

    int retries() {
        return retries;
    }

    PullInput.Page pull(Optional<String> cursor) throws InterruptedException, InputFailure {
        cursor.ifPresent(visited::add);
        beginPull();
        try {
            return input.pull(source, cursor);
        } catch (RuntimeException malformed) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        } finally {
            endInterruptible();
        }
    }

    private synchronized void beginPull() throws InterruptedException {
        beginInterruptible();
        // 退避结束后仍可能在重读检查点时取消，只计算实际进入插件的重试。
        if (retryNext) {
            retries++;
            retryNext = false;
        }
    }

    boolean loops(PullInput.Page page) {
        return page.hasMore() && page.nextCursor().filter(visited::contains).isPresent();
    }

    /** 调度启动时设置一次。单页入口没有自动超时。 */
    void limit(ScheduledExecutorService timer, Duration duration, Runnable reportBlocked) {
        deadline = clock.instant().plus(duration);
        alarm = timer.schedule(() -> timeout(reportBlocked), duration.toNanos(), TimeUnit.NANOSECONDS);
    }

    Duration remaining() {
        // 业务时钟可模拟推进。即使它暂停或回拨，仍以计时器的剩余时长封顶。
        Duration wallTime = Duration.between(clock.instant(), deadline);
        Duration realTime = Duration.ofNanos(alarm.getDelay(TimeUnit.NANOSECONDS));
        return wallTime.compareTo(realTime) < 0 ? wallTime : realTime;
    }

    synchronized void check() throws InterruptedException {
        if (!cancelled && !timedOut && alarm != null && !remaining().isPositive()) {
            timedOut = true;
        }
        if (Thread.interrupted() || cancelled || timedOut) {
            throw new InterruptedException("Pull stopped");
        }
    }

    synchronized void beginInterruptible() throws InterruptedException {
        check();
        interruptible = Thread.currentThread();
    }

    synchronized void endInterruptible() {
        interruptible = null;
    }

    synchronized void cancel() {
        if (!cancelled && !timedOut) {
            cancelled = true;
            interruptWorker();
        }
    }

    private synchronized void timeout(Runnable reportBlocked) {
        if (!cancelled) {
            timedOut = true;
            interruptWorker();
        }
        // 插件可能忽略中断。仅在确定尚未进入提交时提前报告，继续占用来源直至插件退出。
        if (interruptible != null) {
            reportBlocked.run();
        }
    }

    private void interruptWorker() {
        if (interruptible != null) {
            interruptible.interrupt();
        }
    }

    synchronized boolean cancelled() {
        return cancelled;
    }

    synchronized boolean timedOut() {
        return timedOut;
    }

    @Override
    public void close() {
        if (alarm != null) {
            alarm.cancel(false);
        }
        owner.release(this);
    }
}
