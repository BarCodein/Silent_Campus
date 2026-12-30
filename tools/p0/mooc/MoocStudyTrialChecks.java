package org.quietcampus.app;

import org.quietcampus.core.AssignmentExchange;
import org.quietcampus.core.StudyQuiz;
import org.quietcampus.desktop.StudyAssistant;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Synthetic data only. No model account, network client or browser profile. */
final class MoocStudyTrialChecks {
    private static int checks;

    private static void check(boolean passed) {
        if (!passed) throw new AssertionError("Check " + checks);
        checks++;
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 0) throw new IllegalArgumentException();
        var sent = new AtomicInteger();
        var fake = new StudyAssistant() {
            private <T> Request<T> request(T draft) {
                return new Request<>() {
                    @Override public Preview preview() { return new Preview("只用于测试", 1200, 0); }
                    @Override public Result<T> run() {
                        sent.incrementAndGet();
                        return new Result<>(draft, 200, 200);
                    }
                };
            }
            @Override public Request<List<String>> quiz(List<StudyQuiz.Question> questions) {
                return request(List.of("B"));
            }
            @Override public Request<AssignmentExchange.Result> assignment(String text) {
                return request(text.contains("缺数据")
                        ? new AssignmentExchange.Result("实验", "【待补】实测数据", List.of("需要实测数据"), true)
                        : new AssignmentExchange.Result("计算", "速度为 8.00 m/s。", List.of(), false));
            }
        };
        for (String s : List.of("姓名", "正确答案", "成绩", "https://example.invalid", "班级", "见图",
                "第1题 @", "userId=abc", "解析：", "附件", "学号", "参考答案", "<div>")) {
            try {
                var q = new StudyQuiz.Question(StudyQuiz.Kind.SINGLE, "题目", List.of("甲", s));
                new MoocStudyTrial(fake).firstWeek(List.of(q));
                throw new AssertionError("Not screened");
            } catch (IllegalArgumentException blocked) {
                check(sent.get() == 0);
            }
        }
        var once = new MoocStudyTrial(fake);
        var sample = new StudyQuiz.Question(StudyQuiz.Kind.SINGLE, "1+1=?", List.of("1", "2"));
        check(once.firstWeek(List.of(sample)).equals(List.of("B")));
        try {
            once.firstWeek(List.of(sample));
            throw new AssertionError("Duplicate");
        } catch (IllegalArgumentException duplicate) { check(sent.get() == 1); }
        check(new MoocStudyTrial(fake).fifthWeek("缺数据").isEmpty());
        check(new MoocStudyTrial(fake).fifthWeek("已知条件的计算题").isPresent());
        check(sent.get() == 3);
        check(!MoocStudyTrial.problem("如图所示").isEmpty());
        check(!MoocStudyTrial.problem("还有账号").isEmpty());
        check(MoocStudyTrial.problem("求角频率").isEmpty());
        System.out.println("MOOC_MODEL_GUARD_OK checks=" + checks);
    }
}
