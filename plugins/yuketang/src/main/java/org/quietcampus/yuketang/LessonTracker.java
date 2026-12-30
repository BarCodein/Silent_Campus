package org.quietcampus.yuketang;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * In-process classroom state reconstructed from explicitly fed discovery and
 * synthetic event frames. It never contacts a platform and never performs an action.
 * Reminder de-duplication is local to this instance; host persistence is a later concern.
 */
final class LessonTracker {
    private static final LessonStateSnapshot.AttendanceStatus CONFIRMED =
            LessonStateSnapshot.AttendanceStatus.CONFIRMED;
    private static final LessonStateSnapshot.AttendanceStatus FAILED =
            LessonStateSnapshot.AttendanceStatus.FAILED;
    private static final LessonStateSnapshot.AttendanceStatus UNKNOWN =
            LessonStateSnapshot.AttendanceStatus.UNKNOWN;
    private static final LessonStateSnapshot.AttendanceStatus CONFLICT =
            LessonStateSnapshot.AttendanceStatus.CONFLICT;
    private static final LessonStateSnapshot.AttendanceStatus NONE =
            LessonStateSnapshot.AttendanceStatus.NONE;

    private final Clock clock;
    private final EvidenceJournal evidence;
    private final Map<String, SourceBinding> bindingsByClass;
    private final Map<LessonIdentity, LessonState> lessons = new LinkedHashMap<>();
    private final Map<String, ClassState> classes = new LinkedHashMap<>();
    private final List<Reminder> reminders = new ArrayList<>();

    LessonTracker(Collection<SourceBinding> bindings, Clock clock, EvidenceJournal evidence) {
        this.clock = Objects.requireNonNull(clock);
        this.evidence = Objects.requireNonNull(evidence);
        Map<String, SourceBinding> lookup = new HashMap<>();
        for (SourceBinding binding : bindings) {
            String key = classKey(binding.deployment(), binding.account(), binding.classId());
            if (lookup.put(key, binding) != null) {
                throw new IllegalArgumentException("Duplicate binding scope");
            }
        }
        this.bindingsByClass = Map.copyOf(lookup);
    }

    DiscoveryResult applyDiscovery(SourceBinding onlyBinding, List<DiscoveryEntry> entries, int rejectedCount) {
        int accepted = 0;
        int rejected = rejectedCount;
        List<Reminder> emitted = new ArrayList<>();
        if (rejectedCount > 0) {
            record(Evidence.Kind.DISCOVERY, Optional.empty(), Evidence.Outcome.REJECTED, rejectedCount);
        }
        for (DiscoveryEntry entry : entries) {
            SourceBinding binding = onlyBinding != null ? onlyBinding
                    : bindingsByClass.get(classKey(entry.lesson().deployment(), entry.lesson().account(),
                    entry.lesson().classId()));
            if (binding == null || !binding.covers(entry.lesson())) {
                record(Evidence.Kind.DISCOVERY, Optional.of(entry.lesson()), Evidence.Outcome.REJECTED, 1);
                rejected++;
                continue;
            }
            if (classOrdinalConflict(entry.lesson(), entry.ordinal())) {
                record(Evidence.Kind.DISCOVERY, Optional.of(entry.lesson()), Evidence.Outcome.CONFLICT, 1);
                rejected++;
                continue;
            }
            LessonState state = lesson(entry.lesson());
            if (state.ordinal >= 0 && state.ordinal != entry.ordinal()) {
                record(Evidence.Kind.DISCOVERY, state, Evidence.Outcome.CONFLICT, 1);
                rejected++;
                continue;
            }
            if (entry.revision() < state.lastDiscoveryRevision) {
                record(Evidence.Kind.DISCOVERY, state, Evidence.Outcome.STALE, 1);
                rejected++;
                continue;
            }
            if (entry.revision() == state.lastDiscoveryRevision) {
                boolean same = state.lastDiscoveryStatus == entry.status()
                        && state.lastDiscoveryOrdinal == entry.ordinal()
                        && state.lastDiscoveryTitle.equals(entry.title());
                if (same) {
                    record(Evidence.Kind.DISCOVERY, state, Evidence.Outcome.DUPLICATE, 1);
                    accepted++;
                    continue;
                }
                record(Evidence.Kind.DISCOVERY, state, Evidence.Outcome.CONFLICT, 1);
                rejected++;
                continue;
            }
            if (state.ended && entry.status() == DiscoveryEntry.Status.ACTIVE) {
                record(Evidence.Kind.DISCOVERY, state, Evidence.Outcome.STALE, 1);
                rejected++;
                continue;
            }
            if (!prepareOrdinal(state, entry.ordinal(), true)) {
                record(Evidence.Kind.DISCOVERY, state, Evidence.Outcome.CONFLICT, 1);
                rejected++;
                continue;
            }
            state.lastDiscoveryRevision = entry.revision();
            state.lastDiscoveryStatus = entry.status();
            state.lastDiscoveryOrdinal = entry.ordinal();
            state.lastDiscoveryTitle = entry.title();
            if (entry.status() == DiscoveryEntry.Status.ACTIVE) {
                boolean wasStarted = state.started();
                state.discoveredActive = true;
                if (!wasStarted) {
                    record(Evidence.Kind.LESSON_STARTED, state,
                            state.superseded ? Evidence.Outcome.STALE : Evidence.Outcome.OK, 1);
                }
                record(Evidence.Kind.DISCOVERY, state, Evidence.Outcome.OK, 1);
                emitted.addAll(maybeEmitStartAndPending(state));
            } else {
                state.discoveredActive = false;
                if (!state.ended) {
                    state.ended = true;
                    record(Evidence.Kind.LESSON_ENDED, state,
                            state.superseded ? Evidence.Outcome.STALE : Evidence.Outcome.OK, 1);
                }
                record(Evidence.Kind.DISCOVERY, state, Evidence.Outcome.OK, 1);
            }
            accepted++;
        }
        return new DiscoveryResult(accepted, rejected, emitted);
    }

    ClassroomEventResult acceptEvent(ClassroomEvent event) {
        LessonIdentity identity = event.lesson();
        SourceBinding binding = bindingsByClass.get(classKey(identity.deployment(), identity.account(),
                identity.classId()));
        if (binding == null || !binding.covers(identity)) {
            record(Evidence.Kind.EVENT_RECEIVED, Optional.of(identity), Evidence.Outcome.REJECTED, 1);
            return new ClassroomEventResult(ClassroomEventResult.Status.REJECTED,
                    Optional.of(identity), List.of());
        }
        if (event.kind() == ClassroomEvent.Kind.UNSUPPORTED) {
            record(Evidence.Kind.EVENT_RECEIVED, Optional.of(identity), Evidence.Outcome.UNSUPPORTED, 1);
            return new ClassroomEventResult(ClassroomEventResult.Status.UNSUPPORTED,
                    Optional.of(identity), List.of());
        }
        if (classOrdinalConflict(identity, event.lessonOrdinal())) {
            record(Evidence.Kind.EVENT_RECEIVED, Optional.of(identity), Evidence.Outcome.CONFLICT, 1);
            return new ClassroomEventResult(ClassroomEventResult.Status.CONFLICT,
                    Optional.of(identity), List.of());
        }
        LessonState state = lesson(identity);
        if (state.ordinal >= 0 && state.ordinal != event.lessonOrdinal()) {
            state.rejectedEvents++;
            record(Evidence.Kind.EVENT_RECEIVED, state, Evidence.Outcome.CONFLICT, 1);
            return new ClassroomEventResult(ClassroomEventResult.Status.CONFLICT,
                    Optional.of(identity), List.of());
        }
        String previous = state.frames.get(event.frameId());
        if (previous != null) {
            if (previous.equals(event.fingerprint())) {
                state.duplicateEvents++;
                record(Evidence.Kind.EVENT_RECEIVED, state, Evidence.Outcome.DUPLICATE, 1);
                return new ClassroomEventResult(ClassroomEventResult.Status.DUPLICATE,
                        Optional.of(identity), List.of());
            }
            state.rejectedEvents++;
            record(Evidence.Kind.EVENT_RECEIVED, state, Evidence.Outcome.CONFLICT, 1);
            return new ClassroomEventResult(ClassroomEventResult.Status.CONFLICT,
                    Optional.of(identity), List.of());
        }
        boolean ordering = event.kind() == ClassroomEvent.Kind.LESSON_OPENED
                || event.kind() == ClassroomEvent.Kind.LESSON_ENDED;
        if (!prepareOrdinal(state, event.lessonOrdinal(), ordering)) {
            state.rejectedEvents++;
            record(Evidence.Kind.EVENT_RECEIVED, state, Evidence.Outcome.CONFLICT, 1);
            return new ClassroomEventResult(ClassroomEventResult.Status.CONFLICT,
                    Optional.of(identity), List.of());
        }
        state.frames.put(event.frameId(), event.fingerprint());
        state.receivedEvents++;
        List<Reminder> emitted = new ArrayList<>();
        ClassroomEventResult.Status status = ClassroomEventResult.Status.APPLIED;
        boolean stale = state.superseded || state.ended;
        switch (event.kind()) {
            case LESSON_OPENED -> {
                boolean first = !state.openedEvent;
                state.openedEvent = true;
                if (first) {
                    record(Evidence.Kind.LESSON_STARTED, state,
                            stale ? Evidence.Outcome.STALE : Evidence.Outcome.OK, 1);
                }
                if (stale) {
                    status = ClassroomEventResult.Status.STALE;
                } else {
                    emitted.addAll(maybeEmitStartAndPending(state));
                }
            }
            case LESSON_ENDED -> {
                boolean first = !state.ended;
                state.ended = true;
                if (first) {
                    record(Evidence.Kind.LESSON_ENDED, state, Evidence.Outcome.OK, 1);
                }
                if (state.superseded) {
                    status = ClassroomEventResult.Status.STALE;
                }
            }
            case SELF_JOINED -> {
                if (event.success()) {
                    state.selfJoined = true;
                }
                record(Evidence.Kind.SELF_JOINED, state,
                        event.success() ? Evidence.Outcome.OK : Evidence.Outcome.FAILED, 1);
            }
            case ATTENDANCE_RESULT -> {
                AttendanceTally.Observation observation = new AttendanceTally.Observation(
                        event.businessCode() != 0 ? FAILED
                                : (event.receiptId().isEmpty() ? UNKNOWN : CONFIRMED),
                        event.receiptId());
                LessonStateSnapshot.AttendanceStatus before = state.attendance.status();
                state.attendance.add(observation);
                LessonStateSnapshot.AttendanceStatus after = state.attendance.status();
                record(Evidence.Kind.ATTENDANCE, state, outcomeFor(observation.status()), 1);
                if (after == CONFLICT && before != CONFLICT) {
                    record(Evidence.Kind.ATTENDANCE, state, Evidence.Outcome.CONFLICT, 1);
                }
            }
            case ATTENDANCE_CALL -> {
                // A roll-call frame or a display name is not a personal attendance record.
            }
            case QUIZ -> {
                state.quizQuestions.add(event.questionId());
                boolean active = state.started() && !state.ended && !state.superseded && current(state);
                if (active) {
                    if (state.quizRemindersSent.add(event.questionId())) {
                        Reminder reminder = new Reminder(Reminder.Kind.QUIZ_AVAILABLE, identity,
                                event.questionId(), clock.instant());
                        reminders.add(reminder);
                        emitted.add(reminder);
                    }
                    record(Evidence.Kind.QUIZ_EVENT, state, Evidence.Outcome.OK, 1);
                } else if (state.ended || state.superseded) {
                    status = ClassroomEventResult.Status.STALE;
                    record(Evidence.Kind.QUIZ_EVENT, state, Evidence.Outcome.STALE, 1);
                } else {
                    status = ClassroomEventResult.Status.IGNORED;
                    record(Evidence.Kind.QUIZ_EVENT, state, Evidence.Outcome.IGNORED, 1);
                }
            }
            case UNSUPPORTED -> {
                // Already returned before creating any lesson state.
            }
        }
        record(Evidence.Kind.EVENT_RECEIVED, state,
                status == ClassroomEventResult.Status.STALE ? Evidence.Outcome.STALE : Evidence.Outcome.OK, 1);
        return new ClassroomEventResult(status, Optional.of(identity), emitted);
    }

    Optional<LessonStateSnapshot> snapshot(LessonIdentity identity) {
        LessonState state = lessons.get(identity);
        if (state == null) {
            return Optional.empty();
        }
        return Optional.of(new LessonStateSnapshot(identity, state.ordinal, state.discoveredActive,
                state.openedEvent, state.started(), state.ended, state.selfJoined,
                state.attendance.status(), state.receivedEvents, state.duplicateEvents,
                state.rejectedEvents, List.copyOf(state.quizQuestions), state.lessonReminderSent,
                state.quizRemindersSent.size(), state.superseded, current(state)));
    }

    List<Reminder> reminders() {
        return List.copyOf(reminders);
    }

    void connectionLost() {
        evidence.record(new Evidence(Evidence.Kind.CONNECTION_LOST, clock.instant(), Optional.empty(),
                Evidence.Outcome.OK, 0));
    }

    void connectionRestored() {
        evidence.record(new Evidence(Evidence.Kind.CONNECTION_RESTORED, clock.instant(), Optional.empty(),
                Evidence.Outcome.OK, 0));
    }

    private List<Reminder> maybeEmitStartAndPending(LessonState state) {
        List<Reminder> emitted = new ArrayList<>();
        if (state.ended || state.superseded || !state.started() || !current(state)) {
            return emitted;
        }
        if (!state.lessonReminderSent) {
            state.lessonReminderSent = true;
            Reminder reminder = new Reminder(Reminder.Kind.LESSON_STARTED, state.identity, "",
                    clock.instant());
            reminders.add(reminder);
            emitted.add(reminder);
        }
        for (String questionId : state.quizQuestions) {
            if (state.quizRemindersSent.add(questionId)) {
                Reminder reminder = new Reminder(Reminder.Kind.QUIZ_AVAILABLE, state.identity,
                        questionId, clock.instant());
                reminders.add(reminder);
                emitted.add(reminder);
            }
        }
        return emitted;
    }

    private boolean prepareOrdinal(LessonState state, long ordinal, boolean ordering) {
        if (state.ordinal >= 0 && state.ordinal != ordinal) {
            return false;
        }
        if (ordering) {
            return noteOrdinal(state, ordinal);
        }
        ClassState classState = classes.get(classKey(state.identity));
        if (classState != null && classState.maxOrdinal >= 0) {
            if (ordinal == classState.maxOrdinal
                    && !state.identity.lessonId().equals(classState.currentLessonId)) {
                return false;
            }
            if (ordinal < classState.maxOrdinal) {
                state.superseded = true;
            }
        }
        state.ordinal = ordinal;
        return true;
    }

    private boolean noteOrdinal(LessonState state, long ordinal) {
        ClassState classState = classState(state.identity);
        if (classState.maxOrdinal < 0 || ordinal > classState.maxOrdinal) {
            classState.maxOrdinal = ordinal;
            classState.currentLessonId = state.identity.lessonId();
            for (LessonState other : lessons.values()) {
                if (other != state && sameClass(other.identity, state.identity)
                        && other.ordinal >= 0 && other.ordinal < ordinal) {
                    other.superseded = true;
                }
            }
            state.superseded = false;
        } else if (ordinal == classState.maxOrdinal) {
            if (!state.identity.lessonId().equals(classState.currentLessonId)) {
                return false;
            }
            state.superseded = false;
        } else {
            state.superseded = true;
        }
        state.ordinal = ordinal;
        return true;
    }

    private boolean current(LessonState state) {
        ClassState classState = classes.get(classKey(state.identity));
        return classState != null
                && classState.maxOrdinal == state.ordinal
                && state.identity.lessonId().equals(classState.currentLessonId)
                && !state.superseded;
    }

    private boolean classOrdinalConflict(LessonIdentity identity, long ordinal) {
        ClassState classState = classes.get(classKey(identity));
        return classState != null && classState.maxOrdinal >= 0 && ordinal == classState.maxOrdinal
                && !identity.lessonId().equals(classState.currentLessonId);
    }

    private LessonState lesson(LessonIdentity identity) {
        return lessons.computeIfAbsent(identity, LessonState::new);
    }

    private ClassState classState(LessonIdentity identity) {
        return classes.computeIfAbsent(classKey(identity.deployment(), identity.account(), identity.classId()),
                ignored -> new ClassState());
    }

    private static String classKey(String deployment, String account, String classId) {
        return deployment + "\u0000" + account + "\u0000" + classId;
    }

    private static String classKey(LessonIdentity identity) {
        return classKey(identity.deployment(), identity.account(), identity.classId());
    }

    private static boolean sameClass(LessonIdentity left, LessonIdentity right) {
        return left.deployment().equals(right.deployment())
                && left.account().equals(right.account())
                && left.classId().equals(right.classId());
    }

    private static Evidence.Outcome outcomeFor(LessonStateSnapshot.AttendanceStatus status) {
        return switch (status) {
            case CONFIRMED -> Evidence.Outcome.CONFIRMED;
            case FAILED -> Evidence.Outcome.FAILED;
            case UNKNOWN -> Evidence.Outcome.UNKNOWN;
            case CONFLICT -> Evidence.Outcome.CONFLICT;
            case NONE -> Evidence.Outcome.UNKNOWN;
        };
    }

    private void record(Evidence.Kind kind, LessonState state, Evidence.Outcome outcome, int count) {
        evidence.record(new Evidence(kind, clock.instant(), Optional.of(state.identity), outcome, count));
    }

    private void record(Evidence.Kind kind, Optional<LessonIdentity> lesson, Evidence.Outcome outcome,
                        int count) {
        evidence.record(new Evidence(kind, clock.instant(), lesson, outcome, count));
    }

    private static final class ClassState {
        private long maxOrdinal = -1;
        private String currentLessonId = "";
    }

    private static final class LessonState {
        private final LessonIdentity identity;
        private long ordinal = -1;
        private boolean discoveredActive;
        private boolean openedEvent;
        private boolean ended;
        private boolean superseded;
        private boolean selfJoined;
        private boolean lessonReminderSent;
        private int receivedEvents;
        private int duplicateEvents;
        private int rejectedEvents;
        private long lastDiscoveryRevision = -1;
        private DiscoveryEntry.Status lastDiscoveryStatus;
        private long lastDiscoveryOrdinal = -1;
        private String lastDiscoveryTitle = "";
        private final Set<String> quizQuestions = new LinkedHashSet<>();
        private final Set<String> quizRemindersSent = new HashSet<>();
        private final Map<String, String> frames = new LinkedHashMap<>();
        private final AttendanceTally attendance = new AttendanceTally();

        private LessonState(LessonIdentity identity) {
            this.identity = Objects.requireNonNull(identity);
        }

        private boolean started() {
            return discoveredActive || openedEvent;
        }
    }

    private static final class AttendanceTally {
        private final Set<Observation> observations = new LinkedHashSet<>();

        private void add(Observation observation) {
            observations.add(observation);
        }

        private LessonStateSnapshot.AttendanceStatus status() {
            if (observations.isEmpty()) {
                return NONE;
            }
            if (observations.size() == 1) {
                return observations.iterator().next().status();
            }
            boolean allConfirmed = observations.stream().allMatch(item -> item.status() == CONFIRMED);
            if (allConfirmed && observations.stream().map(Observation::receiptId).distinct().count() == 1) {
                return CONFIRMED;
            }
            if (observations.stream().allMatch(item -> item.status() == FAILED)) {
                return FAILED;
            }
            if (observations.stream().allMatch(item -> item.status() == UNKNOWN)) {
                return UNKNOWN;
            }
            return CONFLICT;
        }

        private record Observation(LessonStateSnapshot.AttendanceStatus status, String receiptId) {
            private Observation {
                Objects.requireNonNull(status);
                Objects.requireNonNull(receiptId);
                if (status != CONFIRMED) {
                    receiptId = "";
                }
            }
        }
    }
}
