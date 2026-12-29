import com.microsoft.playwright.*;
import com.microsoft.playwright.options.*;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;

/** Official web pages only. No links inside the learning log are opened. */
public class YuketangRead {
    static final String SITE="https://www.yuketang.cn/";
    static final Path PROFILE=Path.of(System.getenv("LOCALAPPDATA"),"QuietCampus","Yuketang-P0","Chrome");
    static String stage="launch";
    static Locator label(Page p,String s){
        return p.getByText(s,new Page.GetByTextOptions().setExact(true));
    }
    static void require(boolean condition){
        if(!condition) throw new IllegalStateException();
    }
    static void safe(Page p){
        require(p.url().startsWith(SITE) && !p.getByRole(AriaRole.DIALOG).first().isVisible());
        require(!p.getByText(Pattern.compile("正在上课|正在直播|进入课堂|立即签到|课堂进行中|正在授课|开始签到|去签到")).first().isVisible());
    }
    static List<String> scan(Playwright pw,String course){
        return scan(pw,course,page->{});
    }
    static List<String> scan(Playwright pw,String course,java.util.function.Consumer<Page> reader){
        boolean login=course==null;
        stage="launch";
        try(var ctx=pw.chromium().launchPersistentContext(PROFILE,
                new BrowserType.LaunchPersistentContextOptions().setChannel("chrome")
                    .setHeadless(!login).setAcceptDownloads(false).setViewportSize(1600,960)
                    .setLocale("zh-CN").setTimezoneId("Asia/Shanghai"))){
            var p=ctx.pages().isEmpty()?ctx.newPage():ctx.pages().getFirst();
            p.setDefaultTimeout(30000);
            stage="home";
            p.navigate(SITE+"web",new Page.NavigateOptions().setTimeout(60000)
                    .setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
            var student=p.getByRole(AriaRole.TAB,new Page.GetByRoleOptions().setName("我听的课").setExact(true));
            stage="session";
            if(login) System.out.println("Awaiting official sign-in");
            try {
                student.waitFor(new Locator.WaitForOptions().setTimeout(login?600000:30000));
            } catch(TimeoutError slow){
                if(login || !p.url().startsWith(SITE)) throw slow;
                var body=p.locator("body").innerText();
                boolean loginPage=body.contains("扫码登录")||body.contains("账号登录");
                System.out.println("loginPage="+loginPage+" emptyPage="+body.isBlank());
                if(loginPage) throw slow;
                p.reload(new Page.ReloadOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED).setTimeout(60000));
                student.waitFor(new Locator.WaitForOptions().setTimeout(60000));
            }
            require(p.url().startsWith(SITE));
            System.out.println("studentTab=true");
            if(login) return List.of();
            safe(p);
            stage="student";
            if(!"true".equals(student.getAttribute("aria-selected"))) student.click();
            p.waitForCondition(()->"true".equals(student.getAttribute("aria-selected")));
            var panel=p.getByRole(AriaRole.TABPANEL,new Page.GetByRoleOptions().setName("我听的课"));
            var title=panel.getByRole(AriaRole.HEADING,new Locator.GetByRoleOptions().setName(course).setExact(true));
            stage="course";
            title.waitFor();
            safe(p);
            require(title.count()==1);
            int initial=ctx.pages().size();
            String previous=p.url();
            title.click();
            stage="log-page";
            try {
                p.waitForCondition(()->ctx.pages().size()>initial || !p.url().equals(previous)
                        || label(p,"学习日志").first().isVisible(),
                        new Page.WaitForConditionOptions().setTimeout(9000));
            } catch(TimeoutError e) {
                safe(p);
                System.out.println("stillListed="+title.isVisible()+" classPage="+
                        p.getByRole(AriaRole.RADIOGROUP).count());
                if(!title.isVisible() || !student.isVisible()) throw e;
                title.click(new Locator.ClickOptions().setPosition(8,8));
                p.waitForCondition(()->ctx.pages().size()>initial || !p.url().equals(previous)
                        || p.getByRole(AriaRole.RADIOGROUP).count()>0);
            }
            boolean opened=ctx.pages().size()>initial;
            System.out.println("newCourseTab="+opened+" urlChanged="+!previous.equals(p.url()));
            var coursePage=opened?ctx.pages().getLast():p;
            stage="course-log";
            try {
                coursePage.getByRole(AriaRole.RADIOGROUP).first().waitFor(new Locator.WaitForOptions().setTimeout(35000));
            } catch(TimeoutError ex) {
                System.out.println("empty="+coursePage.locator("body").innerText().isBlank()+
                    " logLabel="+label(coursePage,"学习日志").count()+" dialogs="+coursePage.getByRole(AriaRole.DIALOG).count());
                throw ex;
            }
            List<String> result=readLogs(coursePage,course);
            safe(coursePage);
            reader.accept(coursePage);
            return result;
        }
    }
    static List<String> readLogs(Page p,String course){
            safe(p);
            require(p.getByRole(AriaRole.HEADING,new Page.GetByRoleOptions().setLevel(1))
                    .filter(new Locator.FilterOptions().setHasText(course)).count()==1);
            var heads=p.getByRole(AriaRole.HEADING,new Page.GetByRoleOptions().setLevel(2));
            var filter=p.getByRole(AriaRole.RADIOGROUP);
            stage="log-filter";
            filter.getByText("课堂",new Locator.GetByTextOptions().setExact(true)).click();
            stage="log-radio";
            p.waitForCondition(()->filter.ariaSnapshot().lines().anyMatch(line->line.contains("课堂")&&line.contains("[checked]")));
            stage="log-headings";
            heads.first().waitFor();
            stage="log-date";
            safe(p);
            // Tab panels may have hidden duplicates. Read only the accessibility tree.
            String view=p.locator("body").ariaSnapshot();
            var dates=Pattern.compile("\\b[0-1]?\\d-[0-3]?\\d\\s*周[一二三四五六日天]").matcher(view);
            var times=Pattern.compile("(?<!\\d)(?:[01]\\d|2[0-3]):[0-5]\\d(?!\\d)").matcher(view);
            var status=Pattern.compile("已签到|缺勤|迟到|请假|早退|未签到").matcher(view);
            List<String> rows=heads.all().stream().filter(Locator::isVisible).map(Locator::innerText)
                    .map(String::strip).filter(s->!s.isEmpty()).toList();
            require(!rows.isEmpty());
            System.out.printf("visibleLogHeadings=%d dateLabels=%d timeLabels=%d statusLabels=%d%n",
                    rows.size(),dates.results().count(),times.results().count(),status.results().count());
            return rows;
    }
    public static void main(String[] args){
        require(args.length==1&&!args[0].isBlank());
        try(var pw=Playwright.create()){
            if("--login".equals(args[0])) { scan(pw,null); return; }
            var a=scan(pw,args[0]);
            var b=scan(pw,args[0]);
            System.out.println("sameOrderedTitles="+a.equals(b));
        }catch(Exception ex){
            System.err.println("stage="+stage+" error="+ex.getClass().getSimpleName());
            System.exit(2);
        }
    }
}
