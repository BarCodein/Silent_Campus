package org.quietcampus.teaching;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.RawItem;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.teaching.ChromeTeachingReader.Section;
import static org.quietcampus.teaching.TeachingDiagnostics.Outcome;
import static org.quietcampus.teaching.TeachingInputTest.*;

class TeachingBoundaryTest {
    @TempDir Path directory;

    @Test
    void exactNavigationRoutesAcceptOnlyKnownReadOnlyShapes() {
        for (String path : List.of("course/demo-123", "home.htm?userId=2#/home/course",
                "learn/DEMO-0001?tid=111&cid=222#/learn/quizlist", "spoc/learn/x?tid=1#/learn/announce")) {
            assertTrue(ChromeTeachingReader.allowed(ChromeTeachingReader.MOOC + path, true, true), path);
        }
        for (String path : List.of("/v2/web/studentLog/123", "/web/studentLog/123", "/web#/study-log/123")) {
            assertTrue(ChromeTeachingReader.allowed("https://www.yuketang.cn" + path, false, true), path);
        }
        for (String path : List.of("learn/a?tid=1&tid=2", "course/x?tid=1&returnUrl=other", "course/x#/learn/quiz",
                "learn/x?cid=1#//answer", "home.htm#/home/course/1", "learn/x?cid=1&", "course/../learn/name",
                "course/foo%2Fbar", "course/x#/learn/quizlist/start", "course/x#lesson", "course/enterRoom")) {
            assertFalse(ChromeTeachingReader.allowed(ChromeTeachingReader.MOOC + path, true, true), path);
        }
        for (String path : List.of("/web/studentLog/1/lesson", "/web/studentLog/1#/join", "/web/studentLog/abc",
                "/web/classroom/123", "/web/attendance", "/web/log/1?redirect=x", "/web/lesson/2")) {
            assertFalse(ChromeTeachingReader.allowed("https://www.yuketang.cn" + path, false, true), path);
        }
    }

    @Test
    void approvedStaticHostDoesNotPermitApiDocumentsOrAnotherPlatform() {
        var hosts = Set.of("fixture.icourse163.org", "fixture.yuketang.cn");
        String host = "https://fixture.icourse163.org";
        assertTrue(TeachingRoutes.allowed(host + "/static/app.js?v=42", true, false, hosts));
        assertTrue(TeachingRoutes.allowed(host + "/assets/fonts/a.woff2", true, false, hosts));
        assertFalse(TeachingRoutes.allowed(host + "/static/app.js", true, true, hosts));
        assertFalse(TeachingRoutes.allowed(host + "/static/app.js", true, false, Set.of()));
        assertFalse(TeachingRoutes.allowed(host + "/static/app.js", false, false, hosts));
        for (String path : List.of("/api/summary", "/static/app.js?to=https://other.invalid", "/static/startQuiz.js",
                "/static/a%2fb.css", "/static/file.html", "/home.htm", "/static/a.js?userId=1")) {
            assertFalse(TeachingRoutes.allowed(host + path, true, false, hosts), path);
        }
        for (String path : List.of("api/submit", "api/start", "api/%73ubmit", "api/updateProgress",
                "api/room?answer=5", "api/enterClass", "api/join", "api/delete", "api/room?url=https://x.invalid",
                "api/classroom/42", "api/beginTest", "course/attempt", "api/openQuiz", "api/clock-in",
                "api/quiz/question", "api/punchIn")) {
            assertFalse(ChromeTeachingReader.allowed(ChromeTeachingReader.MOOC + path, true, false));
        }
        for (String bad : List.of("*.icourse163.org", "x.icourse163.org.evil.invalid", "www.yuketang.cn:443", "localhost")) {
            assertThrows(IllegalArgumentException.class, () -> new ChromeTeachingReader(directory, Section.MOOC, Set.of(bad)));
        }
    }

    @Test
    void personalBrowserRootsAndOtherPlatformProfilesCannotLaunch() throws Exception {
        for (var name : List.of("User Data", "Default", "Profile 1", "Guest Profile", "System Profile")) {
            assertThrows(IllegalArgumentException.class, () -> new ChromeTeachingReader(directory.resolve(name)));
            assertThrows(IllegalArgumentException.class, () -> new ChromeTeachingReader(directory.resolve(name).resolve("child")));
        }
        var mock = Files.createDirectories(directory.resolve("Yuketang-P0").resolve("Chrome"));
        var reader = new ChromeTeachingReader(mock);
        assertEquals(Outcome.NOT_RUN, reader.diagnostics().outcome());
        var wrong = assertThrows(InputFailure.class, () -> reader.read(MOOC));
        assertEquals(InputFailure.Reason.INVALID_DATA, wrong.reason());
        assertEquals(TeachingDiagnostics.Stage.PROFILE, reader.diagnostics().stage());
        assertEquals(Outcome.INVALID_DATA, reader.diagnostics().outcome());
        var missing = new ChromeTeachingReader(directory.resolve("missing"));
        assertEquals(InputFailure.Reason.LOGIN_REQUIRED,
                assertThrows(InputFailure.class, () -> missing.read(RAIN)).reason());
        assertEquals(Outcome.LOGIN_REQUIRED, missing.diagnostics().outcome());
        assertFalse(Files.exists(directory.resolve("missing")));
        var wrongSection = new ChromeTeachingReader(directory, Section.SPOC, Set.of());
        assertEquals(InputFailure.Reason.INVALID_DATA,
                assertThrows(InputFailure.class, () -> wrongSection.read(RAIN)).reason());
        assertThrows(IllegalArgumentException.class, () ->
                ChromeTeachingReader.validateDirectory(Files.createFile(directory.resolve("file")), MoocInput.ID));
    }

    @Test
    void interruptionBeforeLaunchPreservesSignalWithoutReadingProfile() {
        var reader = new ChromeTeachingReader(directory.resolve("absent"));
        Thread.currentThread().interrupt();
        try {
            assertThrows(InterruptedException.class, () -> reader.read(MOOC));
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(Outcome.INTERRUPTED, reader.diagnostics().outcome());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void activeClassSignalExpiresEvenIfOldPlatformLabelIsStillPresent() throws Exception {
        var slot = new TeachingReader.Row("模拟课堂", "12-30 周三 07:54", "正在上课");
        var reader = (TeachingReader) b -> new TeachingReader.View(b, List.of(slot));
        var active = new YuketangInput(RAIN, reader, at("2026-12-29T23:54:00Z"))
                .pull(RAIN.source(), Optional.empty());
        assertTrue(active.items().getFirst().body().contains("正在上课"));
        for (var instant : List.of("2026-12-29T23:53:59Z", "2026-12-30T02:54:00Z", "2026-12-31T03:00:00Z")) {
            var stale = new YuketangInput(RAIN, reader, at(instant)).pull(RAIN.source(), active.nextCursor());
            var lesson = stale.items().getFirst();
            assertEquals(active.items().getFirst().key(), lesson.key());
            assertFalse(lesson.body().contains("正在上课"));
            assertTrue(lesson.body().contains("实时状态已过期"));
            assertEquals(RawItem.Progress.UNKNOWN, lesson.progress());
            assertTrue(lesson.dueAt().isEmpty());
            assertTrue(lesson.revision() > active.items().getFirst().revision());
        }
    }

    @Test
    void maximumPageRemainsReplayableAndOverflowIsRejectedAsAWhole() throws Exception {
        var rows = IntStream.rangeClosed(1, TeachingInput.MAX_ROWS).mapToObj(i ->
                new TeachingReader.Row("模拟作业" + i, FIRST.time(), "未提交")).toList();
        var normal = new MoocInput(MOOC, b -> new TeachingReader.View(b, rows), CLOCK);
        var first = normal.pull(MOOC.source(), Optional.empty());
        assertEquals(TeachingInput.MAX_ROWS, first.items().size());
        assertTrue(first.nextCursor().orElseThrow().length() <= 40000);
        assertEquals(first.items(), normal.pull(MOOC.source(), first.nextCursor()).items());
        var extra = new java.util.ArrayList<>(rows);
        extra.add(OTHER);
        var overflow = new MoocInput(MOOC, b -> new TeachingReader.View(b, extra), CLOCK);
        assertEquals(InputFailure.Reason.INVALID_DATA,
                assertThrows(InputFailure.class, () -> overflow.pull(MOOC.source(), first.nextCursor())).reason());
    }

    private static Clock at(String instant) {
        return Clock.fixed(Instant.parse(instant), CLOCK.getZone());
    }
}
