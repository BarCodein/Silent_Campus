import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.QuizExchange;
import org.quietcampus.core.QuizReview.Answer;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;

/** Only the built-in, script-free about:blank fixture. No submit action or network client. */
final class TaskFlowFillChecks {
    private static final String HTML = TaskFlowStructuredChecks.HTML;
    private static final UUID REQUEST = UUID.fromString("7e51226b-1134-435b-ab27-7f66b42b813d");
    private static final String REPLY = """
            {"version":1,"requestId":"%s","answers":[
              {"question":"Q1","choices":["B"]},{"question":"Q2","choices":["A","C"]},
              {"question":"Q3","choices":["B"]},{"question":"Q4","text":"5"},
              {"question":"Q5","text":"因为 2 加 3 等于 5。"}]}
            """.formatted(REQUEST);
    private static final List<Answer> OBJECTIVE = List.of(
            new Answer("q19", List.of("c2"), Optional.empty()),
            new Answer("q3", List.of("n9", "n6"), Optional.empty()),
            new Answer("q12", List.of("no"), Optional.empty()),
            new Answer("q5", List.of(), Optional.of("5")));

    private enum Result { DRAFT, PARTIAL, INVALID, STALE, STOPPED, REPLAY }
    private record Key(String question, String option) {}
    private final Map<Key, Locator> controls = new LinkedHashMap<>();
    private final Page page;
    private final String trusted;
    private final PluginCatalog catalog;
    private final QuizExchange exchange;
    private int checks;

    private TaskFlowFillChecks(Page page, PluginCatalog catalog) throws InputFailure, InterruptedException {
        this.page = page;
        this.catalog = catalog;
        page.setContent(HTML);
        trusted = page.content();
        var expected = TaskFlowStructuredChecks.EXPECTED;
        var preview = new TaskFlowStructuredChecks.Preview(page);
        check(expected.equals(preview.read(expected.target())), "independent sheet");
        exchange = new QuizExchange(catalog.readQuiz(expected.target(), CampusPlugin.Origin.DEMO), REQUEST);

        // Selectors are assembled exclusively from the fixed fixture's independent ID manifest.
        for (var q : expected.questions()) {
            Locator card = page.locator("body > main > fieldset[data-id='" + q.id() + "']");
            if (q.choices().isEmpty()) {
                controls.put(new Key(q.id(), ""), card.locator("input[type=text], textarea"));
            }
            for (var option : q.choices()) {
                controls.put(new Key(q.id(), option.id()), card.locator("label > input[value='" + option.id() + "']"));
            }
        }
        check(controls.values().stream().allMatch(control -> control.count() == 1 && control.isVisible()),
                "unique controls");
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label + " at check " + (checks + 1));
        checks++;
    }

    private String simulatedReply(String markdown) {
        var visible = markdown.lines().filter(line -> !line.isBlank()).map(String::strip).toList();
        check(visible.equals(List.of("requestId: " + REQUEST, "# 小测",
                "## [Q1] 单选", "哪个图形有四条边？", "A. 圆", "B. 方",
                "## [Q2] 多选", "哪些是偶数？", "A. 4", "B. 7", "C. 8",
                "## [Q3] 判断", "圆有四条边。", "A. 正确", "B. 错误",
                "## [Q4] 填空", "2 + 3 = ____", "## [Q5] 简答", "解释你的思路。")), "Markdown snapshot");
        return REPLY;
    }

    // Read every control, including skipped questions and choices which must remain unchecked.
    private List<Answer> readBack() {
        var observed = new ArrayList<Answer>();
        for (var q : TaskFlowStructuredChecks.EXPECTED.questions()) {
            var selected = new ArrayList<String>();
            Optional<String> text = Optional.empty();
            if (q.choices().isEmpty()) {
                text = Optional.of(controls.get(new Key(q.id(), "")).inputValue()).filter(s -> !s.isEmpty());
            }
            for (var choice : q.choices()) {
                var control = controls.get(new Key(q.id(), choice.id()));
                if (control.isChecked()) selected.add(control.inputValue());
            }
            observed.add(new Answer(q.id(), selected, text));
        }
        return observed;
    }

    private boolean matches(List<Answer> expected) {
        // Serialized markup ignores live checked/value properties, so both checks are essential.
        return !page.isClosed() && page.url().equals("about:blank") && trusted.equals(page.content())
                && expected.equals(readBack());
    }

    /** One request in one isolated test case. A reserved attempt can only be inspected. */
    private final class Attempt {
        private boolean reserved;
        private int writes;
        private String stage = "PREFLIGHT";

        Result apply(String json) throws InterruptedException {
            return apply(json, count -> {});
        }

        Result apply(String json, IntConsumer afterWrite) throws InterruptedException {
            if (reserved) return Result.REPLAY;
            try {
                var fresh = catalog.readQuiz(TaskFlowStructuredChecks.EXPECTED.target(), CampusPlugin.Origin.DEMO);
                stage = "REPLY";
                var payload = exchange.draft(json, fresh);
                return fill(payload, afterWrite);
            } catch (ConcurrentModificationException changed) {
                return Result.STALE;
            } catch (InputFailure | IllegalArgumentException invalid) {
                return reserved ? Result.STOPPED : Result.INVALID;
            } catch (PlaywrightException failure) {
                return Result.STOPPED;
            }
        }

        // This boundary receives no JSON, presentation letters, selectors or browser commands.
        private Result fill(QuizDraft payload, IntConsumer afterWrite) throws InterruptedException {
            stage = "BINDING";
            if (!payload.matches(TaskFlowStructuredChecks.EXPECTED) || !payload.requestId().equals(REQUEST)) {
                return Result.STALE;
            }
            var plan = payload.values().stream().map(value -> switch (value) {
                case QuizDraft.Select s -> new Answer(s.questionId(), s.optionIds(), Optional.empty());
                case QuizDraft.Write w -> new Answer(w.questionId(), List.of(), Optional.of(w.text()));
                case QuizDraft.Review r -> new Answer(r.questionId(), List.of(), Optional.empty());
            }).toList();
            stage = "FIXTURE_ANSWERS";
            if (plan.size() != 5 || !plan.subList(0, 4).equals(OBJECTIVE)) return Result.INVALID;
            var progress = new LinkedHashMap<String, Answer>();
            for (var answer : plan) {
                progress.put(answer.questionId(), new Answer(answer.questionId(), List.of(), Optional.empty()));
            }
            stage = "BLANK";
            if (!matches(List.copyOf(progress.values()))) return Result.INVALID;
            reserved = true;
            stage = "FILL";
            for (var answer : plan) {
                String question = answer.questionId();
                var selected = new ArrayList<String>();
                for (String id : answer.selectedIds()) {
                    selected.add(id);
                    var partial = new Answer(question, selected, Optional.empty());
                    if (!write(new Key(question, id), partial, progress, afterWrite)) return Result.STOPPED;
                }
                if (answer.text().isPresent()
                        && !write(new Key(question, ""), answer, progress, afterWrite)) return Result.STOPPED;
            }
            stage = "READBACK";
            if (!matches(plan)) return Result.STOPPED;
            return plan.stream().allMatch(Answer::filled) ? Result.DRAFT : Result.PARTIAL;
        }

        private boolean write(Key key, Answer updated, Map<String, Answer> progress, IntConsumer afterWrite)
                throws InterruptedException {
            if (Thread.interrupted()) throw new InterruptedException();
            var control = controls.get(key);
            if (control == null || !matches(List.copyOf(progress.values())) || !control.isEnabled()) return false;
            if (key.option().isEmpty()) {
                if (!control.isEditable()) return false;
                control.fill(updated.text().orElseThrow());
            } else {
                control.check();
            }
            progress.put(key.question(), updated);
            afterWrite.accept(++writes);
            return matches(List.copyOf(progress.values()));
        }
    }

    private void reject(String html, String json, Result expected) throws InterruptedException {
        page.setContent(html);
        var attempt = new Attempt();
        check(attempt.apply(json) == expected && attempt.writes == 0 && !attempt.reserved, "preflight");
    }

    private void rejectionChecks() throws InterruptedException {
        for (String stale : List.of(TaskFlowStructuredChecks.reorderedQuestions(),
                TaskFlowStructuredChecks.reorderedChoices(), HTML.replace("q19", "q11"),
                HTML.replace("n9", "n7"), HTML.replace("四条边", "三条边"), HTML.replace(">圆<", ">椭圆<"))) {
            reject(stale, REPLY, Result.STALE);
        }
        for (String unsafe : List.of(HTML.replace("student-a", "student-b"), HTML.replace("course-x", "course-y"),
                HTML.replace("quiz-p", "quiz-r"), HTML.replace(">7</code>", ">8</code>"),
                HTML.replace("preview-a", "preview-b"), HTML + "<script>void 0</script>",
                HTML.replace("data-id=q3", "hidden data-id=q3"), HTML.replace("value=n9", "hidden value=n9"),
                HTML.replace("type=radio", "type=radio onchange='void 0'"), HTML.replace("<textarea></textarea>", ""),
                HTML.replace("<input type=checkbox value=n6>", ""), HTML.replace("value=n6", "value=n9"),
                HTML.replace("type=text", "type=text readonly"), HTML.replace("<textarea>", "<textarea disabled>"),
                HTML.replace("账号", "开始答题 账号"), HTML.replace("账号", "自动提交 账号"))) {
            reject(unsafe, REPLY, Result.INVALID);
        }
        for (String bad : List.of(REPLY.replace(REQUEST.toString(), UUID.fromString(
                "00f9a109-3c14-4c35-930e-556a4e167b7b").toString()), REPLY.replace("Q5", "Q4"),
                REPLY.replace("\"5\"", "\"4\""), REPLY.replace("\"A\",\"C\"", "\"A\",\"B\""),
                REPLY.replace("\"version\"", "\"action\":\"submit\",\"version\""), "not json")) {
            reject(HTML, bad, Result.INVALID);
        }
        page.setContent(HTML);
        var note = controls.get(new Key("q1", ""));
        note.fill("已有草稿");
        var draft = new Attempt();
        check(draft.apply(REPLY) == Result.INVALID && draft.writes == 0
                && note.inputValue().equals("已有草稿"), "preserve text");
        page.setContent(HTML);
        var mark = controls.get(new Key("q19", "c8"));
        mark.check();
        var choice = new Attempt();
        check(choice.apply(REPLY) == Result.INVALID && choice.writes == 0 && mark.isChecked(), "preserve selection");
    }

    private void faultChecks() throws InterruptedException {
        page.setContent(HTML);
        var changed = new Attempt();
        check(changed.apply(REPLY, count -> {
            if (count == 1) page.setContent(HTML.replace("preview-a", "preview-b"));
        }) == Result.STOPPED && changed.writes == 1, "page changed during fill");
        page.setContent(HTML);
        check(changed.apply(REPLY) == Result.REPLAY && changed.writes == 1, "no restart on restored page");
        var mismatch = new Attempt();
        check(mismatch.apply(REPLY, count -> {
            if (count == 2) controls.get(new Key("q3", "n9")).uncheck();
        }) == Result.STOPPED && mismatch.writes == 2 && readBack().stream().filter(Answer::filled).count() == 1,
                "stop on readback mismatch");
        check(mismatch.apply(REPLY) == Result.REPLAY && mismatch.writes == 2, "no corrective retry");
    }

    private void suite() throws InterruptedException {
        var full = new Attempt();
        check(full.apply(simulatedReply(exchange.markdown())) == Result.DRAFT && full.writes == 6, "local draft");
        var read = readBack();
        check(read.subList(0, 4).equals(OBJECTIVE)
                && read.getLast().equals(new Answer("q1", List.of(), Optional.of("因为 2 加 3 等于 5。"))),
                "all five answers");
        page.setContent(HTML);
        check(full.apply(REPLY) == Result.REPLAY && full.writes == 6 && readBack().stream().noneMatch(Answer::filled),
                "replay after blank rerender");
        var partial = new Attempt();
        var skipped = REPLY.replace("\"text\":\"因为 2 加 3 等于 5。\"", "\"review\":true");
        check(partial.apply(skipped) == Result.PARTIAL && partial.writes == 5 && !readBack().getLast().filled(),
                "explicit review remains blank");
        page.setContent(HTML);
        var literal = REPLY.replace("因为 2 加 3 等于 5。", "<b>普通文本</b>");
        check(new Attempt().apply(literal) == Result.DRAFT && page.locator("b").count() == 0
                && readBack().getLast().text().orElseThrow().equals("<b>普通文本</b>"), "literal text only");
        rejectionChecks();
        faultChecks();
    }

    private static void run(Optional<String> supplied) throws Exception {
        var requests = new AtomicInteger();
        try (var pw = Playwright.create();
             var browser = pw.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome").setHeadless(true));
             var context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                     .setJavaScriptEnabled(false).setAcceptDownloads(false))) {
            context.setDefaultTimeout(3000);
            context.onRequest(request -> requests.incrementAndGet());
            context.route("**/*", route -> route.abort());
            var page = context.newPage();
            var input = new TaskFlowStructuredChecks.Preview(page);
            try (var catalog = new PluginCatalog(List.of(input))) {
                var test = new TaskFlowFillChecks(page, catalog);
                var hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(test.exchange.markdown().getBytes(StandardCharsets.UTF_8)));
                String tag = "TASKFLOW_FILL_OK";
                if (supplied.isEmpty()) {
                    test.suite();
                } else {
                    var attempt = test.new Attempt();
                    Result result = attempt.apply(supplied.get());
                    if (result != Result.DRAFT && result != Result.PARTIAL) {
                        System.err.printf("TASKFLOW_STOP stage=%s result=%s writes=%d%n", attempt.stage, result, attempt.writes);
                    }
                    test.check(result == Result.DRAFT || result == Result.PARTIAL, "invalid synthetic reply");
                    test.check(test.readBack().subList(0, 4).equals(OBJECTIVE), "objective answers");
                    tag = "TASKFLOW_FILL_REPLAY_OK result=" + result;
                }
                test.check(requests.get() == 0 && context.pages().size() == 1 && page.url().equals("about:blank")
                        && page.locator("form, button, input[type=submit]").count() == 0, "offline fixture");
                System.out.printf("%s checks=%d pageRequests=0 markdownSha256=%s%n", tag, test.checks, hash);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 0) throw new IllegalArgumentException("Fixtures only");
        run(Optional.empty());
    }

    /** Optional one-line pipe for this quiz only. Never include a reply or exception text in diagnostics. */
    static final class Replay {
        public static void main(String[] args) {
            try {
                byte[] bytes = System.in.readNBytes(300_003);
                if (args.length != 0 || bytes.length > 300_002) throw new IllegalArgumentException();
                var lines = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().lines().toList();
                if (lines.size() != 1) throw new IllegalArgumentException();
                run(Optional.of(lines.getFirst()));
            } catch (Exception | AssertionError rejected) {
                System.err.println("TASKFLOW_FILL_REPLAY_REJECTED");
                System.exit(1);
            }
        }
    }
}
