package org.quietcampus.desktop;

import org.quietcampus.core.AssignmentExchange;
import org.quietcampus.core.QuizReview;
import org.quietcampus.core.StudyQuiz;

import java.util.List;
import java.util.Objects;

/** Explicit one-use local proposals. Preparing a request never sends or bills anything. */
public interface StudyAssistant {
    record Preview(String markdown, long maximumMicroYuan, long usedMicroYuan) {
        public Preview {
            if (markdown == null || markdown.isBlank() || maximumMicroYuan <= 0 || usedMicroYuan < 0) {
                throw new IllegalArgumentException("Invalid preview");
            }
        }
        @Override public String toString() { return "Preview[private]"; }
    }

    record Result<T>(T draft, long chargedMicroYuan, long usedMicroYuan) {
        public Result {
            Objects.requireNonNull(draft);
            if (chargedMicroYuan < 0 || usedMicroYuan < chargedMicroYuan) throw new IllegalArgumentException("Invalid usage");
        }
        @Override public String toString() { return "Result[private]"; }
    }

    interface Request<T> {
        Preview preview();
        Result<T> run() throws Exception;
    }

    enum Reason {
        UNAVAILABLE("请检查本机模型配置和预算账本。原草稿已保留。"),
        LIMIT("本次预留可能超过 10 元累计预算，已停止请求。"),
        SENSITIVE("检测到联系方式、链接或疑似敏感信息。请移除这些内容后再试。"),
        LARGE("本次题量过大。请拆分成较短的练习。"),
        BUSY("另一个请求正在使用预算账本，请稍后再试。"),
        CONNECTION("模型请求未确认。可能已经计费，本次预留额度已保留。"),
        REJECTED("服务未接受请求。请检查密钥和余额，当前草稿未改动。"),
        INVALID("模型回复不符合当前题面或格式。原草稿已保留，本次调用可能已计费。"),
        INCOMPLETE("回复未标全缺少的材料，请补充要求后再试。原稿保留，本次调用可能已计费。"),
        DOCUMENT("回复含不支持的格式、链接或操作说明。原稿保留，本次调用可能已计费。"),
        CLAIM("回复含未经确认的实测记录或引用。原稿保留，本次调用可能已计费。"),
        STALE("无法复核原题或选项，原答案保留。若已发送，请核对用量。"),
        REUSED("该请求已使用，请重新预览。");

        private final String message;

        Reason(String message) { this.message = message; }
    }

    final class Failure extends Exception {
        private final Reason reason;
        public Failure(Reason reason) { super(reason.message); this.reason = reason; }
        public Reason reason() { return reason; }
    }

    /** Prepare on the workbench worker. No raw platform identities or existing answers are accepted. */
    Request<List<String>> quiz(List<StudyQuiz.Question> questions) throws Failure;

    /** Only the explicit practice plugin may supply a bound sheet. A stale sheet must never fall back to paste. */
    default Request<List<String>> quiz(QuizReview reviewed, WorkspaceStudy.PracticeQuiz source) throws Failure {
        throw new Failure(Reason.UNAVAILABLE);
    }

    Request<AssignmentExchange.Result> assignment(String requirements) throws Failure;
}
