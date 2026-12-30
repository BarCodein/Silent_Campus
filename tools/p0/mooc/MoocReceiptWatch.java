import com.microsoft.playwright.JSHandle;
import com.microsoft.playwright.Page;

/**
 * Records only booleans on the current document, before any hand-in. A transient notification
 * is a hint, never permission to retry or proof of a durable submission.
 */
final class MoocReceiptWatch implements AutoCloseable {
    private final JSHandle reader;

    record Signals(boolean accepted, boolean rejected, boolean incomplete, boolean network) {
        boolean disputed() { return rejected || incomplete || network; }
    }

    private static final String START = """
            () => {
              const scope='[role=alert],[role=status],[role=alertdialog],[aria-live],.m-toast,.u-toast,.m-notice,.j-notice';
              const visible=n=>n.isConnected && !n.closest('[hidden],[inert],[aria-hidden=true],.j-richTxt,.j-title,li,[contenteditable]')
                && n.getClientRects().length && getComputedStyle(n).visibility==='visible' && getComputedStyle(n).opacity!=='0';
              let mask=0;
              const marks=n=>{
                if(!visible(n))return 0;
                const s=n.innerText.replace(/\\s+/g,'');
                if(s.length>180)return 0;
                let flags=0;
                if(/^(?:(?:本次|您的)?(?:测试|测验|答卷|试卷|答案))?(?:已成功提交|提交成功|交卷成功|已成功交卷)[!！。.]*$/.test(s)) flags|=1;
                if(/不能提交|无法提交|未提交成功|没有提交成功|提交失败|交卷失败|提交异常|禁止提交|已截止|过期无法/.test(s))flags|=2;
                if(/(?:请|需|须).{0,6}(?:答完|完成)(?:所有|全部)|(?:有|尚有).{0,6}未(?:答|完成).{0,8}(?:无法|不能)提交/.test(s))flags|=4;
                if(/网络中断|网络错误|网络异常|提交超时|连接超时|重新登录|登录失效/.test(s))flags|=8;
                return flags;
              };
              const prior=new WeakMap();
              function observe(initial){
                for(const n of document.querySelectorAll(scope)){
                  const current=marks(n);
                  if(!initial)mask|=current & ~(prior.get(n)||0);
                  prior.set(n,current);
                }
              }
              observe(true);
              const watcher=new MutationObserver(()=>observe(false));
              watcher.observe(document.body,{subtree:true,childList:true,characterData:true,attributes:true,
                                           attributeFilter:['class','hidden','style','aria-hidden']});
              return done=>{ observe(false); if(done) watcher.disconnect(); return mask; };
            }
            """;

    MoocReceiptWatch(Page page) {
        if(!page.url().startsWith(MoocSession.HOME) && !"about:blank".equals(page.url())) {
            throw new IllegalArgumentException();
        }
        reader=page.evaluateHandle(START);
    }

    Signals snapshot() {
        int mask=(int)reader.evaluate("read=>read(false)");
        return new Signals((mask&1)!=0,(mask&2)!=0,(mask&4)!=0,(mask&8)!=0);
    }

    @Override public void close() {
        try { reader.evaluate("read=>read(true)"); }
        catch(com.microsoft.playwright.PlaywrightException detached) {
            // Navigation destroys the observer. Losing this hint must never repeat an action.
        } finally { reader.dispose(); }
    }
}
