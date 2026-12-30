package org.quietcampus.demo;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;

import java.util.List;

/** A fixed, read-only practice sheet. The offline host must instantiate this plugin explicitly. */
public final class PracticeQuizPlugin implements QuizInput {
    private static final String ID = "practice.quiz";
    private static final Target TARGET = new Target(
            new ItemKey(new SourceKey(ID, "offline", "arithmetic"), "practice-sheet"), 1, "preview-001");

    // IDs belong to the material, not the order or the letters displayed by a client.
    private static final Sheet SHEET = new Sheet(TARGET, List.of(
            new Question("q-71", Kind.SINGLE, "18 ÷ 3 × 2 = ?", List.of(
                    new Choice("c-308", "3"),
                    new Choice("c-127", "6"),
                    new Choice("c-456", "12"),
                    new Choice("c-209", "18"))),
            new Question("q-28", Kind.MULTIPLE, "以下哪些式子的值是 0.75？", List.of(
                    new Choice("c-513", "1/4"),
                    new Choice("c-480", "3 ÷ 4"),
                    new Choice("c-827", "0.7"),
                    new Choice("c-314", "1 − 1/4"))),
            new Question("q-62", Kind.TRUE_FALSE, "−3^2 = 9", List.of(
                    new Choice("c-745", "正确"),
                    new Choice("c-601", "错误"))),
            new Question("q-93", Kind.FILL, "√(49 + 32) − 5 ÷ 4 = ____", List.of()),
            new Question("q-45", Kind.OPEN, "请举例说明怎样检查一个分数和一个小数是否相等。", List.of())));

    public static Target target() { return TARGET; }

    @Override
    public String id() { return ID; }

    @Override
    public int apiMajor() { return 1; }

    @Override
    public Origin origin() { return Origin.DEMO; }

    @Override
    public Sheet read(Target target) throws InputFailure, InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        if (!TARGET.equals(target)) throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        return SHEET;
    }
}
