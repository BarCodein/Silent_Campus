package org.quietcampus.core;

import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import static org.quietcampus.core.MessageDecision.Category;
import static org.quietcampus.core.MessageDecision.Delivery;
import static org.quietcampus.domain.RawItem.Kind;

/** 仅做本机分类，不执行消息里描述的操作。身份和可信映射只读 MessageContext。 */
public final class CampusRules {
    private static final Pattern RECEIPT = Pattern.compile(
            "签到回执|签到成功|已签到|签过了|签到完毕|完成了签到|签到\\s*[+＋]1|^签到[!。~]*$|^\\+1$|^收到[!。~]*$");
    private static final Pattern DEBUNKED = Pattern.compile(
            "(?<!不)(?<!非)(?:是|属|为)(?:谣言|假消息)|(?:消息|传言|说法|网传).{0,16}(?:不实|有误)|请勿相信|不要相信");
    private static final Pattern NEGATED = Pattern.compile(
            "(?:非|不|不是|并非|不算|不太|并不|不用|不必|无需|无需再|不要|不需要|不要求|没有|取消了?)\\s{0,4}$");
    private static final Pattern DEADLINE_CHANGE = Pattern.compile(
            "(?:截止|截至|ddl)(?:时间|日期)?(?:已|现)?(?:改到|改至|调整为|改为|更正为|提前至|推迟到|延至|延期至)");
    private static final Pattern CHECK_IN = Pattern.compile(
            "发起.{0,5}签到|签到.{0,4}(?:开始|进行中|卡片|链接|截止|剩余)|"
                    + "(?:请|立即|马上|记得|进入|参与|完成|点击).{0,8}签到|限时签到");
    private static final Pattern QUESTION = Pattern.compile(
            "请问|有人知道|谁知道|有没有人|怎么签|签到了吗|签到码是|^[^请，,。！]*是否|(?:吗|么|没|了吗)[?？。!]*$|[?？]$");
    private static final Pattern NOT_CANCELLED = Pattern.compile(
            "(?:未|没|并非|不|别)(?:有|会|要|能|曾)?(?:被)?(?:取消|撤销|作废|撤回|过期|失效|截止|结束)");
    private static final Pattern CANCELLED = Pattern.compile(
            "(?:作业|测验|考试|签到|任务|活动|课程|会议).{0,5}(?:已取消|取消了|取消$|作废|撤销)"
                    + "|^(?:取消|撤销|作废)(?:本次|此次|今天的)?(?:作业|测验|考试|签到|任务|活动|课程|会议)"
                    + "|无需(?:再)?(?:提交|上交|签到|完成|填写|参加)|不用(?:再)?(?:交|提交|签|做)"
                    + "|已(?:被)?撤回|撤回了(?:一条|该条|本条|这条)消息|已取消");
    private static final Pattern EXPIRED = Pattern.compile("已过期|已失效|签到已结束|签到结束|测验已结束|已截止|已关闭");
    private static final Pattern NOTICE = Pattern.compile("通知|公告|提醒|调课|停课|换教室|答疑|安排|变更|延期|延长|调整");
    private static final Pattern ASSIGNMENT = Pattern.compile("作业|实验报告|课程报告|课程设计|论文|读书报告");
    private static final Pattern QUIZ = Pattern.compile("测验|随堂测|自测|测试题|考试|小测");
    private static final Pattern ACTION = Pattern.compile(
            "请.{0,16}(?:完成|提交|上交|交齐|交到|填写|填报|报名|确认|回复|反馈|参加|上传|下载|整理|汇总|查收|签收)"
                    + "|(?:务必|需要|必须|记得|要求).{0,10}(?:交|完成|填写|填报|确认|报名|回复|参加|上传|反馈)"
                    + "|(?:前|内)(?:请)?(?:提交|上交|完成|交齐|上传|反馈|填写|报名)"
                    + "|(?:提交|上交|布置|完成)(?:本次|今天的|本周的)?(?:作业|实验报告|测验|自测|论文)"
                    + "|(?:作业|测验|考试|实验报告).{0,14}(?:截止|截至|发布|开放|延期|提交|上交|必做)|限时完成");
    private static final Pattern HUMAN = Pattern.compile(
            "本人|签名|身份证|验证码|支付|缴费|现场|考试|答题|签到|测验|提交|上交|投票|确认|授权|登录");
    private static final Pattern NON_ACTION = Pattern.compile(
            "仅供参考|不需要(?:交|提交|填写|完成)|非必做|自愿参加|示例消息|操作教程|如何提交|无需操作|不计成绩仅供练习");
    private final Clock clock;
    private final RuleSettings settings;
    private final DeadlineParser parser;

    public CampusRules(Clock clock) {
        this(clock, RuleSettings.defaults());
    }

    public CampusRules(Clock clock, RuleSettings settings) {
        this.clock = Objects.requireNonNull(clock);
        this.settings = Objects.requireNonNull(settings);
        parser = new DeadlineParser(clock.getZone());
    }

    public MessageDecision evaluate(RawItem item, MessageContext context) {
        Objects.requireNonNull(context);
        var now = clock.instant();
        var deadline = parser.parse(item, context);
        String title = normalize(item.title());
        String body = normalize(item.body());
        String text = title + " " + body;
        boolean structured = item.kind() == Kind.ASSIGNMENT || item.kind() == Kind.QUIZ || item.kind() == Kind.CHECK_IN;
        boolean checkIn = item.kind() == Kind.CHECK_IN || CHECK_IN.matcher(text).find();
        boolean directed = context.privateChat() || context.mentioned();
        boolean trusted = directed || context.importantContact() || context.teacher();
        boolean debunked = DEBUNKED.matcher(text).find();
        boolean past = deadline.dueAt().filter(due -> !due.isAfter(now)).isPresent();
        boolean oldMessage = context.sentAt().filter(time ->
                Duration.between(time, now).compareTo(settings.checkInLifetime()) >= 0).isPresent();

        if (item.progress() == RawItem.Progress.DONE) {
            return inactive(Category.FINISHED, deadline, "来源明确标记已完成");
        }
        boolean question = QUESTION.matcher(body.isEmpty() ? title : body).find();
        boolean definite = !question && !text.contains("是否") && !debunked && !NOT_CANCELLED.matcher(text).find();
        if (definite && (CANCELLED.matcher(text.strip()).find() || CANCELLED.matcher(body).find())) {
            return inactive(Category.CANCELLED, deadline, "存在明确取消或免交说明");
        }
        if ((definite && EXPIRED.matcher(text).find())
                || (!debunked && checkIn && (past || deadline.dueAt().isEmpty() && oldMessage))) {
            return inactive(Category.EXPIRED, deadline, "活动已结束或签到提醒窗口已过");
        }

        boolean receipt = RECEIPT.matcher(body.isEmpty() ? title : body).find() || title.contains("签到回执");
        boolean negative = debunked || NON_ACTION.matcher(text).find();
        if (receipt || (!structured && (negative || question))) {
            if (!directed) {
                return inactive(Category.FILTERED, deadline, receipt ? "个人回执或重复应答" : "询问或非必做信息");
            }
            checkIn = false;
            structured = false;
        }
        boolean corrected = DEADLINE_CHANGE.matcher(text).find();
        boolean action = !receipt && !negative && (!question || structured)
                && (structured || checkIn || ACTION.matcher(text).find() || positiveMatch(text, settings.actionKeywords())
                || corrected && context.courseId().isPresent() && context.trustedTaskId().isPresent());
        boolean notice = !receipt && !debunked && (item.kind() == Kind.ANNOUNCEMENT || item.kind() == Kind.LESSON
                || corrected || NOTICE.matcher(text).find());
        boolean priorityWord = !debunked && !receipt && positiveMatch(text, settings.urgentKeywords());
        if (!action && !trusted && (matches(text, settings.mutedKeywords()) || !notice && !priorityWord)) {
            return inactive(Category.FILTERED, deadline, "未命中个人、通知或任务规则");
        }

        var reasons = new ArrayList<String>();
        if (context.privateChat()) reasons.add("私聊");
        if (context.mentioned()) reasons.add("明确提及本人");
        if (context.teacher()) reasons.add("教师消息");
        if (context.importantContact()) reasons.add("重要联系人");
        if (debunked) reasons.add("澄清或辟谣，不采纳转述内容");
        if (corrected && action) reasons.add("截止时间有变更");
        if (priorityWord) reasons.add("命中紧急词");
        if (notice) reasons.add("来源通知或教学安排");
        if (action) reasons.add(structured ? "结构化任务" : "命中行动要求");
        if (deadline.candidates().size() > 1) reasons.add("多个截止时刻，按较早时间提醒");
        if (!deadline.issues().isEmpty()) reasons.add("截止表述需要核实");
        if (past) reasons.add("截止时间已过，不能据此推断完成");

        boolean imminent = deadline.dueAt().filter(due -> due.isAfter(now)
                && Duration.between(now, due).compareTo(settings.urgentWindow()) <= 0).isPresent();
        if (imminent) reasons.add("已进入临期提醒窗口");
        boolean urgent = !past && (imminent && action || !oldMessage && (priorityWord
                || context.privateChat() && settings.urgentPrivate()
                || context.mentioned() && settings.urgentMention()
                || context.importantContact() && settings.urgentImportant())
                || checkIn && action && (deadline.dueAt().isPresent() || context.sentAt().isPresent()));
        if (checkIn && deadline.dueAt().isEmpty() && context.sentAt().isEmpty()) {
            urgent = false;
            reasons.add("签到时效无法核实，放入简报");
        }
        if (oldMessage && !imminent) reasons.add("历史消息降低打扰频率");
        var category = category(item.kind(), text, checkIn, action, notice);
        boolean candidate = category == Category.ACTION && !HUMAN.matcher(text).find()
                && !deadline.requiresConfirmation() && matches(text, settings.delegateKeywords());
        if (candidate) reasons.add("可委托候选，仍需另行授权");
        return new MessageDecision(category, urgent ? Delivery.URGENT : Delivery.BRIEFING,
                candidate ? Task.Handler.AGENT_CANDIDATE : Task.Handler.HUMAN, action, deadline, reasons);
    }

    private static Category category(Kind kind, String text, boolean checkIn, boolean action, boolean notice) {
        if (!action) return notice ? Category.NOTICE : Category.MESSAGE;
        if (checkIn) return Category.CHECK_IN;
        if (kind == Kind.QUIZ || QUIZ.matcher(text).find()) return Category.QUIZ;
        if (kind == Kind.ASSIGNMENT || ASSIGNMENT.matcher(text).find()) return Category.ASSIGNMENT;
        return Category.ACTION;
    }

    private static MessageDecision inactive(Category category, Deadline deadline, String reason) {
        return new MessageDecision(category, Delivery.SILENT, Task.Handler.HUMAN, false, deadline, List.of(reason));
    }

    private static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
    }

    private static boolean matches(String text, Set<String> terms) {
        return terms.stream().anyMatch(text::contains);
    }

    /** 只排除被就近否定的命中，同一句后面的肯定要求仍可独立命中。 */
    private static boolean positiveMatch(String text, Set<String> terms) {
        for (String word : terms) {
            int start = 0;
            while ((start = text.indexOf(word, start)) >= 0) {
                String prefix = text.substring(Math.max(0, start - 10), start);
                if (!NEGATED.matcher(prefix).find()) return true;
                start += word.length();
            }
        }
        return false;
    }
}
