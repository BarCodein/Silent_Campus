import com.microsoft.playwright.Dialog;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.TimeoutError;
import org.quietcampus.app.MoocStudyTrial;
import org.quietcampus.desktop.StudyAssistant;

import java.nio.file.Path;
import java.time.*;

import java.util.regex.Pattern;

/** One authorized, time-bound week-one trial. Not a production or unattended submission path. */
final class MoocFirstTrial {
    private static final Clock CLOCK = Clock.system(ZoneId.of("Asia/Shanghai"));
    private static final String MODALS="dialog:visible,[role=dialog]:visible,[role=alertdialog]:visible,"
            +"[aria-modal=true]:visible,.m-dialog:visible,.modal:visible,.m-popover:visible,.m-confirm:visible,"
            +".m-modal:visible,.m-popup:visible,.z-show.m-layer:visible";
    private static final String RADIOS="li input[type=radio]:visible";
    private static final String CHECKS="input[type=checkbox]:visible,[role=checkbox]:visible";
    private static final String BUTTONS="button:visible,[role=button]:visible,a:visible";
    private static final String WEEK="第[一1]周单元测[试验]";
    private static final Pattern SUBMIT=MoocTrialGate.HAND_IN;
    private final MoocTrialGate gate=new MoocTrialGate(Path.of(".local/delivery/tasklab/one-week1-20261230"));
    private boolean confirmedDialog, successDialog, unknownDialog;
    private String stage="start";
    private boolean clicked;

    private static void require(boolean ok) {
        if (!ok || Thread.currentThread().isInterrupted()) throw new IllegalStateException();
    }

    private static void authorizedNow() {
        var now=LocalDateTime.now(CLOCK);
        require(now.toLocalDate().equals(LocalDate.of(2026,12,30))
                && now.toLocalTime().isBefore(LocalTime.of(15,27)));
    }

    private static String compact(String text) {return text.replaceAll("[\\s\\p{Z}]+","");}

    private static String body(Page page) {
        require(page.url().startsWith(MoocSession.HOME) && !MoocSession.loginVisible(page));
        return compact(page.locator("body").innerText());
    }

    private static boolean target(String text) {
        return text.matches("(?s).*"+WEEK+".*")
                && !text.matches("(?s).*第[二三四五六七八九2-9]周单元测[试验].*");
    }

    private static Locator submit(Page page) {
        return page.locator(BUTTONS).filter(new Locator.FilterOptions().setHasText(SUBMIT));
    }

    private static void report(Page page) {
        String text=body(page);
        System.out.printf("TRIAL_LAYOUT target=%b radio=%d enabled=%d checked=%d box=%d ticked=%d claim=%b personal=%b "
                +"unsafe=%b dialog=%d submit=%d success=%b blocked=%b partial=%b saved=%b startButton=%d%n",
                target(text),page.locator(RADIOS).count(),page.locator(RADIOS+":enabled").count(),
                page.locator(RADIOS+":checked").count(),page.locator(CHECKS).count(),
                page.locator("input[type=checkbox]:visible:checked").count(),MoocTrialGate.claim(text),
                text.matches("(?s).*(?:本人|独立完成|独立作答|保证|原创|未经许可).*"),MoocTrialGate.extra(text),
                page.locator(MODALS).count(),submit(page).count(),MoocTrialGate.OK.matcher(text).find(),
                MoocTrialGate.BAD.matcher(text).find(),MoocTrialGate.partial(text),text.contains("已保存"),
                page.locator(BUTTONS).filter(new Locator.FilterOptions().setHasText(Pattern.compile("^\\s*开始(?:测验|答题|测试)\\s*$"))).count());
    }

    private void dialog(Dialog d) {
        String text=compact(d.message());
        boolean success=MoocTrialGate.OK.matcher(text).find();
        boolean allowed=clicked && !confirmedDialog && d.type().equals("confirm") && MoocTrialGate.mayConfirm(text);
        System.out.printf("TRIAL_DIALOG mayAccept=%b success=%b partial=%b danger=%b claim=%b%n",allowed,
                success,MoocTrialGate.partial(text),MoocTrialGate.extra(text),MoocTrialGate.claim(text));
        if (allowed) { authorizedNow(); confirmedDialog=true; d.accept(); }
        else if (clicked && success && d.type().equals("alert")) {successDialog=true;d.accept();}
        else {unknownDialog=true;d.dismiss();}
    }

    private Page enter(Page page,MoocQuizMetadata.Entry entry) {
        stage="preflight";
        authorizedNow();
        require(entry.target()==MoocQuizMetadata.Target.QUIZ && entry.deadline().isBefore(LocalDateTime.now(CLOCK)));
        var row=entry.row();
        String description=row.innerText();
        require(entry.target().matches(description.strip().lines().findFirst().orElseThrow()));
        MoocFirstCheck.inspect(page,entry);
        var button=MoocQuizMetadata.action(row,MoocTrialGate.OPEN);
        require(button.count()==1 && button.isEnabled() && button.isVisible() && row.innerText().equals(description));
        var before=page.context().pages();
        var previous=page.url();
        page.onDialog(this::dialog);
        stage="reserve";
        gate.reserveStart(description);
        stage="open";
        button.click(new Locator.ClickOptions().setTimeout(7000));
        page.waitForCondition(()->unknownDialog || page.context().pages().size()>before.size() || !page.url().equals(previous)
                || page.locator(MODALS).count()>0 || page.locator(RADIOS).count()>0,
                new Page.WaitForConditionOptions().setTimeout(15_000));
        var added=page.context().pages().stream().filter(p->!before.contains(p)).toList();
        require(added.size()<=1 && !unknownDialog);
        Page quiz=added.isEmpty()?page:added.getFirst();
        if (quiz!=page) quiz.onDialog(this::dialog);
        quiz.setDefaultTimeout(9000);
        try {
            quiz.waitForCondition(()->quiz.url().startsWith(MoocSession.HOME)
                    && (quiz.locator(RADIOS).count()==40 || quiz.locator(MODALS).count()>0),
                    new Page.WaitForConditionOptions().setTimeout(25_000));
        } catch(TimeoutError ignore) {}
        quiz.waitForTimeout(1000);
        report(quiz);
        return quiz;
    }

    private static boolean selectedQuiz(Page quiz) {
        String text=body(quiz);
        return target(text) && !MoocTrialGate.extra(text) && !MoocTrialGate.OK.matcher(text).find()
                && quiz.locator(RADIOS+":enabled").count()==40 && quiz.locator(MODALS).count()==0;
    }

    private boolean handIn(Page quiz, int expected, int checked, MoocReceiptWatch watch) {
        String text=body(quiz);
        var action=submit(quiz);
        require(action.count()==1 && action.isEnabled() && selectedQuiz(quiz));
        boolean statement=MoocTrialGate.claim(text) || quiz.locator(CHECKS).count()!=0;
        stage="submit-safety";
        authorizedNow();
        gate.reserveSubmit(expected,checked,statement,MoocTrialGate.extra(text)||unknownDialog);
        stage="submit";
        clicked=true;
        action.click(new Locator.ClickOptions().setTimeout(5000));
        pauseForReply(quiz);
        if (!successDialog && !quiz.isClosed() && !unknownDialog) {
            report(quiz);
            var dialogs=quiz.locator(MODALS);
            if (!confirmedDialog && dialogs.count()>0) {
                var modal=dialogs.first();
                String msg=compact(modal.innerText());
                System.out.printf("SUBMIT_MODAL valid=%b partial=%b blocked=%b claim=%b success=%b%n",
                        MoocTrialGate.mayConfirm(msg), MoocTrialGate.partial(msg),MoocTrialGate.BAD.matcher(msg).find(),
                        MoocTrialGate.claim(msg),MoocTrialGate.OK.matcher(msg).find());
                var yes=modal.locator(BUTTONS).filter(new Locator.FilterOptions().setHasText(MoocTrialGate.YES));
                if (MoocTrialGate.mayConfirm(msg) && yes.count()==1 && yes.isEnabled()
                        && modal.locator(CHECKS).count()==0 && target(body(quiz))) {
                    stage="submit-confirm";
                    authorizedNow();
                    confirmedDialog=true;
                    yes.click(new Locator.ClickOptions().setTimeout(5000));
                    pauseForReply(quiz);
                    if (!quiz.isClosed()) report(quiz);
                }
            }
        }
        stage="receipt";
        boolean ok=successDialog;
        if (!quiz.isClosed()) {
            var signal=watch.snapshot();
            System.out.printf("TRIAL_NOTICE positive=%b blocked=%b incomplete=%b network=%b%n",
                    signal.accepted(), signal.rejected(), signal.incomplete(), signal.network());
            // A toast by itself does not prove that the server persisted the answers.
            ok=(ok || (signal.accepted() && target(body(quiz)) && quiz.locator(RADIOS+":enabled").count()==0))
                    && !signal.disputed() && !unknownDialog;
        }
        if(ok) gate.confirmed();
        System.out.printf("SUBMISSION clicked=true confirmation=%b receipt=%b unknownDialog=%b%n",confirmedDialog,ok,unknownDialog);
        return ok;
    }

    private void pauseForReply(Page quiz) {
        try {
            quiz.waitForTimeout(800);
            quiz.waitForCondition(()->successDialog || unknownDialog || quiz.locator(MODALS).count()>0 ||
                    MoocTrialGate.OK.matcher(body(quiz)).find() || MoocTrialGate.BAD.matcher(body(quiz)).find()
                    || quiz.locator(RADIOS+":enabled").count()==0,
                    new Page.WaitForConditionOptions().setTimeout(8500));
        } catch (TimeoutError ignore) {}
    }

    private boolean attempt(Page page,MoocQuizMetadata.Entry entry) {
        Page quiz=enter(page,entry);
        try {
            stage="extract";
            require(selectedQuiz(quiz) && quiz.locator(RADIOS+":checked").count()==0 && !unknownDialog);
            var items=MoocFirstWeek.extract(quiz,false,false);
            require(!items.isEmpty() && items.size()<=10);
            stage="model";
            var answers=new MoocStudyTrial().firstWeek(items.stream().map(MoocFirstWeek.Item::question).toList());
            int expected=MoocTrialGate.count(answers);
            require(expected>0 && items.size()==answers.size());
            System.out.printf("TRIAL_RESPONSES eligible=%d selections=%d empty=%d%n",items.size(),expected,10-expected);
            stage="fill";
            authorizedNow();
            require(selectedQuiz(quiz) && !unknownDialog);
            int filled=MoocQuizForm.fill(quiz,items,answers);
            quiz.waitForTimeout(900);
            stage="verify";
            int checked=MoocQuizForm.verify(quiz,items,answers);
            System.out.printf("TRIAL_READBACK filled=%d checked=%d blank=%d%n",filled,checked,10-checked);
            require(filled==expected && checked==filled);
            report(quiz);
            try(var watch=new MoocReceiptWatch(quiz)) {
                return handIn(quiz,expected,checked,watch);
            }
        } catch (Exception e) {
            if(e instanceof StudyAssistant.Failure f) System.err.println("TRIAL_MODEL_STOP reason="+f.reason());
            try {if (!quiz.isClosed()) report(quiz);} catch(RuntimeException ignored) {}
            throw new IllegalStateException("Stopped",e);
        }
    }

    public static void main(String[] args) {
        var trial=new MoocFirstTrial();
        try {
            require(args.length==1 && args[0].equals("OneUnscoredAttempt"));
            authorizedNow();
            boolean success=MoocQuizMetadata.withFirstWeekReady(trial::attempt);
            if(!success) System.out.println("TRIAL_UNCONFIRMED doNotRetry=true");
        } catch(Exception|AssertionError e) {
            var reason=e.getCause()==null?e:e.getCause();
            var code=Pattern.compile("net::ERR_[A-Z_]{1,45}").matcher(String.valueOf(reason.getMessage()));
            System.err.printf("TRIAL_STOP stage=%s kind=%s submitAttempted=%b%n",trial.stage,
                    code.find()?code.group():reason.getClass().getSimpleName(),trial.clicked);
            System.exit(1);
        }
    }
}
