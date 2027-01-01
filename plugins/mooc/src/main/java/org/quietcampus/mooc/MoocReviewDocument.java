package org.quietcampus.mooc;

import com.microsoft.playwright.ElementHandle;
import com.microsoft.playwright.JSHandle;
import com.microsoft.playwright.Page;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;
import org.quietcampus.mooc.MoocReview.Batch;
import org.quietcampus.mooc.MoocReview.Part;
import org.quietcampus.mooc.MoocReview.Question;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

import static org.quietcampus.mooc.MoocConnector.require;

/** Reads only the already isolated, disabled history form. DOM references never leave this reader. */
final class MoocReviewDocument {
    private MoocReviewDocument() {}

    // Before isolation, observe only structure and loading state. No scrolling, fetch, decode or field text.
    private static final String MEASURE = """
            doc => {
                const find = s => [...doc.querySelectorAll(s)];
                const selector = '.j-title .j-richTxt,.j-title.j-richTxt';
                const titles = find(selector), controls = find('input[type=radio]');
                const busy = find('[aria-busy=true]'), loading = find('.loading');
                const pagers = find('.pagination,[aria-label=分页]');
                const shown = nodes => nodes.filter(e => e.getClientRects().length &&
                    e.checkVisibility({checkVisibilityCSS:true,checkOpacity:true})).length;
                const fields = [...titles,...controls.flatMap(r=>[...r.closest('li')?.querySelectorAll('.f-richEditorText') || []])];
                const media = [...new Set(fields.flatMap(e=>[...e.querySelectorAll('img,svg,canvas,math,.katex,.MathJax')]))];
                const imgs = media.filter(e=>e.localName==='img');
                // An unrelated hidden site widget can stay busy throughout a complete review.
                // A busy ancestor or any descendant of a question still blocks both reads.
                const groups = titles.map(title => {
                    let group = title.parentElement;
                    while (group && group !== doc.body && !group.querySelector('li input[type=radio]'))
                        group = group.parentElement;
                    return group;
                });
                const relevant = busy.filter(e => groups.some(g => !g || g.contains(e) || e.contains(g))
                    || fields.some(f => f.contains(e) || e.contains(f)) || controls.some(r => e.contains(r)));
                const counts = {
                    DOC:Number(doc===document), TITLES:titles.length, TITLES_VISIBLE:shown(titles),
                    RADIOS:controls.length, DISABLED:controls.filter(e=>e.disabled).length,
                    BUSY:busy.length, BUSY_VISIBLE:shown(busy), BUSY_RELEVANT:relevant.length,
                    PAGER:pagers.length, PAGER_VISIBLE:shown(pagers),
                    LOADING:loading.length, LOADING_VISIBLE:shown(loading), FIELDS:fields.length,
                    MEDIA:media.length, IMG:imgs.length, PENDING:imgs.filter(e=>!e.complete).length,
                    BROKEN:imgs.filter(e=>e.complete && (!e.naturalWidth || !e.naturalHeight)).length,
                    FORMULAS:media.filter(e=>e.matches('math,.katex,.MathJax,[data-latex]')).length,
                    FONTS:Number(doc.fonts?.status==='loading')
                };
                const ready = counts.DOC && counts.TITLES===10 && counts.RADIOS===40 && counts.DISABLED===40 &&
                    !counts.BUSY_VISIBLE && !counts.BUSY_RELEVANT && !counts.PAGER && !counts.LOADING_VISIBLE;
                return {selector,titles,controls,counts,ready,nodes:[...fields,...controls,...media]};
            }
            """;

    // Shared by the live reader and writer. Only native choices in the same question block
    // are mapped. Any unassigned control (including a declaration) invalidates the mapping.
    static final String MAP_LIVE = """
            doc => {
                const selector = '.j-title .j-richTxt,.j-title.j-richTxt';
                const input = 'input[type=radio],input[type=checkbox]';
                const titles = [...doc.querySelectorAll(selector)], controls = [...doc.querySelectorAll(input)];
                const groups = [], fields = [], names = new Set();
                const visible = e => e.getClientRects().length && !e.closest('[hidden],[inert],[aria-hidden=true]') &&
                    e.checkVisibility({checkVisibilityCSS:true,checkOpacity:true});
                const usable = r => visible(r) || [...r.labels].some(l=>r.closest('li')?.contains(l) && visible(l));
                const fail = error => ({error,index:groups.length});
                const totals = [...doc.body.innerText.normalize('NFKC').matchAll(/共\\s*(\\d+)\\s*(?:道)?题/g)];
                if (doc !== document || !titles.length || totals.some(t=>Number(t[1])!==titles.length))
                    return fail(7);
                if ([...doc.querySelectorAll('textarea,[contenteditable=true],.pagination,[aria-label=分页]')]
                        .some(visible)) return fail(8);
                // A course search box in the site header is outside the answer sheet.
                const editors = [...doc.querySelectorAll('input[type=text]')].filter(visible);
                if (editors.some(e => !(e.compareDocumentPosition(titles[0]) & Node.DOCUMENT_POSITION_FOLLOWING)
                        || !(e.closest('header,nav,[role=search],[role=banner],[role=navigation],.m-search')
                            || e.matches('[placeholder*=搜],[aria-label*=搜]')))) return fail(9);
                let offset = 0;
                for (const title of titles) {
                    let block = title.parentElement;
                    while (block && block!==doc.body && !block.querySelector(input)) block=block.parentElement;
                    if (!block || block===doc.body || !visible(title) || block.querySelectorAll(selector).length!==1)
                        return fail(2);
                    const options = [...block.querySelectorAll(input)];
                    if (editors.some(e => block.contains(e))) return fail(9);
                    const multiple = options[0].type==='checkbox';
                    const label = [...block.querySelectorAll('.j-type,.question-type,[data-role=type],.j-title')]
                        .filter(visible).map(e=>e.innerText.trim()).join(' ');
                    const single = /单(?:项)?选(?:择)?题/.test(label);
                    const multi = /多(?:项)?选(?:择)?题/.test(label);
                    if (multiple ? !multi || single : multi) return fail(8);
                    if (options.length<2 || options.length>26 || options.some((r,k)=>
                        r!==controls[offset+k] || r.type!==options[0].type || !usable(r) ||
                        r.matches(':disabled') || r.closest('[aria-disabled=true]'))) return fail(2);
                    if (!multiple && options[0].name) {
                        if (names.has(options[0].name) || options.some(r=>r.name!==options[0].name)) return fail(2);
                        names.add(options[0].name);
                    }
                    fields.push(title);
                    for (const r of options) {
                        const li = r.closest('li');
                        if (!li || !block.contains(li) || li.querySelectorAll(input).length!==1 ||
                            li.querySelectorAll('.f-richEditorText').length!==1) return fail(2);
                        const field = li.querySelector('.f-richEditorText');
                        if (!visible(field) || field.contains(r)) return fail(2);
                        fields.push(field);
                    }
                    groups.push({options,multiple});
                    offset+=options.length;
                }
                if (offset!==controls.length) return fail(2);
                return {groups,controls,fields};
            }
            """;

    private static final String MEASURE_LIVE = """
            doc => {
                const find = s => [...doc.querySelectorAll(s)];
                const selector = '.j-title .j-richTxt,.j-title.j-richTxt';
                const titles = find(selector), controls = find('input[type=radio],input[type=checkbox]');
                const busy = find('[aria-busy=true]'), loading = find('.loading');
                const pagers = find('.pagination,[aria-label=分页]');
                const shown = nodes => nodes.filter(e => e.getClientRects().length &&
                    e.checkVisibility({checkVisibilityCSS:true,checkOpacity:true})).length;
                const usable = r => (r.getClientRects().length && !r.closest('[hidden],[inert],[aria-hidden=true]') &&
                    r.checkVisibility({checkVisibilityCSS:true,checkOpacity:true})) ||
                    (r.labels && [...r.labels].some(l => l.getClientRects().length &&
                        !l.closest('[hidden],[inert],[aria-hidden=true]') &&
                        l.checkVisibility({checkVisibilityCSS:true,checkOpacity:true})));
                const fields = [...titles,...controls.flatMap(r=>[...r.closest('li')?.querySelectorAll('.f-richEditorText') || []])];
                const media = [...new Set(fields.flatMap(e=>[...e.querySelectorAll('img,svg,canvas,math,.katex,.MathJax')]))];
                const imgs = media.filter(e=>e.localName==='img');
                const counts = {
                    DOC:Number(doc===document), TITLES:titles.length, TITLES_VISIBLE:shown(titles),
                    CONTROLS:controls.length, RADIOS:controls.filter(r=>r.type==='radio').length,
                    CHECKBOXES:controls.filter(r=>r.type==='checkbox').length, DISABLED:controls.filter(e=>e.disabled).length,
                    CHECKED:controls.filter(e=>e.checked).length, USABLE:controls.filter(usable).length,
                    BUSY:busy.length, BUSY_VISIBLE:shown(busy),
                    PAGER:pagers.length, PAGER_VISIBLE:shown(pagers),
                    LOADING:loading.length, LOADING_VISIBLE:shown(loading), FIELDS:fields.length,
                    MEDIA:media.length, IMG:imgs.length, PENDING:imgs.filter(e=>!e.complete).length,
                    BROKEN:imgs.filter(e=>e.complete && (!e.naturalWidth || !e.naturalHeight)).length,
                    FORMULAS:media.filter(e=>e.matches('math,.katex,.MathJax,[data-latex]')).length,
                    FONTS:Number(doc.fonts?.status==='loading')
                };
                const ready = counts.DOC && counts.TITLES>0 && counts.CONTROLS>=2*counts.TITLES &&
                    counts.DISABLED===0 && counts.USABLE===counts.CONTROLS &&
                    !counts.BUSY_VISIBLE && !counts.PAGER_VISIBLE && !counts.LOADING_VISIBLE;
                return {selector,titles,controls,counts,ready,nodes:[...fields,...controls,...media]};
            }
            """;

    private static final String OBSERVER = """
            doc => {
                const measure = %s;
                let previous = [], signature, since;
                return () => {
                    const {counts,ready,nodes} = measure(doc);
                    const next = JSON.stringify(counts);
                    if (signature!==next || nodes.length!==previous.length || nodes.some((n,i)=>n!==previous[i])) {
                        signature = next;
                        previous = nodes;
                        since = performance.now();
                    }
                    const complete = ready && counts.TITLES_VISIBLE===10 && counts.FIELDS===50 &&
                        !counts.PENDING && !counts.BROKEN && !counts.FONTS;
                    return {counts,stable:Boolean(complete && performance.now()-since>=350)};
                };
            }
            """.formatted(MEASURE);

    private static final String OBSERVER_LIVE = """
            doc => {
                const measure = %s;
                let previous = [], signature, since;
                return () => {
                    const {counts,ready,nodes} = measure(doc);
                    const next = JSON.stringify(counts);
                    if (signature!==next || nodes.length!==previous.length || nodes.some((n,i)=>n!==previous[i])) {
                        signature = next;
                        previous = nodes;
                        since = performance.now();
                    }
                    const complete = ready && counts.TITLES_VISIBLE===counts.TITLES && counts.FIELDS===counts.TITLES+counts.CONTROLS &&
                        !counts.PENDING && !counts.BROKEN && !counts.FONTS;
                    return {counts,stable:Boolean(complete && performance.now()-since>=350)};
                };
            }
            """.formatted(MEASURE_LIVE);

    private static void counts(Object values, String stage, BiConsumer<String,Integer> log) {
        ((Map<?,?>) values).forEach((key,n) -> log.accept("REVIEW_" + stage + "_" + key, ((Number) n).intValue()));
    }

    static void awaitStable(Page page, JSHandle document, BiConsumer<String,Integer> log)
            throws InputFailure, InterruptedException {
        interrupted();
        JSHandle observer = document.evaluateHandle(OBSERVER);
        try {
            counts(observer.evaluate("sample=>sample().counts"), "PRE", log);
            page.waitForCondition(() -> Thread.currentThread().isInterrupted() || page.isClosed()
                    || Boolean.TRUE.equals(observer.evaluate("sample=>sample().stable")),
                    new Page.WaitForConditionOptions().setTimeout(10000));
            interrupted();
            require(!page.isClosed());
            var finalSample = (Map<?,?>) observer.evaluate("sample=>sample()");
            counts(finalSample.get("counts"), "READY", log);
            require(Boolean.TRUE.equals(finalSample.get("stable")));
        } catch (com.microsoft.playwright.TimeoutError timeout) {
            counts(observer.evaluate("sample=>sample().counts"), "TIME", log);
            log.accept("REVIEW_SETTLE_TIMEOUT", 1);
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        } catch (com.microsoft.playwright.PlaywrightException lost) {
            log.accept("REVIEW_OBSERVER_LOST", 1);
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        } finally {
            observer.dispose();
        }
    }

    // Text nodes and media ordinals alternate in document order. Do not serialize HTML, attributes,
    // radio values, style hints or URLs. The separate key is never a question field.
    private static final String COLLECT = """
            doc => {
                const {selector,titles,controls,counts,ready} = (%s)(doc);
                const media = 'img,svg,canvas';
                const visible = e => e.getClientRects().length && !e.closest('[hidden],[inert],[aria-hidden=true]')
                    && e.checkVisibility({checkVisibilityCSS:true,checkOpacity:true});
                const clean = s => s.replace(/[\\u200B-\\u200F\\u2060\\uFEFF]/gu,'').replace(/\\s+/gu,' ').trim();
                const unsafe = s => /(?:[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]|https?:|www\\.|mailto:|javascript:|file:|data:|@|<\\/?[a-z]|!\\[|(?:token|secret|password|userId|session|cookie|courseId|account|id)\\s*[:=]|学号|学校|账号|用户名|姓名|手机号|身份证|班级|得分|满分|成绩|正确答案|标准答案|我的答案|你的答案|您的答案|参考答案|答案解析|解析[:：]|学生姓名|答题记录|已提交|教师评语|附件|(?:\\d[ -]?){10}\\d)/iu.test(s.normalize('NFKC'));
                const excluded = '[data-answer],[data-solution],[data-correct],[data-analysis],.analysis,.j-analysis,.explanation,.j-explain,.j-answer';
                const images = [], rows = [], keys = [];
                let index = -1, slot = -1;
                const check = (ok, code) => { if (!ok) throw code; };
                const key = group => {
                    let value = 0;
                    for (const e of group.querySelectorAll('p,span,div,strong,b,label,dt,td')) {
                        if (e.closest('li,.j-title,.f-richEditorText,.analysis,.j-analysis,.explanation,[data-analysis],[data-solution]') || !visible(e)) continue;
                        const first = e.firstChild;
                        if (first?.nodeType !== 3 || !/^\\s*(标准答案|正确答案)/u.test(first.data)) continue;
                        let label = clean(first.data).normalize('NFKC').replace(/\\s/g,'');
                        if (first.nextSibling || /^(标准答案|正确答案):?$/.test(label)) {
                            let next = first.nextSibling || e.nextSibling;
                            while (next?.nodeType===3 && !clean(next.data)) next = next.nextSibling;
                            if (next?.nodeType === 3) label += clean(next.data);
                            else if (next?.nodeType === 1 && visible(next) && !next.childElementCount &&
                                     !next.matches(excluded + ',.my-answer,.user-answer')) label += clean(next.innerText);
                            else return 0;
                            if (next.nextSibling) return 0;
                        }
                        const m = label.match(/^(?:标准答案|正确答案):?([A-D])$/);
                        if (!m || (value && value !== m[1].charCodeAt(0))) return 0;
                        value = m[1].charCodeAt(0);
                    }
                    return value;
                };
                const field = root => {
                    const parts = [];
                    let text = '';
                    const flush = () => {
                        const s = clean(text);
                        if (s) parts.push(s);
                        text = '';
                    };
                    const walk = e => {
                        if (e.nodeType === 3) { text += e.data; return; }
                        if (e.nodeType !== 1) return;
                        check(!e.matches(excluded) && !e.hidden, 3);
                        if (e.matches(media)) {
                            check(visible(e) && !/correct|wrong|right[-_]?icon|avatar|score|result|答案|正确|错误|头像|勾选/i.test(
                                [e.getAttribute('class'),e.getAttribute('alt'),e.getAttribute('title'),e.getAttribute('aria-label')].join(' ')), 4);
                            check(!e.querySelector('foreignObject,image,use,script,a,animate,animateTransform'), 4);
                            check(!unsafe(clean(e.textContent)), 4);
                            if (e.localName === 'img') check(e.complete && e.naturalWidth && e.naturalHeight, 5);
                            flush();
                            parts.push(images.length);
                            images.push(e);
                            return;
                        }
                        check(!e.matches('[data-latex],.katex,.MathJax') &&
                            /^(P|BR|SPAN|DIV|B|STRONG|I|EM|U|FONT|SUP|SUB)$/.test(e.tagName), 3);
                        const css = getComputedStyle(e);
                        check(css.display!=='none' && css.visibility==='visible' && css.opacity!=='0'
                            && e.getAttribute('aria-hidden')!=='true' && css.backgroundImage==='none', 3);
                        const block = /^(P|DIV|BR)$/.test(e.tagName);
                        if (block) text += ' ';
                        if (e.tagName==='SUP' || e.tagName==='SUB') text += e.tagName==='SUP' ? '^{' : '_{';
                        for (const child of e.childNodes) walk(child);
                        if (e.tagName==='SUP' || e.tagName==='SUB') text += '}';
                        if (block) text += ' ';
                    };
                    check(visible(root) && !root.closest(excluded), 3);
                    walk(root);
                    flush();
                    const joined = parts.filter(p=>typeof p==='string').join('');
                    check(parts.length && joined.length<=1200 && !unsafe(joined), 3);
                    return parts;
                };
                try {
                    check(ready, 1);
                    for (const [i,title] of titles.entries()) {
                        index = i; slot = -1;
                        let group = title.parentElement;
                        while (group && group!==doc.body && !group.querySelector('li input[type=radio]')) group=group.parentElement;
                        check(group && group!==doc.body && group.querySelectorAll(selector).length===1 && visible(title), 2);
                        const radios = [...group.querySelectorAll('li input[type=radio]')];
                        check(!group.querySelector('input[type=checkbox],textarea,[contenteditable=true]') &&
                            radios.length===4 && radios.every((r,k)=>r===controls[4*i+k] && r.disabled &&
                                r.getClientRects().length && !r.closest('[hidden],[inert],[aria-hidden=true]') &&
                                r.checkVisibility({checkVisibilityCSS:true})), 2);
                        const containers = [title,...radios.map(r=>r.closest('li'))];
                        const fields = containers.map((container,k)=>{
                            slot = k;
                            const rich = container.querySelectorAll('.f-richEditorText');
                            check(rich.length===1 || (!k && rich.length===0), 2);
                            const root = rich[0] || container;
                            check([...container.querySelectorAll(media)].every(e=>root.contains(e) ||
                                e.closest('[data-correct],.j-icon,.u-icon,.correct-icon,.wrong-icon')), 4);
                            return field(root);
                        });
                        check(!/(见图|下图|如图)/.test(fields.flat().join('')) ||
                            fields.flat().some(p=>typeof p==='number'), 5);
                        rows.push(fields);
                        keys.push(key(group));
                    }
                    return {rows, keys, images, counts, error:0};
                } catch (code) {
                    return {error:Number.isInteger(code)?code:6,index,slot,counts};
                }
            }
            """.formatted(MEASURE);

    private static final String COLLECT_LIVE = """
            doc => {
                const {selector,titles,controls,counts,ready} = (%s)(doc);
                const media = 'img,svg,canvas';
                const visible = e => e.getClientRects().length && !e.closest('[hidden],[inert],[aria-hidden=true]')
                    && e.checkVisibility({checkVisibilityCSS:true,checkOpacity:true});
                const usable = r => visible(r) || !!(r.labels && [...r.labels].some(visible));
                const clean = s => s.replace(/[\\u200B-\\u200F\\u2060\\uFEFF]/gu,'').replace(/\\s+/gu,' ').trim();
                const unsafe = s => /(?:[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]|https?:|www\\.|mailto:|javascript:|file:|data:|@|<\\/?[a-z]|!\\[|(?:token|secret|password|userId|session|cookie|courseId|account|id)\\s*[:=]|学号|学校|账号|用户名|姓名|手机号|身份证|班级|得分|满分|成绩|正确答案|标准答案|我的答案|你的答案|您的答案|参考答案|答案解析|解析[:：]|学生姓名|答题记录|已提交|教师评语|附件|(?:\\d[ -]?){10}\\d)/iu.test(s.normalize('NFKC'));
                const excluded = '[data-answer],[data-solution],[data-correct],[data-analysis],.analysis,.j-analysis,.explanation,.j-explain,.j-answer';
                const images = [], rows = [];
                let index = -1, slot = -1;
                const check = (ok, code) => { if (!ok) throw code; };
                const field = root => {
                    const parts = [];
                    let text = '';
                    const flush = () => {
                        const s = clean(text);
                        if (s) parts.push(s);
                        text = '';
                    };
                    const walk = e => {
                        if (e.nodeType === 3) { text += e.data; return; }
                        if (e.nodeType !== 1) return;
                        check(!e.matches(excluded) && !e.hidden, 3);
                        if (e.matches(media)) {
                            check(visible(e) && !/correct|wrong|right[-_]?icon|avatar|score|result|答案|正确|错误|头像|勾选/i.test(
                                [e.getAttribute('class'),e.getAttribute('alt'),e.getAttribute('title'),e.getAttribute('aria-label')].join(' ')), 4);
                            check(!e.querySelector('foreignObject,image,use,script,a,animate,animateTransform'), 4);
                            check(!unsafe(clean(e.textContent)), 4);
                            if (e.localName === 'img') check(e.complete && e.naturalWidth && e.naturalHeight, 5);
                            flush();
                            parts.push(images.length);
                            images.push(e);
                            return;
                        }
                        check(!e.matches('[data-latex],.katex,.MathJax') &&
                            /^(P|BR|SPAN|DIV|B|STRONG|I|EM|U|FONT|SUP|SUB)$/.test(e.tagName), 3);
                        const css = getComputedStyle(e);
                        check(css.display!=='none' && css.visibility==='visible' && css.opacity!=='0'
                            && e.getAttribute('aria-hidden')!=='true' && css.backgroundImage==='none', 3);
                        const block = /^(P|DIV|BR)$/.test(e.tagName);
                        if (block) text += ' ';
                        if (e.tagName==='SUP' || e.tagName==='SUB') text += e.tagName==='SUP' ? '^{' : '_{';
                        for (const child of e.childNodes) walk(child);
                        if (e.tagName==='SUP' || e.tagName==='SUB') text += '}';
                        if (block) text += ' ';
                    };
                    check(visible(root) && !root.closest(excluded), 3);
                    walk(root);
                    flush();
                    const joined = parts.filter(p=>typeof p==='string').join('');
                    check(parts.length && joined.length<=1200 && !unsafe(joined), 3);
                    return parts;
                };
                try {
                    check(ready, 1);
                    const mapped = (%s)(doc);
                    if (mapped.error) return {...mapped,slot,counts};
                    for (const [i,title] of titles.entries()) {
                        index = i; slot = -1;
                        const {options,multiple} = mapped.groups[i];
                        const containers = [title,...options.map(r=>r.closest('li'))];
                        const fields = containers.map((container,k)=>{
                            slot = k;
                            const rich = container.querySelectorAll('.f-richEditorText');
                            check(rich.length===1 || (!k && rich.length===0), 2);
                            const root = rich[0] || container;
                            check([...container.querySelectorAll(media)].every(e=>root.contains(e) ||
                                e.closest('[data-correct],.j-icon,.u-icon,.correct-icon,.wrong-icon')), 4);
                            return field(root);
                        });
                        check(!/(见图|下图|如图)/.test(fields.flat().join('')) ||
                            fields.flat().some(p=>typeof p==='number'), 5);
                        rows.push({fields,multiple});
                    }
                    return {rows, images, counts, error:0};
                } catch (code) {
                    return {error:Number.isInteger(code)?code:6,index,slot,counts};
                }
            }
            """.formatted(MEASURE_LIVE, MAP_LIVE);

    static Batch read(Page page, BiConsumer<String,Integer> log) throws InputFailure, InterruptedException {
        JSHandle document = page.evaluateHandle("document");
        try {
            return read(document, log);
        } finally {
            document.dispose();
        }
    }

    // History alone has a ten-item answer key. A live paper has no key.
    static final class LiveBatch implements AutoCloseable {
        private List<Question> questions;
        LiveBatch(List<Question> questions) { this.questions = List.copyOf(questions); }
        List<Question> questions() { return java.util.Objects.requireNonNull(questions); }
        @Override public void close() { questions = null; }
    }

    static LiveBatch readLiveStable(Page page, BiConsumer<String,Integer> log)
            throws InputFailure, InterruptedException {
        JSHandle document = page.evaluateHandle("document");
        try {
            interrupted();
            JSHandle observer = document.evaluateHandle(OBSERVER_LIVE);
            try {
                counts(observer.evaluate("sample=>sample().counts"), "PRE", log);
                page.waitForCondition(() -> Thread.currentThread().isInterrupted() || page.isClosed()
                        || Boolean.TRUE.equals(observer.evaluate("sample=>sample().stable")),
                        new Page.WaitForConditionOptions().setTimeout(15000));
                interrupted();
                require(!page.isClosed());
                var finalSample = (Map<?,?>) observer.evaluate("sample=>sample()");
                counts(finalSample.get("counts"), "READY", log);
                require(Boolean.TRUE.equals(finalSample.get("stable")));
            } catch (com.microsoft.playwright.TimeoutError timeout) {
                log.accept("LIVE_SETTLE_TIMEOUT", 1);
                if (!page.isClosed()) {
                    var last = (Map<?,?>) observer.evaluate("sample=>sample().counts");
                    counts(last, "TIMEOUT", log);
                    if ((int) last.get("PAGER_VISIBLE") > 0) log.accept("LIVE_PAGED", 1);
                    if ((int) last.get("FIELDS") != (int) last.get("TITLES") + (int) last.get("CONTROLS"))
                        log.accept("LIVE_MISSING_FIELDS", 1);
                }
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            } catch (com.microsoft.playwright.PlaywrightException lost) {
                log.accept("LIVE_OBSERVER_LOST", 1);
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            } finally {
                observer.dispose();
            }
            var questions = collectLive(document, log, true);
            var repeated = collectLive(document, log, false);
            int imageOnlyChanges = 0;
            require(questions.size() == repeated.size());
            for (int i = 0; i < questions.size(); i++) {
                if (!questions.get(i).equals(repeated.get(i))) {
                    if (!sameStructure(questions.get(i), repeated.get(i))) {
                        log.accept("REVIEW_CHANGED_ROW", i);
                        if (!sameStructure(questions.get(i).prompt(), repeated.get(i).prompt()))
                            log.accept("REVIEW_CHANGED_FIELD", 0);
                        for (int k = 0; k < Math.min(questions.get(i).choices().size(), repeated.get(i).choices().size()); k++)
                            if (!sameStructure(questions.get(i).choices().get(k), repeated.get(i).choices().get(k)))
                                log.accept("REVIEW_CHANGED_FIELD", k + 1);
                        throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                    }
                    imageOnlyChanges++;
                }
            }
            if (imageOnlyChanges > 0) log.accept("REVIEW_IMAGE_BYTES_CHANGED_ROWS", imageOnlyChanges);
            log.accept("LIVE_MATCHED", questions.size());
            return new LiveBatch(questions);
        } finally {
            document.dispose();
        }
    }

    static boolean sameStructure(Question first, Question second) {
        if (first.index() != second.index() || first.kind() != second.kind()
                || !sameStructure(first.prompt(), second.prompt())
                || first.choices().size() != second.choices().size()) return false;
        for (int k = 0; k < first.choices().size(); k++)
            if (!sameStructure(first.choices().get(k), second.choices().get(k))) return false;
        return true;
    }

    private static boolean sameStructure(List<Part> first, List<Part> second) {
        if (first.size() != second.size()) return false;
        for (int i = 0; i < first.size(); i++) {
            boolean image = first.get(i).text().isEmpty();
            if (image != second.get(i).text().isEmpty()) return false;
            if (!image && !first.get(i).text().equals(second.get(i).text())) return false;
        }
        return true;
    }

    private static List<Question> collectLive(JSHandle document, BiConsumer<String,Integer> log, boolean initial)
            throws InputFailure, InterruptedException {
        interrupted();
        JSHandle extraction = document.evaluateHandle(COLLECT_LIVE);
        int row = -1, field = -1;
        try {
            var data = (Map<?,?>) extraction.evaluate("""
                    r => r.error ? r : {error:0, rows:r.rows, count:r.images.length, counts:r.counts}
                    """);
            counts(data.get("counts"), initial ? "READ" : "REPEAT", log);
            int error = (int) data.get("error");
            if (error != 0) {
                row = (int) data.get("index");
                field = (int) data.get("slot");
                log.accept("LIVE_BLOCKER", error);
                if (error == 7) log.accept("LIVE_COUNT_MISMATCH", 1);
                if (error == 8) log.accept("LIVE_KIND_UNSUPPORTED", 1);
                if (error == 9) log.accept("LIVE_TEXT_INPUT", 1);
                if (error == 2) log.accept("LIVE_CONTROL_MISMATCH", 1);
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            var rows = (List<?>) data.get("rows");
            var result = new ArrayList<Question>();
            var prompts = new HashSet<List<Part>>();
            int images = 0, illustrated = 0, bytes = 0;
            for (row = 0; row < rows.size(); row++) {
                interrupted();
                int before = images;
                var group = (Map<?,?>) rows.get(row);
                var fields = (List<?>) group.get("fields");
                var kind = Boolean.TRUE.equals(group.get("multiple")) ? QuizInput.Kind.MULTIPLE : QuizInput.Kind.SINGLE;
                var content = new ArrayList<List<Part>>();
                for (field = 0; field < fields.size(); field++) {
                    var parts = new ArrayList<Part>();
                    for (Object part : (List<?>) fields.get(field)) {
                        if (part instanceof String text) {
                            parts.add(new Part(text, new byte[0]));
                        } else {
                            require((int) part == images);
                            byte[] png = picture(extraction, images++, log);
                            bytes = Math.addExact(bytes, png.length);
                            require(bytes <= 32 * 1024 * 1024);
                            parts.add(new Part("", png));
                        }
                    }
                    content.add(List.copyOf(parts));
                }
                if (images != before) illustrated++;
                var q = new Question(row, content.getFirst(), content.subList(1, content.size()), kind);
                field = -1;
                require(prompts.add(q.prompt()) && new HashSet<>(q.choices()).size() == q.choices().size());
                result.add(q);
            }
            require(images == (int) data.get("count") && !result.isEmpty());
            if (initial) {
                log.accept("LIVE_QUESTIONS", result.size());
                log.accept("LIVE_CHOICES", result.stream().mapToInt(q -> q.choices().size()).sum());
                int multiple = (int) result.stream().filter(q -> q.kind() == QuizInput.Kind.MULTIPLE).count();
                log.accept("LIVE_SINGLE", result.size() - multiple);
                log.accept("LIVE_MULTIPLE", multiple);
                log.accept("LIVE_ILLUSTRATED", illustrated);
                log.accept("LIVE_PNG", images);
            }
            return List.copyOf(result);
        } catch (RuntimeException | InputFailure failure) {
            if (row >= 0) log.accept("LIVE_FAILED_ROW", row);
            if (field >= 0 && field <= 26) log.accept("LIVE_FAILED_FIELD", field);
            interrupted();
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        } finally {
            extraction.dispose();
        }
    }

    static Batch read(JSHandle document, BiConsumer<String,Integer> log) throws InputFailure, InterruptedException {
        byte[] first = new byte[10], second = new byte[10];
        try {
            var questions = collect(document, first, log, true);
            var repeated = collect(document, second, log, false);
            for (int i = 0; i < 10; i++) {
                Question a = questions.get(i), b = repeated.get(i);
                if (!a.equals(b)) {
                    log.accept("REVIEW_CHANGED_ROW", i);
                    if (!a.prompt().equals(b.prompt())) log.accept("REVIEW_CHANGED_FIELD", 0);
                    for (int j = 0; j < 4; j++)
                        if (!a.choices().get(j).equals(b.choices().get(j))) log.accept("REVIEW_CHANGED_FIELD", j + 1);
                    throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                }
                if (first[i] != second[i]) first[i] = 0;
            }
            log.accept("REVIEW_MATCHED", questions.size());
            return new Batch(questions, first);
        } finally {
            Arrays.fill(first, (byte) 0);
            Arrays.fill(second, (byte) 0);
        }
    }

    private static List<Question> collect(JSHandle document, byte[] key, BiConsumer<String,Integer> log, boolean initial)
            throws InputFailure, InterruptedException {
        interrupted();
        JSHandle extraction = document.evaluateHandle(COLLECT);
        int row = -1, field = -1;
        try {
            var data = (Map<?,?>) extraction.evaluate("""
                    r => r.error ? r : {error:0, rows:r.rows, keys:r.keys, count:r.images.length, counts:r.counts}
                    """);
            counts(data.get("counts"), initial ? "READ" : "REPEAT", log);
            int error = (int) data.get("error");
            if (error != 0) {
                row = (int) data.get("index");
                field = (int) data.get("slot");
                log.accept("REVIEW_BLOCKER", error);
                if (error == 5) log.accept("REVIEW_MISSING_MEDIA", 1);
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            var rows = (List<?>) data.get("rows");
            var keys = (List<?>) data.get("keys");
            var result = new ArrayList<Question>();
            var prompts = new HashSet<List<Part>>();
            int images = 0, illustrated = 0, bytes = 0;
            for (row = 0; row < rows.size(); row++) {
                interrupted();
                int before = images;
                var fields = (List<?>) rows.get(row);
                var content = new ArrayList<List<Part>>();
                for (field = 0; field < fields.size(); field++) {
                    var parts = new ArrayList<Part>();
                    for (Object part : (List<?>) fields.get(field)) {
                        if (part instanceof String text) {
                            parts.add(new Part(text, new byte[0]));
                        } else {
                            require((int) part == images);
                            byte[] png = picture(extraction, images++, log);
                            bytes = Math.addExact(bytes, png.length);
                            require(bytes <= 32 * 1024 * 1024);
                            parts.add(new Part("", png));
                        }
                    }
                    content.add(List.copyOf(parts));
                }
                if (images != before) illustrated++;
                var q = new Question(row, content.getFirst(), content.subList(1, 5));
                field = -1;
                require(prompts.add(q.prompt()) && new HashSet<>(q.choices()).size() == 4);
                result.add(q);
                key[row] = ((Number) keys.get(row)).byteValue();
            }
            require(images == (int) data.get("count") && result.size() == 10);
            if (initial) {
                log.accept("REVIEW_QUESTIONS", result.size());
                log.accept("REVIEW_CHOICES", 4 * result.size());
                log.accept("REVIEW_ILLUSTRATED", illustrated);
                log.accept("REVIEW_PNG", images);
            }
            return List.copyOf(result);
        } catch (RuntimeException | InputFailure failure) {
            if (row >= 0 && row < 10) log.accept("REVIEW_FAILED_ROW", row);
            if (field >= 0 && field < 5) log.accept("REVIEW_FAILED_FIELD", field);
            interrupted();
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        } finally {
            extraction.dispose();
        }
    }

    private static void interrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }

    // Drawing decoded pixels into a fresh bitmap discards file metadata. No source fetch or URL read.
    private static final String PIXELS = """
            e => {
                if (!e.isConnected || !e.checkVisibility({checkVisibilityCSS:true,checkOpacity:true})) return null;
                if (e.localName==='svg') return '';
                const w = e.naturalWidth || e.width, h = e.naturalHeight || e.height;
                if (!w || !h || w*h>12000000 || w>8192 || h>8192) return null;
                const bitmap = document.createElement('canvas');
                bitmap.width = w; bitmap.height = h;
                const ctx = bitmap.getContext('2d');
                ctx.fillStyle = '#fff';
                ctx.fillRect(0,0,w,h);
                ctx.drawImage(e,0,0,w,h);
                try { return bitmap.toDataURL('image/png').split(',')[1]; }
                catch (err) { return err.name==='SecurityError' ? '' : null; }
            }
            """;

    private static byte[] picture(JSHandle extraction, int index, BiConsumer<String,Integer> log)
            throws InputFailure, InterruptedException {
        interrupted();
        JSHandle handle = extraction.evaluateHandle("(r,i) => r.images[i]", index);
        try {
            ElementHandle element = handle.asElement();
            require(element != null);
            String encoded = (String) element.evaluate(PIXELS);
            require(encoded != null);
            if (!encoded.isEmpty()) return Base64.getDecoder().decode(encoded);
            if (Boolean.TRUE.equals(element.evaluate("e => e.localName==='img'"))) {
                log.accept("REVIEW_IMAGE_CANVAS", index + 1);
                return isolatedBitmap(element);
            }
            // An inline SVG must be visible and unobstructed.
            element.scrollIntoViewIfNeeded(new ElementHandle.ScrollIntoViewIfNeededOptions().setTimeout(1500));
            boolean isolated = Boolean.TRUE.equals(element.evaluate("""
                    e => {
                        const b=e.getBoundingClientRect();
                        if (b.width<1 || b.height<1 || b.left<0 || b.top<0 || b.right>innerWidth || b.bottom>innerHeight)
                            return false;
                        for (const x of [b.left+0.5,b.right-0.5,b.left+b.width/2]) {
                            for (const y of [b.top+0.5,b.bottom-0.5,b.top+b.height/2]) {
                                const hit=document.elementFromPoint(x,y);
                                if (!hit || !(e.contains(hit) || hit.contains(e))) return false;
                            }
                        }
                        for (const v of document.querySelectorAll('body *')) {
                            if (v.contains(e) || e.contains(v) || !v.checkVisibility({checkVisibilityCSS:true,checkOpacity:true})) continue;
                            const r=v.getBoundingClientRect();
                            if (r.width && r.height && r.right>b.left && r.left<b.right && r.bottom>b.top && r.top<b.bottom) return false;
                        }
                        return true;
                    }
                    """));
            if (!isolated) log.accept("REVIEW_CROP_BLOCKED", 1);
            require(isolated);
            return element.screenshot(new ElementHandle.ScreenshotOptions().setTimeout(2500)
                    .setStyle("img,svg,canvas { background: white !important; }"));
        } finally {
            handle.dispose();
        }
    }

    // Only in the already offline review. Use the decoded image, never its URL,
    // a page screenshot, adjacent labels, or the user's marked-up answer area.
    private static byte[] isolatedBitmap(ElementHandle image) throws InputFailure, InterruptedException {
        JSHandle surface = image.evaluateHandle("""
                img => {
                    if (!img.isConnected || !img.complete || !img.naturalWidth || !img.naturalHeight ||
                        document.fullscreenElement || document.querySelector(':modal,:popover-open')) return null;
                    const scale = Math.min(1, (innerWidth-16)/img.naturalWidth, (innerHeight-16)/img.naturalHeight);
                    if (scale < 0.5) return null;
                    const mount = document.createElement('div');
                    mount.style.cssText = 'all:initial!important;position:fixed!important;left:4px!important;' +
                        'top:4px!important;display:block!important;isolation:isolate!important;z-index:2147483647!important';
                    const root = mount.attachShadow({mode:'closed'});
                    const c = document.createElement('canvas');
                    c.width = Math.round(img.naturalWidth*scale);
                    c.height = Math.round(img.naturalHeight*scale);
                    if (!c.width || !c.height) return null;
                    c.style.cssText = 'all:initial;display:block;background:white';
                    c.style.width = c.width + 'px';
                    c.style.height = c.height + 'px';
                    const g = c.getContext('2d', {alpha:false});
                    g.fillStyle = 'white';
                    g.fillRect(0,0,c.width,c.height);
                    g.drawImage(img,0,0,c.width,c.height);
                    root.append(c);
                    document.documentElement.append(mount);
                    return c;
                }
                """);
        try {
            var canvas = surface.asElement();
            require(canvas != null);
            interrupted();
            require(Boolean.TRUE.equals(canvas.evaluate("""
                    c => {
                        const host = c.getRootNode().host;
                        const b = c.getBoundingClientRect();
                        return c.isConnected && host.parentNode === document.documentElement &&
                            host === document.documentElement.lastElementChild &&
                            b.width === c.width && b.height === c.height && b.x === 4 && b.y === 4 &&
                            b.right < innerWidth && b.bottom < innerHeight &&
                            document.elementFromPoint(4,4) === host &&
                            document.elementFromPoint(b.right-1,b.bottom-1) === host;
                    }
                    """)));
            return canvas.screenshot(new ElementHandle.ScreenshotOptions().setTimeout(2000)
                    .setStyle("html > :not(:last-child) { opacity:0!important } html::before,html::after {content:none!important}"));
        } finally {
            try {
                surface.evaluate("c => c?.getRootNode().host?.remove()");
            } finally {
                surface.dispose();
            }
        }
    }
}
