import com.microsoft.playwright.*;
import com.microsoft.playwright.options.AriaRole;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.Pattern;

/** Read-only comparison of task lists reached through two course categories. */
public class MoocDualRead {
    static String stage = "launch";
    static void check(boolean ok) {
        if (!ok) throw new IllegalStateException("Ambiguous or missing target");
    }
    static Locator category(Page p, String label) {
        return p.getByText(Pattern.compile("^" + label + "课程(?:\\s*[（(]?\\d+[)）]?)?$"));
    }
    static Page center(BrowserContext ctx) {
        stage = "home";
        var p = MoocSession.home(ctx);
        p.waitForCondition(() -> MoocSession.signedIn(p), new Page.WaitForConditionOptions().setTimeout(50000));
        stage = "center";
        if (MoocSession.courses(p).isVisible()) MoocSession.courses(p).click();
        else MoocRead.role(p, AriaRole.LINK, "个人中心").click();
        p.waitForCondition(() -> ctx.pages().stream().anyMatch(x -> x.url().startsWith(MoocSession.HOME)
            && x.getByText(Pattern.compile("MOOC课程")).first().isVisible()));
        return ctx.pages().stream().filter(x -> x.url().startsWith(MoocSession.HOME)
            && x.getByText(Pattern.compile("MOOC课程")).first().isVisible()).findFirst().orElseThrow();
    }
    record Item(String title, java.time.LocalDateTime due) {}
    static Map<Item,Integer> snapshot(Locator articles, boolean spoc, Map<Item,Set<String>> evidence) {
        var rows = new HashMap<Item,Integer>();
        for (var a: articles.all()) {
            var title=a.innerText().strip().lines().findFirst().orElse("").strip();
            if(!title.matches(".*(作业|测验|测试).*")) continue;
            var block=spoc?a.locator("xpath=ancestor::*[contains(.,'截止时间')][1]"):a;
            if(block.count()!=1) continue;
            var dates=MoocRead.times(block.innerText());
            if (dates.size()!=1) continue;
            var item=new Item(title,dates.getFirst());
            rows.merge(item,1,Integer::sum);
            if (evidence != null) {
                check(evidence.putIfAbsent(item, candidates(block)) == null);
            }
        }
        System.out.printf("parsedUnique=%d parseCount=%d%n",rows.size(),rows.values().stream().mapToInt(i->i).sum());
        return rows;
    }
    // Only visible task elements. Never follow links or return URLs, text, or arbitrary data fields.
    static Set<String> candidates(Locator block) {
        var result = (List<?>) block.evaluate("""
            root => {
                const ids = new Set();
                const task = /^(?:task|test|quiz|homework|assignment|unit|content|paper|exam)[-_]?id$/i;
                for (const el of [root, ...root.querySelectorAll('*')]) {
                    if (!el.getClientRects().length || getComputedStyle(el).visibility !== 'visible') continue;
                    if (/^[a-z0-9_:-]{1,96}$/i.test(el.id)) ids.add('dom:' + el.id);
                    for (const name of el.getAttributeNames()) {
                        if (!name.startsWith('data-')) continue;
                        const key = name.slice(5);
                        if (key !== 'id' && !task.test(key)) continue;
                        const value = el.getAttribute(name);
                        if (/^\\d{1,24}$/.test(value)) ids.add('data:' + key + ':' + value);
                    }
                    if (!el.matches('a[href]')) continue;
                    const url = new URL(el.href, location.href);
                    if (url.origin !== location.origin) continue;
                    const query = [url.search, url.hash.includes('?') ? url.hash.split('?')[1] : ''];
                    for (const q of query) for (const [key, val] of new URLSearchParams(q)) {
                        if (task.test(key) && /^\\d{1,24}$/.test(val)) ids.add('link:' + key + ':' + val);
                    }
                }
                return [...ids];
            }
            """);
        var values = new HashSet<String>();
        for (var token : result) values.add((String) token);
        return values;
    }
    static Map<Item,Integer> inspect(BrowserContext ctx, Page p, String target, String kind,
                                     Map<Item,Set<String>> evidence) {
        stage = kind + "-course";
        var hit = kind.equals("MOOC")? MoocSession.text(p,target):p.getByText(target);
        hit.first().waitFor();
        check(hit.count()==1);
        var cards=hit.locator("xpath=ancestor::a[1]/../../..").locator(":scope > div");
        System.out.printf("%s containers=%d active=%d ended=%d withCourseLinks=%d%n",kind,cards.count(),
            cards.filter(new Locator.FilterOptions().setHasText("学期结束")).count(),
            cards.filter(new Locator.FilterOptions().setHasText("已结束")).count(),
            cards.filter(new Locator.FilterOptions().setHas(p.locator("a[href*='/learn/'],a[href*='/course/']"))).count());
        stage=kind+"-tab";
        var tab=ctx.waitForPage(()->hit.click());
        try {
            tab.setDefaultTimeout(25000);
            stage=kind+"-navigation";
            boolean spoc=kind.equals("SPOC");
            var nav=MoocRead.role(tab,spoc?AriaRole.MENUITEM:AriaRole.LINK,"测验与作业");
            nav.first().waitFor();
            check(nav.count()==1 && tab.url().startsWith(MoocSession.HOME));
            stage=kind+"-click";
            nav.click(new Locator.ClickOptions().setTimeout(10000));
            stage=kind+"-list";
            var articles=spoc?tab.getByRole(AriaRole.HEADING,new Page.GetByRoleOptions().setLevel(4))
                    .filter(new Locator.FilterOptions().setHasText(Pattern.compile("作业|测验|测试"))):tab.getByRole(AriaRole.ARTICLE);
            var due=tab.getByText(Pattern.compile("截止时间"));
            due.first().waitFor();
            articles.first().waitFor();
            System.out.printf("%s entries=%d sourceSection=%b unpublishedNotice=%b%n",kind,articles.count(),
                tab.getByText(Pattern.compile("源课程")).count()>0,
                tab.getByText(Pattern.compile("没有发布测试和作业")).count()>0);
            var rows=snapshot(articles,spoc,evidence);
            check(!rows.isEmpty() && rows.values().stream().mapToInt(i->i).sum()==articles.count());
            return rows;
        } finally {
            tab.close();
        }
    }
    record Round(Map<Item,Set<String>> mooc, Map<Item,Set<String>> spoc) {}
    static Round read(String[] args, boolean stability) {
        var result = new Round(new HashMap<>(),new HashMap<>());
        stage="launch";
        try(Playwright pw=Playwright.create(); BrowserContext ctx=MoocSession.open(pw,false)) {
            var p=center(ctx);
            var first=inspect(ctx,p,args[0],"MOOC",stability ? result.mooc() : null);
            stage="SPOC-switch";
            var tab=category(p,"SPOC");
            check(tab.count()==1);
            var previous=MoocSession.text(p,args[0]).elementHandle();
            tab.click();
            p.waitForCondition(()->!previous.isVisible() || !previous.innerText().strip().equals(args[0]));
            var second=inspect(ctx,p,args[1],"SPOC",stability ? result.spoc() : null);
            var both=first.keySet().stream().filter(k->first.get(k)==1 && second.getOrDefault(k,0)==1).count();
            System.out.printf("uniquePairs=%d%n",both);
            return result;
        }
    }
    static Map<String,Integer> counts(Map<Item,Set<String>> rows) {
        var counts = new HashMap<String,Integer>();
        rows.values().forEach(values -> values.forEach(v -> counts.merge(v,1,Integer::sum)));
        return counts;
    }
    static void compare(String label, Map<Item,Set<String>> left, Map<Item,Set<String>> right) {
        var a=counts(left);
        var b=counts(right);
        var paired=new HashSet<>(left.keySet());
        paired.retainAll(right.keySet());
        for (String prefix : List.of("dom:", "data:", "link:")) {
            int present=0, unique=0, repeated=0;
            for (var item : paired) {
                var values=left.get(item).stream().filter(v -> v.startsWith(prefix)).toList();
                if (!values.isEmpty()) present++;
                var distinct=values.stream().filter(v -> a.get(v)==1).toList();
                if (!distinct.isEmpty()) unique++;
                if (distinct.stream().anyMatch(v -> right.get(item).contains(v) && b.get(v)==1)) repeated++;
            }
            System.out.printf("%s %s paired=%d leftPresent=%d leftUnique=%d repeatedUnique=%d%n",
                    label,prefix,paired.size(),present,unique,repeated);
        }
    }
    public static void main(String[] args) {
        boolean stability=args.length==3 && args[2].equals("--stability");
        if((args.length!=2 && !stability) || args[0].isBlank() || args[1].isBlank()) throw new IllegalArgumentException();
        check(Files.isDirectory(MoocSession.PROFILE));
        try {
            var first=read(args,stability);
            if (!stability) return;
            var second=read(args,true);
            stage="compare";
            compare("MOOC-restart",first.mooc(),second.mooc());
            compare("SPOC-restart",first.spoc(),second.spoc());
            compare("cross-entry",first.mooc(),first.spoc());
        } catch(Exception ex){
            System.err.println("stage="+stage+" error="+ex.getClass().getSimpleName());
            System.exit(2);
        }
    }
}
