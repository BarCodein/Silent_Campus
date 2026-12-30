import com.microsoft.playwright.Page;
import java.util.List;
import java.util.Map;

/** Explicit read-only inspection on the previously matched fifth-week exercise. Never export DOM text or URLs. */
final class MoocWorkSurvey {
    private static final String SURVEY = """
            () => {
                const visible = n => n.getClientRects().length && getComputedStyle(n).visibility === 'visible';
                const all = (s,r=document) => Array.from(r.querySelectorAll(s)).filter(visible);
                const text = document.body.innerText.replace(/\\s+/g,'');
                const rich = all('.j-richTxt');
                const images = all('img');
                const editors = all('[contenteditable=true],textarea,iframe');
                const count = (s,r) => all(s,r).length;
                const results = [{
                    weekFive: /第[五5]周(?:单元)?作业/.test(text),
                    noOtherWeek: !/第[一二三四六七八九十1-46-9]周(?:单元)?作业/.test(text),
                    modal: count('dialog,[role=dialog],[aria-modal=true],.m-dialog,.modal'),
                    repeat:/可以?(多次|重复|重新)(修改|提交)|重复提交|再次提交|可在.*截止.*前.*提交多次/.test(text),
                    replacesEarlier:/覆盖.{0,12}(之前|前次|原有|上次|已提交)|以最后.{0,8}为准/.test(text),
                    cannotUndo:/不可(再次|重复|撤销|修改)|不能(再次|重复|撤销|修改)|只能提交一次/.test(text),
                    submitHistory:/已提交|提交成功|上次提交|已保存|保存于/.test(text),
                    replacesDraft:/(覆盖|替换).{0,15}(草稿|答案|作业|版本|文件|附件|内容)/.test(text),
                    autoSave:/自动.{0,6}保存|定时保存/.test(text),
                    attachmentRequired:/(必须|需要|务必|请|只接受).{0,14}(上传|手写|照片|拍照|扫描)/.test(text),
                    honor: /诚信|本人独立|学术规范|承诺|本人保证/.test(text),
                    checkbox: count('input[type=checkbox],[role=checkbox]'), rich:rich.length,
                    editors:editors.length, imageCount:images.length,
                    submits:all('a,button,[role=button]').filter(n=>/^提交(?:作业)?$/.test(n.innerText.trim())).length,
                    saveButtons:all('a,button,[role=button]').filter(n=>/^(?:暂存|保存|保存草稿)$/.test(n.innerText.trim())).length
                }];
                for (const [index,el] of rich.entries()) {
                    const img=all('img',el);
                    const raw=el.innerText.trim();
                    const math='math,svg,canvas,.MathJax,.katex,sub,sup,[class*=formula],[class*=math]';
                    const attr=im=>['alt','title','data-latex','data-formula','aria-label']
                        .map(k=>im.getAttribute(k)||'').find(v=>v.length>2&&!/^https?:|\\.(png|jpe?g|gif)$/i.test(v))||'';
                    const parent=el.parentElement;
                    const nearest=el.closest('article,.m-examPaper-item,.j-question,fieldset,li');
                    results.push({item:index+1, size:raw.length, chinese:/[\\u4e00-\\u9fa5]/.test(raw),
                        images:img.length, hasMath:count(math,el), latex:count('annotation[encoding="application/x-tex"]',el),
                        paragraphs:count('p',el), hasReference:count('a,table,video,audio,object,iframe',el),
                        hasFormulaText:/[\\\\$]|[=±÷×√]/.test(raw),
                        informativeAlt:img.filter(im=>attr(im)).length, hasDiagram:/图|示意|画出/.test(raw),
                        large:img.filter(im=>im.naturalWidth>250||im.naturalHeight>100).length,
                        rendered:img.filter(im=>im.complete&&im.naturalWidth>0).length,
                        captioned:img.filter(im=>attr(im).length>=12).length,
                        bodyText:count('span,p,div',el), immediateEditor:count('[contenteditable=true],textarea,iframe',parent),
                        paired:!!nearest && count('[contenteditable=true],textarea,iframe',nearest)>0});
                }
                for (const [index,n] of editors.entries()) {
                    const s = n.tagName==='IFRAME' ? n.contentDocument?.body : n;
                    results.push({field:index+1,textarea:n.tagName==='TEXTAREA',frame:n.tagName==='IFRAME',
                        body:!!s,editable:!!s?.isContentEditable, enabled:!n.disabled&&!n.readOnly,
                        blank:!!s&&!(s.value||s.innerText||'').trim()&&!s.querySelector('img,svg,video,audio,object,math,iframe,table')});
                }
                return results;
            }
            """;

    static boolean inspect(Page page) {
        if (!page.url().startsWith(MoocSession.HOME)) throw new IllegalStateException();
        var reports = (List<?>)page.evaluate(SURVEY);
        if (reports.isEmpty() || reports.size() > 35) throw new IllegalStateException();
        for (var report : reports) {
            var line = new StringBuilder("WORK_STRUCTURE");
            for (var entry : ((Map<?,?>)report).entrySet()) {
                if (!entry.getKey().toString().matches("[A-Za-z]+")
                        || !(entry.getValue() instanceof Number || entry.getValue() instanceof Boolean)) {
                    throw new IllegalStateException();
                }
                line.append(' ').append(entry.getKey()).append('=').append(entry.getValue());
            }
            System.out.println(line);
        }
        return true;
    }

    public static void main(String[] args) {
        try {
            if (args.length != 0 || !MoocQuizMetadata.withFifthWeekWork(MoocWorkSurvey::inspect)) {
                throw new IllegalStateException();
            }
        } catch (Exception failure) {
            System.err.println("WORK_SURVEY_STOPPED type=" + failure.getClass().getSimpleName());
            System.exit(1);
        }
    }
}
