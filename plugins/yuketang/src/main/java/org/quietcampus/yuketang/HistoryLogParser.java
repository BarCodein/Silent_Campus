package org.quietcampus.yuketang;

import com.google.gson.JsonObject;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.RawItem;

import java.util.Set;

final class HistoryLogParser {
    private static final Set<String> FIELDS = Set.of("deployment", "account", "classId", "lessonId",
            "recordId", "revision", "title", "body", "progress", "dueAt");

    private HistoryLogParser() {
    }

    static HistoryLog parse(String json, SourceBinding expected) throws InputFailure {
        JsonObject object = WireJson.object(json);
        WireJson.onlyFields(object, FIELDS);
        String deployment = WireJson.identifier(object, "deployment");
        String account = WireJson.identifier(object, "account");
        String classId = WireJson.identifier(object, "classId");
        String lessonId = WireJson.identifier(object, "lessonId");
        String recordId = WireJson.identifier(object, "recordId");
        long revision = WireJson.nonNegativeLong(object, "revision");
        String title = WireJson.text(object, "title", 512, false);
        String body = WireJson.textAllowEmpty(object, "body", 20_000, true);
        RawItem.Progress progress = progress(WireJson.requiredString(object, "progress"));
        var dueAt = WireJson.optionalInstant(object, "dueAt");
        if (!expected.deployment().equals(deployment) || !expected.account().equals(account)
                || !expected.classId().equals(classId)) {
            throw WireJson.invalid();
        }
        return new HistoryLog(expected, lessonId, recordId, revision, title, body, dueAt, progress);
    }

    private static RawItem.Progress progress(String value) throws InputFailure {
        try {
            return RawItem.Progress.valueOf(value);
        } catch (IllegalArgumentException failure) {
            throw WireJson.invalid();
        }
    }
}
