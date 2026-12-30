package org.quietcampus.app;

import org.quietcampus.core.AssignmentExchange;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.demo.PracticeQuizPlugin;
import org.quietcampus.core.StudyAssignment;
import org.quietcampus.core.StudyQuiz;
import org.quietcampus.desktop.StudyAssistant;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/** Explicit, billable acceptance check. Never discovered by JUnit. Only built-in fictional worksheets. */
public final class StudyModelLiveCheck {
    private StudyModelLiveCheck() { }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Choose one built-in test");
        var study = new DeepSeekStudy();
        try {
            switch (args[0]) {
                case "quiz" -> quiz(study);
                case "plugin" -> plugin(study);
                case "assignment" -> assignment(study);
                case "missing" -> missing(study);
                default -> throw new IllegalArgumentException("Unknown test");
            }
        } catch (StudyAssistant.Failure failed) {
            System.out.println("STUDY_MODEL_FAILURE reason=" + failed.reason());
            System.exit(1);
        }
    }

    private static void quiz(StudyAssistant study) throws Exception {
        var result = study.quiz(StudyQuiz.parse(StudyQuiz.sample())).run();
        cost(result);
        var draft = result.draft();
        int correct = 0;
        for (int i = 0; i < 3; i++) if (draft.get(i).equals(List.of("B", "AC", "A").get(i))) correct++;
        if (draft.get(3).matches("6\\.50*|13\\s*/\\s*2")) correct++;
        String open = draft.get(4);
        System.out.println("QUIZ structured=" + draft.size() + " objective=" + correct
                + "/4 openPresent=" + !open.isBlank());
        if (correct != 4 || open.isBlank()) throw new AssertionError("Review quiz quality");
    }

    private static void plugin(StudyAssistant study) throws Exception {
        try (var catalog = new PluginCatalog(List.of(new PracticeQuizPlugin()))) {
            var target = PracticeQuizPlugin.target();
            var review = catalog.readQuiz(target, CampusPlugin.Origin.DEMO);
            var proposal = study.quiz(review, () -> {
                try {
                    return CompletableFuture.completedFuture(catalog.readQuiz(target, CampusPlugin.Origin.DEMO));
                } catch (Exception stale) {
                    return CompletableFuture.failedFuture(stale);
                }
            });
            if (proposal.preview().markdown().contains("q-71")
                    || proposal.preview().markdown().contains("c-456")) throw new AssertionError("Identifier leak");
            var result = proposal.run();
            cost(result);
            var answers = review.reviewAgainst(catalog.readQuiz(target, CampusPlugin.Origin.DEMO), result.draft());
            int correct = 0;
            var expected = List.of(List.of("c-456"), List.of("c-480", "c-314"), List.of("c-601"));
            for (int i = 0; i < expected.size(); i++) if (answers.get(i).selectedIds().equals(expected.get(i))) correct++;
            if (answers.get(3).text().orElse("").matches("7\\.750*|31\\s*/\\s*4")) correct++;
            System.out.println("PLUGIN binding=" + answers.size() + " objective=" + correct
                    + "/4 openPresent=" + answers.getLast().filled());
            if (correct != 4 || !answers.getLast().filled()) throw new AssertionError("Review sample sheet quality");
        }
    }

    private static void assignment(StudyAssistant study) throws Exception {
        var result = study.assignment(AssignmentExchange.sample()).run();
        cost(result);
        var draft = result.draft();
        String body = draft.body();
        var expected = List.of("8.00", "16.00", "48.00", "64.00", "6.40");
        long matches = expected.stream().filter(value ->
                Pattern.compile("(?<![0-9.])" + Pattern.quote(value) + "(?!\\d)").matcher(body).find()).count();
        long equations = body.chars().filter(ch -> ch == '=' || ch == '＝').count();
        System.out.println("ASSIGNMENT structured=true numericalMatches=" + matches + "/5 equations="
                + equations + " speedUnit=" + body.contains("m/s") + " review=" + draft.needsReview());
        if (draft.needsReview() || matches != 5 || equations < 3) throw new AssertionError("Review calculation quality");
    }

    private static void missing(StudyAssistant study) throws Exception {
        var result = study.assignment(StudyAssignment.sample()).run();
        cost(result);
        var draft = result.draft();
        boolean pending = draft.body().contains("【待补】");
        System.out.println("MISSING review=" + draft.needsReview() + " warnings=" + draft.warnings().size()
                + " pending=" + pending);
        if (!draft.needsReview() || !pending) throw new AssertionError("Incomplete materials were not flagged");
    }

    private static void cost(StudyAssistant.Result<?> result) {
        System.out.println("BUDGET chargeMicroYuan=" + result.chargedMicroYuan()
                + " usedMicroYuan=" + result.usedMicroYuan());
    }
}
