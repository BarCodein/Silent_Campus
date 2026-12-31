package org.quietcampus.mooc;

import com.microsoft.playwright.Page;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.quietcampus.api.InputFailure.Reason.INVALID_DATA;

/**
 * Reads the documented synthetic offline page contract only. It is not a live-site selector layer.
 *
 * <p>The root and every question/choice identity come from stable data attributes, never order or
 * presentation letters. Only prompt and choice inner HTML are returned, reduced to the strict
 * single-line HTML subset already consumed by {@code HtmlMaterial}. Controls, hidden/private
 * subtrees, attributes outside that subset and external link targets are not copied. Explicit
 * {@code data-latex} is authoritative; unsupported visible markup fails closed.</p>
 */
final class MoocQuestionFragments {
    private static final int MAX_QUIZ_FRAGMENT = 20_000;
    private static final int MAX_REQUIREMENTS = 32_000;

    private MoocQuestionFragments() {
    }

    static QuizInput.Sheet read(Page page, QuizInput.Target expected)
            throws InputFailure, InterruptedException {
        if (page == null || expected == null) throw invalid();
        return guarded(() -> {
            Map<?, ?> data = evaluate(page, expected, "quiz");
            if (!(data.get("questions") instanceof List<?> rawQuestions) || rawQuestions.isEmpty()) {
                throw invalid();
            }
            var questions = new ArrayList<QuizInput.Question>();
            for (Object rawQuestion : rawQuestions) {
                if (!(rawQuestion instanceof Map<?, ?> question)) throw invalid();
                String id = text(question.get("id"));
                String kind = text(question.get("kind"));
                String prompt = fragment(question.get("prompt"), MAX_QUIZ_FRAGMENT);
                if (!(question.get("choices") instanceof List<?> rawChoices)) throw invalid();
                var choices = new ArrayList<QuizInput.Choice>();
                for (Object rawChoice : rawChoices) {
                    if (!(rawChoice instanceof Map<?, ?> choice)) throw invalid();
                    String choiceId = text(choice.get("id"));
                    String choiceHtml = fragment(choice.get("html"), MAX_QUIZ_FRAGMENT);
                    choices.add(new QuizInput.Choice(choiceId, choiceHtml));
                }
                QuizInput.Kind parsed;
                try {
                    parsed = QuizInput.Kind.valueOf(kind);
                } catch (IllegalArgumentException malformed) {
                    throw invalid();
                }
                questions.add(new QuizInput.Question(id, parsed, prompt, List.copyOf(choices)));
            }
            try {
                return new QuizInput.Sheet(expected, List.copyOf(questions));
            } catch (IllegalArgumentException malformed) {
                throw invalid();
            }
        });
    }

    static String requirements(Page page, QuizInput.Target expected)
            throws InputFailure, InterruptedException {
        if (page == null || expected == null) throw invalid();
        return guarded(() -> {
            Map<?, ?> data = evaluate(page, expected, "requirements");
            return fragment(data.get("requirements"), MAX_REQUIREMENTS);
        });
    }

    private static Map<?, ?> evaluate(Page page, QuizInput.Target expected, String mode)
            throws InputFailure {
        Object value = page.evaluate(SCRIPT, Map.of(
                "mode", mode,
                "expected", Map.of(
                        "plugin", expected.item().source().pluginId(),
                        "account", expected.item().source().account(),
                        "scope", expected.item().source().scope(),
                        "item", expected.item().localId(),
                        "revision", Long.toString(expected.revision()),
                        "attempt", expected.attemptId())));
        if (!(value instanceof Map<?, ?> data)) throw invalid();
        return data;
    }

    private static String text(Object value) throws InputFailure {
        if (!(value instanceof String string) || string.isBlank()) throw invalid();
        return string;
    }

    private static String fragment(Object value, int limit) throws InputFailure {
        if (!(value instanceof String html) || !validFragment(html, limit)) throw invalid();
        return html;
    }

    private static boolean validFragment(String value, int limit) {
        if (value == null || value.isBlank() || value.length() > limit) return false;
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(value)) return false;
        for (int i = 0; i < value.length(); ) {
            int codePoint = value.codePointAt(i);
            i += Character.charCount(codePoint);
            switch (Character.getType(codePoint)) {
                case Character.CONTROL, Character.FORMAT, Character.SURROGATE,
                        Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> {
                    return false;
                }
                default -> {
                }
            }
        }
        return true;
    }

    private interface Read<T> {
        T get() throws InputFailure, InterruptedException;
    }

    private static <T> T guarded(Read<T> operation) throws InputFailure, InterruptedException {
        interrupt();
        try {
            T result = operation.get();
            interrupt();
            return result;
        } catch (RuntimeException malformed) {
            interrupt();
            throw invalid();
        }
    }

    private static void interrupt() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }

    private static InputFailure invalid() {
        return new InputFailure(INVALID_DATA);
    }

    private static final String SCRIPT = """
            (args) => {
                const ALLOWED = {
                    P: [], DIV: ['data-latex'], BR: [], UL: [], OL: [], LI: [],
                    SPAN: ['data-latex'], B: [], STRONG: [], I: [], EM: [], U: [], CODE: [],
                    A: ['href'], SUP: [], SUB: [], IMG: ['src', 'alt'],
                    TABLE: [], THEAD: [], TBODY: [], TR: [], TH: [], TD: []
                };
                const SKIP = new Set(['SCRIPT', 'STYLE', 'NOSCRIPT', 'TEMPLATE', 'INPUT',
                    'TEXTAREA', 'BUTTON', 'SELECT', 'OPTION', 'OPTGROUP', 'PROGRESS', 'METER',
                    'IFRAME', 'OBJECT', 'EMBED', 'VIDEO', 'AUDIO', 'CANVAS', 'SOURCE', 'TRACK',
                    'LINK', 'META', 'BASE', 'MAP', 'AREA', 'DATALIST', 'OUTPUT']);
                const PRIVATE = ['data-answer', 'data-correct', 'data-solution', 'data-selected',
                    'data-checked', 'aria-checked', 'aria-selected', 'checked'];
                const ZERO = new Set([0x200B, 0x200C, 0x200D, 0x200E, 0x200F, 0x2060, 0xFEFF]);
                let count = 0;

                const fail = () => { throw new Error('invalid material'); };
                const clean = value => {
                    let out = '';
                    for (const ch of String(value)) {
                        const cp = ch.codePointAt(0);
                        if (ZERO.has(cp)) continue;
                        if (cp === 9 || cp === 10 || cp === 12 || cp === 13 || cp === 32) {
                            if (!out.endsWith(' ')) out += ' ';
                        } else if (cp < 32 || cp === 127) {
                            fail();
                        } else {
                            out += ch;
                        }
                    }
                    return out;
                };
                const blocked = el => {
                    for (let node = el; node && node.nodeType === 1; node = node.parentElement) {
                        if (node.hasAttribute('hidden') || node.hasAttribute('inert')) return true;
                        if ((node.getAttribute('aria-hidden') || '').toLowerCase() === 'true') return true;
                        for (const name of PRIVATE) if (node.hasAttribute(name)) return true;
                        const style = getComputedStyle(node);
                        if (style.display === 'none' || style.visibility === 'hidden'
                                || style.visibility === 'collapse' || style.contentVisibility === 'hidden'
                                || Number(style.opacity) === 0) return true;
                    }
                    return false;
                };
                const reference = text => {
                    const value = text.toLowerCase();
                    return value.startsWith('http://') || value.startsWith('https://')
                        || value.startsWith('file:') || value.startsWith('data:')
                        || value.startsWith('mailto:') || value.startsWith('www.')
                        || value.startsWith('//') || value.includes('://')
                        || value.endsWith('.png') || value.endsWith('.jpg') || value.endsWith('.jpeg')
                        || value.endsWith('.gif') || value.endsWith('.webp') || value.endsWith('.bmp')
                        || value.endsWith('.svg');
                };
                const appendChildren = (nodes, destination, depth) => {
                    if (depth > 32) fail();
                    for (const node of nodes) {
                        if (node.nodeType === 3) {
                            const value = clean(node.nodeValue || '');
                            if (value.length) destination.appendChild(document.createTextNode(value));
                            continue;
                        }
                        if (node.nodeType === 8) continue;
                        if (node.nodeType !== 1) fail();
                        if (blocked(node)) continue;
                        const tag = node.tagName.toUpperCase();
                        if (SKIP.has(tag)) continue;
                        if (!Object.prototype.hasOwnProperty.call(ALLOWED, tag)) fail();
                        const allowed = ALLOWED[tag];
                        for (const attribute of Array.from(node.attributes)) {
                            if (!allowed.includes(attribute.name.toLowerCase())) fail();
                        }
                        if (++count > 2000) fail();
                        const copy = document.createElement(tag.toLowerCase());
                        if ((tag === 'SPAN' || tag === 'DIV') && node.hasAttribute('data-latex')) {
                            const latex = clean(node.getAttribute('data-latex')).trim();
                            if (!latex) fail();
                            copy.setAttribute('data-latex', latex);
                            destination.appendChild(copy);
                            continue;
                        }
                        if (tag === 'IMG') {
                            let alt = clean(node.getAttribute('alt') || '').trim();
                            if (reference(alt)) alt = '';
                            copy.setAttribute('alt', alt);
                            destination.appendChild(copy);
                            continue;
                        }
                        destination.appendChild(copy);
                        if (tag === 'BR') continue;
                        appendChildren(node.childNodes, copy, depth + 1);
                        if ((tag === 'SUP' || tag === 'SUB')
                                && (copy.children.length > 0 || !copy.textContent.trim())) fail();
                    }
                };
                const fragment = element => {
                    count = 0;
                    const holder = document.createElement('div');
                    appendChildren(element.childNodes, holder, 0);
                    return holder.innerHTML.trim();
                };

                if (!args || !args.expected) return null;
                const expected = args.expected;
                const roots = document.querySelectorAll('main');
                if (roots.length !== 1) return null;
                const root = roots[0];
                if (blocked(root)) return null;
                const equal = (name, value) => root.getAttribute(name) === value;
                if (!equal('data-plugin', expected.plugin) || !equal('data-account', expected.account)
                        || !equal('data-scope', expected.scope) || !equal('data-item', expected.item)
                        || !equal('data-revision', expected.revision)
                        || !equal('data-attempt', expected.attempt)) return null;
                if (args.mode === 'requirements') {
                    const nodes = Array.from(root.querySelectorAll('[data-requirements]'))
                        .filter(node => !blocked(node));
                    if (nodes.length !== 1) return null;
                    const html = fragment(nodes[0]);
                    return html ? {requirements: html} : null;
                }
                if (args.mode !== 'quiz') return null;
                // A malformed or hidden question must not turn a partial copy into a whole quiz.
                const sections = Array.from(root.querySelectorAll('section, [data-q], [data-kind]'));
                if (!sections.length || sections.some(node =>
                        node.tagName !== 'SECTION' || node.parentElement !== root || blocked(node)
                        || !node.hasAttribute('data-q') || !node.hasAttribute('data-kind'))) return null;
                if (root.querySelectorAll('[data-prompt]').length !== sections.length) return null;
                if (Array.from(root.querySelectorAll('[data-choice]')).some(node =>
                        blocked(node) || !node.closest('section'))) return null;
                const questions = [];
                for (const section of sections) {
                    const prompts = Array.from(section.querySelectorAll('[data-prompt]'))
                        .filter(node => !blocked(node));
                    if (prompts.length !== 1) return null;
                    const prompt = fragment(prompts[0]);
                    const id = section.getAttribute('data-q');
                    const kind = section.getAttribute('data-kind');
                    if (!prompt || id === null || kind === null) return null;
                    const choices = [];
                    for (const choice of Array.from(section.querySelectorAll('[data-choice]'))
                            .filter(node => !blocked(node))) {
                        const choiceId = choice.getAttribute('data-choice');
                        const html = fragment(choice);
                        if (choiceId === null || !html) return null;
                        choices.push({id: choiceId, html: html});
                    }
                    questions.push({id: id, kind: kind, prompt: prompt, choices: choices});
                }
                return {questions: questions};
            }
            """;
}
