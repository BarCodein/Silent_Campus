package org.quietcampus.mooc;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizRehearsal;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.api.QuizInput.*;
import static org.quietcampus.api.QuizRehearsal.checked;
import static org.quietcampus.mooc.MoocPluginTest.invalid;
import static org.quietcampus.mooc.MoocSource.*;
import static org.quietcampus.mooc.Samples.*;

class MoocRehearsalTest {
    private static Playwright driver;
    private static Browser browser;

    @BeforeAll static void open() {
        driver = Playwright.create(new Playwright.CreateOptions().setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
        browser = driver.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome")
                .setHeadless(true).setArgs(List.of("--disable-background-networking", "--disable-sync")));
    }

    @AfterAll static void close() {
        if (browser != null) browser.close();
        if (driver != null) driver.close();
    }

    private Sheet read(List<Block> blocks, boolean assignment) throws Exception {
        var source = new Samples();
        source.blocks = blocks;
        var plugin = source.plugin();
        var page = plugin.pull(MAIN.source(), Optional.empty());
        String task = assignment ? "work-1" : "quiz-7";
        var item = page.items().stream().filter(i -> i.key().localId().endsWith("." + task + ".SUBMISSION"))
                .findFirst().orElseThrow();
        assertEquals(assignment ? RawItem.Kind.ASSIGNMENT : RawItem.Kind.QUIZ, item.kind());
        assertEquals(RawItem.Progress.UNKNOWN, item.progress());
        var target = QuizDiscovery.checked(plugin, item).orElseThrow();
        assertEquals(item.key(), target.item());
        assertEquals(2, target.revision());
        assertEquals("preview-a", target.attemptId());
        assertEquals(0, source.reads);
        return plugin.read(target);
    }

    @Test void commonThreeFromListToOfflineCopy() throws Exception {
        var sheet = read(THREE, false);
        assertEquals("MOOC.course.term.term.QUIZ.quiz-7.SUBMISSION", sheet.target().item().localId());
        assertEquals(List.of("q9", "q2", "q6"), sheet.questions().stream().map(Question::id).toList());
        var proposed = draft(sheet);
        var fresh = read(THREE, false);
        assertEquals(sheet, fresh);
        var counts = new QuizRehearsal.Counts(2, 1);
        assertEquals(counts, checked(new MoocRehearsal(REQUEST, fresh), proposed));
        try (var form = new OfflineForm(browser, fresh)) {
            var adapter = new MoocRehearsal(REQUEST, form);
            assertEquals(counts, checked(adapter, proposed));
            assertEquals(8, form.scans);
            assertEquals(3, form.writes);
            assertEquals(3, form.selected());
            assertEquals(List.of(1, 2, 2), adapter.report().verifiedWrites());
            invalid(() -> checked(adapter, proposed));
            assertEquals(3, form.writes);
            var values = form.scan().values();
            assertEquals("1", values.get(new MoocRehearsal.Field("q9", "c1")));
            assertEquals("1", values.get(new MoocRehearsal.Field("q2", "n5")));
            assertEquals("1", values.get(new MoocRehearsal.Field("q2", "n3")));
            assertEquals("", values.get(new MoocRehearsal.Field("q6", "yes")));
            assertEquals("", values.get(new MoocRehearsal.Field("q6", "no")));
        }
    }

    @Test void staleIdentityOrderOrOldAnswerStopsBeforeFirstChange() throws Exception {
        var original = read(THREE, false);
        var proposed = draft(original);
        var item = original.target().item();
        var other = new ItemKey(new SourceKey("mooc", "other", "class-a"), item.localId());
        var reordered = new ArrayList<>(THREE);
        var q = reordered.getFirst();
        reordered.set(0, new Block(q.id(), q.kind(), q.material(), q.prompt(), q.options().reversed()));
        for (var fresh : List.of(new Sheet(new Target(other, 2, "preview-a"), original.questions()),
                new Sheet(new Target(item, 2, "preview-b"), original.questions()),
                new Sheet(new Target(item, 3, "preview-a"), original.questions()),
                read(reordered, false), read(THREE.reversed(), false))) {
            try (var form = new OfflineForm(browser, fresh)) {
                invalid(() -> checked(new MoocRehearsal(REQUEST, form), proposed));
                assertEquals(0, form.writes);
            }
        }
        try (var form = new OfflineForm(browser, original)) {
            invalid(() -> checked(new MoocRehearsal(new UUID(0, 1), form), proposed));
            form.seedAnswer();
            invalid(() -> checked(new MoocRehearsal(REQUEST, form), proposed));
            assertEquals(0, form.writes);
            assertEquals(1, form.selected());
        }
    }

    @Test void tenGroupsSixSelectedFourReviewed() throws Exception {
        var options = List.of(opt("a", "甲"), opt("b", "乙"), opt("c", "丙"), opt("d", "丁"));
        var blocks = IntStream.range(0, 10).mapToObj(i -> new Block("g" + i, Kind.SINGLE,
                Material.TEXT, "练习" + i, options)).toList();
        var values = new ArrayList<QuizDraft.Value>();
        for (int i = 0; i < 10; i++) {
            values.add(i % 3 == 0 ? new QuizDraft.Review("g" + i)
                    : new QuizDraft.Select("g" + i, List.of(options.get(i % 4).id())));
        }
        var sheet = read(blocks, false);
        try (var form = new OfflineForm(browser, sheet)) {
            assertEquals(new QuizRehearsal.Counts(6, 4),
                    checked(new MoocRehearsal(REQUEST, form), new QuizDraft(REQUEST, sheet, values)));
            assertEquals(6, form.selected());
            assertEquals(6, form.writes);
            assertEquals(14, form.scans);
        }
    }

    @Test void assignmentJudgmentFillAndLiteralText() throws Exception {
        var sheet = read(TEXT, true);
        var draft = new QuizDraft(REQUEST, sheet, List.of(new QuizDraft.Select("judge", List.of("t")),
                new QuizDraft.Write("fill", "0"), new QuizDraft.Write("explain", "<零> & 偶数")));
        try (var form = new OfflineForm(browser, read(TEXT, true))) {
            assertEquals(new QuizRehearsal.Counts(3, 0), checked(new MoocRehearsal(REQUEST, form), draft));
            assertEquals(List.of("<零> & 偶数"), form.editors());
            assertEquals(8, form.scans);
            assertEquals(3, form.writes);
        }
    }

    @Test void onlyMiddleEditorChangesAndHiddenBuffersStayBlank() throws Exception {
        var blocks = IntStream.range(1, 4).mapToObj(i -> new Block("e" + i, Kind.OPEN,
                Material.TEXT, "简答" + i, List.of())).toList();
        var sheet = read(blocks, true);
        var proposed = new QuizDraft(REQUEST, sheet, List.of(new QuizDraft.Review("e1"),
                new QuizDraft.Write("e2", "第二题"), new QuizDraft.Review("e3")));
        try (var form = new OfflineForm(browser, sheet)) {
            assertEquals(new QuizRehearsal.Counts(1, 2), checked(new MoocRehearsal(REQUEST, form), proposed));
            assertEquals(List.of("", "第二题", ""), form.editors());
            assertEquals(List.of("", "", ""), form.buffers());
            assertEquals(4, form.scans);
            assertEquals(1, form.writes);
        }
        try (var form = new OfflineForm(browser, sheet)) {
            form.hideEditor();
            invalid(() -> checked(new MoocRehearsal(REQUEST, form), proposed));
            assertEquals(0, form.writes);
        }
    }

    @Test void accidentalChangeToReviewStopsRemainingWrites() throws Exception {
        var sheet = read(THREE, false);
        var proposed = draft(sheet);
        try (var form = new OfflineForm(browser, sheet)) {
            var adapter = new MoocRehearsal(REQUEST, new MoocRehearsal.Copy() {
                @Override public MoocRehearsal.State scan() throws InputFailure { return form.scan(); }
                @Override public void change(MoocRehearsal.Field field, String value) {
                    form.change(field, value);
                    form.change(new MoocRehearsal.Field("q6", "yes"), "1");
                }
            });
            invalid(() -> checked(adapter, proposed));
            assertEquals(new MoocRehearsal.Report(List.of(), 1, List.of(3)), adapter.report());
            assertEquals(2, form.selected());
            assertEquals(2, form.writes);
        }
    }

    @Test void interruptedAfterSecondWriteNeverResends() throws Exception {
        var sheet = read(THREE, false);
        var proposed = draft(sheet);
        try (var form = new OfflineForm(browser, sheet)) {
            var adapter = new MoocRehearsal(REQUEST, new MoocRehearsal.Copy() {
                @Override public MoocRehearsal.State scan() throws InputFailure { return form.scan(); }
                @Override public void change(MoocRehearsal.Field field, String value) {
                    form.change(field, value);
                    if (form.writes == 2) Thread.currentThread().interrupt();
                }
            });
            try {
                assertThrows(InterruptedException.class, () -> checked(adapter, proposed));
            } finally {
                Thread.interrupted();
            }
            assertEquals(new MoocRehearsal.Report(List.of(1), 2, List.of()), adapter.report());
            invalid(() -> checked(adapter, proposed));
            assertEquals(2, form.writes);
            assertEquals(2, form.selected());
        }
    }
}
