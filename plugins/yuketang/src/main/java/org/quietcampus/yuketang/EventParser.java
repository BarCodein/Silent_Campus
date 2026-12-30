package org.quietcampus.yuketang;

import com.google.gson.JsonObject;
import org.quietcampus.api.InputFailure;

import java.util.HashSet;
import java.util.Set;

/**
 * Strict parser for the synthetic event frame protocol. Unknown event kinds are
 * classified as unsupported and ignored; no action is ever derived from their payload.
 */
final class EventParser {
    private static final Set<String> COMMON = Set.of("frameId", "deployment", "account", "classId",
            "lessonId", "lessonOrdinal", "sequence", "kind");

    private EventParser() {
    }

    static ClassroomEvent parse(String json) throws InputFailure {
        JsonObject object = WireJson.object(json);
        String kindName = WireJson.requiredString(object, "kind");
        ClassroomEvent.Kind kind = switch (kindName) {
            case "LESSON_OPENED" -> ClassroomEvent.Kind.LESSON_OPENED;
            case "LESSON_ENDED" -> ClassroomEvent.Kind.LESSON_ENDED;
            case "SELF_JOINED" -> ClassroomEvent.Kind.SELF_JOINED;
            case "ATTENDANCE_RESULT" -> ClassroomEvent.Kind.ATTENDANCE_RESULT;
            case "ATTENDANCE_CALL" -> ClassroomEvent.Kind.ATTENDANCE_CALL;
            case "QUIZ" -> ClassroomEvent.Kind.QUIZ;
            default -> ClassroomEvent.Kind.UNSUPPORTED;
        };
        if (kind == ClassroomEvent.Kind.UNSUPPORTED) {
            return common(object, kind, false, 0, "", false, "");
        }
        Set<String> allowed = new HashSet<>(COMMON);
        switch (kind) {
            case SELF_JOINED -> allowed.add("success");
            case ATTENDANCE_RESULT -> {
                allowed.add("businessCode");
                allowed.add("receiptId");
                allowed.add("classroomToken");
            }
            case QUIZ -> allowed.add("questionId");
            case ATTENDANCE_CALL -> allowed.add("calledName");
            default -> {
            }
        }
        WireJson.onlyFields(object, allowed);
        return switch (kind) {
            case SELF_JOINED -> common(object, kind, WireJson.bool(object, "success"), 0, "", false, "");
            case ATTENDANCE_RESULT -> {
                int businessCode = WireJson.intValue(object, "businessCode");
                String receiptId = WireJson.optionalNonBlankString(object, "receiptId", 256).orElse("");
                boolean tokenPresent = WireJson.optionalNonBlankString(object, "classroomToken", 4096).isPresent();
                yield common(object, kind, false, businessCode, receiptId, tokenPresent, "");
            }
            case QUIZ -> common(object, kind, false, 0, "", false, WireJson.identifier(object, "questionId"));
            case ATTENDANCE_CALL -> {
                // A display name carried by a roll-call frame is not used for identity matching.
                WireJson.optionalNonBlankString(object, "calledName", 256);
                yield common(object, kind, false, 0, "", false, "");
            }
            default -> common(object, kind, false, 0, "", false, "");
        };
    }

    private static ClassroomEvent common(JsonObject object, ClassroomEvent.Kind kind, boolean success,
                                         int businessCode, String receiptId, boolean tokenPresent,
                                         String questionId) throws InputFailure {
        String frameId = WireJson.identifier(object, "frameId");
        String deployment = WireJson.identifier(object, "deployment");
        String account = WireJson.identifier(object, "account");
        String classId = WireJson.identifier(object, "classId");
        String lessonId = WireJson.identifier(object, "lessonId");
        long ordinal = WireJson.nonNegativeLong(object, "lessonOrdinal");
        long sequence = WireJson.nonNegativeLong(object, "sequence");
        return new ClassroomEvent(frameId, new LessonIdentity(deployment, account, classId, lessonId),
                ordinal, sequence, kind, success, businessCode, receiptId, tokenPresent, questionId);
    }
}
