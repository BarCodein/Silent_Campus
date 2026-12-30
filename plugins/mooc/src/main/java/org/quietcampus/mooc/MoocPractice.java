package org.quietcampus.mooc;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** A deterministic snapshot for the installed desktop. The two entries share content only. */
public final class MoocPractice implements MoocSource {
    public static final Binding COURSE = new Binding(new SourceKey("mooc", "sample", "class-a"),
            Entry.MOOC, "arithmetic", "term-a", "term-a");
    public static final Binding CLASS = new Binding(new SourceKey("mooc", "sample", "class-b"),
            Entry.SPOC, "arithmetic", "term-b", "term-a");

    private final Instant since;

    public MoocPractice(Instant since) { this.since = since; }

    @Override public Snapshot list(Binding binding, Optional<Long> committed) throws InputFailure {
        boolean course = COURSE.equals(binding);
        if (!course && !CLASS.equals(binding)) throw invalid();
        return new Snapshot(binding, List.of(COURSE.term()), course ? 8 : 3, true, List.of(
                new Row("quiz-7", RawItem.Kind.QUIZ, Stage.SUBMISSION, 2, "基础运算测验", Optional.empty(),
                        Receipt.UNKNOWN, 0, null, Access.ENDED_PASSIVE, Optional.of("preview-a")),
                new Row("written-3", RawItem.Kind.ASSIGNMENT, Stage.SUBMISSION, 1, "等差数列作业", Optional.empty(),
                        Receipt.UNKNOWN, null, null, Access.ENDED_PASSIVE, Optional.of("written-a")),
                new Row("report-2", RawItem.Kind.ASSIGNMENT, Stage.SUBMISSION, 1, "数列观察报告",
                        Optional.of(since.plusSeconds(172800)), course ? Receipt.CONFIRMED : Receipt.OUTSTANDING,
                        null, null, Access.ACTIVE, Optional.empty()),
                new Row("report-2", RawItem.Kind.ASSIGNMENT, Stage.PEER_REVIEW, 1, "数列观察报告 · 互评",
                        Optional.of(since.plusSeconds(259200)), Receipt.OUTSTANDING,
                        null, null, Access.UNKNOWN, Optional.empty())));
    }

    @Override public Paper preview(Binding binding, QuizInput.Target target) throws InputFailure {
        if ((!COURSE.equals(binding) && !CLASS.equals(binding)) || !binding.source().equals(target.item().source())) {
            throw invalid();
        }
        String scope = String.join(".", binding.entry().name(), binding.course(), binding.term(), binding.contentTerm());
        if (target.item().localId().equals(scope + ".ASSIGNMENT.written-3.SUBMISSION")
                && target.revision() == 1 && "written-a".equals(target.attemptId())) {
            return new Paper(binding, target, Access.ENDED_PASSIVE, 2, List.of(
                    new Block("term", QuizInput.Kind.FILL, Material.TEXT, "数列 2、5、8、11 的下一项是？", List.of()),
                    new Block("explain", QuizInput.Kind.OPEN, Material.TEXT, "说明你怎样从首项求出第十项。", List.of())));
        }
        if (!target.item().localId().equals(scope + ".QUIZ.quiz-7.SUBMISSION")
                || target.revision() != 2 || !"preview-a".equals(target.attemptId())) throw invalid();
        return new Paper(binding, target, Access.ENDED_PASSIVE, 3, List.of(
                new Block("q9", QuizInput.Kind.SINGLE, Material.TEXT, "二加三等于多少？",
                        List.of(choice("c8", "四"), choice("c1", "五"))),
                new Block("q2", QuizInput.Kind.MULTIPLE, Material.TEXT, "选出偶数。",
                        List.of(choice("n5", "二"), choice("n7", "三"), choice("n3", "四"))),
                new Block("q6", QuizInput.Kind.SINGLE, Material.TEXT, "需要核实吗？",
                        List.of(choice("yes", "是"), choice("no", "否")))));
    }

    private static Option choice(String id, String label) { return new Option(id, Material.TEXT, label); }
    private static InputFailure invalid() { return new InputFailure(InputFailure.Reason.INVALID_DATA); }
}
