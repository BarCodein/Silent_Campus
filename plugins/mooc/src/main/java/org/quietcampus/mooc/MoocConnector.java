package org.quietcampus.mooc;

import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static org.quietcampus.api.InputFailure.Reason.*;

public final class MoocConnector implements CourseConnector {
    private static final Set<Path> BUSY = ConcurrentHashMap.newKeySet();

    static void acquire(Path profile) throws InputFailure { available(BUSY.add(profile)); }
    static void release(Path profile) { BUSY.remove(profile); }
    private final Supplier<Pages> factory;
    private final Supplier<Pages> boundLists;
    private final BiConsumer<String, Integer> sink;
    private final AtomicBoolean arrivalUsed;

    enum Signal {
        PROFILE, LAUNCH, HOME, DIRECTORY, IDENTITY, CANDIDATE, DETAIL, RECORDS, CLOSE,
        BLOCK_DOCUMENT, BLOCK_METHOD, BLOCK_RESOURCE, BLOCK_SOCKET,
        BLOCK_SCRIPT, BLOCK_STYLE, BLOCK_DATA, BLOCK_OTHER, BLOCK_POST, LOAD_FAILED,
        REQUIRED_SCRIPT, OPTIONAL_SCRIPT, HOME_REDIRECT, NAVIGATION_FAILED,
        BOOTSTRAP_SCRIPT, STATIC_HOST_UNMATCHED, OTHER_SOURCE_SCRIPT,
        PAGE_ERROR, REDIRECT_BLOCKED, LOGIN_REDIRECT_BLOCKED, QUERY_REDIRECT_BLOCKED, NOT_MODIFIED,
        HOME_302, MEMBER_LOGIN_PATH, OTHER_AUTH_PATH, CHALLENGE_HINT, IDENTITY_MISSING, IDENTITY_AMBIGUOUS,
        LOGIN_VISIBLE, SHELL_VISIBLE, LIST_VISIBLE, EMPTY_VISIBLE,
        TERM_MISSING, MATCH_COUNT, ROW_COUNT, TIMEOUT;

        void emit(BiConsumer<String, Integer> sink, int value) {
            try {
                sink.accept(name(), value);
            } catch (RuntimeException ignored) {
                // Diagnostics cannot authorize or veto a read.
            }
        }
    }

    public static MoocConnector withDiagnostics(BiConsumer<String, Integer> sink) {
        return new MoocConnector(() -> new MoocBrowser(), java.util.Objects.requireNonNull(sink));
    }

    /** Opt in only for pulls of an enrolled public course. Directory search, SPOC and
     * question access keep their existing single-hop transport. */
    public static MoocConnector forWorkspace(BiConsumer<String, Integer> sink) {
        return forWorkspace(sink, null);
    }

    static MoocConnector forWorkspace(BiConsumer<String, Integer> sink, MoocBrowser.Replay replay) {
        return new MoocConnector(() -> new MoocBrowser(replay), java.util.Objects.requireNonNull(sink),
                () -> MoocBrowser.restore(replay));
    }

    /** Explicit, single-use directory lookup only. Confirmation runs on the read
     * worker, first HOME_READY and then DIRECTORY_READY. Never used for pulls. */
    public static MoocConnector withOwnerArrival(BiConsumer<String, Integer> sink, Predicate<String> confirm) {
        return new MoocConnector(java.util.Objects.requireNonNull(sink), java.util.Objects.requireNonNull(confirm));
    }

    private MoocConnector(BiConsumer<String, Integer> sink, Predicate<String> confirm) {
        this.arrivalUsed = new AtomicBoolean();
        this.boundLists = null;
        this.factory = () -> new MoocBrowser(null, (stage, ignored) -> confirm.test(stage));
        this.sink = sink;
    }

    public MoocConnector() {
        this(() -> new MoocBrowser());
    }

    MoocConnector(Supplier<Pages> factory) {
        this(factory, (key, count) -> {});
    }

    MoocConnector(Supplier<Pages> factory, BiConsumer<String, Integer> sink) {
        this(factory, sink, null);
    }

    private MoocConnector(Supplier<Pages> factory, BiConsumer<String, Integer> sink, Supplier<Pages> boundLists) {
        this.factory = factory;
        this.boundLists = boundLists;
        this.sink = sink;
        this.arrivalUsed = null;
    }

    @Override public String id() { return "mooc"; }

    // Retain a displayed end date only for comparing observations during this call.
    // It is not a binding field and must never substitute for the group.
    record Card(String name, String group, boolean ended, String link, Optional<LocalDate> displayedEnd) {
        Card(String name, String group, boolean ended, String link) {
            this(name, group, ended, link, Optional.empty());
        }
    }
    record Directory(String account, String section, List<Card> cards) {
        Directory { cards = List.copyOf(cards); }

        Card unique(Selection query, boolean exact) throws InputFailure {
            return unique(query, exact, (key, value) -> {});
        }

        Card unique(Selection query, boolean exact, BiConsumer<String, Integer> sink) throws InputFailure {
            require(!account.isBlank() && section.equals(query.section())
                    && query.expectedAccount().orElse(account).equals(account));
            Signal.CANDIDATE.emit(sink, 1);
            var matches = cards.stream().filter(card -> !card.ended() && (exact
                    ? card.name().equals(query.courseHint()) : card.name().contains(query.courseHint()))).toList();
            Signal.MATCH_COUNT.emit(sink, matches.size());
            if (section.equals("mooc")) require(matches.size() == 1);
            Card found = null;
            for (var card : matches) {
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
        default void cancellation(BooleanSupplier cancelled) {}
        default boolean timedOut(Throwable failure) { return false; }
        default void diagnostics(BiConsumer<String, Integer> sink) {}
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
        if (arrivalUsed != null) {
            require(selection.section().equals("mooc") && selection.courseHint().equals("近代物理"));
            available(arrivalUsed.compareAndSet(false, true));
        }
        return inWindow(selection, pages -> {
            var directory = pages.directory(selection);
            var card = directory.unique(selection, false, sink);
            return selection.checked(new Match(directory.account(), card.name(), card.group()));
        });
    }

    @Override public Session open(Context context) throws InputFailure {
        require(arrivalUsed == null);
        for (var binding : context.bindings()) {
            section(binding.section());
            require(binding.source().pluginId().equals(id()) && binding.access().contains(Access.TASKS)
                    && Set.of(Access.TASKS, Access.PREVIEW).containsAll(binding.access()));
        }
        return new Live(context);
    }

    // A directory-only lookup and an explicit owner list share one profile lock,
    // deadline, worker and cleanup policy. Neither opens a background session.
    <T> T inWindow(Selection selection, Action<T> action) throws InputFailure, InterruptedException {
        return new Call().run(selection.profile(), selection.timeout(), action);
    }

    interface Action<T> {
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
            return run(profile, limit, factory, action);
        }

        <T> T run(Path profile, Duration limit, Supplier<Pages> create, Action<T> action)
                throws InputFailure, InterruptedException {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            Signal.PROFILE.emit(sink, 1);
            var finished = new CountDownLatch(1);
            var cancelled = new AtomicBoolean();
            var job = new FutureTask<T>(() -> {
                acquire(profile);
                try {
                    var pages = create.get();
                    try (AutoCloseable cleanup = () -> {
                        pages.close();
                        Signal.CLOSE.emit(sink, 1);
                    }) {
                        pages.cancellation(cancelled::get);
                        pages.diagnostics(sink);
                        try {
                            return action.apply(pages);
                        } catch (RuntimeException failure) {
                            if (pages.timedOut(failure)) throw new TimeoutException();
                            throw failure;
                        }
                    }
                } finally {
                    release(profile);
                    finished.countDown();
                }
            }) {
                @Override public boolean cancel(boolean interrupt) {
                    // A driver call can consume the interrupt before dispatching a queued route.
                    cancelled.set(true);
                    return super.cancel(interrupt);
                }
            };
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
                if (e.getCause() instanceof TimeoutException) Signal.TIMEOUT.emit(sink, 1);
                if (e.getCause() instanceof InputFailure failure) throw failure;
                if (e.getCause() instanceof InterruptedException interrupted) throw interrupted;
                if (e.getCause() instanceof IllegalArgumentException) throw new InputFailure(INVALID_DATA);
                throw new InputFailure(UNAVAILABLE);
            } catch (TimeoutException e) {
                job.cancel(true);
                Signal.TIMEOUT.emit(sink, 1);
                finished.await(2, TimeUnit.SECONDS);
                throw new InputFailure(UNAVAILABLE);
            } catch (CancellationException e) {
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
            var card = pages.directory(query).unique(query, true, sink);
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            return pages.tasks(b, card);
        }

        @Override public Page pull(SourceKey key, Optional<String> cursor) throws InputFailure, InterruptedException {
            var b = binding(key);
            boolean enrolled = boundLists != null && b.section().equals("mooc")
                    && key.equals(new SourceKey("mooc", "courses", "mooc"))
                    && b.course().contains("近代物理")
                    && b.group().matches(".+ · 开课 [A-Za-z0-9_-]{20}")
                    && context.accountLabel().matches(".+ · [0-9a-f]{32}");
            return call.run(context.profile(), context.timeout(), enrolled ? boundLists : factory, pages ->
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
