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
        byte[] payload = JSON.toJson(Map.of(
                "model", "deepseek-flash", "stream", false, "temperature", 0.1, "max_tokens", maxOutput,
                "response_format", Map.of("type", "json_object"), "thinking", Map.of("type", "disabled"),
                "messages", List.of(Map.of("role", "system", "content", instruction),
                                    Map.of("role", "user", "content", markdown)))).getBytes(StandardCharsets.UTF_8);
        if (payload.length > MAX_BYTES) throw new Failure(Reason.LARGE);
        // Reserve at least one input token per serialized byte plus framing overhead.
        int maxInput = Math.max(8192, payload.length + 1024);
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
