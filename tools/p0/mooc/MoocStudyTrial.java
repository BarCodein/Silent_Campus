package org.quietcampus.app;

import org.quietcampus.core.AssignmentExchange;
import org.quietcampus.core.StudyQuiz;
import org.quietcampus.desktop.StudyAssistant;

import java.text.Normalizer;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * P0 only. No CLI, no reading pages, no selectors, no writes. This receives just the verified
 * question nodes. Callers must establish the one course and one of the two named exercises.
 */
public final class MoocStudyTrial {
    private static final Pattern EXCLUDE = Pattern.compile(
            "(?i)https?[:：]|www[.]|mailto:|javascript:|file:|data:|@|</?[a-z]|!\\[|"
            + "(?:token|secret|password|userId|session|cookie|courseId|account|id)\\s*[:=]|"
            + "学号|学校|账号|用户名|姓名|手机号|身份证|班级|得分|满分|成绩|正确答案|我的答案|你的答案|"
            + "您的答案|参考答案|答案解析|解析[:：]|学生姓名|答题记录|已提交|教师评语|附件|见图|下图|如图|"
            + "(?:\\d[ -]?){10}\\d|[\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]");
    private final AtomicBoolean used = new AtomicBoolean();
    private final StudyAssistant service;

    public MoocStudyTrial() { this(new DeepSeekStudy()); }
    MoocStudyTrial(StudyAssistant service) { this.service = service; }

    /** Only typed questions from the confirmed week-one practice, never original selections. */
    public List<String> firstWeek(List<StudyQuiz.Question> input) throws Exception {
        var items = List.copyOf(input);
        if (items.isEmpty() || items.size() > 40) throw invalid();
        for (var question : items) {
            if (question.kind() != StudyQuiz.Kind.MULTIPLE && question.kind() != StudyQuiz.Kind.SINGLE
                    && question.kind() != StudyQuiz.Kind.TRUE_FALSE && question.kind() != StudyQuiz.Kind.FILL) {
                throw invalid();
            }
            check(question.prompt());
            question.options().forEach(MoocStudyTrial::check);
        }
        var result = once(service.quiz(items));
        if (result.size() != items.size()) throw invalid();
        return result;
    }

    /** Only the plain prompt of week five. Any gap is a stop before further platform work. */
    public Optional<AssignmentExchange.Result> fifthWeek(String prompt) throws Exception {
        if (!problem(prompt).isEmpty()) throw invalid();
        var result = once(service.assignment(prompt));
        return result.needsReview() ? Optional.empty() : Optional.of(result);
    }

    public static String problem(String prompt) {
        if (prompt == null || prompt.isBlank() || prompt.length()>4000) return "请输入 1 至 4000 字的完整题干。";
        String normalized = Normalizer.normalize(prompt, Normalizer.Form.NFKC);
        var match = EXCLUDE.matcher(normalized);
        if (!match.find()) return "";
        String cause = match.group().matches("如图|见图|下图")
                ? "文字仍依赖图形。请跳过这一题，或将图中条件完整写成文字。"
                : "请去掉个人信息、链接、标注、答案或不可见字符。";
        return "第 " + (match.start()+1) + " 个字符附近需要核对。" + cause;
    }

    private static void check(String text) {
        if (text == null || text.isBlank() || text.length() > 4000
                || EXCLUDE.matcher(Normalizer.normalize(text, Normalizer.Form.NFKC)).find()) throw invalid();
    }

    private <T> T once(StudyAssistant.Request<T> request) throws Exception {
        if (request.preview().maximumMicroYuan() > 100_000 || !used.compareAndSet(false, true)) throw invalid();
        var response = request.run();
        System.out.println("MODEL_TRIAL usageMicroYuan=" + response.chargedMicroYuan()
                + " cumulative=" + response.usedMicroYuan());
        return response.draft();
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Not a verified text exercise");
    }
}
