package org.quietcampus.app;

import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.desktop.WorkspaceCourses.State;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

import static org.quietcampus.api.CourseConnector.*;
import static org.quietcampus.api.InputFailure.Reason.*;
import static org.quietcampus.app.CourseConnectorHost.*;

/** One catalog entry per platform. The profile is shared by all authorized sections. */
final class LiveCoursePort implements PullInput, QuizDiscovery, AutoCloseable {
    private final String id;
    private final CourseConnector factory;
    private final Path profile;
    private final Clock clock;
    private final java.util.function.BooleanSupplier reserveRead;
    private final ReentrantLock lock = new ReentrantLock(true);
    private volatile Map<Slot, Match> bindings = Map.of();
    private volatile boolean invalid;
    private volatile boolean missing;
    private volatile boolean closed;
    private Session session;

    LiveCoursePort(String id, CourseConnector factory, Path profile, Clock clock,
                   java.util.function.BooleanSupplier reserveRead) {
        this.id = id;
        this.factory = factory;
        this.profile = profile;
        this.clock = clock;
        this.reserveRead = reserveRead;
        missing = factory == null;
    }

    @Override public String id() { return id; }
    @Override public int apiMajor() { return API_MAJOR; }
    @Override public Origin origin() { return Origin.LIVE; }

    Map<Slot, Match> bindings() { return bindings; }

    Optional<String> account() { return bindings.values().stream().map(Match::accountLabel).findFirst(); }

    void reject() {
        invalid = true;
        bindings = Map.of();
    }

    void restore(Slot slot, Match match) {
        if (invalid) return;
        var next = new HashMap<>(bindings);
        next.put(slot, match);
        bindings = Map.copyOf(next);
    }

    State state(Slot slot) {
        if (invalid || closed) return State.INVALID_BINDING;
        if (missing) return State.NO_DRIVER;
        return bindings.containsKey(slot) ? State.ENABLED : State.AVAILABLE;
    }

    boolean supportsOwnerArrival() {
        return factory instanceof PublicMooc mooc && mooc.arrive() != null && state(Slot.PUBLIC) == State.AVAILABLE;
    }

    boolean supportsOwnerList() {
        return factory instanceof PublicMooc mooc && mooc.reader() != null && !missing && !invalid && !closed;
    }

    Import readWithOwner(Optional<Match> previous, Optional<String> cursor, DirectoryHint hint,
                         java.util.function.Predicate<String> confirm) throws InterruptedException, InputFailure {
        return serial(() -> {
            var slot = Slot.PUBLIC;
            if (!supportsOwnerList() || !previous.equals(Optional.ofNullable(bindings.get(slot)))) {
                throw new InputFailure(INVALID_DATA);
            }
            release();
            if (invalid) throw new InputFailure(UNAVAILABLE);
            var query = new Selection(profile, slot.section, previous.map(Match::course).orElse(slot.course),
                    previous.map(Match::group), account(), clock, ARRIVAL_LIMIT);
            var result = ((PublicMooc) factory).reader().read(query, slot.source, cursor, hint, confirm);
            slot.checked(query, result.match());
            if (previous.isPresent() && !previous.get().equals(result.match())) throw new InputFailure(INVALID_DATA);
            return result;
        });
    }

    Match match(Slot slot, DirectoryHint hint, java.util.function.Predicate<String> confirm)
            throws InterruptedException, InputFailure {
        return serial(() -> {
            requireNew(slot);
            if (confirm != null && (slot != Slot.PUBLIC || !supportsOwnerArrival())) throw new InputFailure(INVALID_DATA);
            release();
            if (invalid) throw new InputFailure(UNAVAILABLE);
            if (confirm != null) {
                var selection = new Selection(profile, slot.section, slot.course, slot.group, account(), clock, ARRIVAL_LIMIT);
                var assisted = ((PublicMooc) factory).arrive().apply(hint, confirm);
                return slot.checked(selection, assisted.match(selection));
            }
            var query = slot.selection(profile, account(), clock);
            var directory = slot == Slot.PUBLIC && factory instanceof PublicMooc mooc
                    ? mooc.create().apply(hint) : factory;
            return slot.checked(query, directory.match(query));
        });
    }

    private void requireNew(Slot slot) throws InputFailure {
        if (!slot.platform.equals(id) || state(slot) != State.AVAILABLE) throw new InputFailure(INVALID_DATA);
    }

    void bind(Slot slot, Match match, Runnable save) throws InputFailure {
        if (!lock.tryLock()) throw new InputFailure(UNAVAILABLE);
        try {
            requireNew(slot);
            slot.checked(slot.selection(profile, account(), clock), match);
            release();
            if (invalid) throw new InputFailure(UNAVAILABLE);
            save.run();
            restore(slot, match);
        } finally {
            lock.unlock();
        }
    }

    boolean canPreview(SourceKey source) {
        return !missing && !invalid && !closed && bindings.keySet().stream()
                .anyMatch(slot -> slot != Slot.LESSON && slot.source.equals(source));
    }

    boolean hasPublicExercise() {
        return factory instanceof PublicMooc platform && platform.exercise() != null && !closed && !invalid && !missing
                && bindings.containsKey(Slot.PUBLIC);
    }

    MoocDelegation.Decision exercise(org.quietcampus.storage.PrivateWorkspace db, RawItem item,
                                     MoocDelegation.Permit permit, java.util.function.BooleanSupplier active)
            throws InputFailure, InterruptedException {
        return serial(() -> {
            if (!hasPublicExercise() || !(MoocDelegation.eligible(item)
                    || permit != null && permit.spoc() != null && MoocDelegation.paired(item))) throw new InputFailure(INVALID_DATA);
            release();
            var bound = bindings.get(Slot.PUBLIC);
            if (invalid || !active.getAsBoolean()) throw new InputFailure(UNAVAILABLE);
            var context = new Context(profile, bound.accountLabel(), java.util.List.of(Slot.PUBLIC.binding(bound)),
                    clock, ARRIVAL_LIMIT);
            return ((PublicMooc) factory).exercise().run(db, context, item, permit,
                    () -> !closed && active.getAsBoolean());
        });
    }

    private Session current(SourceKey source) throws InputFailure {
        var allowed = bindings;
        if (allowed.keySet().stream().noneMatch(slot -> slot.source.equals(source))) {
            throw new InputFailure(INVALID_DATA);
        }
        if (session == null) {
            var entries = allowed.entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .map(e -> e.getKey().binding(e.getValue())).toList();
            var candidate = factory.open(new Context(profile, account().orElseThrow(), entries, clock, LIMIT));
            if (candidate == null) throw new InputFailure(UNAVAILABLE);
            session = candidate;
            if (!id.equals(candidate.id()) || candidate.apiMajor() != API_MAJOR
                    || candidate.origin() != Origin.LIVE || candidate instanceof ActionOutput) {
                throw new InputFailure(INVALID_DATA);
            }
        }
        return session;
    }

    @Override public Page pull(SourceKey source, Optional<String> cursor) throws InputFailure, InterruptedException {
        return serial(() -> {
            var page = current(source).pull(source, cursor);
            for (var item : page.items()) {
                if (!item.key().source().equals(source) || !permitted(item.kind())) throw new InputFailure(INVALID_DATA);
            }
            return page;
        });
    }

    private boolean permitted(RawItem.Kind kind) {
        return switch (kind) {
            case QUIZ, ASSIGNMENT -> true;
            case ANNOUNCEMENT, LESSON -> id.equals("yuketang");
            default -> false;
        };
    }

    @Override public Optional<Target> locate(RawItem selected) throws InputFailure, InterruptedException {
        return serial(() -> {
            var source = selected.key().source();
            if (!canPreview(source)) throw new InputFailure(INVALID_DATA);
            if (!(current(source) instanceof QuizDiscovery discovery)) return Optional.empty();
            return QuizDiscovery.checked(discovery, selected);
        });
    }

    @Override public Sheet read(Target target) throws InputFailure, InterruptedException {
        return serial(() -> {
            var source = target.item().source();
            if (!canPreview(source) || !(current(source) instanceof QuizDiscovery discovery)) {
                throw new InputFailure(INVALID_DATA);
            }
            if (closed || Thread.currentThread().isInterrupted()) throw new InterruptedException();
            if (!reserveRead.getAsBoolean()) throw new InputFailure(UNAVAILABLE);
            var sheet = discovery.read(target);
            if (!target.equals(sheet.target()) || sheet.questions().size() != 1
                    || sheet.questions().getFirst().kind() != Kind.SINGLE) throw new InputFailure(INVALID_DATA);
            return sheet;
        });
    }

    @FunctionalInterface private interface Work<T> {
        T run() throws InputFailure, InterruptedException;
    }

    private <T> T serial(Work<T> action) throws InputFailure, InterruptedException {
        if (!lock.tryLock(LIMIT.toMillis(), TimeUnit.MILLISECONDS)) throw new InputFailure(UNAVAILABLE);
        try {
            if (closed) throw new InterruptedException();
            if (invalid) throw new InputFailure(INVALID_DATA);
            if (missing) throw new InputFailure(UNAVAILABLE);
            checkProfile(profile);
            T result = action.run();
            if (closed || Thread.currentThread().isInterrupted()) throw new InterruptedException();
            return result;
        } catch (LinkageError failure) {
            missing = true;
            release();
            throw new InputFailure(UNAVAILABLE);
        } catch (RuntimeException failure) {
            release();
            throw new InputFailure(INVALID_DATA);
        } catch (InputFailure | InterruptedException failure) {
            release();
            throw failure;
        } finally {
            lock.unlock();
            if (closed) close();
        }
    }

    private void release() {
        var old = session;
        session = null;
        if (old != null) {
            try { old.close(); }
            catch (RuntimeException | LinkageError failure) { invalid = true; }
        }
    }

    @Override public void close() {
        closed = true;
        if (lock.tryLock()) {
            try { release(); } finally { lock.unlock(); }
        }
    }
}
