package org.quietcampus.yuketang;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.api.QuizDraft;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A finite offline replay. The real parser, event tracker and quiz reader own all decisions.
 * Replaying the same frames rebuilds the volatile tracker after restart. The host persists
 * observations and acknowledgements under stable keys, independent of delivery attempts.
 */
public final class YuketangPractice implements PullInput, QuizDiscovery, AutoCloseable {
    public static final SourceKey SOURCE = new SourceKey(YuketangPlugin.ID, "sample", "class-a");
    private static final SourceBinding CLASS = new SourceBinding(SOURCE, "campus", "sample", "class-a");
    private static final LessonIdentity ACTIVE = CLASS.lesson("optics");
    private final YuketangPlugin plugin;

    public YuketangPractice(Clock clock) {
        plugin = new YuketangPlugin(new Replay(), List.of(CLASS), clock, clock.getZone());
    }

    @Override public String id() { return plugin.id(); }
    @Override public int apiMajor() { return plugin.apiMajor(); }
    @Override public Origin origin() { return plugin.origin(); }
    @Override public void close() { plugin.close(); }

    @Override public Page pull(SourceKey source, Optional<String> cursor) throws InputFailure, InterruptedException {
        var page = plugin.pull(source, cursor);
        plugin.acceptEvent(Replay.OPEN);
        plugin.acceptEvent(Replay.QUESTION);
        plugin.acceptEvent(Replay.QUESTION);
        var state = plugin.lessonState(ACTIVE).orElseThrow(YuketangPractice::invalid);
        if (!state.current() || !state.started() || state.ended() || state.selfJoined()
                || state.attendance() != LessonStateSnapshot.AttendanceStatus.NONE) throw invalid();

        // Return the same observations on retries, even after a failed host commit.
        var rows = new ArrayList<>(page.items());
        for (var reminder : plugin.reminders()) {
            if (!reminder.lesson().equals(ACTIVE)) throw invalid();
            boolean quiz = reminder.kind() == Reminder.Kind.QUIZ_AVAILABLE;
            String key = "events/" + CLASS.deployment() + "/" + CLASS.classId() + "/" + ACTIVE.lessonId()
                    + "/" + reminder.kind() + "/" + reminder.reference();
            rows.add(new RawItem(new ItemKey(source, key), 1, RawItem.Kind.ANNOUNCEMENT,
                    quiz ? "光学讨论 · 随堂题提醒（模拟）" : "光学讨论 · 开课提醒（模拟）",
                    quiz ? "教师已发布一道随堂题，请立即查看。仅回放事件，未读取答卷。"
                            : "已收到开课事件。没有本人入课或出勤凭证。",
                    reminder.at(), Optional.empty(), RawItem.Progress.UNKNOWN));
        }
        return new Page(rows, page.nextCursor(), page.hasMore());
    }

    @Override public Optional<Target> locate(RawItem item) throws InputFailure, InterruptedException {
        return plugin.locate(item);
    }

    @Override public Sheet read(Target target) throws InputFailure, InterruptedException {
        return plugin.read(target);
    }

    public QuizDraft replay(QuizDraft proposed) throws InputFailure, InterruptedException {
        return new InMemoryQuizRehearsal(read(proposed.source().target())).replay(proposed);
    }

    private static InputFailure invalid() { return new InputFailure(InputFailure.Reason.INVALID_DATA); }

    /** No account, URL, network client or file system is involved. These are synthetic frames. */
    private static final class Replay implements YuketangTransport {
        static final String OPEN = """
                {"deployment":"campus","account":"sample","classId":"class-a","lessonId":"optics",
                 "lessonOrdinal":2,"frameId":"open-2","sequence":1,"kind":"LESSON_OPENED"}
                """;
        static final String QUESTION = """
                {"deployment":"campus","account":"sample","classId":"class-a","lessonId":"optics",
                 "lessonOrdinal":2,"frameId":"prompt-2","sequence":2,"kind":"QUIZ","questionId":"p1"}
                """;

        @Override public HistoryPage fetchHistory(HistoryRequest request) throws InputFailure {
            if (!CLASS.equals(request.binding()) || request.pageToken().isPresent()) throw invalid();
            return new HistoryPage(List.of("""
                    {"deployment":"campus","account":"sample","classId":"class-a","lessonId":"review",
                     "recordId":"log-1","revision":1,"title":"量子力学 · 课堂回顾",
                     "body":"回顾光电效应与光子能量的关系。","progress":"UNKNOWN"}
                    """), Optional.empty(), false, true, false);
        }

        @Override public String fetchDiscovery(DiscoveryRequest request) throws InputFailure {
            if (!CLASS.equals(request.binding())) throw invalid();
            return "{\"lessons\":[]}";
        }

        @Override public String fetchQuizCatalog(QuizCatalogRequest request) throws InputFailure {
            if (!CLASS.equals(request.binding())) throw invalid();
            return """
                    {"unpublished":false,"binding":{"deployment":"campus","account":"sample","classId":"class-a"},
                     "quizzes":[{"quizId":"quiz-7","lessonId":"review","revision":2,"kind":"INDEPENDENT_QUIZ",
                     "title":"物理课前测验 · 数学基础","progress":"UNKNOWN","reviewState":"ENDED_READONLY",
                     "answered":false,"selectSubmits":false,"missingImages":false,"previewBatchId":"preview-a"}]}
                    """;
        }

        @Override public QuizPreviewPage fetchQuizPreview(QuizPreviewRequest request) throws InputFailure {
            if (!CLASS.equals(request.binding()) || !request.quizId().equals("quiz-7")
                    || !request.previewId().equals("preview-a") || request.revision() != 2) throw invalid();
            return new QuizPreviewPage("""
                    {"deployment":"campus","account":"sample","classId":"class-a","lessonId":"review",
                     "quizId":"quiz-7","previewId":"preview-a","revision":2,"reviewState":"ENDED_READONLY",
                     "answered":false,"selectSubmits":false,"missingImages":false,"pageCount":2}
                    """, List.of("""
                    {"frameId":"page2","pageIndex":1,"pageId":"p2","questions":[
                     {"questionId":"q6","kind":"SINGLE","prompt":"需要核实吗？","pageId":"p2",
                      "choices":[{"choiceId":"yes","text":"是"},{"choiceId":"no","text":"否"}]}]}
                    """, """
                    {"frameId":"page1","pageIndex":0,"pageId":"p1","questions":[
                     {"questionId":"q9","kind":"SINGLE","prompt":"二加三等于多少？","pageId":"p1",
                      "choices":[{"choiceId":"c8","text":"四"},{"choiceId":"c1","text":"五"}]},
                     {"questionId":"q2","kind":"MULTIPLE","prompt":"选出偶数。","pageId":"p1",
                      "choices":[{"choiceId":"n5","text":"二"},{"choiceId":"n7","text":"三"},{"choiceId":"n3","text":"四"}]}]}
                    """));
        }
    }
}
