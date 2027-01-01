import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Offline checks of the watch boundary and grouped-day reconstruction. No browser is opened. */
final class YuketangChecks {
    static int tests;
    static void check(String label,boolean value){
        if(!value) throw new AssertionError(label);
        tests++;
    }
    static String row(String day,String time,String title,String state){
        return (day.isBlank()?"":"- generic: "+day+"\n")+
                "- generic: "+time+"\n- heading \""+title+"\" [level=2]\n- generic: "+state+"\n";
    }
    static void rejection(String name,String view,List<String> titles){
        try {
            YuketangLog.parse(view,titles);
            throw new AssertionError(name);
        } catch(IllegalStateException ok){tests++;}
    }
    static void watch(){
        check("login",YuketangWatch.classify(true,true,false,false,0,"")==YuketangWatch.Signal.LOGIN);
        check("dialog",YuketangWatch.classify(true,false,true,true,1,"开课")==YuketangWatch.Signal.BLOCKED);
        check("wrong site",YuketangWatch.classify(false,false,false,true,1,"课程")==YuketangWatch.Signal.BLOCKED);
        check("teacher tab",YuketangWatch.classify(true,false,false,false,1,"正在上课")==YuketangWatch.Signal.UNKNOWN);
        check("ambiguous",YuketangWatch.classify(true,false,false,true,2,"课程")==YuketangWatch.Signal.UNKNOWN);
        check("missing",YuketangWatch.classify(true,false,false,true,0,"课程")==YuketangWatch.Signal.UNKNOWN);
        check("empty",YuketangWatch.classify(true,false,false,true,1," ")==YuketangWatch.Signal.UNKNOWN);
        check("visible list only",YuketangWatch.classify(true,false,false,true,1,"课程一 已结束")==YuketangWatch.Signal.CLEAR);
        for(String word:List.of("正在上课","正在直播","正在授课","上课中","课程进行中","课堂进行中","进入课堂","加入课堂","立即签到","去签到","开始签到"))
            check(word,YuketangWatch.classify(true,false,false,true,1,"课程一 "+word)==YuketangWatch.Signal.POSSIBLE_LIVE);
    }
    static void loop() throws InterruptedException {
        var tick = new AtomicLong();
        var timeline = new ArrayList<YuketangWatch.Sample>();
        YuketangWatch.Pause pause = delay -> tick.addAndGet(delay.toNanos());
        long minute = Duration.ofMinutes(1).toNanos();
        for (var terminal : List.of(YuketangWatch.Signal.LOGIN, YuketangWatch.Signal.BLOCKED,
                YuketangWatch.Signal.POSSIBLE_LIVE)) {
            tick.set(0);
            timeline.clear();
            var outcome = YuketangWatch.run(0, 15 * minute, tick::get, pause,
                    (navigate, deadline) -> tick.get() >= 4 * minute ? terminal : YuketangWatch.Signal.CLEAR,
                    timeline::add);
            check("stop at first warning", outcome.navigations() == 2 && timeline.size() == 9
                    && timeline.getLast().signal() == terminal && tick.get() == 4 * minute);
        }
        tick.set(0);
        timeline.clear();
        var full = YuketangWatch.run(0, 15 * minute, tick::get, pause,
                (navigate, deadline) -> YuketangWatch.Signal.CLEAR, timeline::add);
        check("full quiet window", full.navigations() == 5 && timeline.size() == 30 && tick.get() == 15 * minute);
        check("refresh every 180s", timeline.stream().filter(YuketangWatch.Sample::navigate)
                .map(YuketangWatch.Sample::elapsedSeconds).toList().equals(List.of(0L,180L,360L,540L,720L)));
        tick.set(0);
        var late = YuketangWatch.run(0, minute, tick::get, pause, (navigate, deadline) -> {
            tick.set(deadline);
            return YuketangWatch.Signal.POSSIBLE_LIVE;
        }, ignored -> {});
        check("late observation", late.counts().equals(Map.of(YuketangWatch.Signal.UNKNOWN,1)));
        var expired = YuketangWatch.run(0, minute, tick::get, pause,
                (navigate, deadline) -> { throw new AssertionError("late browser call"); }, ignored -> {});
        check("startup exhausted budget", expired.navigations() == 0
                && expired.counts().equals(Map.of(YuketangWatch.Signal.UNKNOWN,1)));
        tick.set(0);
        var outage = YuketangWatch.run(0, minute, tick::get, pause, (navigate, deadline) -> {
            if (!navigate) throw new AssertionError("read old tab");
            throw new YuketangWatch.RetryNavigation();
        }, ignored -> {});
        check("no retry too late", outage.navigations() == 1 && tick.get() == minute
                && outage.counts().equals(Map.of(YuketangWatch.Signal.UNKNOWN, 2)));
        tick.set(0);
        var recovered = YuketangWatch.run(0, 2 * minute, tick::get, pause, (navigate, deadline) -> {
            if (tick.get() == 0) throw new YuketangWatch.RetryNavigation();
            if (!navigate) throw new AssertionError("read stale session");
            return YuketangWatch.Signal.LOGIN;
        }, ignored -> {});
        check("fresh load after network change", recovered.navigations() == 2 && tick.get() == minute / 2
                && recovered.counts().get(YuketangWatch.Signal.LOGIN) == 1);
        check("retry network", YuketangWatch.transientFailure("Failed net::ERR_INTERNET_DISCONNECTED at ..."));
        check("do not retry certificate or unknown", !YuketangWatch.transientFailure("net::ERR_CERT_DATE_INVALID")
                && !YuketangWatch.transientFailure("net::ERR_NETWORK_CHANGED_EXTRA")
                && !YuketangWatch.transientFailure(null));
        tick.set(0);
        try {
            YuketangWatch.run(0, minute, tick::get, delay -> { throw new InterruptedException(); },
                    (navigate, deadline) -> YuketangWatch.Signal.CLEAR, ignored -> {});
            throw new AssertionError("interrupt lost");
        } catch (InterruptedException expected) {
            tests++;
        }
        for (boolean beforeLoad : List.of(true, false)) {
            tick.set(0);
            try {
                if (beforeLoad) Thread.currentThread().interrupt();
                YuketangWatch.run(0, minute, tick::get, pause, (navigate, deadline) -> {
                    if (beforeLoad) throw new AssertionError("cancelled before first load");
                    Thread.currentThread().interrupt();
                    return YuketangWatch.Signal.POSSIBLE_LIVE;
                }, signal -> { throw new AssertionError("late signal after cancellation"); });
                throw new AssertionError("cancellation ignored");
            } catch (InterruptedException expected) {
                tests++;
            } finally {
                Thread.interrupted();
            }
        }
    }
    static void logs(){
        String first=row("12-29 周二","11:10","甲","已签到");
        String live=row("12-30 周三","07:50","丁","正在上课");
        var adjacent=YuketangLog.parse(live+first,List.of("丁","甲"));
        check("active row has no receipt",adjacent.rows().getFirst().state()==null
                && !adjacent.rows().getFirst().complete());
        check("prior receipt belongs to prior row",adjacent.complete()==1
                && "已签到".equals(adjacent.rows().getLast().state()));
        String second=row("","08:05","乙","缺勤");
        String third=row("12-28周一","09:54","丙","未签到");
        var titles=List.of("甲","乙","丙");
        var b=YuketangLog.parse(first+second+third,titles);
        check("one date reused",b.complete()==3&&b.inherited()==1&&b.distinct()==3);
        check("right date",b.rows().get(1).day().monthDay().equals(MonthDay.of(12,29))
                &&b.rows().get(2).day().monthDay().equals(MonthDay.of(12,28)));
        check("time and status",b.rows().get(1).time().equals(LocalTime.of(8,5))&&b.rows().get(1).state().equals("缺勤"));
        check("orphan",YuketangLog.parse(second,List.of("乙")).complete()==0);
        check("invalid date",YuketangLog.parse(first.replace("12-29","02-30")+second,List.of("甲","乙")).complete()==0);
        check("invalid clock",YuketangLog.parse(first.replace("11:10","25:77"),List.of("甲")).complete()==0);
        check("duplicate time",YuketangLog.parse(first.replace("11:10","11:10 11:11"),List.of("甲")).complete()==0);
        check("missing status",YuketangLog.parse(first.replace("已签到","状态待定"),List.of("甲")).complete()==0);
        check("conflict",YuketangLog.parse(first.replace("已签到","已签到 缺勤"),List.of("甲")).complete()==0);
        check("repeated title",YuketangLog.parse(first+second.replace("乙","甲"),List.of("甲","甲")).distinct()==2);
        check("same event",YuketangLog.parse(first+first,List.of("甲","甲")).distinct()==1);
        check("title not time",YuketangLog.parse(row("01-01 周一","08:05","09:30课件","缺勤"),List.of("09:30课件")).complete()==1);
        rejection("missing heading",first,List.of("甲","乙"));
        rejection("order changed",first+second,List.of("乙","甲"));
        rejection("empty list","",List.of());
        List<String> many=new ArrayList<>();
        StringBuilder lines=new StringBuilder();
        for(int i=0;i<20;i++){
            many.add("课"+i);
            lines.append(row(i%6==1&&i<18?"":("12-"+(30-i)+" 周一"),"08:05","课"+i,"缺勤"));
        }
        var batch=YuketangLog.parse(lines.toString(),many);
        check("grouped 20",batch.inherited()==3&&batch.complete()==20&&batch.distinct()==20);
    }
    public static void main(String[] args) throws InterruptedException {
        watch();
        loop();
        int watchCount=tests;
        logs();
        int logCount=tests-watchCount;
        check("not selected",YuketangCategories.classify(false,false,true,0)==YuketangCategories.Result.NOT_READY);
        check("still loading",YuketangCategories.classify(true,true,true,0)==YuketangCategories.Result.NOT_READY);
        check("blank",YuketangCategories.classify(true,false,false,0)==YuketangCategories.Result.NOT_READY);
        check("published",YuketangCategories.classify(true,false,false,1)==YuketangCategories.Result.PUBLISHED);
        check("conflicting empty label",YuketangCategories.classify(true,false,true,1)==YuketangCategories.Result.CONFLICT);
        check("explicit empty",YuketangCategories.classify(true,false,true,0)==YuketangCategories.Result.EXPLICIT_EMPTY);
        System.out.printf("watch=%d logs=%d categories=%d total=%d PASS%n",watchCount,logCount,tests-watchCount-logCount,tests);
    }
}
