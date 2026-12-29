import com.microsoft.playwright.*;
import com.microsoft.playwright.options.*;
import java.nio.file.*;
import java.util.*;

/** Dedicated Chrome directory. Never import, print or export browser credentials. */
final class MoocSession {
    static final String HOME = "https://www.icourse163.org/";
    static final Path PROFILE = Path.of(System.getenv("LOCALAPPDATA"),"QuietCampus","MOOC-P0","Chrome");
    static BrowserContext open(Playwright pw, boolean visible) {
        return pw.chromium().launchPersistentContext(PROFILE,
            new BrowserType.LaunchPersistentContextOptions().setChannel("chrome")
                .setHeadless(!visible).setAcceptDownloads(false).setLocale("zh-CN")
                .setTimezoneId("Asia/Shanghai").setViewportSize(1400,900));
    }
    static Locator text(Page p, String label) {
        return p.getByText(label,new Page.GetByTextOptions().setExact(true));
    }
    static Page home(BrowserContext ctx) {
        var p = ctx.pages().isEmpty() ? ctx.newPage() : ctx.pages().getFirst();
        p.setDefaultTimeout(20000);
        p.navigate(HOME,new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED)
                .setTimeout(45000));
        return p;
    }
    static Locator courses(Page p) {
        return p.getByRole(AriaRole.BUTTON,new Page.GetByRoleOptions().setName("我的课程").setExact(true));
    }
    static boolean signedIn(Page p) {
        return courses(p).isVisible() || p.getByRole(AriaRole.LINK,
                new Page.GetByRoleOptions().setName("个人中心").setExact(true)).isVisible();
    }
    static boolean loginVisible(Page p) {
        return text(p,"登录 | 注册").first().isVisible() ||
                p.getByRole(AriaRole.BUTTON,new Page.GetByRoleOptions().setName("登录/注册")).isVisible();
    }
    public static void main(String[] args) {
        String stage="launch";
        try (Playwright pw=Playwright.create(); BrowserContext ctx=open(pw,true)) {
            stage="homepage";
            var p=home(ctx);
            p.waitForCondition(()->signedIn(p)||loginVisible(p),new Page.WaitForConditionOptions().setTimeout(45000));
            if(!signedIn(p)){
                stage="manualLogin";
                var link = text(p,"登录 | 注册").first();
                if(link.isVisible()) link.click();
                else p.getByRole(AriaRole.BUTTON,new Page.GetByRoleOptions().setName("登录/注册")).click();
                System.out.println("READY official login, awaiting user");
                p.waitForCondition(()->ctx.pages().stream().anyMatch(t->
                        t.url().startsWith(HOME) && signedIn(t)),
                        new Page.WaitForConditionOptions().setTimeout(600000));
            }
            System.out.println("signedIn=true");
        } catch(Exception e) {
            System.err.println("login stage="+stage+" error="+e.getClass().getSimpleName());
            System.exit(2);
        }
    }
}
