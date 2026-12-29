import com.microsoft.playwright.*;
import com.microsoft.playwright.options.AriaRole;
import java.util.*;
import java.util.regex.Pattern;

/** Test only the existing official student log filters. No card clicks. */
final class YuketangCategories {
    enum Result { NOT_READY, CONFLICT, PUBLISHED, EXPLICIT_EMPTY }
    static Result classify(boolean selected,boolean loading,boolean empty,int count){
        if(!selected || loading) return Result.NOT_READY;
        if(count>0) return empty?Result.CONFLICT:Result.PUBLISHED;
        return empty?Result.EXPLICIT_EMPTY:Result.NOT_READY;
    }
    static boolean selected(Page p,String label){
        return p.getByRole(AriaRole.RADIOGROUP).ariaSnapshot().lines()
                .anyMatch(line->line.contains("\""+label+"\"")&&line.contains("[checked]"));
    }
    static Result current(Page p,String label){
        var panel=p.getByRole(AriaRole.TABPANEL).last();
        if(!selected(p,label) || panel.count()!=1 || !panel.isVisible()) return Result.NOT_READY;
        String body=panel.innerText();
        int count=panel.getByRole(AriaRole.HEADING,new Locator.GetByRoleOptions().setLevel(2)).count();
        return classify(true,Pattern.compile("正在加载|加载中|加载失败|网络错误|请重试").matcher(body).find(),
                body.contains("老师还没有发布教学活动"),count);
    }
    static void inspect(Page p){
        var group=p.getByRole(AriaRole.RADIOGROUP);
        for(String label:List.of("试卷","课堂","线上学习","课堂")){
            YuketangRead.safe(p);
            var filter=group.getByText(label,new Locator.GetByTextOptions().setExact(true));
            YuketangRead.require(filter.count()==1);
            String before=p.getByRole(AriaRole.TABPANEL).last().innerText();
            boolean previousEmpty=before.contains("老师还没有发布教学活动");
            filter.click();
            var key=switch(label){case "试卷" -> "paper";case "线上学习" -> "online";default -> "class";};
            p.waitForCondition(()->selected(p,label));
            // Never infer no work from the absence of rows. Require evidence in the active panel.
            try{
                p.waitForCondition(()->{
                    var state=current(p,label);
                    if(state==Result.NOT_READY)return false;
                    if(label.equals("课堂"))return state==Result.PUBLISHED;
                    if(previousEmpty && state==Result.EXPLICIT_EMPTY)return false;
                    return !p.getByRole(AriaRole.TABPANEL).last().innerText().equals(before);
                },new Page.WaitForConditionOptions().setTimeout(8500));
            }catch(TimeoutError timeout){
                System.out.println(key+"=UNCONFIRMED_TRANSITION");
                continue;
            }
            YuketangRead.safe(p);
            System.out.println(key+"="+current(p,label));
        }
    }
    public static void main(String[] args){
        YuketangRead.require(args.length==1&&!args[0].isBlank());
        try(Playwright pw=Playwright.create()){
            YuketangRead.scan(pw,args[0],YuketangCategories::inspect);
        }catch(Exception e){
            System.err.println("stage="+YuketangRead.stage+" error="+e.getClass().getSimpleName());
            System.exit(2);
        }
    }
}
