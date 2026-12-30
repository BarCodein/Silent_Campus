package org.quietcampus.core;

import org.quietcampus.core.StudyQuiz.Kind;
import org.quietcampus.core.StudyQuiz.Question;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Pattern;

/** Explicit question headers prevent an unlabeled block being guessed as single or multiple choice. */
final class StudyQuizText {
    private static final int MAX_QUESTIONS = 40;
    private static final int MAX_TEXT = 20_000;
    private static final List<String> TRUTH = List.of("正确", "错误");
    private static final String NUMBER = "(?:第 *+[0-9]{1,3} *+题 *+[:、.]?|[0-9]{1,3}[.、)]|\\([0-9]{1,3}\\)) *+";
    private static final Pattern TAG = Pattern.compile("^(?:" + NUMBER + ")?\\[ *+[\\p{IsHan}]{2,8}+ *+]");
    private static final Pattern HEADER = Pattern.compile(
            "^(?:" + NUMBER + ")?"
                    + "(?:\\[ *+([\\p{IsHan}]{2,8}+) *+]|\\( *+([\\p{IsHan}]{2,8}+) *+\\)"
                    + "|([\\p{IsHan}]{2,8}+)(?=[: ]|$)) *+:? *+");
    private static final Pattern OPTION = Pattern.compile(
            "(?:^|(?<=[ ?。:]))(?:([a-zA-Z])[.、):]|\\(([a-zA-Z])\\)|^([A-Z])(?= |$)) *+");
    private static final Pattern ANSWER = Pattern.compile("^(?:参考答案|正确答案|答案|解析|我的答案) *+:");
    private static final Pattern UNSAFE = Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]");

    private StudyQuizText() {}

    static void checkLength(int size) {
        if (size > MAX_TEXT) throw new IllegalArgumentException("题目文本最多 20000 个字符");
    }

    static String field(String text) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException("题干和选项不能为空");
        checkLength(text.length());
        if (UNSAFE.matcher(text).find()) {
            throw new IllegalArgumentException("题目中存在控制字符或无效字符");
        }
        return text.strip();
    }

    static List<String> options(Kind kind, List<String> raw) {
        if (kind == Kind.TRUE_FALSE) {
            if (raw.isEmpty()) return TRUTH;
            if (raw.size() == 2 && isTruth(field(raw.get(0)), true) && isTruth(field(raw.get(1)), false)) {
                return TRUTH;
            }
            throw new IllegalArgumentException("判断题的 A 必须为正确，B 必须为错误");
        }
        if (kind == Kind.FILL || kind == Kind.OPEN) {
            if (!raw.isEmpty()) throw new IllegalArgumentException("填空和简答题不能带选项");
            return List.of();
        }
        if (raw.size() < 2 || raw.size() > 26) throw new IllegalArgumentException("选择题需要 2 到 26 个选项");
        var result = new ArrayList<String>();
        var unique = new HashSet<String>();
        for (String value : raw) {
            String item = field(value);
            if (!unique.add(narrow(item))) throw new IllegalArgumentException("选项内容重复，请核对原题");
            result.add(item);
        }
        return List.copyOf(result);
    }

    private static boolean isTruth(String text, boolean expected) {
        return expected
                ? List.of("正确", "对", "是", "√", "✓").contains(text) || text.equalsIgnoreCase("true")
                : List.of("错误", "错", "否", "×", "✗").contains(text) || text.equalsIgnoreCase("false");
    }

    // Only width variants are folded. In particular, ² and ½ must never silently turn into digit strings.
    static String narrow(String text) {
        var result = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '！' && c <= '～') c -= 0xfee0;
            if (Character.isSpaceChar(c)) c = ' ';
            result.append(c);
        }
        return result.toString();
    }

    private static Kind kind(String label) {
        return switch (label) {
            case "单选", "单选题", "单项选择", "单项选择题" -> Kind.SINGLE;
            case "多选", "多选题", "多项选择", "多项选择题" -> Kind.MULTIPLE;
            case "判断", "判断题", "是非题" -> Kind.TRUE_FALSE;
            case "填空", "填空题" -> Kind.FILL;
            case "简答", "简答题", "问答题", "开放题" -> Kind.OPEN;
            default -> null;
        };
    }

    static List<Question> parse(String text) {
        List<Question> questions = read(text);
        // Reject ambiguous input before the user invests time in a draft that cannot be reopened.
        format(questions);
        return questions;
    }

    private static List<Question> read(String text) {
        if (text == null) throw new IllegalArgumentException("请粘贴题目");
        checkLength(text.length());
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        var questions = new ArrayList<Question>();
        Block current = null;
        int lineNumber = 0;
        boolean gap = false;
        for (String raw : text.split("\\r\\n|[\\r\\n\\u2028\\u2029]")) {
            lineNumber++;
            String line = raw.replace('\t', ' ').replace('\u00a0', ' ').replace('\u202f', ' ');
            if (UNSAFE.matcher(line).find()) throw error(lineNumber, "存在控制字符或无效字符");
            line = line.strip();
            if (line.isEmpty()) {
                gap = true;
                continue;
            }
            String syntax = narrow(line).replace('【', '[').replace('】', ']');
            var header = HEADER.matcher(syntax);
            Kind next = null;
            if (header.find()) {
                String label = header.group(1) != null ? header.group(1)
                        : header.group(2) != null ? header.group(2) : header.group(3);
                next = kind(label);
            }
            if (next != null) {
                if (current != null) questions.add(current.finish());
                if (questions.size() == MAX_QUESTIONS) throw error(lineNumber, "每次最多导入 40 题");
                current = new Block(next, lineNumber);
                if (TAG.matcher(syntax.substring(header.end())).find()) {
                    throw error(lineNumber, "题型重复或题干开头的方括号含义不明");
                }
                line = line.substring(header.end());
                gap = false;
            } else if (current == null || TAG.matcher(syntax).find()) {
                throw error(lineNumber, "请在题目前标明单选、多选、判断、填空或简答");
            } else if (ANSWER.matcher(syntax).find()) {
                throw error(lineNumber, "请去掉答案和解析后再导入");
            }
            if (!line.isEmpty()) current.append(line, lineNumber, gap);
            gap = false;
        }
        if (current == null) throw new IllegalArgumentException("请粘贴题目");
        questions.add(current.finish());
        return List.copyOf(questions);
    }

    private static IllegalArgumentException error(int line, String message) {
        return new IllegalArgumentException("第 " + line + " 行，" + message);
    }

    private static final class Block {
        private final Kind kind;
        private final int start;
        private final StringBuilder prompt = new StringBuilder();
        private final List<String> options = new ArrayList<>();
        private StringBuilder part = prompt;

        Block(Kind kind, int start) {
            this.kind = kind;
            this.start = start;
        }

        void append(String text, int line, boolean gap) {
            var marker = OPTION.matcher(narrow(text));
            int offset = 0;
            while (marker.find()) {
                if (marker.group(3) != null && (kind == Kind.OPEN || kind == Kind.FILL || prompt.isEmpty())) continue;
                if (kind == Kind.OPEN || kind == Kind.FILL) throw error(line, "题型与选项冲突");
                join(text.substring(offset, marker.start()), line, gap);
                if (part.isEmpty()) throw error(line, "请补全题干和选项");
                if (part != prompt) options.add(part.toString());
                String label = marker.group(1) != null ? marker.group(1)
                        : marker.group(2) != null ? marker.group(2) : marker.group(3);
                if (Character.toUpperCase(label.charAt(0)) != 'A' + options.size()) {
                    throw error(line, "请从 A 开始连续标记选项，不要跳号或重复");
                }
                part = new StringBuilder();
                offset = marker.end();
                gap = false;
            }
            join(text.substring(offset), line, gap);
        }

        private void join(String fragment, int line, boolean gap) {
            String value = fragment.strip();
            if (value.isEmpty()) return;
            if (!part.isEmpty()) {
                if (gap) throw error(line, "新题缺少题型，或段落间多了空行");
                part.append(' ');
            }
            part.append(value);
        }

        Question finish() {
            if (part != prompt) options.add(part.toString());
            try {
                return new Question(kind, prompt.toString(), options);
            } catch (IllegalArgumentException invalid) {
                throw error(start, invalid.getMessage());
            }
        }
    }

    static String format(List<Question> questions) {
        if (questions == null || questions.isEmpty() || questions.size() > MAX_QUESTIONS) {
            throw new IllegalArgumentException("请提供 1 到 40 题");
        }
        String result = render(questions);
        if (!read(result).equals(questions)) throw new IllegalArgumentException("规范文本无法保留原题，请核对格式");
        return result;
    }

    private static String render(List<Question> questions) {
        var result = new StringBuilder();
        for (Question question : questions) {
            if (question == null) throw new IllegalArgumentException("缺少题目");
            if (!result.isEmpty()) result.append("\n\n");
            String label = switch (question.kind()) {
                case SINGLE -> "单选";
                case MULTIPLE -> "多选";
                case TRUE_FALSE -> "判断";
                case FILL -> "填空";
                case OPEN -> "简答";
            };
            result.append('[').append(label).append("] ").append(question.prompt());
            if (question.kind() == Kind.SINGLE || question.kind() == Kind.MULTIPLE) {
                for (int i = 0; i < question.options().size(); i++) {
                    result.append('\n').append((char) ('A' + i)).append(". ").append(question.options().get(i));
                }
            }
            checkLength(result.length());
        }
        return result.toString();
    }
}
