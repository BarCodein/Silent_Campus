package org.quietcampus.mooc;

import com.microsoft.playwright.Locator;
import org.quietcampus.api.InputFailure;

import java.time.Clock;
import java.util.List;
import java.util.regex.Pattern;

import static org.quietcampus.mooc.MoocConnector.require;

/** Collect the state and term from one public course card, never from a list or title. */
record MoocPublicCard(String name, String address, String status, String term) {
    private static final Pattern NUMBER = Pattern.compile("第[一二三四五六七八九十百0-9]+(?:次开课|期|学期)"
            + "|20\\d\\d(?:-20\\d\\d学年|年)?(?:春|秋|春季|秋季|第一|第二)学期");

    // checkVisibility alone doesn't cover aria-hidden, inert or a transparent ancestor.
    private static final String VISIBILITY = """
            const visible = e => !e.closest('[hidden],[aria-hidden="true" i],[inert],template,script,style')
                && e.checkVisibility({checkOpacity:true, checkVisibilityCSS:true});
            const clean = e => visible(e) && [...e.querySelectorAll('*')].every(visible);
            """;

    static MoocPublicCard read(Locator link, Clock clock) throws InputFailure {
        var snapshot = (List<?>) link.evaluate("a => {" + VISIBILITY + """
            const boundary = 'section,article,li,[data-role=course-card],.course-card';
            const card = a.closest(boundary);
            if (!card || !clean(a) || card.querySelector(boundary) ||
                [...card.querySelectorAll('a')].filter(visible).length !== 1) return [];
            const parts = [];
            const walk = node => {
                if (node.nodeType === Node.TEXT_NODE) {
                    if (node.textContent.trim()) parts.push([false, node.textContent.trim()]);
                    return;
                }
                if (node.nodeType !== Node.ELEMENT_NODE || node === a || !visible(node)) return;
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
            return [a.innerText, a.getAttribute('href')?.trim() ? a.href : '', parts];
            }
            """);
        require(snapshot.size() == 3);
        String name = ((String) snapshot.get(0)).strip();
        String address = (String) snapshot.get(1);
        var fields = (List<?>) snapshot.get(2);
        require(!fields.isEmpty());
        var status = new StringBuilder();
        for (var entry : fields) status.append(normalize((String) ((List<?>) entry).get(1))).append('\n');
        String state = status.toString();
        if (state.contains("已结束") || state.contains("已结课")) {
            require(!state.contains("距学期结束"));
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
