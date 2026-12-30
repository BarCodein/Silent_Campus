package org.quietcampus.core;

import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.PushInput;
import org.quietcampus.api.QuizInput;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/** 只加载已信任的类路径。注册不授予写入权限。 */
public final class PluginCatalog implements AutoCloseable {
    public record Capabilities(CampusPlugin.Origin origin, boolean pull, boolean push,
                               boolean output, boolean enabled, boolean quizInput) {
        public Capabilities(CampusPlugin.Origin origin, boolean pull, boolean push, boolean output, boolean enabled) {
            this(origin, pull, push, output, enabled, false);
        }
    }

    record Entry(String id, CampusPlugin plugin, CampusPlugin.Origin origin) {}
    record DemoOutput(ActionOutput plugin, long epoch) {}

    private final Map<String, Entry> plugins;
    private final Set<String> enabled = new HashSet<>();
    private final Map<String, Long> epochs = new HashMap<>();
    private final Set<SourceKey> readingQuiz = new HashSet<>();
    private final Map<SourceKey, PullSession> pulls = new HashMap<>();
    private final Map<SourceKey, CompletableFuture<Void>> releaseSignals = new HashMap<>();
    private final Set<ManagedSubscription> subscriptions = new HashSet<>();
    private boolean closed;

    public static PluginCatalog discover() {
        return new PluginCatalog(ServiceLoader.load(CampusPlugin.class));
    }

    public PluginCatalog(Iterable<CampusPlugin> providers) {
        var byId = new HashMap<String, Entry>();
        for (CampusPlugin plugin : providers) {
            var entry = inspect(plugin);
            if (byId.putIfAbsent(entry.id(), entry) != null) {
                throw new IllegalArgumentException("Duplicate plugin id");
            }
            if (entry.origin() == CampusPlugin.Origin.DEMO) {
                enabled.add(entry.id());
            }
        }
        plugins = Map.copyOf(byId);
    }

    /** 显式加载的扩展即使标注 DEMO 也不自动启用。 */
    PluginCatalog(Map<String, Entry> extensions) {
        plugins = Map.copyOf(extensions);
    }

    static Entry inspect(CampusPlugin plugin) {
        String id = plugin.id();
        var origin = plugin.origin();
        if (id == null || !id.matches("[a-z][a-z0-9.-]{0,63}") || origin == null
                || plugin.apiMajor() != CampusPlugin.API_MAJOR) {
            throw new IllegalArgumentException("Invalid or incompatible plugin");
        }
        if (!(plugin instanceof PullInput || plugin instanceof PushInput || plugin instanceof ActionOutput
                || plugin instanceof QuizInput)) {
            throw new IllegalArgumentException("Plugin declares no capability");
        }
        return new Entry(id, plugin, origin);
    }

    public Set<String> ids() {
        return plugins.keySet();
    }

    /** 独立快照。只检查接口，不调用输出端，也不暴露插件实例。 */
    public synchronized Map<String, Capabilities> capabilities() {
        var result = new HashMap<String, Capabilities>();
        plugins.forEach((id, entry) -> result.put(id, new Capabilities(entry.origin(),
                entry.plugin() instanceof PullInput, entry.plugin() instanceof PushInput,
                entry.plugin() instanceof ActionOutput, enabled.contains(id), entry.plugin() instanceof QuizInput)));
        return Map.copyOf(result);
    }

    /** 仅开启插件。宿主仍须逐一选择已授权的来源。 */
    public synchronized void enable(String id) {
        requireKnown(id);
        if (closed) {
            throw new IllegalStateException("Catalog closed");
        }
        enabled.add(id);
    }

    public void disable(String id) {
        requireKnown(id);
        stop(Set.of(id), false);
    }

    @Override
    public void close() {
        stop(ids(), true);
    }

    private Entry requireKnown(String id) {
        var entry = plugins.get(id);
        if (entry == null) {
            throw new IllegalArgumentException("Unknown plugin");
        }
        return entry;
    }

    private void requireEnabled(String id) {
        if (!enabled.contains(id)) {
            throw new IllegalStateException("Plugin disabled");
        }
    }

    synchronized PullInput requirePull(String id, CampusPlugin.Origin origin) {
        var entry = requireKnown(id);
        if (!(entry.plugin() instanceof PullInput input) || entry.origin() != origin) {
            throw new IllegalArgumentException("Pull unavailable for this source and mode");
        }
        requireEnabled(id);
        return input;
    }

    /** 禁用后再启用也不能复用旧授权。输出能力只交给模块内的模拟命令服务。 */
    synchronized DemoOutput demoOutput(String id) {
        var entry = plugins.get(id);
        if (entry == null || !enabled.contains(id) || entry.origin() != CampusPlugin.Origin.DEMO
                || !(entry.plugin() instanceof ActionOutput output)) {
            throw new SecurityException("Demo output unavailable");
        }
        return new DemoOutput(output, epochs.getOrDefault(id, 0L));
    }

    /** Caller selects an authorized target first. No implicit read from the background scheduler. */
    public QuizReview readQuiz(QuizInput.Target target, CampusPlugin.Origin origin)
            throws InputFailure, InterruptedException {
        var source = target.item().source();
        var id = source.pluginId();
        var entry = requireKnown(id);
        if (entry.origin() != origin || !(entry.plugin() instanceof QuizInput input)) {
            throw new IllegalArgumentException("Quiz input unavailable in this mode");
        }
        long epoch;
        synchronized (this) {
            requireEnabled(id);
            if (Thread.interrupted()) throw new InterruptedException();
            if (pulls.containsKey(source) || !readingQuiz.add(source)) throw new IllegalStateException("Source busy");
            epoch = epochs.getOrDefault(id, 0L);
        }
        try {
            QuizReview review;
            try {
                var sheet = input.read(target);
                if (sheet == null || !target.equals(sheet.target())) {
                    throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                }
                review = new QuizReview(sheet);
            } catch (RuntimeException invalid) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            synchronized (this) {
                if (Thread.interrupted() || epoch != epochs.getOrDefault(id, 0L) || !enabled.contains(id)) {
                    throw new InterruptedException("Quiz input no longer active");
                }
                return review;
            }
        } finally {
            synchronized (this) {
                readingQuiz.remove(source);
                notifyReleased(source);
            }
        }
    }

    /** 单页和调度入口共享同一个来源占用表，取消后仍等旧调用退出才可重入。 */
    synchronized PullSession openPull(SourceKey source, CampusPlugin.Origin mode, Clock clock) {
        var input = requirePull(source.pluginId(), mode);
        if (pulls.containsKey(source) || readingQuiz.contains(source)) {
            throw new IllegalStateException("Source busy");
        }
        var session = new PullSession(this, source, input, clock);
        pulls.put(source, session);
        return session;
    }

    /**
     * 等待当前占用来源的拉取真正退出，适用于已报超时但插件尚未响应中断的情况。
     * 空闲时立即完成。仅通知本次释放，不为下一次拉取预留来源。
     */
    public synchronized CompletionStage<Void> whenReleased(SourceKey source) {
        Objects.requireNonNull(source);
        if (!pulls.containsKey(source) && !readingQuiz.contains(source)) {
            return CompletableFuture.completedStage(null);
        }
        return releaseSignals.computeIfAbsent(source, ignored -> new CompletableFuture<>()).minimalCompletionStage();
    }

    synchronized void release(PullSession session) {
        if (pulls.remove(session.source(), session)) {
            notifyReleased(session.source());
        }
    }

    private void notifyReleased(SourceKey source) {
        var signal = releaseSignals.remove(source);
        if (signal != null) signal.completeAsync(() -> null, Thread::startVirtualThread);
    }

    /** 只转发匹配来源的记录。关闭句柄或禁用插件后，旧回调不再被接纳。 */
    public PushInput.Subscription subscribe(SourceKey source, CampusPlugin.Origin mode,
                                            Consumer<RawItem> onItem, Consumer<InputFailure> onFailure)
            throws InputFailure, InterruptedException {
        Objects.requireNonNull(onItem);
        Objects.requireNonNull(onFailure);
        String id = source.pluginId();
        var entry = requireKnown(id);
        if (!(entry.plugin() instanceof PushInput input) || entry.origin() != mode) {
            throw new IllegalArgumentException("Push unavailable for this source and mode");
        }
        var handle = new ManagedSubscription(id);
        synchronized (this) {
            requireEnabled(id);
            if (Thread.interrupted()) {
                throw new InterruptedException("Subscription interrupted");
            }
            subscriptions.add(handle);
        }
        // 插件可能在 subscribe 返回之前同步投递、触发禁用，不能在目录锁内调用它。
        PushInput.Subscription delegate;
        try {
            delegate = input.subscribe(source, item -> {
                if (handle.active()) {
                    if (item == null || !source.equals(item.key().source())) {
                        onFailure.accept(new InputFailure(InputFailure.Reason.INVALID_DATA));
                    } else {
                        onItem.accept(item);
                    }
                }
            }, failure -> {
                if (handle.active()) {
                    onFailure.accept(failure != null ? failure : new InputFailure(InputFailure.Reason.INVALID_DATA));
                }
            });
            if (delegate == null) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
        } catch (InputFailure | InterruptedException | RuntimeException | Error failure) {
            handle.close();
            throw failure;
        }
        synchronized (this) {
            if (!Thread.interrupted() && subscriptions.contains(handle)) {
                handle.delegate = delegate;
                return handle;
            }
            subscriptions.remove(handle);
        }
        var stopped = new InterruptedException("Subscription stopped during setup");
        try {
            delegate.close();
        } catch (RuntimeException failure) {
            stopped.addSuppressed(failure);
        }
        throw stopped;
    }

    private void stop(Set<String> ids, boolean shutdown) {
        List<ManagedSubscription> removed;
        synchronized (this) {
            closed |= shutdown;
            enabled.removeAll(ids);
            ids.forEach(id -> epochs.merge(id, 1L, Long::sum));
            pulls.forEach((source, session) -> {
                if (ids.contains(source.pluginId())) {
                    session.cancel();
                }
            });
            removed = subscriptions.stream().filter(handle -> ids.contains(handle.id)).toList();
            subscriptions.removeAll(removed);
        }
        RuntimeException failure = null;
        for (var handle : removed) {
            try {
                handle.closeDelegate();
            } catch (RuntimeException error) {
                if (failure == null) {
                    failure = new IllegalStateException("Subscription cleanup failed");
                }
                failure.addSuppressed(error);
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private final class ManagedSubscription implements PushInput.Subscription {
        private final String id;
        private PushInput.Subscription delegate;

        ManagedSubscription(String id) {
            this.id = id;
        }

        boolean active() {
            synchronized (PluginCatalog.this) {
                return subscriptions.contains(this);
            }
        }

        @Override
        public void close() {
            synchronized (PluginCatalog.this) {
                if (!subscriptions.remove(this)) {
                    return;
                }
            }
            closeDelegate();
        }

        void closeDelegate() {
            var handle = delegate;
            delegate = null;
            if (handle != null) {
                handle.close();
            }
        }
    }
}
