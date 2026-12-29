import com.microsoft.playwright.*;
import com.microsoft.playwright.options.AriaRole;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** Attribute visible rows by order, without assuming every log repeats its day label. */
final class YuketangLog {
    static final Pattern DAY=Pattern.compile("(?<!\\d)(\\d{1,2})-(\\d{1,2})\\s*周([一二三四五六日天])");
    static final Pattern CLOCK=Pattern.compile("(?<!\\d)([01]\\d|2[0-3]):([0-5]\\d)(?!\\d)");
    static final Pattern STATE=Pattern.compile("已签到|缺勤|迟到|请假|早退|未签到");
    static final Pattern HEADING=Pattern.compile("(?m)^\\s*- heading [^\\r\\n]*\\[level=2\\][^\\r\\n]*$");
    record Day(MonthDay monthDay,String weekday) {}
    record Row(Day day, LocalTime time,String title,String state) {
        boolean complete(){return day!=null && time!=null && !title.isBlank() && state!=null;}
        @Override public String toString(){return "Row[complete="+complete()+"]";}
    }
    record Batch(List<Row> rows,int inherited){
        long complete(){return rows.stream().filter(Row::complete).count();}
        long distinct(){return rows.stream().distinct().count();}
    }
    static Batch parse(String view,List<String> titles){
        var headings=HEADING.matcher(view).results().toList();
        if(headings.size()!=titles.size()||titles.isEmpty()) throw new IllegalStateException("incomplete list");
        List<Row> result=new ArrayList<>();
        int inherited=0;
        Day day=null;
        for(int i=0;i<headings.size();i++){
            var h=headings.get(i);
            int left=i==0?0:headings.get(i-1).end();
            int right=i+1==headings.size()?view.length():headings.get(i+1).start();
            String before=view.substring(left,h.start());
            String after=view.substring(h.end(),right);
            var date=DAY.matcher(before).results().toList();
            var clock=CLOCK.matcher(before).results().toList();
            var states=STATE.matcher(after).results().toList();
            if(date.size()==1){
                var d=date.getFirst();
                try{
                    day=new Day(MonthDay.of(Integer.parseInt(d.group(1)),Integer.parseInt(d.group(2))),d.group(3));
                } catch(DateTimeException invalid){day=null;}
            } else if(!date.isEmpty()) day=null;
            else if(day!=null) inherited++;
            LocalTime time=null;
            if(clock.size()==1){
                var c=clock.getFirst();
                time=LocalTime.of(Integer.parseInt(c.group(1)),Integer.parseInt(c.group(2)));
                if(!date.isEmpty() && c.start()<date.getLast().end()) time=null;
            }
            String state=states.size()==1?states.getFirst().group():null;
            String title=titles.get(i);
            if(!h.group().contains(title))throw new IllegalStateException("title order mismatch");
            result.add(new Row(day,time,title,state));
        }
        return new Batch(List.copyOf(result),inherited);
    }
    static Batch capture(Page p){
        var titles=p.getByRole(AriaRole.HEADING,new Page.GetByRoleOptions().setLevel(2))
                .all().stream().filter(Locator::isVisible).map(Locator::innerText).map(String::strip).toList();
        return parse(p.locator("body").ariaSnapshot(),titles);
    }
    static void summary(Batch b){
        System.out.printf("rows=%d complete=%d inheritedDay=%d distinct=%d missingDay=%d missingTime=%d missingState=%d%n",
            b.rows.size(),b.complete(),b.inherited,b.distinct(),
            b.rows.stream().filter(x->x.day==null).count(), b.rows.stream().filter(x->x.time==null).count(),
            b.rows.stream().filter(x->x.state==null).count());
    }
    public static void main(String[] args){
        if(args.length!=1 || args[0].isBlank())throw new IllegalArgumentException("course title");
        try(Playwright pw=Playwright.create()){
            List<Batch> batches=new ArrayList<>();
            for(int i=0;i<2;i++){
                YuketangRead.scan(pw,args[0], p->{
                    Batch b=capture(p);
                    summary(b);
                    batches.add(b);
                });
            }
            System.out.println("sameStructuredRows="+batches.getFirst().rows.equals(batches.getLast().rows));
        } catch(Exception e) {
            System.err.println("stage="+YuketangRead.stage+" error="+e.getClass().getSimpleName());
            System.exit(2);
        }
    }
}
