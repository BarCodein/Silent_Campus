import com.microsoft.playwright.Page;
import org.quietcampus.app.MoocStudyTrial;
import org.quietcampus.desktop.StudyAssistant;
import java.util.List;
import java.util.regex.Pattern;

/** Reads the first week once without starting it. Only a deidentified set enters the model. */
final class MoocFirstCheck {
    static boolean inspect(Page page, MoocQuizMetadata.Entry entry) {
        var row=entry.row();
        var count=MoocRead.COUNT.matcher(row.innerText().replaceAll("[\\s\\p{Z}]+",""));
        if(!count.find()) throw new IllegalStateException();
        System.out.printf("QUIZ_CHECK remaining=%d%n",Integer.parseInt(count.group(2))-Integer.parseInt(count.group(1)));
        for(var link:row.locator("a:visible,button:visible,[role=button]:visible,[role=link]:visible").all()) {
            String text=link.innerText().replaceAll("[\\s\\p{Z}]+","");
            String category=text.matches("(?:重新|继续|再次|前往|去|开始|进入|立即|参加|重做)?(?:本次)?(?:测试|答题|作答|测验|单元测试|练习|重做)(?:测验|测试|一次)?")
                    ?(text.equals("前往作答") ? "go" : "known"):"other";
            System.out.printf("QUIZ_LINK kind=%s review=%b enabled=%b start=%b retry=%b immediate=%b count=%d button=%b%n",
                    category,text.contains("查看"),link.isEnabled(),Pattern.compile("开始|进入|前往|参加|去").matcher(text).find(),
                    text.contains("重")||text.contains("再次"),text.contains("立即"),text.length(),
                    link.evaluate("e=>e.tagName==='BUTTON'"));
        }
        return true;
    }
    public static void main(String[] args) {
        String stage="target";
        try {
            if(args.length!=1||!args[0].equals("RealReview")) throw new IllegalArgumentException();
            stage="review";
            var items=MoocQuizMetadata.withFirstWeekReview(page->MoocFirstWeek.extract(page,true,false));
            if(items.isEmpty()) throw new IllegalStateException();
            stage="mirror";
            var first=items.getFirst().question();
            MoocReviewCopy.verifyLocal(new MoocReviewCopy.Question(first.prompt(),first.options(),false));
            stage="model";
            var answers=new MoocStudyTrial().firstWeek(items.stream().map(MoocFirstWeek.Item::question).toList());
            if(answers.stream().anyMatch(a->!a.matches("[A-D]?"))) throw new IllegalStateException();
            System.out.printf("MOOC_TRIAL_REVIEW eligible=%d choices=%d pending=%d realWrites=0%n",items.size(),
                    answers.stream().filter(s->!s.isEmpty()).count(),answers.stream().filter(String::isEmpty).count());
        } catch(Exception|AssertionError e) {
            String reason=e instanceof StudyAssistant.Failure f?f.reason().name():e.getClass().getSimpleName();
            System.err.println("MOOC_TRIAL_STOP stage="+stage+" reason="+reason);
            System.exit(1);
        }
    }
}
