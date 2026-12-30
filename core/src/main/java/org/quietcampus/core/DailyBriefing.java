package org.quietcampus.core;

import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** 只读、纯本地的今日简报。宿主传入当前授权范围内的已提交消息、用户标记及任务。 */
public final class DailyBriefing {
    public record Message(RawItem item, InboxMarks.Mark mark, boolean important) {
        public Message {
            if (!item.key().equals(mark.key()) || item.revision() != mark.revision()) {
                throw new ConcurrentModificationException("Message and inbox mark differ");
            }
        }

        /** 直接利用已有规则判断，不重复解析正文。 */
        public Message(RawItem item, InboxMarks.Mark mark, MessageContext context, MessageDecision decision) {
            this(item, mark, decision.delivery() != MessageDecision.Delivery.SILENT
                    && (context.privateChat() || context.mentioned() || context.teacher() || context.importantContact()
                    || decision.delivery() == MessageDecision.Delivery.URGENT));
        }

        @Override public String toString() { return "BriefingMessage[redacted]"; }
    }

    /** 标题和摘要仅供受保护的本地 UI，不能记录至日志或用于执行。 */
    public record Headline(ItemKey key, long revision, Instant observedAt, String title, String summary) {
        @Override public String toString() { return "Headline[redacted]"; }
    }

    public record Counts(int important, int today, int soon, int confirmation) {
        public int total() {
            return important + today + soon + confirmation;
        }
    }

    public record Report(LocalDate date, List<Headline> important, List<Task> today, List<Task> soon,
                         List<Task> confirmation) {
        public Report {
            Objects.requireNonNull(date);
            important = List.copyOf(important);
            today = List.copyOf(today);
            soon = List.copyOf(soon);
            confirmation = List.copyOf(confirmation);
        }

        public Counts counts() {
            return new Counts(important.size(), today.size(), soon.size(), confirmation.size());
        }

        /** 只有计数，不包含课程、标题或正文。 */
        public String summary() {
            return "未读重要消息 " + important.size() + " 条，今日到期 " + today.size()
                    + " 项，即将到期 " + soon.size() + " 项，待确认 " + confirmation.size() + " 项";
        }

        @Override public String toString() { return "DailyBriefing[" + counts() + "]"; }
    }

    private static final Comparator<Task> BY_DEADLINE = Comparator
            .comparing((Task task) -> task.dueAt().orElse(null), Comparator.nullsLast(Instant::compareTo))
            .thenComparing(task -> task.id().toString());

    private final Clock clock;
    private final Duration lookAhead;

    public DailyBriefing(Clock clock) {
        this(clock, Duration.ofHours(24));
    }

    public DailyBriefing(Clock clock, Duration lookAhead) {
        this.clock = Objects.requireNonNull(clock);
        if (!lookAhead.isPositive()) throw new IllegalArgumentException("Expected positive briefing horizon");
        this.lookAhead = lookAhead;
    }

    /**
     * 任务只出现一次，待确认优先，其次是今天（含今天已过时刻），再是窗口内的后续日期。
     * 无来源的本地任务照常参与。带证据的任务至少要有一条当前视图中的未归档证据。
     */
    public Report build(Collection<Message> messages, Collection<Task> tasks) {
        var now = clock.instant();
        var date = now.atZone(clock.getZone()).toLocalDate();
        var latest = new HashMap<ItemKey, Message>();
        for (var message : messages) latest.merge(message.item().key(), message, DailyBriefing::newer);
        var headlines = latest.values().stream()
                .filter(message -> message.important() && !message.mark().read() && !message.mark().archived())
                .map(Message::item)
                .sorted(Comparator.comparing(RawItem::observedAt).reversed()
                        .thenComparing(item -> item.key().source().pluginId())
                        .thenComparing(item -> item.key().source().account())
                        .thenComparing(item -> item.key().source().scope())
                        .thenComparing(item -> item.key().localId()))
                .map(item -> new Headline(item.key(), item.revision(), item.observedAt(),
                        preview(item.title(), 60), preview(item.body(), 100)))
                .toList();

        var seen = new HashMap<UUID, Task>();
        var today = new ArrayList<Task>();
        var soon = new ArrayList<Task>();
        var confirmation = new ArrayList<Task>();
        for (var task : tasks) {
            var prior = seen.putIfAbsent(task.id(), task);
            if (prior != null) {
                if (!prior.equals(task)) throw new ConcurrentModificationException("Inconsistent task snapshots");
                continue;
            }
            if (!visible(task, latest)) continue;
            if (task.status() == Task.Status.NEEDS_CONFIRMATION) {
                confirmation.add(task);
            } else if (task.status() == Task.Status.OPEN && task.dueAt().isPresent()) {
                var due = task.dueAt().get();
                if (date.equals(due.atZone(clock.getZone()).toLocalDate())) {
                    today.add(task);
                } else if (due.isAfter(now) && Duration.between(now, due).compareTo(lookAhead) <= 0) {
                    soon.add(task);
                }
            }
        }
        today.sort(BY_DEADLINE);
        soon.sort(BY_DEADLINE);
        confirmation.sort(BY_DEADLINE);
        return new Report(date, headlines, today, soon, confirmation);
    }

    private static boolean visible(Task task, Map<ItemKey, Message> latest) {
        if (task.evidence().isEmpty()) return true;
        for (var key : task.evidence()) {
            var row = latest.get(key);
            if (row != null && !row.mark().archived()) return true;
        }
        return false;
    }

    private static Message newer(Message left, Message right) {
        if (left.item().revision() != right.item().revision()) {
            return left.item().revision() > right.item().revision() ? left : right;
        }
        if (!TaskFacts.Stamp.from(left.item()).equals(TaskFacts.Stamp.from(right.item()))) {
            throw new RevisionConflictException();
        }
        if (left.mark().version() != right.mark().version()) {
            return left.mark().version() > right.mark().version() ? left : right;
        }
        if (!left.mark().equals(right.mark()) || left.important() != right.important()) {
            throw new ConcurrentModificationException("Inconsistent inbox marks");
        }
        return left.item().observedAt().isAfter(right.item().observedAt()) ? left : right;
    }

    private static String preview(String source, int limit) {
        var out = new StringBuilder();
        var points = source.codePoints().iterator();
        boolean space = false;
        int count = 0;
        while (points.hasNext()) {
            int point = points.nextInt();
            if (Character.isWhitespace(point) || Character.isSpaceChar(point) || Character.isISOControl(point)) {
                space = !out.isEmpty();
                continue;
            }
            if (Character.getType(point) == Character.FORMAT) continue;
            if (count + (space ? 2 : 1) > limit) {
                out.append('…');
                break;
            }
            if (space) {
                out.append(' ');
                count++;
                space = false;
            }
            out.appendCodePoint(point);
            count++;
        }
        return out.toString();
    }
}
