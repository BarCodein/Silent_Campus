package org.quietcampus.yuketang;

import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Pure validation/mapping shared by the live connector and offline page tests. */
final class YuketangLiveParser {
    private YuketangLiveParser() {
    }

    record DirectoryText(String accountLabel, String deployment) {
    }

    record NormalizedCard(String title, String classLabel, String noticeKey, long noticeRevision,
                          String openNotice) {
    }

    record HeaderText(String accountLabel, String deployment, String courseTitle, String classLabel) {
    }

    static CourseConnector.Match match(YuketangDirectoryView view, CourseConnector.Selection selection)
            throws InputFailure {
        if (view.state() != YuketangPageState.READY) {
            throw stateFailureForDirectory(view.state());
        }
        String account = visibleText(view.accountLabel(), 256);
        String deployment = visibleText(view.deployment(), 256);
        if (selection.expectedAccount().isPresent()
                && !selection.expectedAccount().get().equals(account)) {
            throw invalid();
        }
        List<NormalizedCard> candidates = new ArrayList<>();
        for (NormalizedCard card : normalizedCards(view)) {
            if (card.title().contains(selection.courseHint())
                    && selection.groupHint().map(card.classLabel()::equals).orElse(true)) {
                candidates.add(card);
            }
        }
        if (candidates.size() != 1) {
            throw invalid();
        }
        NormalizedCard only = candidates.getFirst();
        CourseConnector.Match match;
        try {
            match = new CourseConnector.Match(account, only.title(), only.classLabel());
        } catch (IllegalArgumentException failure) {
            throw invalid();
        }
        return selection.checked(match);
    }

    static List<NormalizedCard> normalizedCards(YuketangDirectoryView view) throws InputFailure {
        List<NormalizedCard> cards = new ArrayList<>();
        for (YuketangCourseCardView card : view.cards()) {
            if (card == null) {
                throw invalid();
            }
            String title = visibleText(card.title(), 256);
            String classLabel = visibleText(card.classLabel(), 256);
            String openNotice = visibleAllowEmpty(card.openNotice(), 512);
            String noticeKey;
            long noticeRevision;
            if (openNotice.isEmpty()) {
                noticeKey = "";
                noticeRevision = card.noticeRevision();
            } else if (card.noticeKey() == null || card.noticeKey().isBlank()) {
                noticeKey = "content-" + YuketangLiveKeys.sha256(openNotice).substring(0, 32);
                noticeRevision = 1L;
            } else {
                noticeKey = opaqueKey(card.noticeKey());
                noticeRevision = card.noticeRevision();
            }
            cards.add(new NormalizedCard(title, classLabel, noticeKey, noticeRevision, openNotice));
        }
        return List.copyOf(cards);
    }

    static DirectoryText directoryText(YuketangDirectoryView view, String expectedAccount)
            throws InputFailure {
        if (view.state() != YuketangPageState.READY) {
            throw stateFailureForDirectory(view.state());
        }
        String account = visibleText(view.accountLabel(), 256);
        if (!account.equals(expectedAccount)) {
            throw invalid();
        }
        return new DirectoryText(account, visibleText(view.deployment(), 256));
    }

    static HeaderText logHeader(YuketangLogHeaderView header, String expectedAccount,
                                CourseConnector.Binding binding) throws InputFailure {
        if (header.state() != YuketangPageState.READY
                && header.state() != YuketangPageState.UNPUBLISHED) {
            throw stateFailureForLog(header.state());
        }
        String account = visibleText(header.accountLabel(), 256);
        if (!account.equals(expectedAccount)) {
            throw invalid();
        }
        String deployment = visibleText(header.deployment(), 256);
        String course = visibleText(header.courseTitle(), 256);
        String group = visibleText(header.classLabel(), 256);
        if (!course.equals(binding.course()) || !group.equals(binding.group())) {
            throw invalid();
        }
        if (header.state() == YuketangPageState.READY && !header.classroomEntryPresent()) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
        return new HeaderText(account, deployment, course, group);
    }

    static RawItem logItem(SourceKey source, HeaderText text, YuketangLogRowView row,
                           Instant observedAt) throws InputFailure {
        if (row == null) {
            throw invalid();
        }
        String lessonKey = opaqueKey(row.lessonKey());
        long revision = row.revision();
        if (revision < 0) {
            throw invalid();
        }
        String title = visibleText(row.title(), 512);
        String body = bodyText(row.body(), 20_000);
        String localId = YuketangLiveKeys.lessonLocalId(text.deployment(), text.accountLabel(),
                text.courseTitle(), text.classLabel(), lessonKey);
        return new RawItem(new ItemKey(source, localId), revision, RawItem.Kind.LESSON, title, body,
                observedAt, Optional.empty(), RawItem.Progress.UNKNOWN);
    }

    static RawItem announcementItem(SourceKey source, DirectoryText text,
                                    CourseConnector.Binding binding, NormalizedCard card,
                                    Instant observedAt) throws InputFailure {
        if (card.openNotice().isEmpty()) {
            throw invalid();
        }
        String localId = YuketangLiveKeys.announcementLocalId(text.deployment(), text.accountLabel(),
                binding.course(), binding.group(), card.noticeKey());
        String title = visibleText(binding.course() + " · 开课提示", 512);
        String body = "课程列表显示开课提示；未进入课堂，未验证本人入课、出勤或随堂题内容。";
        return new RawItem(new ItemKey(source, localId), card.noticeRevision(), RawItem.Kind.ANNOUNCEMENT,
                title, body, observedAt, Optional.empty(), RawItem.Progress.UNKNOWN);
    }

    static InputFailure stateFailureForDirectory(YuketangPageState state) {
        return switch (state) {
            case LOGIN_REQUIRED -> new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            case UNAVAILABLE, PENDING -> new InputFailure(InputFailure.Reason.UNAVAILABLE);
            case INVALID, UNPUBLISHED, READY -> invalid();
        };
    }

    static InputFailure stateFailureForLog(YuketangPageState state) {
        return switch (state) {
            case LOGIN_REQUIRED -> new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            case UNAVAILABLE, PENDING -> new InputFailure(InputFailure.Reason.UNAVAILABLE);
            case INVALID, UNPUBLISHED, READY -> invalid();
        };
    }

    static String visibleText(String value, int maxLength) throws InputFailure {
        String normalized = normalizeVisible(value);
        if (normalized == null || normalized.isBlank() || normalized.length() > maxLength) {
            throw invalid();
        }
        validateCharacters(normalized, false);
        return normalized;
    }

    static String visibleAllowEmpty(String value, int maxLength) throws InputFailure {
        String normalized = normalizeVisible(value);
        if (normalized == null || normalized.length() > maxLength) {
            throw invalid();
        }
        validateCharacters(normalized, false);
        return normalized;
    }

    static String bodyText(String value, int maxLength) throws InputFailure {
        if (value == null) {
            throw invalid();
        }
        String normalized = value.replace("\r\n", "\n").replace('\r', '\n').strip();
        if (normalized.length() > maxLength) {
            throw invalid();
        }
        validateCharacters(normalized, true);
        return normalized;
    }

    static String opaqueKey(String value) throws InputFailure {
        if (value == null || value.isBlank() || value.length() > 256
                || !value.equals(value.strip())
                || !StandardCharsets.UTF_8.newEncoder().canEncode(value)) {
            throw invalid();
        }
        for (int index = 0; index < value.length(); ) {
            int codePoint = value.codePointAt(index);
            if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)
                    || Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT
                    || Character.getType(codePoint) == Character.SURROGATE
                    || Character.getType(codePoint) == Character.LINE_SEPARATOR
                    || Character.getType(codePoint) == Character.PARAGRAPH_SEPARATOR) {
                throw invalid();
            }
            index += Character.charCount(codePoint);
        }
        return value;
    }

    private static String normalizeVisible(String value) {
        if (value == null) {
            return null;
        }
        StringBuilder result = new StringBuilder(value.length());
        boolean pendingSpace = false;
        for (int index = 0; index < value.length(); ) {
            int codePoint = value.codePointAt(index);
            if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
                if (result.length() > 0) {
                    pendingSpace = true;
                }
            } else {
                if (pendingSpace) {
                    result.append(' ');
                    pendingSpace = false;
                }
                result.appendCodePoint(codePoint);
            }
            index += Character.charCount(codePoint);
        }
        return result.toString();
    }

    private static void validateCharacters(String value, boolean allowNewlines) throws InputFailure {
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(value)) {
            throw invalid();
        }
        for (int index = 0; index < value.length(); ) {
            int codePoint = value.codePointAt(index);
            int type = Character.getType(codePoint);
            if (type == Character.FORMAT || type == Character.SURROGATE
                    || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR) {
                throw invalid();
            }
            if (Character.isISOControl(codePoint)
                    && !(allowNewlines && (codePoint == '\n' || codePoint == '\t'))) {
                throw invalid();
            }
            index += Character.charCount(codePoint);
        }
    }

    private static InputFailure invalid() {
        return new InputFailure(InputFailure.Reason.INVALID_DATA);
    }
}
