import com.microsoft.playwright.*;
import com.microsoft.playwright.options.*;
import java.time.Duration;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/** Observe the official student list only. One tab click per load; never open a lesson. */
public final class YuketangWatch {
    enum Signal { CLEAR, POSSIBLE_LIVE, LOGIN, BLOCKED, UNKNOWN }
    enum Scope { TARGET_CARD, UNRESOLVED }
    private enum Prompt { NONE, SIGN_IN_FORM, EXPIRED, BLOCKED }
    private static final Pattern EXPIRED = Pattern.compile("登录已失效|请重新登录");
    private static final Pattern SIGN_IN = Pattern.compile("扫码登录|账号登录");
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
    private static Prompt prompt(Page p) {
        if (p.getByRole(AriaRole.ALERTDIALOG).all().stream().anyMatch(Locator::isVisible)) {
            return Prompt.BLOCKED;
        }
        var dialogs = p.getByRole(AriaRole.DIALOG).all().stream().filter(Locator::isVisible).toList();
        if (dialogs.size() > 1) return Prompt.BLOCKED;
        if (!dialogs.isEmpty()) {
            var text = dialogs.getFirst().innerText(new Locator.InnerTextOptions().setTimeout(500));
            if (EXPIRED.matcher(text).find()) return Prompt.EXPIRED;
            return SIGN_IN.matcher(text).find() ? Prompt.SIGN_IN_FORM : Prompt.BLOCKED;
        }
        if (p.getByText(EXPIRED).all().stream().anyMatch(Locator::isVisible)) return Prompt.EXPIRED;
        return p.getByText(SIGN_IN).all().stream().anyMatch(Locator::isVisible)
                ? Prompt.SIGN_IN_FORM : Prompt.NONE;
    }

    private static boolean settled(Page p) {
        return switch (prompt(p)) {
            case EXPIRED, BLOCKED -> true;
            case SIGN_IN_FORM -> false;
            case NONE -> student(p).count() > 0;
        };
    }
    static boolean hasPrompt(Page p) {
        return prompt(p) != Prompt.NONE;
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
        var gate = prompt(p);
        if (gate == Prompt.BLOCKED) return Signal.BLOCKED;
        if (gate != Prompt.NONE) return Signal.LOGIN;
        if (!selected(p) || panel(p).count()!=1 || !panel(p).isVisible()) return Signal.UNKNOWN;
        return classify(true,false,false,true,title(p,course).count(),panel(p).innerText());
    }
    // A matching panel is only a warning. Require a single structurally bounded, visible card
    // with the expected group and a separate status or button before reporting a scoped hint.
    static Scope scope(Page p, String course, String group) {
        if (group == null || group.isBlank() || hasPrompt(p) || !selected(p)
                || panel(p).count() != 1 || title(p,course).count() != 1) return Scope.UNRESOLVED;
        var card = title(p,course).locator("xpath=ancestor::*[self::article or self::li or @role='listitem'][1]");
        if (card.count() != 1 || !card.isVisible() || card.getByRole(AriaRole.HEADING).count() != 1) {
            return Scope.UNRESOLVED;
        }
        var groupText = card.getByText(group, new Locator.GetByTextOptions().setExact(true));
        var live = card.getByText(Pattern.compile("^(?:" + LIVE.pattern() + ")$"));
        return groupText.count() == 1 && groupText.isVisible() && live.count() == 1 && live.isVisible()
                ? Scope.TARGET_CARD : Scope.UNRESOLVED;
    }
    static boolean shouldNavigate(int refreshes, long remainingNanos, boolean due) {
        return due && remainingNanos > 0 && (refreshes == 0 || remainingNanos > Duration.ofSeconds(70).toNanos());
    }
    static double budget(long stop, long maxMillis) {
        long remaining = Duration.ofNanos(stop - System.nanoTime()).toMillis();
        if (remaining < 1) throw new TimeoutError("Observation window ended");
        return Math.min(maxMillis, remaining);
    }
    static Signal refresh(Page p,String course,long stop) {
        try {
            p.navigate(YuketangRead.SITE+"web",new Page.NavigateOptions()
                    .setWaitUntil(WaitUntilState.DOMCONTENTLOADED).setTimeout(budget(stop,40000)));
        } catch (PlaywrightException error) {
            if (error instanceof TimeoutError || transientFailure(error.getMessage())) {
                throw new RetryNavigation();
            }
            throw error;
        }
        return awaitStudent(p, course, stop, () -> official(p));
    }
    static boolean transientFailure(String message) {
        return message != null && Pattern.compile(
                "net::ERR_(?:INTERNET_DISCONNECTED|NETWORK_CHANGED|CONNECTION_RESET|CONNECTION_TIMED_OUT|NAME_NOT_RESOLVED)\\b")
                .matcher(message).find();
    }
    static Signal awaitStudent(Page p,String course,long stop,BooleanSupplier trusted) {
        // The official /web entry may briefly show its QR form before the session is restored.
        try {
            double limit=budget(stop,45000);
            p.waitForCondition(()->!trusted.getAsBoolean() || settled(p),
                    new Page.WaitForConditionOptions().setTimeout(limit));
        } catch (TimeoutError loading) {
            if (System.nanoTime() >= stop || stop - System.nanoTime() < Duration.ofMillis(50).toNanos()) {
                return Signal.UNKNOWN;
            }
            return observePanel(p,course,trusted.getAsBoolean());
        }
        if(!trusted.getAsBoolean()) return Signal.BLOCKED;
        var gate = prompt(p);
        if (gate == Prompt.BLOCKED) return Signal.BLOCKED;
        if (gate != Prompt.NONE) return Signal.LOGIN;
        if(student(p).count()!=1) return Signal.UNKNOWN;
        if(!selected(p)) student(p).click(new Locator.ClickOptions().setTimeout(budget(stop,25000)));
        p.waitForCondition(()->!trusted.getAsBoolean() || hasPrompt(p)
                        || selected(p) && title(p,course).count()>0,
                new Page.WaitForConditionOptions().setTimeout(budget(stop,25000)));
        return observePanel(p,course,trusted.getAsBoolean());
    }

    static final class RetryNavigation extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }
    interface Probe { Signal sample(boolean navigate, long stop); }
    interface Pause { void sleep(Duration delay) throws InterruptedException; }
    record Sample(long elapsedSeconds, boolean navigate, Signal signal) {}
    record Summary(int navigations, Map<Signal,Integer> counts) {}

    /** A failed navigation can leave the old page visible. Never inspect it until the next load. */
    static Summary run(long start, long stop, LongSupplier clock, Pause pause, Probe probe,
                       Consumer<Sample> report) throws InterruptedException {
        long nextRefresh = start;
        int navigations = 0;
        boolean needsReload = false;
        var counts = new EnumMap<Signal,Integer>(Signal.class);
        while (true) {
            if (Thread.interrupted()) throw new InterruptedException("Observation cancelled");
            long now = clock.getAsLong();
            if (stop - now <= 0) break;
            boolean navigate = shouldNavigate(navigations, stop - now, now - nextRefresh >= 0);
            Signal signal;
            try {
                if (navigate) {
                    navigations++;
                    nextRefresh = now + Duration.ofMinutes(3).toNanos();
                    needsReload = false;
                }
                signal = needsReload ? Signal.UNKNOWN : probe.sample(navigate, stop);
            } catch (RetryNavigation interruptedLoad) {
                needsReload = true;
                nextRefresh = clock.getAsLong() + Duration.ofSeconds(30).toNanos();
                signal = Signal.UNKNOWN;
            } catch (TimeoutError timeout) {
                signal = Signal.UNKNOWN;
            }
            if (Thread.interrupted()) throw new InterruptedException("Observation cancelled");
            long observed = clock.getAsLong();
            if (stop - observed <= 0) signal = Signal.UNKNOWN;
            counts.merge(signal, 1, Integer::sum);
            report.accept(new Sample(Duration.ofNanos(observed - start).toSeconds(), navigate, signal));
            if (signal == Signal.POSSIBLE_LIVE || signal == Signal.LOGIN || signal == Signal.BLOCKED) break;
            long remaining = stop - clock.getAsLong();
            if (remaining > 0) pause.sleep(Duration.ofNanos(Math.min(remaining, Duration.ofSeconds(30).toNanos())));
        }
        if (counts.isEmpty()) counts.put(Signal.UNKNOWN, 1);
        return new Summary(navigations, Collections.unmodifiableMap(counts));
    }
    public static void main(String[] args) throws InterruptedException {
        if(args.length<2 || args.length>3 || args[0].isBlank()) throw new IllegalArgumentException("course, seconds, [group]");
        int seconds=Integer.parseInt(args[1]);
        if(seconds<1 || seconds>900) throw new IllegalArgumentException("1 to 900 seconds");
        long start=System.nanoTime(), stop=start+Duration.ofSeconds(seconds).toNanos();
        try(Playwright pw=Playwright.create();var ctx=pw.chromium().launchPersistentContext(
                YuketangRead.PROFILE,new BrowserType.LaunchPersistentContextOptions().setChannel("chrome")
                .setHeadless(true).setAcceptDownloads(false).setLocale("zh-CN")
                .setTimezoneId("Asia/Shanghai").setViewportSize(1600,960))){
            var page=ctx.pages().isEmpty()?ctx.newPage():ctx.pages().getFirst();
            page.setDefaultTimeout(25000);
            var summary = run(start, stop, System::nanoTime, Thread::sleep, (navigate, deadline) -> {
                page.setDefaultTimeout(budget(deadline,25000));
                return navigate ? refresh(page,args[0],deadline) : observe(page,args[0]);
            }, s -> System.out.printf("t=%ds navigation=%s signal=%s%n",
                    s.elapsedSeconds(),s.navigate(),s.signal()));
            System.out.printf("navigations=%d observations=%s%n",summary.navigations(),summary.counts());
            if (summary.counts().containsKey(Signal.POSSIBLE_LIVE) && args.length==3 && System.nanoTime()<stop) {
                page.setDefaultTimeout(budget(stop,25000));
                Scope hint = observe(page,args[0]) == Signal.POSSIBLE_LIVE
                        ? scope(page,args[0],args[2]) : Scope.UNRESOLVED;
                System.out.println("scopeHint="+(System.nanoTime()<stop ? hint : Scope.UNRESOLVED));
                if (System.nanoTime()<stop) {
                    var evidence = YuketangCourseCheck.inspect(page,args[0],args[2]);
                    if (System.nanoTime()<stop) System.out.println("listEvidence=" + evidence);
                }
            }
        }catch(Exception e){
            System.err.println("watch stopped: "+e.getClass().getSimpleName());
            System.exit(2);
        }
    }
}
