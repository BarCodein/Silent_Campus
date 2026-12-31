package org.quietcampus.mooc;

import com.microsoft.playwright.Locator;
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
    private final Context context;
    private final Binding binding;
    private final RawItem selected;
    private enum Mode { SECOND_ATTEMPT, THIRD_STATUS, THIRD_ATTEMPT }
    private final Mode mode;
    private final BiConsumer<String, Integer> sink;
    private final MoocBrowser browser;
    private Page list;
    private Locator row;
    private Details initial;
    private String verifiedRow;
    private boolean started;
    private boolean dialog;
    private Page attempt;
    private Target target;
    private MoocExercisePaper paper;
    private UUID operation;
    private Runnable guard;
    private List<Integer> answers;
    private Request issued;
    private Instant submitted;
    private boolean receiptChecked;
    private Outcome outcome = Outcome.UNKNOWN;
    private boolean closed;

    private MoocExercise(Context context, RawItem selected, BiConsumer<String, Integer> sink, MoocBrowser browser,
                         Mode mode) {
        this.context = context;
        this.binding = context.bindings().getFirst();
        this.selected = selected;
        this.mode = mode;
        this.sink = sink;
        this.browser = browser;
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

    static MoocExercise open(Context context, RawItem selected, BiConsumer<String, Integer> diagnostics,
                             MoocBrowser.Replay replay, boolean thirdAttempt) throws InputFailure, InterruptedException {
        require(context != null && selected != null && diagnostics != null && context.bindings().size() == 1);
        var b = context.bindings().getFirst();
        require(b.source().equals(SOURCE) && b.section().equals("mooc") && b.course().contains("近代物理")
                && b.group().matches(".+ · 开课 [A-Za-z0-9_-]{20}")
                && context.accountLabel().matches(".+ · [0-9a-f]{32}")
                && b.access().contains(Access.TASKS)
                && Set.of(Access.TASKS, Access.PREVIEW).containsAll(b.access()));
        require(selected.key().source().equals(SOURCE) && selected.kind() == RawItem.Kind.QUIZ
                && selected.revision() > 0 && selected.dueAt().isPresent()
                && (secondWeek(selected.title()) || thirdWeek(selected.title())));
        require(!thirdAttempt || thirdWeek(selected.title()) && b.access().contains(Access.PREVIEW));
        Mode mode = thirdAttempt ? Mode.THIRD_ATTEMPT :
                thirdWeek(selected.title()) ? Mode.THIRD_STATUS : Mode.SECOND_ATTEMPT;
        var session = new MoocExercise(context, selected, diagnostics, MoocBrowser.restore(replay), mode);
        session.check();
        acquire(context.profile());
        boolean ready = false;
        try {
            session.browser.diagnostics(diagnostics);
            session.inspect();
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

    private void check() throws InterruptedException, InputFailure {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        available(!closed);
    }

    private void log(String name, int value) {
        try { sink.accept(name, value); } catch (RuntimeException ignored) {}
    }

    private void inspect() throws InterruptedException, InputFailure {
        list = browser.exerciseList(context, binding);
        list.context().onDialog(prompt -> {
            dialog = true;
            log("USER_CONFIRMATION", 1);
            prompt.dismiss();
        });
        initial = inspectRow(false);
    }

    private Details inspectRow(boolean receipt) throws InterruptedException, InputFailure {
        check();
        boolean statusOnly = mode == Mode.THIRD_STATUS;
        require(!statusOnly || !receipt);
        row = MoocBrowser.blocks(list, false).filter(new Locator.FilterOptions().setHasText(
                mode == Mode.SECOND_ATTEMPT ? SECOND : THIRD));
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
        require(!dialog);
        browser.verifyExercise(binding);
        require(row.count() == 1 && row.innerText().strip().lines().findFirst().orElse("").strip().equals(selected.title()));
        String visible = row.innerText();
        var detail = Details.parse(visible);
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

    /** Explicit single-use command, separate from passive discovery. The host must have
     * reserved this start and obtained consent even for the last remaining attempt. */
    public void begin(Runnable startGuard) throws InputFailure, InterruptedException {
        check();
        require(mode != Mode.THIRD_STATUS && !started && startGuard != null && binding.access().contains(Access.PREVIEW));
        started = true;
        try {
            browser.verifyExercise(binding);
            var visible = row.innerText();
            require(verifiedRow.equals(MoocSnapshot.hash(visible)) && initial.equals(Details.parse(visible)));
            boolean eligible = context.clock().instant().isAfter(selected.dueAt().orElseThrow())
                    && (mode == Mode.THIRD_ATTEMPT ? thirdEligible(initial, visible) : eligible(initial, visible));
            log("ELIGIBLE", eligible ? 1 : 0);
            require(eligible && !dialog);
            var entry = entry();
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
            log("START_ISSUED", 1);
            entry.click(new Locator.ClickOptions().setTimeout(6000));
            log("START_CLICK", 1);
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
            awaitAttempt();
            log("ATTEMPT_ARRIVAL", 1);
            var alias = new Target(selected.key(), selected.revision(), "active." + UUID.randomUUID());
            var live = new MoocExercisePaper(attempt, alias, selected.title(), this::log);
            live.verifyDocument();
            paper = live;
            target = alias;
            log("ACTIVE_VERIFIED", 1);
        } catch (RuntimeException invalid) {
            log("START_DRIVER_STOP", 1);
            check();
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
    }

    enum Arrival { WAIT, CHALLENGE, LOGIN, DIALOG, READY }

    static Arrival arrival(Page page) {
        if (MoocBrowser.challengeVisible(page)) return Arrival.CHALLENGE;
        if (MoocBrowser.login(page)) return Arrival.LOGIN;
        if (page.locator("dialog:visible,[role=dialog]:visible,[aria-modal=true]:visible,.m-dialog:visible").count() > 0)
            return Arrival.DIALOG;
        if (page.locator("[aria-busy=true]:visible,.loading:visible").count() > 0) return Arrival.WAIT;
        // An active form can use styled labels instead of visible native inputs.
        // This only ends the wait. It grants no read or write capability.
        return page.locator(".j-title .j-richTxt:visible,.j-title.j-richTxt:visible").count() > 0
                && page.locator("input[type=radio],input[type=checkbox],textarea:visible,[role=radio]:visible").count() > 0
                ? Arrival.READY : Arrival.WAIT;
    }

    private void awaitAttempt() throws InputFailure, InterruptedException {
        log("ATTEMPT_WAIT", 1);
        boolean timedOut = false;
        var signal = new Arrival[]{Arrival.WAIT};
        try {
            attempt.waitForCondition(() -> {
                if (dialog || attempt.isClosed() || Thread.currentThread().isInterrupted()) return true;
                if ("about:blank".equals(attempt.url())) return false;
                if (!browser.attemptDestination(attempt, binding)) return true;
                signal[0] = arrival(attempt);
                if (signal[0] == Arrival.READY)
                    return Boolean.TRUE.equals(attempt.evaluate("() => window.webUser != null"));
                return signal[0] != Arrival.WAIT;
            }, new Page.WaitForConditionOptions().setTimeout(16000));
        } catch (com.microsoft.playwright.TimeoutError timeout) {
            timedOut = true;
            log("ATTEMPT_TIMEOUT", 1);
        }
        check();
        if (attempt.isClosed()) log("ATTEMPT_CLOSED", 1);
        require(!attempt.isClosed() && !dialog);
        if ("about:blank".equals(attempt.url())) log("ATTEMPT_BLANK", 1);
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
        MoocExercisePaper.describe(attempt, prefix, this::log);
        available(!timedOut && state == Arrival.READY);
    }

    private void verifyAttempt() throws InputFailure, InterruptedException {
        check();
        require(!dialog && attempt != null);
        browser.verifyAttempt(attempt, binding);
        require(attempt.locator("[role=dialog]:visible,dialog:visible,.m-dialog:visible,[aria-modal=true]:visible").count() == 0);
        if (paper != null) paper.verifyDocument();
    }

    @Override public String id() { return "mooc"; }
    @Override public Origin origin() { return Origin.LIVE; }
    @Override public int apiMajor() { return API_MAJOR; }
    @Override public Set<String> supportedActions() {
        return closed || mode == Mode.THIRD_STATUS ? Set.of() : Set.of("mooc.quiz.fill", "mooc.quiz.submit");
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
        var plan = paper.plan(draft);
        this.operation = operation;
        this.guard = guard;
        this.answers = plan;
    }

    private void beforeWrite() throws InterruptedException, InputFailure {
        verifyAttempt();
        paper.snapshot();
        guard.run();
        check();
        require(!dialog);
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
        try {
            verifyAttempt();
            boolean previouslySaved = savedHint();
            for (int i = 0; i < answers.size(); i++) {
                beforeWrite();
                touched = true;
                paper.select(i, answers.get(i));
                log("READ_BACK", i + 1);
            }
            verifyAttempt();
            paper.snapshot();
            log("FILLED", answers.size());
            log("NEW_SAVE_HINT", !previouslySaved && savedHint() ? 1 : 0);
            if (request.action().equals("mooc.quiz.fill")) return Outcome.UNKNOWN;
            var submit = attempt.locator("button:visible,[role=button]:visible,a:visible")
                    .filter(new Locator.FilterOptions().setHasText(Pattern.compile("^\\s*(?:提交|提交试卷|交卷)\\s*$")));
            require(submit.count() == 1 && submit.isEnabled() && Boolean.TRUE.equals(submit.evaluate("""
                    e => !e.closest('.j-richTxt,.f-richEditorText,.j-title,li,[role=dialog]') &&
                        (!e.hasAttribute('href') || e.origin===location.origin)
                    """)));
            beforeWrite();
            submitted = context.clock().instant();
            log("SUBMIT_ISSUED", 1);
            submit.click(new Locator.ClickOptions().setTimeout(5000));
            log("SUBMIT_CLICK", 1);
            if (dialog || attempt.locator("dialog:visible,[role=dialog]:visible,[aria-modal=true]:visible,.m-dialog:visible").count() > 0)
                log("SUBMIT_CONFIRMATION", 1);
            // A UI click and a disappearing sheet are never acceptance evidence.
            return Outcome.UNKNOWN;
        } catch (InputFailure | RuntimeException stopped) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            if (!touched) outcome = Outcome.REJECTED;
            log("WRITE_STOP", 1);
            return outcome;
        } finally {
            answers = null;
            guard = null;
        }
    }

    /** Only a fresh, matching platform record can establish acceptance. */
    public Outcome receipt(Request request) throws InterruptedException {
        if (closed || issued == null || !issued.equals(request)) return Outcome.UNKNOWN;
        if (submitted == null || receiptChecked) return outcome;
        receiptChecked = true;
        try {
            check();
            list = browser.receiptList(binding);
            var after = inspectRow(true);
            log("RECEIPT_RECHECK", 1);
            if (after.used != initial.used + 1 || after.total != initial.total) return Outcome.UNKNOWN;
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
