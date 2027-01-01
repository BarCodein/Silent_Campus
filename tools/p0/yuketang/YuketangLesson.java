import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Decisions from already scoped observations. No network, actions, or page text logging. */
final class YuketangLesson {
    enum Access { READY, LOGIN_FORM, BLOCKED, OFFLINE }
    enum Step { WAIT, RECOVER_LOGIN, NEED_LOGIN, RECONNECT, UNVERIFIED, LIVE, IN_ROOM, STOP }
    enum Activity { IN_CLASS, EXAM, HOMEWORK, OTHER }
    enum Receipt { UNKNOWN, CONFIRMED, FAILED, CONFLICT }
    enum Decision { ELIGIBLE, VERIFY_ONLY, SKIP }

    record Slot(String course, String group, Instant start, Instant finish) {
        Slot {
            if (course.isBlank() || group.isBlank() || !start.isBefore(finish)) {
                throw new IllegalArgumentException("Incomplete lesson scope");
            }
        }
    }

    /** A single visible course unit, never the whole student panel. */
    record Card(String course, String group, boolean live, boolean inside, String lessonKey) {}
    record View(Access access, List<Card> cards) {
        View { cards = List.copyOf(cards); }
    }
    record Question(String lessonKey, String questionKey, Activity activity, Instant expires,
                    boolean open, Receipt receipt) {}

    private final Slot slot;
    private final Set<String> attempts;
    private Instant loginSince;
    private String boundLesson;
    private Step latest = Step.WAIT;
    private Instant lastSeen;

    record Checkpoint(Slot slot, String lessonKey, Set<String> attemptedQuestions) {
        Checkpoint {
            attemptedQuestions = Set.copyOf(attemptedQuestions);
            if (!attemptedQuestions.isEmpty() && (lessonKey == null || lessonKey.isBlank())) {
                throw new IllegalArgumentException("Unknown lesson in checkpoint");
            }
        }
    }

    YuketangLesson(Slot slot) {
        this(slot, new Checkpoint(slot, null, Set.of()));
    }

    YuketangLesson(Slot slot, Checkpoint previous) {
        this.slot = Objects.requireNonNull(slot);
        if (!slot.equals(previous.slot())) throw new IllegalArgumentException("Wrong slot");
        boundLesson = previous.lessonKey();
        attempts = new HashSet<>(previous.attemptedQuestions());
    }

    Step observe(Instant now, View view) {
        if (latest == Step.STOP || !now.isBefore(slot.finish())
                || lastSeen != null && now.isBefore(lastSeen)) {
            return latest = Step.STOP;
        }
        lastSeen = now;
        if (view.access() == Access.LOGIN_FORM) {
            if (loginSince == null) loginSince = now;
            return latest = Duration.between(loginSince, now).compareTo(Duration.ofSeconds(45)) < 0
                    ? Step.RECOVER_LOGIN : Step.NEED_LOGIN;
        }
        if (view.access() == Access.OFFLINE) return latest = Step.RECONNECT;
        if (view.access() != Access.READY) return latest = Step.UNVERIFIED;
        loginSince = null;
        var matches = view.cards().stream()
                .filter(c -> slot.course().equals(c.course()) && slot.group().equals(c.group())).toList();
        if (matches.size() != 1) return latest = Step.UNVERIFIED;
        Card card = matches.getFirst();
        if (now.isBefore(slot.start()) || !card.live()) return latest = Step.WAIT;
        if (card.lessonKey() == null || card.lessonKey().isBlank()
                || boundLesson != null && !boundLesson.equals(card.lessonKey())) {
            return latest = Step.UNVERIFIED;
        }
        boundLesson = card.lessonKey();
        return latest = card.inside() ? Step.IN_ROOM : Step.LIVE;
    }

    /** One question in the currently verified room. A choice may itself be the final submission. */
    boolean freshRoom(Instant now) {
        return latest == Step.IN_ROOM && !now.isBefore(lastSeen) && now.isBefore(slot.finish())
                && Duration.between(lastSeen, now).compareTo(Duration.ofSeconds(15)) <= 0;
    }

    Decision check(Instant now, Question question) {
        if (!freshRoom(now)
                || !boundLesson.equals(question.lessonKey()) || question.activity() != Activity.IN_CLASS
                || question.questionKey() == null || question.questionKey().isBlank()) {
            return Decision.SKIP;
        }
        if (attempts.contains(question.questionKey()) || question.receipt() != Receipt.UNKNOWN) {
            return Decision.VERIFY_ONLY;
        }
        return question.open() && question.expires() != null && now.isBefore(question.expires())
                ? Decision.ELIGIBLE : Decision.SKIP;
    }

    /** Single-threaded. Reserve before any simulated interaction, not after seeing its receipt. */
    boolean reserve(Instant now, Question question) {
        Decision decision = check(now, question);
        if (decision == Decision.VERIFY_ONLY) attempts.add(question.questionKey());
        return decision == Decision.ELIGIBLE && attempts.add(question.questionKey());
    }

    Checkpoint checkpoint() {
        return new Checkpoint(slot, boundLesson, attempts);
    }

    static Receipt attendance(List<String> personalLabels) {
        return classify(personalLabels, Set.of("已签到", "签到成功"), Set.of("未签到", "签到失败", "缺勤"));
    }

    static Receipt submission(List<String> personalLabels) {
        return classify(personalLabels, Set.of("提交成功", "已提交", "已作答"), Set.of("未提交", "提交失败"));
    }

    private static Receipt classify(List<String> labels, Set<String> positive, Set<String> negative) {
        boolean yes = labels.stream().map(String::strip).anyMatch(positive::contains);
        boolean no = labels.stream().map(String::strip).anyMatch(negative::contains);
        if (yes && no) return Receipt.CONFLICT;
        if (yes) return Receipt.CONFIRMED;
        return no ? Receipt.FAILED : Receipt.UNKNOWN;
    }
}
