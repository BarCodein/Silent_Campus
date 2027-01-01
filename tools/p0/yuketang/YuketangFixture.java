import com.microsoft.playwright.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/** A separate offline browser with only in-memory sample markup. No real profile or credentials. */
final class YuketangFixture {
    static final String COURSE="示例课程";
    static final String STUDENT="<div role='tab' aria-selected='true'>我听的课</div>";
    static final String TITLE="<h1>"+COURSE+"</h1>";
    static String list(String markup){
        return STUDENT+"<div role='tabpanel' aria-label='我听的课'>"+TITLE+markup+"</div>";
    }
    static int tests;
    static void require(boolean ok,String label){
        if(!ok) throw new AssertionError(label);
        tests++;
    }
    static void test(Page p,String html,YuketangWatch.Signal expected){
        p.setContent("<meta charset='utf-8'>"+html);
        var actual=YuketangWatch.observePanel(p,COURSE,true);
        require(actual==expected,"expected "+expected+" observed "+actual);
    }
    static void cardChecks(Page p) {
        String group = "<span>示例班</span>";
        String button = "<button>进入课堂</button>";
        String prefix = STUDENT + "<div role='tabpanel' aria-label='我听的课'>";
        String target = "<article>" + TITLE + group;
        String other = "<article><h1>其他课</h1>" + button + "</article>";
        String live = target + button + "</article>";
        String nested = "<div><div>" + TITLE + "</div>" + group + "</div>";
        p.setContent(prefix + nested + "</div>" + button);
        var layout = YuketangCourseCheck.inspectList(p, COURSE, "示例班");
        require(layout.adjacent() && layout.groupDepth() == 2 && layout.pageHints() == 1
                && layout.panelHints() == 0, "nested labels, page-only hint");
        require(YuketangCourseCheck.inspect(p, COURSE, "示例班").equals(
                new YuketangCourseCheck.Evidence(false, 0, 0, 0)), "reject untrusted origin");
        p.setContent(prefix + TITLE + group + "</div>");
        require(!YuketangCourseCheck.inspectList(p, COURSE, "示例班").adjacent(), "list is not a card");
        p.setContent(prefix + nested + group + "</div>");
        require(!YuketangCourseCheck.inspectList(p, COURSE, "示例班").unique(), "duplicate group");
        p.setContent(prefix + nested + nested + "</div>");
        require(!YuketangCourseCheck.inspectList(p, COURSE, "示例班").unique(), "duplicate title");
        p.setContent(prefix + "<div>" + TITLE + other + group + "</div></div>");
        require(!YuketangCourseCheck.inspectList(p, COURSE, "示例班").adjacent(), "unrelated group");
        p.setContent(prefix + target + "</article>" + other + "</div>");
        require(YuketangWatch.observePanel(p, COURSE, true) == YuketangWatch.Signal.POSSIBLE_LIVE,
                "panel warning for another course");
        require(YuketangWatch.scope(p, COURSE, "示例班") == YuketangWatch.Scope.UNRESOLVED,
                "unrelated button");
        p.setContent(prefix + live + other + "</div>");
        require(YuketangWatch.scope(p, COURSE, "示例班") == YuketangWatch.Scope.TARGET_CARD,
                "button inside unique course unit");
        require(YuketangWatch.scope(p, COURSE, "示例") == YuketangWatch.Scope.UNRESOLVED,
                "partial group");
        p.setContent(prefix + live + live + "</div>");
        require(YuketangWatch.scope(p, COURSE, "示例班") == YuketangWatch.Scope.UNRESOLVED,
                "duplicate course");
        p.setContent(prefix + live.replace("<button>", "<button hidden>") + other + "</div>");
        require(YuketangWatch.scope(p, COURSE, "示例班") == YuketangWatch.Scope.UNRESOLVED,
                "hidden target button");
        p.setContent(prefix + live + "</div><div role='alertdialog'>需要验证</div>");
        require(YuketangWatch.scope(p, COURSE, "示例班") == YuketangWatch.Scope.UNRESOLVED,
                "prompt appeared after listing check");
        p.setContent(prefix.replace("aria-selected='true'", "aria-selected='false'") + live + "</div>");
        require(YuketangWatch.scope(p, COURSE, "示例班") == YuketangWatch.Scope.UNRESOLVED,
                "tab changed after listing check");
    }
    static void loginChecks(Page p) {
        String qr = "<div role='dialog'><p>微信扫码登录</p></div>";
        String behind = list("上课中").replace("aria-selected='true'", "aria-selected='false' onclick='window.touched=true'");
        p.setContent(behind + qr);
        p.evaluate("html => { window.touched=false; setTimeout(() => document.body.innerHTML=html, 600); }",
                list("本学期"));
        var restored = YuketangWatch.awaitStudent(p, COURSE, System.nanoTime() + Duration.ofSeconds(4).toNanos(),
                () -> p.url().equals("about:blank"));
        require(restored == YuketangWatch.Signal.CLEAR, "transient QR modal must allow passive restoration");
        require(Boolean.FALSE.equals(p.evaluate("window.touched")), "no click behind QR");
        test(p, list("上课中") + "<div role='alertdialog'>请完成身份验证</div>", YuketangWatch.Signal.BLOCKED);
        test(p, list("上课中") + "<div role='alertdialog' hidden>已过期</div>", YuketangWatch.Signal.POSSIBLE_LIVE);
        p.setContent(behind + "<div role='dialog'>请重新登录</div>");
        var expired = YuketangWatch.awaitStudent(p, COURSE, System.nanoTime() + Duration.ofSeconds(3).toNanos(),
                () -> true);
        require(expired == YuketangWatch.Signal.LOGIN, "explicit expiration is terminal");
        p.setContent(behind + qr + "<div role='alertdialog'>需要验证</div>");
        var blocked = YuketangWatch.awaitStudent(p, COURSE, System.nanoTime() + Duration.ofSeconds(3).toNanos(),
                () -> true);
        require(blocked == YuketangWatch.Signal.BLOCKED, "security prompt wins over QR");
        p.setContent(behind + qr + "<div role='dialog'>其他对话框</div>");
        require(YuketangWatch.observePanel(p, COURSE, true) == YuketangWatch.Signal.BLOCKED,
                "multiple dialogs cannot count as a normal login");
        p.setContent(behind + qr);
        require(YuketangWatch.awaitStudent(p, COURSE, System.nanoTime() + Duration.ofMillis(400).toNanos(),
                () -> true) == YuketangWatch.Signal.UNKNOWN, "short observation cannot confirm expiration");
        require(Boolean.FALSE.equals(p.evaluate("window.touched")), "no click behind blocking prompt");
    }
    public static void main(String[] args) throws java.io.IOException {
        try(var pw=Playwright.create();
            var chrome=pw.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome").setHeadless(true));
            var ctx=chrome.newContext(new Browser.NewContextOptions().setOffline(true).setAcceptDownloads(false))){
            Page p=ctx.newPage();
            var requests=new AtomicInteger();
            p.onRequest(req->requests.incrementAndGet());
            p.setDefaultTimeout(4000);
            loginChecks(p);
            YuketangRoomFixture.run(p);
            cardChecks(p);
            test(p,list("本学期"),YuketangWatch.Signal.CLEAR);
            require(YuketangWatch.observe(p,COURSE)==YuketangWatch.Signal.BLOCKED,"reject nonofficial origin");
            test(p,list("<div hidden>上课中</div>"),YuketangWatch.Signal.CLEAR);
            test(p,list("<button>进入课堂</button>"),YuketangWatch.Signal.POSSIBLE_LIVE);
            test(p,list("签到记录"),YuketangWatch.Signal.CLEAR);
            test(p,list("课堂进行中")+ "<div role='dialog'>提示</div>",YuketangWatch.Signal.BLOCKED);
            test(p,list(TITLE),YuketangWatch.Signal.UNKNOWN);
            test(p,"<p>请扫码登录</p>",YuketangWatch.Signal.LOGIN);
            test(p,list("").replace("true","false"),YuketangWatch.Signal.UNKNOWN);
            test(p,list("<button>去签到</button>"),YuketangWatch.Signal.POSSIBLE_LIVE);
            String first="<div>12-29 周二</div><div>11:10</div><h2>甲</h2><span>已签到</span>";
            String next="<div>09:30</div><h2>乙</h2><span>缺勤</span>";
            String last="<div>12-28 周一</div><div>09:54</div><h2>丙</h2><span>未签到</span>";
            String visible="<section>"+first+next+last+"</section>";
            String ghost="<section style='display:none'>"+first+next+last+"</section>";
            p.setContent(visible+ghost.repeat(6));
            var log=YuketangLog.capture(p);
            require(log.rows().size()==3 && log.complete()==3 && log.inherited()==1,"grouped date and hidden rows");
            require(log.rows().get(1).day().equals(log.rows().getFirst().day()),"date inherited from preceding group");
            require(requests.get()==0,"no outbound requests");
            System.out.printf("browserFixture=%d requests=%d visibleRows=%d hiddenRows=18 PASS%n",
                    tests,requests.get(),log.complete());
        }
    }
}
