package org.quietcampus.core.material.html;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;
import org.quietcampus.api.QuizInput.Choice;
import org.quietcampus.api.QuizInput.Kind;
import org.quietcampus.api.QuizInput.Question;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.QuizExchange;
import org.quietcampus.core.QuizReview;
import org.quietcampus.core.material.MaterialMarkdown;
import org.quietcampus.core.material.QuestionMaterial;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Synthetic-only HTML fixture; no browser, network, platform or external model is involved. */
final class HtmlMaterialFixture {
    static final String PLUGIN_ID = "html.material.quiz";
    static final SourceKey SOURCE = new SourceKey(PLUGIN_ID, "synthetic", "formative");
    static final ItemKey ITEM = new ItemKey(SOURCE, "paper-1");
    static final QuizInput.Target TARGET = new QuizInput.Target(ITEM, 7, "attempt-1");
    static final UUID REQUEST = UUID.fromString("55555555-6666-4777-8888-999999999999");

    record HtmlQuestion(Question question, String stemHtml, List<String> optionHtml) {
    }

    static final List<HtmlQuestion> HTML_QUESTIONS = List.of(
            new HtmlQuestion(
                    new Question("html-q-formula", Kind.SINGLE,
                            "函数 f(x)=1/(x-1) 的定义域是？",
                            List.of(new Choice("html-q1-a", "x≠1"),
                                    new Choice("html-q1-b", "x≠0"),
                                    new Choice("html-q1-c", "x≥1"))),
                    "<p>函数 <span data-latex=\"f(x)=\\frac{1}{x-1}\">f(x)=1/(x-1)</span> 的定义域是？</p>",
                    List.of("<span data-latex=\"x \\neq 1\">x≠1</span>",
                            "<span data-latex=\"x \\neq 0\">x≠0</span>",
                            "<span data-latex=\"x \\ge 1\">x≥1</span>")),
            new HtmlQuestion(
                    new Question("html-q-table", Kind.MULTIPLE,
                            "下表哪些数对满足 x+y=5？ 组 x y 甲 2 3 乙 1 5",
                            List.of(new Choice("html-q2-a", "甲"),
                                    new Choice("html-q2-b", "乙"),
                                    new Choice("html-q2-c", "甲和乙"),
                                    new Choice("html-q2-d", "都不满足"))),
                    """
                    <p>下表哪些数对满足 <span data-latex="x+y=5">x+y=5</span>？</p>
                    <table>
                      <thead><tr><th>组</th><th>x</th><th>y</th></tr></thead>
                      <tbody>
                        <tr><td>甲</td><td>2</td><td>3</td></tr>
                        <tr><td>乙</td><td>1</td><td>5</td></tr>
                      </tbody>
                    </table>
                    """,
                    List.of("<span>甲</span>", "乙", "<b>甲和乙</b>", "都不满足")),
            new HtmlQuestion(
                    new Question("html-q-truefalse", Kind.TRUE_FALSE, "圆有四条边。",
                            List.of(new Choice("html-q3-true", "正确"),
                                    new Choice("html-q3-false", "错误"))),
                    "<p>&#22278;有四条边。</p>",
                    List.of("<span>正确</span>", "<b>错误</b>")),
            new HtmlQuestion(
                    new Question("html-q-fill", Kind.FILL, "3 + 2 = ____", List.of()),
                    "<p>3 + 2 = ____</p>",
                    List.of()),
            new HtmlQuestion(
                    new Question("html-q-open", Kind.OPEN,
                            "解释 H2O 中“2”的含义，并列出两点。 写出位置 说明作用", List.of()),
                    """
                    <p>解释 H<sub>2</sub>O 中&ldquo;2&rdquo;的含义，并列出两点。</p>
                    <ul><li>写出位置</li><li>说明作用</li></ul>
                    """,
                    List.of()),
            new HtmlQuestion(
                    new Question("html-q-image", Kind.SINGLE, "观察图，选择正确的结论。",
                            List.of(new Choice("html-q6-a", "甲"),
                                    new Choice("html-q6-b", "乙"),
                                    new Choice("html-q6-c", "无法确定"))),
                    "<p>观察图，选择正确的结论。</p><img src=\"synthetic-image://one\" alt=\"\">",
                    List.of("甲", "乙", "无法确定")),
            new HtmlQuestion(
                    new Question("html-q-same-a", Kind.SINGLE, "选出结果等于 2 的选项。",
                            List.of(new Choice("html-q7-a", "1+1"),
                                    new Choice("html-q7-b", "2+2"))),
                    "<p>选出结果等于 2 的选项。</p>",
                    List.of("<span>1+1</span>", "2+2")),
            new HtmlQuestion(
                    new Question("html-q-same-b", Kind.SINGLE, "选出结果等于 2 的选项。",
                            List.of(new Choice("html-q8-a", "1+1"),
                                    new Choice("html-q8-b", "2+2"))),
                    "<p>选出结果等于 2 的选项。</p>",
                    List.of("<span>1+1</span>", "2+2")));

    static final List<Question> QUESTIONS = HTML_QUESTIONS.stream()
            .map(HtmlQuestion::question)
            .toList();

    static final String VALID_JSON = """
            {"answers":[
              {"question":"Q8","choices":["B"]},
              {"question":"Q1","choices":["A"]},
              {"question":"Q4","text":"5"},
              {"question":"Q6","choices":["A"]},
              {"question":"Q2","choices":["D","A"]},
              {"question":"Q3","choices":["B"]},
              {"question":"Q7","choices":["A"]},
              {"question":"Q5","text":"写出位置。\\n说明作用。"}
            ],"version":1,"requestId":"55555555-6666-4777-8888-999999999999"}""";

    private HtmlMaterialFixture() {
    }

    static QuizReview review(List<Question> questions, QuizInput.Target target) throws Exception {
        try (var catalog = new PluginCatalog(List.of(new DemoQuizPlugin(questions)))) {
            return catalog.readQuiz(target, CampusPlugin.Origin.DEMO);
        }
    }

    static List<QuestionMaterial> materials(QuizReview review) {
        var questions = review.questions();
        if (questions.size() != HTML_QUESTIONS.size()) throw new IllegalArgumentException("Fixture size");
        var materials = new ArrayList<QuestionMaterial>();
        for (int i = 0; i < HTML_QUESTIONS.size(); i++) {
            var html = HTML_QUESTIONS.get(i);
            var optionMaterials = new ArrayList<MaterialMarkdown.Result>();
            for (var optionHtml : html.optionHtml()) {
                optionMaterials.add(HtmlMaterial.render(optionHtml));
            }
            materials.add(new QuestionMaterial(questions.get(i).prompt(), questions.get(i).options(),
                    HtmlMaterial.render(html.stemHtml()), optionMaterials));
        }
        return List.copyOf(materials);
    }

    /** A test-only assembled request view: the model stand-in sees the converted Markdown itself. */
    static String modelPrompt(QuizReview review, List<QuestionMaterial> materials) {
        var prompt = new StringBuilder("requestId: ").append(REQUEST).append("\n\n")
                .append(QuizExchange.instruction()).append("\n\n# HTML 材料题面\n\n");
        for (int i = 0; i < review.questions().size(); i++) {
            var question = review.questions().get(i);
            var material = materials.get(i);
            prompt.append("Q").append(i + 1).append(" [").append(question.kind()).append("]\n")
                    .append(material.stem().markdown()).append("\n");
            for (int j = 0; j < material.optionMaterials().size(); j++) {
                prompt.append((char) ('A' + j)).append(". ")
                        .append(material.optionMaterials().get(j).markdown()).append("\n");
            }
            prompt.append('\n');
        }
        return prompt.toString();
    }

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
