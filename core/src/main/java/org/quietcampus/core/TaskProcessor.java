package org.quietcampus.core;

import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static org.quietcampus.core.TaskFacts.*;
import static org.quietcampus.core.TaskStore.Snapshot;
import static org.quietcampus.domain.Task.Status.*;

/**
 * 一个用户的一个任务仓储共用一个实例。在后台线程按已提交的收件箱记录调用。
 * 只有同时提供可信课程、任务映射才跨来源合并。任务写入成功后才推进证据和人工决议。
 * 各方法同步，不持有数据库事务跨越方法调用。并发冲突上抛，禁止盲目覆盖。
 */
public final class TaskProcessor {
    public record FollowUp(Snapshot snapshot, boolean created, boolean editable) {
        public FollowUp {
            Objects.requireNonNull(snapshot);
        }
    }

    private final TaskStore store;
    private final CampusRules rules;
    private final ProcessorState state;

    public TaskProcessor(TaskStore store, CampusRules rules) {
        this(store, rules, new ProcessorState());
    }

    /** 恢复本用户、本仓储配套的状态。无状态首次使用双参构造，损坏的状态不能当空状态。 */
    public TaskProcessor(TaskStore store, CampusRules rules, String state) {
        this(store, rules, ProcessorState.restore(Objects.requireNonNull(state)));
    }

    private TaskProcessor(TaskStore store, CampusRules rules, ProcessorState state) {
        this.store = Objects.requireNonNull(store);
        this.rules = Objects.requireNonNull(rules);
        this.state = state;
    }

    /** 只在内存中生成不透明状态。宿主如需落盘，须另行加密并按用户隔离。 */
    public synchronized String exportState() {
        return state.export();
    }

    /**
     * 更换规则前，对已经展示的各来源记录建立即时提醒水位。可分来源多次调用，不会降低旧水位。
     * 不改既有任务和消息判断，也不取消已领取的提醒。随后须导出状态并与新设置配套保存。
     */
    public synchronized void suppressHistory(Collection<RawItem> displayed) {
        for (var item : List.copyOf(displayed)) {
            state.suppress(key(item.key()), item.revision());
        }
    }

    /**
     * 只用于判断能否因规则命中而新建即时提醒。仍须检查分类、任务状态、时效和宿主防重回执。
     * 独立的到期计划不受此水位影响。
     */
    public synchronized boolean allowsImmediate(RawItem item) {
        var key = key(item.key());
        if (historySuppressed(item)) return false;
        UUID owner = state.owners.get(key);
        if (owner == null) {
            Stamp inactive = state.inactive.get(key);
            return inactive == null || item.revision() > inactive.revision();
        }
        var fact = state.tasks.get(owner).facts().get(key);
        return item.revision() > fact.stamp().revision()
                || item.revision() == fact.stamp().revision()
                && (fact.state() == State.ACTIVE || fact.state() == State.MANUAL);
    }

    /** Explicit history barrier only, independent of whether an automatic task is still open. */
    public synchronized boolean historySuppressed(RawItem item) {
        return item.revision() <= state.quietThrough.getOrDefault(key(item.key()), -1L);
    }

    /**
     * 同修订只接受 observedAt 变化。重放可重新评估消息，但不会重复改写任务或推送。
     * 证据修订号变化而任务内容相同时 changed 为 false，宿主仍应保存最新状态。
     */
    public synchronized ProcessingResult process(RawItem item, MessageContext context) {
        return process(item, context, true);
    }

    /**
     * 为已提交的收件箱重建显示分类，仍处理新记录和新修订。
     * 已知修订只校验映射、修订号及内容摘要，重算规则，不逐条读取任务或推断任务现状。
     * 仅限与任务库配套的处理器状态。需要核实任务是否存在或取得当前快照时使用 process。
     */
    public synchronized MessageDecision project(RawItem item, MessageContext context) {
        return process(item, context, false).decision();
    }

    private ProcessingResult process(RawItem item, MessageContext context, boolean requireSnapshot) {
        var decision = rules.evaluate(item, context);
        var key = key(item.key());
        var trustedId = trusted(context);
        var owner = state.owners.get(key);
        if (owner != null && trustedId.isPresent() && !owner.equals(trustedId.get())) {
            throw conflict();
        }
        UUID id = owner != null ? owner : trustedId.orElse(key);
        var history = state.tasks.get(id);
        if (owner == null && !decision.createTask() && !state.inactive.containsKey(key)) {
            switch (decision.category()) {
                case FILTERED, MESSAGE, NOTICE -> { return ignored(decision); }
                default -> { }
            }
        }
        var stamp = Stamp.from(item);
        if (owner != null && !stamp.supersedes(history.facts().get(key).stamp())) {
            if (!requireSnapshot) return ignored(decision);
            var current = store.find(id);
            checkCurrent(history, current.orElseThrow(TaskProcessor::conflict));
            return new ProcessingResult(decision, current, false, candidates(history.facts().values()));
        }
        if (manual(history)) {
            // 人工跟进只追踪原证据修订，不能通过消息编辑改写用户标题、期限或完成决定。
            if (owner == null) throw conflict();
            var current = store.find(id).orElseThrow(TaskProcessor::conflict);
            checkCurrent(history, current);
            state.remember(id, History.of(current, Optional.empty(), Map.of(key, Fact.manual(stamp))));
            return new ProcessingResult(decision, Optional.of(current), false, List.of());
        }
        var fact = Fact.from(stamp, decision);
        if (owner == null && !stamp.supersedes(state.inactive.get(key))) {
            return ignored(decision);
        }
        if (owner == null && !decision.createTask()
                && (history == null || fact.state() == State.UNCLEAR)) {
            if (fact.state() != State.UNCLEAR || state.inactive.containsKey(key)) {
                state.retire(key, stamp);
            }
            return ignored(decision);
        }

        var current = store.find(id);
        var facts = history == null ? new HashMap<UUID, Fact>() : new HashMap<>(history.facts());
        facts.put(key, fact);
        var resolution = history == null ? Optional.<Resolution>empty() : history.resolution();
        var existing = current.map(Snapshot::task);
        var evidence = new ArrayList<>(existing.map(Task::evidence).orElse(List.of()));
        if (!evidence.contains(item.key())) evidence.add(item.key());
        String title = existing.map(Task::title).orElse(item.title());
        if (evidence.getFirst().equals(item.key()) && decision.createTask()) {
            title = item.title();
        }
        boolean completed = existing.filter(task -> task.status() == COMPLETED).isPresent();
        var desired = combine(id, title, evidence, facts.values(), resolution, completed);

        // 完整结果已存在时允许恢复刚写入但尚未导出状态的一次更新。不能接管未知证据。
        boolean same = existing.filter(desired::equals).isPresent();
        if (same && evidence.size() == facts.size() && evidence.stream().allMatch(e -> facts.containsKey(key(e)))
                && current.get().version() == (history == null ? 1 : history.version() + 1)) {
            state.remember(id, History.of(current.get(), resolution, facts));
            return new ProcessingResult(decision, current, false, candidates(facts.values()));
        }
        if (history != null) {
            checkCurrent(history, current.orElseThrow(TaskProcessor::conflict));
        } else if (current.isPresent()) {
            throw conflict();
        }
        var saved = same ? current.get() : save(desired, current.map(Snapshot::version).orElse(0L));
        state.remember(id, History.of(saved, resolution, facts));
        return new ProcessingResult(decision, Optional.of(saved), !same, candidates(facts.values()));
    }

    /** 供确认界面展示当前有效证据中的全部精确时刻，人工选择不删除来源候选。 */
    public synchronized List<Instant> deadlineCandidates(UUID id) {
        var history = state.tasks.get(Objects.requireNonNull(id));
        return history == null ? List.of() : candidates(history.facts().values());
    }

    /**
     * 对当前已提交且已投影的消息创建单一人工跟进。重复请求返回原任务。
     * 已有自动任务不能改为人工跟进。调用方应核对当前收件箱修订并在返回后保存处理器状态。
     */
    public synchronized FollowUp followUp(RawItem item, MessageContext context, String title, Optional<Instant> dueAt) {
        Objects.requireNonNull(item);
        Objects.requireNonNull(context);
        Objects.requireNonNull(dueAt);
        String label = title.strip();
        if (label.isEmpty()) throw new IllegalArgumentException("Missing follow-up title");
        var key = key(item.key());
        var mapped = trusted(context);
        var owner = state.owners.get(key);
        if (owner != null && mapped.isPresent() && !owner.equals(mapped.get())) throw conflict();
        var id = owner != null ? owner : mapped.orElse(key);
        var history = state.tasks.get(id);
        var stamp = Stamp.from(item);
        var existing = store.find(id);
        if (owner != null) {
            var recorded = history.facts().get(key).stamp();
            if (stamp.supersedes(recorded) || stamp.revision() < recorded.revision()) throw conflict();
            var snapshot = existing.orElseThrow(TaskProcessor::conflict);
            checkCurrent(history, snapshot);
            if (!snapshot.task().evidence().contains(item.key())) throw conflict();
            return new FollowUp(snapshot, false, isFollowUp(snapshot.task()));
        }
        if (history != null || !stamp.supersedes(state.inactive.get(key))) throw conflict();
        if (existing.isPresent()) {
            // 如果处理器状态丢失，即使内容恰好相同也不据此认领编辑权限。
            if (!existing.get().task().evidence().contains(item.key())) throw conflict();
            return new FollowUp(existing.get(), false, false);
        }
        var desired = new Task(id, label, dueAt, OPEN, Task.Urgency.BRIEFING, Task.Handler.HUMAN, List.of(item.key()));
        var saved = save(desired, 0);
        state.remember(id, History.of(saved, Optional.empty(), Map.of(key, Fact.manual(stamp))));
        return new FollowUp(saved, true, true);
    }

    /** 供宿主判断是否显示人工跟进编辑入口。写入时仍会核对当前快照。 */
    public synchronized boolean isFollowUp(Task task) {
        var history = state.tasks.get(task.id());
        return manual(history) && task.evidence().size() == 1 && (task.status() == OPEN || task.status() == COMPLETED)
                && history.facts().containsKey(key(task.evidence().getFirst())) && history.fields().equals(digestFields(task));
    }

    /** 只改本实例登记的人工跟进的标题和截止，证据、状态和处理权限保持不变。 */
    public synchronized Snapshot editFollowUp(Snapshot expected, String title, Optional<Instant> dueAt) {
        var task = expected.task();
        var history = state.tasks.get(task.id());
        if (!manual(history)) throw new IllegalArgumentException("Expected a message follow-up");
        var desired = new Task(task.id(), title.strip(), dueAt, task.status(),
                task.urgency(), task.handler(), task.evidence());
        var current = store.find(task.id()).orElseThrow(TaskProcessor::conflict);
        boolean retry = current.version() == expected.version() + 1 && current.task().equals(desired);
        if (retry && current.version() == history.version() && isFollowUp(current.task())) return current;
        checkCurrent(history, expected);
        if (!isFollowUp(task)) throw conflict();
        Snapshot saved;
        if (current.equals(expected)) {
            saved = current.task().equals(desired) ? current : save(desired, current.version());
        } else if (retry) {
            saved = current;
        } else {
            throw conflict();
        }
        state.remember(task.id(), History.of(saved, Optional.empty(), history.facts()));
        return saved;
    }

    private static boolean manual(History history) {
        return history != null && history.facts().size() == 1
                && history.facts().values().iterator().next().state() == State.MANUAL;
    }

    /**
     * 仅修改显示过的待确认快照。空值是明确选择无截止。新证据到达后保留人工选择。
     * @throws ConcurrentModificationException 快照失效、状态与仓储不配套或发生竞争写入
     */
    public synchronized Snapshot resolve(Snapshot expected, Optional<Instant> dueAt) {
        var task = Objects.requireNonNull(expected).task();
        Objects.requireNonNull(dueAt);
        if (task.status() != NEEDS_CONFIRMATION) {
            throw new IllegalArgumentException("Expected a task awaiting confirmation");
        }
        var history = state.tasks.get(task.id());
        if (history == null) throw conflict();
        var desired = new Task(task.id(), task.title(), dueAt, OPEN,
                task.urgency(), Task.Handler.HUMAN, task.evidence());
        var current = store.find(task.id()).orElseThrow(TaskProcessor::conflict);
        var resolution = Optional.of(new Resolution(dueAt));
        if (current.version() == expected.version() + 1 && current.task().equals(desired)
                && history.version() == current.version() && history.resolution().equals(resolution)) {
            return current;
        }
        checkCurrent(history, expected);
        Snapshot saved;
        if (current.equals(expected)) {
            saved = save(desired, current.version());
        } else if (current.version() == expected.version() + 1 && current.task().equals(desired)) {
            saved = current;
        } else {
            throw conflict();
        }
        state.remember(task.id(), History.of(saved, resolution, history.facts()));
        return saved;
    }

    private Snapshot save(Task task, long version) {
        var saved = store.save(task, version);
        if (!task.equals(saved.task()) || saved.version() != version + 1) throw conflict();
        return saved;
    }

    private static void checkCurrent(History history, Snapshot current) {
        var status = current.task().status();
        boolean localChange = (status == OPEN || status == COMPLETED)
                && (history.status() == OPEN || history.status() == COMPLETED);
        if (!history.fields().equals(digestFields(current.task())) || current.version() < history.version()
                || (current.version() == history.version() ? status != history.status() : !localChange)) {
            throw conflict();
        }
    }

    private static ProcessingResult ignored(MessageDecision decision) {
        return new ProcessingResult(decision, Optional.empty(), false, List.of());
    }

    private static ConcurrentModificationException conflict() {
        return new ConcurrentModificationException("Task, mapping or processor state changed");
    }
}
