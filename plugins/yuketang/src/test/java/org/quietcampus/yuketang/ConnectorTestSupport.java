package org.quietcampus.yuketang;

import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

final class ConnectorTestSupport {
    static final SourceKey SOURCE = new SourceKey("yuketang", "sample", "class-a");
    static final String COURSE = "光学 基础";
    static final String COURSE_HINT = "光学";
    static final String GROUP = "光电 1 班";
    static final String ACCOUNT = "sample";
    static final String DEPLOYMENT = "示例大学";
    static final String LESSON_KEY_ONE = "lesson-1";
    static final String LESSON_KEY_TWO = "lesson-2";
    static final Instant NOW = Instant.parse("2026-12-30T09:00:00Z");
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private ConnectorTestSupport() {
    }

    static Clock fixedClock() {
        return Clock.fixed(NOW, ZONE);
    }

    static CourseConnector.Binding binding(Set<CourseConnector.Access> access) {
        return new CourseConnector.Binding(SOURCE, "classroom", COURSE, GROUP, access);
    }

    static CourseConnector.Binding binding(SourceKey source, String course, String group,
                                           Set<CourseConnector.Access> access) {
        return new CourseConnector.Binding(source, "classroom", course, group, access);
    }

    static CourseConnector.Selection selection(Path profile, Optional<String> groupHint,
                                               Optional<String> expectedAccount) {
        return new CourseConnector.Selection(profile, "classroom", COURSE_HINT, groupHint, expectedAccount,
                fixedClock(), Duration.ofSeconds(5));
    }

    static CourseConnector.Context context(Path profile, CourseConnector.Binding... bindings) {
        return new CourseConnector.Context(profile, ACCOUNT, List.of(bindings), fixedClock(),
                Duration.ofSeconds(5));
    }

    static YuketangCourseCardView card(String title, String classLabel, String noticeKey,
                                       long noticeRevision, String openNotice) {
        return new YuketangCourseCardView(title, classLabel, noticeKey, noticeRevision, openNotice);
    }

    static YuketangCourseCardView card() {
        return card(COURSE, GROUP, "", 1, "");
    }

    static YuketangDirectoryView directory(YuketangPageState state, String account, String deployment,
                                           YuketangCourseCardView... cards) {
        return new YuketangDirectoryView(state, account, deployment, List.of(cards));
    }

    static YuketangDirectoryView directory(YuketangCourseCardView... cards) {
        return directory(YuketangPageState.READY, ACCOUNT, DEPLOYMENT, cards);
    }

    static YuketangDirectoryView pendingDirectory() {
        return directory(YuketangPageState.PENDING, "", "", new YuketangCourseCardView[0]);
    }

    static YuketangLogHeaderView header(YuketangPageState state, String account, String deployment,
                                        String course, String group, boolean classroomEntryPresent,
                                        YuketangTaskAvailability tasks) {
        return new YuketangLogHeaderView(state, account, deployment, course, group, classroomEntryPresent,
                tasks);
    }

    static YuketangLogHeaderView header() {
        return header(YuketangPageState.READY, ACCOUNT, DEPLOYMENT, COURSE, GROUP, true,
                YuketangTaskAvailability.UNKNOWN);
    }

    static YuketangLogHeaderView header(YuketangTaskAvailability tasks) {
        return header(YuketangPageState.READY, ACCOUNT, DEPLOYMENT, COURSE, GROUP, true, tasks);
    }

    static YuketangLogRowView row(String lessonKey, long revision, String title, String body) {
        return new YuketangLogRowView(lessonKey, revision, title, body);
    }

    static YuketangLogRowView row(String lessonKey, String title) {
        return row(lessonKey, 1L, title, "合成课堂日志正文");
    }

    static YuketangLogBatchView batch(YuketangPageState state, List<YuketangLogRowView> rows,
                                      boolean endMarkerSeen) {
        return new YuketangLogBatchView(state, rows, endMarkerSeen);
    }

    static YuketangLogBatchView batch(List<YuketangLogRowView> rows, boolean endMarkerSeen) {
        return batch(YuketangPageState.READY, rows, endMarkerSeen);
    }

    static YuketangLogBatchView pendingBatch() {
        return batch(YuketangPageState.PENDING, List.of(), false);
    }

    static List<YuketangLogRowView> rows(String prefix, int fromInclusive, int toInclusive) {
        List<YuketangLogRowView> rows = new ArrayList<>();
        for (int index = fromInclusive; index <= toInclusive; index++) {
            rows.add(row(prefix + "-" + index, "课堂 " + index));
        }
        return rows;
    }

    static ScriptedFactory factory() {
        return new ScriptedFactory();
    }

    static final class ScriptedFactory implements YuketangBrowserFactory {
        final List<YuketangDirectoryView> directoryResponses = new ArrayList<>();
        final List<String> directoryHints = new ArrayList<>();
        final List<YuketangLogHeaderView> headerResponses = new ArrayList<>();
        final List<YuketangLogBatchView> batchResponses = new ArrayList<>();
        InputFailure openFailure;
        InputFailure directoryFailure;
        InputFailure logOpenFailure;
        InputFailure headerFailure;
        InputFailure batchFailure;
        int openCalls;
        int sessionCloseCalls;
        int directoryCalls;
        int logOpenCalls;
        int streamCloseCalls;
        Path lastProfile;
        Duration lastTimeout;
        boolean interruptOnDirectory;
        boolean separateLogs = true;
        boolean interruptOnBatch;
        private int directoryCursor;

        ScriptedFactory directory(YuketangDirectoryView... views) {
            directoryResponses.clear();
            directoryResponses.addAll(List.of(views));
            directoryCursor = 0;
            return this;
        }

        ScriptedFactory header(YuketangLogHeaderView... views) {
            headerResponses.clear();
            headerResponses.addAll(List.of(views));
            return this;
        }

        ScriptedFactory batches(YuketangLogBatchView... views) {
            batchResponses.clear();
            batchResponses.addAll(List.of(views));
            return this;
        }

        @Override
        public YuketangBrowserSession open(Path profile, Duration timeout)
                throws InputFailure, InterruptedException {
            openCalls++;
            lastProfile = profile;
            lastTimeout = timeout;
            if (openFailure != null) {
                throw openFailure;
            }
            return new ScriptedBrowserSession(this);
        }
    }

    private static final class ScriptedBrowserSession implements YuketangBrowserSession {
        private final ScriptedFactory factory;
        private boolean closed;

        private ScriptedBrowserSession(ScriptedFactory factory) {
            this.factory = factory;
        }

        @Override public boolean hasIndependentLogEntry() { return factory.separateLogs; }
        @Override public boolean closeAfterPull() { return !factory.separateLogs; }

        @Override
        public YuketangDirectoryView readDirectory(String courseHint) throws InputFailure, InterruptedException {
            ensureOpen();
            factory.directoryCalls++;
            factory.directoryHints.add(courseHint);
            if (factory.directoryFailure != null) {
                throw factory.directoryFailure;
            }
            if (factory.directoryResponses.isEmpty()) {
                throw new AssertionError("No directory script");
            }
            int index = Math.min(factory.directoryCursor, factory.directoryResponses.size() - 1);
            factory.directoryCursor = Math.min(factory.directoryCursor + 1,
                    factory.directoryResponses.size() - 1);
            if (factory.interruptOnDirectory) {
                Thread.currentThread().interrupt();
            }
            return factory.directoryResponses.get(index);
        }

        @Override
        public YuketangLogStream openClassroomLogs(CourseConnector.Binding binding, String expectedAccount)
                throws InputFailure, InterruptedException {
            ensureOpen();
            factory.logOpenCalls++;
            if (factory.logOpenFailure != null) {
                throw factory.logOpenFailure;
            }
            return new ScriptedLogStream(factory);
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                factory.sessionCloseCalls++;
            }
        }

        private void ensureOpen() {
            if (closed) {
                throw new IllegalStateException("Fake browser session is closed");
            }
        }
    }

    private static final class ScriptedLogStream implements YuketangLogStream {
        private final ScriptedFactory factory;
        private int headerCursor;
        private int batchCursor;
        private boolean closed;

        private ScriptedLogStream(ScriptedFactory factory) {
            this.factory = factory;
        }

        @Override
        public YuketangLogHeaderView header() throws InputFailure, InterruptedException {
            ensureOpen();
            if (factory.headerFailure != null) {
                throw factory.headerFailure;
            }
            if (factory.headerResponses.isEmpty()) {
                throw new AssertionError("No header script");
            }
            int index = Math.min(headerCursor, factory.headerResponses.size() - 1);
            headerCursor = Math.min(headerCursor + 1, factory.headerResponses.size() - 1);
            return factory.headerResponses.get(index);
        }

        @Override
        public YuketangLogBatchView next() throws InputFailure, InterruptedException {
            ensureOpen();
            if (factory.batchFailure != null) {
                throw factory.batchFailure;
            }
            if (batchCursor >= factory.batchResponses.size()) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            YuketangLogBatchView batch = factory.batchResponses.get(batchCursor++);
            if (factory.interruptOnBatch) {
                Thread.currentThread().interrupt();
            }
            return batch;
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                factory.streamCloseCalls++;
            }
        }

        private void ensureOpen() {
            if (closed) {
                throw new IllegalStateException("Fake log stream is closed");
            }
        }
    }
}
