package org.quietcampus.teaching;

import org.quietcampus.api.InputFailure;

import java.util.List;

/** 读取唯一匹配的一门课。每条记录限当前列表，不读取题目或详情。 */
@FunctionalInterface
public interface TeachingReader {
    View read(CourseBinding binding) throws InputFailure, InterruptedException;

    record View(CourseBinding observed, List<Row> rows) {
        public View {
            rows = List.copyOf(rows);
        }

        @Override
        public String toString() {
            return "View[size=" + rows.size() + "]";
        }
    }

    /** time 为提交截止时间或日志的月日、星期和开始时刻，status 仅包含独立、明确的状态标签。 */
    record Row(String title, String time, String status) {
        @Override
        public String toString() {
            return "Row[redacted]";
        }
    }
}
