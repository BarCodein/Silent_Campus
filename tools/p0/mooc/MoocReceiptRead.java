import com.microsoft.playwright.Page;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Pattern;

/** Recheck the one attempted hand-in through the official list. No write, no navigation into a new attempt. */
final class MoocReceiptRead {
    private static final Pattern TIME=Pattern.compile("(?<!\\d)(\\d{4})[年/.-](\\d{1,2})[月/.-](\\d{1,2})日?\\s*(\\d{1,2})[:：](\\d{2})(?:[:：](\\d{2}))?(?!\\d)");
    private static final Pattern REVIEW=Pattern.compile("^\\s*查看(?:答卷|提交记录|答题记录|结果)?\\s*$");
    private static final Path MARKER=Path.of(".local/delivery/tasklab/one-week1-20261230/sent");

    static int recent(String text, LocalDateTime sent) {
        int found=0;
        var m=TIME.matcher(text);
        while(m.find()) {
            try {
                var time=LocalDateTime.of(Integer.parseInt(m.group(1)),Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(3)),Integer.parseInt(m.group(4)),Integer.parseInt(m.group(5)),
                    m.group(6)==null?0:Integer.parseInt(m.group(6)));
                if(!time.isBefore(sent.truncatedTo(ChronoUnit.MINUTES)) && !time.isAfter(sent.plusMinutes(2))) found++;
            } catch(DateTimeException invalid) { throw new IllegalStateException(); }
        }
        return found;
    }

    private static void history(String text,LocalDateTime sent,String section) {
        String compact=text.replaceAll("[\\s\\p{Z}]+","");
        System.out.printf("HISTORY section=%s rowsWithTime=%d times=%d nearSend=%d nearTimeOnly=%b priorHistory=%b "
                    +"lateRecord=%b drafted=%b recorded=%b failure=%b pending=%b%n",section,
                text.lines().filter(line->TIME.matcher(line).find()).count(),TIME.matcher(text).results().count(),
                recent(text,sent), compact.contains(String.format("%02d:%02d",sent.getHour(),sent.getMinute())),
                compact.matches("(?s).*(?:提交记录|提交时间|历史记录|提交历史|答题记录|测验历史|历史成绩).*"),
                compact.matches("(?s).*(?:无效提交|无效记录|过期提交|过期记录|截止后提交|逾期提交|非有效|超时提交).*"),
                compact.matches("(?s).*(?:草稿|继续作答|继续答题|已暂存|上次保存|上次作答).*"),
                compact.matches("(?s).*(?:提交成功|已提交|已交卷|交卷成功|您已完成).*"),
                MoocTrialGate.BAD.matcher(compact).find(),compact.matches("(?s).*(?:待提交|未提交|未作答|未完成).*"));
    }

    static boolean read(Page page,MoocQuizMetadata.Entry entry,LocalDateTime sent) {
        if(entry.target()!=MoocQuizMetadata.Target.QUIZ || !page.url().startsWith(MoocSession.HOME)) throw new IllegalStateException();
        var row=entry.row();
        String text=row.innerText();
        var count=MoocRead.COUNT.matcher(text.replaceAll("[\\s\\p{Z}]+",""));
        if(!count.find()) throw new IllegalStateException();
        int remaining=Integer.parseInt(count.group(2))-Integer.parseInt(count.group(1));
        var links=MoocQuizMetadata.action(row,REVIEW);
        System.out.printf("VERIFY_ENTRY remaining=%d viewLinks=%d%n",remaining,links.count());
        history(text,sent,"list");
        for(int i=0; i<links.count(); i++) {
            var link=links.nth(i);
            var block=link.locator("xpath=..");
            for(int level=0;level<5;level++) {
                if(block.count()!=1 || block.locator("a:visible,button:visible,[role=button]:visible").count()>1) break;
                String snapshot=block.innerText();
                if(TIME.matcher(snapshot).find()) {
                    history(snapshot,sent,"record");
                    break;
                }
                block=block.locator("xpath=..");
            }
        }
        return links.count()==1;
    }

    public static void main(String[] args) {
        try {
            if(args.length!=0 || !Files.isRegularFile(MARKER)) throw new IllegalStateException();
            LocalDateTime sent=LocalDateTime.ofInstant(Files.getLastModifiedTime(MARKER).toInstant(),ZoneId.of("Asia/Shanghai"));
            boolean unique=MoocQuizMetadata.withFirstWeekReady((p,entry)->read(p,entry,sent));
            if(unique) MoocQuizMetadata.withFirstWeekReview(page->{
                String text=page.locator("body").innerText();
                if(!text.replaceAll("\\s+","").matches("(?s).*第[一1]周单元测[试验].*")) throw new IllegalStateException();
                history(text,sent,"review");
                System.out.printf("VERIFY_REVIEW disabled=%d radio=%d%n",page.locator("input[type=radio]:visible:disabled").count(),
                        page.locator("input[type=radio]:visible").count());
                return true;
            });
        } catch(Exception e) {
            System.err.println("VERIFY_ERROR reason="+e.getClass().getSimpleName());
            System.exit(1);
        }
    }
}
