package org.quietcampus.core;

import org.quietcampus.domain.RawItem;

import java.time.Clock;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/** 用同一时刻、同一条输入试算配置差异。只返回可解释的本地判断，不写库、不通知、不调用建议或输出端。 */
public final class RuleTrial {
    public enum Change { CATEGORY, DELIVERY, HANDLER, TASK, DEADLINE, REASONS }

    public record Comparison(MessageDecision current, MessageDecision proposed, Set<Change> changes) {
        public Comparison {
            Objects.requireNonNull(current);
            Objects.requireNonNull(proposed);
            changes = Set.copyOf(changes);
        }

        @Override
        public String toString() {
            return "RuleComparison[changes=" + changes + "]";
        }
    }

    private final Clock clock;
    private final RuleSettings current;

    public RuleTrial(Clock clock, RuleSettings current) {
        this.clock = Objects.requireNonNull(clock);
        this.current = Objects.requireNonNull(current);
    }

    public Comparison compare(RawItem item, MessageContext context, RuleSettings proposed) {
        var fixed = Clock.fixed(clock.instant(), clock.getZone());
        var before = new CampusRules(fixed, current).evaluate(item, context);
        var after = new CampusRules(fixed, proposed).evaluate(item, context);
        var changes = EnumSet.noneOf(Change.class);
        if (before.category() != after.category()) changes.add(Change.CATEGORY);
        if (before.delivery() != after.delivery()) changes.add(Change.DELIVERY);
        if (before.handler() != after.handler()) changes.add(Change.HANDLER);
        if (before.createTask() != after.createTask()) changes.add(Change.TASK);
        if (!before.deadline().equals(after.deadline())) changes.add(Change.DEADLINE);
        if (!before.reasons().equals(after.reasons())) changes.add(Change.REASONS);
        return new Comparison(before, after, changes);
    }
}
