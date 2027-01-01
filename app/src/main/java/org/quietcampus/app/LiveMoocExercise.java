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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Only this explicitly constructed adapter may connect the personal queue to the web driver. */
final class LiveMoocExercise implements MoocDelegation.Session {
    private final MoocExercise exercise;
    private final BiConsumer<String,Integer> events;
    private final Supplier<DeepSeekStudy> reasoning;

    private LiveMoocExercise(MoocExercise exercise, BiConsumer<String,Integer> events) {
        this(exercise, events, DeepSeekStudy::forReasoning);
    }

    LiveMoocExercise(MoocExercise exercise, BiConsumer<String,Integer> events, Supplier<DeepSeekStudy> reasoning) {
        this.exercise = exercise;
        this.events = events;
        this.reasoning = reasoning;
    }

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
                () -> new LiveMoocExercise(MoocExercise.open(context, selected, diagnostics), events));
        if (permit == null || !solver.exerciseAvailable()) {
            diagnostics.accept("MODEL_UNAVAILABLE", 1);
            return new MoocDelegation.Decision(MoocDelegation.Result.MANUAL, false);
        }
        if (permit.spoc() != null) {
            var checkpoint = queue.checkpoint(selected, permit, active);
            var decision = queue.run(selected, permit, active, () -> {
                var mode = opening == Opening.STANDARD && permit.generation() == 1 ? Opening.VISIBLE : opening;
                var browser = switch (mode) {
                    case STANDARD -> permit.resumeDraft()
                            ? MoocExercise.resumeRetake(context, selected, events, permit.spoc(), checkpoint)
                            : permit.isRetake()
                            ? MoocExercise.openRetake(context, selected, events, permit.spoc(), checkpoint)
                            : MoocExercise.openGraded(context, selected, events, permit.spoc(), checkpoint);
                    case VISIBLE -> MoocExercise.openSupervised(context, selected, events, permit.spoc(), checkpoint);
                    case RECOVER -> MoocExercise.openGradedRecovery(context, selected, events, permit.spoc(), checkpoint);
                    case RECOVER_HOLD -> MoocExercise.openGradedRecoveryDryRun(
                            context, selected, events, permit.spoc(), checkpoint);
                };
                // All opens have checked the live SPOC row before returning.
                try {
                    if (!active.getAsBoolean() || !SpocPairing.remember(db, context, permit.spoc()))
                        throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                    return new LiveMoocExercise(browser, events);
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
                : MoocExercise.open(context, selected, diagnostics), events));
    }

    // Only fixed labels reach the UI. Never expose a platform message, account or question.
    static final class Progress implements BiConsumer<String,Integer> {
        private String step = "检查本次授权";
        private int total;
        private int verified;
        private boolean dispatched;
        private String reason = "";
        @Override public void accept(String key, Integer count) {
            switch (key) {
                case "FILL_TOTAL" -> total = count;
                case "READ_BACK" -> verified = count;
                case "SUBMIT_ISSUED", "SUBMIT_CLICK" -> dispatched = true;
                case "PLATFORM_CONCURRENCY_LIMIT" -> reason = "平台提示并发限制。";
                case "MODEL_INVALID_SELECTION" -> reason = "第 " + count + " 题选项缺失或与题型不符。";
                case "DRAFT_CONFLICT" -> reason = "已有勾选与本次模型结果不同，未修改草稿。";
                case "WRITE_TIMEOUT" -> { if (reason.isEmpty()) reason = "网页操作超时。"; }
            }
            step = switch (key) {
                case "LAUNCH", "HOME" -> "恢复官网登录";
                case "DIRECTORY", "IDENTITY" -> "核对本人、课程和开课期";
                case "MATCH_COUNT" -> "加载测验与作业列表";
                case "LIST_VERIFIED", "WEEK_MATCHES" -> "核对测验标题、截止时间和进度";
                case "ITEM_MATCH", "EXPANDERS", "DETAIL_CLICK" -> "展开公开课详情并读取有效提交次数";
                case "DETAIL_VERIFIED" -> "检查剩余次数和计时";
                case "SPOC_PREFLIGHT", "SPOC_LIST" -> "打开对应的 SPOC 测验列表";
                case "SPOC_OWNER" -> "核对 SPOC 本人和课期";
                case "SPOC_DETAIL" -> "读取 SPOC 截止时间和有效提交次数";
                case "SPOC_RECORD", "SPOC_RECHECK" -> "复核 SPOC 逐次记录";
                case "SPOC_COUNTS_MATCH" -> count == 1 ? "复核任务授权和防重记录" : "核对两端有效提交次数是否一致";
                case "ELIGIBLE", "ENTRY_VERIFIED", "START_ISSUED" -> "核对作答入口";
                case "START_CLICK", "ATTEMPT_WAIT" -> "核对作答页";
                case "GRADED_START_CHECKBOXES", "GRADED_START_BOX_CLICK",
                        "GRADED_START_BUTTONS", "GRADED_START_CLICK" -> "处理说明页并开始测验";
                case "OWNER_START_READY" -> "等待本人查看说明并决定是否开始";
                case "OWNER_START_CLICK", "ATTEMPT_ARRIVAL", "ATTEMPT_STARTED" -> "核对题面和选项";
                case "TARGET_VERIFIED" -> "读取题干和选项";
                case "LIVE_SETTLE_TIMEOUT" -> "等待题面加载完成，等待超时";
                case "LIVE_PAGED" -> "核对分页题面";
                case "LIVE_MISSING_FIELDS" -> "核对题干与选项，有字段缺失";
                case "LIVE_BLOCKER" -> switch (count) {
                    case 1 -> "检查题面加载状态";
                    case 2 -> "匹配题目与选项控件";
                    case 3 -> "检查题干或选项文字格式";
                    case 4 -> "核对题图归属";
                    case 5 -> "查找题目引用的图片";
                    case 7 -> "核对题数，页面标注与已加载题数不一致";
                    case 8 -> "识别题型或分页控件";
                    case 9 -> "核对题面中的文本输入框";
                    default -> "解析题面结构";
                };
                case "LIVE_FAILED_ROW" -> step + "（第 " + (count + 1) + " 题）";
                case "LIVE_FAILED_FIELD" -> step + (count == 0 ? "题干" : "选项 " + (char) ('A' + count - 1));
                case "LIVE_MATCHED" -> "复核 " + count + " 道题与原页面的一致性";
                case "SCREENSHOTS_BEGIN" -> "生成 " + count + " 张整题图片";
                case "MODEL_PREPARE" -> "检查整题图片和模型输入";
                case "MODEL_REQUEST" -> "准备模型请求并等待响应";
                case "MODEL_STOP_LIMIT" -> "核对模型额度，额度不足";
                case "MODEL_STOP_LARGE" -> "检查模型输入，超出大小限制";
                case "MODEL_STOP_UNAVAILABLE" -> "检查模型配置和本地账本";
                case "MODEL_STOP_CONNECTION" -> "等待模型响应，连接未确认";
                case "MODEL_STOP_REJECTED" -> "等待模型响应，服务拒绝请求";
                case "MODEL_STOP_SENSITIVE" -> "检查模型输入，检测到疑似敏感内容";
                case "MODEL_SOLVED" -> "回填前复核题面和 " + count + " 道题的答案映射";
                case "MODEL_STOP_INVALID", "MODEL_STOP_INCOMPLETE" -> "核对模型输入或输出，内容不完整或无法解析";
                case "FILL_VERIFY" -> "回填第 " + count + " 题前核对作答页";
                case "FILL_COMPARE" -> "核对第 " + count + " 题的选项和已有勾选";
                case "FILL_CLICK" -> "点击第 " + count + " 题的选项";
                case "FILL_CHECK" -> "读回第 " + count + " 题的勾选状态";
                case "READ_BACK" -> count == total ? "复核整卷勾选" : "等待下一题回填";
                case "PRESUBMIT_AUTO_SAVE_SELECTIONS_BEGIN" -> "检查自动保存后的选项";
                case "GRADED_QUESTIONS_MATCH" -> "复核整卷题面";
                case "SUBMIT_MATCHES", "SUBMIT_ENABLED", "SUBMIT_SAFE" -> "检查交卷按钮";
                case "WRITE_STOP_PHASE_SPOC_FRESH" -> "重新核对 SPOC 逐次成绩";
                case "WRITE_STOP_PHASE_REREAD_QUESTIONS" -> "重新读取整卷题面";
                case "WRITE_STOP_PHASE_CHECKPOINT" -> "写入交卷前检查点";
                case "WRITE_STOP_PHASE_GUARD" -> "复核交卷授权";
                case "WRITE_STOP_PHASE_FINAL_SELECTIONS", "WRITE_STOP_PHASE_FINAL_MATCH_BEFORE_DISPATCH" -> "核对交卷前最后一次读回";
                case "SUBMIT_ISSUED", "SUBMIT_CLICK" -> "检查平台受理情况";
                default -> step;
            };
        }
        MoocDelegation.Decision explain(MoocDelegation.Decision decision) {
            if (dispatched || !decision.receipt().isEmpty()) return decision;
            boolean filling = total > 0 && decision.result() == MoocDelegation.Result.CHECK_PLATFORM;
            if (!filling && decision.result() != MoocDelegation.Result.MANUAL) return decision;
            String count = filling ? "已读回 " + verified + "/" + total + " 题。" : "";
            return new MoocDelegation.Decision(decision.result(), false, count + "停止时正在" + step + "。" + reason);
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
        solveAndStage(exercise, reasoning.get(), operation, guard, events);
    }

    static void solveAndStage(MoocExercise exercise, DeepSeekStudy model, UUID operation, Runnable guard,
                              BiConsumer<String,Integer> events)
            throws InputFailure, InterruptedException, StudyAssistant.Failure {
        var questions = exercise.currentQuestions();
        events.accept("SCREENSHOTS_BEGIN", questions.size());
        var screenshots = exercise.questionScreenshots(questions);
        events.accept("MODEL_PREPARE", screenshots.size());
        var request = model.graded(questions, screenshots, index -> events.accept("MODEL_INVALID_SELECTION", index));
        if (request.preview().maximumMicroYuan() > MoocDelegation.MAX_MICRO_YUAN)
            throw new StudyAssistant.Failure(StudyAssistant.Reason.LIMIT);
        guard.run();
        Map<Integer,String> predictions;
        try {
            events.accept("MODEL_REQUEST", 1);
            predictions = request.run().draft();
            events.accept("MODEL_SOLVED", predictions.size());
        } catch (InterruptedException | StudyAssistant.Failure stop) {
            throw stop;
        } catch (Exception failure) {
            throw new StudyAssistant.Failure(StudyAssistant.Reason.UNAVAILABLE);
        }
        guard.run();
        exercise.stageSelections(operation, selections(predictions), guard);
    }

    static List<Set<Integer>> selections(Map<Integer,String> predictions) {
        return IntStream.range(0, predictions.size())
                .mapToObj(i -> predictions.get(i).chars().map(c -> c - 'A').boxed()
                        .collect(Collectors.toUnmodifiableSet()))
                .toList();
    }
    @Override public String receiptText() {
        return exercise.verifiedReceipt().map(SpocReceipt.Record::display).orElse("");
    }
    @Override public Outcome execute(Request request) throws InterruptedException { return exercise.execute(request); }
    @Override public Outcome receipt(Request request) throws InterruptedException { return exercise.receipt(request); }
    @Override public void close() { exercise.close(); }
}
