package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.core.DuplicateReview.Reason.*;
import static org.quietcampus.core.ReviewMeasurement.*;

class DuplicateReviewTest extends RuleFixture {
    final ReviewMeasurement data = new ReviewMeasurement();

    @Test
    void exactAndSimilarTitlesAreRankedAndConflictExplainedWithoutMerging() {
        var similar = data.add(SECOND, "数据结构实验报告第一章（修订）", NOW, COURSE);
        var exact = data.add(SECOND, "数据结构 实验报告 · 第一章", NOW.plusSeconds(600), COURSE);
        var before = List.copyOf(data.rows);
        var result = data.suggestions();
        assertEquals(2, result.size());
        assertEquals(exact, result.getFirst().candidate());
        assertEquals(100, result.getFirst().similarityPercent());
        assertEquals(Set.of(SAME_TITLE, SAME_TRUSTED_COURSE, DIFFERENT_SOURCES, DEADLINE_CONFLICT),
                result.getFirst().reasons());
        assertEquals(similar, result.getLast().candidate());
        assertEquals(Set.of(SIMILAR_TITLE, SAME_TRUSTED_COURSE, DIFFERENT_SOURCES, SAME_DEADLINE),
                result.getLast().reasons());
        assertEquals(before, data.rows);
        assertFalse(result.toString().contains(TITLE));
        assertThrows(UnsupportedOperationException.class, () -> result.getFirst().reasons().clear());
    }

    @Test
    void unverifiedCourseAccountDifferentChapterAndDifferentTrustedTaskAreExcluded() {
        data.add(SECOND, TITLE, NOW, EMPTY);
        data.add(SECOND, TITLE, NOW, TEACHER);
        data.add(new SourceKey(FIRST.pluginId(), "other", FIRST.scope()), TITLE, NOW, COURSE);
        data.add(SECOND, "数据结构实验报告第二章", NOW, COURSE);
        data.add(SECOND, "数据结构实验报告第一章第2题", NOW, COURSE);
        assertTrue(data.suggestions().isEmpty());
        var withId = data.add(FIRST, TITLE, NOW, mapped("one"));
        var different = data.add(SECOND, TITLE, NOW, mapped("two"));
        assertTrue(data.review.suggest(withId, List.of(different), data.evidence, 5).isEmpty());
    }

    @Test
    void peersReceiptsAndWithdrawnWorkAreNeverActionableSuggestions() {
        messageEvidence(2, "请提交作业", COURSE, Task.Status.OPEN);
        messageEvidence(3, "作业我已提交", mapped("one"), Task.Status.OPEN);
        messageEvidence(4, "老师发起签到，请立即签到", mapped("one"), Task.Status.OPEN);
        messageEvidence(5, "作业已取消", mapped("one"), Task.Status.OPEN);
        messageEvidence(6, "请提交作业", mapped("one"), Task.Status.COMPLETED);
        messageEvidence(7, "请提交作业", mapped("one"), Task.Status.CANCELLED);
        assertTrue(data.suggestions().isEmpty());
        var pending = messageEvidence(8, "请提交作业", mapped("one"), Task.Status.NEEDS_CONFIRMATION);
        var result = data.suggestions();
        assertEquals(1, result.size());
        assertEquals(pending, result.getFirst().candidate());
        assertTrue(result.getFirst().reasons().containsAll(Set.of(NEEDS_CONFIRMATION, MISSING_DEADLINE)));
    }

    @Test
    void missingEvidenceForgedTitleAndGenericTaskNamesAreNotTrusted() {
        var match = data.add(SECOND, TITLE, NOW, COURSE);
        var key = match.task().evidence().getFirst();
        data.evidence.remove(key);
        assertTrue(data.suggestions().isEmpty());
        data.evidence.put(key, new DuplicateReview.Evidence(work(key, 1, "无关任务", NOW), COURSE));
        assertTrue(data.suggestions().isEmpty());
        data.evidence.put(key, new DuplicateReview.Evidence(work(A, 1, TITLE, NOW), COURSE));
        assertTrue(data.suggestions().isEmpty());
        var manual = new TaskStore.Snapshot(new Task(UUID.randomUUID(), TITLE, Optional.of(NOW), Task.Status.OPEN,
                Task.Urgency.BRIEFING, Task.Handler.HUMAN, List.of()), 1);
        assertTrue(data.review.suggest(manual, data.rows, data.evidence, 5).isEmpty());
        var generic = data.add(FIRST, "作业通知", NOW, COURSE);
        var another = data.add(SECOND, "作业通知", NOW, COURSE);
        assertTrue(data.review.suggest(generic, List.of(another), data.evidence, 5).isEmpty());
    }

    @Test
    void staleSelectionOrContradictoryVersionsRequireRefresh() {
        var newer = new TaskStore.Snapshot(data.selected.task(), 2);
        assertThrows(ConcurrentModificationException.class, () ->
                data.review.suggest(data.selected, List.of(newer), data.evidence, 2));
        assertThrows(IllegalArgumentException.class, () ->
                data.review.suggest(data.selected, data.rows, data.evidence, 0));
        assertThrows(IllegalArgumentException.class, () ->
                data.review.suggest(data.selected, data.rows, data.evidence, 201));
    }

    @Test
    void thousandsOfIdenticalTitlesHaveStableBoundedResultsWithNoCrossAccountSuggestions() {
        data.populate();
        var result = data.suggestions();
        assertEquals(20, result.size());
        assertTrue(result.stream().allMatch(s -> s.candidate().task().evidence().getFirst().source().equals(SECOND)));
        Collections.reverse(data.rows);
        assertEquals(result, data.suggestions());
        assertEquals(2000, data.rows.size());
    }

    private MessageContext mapped(String task) {
        return new MessageContext(false, false, true, false, COURSE.courseId(), COURSE.sentAt(), Optional.of(task));
    }

    private TaskStore.Snapshot messageEvidence(int id, String body, MessageContext context, Task.Status status) {
        var item = new RawItem(new ItemKey(SECOND, "peer-" + id), 1, RawItem.Kind.MESSAGE, TITLE, body, NOW,
                Optional.empty(), RawItem.Progress.UNKNOWN);
        return data.addItem(id, item, context, status);
    }
}
