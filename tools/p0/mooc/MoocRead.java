import com.microsoft.playwright.*;
import com.microsoft.playwright.options.AriaRole;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.regex.*;

/** P0 read-only test of one course. Only navigation and "expand details" are allowed. */
public class MoocRead {
    static final Pattern DATE=Pattern.compile("截止时间[：:\\s]+(\\d{4}/\\d{2}/\\d{2} \\d{2}:\\d{2})");
    static final Pattern COUNT=Pattern.compile("有效提交次数\\s*(\\d+)\\s*/\\s*(\\d+)");
    static final DateTimeFormatter FORMAT=DateTimeFormatter.ofPattern("uuuu/MM/dd HH:mm")
            .withResolverStyle(ResolverStyle.STRICT);
    record Task(String kind,LocalDateTime due,LocalDateTime review,String attempts,String phase) {}
    static void phases(Page t,Map<String,Task> map) {
        stage="courseware";
        role(t,AriaRole.LINK,"课件").click();
        var weekPattern=Pattern.compile("^第[一二三四五六七八九十百0-9]+周$");
        var weeks=t.getByText(weekPattern);
        weeks.first().waitFor();
        var labels=weeks.allInnerTexts().stream().map(String::strip).distinct().toList();
        var allLinks=t.getByRole(AriaRole.LINK);
        System.out.println("weekLabels="+labels.size());
        for(String week:labels){
            var names=map.keySet().stream().filter(k->k.startsWith(week)).toList();
            if(names.isEmpty()) continue;
            var links=allLinks.filter(new Locator.FilterOptions().setHasText(week))
                    .filter(new Locator.FilterOptions().setHasText("截止时间"));
            if(links.count()==0 && MoocSession.text(t,week).count()==1)
                MoocSession.text(t,week).click();
            try {
                t.waitForCondition(()->links.count()>=names.size(),new Page.WaitForConditionOptions().setTimeout(3500));
            } catch(TimeoutError ignored){
                System.out.println("visibleMatches="+links.count()+" labels="+MoocSession.text(t,week).count());
            }
            List<String> texts=links.allInnerTexts();
            for(String name:names){
                Task task=map.get(name);
                var hits=texts.stream().filter(s->s.contains(name)).toList();
                if(hits.size()!=1) {System.out.println("nameHits="+hits.size()); continue;}
                String text=hits.getFirst();
                if(!times(text).contains(task.due)) {System.out.println("deadlineUnconfirmed"); continue;}
                String phase=text.contains("已完成")?"done":text.contains("提交阶段")?"open":"?";
                map.put(name,new Task(task.kind,task.due,task.review,task.attempts,phase));
            }
        }
        System.out.printf("phaseDone=%d phaseOpen=%d phaseUnknown=%d%n",
                map.values().stream().filter(v->v.phase.equals("done")).count(),
                map.values().stream().filter(v->v.phase.equals("open")).count(),
                map.values().stream().filter(v->v.phase.equals("?")).count());
    }
    static String stage="launch";
    static void require(boolean passed) {
        if(!passed) throw new IllegalStateException("unverified page");
    }
    static List<LocalDateTime> times(String text) {
        return DATE.matcher(text).results().map(m->LocalDateTime.parse(m.group(1),FORMAT))
                .distinct().toList();
    }
    static Locator role(Page page,AriaRole role,String name) {
        return page.getByRole(role,new Page.GetByRoleOptions().setName(name).setExact(true));
    }
    static Map<String,Task> scan(BrowserContext ctx,String title){
        stage="home";
        var p=MoocSession.home(ctx);
        stage="session";
        p.waitForCondition(()->MoocSession.signedIn(p)||MoocSession.loginVisible(p),
                new Page.WaitForConditionOptions().setTimeout(50000));
        if(!MoocSession.signedIn(p)){
            try {MoocSession.courses(p).waitFor(new Locator.WaitForOptions().setTimeout(6500));}
            catch(TimeoutError ex){throw new IllegalStateException("login required");}
        }
        stage="courses-button";
        System.out.println("loggedIn=true coursesButton="+MoocSession.courses(p).isVisible());
        if(MoocSession.courses(p).isVisible()) MoocSession.courses(p).click();
        else role(p,AriaRole.LINK,"个人中心").click();
        stage="course-center";
        p.waitForCondition(()->ctx.pages().stream().anyMatch(x->x.url().startsWith(MoocSession.HOME)
                && x.getByText(Pattern.compile("MOOC课程")).first().isVisible()),
                new Page.WaitForConditionOptions().setTimeout(40000));
        var center=ctx.pages().stream().filter(x->x.url().startsWith(MoocSession.HOME)
                && x.getByText(Pattern.compile("MOOC课程")).first().isVisible()).findFirst().orElseThrow();
        stage="course-title";
        var course=MoocSession.text(center,title);
        System.out.println("center=true");
        center.waitForCondition(()->course.count()>0 || center.getByText(Pattern.compile("学期结束")).count()>0);
        System.out.println("titleMatches="+course.count()+" inProgress="+center.getByText(Pattern.compile("学期结束")).count());
        course.waitFor();
        require(course.count()==1);
        stage="courseTab";
        var t=ctx.waitForPage(()->course.click());
        t.setDefaultTimeout(40000);
        stage="navigation";
        var nav=role(t,AriaRole.LINK,"测验与作业");
        nav.waitFor();
        require(t.url().startsWith(MoocSession.HOME));
        nav.click();
        stage="list";
        role(t,AriaRole.HEADING,"测验与作业").waitFor();
        var articles=t.getByRole(AriaRole.ARTICLE);
        articles.first().waitFor();
        int n=articles.count();
        System.out.println("articles="+n);
        require(n>0 && n<=80);
        var map=new LinkedHashMap<String,Task>();
        var titles=new ArrayList<String>();
        for(int i=0;i<n;i++) titles.add(articles.nth(i).innerText().strip().lines().findFirst().orElseThrow());
        require(new HashSet<>(titles).size()==n);
        System.out.println("uniqueTitles="+titles.size());
        for(int i=0;i<n;i++){
            stage="expand-"+(i+1);
            var item=articles.nth(i);
            String heading=item.innerText().trim().lines().findFirst().orElseThrow().trim();
            boolean quiz=heading.matches(".*(测验|测试).*");
            require(quiz || heading.contains("作业"));
            var expand=item.getByRole(AriaRole.BUTTON,
                    new Locator.GetByRoleOptions().setName("展开详情").setExact(true));
            require(heading.equals(titles.get(i)));
            var header=item.getByRole(AriaRole.BUTTON).filter(new Locator.FilterOptions().setHasText("截止时间"));
            if(expand.count()==1){
                if(header.count()==1 && header.innerText().contains(heading))
                    header.click(new Locator.ClickOptions().setTimeout(6500));
                else expand.click();
                try {
                    expand.waitFor(new Locator.WaitForOptions().setState(com.microsoft.playwright.options.WaitForSelectorState.HIDDEN).setTimeout(2500));
                } catch (TimeoutError ex) {
                    if(expand.count()==1 && item.innerText().lines().count()<=2){
                        System.out.println("retry-expand="+(i+1));
                        expand.press("Enter");
                    }
                }
            }
            stage="metadata-"+(i+1);
            try {
                t.waitForCondition(()->{
                    String s=item.innerText();
                    return !s.contains("正在读取") && (quiz ?
                        COUNT.matcher(s).find() || s.matches("(?s).*(已结束|查看提交|测验已关闭|查看答卷|查看解析|已完成|测验已截止).*")
                        : s.contains("作业提交阶段") && (!s.contains("学生互评") || times(s).size()>=2));
                },new Page.WaitForConditionOptions().setTimeout(8000));
            } catch(TimeoutError e){
                String s=item.innerText();
                System.out.printf("index=%d quiz=%b dueFields=%d counterLabel=%b loading=%b details=%b%n",
                        i+1,quiz,times(s).size(),s.contains("有效提交次数"),s.contains("正在读取"),
                        s.contains("测验说明")||s.contains("作业说明"));
                throw e;
            }
            String body=item.innerText();
            var dates=times(body);
            require(!dates.isEmpty() && dates.size()<=2);
            var matcher=COUNT.matcher(body);
            String count=matcher.find()?matcher.group(1)+"/"+matcher.group(2):"?";
            var result=new Task(quiz?"quiz":"homework",dates.getFirst(),
                    dates.size()==2?dates.getLast():null,count,"?");
            require(map.putIfAbsent(heading,result)==null);
        }
        require(articles.count()==n);
        phases(t,map);
        return map;
    }
    public static void main(String[] args){
        if(args.length!=1 || args[0].isBlank()) throw new IllegalArgumentException("course title required");
        try(Playwright pw=Playwright.create()){
            Map<String,Task> previous=null;
            for(int round=1;round<=2;round++){
                stage="launch";
                Map<String,Task> current;
                try(BrowserContext ctx=MoocSession.open(pw,false)){
                    current=scan(ctx,args[0]);
                }
                var rows=current.values();
                System.out.printf("headless=%d tasks=%d quiz=%d homework=%d reviewDeadlines=%d zeroAttempts=%d unknownQuizCounts=%d%n",
                        round,rows.size(),rows.stream().filter(x->x.kind.equals("quiz")).count(),
                        rows.stream().filter(x->x.kind.equals("homework")).count(),
                        rows.stream().filter(x->x.review!=null).count(),
                        rows.stream().filter(x->x.attempts.startsWith("0/")).count(),
                        rows.stream().filter(x->x.kind.equals("quiz") && x.attempts.equals("?")).count());
                if(previous!=null){
                    int same=0,added=0;
                    for(var entry:current.entrySet()){
                        if(!previous.containsKey(entry.getKey())) added++;
                        else if(entry.getValue().equals(previous.get(entry.getKey()))) same++;
                    }
                    System.out.printf("same=%d added=%d changed=%d missing=%d%n",same,added,
                            current.size()-same-added,previous.size()-current.size()+added);
                }
                previous=current;
            }
        }catch(Exception ex){
            System.err.println("read stage="+stage+" error="+ex.getClass().getSimpleName());
            System.exit(2);
        }
    }
}
