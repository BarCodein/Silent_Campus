package org.quietcampus.core;

import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.quietcampus.domain.Task.Status;

/** 仅保留聚合和重放必需的数据。对来源键、标题和原文只记摘要，不能从状态还原消息。 */
final class TaskFacts {
    private TaskFacts() {}

    enum State { ACTIVE, UNCLEAR, CANCELLED, EXPIRED, FINISHED, MANUAL }

    record Stamp(long revision, UUID fingerprint) {
        static Stamp from(RawItem item) {
            return new Stamp(item.revision(), digest("item", item.title(), item.body(), item.kind().name(),
                    item.progress().name(), item.dueAt().toString()));
        }

        boolean supersedes(Stamp previous) {
            if (previous == null) return true;
            if (revision == previous.revision && !fingerprint.equals(previous.fingerprint)) {
                throw new RevisionConflictException();
            }
            return revision > previous.revision;
        }
    }

    record Fact(Stamp stamp, State state, List<Instant> dates, boolean uncertain,
                boolean urgent, boolean candidate) {
        static Fact manual(Stamp stamp) {
            return new Fact(stamp, State.MANUAL, List.of(), false, false, false);
        }

        static Fact from(Stamp stamp, MessageDecision decision) {
            State state = switch (decision.category()) {
                case CANCELLED -> State.CANCELLED;
                case EXPIRED -> State.EXPIRED;
                case FINISHED -> State.FINISHED;
                default -> decision.createTask() ? State.ACTIVE : State.UNCLEAR;
            };
            return new Fact(stamp, state, decision.deadline().candidates(),
                    !decision.deadline().issues().isEmpty(),
                    decision.delivery() == MessageDecision.Delivery.URGENT,
                    decision.handler() == Task.Handler.AGENT_CANDIDATE);
        }
    }

    record Resolution(Optional<Instant> dueAt) {}

    record History(long version, UUID fields, Status status, Optional<Resolution> resolution,
                   Map<UUID, Fact> facts) {
        History {
            facts = Map.copyOf(facts);
        }

        static History of(TaskStore.Snapshot snapshot, Optional<Resolution> resolution, Map<UUID, Fact> facts) {
            return new History(snapshot.version(), digestFields(snapshot.task()), snapshot.task().status(), resolution, facts);
        }
    }

    static List<Instant> candidates(Collection<Fact> facts) {
        return facts.stream().filter(f -> f.state() == State.ACTIVE)
                .flatMap(f -> f.dates().stream()).distinct().sorted().toList();
    }

    static Task combine(UUID id, String title, List<ItemKey> evidence, Collection<Fact> facts,
                        Optional<Resolution> resolution, boolean completed) {
        var active = facts.stream().filter(f -> f.state() == State.ACTIVE).toList();
        var dates = candidates(active);
        boolean conflict = dates.size() > 1 || active.stream().anyMatch(Fact::uncertain)
                || !active.isEmpty() && active.size() != facts.size()
                || facts.stream().anyMatch(f -> f.state() == State.UNCLEAR);
        Status status;
        if (completed) {
            status = Status.COMPLETED;
        } else if (active.isEmpty() && !conflict) {
            // 只有所有证据都明确完成时才自动完成。失效与撤销不能作为完成凭据。
            status = facts.stream().allMatch(f -> f.state() == State.FINISHED)
                    ? Status.COMPLETED : Status.CANCELLED;
        } else {
            status = conflict && resolution.isEmpty() ? Status.NEEDS_CONFIRMATION : Status.OPEN;
        }
        Optional<Instant> due = resolution.isPresent() ? resolution.get().dueAt() : dates.stream().findFirst();
        boolean candidate = status == Status.OPEN && !active.isEmpty() && !conflict
                && active.stream().allMatch(Fact::candidate);
        boolean urgent = active.stream().anyMatch(Fact::urgent);
        return new Task(id, title, due, status, urgent ? Task.Urgency.URGENT : Task.Urgency.BRIEFING,
                candidate ? Task.Handler.AGENT_CANDIDATE : Task.Handler.HUMAN, evidence);
    }

    static UUID key(ItemKey key) {
        var s = key.source();
        return digest("source-v1", s.pluginId(), s.account(), s.scope(), key.localId());
    }

    static Optional<UUID> trusted(MessageContext context) {
        return context.courseId().flatMap(course -> context.trustedTaskId()
                .map(task -> digest("trusted-v1", course, task)));
    }

    static UUID digestFields(Task task) {
        var fields = new java.util.ArrayList<>(List.of("task-v1", task.title(),
                task.dueAt().toString(), task.urgency().name(), task.handler().name()));
        task.evidence().forEach(e -> fields.add(key(e).toString()));
        return digest(fields.toArray(String[]::new));
    }

    static UUID digest(String... fields) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (String field : fields) {
                byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array());
                digest.update(bytes);
            }
            var data = ByteBuffer.wrap(digest.digest());
            return new UUID(data.getLong(), data.getLong());
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }
}
