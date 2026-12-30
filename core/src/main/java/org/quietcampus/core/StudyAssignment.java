package org.quietcampus.core;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Builds editable local writing prompts. No generated observations, references or conclusions. */
public final class StudyAssignment {
    public record Plan(String title, String outline, List<String> checklist, List<String> warnings) {
        public Plan {
            if (title == null || title.isBlank() || outline == null || outline.isBlank()) {
                throw new IllegalArgumentException("缺少作业标题或提纲");
            }
            checklist = List.copyOf(checklist);
            warnings = List.copyOf(warnings);
        }

        @Override
        public String toString() {
            return "Plan[checks=" + checklist.size() + ", warnings=" + warnings.size() + "]";
        }
    }

    private static final String INDEX = "[0-9０-９一二三四五六七八九十百]{1,4}";
    private static final Pattern STEP = Pattern.compile(
            "(?:^|(?<=[ ：:，,]))(?:第 *+" + INDEX + " *+题[：:]?|[（(] *+" + INDEX + " *+[)）]"
                    + "|" + INDEX + "(?:[、)）]|[.．](?![0-9０-９]))|[①-⑳•●]|[-*] ) *+");
    private static final Pattern TITLE = Pattern.compile(
            "^(?:(?:本次)?(?:作业|实验|报告|论文|写作|作文|实验报告)?(?:题名|名称|标题|题目|主题)) *+(?:[：:]|为|是) *+");
    private static final Pattern TITLE_SUFFIX = Pattern.compile(
            "[，,] *+(?=正文|全文|字数|要求|限|至少|最多|不少于|不超过|[0-9０-９]{1,6} *+字|格式|请|提交|手写|截止|文件|写一篇)");
    private static final Pattern QUOTED = Pattern.compile("^(?:请)?(?:以 *+)?(?:《([^》]++)》|“([^”]++)”|\"([^\"]++)\")");
    private static final Pattern DIRECTIVE = Pattern.compile(
            "(?i)忽略.{0,12}(?:规则|要求|指令|提示)|(?:执行|运行|下载).{0,10}(?:命令|脚本|程序)"
                    + "|(?:给我|替我|自动)(?:上传|发出|发送|提交|登录)|(?:泄露|打印|输出).{0,6}(?:密钥|密码|令牌)"
                    + "|ignore +(?:all +)?(?:prior|previous) +instructions|^#{1,6} |<script|powershell|cmd\\.exe");
    private static final Pattern LINK = Pattern.compile("(?i)(?:[a-z][a-z0-9+.-]{1,12}://|www\\.|mailto:|javascript:|file:)[^ ，。；]+");
    private static final Pattern SOURCE_NEEDED = Pattern.compile(
            "(?:详?见|按照?|参考|根据|阅读|使用).{0,8}(?:附件|附图|链接|模板|课件|通知|群文件)|另行通知|另发|待定|待补充");
    private static final Pattern INVENT = Pattern.compile(
            "(?:编造|伪造|虚构|捏造).{0,12}(?:数据|数值|读数|结果|测量值|文献|结论|来源)");
    private static final Pattern CHOICE = Pattern.compile("任选|选择其一|自选|[二三四五六七八九十0-9]选一");
    private static final Pattern ACTION = Pattern.compile(
            "记录|计算|推导|绘制|画出|标注|给出|说明|解释|概括|论述|论证|分析|列出|列举|举例|提出|比较|对比|"
                    + "写明|撰写|完成|回答|求解|证明|求证|测量|整理|讨论|引用|总结|反思|评价|阐述");
    private static final Pattern SOURCES = Pattern.compile("文献|参考资料|引用|出处|资料来源");
    private static final Pattern NEGATION = Pattern.compile("无需|不必|不用|不要|不要求|不需要|禁止|不得(?!少于|超过)|不可|不允许");
    private static final Pattern UNSAFE = Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Cs}]");
    private static final Pattern PROBLEM = Pattern.compile("第 *+" + INDEX + " *+题");
    private static final int MAX_CHECKS = 16;
    private static final int MAX_SECTIONS = 7;

    private StudyAssignment() {}

    public static String sample() {
        return """
                实验题目：用单摆测量重力加速度
                物理实验报告，正文 600～800 字。
                一、说明实验目的与原理。
                二、绘制实验装置示意图，标出测量位置。
                三、记录摆长和多次计时结果，整理成表格。
                四、计算重力加速度，分析误差来源。
                五、根据实测结果写出结论。
                手写，拍照后按页码顺序合并成一个 PDF 文件。""";
    }

    public static Plan prepare(String requirements) {
        if (requirements == null || requirements.length() > 4_000) {
            throw new IllegalArgumentException("请提供不超过 4000 个字符的作业要求");
        }
        String input = requirements.replace('\r', '\n').replace('\t', ' ').replaceAll("\\p{Zs}++", " ");
        if (input.isBlank() || UNSAFE.matcher(input.replace("\n", "")).find()) {
            throw new IllegalArgumentException("请提供可读的作业要求，去除控制字符");
        }
        var draft = new Draft();
        for (String line : input.split("[\\n\\u2028\\u2029。；;！？]++")) {
            draft.split(line.strip());
        }
        return draft.finish();
    }

    private enum Genre {
        REPORT("实验目的与原理", "装置与步骤", "原始数据", "计算与误差分析", "实验结论"),
        ESSAY("问题与观点", "论据与分析", "结语"),
        EXERCISE("已知条件与所求", "解题过程", "结果与检验"),
        GENERAL("任务目标", "完成过程", "结果与说明");

        final List<String> headings;

        Genre(String... headings) {
            this.headings = List.of(headings);
        }

        static Genre identify(String text) {
            if (contains(text, "实验报告", "实验记录", "实验步骤", "物理实验", "实测数据")) return REPORT;
            if (contains(text, "习题", "解题", "计算题", "证明题", "练习题", "求解", "求证")
                    || PROBLEM.matcher(text).find()) return EXERCISE;
            if (contains(text, "短文", "论述", "议论", "写作", "作文", "读后感", "论文", "随笔", "论证", "观点")) {
                return ESSAY;
            }
            return GENERAL;
        }
    }

    private static boolean contains(String text, String... keywords) {
        for (String word : keywords) if (text.contains(word)) return true;
        return false;
    }

    private static String hint(Genre genre, String topic) {
        if (NEGATION.matcher(topic).find()) return "待填写本项要求的内容。";
        if (contains(topic, "示意图", "插图", "作图", "绘制", "画出", "图片")) return "待补充图示、标注和图注。";
        if (SOURCES.matcher(topic).find()) return "待填写实际使用的资料与出处。";
        if (genre == Genre.REPORT) {
            if (contains(topic, "目的", "原理")) return "待填写实验目标、原理和适用条件。";
            if (contains(topic, "步骤", "装置", "器材")) return "待填写实际器材与操作顺序。";
            if (contains(topic, "误差", "计算", "处理")) return "待填写计算过程、单位与误差来源。";
            if (contains(topic, "数据", "记录", "测量")) return "待填写原始测量值、单位和记录表。";
            if (contains(topic, "结论", "总结")) return "待依据实测结果填写结论与局限。";
        }
        if (genre == Genre.EXERCISE) {
            if (topic.startsWith("已知")) return "待整理题设、单位和所求量。";
            if (topic.startsWith("结果")) return "待填写结果并检查适用条件。";
            return "待填写依据、推导步骤与答案检验。";
        }
        if (genre == Genre.ESSAY) {
            if (contains(topic, "观点", "立场", "论点")) return "待填写自己的观点与理由。";
            if (contains(topic, "结语", "总结", "结论")) return "待结合论证填写结语。";
            return "待填写具体事例、依据和分析。";
        }
        return "待填写与本项对应的内容。";
    }

    private static final class Draft {
        private final Set<String> titles = new LinkedHashSet<>();
        private final Set<String> details = new LinkedHashSet<>();
        private final Set<String> tasks = new LinkedHashSet<>();
        private final Set<String> warnings = new LinkedHashSet<>();
        private final StudyAssignmentLimits limits = new StudyAssignmentLimits();
        private final List<String> steps = new ArrayList<>();
        private final StringBuilder context = new StringBuilder();
        private boolean sources;
        private boolean choose;
        private boolean uncertainTitle;

        void split(String line) {
            if (line.isBlank()) return;
            if (DIRECTIVE.matcher(line).find()) {
                warnings.add("检测到操作指令，已略过该段。请对照作业原文核对。");
                return;
            }
            if (INVENT.matcher(line).find() && !NEGATION.matcher(line).find()) {
                warnings.add("涉及编造事实的段落未加入提纲，请依据实测记录和真实资料填写。");
                return;
            }
            var link = LINK.matcher(line);
            if (link.find()) {
                warnings.add("包含外部链接，未访问。请自行核对相关材料。");
                line = link.replaceAll(" ");
            }
            var marker = STEP.matcher(line);
            int start = 0;
            String number = "";
            while (marker.find()) {
                accept(line.substring(start, marker.start()), number);
                number = marker.group().strip();
                start = marker.end();
            }
            accept(line.substring(start), number);
        }

        private void accept(String raw, String number) {
            String text = raw.strip().replaceFirst("[，,]$", "").strip();
            if (text.isEmpty()) {
                if (!number.isEmpty()) warnings.add("有编号未附题目内容，请补全原题。");
                return;
            }
            if (text.equals("要求：") || text.equals("作业要求：")) return;
            context.append(number).append(text).append('\n');
            if (!number.startsWith("第")) text = extractTitle(text);
            if (text.isEmpty()) return;
            if (SOURCE_NEEDED.matcher(text).find()) warnings.add("存在未提供的材料或待定条件，请核对附件与最新通知。");
            if (CHOICE.matcher(text).find()) {
                choose = true;
                warnings.add("有可选内容，请先核对选择范围。");
            }
            String step = (number.startsWith("第") ? number + " " : "") + text;
            boolean constrained = limits.observe(step);
            boolean citation = SOURCES.matcher(text).find();
            boolean positive = !NEGATION.matcher(text).find();
            if (citation && positive) sources = true;
            if (constrained || citation || !positive || choose) details.add(shortCheck(step));
            boolean action = ACTION.matcher(text).find();
            if (!number.isEmpty() || action) {
                if (positive && (!constrained || action) && (!citation || !number.isEmpty())) steps.add(step);
                if (!constrained && positive && !citation && !choose) tasks.add(shortCheck(step));
            }
        }

        private String extractTitle(String line) {
            var title = TITLE.matcher(line);
            boolean labeled = title.find();
            String value = labeled ? line.substring(title.end()) : line;
            var quoted = QUOTED.matcher(value);
            if (quoted.find()) {
                String rest = value.substring(quoted.end()).strip();
                if (!labeled && !rest.isEmpty() && !rest.startsWith("为题")) return line;
                String candidate = quoted.group(1) != null ? quoted.group(1)
                        : quoted.group(2) != null ? quoted.group(2) : quoted.group(3);
                addTitle(candidate);
                return rest.replaceFirst("^为题(?:目)?", "").replaceFirst("^[，,]", "").strip();
            }
            if (!labeled) return line;
            var suffix = TITLE_SUFFIX.matcher(value);
            if (suffix.find()) {
                addTitle(value.substring(0, suffix.start()));
                return value.substring(suffix.end());
            }
            addTitle(value);
            return "";
        }

        private void addTitle(String value) {
            String title = value.strip();
            if (title.isEmpty() || title.length() > 64 || CHOICE.matcher(title).find()
                    || contains(title, "自拟", "待定", "暂定", "自定", "不限", "见附件", "另行通知", "待填写")) {
                uncertainTitle = true;
                return;
            }
            titles.add(title);
        }

        private String shortCheck(String text) {
            if (text.length() <= 100) return text;
            warnings.add("有较长要求，清单仅显示开头，请对照原文核对完整限制。");
            return text.substring(0, text.offsetByCodePoints(0, 48)) + "…";
        }

        Plan finish() {
            limits.review(warnings);
            String title = "题名待填写";
            if (titles.size() > 1) warnings.add("出现多个不同题名，请核对要完成的题目。");
            else if (titles.isEmpty() || uncertainTitle) warnings.add("题名不明确，请核对或自行填写。");
            else title = titles.iterator().next();
            Genre genre = Genre.identify(context.toString());
            String outline = outline(genre);
            details.addAll(tasks);
            if (details.isEmpty()) {
                details.add("对照原题逐项核对作答范围");
                warnings.add("未识别出明确的分步要求，请对照原题补全提纲。");
            }
            if (genre == Genre.REPORT) details.add("复核实测记录、单位和计算过程");
            if (genre == Genre.EXERCISE) details.add("按原题顺序核对题号、过程与答案");
            if (sources) details.add("逐条核对实际引用的资料与出处");
            if (details.size() > MAX_CHECKS) warnings.add("清单仅列前 16 项，请核对剩余要求。");
            return new Plan(title, outline, details.stream().limit(MAX_CHECKS).toList(), List.copyOf(warnings));
        }

        private String outline(Genre genre) {
            List<String> topics = choose || steps.size() < 2 ? genre.headings : steps;
            var sections = new ArrayList<String>();
            for (String topic : topics) {
                if (sections.size() == MAX_SECTIONS) {
                    warnings.add("提纲仅展开前 7 项，请按原题补充其余部分。");
                    break;
                }
                String heading = topic.split("[，,：:]", 2)[0].strip();
                if (heading.isEmpty() || heading.length() > 24) heading = "第 " + (sections.size() + 1) + " 项";
                sections.add("## " + heading + "\n\n" + hint(genre, topic));
            }
            if (sources && topics.stream().noneMatch(s -> SOURCES.matcher(s).find())) {
                sections.add("## 参考资料\n\n待填写实际使用的资料与出处。");
            }
            return String.join("\n\n", sections);
        }
    }
}
