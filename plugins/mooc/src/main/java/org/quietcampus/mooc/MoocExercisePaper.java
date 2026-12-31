package org.quietcampus.mooc;

import com.microsoft.playwright.JSHandle;
import com.microsoft.playwright.Page;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.api.QuizInput;

import java.util.*;
import java.util.function.BiConsumer;

import static org.quietcampus.api.QuizInput.*;
import static org.quietcampus.mooc.MoocConnector.*;

/** The current document and its controls are the attempt boundary. Never reuse a historical ordering. */
final class MoocExercisePaper {
    private final Page page;
    private final String url;
    private final JSHandle document;
    private final BiConsumer<String, Integer> log;
    private final Target target;
    private final String title;
    private Sheet original;
    private List<Integer> checked;

    MoocExercisePaper(Page page, Target target, String title, BiConsumer<String, Integer> log) {
        this.page = page;
        this.url = page.url();
        this.document = page.evaluateHandle("document");
        this.log = log;
        this.target = target;
        this.title = title;
    }

    static boolean matchesTitle(Page page, String title) {
        return Boolean.TRUE.equals(page.evaluate("""
                title => {
                    const norm = s => s.normalize('NFKC').replace(/[\\s:·、._-]+/g,'');
                    return norm(document.body.innerText).includes(norm(title));
                }
                """, title));
    }

    // Only on the verified, titled top-level document. Never enter a frame or return text or attributes.
    static void describe(Page page, String prefix, BiConsumer<String, Integer> log) {
        var counts = (Map<?, ?>) page.evaluate("""
                () => {
                    const nodes = s => [...document.querySelectorAll(s)];
                    const visible = e => e.getClientRects().length && !e.closest('[hidden],[inert],[aria-hidden=true]')
                        && e.checkVisibility({checkVisibilityCSS:true, checkOpacity:true});
                    const count = s => nodes(s).filter(visible).length;
                    const radios = nodes('input[type=radio]');
                    const hidden = radios.filter(r=>!visible(r));
                    return {PROMPTS:count('.j-title .j-richTxt,.j-title.j-richTxt'), RADIOS:radios.length,
                        VISIBLE_RADIOS:radios.length-hidden.length, DISABLED_RADIOS:radios.filter(r=>r.matches(':disabled')).length,
                        HIDDEN_LABELED:hidden.filter(r=>[...r.labels].some(l=>l.control===r && visible(l))).length,
                        ROLE_RADIOS:count('[role=radio]'), CHECKBOXES:count('input[type=checkbox],[role=checkbox]'),
                        EDITORS:count('textarea,[contenteditable=true]'), FRAMES:count('iframe'),
                        MEDIA:nodes(':is(.j-title,.f-richEditorText) :is(img,svg,canvas,math)').length};
                }
                """);
        counts.forEach((k,v) -> log.accept(prefix + k, ((Number) v).intValue()));
    }

    private static final String CHECK = """
            (doc, title) => {
                const norm = s => s.normalize('NFKC').replace(/[\\s:·、._-]+/g,'');
                const text = norm(document.body.innerText);
                return doc === document && text.includes(norm(title)) &&
                    !/承诺|本人同意|学术诚信|诚信声明|签署|我已阅读|缴费|剩余时间|计时|限时|自动交卷|自动提交|安全验证|草稿|已作答[1-9]/.test(text)
                    && !/(?<!不)(?<!不再)(计入|纳入|计分|算分|影响成绩|记录成绩)/.test(text)
                    && !document.querySelector('input[type=checkbox],textarea,[contenteditable=true],[role=checkbox],[role=radio]:not(input[type=radio])')
                    && ![...document.querySelectorAll('iframe')].some(f=>f.getClientRects().length && f.checkVisibility());
            }
            """;

    void verifyDocument() throws InputFailure {
        require(page.url().equals(url) && Boolean.TRUE.equals(document.evaluate(CHECK, title)));
    }

    // Keep the selectors scoped to the visible prompt and its own choices. Do not
    // read hidden fields, answer keys, explanations, arbitrary markup or URLs.
    private static final String READ = """
            doc => {
                if (doc !== document) return null;
                const visible = e => e && e.getClientRects().length && !e.closest('[hidden],[inert],[aria-hidden=true]') &&
                    e.checkVisibility({checkVisibilityCSS:true});
                const selector = '.j-title .j-richTxt,.j-title.j-richTxt';
                const titles = [...document.querySelectorAll(selector)];
                const controls = [...document.querySelectorAll('input[type=radio]')];
                const result = {total:titles.length, controls:controls.length, images:0, mapped:0,
                    missing:0, unsafe:0, ambiguous:0, supported:0, groups:[]};
                const clean = el => el.innerText.replace(/[\\u200B-\\u200F\\u2060\\uFEFF]/gu,'')
                    .trim().replace(/\\s+/gu,' ');
                const text = el => {
                    if (!visible(el) || el.closest('[data-answer],[data-solution]') ||
                        [...el.querySelectorAll('*')].some(child =>
                            !/^(P|BR|SPAN|DIV|B|STRONG|I|EM|U|FONT)$/.test(child.tagName) ||
                            child.matches('[data-answer],[data-solution],[data-latex],.katex,.MathJax') ||
                            child.hidden || child.getAttribute('aria-hidden')==='true' ||
                            getComputedStyle(child).display==='none' || getComputedStyle(child).visibility!=='visible' ||
                            Number(getComputedStyle(child).opacity)===0)) return '';
                    const s=clean(el), normalized=s.normalize('NFKC');
                    if (!s || s.length>1200 || /[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]/u.test(s)
                       || /(?:https?:|www\\.|mailto:|javascript:|file:|data:|@|<\\/?[a-z]|!\\[|(?:token|secret|password|userId|session|cookie|courseId|account|id)\\s*[:=]|学号|学校|账号|用户名|姓名|手机号|身份证|班级|得分|满分|成绩|正确答案|我的答案|你的答案|您的答案|参考答案|答案解析|解析[:：]|学生姓名|答题记录|已提交|教师评语|附件|见图|下图|如图|(?:\\d[ -]?){10}\\d)/iu.test(normalized)) return '';
                    return s;
                };
                const totals = [...document.body.innerText.matchAll(/共\\s*(\\d+)\\s*(?:道)?题/g)];
                if (totals.some(t=>Number(t[1])!==titles.length) || !titles.length || titles.length>40 ||
                    (!totals.length && titles.length!==10) || controls.length!==titles.length*4 ||
                    document.querySelector('[aria-busy=true],.pagination,[aria-label=分页]')) return result;
                const seen = new Set();
                for(const [i, t] of titles.entries()){
                    let group = t.parentElement;
                    while(group && group!==document.body && !group.querySelector('li input[type=radio]')) group=group.parentElement;
                    if (!group || group===document.body || !visible(t) || group.querySelectorAll(selector).length!==1) {
                        result.missing++; continue;
                    }
                    const radios=[...group.querySelectorAll('li input[type=radio]')];
                    if(radios.length!==4 || radios.some((r,k)=>!visible(r)||r.disabled||r.matches(':disabled')||
                        r.closest('[aria-disabled=true]')||r!==controls[i*4+k])){result.missing++;continue;}
                    const prompts=[...t.querySelectorAll('.f-richEditorText')];
                    const choices=radios.map(r=>[...r.closest('li').querySelectorAll('.f-richEditorText')]);
                    if(prompts.length>1 || choices.some(c=>c.length!==1)){result.missing++;continue;}
                    result.mapped++;
                    if(t.querySelector('img,svg,canvas,math') || radios.some(r=>r.closest('li').querySelector('img,svg,canvas,math'))){
                        result.images++;continue;
                    }
                    const fields=[prompts[0]||t,...choices.map(c=>c[0])].map(text);
                    if(fields.some(f=>!f)){result.unsafe++;continue;}
                    const keys=fields.map(f=>f.normalize('NFKC').replace(/\\s/gu,''));
                    const marks=radios.filter(r=>r.checked);
                    if(seen.has(keys[0]) || new Set(keys.slice(1)).size!==4 || marks.length>1){result.ambiguous++;continue;}
                    seen.add(keys[0]);
                    result.groups.push([fields,radios.indexOf(marks[0])]);
                }
                result.supported=result.groups.length;
                if(result.supported!==result.total) result.groups=[];
                return result;
            }
            """;

    Sheet snapshot() throws InputFailure {
        verifyDocument();
        var data = (Map<?, ?>) document.evaluate(READ);
        require(data != null);
        if (original == null) {
            for (var name : List.of("total","controls","mapped","images","unsafe","missing","ambiguous","supported"))
                log.accept("PAPER_" + name.toUpperCase(Locale.ROOT), (int) data.get(name));
        }
        var groups = (List<?>) data.get("groups");
        available(!groups.isEmpty() && groups.size() == (int) data.get("total"));
        var questions = new ArrayList<Question>();
        var state = new ArrayList<Integer>();
        for (var value : groups) {
            var group = (List<?>) value;
            var fields = (List<?>) group.getFirst();
            String prompt = (String) fields.getFirst();
            String question = MoocSnapshot.hash(target.attemptId(), prompt);
            var choices = new ArrayList<Choice>();
            for (int k = 1; k < fields.size(); k++) {
                String text = (String) fields.get(k);
                choices.add(new Choice(MoocSnapshot.hash(question, text), text));
            }
            questions.add(new Question(question, Kind.SINGLE, prompt, choices));
            state.add((int) group.getLast());
        }
        var current = new Sheet(target, questions);
        if (original == null) {
            require(state.stream().allMatch(k -> k == -1));
            original = current;
            checked = state;
        } else require(original.equals(current) && checked.equals(state));
        return current;
    }

    List<Integer> plan(QuizDraft draft) throws InputFailure {
        require(original != null && draft != null && draft.matches(original));
        var answers = new ArrayList<Integer>();
        for (int i = 0; i < draft.values().size(); i++) {
            var value = draft.values().get(i);
            require(value instanceof QuizDraft.Select);
            var options = original.questions().get(i).choices();
            int option = options.stream().map(Choice::id).toList().indexOf(((QuizDraft.Select) value).optionIds().getFirst());
            require(option >= 0);
            answers.add(option);
        }
        return List.copyOf(answers);
    }

    void select(int position, int option) throws InputFailure {
        require(checked.get(position) == -1 && option >= 0 && option < 4);
        var radio = page.locator("li input[type=radio]").nth(position * 4 + option);
        require(radio.isEnabled() && !radio.isChecked());
        radio.click(new com.microsoft.playwright.Locator.ClickOptions().setTimeout(4000));
        checked.set(position, option);
        snapshot();
    }
}
