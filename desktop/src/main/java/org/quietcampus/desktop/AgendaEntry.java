package org.quietcampus.desktop;

import org.quietcampus.core.MessageDecision;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

/** 来源记录与本地任务共用展示字段，绝不由一方推断另一方的进度。 */
record AgendaEntry(String title, String kind, String progress, String nextStep, Optional<Instant> due,
                   Optional<Instant> observed, List<ItemKey> evidence, boolean closed, boolean confirm,
                   Task.Urgency urgency, String searchText, Optional<Task> task, Optional<MessageFlags> flags,
                   String preview, String origin, boolean lessonLog) {

    enum Rank {
        URGENT("紧急", "urgent"),
        TODAY("今日截止", "urgent"),
        OVERDUE("已过截止", "urgent"),
        REVIEW("待确认", "review"),
        UPCOMING("待办", "accent"),
        BRIEFING("简报", "neutral"),
        CLOSED("已结束", "neutral"),
        SILENT("静默", "neutral");

        final String label;
        final String style;

        Rank(String label, String style) {
            this.label = label;
            this.style = style;
        }
    }

    AgendaEntry {
        evidence = List.copyOf(evidence);
    }

    private static String kindOf(RawItem item) {
        return switch (item.kind()) {
            case ASSIGNMENT -> "作业";
            case QUIZ -> "测验";
            case ANNOUNCEMENT -> "公告";
            case LESSON -> "课堂";
            case CHECK_IN -> "签到";
            case MESSAGE -> "消息";
            case OTHER -> "其他";
        };
    }

    static AgendaEntry from(RawItem item) {
        return from(item, Optional.empty(), SourceHealth.name(item.key().source()));
    }

    static AgendaEntry from(RawItem item, Optional<MessageFlags> flags, String sourceName) {
        var hint = flags.map(MessageFlags::card).orElse(MessageFlags.CardHint.NONE);
        String kind = switch (hint) {
            case NONE -> kindOf(item);
            case ATTENDANCE_SUMMARY -> "疑似群签到汇总";
            case MEMBER_RECEIPT -> "疑似成员签到回执";
        };
        String next = switch (hint) {
            case NONE -> nextStep(item);
            case ATTENDANCE_SUMMARY -> "汇总可能已过期。请到原群确认是否需要签到，以及本人的签到结果。";
            case MEMBER_RECEIPT -> "这可能是其他成员的签到记录。请到原群核对本人的签到结果。";
        };
        boolean log = item.kind() == RawItem.Kind.LESSON && item.progress() == RawItem.Progress.UNKNOWN
                && item.dueAt().isEmpty();
        String progress = switch (item.progress()) {
            case UNKNOWN -> log ? "仅供回顾" : "进度未知";
            case OPEN -> "待处理";
            case DONE -> "已完成";
        };
        String search = String.join("\n", item.title(), item.body(), kind, progress,
                sourceName).toLowerCase(Locale.ROOT);
        var urgency = flags.map(value -> switch (value.delivery()) {
            case URGENT -> Task.Urgency.URGENT;
            case BRIEFING -> Task.Urgency.BRIEFING;
            case SILENT -> Task.Urgency.UNASSESSED;
        }).orElse(item.progress() == RawItem.Progress.UNKNOWN && item.dueAt().isEmpty()
                ? Task.Urgency.BRIEFING : Task.Urgency.UNASSESSED);
        String summary = hint == MessageFlags.CardHint.NONE ? preview(item.title(), List.of(item)) : next;
        return new AgendaEntry(item.title(), kind, progress, next, item.dueAt(),
                flags.filter(MessageFlags::conversationRule).flatMap(MessageFlags::sentAt).or(() -> Optional.of(item.observedAt())),
                List.of(item.key()), item.progress() == RawItem.Progress.DONE, false,
                urgency, search, Optional.empty(), flags, summary, sourceName, log);
    }

    /** 仅供主窗口列表使用。把泛称标题下的正文折成单行，不用预览替代原文检索。 */
    private static String preview(String title, List<RawItem> records) {
        String label = title.strip();
        if (label.length() > 20 || !(label.endsWith("消息") || label.endsWith("卡片")
                || label.endsWith("图片") || label.endsWith("文件") || label.endsWith("通知")
                || label.equals("公告") || label.equals("其他"))) {
            return "";
        }
        var latest = records.stream().filter(item -> !item.body().isBlank() && !item.body().strip().equals(label))
                .max(java.util.Comparator.comparing(RawItem::observedAt).thenComparingLong(RawItem::revision));
        if (latest.isEmpty()) {
            return "";
        }
        var body = latest.orElseThrow().body();
        var text = new StringBuilder();
        boolean space = false;
        for (int i = 0; i < body.length();) {
            int point = body.codePointAt(i);
            i += Character.charCount(point);
            if (Character.isWhitespace(point) || Character.isSpaceChar(point) || Character.isISOControl(point)
                    || Character.getType(point) == Character.FORMAT) {
                space = !text.isEmpty();
                continue;
            }
            if (text.length() >= 96) {
                text.append('…');
                break;
            }
            if (space) {
                text.append(' ');
                space = false;
            }
            text.appendCodePoint(point);
        }
        return text.toString();
    }

    private static String nextStep(RawItem item) {
        return switch (item.progress()) {
            case DONE -> "来源已标记完成，可查阅原文。";
            case UNKNOWN -> item.dueAt().isPresent()
                    ? "先在原平台确认进度，再决定是否需要处理。"
                    : "阅读原文，确认是否需要跟进。";
            case OPEN -> switch (item.kind()) {
                case ASSIGNMENT -> "核对作业要求，完成后到原平台提交。";
                case QUIZ -> "到原平台完成测验，并确认提交结果。";
                case CHECK_IN -> "到原平台核对签到要求和签到结果。";
                case LESSON -> "核对上课时间和地点，按要求参加。";
                default -> "阅读原文，到原平台确认处理要求。";
            };
        };
    }

    static AgendaEntry from(Task task, List<RawItem> records) {
        return from(task, records, SourceHealth::name);
    }

    static AgendaEntry from(Task task, List<RawItem> records, Function<SourceKey, String> names) {
        String progress = switch (task.status()) {
            case OPEN -> "待处理";
            case NEEDS_CONFIRMATION -> "待确认";
            case COMPLETED -> "已完成";
            case CANCELLED -> "已取消";
        };
        String next = switch (task.status()) {
            case NEEDS_CONFIRMATION -> "核对任务信息和各条来源的截止时间，再确认安排。";
            case OPEN -> openTaskStep(task, records);
            case COMPLETED -> "本地任务已完成，来源进度单独显示。";
            case CANCELLED -> "本地任务已取消，原平台的安排请另行核对。";
        };
        var search = new StringBuilder(task.title()).append("\n本地任务\n").append(progress);
        task.evidence().forEach(key -> search.append('\n').append(names.apply(key.source())));
        records.forEach(item -> search.append('\n').append(kindOf(item))
                .append('\n').append(item.title()).append('\n').append(item.body()));
        return new AgendaEntry(task.title(), "本地任务", progress, next, task.dueAt(), Optional.empty(),
                task.evidence(), task.status() == Task.Status.COMPLETED || task.status() == Task.Status.CANCELLED,
                task.status() == Task.Status.NEEDS_CONFIRMATION, task.urgency(),
                search.toString().toLowerCase(Locale.ROOT), Optional.of(task), Optional.empty(),
                preview(task.title(), records), task.evidence().isEmpty()
                        ? "手动创建" : names.apply(task.evidence().getFirst().source()), false);
    }

    private static String openTaskStep(Task task, List<RawItem> records) {
        if (task.handler() == Task.Handler.AGENT_CANDIDATE) {
            return "可考虑委托，仍需本人确认处理方式。";
        }
        if (task.evidence().size() == 1 && records.size() == 1) {
            return nextStep(records.getFirst());
        }
        return "按任务要求自行处理，完成后核对结果。";
    }

    boolean localTask() {
        return task.isPresent();
    }

    boolean silent() {
        return flags.filter(value -> value.delivery() == MessageDecision.Delivery.SILENT).isPresent();
    }

    boolean sameIdentity(AgendaEntry other) {
        if (other == null || localTask() != other.localTask()) {
            return false;
        }
        return localTask() ? task.get().id().equals(other.task.get().id()) : evidence.equals(other.evidence);
    }

    boolean matches(String[] terms, ZonedDateTime now) {
        for (String term : terms) {
            if (!searchText.contains(term) && !rank(now).label.contains(term)) {
                return false;
            }
        }
        return true;
    }

    String source() {
        return evidence.size() <= 1 ? origin : origin + " 等 " + evidence.size() + " 条依据";
    }

    Rank rank(ZonedDateTime now) {
        if (closed) {
            return Rank.CLOSED;
        }
        if (silent()) {
            return Rank.SILENT;
        }
        if (due.isPresent() && !due.get().isAfter(now.toInstant())) {
            return Rank.OVERDUE;
        }
        if (urgency == Task.Urgency.URGENT) {
            return Rank.URGENT;
        }
        if (due.isPresent() && due.get().atZone(now.getZone()).toLocalDate().equals(now.toLocalDate())) {
            return Rank.TODAY;
        }
        if (confirm) {
            return Rank.REVIEW;
        }
        return urgency == Task.Urgency.BRIEFING ? Rank.BRIEFING : Rank.UPCOMING;
    }

    boolean inToday(ZonedDateTime now) {
        if (closed || silent()) {
            return false;
        }
        if (urgency == Task.Urgency.URGENT || confirm) {
            return true;
        }
        if (due.isPresent()) {
            return due.get().atZone(now.getZone()).toLocalDate().isBefore(now.toLocalDate().plusDays(3));
        }
        return localTask() || rank(now) != Rank.BRIEFING
                || observed.filter(time -> time.atZone(now.getZone()).toLocalDate().equals(now.toLocalDate())).isPresent();
    }

    boolean conversation() { return flags.filter(MessageFlags::conversationRule).isPresent(); }
    boolean hasSentTime() { return conversation() && flags.flatMap(MessageFlags::sentAt).isPresent(); }

    String reason(ZonedDateTime now) {
        return switch (rank(now)) {
            case OVERDUE -> "截止时间已过，请核对实际进度和补交安排。";
            case URGENT -> localTask() ? "本地任务已标记为紧急。" : "本地规则将此消息列为紧急。";
            case SILENT -> "本地规则已静默此记录，仍可在收件箱查阅。";
            case TODAY -> "今天截止，优先核对进度和剩余时间。";
            case REVIEW -> "任务信息有待确认。";
            case UPCOMING -> due.isPresent() ? "已列出截止时间，可提前安排。" : "仍待处理，尚无明确截止时间。";
            case BRIEFING -> localTask() ? "本地任务已列入简报。"
                    : flags.isPresent() ? "本地规则将此消息列入简报。" : "未提供截止时间，进度尚不明确。";
            case CLOSED -> localTask() ? "本地任务已结束。" : "来源已标记完成。";
        };
    }

    @Override
    public String toString() {
        return "AgendaEntry[kind=" + kind + "]";
    }
}
