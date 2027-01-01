package org.quietcampus.mooc;

import com.microsoft.playwright.Dialog;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.TimeoutError;
import org.quietcampus.api.InputFailure;

import java.time.Instant;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

import static org.quietcampus.mooc.MoocConnector.require;

/** One worker, one dispatch. Neither clicking nor accepting a prompt constitutes a receipt. */
final class MoocSubmission {
    private static final String MODALS = "dialog:visible,[role=dialog]:visible,[aria-modal=true]:visible,"
            + ".m-dialog:visible,.j-dialog:visible,.u-dialog:visible,.modal:visible";

    private final BiConsumer<String,Integer> sink;
    private final BiConsumer<Instant,Integer> checkpoint;
    private final BooleanSupplier inTime;
    private String phase;
    private Instant submitted;
    private boolean blocked;
    private boolean accepted;
    private Page accepting;
    private Runnable nativeGuard;

    MoocSubmission(BiConsumer<String,Integer> sink, BiConsumer<Instant,Integer> checkpoint, BooleanSupplier inTime) {
        this.sink = sink;
        this.checkpoint = checkpoint;
        this.inTime = inTime;
    }

    private void log(String key, int count) { sink.accept(key, count); }

    void phase(String name) {
        phase = name;
        log("WRITE_PHASE_" + name, 1);
    }

    String phase() { return phase; }
    boolean blocked() { return blocked; }
    Instant submitted() { return submitted; }

    Locator button(Page attempt, boolean visual) throws InputFailure {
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
                """, visual));
        log("SUBMIT_SAFE", safe ? 1 : 0);
        require(safe);
        return submit;
    }

    void dispatch(Instant sent, int total, Locator submit, boolean visual, Runnable guard,
                  BooleanSupplier stillMatches) {
        if (checkpoint != null) {
            phase("CHECKPOINT");
            checkpoint.accept(sent, total);
            phase("GUARD");
            guard.run();
        }
        phase("SUBMIT_CLICK");
        submitted = sent;
        log("SUBMIT_ISSUED", 1);
        Page page = submit.page();
        if (visual) {
            accepting = page;
            nativeGuard = guard;
        }
        try {
            submit.click(new Locator.ClickOptions().setTimeout(5000));
        } finally {
            accepting = null;
            nativeGuard = null;
        }
        log("SUBMIT_CLICK", 1);
        phase("SUBMIT_CONFIRM");
        if (visual && !accepted && !blocked && !page.isClosed()) {
            var modals = page.locator(MODALS);
            try {
                page.waitForCondition(() -> page.isClosed() || !submit.isVisible() || modals.count() > 0,
                        new Page.WaitForConditionOptions().setTimeout(2500));
            } catch (TimeoutError ignored) {}
            clickVisualConfirm(modals, guard, stillMatches);
        }
        if (blocked || page.locator("dialog:visible,[role=dialog]:visible,[aria-modal=true]:visible,.m-dialog:visible").count() > 0)
            log("SUBMIT_CONFIRMATION", 1);
    }

    // Installed when the list opens. Only the synchronous dispatch click arms a native confirmation.
    void onDialog(Dialog prompt) {
        Page expected = accepting;
        accepting = null; // A warning also consumes the only confirmation window.
        if (blocked || expected == null || prompt.page() != expected || !prompt.type().equals("confirm")
                || !submitPrompt(prompt.message()) || !inTime.getAsBoolean()) {
            blocked = true;
            log("USER_CONFIRMATION", 1);
            prompt.dismiss();
            return;
        }
        try {
            nativeGuard.run();
        } catch (RuntimeException cancelled) {
            blocked = true;
            prompt.dismiss();
            return;
        }
        log("SUBMIT_DIALOG_ACCEPTED", 1);
        accepted = true;
        prompt.accept();
    }

    static boolean submitPrompt(String message) {
        String text = message.replaceAll("\\s+", "");
        return text.matches("(?s).*(?:提交(?:答案|试卷|测验|答卷)?|交卷).*")
                && !text.matches("(?s).*(?:取消提交|不提交|未提交|无法提交|不可提交|未答|未作答|未完成|未填写|未选择|没答|漏答|还有\\d+|承诺|声明|诚信|独立|支付|付费|重新提交|失败|放弃|离开|退出|超时|逾期|已截止).*");
    }

    private void clickVisualConfirm(Locator modals, Runnable guard, BooleanSupplier stillMatches) {
        int count = modals.count();
        if (count != 1) {
            log("SUBMIT_CONFIRM_MODALS", count);
            return;
        }
        if (blocked || !submitPrompt(modals.innerText())) return;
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
        if (!inTime.getAsBoolean() || !stillMatches.getAsBoolean()) return;
        target.click(new Locator.ClickOptions().setTimeout(5000));
        log("SUBMIT_CONFIRM_CLICK", 1);
    }
}
