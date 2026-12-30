package org.quietcampus.core.material;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizInput;
import org.quietcampus.api.QuizInput.Choice;
import org.quietcampus.api.QuizInput.Kind;
import org.quietcampus.api.QuizInput.Question;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A small executable counterpart of the call example in the lane report. */
class MaterialExampleTest {
    private static final UUID REQUEST = UUID.fromString("22222222-3333-4444-8555-666666666666");

    @Test
    void minimalCallExampleCompilesAndRuns() throws Exception {
        var source = new SourceKey(MaterialFixtures.PLUGIN_ID, "synthetic", "example");
        var target = new QuizInput.Target(new ItemKey(source, "example-1"), 1, "attempt-example");
        Question question = new Question("example-q", Kind.SINGLE,
                "函数 $f(x)=\\frac{1}{x}$ 在整个定义域上的值域是？",
                List.of(new Choice("example-a", "$y \\neq 0$"),
                        new Choice("example-b", "$y = 0$")));

        try (var catalog = new PluginCatalog(List.of(
                new MaterialFixtures.DemoQuizPlugin(List.of(question))))) {
            var original = catalog.readQuiz(target, CampusPlugin.Origin.DEMO);
            var fresh = catalog.readQuiz(target, CampusPlugin.Origin.DEMO);

            // Convert the platform-visible fragments; no IDs or control fields enter the blocks.
            var stem = MaterialMarkdown.render(List.of(
                    new Block.Text("函数 "),
                    new Block.Formula("f(x)=\\frac{1}{x}", Block.FormulaMode.INLINE),
                    new Block.Text(" 在整个定义域上的值域是？")));
            var optionA = MaterialMarkdown.render(List.of(
                    new Block.Formula("y \\neq 0", Block.FormulaMode.INLINE)));
            var optionB = MaterialMarkdown.render(List.of(
                    new Block.Formula("y = 0", Block.FormulaMode.INLINE)));
            var visible = original.questions().getFirst();
            var material = new QuestionMaterial(visible.prompt(), visible.options(),
                    stem, List.of(optionA, optionB));

            String json = """
                    {"version":1,"requestId":"22222222-3333-4444-8555-666666666666","answers":[
                      {"question":"Q1","choices":["A"]}]}""";
            QuizDraft draft = MaterialAnswers.draft(original, REQUEST, json, fresh, List.of(material));

            assertEquals("函数 $f(x)=\\frac{1}{x}$ 在整个定义域上的值域是？", stem.markdown());
            assertEquals("$y \\neq 0$", optionA.markdown());
            assertEquals("$y = 0$", optionB.markdown());
            assertEquals(new QuizDraft.Select("example-q", List.of("example-a")),
                    draft.values().getFirst());
            assertEquals(target, draft.source().target());
        }
    }
}
