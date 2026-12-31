package org.quietcampus.mooc;

import com.microsoft.playwright.JSHandle;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import org.quietcampus.api.InputFailure;

import java.util.*;
import java.util.regex.Pattern;

import static org.quietcampus.mooc.MoocConnector.*;

/** Visible list metadata only. A diagnostic can compare the two projections in
 * the renderer without exporting individual titles, deadlines or answers. */
final class MoocAssessmentRows implements AutoCloseable {
    private static final Pattern UNIT = Pattern.compile("单元\\s*(?:测验|测试|作业)");
    private static final List<String> METRICS = List.of("ROWS", "READ", "UNIQUE", "UNCLASSIFIED",
            "QUIZ", "ASSIGNMENT", "DUE", "PEER_DUE", "ATTEMPTS", "DONE", "OPEN", "UNKNOWN",
            "PEER_DONE", "PEER_OPEN", "PEER_UNKNOWN", "COLLAPSED", "CONFLICT", "UNPAIRED");

    private final JSHandle projection;

    private MoocAssessmentRows(JSHandle projection) { this.projection = projection; }

    static Locator units(Page page) {
        return page.getByText(UNIT).filter(new Locator.FilterOptions().setVisible(true));
    }

    record Layout(int articles, int units) {
        int size() { return articles > 0 ? articles : units; }
    }

    // Unit headings are a fallback for a page without article roles. They are
    // not an exhaustive filter when only some of the tasks have this prefix.
    static Layout layout(Page page) {
        return new Layout(MoocBrowser.blocks(page, false).count(), units(page).count());
    }

    static MoocAssessmentRows observe(Page page, Layout layout) throws InputFailure {
        return observe(page, layout, false);
    }

    static MoocAssessmentRows observe(Page page, Layout layout, boolean foldedOnly) throws InputFailure {
        boolean grouped = layout.articles() == 0;
        var nodes = grouped ? units(page) : MoocBrowser.blocks(page, false);
        available(layout.size() > 0 && layout.size() <= 2000);
        return observe(page, nodes, page.getByText(Pattern.compile("截止时间")), layout.size(), grouped, foldedOnly);
    }

    static MoocAssessmentRows single(Page page, Locator article) throws InputFailure {
        return observe(page, article, article.getByText(Pattern.compile("截止时间")), 1, false, true);
    }

    private static MoocAssessmentRows observe(Page page, Locator nodes, Locator labels, int count,
                                              boolean grouped, boolean foldedOnly) throws InputFailure {
        var handles = nodes.elementHandles();
        var markers = labels.filter(new Locator.FilterOptions().setVisible(true)).elementHandles();
        try {
            require(handles.size() == count);
            return new MoocAssessmentRows(page.evaluateHandle(READ,
                    Map.of("grouped", grouped, "nodes", handles, "markers", markers, "foldedOnly", foldedOnly)));
        } finally {
            handles.forEach(JSHandle::dispose);
            markers.forEach(JSHandle::dispose);
        }
    }

    Map<String, Integer> counts() {
        var result = new LinkedHashMap<String, Integer>();
        var summary = (Map<?, ?>) projection.evaluate("x => x.summary");
        for (var key : METRICS) result.put(key, ((Number) summary.get(key)).intValue());
        return result;
    }

    void verify(int expected) throws InputFailure {
        var c = counts();
        available(c.get("ROWS") == expected && c.get("READ") == expected && c.get("UNPAIRED") == 0);
        require(c.get("UNIQUE") == expected && c.get("UNCLASSIFIED") == 0 && c.get("CONFLICT") == 0);
    }

    record Comparison(boolean first, boolean last, boolean all) {}

    Comparison compare(MoocAssessmentRows other) {
        var value = (List<?>) projection.evaluate("""
                (a, b) => [a.rows[0] === b.rows[0], a.rows.at(-1) === b.rows.at(-1),
                    a.rows.length === b.rows.length && a.rows.every((row, i) => row === b.rows[i])]
                """, other.projection);
        return new Comparison(Boolean.TRUE.equals(value.get(0)), Boolean.TRUE.equals(value.get(1)),
                Boolean.TRUE.equals(value.get(2)));
    }

    List<MoocSnapshot.Row> toRows(int expected) throws InputFailure {
        verify(expected);
        available(counts().get("DUE") == expected);
        var data = (List<?>) projection.evaluate("x => x.metadata");
        var rows = new ArrayList<MoocSnapshot.Row>();
        for (Object entry : data) {
            var pair = (List<?>) entry;
            rows.add(new MoocSnapshot.Row((String) pair.getFirst(), (String) pair.get(1), (String) pair.getLast(), ""));
        }
        require(rows.size() == expected);
        return List.copyOf(rows);
    }

    @Override public void close() { projection.dispose(); }

    private static final String READ = """
            ({grouped, nodes, markers, foldedOnly}) => {
                const summary = {ROWS:nodes.length, READ:0, UNIQUE:0, UNCLASSIFIED:0, QUIZ:0, ASSIGNMENT:0,
                    DUE:0, PEER_DUE:0, ATTEMPTS:0, DONE:0, OPEN:0, UNKNOWN:0,
                    PEER_DONE:0, PEER_OPEN:0, PEER_UNKNOWN:0, COLLAPSED:0, CONFLICT:0, UNPAIRED:0};
                const names = new Set(), rows = [], metadata = [], covered = [];
                const visible = e => e.isConnected && e.checkVisibility({checkOpacity:true,checkVisibilityCSS:true})
                    && !e.closest('[aria-hidden=true i],[inert],[hidden],form,[data-review-id],.j-richTxt,.f-richEditorText,script,style')
                    && e.getClientRects().length;
                const headings = nodes.filter(visible);
                function visibleFields(block) {
                    const walker = document.createTreeWalker(block, NodeFilter.SHOW_TEXT), fields = [];
                    while (walker.nextNode()) {
                        const node = walker.currentNode;
                        if (!visible(node.parentElement)) continue;
                        for (const part of node.textContent.split(/\\n/)) if (part.trim()) fields.push(part.trim());
                    }
                    return fields;
                }
                const pad = n => String(n).padStart(2,'0');
                function time(match) {
                    const [y,m,d,h,n] = match.slice(2).map(Number);
                    const date = new Date(Date.UTC(y,m-1,d,h,n));
                    if (date.getUTCFullYear() !== y || date.getUTCMonth() !== m-1 ||
                        date.getUTCDate() !== d || h >= 24 || n >= 60) return '';
                    return y+'/'+pad(m)+'/'+pad(d)+' '+pad(h)+':'+pad(n);
                }
                for (const heading of headings) {
                    let block = heading;
                    if (grouped) {
                        while (block && !block.innerText.includes('截止')) block = block.parentElement;
                        if (!block || block === document.body || block === document.documentElement ||
                            headings.filter(h => block.contains(h)).length !== 1) {
                            summary.UNPAIRED++;
                            continue;
                        }
                    }
                    if (foldedOnly) {
                        // Check the row's own control before collecting any metadata.
                        const widgets = [block, ...block.querySelectorAll('*')].filter(visible);
                        if (widgets.some(e => e.matches('[aria-expanded=true]')) ||
                            !widgets.some(e => e.matches('[aria-expanded=false]') ||
                                !e.childElementCount && e.innerText?.trim() === '展开详情')) {
                            summary.UNPAIRED++;
                            continue;
                        }
                    }
                    const lines = visibleFields(block);
                    const text = lines.join('\\n');
                    covered.push(block);
                    const title = grouped ? heading : [...block.querySelectorAll('h1,h2,h3,h4,h5,h6,[role=heading]')]
                        .find(visible);
                    const name = (title ? visibleFields(title).join(' ') : lines[0] || '')
                        .split(/(?:提交|互评|作答)?截止/)[0].trim();
                    const quiz = /测验|测试/.test(name), work = name.includes('作业');
                    if (!name || quiz === work) summary.UNCLASSIFIED++;
                    else summary[quiz ? 'QUIZ' : 'ASSIGNMENT']++;
                    // A progress line such as 未互评 before a generic 截止时间 is not a deadline label.
                    const deadlines = [...text.matchAll(/(?:(?<![已未])(提交|互评|作答)\\s*)?截止(?:时间)?[：:\\s]+(20\\d\\d)[\\/年.\\-](\\d{1,2})[\\/月.\\-](\\d{1,2})日?\\s+(\\d{1,2}):(\\d\\d)(?![:\\d])/g)];
                    const due = new Set(), peer = new Set();
                    let previous = 0;
                    for (const match of deadlines) {
                        const value = time(match);
                        const review = match[1] === '互评' || !match[1] &&
                            /学生互评(?:阶段)?/.test(text.slice(previous, match.index));
                        previous = match.index + match[0].length;
                        if (!value || (review && !work)) summary.CONFLICT++;
                        else (review ? peer : due).add(value);
                    }
                    const [submit] = due, [review] = peer;
                    if (due.size > 1 || peer.size > 1 || (review && submit && review < submit) ||
                        /正在读取|加载中/.test(text)) summary.CONFLICT++;
                    if (submit) summary.DUE++;
                    if (review) summary.PEER_DUE++;
                    const id = block.dataset.quizId || block.dataset.homeworkId || '';
                    if (id && !/^[1-9][0-9]{0,23}$/.test(id)) summary.CONFLICT++;
                    names.add(JSON.stringify(id ? [quiz,id] : [name,submit]));
                    const evidence = [];
                    if (submit) evidence.push('提交截止时间：'+submit);
                    if (review) evidence.push('互评截止时间：'+review);
                    const attempts = [...text.matchAll(/有效提交次数[：:\\s]*(\\d+)\\s*\\/\\s*(\\d+)/g)];
                    if (attempts.length) {
                        if (attempts.length !== 1 || +attempts[0][1] > +attempts[0][2]) summary.CONFLICT++;
                        else {
                            summary.ATTEMPTS++;
                            evidence.push('有效提交次数 '+attempts[0][1]+'/'+attempts[0][2]);
                        }
                    }
                    function status(kind) {
                        const yes = lines.includes('本人已'+kind) || lines.includes('已'+kind);
                        const no = lines.includes('本人未'+kind) || lines.includes('未'+kind);
                        if (yes && no) summary.CONFLICT++;
                        if (yes === no || text.includes(kind+'结果未知')) {
                            if (kind === '互评' && lines.some(s => /^(本人)?互评结果未知$/.test(s)))
                                evidence.push('互评结果未知');
                            return 'UNKNOWN';
                        }
                        evidence.push((yes ? '已' : '未')+kind);
                        return yes ? 'DONE' : 'OPEN';
                    }
                    summary[status('提交')]++;
                    if (work) summary['PEER_'+status('互评')]++;
                    const collapsed = lines.includes('展开详情') || !!block.querySelector('[aria-expanded=false]');
                    if (collapsed) summary.COLLAPSED++;
                    metadata.push([id,name,evidence.join('\\n')]);
                    rows.push(JSON.stringify([id,name,evidence,collapsed]));
                }
                for (const marker of markers.filter(visible))
                    if (covered.filter(block => block.contains(marker)).length !== 1) summary.UNPAIRED++;
                summary.READ = rows.length;
                summary.UNIQUE = names.size;
                return {rows, summary, metadata};
            }
            """;
}
