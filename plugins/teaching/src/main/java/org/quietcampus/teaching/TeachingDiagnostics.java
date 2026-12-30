package org.quietcampus.teaching;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/** 仅报告最近一次读取的阶段、结论和匿名计数。禁止放入页面、网址、绑定、时间戳和异常原文。 */
public record TeachingDiagnostics(Stage stage, Outcome outcome, Map<Counter, Integer> counts) {
    public enum Stage {
        IDLE, PROFILE, LAUNCH, LANDING, ACCOUNT, COURSE_CENTER, COURSE_SECTION, COURSE_CARD,
        COURSE_HEADING, TASK_MENU, TASK_LIST, STUDENT_TAB, LOG_FILTER, LOG_LIST, SCROLL, COMPLETE
    }

    public enum Outcome { NOT_RUN, SUCCESS, LOGIN_REQUIRED, INVALID_DATA, UNAVAILABLE, INTERRUPTED }

    public enum Counter {
        DOCUMENTS, STATIC_RESOURCES, BLOCKED_METHOD, BLOCKED_DOCUMENT, BLOCKED_RESOURCE, BLOCKED_SOCKET,
        POPUPS, DIALOGS, ACCOUNT_MATCHES, SECTION_MATCHES, COURSE_TITLES, GROUP_MATCHES, INACTIVE_CARDS,
        TARGET_CARDS, COURSE_HEADINGS, ACTION_BLOCKS, MENU_MATCHES, ARTICLES, TASK_HEADINGS, DEADLINES,
        LOG_PANELS, LOG_HEADINGS, SCROLLS, END_MARKERS, ROWS, LOADING_WAITS
    }

    public TeachingDiagnostics {
        Objects.requireNonNull(stage);
        Objects.requireNonNull(outcome);
        counts = Map.copyOf(counts);
    }

    public int count(Counter counter) {
        return counts.getOrDefault(counter, 0);
    }

    static final class Trace {
        private final EnumMap<Counter, Integer> counts = new EnumMap<>(Counter.class);
        private Stage stage = Stage.IDLE;

        void at(Stage next) {
            stage = next;
        }

        void add(Counter counter) {
            counts.merge(counter, 1, Integer::sum);
        }

        void set(Counter counter, int value) {
            counts.put(counter, value);
        }

        int count(Counter counter) {
            return counts.getOrDefault(counter, 0);
        }

        TeachingDiagnostics result(Outcome outcome) {
            return new TeachingDiagnostics(stage, outcome, counts);
        }
    }
}
