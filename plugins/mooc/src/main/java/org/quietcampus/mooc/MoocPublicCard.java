package org.quietcampus.mooc;

import com.microsoft.playwright.Locator;
import org.quietcampus.api.InputFailure;

import java.time.Clock;
import java.util.List;
import java.util.regex.Pattern;

import static org.quietcampus.mooc.MoocConnector.require;

/** Collect the state and term from one public course card, never from a list or title. */
record MoocPublicCard(String name, String address, String status, String term) {
    private static final String TITLE = ":scope > .body > .common-info-wrapper > .title > .text > span.text";
    private static final Pattern NUMBER = Pattern.compile("第[一二三四五六七八九十百0-9]+(?:次开课|期|学期)"
            + "|20\\d\\d(?:-20\\d\\d学年|年)?(?:春|秋|春季|秋季|第一|第二)学期");

    // checkVisibility alone doesn't cover aria-hidden, inert or a transparent ancestor.
    private static final String VISIBILITY = """
            const visible = e => !e.closest('[hidden],[aria-hidden="true" i],[inert],template,script,style')
                && e.checkVisibility({checkOpacity:true, checkVisibilityCSS:true});
            const clean = e => visible(e) && [...e.querySelectorAll('*')].every(visible);
            """;

    // The panel itself is a link. Its school and progress controls are separate actions.
    // Never take the entire panel's text as the title or click its geometric center.
    static Locator entry(Locator link) throws InputFailure {
        if (!Boolean.TRUE.equals(link.evaluate("a => a.matches('a.j-course-card-box')"))) return link;
        Locator title = link.locator(TITLE);
        require(title.count() == 1 && title.isVisible());
        return title;
    }

    private static final String PANEL = """
            if (a.matches('.j-course-card-box') || a.closest('.course-card-wrapper')) {
                const box = a.parentElement, wrapper = box?.parentElement;
                if (!a.matches('a.j-course-card-box[target="_blank"]') || a.hasAttribute('href') ||
                    !visible(a) || !box?.matches('.box') || box.childElementCount !== 1 ||
                    !wrapper?.matches('.course-card-wrapper') || wrapper.querySelectorAll('.box').length !== 1 ||
                    wrapper.querySelector('.course-card-wrapper,' + boundary) || wrapper.parentElement?.closest('.course-card-wrapper'))
                    return [];
                const one = selector => {
                    const nodes = a.querySelectorAll(selector);
                    return nodes.length === 1 && clean(nodes[0]) ? nodes[0] : null;
                };
                const title = one('%s');
                const cover = one(':scope > .img > img');
                const status = one(':scope > .body > .personal-info > .course-status');
                if (!title || !cover || !status || title.childElementCount || status.querySelector('a') ||
                    cover.alt.trim() !== title.innerText.trim() || a.querySelectorAll('.course-status').length !== 1)
                    return [];
                const controls = a.querySelectorAll(':scope > .body > .common-info-wrapper > .school > a,' +
                    ':scope > .body > .common-info-wrapper > .title > .text > .badges > a,' +
                    ':scope > .body > .personal-info > .course-progress > .status > .text > a,' +
                    ':scope > .body > .personal-info > .course-progress .score > a');
                // A secondary control can itself point into the learning site. Never use
                // its text or URL for the course, the term or the click destination.
                if (controls.length !== a.querySelectorAll('a').length || a.querySelector('.j-course-card-box'))
                    return [];
                const fields = [[false, status.innerText.trim()]];
                for (const node of a.querySelectorAll('.term,.semester,[data-role=term]')) {
                    if (!visible(node)) continue;
                    if (node.parentElement !== status.parentElement || node.querySelector('a') || !clean(node)) return [];
                    fields.push([true, node.innerText.trim()]);
                }
                return [title.innerText, '', fields, true];
            }
            """.formatted(TITLE);

    static MoocPublicCard read(Locator link, Clock clock) throws InputFailure {
        var snapshot = (List<?>) link.evaluate("a => {" + VISIBILITY + """
            const boundary = 'section,article,li,[data-role=course-card],.course-card';
            """ + PANEL + """
            const card = a.closest(boundary);
            if (!card || !clean(a) || card.querySelector(boundary + ',.course-card-wrapper')) return [];
            const others = [...card.querySelectorAll('a')].filter(e => e !== a && visible(e));
            if (others.length) {
                const cover = others[0];
                if (others.length !== 1 || !clean(cover) || cover.childElementCount !== 1 ||
                    !cover.firstElementChild.matches('img') || cover.innerText.trim() ||
                    cover.firstElementChild.alt.trim() !== a.innerText.trim() ||
                    a.matches('[onclick],[download]') || cover.matches('[onclick],[download]') ||
                    cover.querySelector('[onclick]') || !a.hasAttribute('href') || !cover.hasAttribute('href') ||
                    a.href !== cover.href || !/[?&](tid|termId)=[1-9][0-9]{0,23}(&|$)/.test(a.search)) return [];
            }
            const parts = [];
            const walk = node => {
                if (node.nodeType === Node.TEXT_NODE) {
                    if (node.textContent.trim()) parts.push([false, node.textContent.trim()]);
                    return;
                }
                if (node.nodeType !== Node.ELEMENT_NODE || node.matches('a') || !visible(node)) return;
                const explicit = node.matches('.term,.semester,[data-role=term]');
                if (explicit || (node.matches('p,time,[data-role=course-time]') && !node.contains(a)
                        && !node.querySelector('.term,.semester,[data-role=term]'))) {
                    // A break within one field is allowed. Never join dates from sibling fields.
                    parts.push([explicit, clean(node) ? node.innerText.trim() : '']);
                    return;
                }
                node.childNodes.forEach(walk);
            };
            card.childNodes.forEach(walk);
            return [a.innerText, a.getAttribute('href')?.trim() ? a.href : '', parts, false];
            }
            """);
        require(snapshot.size() == 4);
        String name = ((String) snapshot.get(0)).strip();
        String address = (String) snapshot.get(1);
        var fields = (List<?>) snapshot.get(2);
        require(!fields.isEmpty());
        var status = new StringBuilder();
        for (var entry : fields) status.append(normalize((String) ((List<?>) entry).get(1))).append('\n');
        String state = status.toString();
        if (state.contains("已结束") || state.contains("已结课")) {
            require(!state.contains("学期结束"));
            return new MoocPublicCard(name, address, state, "");
        }
        String term = "";
        for (var entry : fields) {
            var pair = (List<?>) entry;
            String text = normalize((String) pair.get(1));
            String range = MoocTerm.interval(text, clock);
            var match = NUMBER.matcher(text);
            if (Boolean.TRUE.equals(pair.getFirst())) require(!range.isEmpty() || match.matches());
            if (!range.isEmpty()) {
                require(term.isEmpty());
                term = range;
            } else if (match.find(0)) {
                // A bare card can place its countdown immediately after the term number.
                String suffix = text.substring(match.end()).strip();
                require(term.isEmpty() && match.start() == 0
                        && (suffix.isEmpty() || suffix.startsWith("距学期结束")));
                term = match.group();
                require(!match.find());
            }
        }
        if (Boolean.TRUE.equals(snapshot.get(3))) {
            MoocTerm.checkEnd((String) ((List<?>) fields.getFirst()).get(1), term, clock);
        }
        return new MoocPublicCard(name, address, state, term);
    }

    static String detail(Locator field, Clock clock) throws InputFailure {
        String text = normalize((String) field.evaluate("e => {" + VISIBILITY
                + "return clean(e) ? e.innerText : ''; }"));
        require(!text.isEmpty());
        String range = MoocTerm.interval(text, clock);
        if (!range.isEmpty()) return range;
        require(NUMBER.matcher(text).matches());
        return text;
    }

    private static String normalize(String field) {
        return field.strip().replaceAll("[\\s\\u00a0]+", " ");
    }
}
