package org.quietcampus.core;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Keeps source clauses intact in the checklist. Only explicit constraints participate in conflict checks. */
final class StudyAssignmentLimits {
    private static final String DIGITS = "零一二三四五六七八九";
    private static final String NUMERALS = DIGITS + "〇两十百千万";
    private static final String AMOUNT = "(?:[0-9]{1,6}+|[" + NUMERALS + "]{1,10}+)";
    private static final Pattern THOUSANDS = Pattern.compile(
            "(?<=[0-9０-９]),(?=[0-9０-９]{3} *+[字—–~～至到-])");
    private static final Pattern WORDS = Pattern.compile(
            "(?<![.0-9" + NUMERALS + "])(" + AMOUNT + ") *+"
                    + "(?:字? *+(?:-|—|–|~|～|至|到) *+(" + AMOUNT + ") *+)?字(?!体|符|节|母)");
    private static final Pattern SCOPE = Pattern.compile(
            "正文|摘要|引言|结论|每题|每段|每篇|每人|全文|图注|参考文献|第 *+[0-9" + NUMERALS + "]{1,4}+ *+题");
    private static final Pattern LIMIT = Pattern.compile(
            "(不少于|不得少于|不能少于|不低于|至少|最少|不超过|不得超过|不能超过|不多于|不高于|至多|最多|"
                    + "不应超过|小于|少于|大于|超过|多于|约|大约|≥|≤|>=|<=|>|<)$");
    private static final Pattern FORMAT = Pattern.compile(
            "(?<![A-Z0-9])(?:PDF|DOCX?|WORD|PPTX?|XLSX?|PNG|JPE?G|ZIP|RAR|TXT|MARKDOWN)(?![A-Z0-9])");
    private static final Pattern PRESENTATION = Pattern.compile(
            "文件|格式|上传|提交|附件|命名|手写|手绘|图片|绘图|画图|示意图|图表|照片|拍照|截图|扫描|附图|"
                    + "打印|电子版|纸质|版式|字体|字号|行距|页数|[0-9一二三四五六七八九十] *+页|截止|交至|交到|盖章|签名");
    private static final Pattern ALTERNATIVE = Pattern.compile("或|任选|均可|均接受|可选|选一|不限");
    private static final Pattern DENIED = Pattern.compile(
            "不接受|不要|(?:不得|不能)(?!超过|少于)|不允许|禁止|不收|请勿|拒收|不可|不支持");
    private static final Pattern ONLY = Pattern.compile("只能|仅限|只限|仅允许|只允许|只收|仅收|只接受|仅接受|仅可|只可|只交|仅交");
    private static final Pattern REQUIRED = Pattern.compile("必须|需提交|务必|格式为|要求|提交|上传|交付|保存为");
    private static final Pattern IMAGE = Pattern.compile("拍照|附图|图片|截图|照片|扫描件");
    private final Map<String, Bounds> counts = new HashMap<>();
    private final Set<String> required = new HashSet<>();
    private final Set<String> forbidden = new HashSet<>();
    private final Set<String> exclusive = new HashSet<>();
    private final Set<String> requiredImages = new HashSet<>();
    private final Set<String> forbiddenImages = new HashSet<>();
    private boolean unknownLength;
    private boolean reversed;
    private boolean hand;
    private boolean noHand;

    boolean observe(String source) {
        String text = narrow(THOUSANDS.matcher(source).replaceAll(""));
        boolean relevant = PRESENTATION.matcher(text).find();
        String scope = "";
        for (String part : text.split("[，,]")) {
            var word = WORDS.matcher(part);
            int end = 0;
            while (word.find()) {
                relevant = true;
                String prefix = part.substring(end, word.start()).strip();
                String suffix = part.substring(word.end()).strip();
                var section = SCOPE.matcher(prefix);
                while (section.find()) scope = section.group();
                if (ALTERNATIVE.matcher(part).find() || prefix.contains("建议") || prefix.endsWith("约")
                        || suffix.startsWith("左右") || suffix.startsWith("上下")) {
                    unknownLength = true;
                } else {
                    apply(scope, prefix, suffix, number(word.group(1)), number(word.group(2)));
                }
                end = word.end();
            }
            var remaining = SCOPE.matcher(part.substring(end));
            while (remaining.find()) scope = remaining.group();
            if (end == 0 && part.contains("字数")) {
                relevant = true;
                if (!part.contains("不限")) unknownLength = true;
            }
            relevant |= presentation(part);
        }
        return relevant;
    }

    private static String narrow(String source) {
        var text = new StringBuilder();
        for (char c : source.toCharArray()) {
            if (c >= '！' && c <= '～') c -= 0xfee0;
            text.append(c);
        }
        return text.toString().toUpperCase(Locale.ROOT);
    }

    private void apply(String scope, String prefix, String suffix, int first, int last) {
        if (first <= 0 || last == 0) {
            unknownLength = true;
            return;
        }
        int min = first;
        int max = first;
        if (last > 0) {
            if (last < first) {
                reversed = true;
                return;
            }
            max = last;
        } else {
            var marker = LIMIT.matcher(prefix);
            String relation = marker.find() ? marker.group() : "";
            switch (relation) {
                case "至少", "最少", "不少于", "不得少于", "不能少于", "不低于", "≥", ">=" -> max = Integer.MAX_VALUE;
                case "不超过", "不得超过", "不能超过", "不多于", "不高于", "至多", "最多", "不应超过", "≤", "<=" -> min = 0;
                case "少于", "小于", "<" -> { min = 0; max--; }
                case "超过", "大于", "多于", ">" -> { min++; max = Integer.MAX_VALUE; }
                default -> {
                    if (suffix.startsWith("以上")) max = Integer.MAX_VALUE;
                    if (suffix.startsWith("以下") || suffix.startsWith("以内")) min = 0;
                }
            }
        }
        counts.merge(scope, new Bounds(min, max), Bounds::intersect);
    }

    private record Bounds(int min, int max) {
        Bounds intersect(Bounds other) {
            return new Bounds(Math.max(min, other.min), Math.min(max, other.max));
        }
    }

    // -1 means no upper endpoint. Zero marks an untrusted or nonpositive number.
    private static int number(String token) {
        if (token == null) return -1;
        if (Character.isDigit(token.charAt(0))) return Integer.parseInt(token);
        int total = 0;
        int digit = -1;
        int previous = Integer.MAX_VALUE;
        for (char c : token.replace('两', '二').replace('〇', '零').toCharArray()) {
            int n = DIGITS.indexOf(c);
            if (n >= 0) {
                if (digit > 0) return 0;
                digit = n;
            } else {
                int unit = switch (c) {
                    case '万' -> 10_000;
                    case '千' -> 1_000;
                    case '百' -> 100;
                    default -> 10;
                };
                if (unit >= previous || digit == 0) return 0;
                if (digit < 0 && (unit != 10 || total != 0)) return 0;
                total += unit * (digit < 0 ? 1 : digit);
                previous = unit;
                digit = -1;
            }
        }
        if (digit > 0 && total > 0 && previous > 10 && !token.contains("零")) return 0;
        return total + Math.max(digit, 0);
    }

    private boolean presentation(String part) {
        var file = FORMAT.matcher(part);
        var formats = new HashSet<String>();
        while (file.find()) formats.add(file.group().equals("JPEG") ? "JPG" : file.group());
        if (ALTERNATIVE.matcher(part).find() || part.contains("无需") || part.contains("不必")) return !formats.isEmpty();
        boolean denied = DENIED.matcher(part).find();
        boolean only = ONLY.matcher(part).find();
        boolean must = REQUIRED.matcher(part).find();
        if (part.contains("手写")) {
            if (denied) noHand = true;
            else if (!part.contains("可以") && !part.contains("建议")) hand = true;
        }
        if (part.contains("打印") && only && !denied) noHand = true;
        var image = IMAGE.matcher(part);
        while (image.find()) {
            if (denied) forbiddenImages.add(image.group());
            else if (must || only || part.contains("需")) requiredImages.add(image.group());
        }
        if (denied) forbidden.addAll(formats);
        else if (only && formats.size() == 1) exclusive.addAll(formats);
        else if (must) required.addAll(formats);
        return !formats.isEmpty();
    }

    void review(Set<String> warnings) {
        if (reversed) warnings.add("字数范围的上限小于下限，请核对原文。");
        if (counts.values().stream().anyMatch(bounds -> bounds.min > bounds.max)) {
            warnings.add("同一部分的字数要求相互冲突，请确认实际范围。");
        }
        Bounds total = counts.get("全文");
        Bounds body = counts.get("正文");
        if (total != null && body != null && total.max < body.min) {
            warnings.add("全文字数上限小于正文下限，请核对统计范围。");
        }
        if (unknownLength) warnings.add("字数含约数、选项或未明确的限制，请核对允许范围。");
        if (hand && noHand) warnings.add("手写要求可能冲突，请核对是否允许打印或手写。");
        if (requiredImages.stream().anyMatch(forbiddenImages::contains)) {
            warnings.add("图片要求可能冲突，请核对是否允许拍摄或附图。");
        }
        if (exclusive.size() > 1 || exclusive.stream().anyMatch(forbidden::contains)
                || required.stream().anyMatch(forbidden::contains)
                || !exclusive.isEmpty() && !exclusive.containsAll(required)) {
            warnings.add("文件格式要求可能冲突，请分别核对正文和附件的允许格式。");
        }
    }
}
