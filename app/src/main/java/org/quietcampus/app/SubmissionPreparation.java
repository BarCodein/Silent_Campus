package org.quietcampus.app;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizInput;
import org.quietcampus.core.AssignmentExchange;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.QuizExchange;
import org.quietcampus.core.material.MaterialAnswers;
import org.quietcampus.core.material.MaterialMarkdown;
import org.quietcampus.core.material.QuestionMaterial;
import org.quietcampus.domain.RawItem;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/** For an explicitly enrolled demo. The solver sees neither platform keys nor writable controls. */
final class SubmissionPreparation implements BackgroundTasks.Prepare {
    interface Port {
        QuizInput.Target target(RawItem item);
        String requirements(RawItem item);
        BackgroundTasks.Preparation quiz(UUID operation, QuizDraft draft, Runnable guard);
        BackgroundTasks.Preparation assignment(UUID operation, RawItem item, String original,
                                              AssignmentExchange.Result draft, Runnable guard);
    }

    interface Solver {
        String answer(String instruction, String markdown) throws InterruptedException;
    }

    private final PluginCatalog catalog;
    private final Port port;
    private final Solver solver;
    private final Function<String, MaterialMarkdown.Result> render;

    SubmissionPreparation(PluginCatalog catalog, Port port, Solver solver,
                          Function<String, MaterialMarkdown.Result> render) {
        this.catalog = catalog;
        this.port = port;
        this.solver = solver;
        this.render = render;
    }

    @Override public BackgroundTasks.Preparation stage(RawItem item, UUID operation, Runnable guard)
            throws InputFailure, InterruptedException {
        guard.run();
        UUID request = UUID.randomUUID();
        if (item.kind() == RawItem.Kind.ASSIGNMENT) {
            String original = port.requirements(item);
            var content = render.apply(original);
            if (content.requiresReview()) return null;
            var exchange = new AssignmentExchange(content.markdown(), request);
            guard.run();
            var result = exchange.decode(solver.answer(AssignmentExchange.instruction(), exchange.markdown()));
            guard.run();
            if (result.needsReview() || !original.equals(port.requirements(item))) return null;
            return port.assignment(operation, item, original, result, guard);
        }
        var target = port.target(item);
        if (!item.key().equals(target.item()) || target.revision() != item.revision()) return null;
        var original = catalog.readQuiz(target, CampusPlugin.Origin.DEMO);
        var materials = original.questions().stream().map(q -> new QuestionMaterial(q.prompt(), q.options(),
                render.apply(q.prompt()), q.options().stream().map(render).toList())).toList();
        if (materials.stream().anyMatch(QuestionMaterial::requiresReview)) return null;
        guard.run();
        var response = solver.answer(QuizExchange.instruction(), markdown(request, original.questions(), materials));
        guard.run();
        if (!target.equals(port.target(item))) return null;
        var fresh = catalog.readQuiz(target, CampusPlugin.Origin.DEMO);
        var draft = MaterialAnswers.draft(original, request, response, fresh, materials);
        if (draft.values().stream().anyMatch(QuizDraft.Review.class::isInstance)) return null;
        return port.quiz(operation, draft, guard);
    }

    // Keep structural labels outside indented untrusted fragments, even for multi-line material.
    private static String markdown(UUID request, List<org.quietcampus.core.StudyQuiz.Question> questions,
                                   List<QuestionMaterial> materials) {
        var result = new StringBuilder("requestId: ").append(request).append("\n\n# 小测\n");
        for (int i = 0; i < materials.size(); i++) {
            var q = materials.get(i);
            result.append("\n## [Q").append(i + 1).append("] ").append(questions.get(i).kind())
                    .append("\n\n    ").append(indent(q.stem())).append('\n');
            for (int j = 0; j < q.optionMaterials().size(); j++) {
                result.append("    ").append((char) ('A' + j)).append(". ")
                        .append(indent(q.optionMaterials().get(j))).append('\n');
            }
        }
        return result.toString();
    }

    private static String indent(MaterialMarkdown.Result result) {
        return result.markdown().replace("\r\n", "\n").replace('\r', '\n').replace("\n", "\n    ");
    }
}
