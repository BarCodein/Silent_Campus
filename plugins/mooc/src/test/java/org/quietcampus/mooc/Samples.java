package org.quietcampus.mooc;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizInput;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.quietcampus.api.QuizInput.Kind.*;
import static org.quietcampus.mooc.MoocSource.*;

final class Samples implements MoocSource {
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T04:00:00Z"), ZoneOffset.UTC);
    static final Binding MAIN = new Binding(new SourceKey("mooc", "sample", "class-a"),
            Entry.MOOC, "course", "term", "term");
    static final Binding SYNC = new Binding(new SourceKey("mooc", "sample", "class-b"),
            Entry.SPOC, "campus", "local", "term");
    static final UUID REQUEST = UUID.fromString("843195ab-19e9-4ce5-a0cc-f9739bd7f9b8");
    static final List<Block> THREE = List.of(
            new Block("q9", SINGLE, Material.TEXT, "二加三等于多少？", List.of(opt("c8", "四"), opt("c1", "五"))),
            new Block("q2", MULTIPLE, Material.TEXT, "选出偶数。",
                    List.of(opt("n5", "二"), opt("n7", "三"), opt("n3", "四"))),
            new Block("q6", SINGLE, Material.TEXT, "需要核实吗？", List.of(opt("yes", "是"), opt("no", "否"))));
    static final List<Block> TEXT = List.of(
            new Block("judge", TRUE_FALSE, Material.TEXT, "零是偶数。", List.of(opt("t", "正确"), opt("f", "错误"))),
            new Block("fill", FILL, Material.TEXT, "填一个数字。", List.of()),
            new Block("explain", OPEN, Material.TEXT, "简述理由。", List.of()));

    static Option opt(String id, String text) { return new Option(id, Material.TEXT, text); }

    static QuizDraft draft(QuizInput.Sheet sheet) {
        return new QuizDraft(REQUEST, sheet, List.of(new QuizDraft.Select("q9", List.of("c1")),
                new QuizDraft.Select("q2", List.of("n5", "n3")), new QuizDraft.Review("q6")));
    }

    static Row row(String task, Stage stage, Receipt receipt, long revision, Access access, String batch) {
        var kind = task.startsWith("quiz") ? RawItem.Kind.QUIZ : RawItem.Kind.ASSIGNMENT;
        return new Row(task, kind, stage, revision, "同名练习", Optional.of(Instant.EPOCH.plusSeconds(revision)),
                receipt, 0, 100, access, Optional.ofNullable(batch));
    }

    static Row quiz() {
        return row("quiz-7", Stage.SUBMISSION, Receipt.UNKNOWN, 2, Access.ENDED_PASSIVE, "preview-a");
    }

    static Snapshot dozen(Binding b, long generation, Receipt receipt) {
        var rows = IntStream.range(1, 13).mapToObj(i -> row(i <= 6 ? "work-" + i : "quiz-" + i,
                Stage.SUBMISSION, receipt, 2, Access.ENDED_PASSIVE, "preview-a")).toList();
        return new Snapshot(b, b.term().equals(b.contentTerm()) ? List.of() : List.of(b.contentTerm()),
                generation, true, rows);
    }

    final Map<Binding, Snapshot> pages = new HashMap<>();
    final Map<Binding, Optional<Long>> resumes = new HashMap<>();
    final List<MoocPlugin.Gap> gaps = new ArrayList<>();
    Binding failed;
    InputFailure.Reason failure = InputFailure.Reason.LOGIN_REQUIRED;
    Binding paperCourse = MAIN;
    List<Block> blocks = THREE;
    int omitted;
    int reads;
    Access access = Access.ENDED_PASSIVE;

    Samples() {
        pages.put(MAIN, dozen(MAIN, 8, Receipt.UNKNOWN));
        pages.put(SYNC, dozen(SYNC, 3, Receipt.CONFIRMED));
    }

    MoocPlugin plugin() { return new MoocPlugin(this, pages.keySet(), CLOCK, gaps::add); }

    void rows(Row... rows) { pages.put(MAIN, new Snapshot(MAIN, List.of(), 9, true, List.of(rows))); }

    @Override public Snapshot list(Binding binding, Optional<Long> committed) throws InputFailure {
        resumes.put(binding, committed);
        if (binding.equals(failed)) throw new InputFailure(failure);
        return pages.get(binding);
    }

    @Override public Paper preview(Binding binding, QuizInput.Target target) {
        reads++;
        return new Paper(paperCourse, target, access, blocks.size() + omitted, blocks);
    }
}
