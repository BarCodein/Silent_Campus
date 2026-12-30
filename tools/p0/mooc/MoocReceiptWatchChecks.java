import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ServiceWorkerPolicy;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Exercise short-lived notifications on a self-contained, offline page. */
final class MoocReceiptWatchChecks {
    private static int checks;
    private static void check(boolean ok) {
        if(!ok) throw new AssertionError("check="+checks);
        checks++;
    }
    private static void flash(Page page, String contents) {
        page.evaluate("message=>{document.querySelector('#toast').textContent=message;}",contents);
        page.evaluate("()=>{document.querySelector('#toast').textContent='';}");
    }

    public static void main(String[] args) {
        if(args.length!=0) throw new IllegalArgumentException();
        var requests=new AtomicInteger();
        try(var pw=Playwright.create();
            var browser=pw.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome").setHeadless(true)
                    .setArgs(List.of("--disable-sync","--disable-background-networking","--host-resolver-rules=MAP * ~NOTFOUND")));
            var context=browser.newContext(new Browser.NewContextOptions().setOffline(true)
                    .setServiceWorkers(ServiceWorkerPolicy.BLOCK).setAcceptDownloads(false))) {
            context.route("**/*",r->r.abort());
            context.onRequest(r->requests.incrementAndGet());
            var page=context.newPage();
            page.setContent("<div role=status>提交成功</div><div class=j-richTxt><p role=alert></p></div>"
                    +"<div role=alert id=toast></div><span id=hidden aria-live=polite hidden></span>");
            var none=new MoocReceiptWatch.Signals(false,false,false,false);
            try(var watch=new MoocReceiptWatch(page)) {
                check(watch.snapshot().equals(none));
                page.evaluate("()=>document.querySelector('.j-richTxt p').textContent='提交成功'");
                page.evaluate("()=>document.querySelector('#hidden').textContent='提交失败'");
                check(watch.snapshot().equals(none));
                for(String s:List.of("确定提交吗？","已保存草稿","是否交卷","可能提交成功","有 4 题未答，确定提交？")) {
                    flash(page,s);
                    check(watch.snapshot().equals(none));
                }
                flash(page,"测验提交成功！");
                check(watch.snapshot().accepted() && !watch.snapshot().disputed());
                flash(page,"网络异常");
                check(watch.snapshot().network() && watch.snapshot().disputed());
            }
            try(var watch=new MoocReceiptWatch(page)) {
                check(watch.snapshot().equals(none));
                flash(page,"未提交成功");
                check(!watch.snapshot().accepted() && watch.snapshot().rejected());
                flash(page,"请答完全部题目后再提交");
                check(watch.snapshot().incomplete() && watch.snapshot().disputed());
            }
            check(page.url().equals("about:blank") && requests.get()==0);
            System.out.println("MOOC_RECEIPT_WATCH_OK checks="+checks+" requests=0");
        }
    }
}
