package org.quietcampus.core;

import org.quietcampus.api.ActionOutput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import static org.quietcampus.api.ActionOutput.Outcome;
import static org.quietcampus.api.ActionOutput.Request;
import static org.quietcampus.core.ActionJournal.Entry;
import static org.quietcampus.core.ActionJournal.Status;
import static org.quietcampus.core.ActionJournal.Status.*;
import static org.quietcampus.core.TaskStore.Snapshot;

/**
 * 仅供模拟输出插件使用。必须由宿主在用户确认整条命令后调用 authorize。
 * 每次授权只绑定一个不可变请求与任务快照，不存在消息或模型到执行的自动路径。
 * 所有仓储、插件及核实回执的调用均应由宿主安排在后台。
 */
public final class ActionCommands {
    /** 宿主提供的独立只读回执查询，不能重新执行请求。 */
    @FunctionalInterface
    public interface ReceiptLookup {
        Optional<Receipt> find(UUID operationId) throws InterruptedException;
    }

    public record Receipt(UUID operationId, ItemKey target, String action, Outcome outcome) {
        public Receipt {
            Objects.requireNonNull(operationId);
            Objects.requireNonNull(target);
            Objects.requireNonNull(action);
            Objects.requireNonNull(outcome);
        }

        @Override
        public String toString() {
            return "Receipt[outcome=" + outcome + "]";
        }
    }

    /** 仅本实例有效的一次性授权，禁止序列化或写入日志。 */
    public static final class Grant {
        private final Object issuer;
        private final Snapshot expected;
        private final Request request;
        private final Instant expiresAt;
        private final long epoch;
        private boolean revoked;
        private boolean dispatched;

        private Grant(Object issuer, Snapshot expected, Request request, Instant expiresAt, long epoch) {
            this.issuer = issuer;
            this.expected = expected;
            this.request = request;
            this.expiresAt = expiresAt;
            this.epoch = epoch;
        }

        @Override
        public String toString() {
            return "Grant[redacted]";
        }
    }

    private final Object issuer = new Object();
    private final PluginCatalog catalog;
    private final TaskStore tasks;
    private final ActionJournal journal;
    private final Clock clock;
    private final Map<SourceKey, Set<String>> allowed;
    private final ReceiptLookup receipts;

    /** 默认拒绝所有写操作。 */
    public ActionCommands(PluginCatalog catalog, TaskStore tasks, ActionJournal journal, Clock clock) {
        this(catalog, tasks, journal, clock, Map.of(), id -> Optional.empty());
    }

    public ActionCommands(PluginCatalog catalog, TaskStore tasks, ActionJournal journal, Clock clock,
                          Map<SourceKey, Set<String>> allowlist, ReceiptLookup receipts) {
        this.catalog = Objects.requireNonNull(catalog);
        this.tasks = Objects.requireNonNull(tasks);
        this.journal = Objects.requireNonNull(journal);
        this.clock = Objects.requireNonNull(clock);
        var copy = new HashMap<SourceKey, Set<String>>();
        allowlist.forEach((source, actions) -> copy.put(source, Set.copyOf(actions)));
        this.allowed = Map.copyOf(copy);
        this.receipts = Objects.requireNonNull(receipts);
    }

    public Grant authorize(Snapshot expected, Request request, Instant expiresAt) {
        Objects.requireNonNull(expected);
        Objects.requireNonNull(request);
        Objects.requireNonNull(expiresAt);
        var binding = output(request.target(), request.action());
        var grant = new Grant(issuer, expected, request, expiresAt, binding.epoch());
        check(grant);
        return grant;
    }

    /** 返回 true 表示派发前已撤权。已进入插件调用的操作只能核实结果，无法假定已撤回。 */
    public boolean revoke(Grant grant) {
        requireIssuer(grant);
        synchronized (grant) {
            grant.revoked = true;
            return !grant.dispatched;
        }
    }

    /** 同一操作号的重复调用返回已有状态。其他操作号占用了相同目标动作时拒绝。 */
    public Entry execute(Grant grant) throws InterruptedException {
        requireIssuer(grant);
        check(grant);
        interrupted();
        Request request = grant.request;
        Entry pending = pending(grant);
        if (!journal.reserve(pending)) {
            var previous = journal.find(request.operationId()).orElseThrow(ActionCommands::conflict);
            if (!previous.operationId().equals(pending.operationId()) || !previous.binding().equals(pending.binding())
                    || !previous.effectKey().equals(pending.effectKey())) throw conflict();
            return previous;
        }
        ActionOutput plugin;
        try {
            if (!journal.find(request.operationId()).filter(pending::equals).isPresent()) throw conflict();
            check(grant);
            synchronized (grant) {
                interrupted();
                if (grant.dispatched) throw conflict();
                plugin = liveGrant(grant).plugin();
                grant.dispatched = true;
            }
        } catch (InterruptedException | RuntimeException stopped) {
            transition(pending, NOT_SENT);
            throw stopped;
        }

        Status result;
        try {
            var reported = plugin.execute(request);
            interrupted();
            result = reported == null || reported == Outcome.UNKNOWN
                    ? UNKNOWN : verify(pending, Optional.of(reported));
            interrupted();
        } catch (InterruptedException stopped) {
            try {
                transition(pending, UNKNOWN);
            } finally {
                Thread.currentThread().interrupt();
            }
            throw new InterruptedException("Action interrupted after dispatch");
        } catch (RuntimeException failure) {
            result = UNKNOWN;
        }
        // 记录结果失败时保留 PENDING，绝不能再次进入插件。
        return transition(pending, result);
    }

    /** 进程重启后可按操作号独立核实。没有匹配终态回执时保留占位，不释放防重约束。 */
    public Entry reconcile(UUID operationId) throws InterruptedException {
        var entry = journal.find(operationId).orElseThrow(ActionCommands::conflict);
        if (!entry.operationId().equals(operationId)) throw conflict();
        if (entry.status() != PENDING && entry.status() != UNKNOWN) return entry;
        interrupted();
        Status verified;
        try {
            verified = verify(entry, Optional.empty());
            interrupted();
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new InterruptedException("Receipt lookup interrupted");
        } catch (RuntimeException failure) {
            return entry;
        }
        return verified == UNKNOWN ? entry : transition(entry, verified);
    }

    private Status verify(Entry pending, Optional<Outcome> reported) throws InterruptedException {
        var result = receipts.find(pending.operationId());
        if (result.isEmpty()) return UNKNOWN;
        var receipt = result.get();
        if (!pending.operationId().equals(receipt.operationId())
                || !pending.effectKey().equals(effect(receipt.target(), receipt.action()))
                || reported.isPresent() && reported.get() != receipt.outcome()) return UNKNOWN;
        output(receipt.target(), receipt.action());
        return switch (receipt.outcome()) {
            case CONFIRMED -> CONFIRMED;
            case REJECTED -> REJECTED;
            case UNKNOWN -> UNKNOWN;
        };
    }

    private Entry transition(Entry expected, Status next) {
        var result = journal.transition(expected, next);
        if (!expected.transition(next).equals(result)) throw conflict();
        return result;
    }

    private void check(Grant grant) {
        var task = grant.expected.task();
        var request = grant.request;
        if (task.status() != Task.Status.OPEN || task.handler() != Task.Handler.AGENT_CANDIDATE
                || !task.evidence().contains(request.target())) throw denied();
        var binding = liveGrant(grant);
        boolean supported;
        try {
            supported = binding.plugin().supportedActions().contains(request.action());
        } catch (RuntimeException failure) {
            throw denied();
        }
        if (!supported) throw denied();
        if (!tasks.find(task.id()).filter(grant.expected::equals).isPresent()) throw conflict();
        liveGrant(grant);
    }

    private PluginCatalog.DemoOutput liveGrant(Grant grant) {
        synchronized (grant) {
            var now = clock.instant();
            if (grant.revoked || !now.isBefore(grant.expiresAt)
                    || grant.expected.task().dueAt().filter(due -> !due.isAfter(now)).isPresent()) throw denied();
            var binding = output(grant.request.target(), grant.request.action());
            if (binding.epoch() != grant.epoch) throw denied();
            return binding;
        }
    }

    private PluginCatalog.DemoOutput output(ItemKey target, String action) {
        if (!allowed.getOrDefault(target.source(), Set.of()).contains(action)) throw denied();
        return catalog.demoOutput(target.source().pluginId());
    }

    private void requireIssuer(Grant grant) {
        if (Objects.requireNonNull(grant).issuer != issuer) throw denied();
    }

    private static Entry pending(Grant grant) {
        var request = grant.request;
        var task = grant.expected.task();
        var effect = effect(request.target(), request.action());
        var fields = new ArrayList<>(List.of("command-v1", request.operationId().toString(), effect.toString(),
                task.id().toString(), Long.toString(grant.expected.version()), TaskFacts.digestFields(task).toString()));
        new TreeMap<>(request.parameters()).forEach((key, value) -> {
            fields.add(key);
            fields.add(value);
        });
        return new Entry(request.operationId(), effect, TaskFacts.digest(fields.toArray(String[]::new)), PENDING);
    }

    private static UUID effect(ItemKey target, String action) {
        return TaskFacts.digest("effect-v1", TaskFacts.key(target).toString(), action);
    }

    private static void interrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Action interrupted");
    }

    private static SecurityException denied() {
        return new SecurityException("Action not authorized");
    }

    private static ConcurrentModificationException conflict() {
        return new ConcurrentModificationException("Task or action record changed");
    }
}
