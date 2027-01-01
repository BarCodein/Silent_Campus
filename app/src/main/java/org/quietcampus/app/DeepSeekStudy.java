package org.quietcampus.app;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.quietcampus.core.AssignmentExchange;
import org.quietcampus.core.QuizExchange;
import org.quietcampus.core.QuizReview;
import org.quietcampus.core.StudyQuiz;
import org.quietcampus.desktop.StudyAssistant;
import org.quietcampus.desktop.WorkspaceStudy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Two draft formats, one consent boundary and one local budget. No automatic sends or retries. */
final class DeepSeekStudy implements StudyAssistant {
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final Pattern SENSITIVE = Pattern.compile(
            "(?:https?|ftp|file|data|mailto):|www\\.|[\\w.+-]+@[\\w.-]+\\.[a-z]{2,}|"
            + "(?<!\\d)1[3-9](?:[ -]?\\d){9}(?!\\d)|(?<!\\d)\\d{17}[0-9x](?!\\d)|"
            + "(?:bearer\\s+|sk-[\\w-]{8,}|-----begin .{0,20}private key)|"
            + "(?:api[_-]?key|token|cookie|password|密码|学号|身份证号|手机号|姓名)\\s*[:=：]|"
            + "(?:[a-z]:[\\\\/]|\\\\\\\\[^\\s\\\\]+\\\\)", Pattern.CASE_INSENSITIVE);
    private static final int MAX_BYTES = 32 * 1024;

    @FunctionalInterface interface Transport {
        Call prepare(Path directory, byte[] payload) throws IOException, InterruptedException;
    }

    @FunctionalInterface interface Call {
        byte[] send() throws IOException, InterruptedException, Failure;
    }

    private final Path directory;
    private final Transport transport;

    DeepSeekStudy() {
        this(localDirectory(), DeepSeekTransport::prepare);
    }

    static DeepSeekStudy forReasoning() {
        return new DeepSeekStudy(localDirectory(), (dir, body) -> DeepSeekTransport.prepare(dir, body, true));
    }

    private static Path localDirectory() {
        String root = System.getenv("LOCALAPPDATA");
        if (root == null || root.isBlank()) return null;
        Path base = Path.of(root);
        return base.isAbsolute() ? base.resolve("QuietCampus").resolve("Development") : null;
    }

    DeepSeekStudy(Path directory, Transport transport) {
        this.directory = directory;
        this.transport = transport;
    }

    @Override public Request<List<String>> quiz(List<StudyQuiz.Question> questions) throws Failure {
        try {
            var exchange = QuizExchange.practice(questions, UUID.randomUUID());
            return prepare(exchange.markdown(), QuizExchange.instruction(), 3072, exchange::practiceSuggestions);
        } catch (IllegalArgumentException invalid) {
            throw new Failure(Reason.LARGE);
        }
    }

    @Override public Request<List<String>> quiz(QuizReview reviewed, WorkspaceStudy.PracticeQuiz plugin)
            throws Failure {
        var exchange = new QuizExchange(reviewed, UUID.randomUUID());
        Request<String> model = prepare(exchange.markdown(), QuizExchange.instruction(), 3072, Function.identity());
        return new Request<>() {
            private final AtomicBoolean consumed = new AtomicBoolean();
            @Override public Preview preview() { return model.preview(); }
            @Override public Result<List<String>> run() throws Exception {
                if (!consumed.compareAndSet(false, true)) throw new Failure(Reason.REUSED);
                fresh();
                var result = model.run();
                var current = fresh();
                try {
                    // reply verifies both the displayed values and the exact bound IDs before display.
                    var reply = exchange.reply(result.draft(), current);
                    return new Result<>(reply.selections(), result.chargedMicroYuan(), result.usedMicroYuan());
                } catch (IllegalArgumentException invalid) {
                    throw new Failure(Reason.INVALID);
                }
            }

            private QuizReview fresh() throws Failure, InterruptedException {
                try {
                    var sheet = plugin.read().toCompletableFuture().get(10, TimeUnit.SECONDS);
                    if (!reviewed.matches(sheet)) throw new Failure(Reason.STALE);
                    return sheet;
                } catch (ExecutionException | TimeoutException | RuntimeException unavailable) {
                    throw new Failure(Reason.STALE);
                }
            }
        };
    }

    @Override public Request<AssignmentExchange.Result> assignment(String requirements) throws Failure {
        try {
            var exchange = new AssignmentExchange(requirements, UUID.randomUUID());
            return prepare(exchange.markdown(), AssignmentExchange.instruction(), 4096, exchange::decode);
        } catch (IllegalArgumentException invalid) {
            throw new Failure(Reason.LARGE);
        }
    }

    // Avoid starting a last attempt if the local model setup is missing or out of budget.
    boolean exerciseAvailable() {
        if (directory == null || !java.nio.file.Files.isRegularFile(directory.resolve("deepseek.dpapi"),
                java.nio.file.LinkOption.NOFOLLOW_LINKS)) return false;
        try {
            return StudyBudget.cost(MAX_BYTES + 1024, 3072) <= StudyBudget.LIMIT - StudyBudget.used(directory);
        } catch (IOException unavailable) {
            return false;
        }
    }

    String solveExercise(QuizExchange exchange, long limitMicroYuan, Runnable guard)
            throws Failure, InterruptedException {
        var request = prepare(exchange.markdown(), QuizExchange.instruction(), 3072, Function.identity());
        if (request.preview().maximumMicroYuan() > limitMicroYuan) throw new Failure(Reason.LIMIT);
        guard.run();
        try {
            return request.run().draft();
        } catch (Failure | InterruptedException stop) {
            throw stop;
        } catch (Exception unavailable) {
            throw new Failure(Reason.UNAVAILABLE);
        }
    }

    private <T> Request<T> prepare(String markdown, String instruction, int maxOutput,
                                   Function<String, T> decode) throws Failure {
        String scan = Normalizer.normalize(markdown.substring(markdown.indexOf('\n') + 1), Normalizer.Form.NFKC);
        if (SENSITIVE.matcher(scan).find()) throw new Failure(Reason.SENSITIVE);
        return preparePayload(markdown, instruction, markdown, 0, 0, maxOutput, decode);
    }

    // No platform answer key, account, URL or live session reaches this boundary.
    Request<Map<Integer, String>> review(List<org.quietcampus.mooc.MoocReview.Question> questions) throws Failure {
        var input = ReviewVision.encode(questions);
        if (SENSITIVE.matcher(Normalizer.normalize(input.text(), Normalizer.Form.NFKC)).find())
            throw new Failure(Reason.SENSITIVE);
        return preparePayload("历史卷 · 10 道单选 · " + input.images() + " 幅图", ReviewVision.INSTRUCTION,
                input.blocks(), input.images(), input.encodedBytes(), 3072, ReviewVision::decode);
    }

    private <T> Request<T> preparePayload(String markdown, String instruction, Object content, int images,
            int encodedBytes, int maxOutput, Function<String,T> decode) throws Failure {
        return preparePayload(markdown, instruction, content, images, encodedBytes, maxOutput, decode, false);
    }

    Request<Map<Integer, String>> graded(List<org.quietcampus.mooc.MoocReview.Question> questions,
            List<org.quietcampus.mooc.MoocReview.Part> screenshots) throws Failure {
        return graded(questions, screenshots, ignored -> {});
    }

    Request<Map<Integer, String>> graded(List<org.quietcampus.mooc.MoocReview.Question> questions,
            List<org.quietcampus.mooc.MoocReview.Part> screenshots, java.util.function.IntConsumer badQuestion)
            throws Failure {
        var input = ReviewVision.screenshots(questions, screenshots);
        if (SENSITIVE.matcher(Normalizer.normalize(input.text(), Normalizer.Form.NFKC)).find())
            throw new Failure(Reason.SENSITIVE);
        var fields = questions.stream().map(q -> new ReviewVision.Field(q.kind(), q.choices().size())).toList();
        return preparePayload("单元测验 · " + input.images() + " 张整题截图", ReviewVision.screenInstruction(input.images()),
                input.blocks(), input.images(), input.encodedBytes(), 16384,
                text -> ReviewVision.decode(text, fields, badQuestion), true);
    }

    private <T> Request<T> preparePayload(String markdown, String instruction, Object content, int images,
            int encodedBytes, int maxOutput, Function<String,T> decode, boolean thinking) throws Failure {
        var message = new java.util.LinkedHashMap<String,Object>();
        message.put("model", "deepseek-flash");
        message.put("stream", false);
        message.put("max_tokens", maxOutput);
        message.put("response_format", Map.of("type", "json_object"));
        message.put("thinking", Map.of("type", thinking ? "enabled" : "disabled"));
        if (thinking) message.put("reasoning_effort", "high");
        else message.put("temperature", 0.1);
        message.put("messages", List.of(Map.of("role", "system", "content", instruction),
                Map.of("role", "user", "content", content)));
        byte[] payload = JSON.toJson(message).getBytes(StandardCharsets.UTF_8);
        int framingAndText = payload.length - encodedBytes;
        if (framingAndText > MAX_BYTES || payload.length > 48 * 1024 * 1024) throw new Failure(Reason.LARGE);
        // Inline PNG transport bytes are not text tokens. Each image contributes at most 1024 tokens.
        int maxInput = Math.max(8192, framingAndText + 1024 + images * 1024);
        if (directory == null) throw new Failure(Reason.UNAVAILABLE);
        Preview snapshot;
        try {
            long used = StudyBudget.used(directory);
            long price = StudyBudget.cost(maxInput, maxOutput);
            if (price > StudyBudget.LIMIT - used) throw new Failure(Reason.LIMIT);
            snapshot = new Preview(markdown, price, used);
        } catch (IOException failure) {
            throw unavailable(failure);
        }
        return new Request<>() {
            private final AtomicBoolean consumed = new AtomicBoolean();
            @Override public Preview preview() { return snapshot; }
            @Override public Result<T> run() throws Failure, InterruptedException {
                if (!consumed.compareAndSet(false, true)) throw new Failure(Reason.REUSED);
                if (Thread.interrupted()) throw new InterruptedException();
                try {
                    // Build locally before reserving. A missing credential cannot consume the allowance.
                    Call call = transport.prepare(directory, payload);
                    try (var budget = StudyBudget.reserve(directory, maxInput, maxOutput)) {
                        return receive(call, budget, decode);
                    }
                } catch (StudyBudget.Exhausted exhausted) {
                    throw new Failure(Reason.LIMIT);
                } catch (IOException failure) {
                    throw unavailable(failure);
                } catch (RuntimeException invalid) {
                    throw new Failure(Reason.UNAVAILABLE);
                }
            }
        };
    }

    private static Failure unavailable(IOException failure) {
        return new Failure(failure instanceof StudyBudget.Busy ? Reason.BUSY : Reason.UNAVAILABLE);
    }

    private static <T> Result<T> receive(Call call, StudyBudget budget, Function<String,T> decode)
            throws InterruptedException, Failure {
        byte[] bytes;
        try {
            bytes = call.send();
        } catch (IOException | RuntimeException offline) {
            throw new Failure(Reason.CONNECTION);
        }
        try {
            var reply = DeepSeekReply.read(bytes);
            long used = budget.settle(reply.input(), reply.output());
            if (!reply.complete()) throw new Failure(Reason.INVALID);
            T draft = decode.apply(reply.content());
            return new Result<>(draft, StudyBudget.cost(reply.input(), reply.output()), used);
        } catch (AssignmentExchange.Rejected rejected) {
            throw new Failure(switch (rejected.issue()) {
                case INCOMPLETE -> Reason.INCOMPLETE;
                case UNSUPPORTED_CLAIM -> Reason.CLAIM;
                case UNSUPPORTED_DOCUMENT -> Reason.DOCUMENT;
            });
        } catch (IOException | RuntimeException unexpected) {
            // Never propagate parser paths, response text, HTTP diagnostics or the key.
            throw new Failure(Reason.INVALID);
        }
    }
}
