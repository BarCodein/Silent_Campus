package org.quietcampus.yuketang;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.PushInput;
import org.quietcampus.domain.RawItem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LessonEventsTest {
    private final SourceBinding binding = TestWire.binding("d1", "sample", "class-a");

    @Test
    void discoveryJoinAttendanceQuizAndEndKeepSeparateEvidence() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.discovery = request -> TestWire.discoveryJson(List.of(
                TestWire.discoveryFields(binding, "L1", "ACTIVE", 10, 1, "课堂发现")));
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        LessonIdentity id = binding.lesson("L1");

        PullInput.Page page = plugin.pull(binding.source(), Optional.empty());
        assertEquals(1, page.items().size());
        assertEquals(RawItem.Kind.LESSON, page.items().getFirst().kind());
        assertEquals("lesson/d1/class-a/L1/discovery", page.items().getFirst().key().localId());
        LessonStateSnapshot initial = plugin.lessonState(id).orElseThrow();
        assertTrue(initial.discoveredActive());
        assertFalse(initial.openedEvent());
        assertTrue(initial.started());
        assertFalse(initial.selfJoined());
        assertEquals(LessonStateSnapshot.AttendanceStatus.NONE, initial.attendance());
        assertEquals(1, plugin.reminders().size());
        assertEquals(Reminder.Kind.LESSON_STARTED, plugin.reminders().getFirst().kind());

        plugin.pull(binding.source(), Optional.empty());
        assertEquals(1, plugin.reminders().size());

        ClassroomEventResult joined = plugin.acceptEvent(join("f-join", "L1", 10, 2, true));
        assertEquals(ClassroomEventResult.Status.APPLIED, joined.status());
        assertTrue(plugin.lessonState(id).orElseThrow().selfJoined());
        assertEquals(LessonStateSnapshot.AttendanceStatus.NONE,
                plugin.lessonState(id).orElseThrow().attendance());

        ClassroomEventResult quiz = plugin.acceptEvent(quiz("f-quiz", "L1", 10, 3, "q1"));
        assertEquals(1, quiz.emittedReminders().size());
        assertEquals(Reminder.Kind.QUIZ_AVAILABLE, quiz.emittedReminders().getFirst().kind());
        assertEquals(2, plugin.reminders().size());

        plugin.acceptEvent(eventJson(binding, "f-call", "L1", 10, 4, "ATTENDANCE_CALL",
                Map.of("calledName", "同学")));
        assertEquals(LessonStateSnapshot.AttendanceStatus.NONE,
                plugin.lessonState(id).orElseThrow().attendance());

        plugin.acceptEvent(attendance("f-attendance", "L1", 10, 5, 0, "receipt-1", null));
        assertEquals(LessonStateSnapshot.AttendanceStatus.CONFIRMED,
                plugin.lessonState(id).orElseThrow().attendance());

        plugin.acceptEvent(eventJson(binding, "f-end", "L1", 10, 6, "LESSON_ENDED", Map.of()));
        assertTrue(plugin.lessonState(id).orElseThrow().ended());

        Set<Evidence.Kind> kinds = plugin.evidence().stream()
                .map(Evidence::kind).collect(Collectors.toSet());
        assertTrue(kinds.containsAll(Set.of(Evidence.Kind.HISTORY_LOG, Evidence.Kind.DISCOVERY,
                Evidence.Kind.LESSON_STARTED, Evidence.Kind.SELF_JOINED, Evidence.Kind.ATTENDANCE,
                Evidence.Kind.EVENT_RECEIVED, Evidence.Kind.QUIZ_EVENT, Evidence.Kind.LESSON_ENDED)));
        assertEquals(2, plugin.reminders().size());
    }

    @Test
    void duplicateFramesAndRepeatedQuizFramesEmitOneReminder() throws Exception {
        YuketangPlugin plugin = newEventPlugin(binding);
        LessonIdentity id = binding.lesson("L1");
        plugin.acceptEvent(open("open-1", "L1", 10, 1));
        ClassroomEventResult firstQuiz = plugin.acceptEvent(quiz("quiz-1", "L1", 10, 2, "q1"));
        assertEquals(1, firstQuiz.emittedReminders().size());
        assertEquals(2, plugin.reminders().size());

        ClassroomEventResult duplicateFrame = plugin.acceptEvent(quiz("quiz-1", "L1", 10, 2, "q1"));
        assertEquals(ClassroomEventResult.Status.DUPLICATE, duplicateFrame.status());
        assertTrue(duplicateFrame.emittedReminders().isEmpty());
        assertEquals(2, plugin.reminders().size());

        ClassroomEventResult newFrameSameQuestion = plugin.acceptEvent(quiz("quiz-2", "L1", 10, 3, "q1"));
        assertEquals(ClassroomEventResult.Status.APPLIED, newFrameSameQuestion.status());
        assertTrue(newFrameSameQuestion.emittedReminders().isEmpty());
        assertEquals(2, plugin.reminders().size());
        assertEquals(List.of("q1"), plugin.lessonState(id).orElseThrow().receivedQuizQuestions());
        assertEquals(1, plugin.lessonState(id).orElseThrow().quizRemindersSent());

        ClassroomEventResult secondQuestion = plugin.acceptEvent(quiz("quiz-3", "L1", 10, 4, "q2"));
        assertEquals(1, secondQuestion.emittedReminders().size());
        assertEquals(3, plugin.reminders().size());
        assertEquals(2, plugin.lessonState(id).orElseThrow().quizRemindersSent());

        ClassroomEventResult reopened = plugin.acceptEvent(open("open-2", "L1", 10, 5));
        assertEquals(ClassroomEventResult.Status.APPLIED, reopened.status());
        assertTrue(reopened.emittedReminders().isEmpty());
        assertEquals(3, plugin.reminders().size());
        assertTrue(plugin.lessonState(id).orElseThrow().duplicateEvents() >= 1);
    }

    @Test
    void outOfOrderQuizIsAlertedOnceAfterOpenAndEndedLessonNeverAlerts() throws Exception {
        YuketangPlugin plugin = newEventPlugin(binding);
        LessonIdentity id = binding.lesson("L1");
        ClassroomEventResult pending = plugin.acceptEvent(quiz("quiz-early", "L1", 10, 1, "q1"));
        assertEquals(ClassroomEventResult.Status.IGNORED, pending.status());
        assertTrue(plugin.reminders().isEmpty());
        LessonStateSnapshot waiting = plugin.lessonState(id).orElseThrow();
        assertFalse(waiting.started());
        assertFalse(waiting.current());
        assertEquals(List.of("q1"), waiting.receivedQuizQuestions());

        ClassroomEventResult opened = plugin.acceptEvent(open("open-late", "L1", 10, 2));
        assertEquals(ClassroomEventResult.Status.APPLIED, opened.status());
        assertEquals(2, opened.emittedReminders().size());
        assertEquals(2, plugin.reminders().size());
        assertEquals(Reminder.Kind.LESSON_STARTED, plugin.reminders().get(0).kind());
        assertEquals(Reminder.Kind.QUIZ_AVAILABLE, plugin.reminders().get(1).kind());
        assertEquals("q1", plugin.reminders().get(1).reference());
        assertEquals(ClassroomEventResult.Status.DUPLICATE,
                plugin.acceptEvent(quiz("quiz-early", "L1", 10, 1, "q1")).status());
        assertEquals(2, plugin.reminders().size());

        YuketangPlugin endedFirst = newEventPlugin(binding);
        ClassroomEventResult end = endedFirst.acceptEvent(eventJson(binding, "end-1", "L1", 10, 1,
                "LESSON_ENDED", Map.of()));
        assertEquals(ClassroomEventResult.Status.APPLIED, end.status());
        assertTrue(endedFirst.reminders().isEmpty());
        ClassroomEventResult lateOpen = endedFirst.acceptEvent(open("open-after-end", "L1", 10, 2));
        assertEquals(ClassroomEventResult.Status.STALE, lateOpen.status());
        assertTrue(lateOpen.emittedReminders().isEmpty());
        LessonStateSnapshot closed = endedFirst.lessonState(id).orElseThrow();
        assertTrue(closed.ended());
        assertTrue(closed.openedEvent());
        assertFalse(closed.lessonReminderSent());
        ClassroomEventResult lateQuiz = endedFirst.acceptEvent(quiz("quiz-after-end", "L1", 10, 3, "q1"));
        assertEquals(ClassroomEventResult.Status.STALE, lateQuiz.status());
        assertTrue(endedFirst.reminders().isEmpty());
    }

    @Test
    void lateOldLessonEventsDoNotRemindAndQuestionIdsStayPerLesson() throws Exception {
        YuketangPlugin plugin = newEventPlugin(binding);
        LessonIdentity first = binding.lesson("L1");
        LessonIdentity second = binding.lesson("L2");
        plugin.acceptEvent(open("open-l1", "L1", 10, 1));
        plugin.acceptEvent(quiz("quiz-l1", "L1", 10, 2, "q1"));
        plugin.acceptEvent(open("open-l2", "L2", 11, 3));
        assertEquals(3, plugin.reminders().size());
        LessonStateSnapshot old = plugin.lessonState(first).orElseThrow();
        assertTrue(old.superseded());
        assertFalse(old.current());
        assertTrue(plugin.lessonState(second).orElseThrow().current());

        ClassroomEventResult lateQuiz = plugin.acceptEvent(quiz("quiz-l1-late", "L1", 10, 4, "q1"));
        assertEquals(ClassroomEventResult.Status.STALE, lateQuiz.status());
        assertEquals(3, plugin.reminders().size());
        ClassroomEventResult lateOpen = plugin.acceptEvent(open("open-l1-late", "L1", 10, 5));
        assertEquals(ClassroomEventResult.Status.STALE, lateOpen.status());
        assertEquals(3, plugin.reminders().size());

        ClassroomEventResult currentQuiz = plugin.acceptEvent(quiz("quiz-l2", "L2", 11, 6, "q1"));
        assertEquals(1, currentQuiz.emittedReminders().size());
        assertEquals(4, plugin.reminders().size());
        assertEquals(second, plugin.reminders().getLast().lesson());
        assertEquals(1, plugin.lessonState(second).orElseThrow().quizRemindersSent());
        assertEquals(1, plugin.lessonState(first).orElseThrow().quizRemindersSent());
    }

    @Test
    void questionIdsAreIsolatedAcrossClasses() throws Exception {
        SourceBinding otherClass = TestWire.binding("d1", "sample", "class-b");
        YuketangPlugin plugin = newEventPlugin(binding, otherClass);
        plugin.acceptEvent(eventJson(binding, "open-a", "L1", 10, 1, "LESSON_OPENED", Map.of()));
        plugin.acceptEvent(eventJson(otherClass, "open-b", "L1", 10, 1, "LESSON_OPENED", Map.of()));
        plugin.acceptEvent(eventJson(binding, "quiz-a", "L1", 10, 2, "QUIZ", Map.of("questionId", "q1")));
        plugin.acceptEvent(eventJson(otherClass, "quiz-b", "L1", 10, 2, "QUIZ", Map.of("questionId", "q1")));
        assertEquals(4, plugin.reminders().size());
        List<Reminder> quizzes = plugin.reminders().stream()
                .filter(reminder -> reminder.kind() == Reminder.Kind.QUIZ_AVAILABLE).toList();
        assertEquals(2, quizzes.size());
        assertEquals(binding.lesson("L1"), quizzes.get(0).lesson());
        assertEquals(otherClass.lesson("L1"), quizzes.get(1).lesson());
    }

    @Test
    void identitySwitchKeepsLessonStateSeparate() throws Exception {
        SourceBinding other = TestWire.binding("d1", "other", "class-a", "class-a-other");
        YuketangPlugin plugin = newEventPlugin(binding, other);
        plugin.acceptEvent(eventJson(binding, "open-a", "L1", 10, 1, "LESSON_OPENED", Map.of()));
        plugin.acceptEvent(eventJson(other, "open-b", "L1", 10, 1, "LESSON_OPENED", Map.of()));
        plugin.acceptEvent(eventJson(binding, "quiz-a", "L1", 10, 2, "QUIZ", Map.of("questionId", "q1")));
        plugin.acceptEvent(eventJson(other, "quiz-b", "L1", 10, 2, "QUIZ", Map.of("questionId", "q1")));
        plugin.acceptEvent(attendance("att-a", "L1", 10, 3, 0, "receipt-a", null));
        assertEquals(4, plugin.reminders().size());
        assertEquals(LessonStateSnapshot.AttendanceStatus.CONFIRMED,
                plugin.lessonState(binding.lesson("L1")).orElseThrow().attendance());
        assertEquals(LessonStateSnapshot.AttendanceStatus.NONE,
                plugin.lessonState(other.lesson("L1")).orElseThrow().attendance());
        assertEquals(1, plugin.lessonState(binding.lesson("L1")).orElseThrow().quizRemindersSent());
        assertEquals(1, plugin.lessonState(other.lesson("L1")).orElseThrow().quizRemindersSent());
        assertEquals(2, plugin.reminders().stream()
                .filter(reminder -> reminder.kind() == Reminder.Kind.QUIZ_AVAILABLE).count());
    }

    @Test
    void businessFailureWithClassroomTokenIsNotAttendance() throws Exception {
        YuketangPlugin plugin = newEventPlugin(binding);
        LessonIdentity id = binding.lesson("L1");
        plugin.acceptEvent(attendance("att-1", "L1", 10, 1, 7, null, "token-1"));
        LessonStateSnapshot snapshot = plugin.lessonState(id).orElseThrow();
        assertEquals(LessonStateSnapshot.AttendanceStatus.FAILED, snapshot.attendance());
        assertTrue(plugin.evidence().stream().anyMatch(item -> item.kind() == Evidence.Kind.ATTENDANCE
                && item.outcome() == Evidence.Outcome.FAILED));
        assertFalse(plugin.evidence().stream().anyMatch(item -> item.kind() == Evidence.Kind.ATTENDANCE
                && item.outcome() == Evidence.Outcome.CONFIRMED));

        YuketangPlugin receiptButFailure = newEventPlugin(binding);
        receiptButFailure.acceptEvent(attendance("att-2", "L1", 10, 1, 7, "receipt-x", "token-2"));
        assertEquals(LessonStateSnapshot.AttendanceStatus.FAILED,
                receiptButFailure.lessonState(id).orElseThrow().attendance());
    }

    @Test
    void attendanceWithoutIndependentReceiptStaysUnknown() throws Exception {
        YuketangPlugin withToken = newEventPlugin(binding);
        withToken.acceptEvent(attendance("att-1", "L1", 10, 1, 0, null, "token-1"));
        assertEquals(LessonStateSnapshot.AttendanceStatus.UNKNOWN,
                withToken.lessonState(binding.lesson("L1")).orElseThrow().attendance());
        YuketangPlugin withoutToken = newEventPlugin(binding);
        withoutToken.acceptEvent(attendance("att-2", "L1", 10, 1, 0, null, null));
        assertEquals(LessonStateSnapshot.AttendanceStatus.UNKNOWN,
                withoutToken.lessonState(binding.lesson("L1")).orElseThrow().attendance());
    }

    @Test
    void conflictingAttendanceReceiptsNeverBecomeConfirmed() throws Exception {
        LessonIdentity id = binding.lesson("L1");
        YuketangPlugin failureThenSuccess = newEventPlugin(binding);
        failureThenSuccess.acceptEvent(attendance("a1", "L1", 10, 1, 7, null, "token"));
        failureThenSuccess.acceptEvent(attendance("a2", "L1", 10, 2, 0, "receipt-1", null));
        assertEquals(LessonStateSnapshot.AttendanceStatus.CONFLICT,
                failureThenSuccess.lessonState(id).orElseThrow().attendance());
        assertTrue(failureThenSuccess.evidence().stream().anyMatch(item ->
                item.kind() == Evidence.Kind.ATTENDANCE && item.outcome() == Evidence.Outcome.CONFLICT));

        YuketangPlugin successThenFailure = newEventPlugin(binding);
        successThenFailure.acceptEvent(attendance("a1", "L1", 10, 1, 0, "receipt-1", null));
        assertEquals(LessonStateSnapshot.AttendanceStatus.CONFIRMED,
                successThenFailure.lessonState(id).orElseThrow().attendance());
        successThenFailure.acceptEvent(attendance("a2", "L1", 10, 2, 7, null, "token"));
        assertEquals(LessonStateSnapshot.AttendanceStatus.CONFLICT,
                successThenFailure.lessonState(id).orElseThrow().attendance());

        YuketangPlugin differentReceipts = newEventPlugin(binding);
        differentReceipts.acceptEvent(attendance("a1", "L1", 10, 1, 0, "receipt-1", null));
        differentReceipts.acceptEvent(attendance("a2", "L1", 10, 2, 0, "receipt-2", null));
        assertEquals(LessonStateSnapshot.AttendanceStatus.CONFLICT,
                differentReceipts.lessonState(id).orElseThrow().attendance());

        YuketangPlugin unknownThenConfirmed = newEventPlugin(binding);
        unknownThenConfirmed.acceptEvent(attendance("a1", "L1", 10, 1, 0, null, "token"));
        unknownThenConfirmed.acceptEvent(attendance("a2", "L1", 10, 2, 0, "receipt-1", null));
        assertEquals(LessonStateSnapshot.AttendanceStatus.CONFLICT,
                unknownThenConfirmed.lessonState(id).orElseThrow().attendance());

        YuketangPlugin repeatedReceipt = newEventPlugin(binding);
        repeatedReceipt.acceptEvent(attendance("a1", "L1", 10, 1, 0, "receipt-1", null));
        repeatedReceipt.acceptEvent(attendance("a2", "L1", 10, 2, 0, "receipt-1", null));
        assertEquals(LessonStateSnapshot.AttendanceStatus.CONFIRMED,
                repeatedReceipt.lessonState(id).orElseThrow().attendance());
    }

    @Test
    void joinLoginQuizAndConnectionNeverConfirmAttendance() throws Exception {
        YuketangPlugin plugin = newEventPlugin(binding);
        LessonIdentity id = binding.lesson("L1");
        plugin.acceptEvent(open("open", "L1", 10, 1));
        plugin.acceptEvent(join("join", "L1", 10, 2, true));
        plugin.acceptEvent(quiz("quiz", "L1", 10, 3, "q1"));
        plugin.connectionLost();
        plugin.connectionRestored();
        plugin.acceptEvent(eventJson(binding, "login", "L1", 10, 4, "LOGIN_STATE",
                Map.of("loggedIn", true)));
        plugin.acceptEvent(eventJson(binding, "call", "L1", 10, 5, "ATTENDANCE_CALL",
                Map.of("calledName", "同学")));
        LessonStateSnapshot snapshot = plugin.lessonState(id).orElseThrow();
        assertEquals(LessonStateSnapshot.AttendanceStatus.NONE, snapshot.attendance());
        assertTrue(snapshot.selfJoined());
        assertEquals(2, plugin.reminders().size());
        ClassroomEventResult attendance = plugin.acceptEvent(
                attendance("att", "L1", 10, 6, 0, "receipt-1", null));
        assertTrue(attendance.emittedReminders().isEmpty());
        assertEquals(LessonStateSnapshot.AttendanceStatus.CONFIRMED,
                plugin.lessonState(id).orElseThrow().attendance());
    }

    @Test
    void independentAttendanceRequiresSameIdentityAndLesson() throws Exception {
        YuketangPlugin plugin = newEventPlugin(binding);
        LessonIdentity l1 = binding.lesson("L1");
        LessonIdentity l2 = binding.lesson("L2");
        plugin.acceptEvent(open("open", "L1", 10, 1));
        SourceBinding otherIdentity = TestWire.binding("d1", "other", "class-a", "class-a-other");
        ClassroomEventResult rejected = plugin.acceptEvent(eventJson(otherIdentity, "att-other", "L1",
                10, 2, "ATTENDANCE_RESULT", Map.of("businessCode", 0, "receiptId", "receipt-other")));
        assertEquals(ClassroomEventResult.Status.REJECTED, rejected.status());
        assertEquals(LessonStateSnapshot.AttendanceStatus.NONE,
                plugin.lessonState(l1).orElseThrow().attendance());
        plugin.acceptEvent(attendance("att-l2", "L2", 11, 3, 0, "receipt-l2", null));
        assertEquals(LessonStateSnapshot.AttendanceStatus.NONE,
                plugin.lessonState(l1).orElseThrow().attendance());
        assertEquals(LessonStateSnapshot.AttendanceStatus.CONFIRMED,
                plugin.lessonState(l2).orElseThrow().attendance());
    }

    @Test
    void incompleteDiscoveryEntriesNeverRemindAndAllowedScopesAreIsolated() throws Exception {
        YuketangPlugin plugin = newEventPlugin(binding);
        List<Map<String, Object>> entries = new ArrayList<>();
        entries.add(TestWire.discoveryFields(binding, "L1", "ACTIVE", 10, 1, "完整课堂"));
        Map<String, Object> missingClass = TestWire.discoveryFields(binding, "L2", "ACTIVE", 11, 1, "缺班级");
        missingClass.remove("classId");
        entries.add(missingClass);
        Map<String, Object> missingLesson = TestWire.discoveryFields(binding, "L3", "ACTIVE", 12, 1, "缺课次");
        missingLesson.remove("lessonId");
        entries.add(missingLesson);
        Map<String, Object> wrongAccount = TestWire.discoveryFields(binding, "L4", "ACTIVE", 13, 1, "错账号");
        wrongAccount.put("account", "other");
        entries.add(wrongAccount);
        entries.add(TestWire.discoveryFields(binding, "L5", "PAUSED", 14, 1, "未知状态"));
        String discoveryJson = TestWire.discoveryJson(entries);

        DiscoveryResult result = plugin.applyDiscoverySnapshot(discoveryJson);
        assertEquals(1, result.accepted());
        assertEquals(4, result.rejected());
        assertEquals(1, plugin.reminders().size());
        assertTrue(plugin.lessonState(binding.lesson("L1")).isPresent());
        assertTrue(plugin.lessonState(binding.lesson("L2")).isEmpty());
        assertTrue(plugin.lessonState(binding.lesson("L3")).isEmpty());
        assertTrue(plugin.lessonState(binding.lesson("L4")).isEmpty());
        assertTrue(plugin.lessonState(binding.lesson("L5")).isEmpty());

        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.discovery = request -> discoveryJson;
        YuketangPlugin pullPlugin = TestWire.plugin(transport, binding);
        PullInput.Page page = pullPlugin.pull(binding.source(), Optional.empty());
        assertEquals(1, page.items().size());
        assertEquals(1, pullPlugin.reminders().size());
        assertEquals(4, pullPlugin.evidence().stream()
                .filter(item -> item.kind() == Evidence.Kind.DISCOVERY
                        && item.outcome() == Evidence.Outcome.REJECTED)
                .mapToInt(Evidence::count).sum());
    }

    @Test
    void pullDiscoveryOnlyAppliesItsOwnBindingAndUnknownIdentityIsRejected() throws Exception {
        SourceBinding other = TestWire.binding("d1", "other", "class-a", "class-a-other");
        List<Map<String, Object>> entries = List.of(
                TestWire.discoveryFields(binding, "L1", "ACTIVE", 10, 1, "甲的课堂"),
                TestWire.discoveryFields(other, "L1", "ACTIVE", 10, 1, "乙的课堂"));
        String discoveryJson = TestWire.discoveryJson(entries);
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.discovery = request -> discoveryJson;
        YuketangPlugin plugin = TestWire.plugin(transport, binding, other);

        PullInput.Page pageA = plugin.pull(binding.source(), Optional.empty());
        assertEquals(1, pageA.items().size());
        assertEquals(1, plugin.reminders().size());
        assertTrue(plugin.lessonState(other.lesson("L1")).isEmpty());

        PullInput.Page pageB = plugin.pull(other.source(), Optional.empty());
        assertEquals(1, pageB.items().size());
        assertEquals(2, plugin.reminders().size());
        assertTrue(plugin.lessonState(other.lesson("L1")).isPresent());

        SourceBinding intruder = TestWire.binding("d1", "intruder", "class-a", "class-a-intruder");
        ClassroomEventResult rejected = plugin.acceptEvent(eventJson(intruder, "open-intruder", "L1",
                10, 1, "LESSON_OPENED", Map.of()));
        assertEquals(ClassroomEventResult.Status.REJECTED, rejected.status());
        assertEquals(2, plugin.reminders().size());
    }

    @Test
    void reconnectReplaysDoNotDuplicateAndUnsupportedFramesHaveNoEffect() throws Exception {
        YuketangPlugin plugin = newEventPlugin(binding);
        LessonIdentity id = binding.lesson("L1");
        plugin.acceptEvent(open("open", "L1", 10, 1));
        plugin.acceptEvent(quiz("quiz", "L1", 10, 2, "q1"));
        plugin.connectionLost();
        plugin.connectionRestored();
        assertEquals(ClassroomEventResult.Status.DUPLICATE,
                plugin.acceptEvent(open("open", "L1", 10, 1)).status());
        assertEquals(ClassroomEventResult.Status.DUPLICATE,
                plugin.acceptEvent(quiz("quiz", "L1", 10, 2, "q1")).status());
        assertEquals(2, plugin.reminders().size());
        assertEquals(Set.of(Evidence.Kind.CONNECTION_LOST, Evidence.Kind.CONNECTION_RESTORED),
                plugin.evidence().stream().filter(item -> item.kind() == Evidence.Kind.CONNECTION_LOST
                                || item.kind() == Evidence.Kind.CONNECTION_RESTORED)
                        .map(Evidence::kind).collect(Collectors.toSet()));

        ClassroomEventResult redPacket = plugin.acceptEvent(eventJson(binding, "red", "L1", 10, 3,
                "RED_PACKET", Map.of("amount", 1)));
        ClassroomEventResult chat = plugin.acceptEvent(eventJson(binding, "chat", "L1", 10, 4,
                "CHAT", Map.of("text", "合成消息")));
        ClassroomEventResult login = plugin.acceptEvent(eventJson(binding, "login-state", "L1", 10, 5,
                "LOGIN_STATE", Map.of("loggedIn", true)));
        assertEquals(ClassroomEventResult.Status.UNSUPPORTED, redPacket.status());
        assertEquals(ClassroomEventResult.Status.UNSUPPORTED, chat.status());
        assertEquals(ClassroomEventResult.Status.UNSUPPORTED, login.status());
        assertEquals(2, plugin.reminders().size());
        assertEquals(LessonStateSnapshot.AttendanceStatus.NONE,
                plugin.lessonState(id).orElseThrow().attendance());
        assertTrue(plugin.evidence().stream().anyMatch(item -> item.kind() == Evidence.Kind.EVENT_RECEIVED
                && item.outcome() == Evidence.Outcome.UNSUPPORTED));

        InputFailure extraField = assertThrows(InputFailure.class, () -> plugin.acceptEvent(
                eventJson(binding, "bad-open", "L1", 10, 6, "LESSON_OPENED", Map.of("extra", true))));
        assertEquals(InputFailure.Reason.INVALID_DATA, extraField.reason());
        assertEquals(2, plugin.reminders().size());

        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, () -> plugin.acceptEvent(open("interrupted", "L1", 10, 7)));
            assertEquals(2, plugin.reminders().size());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void ordinalAndFrameConflictsAreRejectedWithoutReminders() throws Exception {
        YuketangPlugin plugin = newEventPlugin(binding);
        LessonIdentity l1 = binding.lesson("L1");
        plugin.acceptEvent(open("open-1", "L1", 10, 1));
        ClassroomEventResult changedOrdinal = plugin.acceptEvent(open("open-2", "L1", 11, 2));
        assertEquals(ClassroomEventResult.Status.CONFLICT, changedOrdinal.status());
        assertEquals(10, plugin.lessonState(l1).orElseThrow().ordinal());
        assertEquals(1, plugin.lessonState(l1).orElseThrow().rejectedEvents());

        ClassroomEventResult sameOrdinalOtherLesson = plugin.acceptEvent(open("open-3", "L2", 10, 3));
        assertEquals(ClassroomEventResult.Status.CONFLICT, sameOrdinalOtherLesson.status());
        assertTrue(plugin.lessonState(binding.lesson("L2")).isEmpty());
        assertEquals(1, plugin.reminders().size());

        ClassroomEventResult frameConflict = plugin.acceptEvent(quiz("open-1", "L1", 10, 4, "q1"));
        assertEquals(ClassroomEventResult.Status.CONFLICT, frameConflict.status());
        assertEquals(1, plugin.reminders().size());
        assertTrue(plugin.lessonState(l1).orElseThrow().receivedQuizQuestions().isEmpty());
        assertTrue(plugin.evidence().stream().anyMatch(item -> item.kind() == Evidence.Kind.EVENT_RECEIVED
                && item.outcome() == Evidence.Outcome.CONFLICT));
    }

    @Test
    void discoveryFailureFailsPullWithoutPartialPage() {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.discovery = request -> {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        };
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        InputFailure failure = assertThrows(InputFailure.class,
                () -> plugin.pull(binding.source(), Optional.empty()));
        assertEquals(InputFailure.Reason.UNAVAILABLE, failure.reason());
        assertTrue(plugin.reminders().isEmpty());
        assertTrue(plugin.evidence().stream().anyMatch(item -> item.kind() == Evidence.Kind.DISCOVERY
                && item.outcome() == Evidence.Outcome.FAILED));
    }

    @Test
    void eventProcessingNeverCallsTransportOrImplementsActionOutput() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        plugin.acceptEvent(open("open", "L1", 10, 1));
        plugin.acceptEvent(quiz("quiz", "L1", 10, 2, "q1"));
        plugin.acceptEvent(attendance("att", "L1", 10, 3, 0, "receipt-1", null));
        plugin.applyDiscoverySnapshot(TestWire.discoveryJson(List.of(
                TestWire.discoveryFields(binding, "L2", "ACTIVE", 11, 1, "课堂发现"))));
        plugin.connectionLost();
        plugin.connectionRestored();
        assertEquals(0, transport.historyCalls);
        assertEquals(0, transport.discoveryCalls);
        assertEquals(0, transport.catalogCalls);
        assertEquals(0, transport.previewCalls);
        assertEquals(0, transport.closeCalls);
        assertTrue(plugin instanceof PullInput);
        assertFalse(PushInput.class.isAssignableFrom(plugin.getClass()));
        assertFalse(ActionOutput.class.isAssignableFrom(plugin.getClass()));
    }

    @Test
    void closeIsIdempotentAndStopsAllWrites() throws Exception {
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        YuketangPlugin plugin = TestWire.plugin(transport, binding);
        plugin.acceptEvent(open("open", "L1", 10, 1));
        plugin.close();
        plugin.close();
        assertEquals(1, transport.closeCalls);
        assertThrows(IllegalStateException.class,
                () -> plugin.acceptEvent(quiz("quiz", "L1", 10, 2, "q1")));
        assertThrows(IllegalStateException.class,
                () -> plugin.applyDiscoverySnapshot(TestWire.emptyDiscovery()));
        assertThrows(IllegalStateException.class, plugin::connectionLost);
        assertTrue(plugin.lessonState(binding.lesson("L1")).isPresent());
        assertEquals(1, plugin.reminders().size());
    }

    private YuketangPlugin newEventPlugin(SourceBinding... bindings) {
        return TestWire.plugin(new TestWire.FakeTransport(), bindings);
    }

    private String open(String frameId, String lessonId, long ordinal, long sequence) {
        return eventJson(binding, frameId, lessonId, ordinal, sequence, "LESSON_OPENED", Map.of());
    }

    private String quiz(String frameId, String lessonId, long ordinal, long sequence, String questionId) {
        return eventJson(binding, frameId, lessonId, ordinal, sequence, "QUIZ",
                Map.of("questionId", questionId));
    }

    private String join(String frameId, String lessonId, long ordinal, long sequence, boolean success) {
        return eventJson(binding, frameId, lessonId, ordinal, sequence, "SELF_JOINED",
                Map.of("success", success));
    }

    private String attendance(String frameId, String lessonId, long ordinal, long sequence, int businessCode,
                              String receiptId, String classroomToken) {
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("businessCode", businessCode);
        if (receiptId != null) {
            extra.put("receiptId", receiptId);
        }
        if (classroomToken != null) {
            extra.put("classroomToken", classroomToken);
        }
        return eventJson(binding, frameId, lessonId, ordinal, sequence, "ATTENDANCE_RESULT", extra);
    }

    private static String eventJson(SourceBinding binding, String frameId, String lessonId, long ordinal,
                                    long sequence, String kind, Map<String, Object> extra) {
        Map<String, Object> fields = TestWire.eventFields(frameId, binding, lessonId, ordinal, sequence, kind);
        fields.putAll(extra);
        return TestWire.json(fields);
    }

}
