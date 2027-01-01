package org.quietcampus.app;

import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.domain.RawItem;
import org.quietcampus.desktop.StudyAssistant;
import org.quietcampus.mooc.SpocReceipt;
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

    enum Opening { STANDARD, VISIBLE, RECOVER, RECOVER_HOLD }

    /** Diagnostic hosts select an opening explicitly. Authorization and the journal are shared. */
    static CourseConnectorHost.ExerciseRunner runner(Opening opening, BiConsumer<String,Integer> diagnostics) {
        return (db, context, selected, permit, active) ->
                run(db, context, selected, permit, active, diagnostics, false, opening);
    }

    /** Read-only course pairing, shared by the workspace and the attended login check. */
    static SpocReceipt.Record verifyList(PrivateWorkspace db, CourseConnector.Context context, RawItem selected,
                                         String address, BooleanSupplier active, BooleanSupplier confirmHome,
                                         BiConsumer<String,Integer> diagnostics)
            throws InputFailure, InterruptedException {
        if (!active.getAsBoolean() || !db.inbox().items(selected.key().source()).contains(selected))
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        var record = MoocExercise.lookup(context, selected, address, confirmHome, diagnostics);
        if (!active.getAsBoolean() || !db.inbox().items(selected.key().source()).contains(selected)
                || !SpocPairing.remember(db, context, address))
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        return record;
    }

    static MoocDelegation.Decision run(PrivateWorkspace db, CourseConnector.Context context,
            RawItem selected, MoocDelegation.Permit permit, BooleanSupplier active,
            BiConsumer<String,Integer> diagnostics, boolean reconcile) throws InputFailure, InterruptedException {
        return run(db, context, selected, permit, active, diagnostics, reconcile, Opening.STANDARD);
    }

    private static MoocDelegation.Decision run(PrivateWorkspace db, CourseConnector.Context context,
            RawItem selected, MoocDelegation.Permit permit, BooleanSupplier active,
            BiConsumer<String,Integer> diagnostics, boolean reconcile, Opening opening)
            throws InputFailure, InterruptedException {
        Clock clock = context.clock();
        var solver = new DeepSeekStudy();
        var progress = new Progress();
        var events = diagnostics.andThen(progress);
        var queue = new MoocDelegation(db, clock, solver::solveExercise, events);
        if (permit != null && permit.lookup()) {
            if (!active.getAsBoolean() || !permit.item().equals(selected.key())
                    || permit.revision() != selected.revision() || !clock.instant().isBefore(permit.until()))
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            var record = verifyList(db, context, selected, permit.spoc(), active, null, events);
            return permit.ownerConfirm()
                    ? queue.ownerConfirm(selected, permit, record, active)
                    : queue.observeReceipt(selected, permit, record, active);
        }
        if (reconcile) return queue.reconcile(selected,
                () -> new LiveMoocExercise(MoocExercise.open(context, selected, diagnostics)));
        if (permit == null || !solver.exerciseAvailable()) {
            diagnostics.accept("MODEL_UNAVAILABLE", 1);
            return new MoocDelegation.Decision(MoocDelegation.Result.MANUAL, false);
        }
        if (permit.spoc() != null) {
            var checkpoint = queue.checkpoint(selected, permit, active);
            var decision = queue.run(selected, permit, active, () -> {
                var mode = opening == Opening.STANDARD && permit.generation() == 1 ? Opening.VISIBLE : opening;
                var browser = switch (mode) {
                    case STANDARD -> MoocExercise.openGraded(context, selected, events, permit.spoc(), checkpoint);
                    case VISIBLE -> MoocExercise.openSupervised(context, selected, events, permit.spoc(), checkpoint);
                    case RECOVER -> MoocExercise.openGradedRecovery(context, selected, events, permit.spoc(), checkpoint);
                    case RECOVER_HOLD -> MoocExercise.openGradedRecoveryDryRun(
                            context, selected, events, permit.spoc(), checkpoint);
                };
                // All opens have checked the live SPOC row before returning.
                try {
                    if (!active.getAsBoolean() || !SpocPairing.remember(db, context, permit.spoc()))
                        throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                    return new LiveMoocExercise(browser);
                } catch (RuntimeException | InputFailure failure) {
                    browser.close();
                    throw failure;
                }
            });
            return progress.explain(decision);
        }
        return queue.run(selected, permit, active, () -> new LiveMoocExercise(permit.ownerClick()
                ? MoocExercise.openThirdWeekWithOwner(context, selected, diagnostics)
                : permit.thirdWeekAttempt()
                ? MoocExercise.openThirdWeekAttempt(context, selected, diagnostics)
                : MoocExercise.open(context, selected, diagnostics)));
    }

    // Only fixed labels reach the UI. Never expose a platform message, account or question.
    static final class Progress implements BiConsumer<String,Integer> {
        private String step = "检查本次授权";
        @Override public void accept(String key, Integer count) {
            step = switch (key) {
                case "LAUNCH", "HOME" -> "恢复官网登录";
                case "DIRECTORY", "IDENTITY" -> "核对本人、课程和开课期";
                case "MATCH_COUNT" -> "加载测验与作业列表";
                case "LIST_VERIFIED", "WEEK_MATCHES" -> "核对测验标题、截止时间和进度";
                case "ITEM_MATCH", "EXPANDERS", "DETAIL_CLICK" -> "展开公开课详情并读取有效提交次数";
                case "DETAIL_VERIFIED" -> "检查剩余次数、计时和声明";
                case "SPOC_PREFLIGHT", "SPOC_LIST" -> "打开对应的 SPOC 测验列表";
                case "SPOC_OWNER" -> "核对 SPOC 本人和课期";
                case "SPOC_DETAIL" -> "读取 SPOC 截止时间和有效提交次数";
                case "SPOC_RECORD", "SPOC_RECHECK" -> "复核 SPOC 逐次记录";
                case "SPOC_COUNTS_MATCH" -> count == 1 ? "复核任务授权和防重记录" : "核对两端是否均未提交且次数一致";
                case "ELIGIBLE", "ENTRY_VERIFIED", "START_ISSUED" -> "核对作答入口";
                case "START_CLICK", "ATTEMPT_WAIT" -> "核对作答页";
                case "GRADED_START_CHECKBOXES", "GRADED_START_BOX_CLICK",
                        "GRADED_START_BUTTONS", "GRADED_START_CLICK" -> "处理说明页并开始测验";
                case "OWNER_START_READY" -> "等待本人查看说明并决定是否开始";
                case "OWNER_START_CLICK", "ATTEMPT_ARRIVAL", "ATTEMPT_STARTED" -> "核对题面和选项";
                case "TARGET_VERIFIED" -> "读取整题图片并核对模型输出";
                default -> step;
            };
        }
        MoocDelegation.Decision explain(MoocDelegation.Decision decision) {
            if (decision.result() != MoocDelegation.Result.MANUAL || !decision.receipt().isEmpty()) return decision;
            return new MoocDelegation.Decision(decision.result(), false, "停止时正在" + step + "。");
        }
    }

    @Override public String id() { return exercise.id(); }
    @Override public int apiMajor() { return exercise.apiMajor(); }
    @Override public Origin origin() { return exercise.origin(); }
    @Override public Set<String> supportedActions() { return exercise.supportedActions(); }
    @Override public Optional<MoocDelegation.Result> entryStop() {
        return switch (exercise.entryStop()) {
            case NONE -> Optional.empty();
            case START_PAGE -> Optional.of(MoocDelegation.Result.START_PAGE);
            case PLEDGE -> Optional.of(MoocDelegation.Result.PLEDGE);
            case GRADE -> Optional.of(MoocDelegation.Result.GRADE);
            case PLEDGE_AND_GRADE -> Optional.of(MoocDelegation.Result.PLEDGE_AND_GRADE);
        };
    }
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
    @Override public void solveAndStage(UUID operation, Runnable guard)
            throws InputFailure, InterruptedException, StudyAssistant.Failure {
        var questions = exercise.currentQuestions();
        var screenshots = exercise.questionScreenshots(questions);
        var request = DeepSeekStudy.forReasoning().graded(questions, screenshots);
        if (request.preview().maximumMicroYuan() > MoocDelegation.MAX_MICRO_YUAN)
            throw new StudyAssistant.Failure(StudyAssistant.Reason.LIMIT);
        guard.run();
        java.util.Map<Integer,String> predictions;
        try {
            predictions = request.run().draft();
        } catch (InterruptedException | StudyAssistant.Failure stop) {
            throw stop;
        } catch (Exception failure) {
            throw new StudyAssistant.Failure(StudyAssistant.Reason.UNAVAILABLE);
        }
        guard.run();
        var choices = java.util.stream.IntStream.range(0, 10)
                .map(i -> predictions.get(i).charAt(0) - 'A').boxed().toList();
        exercise.stageVisual(operation, choices, guard);
    }
    @Override public String receiptText() {
        return exercise.verifiedReceipt().map(SpocReceipt.Record::display).orElse("");
    }
    @Override public Outcome execute(Request request) throws InterruptedException { return exercise.execute(request); }
    @Override public Outcome receipt(Request request) throws InterruptedException { return exercise.receipt(request); }
    @Override public void close() { exercise.close(); }
}
