import com.microsoft.playwright.*;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Rehearse the list observer against an isolated page, including a transient QR and a stale tab. */
final class YuketangWatchReplay {
    private static final String COURSE = "模拟课程";
    private static final String GROUP = "模拟班级";
    private static final String PAGE = """
            <button role="tab" aria-selected="false" onclick="this.setAttribute('aria-selected','true');
                document.querySelector('section').hidden=false;">我听的课</button>
            <section role="tabpanel" aria-label="我听的课" hidden>
              <article><h1>模拟课程</h1><span>模拟班级</span>
                <button id="entry" hidden onclick="document.body.dataset.entered='yes'">进入课堂</button>
              </article>
            </section>
            """;

    public static void main(String[] args) throws InterruptedException {
        boolean realtime = args.length == 1 && "--realtime".equals(args[0]);
        if (!realtime && args.length != 0) throw new IllegalArgumentException("Optional --realtime only");
        var calls = new AtomicInteger();
        var attempts = new AtomicInteger();
        var samples = new ArrayList<YuketangWatch.Sample>();
        try (var pw = Playwright.create();
             var browser = pw.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome").setHeadless(true));
             var context = browser.newContext(new Browser.NewContextOptions().setOffline(true)
                     .setAcceptDownloads(false).setServiceWorkers(ServiceWorkerPolicy.BLOCK))) {
            context.onRequest(request -> calls.incrementAndGet());
            var page = context.newPage();
            page.setDefaultTimeout(5000);
            var tick = new AtomicLong(System.nanoTime());
            long start = tick.get();
            long stop = start + Duration.ofMinutes(13).toNanos();
            var result = YuketangWatch.run(start, stop, realtime ? System::nanoTime : tick::get,
                    realtime ? Thread::sleep : delay -> tick.addAndGet(delay.toNanos()), (navigate, deadline) -> {
                        if (!navigate) {
                            if (attempts.get() == 2) throw new AssertionError("Read stale page after network change");
                            if (!realtime && attempts.get() == 5) page.evaluate("document.querySelector('#entry').hidden=false");
                            return YuketangWatch.observePanel(page, COURSE, page.url().equals("about:blank"));
                        }
                        int load = attempts.incrementAndGet();
                        if (load == 2) {
                            page.evaluate("document.querySelector('#entry').hidden=false");
                            throw new YuketangWatch.RetryNavigation();
                        }
                        if (load == 1) {
                            page.setContent("<p>请扫码登录</p>");
                            page.evaluate("([delay, html]) => {setTimeout(()=>document.body.innerHTML=html,delay)}",
                                    java.util.List.of(realtime ? 20000 : 180, PAGE));
                        } else {
                            page.setContent(PAGE);
                        }
                        if (load == 5 && realtime) {
                            page.evaluate("setTimeout(()=>document.querySelector('#entry').hidden=false,35000)");
                        }
                        return YuketangWatch.awaitStudent(page, COURSE, deadline, () -> page.url().equals("about:blank"));
                    }, s -> {
                        samples.add(s);
                        if (realtime) System.out.println(s);
                    });
            if (result.navigations() != 5 || samples.isEmpty()
                    || samples.getLast().signal() != YuketangWatch.Signal.POSSIBLE_LIVE
                    || result.counts().getOrDefault(YuketangWatch.Signal.UNKNOWN, 0) != 1
                    || result.counts().getOrDefault(YuketangWatch.Signal.CLEAR, 0) < 12
                    || samples.getLast().navigate()
                    || YuketangWatch.scope(page, COURSE, GROUP) != YuketangWatch.Scope.TARGET_CARD
                    || page.locator("[data-entered]").count() != 0 || calls.get() != 0 || context.pages().size() != 1) {
                throw new AssertionError(result);
            }
            System.out.printf("watchReplay realtime=%s seconds=%d navigations=%d samples=%d requests=%d PASS%n",
                    realtime, samples.getLast().elapsedSeconds(), result.navigations(), samples.size(), calls.get());
        }
    }
}
