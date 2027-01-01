package org.quietcampus.mooc;

import com.microsoft.playwright.ElementHandle;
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
    private boolean visual;
    private final boolean graded;
    private final boolean recovery;

    MoocExercisePaper(Page page, Target target, String title, BiConsumer<String, Integer> log) {
        this(page, target, title, log, false);
    }

    MoocExercisePaper(Page page, Target target, String title, BiConsumer<String, Integer> log, boolean graded) {
        this(page, target, title, log, graded, false);
    }

    MoocExercisePaper(Page page, Target target, String title, BiConsumer<String, Integer> log,
            boolean graded, boolean recovery) {
        this.graded = graded;
        this.recovery = recovery;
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
                    const norm = s => s.normalize('NFKC').replace(/[\\s:·、._-]+/g,'')
                        .replace(/(第[一二三四五六七八九十0-9]+周单元)测试/g,'$1测验');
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

    private void diagnoseRead() {
        var details = (Map<?, ?>) document.evaluate("""
                () => {
                    const titles = [...document.querySelectorAll('.j-title .j-richTxt,.j-title.j-richTxt')];
                    const controls = [...document.querySelectorAll('input[type=radio]')];
                    const totals = [...document.body.innerText.matchAll(/共\\s*(\\d+)\\s*(?:道)?题/g)];
                    const visible = e => e.getClientRects().length && !e.closest('[hidden],[inert],[aria-hidden=true]')
                        && e.checkVisibility({checkVisibilityCSS:true, checkOpacity:true});
                    const count = s => ({TOTAL: document.querySelectorAll(s).length,
                        VISIBLE: [...document.querySelectorAll(s)].filter(visible).length});
                    const busy = count('[aria-busy=true]');
                    const pagination = count('.pagination');
                    const label = count('[aria-label=分页]');
                    let reason = 'NONE';
                    if (totals.some(t => Number(t[1]) !== titles.length)) reason = 'TOTAL_MISMATCH';
                    else if (!titles.length) reason = 'NO_TITLES';
                    else if (titles.length > 40) reason = 'TOO_MANY_TITLES';
                    else if (!totals.length && titles.length !== 10) reason = 'NO_TOTAL_MATCH';
                    else if (controls.length !== titles.length * 4) reason = 'RADIO_COUNT';
                    else if (busy.VISIBLE) reason = 'BUSY_VISIBLE';
                    else if (pagination.VISIBLE) reason = 'PAGINATION_VISIBLE';
                    else if (label.VISIBLE) reason = 'ARIA_PAGE_VISIBLE';
                    return {REASON: reason, TITLES: titles.length, RADIOS: controls.length,
                        TOTAL_MATCHES: totals.length, TOTAL_MISMATCH: totals.filter(t => Number(t[1]) !== titles.length).length,
                        BUSY_TOTAL: busy.TOTAL, BUSY_VISIBLE: busy.VISIBLE,
                        PAGINATION_TOTAL: pagination.TOTAL, PAGINATION_VISIBLE: pagination.VISIBLE,
                        LABEL_TOTAL: label.TOTAL, LABEL_VISIBLE: label.VISIBLE};
                }
                """);
        details.forEach((key, value) -> {
            if ("REASON".equals(key)) log.accept("PAPER_READ_REASON_" + value, 1);
            else log.accept("PAPER_READ_" + key, ((Number) value).intValue());
        });
    }

    // Only return classifications. The default state of a checkbox is never consent.
    static MoocExercise.EntryStop entryStop(Page page) {
        return entryStop(page, false);
    }

    static MoocExercise.EntryStop entryStop(Page page, boolean graded) {
        String value = (String) page.evaluate("""
                graded => {
                    const t = document.body?.innerText.replace(/\\s/g,'') || '';
                    const start = [...document.querySelectorAll('a,button,[role=button],input[type=button]')]
                        .some(e => e.getClientRects().length && !e.closest('[hidden],[inert],[aria-hidden=true]')
                            && e.checkVisibility({checkVisibilityCSS:true, checkOpacity:true})
                            && /^(开始|进入|继续|重新)(作答|答题|测试|测验|考试)$/.test((e.innerText || e.value || '').trim()));
                    const pledge = /学术诚信|诚信承诺|独立完成|独立作答|本人承诺|我承诺|我保证本测验/.test(t);
                    const grade = /取最高(?:得分|分|成绩)(?:作为|为)(?:最终|本次|测验)?成绩|(?<!不)(?<!不再)(?:计入|纳入)(?:课程|最终|总)?成绩/.test(t);
                    if (!graded) {
                        if (pledge && grade) return 'PLEDGE_AND_GRADE';
                        if (pledge) return 'PLEDGE';
                        if (grade) return 'GRADE';
                    }
                    return start ? 'START_PAGE' : 'NONE';
                }
                """, graded);
        return MoocExercise.EntryStop.valueOf(value);
    }

    private static final String CHECK = """
            (doc, [title, graded, recovery, progress]) => {
                const norm = s => s.normalize('NFKC').replace(/[\\s:·、._-]+/g,'')
                        .replace(/(第[一二三四五六七八九十0-9]+周单元)测试/g,'$1测验');
                const text = norm(document.body.innerText);
                const visible = e => e.getClientRects().length && !e.closest('[hidden],[inert],[aria-hidden=true]')
                    && e.checkVisibility({checkVisibilityCSS:true, checkOpacity:true});
                const control = [...document.querySelectorAll(
                    'input[type=checkbox],textarea,[contenteditable=true],[role=checkbox],[role=radio]:not(input[type=radio])')]
                    .some(visible);
                const consent = /承诺|本人同意|学术诚信|诚信声明|签署|我已阅读/.test(text);
                const answered = /已作答[1-9]/.test(text);
                const blocked = /缴费|剩余时间|计时|限时|自动交卷|自动提交|安全验证|草稿/.test(text);
                // A fresh paper may start reporting answered items after our first verified click.
                // Any mark outside this execution's read-back set still stops the next write.
                if (graded && !recovery && !progress.length && doc.querySelector('input[type=radio]:checked'))
                    return false;
                if (progress.length) {
                    const radios = [...doc.querySelectorAll('input[type=radio]')];
                    if (radios.length !== progress.length * 4 ||
                        radios.some((r,i) => r.checked !== (progress[Math.floor(i/4)] === i%4))) return false;
                }
                return doc === document && text.includes(norm(title)) &&
                    (!consent || graded) && !blocked
                    && (!answered || recovery || progress.some(option => option >= 0))
                    && (graded || !/(?<!不)(?<!不再)(计入|纳入|计分|算分|影响成绩|记录成绩)/.test(text))
                    && !control
                    && ![...document.querySelectorAll('iframe')].some(f=>f.getClientRects().length && f.checkVisibility());
            }
            """;

    /** Classification only; never returns page text. Invalid content still fails verifyDocument. */
    void diagnose(BiConsumer<String, Integer> sink) {
        sink.accept("DOCUMENT_URL_MATCH", page.url().equals(url) ? 1 : 0);
        var checks = (Map<?, ?>) document.evaluate("""
                (doc, title) => {
                    const norm = s => s.normalize('NFKC').replace(/[\\s:·、._-]+/g,'');
                    const text = norm(document.body.innerText);
                    const visible = e => e.getClientRects().length && !e.closest('[hidden],[inert],[aria-hidden=true]')
                        && e.checkVisibility({checkVisibilityCSS:true, checkOpacity:true});
                    return {
                        IDENTITY: doc === document,
                        TITLE_MISSING: !text.includes(norm(title)),
                        CONSENT: /承诺|本人同意|学术诚信|诚信声明|签署|我已阅读/.test(text),
                        PAYMENT: /缴费/.test(text),
                        TIMER: /剩余时间|计时|限时/.test(text),
                        AUTOMATION: /自动交卷|自动提交|安全验证/.test(text),
                        DRAFT: /草稿/.test(text),
                        ANSWERED: /已作答[1-9]/.test(text),
                        GRADE: /(?<!不)(?<!不再)(计入|纳入|计分|算分|影响成绩|记录成绩)/.test(text),
                        CONTROLS: [...document.querySelectorAll(
                            'input[type=checkbox],textarea,[contenteditable=true],[role=checkbox],[role=radio]:not(input[type=radio])')]
                            .some(visible),
                        FRAMES: [...document.querySelectorAll('iframe')].some(f =>
                            f.getClientRects().length && f.checkVisibility())
                    };
                }
                """, title);
        checks.forEach((key, value) -> sink.accept("DOCUMENT_STOP_" + key, Boolean.TRUE.equals(value) ? 1 : 0));
        var controls = (Map<?, ?>) document.evaluate("""
                () => {
                    const visible = e => e.getClientRects().length && !e.closest('[hidden],[inert],[aria-hidden=true]')
                        && e.checkVisibility({checkVisibilityCSS:true, checkOpacity:true});
                    const count = selector => {
                        const all = [...document.querySelectorAll(selector)];
                        const result = {TOTAL: all.length, VISIBLE: all.filter(visible).length,
                            DISABLED: all.filter(e => e.matches(':disabled')).length,
                            CHECKED: all.filter(e => e.checked === true).length,
                            QUIZ: all.filter(e => e.closest('.j-title,li')).length,
                            FORM: all.filter(e => e.closest('form')).length,
                            DIALOG: all.filter(e => e.closest('dialog,[role=dialog],.m-dialog,[aria-modal=true]')).length};
                        return result;
                    };
                    return {CHECKBOX: count('input[type=checkbox]'), TEXTAREA: count('textarea'),
                        EDITABLE: count('[contenteditable=true]'), ROLE_CHECKBOX: count('[role=checkbox]'),
                        ROLE_RADIO: count('[role=radio]:not(input[type=radio])')};
                }
                """);
        controls.forEach((kind, value) -> {
            ((Map<?, ?>) value).forEach((name, count) ->
                    sink.accept("DOCUMENT_CONTROL_" + kind + "_" + name, ((Number) count).intValue()));
        });
    }

    void verifyDocument() throws InputFailure {
        require(entryStop(page, graded) == MoocExercise.EntryStop.NONE);
        require(page.url().equals(url)
                && Boolean.TRUE.equals(document.evaluate(CHECK, List.of(title, graded, recovery,
                        graded && visual && !recovery ? checked : List.of()))));
    }

    // Keep the selectors scoped to the visible prompt and its own choices. Do not
    // read hidden fields, answer keys, explanations, arbitrary markup or URLs.
    private static final String READ = """
            (doc, review) => {
                if (doc !== document) return null;
                const visible = e => e && e.getClientRects().length && !e.closest('[hidden],[inert],[aria-hidden=true]') &&
                    e.checkVisibility({checkVisibilityCSS:true});
                const usable = r => visible(r) || !!(r.labels && [...r.labels].some(visible));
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
                const totals = review ? [] : [...document.body.innerText.matchAll(/共\\s*(\\d+)\\s*(?:道)?题/g)];
                if (totals.some(t=>Number(t[1])!==titles.length) || !titles.length || titles.length>40 ||
                    (!totals.length && titles.length!==10) || controls.length!==titles.length*4 ||
                    [...document.querySelectorAll('[aria-busy=true],.pagination,[aria-label=分页]')].some(visible)) return result;
                const seen = new Set();
                for(const [i, t] of titles.entries()){
                    let group = t.parentElement;
                    while(group && group!==document.body && !group.querySelector('li input[type=radio]')) group=group.parentElement;
                    if (!group || group===document.body || !visible(t) || group.querySelectorAll(selector).length!==1) {
                        result.missing++; continue;
                    }
                    const radios=[...group.querySelectorAll('li input[type=radio]')];
                    if(radios.length!==4 || radios.some((r,k)=>!usable(r)||r!==controls[i*4+k]||
                        (review ? !r.disabled : r.disabled||r.matches(':disabled')||r.closest('[aria-disabled=true]')))){
                        result.missing++;continue;
                    }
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
                    // Review copies contain original positions only. Never access a previous selection.
                    const marks=review ? [] : radios.filter(r=>r.checked);
                    if(seen.has(keys[0]) || new Set(keys.slice(1)).size!==4 || marks.length>1){result.ambiguous++;continue;}
                    seen.add(keys[0]);
                    result.groups.push([fields,review ? i : radios.indexOf(marks[0])]);
                }
                result.supported=result.groups.length;
                if(!review && result.supported!==result.total) result.groups=[];
                return result;
            }
            """;

    static List<MoocExercise.ReviewQuestion> history(Page page, BiConsumer<String,Integer> log) throws InputFailure {
        var doc = page.evaluateHandle("document");
        try {
            var data = (Map<?, ?>) doc.evaluate(READ, true);
            require(data != null);
            for (var key : List.of("total","controls","mapped","images","missing","unsafe","ambiguous","supported"))
                log.accept("REVIEW_" + key.toUpperCase(Locale.ROOT), (int) data.get(key));
            require((int)data.get("total") == 10 && (int)data.get("controls") == 40
                    && (int)data.get("mapped") == 10);
            var result = new ArrayList<MoocExercise.ReviewQuestion>();
            for (var row : (List<?>) data.get("groups")) {
                var pair = (List<?>) row;
                var fields = ((List<?>) pair.getFirst()).stream().map(String.class::cast).toList();
                result.add(new MoocExercise.ReviewQuestion((int)pair.getLast(), fields.getFirst(), fields.subList(1,5)));
            }
            return List.copyOf(result);
        } finally {
            doc.dispose();
        }
    }

    Sheet snapshot() throws InputFailure {
        verifyDocument();
        var data = (Map<?, ?>) document.evaluate(READ);
        require(data != null);
        if (original == null) {
            for (var name : List.of("total","controls","mapped","images","unsafe","missing","ambiguous","supported"))
                log.accept("PAPER_" + name.toUpperCase(Locale.ROOT), (int) data.get(name));
            if (((List<?>) data.get("groups")).size() != (int) data.get("total")) {
                try {
                    diagnoseRead();
                } catch (RuntimeException ignored) {}
            }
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

    void stageVisual(List<Integer> answers) throws InputFailure {
        require(answers != null && answers.size() == 10 && answers.stream().allMatch(v -> v != null && v >= 0 && v < 4));
        visual = true;
        checked = new ArrayList<>(Collections.nCopies(answers.size(), -1));
    }

    boolean visual() { return visual; }

    boolean sameSelections(List<Integer> expected) throws InputFailure {
        log.accept("SELECT_SCAN_BEGIN", 1);
        require(expected != null && expected.size() == 10);
        var marks = (List<?>) document.evaluate("""
                () => [...document.querySelectorAll('input[type=radio]')].map(r => r.checked ? 1 : 0)
                """);
        int total = marks == null ? -1 : marks.size();
        log.accept("SELECT_RADIOS", Math.max(total, 0));
        require(marks != null && total == 40);
        int checked = 0, empty = 0, multiple = 0, different = 0;
        int firstEmpty = 0, firstMultiple = 0, firstDifferent = 0;
        for (int i = 0; i < 10; i++) {
            int selected = -1;
            int group = 0;
            for (int k = 0; k < 4; k++) {
                if (!Integer.valueOf(1).equals(marks.get(i * 4 + k))) continue;
                group++;
                if (selected == -1) selected = k;
            }
            checked += group;
            if (group == 0) {
                empty++;
                if (firstEmpty == 0) firstEmpty = i + 1;
            } else if (group > 1) {
                multiple++;
                if (firstMultiple == 0) firstMultiple = i + 1;
            } else if (selected != expected.get(i)) {
                different++;
                if (firstDifferent == 0) firstDifferent = i + 1;
            }
        }
        log.accept("SELECT_CHECKED", checked);
        log.accept("SELECT_EMPTY", empty);
        log.accept("SELECT_MULTI", multiple);
        log.accept("SELECT_DIFF", different);
        log.accept("SELECT_FIRST_EMPTY", firstEmpty);
        log.accept("SELECT_FIRST_MULTI", firstMultiple);
        log.accept("SELECT_FIRST_DIFF", firstDifferent);
        boolean matched = empty == 0 && multiple == 0 && different == 0;
        log.accept("SELECT_MATCH", matched ? 1 : 0);
        require(matched);
        log.accept("SELECT_SCAN_END", 1);
        return true;
    }

    void select(int position, int option) throws InputFailure {
        require(checked.get(position) == -1 && option >= 0 && option < 4);
        var radio = page.locator("li input[type=radio]").nth(position * 4 + option);
        require(radio.isEnabled());
        if (!radio.isChecked()) {
            if (radio.isVisible()) {
                radio.click(new com.microsoft.playwright.Locator.ClickOptions().setTimeout(4000));
            } else {
                var label = radio.evaluateHandle("""
                        r => [...(r.labels || [])].find(l => l.getClientRects().length &&
                            !l.closest('[hidden],[inert],[aria-hidden=true]') &&
                            l.checkVisibility({checkVisibilityCSS:true,checkOpacity:true})) || null
                        """);
                try {
                    var element = label.asElement();
                    require(element != null);
                    element.click(new ElementHandle.ClickOptions().setTimeout(4000));
                } finally {
                    label.dispose();
                }
            }
            page.waitForCondition(radio::isChecked, new Page.WaitForConditionOptions().setTimeout(2500));
        }
        checked.set(position, option);
        if (visual) {
            require(radio.isChecked());
            for (int k = 0; k < 4; k++)
                if (k != option) require(!page.locator("li input[type=radio]").nth(position * 4 + k).isChecked());
        } else {
            snapshot();
        }
    }
}
