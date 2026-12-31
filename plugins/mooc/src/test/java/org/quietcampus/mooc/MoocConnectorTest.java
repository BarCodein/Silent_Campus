package org.quietcampus.mooc;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.function.Executable;
import org.quietcampus.api.*;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.api.CourseConnector.*;
import static org.quietcampus.api.InputFailure.Reason.*;
import static org.quietcampus.mooc.MoocConnector.*;
import static org.quietcampus.mooc.MoocSnapshot.Row;

class MoocConnectorTest {
    @TempDir Path profile;
    private final Binding main = new Binding(new SourceKey("mooc", "local", "a"), "mooc",
            "合成[课]", "第1期", Set.of(Access.TASKS, Access.PREVIEW));
    private final Binding sync = new Binding(new SourceKey("mooc", "local", "b"), "spoc",
            "合成[课]", "第2期", Set.of(Access.TASKS));
    private final Clock clock = Samples.CLOCK.withZone(ZoneId.of("Asia/Shanghai"));
    private final Duration timeout = Duration.ofSeconds(3);
    private final Local pages = new Local();
    private final MoocConnector factory = new MoocConnector(() -> pages);

    private Context context(Binding... bindings) {
        return new Context(profile, "本人", List.of(bindings), clock, timeout);
    }

    private Selection selection(Binding binding) {
        return new Selection(profile, binding.section(), "[课]", Optional.empty(), Optional.of("本人"), clock, timeout);
    }

    private static List<Row> dozen() {
        return IntStream.rangeClosed(1, 12).mapToObj(i -> new Row("" + i,
                (i <= 6 ? "测验" : "作业") + i, "截止时间：2026/12/01 08:00\n已结束", "batch")).toList();
    }

    private class Local implements Pages {
        String account = "本人";
        boolean switched;
        List<Card> override;
        List<Row> rows = dozen();
        InputFailure.Reason failure;
        CountDownLatch started;
        BooleanSupplier cancelled;
        int opens;
        int visits;
        int questions;
        boolean empty;

        @Override public void cancellation(BooleanSupplier cancelled) { this.cancelled = cancelled; }

        @Override public Directory directory(Selection selection) throws InputFailure, InterruptedException {
            opens++;
            if (started != null) {
                started.countDown();
                new CountDownLatch(1).await();
            }
            if (failure != null) throw new InputFailure(failure);
            var b = selection.section().equals("mooc") ? main : sync;
            return new Directory(account, switched ? "spoc" : selection.section(), override != null ? override :
                    List.of(new Card(b.course(), b.group(), true, "old"), new Card(b.course(), b.group(), false, "live")));
        }

        @Override public MoocSnapshot tasks(Binding b, Card card) {
            visits++;
            assertEquals("live", card.link());
            return new MoocSnapshot("term", b.equals(main) ? rows : dozen(), empty);
        }

        @Override public QuestionData question(int position, String batch) {
            questions++;
            return new QuestionData("stable", "题干", List.of(new QuizInput.Choice("b", "乙"),
                    new QuizInput.Choice("a", "甲")), QuizInput.Kind.SINGLE);
        }

        @Override public void close() {}
    }

    private static void fails(InputFailure.Reason reason, Executable action) {
        assertEquals(reason, assertThrows(InputFailure.class, action).reason());
    }

    @Test void onlyReviewedRoutesAndReadMethodsAreAccepted() {
        String base = "https://www.icourse163.org/";
        String link = base + "learn/demo?tid=23";
        assertEquals(MoocBrowser.courseKey(link), MoocBrowser.courseKey(link + "#/learn/quizlist"));
        for (String bad : List.of(link + "#/learn/start", link + "&tid=23", link + "&termId=24",
                base + "learn/../action", "http://www.icourse163.org/learn/demo",
                "https://www.icourse163.org.example/learn/demo", link + "&next=other")) {
            assertThrows(IllegalArgumentException.class, () -> MoocBrowser.courseKey(bad));
        }
        assertFalse(MoocBrowser.readRequest("POST", base + "web/j/course/submit.rpc"));
        assertFalse(MoocBrowser.readRequest("GET", base + "save"));
        assertFalse(MoocBrowser.readRequest("GET", base + "%73ave"));
        assertFalse(MoocBrowser.readRequest("GET", base + "course?action=submit"));
        assertFalse(MoocBrowser.readRequest("GET", base + "%2573ave"));
        assertFalse(MoocBrowser.readRequest("PUT", base + "learn/demo"));
        assertTrue(MoocBrowser.readRequest("POST", base + "dwr/call/plaincall/Course.getList.dwr"));
    }

    @Test void lazyFactoryRejectsForeignScopeAndClosesTwice() throws Exception {
        var connector = new MoocConnector();
        assertEquals("mooc", connector.id());
        var session = connector.open(context(main, sync));
        assertEquals(CampusPlugin.Origin.LIVE, session.origin());
        assertEquals(1, session.apiMajor());
        session.close();
        session.close();
        fails(UNAVAILABLE, () -> session.pull(main.source(), Optional.empty()));
        for (var bad : List.of(new Binding(main.source(), "classroom", "课", "期", main.access()),
                new Binding(main.source(), "mooc", "课", "期", Set.of(Access.TASKS, Access.LOGS)),
                new Binding(new SourceKey("other", "local", "a"), "mooc", "课", "期", main.access()))) {
            fails(INVALID_DATA, () -> connector.open(context(bad)));
        }
    }

    @Test void publicFactoriesOpenLazilyAndKeepThePublicIdentity() throws Exception {
        var plain = new MoocConnector();
        var diagnosed = MoocConnector.withDiagnostics((key, count) -> { });
        assertEquals("mooc", plain.id());
        assertEquals("mooc", diagnosed.id());
        try (var first = plain.open(context(main, sync));
             var second = diagnosed.open(context(main, sync))) {
            assertEquals("mooc", first.id());
            assertEquals("mooc", second.id());
            assertEquals(CampusPlugin.Origin.LIVE, first.origin());
            assertEquals(1, first.apiMajor());
        }
    }

    @Test void matchOpenPullCloseAndReopenResumeOnTheLineDouble() throws Exception {
        var firstPages = new Local();
        var first = new MoocConnector(() -> firstPages);
        var match = first.match(selection(main));
        var binding = new Binding(new SourceKey("mooc", "local", "flow"), "mooc",
                match.course(), match.group(), Set.of(Access.TASKS));
        var context = new Context(profile, match.accountLabel(), List.of(binding), clock, timeout);
        PullInput.Page page;
        var session = first.open(context);
        try {
            page = session.pull(binding.source(), Optional.empty());
            assertEquals(12, page.items().size());
            assertEquals(1, firstPages.visits);
        } finally {
            session.close();
        }
        fails(UNAVAILABLE, () -> session.pull(binding.source(), page.nextCursor()));
        var secondPages = new Local();
        try (var reopened = new MoocConnector(() -> secondPages).open(context)) {
            assertEquals(page, reopened.pull(binding.source(), page.nextCursor()));
        }
    }

    @Test void directoryIsLiteralUniqueActiveAndScoped() throws Exception {
        assertEquals("第1期", factory.match(selection(main)).group());
        assertEquals("第2期", factory.match(selection(sync)).group());
        var card = new Card(main.course(), main.group(), false, "live");
        pages.override = List.of(card, card);
        fails(INVALID_DATA, () -> factory.match(selection(main)));
        pages.override = List.of(card, new Card(main.course(), "", false, "live"));
        fails(INVALID_DATA, () -> factory.match(selection(main)));
        pages.override = List.of(card);
        pages.account = "别人";
        fails(INVALID_DATA, () -> factory.match(selection(main)));
        pages.account = "本人";
        pages.switched = true;
        fails(INVALID_DATA, () -> factory.match(selection(main)));
        assertEquals(0, pages.visits);
    }

    private static RawItem first(PullInput.Page page) {
        return page.items().stream().filter(i -> i.title().equals("测验1")).findFirst().orElseThrow();
    }

    @Test void overlappingPagesRequireStableIdsAndAllPagesBeforeCursorCommit() throws Exception {
        var homework = new Row("1", "作业", "提交截止时间 2026/12/01 08:00\n互评截止时间 2026/12/02 08:00", "");
        var quiz = new Row("1", "单元测验", "提交截止时间 2026/12/01 08:00", "");
        var other = new Row("2", quiz.title(), quiz.details(), "");
        var first = new MoocSnapshot.Segment("term", 1, 2, 3, List.of(homework, quiz));
        var last = new MoocSnapshot.Segment("term", 2, 2, 3, List.of(quiz, other));
        var full = MoocSnapshot.merge("term", List.of(first, last));
        var page = full.page(context(main), main, Optional.empty());
        assertEquals(4, page.items().size());
        assertEquals(4, page.items().stream().map(RawItem::key).distinct().count());
        assertTrue(page.items().stream().allMatch(i -> i.progress() == RawItem.Progress.UNKNOWN));
        fails(UNAVAILABLE, () -> MoocSnapshot.merge("term", List.of(first)));
        fails(UNAVAILABLE, () -> MoocSnapshot.merge("term", List.of(last, first)));
        fails(INVALID_DATA, () -> MoocSnapshot.merge("other", List.of(first, last)));
        for (var overlap : List.of(new Row("", quiz.title(), quiz.details(), ""),
                new Row("1", quiz.title(), quiz.details() + "\n已提交", ""))) {
            var conflict = new MoocSnapshot.Segment("term", 2, 2, 3, List.of(overlap, other));
            fails(INVALID_DATA, () -> MoocSnapshot.merge("term", List.of(first, conflict)));
        }
        var retry = MoocSnapshot.merge("term", List.of(first, last));
        assertEquals(page, retry.page(context(main), main, page.nextCursor()));
    }

    @Test void twoIndependentDozensReplayAfterRestartAndFailure() throws Exception {
        PullInput.Page a, b;
        try (var session = factory.open(context(main, sync))) {
            a = session.pull(main.source(), Optional.empty());
            b = session.pull(sync.source(), Optional.empty());
            assertEquals(12, a.items().size());
            assertEquals(12, b.items().size());
            assertNotEquals(first(a).key(), first(b).key());
            assertEquals(Instant.parse("2026-12-01T00:00:00Z"), first(a).dueAt().orElseThrow());
            fails(INVALID_DATA, () -> session.pull(sync.source(), a.nextCursor()));
            pages.failure = LOGIN_REQUIRED;
            fails(LOGIN_REQUIRED, () -> session.pull(sync.source(), b.nextCursor()));
        }
        var fresh = new Local();
        try (var session = new MoocConnector(() -> fresh).open(context(main, sync))) {
            fresh.rows = dozen().reversed();
            assertEquals(a, session.pull(main.source(), a.nextCursor()));
            fresh.rows = new ArrayList<>(dozen());
            fresh.rows.set(0, new Row("1", "测验1", "截止时间：2026/12/02 08:00\n本人已提交", ""));
            var changed = session.pull(main.source(), a.nextCursor());
            assertEquals(first(a).key(), first(changed).key());
            assertEquals(2, first(changed).revision());
            assertEquals(RawItem.Progress.DONE, first(changed).progress());
            assertEquals(changed, session.pull(main.source(), changed.nextCursor()));
            assertEquals(b, session.pull(sync.source(), b.nextCursor()));
            fresh.rows.removeFirst();
            fails(UNAVAILABLE, () -> session.pull(main.source(), changed.nextCursor()));
        }
    }

    @Test void withoutStableIdRescheduleAndCorruptCursorCannotReplaceHistory() throws Exception {
        try (var session = factory.open(context(main))) {
            pages.rows = List.of(new Row("", "测验1", "截止时间 2026/12/01 00:00", ""));
            var old = session.pull(main.source(), Optional.empty());
            var broken = old.nextCursor().map(value -> value + "x");
            fails(INVALID_DATA, () -> session.pull(main.source(), broken));
            pages.rows = List.of(new Row("", "测验1", "截止时间 2026/12/02 00:00", ""));
            fails(UNAVAILABLE, () -> session.pull(main.source(), old.nextCursor()));
            pages.rows = List.of(new Row("", "测验1", "截止时间 2026/12/01 00:00", ""));
            assertEquals(old, session.pull(main.source(), old.nextCursor()));
            pages.rows = List.of(new Row("1", "作业", "截止时间 2026/12/01 00:00\n截止时间 2026/12/02 00:00", ""));
            fails(INVALID_DATA, () -> session.pull(main.source(), Optional.empty()));
        }
    }

    @Test void missingAndExplicitEmptyAreDistinctAndPeerHasOwnEvidence() throws Exception {
        try (var session = factory.open(context(main))) {
            pages.rows = List.of();
            fails(UNAVAILABLE, () -> session.pull(main.source(), Optional.empty()));
            pages.empty = true;
            assertTrue(session.pull(main.source(), Optional.empty()).items().isEmpty());
            pages.empty = false;
            pages.rows = List.of(new Row("", "作业", "截止时间 2026/12/01 00:00\n已提交\n互评截止时间 2026/12/02 00:00\n未互评", ""));
            var items = session.pull(main.source(), Optional.empty()).items();
            assertEquals(2, items.size());
            assertEquals(Set.of(RawItem.Progress.DONE, RawItem.Progress.OPEN),
                    Set.of(items.getFirst().progress(), items.getLast().progress()));
            pages.rows = List.of(new Row("2", "测验1", "提交结果未知\n已提交", ""));
            var item = first(session.pull(main.source(), Optional.empty()));
            assertTrue(item.dueAt().isEmpty());
            assertEquals(RawItem.Progress.UNKNOWN, item.progress());
            pages.rows = List.of(dozen().getFirst(), dozen().getFirst());
            fails(INVALID_DATA, () -> session.pull(main.source(), Optional.empty()));
            pages.rows = List.of(new Row("2", "测验1", "截止时间 2026/02/30 00:00", ""));
            fails(INVALID_DATA, () -> session.pull(main.source(), Optional.empty()));
        }
    }

    @Test void sameTitleAndDeadlineUsesStableIdsAndRejectsConflict() throws Exception {
        try (var session = factory.open(context(main))) {
            pages.rows = List.of(
                    new Row("1", "测验1", "截止时间 2026/12/01 08:00\n未提交", ""),
                    new Row("2", "测验1", "截止时间 2026/12/01 08:00\n未提交", ""));
            var page = session.pull(main.source(), Optional.empty());
            assertEquals(2, page.items().size());
            assertEquals(2L, page.items().stream().map(item -> item.key().localId()).distinct().count());
            assertTrue(page.items().stream().allMatch(item -> item.title().equals("测验1")));
            assertTrue(page.items().stream().allMatch(item ->
                    item.dueAt().equals(Optional.of(Instant.parse("2026-12-01T00:00:00Z")))));
            assertTrue(page.items().stream().allMatch(item -> item.progress() == RawItem.Progress.OPEN));
            pages.rows = List.of(
                    new Row("", "测验1", "截止时间 2026/12/01 08:00\n未提交", ""),
                    new Row("", "测验1", "截止时间 2026/12/01 08:00\n未提交", ""));
            fails(INVALID_DATA, () -> session.pull(main.source(), Optional.empty()));
        }
    }

    @Test void previewOnlyForSelectedCommittedItemWithUnchangedBatch() throws Exception {
        try (var session = factory.open(context(main, sync))) {
            var discovery = (QuizDiscovery) session;
            var locked = first(session.pull(sync.source(), Optional.empty()));
            var selected = first(session.pull(main.source(), Optional.empty()));
            assertTrue(QuizDiscovery.checked(discovery, locked).isEmpty());
            var target = QuizDiscovery.checked(discovery, selected).orElseThrow();
            assertTrue(target.attemptId().startsWith("single."));
            assertEquals(1, discovery.read(target).questions().size());
            var row = dozen().getFirst();
            pages.rows = List.of(new Row(row.id(), row.title(), row.details(), "other"));
            fails(INVALID_DATA, () -> discovery.locate(selected));
            fails(INVALID_DATA, () -> discovery.read(target));
            pages.rows = List.of(new Row(row.id(), row.title(), "截止时间：2026/12/01 08:00", "batch"));
            assertTrue(discovery.locate(selected).isEmpty());
            pages.rows = List.of(new Row(row.id(), row.title(), row.details() + "\n已提交", "batch"));
            fails(INVALID_DATA, () -> discovery.locate(selected));
            assertEquals(1, pages.questions);
        }
    }

    @Test void boundedAndInterruptedCallsNeverDeliverLateData() throws Exception {
        pages.started = new CountDownLatch(1);
        try (var session = factory.open(context(main))) {
            Thread.currentThread().interrupt();
            try {
                assertThrows(InterruptedException.class, () -> session.pull(main.source(), Optional.empty()));
            } finally {
                Thread.interrupted();
            }
            assertEquals(0, pages.opens);
            try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
                var pending = workers.submit(() -> session.pull(main.source(), Optional.empty()));
                assertTrue(pages.started.await(2, TimeUnit.SECONDS));
                assertFalse(pages.cancelled.getAsBoolean());
                fails(UNAVAILABLE, () -> factory.match(selection(main)));
                session.close();
                assertTrue(pages.cancelled.getAsBoolean());
                var failure = assertThrows(ExecutionException.class, () -> pending.get(2, TimeUnit.SECONDS));
                assertEquals(UNAVAILABLE, ((InputFailure) failure.getCause()).reason());
            }
        }
        var shortQuery = new Selection(profile.resolve("timeout"), "mooc", "课", Optional.empty(),
                Optional.empty(), clock, Duration.ofMillis(50));
        fails(UNAVAILABLE, () -> factory.match(shortQuery));
        assertTrue(pages.cancelled.getAsBoolean());
    }
}
