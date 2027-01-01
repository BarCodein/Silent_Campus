package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.Task;

import java.time.Duration;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.core.MessageDecision.Category.*;
import static org.quietcampus.core.MessageDecision.Delivery.*;

class CampusRulesTest extends RuleFixture {
    @ParameterizedTest
    @ValueSource(strings = {"我已签到", "签到成功", "签到+1", "签到码是多少？", "有人知道怎么签到吗？",
            "昨天的签到发起了吗", "请问作业怎么提交？", "收到！", "周末一起吃饭", "作业提交教程，仅供参考"})
    void studentChatterDoesNotBecomeTasks(String text) {
        var result = RULES.evaluate(message(text), EMPTY);
        assertEquals(FILTERED, result.category());
        assertEquals(SILENT, result.delivery());
        assertFalse(result.createTask());
    }

    @Test
    void requestForConfirmationIsAnActionInAnOrdinaryGroup() {
        var result = RULES.evaluate(message("请确认是否参加，今晚八点前填写报名表"), EMPTY);
        assertTrue(result.createTask());
        assertNotEquals(SILENT, result.delivery());
        assertEquals(Task.Handler.HUMAN, result.handler());
    }

    @Test
    void checkInCardAndItsReceiptsAreDifferentAndOldCardDoesNotInterrupt() {
        var card = new RawItem(A, 1, RawItem.Kind.CHECK_IN, "本节课签到", "请立即签到", NOW,
                Optional.empty(), RawItem.Progress.UNKNOWN);
        var result = RULES.evaluate(card, TEACHER);
        assertEquals(CHECK_IN, result.category());
        assertEquals(URGENT, result.delivery());
        assertTrue(result.createTask());
        assertEquals(Task.Handler.HUMAN, result.handler());
        var old = new MessageContext(false, false, false, false, Optional.empty(),
                Optional.of(NOW.minusSeconds(1800)), Optional.empty());
        assertEquals(EXPIRED, RULES.evaluate(card, old).category());
        assertEquals(BRIEFING, RULES.evaluate(card, EMPTY).delivery());
        assertEquals(CHECK_IN, RULES.evaluate(message("老师发起了签到，十分钟内签到"), TEACHER).category());
        assertEquals(CANCELLED, RULES.evaluate(message("本次签到已取消"), TEACHER).category());
    }

    @Test
    void privateMentionTeacherImportantAndNoticesAreExplainableWithoutLeakingBody() {
        for (var ctx : new MessageContext[]{
                new MessageContext(true, false, false, false, Optional.empty(), Optional.empty(), Optional.empty()),
                new MessageContext(false, true, false, false, Optional.empty(), Optional.empty(), Optional.empty()),
                new MessageContext(false, false, false, true, Optional.empty(), Optional.empty(), Optional.empty())}) {
            var result = RULES.evaluate(message("合成私密样本"), ctx);
            assertEquals(MESSAGE, result.category());
            assertEquals(URGENT, result.delivery());
            assertFalse(result.createTask());
            assertFalse(result.reasons().isEmpty());
            assertFalse(result.toString().contains("合成私密样本"));
        }
        assertEquals(BRIEFING, RULES.evaluate(message("下次课带教材"), TEACHER).delivery());
        assertEquals(NOTICE, RULES.evaluate(message("通知：明日教室调整"), EMPTY).category());
        assertFalse(RULES.evaluate(message("通知：明日教室调整"), EMPTY).createTask());
    }

    @Test
    void actionsCanBeCandidatesButHumanDecisionsAreNeverDelegated() {
        var candidate = RULES.evaluate(message("请整理资料"), EMPTY);
        assertEquals(Task.Handler.AGENT_CANDIDATE, candidate.handler());
        assertTrue(candidate.createTask());
        assertEquals(Task.Handler.HUMAN, RULES.evaluate(message("请本人整理资料后提交"), EMPTY).handler());
        assertEquals(ASSIGNMENT, RULES.evaluate(message("请在今天11:00前提交实验报告"), EMPTY).category());
        assertEquals(QUIZ, RULES.evaluate(message("随堂测验已发布，请及时完成"), EMPTY).category());
        assertFalse(RULES.evaluate(message("本周作业无需提交"), TEACHER).createTask());
        assertFalse(RULES.evaluate(message("本次签到已结束"), TEACHER).createTask());
    }

    @Test
    void negativesDoNotInventUrgencyOrTasksButPersonalSignalsKeepTheirPriority() {
        var direct = new MessageContext(true, false, false, false, Optional.empty(), Optional.of(NOW), Optional.empty());
        var mentioned = new MessageContext(false, true, false, false, Optional.empty(), Optional.of(NOW), Optional.empty());
        for (String text : new String[]{"不是紧急，只是提前说一声", "转发院办：非紧急，仅备案",
                "老师说‘明天停课’是谣言", "签到回执：已到，非通知", "紧急停课是谣言", "不用立即回复"}) {
            var result = RULES.evaluate(message(text), EMPTY);
            assertFalse(result.createTask(), text);
            assertEquals(SILENT, result.delivery(), text);
            for (var context : new MessageContext[]{direct, mentioned}) {
                var personal = RULES.evaluate(message(text), context);
                assertEquals(URGENT, personal.delivery(), text);
                assertFalse(personal.createTask(), text);
                assertEquals(MESSAGE, personal.category(), text);
            }
        }
        assertEquals(BRIEFING, RULES.evaluate(message("转发院办通知：非紧急，仅备案"), EMPTY).delivery());
        assertEquals(URGENT, RULES.evaluate(message("不是紧急，但刚收到紧急通知"), EMPTY).delivery());
        assertEquals(URGENT, RULES.evaluate(message("非常紧急，请立即反馈"), EMPTY).delivery());
        assertEquals(NOTICE, RULES.evaluate(message("老师说‘明天停课’不是谣言"), EMPTY).category());
        assertEquals(CHECK_IN, RULES.evaluate(message("老师发起签到，请立即签到"), TEACHER).category());
    }

    @Test
    void correctingDeadlineDoesNotCancelWorkOrInventTimeOfDay() {
        var item = message("截止改到周五，此前周三作废");
        var notice = RULES.evaluate(item, EMPTY);
        assertEquals(NOTICE, notice.category());
        assertFalse(notice.createTask());
        var updated = RULES.evaluate(item, TEACHER);
        assertTrue(updated.createTask());
        assertTrue(updated.deadline().requiresConfirmation());
        assertTrue(updated.dueAt().isEmpty());
        assertEquals(java.util.Set.of(Deadline.Issue.MISSING_TIME), updated.deadline().issues());
        assertEquals(CANCELLED, RULES.evaluate(message("这次作业已作废"), TEACHER).category());
    }

    @Test
    void questionsAndNegatedCancellationAreNotWithdrawalInstructions() {
        for (String text : new String[]{"作业是否需要提交", "作业已取消了吗？", "作业没有取消", "作业不用交吗？", "签到是否已结束"}) {
            var result = RULES.evaluate(message(text), TEACHER);
            assertNotEquals(CANCELLED, result.category());
            assertNotEquals(EXPIRED, result.category());
            assertFalse(result.createTask());
        }
    }

    @Test
    void literalPersonalRulesAreCopiedAndMuteDoesNotHideARealTask() {
        var words = new HashSet<>(Set.of("C++"));
        var custom = new RuleSettings(Duration.ofMinutes(10), Duration.ofMinutes(5),
                false, false, false, words, Set.of("领取材料"), Set.of("广告"), Set.of());
        words.clear();
        var rules = new CampusRules(CLOCK, custom);
        assertEquals(URGENT, rules.evaluate(message("c++"), EMPTY).delivery());
        assertEquals(FILTERED, rules.evaluate(message("广告通知"), EMPTY).category());
        assertEquals(ACTION, rules.evaluate(message("领取材料"), EMPTY).category());
        assertTrue(rules.evaluate(work(A, 1, "广告设计作业", NOW.plusSeconds(1800)), EMPTY).createTask());
        assertEquals(BRIEFING, rules.evaluate(work(A, 1, "作业", NOW.plusSeconds(1800)), EMPTY).delivery());
        assertEquals(URGENT, rules.evaluate(work(A, 1, "作业", NOW.plusSeconds(600)), EMPTY).delivery());
    }
}
