package org.quietcampus.core.material.html;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A deliberately small, strict HTML fragment parser. It tokenizes text, character references,
 * comments, tags, attributes and quoted values; it is not a tag-stripping regular expression and
 * it never balances malformed markup by guessing. Unknown tags and unbalanced tags fail closed.
 */
final class HtmlParser {
    static final int MAX_INPUT = 65_536;
    private static final int MAX_DEPTH = 32;
    private static final int MAX_ELEMENTS = 2_000;
    private static final Set<String> TAGS = Set.of(
            "p", "div", "br", "ul", "ol", "li",
            "span", "b", "strong", "i", "em", "u", "code", "a",
            "sup", "sub", "img",
            "table", "thead", "tbody", "tr", "th", "td");
    private static final Set<String> VOID = Set.of("br", "img");

    private HtmlParser() {
    }

    sealed interface Node permits TextNode, Element {
    }

    record TextNode(String text) implements Node {
        @Override
        public String toString() {
            return "TextNode[length=" + text.length() + "]";
        }
    }

    record Element(String name, Map<String, String> attributes, List<Node> children) implements Node {
        Element {
            attributes = Map.copyOf(attributes);
            children = List.copyOf(children);
        }

        @Override
        public String toString() {
            return "Element[name=" + name + ",attributes=" + attributes.size()
                    + ",children=" + children.size() + "]";
        }
    }

    private static final class Frame {
        private final String name;
        private final Map<String, String> attributes;
        private final List<Node> children = new ArrayList<>();

        private Frame(String name, Map<String, String> attributes) {
            this.name = name;
            this.attributes = attributes;
        }
    }

    private record StartTag(String name, Map<String, String> attributes,
                            boolean selfClosing, int next) {
    }

    static List<Node> parse(String html) {
        if (html == null || html.length() > MAX_INPUT || !validCharacters(html)) throw invalid();
        String source = html.replace("\r\n", "\n").replace('\r', '\n');
        var roots = new ArrayList<Node>();
        var frames = new ArrayDeque<Frame>();
        var text = new StringBuilder();
        int elements = 0;
        int at = 0;
        while (at < source.length()) {
            if (source.charAt(at) != '<') {
                text.append(source.charAt(at++));
                continue;
            }
            if (!text.isEmpty()) {
                appendText(roots, frames, text.toString());
                text.setLength(0);
            }
            if (source.startsWith("<!--", at) || source.startsWith("<!", at)
                    || source.startsWith("<?", at)) {
                throw invalid();
            }
            if (at + 1 < source.length() && source.charAt(at + 1) == '/') {
                if (at + 2 >= source.length() || !isAsciiLetter(source.charAt(at + 2))) throw invalid();
                int nameStart = at + 2;
                int nameEnd = nameStart;
                while (nameEnd < source.length() && isNameCharacter(source.charAt(nameEnd))) nameEnd++;
                String name = source.substring(nameStart, nameEnd).toLowerCase(Locale.ROOT);
                if (!TAGS.contains(name)) throw invalid();
                int end = nameEnd;
                while (end < source.length() && isHtmlWhitespace(source.charAt(end))) end++;
                if (end >= source.length() || source.charAt(end) != '>') throw invalid();
                if (frames.isEmpty() || !frames.peek().name.equals(name) || VOID.contains(name)) {
                    throw invalid();
                }
                Frame frame = frames.pop();
                appendElement(roots, frames, new Element(frame.name, frame.attributes, frame.children));
                at = end + 1;
                continue;
            }
            if (at + 1 < source.length() && isAsciiLetter(source.charAt(at + 1))) {
                StartTag tag = startTag(source, at, ++elements);
                if (tag.selfClosing() || VOID.contains(tag.name())) {
                    appendElement(roots, frames, new Element(tag.name(), tag.attributes(), List.of()));
                } else {
                    if (frames.size() >= MAX_DEPTH) throw invalid();
                    frames.push(new Frame(tag.name(), tag.attributes()));
                }
                at = tag.next();
                continue;
            }
            // A bare less-than sign that cannot begin markup stays visible text.
            text.append('<');
            at++;
        }
        if (!text.isEmpty()) appendText(roots, frames, text.toString());
        if (!frames.isEmpty()) throw invalid();
        return List.copyOf(roots);
    }

    private static StartTag startTag(String source, int start, int elementNumber) {
        if (elementNumber > MAX_ELEMENTS) throw invalid();
        int at = start + 1;
        int nameStart = at;
        while (at < source.length() && isNameCharacter(source.charAt(at))) at++;
        String name = source.substring(nameStart, at).toLowerCase(Locale.ROOT);
        if (!TAGS.contains(name)) throw invalid();
        if (at >= source.length() || !(isHtmlWhitespace(source.charAt(at))
                || source.charAt(at) == '>' || source.charAt(at) == '/')) {
            throw invalid();
        }
        var attributes = new LinkedHashMap<String, String>();
        boolean selfClosing = false;
        boolean ended = false;
        while (at < source.length()) {
            while (at < source.length() && isHtmlWhitespace(source.charAt(at))) at++;
            if (at >= source.length()) throw invalid();
            char c = source.charAt(at);
            if (c == '>') {
                at++;
                ended = true;
                break;
            }
            if (c == '/') {
                if (at + 1 >= source.length() || source.charAt(at + 1) != '>') throw invalid();
                selfClosing = true;
                at += 2;
                ended = true;
                break;
            }
            if (!isAsciiLetter(c)) throw invalid();
            int attributeStart = at++;
            while (at < source.length() && isAttributeNameCharacter(source.charAt(at))) at++;
            String attribute = source.substring(attributeStart, at).toLowerCase(Locale.ROOT);
            if (attributes.containsKey(attribute)) throw invalid();
            while (at < source.length() && isHtmlWhitespace(source.charAt(at))) at++;
            String value = "";
            if (at < source.length() && source.charAt(at) == '=') {
                at++;
                while (at < source.length() && isHtmlWhitespace(source.charAt(at))) at++;
                if (at >= source.length()) throw invalid();
                char quote = source.charAt(at);
                if (quote == '"' || quote == '\'') {
                    at++;
                    int valueStart = at;
                    while (at < source.length() && source.charAt(at) != quote) {
                        if (source.charAt(at) == '<') throw invalid();
                        at++;
                    }
                    if (at >= source.length()) throw invalid();
                    value = HtmlEntities.decode(source.substring(valueStart, at));
                    at++;
                } else {
                    int valueStart = at;
                    while (at < source.length() && !isHtmlWhitespace(source.charAt(at))
                            && source.charAt(at) != '>') {
                        char part = source.charAt(at);
                        if (part == '"' || part == '\'' || part == '<' || part == '`' || part == '=') {
                            throw invalid();
                        }
                        at++;
                    }
                    if (at == valueStart) throw invalid();
                    value = HtmlEntities.decode(source.substring(valueStart, at));
                }
            }
            attributes.put(attribute, value);
        }
        if (!ended) throw invalid();
        return new StartTag(name, Map.copyOf(attributes), selfClosing, at);
    }

    private static void appendText(List<Node> roots, Deque<Frame> frames, String raw) {
        String decoded = HtmlEntities.decode(raw);
        if (decoded.isEmpty()) return;
        List<Node> target = frames.isEmpty() ? roots : frames.peek().children;
        if (!target.isEmpty() && target.getLast() instanceof TextNode previous) {
            target.set(target.size() - 1, new TextNode(previous.text() + decoded));
        } else {
            target.add(new TextNode(decoded));
        }
    }

    private static void appendElement(List<Node> roots, Deque<Frame> frames, Element element) {
        List<Node> target = frames.isEmpty() ? roots : frames.peek().children;
        target.add(element);
    }

    private static boolean validCharacters(String text) {
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(text)) return false;
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            i += Character.charCount(codePoint);
            if (codePoint == '\t' || codePoint == '\n' || codePoint == '\r') continue;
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

    private static boolean isNameCharacter(char c) {
        return isAsciiLetter(c) || (c >= '0' && c <= '9') || c == '-' || c == '_';
    }

    private static boolean isAttributeNameCharacter(char c) {
        return isNameCharacter(c);
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    private static boolean isHtmlWhitespace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\f' || c == '\r';
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid HTML material");
    }
}
