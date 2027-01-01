package org.quietcampus.mooc;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.JSHandle;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.AriaRole;
import org.quietcampus.api.*;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.text.Normalizer;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;

import static org.quietcampus.api.CourseConnector.*;
import static org.quietcampus.mooc.MoocConnector.*;

/** A single bound exercise. Use and close on the same worker. Opening only inspects list details. */
public final class MoocExercise implements QuizDiscovery, ActionOutput, AutoCloseable {
    private static final SourceKey SOURCE = new SourceKey("mooc", "courses", "mooc");
    private static final Pattern COUNT = Pattern.compile("有效提交次数[：:]?(\\d{1,5})/(\\d{1,5})(?!\\d)");
    private static final Pattern SECOND = Pattern.compile("第\\s*[二2２]\\s*周[\\s:：·、._-]*单元\\s*(?:测验|测试)");
    private static final Pattern THIRD = Pattern.compile("第\\s*[三3３]\\s*周[\\s:：·、._-]*单元\\s*(?:测验|测试)");
    private static final Pattern FOURTH = Pattern.compile("第\\s*[四4４]\\s*周[\\s:：·、._-]*单元\\s*(?:测验|测试)");
    private static final long VISUAL_FILL_GAP_MS = 2500L;
    private final Context context;
    private final Binding binding;
    private final RawItem selected;
    private enum Mode { GRADED, SECOND_ATTEMPT, THIRD_STATUS, FOURTH_STATUS, THIRD_ATTEMPT, FOURTH_ATTEMPT, OWNER_CLICK }
    private final Mode mode;
    private final String spoc;
    private final BiConsumer<Instant,Integer> checkpoint;
    private SpocReceipt.Record verifiedReceipt;
    private List<MoocReview.Question> stagedQuestions;

    public Optional<SpocReceipt.Record> verifiedReceipt() { return Optional.ofNullable(verifiedReceipt); }

    /** Read-only recovery never enters an exercise or instantiates a writer. */
    public static SpocReceipt.Record lookup(Context context, RawItem selected, String address)
            throws InputFailure, InterruptedException {
        return lookup(context, selected, address, null);
    }

    /** Optional manual login handoff before any directory or grade observation. */
    public static SpocReceipt.Record lookup(Context context, RawItem selected, String address,
            java.util.function.BooleanSupplier confirmHome) throws InputFailure, InterruptedException {
        return lookup(context, selected, address, confirmHome, (key, value) -> {});
    }

    /** The same read-only lookup, with anonymous progress events from the bound browser. */
    public static SpocReceipt.Record lookup(Context context, RawItem selected, String address,
            java.util.function.BooleanSupplier confirmHome, BiConsumer<String,Integer> log)
            throws InputFailure, InterruptedException {
        require(log != null && context.bindings().size() == 1 && SpocReceipt.validAddress(address));
        var b = context.bindings().getFirst();
        require(b.source().equals(SOURCE) && b.section().equals("mooc") && b.course().contains("近代物理")
                && b.access().contains(Access.TASKS) && selected.key().source().equals(SOURCE)
                && selected.kind() == RawItem.Kind.QUIZ && selected.dueAt().isPresent());
        SpocReceipt.heading(selected.title());
        acquire(context.profile());
        try (var browser = confirmHome == null ? MoocBrowser.restore(null) : MoocBrowser.assistedRestore(confirmHome)) {
            browser.diagnostics(log);
            browser.exerciseList(context, b);
            return browser.spocRecord(b, selected, address);
        } finally {
            release(context.profile());
        }
    }

    public static MoocExercise openGraded(Context context, RawItem selected, BiConsumer<String,Integer> log,
            String address, BiConsumer<Instant,Integer> checkpoint) throws InputFailure, InterruptedException {
        return openGraded(context, selected, log, address, checkpoint, null);
    }

    static MoocExercise openGraded(Context context, RawItem selected, BiConsumer<String,Integer> log,
            String address, BiConsumer<Instant,Integer> checkpoint, MoocBrowser.Replay replay)
            throws InputFailure, InterruptedException {
        return open(context, selected, log, replay, new Opening(Mode.GRADED, false, false, false), address, checkpoint);
    }

    /** Same fresh attempt as openGraded, with a visible window. */
    public static MoocExercise openSupervised(Context context, RawItem selected, BiConsumer<String,Integer> log,
            String address, BiConsumer<Instant,Integer> checkpoint) throws InputFailure, InterruptedException {
        return open(context, selected, log, null, new Opening(Mode.GRADED, true, false, false), address, checkpoint);
    }

    /**
     * Attended diagnostic only: resumes the same non-submitted attempt after manual verification.
     * Normal background processing never calls this path and never permits an existing selection.
     */
    public static MoocExercise openGradedRecovery(Context context, RawItem selected,
            BiConsumer<String,Integer> log, String address, BiConsumer<Instant,Integer> checkpoint)
            throws InputFailure, InterruptedException {
        return open(context, selected, log, null, new Opening(Mode.GRADED, true, true, false), address, checkpoint);
    }

    /**
     * Attended diagnostic only: performs every pre-submit read and check, then stops before
     * the dispatch checkpoint and click. Never used by the normal automatic queue.
     */
    public static MoocExercise openGradedRecoveryDryRun(Context context, RawItem selected,
            BiConsumer<String,Integer> log, String address, BiConsumer<Instant,Integer> checkpoint)
            throws InputFailure, InterruptedException {
        return openGradedRecoveryDryRun(context, selected, log, address, checkpoint, null);
    }

    static MoocExercise openGradedRecoveryDryRun(Context context, RawItem selected,
            BiConsumer<String,Integer> log, String address, BiConsumer<Instant,Integer> checkpoint,
            MoocBrowser.Replay replay) throws InputFailure, InterruptedException {
        return open(context, selected, log, replay, new Opening(Mode.GRADED, true, true, true), address, checkpoint);
    }

    public static MoocExercise openRetake(Context context, RawItem selected, BiConsumer<String,Integer> log,
            String address, BiConsumer<Instant,Integer> checkpoint) throws InputFailure, InterruptedException {
        return open(context, selected, log, null, new Opening(Mode.GRADED, false, false, false, true), address, checkpoint);
    }

    public static MoocExercise resumeRetake(Context context, RawItem selected, BiConsumer<String,Integer> log,
            String address, BiConsumer<Instant,Integer> checkpoint) throws InputFailure, InterruptedException {
        return open(context, selected, log, null, new Opening(Mode.GRADED, false, true, false, true), address, checkpoint);
    }

    private record Opening(Mode mode, boolean visible, boolean resumeActive, boolean holdBeforeSubmit, boolean retake) {
        Opening(Mode mode, boolean visible, boolean resume, boolean hold) { this(mode, visible, resume, hold, false); }
        Opening(Mode mode, boolean visible) { this(mode, visible, false, false); }
    }

    private final BiConsumer<String, Integer> sink;
    private final MoocBrowser browser;
    private Page list;
    private Locator row;
    private Details initial;
    private String verifiedRow;
    private boolean started;
    private final boolean resumeActive;
    private final boolean holdBeforeSubmit;
    private final boolean retake;
    private SpocReceipt.Record baseline;
    private boolean dialog;
    private Page attempt;
    private Target target;
    private MoocExercisePaper paper;
    private UUID operation;
    private Runnable guard;
    private List<Set<Integer>> answers;
    private Request issued;
    private Instant submitted;
    private boolean receiptChecked;
    private Outcome outcome = Outcome.UNKNOWN;
    private boolean closed;
    private volatile boolean acceptSubmitDialog;

    private MoocExercise(Context context, RawItem selected, BiConsumer<String, Integer> sink,
                         MoocBrowser.Replay replay, Opening opening, String spoc, BiConsumer<Instant,Integer> checkpoint) {
        this.context = context;
        this.binding = context.bindings().getFirst();
        this.selected = selected;
        this.mode = opening.mode();
        this.resumeActive = opening.resumeActive();
        this.holdBeforeSubmit = opening.holdBeforeSubmit();
        this.retake = opening.retake();
        this.spoc = spoc;
        this.checkpoint = checkpoint;
        this.sink = sink;
        this.browser = MoocBrowser.restore(replay, opening.visible());
    }

    public static MoocExercise open(Context context, RawItem selected, BiConsumer<String, Integer> diagnostics)
            throws InputFailure, InterruptedException {
        return open(context, selected, diagnostics, null);
    }

    static MoocExercise open(Context context, RawItem selected, BiConsumer<String, Integer> diagnostics,
                             MoocBrowser.Replay replay) throws InputFailure, InterruptedException {
        return open(context, selected, diagnostics, replay, false);
    }

    /** A separately authorized command. Opening never starts an attempt. */
    public static MoocExercise openThirdWeekAttempt(Context context, RawItem selected,
                                                     BiConsumer<String, Integer> diagnostics)
            throws InputFailure, InterruptedException {
        return open(context, selected, diagnostics, null, true);
    }

    /** Visible counterpart of the explicit single-use third-week attempt for attended diagnosis. */
    public static MoocExercise openThirdWeekAttemptVisible(Context context, RawItem selected,
                                                            BiConsumer<String, Integer> diagnostics)
            throws InputFailure, InterruptedException {
        return open(context, selected, diagnostics, null, new Opening(Mode.THIRD_ATTEMPT, true), null, null);
    }

    /** Explicit single-use fourth-week attempt for the user-authorized verification run. */
    public static MoocExercise openFourthWeekAttempt(Context context, RawItem selected,
                                                      BiConsumer<String, Integer> diagnostics)
            throws InputFailure, InterruptedException {
        return open(context, selected, diagnostics, null, new Opening(Mode.FOURTH_ATTEMPT, false), null, null);
    }

    /** Visible counterpart for attended diagnosis. */
    public static MoocExercise openFourthWeekAttemptVisible(Context context, RawItem selected,
                                                             BiConsumer<String, Integer> diagnostics)
            throws InputFailure, InterruptedException {
        return open(context, selected, diagnostics, null, new Opening(Mode.FOURTH_ATTEMPT, true), null, null);
    }

    static MoocExercise open(Context context, RawItem selected, BiConsumer<String, Integer> diagnostics,
                             MoocBrowser.Replay replay, boolean thirdAttempt) throws InputFailure, InterruptedException {
        require(selected != null);
        Mode mode = thirdAttempt ? Mode.THIRD_ATTEMPT : fourthWeek(selected.title()) ? Mode.FOURTH_STATUS
                : thirdWeek(selected.title()) ? Mode.THIRD_STATUS : Mode.SECOND_ATTEMPT;
        return open(context, selected, diagnostics, replay, new Opening(mode, false), null, null);
    }

    /** Observe the owner's own entry. No automatic start or click fallback. */
    public static MoocExercise openThirdWeekWithOwner(Context context, RawItem selected,
            BiConsumer<String, Integer> diagnostics) throws InputFailure, InterruptedException {
        return open(context, selected, diagnostics, null, new Opening(Mode.OWNER_CLICK, true), null, null);
    }

    /** Interactive diagnostic only. The owner operates both buttons. Never return a writable session. */
    public static void observeThirdWeekEntry(Context context, RawItem selected,
            BiConsumer<String, Integer> diagnostics, Runnable guard) throws InputFailure, InterruptedException {
        observeThirdWeekEntry(context, selected, diagnostics, guard, null);
    }

    static void observeThirdWeekEntry(Context context, RawItem selected, BiConsumer<String, Integer> diagnostics,
            Runnable guard, MoocBrowser.Replay replay) throws InputFailure, InterruptedException {
        require(guard != null);
        guard.run();
        try (var session = open(context, selected, diagnostics, replay, new Opening(Mode.OWNER_CLICK, true), null, null)) {
            session.begin(guard, true);
        }
    }

    private static MoocExercise open(Context context, RawItem selected, BiConsumer<String, Integer> diagnostics,
            MoocBrowser.Replay replay, Opening opening, String spoc, BiConsumer<Instant,Integer> checkpoint)
            throws InputFailure, InterruptedException {
        require(context != null && selected != null && diagnostics != null && context.bindings().size() == 1);
        var b = context.bindings().getFirst();
        require(b.source().equals(SOURCE) && b.section().equals("mooc") && b.course().contains("近代物理")
                && b.group().matches(".+ · 开课 [A-Za-z0-9_-]{20}")
                && context.accountLabel().matches(".+ · [0-9a-f]{32}")
                && b.access().contains(Access.TASKS)
                && Set.of(Access.TASKS, Access.PREVIEW).containsAll(b.access()));
        require(selected.key().source().equals(SOURCE) && selected.kind() == RawItem.Kind.QUIZ
                && selected.revision() > 0 && selected.dueAt().isPresent());
        var mode = opening.mode();
        switch (mode) {
            case GRADED -> {
                require(SpocReceipt.validAddress(spoc) && checkpoint != null);
                SpocReceipt.heading(selected.title());
                require(b.access().contains(Access.PREVIEW) && selected.progress() != RawItem.Progress.DONE
                        && context.clock().instant().isBefore(selected.dueAt().orElseThrow()));
            }
            case THIRD_ATTEMPT, OWNER_CLICK -> require(thirdWeek(selected.title()) && b.access().contains(Access.PREVIEW));
            case FOURTH_ATTEMPT -> require(fourthWeek(selected.title()) && b.access().contains(Access.PREVIEW));
            case SECOND_ATTEMPT -> require(secondWeek(selected.title()));
            case THIRD_STATUS, FOURTH_STATUS -> { /* Selected by the read-only legacy title check above. */ }
        }
        var session = new MoocExercise(context, selected, diagnostics, replay, opening, spoc, checkpoint);
        session.check();
        acquire(context.profile());
        boolean ready = false;
        try {
            session.browser.diagnostics(diagnostics);
            session.inspect();
            if (mode == Mode.GRADED) session.requireFresh();
            ready = true;
            return session;
        } catch (RuntimeException failure) {
            session.check();
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        } finally {
            if (!ready) session.close();
        }
    }

    static boolean secondWeek(String title) {
        return Normalizer.normalize(title, Normalizer.Form.NFKC)
                .replaceAll("[\\p{Z}\\s:·、._-]+", "").matches("第[二2]周单元(?:测试|测验)");
    }

    static boolean thirdWeek(String title) {
        return title.matches("(?U)" + THIRD.pattern());
    }

    static boolean fourthWeek(String title) {
        return title.matches("(?U)" + FOURTH.pattern());
    }

    private void check() throws InterruptedException, InputFailure {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        available(!closed);
    }

    private void log(String name, int value) {
        try { sink.accept(name, value); } catch (RuntimeException ignored) {}
    }

    private void requireFresh() throws InputFailure, InterruptedException {
        boolean initialFresh = (retake ? initial.used == 1 && initial.total == 2
                : initial.used == 0 && initial.total > 0) && !initial.timer
                && context.clock().instant().isBefore(selected.dueAt().orElseThrow());
        log("SPOC_PREFLIGHT_INITIAL", initialFresh ? 1 : 0);
        require(initialFresh);
        log("SPOC_PREFLIGHT", 1);
        var record = browser.spocRecord(binding, selected, spoc);
        boolean countsMatch = record.used() == initial.used && record.total() == initial.total
                && (baseline == null || baseline.equals(record));
        log("SPOC_COUNTS_MATCH", countsMatch ? 1 : 0);
        require(countsMatch);
        baseline = record;
    }

    private void inspect() throws InterruptedException, InputFailure {
        list = browser.exerciseList(context, binding);
        log("LIST_VERIFIED", 1);
        list.context().onDialog(prompt -> {
            if (acceptSubmitDialog && prompt.page() == attempt && prompt.type().equals("confirm")
                    && submitPrompt(prompt.message()) && (mode != Mode.GRADED
                    || context.clock().instant().isBefore(selected.dueAt().orElseThrow()))) {
                acceptSubmitDialog = false;
                try {
                    guard.run();
                } catch (RuntimeException cancelled) {
                    dialog = true;
                    prompt.dismiss();
                    return;
                }
                log("SUBMIT_DIALOG_ACCEPTED", 1);
                acceptWasHandled = true;
                prompt.accept();
            } else {
                dialog = true;
                log("USER_CONFIRMATION", 1);
                prompt.dismiss();
            }
        });
        initial = inspectRow(false);
    }

    private Details inspectRow(boolean receipt) throws InterruptedException, InputFailure {
        check();
        boolean statusOnly = mode == Mode.THIRD_STATUS;
        require(!statusOnly || !receipt);
        row = mode == Mode.GRADED ? MoocBrowser.blocks(list, false).filter(new Locator.FilterOptions()
                .setHas(list.getByText(SpocReceipt.heading(selected.title()))))
                : MoocBrowser.blocks(list, false).filter(new Locator.FilterOptions().setHasText(
                mode == Mode.SECOND_ATTEMPT ? SECOND
                        : mode == Mode.FOURTH_STATUS || mode == Mode.FOURTH_ATTEMPT ? FOURTH : THIRD));
        log("WEEK_MATCHES", row.count());
        require(row.count() == 1);
        try (var a = MoocAssessmentRows.single(list, row); var b = MoocAssessmentRows.single(list, row)) {
            a.verify(1);
            require(a.compare(b).all());
            var snapshot = new MoocSnapshot(binding.group(), b.toRows(1), false);
            var items = snapshot.page(context, binding, Optional.empty()).items();
            require(items.size() == 1);
            var item = items.getFirst();
            require(item.key().equals(selected.key()) && item.kind() == selected.kind()
                    && item.title().equals(selected.title()) && item.dueAt().equals(selected.dueAt())
                    && (receipt || item.body().equals(selected.body()) && item.progress() == selected.progress()));
        }
        log("ITEM_MATCH", 1);
        browser.verifyExercise(binding);
        var expand = button("展开详情");
        log("EXPANDERS", expand.count());
        require(expand.count() == 1 && expand.isVisible() && expand.isEnabled());
        require(Boolean.TRUE.equals(expand.evaluate("e => !e.closest('a[href],form')")));
        var heading = row.getByRole(AriaRole.BUTTON).filter(new Locator.FilterOptions().setHasText("截止时间"));
        var control = expand;
        if (heading.count() == 1 && heading.innerText().strip().lines().findFirst().orElse("").strip()
                .equals(selected.title()) && !heading.innerText().matches("(?s).*(?:作答|交卷|进入|开始|重做).*")
                && Boolean.TRUE.equals(heading.evaluate("e => !e.closest('a[href],form')"))) control = heading;
        check();
        require(row.innerText().strip().lines().findFirst().orElse("").strip().equals(selected.title()));
        control.click(new Locator.ClickOptions().setTimeout(5000));
        log("DETAIL_CLICK", 1);
        list.waitForCondition(() -> dialog || !expand.isVisible() && row.count() == 1 && !row.innerText().contains("正在读取")
                        && (row.innerText().contains("有效提交次数") || row.innerText().contains("前往作答")
                        || row.innerText().contains("测验已关闭") || statusOnly && button("收起详情").isVisible()),
                new Page.WaitForConditionOptions().setTimeout(9000));
        if (mode == Mode.GRADED && !receipt && !dialog) {
            // The action link may render before the attempt count. Wait for the complete field.
            list.waitForCondition(() -> dialog || row.count() != 1
                            || COUNT.matcher(row.innerText().replaceAll("[\\s\\p{Z}]+", "")).find(),
                    new Page.WaitForConditionOptions().setTimeout(6000));
        }
        require(!dialog);
        browser.verifyExercise(binding);
        require(row.count() == 1 && row.innerText().strip().lines().findFirst().orElse("").strip().equals(selected.title()));
        String visible = row.innerText();
        var detail = Details.parse(visible);
        log("LIST_CONTINUE_HINT", visible.matches("(?s).*(?:继续作答|恢复作答|继续答题|继续测试|继续测验).*") ? 1 : 0);
        log("LIST_ANSWERED_HINT", visible.matches("(?s).*(?:已作答|已有答案|已保存).*") ? 1 : 0);
        if (!receipt && !statusOnly) verifiedRow = MoocSnapshot.hash(visible);
        log("PAST_DUE", context.clock().instant().isAfter(selected.dueAt().orElseThrow()) ? 1 : 0);
        log("ATTEMPTS_KNOWN", detail.used >= 0 ? 1 : 0);
        if (detail.used >= 0) {
            log("USED", detail.used);
            log("TOTAL", detail.total);
            log("REMAINING", detail.total - detail.used);
        }
        if (mode != Mode.SECOND_ATTEMPT) {
            var scoring = scoring(visible);
            log("SCORE_KNOWN", scoring == Scoring.UNKNOWN ? 0 : 1);
            if (scoring != Scoring.UNKNOWN) log("NO_SCORE_HINT", scoring == Scoring.UNGRADED ? 1 : 0);
        } else log("NO_SCORE_HINT", detail.noScore ? 1 : 0);
        if (statusOnly) {
            log("DETAIL_VERIFIED", 1);
            return detail;
        }
        log("TIMER_HINT", detail.timer ? 1 : 0);
        log("AUTOSAVE_HINT", detail.autoSave ? 1 : 0);
        log("COMMITMENT_HINT", detail.commitment ? 1 : 0);
        log("HISTORY_LINKS", row.locator("a:visible,button:visible,[role=button]:visible,[role=link]:visible")
                .filter(new Locator.FilterOptions().setHasText(Pattern.compile("^\\s*(?:查看|回顾|回看)"))).count());
        log("ANSWER_BUTTONS", button("前往作答").count());
        log("ANSWER_ENTRIES", entry().count());
        log("DETAIL_VERIFIED", 1);
        return detail;
    }

    private Locator button(String name) {
        return row.getByRole(AriaRole.BUTTON, new Locator.GetByRoleOptions().setName(name).setExact(true));
    }

    /** No platform identifiers, prior selections, model answers or solution metadata. */
    public record ReviewQuestion(int index, String prompt, List<String> choices) {
        public ReviewQuestion {
            choices = List.copyOf(choices);
            if (index < 0 || index >= 10 || prompt.isBlank() || choices.size() != 4)
                throw new IllegalArgumentException("Invalid review question");
        }
        @Override public String toString() { return "ReviewQuestion[private]"; }
    }

    /** One explicit read of the historical, disabled form. Does not expose a live page to callers. */
    public static List<ReviewQuestion> reviewThirdWeek(Context context, RawItem selected,
            BiConsumer<String,Integer> diagnostics) throws InputFailure, InterruptedException {
        return reviewThirdWeek(context, selected, diagnostics, false, (review, document, log) -> {
            var first = MoocExercisePaper.history(review, log);
            require(first.equals(MoocExercisePaper.history(review, (k,v) -> {})));
            return first;
        });
    }

    static MoocReview.Batch illustratedReview(Context context, RawItem selected, BiConsumer<String,Integer> diagnostics)
            throws InputFailure, InterruptedException {
        return reviewThirdWeek(context, selected, diagnostics, true,
                (review, document, log) -> MoocReviewDocument.read(document, log));
    }

    @FunctionalInterface
    interface HistoryReader<T> {
        T read(Page review, JSHandle document, BiConsumer<String,Integer> log) throws InputFailure, InterruptedException;
    }

    static <T> T reviewThirdWeek(Context context, RawItem selected, BiConsumer<String,Integer> diagnostics,
                                  HistoryReader<T> reader) throws InputFailure, InterruptedException {
        return reviewThirdWeek(context, selected, diagnostics, true, reader);
    }

    private static <T> T reviewThirdWeek(Context context, RawItem selected, BiConsumer<String,Integer> diagnostics,
                                         boolean illustrated, HistoryReader<T> reader) throws InputFailure, InterruptedException {
        require(context != null && selected != null && thirdWeek(selected.title()) && context.bindings().size() == 1
                && context.bindings().getFirst().access().contains(Access.PREVIEW));
        try (var session = open(context, selected, diagnostics, null,
                new Opening(Mode.THIRD_STATUS, true), null, null)) {
            try {
                Page review = session.openReview();
                JSHandle document = review.evaluateHandle("document");
                try {
                    if (illustrated) {
                        MoocReviewDocument.awaitStable(review, document, session::log);
                        session.check();
                        require(!session.dialog);
                        session.browser.verifyReview(review, session.binding, (k,v) -> {});
                    }
                    review.context().setOffline(true);
                    review.context().route("**/*", com.microsoft.playwright.Route::abort);
                    session.log("REVIEW_OFFLINE", 1);
                    T result = reader.read(review, document, session::log);
                    session.check();
                    require(!session.dialog);
                    session.browser.verifyReview(review, session.binding, (k,v) -> {});
                    session.log("REVIEW_STABLE", 1);
                    return result;
                } finally {
                    document.dispose();
                }
            } catch (InputFailure failure) {
                session.log("REVIEW_INSPECTION", 1);
                throw failure;
            } catch (RuntimeException failure) {
                session.check();
                session.log("REVIEW_DRIVER_STOP", 1);
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
        }
    }

    private Page openReview() throws InterruptedException, InputFailure {
        check();
        require(mode == Mode.THIRD_STATUS && !started && !dialog && initial.used > 0
                && context.clock().instant().isAfter(selected.dueAt().orElseThrow()));
        var link = row.locator("a:visible,button:visible,[role=button]:visible,[role=link]:visible")
                .filter(new Locator.FilterOptions().setHasText(Pattern.compile("^\\s*查看")));
        log("REVIEW_LINKS", link.count());
        require(link.count() == 1 && link.isEnabled());
        String label = link.innerText().replaceAll("[\\s\\p{Z}]+", "");
        require(label.length() <= 20 && !label.matches(".*(?:重新|再次|计次|保存|收费|进入|开始|支付|修改|删除|继续|参加|重做|提交|作答中|计时).*"));
        require(Boolean.TRUE.equals(link.evaluate("""
                e => !e.closest('form') && !e.hasAttribute('download') &&
                    (!e.hasAttribute('href') || ['javascript:;', 'javascript:void(0)', 'javascript:void(0);'].includes(e.getAttribute('href'))
                      || (e.origin===location.origin && !/spoc|logout|submit|cancel|delete|payment|purchase/i.test(e.href)))
                """)));
        var before = Set.copyOf(list.context().pages());
        var url = list.url();
        browser.verifyExercise(binding);
        require(!dialog && row.innerText().strip().lines().findFirst().orElse("").strip().equals(selected.title())
                && label.equals(link.innerText().replaceAll("[\\s\\p{Z}]+", "")));
        log("REVIEW_OPEN", 1);
        link.click(new Locator.ClickOptions().setTimeout(6500));
        list.context().waitForCondition(() -> dialog || !list.url().equals(url)
                        || list.context().pages().stream().anyMatch(p -> !before.contains(p)),
                new com.microsoft.playwright.BrowserContext.WaitForConditionOptions().setTimeout(12000));
        var opened = list.context().pages().stream().filter(p -> !before.contains(p)).toList();
        require(!dialog && opened.size() <= 1);
        Page review = opened.isEmpty() ? list : opened.getFirst();
        require(review == list || review.opener() == null || review.opener() == list);
        log("REVIEW_PAGE", 1);
        review.bringToFront();
        try {
            review.waitForCondition(() -> dialog || browser.attemptDestination(review, binding)
                    && review.locator("li input[type=radio]:disabled").count() == 40
                    && review.locator("[aria-busy=true]:visible,.loading:visible").count() == 0
                    && Boolean.TRUE.equals(review.evaluate("() => window.webUser != null && document.readyState==='complete'")),
                    new Page.WaitForConditionOptions().setTimeout(25000));
        } catch (com.microsoft.playwright.TimeoutError timeout) {
            log("REVIEW_TIMEOUT", 1);
        }
        require(!dialog);
        browser.verifyReview(review, binding, this::log);
        boolean titled = Boolean.TRUE.equals(review.evaluate("""
                () => [...document.querySelectorAll('h1,h2,h3,h4,h5,header,div,span,strong,p,b,a')]
                    .some(el => el.childElementCount < 8 && el.getClientRects().length
                        && el.checkVisibility({checkVisibilityCSS:true,checkOpacity:true})
                        && !el.closest('li,.f-richEditorText,.j-richTxt')
                        && /第[三3]周单元(?:测试|测验)(?!补考)/.test([...el.childNodes]
                          .map(n => n.nodeType===3 ? n.nodeValue : (n.childElementCount===0 ? n.innerText || '' : ''))
                          .join('').normalize('NFKC').replace(/[\\s:·、._\\u200B-\\u200F\\uFEFF-]/g,'')))
                """));
        log("REVIEW_TITLE", titled ? 1 : 0);
        log("REVIEW_DISABLED", review.locator("li input[type=radio]:disabled").count());
        log("REVIEW_ENABLED", review.locator("input[type=radio]:enabled").count());
        require(titled);
        log("REVIEW_SCOPE", 1);
        require(review.locator("input[type=radio]:enabled,dialog:visible,[role=dialog]:visible").count() == 0
                && review.getByText(Pattern.compile("^\\s*(提交试卷|提交|交卷|开始测验|重新作答)\\s*$"))
                    .filter(new Locator.FilterOptions().setVisible(true)).count() == 0);
        return review;
    }

    enum Scoring { UNKNOWN, GRADED, UNGRADED }

    static Scoring scoring(String visible) {
        // A missing hint, conflicting hints and an exclusion from rankings prove nothing about grades.
        String text = visible.replaceAll("[\\s\\p{Z}]+", "");
        if (text.matches(".*(?:是否|可能|未必|并非|不是|不能保证).{0,8}(?:计分|计入|算分|纳入|成绩).*")) return Scoring.UNKNOWN;
        String negative = "不(?:再)?(?:参与计分|计分|算分|记录成绩|影响成绩|(?:计入|纳入)(?:本次|该次|课程|最终|总|本课程|本课|测验|测试)*(?:成绩|得分|分数|总分|评分))";
        String rest = text.replaceAll(negative, "");
        boolean ungraded = !rest.equals(text);
        boolean graded = rest.matches(".*(?:计入|纳入|计分|算分|记录成绩|影响成绩).*");
        if (rest.matches(".*不(?:计入|纳入).*")) return Scoring.UNKNOWN;
        if (graded == ungraded) return Scoring.UNKNOWN;
        return graded ? Scoring.GRADED : Scoring.UNGRADED;
    }

    record Details(int used, int total, boolean noScore, boolean timer, boolean autoSave, boolean commitment) {
        static Details parse(String visible) throws InputFailure {
            String text = visible.replaceAll("[\\s\\p{Z}]+", "");
            var matcher = COUNT.matcher(text);
            int used = -1, total = -1;
            if (matcher.find()) {
                used = Integer.parseInt(matcher.group(1));
                total = Integer.parseInt(matcher.group(2));
                require(!matcher.find() && used <= total);
            }
            return new Details(used, total,
                    text.matches(".*(?:不计入|不计分|不算分|不记录成绩|不再计分|不影响成绩|不纳入).*"),
                    text.matches(".*(?:倒计时|开始计时|剩余时间|限时完成|计时开始|\\d+(?:分钟|小时)).*"),
                    text.matches(".*(?:自动保存|已保存|草稿).*"),
                    text.matches(".*(?:承诺|诚信|声明|本人确认|同意条款).*"));
        }
    }

    private Locator entry() {
        return row.locator("a:visible,button:visible,[role=button]:visible,[role=link]:visible")
                .filter(new Locator.FilterOptions().setHasText(Pattern.compile("^\\s*前往作答\\s*$")));
    }

    private Locator fourthEntry() {
        return row.locator("a:visible,button:visible,[role=button]:visible,[role=link]:visible")
                .filter(new Locator.FilterOptions().setHasText(Pattern.compile(
                        "^\\s*(?:前往作答|继续作答|恢复作答|继续答题|继续测试|继续测验)\\s*$")));
    }

    static boolean eligible(Details detail, String visible) {
        String text = visible.replaceAll("[\\s\\p{Z}]+", "");
        return detail.used == 1 && detail.total == 2 && detail.noScore && !detail.timer && !detail.commitment
                && !text.matches(".*(?:付费|缴费|支付|开通会员|充值|扣费|自动提交|自动交卷|覆盖|已保存|草稿|重新计分|仍计分|仍将计入|将计入成绩|限时作答|单次限时|进入后计时).*")
                && text.matches(".*(?:不计分|不算分|不再计分|不记录成绩|不影响成绩|不(?:再)?(?:计入|纳入).{0,12}(?:成绩|分数|得分|评分|总分)).*");
    }

    static boolean thirdEligible(Details detail, String visible) {
        return eligible(detail, visible) && scoring(visible) == Scoring.UNGRADED
                && !visible.replaceAll("[\\s\\p{Z}]+", "").matches(
                        ".*(?:计时|限时|剩余时间|继续作答|恢复作答|已有答案|已作答|承诺|签署|同意|计入考核).*");
    }

    static boolean fourthEligible(Details detail, String visible) {
        String text = visible.replaceAll("[\\s\\p{Z}]+", "");
        return detail.used >= 0 && detail.total > 0 && detail.used < detail.total
                && !text.matches(".*(?:计时|限时|剩余时间|已交卷|已完成|测验已关闭).*");
    }

    /** Automatic SPOC eligibility. Independent-completion statements do not block the run. */
    static boolean gradedEligible(Details detail, String visible) {
        return detail.used == 0 && detail.total > 0 && fourthEligible(detail, visible) && !detail.timer
                && !visible.matches("(?s).*(?:已保存|草稿|继续作答|自动提交|自动交卷|付费|支付).*");
    }

    static boolean retakeEligible(Details detail, String visible) {
        return detail.used == 1 && detail.total == 2 && !detail.timer
                && !visible.replaceAll("[\\s\\p{Z}]+", "").matches(
                        ".*(?:计时|限时|剩余时间|测验已关闭|已保存|草稿|继续作答|恢复作答|自动提交|自动交卷|付费|支付).*");
    }

    /** Diagnosis-only eligibility for the same already-started attempt. */
    static boolean gradedResumeEligible(Details detail, String visible) {
        return detail.used == 0 && detail.total > 0 && fourthEligible(detail, visible) && !detail.timer
                && !visible.matches("(?s).*(?:已保存|重新作答|重新开始|重新测试|重新测验|草稿|自动提交|自动交卷|付费|支付).*");
    }

    /** Explicit single-use command, separate from passive discovery. The host must have
     * reserved this start and obtained consent even for the last remaining attempt. */
    public void begin(Runnable startGuard) throws InputFailure, InterruptedException {
        begin(startGuard, false);
    }

    private void begin(Runnable startGuard, boolean observeOnly) throws InputFailure, InterruptedException {
        check();
        require(!observeOnly || mode == Mode.OWNER_CLICK);
        require(mode != Mode.THIRD_STATUS && mode != Mode.FOURTH_STATUS && !started && startGuard != null
                && binding.access().contains(Access.PREVIEW));
        started = true;
        try {
            browser.verifyExercise(binding);
            var visible = row.innerText();
            require(verifiedRow.equals(MoocSnapshot.hash(visible)) && initial.equals(Details.parse(visible)));
            boolean eligible = mode == Mode.GRADED
                    ? (retake && resumeActive ? initial.used == 1 && initial.total == 2 && !initial.timer
                            && !visible.replaceAll("[\\s\\p{Z}]+", "").matches(
                                    ".*(?:计时|限时|剩余时间|测验已关闭|重新作答|重新开始|自动提交|自动交卷|付费|支付).*")
                            : retake ? retakeEligible(initial, visible)
                            : resumeActive ? gradedResumeEligible(initial, visible) : gradedEligible(initial, visible))
                        && context.clock().instant().isBefore(selected.dueAt().orElseThrow())
                    : mode == Mode.FOURTH_ATTEMPT
                    ? context.clock().instant().isBefore(selected.dueAt().orElseThrow())
                            && fourthEligible(initial, visible)
                    : context.clock().instant().isAfter(selected.dueAt().orElseThrow())
                            && (mode == Mode.SECOND_ATTEMPT ? eligible(initial, visible) : thirdEligible(initial, visible));
            log("ELIGIBLE", eligible ? 1 : 0);
            require(eligible && !dialog);
            var entry = mode == Mode.GRADED
                    ? row.locator("a:visible,button:visible,[role=button]:visible,[role=link]:visible")
                        .filter(new Locator.FilterOptions().setHasText(Pattern.compile(retake && !resumeActive
                                ? "^\\s*(?:前往|重新|再次)(?:作答|测验|测试)\\s*$" : resumeActive
                                ? "^\\s*(?:前往(?:作答|测验)|继续作答|恢复作答|继续答题|继续测试|继续测验)\\s*$"
                                : "^\\s*前往(?:作答|测验)\\s*$")))
                    : mode == Mode.FOURTH_ATTEMPT ? fourthEntry() : entry();
            require(entry.count() == 1 && entry.isEnabled());
            require(Boolean.TRUE.equals(entry.evaluate("""
                    e => !e.closest('form') && !e.hasAttribute('download') && (!e.hasAttribute('href') ||
                        ['javascript:;', 'javascript:void(0)', 'javascript:void(0);'].includes(e.getAttribute('href')) ||
                        (e.origin===location.origin && !/spoc|logout|submit|cancel|delete|payment|purchase/i.test(e.href)))
                    """)));
            log("ENTRY_VERIFIED", 1);
            var before = Set.copyOf(list.context().pages());
            var location = list.url();
            check();
            startGuard.run();
            check();
            browser.verifyExercise(binding);
            require(!dialog && verifiedRow.equals(MoocSnapshot.hash(row.innerText())) && location.equals(list.url()));
            if (mode == Mode.OWNER_CLICK) {
                entry.scrollIntoViewIfNeeded();
                list.bringToFront();
                var observed = watchEntry(entry);
                try {
                    log("OWNER_READY", 1);
                    list.waitForCondition(() -> dialog || list.isClosed() || !list.url().equals(location)
                                    || list.context().pages().stream().anyMatch(p -> !before.contains(p))
                                    || Boolean.TRUE.equals(observed.evaluate("s => s.clicks > 0")),
                            new Page.WaitForConditionOptions().setTimeout(Math.min(240000, context.timeout().toMillis())));
                    require(!dialog && !list.isClosed() && location.equals(list.url())
                            && Boolean.TRUE.equals(observed.evaluate("s => s.clicks === 1")));
                    startGuard.run();
                    log("OWNER_CLICK", 1);
                } finally {
                    observed.dispose();
                }
            } else {
                log("START_ISSUED", 1);
                entry.click(new Locator.ClickOptions().setTimeout(6000));
                log("START_CLICK", 1);
            }
            list.context().waitForCondition(() -> dialog || !list.url().equals(location)
                            || list.context().pages().stream().anyMatch(p -> !before.contains(p))
                            || list.locator("[role=dialog]:visible,dialog:visible,.m-dialog:visible").count() > 0,
                    new com.microsoft.playwright.BrowserContext.WaitForConditionOptions().setTimeout(12000));
            check();
            require(!dialog);
            var added = list.context().pages().stream().filter(p -> !before.contains(p)).toList();
            log("NEW_TABS", added.size());
            require(added.size() <= 1);
            attempt = added.isEmpty() ? list : added.getFirst();
            if (attempt != list) {
                var opener = attempt.opener();
                log("OPENER_PRESENT", opener == null ? 0 : 1);
                log("OPENER_MATCH", opener == list ? 1 : 0);
                require(opener == null || opener == list);
            }
            require(attempt != list || !attempt.url().equals(location));
            if (mode == Mode.OWNER_CLICK) {
                require(attempt != list && attempt.opener() == list);
                attempt.bringToFront();
            }
            awaitAttempt(observeOnly, startGuard);
            if (observeOnly) {
                if (entryStop != EntryStop.NONE) observeOwnerStart(startGuard);
                startGuard.run();
                verifyAttempt();
                require(MoocExercisePaper.matchesTitle(attempt, selected.title())
                        && arrival(attempt) == Arrival.READY && hasUsableChoices(attempt));
                MoocExercisePaper.describe(attempt, "OWNER_PAPER_", this::log);
                log("OWNER_PAPER_VISIBLE", 1);
                return;
            }
            if (mode == Mode.GRADED && resumeActive) {
                int existing = attempt.locator("li input[type=radio]:checked,li input[type=checkbox]:checked").count();
                log("GRADED_RECOVERY_CHECKED", Math.min(existing, 1000));
                require(existing > 0);
            }
            log("ATTEMPT_ARRIVAL", 1);
            var alias = new Target(selected.key(), selected.revision(), "active." + UUID.randomUUID());
            var live = new MoocExercisePaper(attempt, alias, selected.title(), this::log,
                    mode == Mode.GRADED, resumeActive);
            try {
                live.verifyDocument();
            } catch (InputFailure stop) {
                try {
                    live.diagnose(this::log);
                } catch (RuntimeException ignored) {}
                throw stop;
            }
            paper = live;
            target = alias;
            log("ACTIVE_VERIFIED", 1);
        } catch (RuntimeException invalid) {
            log("START_DRIVER_STOP", 1);
            check();
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
    }

    static com.microsoft.playwright.JSHandle watchEntry(Locator entry) {
        return entry.evaluateHandle("""
                e => {
                    const state = {clicks:0}, text = e.innerText, href = e.getAttribute('href');
                    e.addEventListener('click', event => {
                        if (event.isTrusted && e.isConnected && text === e.innerText
                                && href === e.getAttribute('href')) state.clicks++;
                    }, {capture:true});
                    return state;
                }
                """);
    }

    public enum EntryStop { NONE, START_PAGE, PLEDGE, GRADE, PLEDGE_AND_GRADE }
    private EntryStop entryStop = EntryStop.NONE;
    public EntryStop entryStop() { return entryStop; }

    enum Arrival { WAIT, CHALLENGE, LOGIN, DIALOG, INTRO, READY }

    static Arrival arrival(Page page) {
        return arrival(page, false);
    }

    private static Arrival arrival(Page page, boolean graded) {
        if (MoocBrowser.challengeVisible(page)) return Arrival.CHALLENGE;
        if (MoocBrowser.login(page)) return Arrival.LOGIN;
        if (page.locator("dialog:visible,[role=dialog]:visible,[aria-modal=true]:visible,.m-dialog:visible").count() > 0)
            return Arrival.DIALOG;
        if (page.locator("[aria-busy=true]:visible,.loading:visible").count() > 0) return Arrival.WAIT;
        if (MoocExercisePaper.entryStop(page, graded) != EntryStop.NONE) return Arrival.INTRO;
        // An active form can use styled labels instead of visible native inputs.
        // This only ends the wait. It grants no read or write capability.
        return page.locator(".j-title .j-richTxt:visible,.j-title.j-richTxt:visible").count() > 0
                && page.locator("input[type=radio],input[type=checkbox],textarea:visible,[role=radio]:visible").count() > 0
                ? Arrival.READY : Arrival.WAIT;
    }

    private void awaitAttempt(boolean observeOnly, Runnable startGuard) throws InputFailure, InterruptedException {
        log("ATTEMPT_WAIT", 1);
        boolean timedOut = false;
        var signal = new Arrival[]{Arrival.WAIT};
        try {
            attempt.waitForCondition(() -> {
                if (dialog || attempt.isClosed() || Thread.currentThread().isInterrupted()) return true;
                if ("about:blank".equals(attempt.url())) return false;
                signal[0] = arrival(attempt, mode == Mode.GRADED);
                if (signal[0] == Arrival.READY || signal[0] == Arrival.INTRO)
                    return Boolean.TRUE.equals(attempt.evaluate("() => window.webUser != null"))
                            && MoocExercisePaper.matchesTitle(attempt, selected.title());
                return signal[0] != Arrival.WAIT;
            }, new Page.WaitForConditionOptions().setTimeout(
                    mode == Mode.FOURTH_ATTEMPT ? 30000 : 16000));
        } catch (com.microsoft.playwright.TimeoutError timeout) {
            timedOut = true;
            log("ATTEMPT_TIMEOUT", 1);
        }
        check();
        if (attempt.isClosed()) log("ATTEMPT_CLOSED", 1);
        require(!attempt.isClosed() && !dialog);
        if ("about:blank".equals(attempt.url())) log("ATTEMPT_BLANK", 1);
        logAttemptLocation();
        boolean official = attempt.url().startsWith("https://www.icourse163.org/");
        log("ATTEMPT_OFFICIAL", official ? 1 : 0);
        boolean destination = official && browser.attemptDestination(attempt, binding);
        log("ATTEMPT_DESTINATION", destination ? 1 : 0);
        require(destination);
        var state = signal[0];
        if (state != Arrival.WAIT) log("ATTEMPT_" + state.name(), 1);
        if (state == Arrival.LOGIN) throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        require(state != Arrival.CHALLENGE && state != Arrival.DIALOG);
        String prefix = timedOut ? "TIMEOUT_" : "ATTEMPT_";
        log(prefix + "MARKER_PRESENT", Boolean.TRUE.equals(attempt.evaluate("() => window.webUser != null")) ? 1 : 0);
        try {
            verifyAttempt();
        } catch (InputFailure failure) {
            log(prefix + "OWNER", 0);
            throw failure;
        }
        log(prefix + "OWNER", 1);
        boolean title = MoocExercisePaper.matchesTitle(attempt, selected.title());
        log(prefix + "TITLE", title ? 1 : 0);
        require(title);
        entryStop = MoocExercisePaper.entryStop(attempt, mode == Mode.GRADED);
        if (retake) checkRetakeTiming();
        if (entryStop != EntryStop.NONE) {
            if (observeOnly && !timedOut && state == Arrival.INTRO) {
                log("OWNER_INTRO_" + entryStop.name(), 1);
                return;
            }
            if ((mode == Mode.GRADED || mode == Mode.FOURTH_ATTEMPT)
                    && !timedOut && state == Arrival.INTRO) {
                boolean graded = mode == Mode.GRADED;
                log((graded ? "GRADED_INTRO_" : "FOURTH_INTRO_") + entryStop.name(), 1);
                if (retake && resumeActive) {
                    log("DRAFT_INTRO_STOP", 1);
                    throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                }
                if (graded) {
                    String body = attempt.locator("body").innerText().replaceAll("\\s", "");
                    if (resumeActive) {
                        require(!body.matches(".*(?:计时|限时|倒计时|剩余时间|自动交卷|自动提交|缴费|支付|草稿|重新作答|重新开始).*"));
                        log("GRADED_RESUME", 1);
                    } else require(!body.matches(".*(?:计时|限时|倒计时|剩余时间|自动交卷|自动提交|缴费|支付|草稿|继续作答|重新作答).*"));
                }
                acceptStart(startGuard, graded ? "GRADED_START" : "FOURTH_START", graded, graded && resumeActive);
                entryStop = MoocExercisePaper.entryStop(attempt, graded);
                if (retake) checkRetakeTiming();
                require(entryStop == EntryStop.NONE);
                MoocExercisePaper.describe(attempt, prefix, this::log);
                require(hasUsableChoices(attempt));
                return;
            }
            log("ENTRY_STOP_" + entryStop.name(), 1);
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
        MoocExercisePaper.describe(attempt, prefix, this::log);
        available(!timedOut && state == Arrival.READY);
    }

    private void logAttemptLocation() {
        String address = attempt.url();
        log("ATTEMPT_URL_MOOC_ORIGIN", address.startsWith("https://www.icourse163.org") ? 1 : 0);
        log("ATTEMPT_URL_LOGIN_ORIGIN", address.startsWith("https://login.icourse163.org") ? 1 : 0);
        log("ATTEMPT_URL_SPOC", address.toLowerCase(java.util.Locale.ROOT).contains("/spoc") ? 1 : 0);
        try {
            log("ATTEMPT_LOGIN_MARKER", MoocBrowser.login(attempt) ? 1 : 0);
            String title = attempt.title();
            log("ATTEMPT_TITLE_LOGIN_HINT", title.contains("登录") ? 1 : 0);
            log("ATTEMPT_TITLE_LIMIT_HINT", title.contains("并发") || title.contains("稍后再试") ? 1 : 0);
            log("ATTEMPT_CONCURRENCY_LIMIT", Boolean.TRUE.equals(attempt.evaluate("""
                    () => /并发限制.{0,12}请稍后再试/.test(document.body.innerText)
                    """)) ? 1 : 0);
        } catch (RuntimeException ignored) {}
    }

    private void checkRetakeTiming() throws InputFailure {
        String text = attempt.locator("body").innerText().replaceAll("[\\s\\p{Z}]+", "");
        require(!text.matches(".*(?:计时|限时|剩余时间|自动交卷|自动提交).*"));
    }

    private void acceptStart(Runnable startGuard, String label, boolean graded, boolean resume)
            throws InputFailure, InterruptedException {
        startGuard.run();
        check();
        var location = attempt.url();
        var pages = Set.copyOf(attempt.context().pages());
        // Declaration controls are confined to the introduction, never an option in a live question.
        require(attempt.locator(".j-title .j-richTxt:visible,.j-title.j-richTxt:visible").count() == 0);
        var boxes = attempt.locator("input[type=checkbox]:visible,[role=checkbox]:visible");
        int boxCount = boxes.count();
        log(label + "_CHECKBOXES", boxCount);
        if (retake) checkRetakeTiming();
        require(boxCount <= 4);
        for (int i = 0; i < boxCount; i++) {
            var box = boxes.nth(i);
            if (!box.isChecked()) {
                box.click(new Locator.ClickOptions().setTimeout(4000));
                log(label + "_BOX_CLICK", 1);
            }
        }
        startGuard.run();
        check();
        var starts = attempt.getByText(Pattern.compile(resume
                        ? "^\\s*(?:继续作答|恢复作答|继续答题|继续测试|继续测验|继续考试)\\s*$"
                        : "^\\s*(?:开始测验|开始测试|开始答题|进入作答|继续作答|继续答题|继续测试|继续测验)\\s*$"))
                .filter(new Locator.FilterOptions().setVisible(true));
        int count = starts.count();
        log(label + "_BUTTONS", count);
        require(count == 1 && starts.isEnabled());
        starts.scrollIntoViewIfNeeded();
        starts.click(new Locator.ClickOptions().setTimeout(6000));
        log(label + "_CLICK", 1);
        try {
            attempt.waitForCondition(() -> dialog || attempt.isClosed() || Thread.currentThread().isInterrupted()
                            || arrival(attempt, graded) == Arrival.READY && hasUsableChoices(attempt)
                            || !location.equals(attempt.url()) || !pages.equals(Set.copyOf(attempt.context().pages())),
                    new Page.WaitForConditionOptions().setTimeout(16000));
        } catch (com.microsoft.playwright.TimeoutError timeout) {
            log(label + "_TIMEOUT", 1);
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
        check();
        require(!dialog && !attempt.isClosed());
        require(location.equals(attempt.url()) && pages.equals(Set.copyOf(attempt.context().pages())));
        attempt.waitForCondition(() -> dialog || attempt.isClosed() || Thread.currentThread().isInterrupted()
                        || arrival(attempt, graded) == Arrival.READY && hasUsableChoices(attempt),
                new Page.WaitForConditionOptions().setTimeout(16000));
        check();
        require(!dialog && arrival(attempt, graded) == Arrival.READY && hasUsableChoices(attempt));
        verifyAttempt();
        require(MoocExercisePaper.matchesTitle(attempt, selected.title()));
    }

    private static boolean hasUsableChoices(Page page) {
        return Boolean.TRUE.equals(page.evaluate("""
                () => [...document.querySelectorAll('li input[type=radio]:enabled,li input[type=checkbox]:enabled')].some(r =>
                    !r.closest('[hidden],[inert],[aria-hidden=true],[aria-disabled=true]') &&
                    [r,...r.labels].some(e => e.getClientRects().length &&
                        e.checkVisibility({checkVisibilityCSS:true,checkOpacity:true})))
                """));
    }

    private void observeOwnerStart(Runnable guard) throws InputFailure, InterruptedException {
        guard.run();
        var location = attempt.url();
        var pages = Set.copyOf(attempt.context().pages());
        var start = attempt.getByText(Pattern.compile("^\\s*开始测验\\s*$"))
                .filter(new Locator.FilterOptions().setVisible(true));
        require(start.count() == 1);
        var observed = watchEntry(start);
        try {
            log("OWNER_START_READY", 1);
            attempt.waitForCondition(() -> {
                guard.run();
                return dialog || attempt.isClosed() || Thread.currentThread().isInterrupted()
                        || !location.equals(attempt.url()) || !pages.equals(Set.copyOf(attempt.context().pages()))
                        || Boolean.TRUE.equals(observed.evaluate("s => s.clicks > 0"));
            }, new Page.WaitForConditionOptions().setTimeout(Math.min(240000, context.timeout().toMillis())));
            check();
            require(!dialog && !attempt.isClosed() && location.equals(attempt.url())
                    && Boolean.TRUE.equals(observed.evaluate("s => s.clicks === 1")));
            log("OWNER_START_CLICK", 1);
            attempt.waitForCondition(() -> {
                if (dialog || attempt.isClosed() || Thread.currentThread().isInterrupted()
                        || !location.equals(attempt.url()) || !pages.equals(Set.copyOf(attempt.context().pages())))
                    return true;
                return switch (arrival(attempt)) {
                    case WAIT, INTRO -> false;
                    case READY -> hasUsableChoices(attempt);
                    default -> true;
                };
            }, new Page.WaitForConditionOptions().setTimeout(16000));
            check();
            require(!dialog && !attempt.isClosed() && location.equals(attempt.url())
                    && pages.equals(Set.copyOf(attempt.context().pages()))
                    && Boolean.TRUE.equals(observed.evaluate("s => s.clicks === 1")));
        } catch (com.microsoft.playwright.TimeoutError timeout) {
            log("OWNER_START_TIMEOUT", 1);
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        } finally {
            observed.dispose();
        }
    }

    private void verifyAttempt() throws InputFailure, InterruptedException {
        check();
        try {
            require(!dialog && attempt != null);
            browser.verifyAttempt(attempt, binding);
            if (mode == Mode.GRADED) require(browser.gradedDestination(attempt, binding));
            require(attempt.locator("[role=dialog]:visible,dialog:visible,.m-dialog:visible,[aria-modal=true]:visible")
                    .count() == 0);
            if (paper != null) paper.verifyDocument();
        } catch (InputFailure | RuntimeException stop) {
            try {
                log("ATTEMPT_VERIFY_STOP", 1);
                if (attempt != null)
                    log("ATTEMPT_VERIFY_DIALOG", attempt.locator(
                            "[role=dialog]:visible,dialog:visible,.m-dialog:visible,[aria-modal=true]:visible").count());
                if (paper != null) paper.diagnose(this::log);
            } catch (RuntimeException ignored) {}
            throw stop;
        }
    }

    @Override public String id() { return "mooc"; }
    @Override public Origin origin() { return Origin.LIVE; }
    @Override public int apiMajor() { return API_MAJOR; }
    @Override public Set<String> supportedActions() {
        return closed || mode == Mode.THIRD_STATUS || mode == Mode.FOURTH_STATUS
                ? Set.of() : Set.of("mooc.quiz.fill", "mooc.quiz.submit");
    }

    @Override public Optional<Target> locate(RawItem item) throws InputFailure, InterruptedException {
        check();
        require(selected.equals(item));
        if (target == null) return Optional.empty();
        try {
            verifyAttempt();
            return Optional.of(target);
        } catch (RuntimeException invalid) {
            check();
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
    }

    @Override public Sheet read(Target requested) throws InputFailure, InterruptedException {
        check();
        require(target != null && target.equals(requested) && issued == null);
        try {
            verifyAttempt();
            var sheet = paper.snapshot();
            require(sheet.equals(paper.snapshot()));
            verifyAttempt();
            return sheet;
        } catch (RuntimeException invalid) {
            check();
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
    }

    /** Purely in memory. Only exact, complete selections can be staged. */
    public void stage(UUID operation, QuizDraft draft, Runnable guard) throws InputFailure, InterruptedException {
        check();
        require(paper != null && this.operation == null && operation != null && guard != null && issued == null);
        require(mode != Mode.GRADED);
        var plan = paper.plan(draft);
        this.operation = operation;
        this.guard = guard;
        this.answers = plan.stream().map(Set::of).toList();
    }

    /**
     * The model's question order, text and part layout must still match before filling and submitting.
     * Re-rendered image bytes alone cannot invalidate the attempt.
     */
    public List<MoocReview.Question> currentQuestions() throws InputFailure, InterruptedException {
        check();
        require((mode == Mode.GRADED || mode == Mode.THIRD_ATTEMPT || mode == Mode.FOURTH_ATTEMPT) && paper != null && started && !closed);
        try {
            try (var batch = MoocReviewDocument.readLiveStable(attempt, this::log)) {
                verifyAttempt();
                log("CURRENT_QUESTIONS_VERIFY_OK", 1);
                var current = batch.questions();
                log("CURRENT_QUESTIONS_READ", current.size());
                if (mode == Mode.GRADED) {
                    if (stagedQuestions == null) {
                        stagedQuestions = current;
                        log("GRADED_QUESTIONS_STAGED", 1);
                    } else {
                        int changed = 0, promptFields = 0, choiceFields = 0, indexChanges = 0;
                        int[] parts = new int[3];
                        boolean mapped = stagedQuestions.size() == current.size();
                        for (int i = 0; i < Math.min(stagedQuestions.size(), current.size()); i++) {
                            var before = stagedQuestions.get(i);
                            var after = current.get(i);
                            if (!before.equals(after)) {
                                changed++;
                                mapped &= MoocReviewDocument.sameStructure(before, after);
                            }
                            if (before.index() != after.index()) indexChanges++;
                            if (!before.prompt().equals(after.prompt())) promptFields++;
                            partChanges(before.prompt(), after.prompt(), parts);
                            for (int k = 0; k < Math.min(before.choices().size(), after.choices().size()); k++) {
                                if (!before.choices().get(k).equals(after.choices().get(k))) choiceFields++;
                                partChanges(before.choices().get(k), after.choices().get(k), parts);
                            }
                        }
                        log("GRADED_QUESTIONS_CHANGED", changed);
                        log("GRADED_QUESTIONS_INDEX_CHANGED", indexChanges);
                        log("GRADED_QUESTIONS_PROMPTS_CHANGED", promptFields);
                        log("GRADED_QUESTIONS_CHOICES_CHANGED", choiceFields);
                        log("GRADED_QUESTIONS_TEXT_PARTS_CHANGED", parts[0]);
                        log("GRADED_QUESTIONS_IMAGE_PARTS_CHANGED", parts[1]);
                        log("GRADED_QUESTIONS_PART_COUNTS_CHANGED", parts[2]);
                        boolean same = stagedQuestions.equals(current);
                        log("GRADED_QUESTIONS_MATCH", same ? 1 : 0);
                        log("GRADED_QUESTIONS_UNBLOCKED_CHANGED", !same && mapped ? 1 : 0);
                        require(mapped);
                    }
                }
                log("CURRENT_QUESTIONS_OK", 1);
                return current;
            }
        } catch (RuntimeException failure) {
            check();
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
    }

    private static void partChanges(List<MoocReview.Part> before, List<MoocReview.Part> after, int[] counts) {
        if (before.size() != after.size()) counts[2]++;
        for (int i = 0; i < Math.min(before.size(), after.size()); i++) {
            if (!before.get(i).text().equals(after.get(i).text())) counts[0]++;
            if (!java.util.Arrays.equals(before.get(i).png(), after.get(i).png())) counts[1]++;
        }
    }

    /** Screenshots belong to the exact snapshot that will be checked again before filling. */
    public List<MoocReview.Part> questionScreenshots(List<MoocReview.Question> questions)
            throws InputFailure, InterruptedException {
        check();
        require(mode == Mode.GRADED && stagedQuestions != null && stagedQuestions.equals(questions));
        try {
            var images = browser.questionScreenshots(stagedQuestions);
            verifyAttempt();
            return images;
        } catch (RuntimeException unavailable) {
            check();
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
    }

    /** Compatibility path for a single choice in every question. */
    public void stageVisual(UUID operation, List<Integer> choices, Runnable guard)
            throws InputFailure, InterruptedException {
        require(choices != null && choices.stream().noneMatch(java.util.Objects::isNull));
        stageSelections(operation, choices.stream().map(Set::of).toList(), guard, true);
    }

    public void stageSelections(UUID operation, List<Set<Integer>> selections, Runnable guard)
            throws InputFailure, InterruptedException {
        stageSelections(operation, selections, guard, false);
    }

    private void stageSelections(UUID operation, List<Set<Integer>> selections, Runnable guard, boolean singleOnly)
            throws InputFailure, InterruptedException {
        check();
        require((mode == Mode.GRADED || mode == Mode.THIRD_ATTEMPT || mode == Mode.FOURTH_ATTEMPT)
                && paper != null && this.operation == null && operation != null && guard != null && issued == null);
        verifyAttempt();
        if (mode == Mode.GRADED) require(stagedQuestions != null);
        var questions = currentQuestions();
        if (singleOnly || mode != Mode.GRADED)
            require(questions.stream().allMatch(q -> q.kind() == QuizInput.Kind.SINGLE));
        var plan = MoocExercisePaper.validate(questions, selections);
        paper.bind(questions);
        this.operation = operation;
        this.guard = guard;
        this.answers = plan;
    }

    private void beforeWrite(boolean submitting) throws InterruptedException, InputFailure {
        verifyAttempt();
        if (submitting) log("PRESUBMIT_WRITE_VERIFY_OK", 1);
        if (!paper.visual()) paper.snapshot();
        if (submitting) log("PRESUBMIT_WRITE_SNAPSHOT_OK", 1);
        guard.run();
        if (submitting) log("PRESUBMIT_WRITE_GUARD_OK", 1);
        check();
        if (submitting) log("PRESUBMIT_WRITE_ALIVE_OK", 1);
        if (submitting) log("PRESUBMIT_WRITE_DIALOG", dialog ? 1 : 0);
        require(!dialog);
        if (submitting) log("PRESUBMIT_WRITE_OK", 1);
    }

    private boolean savedHint() {
        return attempt.locator("[role=status]:visible,[role=alert]:visible,.j-saveStatus:visible")
                .filter(new Locator.FilterOptions().setHasText(Pattern.compile("^\\s*(?:已自动保存|自动保存成功|答案已保存)\\s*$")))
                .count() == 1;
    }

    @Override public Outcome execute(Request request) throws InterruptedException {
        if (issued != null) return issued.equals(request) ? outcome : Outcome.REJECTED;
        if (closed || operation == null || request == null || !request.operationId().equals(operation)
                || !selected.key().equals(request.target()) || !request.parameters().isEmpty()
                || !supportedActions().contains(request.action())) return Outcome.REJECTED;
        issued = request;
        boolean touched = false;
        String phase = "PREPARE";
        log("WRITE_PHASE_" + phase, 1);
        try {
            verifyAttempt();
            boolean previouslySaved = savedHint();
            log("FILL_TOTAL", answers.size());
            if (retake && resumeActive && !paper.compatibleDraft(answers)) {
                log("DRAFT_CONFLICT", 1);
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            for (int i = 0; i < answers.size(); i++) {
                phase = "FILL_VERIFY";
                log("WRITE_PHASE_" + phase, 1);
                log("FILL_VERIFY", i + 1);
                beforeWrite(false);
                touched = true;
                phase = "FILL_SELECT";
                log("WRITE_PHASE_" + phase, 1);
                paper.select(i, answers.get(i), guard);
                log("READ_BACK", i + 1);
                if (paper.visual() && i + 1 < answers.size()) {
                    try {
                        Thread.sleep(VISUAL_FILL_GAP_MS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw interrupted;
                    }
                }
            }
            phase = "POST_FILL_VERIFY";
            log("WRITE_PHASE_" + phase, 1);
            verifyAttempt();
            phase = "POST_FILL_SELECTIONS";
            log("WRITE_PHASE_" + phase, 1);
            if (paper.visual()) {
                log("PRESUBMIT_POST_FILL_SELECTIONS_BEGIN", 1);
                require(paper.sameSelections(answers));
                log("PRESUBMIT_POST_FILL_SELECTIONS_OK", 1);
            } else paper.snapshot();
            log("FILLED", answers.size());
            log("NEW_SAVE_HINT", !previouslySaved && savedHint() ? 1 : 0);
            if (request.action().equals("mooc.quiz.fill")) return Outcome.UNKNOWN;
            if (paper.visual()) {
                phase = "AUTO_SAVE_WAIT";
                log("WRITE_PHASE_" + phase, 1);
                try {
                    Thread.sleep(2500);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw interrupted;
                }
                phase = "AUTO_SAVE_SELECTIONS";
                log("WRITE_PHASE_" + phase, 1);
                log("PRESUBMIT_AUTO_SAVE_SELECTIONS_BEGIN", 1);
                require(paper.sameSelections(answers));
                log("PRESUBMIT_AUTO_SAVE_SELECTIONS_OK", 1);
            }
            if (mode == Mode.GRADED) {
                phase = "SPOC_FRESH";
                log("WRITE_PHASE_" + phase, 1);
                requireFresh();
                phase = "REREAD_QUESTIONS";
                log("WRITE_PHASE_" + phase, 1);
                currentQuestions();
                phase = "FINAL_SELECTIONS";
                log("WRITE_PHASE_" + phase, 1);
                log("PRESUBMIT_FINAL_SELECTIONS_BEGIN", 1);
                require(paper.sameSelections(answers));
                log("PRESUBMIT_FINAL_SELECTIONS_OK", 1);
            }
            phase = "SUBMIT_BUTTON";
            log("WRITE_PHASE_" + phase, 1);
            var submit = attempt.locator("button:visible,[role=button]:visible,a:visible")
                    .filter(new Locator.FilterOptions().setHasText(Pattern.compile(
                            "^\\s*(?:提交|提交答案|提交试卷|提交测验|交卷)\\s*$")));
            int submitMatches = submit.count();
            log("SUBMIT_MATCHES", submitMatches);
            require(submitMatches == 1);
            boolean enabled = submit.isEnabled();
            log("SUBMIT_ENABLED", enabled ? 1 : 0);
            require(enabled);
            boolean safe = Boolean.TRUE.equals(submit.evaluate("""
                    (e, visual) => !e.closest('.j-richTxt,.f-richEditorText,.j-title,[role=dialog]' + (visual ? '' : ',li')) &&
                        (!e.hasAttribute('href') || e.origin===location.origin)
                    """, paper.visual()));
            log("SUBMIT_SAFE", safe ? 1 : 0);
            require(safe);
            phase = "BEFORE_SUBMIT_WRITE";
            log("WRITE_PHASE_" + phase, 1);
            beforeWrite(true);
            var sent = context.clock().instant();
            phase = "DUE_CHECK";
            log("WRITE_PHASE_" + phase, 1);
            if (mode == Mode.GRADED) {
                boolean beforeDue = sent.isBefore(selected.dueAt().orElseThrow());
                log("PRESUBMIT_DUE_OK", beforeDue ? 1 : 0);
                require(beforeDue);
                phase = "FINAL_MATCH_BEFORE_DISPATCH";
                log("WRITE_PHASE_" + phase, 1);
                log("PRESUBMIT_DISPATCH_SELECTIONS_BEGIN", 1);
                require(paper.sameSelections(answers));
                log("PRESUBMIT_DISPATCH_SELECTIONS_OK", 1);
            }
            if (holdBeforeSubmit) {
                phase = "DRY_RUN_HOLD";
                log("WRITE_PHASE_" + phase, 1);
                log("PRESUBMIT_DRY_RUN_HELD", 1);
                return Outcome.UNKNOWN;
            }
            if (mode == Mode.GRADED) {
                phase = "CHECKPOINT";
                log("WRITE_PHASE_" + phase, 1);
                checkpoint.accept(sent, initial.total);
                phase = "GUARD";
                log("WRITE_PHASE_" + phase, 1);
                guard.run();
            }
            phase = "SUBMIT_CLICK";
            log("WRITE_PHASE_" + phase, 1);
            submitted = sent;
            log("SUBMIT_ISSUED", 1);
            acceptSubmitDialog = paper.visual();
            try {
                submit.click(new Locator.ClickOptions().setTimeout(5000));
            } finally {
                acceptSubmitDialog = false;
            }
            log("SUBMIT_CLICK", 1);
            phase = "SUBMIT_CONFIRM";
            log("WRITE_PHASE_" + phase, 1);
            if (paper.visual() && !acceptWasHandled && !dialog && !attempt.isClosed()) {
                try {
                    attempt.waitForCondition(() -> attempt.isClosed() || !submit.isVisible()
                                    || attempt.locator("dialog:visible,[role=dialog]:visible,[aria-modal=true]:visible,"
                                    + ".m-dialog:visible,.j-dialog:visible,.u-dialog:visible,.modal:visible").count() > 0,
                            new Page.WaitForConditionOptions().setTimeout(2500));
                } catch (com.microsoft.playwright.TimeoutError ignored) {}
                clickVisualConfirm();
            }
            if (dialog || attempt.locator("dialog:visible,[role=dialog]:visible,[aria-modal=true]:visible,.m-dialog:visible").count() > 0)
                log("SUBMIT_CONFIRMATION", 1);
            // A UI click and a disappearing sheet are never acceptance evidence.
            return Outcome.UNKNOWN;
        } catch (InputFailure | RuntimeException stopped) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            if (!touched) outcome = Outcome.REJECTED;
            if (paper != null && paper.visual()) {
                try {
                    if (Boolean.TRUE.equals(attempt.evaluate("""
                            () => /并发限制.{0,12}请稍后再试/.test(document.body.innerText)
                            """))) log("PLATFORM_CONCURRENCY_LIMIT", 1);
                } catch (RuntimeException ignored) {}
            }
            if (stopped instanceof InputFailure failure) log("WRITE_STOP_REASON_" + failure.reason().name(), 1);
            else if (stopped instanceof com.microsoft.playwright.TimeoutError) log("WRITE_TIMEOUT", 1);
            else if (stopped instanceof SecurityException) log("SECURITY_STOP", 1);
            else log("WRITE_RUNTIME", 1);
            log("WRITE_STOP_PHASE_" + phase, 1);
            log("WRITE_STOP", 1);
            return outcome;
        } finally {
            answers = null;
            guard = null;
        }
    }

    private boolean acceptWasHandled;

    static boolean submitPrompt(String message) {
        String text = message.replaceAll("\\s+", "");
        return text.matches("(?s).*(?:提交(?:答案|试卷|测验|答卷)?|交卷).*")
                && !text.matches("(?s).*(?:取消提交|不提交|未提交|无法提交|不可提交|未答|未作答|未完成|未填写|未选择|没答|漏答|还有\\d+|承诺|声明|诚信|独立|支付|付费|重新提交|失败|放弃|离开|退出|超时|逾期|已截止).*");
    }

    private void clickVisualConfirm() throws InterruptedException {
        var modals = attempt.locator("dialog:visible,[role=dialog]:visible,[aria-modal=true]:visible,"
                + ".m-dialog:visible,.j-dialog:visible,.u-dialog:visible,.modal:visible");
        int count = modals.count();
        if (count != 1) {
            log("SUBMIT_CONFIRM_MODALS", count);
            return;
        }
        if (dialog || !submitPrompt(modals.innerText())) return;
        var names = Pattern.compile(
                "^\\s*(?:确定|确认|是|继续|继续提交|确认提交|确定提交|确认交卷|确定交卷|提交|交卷|提交试卷|提交答案|提交并交卷)\\s*$");
        var controls = modals.locator(
                "button:visible,[role=button]:visible,a:visible,input[type=button]:visible,input[type=submit]:visible")
                .filter(new Locator.FilterOptions().setHasText(names));
        int matches = controls.count();
        if (matches == 0) {
            var text = modals.getByText(names).filter(new Locator.FilterOptions().setVisible(true));
            matches = text.count();
            controls = text;
        }
        log("SUBMIT_CONFIRM_MATCH", matches);
        if (matches != 1) return;
        var target = controls.first();
        if (!target.isEnabled()) return;
        guard.run();
        if (mode == Mode.GRADED) {
            if (!context.clock().instant().isBefore(selected.dueAt().orElseThrow())
                    || !browser.gradedDestination(attempt, binding)
                    || MoocIdentity.ownerMarker(attempt, context.accountLabel()) != 1) return;
            try {
                if (!paper.sameSelections(answers)) return;
            } catch (InputFailure changed) {
                return;
            }
        }
        target.click(new Locator.ClickOptions().setTimeout(5000));
        log("SUBMIT_CONFIRM_CLICK", 1);
    }

    /** Only a fresh, matching platform record can establish acceptance. */
    public Outcome receipt(Request request) throws InterruptedException {
        if (closed || issued == null || !issued.equals(request)) return Outcome.UNKNOWN;
        if (submitted == null || receiptChecked) return outcome;
        receiptChecked = true;
        try {
            check();
            if (mode == Mode.GRADED) {
                for (int read = 0; read < 2; read++) {
                    if (read > 0) Thread.sleep(1500);
                    log("RECEIPT_RECHECK", read + 1);
                    var record = browser.spocRecord(binding, selected, spoc);
                    log("RECEIPT_USED", record.used());
                    log("RECEIPT_TOTAL", record.total());
                    if (record.confirms(initial.used, initial.total, submitted, context.clock().instant())) {
                        verifiedReceipt = record;
                        outcome = Outcome.CONFIRMED;
                        break;
                    }
                    if (record.used() != initial.used || record.total() != initial.total) break;
                }
                return outcome;
            }
            list = browser.receiptList(binding);
            var after = inspectRow(true);
            log("RECEIPT_RECHECK", 1);
            if (!receiptCountsAllow(initial, after, context.clock().instant()
                    .isAfter(selected.dueAt().orElseThrow()))) return Outcome.UNKNOWN;
            var records = row.locator("tr:visible,[role=row]:visible,.j-record:visible");
            int count = 0;
            for (var record : records.all()) {
                if (matchesReceipt(record.innerText(), submitted, context.clock().instant(), context.clock().getZone())) count++;
            }
            log("MATCHED_RECEIPTS", count);
            browser.verifyExercise(binding);
            if (count == 1) outcome = Outcome.CONFIRMED;
        } catch (InputFailure | RuntimeException missing) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            log("RECEIPT_UNAVAILABLE", 1);
        }
        return outcome;
    }

    /** An expired quiz can record a submission without changing its valid-submission count. */
    static boolean receiptCountsAllow(Details before, Details after, boolean overdue) {
        return after.total == before.total
                && (after.used == before.used + 1 || overdue && after.used == before.used);
    }

    static boolean matchesReceipt(String record, Instant sent, Instant observed, java.time.ZoneId zone) {
        var match = Pattern.compile("(?:提交时间|交卷时间)[：:\\s]*(20\\d\\d[/-]\\d{2}[/-]\\d{2}\\s\\d{2}:\\d{2}:\\d{2})(?!\\d)").matcher(record);
        if (!match.find() || !record.matches("(?s).*?(?:已提交|已交卷|提交成功|交卷成功).*")
                || record.matches("(?s).*(?:未|失败|草稿|撤销|待提交|无效).*")) return false;
        try {
            var local = java.time.LocalDateTime.parse(match.group(1).replace('/', '-').replace(' ', 'T'));
            var time = local.atZone(zone).toInstant();
            return !match.find() && !time.isBefore(sent.truncatedTo(java.time.temporal.ChronoUnit.SECONDS))
                    && !time.isAfter(observed);
        } catch (java.time.DateTimeException invalid) {
            return false;
        }
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        try {
            if (mode == Mode.OWNER_CLICK && attempt != null && !attempt.isClosed() && submitted == null)
                log("OWNER_INSPECTION", 1);
        } finally {
            closeBrowser();
        }
    }

    private void closeBrowser() {
        stagedQuestions = null;
        try {
            browser.close();
            log("CLOSE", 1);
        } finally {
            paper = null;
            target = null;
            answers = null;
            guard = null;
            attempt = null;
            list = null;
            row = null;
            release(context.profile());
        }
    }
}
