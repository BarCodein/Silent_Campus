package org.quietcampus.app;

import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizInput;
import org.quietcampus.api.QuizRehearsal;
import org.quietcampus.core.ActionCommands;
import org.quietcampus.core.AssignmentExchange;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.yuketang.InMemoryQuizRehearsal;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Explicit, network-free exercise of the input and output contracts. No ServiceLoader entry. */
final class PracticeCampus implements PullInput, QuizInput, ActionOutput, SubmissionPreparation.Port {
    static final SourceKey SOURCE = new SourceKey("practice.course", "demo", "physics");
    // This provider declares all stems, choices and assignment bodies to be visible HTML fragments.
    private static final String REQUIREMENT = "<p>一辆<strong>小车</strong>以每秒 3 米的恒定速度行驶 4 秒，求路程。</p>";
    private final List<RawItem> items;
    private final Map<UUID, Form> prepared = new ConcurrentHashMap<>();
    private final Map<UUID, ActionCommands.Receipt> accepted = new ConcurrentHashMap<>();
    private final AtomicInteger reads = new AtomicInteger();

    private interface Readback {
        boolean matches() throws InputFailure, InterruptedException;
    }
    private record Form(RawItem item, Readback readback, Runnable check) {}

    PracticeCampus(Clock clock) {
        this(clock.instant(), true);
    }

    PracticeCampus(java.time.Instant now, boolean timed) {
        items = List.of("quiz", "assignment", "manual").stream().map(id ->
                new RawItem(new ItemKey(SOURCE, id), 1, id.equals("assignment")
                        ? RawItem.Kind.ASSIGNMENT : RawItem.Kind.QUIZ,
                        id.equals("assignment") ? "匀速运动作业" : "课堂测验", "", now,
                        timed ? Optional.of(now.plusSeconds(120)) : Optional.empty(), RawItem.Progress.OPEN)).toList();
    }

    @Override public String id() { return SOURCE.pluginId(); }
    @Override public int apiMajor() { return API_MAJOR; }
    @Override public Origin origin() { return Origin.DEMO; }
    @Override public Set<String> supportedActions() { return Set.of("offline.quiz", "offline.assignment"); }

    @Override public Page pull(SourceKey source, Optional<String> cursor) {
        if (!SOURCE.equals(source)) throw new IllegalArgumentException();
        return new Page(items, Optional.of("first"), false);
    }

    @Override public Target target(RawItem item) {
        if (!items.contains(item) || item.kind() != RawItem.Kind.QUIZ) throw new IllegalArgumentException();
        return new Target(item.key(), item.revision(), "exercise-1");
    }

    @Override public Sheet read(Target target) {
        if (!target.equals(target(items.getFirst()))) throw new IllegalArgumentException();
        reads.incrementAndGet();
        return new Sheet(target, List.of(new Question("speed", Kind.SINGLE,
                "<p>速度恒为 2 m/s，经过 3 s 的路程是？</p>",
                List.of(new Choice("distance-5", "<span>5 m</span>"),
                        new Choice("distance-6", "<a href='https://fixture.invalid/'>6 m</a>"))),
                new Question("time", Kind.FILL, "一分钟有多少秒？", List.of())));
    }

    @Override public String requirements(RawItem item) {
        if (!item.equals(items.get(1))) throw new IllegalArgumentException();
        reads.incrementAndGet();
        return REQUIREMENT;
    }

    @Override public BackgroundTasks.Preparation quiz(UUID operation, QuizDraft draft, Runnable guard) {
        return stage(operation, new Form(items.getFirst(), () -> {
            var current = read(draft.source().target());
            if (!draft.matches(current)) return false;
            var counts = QuizRehearsal.checked(new InMemoryQuizRehearsal(current), draft);
            return counts.untouched() == 0 && counts.filled() == current.questions().size();
        }, guard));
    }

    @Override public BackgroundTasks.Preparation assignment(UUID operation, RawItem item, String original,
                                                            AssignmentExchange.Result draft, Runnable guard) {
        return stage(operation, new Form(item, () -> {
            if (draft.needsReview() || !requirements(item).equals(original)) return false;
            // Model the platform's single answer field and length limit, including truncation.
            var field = new StringBuilder();
            field.append(draft.body(), 0, Math.min(4096, draft.body().length()));
            return draft.body().contentEquals(field);
        }, guard));
    }

    private BackgroundTasks.Preparation stage(UUID operation, Form form) {
        if (prepared.putIfAbsent(operation, form) != null) throw new IllegalStateException();
        return () -> prepared.remove(operation, form);
    }

    @Override public Outcome execute(Request request) throws InterruptedException {
        var form = prepared.remove(request.operationId());
        if (form == null || !form.item().key().equals(request.target())
                || !request.action().equals(DelegationStore.action(form.item().kind()))) {
            throw new IllegalArgumentException();
        }
        Outcome outcome;
        try {
            form.check().run();
            boolean valid = form.readback().matches();
            form.check().run();
            outcome = valid ? Outcome.CONFIRMED : Outcome.REJECTED;
        } catch (InputFailure | SecurityException failure) {
            outcome = Outcome.REJECTED;
        }
        var receipt = new ActionCommands.Receipt(request.operationId(), request.target(), request.action(), outcome);
        if (accepted.putIfAbsent(request.operationId(), receipt) != null) throw new IllegalStateException();
        return outcome;
    }

    Optional<ActionCommands.Receipt> lookup(UUID id) { return Optional.ofNullable(accepted.get(id)); }
    int reads() { return reads.get(); }
    int confirmed() { return (int) accepted.values().stream().filter(r -> r.outcome() == Outcome.CONFIRMED).count(); }
}
