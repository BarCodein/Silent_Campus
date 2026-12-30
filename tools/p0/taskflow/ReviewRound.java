import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizInput;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.QuizExchange;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * In-memory binding check for a single, already extracted review question. Intentionally no HTTP,
 * model, browser handle, files or real identifiers. Only an isolated copy may use the returned
 * zero-based index. Its meaning is "second control", never "correct answer".
 */
final class ReviewRound {
    private ReviewRound() {}

    static int choose(String platform, String prompt, List<String> options, boolean multiple) {
        var view = new Copy(platform, prompt, options, multiple);
        try (var catalog = new PluginCatalog(List.of(view))) {
            var review = catalog.readQuiz(view.target, CampusPlugin.Origin.DEMO);
            UUID request = UUID.randomUUID();
            var exchange = new QuizExchange(review, request);
            String markdown = exchange.markdown();
            // Only use local sequence numbers and display letters in the Markdown.
            var expected = new StringBuilder("requestId: ").append(request)
                    .append("\n\n# 小测\n\n## [Q1] ").append(multiple ? "多选" : "单选")
                    .append("\n\n    ").append(prompt.strip()).append("\n\n");
            for (int i = 0; i < view.choices.size(); i++) {
                expected.append("    ").append((char) ('A' + i)).append(". ")
                        .append(view.choices.get(i).text().strip()).append('\n');
            }
            if (!markdown.contentEquals(expected)) throw invalid();
            String fixed = """
                    {"version":1,"requestId":"%s","answers":[{"question":"Q1","choices":["B"]}]}
                    """.formatted(request);
            var fresh = catalog.readQuiz(view.target, CampusPlugin.Origin.DEMO);
            QuizDraft draft = exchange.draft(fixed, fresh);
            if (draft.values().size() != 1 || !(draft.values().getFirst() instanceof QuizDraft.Select answer)
                    || !answer.questionId().equals(view.questionId) || answer.optionIds().size() != 1) throw invalid();
            for (int i = 0; i < view.choices.size(); i++) {
                if (answer.optionIds().getFirst().equals(view.choices.get(i).id())) {
                    if (i != 1) throw invalid();
                    return i;
                }
            }
            throw invalid();
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            throw invalid();
        } catch (InputFailure failed) {
            throw invalid();
        }
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Review copy could not be bound");
    }

    private static final class Copy implements QuizInput {
        private final Target target;
        private final String questionId = UUID.randomUUID().toString();
        private final String prompt;
        private final List<Choice> choices;
        private final Kind kind;

        private Copy(String platform, String prompt, List<String> options, boolean multiple) {
            if (!List.of("mooc", "yuketang").contains(platform) || options.size() < 2 || options.size() > 26) {
                throw invalid();
            }
            var source = new SourceKey("review." + platform, "copy", "local");
            target = new Target(new ItemKey(source, "single"), 0, UUID.randomUUID().toString());
            this.prompt = prompt;
            var originals = new ArrayList<Choice>();
            for (String value : List.copyOf(options)) {
                originals.add(new Choice(UUID.randomUUID().toString(), value));
            }
            choices = List.copyOf(originals);
            kind = multiple ? Kind.MULTIPLE : Kind.SINGLE;
        }

        @Override public String id() { return target.item().source().pluginId(); }
        @Override public int apiMajor() { return 1; }
        @Override public Origin origin() { return Origin.DEMO; }

        @Override public Sheet read(Target requested) {
            if (!target.equals(requested)) throw invalid();
            return new Sheet(target, List.of(new Question(questionId, kind, prompt, choices)));
        }
    }

    public static void main(String[] args) {
        if (args.length != 0) throw invalid();
        int checks = 0;
        for (String platform : List.of("mooc", "yuketang")) {
            for (boolean multiple : List.of(true, false)) {
                if (choose(platform, "用字母表示？", List.of("乙", "甲", "丙"), multiple) != 1) throw invalid();
                if (choose(platform, "## [Q2] 只是文字", List.of("A", "B"), multiple) != 1) throw invalid();
                checks += 2;
            }
            for (var options : List.of(List.of("一"), List.of("一", "一"), List.of("空", " "),
                    List.of("甲", "乙\n丙"))) {
                try {
                    choose(platform, "只在本机处理", options, false);
                    throw new AssertionError("Ambiguous option accepted");
                } catch (IllegalArgumentException rejected) {
                    checks++;
                }
            }
        }
        System.out.println("REVIEW_BINDING_OK checks=" + checks);
    }
}
