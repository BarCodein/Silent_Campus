package org.quietcampus.app;

import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.domain.RawItem;
import org.quietcampus.mooc.MoocExercise;
import org.quietcampus.storage.PrivateWorkspace;

import java.time.Clock;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

/** Only this explicitly constructed adapter may connect the personal queue to the web driver. */
final class LiveMoocExercise implements MoocDelegation.Session {
    private final MoocExercise exercise;

    private LiveMoocExercise(MoocExercise exercise) { this.exercise = exercise; }

    static MoocDelegation.Decision run(PrivateWorkspace db, CourseConnector.Context context,
            RawItem selected, MoocDelegation.Permit permit, BooleanSupplier active,
            BiConsumer<String,Integer> diagnostics, boolean reconcile) throws InputFailure, InterruptedException {
        Clock clock = context.clock();
        var solver = new DeepSeekStudy();
        var queue = new MoocDelegation(db, clock, solver::solveExercise, diagnostics);
        if (reconcile) return queue.reconcile(selected,
                () -> new LiveMoocExercise(MoocExercise.open(context, selected, diagnostics)));
        if (permit == null || !solver.exerciseAvailable()) {
            diagnostics.accept("MODEL_UNAVAILABLE", 1);
            return new MoocDelegation.Decision(MoocDelegation.Result.MANUAL, false);
        }
        return queue.run(selected, permit, active, () -> new LiveMoocExercise(permit.thirdWeekAttempt()
                ? MoocExercise.openThirdWeekAttempt(context, selected, diagnostics)
                : MoocExercise.open(context, selected, diagnostics)));
    }

    @Override public String id() { return exercise.id(); }
    @Override public int apiMajor() { return exercise.apiMajor(); }
    @Override public Origin origin() { return exercise.origin(); }
    @Override public Set<String> supportedActions() { return exercise.supportedActions(); }
    @Override public void begin(Runnable guard) throws InputFailure, InterruptedException {
        exercise.begin(guard);
    }
    @Override public Optional<Target> locate(RawItem selected) throws InputFailure, InterruptedException {
        return exercise.locate(selected);
    }
    @Override public Sheet read(Target target) throws InputFailure, InterruptedException {
        return exercise.read(target);
    }
    @Override public void stage(UUID operation, QuizDraft draft, Runnable guard)
            throws InputFailure, InterruptedException {
        exercise.stage(operation, draft, guard);
    }
    @Override public Outcome execute(Request request) throws InterruptedException { return exercise.execute(request); }
    @Override public Outcome receipt(Request request) throws InterruptedException { return exercise.receipt(request); }
    @Override public void close() { exercise.close(); }
}
