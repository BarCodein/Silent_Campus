import com.microsoft.playwright.*;
import com.microsoft.playwright.options.*;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;

/** Observe the official student list only. One tab click per load; never open a lesson. */
public final class YuketangWatch {
    enum Signal { CLEAR, POSSIBLE_LIVE, LOGIN, BLOCKED, UNKNOWN }
    private static final Pattern LIVE=Pattern.compile(
            "正在上课|正在直播|正在授课|上课中|课程进行中|课堂进行中|进入课堂|加入课堂|立即签到|去签到|开始签到");
    static Signal classify(boolean official, boolean login, boolean dialog, boolean selected,
                           int visibleMatches, String visiblePanel) {
        if (!official) return Signal.BLOCKED;
        if (login) return Signal.LOGIN;
        if (dialog) return Signal.BLOCKED;
        if (!selected || visibleMatches!=1 || visiblePanel.isBlank()) return Signal.UNKNOWN;
        return LIVE.matcher(visiblePanel).find() ? Signal.POSSIBLE_LIVE : Signal.CLEAR;
    }
    static boolean official(Page p) { return p.url().startsWith(YuketangRead.SITE); }
    static boolean dialog(Page p) {
        return p.getByRole(AriaRole.DIALOG).all().stream().anyMatch(Locator::isVisible);
    }
    static boolean login(Page p) {
        return p.getByText(Pattern.compile("扫码登录|账号登录|登录已失效|请重新登录"))
                .all().stream().anyMatch(Locator::isVisible);
    }
    static Locator student(Page p) {
        return p.getByRole(AriaRole.TAB,new Page.GetByRoleOptions().setName("我听的课").setExact(true));
    }
    static Locator panel(Page p) {
        return p.getByRole(AriaRole.TABPANEL,new Page.GetByRoleOptions().setName("我听的课"));
    }
    static Locator title(Page p,String course) {
        return panel(p).getByRole(AriaRole.HEADING,new Locator.GetByRoleOptions().setName(course).setExact(true));
    }
    static boolean selected(Page p) {
        var tab=student(p);
        return tab.count()==1 && "true".equals(tab.getAttribute("aria-selected"));
    }
    static Signal observe(Page p,String course) {
        return observePanel(p,course,official(p));
    }
    static Signal observePanel(Page p,String course,boolean onOfficialPage) {
        if (!onOfficialPage) return Signal.BLOCKED;
        if (login(p)) return Signal.LOGIN;
        if (dialog(p)) return Signal.BLOCKED;
        if (!selected(p) || panel(p).count()!=1 || !panel(p).isVisible()) return Signal.UNKNOWN;
        return classify(true,false,false,true,title(p,course).count(),panel(p).innerText());
    }
    static Signal refresh(Page p,String course) {
        p.navigate(YuketangRead.SITE+"web",new Page.NavigateOptions()
                .setWaitUntil(WaitUntilState.DOMCONTENTLOADED).setTimeout(40000));
        // The official /web entry may briefly show its QR form before the session is restored.
        try {
            p.waitForCondition(()->student(p).count()>0 || dialog(p) || !official(p),
                    new Page.WaitForConditionOptions().setTimeout(45000));
        } catch (TimeoutError loading) {
            return observe(p,course);
        }
        if(!official(p) || login(p) || dialog(p)) return observe(p,course);
        if(!selected(p)) student(p).click();
        p.waitForCondition(()->selected(p) && title(p,course).count()>0 || login(p) || dialog(p));
        return observe(p,course);
    }
    public static void main(String[] args) throws InterruptedException {
        if(args.length!=2 || args[0].isBlank()) throw new IllegalArgumentException("course, seconds");
        int seconds=Integer.parseInt(args[1]);
        if(seconds<1 || seconds>900) throw new IllegalArgumentException("1 to 900 seconds");
        long start=System.nanoTime(), stop=start+Duration.ofSeconds(seconds).toNanos();
        var counts=new EnumMap<Signal,Integer>(Signal.class);
        int refreshes=0;
        try(Playwright pw=Playwright.create();var ctx=pw.chromium().launchPersistentContext(
                YuketangRead.PROFILE,new BrowserType.LaunchPersistentContextOptions().setChannel("chrome")
                .setHeadless(true).setAcceptDownloads(false).setLocale("zh-CN")
                .setTimezoneId("Asia/Shanghai").setViewportSize(1600,960))){
            var page=ctx.pages().isEmpty()?ctx.newPage():ctx.pages().getFirst();
            page.setDefaultTimeout(25000);
            long nextRefresh=start;
            while(System.nanoTime()<stop){
                boolean navigate=System.nanoTime()>=nextRefresh &&
                        (refreshes==0 || stop-System.nanoTime()>Duration.ofSeconds(70).toNanos());
                Signal s;
                try{
                    if(navigate){
                        refreshes++;
                        nextRefresh=System.nanoTime()+Duration.ofMinutes(3).toNanos();
                        s=refresh(page,args[0]);
                    } else s=observe(page,args[0]);
                }catch(TimeoutError e){s=Signal.UNKNOWN;}
                counts.merge(s,1,Integer::sum);
                System.out.printf("t=%ds navigation=%s signal=%s%n",
                        Duration.ofNanos(System.nanoTime()-start).toSeconds(),navigate,s);
                if(s==Signal.POSSIBLE_LIVE || s==Signal.LOGIN || s==Signal.BLOCKED) break;
                long remaining=stop-System.nanoTime();
                if(remaining>0) Thread.sleep(Duration.ofNanos(Math.min(remaining,Duration.ofSeconds(30).toNanos())));
            }
            System.out.printf("navigations=%d observations=%s%n",refreshes,counts);
        }catch(Exception e){
            System.err.println("watch stopped: "+e.getClass().getSimpleName());
            System.exit(2);
        }
    }
}
