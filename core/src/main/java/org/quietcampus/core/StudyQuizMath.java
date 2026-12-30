package org.quietcampus.core;

import org.quietcampus.core.StudyQuiz.Kind;
import org.quietcampus.core.StudyQuiz.Question;
import org.quietcampus.core.StudyQuiz.Suggestion;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Optional;
import java.util.regex.Pattern;

/** Exact, bounded arithmetic. Every character of an expression and every option must be accounted for. */
final class StudyQuizMath {
    private static final int MAX_EXPRESSION = 256;
    private static final int MAX_DEPTH = 16;
    private static final int MAX_STEPS = 64;
    private static final int MAX_BITS = 256;
    private static final int MAX_POWER = 32;
    private static final Pattern TARGET = Pattern.compile(
            "^(?:下列|以下|下面)(?:哪些|哪项|哪一项|哪个)(?:算式|式子|表达式|选项|数)?"
                    + "(?:的(?:计算结果|结果|值))?(?:等于|是|为) *+");
    private static final Pattern CALCULATE = Pattern.compile("^(?:请计算|计算|求值|算一算|求下式的值) *+:? *+");
    private static final Pattern BLANK = Pattern.compile(
            "(?:=|等于|的(?:计算结果|结果|值)[是为]) *+(?:_++|\\( *+\\)|多少)?$");
    private static final Pattern JUDGMENT_BLANK = Pattern.compile("\\( *+\\)$");
    private static final Pattern SUPERSCRIPT = Pattern.compile("[⁰¹²³⁴⁵⁶⁷⁸⁹]");
    private static final Pattern RELATION = Pattern.compile("<=|>=|!=|[<>=≠≤≥]");
    private static final String UNSUPPORTED = "仅支持完整的算术式，请核对题意与符号。";
    private static final String COMPLEX = "算式过长、嵌套过深或数值过大，请手动核算。";

    private StudyQuizMath() {}

    static Suggestion suggest(Question question) {
        try {
            String prompt = normalize(question.prompt());
            if (prompt.endsWith("?") || prompt.endsWith("。")) {
                prompt = prompt.substring(0, prompt.length() - 1).strip();
            }
            if (question.kind() == Kind.TRUE_FALSE) return judge(prompt);
            boolean selection = question.kind() == Kind.SINGLE || question.kind() == Kind.MULTIPLE;
            var target = TARGET.matcher(prompt);
            boolean explicit = selection && target.find();
            String body = explicit ? prompt.substring(target.end()) : CALCULATE.matcher(prompt).replaceFirst("");
            var blank = BLANK.matcher(body);
            boolean hasBlank = blank.find();
            var calculation = new Expression(hasBlank ? body.substring(0, blank.start()) : body);
            Value result = calculation.evaluate();
            if (!explicit && !hasBlank && calculation.steps == 0) {
                return manual("只有数值，无法确认题目要求。");
            }
            String explanation = calculation.explanation(result);
            if (!selection) return answered(result.display(), explanation);
            var matches = new StringBuilder();
            for (int i = 0; i < question.options().size(); i++) {
                char label = (char) ('A' + i);
                try {
                    var option = new Expression(normalize(question.options().get(i))).evaluate();
                    if (option.equals(result)) matches.append(label);
                } catch (Uncertain issue) {
                    return manual("选项 " + label + " 无法精确核对。" + issue.getMessage());
                }
            }
            if (matches.isEmpty()) return manual(explanation + "没有相符的选项。");
            if (question.kind() == Kind.SINGLE && matches.length() != 1) {
                return manual(explanation + "多个选项相符，请核对单选题。");
            }
            if (question.kind() == Kind.MULTIPLE && matches.length() < 2) {
                return manual(explanation + "仅一个选项相符，请核对多选题。");
            }
            return answered(matches.toString(), explanation + "与选项 " + matches + " 的值相同。");
        } catch (Uncertain issue) {
            return manual(issue.getMessage());
        }
    }

    private static Suggestion judge(String prompt) {
        prompt = JUDGMENT_BLANK.matcher(prompt).replaceFirst("");
        var relation = RELATION.matcher(prompt);
        if (!relation.find()) return manual("判断题需要一个可计算的等式或不等式。");
        String operator = relation.group();
        String first = prompt.substring(0, relation.start());
        String second = prompt.substring(relation.end());
        if (relation.find()) return manual("出现多个比较符号，请人工判断。");
        Value left = new Expression(first).evaluate();
        Value right = new Expression(second).evaluate();
        int order = left.compareTo(right);
        boolean holds = switch (operator) {
            case "=" -> order == 0;
            case "!=", "≠" -> order != 0;
            case "<" -> order < 0;
            case ">" -> order > 0;
            case "<=", "≤" -> order <= 0;
            case ">=", "≥" -> order >= 0;
            default -> throw new Uncertain(UNSUPPORTED);
        };
        return answered(holds ? "A" : "B", "化简为 " + left.display() + " " + operator + " " + right.display()
                + (holds ? "，成立。" : "，不成立。"));
    }

    private static Suggestion answered(String answer, String reason) {
        return new Suggestion(Optional.of(answer), reason);
    }

    private static Suggestion manual(String reason) {
        return new Suggestion(Optional.empty(), reason);
    }

    private static String normalize(String raw) {
        if (raw.length() > MAX_EXPRESSION) throw new Uncertain(COMPLEX);
        if (SUPERSCRIPT.matcher(raw).find()) {
            throw new Uncertain("检测到上标，请核对原题并用 ^ 明确乘方。");
        }
        return StudyQuizText.narrow(raw).replace('−', '-').replace('×', '*').replace('÷', '/').strip();
    }

    private static final class Uncertain extends RuntimeException {
        Uncertain(String reason) {
            super(reason);
        }
    }

    private record Value(BigInteger n, BigInteger d) implements Comparable<Value> {
        Value {
            if (d.signum() == 0) throw new Uncertain("除数为零，结果没有定义。");
            BigInteger gcd = n.gcd(d);
            if (d.signum() < 0) gcd = gcd.negate();
            n = n.divide(gcd);
            d = d.divide(gcd);
            if (n.abs().bitLength() > MAX_BITS || d.bitLength() > MAX_BITS) throw new Uncertain(COMPLEX);
        }

        @Override
        public int compareTo(Value other) {
            return n.multiply(other.d).compareTo(other.n.multiply(d));
        }

        Value negate() {
            return new Value(n.negate(), d);
        }

        Value add(Value other) {
            return new Value(n.multiply(other.d).add(other.n.multiply(d)), d.multiply(other.d));
        }

        Value multiply(Value other) {
            return new Value(n.multiply(other.n), d.multiply(other.d));
        }

        Value divide(Value other) {
            return new Value(n.multiply(other.d), d.multiply(other.n));
        }

        Value pow(Value power) {
            if (!power.d.equals(BigInteger.ONE) || power.n.abs().compareTo(BigInteger.valueOf(MAX_POWER)) > 0) {
                throw new Uncertain("只计算绝对值不超过 32 的整数次幂。");
            }
            if (n.signum() == 0 && power.n.signum() == 0) throw new Uncertain("零的零次幂需核对约定。");
            int exponent = power.n.abs().intValueExact();
            return power.n.signum() < 0 ? new Value(d.pow(exponent), n.pow(exponent))
                    : new Value(n.pow(exponent), d.pow(exponent));
        }

        Value root() {
            if (n.signum() < 0) throw new Uncertain("负数没有实数平方根。");
            BigInteger top = n.sqrt();
            BigInteger bottom = d.sqrt();
            if (!top.multiply(top).equals(n) || !bottom.multiply(bottom).equals(d)) {
                throw new Uncertain("平方根不是有理数，请手动保留根式。");
            }
            return new Value(top, bottom);
        }

        String display() {
            if (d.equals(BigInteger.ONE)) return n.toString();
            try {
                String decimal = new BigDecimal(n).divide(new BigDecimal(d)).toPlainString();
                if (decimal.length() <= 48) return decimal;
            } catch (ArithmeticException repeating) {
                // Preserve an exact reduced fraction instead of rounding.
            }
            return n + "/" + d;
        }

        String operand() {
            String text = display();
            return text.startsWith("-") || text.contains("/") ? "(" + text + ")" : text;
        }
    }

    /** Grammar: sums of products, signed powers, then literals or groups. Multiplication and division fold left. */
    private static final class Expression {
        private final String input;
        private int position;
        private int depth;
        private int steps;
        private String lastStep;

        Expression(String input) {
            this.input = input;
        }

        Value evaluate() {
            Value result = sum();
            if (position != input.length()) throw new Uncertain(UNSUPPORTED);
            return result;
        }

        String explanation(Value result) {
            String text = result.display();
            return lastStep == null || lastStep.length() + text.length() > 64
                    ? "精确值为 " + text + "。" : lastStep + " = " + text + "。";
        }

        private boolean take(String symbol) {
            while (position < input.length() && input.charAt(position) == ' ') position++;
            if (!input.startsWith(symbol, position)) return false;
            position += symbol.length();
            return true;
        }

        private Value sum() {
            Value left = product();
            while (true) {
                if (take("+")) left = binary(left, "+", product());
                else if (take("-")) left = binary(left, "−", product());
                else return left;
            }
        }

        private Value product() {
            Value left = signedPower();
            while (true) {
                if (take("*")) left = binary(left, "×", signedPower());
                else if (take("/")) left = binary(left, "÷", signedPower());
                else return left;
            }
        }

        private Value binary(Value left, String operator, Value right) {
            if (++steps > MAX_STEPS) throw new Uncertain(COMPLEX);
            lastStep = left.operand() + " " + operator + " " + right.operand();
            return switch (operator) {
                case "+" -> left.add(right);
                case "−" -> left.add(right.negate());
                case "×" -> left.multiply(right);
                case "÷" -> left.divide(right);
                case "^" -> left.pow(right);
                default -> throw new Uncertain(UNSUPPORTED);
            };
        }

        private Value signedPower() {
            boolean negative = take("-");
            if (!negative) take("+");
            Value base = atom();
            if (take("^")) {
                boolean inverse = take("-");
                if (!inverse) take("+");
                Value exponent = atom();
                base = binary(base, "^", inverse ? exponent.negate() : exponent);
            }
            if (!negative) return base;
            lastStep = "−(" + base.display() + ")";
            return base.negate();
        }

        private Value atom() {
            boolean root = take("√");
            boolean function = !root && take("sqrt");
            Value value;
            if (take("(")) {
                if (++depth > MAX_DEPTH) throw new Uncertain(COMPLEX);
                value = sum();
                if (!take(")")) throw new Uncertain("括号不匹配，请核对算式。");
                depth--;
            } else {
                if (function) throw new Uncertain("sqrt 需要括号。");
                value = number();
            }
            if (!root && !function) return value;
            if (++steps > MAX_STEPS) throw new Uncertain(COMPLEX);
            lastStep = "√(" + value.display() + ")";
            return value.root();
        }

        private Value number() {
            int start = position;
            while (digit()) position++;
            int whole = position - start;
            int scale = 0;
            if (position < input.length() && input.charAt(position) == '.') {
                int afterDot = ++position;
                while (digit()) position++;
                scale = position - afterDot;
                if (scale == 0) throw new Uncertain(UNSUPPORTED);
            }
            if (whole + scale == 0) throw new Uncertain(UNSUPPORTED);
            if (whole + scale > 48) throw new Uncertain(COMPLEX);
            String digits = input.substring(start, position).replace(".", "");
            return new Value(new BigInteger(digits), BigInteger.TEN.pow(scale));
        }

        private boolean digit() {
            return position < input.length() && input.charAt(position) >= '0' && input.charAt(position) <= '9';
        }
    }
}
