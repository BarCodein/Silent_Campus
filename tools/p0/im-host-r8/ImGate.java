package org.quietcampus.app;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static org.quietcampus.app.ImEvent.*;

/**
 * 单个合成回放周期。授权在构造时注入，每个平台仅一路。
 * 回调在同一锁内入队，close 返回后不能再投递。生产适配器不能直接接受外部自报的会话或 id。
 */
final class ImGate implements AutoCloseable {
    enum Result { ALERT, BASELINE, SEEN, SUPPRESSED, GAP, REVOKED, CLOSED, DENIED, STALE, UNKNOWN }
    record Grant(Channel channel, Set<Kind> kinds) {
        Grant {
            kinds = Set.copyOf(kinds);
            if (channel == null || kinds.isEmpty() || kinds.contains(Kind.UNKNOWN)) {
                throw new IllegalArgumentException("Invalid scope");
            }
        }
    }

    private static final class Stream {
        final Grant grant;
        final Set<String> observed = new HashSet<>();
        long session;
        long highest;
        boolean missing;
        boolean stopped;
        int reordered;

        Stream(Grant grant) { this.grant = grant; }

        Result classify(ImEvent input) {
            if (stopped) return Result.CLOSED;
            if (input.channel() != grant.channel()) return Result.DENIED;
            if (input.session() < session) return Result.STALE;
            if (input.session() > session) {
                missing = true;
                session = input.session();
                highest = 0;
                observed.clear();
            }
            if (input.seq() < highest) reordered++;
            // 乱序消息仍按 id 判断。缺口之前的重复快照不能用来证明已重连。
            if (input.event() == Event.BASELINE && missing && input.seq() <= highest) return Result.STALE;
            highest = Math.max(highest, input.seq());
            switch (input.event()) {
                case REVOKE, CLOSE -> {
                    stopped = true;
                    observed.clear();
                    return input.event() == Event.REVOKE ? Result.REVOKED : Result.CLOSED;
                }
                case GAP -> {
                    missing = true;
                    return Result.GAP;
                }
                default -> { }
            }
            // A tombstone, update or hidden preview must never become a late new alert.
            if (input.event() == Event.BASELINE) {
                missing = false;
                return Result.BASELINE;
            }
            boolean fresh = observed.add(input.id());
            if (missing) return Result.GAP;
            if (input.kind() == Kind.UNKNOWN) return Result.UNKNOWN;
            if (!grant.kinds().contains(input.kind())) return Result.DENIED;
            if (!fresh) return Result.SEEN;
            return input.event() == Event.ARRIVE ? Result.ALERT : Result.SUPPRESSED;
        }
    }

    private final Map<App, Stream> sources = new EnumMap<>(App.class);
    private final Consumer<ImEvent> signal;
    private boolean closed;

    ImGate(Map<App, Grant> scope, Consumer<ImEvent> signal) {
        scope.forEach((key, value) -> sources.put(key, new Stream(value)));
        this.signal = java.util.Objects.requireNonNull(signal);
    }

    synchronized Result receive(ImEvent input) {
        if (closed) return Result.CLOSED;
        var stream = sources.get(input.platform());
        if (stream == null) return Result.DENIED;
        Result result = stream.classify(input);
        if (result == Result.ALERT) {
            try {
                signal.accept(input);
            } catch (RuntimeException failure) {
                stream.missing = true;
                throw failure;
            }
        }
        return result;
    }

    synchronized int reordered(App platform) {
        return sources.get(platform).reordered;
    }

    @Override public synchronized void close() {
        closed = true;
        sources.clear();
    }
}
