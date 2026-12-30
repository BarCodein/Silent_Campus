package org.quietcampus.core.material;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;
import org.quietcampus.api.QuizInput.Choice;
import org.quietcampus.api.QuizInput.Kind;
import org.quietcampus.api.QuizInput.Question;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.QuizReview;
import org.quietcampus.core.StudyQuiz;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Synthetic-only fixture. No platform, account, browser, model or network is involved. */
final class MaterialFixtures {
    static final String PLUGIN_ID = "material.quiz";
    static final SourceKey SOURCE = new SourceKey(PLUGIN_ID, "synthetic", "formative");
    static final ItemKey ITEM = new ItemKey(SOURCE, "paper-1");
    static final QuizInput.Target TARGET = new QuizInput.Target(ITEM, 7, "attempt-1");
    static final UUID REQUEST = UUID.fromString("11111111-2222-4333-8444-555555555555");

    static final List<Question> QUESTIONS = List.of(
            new Question("q-single-formula", Kind.SINGLE,
                    "函数 $f(x)=\\frac{1}{x-1}$ 的定义域是？",
                    List.of(new Choice("opt-f1", "$x \\neq 1$"),
                            new Choice("opt-f2", "$x \\neq 0$"),
                            new Choice("opt-f3", "$x \\ge 1$"))),
            new Question("q-multiple", Kind.MULTIPLE, "下列哪些数是偶数？",
                    List.of(new Choice("opt-m1", "3"), new Choice("opt-m2", "4"),
                            new Choice("opt-m3", "7"), new Choice("opt-m4", "8"))),
            new Question("q-judge", Kind.TRUE_FALSE, "圆有四条边。",
                    List.of(new Choice("opt-true", "正确"), new Choice("opt-false", "错误"))),
            new Question("q-fill", Kind.FILL, "3+2=____", List.of()),
            new Question("q-open", Kind.OPEN, "请用一句话说明平均速度。", List.of()),
            new Question("q-image", Kind.SINGLE, "观察图，选择正确的结论。",
                    List.of(new Choice("opt-p1", "甲"), new Choice("opt-p2", "乙"),
                            new Choice("opt-p3", "无法确定"))),
            new Question("q-same-a", Kind.SINGLE, "选出结果等于 2 的选项。",
                    List.of(new Choice("sa-1", "1+1"), new Choice("sa-2", "2+2"))),
            new Question("q-same-b", Kind.SINGLE, "选出结果等于 2 的选项。",
                    List.of(new Choice("sb-1", "1+1"), new Choice("sb-2", "2+2"))),
            new Question("q-table", Kind.SINGLE,
                    "表达式 | 取值；a | b | 2；c | 3。哪一列是取值？",
                    List.of(new Choice("opt-t1", "表达式"), new Choice("opt-t2", "取值"))));

    /** Reply field order, answer order and a multiple-choice letter order are deliberately mixed. */
    static final String VALID_JSON = """
            {"answers":[
              {"question":"Q9","choices":["B"]},
              {"choices":["A"],"question":"Q1"},
              {"question":"Q6","choices":["A"]},
              {"question":"Q4","text":"5"},
              {"question":"Q2","choices":["D","B"]},
              {"question":"Q8","choices":["B"]},
              {"question":"Q3","choices":["B"]},
              {"question":"Q7","choices":["A"]},
              {"question":"Q5","text":"位移与时间的比值。\\n方向与位移相同。"}
            ],"version":1,"requestId":"11111111-2222-4333-8444-555555555555"}""";

    private MaterialFixtures() {
    }

    static QuizReview review(List<Question> questions, QuizInput.Target target) throws Exception {
        try (var catalog = new PluginCatalog(List.of(new DemoQuizPlugin(questions)))) {
            return catalog.readQuiz(target, CampusPlugin.Origin.DEMO);
        }
    }

    static List<QuestionMaterial> materials(QuizReview review) {
        var questions = review.questions();
        if (questions.size() != QUESTIONS.size()) throw new IllegalArgumentException("Fixture size mismatch");
        return List.of(
                new QuestionMaterial(questions.get(0).prompt(), questions.get(0).options(),
                        MaterialMarkdown.render(List.of(
                                new Block.Text("函数 "),
                                new Block.Formula("f(x)=\\frac{1}{x-1}", Block.FormulaMode.INLINE),
                                new Block.Text(" 的定义域是？"))),
                        List.of(
                                result(new Block.Formula("x \\neq 1", Block.FormulaMode.INLINE)),
                                result(new Block.Formula("x \\neq 0", Block.FormulaMode.INLINE)),
                                result(new Block.Formula("x \\ge 1", Block.FormulaMode.INLINE)))),
                textMaterial(questions.get(1)),
                textMaterial(questions.get(2)),
                textMaterial(questions.get(3)),
                textMaterial(questions.get(4)),
                imageMaterial(questions.get(5)),
                textMaterial(questions.get(6)),
                textMaterial(questions.get(7)),
                tableMaterial(questions.get(8)));
    }

    static QuestionMaterial textMaterial(StudyQuiz.Question question) {
        return new QuestionMaterial(question.prompt(), question.options(),
                result(new Block.Text(question.prompt())), textOptions(question));
    }

    static QuestionMaterial imageMaterial(StudyQuiz.Question question) {
        return new QuestionMaterial(question.prompt(), question.options(),
                MaterialMarkdown.render(List.of(new Block.Text(question.prompt()), new Block.Image(""))),
                textOptions(question));
    }

    static QuestionMaterial tableMaterial(StudyQuiz.Question question) {
        return new QuestionMaterial(question.prompt(), question.options(),
                MaterialMarkdown.render(List.of(
                        new Block.Table(List.of("表达式", "取值"),
                                List.of(List.of("a | b", "2"), List.of("c", "3"))),
                        new Block.Text("哪一列是取值？"))),
                textOptions(question));
    }

    static List<MaterialMarkdown.Result> textOptions(StudyQuiz.Question question) {
        var results = new ArrayList<MaterialMarkdown.Result>();
        for (var option : question.options()) results.add(result(new Block.Text(option)));
        return List.copyOf(results);
    }

    static MaterialMarkdown.Result result(Block... blocks) {
        return MaterialMarkdown.render(List.of(blocks));
    }

    /**
     * A synthetic DEMO provider. It has no stored credentials, no I/O and only echoes the
     * requested target so the catalog can enforce the normal target binding.
     */
    static final class DemoQuizPlugin implements QuizInput {
        private final List<Question> questions;

        DemoQuizPlugin(List<Question> questions) {
            this.questions = List.copyOf(questions);
        }

        @Override
        public String id() {
            return PLUGIN_ID;
        }

        @Override
        public int apiMajor() {
            return CampusPlugin.API_MAJOR;
        }

        @Override
        public CampusPlugin.Origin origin() {
            return CampusPlugin.Origin.DEMO;
        }

        @Override
        public Sheet read(Target target) throws InputFailure, InterruptedException {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            return new Sheet(target, questions);
        }
    }
}
