package org.quietcampus.yuketang;

import org.quietcampus.domain.RawItem;

import java.time.Instant;
import java.util.Optional;

/** One synthetic history-log row. History rows can only become LESSON clues. */
record HistoryLog(SourceBinding binding, String lessonId, String recordId, long revision, String title,
                  String body, Optional<Instant> dueAt, RawItem.Progress progress) {
    String localId() {
        return "lesson/" + binding.deployment() + "/" + binding.classId() + "/" + lessonId + "/log/" + recordId;
    }
}
