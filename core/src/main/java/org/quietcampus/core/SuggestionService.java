package org.quietcampus.core;

import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 可选建议边界。调用方显式授权来源并注入顾问，本模块不含外部客户端。
 * 只将本地筛选后的少量枚举和布尔值传出，禁止原始记录、时间、身份、正文和可执行文本。
 * 只读提示无法修改规则结论、任务或权限。建议调用可能阻塞，宿主应在后台设置时间预算。
 */
public final class SuggestionService implements AutoCloseable {
    public enum Hint { REVIEW_DEADLINE, CHECK_NOTICE, PREPARE_MATERIALS, REVIEW_MANUALLY }
    public enum Status {
        DISABLED, UNAUTHORIZED, FILTERED, ADVISED, UNAVAILABLE, INTERRUPTED,
        DUPLICATE, STALE, CONFLICT, CAPACITY, REVOKED
    }

    public record Features(MessageDecision.Category category, boolean urgent,
                           boolean hasDeadline, boolean uncertainDeadline) {}

    @FunctionalInterface
    public interface Advisor {
        Optional<Hint> suggest(Features features) throws Exception;
    }

    public record Result(MessageDecision local, Status status, Optional<Hint> hint) {
        public Result {
            Objects.requireNonNull(local);
            Objects.requireNonNull(status);
            Objects.requireNonNull(hint);
            if (hint.isPresent() != (status == Status.ADVISED)) {
                throw new IllegalArgumentException("Invalid suggestion result");
            }
        }

        @Override
        public String toString() {
            return "SuggestionResult[status=" + status + "]";
        }
    }

    private final CampusRules rules;
    private final Advisor advisor;
    private final int capacityPerSource;
    private final Map<SourceKey, Map<UUID, TaskFacts.Stamp>> authorized = new HashMap<>();
    private boolean enabled;

    /** 默认不授予任何来源的建议权限。 */
    public SuggestionService(CampusRules rules) {
        this(rules, Set.of(), features -> Optional.empty(), 1);
        enabled = false;
    }

    public SuggestionService(CampusRules rules, Set<SourceKey> authorizedSources,
                             Advisor advisor, int capacityPerSource) {
        this.rules = Objects.requireNonNull(rules);
        this.advisor = Objects.requireNonNull(advisor);
        if (capacityPerSource < 1) throw new IllegalArgumentException("Expected positive suggestion capacity");
        this.capacityPerSource = capacityPerSource;
        Set.copyOf(authorizedSources).forEach(source -> authorized.put(source, new HashMap<>()));
        enabled = true;
    }

    /**
     * 同一实例内每个来源键的每次修订至多请求一次。失败也不自动重试。
     * 达到容量时按本地规则处理，避免淘汰去重标记后重复请求。
     */
    public Result evaluate(RawItem item, MessageContext context) {
        var local = rules.evaluate(item, context);
        var source = item.key().source();
        if (!eligible(local, context)) {
            // 一条记录的新修订可能是撤回。旧建议即使已经在途也必须作废。
            synchronized (this) {
                var seen = authorized.get(source);
                if (seen != null) {
                    seen.computeIfPresent(TaskFacts.key(item.key()), (key, old) ->
                            item.revision() > old.revision() ? TaskFacts.Stamp.from(item) : old);
                }
            }
            return fallback(local, Status.FILTERED);
        }
        var key = TaskFacts.key(item.key());
        var stamp = TaskFacts.Stamp.from(item);
        synchronized (this) {
            if (!enabled) return fallback(local, Status.DISABLED);
            var seen = authorized.get(source);
            if (seen == null) return fallback(local, Status.UNAUTHORIZED);
            if (Thread.currentThread().isInterrupted()) return fallback(local, Status.INTERRUPTED);
            var previous = seen.get(key);
            if (previous != null) {
                if (previous.revision() > stamp.revision()) return fallback(local, Status.STALE);
                if (previous.revision() == stamp.revision()) {
                    return fallback(local, stamp.equals(previous) ? Status.DUPLICATE : Status.CONFLICT);
                }
            } else if (seen.size() >= capacityPerSource) {
                return fallback(local, Status.CAPACITY);
            }
            seen.put(key, stamp);
        }

        Optional<Hint> suggestion;
        try {
            suggestion = advisor.suggest(new Features(local.category(),
                    local.delivery() == MessageDecision.Delivery.URGENT,
                    local.dueAt().isPresent(), local.deadline().requiresConfirmation()));
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return fallback(local, Status.INTERRUPTED);
        } catch (Exception failure) {
            return fallback(local, Status.UNAVAILABLE);
        }
        synchronized (this) {
            if (Thread.currentThread().isInterrupted()) return fallback(local, Status.INTERRUPTED);
            var seen = authorized.get(source);
            if (!enabled || seen == null) return fallback(local, Status.REVOKED);
            if (!stamp.equals(seen.get(key))) return fallback(local, Status.STALE);
            if (suggestion == null || suggestion.isEmpty()) return fallback(local, Status.UNAVAILABLE);
            return new Result(local, Status.ADVISED, suggestion);
        }
    }

    /** 停止该来源后续送出，丢弃已在途的建议。不能收回调用前已经传出的匿名特征。 */
    public synchronized void revoke(SourceKey source) {
        authorized.remove(Objects.requireNonNull(source));
    }

    @Override
    public synchronized void close() {
        enabled = false;
        authorized.clear();
    }

    private static Result fallback(MessageDecision local, Status status) {
        return new Result(local, status, Optional.empty());
    }

    private static boolean eligible(MessageDecision local, MessageContext context) {
        if (local.delivery() == MessageDecision.Delivery.SILENT || context.privateChat()) return false;
        return switch (local.category()) {
            case NOTICE, ACTION, ASSIGNMENT -> true;
            default -> false;
        };
    }
}
