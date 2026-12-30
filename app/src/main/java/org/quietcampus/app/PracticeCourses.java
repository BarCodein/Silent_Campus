package org.quietcampus.app;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizInput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.mooc.MoocPlugin;
import org.quietcampus.mooc.MoocPractice;
import org.quietcampus.mooc.MoocRehearsal;
import org.quietcampus.yuketang.YuketangPractice;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.quietcampus.api.QuizInput.*;

/** Two explicit DEMO providers. All data is reproducible from the practice profile's fixed start. */
final class PracticeCourses {
    static final SourceKey COURSE = new SourceKey("example.course", "sample", "class-a");
    static final SourceKey LESSON = new SourceKey("example.lesson", "sample", "class-b");

    private PracticeCourses() {}

    static CourseSources installed(Instant base, Clock clock) {
        var mooc = new MoocPlugin(new MoocPractice(base), List.of(MoocPractice.COURSE, MoocPractice.CLASS),
                clock, ignored -> {});
        var courses = new CourseSources.Provider(mooc, Map.of(
                MoocPractice.COURSE.source(), "中国大学 MOOC · 公开课样本",
                MoocPractice.CLASS.source(), "同步 SPOC · 班级样本"),
                Optional.of(draft -> new MoocRehearsal(draft.requestId(), mooc.read(draft.source().target()))
                        .replay(draft)), Optional.of(PracticeCourses::example));
        var classroom = new YuketangPractice(clock);
        var yuketang = new CourseSources.Provider(classroom,
                Map.of(YuketangPractice.SOURCE, "雨课堂 · 大学物理样本"),
                Optional.of(classroom::replay), Optional.of(PracticeCourses::example));
        return examples(base).withOption("中国大学 MOOC 与 SPOC", courses)
                .withOption("雨课堂", yuketang);
    }

    static CourseSources examples(Instant base) {
        var quiz = new RawItem(new ItemKey(COURSE, "quiz-7"), 2, RawItem.Kind.QUIZ,
                "数学小测 · 数与运算", "共 3 道练习题，可在本机试填。", base,
                Optional.of(base.plusSeconds(24 * 3600)), RawItem.Progress.OPEN);
        var lesson = new RawItem(new ItemKey(LESSON, "lesson-2"), 1, RawItem.Kind.LESSON,
                "物理课堂 · 波的叠加", "本节回顾同频波的相位差与合振幅的关系。", base,
                Optional.empty(), RawItem.Progress.UNKNOWN);
        var assessment = new Assessment(quiz);
        return new CourseSources(
                new CourseSources.Provider(assessment, Map.of(COURSE, "数学课程 · 离线样本"),
                        Optional.of(assessment::replay), Optional.of(PracticeCourses::example)),
                new CourseSources.Provider(new Listing(lesson), Map.of(LESSON, "物理课堂 · 离线样本"),
                        Optional.empty()));
    }

    private static String example(UUID request) {
        return """
                {"version":1,"requestId":"%s","answers":[
                  {"question":"Q2","choices":["A","C"]},
                  {"question":"Q3","review":true},
                  {"question":"Q1","choices":["B"]}]}
                """.formatted(request);
    }

    private static class Listing implements PullInput {
        private final RawItem entry;

        Listing(RawItem entry) { this.entry = entry; }

        public String id() { return entry.key().source().pluginId(); }
        public int apiMajor() { return API_MAJOR; }
        public Origin origin() { return Origin.DEMO; }

        public Page pull(SourceKey source, Optional<String> cursor) throws InputFailure {
            if (!source.equals(entry.key().source()) || cursor.isPresent()) throw invalid();
            return new Page(List.of(entry), Optional.empty(), false);
        }
    }

    private static final class Assessment extends Listing implements QuizDiscovery {
        private final Sheet sheet;

        Assessment(RawItem quiz) {
            super(quiz);
            sheet = new Sheet(new Target(quiz.key(), quiz.revision(), "preview-a"), List.of(
                    new Question("q9", Kind.SINGLE, "二加三等于多少？",
                            List.of(new Choice("c8", "四"), new Choice("c1", "五"))),
                    new Question("q2", Kind.MULTIPLE, "选出偶数。",
                            List.of(new Choice("n5", "二"), new Choice("n7", "三"), new Choice("n3", "四"))),
                    new Question("q6", Kind.SINGLE, "需要核实吗？",
                            List.of(new Choice("yes", "是"), new Choice("no", "否")))));
        }

        @Override public Optional<Target> locate(RawItem item) throws InputFailure {
            if (!item.key().equals(sheet.target().item()) || item.revision() != sheet.target().revision()) {
                throw invalid();
            }
            return Optional.of(sheet.target());
        }

        @Override public Sheet read(Target target) throws InputFailure {
            if (!target.equals(sheet.target())) throw invalid();
            return sheet;
        }

        /** A fresh, empty in-memory form. Read every control back in the original visual order. */
        private QuizDraft replay(QuizDraft draft) throws InputFailure, InterruptedException {
            if (!draft.matches(sheet)) throw invalid();
            record Control(String question, String option) {}
            var checked = new HashSet<Control>();
            for (var value : draft.values()) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                if (value instanceof QuizDraft.Select selected) {
                    for (var option : selected.optionIds()) checked.add(new Control(selected.questionId(), option));
                } else if (!(value instanceof QuizDraft.Review)) throw invalid();
            }
            var observed = new ArrayList<QuizDraft.Value>();
            for (var question : sheet.questions()) {
                var selected = question.choices().stream().map(QuizInput.Choice::id)
                        .filter(id -> checked.contains(new Control(question.id(), id))).toList();
                observed.add(selected.isEmpty() ? new QuizDraft.Review(question.id())
                        : new QuizDraft.Select(question.id(), selected));
            }
            return new QuizDraft(draft.requestId(), sheet, observed);
        }
    }

    private static InputFailure invalid() { return new InputFailure(InputFailure.Reason.INVALID_DATA); }
}
