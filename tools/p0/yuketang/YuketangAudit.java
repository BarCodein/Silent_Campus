import com.microsoft.playwright.*;
import com.microsoft.playwright.options.AriaRole;
import java.nio.file.Files;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** One course and term only. No identifiers, row text or content hashes are persisted. */
final class YuketangAudit {
    private record Key(MonthDay date, LocalTime time, String title) {
        public String toString(){return "[redacted]";}
    }
    record Delta(int stable,int revised,int appeared,int absent,int ambiguous,int incomplete){}
    static Map<Key,List<YuketangLog.Row>> index(List<YuketangLog.Row> rows){
        var map=new HashMap<Key,List<YuketangLog.Row>>();
        for(var r:rows){
            if(!r.complete()) continue;
            var key=new Key(r.day().monthDay(),r.time(),r.title().strip());
            map.computeIfAbsent(key,k->new ArrayList<>()).add(r);
        }
        return map;
    }
    static Delta compare(List<YuketangLog.Row> first,List<YuketangLog.Row> second){
        var a=index(first);
        var b=index(second);
        var keys=new HashSet<>(a.keySet());
        keys.addAll(b.keySet());
        int stable=0,revised=0,appeared=0,absent=0,ambiguous=0;
        for(var k:keys){
            var left=a.getOrDefault(k,List.of());
            var right=b.getOrDefault(k,List.of());
            if(left.size()>1 || right.size()>1) ambiguous++;
            else if(left.isEmpty()) appeared++;
            else if(right.isEmpty()) absent++;
            else if(!left.getFirst().day().equals(right.getFirst().day())) ambiguous++;
            else if(!left.getFirst().state().equals(right.getFirst().state())) revised++;
            else stable++;
        }
        int incomplete=(int)java.util.stream.Stream.concat(first.stream(),second.stream())
                .filter(r->!r.complete()).count();
        return new Delta(stable,revised,appeared,absent,ambiguous,incomplete);
    }
    record Hints(int total,boolean more,boolean end,int pagers){}
    static Hints hints(String body,int pagers){
        var totals=Pattern.compile("(?m)^\\h*共\\h*(\\d{1,7})\\h*条(?:记录|数据)?\\h*$")
                .matcher(body).results().toList();
        int total=totals.size()==1?Integer.parseInt(totals.getFirst().group(1)):-1;
        var lines=body.lines().map(String::strip).toList();
        return new Hints(total,lines.stream().anyMatch(s->s.matches("加载更多|查看更多|下一页|下拉加载更多")),
                lines.stream().anyMatch(s->s.matches("没有更多(数据|内容)?了?|已加载全部|已全部加载|已到底|到底了")),pagers);
    }
    static Hints inspect(Page p){
        return hints(p.locator("body").innerText(),p.locator(".el-pagination:visible, .ant-pagination:visible, "
                +"[aria-label*='分页']:visible, [aria-label*='下一页']:visible, [class*='pagination' i]:visible").count());
    }
    static YuketangLog.Batch sample(Page p){
        YuketangRead.stage="list-audit";
        var url=p.url();
        int tabs=p.context().pages().size();
        var initial=YuketangLog.capture(p);
        System.out.println("initial="+initial.rows().size()+" "+inspect(p));
        YuketangRead.safe(p);
        var headings=p.getByRole(AriaRole.HEADING,new Page.GetByRoleOptions().setLevel(2));
        headings.last().scrollIntoViewIfNeeded(new Locator.ScrollIntoViewIfNeededOptions().setTimeout(4000));
        p.waitForTimeout(2500);
        YuketangRead.safe(p);
        YuketangRead.require(url.equals(p.url()) && tabs==p.context().pages().size()
                && p.getByRole(AriaRole.RADIOGROUP).ariaSnapshot().lines()
                .anyMatch(line->line.contains("课堂")&&line.contains("[checked]")));
        var after=YuketangLog.capture(p);
        YuketangLog.summary(after);
        System.out.println("after="+inspect(p)+" "+compare(initial.rows(),after.rows()));
        return after;
    }
    static void test(){
        var d=new YuketangLog.Day(MonthDay.of(2,16),"一");
        var a=new YuketangLog.Row(d,LocalTime.NOON,"A","迟到");
        var b=new YuketangLog.Row(d,LocalTime.NOON,"B","缺勤");
        var c=new YuketangLog.Row(d,LocalTime.NOON,"A","已签到");
        var bad=new YuketangLog.Row(null,LocalTime.NOON,"A","已签到");
        var clash=new YuketangLog.Row(new YuketangLog.Day(d.monthDay(),"二"),a.time(),"A","迟到");
        YuketangRead.require(compare(List.of(a,b),List.of(b,a)).equals(new Delta(2,0,0,0,0,0)));
        YuketangRead.require(compare(List.of(a),List.of(c)).equals(new Delta(0,1,0,0,0,0)));
        YuketangRead.require(compare(List.of(a,a),List.of(c)).ambiguous()==1);
        YuketangRead.require(compare(List.of(a),List.of(clash)).ambiguous()==1);
        YuketangRead.require(compare(List.of(a),List.of(b,bad)).equals(new Delta(0,0,1,1,0,1)));
        YuketangRead.require(hints("共 30 条记录\n下一页",1).equals(new Hints(30,true,false,1)));
        YuketangRead.require(hints("没有更多数据了",0).equals(new Hints(-1,false,true,0)));
        YuketangRead.require(hints("共10条\n共20条",0).total()==-1);
        System.out.println("auditChecks=8");
    }
    public static void main(String[] args){
        test();
        if(args.length==0)return;
        YuketangRead.require(args.length==2 && args[0].equals("--live") && !args[1].isBlank()
                && Files.isDirectory(YuketangRead.PROFILE));
        try(var pw=Playwright.create()){
            var runs=new ArrayList<YuketangLog.Batch>();
            for(int i=0;i<2;i++) YuketangRead.scan(pw,args[1],p->runs.add(sample(p)));
            System.out.println("restart="+compare(runs.getFirst().rows(),runs.getLast().rows()));
        }catch(Exception e){
            System.err.println("stage="+YuketangRead.stage+" error="+e.getClass().getSimpleName());
            System.exit(2);
        }
    }
}
