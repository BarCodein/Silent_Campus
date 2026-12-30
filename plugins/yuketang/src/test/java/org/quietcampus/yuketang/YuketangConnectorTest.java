package org.quietcampus.yuketang;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizInput;
import org.quietcampus.api.QuizRehearsal;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YuketangConnectorTest {
    @Test void versionedEntryScriptDoesNotEnableOtherCrossOriginRequests() {
        String js = "https://fe-static-yuketang.yuketang.cn/fe/static/vue/2.2.689/login.js";
        assertTrue(YuketangNavigationPolicy.entryBundle(js, "GET", "script", false));
        assertFalse(YuketangNavigationPolicy.entryBundle(js, "POST", "script", false));
        assertFalse(YuketangNavigationPolicy.entryBundle(js, "GET", "script", true));
        assertFalse(YuketangNavigationPolicy.entryBundle(js, "GET", "xhr", false));
        for (String blocked : List.of(js.replace(".cn/", ".cn.example/"), js + "?redirect=1",
                js.replace("login", "live"), js.replace("2.2.689", ".."), js.replace("https:", "http:"))) {
            assertFalse(YuketangNavigationPolicy.entryBundle(blocked, "GET", "script", false));
        }
    }
    private static final SourceKey SOURCE = ConnectorTestSupport.SOURCE;
    private static final String COURSE = ConnectorTestSupport.COURSE;
    private static final String GROUP = ConnectorTestSupport.GROUP;
    private static final String ACCOUNT = ConnectorTestSupport.ACCOUNT;
    private static final String DEPLOYMENT = ConnectorTestSupport.DEPLOYMENT;
    private static final String COURSE_HINT = ConnectorTestSupport.COURSE_HINT;

    @TempDir
    Path profile;

    private final AtomicInteger waits = new AtomicInteger();

    @Test
    void factoryAndOpenValidationPerformNoBrowserIo() throws Exception {
        YuketangConnector connector = new YuketangConnector();
        assertEquals("yuketang", connector.id());
        CourseConnector.Context valid = ConnectorTestSupport.context(profile,
                ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS,
                        CourseConnector.Access.OPEN_NOTICE)));
        try (CourseConnector.Session session = connector.open(valid)) {
            assertEquals("yuketang", session.id());
            assertEquals(1, session.apiMajor());
            assertEquals(CampusPlugin.Origin.LIVE, session.origin());
            assertFalse(QuizDiscovery.class.isAssignableFrom(session.getClass()));
        }
        List<CourseConnector.Binding> invalid = List.of(
                new CourseConnector.Binding(SOURCE, "spoc", COURSE, GROUP,
                        Set.of(CourseConnector.Access.LOGS)),
                new CourseConnector.Binding(SOURCE, "classroom", COURSE, GROUP,
                        Set.of(CourseConnector.Access.TASKS, CourseConnector.Access.PREVIEW)),
                new CourseConnector.Binding(SOURCE, "classroom", COURSE, GROUP,
                        Set.of(CourseConnector.Access.TASKS)),
                new CourseConnector.Binding(new SourceKey("other", "sample", "class-a"), "classroom", COURSE,
                        GROUP, Set.of(CourseConnector.Access.LOGS)),
                new CourseConnector.Binding(SOURCE, "classroom", COURSE, GROUP,
                        Set.of(CourseConnector.Access.LOGS, CourseConnector.Access.TASKS,
                                CourseConnector.Access.PREVIEW, CourseConnector.Access.OPEN_NOTICE)));
        for (CourseConnector.Binding binding : invalid) {
            CourseConnector.Context context = ConnectorTestSupport.context(profile, binding);
            InputFailure failure = assertThrows(InputFailure.class, () -> connector.open(context));
            assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
        }
    }

    @Test
    void matchUsesOnlyDirectoryCardsWithExactLabels() throws Exception {
        ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory().directory(
                ConnectorTestSupport.directory(
                        ConnectorTestSupport.card("其他课程", "其他班", "", 1, ""),
                        ConnectorTestSupport.card(COURSE, "光电\n1 班", "", 1, "")));
        YuketangConnector connector = connector(factory);
        CourseConnector.Match match = connector.match(
                ConnectorTestSupport.selection(profile, Optional.of(GROUP), Optional.of(ACCOUNT)));
        assertEquals(ACCOUNT, match.accountLabel());
        assertEquals(COURSE, match.course());
        assertEquals(GROUP, match.group());
        assertEquals(1, factory.openCalls);
        assertEquals(1, factory.directoryCalls);
        assertEquals(0, factory.logOpenCalls);
        assertEquals(1, factory.sessionCloseCalls);
        assertEquals(profile, factory.lastProfile);
        assertEquals(Duration.ofSeconds(5), factory.lastTimeout);
        assertEquals(List.of(COURSE_HINT), factory.directoryHints);

        ConnectorTestSupport.ScriptedFactory noExpected = ConnectorTestSupport.factory().directory(
                ConnectorTestSupport.directory(ConnectorTestSupport.card(COURSE, GROUP, "", 1, "")));
        CourseConnector.Match second = connector(noExpected).match(
                ConnectorTestSupport.selection(profile, Optional.of(GROUP), Optional.empty()));
        assertEquals(ACCOUNT, second.accountLabel());
        assertEquals(COURSE, second.course());
    }

    @Test
    void matchRejectsDuplicateMissingNeighborAndWrongAccount() throws Exception {
        CourseConnector.Selection selection = ConnectorTestSupport.selection(profile, Optional.of(GROUP),
                Optional.of(ACCOUNT));

        assertMatchFailure(ConnectorTestSupport.factory().directory(ConnectorTestSupport.directory(
                ConnectorTestSupport.card(COURSE, GROUP, "", 1, ""),
                ConnectorTestSupport.card(COURSE, GROUP, "", 1, ""))), selection);
        assertMatchFailure(ConnectorTestSupport.factory().directory(ConnectorTestSupport.directory(
                ConnectorTestSupport.card(COURSE, "隔壁班", "", 1, ""),
                ConnectorTestSupport.card("其他课程", GROUP, "", 1, ""))), selection);
        assertMatchFailure(ConnectorTestSupport.factory().directory(ConnectorTestSupport.directory(
                ConnectorTestSupport.card(COURSE, "", "", 1, ""))), selection);
        assertMatchFailure(ConnectorTestSupport.factory().directory(
                ConnectorTestSupport.directory(YuketangPageState.READY, "其他账号", DEPLOYMENT,
                        ConnectorTestSupport.card(COURSE, GROUP, "", 1, ""))), selection);
        assertMatchFailure(ConnectorTestSupport.factory().directory(
                ConnectorTestSupport.directory(YuketangPageState.READY, "", DEPLOYMENT,
                        ConnectorTestSupport.card(COURSE, GROUP, "", 1, ""))), selection);
        assertMatchFailure(ConnectorTestSupport.factory().directory(
                ConnectorTestSupport.directory(YuketangPageState.READY, ACCOUNT, "",
                        ConnectorTestSupport.card(COURSE, GROUP, "", 1, ""))), selection);
        assertMatchFailure(ConnectorTestSupport.factory().directory(ConnectorTestSupport.directory(
                ConnectorTestSupport.card(COURSE, GROUP, "", 1, ""),
                ConnectorTestSupport.card(COURSE, "光电 2 班", "", 1, ""))),
                ConnectorTestSupport.selection(profile, Optional.empty(), Optional.of(ACCOUNT)));
    }

    @Test
    void failedMatchDoesNotChangePreviouslyConstructedHostBinding() throws Exception {
        CourseConnector.Selection selection = ConnectorTestSupport.selection(profile, Optional.of(GROUP),
                Optional.of(ACCOUNT));
        ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory().directory(
                ConnectorTestSupport.directory(ConnectorTestSupport.card()),
                ConnectorTestSupport.directory(YuketangPageState.READY, "其他账号", DEPLOYMENT,
                        ConnectorTestSupport.card()));
        YuketangConnector connector = connector(factory);
        CourseConnector.Match match = connector.match(selection);
        CourseConnector.Binding existing = new CourseConnector.Binding(SOURCE, "classroom",
                match.course(), match.group(), Set.of(CourseConnector.Access.LOGS));
        assertThrows(InputFailure.class, () -> connector.match(selection));
        assertEquals("classroom", existing.section());
        assertEquals(COURSE, existing.course());
        assertEquals(GROUP, existing.group());
        assertEquals(Set.of(CourseConnector.Access.LOGS), existing.access());
    }

    @Test
    void matchClassifiesStatesRetriesPendingAndHonorsInterrupts() throws Exception {
        CourseConnector.Selection selection = ConnectorTestSupport.selection(profile, Optional.of(GROUP),
                Optional.of(ACCOUNT));

        ConnectorTestSupport.ScriptedFactory pendingThenReady = ConnectorTestSupport.factory().directory(
                ConnectorTestSupport.pendingDirectory(),
                ConnectorTestSupport.directory(ConnectorTestSupport.card(COURSE, GROUP, "", 1, "")));
        assertEquals(COURSE, connector(pendingThenReady).match(selection).course());
        assertEquals(1, waits.get());
        assertEquals(2, pendingThenReady.directoryCalls);

        ConnectorTestSupport.ScriptedFactory pendingForever = ConnectorTestSupport.factory().directory(
                ConnectorTestSupport.pendingDirectory(), ConnectorTestSupport.pendingDirectory(),
                ConnectorTestSupport.pendingDirectory());
        assertMatchFailure(pendingForever, selection, InputFailure.Reason.UNAVAILABLE);
        assertEquals(3, pendingForever.directoryCalls);

        assertMatchFailure(ConnectorTestSupport.factory().directory(ConnectorTestSupport.directory(
                YuketangPageState.LOGIN_REQUIRED, "", "")), selection, InputFailure.Reason.LOGIN_REQUIRED);
        assertMatchFailure(ConnectorTestSupport.factory().directory(ConnectorTestSupport.directory(
                YuketangPageState.UNAVAILABLE, "", "")), selection, InputFailure.Reason.UNAVAILABLE);
        assertMatchFailure(ConnectorTestSupport.factory().directory(ConnectorTestSupport.directory(
                YuketangPageState.INVALID, "", "")), selection, InputFailure.Reason.INVALID_DATA);
        assertMatchFailure(ConnectorTestSupport.factory().directory(ConnectorTestSupport.directory(
                YuketangPageState.UNPUBLISHED, "", "")), selection, InputFailure.Reason.INVALID_DATA);

        ConnectorTestSupport.ScriptedFactory unavailable = ConnectorTestSupport.factory();
        unavailable.openFailure = new InputFailure(InputFailure.Reason.UNAVAILABLE);
        assertMatchFailure(unavailable, selection, InputFailure.Reason.UNAVAILABLE);
        ConnectorTestSupport.ScriptedFactory login = ConnectorTestSupport.factory();
        login.openFailure = new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        assertMatchFailure(login, selection, InputFailure.Reason.LOGIN_REQUIRED);

        ConnectorTestSupport.ScriptedFactory untouched = ConnectorTestSupport.factory();
        CourseConnector.Selection wrongSection = new CourseConnector.Selection(profile, "spoc", COURSE_HINT,
                Optional.of(GROUP), Optional.of(ACCOUNT), ConnectorTestSupport.fixedClock(),
                Duration.ofSeconds(5));
        InputFailure section = assertThrows(InputFailure.class,
                () -> connector(untouched).match(wrongSection));
        assertEquals(InputFailure.Reason.INVALID_DATA, section.reason());
        assertEquals(0, untouched.openCalls);

        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, () -> connector(untouched).match(selection));
            assertEquals(0, untouched.openCalls);
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void pullTwentyThenElevenLogsProducesOnlyLessonsAndStableReplay() throws Exception {
        ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory()
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(ConnectorTestSupport.rows("lesson", 1, 20), false),
                        ConnectorTestSupport.batch(ConnectorTestSupport.rows("lesson", 21, 31), true));
        CourseConnector.Binding binding = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS));
        try (YuketangLiveSession session = open(connector(factory), binding)) {
            PullInput.Page page = session.pull(SOURCE, Optional.empty());
            assertEquals(31, page.items().size());
            assertFalse(page.hasMore());
            assertTrue(page.nextCursor().isPresent());
            assertTrue(page.items().stream().allMatch(item -> item.kind() == RawItem.Kind.LESSON));
            assertEquals("课堂 1", page.items().getFirst().title());
            assertEquals("课堂 31", page.items().getLast().title());
            assertEquals(31, page.items().stream().map(RawItem::key).distinct().count());
            assertEquals(1, page.items().stream().map(RawItem::revision).distinct().count());
            assertEquals(ConnectorTestSupport.NOW, page.items().getFirst().observedAt());
            assertEquals("合成课堂日志正文", page.items().getFirst().body());
            assertEquals(1, factory.openCalls);
            assertEquals(1, factory.logOpenCalls);
            assertEquals(0, factory.directoryCalls);
            assertEquals(0, factory.sessionCloseCalls);

            PullInput.Page replay = session.pull(SOURCE, page.nextCursor());
            assertEquals(page.items(), replay.items());
            assertEquals(page.nextCursor(), replay.nextCursor());
            assertEquals(1, factory.openCalls);
            assertEquals(2, factory.logOpenCalls);
            assertEquals(2, factory.streamCloseCalls);
            assertTrue(session.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_CLASSROOM_LOG
                            && item.outcome() == Evidence.Outcome.OK && item.count() == 31));
        }
        assertEquals(1, factory.sessionCloseCalls);
    }

    @Test
    void completePageMatchesExpectedKeysRevisionsAndCursor() throws Exception {
        ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory()
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(List.of(
                        ConnectorTestSupport.row("lesson-b", 3L, "课堂 B", "课堂日志"),
                        ConnectorTestSupport.row("lesson-a", 2L, "课堂 A", "课堂日志")), true));
        CourseConnector.Binding binding = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS));
        try (YuketangLiveSession session = open(connector(factory), binding)) {
            PullInput.Page page = session.pull(SOURCE, Optional.empty());
            assertEquals(List.of(
                            YuketangLiveKeys.lessonLocalId(DEPLOYMENT, ACCOUNT, COURSE, GROUP, "lesson-b"),
                            YuketangLiveKeys.lessonLocalId(DEPLOYMENT, ACCOUNT, COURSE, GROUP, "lesson-a")),
                    page.items().stream().map(item -> item.key().localId()).toList());
            assertEquals(List.of(3L, 2L),
                    page.items().stream().map(RawItem::revision).toList());
            assertEquals(Optional.of(YuketangLiveCursor.encode(SOURCE, binding)), page.nextCursor());
            assertFalse(page.hasMore());
        }
    }

    @Test
    void logHeadingRequiresExactFullCourseAndGroupLines() throws Exception {
        YuketangLiveParser.HeadingFields exact = YuketangLiveParser.exactLogHeading(
                List.of("物理", "1 班"), "物理", "1 班");
        assertEquals("物理", exact.course());
        assertEquals("1 班", exact.group());
        assertEquals("物理", YuketangLiveParser.exactLogHeading(
                List.of("物理", "1 班", "2026 春"), "物理", "1 班").course());
        assertThrows(InputFailure.class, () -> YuketangLiveParser.exactLogHeading(
                List.of("物理进阶", "1 班"), "物理", "1 班"));
        assertThrows(InputFailure.class, () -> YuketangLiveParser.exactLogHeading(
                List.of("物理", "11 班"), "物理", "1 班"));
        assertThrows(InputFailure.class, () -> YuketangLiveParser.exactLogHeading(
                List.of("物理", "物理进阶", "1 班"), "物理", "1 班"));
        assertThrows(InputFailure.class, () -> YuketangLiveParser.exactLogHeading(
                List.of("物理", "1 班", "11 班"), "物理", "1 班"));
        assertThrows(InputFailure.class, () -> YuketangLiveParser.exactLogHeading(
                List.of("物理", "1 班", "1 班"), "物理", "1 班"));
    }

    @Test
    void reorderedSameDayRowsKeepStableKeysAndReopenCursorReplaysThem() throws Exception {
        ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory()
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(List.of(
                                ConnectorTestSupport.row("lesson-morning", 1L, "课堂", "课堂日志"),
                                ConnectorTestSupport.row("lesson-evening", 1L, "课堂", "课堂日志")), false),
                        ConnectorTestSupport.batch(List.of(
                                ConnectorTestSupport.row("lesson-evening", 1L, "课堂", "课堂日志"),
                                ConnectorTestSupport.row("lesson-morning", 1L, "课堂", "课堂日志"),
                                ConnectorTestSupport.row("lesson-night", 1L, "课堂", "课堂日志")), true));
        CourseConnector.Binding binding = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS));
        List<RawItem> first;
        Optional<String> cursor;
        try (YuketangLiveSession session = open(connector(factory), binding)) {
            PullInput.Page page = session.pull(SOURCE, Optional.empty());
            first = page.items();
            cursor = page.nextCursor();
            assertEquals(3, first.size());
            assertEquals(List.of(
                            YuketangLiveKeys.lessonLocalId(DEPLOYMENT, ACCOUNT, COURSE, GROUP, "lesson-morning"),
                            YuketangLiveKeys.lessonLocalId(DEPLOYMENT, ACCOUNT, COURSE, GROUP, "lesson-evening"),
                            YuketangLiveKeys.lessonLocalId(DEPLOYMENT, ACCOUNT, COURSE, GROUP, "lesson-night")),
                    first.stream().map(item -> item.key().localId()).toList());
        }
        try (YuketangLiveSession reopened = open(connector(factory), binding)) {
            PullInput.Page replay = reopened.pull(SOURCE, cursor);
            assertEquals(first, replay.items());
            assertEquals(cursor, replay.nextCursor());
        }
    }

    @Test
    void failedPartialReadThenSameSessionRecoveryAndReopenReturnAllRows() throws Exception {
        ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory()
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(ConnectorTestSupport.rows("lesson", 1, 20), false));
        CourseConnector.Binding binding = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS));
        List<RawItem> complete;
        Optional<String> completeCursor;
        try (YuketangLiveSession session = open(connector(factory), binding)) {
            assertThrows(InputFailure.class, () -> session.pull(SOURCE, Optional.empty()));
            assertTrue(session.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_CLASSROOM_LOG
                            && item.outcome() == Evidence.Outcome.FAILED));
            factory.batches(ConnectorTestSupport.batch(ConnectorTestSupport.rows("lesson", 1, 20), false),
                    ConnectorTestSupport.batch(ConnectorTestSupport.rows("lesson", 21, 31), true));
            PullInput.Page resumed = session.pull(SOURCE, Optional.empty());
            complete = resumed.items();
            completeCursor = resumed.nextCursor();
            assertEquals(31, complete.size());
            assertEquals(31, complete.stream().map(RawItem::key).distinct().count());
            List<String> expected = new ArrayList<>();
            for (int index = 1; index <= 31; index++) {
                expected.add(YuketangLiveKeys.lessonLocalId(DEPLOYMENT, ACCOUNT, COURSE, GROUP,
                        "lesson-" + index));
            }
            assertEquals(expected, complete.stream().map(item -> item.key().localId()).toList());
        }
        try (YuketangLiveSession reopened = open(connector(factory), binding)) {
            PullInput.Page replay = reopened.pull(SOURCE, completeCursor);
            assertEquals(complete, replay.items());
            assertEquals(completeCursor, replay.nextCursor());
        }
    }

    @Test
    void scrollOverlapAndFirstBlankScreenRecoverWithoutDuplicates() throws Exception {
        YuketangLogHeaderView pendingHeader = ConnectorTestSupport.header(YuketangPageState.PENDING, "", "",
                "", "", false, YuketangTaskAvailability.UNKNOWN);
        ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory()
                .header(pendingHeader, ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.pendingBatch(),
                        ConnectorTestSupport.batch(ConnectorTestSupport.rows("lesson", 1, 20), false),
                        ConnectorTestSupport.batch(ConnectorTestSupport.rows("lesson", 18, 31), true));
        CourseConnector.Binding binding = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS));
        try (YuketangLiveSession session = open(connector(factory), binding)) {
            PullInput.Page page = session.pull(SOURCE, Optional.empty());
            assertEquals(31, page.items().size());
            assertEquals(List.of("课堂 1", "课堂 20", "课堂 21", "课堂 31"),
                    List.of(page.items().get(0).title(), page.items().get(19).title(),
                            page.items().get(20).title(), page.items().get(30).title()));
            assertEquals(31, page.items().stream().map(RawItem::key).distinct().count());
            assertTrue(waits.get() >= 2);
            assertEquals(1, factory.logOpenCalls);
            assertEquals(1, factory.streamCloseCalls);
        }
    }

    @Test
    void changedLogContentWithoutHigherRevisionIsRejectedAndOldRecordIsKept() throws Exception {
        ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory()
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(List.of(
                        ConnectorTestSupport.row("lesson-1", 1L, "课堂 原文", "原文正文")), true));
        CourseConnector.Binding binding = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS));
        try (YuketangLiveSession session = open(connector(factory), binding)) {
            PullInput.Page first = session.pull(SOURCE, Optional.empty());
            RawItem original = first.items().getFirst();
            RawItem keptByHost = original;
            factory.batches(ConnectorTestSupport.batch(List.of(
                    ConnectorTestSupport.row("lesson-1", 1L, "课堂 改文", "改后的正文")), true));
            InputFailure conflict = assertThrows(InputFailure.class,
                    () -> session.pull(SOURCE, Optional.empty()));
            assertEquals(InputFailure.Reason.INVALID_DATA, conflict.reason());
            assertEquals(original, keptByHost);
            assertTrue(session.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_CLASSROOM_LOG
                            && item.outcome() == Evidence.Outcome.REJECTED));
            factory.batches(ConnectorTestSupport.batch(List.of(
                    ConnectorTestSupport.row("lesson-1", 1L, "课堂 原文", "原文正文")), true));
            assertEquals(original, session.pull(SOURCE, Optional.empty()).items().getFirst());
        }
    }

    @Test
    void logFailureAfterSuccessKeepsCommittedCursorAndEarlierEvidence() throws Exception {
        ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory()
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(ConnectorTestSupport.rows("lesson", 1, 20), false),
                        ConnectorTestSupport.batch(ConnectorTestSupport.rows("lesson", 21, 31), true));
        CourseConnector.Binding binding = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS));
        List<RawItem> first;
        Optional<String> committed;
        try (YuketangLiveSession session = open(connector(factory), binding)) {
            PullInput.Page page = session.pull(SOURCE, Optional.empty());
            first = page.items();
            committed = page.nextCursor();
            assertEquals(31, first.size());
            assertTrue(committed.isPresent());

            // The next read stops after a partial batch and must not replace the committed page.
            factory.batches(ConnectorTestSupport.batch(ConnectorTestSupport.rows("lesson", 1, 20), false));
            InputFailure failure = assertThrows(InputFailure.class,
                    () -> session.pull(SOURCE, committed));
            assertEquals(InputFailure.Reason.UNAVAILABLE, failure.reason());
            assertTrue(session.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_CLASSROOM_LOG
                            && item.outcome() == Evidence.Outcome.FAILED));
            assertTrue(session.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_CLASSROOM_LOG
                            && item.outcome() == Evidence.Outcome.OK && item.count() == 31));

            factory.batches(ConnectorTestSupport.batch(ConnectorTestSupport.rows("lesson", 1, 20), false),
                    ConnectorTestSupport.batch(ConnectorTestSupport.rows("lesson", 21, 31), true));
            PullInput.Page retry = session.pull(SOURCE, committed);
            assertEquals(first, retry.items());
            assertEquals(committed, retry.nextCursor());
        }
        try (YuketangLiveSession reopened = open(connector(factory), binding)) {
            PullInput.Page replay = reopened.pull(SOURCE, committed);
            assertEquals(first, replay.items());
            assertEquals(committed, replay.nextCursor());
            assertEquals(31, replay.items().stream().map(RawItem::key).distinct().count());
        }
    }

    @Test
    void overlappingBatchConflictRejectsWholePullWithoutPartialCommit() throws Exception {
        ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory()
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(List.of(
                                ConnectorTestSupport.row("lesson-1", 1L, "课堂 1", "课堂日志")), false),
                        ConnectorTestSupport.batch(List.of(
                                ConnectorTestSupport.row("lesson-1", 2L, "课堂 1", "课堂日志")), true));
        CourseConnector.Binding binding = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS));
        try (YuketangLiveSession session = open(connector(factory), binding)) {
            InputFailure failure = assertThrows(InputFailure.class,
                    () -> session.pull(SOURCE, Optional.empty()));
            assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
            assertTrue(session.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_CLASSROOM_LOG
                            && item.outcome() == Evidence.Outcome.REJECTED));
            assertTrue(session.evidence().stream().noneMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_CLASSROOM_LOG
                            && item.outcome() == Evidence.Outcome.OK));

            factory.batches(ConnectorTestSupport.batch(List.of(
                            ConnectorTestSupport.row("lesson-1", 1L, "课堂 1", "课堂日志")), false),
                    ConnectorTestSupport.batch(List.of(
                            ConnectorTestSupport.row("lesson-1", 1L, "课堂 1", "课堂日志")), true));
            PullInput.Page page = session.pull(SOURCE, Optional.empty());
            assertEquals(1, page.items().size());
            assertTrue(page.nextCursor().isPresent());
            assertFalse(page.hasMore());
        }
    }

    @Test
    void liveKeysDistinguishDeploymentAccountCourseGroupAndLesson() {
        String base = YuketangLiveKeys.lessonLocalId("d1", "a", "course", "group", "lesson");
        assertEquals(base, YuketangLiveKeys.lessonLocalId("d1", "a", "course", "group", "lesson"));
        assertNotEquals(base, YuketangLiveKeys.lessonLocalId("d2", "a", "course", "group", "lesson"));
        assertNotEquals(base, YuketangLiveKeys.lessonLocalId("d1", "b", "course", "group", "lesson"));
        assertNotEquals(base, YuketangLiveKeys.lessonLocalId("d1", "a", "other", "group", "lesson"));
        assertNotEquals(base, YuketangLiveKeys.lessonLocalId("d1", "a", "course", "other", "lesson"));
        assertNotEquals(base, YuketangLiveKeys.lessonLocalId("d1", "a", "course", "group", "other"));
        String notice = YuketangLiveKeys.announcementLocalId("d1", "a", "course", "group", "notice");
        assertNotEquals(base, notice);
        assertEquals(notice, YuketangLiveKeys.announcementLocalId("d1", "a", "course", "group", "notice"));
    }

    @Test
    void explicitTaskAndLogUnpublishedEvidenceIsNotAFailureOrTaskInvention() throws Exception {
        CourseConnector.Binding withTasks = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS,
                CourseConnector.Access.TASKS));
        for (YuketangTaskAvailability availability : List.of(YuketangTaskAvailability.UNPUBLISHED,
                YuketangTaskAvailability.EMPTY_CONFIRMED)) {
            ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory()
                    .header(ConnectorTestSupport.header(availability))
                    .batches(ConnectorTestSupport.batch(List.of(), true));
            try (YuketangLiveSession session = open(connector(factory), withTasks)) {
                PullInput.Page page = session.pull(SOURCE, Optional.empty());
                assertTrue(page.items().isEmpty());
                assertTrue(page.nextCursor().isPresent());
                assertFalse(page.hasMore());
                assertTrue(session.evidence().stream().anyMatch(item ->
                        item.kind() == Evidence.Kind.CONNECTOR_TASKS
                                && item.outcome() == (availability == YuketangTaskAvailability.UNPUBLISHED
                                ? Evidence.Outcome.UNPUBLISHED : Evidence.Outcome.OK)));
                assertEquals(1, factory.streamCloseCalls);
            }
        }
        for (YuketangTaskAvailability availability : List.of(YuketangTaskAvailability.PRESENT,
                YuketangTaskAvailability.UNKNOWN)) {
            ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory()
                    .header(ConnectorTestSupport.header(availability))
                    .batches(ConnectorTestSupport.batch(
                            List.of(ConnectorTestSupport.row("lesson-1", "课堂 1")), true));
            try (YuketangLiveSession session = open(connector(factory), withTasks)) {
                PullInput.Page page = session.pull(SOURCE, Optional.empty());
                assertEquals(1, page.items().size());
                assertEquals(RawItem.Kind.LESSON, page.items().getFirst().kind());
                assertTrue(page.items().stream().noneMatch(item -> item.kind() == RawItem.Kind.QUIZ
                        || item.kind() == RawItem.Kind.ASSIGNMENT));
                assertTrue(session.evidence().stream().anyMatch(item ->
                        item.kind() == Evidence.Kind.CONNECTOR_TASKS
                                && item.outcome() == Evidence.Outcome.UNKNOWN));
            }
        }
        ConnectorTestSupport.ScriptedFactory ignoredTasks = ConnectorTestSupport.factory()
                .header(ConnectorTestSupport.header(YuketangTaskAvailability.PRESENT))
                .batches(ConnectorTestSupport.batch(List.of(ConnectorTestSupport.row("lesson-1", "课堂 1")),
                        true));
        CourseConnector.Binding logsOnly = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS));
        try (YuketangLiveSession session = open(connector(ignoredTasks), logsOnly)) {
            assertEquals(1, session.pull(SOURCE, Optional.empty()).items().size());
        }

        ConnectorTestSupport.ScriptedFactory logsUnpublished = ConnectorTestSupport.factory()
                .header(ConnectorTestSupport.header(YuketangPageState.UNPUBLISHED, ACCOUNT, DEPLOYMENT,
                        COURSE, GROUP, true, YuketangTaskAvailability.UNPUBLISHED));
        try (YuketangLiveSession session = open(connector(logsUnpublished), logsOnly)) {
            PullInput.Page page = session.pull(SOURCE, Optional.empty());
            assertTrue(page.items().isEmpty());
            assertTrue(page.nextCursor().isPresent());
            assertTrue(session.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_CLASSROOM_LOG
                            && item.outcome() == Evidence.Outcome.UNPUBLISHED));
        }
        ConnectorTestSupport.ScriptedFactory batchUnpublished = ConnectorTestSupport.factory()
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(YuketangPageState.UNPUBLISHED, List.of(), false));
        try (YuketangLiveSession session = open(connector(batchUnpublished), logsOnly)) {
            assertTrue(session.pull(SOURCE, Optional.empty()).items().isEmpty());
            assertTrue(session.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_CLASSROOM_LOG
                            && item.outcome() == Evidence.Outcome.UNPUBLISHED));
        }
    }

    @Test
    void missingEntryMissingEndAndUnavailableStatesFailClosed() throws Exception {
        CourseConnector.Binding binding = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS));
        YuketangLogHeaderView noEntry = ConnectorTestSupport.header(YuketangPageState.READY, ACCOUNT,
                DEPLOYMENT, COURSE, GROUP, false, YuketangTaskAvailability.UNKNOWN);
        assertPullFailure(ConnectorTestSupport.factory().header(noEntry), binding,
                InputFailure.Reason.UNAVAILABLE);
        assertPullFailure(ConnectorTestSupport.factory().header(ConnectorTestSupport.header())
                        .batches(ConnectorTestSupport.batch(ConnectorTestSupport.rows("lesson", 1, 5), false)),
                binding, InputFailure.Reason.UNAVAILABLE);
        assertPullFailure(ConnectorTestSupport.factory().header(ConnectorTestSupport.header())
                        .batches(ConnectorTestSupport.batch(YuketangPageState.UNAVAILABLE, List.of(), false)),
                binding, InputFailure.Reason.UNAVAILABLE);
        assertPullFailure(ConnectorTestSupport.factory().header(ConnectorTestSupport.header())
                        .batches(ConnectorTestSupport.batch(YuketangPageState.INVALID, List.of(), false)),
                binding, InputFailure.Reason.INVALID_DATA);
        assertPullFailure(ConnectorTestSupport.factory().header(ConnectorTestSupport.header(
                        YuketangPageState.UNAVAILABLE, "", "", "", "", false, YuketangTaskAvailability.UNKNOWN)),
                binding, InputFailure.Reason.UNAVAILABLE);
        assertPullFailure(ConnectorTestSupport.factory().header(ConnectorTestSupport.header(
                        YuketangPageState.INVALID, "", "", "", "", false, YuketangTaskAvailability.UNKNOWN)),
                binding, InputFailure.Reason.INVALID_DATA);
        YuketangLogHeaderView pendingHeader = ConnectorTestSupport.header(YuketangPageState.PENDING, "", "",
                "", "", false, YuketangTaskAvailability.UNKNOWN);
        assertPullFailure(ConnectorTestSupport.factory().header(pendingHeader, pendingHeader, pendingHeader),
                binding, InputFailure.Reason.UNAVAILABLE);
        ConnectorTestSupport.ScriptedFactory openFailure = ConnectorTestSupport.factory();
        openFailure.openFailure = new InputFailure(InputFailure.Reason.UNAVAILABLE);
        assertPullFailure(openFailure, binding, InputFailure.Reason.UNAVAILABLE);

        ConnectorTestSupport.ScriptedFactory empty = ConnectorTestSupport.factory()
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(List.of(), true));
        try (YuketangLiveSession session = open(connector(empty), binding)) {
            PullInput.Page page = session.pull(SOURCE, Optional.empty());
            assertTrue(page.items().isEmpty());
            assertFalse(page.hasMore());
            assertTrue(page.nextCursor().isPresent());
            assertTrue(session.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_CLASSROOM_LOG
                            && item.outcome() == Evidence.Outcome.OK && item.count() == 0));
        }
    }

    @Test
    void wrongAccountCourseClassAndLoginAreRejected() throws Exception {
        CourseConnector.Binding binding = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS,
                CourseConnector.Access.OPEN_NOTICE));
        assertPullFailure(ConnectorTestSupport.factory().directory(ConnectorTestSupport.directory(
                                ConnectorTestSupport.card(COURSE, GROUP, "", 1, "")))
                        .header(ConnectorTestSupport.header(YuketangPageState.READY, ACCOUNT, DEPLOYMENT,
                                "另一门课", GROUP, true, YuketangTaskAvailability.UNKNOWN)),
                binding, InputFailure.Reason.INVALID_DATA);
        assertPullFailure(ConnectorTestSupport.factory().directory(ConnectorTestSupport.directory(
                                ConnectorTestSupport.card(COURSE, GROUP, "", 1, "")))
                        .header(ConnectorTestSupport.header(YuketangPageState.READY, ACCOUNT, DEPLOYMENT,
                                COURSE, "另一个班", true, YuketangTaskAvailability.UNKNOWN)),
                binding, InputFailure.Reason.INVALID_DATA);
        assertPullFailure(ConnectorTestSupport.factory().directory(ConnectorTestSupport.directory(
                                ConnectorTestSupport.card(COURSE, GROUP, "", 1, "")))
                        .header(ConnectorTestSupport.header(YuketangPageState.READY, "其他账号", DEPLOYMENT,
                                COURSE, GROUP, true, YuketangTaskAvailability.UNKNOWN)),
                binding, InputFailure.Reason.INVALID_DATA);
        assertPullFailure(ConnectorTestSupport.factory().directory(ConnectorTestSupport.directory(
                                ConnectorTestSupport.card(COURSE, GROUP, "", 1, "")))
                        .header(ConnectorTestSupport.header(YuketangPageState.READY, ACCOUNT, "",
                                COURSE, GROUP, true, YuketangTaskAvailability.UNKNOWN)),
                binding, InputFailure.Reason.INVALID_DATA);
        assertPullFailure(ConnectorTestSupport.factory().directory(ConnectorTestSupport.directory(
                                YuketangPageState.LOGIN_REQUIRED, "", "")), binding,
                InputFailure.Reason.LOGIN_REQUIRED);
        assertPullFailure(ConnectorTestSupport.factory().directory(ConnectorTestSupport.directory(
                                ConnectorTestSupport.card(COURSE, GROUP, "", 1, "")))
                        .header(ConnectorTestSupport.header(YuketangPageState.LOGIN_REQUIRED, "", "",
                                "", "", false, YuketangTaskAvailability.UNKNOWN)),
                binding, InputFailure.Reason.LOGIN_REQUIRED);
        assertPullFailure(ConnectorTestSupport.factory().directory(ConnectorTestSupport.directory(
                                ConnectorTestSupport.card(COURSE, GROUP, "", 1, "")))
                        .header(ConnectorTestSupport.header())
                        .batches(ConnectorTestSupport.batch(YuketangPageState.LOGIN_REQUIRED, List.of(), false)),
                binding, InputFailure.Reason.LOGIN_REQUIRED);
        ConnectorTestSupport.ScriptedFactory wrongDirectoryAccount = ConnectorTestSupport.factory().directory(
                ConnectorTestSupport.directory(YuketangPageState.READY, "其他账号", DEPLOYMENT,
                        ConnectorTestSupport.card(COURSE, GROUP, "", 1, "")));
        try (YuketangLiveSession session = open(connector(wrongDirectoryAccount), binding)) {
            InputFailure failure = assertThrows(InputFailure.class,
                    () -> session.pull(SOURCE, Optional.empty()));
            assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
            assertEquals(0, wrongDirectoryAccount.logOpenCalls);
        }
    }

    @Test
    void liveCardNeverNavigatesToLogsOrAdvancesTheirCursor() throws Exception {
        var card = ConnectorTestSupport.card(COURSE, GROUP, "notice-1", 3, "正在上课，进入课堂");
        var factory = ConnectorTestSupport.factory().directory(ConnectorTestSupport.directory(card),
                ConnectorTestSupport.directory(card));
        factory.separateLogs = false;
        var binding = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS,
                CourseConnector.Access.TASKS, CourseConnector.Access.OPEN_NOTICE));
        var cursor = Optional.of(YuketangLiveCursor.encode(SOURCE, binding));
        try (var live = open(connector(factory), binding)) {
            var first = live.pull(SOURCE, Optional.empty());
            assertTrue(first.nextCursor().isEmpty());
            assertEquals(1, first.items().size());
            assertEquals(RawItem.Kind.ANNOUNCEMENT, first.items().getFirst().kind());
            var next = live.pull(SOURCE, cursor);
            assertEquals(cursor, next.nextCursor());
            assertEquals(first.items(), next.items());
            assertEquals(0, factory.logOpenCalls);
            assertEquals(2, factory.sessionCloseCalls);
            assertTrue(live.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_CLASSROOM_LOG && item.outcome() == Evidence.Outcome.UNKNOWN));
        }
    }

    @Test
    void openNoticeBecomesOnlyAnnouncementAndNeverProvesAttendance() throws Exception {
        ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory()
                .directory(ConnectorTestSupport.directory(
                        ConnectorTestSupport.card(COURSE, GROUP, "notice-1", 3, "正在上课，进入课堂")))
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(List.of(ConnectorTestSupport.row("lesson-1", "课堂 1")),
                        true));
        CourseConnector.Binding binding = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS,
                CourseConnector.Access.OPEN_NOTICE));
        try (YuketangLiveSession session = open(connector(factory), binding)) {
            PullInput.Page page = session.pull(SOURCE, Optional.empty());
            assertEquals(2, page.items().size());
            RawItem announcement = page.items().getFirst();
            assertEquals(RawItem.Kind.ANNOUNCEMENT, announcement.kind());
            assertEquals(3, announcement.revision());
            assertEquals("光学 基础 · 开课提示", announcement.title());
            assertEquals(RawItem.Kind.LESSON, page.items().getLast().kind());
            assertEquals(ConnectorTestSupport.NOW, announcement.observedAt());
            assertEquals(1, factory.directoryCalls);
            assertEquals(1, factory.logOpenCalls);
            assertTrue(session.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_OPEN_NOTICE
                            && item.outcome() == Evidence.Outcome.OK && item.count() == 1));

            PullInput.Page replay = session.pull(SOURCE, page.nextCursor());
            assertEquals(page.items(), replay.items());
            assertEquals(2, factory.directoryCalls);
            Map<ItemKey, RawItem> host = new LinkedHashMap<>();
            for (RawItem item : page.items()) {
                host.put(item.key(), item);
            }
            for (RawItem item : replay.items()) {
                host.putIfAbsent(item.key(), item);
            }
            assertEquals(2, host.size());
        }

        ConnectorTestSupport.ScriptedFactory ambiguous = ConnectorTestSupport.factory()
                .directory(ConnectorTestSupport.directory(
                        ConnectorTestSupport.card(COURSE, GROUP, "notice-1", 1, "正在上课"),
                        ConnectorTestSupport.card(COURSE, GROUP, "notice-2", 1, "直播提示")))
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(List.of(ConnectorTestSupport.row("lesson-1", "课堂 1")),
                        true));
        try (YuketangLiveSession session = open(connector(ambiguous), binding)) {
            PullInput.Page page = session.pull(SOURCE, Optional.empty());
            assertEquals(1, page.items().size());
            assertEquals(RawItem.Kind.LESSON, page.items().getFirst().kind());
            assertTrue(session.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_OPEN_NOTICE
                            && item.outcome() == Evidence.Outcome.UNKNOWN));
        }

        ConnectorTestSupport.ScriptedFactory missingKey = ConnectorTestSupport.factory()
                .directory(ConnectorTestSupport.directory(
                        ConnectorTestSupport.card(COURSE, GROUP, "", 0, "正在上课")))
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(List.of(), true));
        missingKey.separateLogs = false;
        try (YuketangLiveSession session = open(connector(missingKey), binding)) {
            PullInput.Page page = session.pull(SOURCE, Optional.empty());
            assertTrue(page.items().isEmpty());
            assertTrue(page.nextCursor().isEmpty());
            assertEquals(0, missingKey.logOpenCalls);
            assertTrue(session.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_OPEN_NOTICE
                            && item.outcome() == Evidence.Outcome.UNKNOWN));
        }

        ConnectorTestSupport.ScriptedFactory unavailableDirectory = ConnectorTestSupport.factory()
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(List.of(ConnectorTestSupport.row("lesson-1", "课堂 1")),
                        true));
        unavailableDirectory.directoryFailure = new InputFailure(InputFailure.Reason.UNAVAILABLE);
        try (YuketangLiveSession session = open(connector(unavailableDirectory), binding)) {
            PullInput.Page page = session.pull(SOURCE, Optional.empty());
            assertEquals(1, page.items().size());
            assertTrue(session.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_DIRECTORY
                            && item.outcome() == Evidence.Outcome.FAILED));
            assertTrue(session.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_OPEN_NOTICE
                            && item.outcome() == Evidence.Outcome.UNKNOWN));
        }
    }

    @Test
    void crossBindingCursorInterruptAndCloseReopen() throws Exception {
        SourceKey otherSource = new SourceKey("yuketang", "sample", "class-b");
        CourseConnector.Binding first = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS));
        CourseConnector.Binding second = ConnectorTestSupport.binding(otherSource, COURSE, GROUP,
                Set.of(CourseConnector.Access.LOGS));
        ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory()
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(List.of(ConnectorTestSupport.row("lesson-1", "课堂 1")),
                        true));
        CourseConnector.Context context = ConnectorTestSupport.context(profile, first, second);
        YuketangConnector connector = connector(factory);
        try (YuketangLiveSession session = (YuketangLiveSession) connector.open(context)) {
            PullInput.Page page = session.pull(SOURCE, Optional.empty());
            int logs = factory.logOpenCalls;
            InputFailure cursorFailure = assertThrows(InputFailure.class,
                    () -> session.pull(otherSource, page.nextCursor()));
            assertEquals(InputFailure.Reason.INVALID_DATA, cursorFailure.reason());
            assertEquals(logs, factory.logOpenCalls);
            assertEquals(1, factory.openCalls);
            InputFailure malformed = assertThrows(InputFailure.class,
                    () -> session.pull(SOURCE, Optional.of("not-a-live-cursor")));
            assertEquals(InputFailure.Reason.INVALID_DATA, malformed.reason());
            assertEquals(1, session.pull(otherSource, Optional.empty()).items().size());
        }

        ConnectorTestSupport.ScriptedFactory interruptedFactory = ConnectorTestSupport.factory()
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(List.of(ConnectorTestSupport.row("lesson-1", "课堂 1")),
                        true));
        interruptedFactory.interruptOnBatch = true;
        try (YuketangLiveSession session = open(connector(interruptedFactory), first)) {
            assertThrows(InterruptedException.class, () -> session.pull(SOURCE, Optional.empty()));
            Thread.interrupted();
            assertEquals(1, interruptedFactory.sessionCloseCalls);
        }
        ConnectorTestSupport.ScriptedFactory interruptBefore = ConnectorTestSupport.factory();
        Thread.currentThread().interrupt();
        try {
            try (YuketangLiveSession interrupted = open(connector(interruptBefore), first)) {
                assertThrows(InterruptedException.class, () -> interrupted.pull(SOURCE, Optional.empty()));
                assertEquals(0, interruptBefore.openCalls);
            }
        } finally {
            Thread.interrupted();
        }

        ConnectorTestSupport.ScriptedFactory reopenedFactory = ConnectorTestSupport.factory()
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(List.of(ConnectorTestSupport.row("lesson-1", "课堂 1")),
                        true));
        YuketangConnector reopened = connector(reopenedFactory);
        YuketangLiveSession session = (YuketangLiveSession) reopened.open(
                ConnectorTestSupport.context(profile, first));
        session.close();
        session.close();
        assertEquals(0, reopenedFactory.openCalls);
        assertThrows(IllegalStateException.class, () -> session.pull(SOURCE, Optional.empty()));
        YuketangLiveSession secondSession = (YuketangLiveSession) reopened.open(
                ConnectorTestSupport.context(profile, first));
        assertEquals(1, secondSession.pull(SOURCE, Optional.empty()).items().size());
        assertEquals(1, reopenedFactory.openCalls);
        secondSession.close();
        assertEquals(1, reopenedFactory.sessionCloseCalls);
    }

    @Test
    void navigationPolicyRestrictsRequestsAndClicks() {
        for (String path : java.util.List.of("/web#/lesson/2", "/web?next=join", "/web/%73ign-in",
                "/web/submit", "/web#/%256aoin", "/web?redirect=https://example.invalid")) {
            String url = "https://www.yuketang.cn" + path;
            assertFalse(YuketangNavigationPolicy.allowedRequest(url, "GET", true));
            assertFalse(YuketangNavigationPolicy.allowedPageUrl(url));
        }
        assertFalse(YuketangNavigationPolicy.allowedPageUrl("https://www.yuketang.cn:9999/web"));
        assertTrue(YuketangNavigationPolicy.allowedRequest("https://www.yuketang.cn/web", "GET", true));
        assertTrue(YuketangNavigationPolicy.allowedRequest(
                "https://www.yuketang.cn/web/student/course/1", "GET", true));
        assertFalse(YuketangNavigationPolicy.allowedRequest("http://www.yuketang.cn/web", "GET", true));
        assertFalse(YuketangNavigationPolicy.allowedRequest("https://evil.example/web", "GET", true));
        assertFalse(YuketangNavigationPolicy.allowedRequest("https://www.yuketang.cn/web", "POST", true));
        assertFalse(YuketangNavigationPolicy.allowedRequest(
                "https://www.yuketang.cn/web/student/lesson/1", "GET", true));
        assertFalse(YuketangNavigationPolicy.allowedRequest(
                "https://www.yuketang.cn/web/student/quiz/1", "GET", true));
        assertTrue(YuketangNavigationPolicy.allowedRequest(
                "https://www.yuketang.cn/api/course/list", "GET", false));
        assertFalse(YuketangNavigationPolicy.allowedRequest(
                "https://www.yuketang.cn/api/course/list", "POST", false));
        assertTrue(YuketangNavigationPolicy.allowedRequest("data:image/png;base64,AA==", "GET", false));
        assertTrue(YuketangNavigationPolicy.allowedPageUrl(YuketangNavigationPolicy.OFFICIAL_WEB));
        assertTrue(YuketangNavigationPolicy.allowedPageUrl(
                "https://www.yuketang.cn/web/student/course/1"));
        assertFalse(YuketangNavigationPolicy.allowedPageUrl(
                "https://www.yuketang.cn/web/student/lesson/1"));
        assertTrue(YuketangNavigationPolicy.allowedClick("我听的课", null));
        assertTrue(YuketangNavigationPolicy.allowedClick("课堂", null));
        assertTrue(YuketangNavigationPolicy.allowedClick("学习日志", null));
        assertTrue(YuketangNavigationPolicy.allowedClick(COURSE, COURSE));
        assertFalse(YuketangNavigationPolicy.allowedClick("进入课堂", COURSE));
        assertFalse(YuketangNavigationPolicy.allowedClick("上课", COURSE));
        assertFalse(YuketangNavigationPolicy.allowedClick("直播", COURSE));
        assertFalse(YuketangNavigationPolicy.allowedClick("签到", COURSE));

        assertTrue(YuketangNavigationPolicy.exactReadOnlyRequest(
                YuketangNavigationPolicy.BINDING_PROBE, "GET", "xhr", false, false));
        assertFalse(YuketangNavigationPolicy.exactReadOnlyRequest(
                YuketangNavigationPolicy.BINDING_PROBE, "POST", "xhr", false, false));
        assertFalse(YuketangNavigationPolicy.exactReadOnlyRequest(
                YuketangNavigationPolicy.BINDING_PROBE, "GET", "fetch", false, false));
        assertFalse(YuketangNavigationPolicy.exactReadOnlyRequest(
                YuketangNavigationPolicy.BINDING_PROBE + "1", "GET", "xhr", false, false));
        assertFalse(YuketangNavigationPolicy.exactReadOnlyRequest(
                YuketangNavigationPolicy.BINDING_PROBE, "GET", "xhr", false, true));
        assertTrue(YuketangNavigationPolicy.exactReadOnlyRequest(
                YuketangNavigationPolicy.STUDENT_WEB, "GET", "document", true, false));
        assertFalse(YuketangNavigationPolicy.exactReadOnlyRequest(
                YuketangNavigationPolicy.STUDENT_WEB, "GET", "document", false, false));
        assertFalse(YuketangNavigationPolicy.exactReadOnlyRequest(
                YuketangNavigationPolicy.STUDENT_WEB, "GET", "document", true, true));
        assertTrue(YuketangNavigationPolicy.allowedPageUrl(YuketangNavigationPolicy.STUDENT_WEB));
        assertFalse(YuketangNavigationPolicy.allowedPageUrl(
                YuketangNavigationPolicy.STUDENT_WEB + "?x=1"));
        assertFalse(YuketangNavigationPolicy.allowedPageUrl(
                YuketangNavigationPolicy.STUDENT_WEB + "/"));
        assertFalse(YuketangNavigationPolicy.allowedPageUrl(
                YuketangNavigationPolicy.STUDENT_WEB + "#x"));
        for (String script : java.util.List.of(
                "https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/js/manifest.535be0da.js",
                "https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/js/vendors.22e487ed.js",
                "https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/js/pc.6007c53f.js",
                "https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/js/lang-zh_CN-js.dd90445e.js")) {
            assertTrue(YuketangNavigationPolicy.exactReadOnlyRequest(
                    script, "GET", "script", false, false));
            assertFalse(YuketangNavigationPolicy.exactReadOnlyRequest(
                    script + "?x=1", "GET", "script", false, false));
            assertFalse(YuketangNavigationPolicy.exactReadOnlyRequest(
                    script, "GET", "fetch", false, false));
            assertFalse(YuketangNavigationPolicy.exactReadOnlyRequest(
                    script, "GET", "script", false, true));
        }
        assertFalse(YuketangNavigationPolicy.exactReadOnlyRequest(
                "https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.401/js/pc.6007c53f.js",
                "GET", "script", false, false));
        assertFalse(YuketangNavigationPolicy.exactReadOnlyRequest(
                "https://www.yuketang.cn/api/web/checkin/other?user_id=", "GET", "xhr", false, false));
        assertTrue(YuketangNavigationPolicy.studentPageLocation(
                "https://www.yuketang.cn/v2/web/index"));
        assertTrue(YuketangNavigationPolicy.allowedPageUrl(
                "https://www.yuketang.cn/v2/web/index"));
        assertFalse(YuketangNavigationPolicy.studentPageLocation(
                "https://www.yuketang.cn/v2/web/index?x=1"));
        assertFalse(YuketangNavigationPolicy.studentPageLocation(
                "https://www.yuketang.cn/v2/web/index#x"));
        assertFalse(YuketangNavigationPolicy.allowedPageUrl(
                "https://www.yuketang.cn/v2/web/index?x=1"));
        assertFalse(YuketangNavigationPolicy.allowedPageUrl(
                "https://www.yuketang.cn/v2/web/index/lesson"));
        assertFalse(YuketangNavigationPolicy.allowedRequest(
                "https://www.yuketang.cn/v2/web/index", "GET", true));
        assertFalse(YuketangNavigationPolicy.studentPageLocation(
                "https://www.yuketang.cn/v2/web/index/"));
        assertFalse(YuketangNavigationPolicy.studentPageLocation(
                "https://www.yuketang.cn/v2/web/studentLog/123"));
        assertFalse(YuketangNavigationPolicy.studentPageLocation(
                "https://www.yuketang.cn/v2/web/other"));
        YuketangOfficialDirectory.Course target = new YuketangOfficialDirectory.Course(
                "123", "课", "班", "19", "3", "");
        String logPageBase = "https://www.yuketang.cn/v2/web/studentLog/123"
                + "?university_id=19&platform_id=3&classroom_id=123&content_url=";
        assertTrue(YuketangNavigationPolicy.logPageLocation(logPageBase, target));
        assertTrue(YuketangNavigationPolicy.logPageLocation(logPageBase + "&agent_id=7",
                new YuketangOfficialDirectory.Course("123", "课", "班", "19", "3", "7")));
        assertFalse(YuketangNavigationPolicy.logPageLocation(logPageBase + "&agent_id=7", target));
        assertFalse(YuketangNavigationPolicy.logPageLocation(
                logPageBase.replace("classroom_id=123", "classroom_id=124"), target));
        assertFalse(YuketangNavigationPolicy.logPageLocation(
                logPageBase.replace("university_id=19", "university_id=20"), target));
        assertFalse(YuketangNavigationPolicy.logPageLocation(
                logPageBase.replace("platform_id=3", "platform_id=4"), target));
        assertFalse(YuketangNavigationPolicy.logPageLocation(
                logPageBase.replace("content_url=", "content_url=x"), target));
        assertFalse(YuketangNavigationPolicy.logPageLocation(
                "https://www.yuketang.cn/v2/web/studentLog/123"
                        + "?university_id=19&platform_id=3&classroom_id=123", target));
        assertFalse(YuketangNavigationPolicy.logPageLocation(logPageBase + "&x=1", target));
        assertFalse(YuketangNavigationPolicy.logPageLocation(
                logPageBase.replace("/studentLog/123", "/studentLog/124"), target));
        assertFalse(YuketangNavigationPolicy.logPageLocation(
                "https://www.yuketang.cn/v2/web/studentLog/123", target));
        String classroom = "https://www.yuketang.cn/v2/api/web/classrooms/123?role=5";
        assertTrue(YuketangNavigationPolicy.logClassroomSummary(classroom, "123"));
        assertFalse(YuketangNavigationPolicy.logClassroomSummary(
                "https://www.yuketang.cn/v2/api/web/classrooms/123?role=4", "123"));
        assertFalse(YuketangNavigationPolicy.logClassroomSummary(
                "https://www.yuketang.cn/v2/api/web/classrooms/123?role=5&x=1", "123"));
        assertFalse(YuketangNavigationPolicy.logClassroomSummary(
                "https://www.yuketang.cn/v2/api/web/classrooms/123", "123"));
        String logs = "https://www.yuketang.cn/v2/api/web/logs/learn/123";
        assertTrue(YuketangNavigationPolicy.logLearnRequest(
                logs + "?actype=-1&page=0&offset=20&sort=-1", "123"));
        assertTrue(YuketangNavigationPolicy.logLearnRequest(
                logs + "?sort=-1&offset=20&page=3&actype=14", "123"));
        assertFalse(YuketangNavigationPolicy.logLearnRequest(
                logs + "?actype=100&page=0&offset=20&sort=-1", "123"));
        assertFalse(YuketangNavigationPolicy.logLearnRequest(
                logs + "?actype=14&page=-1&offset=20&sort=-1", "123"));
        assertFalse(YuketangNavigationPolicy.logLearnRequest(
                logs + "?actype=14&page=0&offset=10&sort=-1", "123"));
        assertFalse(YuketangNavigationPolicy.logLearnRequest(
                logs + "?actype=14&page=0&offset=20&sort=1", "123"));
        assertFalse(YuketangNavigationPolicy.logLearnRequest(
                logs + "?actype=14&page=0&offset=20&sort=-1&x=1", "123"));
        assertFalse(YuketangNavigationPolicy.logLearnRequest(
                logs + "?actype=14&page=0&offset=20", "123"));
        assertFalse(YuketangNavigationPolicy.logLearnRequest(
                logs + "?actype=14&page=0&offset=20&sort=-1", "124"));
        assertEquals(-1, YuketangNavigationPolicy.logLearnActype(
                logs + "?actype=-1&page=0&offset=20&sort=-1", "123"));
        assertEquals(14, YuketangNavigationPolicy.logLearnActype(
                logs + "?actype=14&page=2&offset=20&sort=-1", "123"));
        assertEquals(2, YuketangNavigationPolicy.logLearnPage(
                logs + "?actype=14&page=2&offset=20&sort=-1", "123"));
        assertEquals(-1, YuketangNavigationPolicy.logLearnPage(
                logs + "?actype=100&page=2&offset=20&sort=-1", "123"));
        String staticBase = "https://fe-static-yuketang.yuketang.cn/fe/static/web/1.2.400/";
        assertTrue(YuketangNavigationPolicy.logResource(
                staticBase + "js/923.b8caa175.js", "GET", "script", false, false));
        assertTrue(YuketangNavigationPolicy.homeStyle(
                staticBase + "css/pc.a6f15c93.css", "GET", "stylesheet", false, false));
        assertTrue(YuketangNavigationPolicy.homeStyle(
                staticBase + "css/vendors.263866e2.css", "GET", "stylesheet", false, false));
        assertFalse(YuketangNavigationPolicy.logResource(
                staticBase + "css/pc.a6f15c93.css", "GET", "stylesheet", false, false));
        assertTrue(YuketangNavigationPolicy.logResource(
                staticBase + "css/44304.e2cbc65a.css", "GET", "stylesheet", false, false));
        assertFalse(YuketangNavigationPolicy.logResource(
                staticBase + "css/pc.a6f15c93.css", "GET", "script", false, false));
        assertFalse(YuketangNavigationPolicy.logResource(
                staticBase + "js/923.b8caa175.js?x=1", "GET", "script", false, false));
        assertFalse(YuketangNavigationPolicy.logResource(
                staticBase + "js/923.b8caa175.js", "POST", "script", false, false));
        assertFalse(YuketangNavigationPolicy.logResource(
                staticBase + "js/923.b8caa175.js", "GET", "script", true, false));
        assertFalse(YuketangNavigationPolicy.logResource(
                staticBase + "css/other.css", "GET", "stylesheet", false, false));
    }

    @Test
    void replayedOpenAndQuizEventsYieldTwoStableAnnouncementsForHostDedupe() throws Exception {
        YuketangPractice first = new YuketangPractice(ConnectorTestSupport.fixedClock());
        PullInput.Page page = first.pull(YuketangPractice.SOURCE, Optional.empty());
        List<RawItem> announcements = page.items().stream()
                .filter(item -> item.kind() == RawItem.Kind.ANNOUNCEMENT).toList();
        assertEquals(2, announcements.size());
        assertEquals(2, announcements.stream().map(RawItem::key).distinct().count());
        assertEquals(2, announcements.stream().map(item -> item.key() + ":" + item.revision()).distinct().count());
        Map<ItemKey, RawItem> host = new LinkedHashMap<>();
        mergeAnnouncements(host, announcements);
        PullInput.Page replayOnSameSession = first.pull(YuketangPractice.SOURCE, Optional.empty());
        mergeAnnouncements(host, replayOnSameSession.items().stream()
                .filter(item -> item.kind() == RawItem.Kind.ANNOUNCEMENT).toList());
        assertEquals(2, host.size());
        first.close();

        YuketangPractice reopened = new YuketangPractice(ConnectorTestSupport.fixedClock());
        PullInput.Page replayed = reopened.pull(YuketangPractice.SOURCE, Optional.empty());
        List<RawItem> replayedAnnouncements = replayed.items().stream()
                .filter(item -> item.kind() == RawItem.Kind.ANNOUNCEMENT).toList();
        assertEquals(2, replayedAnnouncements.size());
        assertEquals(announcements.stream().map(item -> item.key() + ":" + item.revision()).toList(),
                replayedAnnouncements.stream().map(item -> item.key() + ":" + item.revision()).toList());
        mergeAnnouncements(host, replayedAnnouncements);
        assertEquals(2, host.size());
        reopened.close();
    }

    @Test
    void inClassQuizOnlyLiveCourseDoesNotInventIndependentQuizWhileSyntheticPreviewStillRehearses()
            throws Exception {
        ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory()
                .directory(ConnectorTestSupport.directory(
                        ConnectorTestSupport.card(COURSE, GROUP, "notice-live", 2, "正在上课，进入课堂")))
                .header(ConnectorTestSupport.header(YuketangTaskAvailability.UNPUBLISHED))
                .batches(ConnectorTestSupport.batch(List.of(ConnectorTestSupport.row("lesson-1", "课堂 1")),
                        true));
        CourseConnector.Binding binding = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS,
                CourseConnector.Access.TASKS, CourseConnector.Access.OPEN_NOTICE));
        try (YuketangLiveSession live = open(connector(factory), binding)) {
            PullInput.Page page = live.pull(SOURCE, Optional.empty());
            assertEquals(2, page.items().size());
            assertEquals(1, page.items().stream()
                    .filter(item -> item.kind() == RawItem.Kind.ANNOUNCEMENT).count());
            assertTrue(page.items().stream().noneMatch(item -> item.kind() == RawItem.Kind.QUIZ
                    || item.kind() == RawItem.Kind.ASSIGNMENT));
            assertTrue(live.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_TASKS
                            && item.outcome() == Evidence.Outcome.UNPUBLISHED));
        }

        SourceBinding syntheticBinding = TestWire.binding("d1", "sample", "class-a");
        TestWire.FakeTransport transport = new TestWire.FakeTransport();
        transport.catalog = request -> QuizTestData.safeCatalog(syntheticBinding);
        transport.preview = request -> new YuketangTransport.QuizPreviewPage(
                QuizTestData.metadataJson(syntheticBinding), QuizTestData.sampleFrames());
        YuketangPlugin plugin = TestWire.plugin(transport, syntheticBinding);
        PullInput.Page syntheticPage = plugin.pull(syntheticBinding.source(), Optional.empty());
        RawItem quiz = syntheticPage.items().stream()
                .filter(item -> item.kind() == RawItem.Kind.QUIZ).findFirst().orElseThrow();
        QuizInput.Target target = QuizDiscovery.checked(plugin, quiz).orElseThrow();
        QuizInput.Sheet sheet = plugin.read(target);
        QuizDraft draft = new QuizDraft(UUID.fromString("00000000-0000-0000-0000-000000000001"), sheet,
                List.of(new QuizDraft.Select("q9", List.of("c1")),
                        new QuizDraft.Select("q2", List.of("n5", "n3")),
                        new QuizDraft.Review("q6")));
        QuizRehearsal.Counts counts = QuizRehearsal.checked(new InMemoryQuizRehearsal(sheet), draft);
        assertEquals(new QuizRehearsal.Counts(2, 1), counts);

        transport.catalog = request -> TestWire.emptyQuizCatalog(syntheticBinding);
        plugin.pull(syntheticBinding.source(), Optional.empty());
        assertTrue(plugin.locate(quiz).isEmpty());
        assertThrows(InputFailure.class, () -> plugin.read(target));
    }

    @Test
    void deploymentChangeIsRejectedAndChangingBackKeepsTheCommittedCursorUsable() throws Exception {
        ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory()
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(List.of(ConnectorTestSupport.row("lesson-1", "课堂 1")),
                        true));
        CourseConnector.Binding binding = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS));
        try (YuketangLiveSession session = open(connector(factory), binding)) {
            PullInput.Page first = session.pull(SOURCE, Optional.empty());
            Optional<String> cursor = first.nextCursor();
            factory.header(ConnectorTestSupport.header(YuketangPageState.READY, ACCOUNT, "另一部署",
                    COURSE, GROUP, true, YuketangTaskAvailability.UNKNOWN));
            InputFailure failure = assertThrows(InputFailure.class,
                    () -> session.pull(SOURCE, cursor));
            assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
            factory.header(ConnectorTestSupport.header());
            PullInput.Page retry = session.pull(SOURCE, cursor);
            assertEquals(first.items(), retry.items());
            assertEquals(cursor, retry.nextCursor());
        }

        ConnectorTestSupport.ScriptedFactory mixed = ConnectorTestSupport.factory()
                .directory(ConnectorTestSupport.directory(ConnectorTestSupport.card()))
                .header(ConnectorTestSupport.header(YuketangPageState.READY, ACCOUNT, "另一部署",
                        COURSE, GROUP, true, YuketangTaskAvailability.UNKNOWN));
        CourseConnector.Binding withNotice = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS,
                CourseConnector.Access.OPEN_NOTICE));
        assertPullFailure(mixed, withNotice, InputFailure.Reason.INVALID_DATA);
    }

    @Test
    void cancelledNoticeProducesNoNewAnnouncementAndRestartKeepsTheSameKey() throws Exception {
        ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory()
                .directory(ConnectorTestSupport.directory(
                        ConnectorTestSupport.card(COURSE, GROUP, "notice-restart", 4, "正在上课")))
                .header(ConnectorTestSupport.header())
                .batches(ConnectorTestSupport.batch(List.of(ConnectorTestSupport.row("lesson-1", "课堂 1")),
                        true));
        CourseConnector.Binding binding = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS,
                CourseConnector.Access.OPEN_NOTICE));
        RawItem firstAnnouncement;
        try (YuketangLiveSession session = open(connector(factory), binding)) {
            PullInput.Page first = session.pull(SOURCE, Optional.empty());
            firstAnnouncement = first.items().stream()
                    .filter(item -> item.kind() == RawItem.Kind.ANNOUNCEMENT).findFirst().orElseThrow();
            factory.directory(ConnectorTestSupport.directory(ConnectorTestSupport.card()));
            PullInput.Page cancelled = session.pull(SOURCE, Optional.empty());
            assertTrue(cancelled.items().stream()
                    .noneMatch(item -> item.kind() == RawItem.Kind.ANNOUNCEMENT));
            factory.directory(ConnectorTestSupport.directory(
                    ConnectorTestSupport.card(COURSE, GROUP, "notice-cancelled-text", 1, "直播已取消")));
            PullInput.Page cancelledByText = session.pull(SOURCE, Optional.empty());
            assertTrue(cancelledByText.items().stream()
                    .noneMatch(item -> item.kind() == RawItem.Kind.ANNOUNCEMENT));
            factory.directory(ConnectorTestSupport.directory(
                    ConnectorTestSupport.card(COURSE, GROUP, "notice-ended", 5, "已结束")));
            PullInput.Page ended = session.pull(SOURCE, Optional.empty());
            assertTrue(ended.items().stream()
                    .noneMatch(item -> item.kind() == RawItem.Kind.ANNOUNCEMENT));
            assertTrue(session.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_OPEN_NOTICE
                            && item.outcome() == Evidence.Outcome.OK && item.count() == 0));
        }
        factory.directory(ConnectorTestSupport.directory(
                ConnectorTestSupport.card(COURSE, GROUP, "notice-restart", 4, "正在上课")));
        try (YuketangLiveSession restarted = open(connector(factory), binding)) {
            PullInput.Page replay = restarted.pull(SOURCE, Optional.empty());
            RawItem replayAnnouncement = replay.items().stream()
                    .filter(item -> item.kind() == RawItem.Kind.ANNOUNCEMENT).findFirst().orElseThrow();
            assertEquals(firstAnnouncement.key(), replayAnnouncement.key());
            assertEquals(firstAnnouncement.revision(), replayAnnouncement.revision());
        }
    }

    @Test
    void twoDistinctOpenNoticesPromptOnceAndOldNoticeDoesNotCreateANewHostItem() throws Exception {
        YuketangCourseCardView firstLesson = ConnectorTestSupport.card(COURSE, GROUP,
                "notice-1", 2, "正在上课");
        YuketangCourseCardView secondLesson = ConnectorTestSupport.card(COURSE, GROUP,
                "notice-2", 2, "正在上课");
        ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory()
                .directory(ConnectorTestSupport.directory(firstLesson),
                        ConnectorTestSupport.directory(secondLesson),
                        ConnectorTestSupport.directory(secondLesson),
                        ConnectorTestSupport.directory(firstLesson));
        factory.separateLogs = false;
        CourseConnector.Binding binding = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS,
                CourseConnector.Access.OPEN_NOTICE));
        Map<ItemKey, RawItem> host = new LinkedHashMap<>();
        try (YuketangLiveSession session = open(connector(factory), binding)) {
            PullInput.Page first = session.pull(SOURCE, Optional.empty());
            assertEquals(1, first.items().size());
            RawItem firstAnnouncement = first.items().getFirst();
            assertEquals(RawItem.Kind.ANNOUNCEMENT, firstAnnouncement.kind());
            assertEquals(2, firstAnnouncement.revision());
            mergeAnnouncements(host, first.items());
            assertEquals(1, host.size());

            PullInput.Page second = session.pull(SOURCE, Optional.empty());
            RawItem secondAnnouncement = second.items().getFirst();
            assertEquals(RawItem.Kind.ANNOUNCEMENT, secondAnnouncement.kind());
            assertNotEquals(firstAnnouncement.key(), secondAnnouncement.key());
            mergeAnnouncements(host, second.items());
            assertEquals(2, host.size());

            PullInput.Page duplicate = session.pull(SOURCE, Optional.empty());
            assertEquals(secondAnnouncement, duplicate.items().getFirst());
            mergeAnnouncements(host, duplicate.items());
            assertEquals(2, host.size());

            PullInput.Page oldLessonReappears = session.pull(SOURCE, Optional.empty());
            assertEquals(firstAnnouncement, oldLessonReappears.items().getFirst());
            mergeAnnouncements(host, oldLessonReappears.items());
            assertEquals(2, host.size());

            assertTrue(first.items().stream().allMatch(item -> item.kind() == RawItem.Kind.ANNOUNCEMENT));
            assertTrue(session.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_OPEN_NOTICE
                            && item.outcome() == Evidence.Outcome.OK && item.count() == 1));
            assertTrue(session.evidence().stream().anyMatch(item ->
                    item.kind() == Evidence.Kind.CONNECTOR_CLASSROOM_LOG
                            && item.outcome() == Evidence.Outcome.UNKNOWN));
        }
    }

    @Test
    void diagnosticsUseOnlyFixedKeysIgnoreCallbackFailureAndShowCloseAfterFailure() throws Exception {
        Set<String> allowed = Set.of("PROFILE", "LAUNCH", "HOME", "DIRECTORY", "IDENTITY", "CANDIDATE",
                "DETAIL", "RECORDS", "CLOSE", "BLOCK_DOCUMENT", "BLOCK_METHOD", "BLOCK_RESOURCE",
                "BLOCK_POST", "BLOCK_SCRIPT", "BLOCK_STYLE", "BLOCK_DATA", "BLOCK_DATA_SAME_SITE",
                "BLOCK_DATA_OTHER_SOURCE", "BLOCK_DATA_GET", "BLOCK_DATA_POST", "BLOCK_DATA_OTHER_METHOD",
                "BLOCK_OTHER", "BLOCK_SOCKET", "LOAD_FAILED", "LOGIN_VISIBLE", "LOGIN_TRANSIENT",
                "IDENTITY_REQUEST_SEEN", "IDENTITY_REQUEST_BLOCKED", "IDENTITY_REQUEST_LOAD_FAILED",
                "IDENTITY_REQUEST_RESPONSE_OK", "COURSE_REQUEST_SEEN", "COURSE_REQUEST_BLOCKED",
                "COURSE_REQUEST_LOAD_FAILED", "COURSE_REQUEST_RESPONSE_OK", "OTHER_REQUEST_SEEN",
                "OTHER_REQUEST_BLOCKED", "OTHER_REQUEST_LOAD_FAILED", "OTHER_REQUEST_RESPONSE_OK",
                "LOGIN_PERSISTENT", "LOGIN_CONFLICT", "LOGIN_DATA_BLOCKED",
                "SHELL_VISIBLE", "LIST_VISIBLE", "EMPTY_VISIBLE",
                "MATCH_COUNT", "ROW_COUNT", "TIMEOUT");
        List<String> keys = new ArrayList<>();
        Map<String, Integer> values = new LinkedHashMap<>();
        YuketangDiagnostics diagnostics = new YuketangDiagnostics((key, value) -> {
            assertTrue(value >= 0);
            keys.add(key);
            values.merge(key, value, Integer::sum);
        });
        ConnectorTestSupport.ScriptedFactory factory = ConnectorTestSupport.factory()
                .directory(ConnectorTestSupport.directory(ConnectorTestSupport.card()));
        YuketangConnector connector = new YuketangConnector(factory, attempt -> { }, diagnostics);
        assertEquals(COURSE, connector.match(ConnectorTestSupport.selection(profile, Optional.of(GROUP),
                Optional.of(ACCOUNT))).course());
        assertTrue(allowed.containsAll(keys));
        assertTrue(keys.contains("PROFILE"));
        assertTrue(keys.contains("LAUNCH"));
        assertEquals("CLOSE", keys.getLast());
        assertEquals(1, values.get("PROFILE"));

        ConnectorTestSupport.ScriptedFactory throwingFactory = ConnectorTestSupport.factory()
                .directory(ConnectorTestSupport.directory(ConnectorTestSupport.card()));
        YuketangConnector throwing = new YuketangConnector(throwingFactory, attempt -> { },
                new YuketangDiagnostics((key, value) -> {
                    throw new IllegalStateException("synthetic callback failure");
                }));
        assertEquals(COURSE, throwing.match(ConnectorTestSupport.selection(profile, Optional.of(GROUP),
                Optional.of(ACCOUNT))).course());

        List<String> failureKeys = new ArrayList<>();
        ConnectorTestSupport.ScriptedFactory pending = ConnectorTestSupport.factory()
                .directory(ConnectorTestSupport.pendingDirectory());
        YuketangConnector pendingConnector = new YuketangConnector(pending, attempt -> { },
                new YuketangDiagnostics((key, value) -> failureKeys.add(key)));
        InputFailure matchFailure = assertThrows(InputFailure.class,
                () -> pendingConnector.match(ConnectorTestSupport.selection(profile, Optional.of(GROUP),
                        Optional.of(ACCOUNT))));
        assertEquals(InputFailure.Reason.UNAVAILABLE, matchFailure.reason());
        assertEquals("CLOSE", failureKeys.getLast());

        List<String> pullKeys = new ArrayList<>();
        YuketangLogHeaderView pendingHeader = ConnectorTestSupport.header(YuketangPageState.PENDING, "", "",
                "", "", false, YuketangTaskAvailability.UNKNOWN);
        ConnectorTestSupport.ScriptedFactory pendingPull = ConnectorTestSupport.factory()
                .header(pendingHeader, pendingHeader, pendingHeader);
        YuketangConnector pullConnector = new YuketangConnector(pendingPull, attempt -> { },
                new YuketangDiagnostics((key, value) -> pullKeys.add(key)));
        CourseConnector.Binding logs = ConnectorTestSupport.binding(Set.of(CourseConnector.Access.LOGS));
        try (YuketangLiveSession session = (YuketangLiveSession) pullConnector.open(
                ConnectorTestSupport.context(profile, logs))) {
            InputFailure pullFailure = assertThrows(InputFailure.class,
                    () -> session.pull(SOURCE, Optional.empty()));
            assertEquals(InputFailure.Reason.UNAVAILABLE, pullFailure.reason());
        }
        assertTrue(pullKeys.contains("PROFILE"));
        assertTrue(pullKeys.contains("LAUNCH"));
        assertTrue(pullKeys.contains("DETAIL"));
        assertEquals("CLOSE", pullKeys.getLast());
    }

    private YuketangConnector connector(ConnectorTestSupport.ScriptedFactory factory) {
        return new YuketangConnector(factory, attempt -> waits.incrementAndGet());
    }

    private YuketangLiveSession open(YuketangConnector connector, CourseConnector.Binding... bindings)
            throws InputFailure {
        return (YuketangLiveSession) connector.open(ConnectorTestSupport.context(profile, bindings));
    }

    private void assertMatchFailure(ConnectorTestSupport.ScriptedFactory factory,
                                    CourseConnector.Selection selection) throws Exception {
        assertMatchFailure(factory, selection, InputFailure.Reason.INVALID_DATA);
    }

    private void assertMatchFailure(ConnectorTestSupport.ScriptedFactory factory,
                                    CourseConnector.Selection selection,
                                    InputFailure.Reason reason) throws Exception {
        InputFailure failure = assertThrows(InputFailure.class,
                () -> connector(factory).match(selection));
        assertEquals(reason, failure.reason());
    }

    private void assertPullFailure(ConnectorTestSupport.ScriptedFactory factory,
                                   CourseConnector.Binding binding, InputFailure.Reason reason)
            throws Exception {
        try (YuketangLiveSession session = open(connector(factory), binding)) {
            InputFailure failure = assertThrows(InputFailure.class,
                    () -> session.pull(SOURCE, Optional.empty()));
            assertEquals(reason, failure.reason());
        }
    }

    private static void mergeAnnouncements(Map<ItemKey, RawItem> host, List<RawItem> incoming) {
        for (RawItem item : incoming) {
            RawItem previous = host.get(item.key());
            if (previous == null || item.revision() > previous.revision()) {
                host.put(item.key(), item);
            }
        }
    }
}
