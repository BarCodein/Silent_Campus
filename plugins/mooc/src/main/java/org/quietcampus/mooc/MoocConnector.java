package org.quietcampus.mooc;

import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.quietcampus.api.InputFailure.Reason.*;

public final class MoocConnector implements CourseConnector {
    private static final Set<Path> BUSY = ConcurrentHashMap.newKeySet();
    private final Supplier<Pages> factory;

    public MoocConnector() {
        this(() -> new MoocBrowser());
    }

    MoocConnector(Supplier<Pages> factory) {
        this.factory = factory;
    }

    @Override public String id() { return "mooc"; }

    record Card(String name, String group, boolean ended, String link) {}
    record Directory(String account, String section, List<Card> cards) {
        Card unique(Selection query, boolean exact) throws InputFailure {
            require(section.equals(query.section()) && query.expectedAccount().orElse(account).equals(account));
            Card found = null;
            for (var card : cards) {
                if (card.ended() || !(exact ? card.name().equals(query.courseHint())
                        : card.name().contains(query.courseHint()))) continue;
                require(!card.group().isBlank());
                if (!query.groupHint().orElse(card.group()).equals(card.group())) continue;
                require(found == null);
                found = card;
            }
            require(found != null);
            return found;
        }
    }

    interface Pages extends AutoCloseable {
        Directory directory(Selection selection) throws InputFailure, InterruptedException;
        MoocSnapshot tasks(Binding binding, Card card) throws InputFailure, InterruptedException;
        QuestionData question(int position, String batch) throws InputFailure, InterruptedException;
        @Override void close();
    }

    record QuestionData(String id, String prompt, List<QuizDiscovery.Choice> choices, QuizDiscovery.Kind kind) {}

    static void require(boolean valid) throws InputFailure {
        if (!valid) throw new InputFailure(INVALID_DATA);
    }

    static void available(boolean ready) throws InputFailure {
        if (!ready) throw new InputFailure(UNAVAILABLE);
    }

    private static void section(String value) throws InputFailure {
        require(value.equals("mooc") || value.equals("spoc"));
    }

    @Override public Match match(Selection selection) throws InputFailure, InterruptedException {
        section(selection.section());
        return new Call().run(selection.profile(), selection.timeout(), pages -> {
            var directory = pages.directory(selection);
            var card = directory.unique(selection, false);
            return selection.checked(new Match(directory.account(), card.name(), card.group()));
        });
    }

    @Override public Session open(Context context) throws InputFailure {
        for (var binding : context.bindings()) {
            section(binding.section());
            require(binding.source().pluginId().equals(id()) && binding.access().contains(Access.TASKS)
                    && Set.of(Access.TASKS, Access.PREVIEW).containsAll(binding.access()));
        }
        return new Live(context);
    }

    private interface Action<T> {
        T apply(Pages pages) throws InputFailure, InterruptedException;
    }

    // The worker owns Playwright through cleanup, including after cancellation.
    private final class Call {
        private Future<?> active;
        private boolean closed;

        synchronized void close() {
            closed = true;
            if (active != null) active.cancel(true);
        }

        <T> T run(Path profile, Duration limit, Action<T> action) throws InputFailure, InterruptedException {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            var job = new FutureTask<T>(() -> {
                available(BUSY.add(profile));
                try (var pages = factory.get()) {
                    return action.apply(pages);
                } finally {
                    BUSY.remove(profile);
                }
            });
            synchronized (this) {
                available(!closed && active == null);
                active = job;
                Thread.ofPlatform().daemon().name("mooc-read").start(job);
            }
            try {
                T result = job.get(limit.toNanos(), TimeUnit.NANOSECONDS);
                synchronized (this) {
                    available(!closed);
                    return result;
                }
            } catch (ExecutionException e) {
                if (e.getCause() instanceof InputFailure failure) throw failure;
                if (e.getCause() instanceof InterruptedException interrupted) throw interrupted;
                if (e.getCause() instanceof IllegalArgumentException) throw new InputFailure(INVALID_DATA);
                throw new InputFailure(UNAVAILABLE);
            } catch (CancellationException | TimeoutException e) {
                throw new InputFailure(UNAVAILABLE);
            } finally {
                job.cancel(true);
                synchronized (this) { active = null; }
            }
        }
    }

    private final class Live implements Session, QuizDiscovery {
        private final Context context;
        private final Call call = new Call();

        Live(Context context) { this.context = context; }
        @Override public String id() { return MoocConnector.this.id(); }
        @Override public int apiMajor() { return API_MAJOR; }
        @Override public Origin origin() { return Origin.LIVE; }
        @Override public void close() { call.close(); }

        private Binding binding(SourceKey key) throws InputFailure {
            return context.bindings().stream().filter(b -> b.source().equals(key)).findFirst()
                    .orElseThrow(() -> new InputFailure(INVALID_DATA));
        }

        private MoocSnapshot refresh(Pages pages, Binding b) throws InputFailure, InterruptedException {
            var query = new Selection(context.profile(), b.section(), b.course(), Optional.of(b.group()),
                    Optional.of(context.accountLabel()), context.clock(), context.timeout());
            var card = pages.directory(query).unique(query, true);
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            return pages.tasks(b, card);
        }

        @Override public Page pull(SourceKey key, Optional<String> cursor) throws InputFailure, InterruptedException {
            var b = binding(key);
            return call.run(context.profile(), context.timeout(), pages ->
                    refresh(pages, b).page(context, b, cursor));
        }

        @Override public Optional<Target> locate(RawItem item) throws InputFailure, InterruptedException {
            var b = binding(item.key().source());
            return call.run(context.profile(), context.timeout(), pages -> {
                if (!b.access().contains(Access.PREVIEW)) return Optional.empty();
                return refresh(pages, b).preview(context, b, item.key(), item.revision(), item)
                        .map(MoocSnapshot.Preview::target);
            });
        }

        @Override public Sheet read(Target target) throws InputFailure, InterruptedException {
            var b = binding(target.item().source());
            require(b.access().contains(Access.PREVIEW));
            return call.run(context.profile(), context.timeout(), pages -> {
                var preview = refresh(pages, b).preview(context, b, target.item(), target.revision(), null)
                        .orElseThrow(() -> new InputFailure(INVALID_DATA));
                require(preview.target().equals(target));
                var q = pages.question(preview.position(), preview.batch());
                return new Sheet(target, List.of(new Question(q.id(), q.kind(), q.prompt(), q.choices())));
            });
        }
    }
}
