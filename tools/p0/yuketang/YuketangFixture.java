import com.microsoft.playwright.*;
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
    public static void main(String[] args){
        try(var pw=Playwright.create();
            var chrome=pw.chromium().launch(new BrowserType.LaunchOptions().setChannel("chrome").setHeadless(true));
            var ctx=chrome.newContext(new Browser.NewContextOptions().setOffline(true).setAcceptDownloads(false))){
            Page p=ctx.newPage();
            var requests=new AtomicInteger();
            p.onRequest(req->requests.incrementAndGet());
            p.setDefaultTimeout(4000);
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
