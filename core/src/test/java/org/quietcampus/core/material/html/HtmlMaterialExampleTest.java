package org.quietcampus.core.material.html;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.material.MaterialAnswers;
import org.quietcampus.core.material.MaterialMarkdown;
import org.quietcampus.core.material.QuestionMaterial;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A compiled counterpart of the minimal call example in the lane report. */
class HtmlMaterialExampleTest {
    @Test
    void minimalCallExampleCompilesAndRuns() throws Exception {
        var htmlQuestion = HtmlMaterialFixture.HTML_QUESTIONS.getFirst();
        try (var catalog = new PluginCatalog(List.of(
                new HtmlMaterialFixture.DemoQuizPlugin(List.of(htmlQuestion.question()))))) {
            var original = catalog.readQuiz(HtmlMaterialFixture.TARGET, CampusPlugin.Origin.DEMO);
            var fresh = catalog.readQuiz(HtmlMaterialFixture.TARGET, CampusPlugin.Origin.DEMO);
            var visible = original.questions().getFirst();
            MaterialMarkdown.Result stem = HtmlMaterial.render(htmlQuestion.stemHtml());
            var optionMaterials = new ArrayList<MaterialMarkdown.Result>();
            for (var option : htmlQuestion.optionHtml()) {
                optionMaterials.add(HtmlMaterial.render(option));
            }
            var material = new QuestionMaterial(visible.prompt(), visible.options(),
                    stem, optionMaterials);
            String json = """
                    {"version":1,"requestId":"55555555-6666-4777-8888-999999999999","answers":[
                      {"question":"Q1","choices":["A"]}]}""";

            QuizDraft draft = MaterialAnswers.draft(original, HtmlMaterialFixture.REQUEST,
                    json, fresh, List.of(material));
            assertEquals(new QuizDraft.Select("html-q-formula", List.of("html-q1-a")),
                    draft.values().getFirst());
            assertEquals("函数 $f(x)=\\frac{1}{x-1}$ 的定义域是？", stem.markdown());
        }
    }
}
