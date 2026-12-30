package org.quietcampus.app;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizRehearsal;
import org.quietcampus.core.QuizExchange;
import org.quietcampus.core.QuizReview;
import org.quietcampus.core.StudyQuiz;
import org.quietcampus.desktop.WorkspaceStudy;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

/** Per-selection capability. No link to a live output, credentials, or a model service. */
final class CoursePreview implements WorkspaceStudy.CourseQuiz {
    private final CourseSources.Provider provider;
    private final boolean exampleAvailable;
    private final Supplier<CompletionStage<QuizReview>> reader;
    private final Supplier<? extends CompletionStage<?>> recheck;

    CoursePreview(CourseSources.Provider provider, boolean exampleAvailable, Supplier<CompletionStage<QuizReview>> reader,
                  Supplier<? extends CompletionStage<?>> recheck) {
        this.provider = provider;
        this.exampleAvailable = exampleAvailable;
        this.reader = reader;
        this.recheck = recheck;
    }

    @Override public boolean canRehearse() { return provider.rehearsal().isPresent(); }
    @Override public boolean hasExample() { return exampleAvailable && provider.exampleReply().isPresent(); }
    @Override public CompletionStage<QuizReview> read() { return reader.get(); }

    @Override public CompletionStage<WorkspaceStudy.Readback> rehearse(String fingerprint,
            List<StudyQuiz.Question> questions, List<String> answers, boolean example) {
        var saved = List.copyOf(questions);
        var choices = List.copyOf(answers);
        if (!canRehearse() || example && !hasExample()) {
            return CompletableFuture.failedStage(new WorkspaceStudy.NoPreview());
        }
        return read().thenComposeAsync(first -> {
            first.reviewSaved(fingerprint, saved, choices);
            var requestId = UUID.randomUUID();
            var exchange = new QuizExchange(first, requestId);
            var reply = example ? provider.exampleReply().orElseThrow().apply(requestId) : null;
            return read().thenApplyAsync(fresh -> {
                fresh.reviewSaved(fingerprint, saved, choices);
                var draft = example ? exchange.draft(reply, fresh) : exchange.draftSaved(fingerprint, saved, choices);
                try {
                    var counts = QuizRehearsal.checked(provider.rehearsal().orElseThrow(), draft);
                    return new WorkspaceStudy.Readback(counts.filled(), counts.untouched(), example);
                } catch (InterruptedException cancelled) {
                    Thread.currentThread().interrupt();
                    throw new java.util.concurrent.CancellationException();
                } catch (InputFailure mismatch) {
                    throw new IllegalStateException("Local readback failed");
                }
            });
        }).thenCompose(counts -> recheck.get().thenApply(ignored -> counts));
    }
}
