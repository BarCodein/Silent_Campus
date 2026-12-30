package org.quietcampus.yuketang;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.quietcampus.api.InputFailure;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Parses the synthetic discovery snapshot. A structurally valid entry with incomplete
 * or inconsistent scope is skipped and counted, never promoted to a lesson or reminder.
 */
final class DiscoveryParser {
    private static final Set<String> ROOT_FIELDS = Set.of("lessons");
    private static final Set<String> ENTRY_FIELDS = Set.of("deployment", "account", "classId", "lessonId",
            "status", "ordinal", "revision", "title");

    private DiscoveryParser() {
    }

    static Result parse(String json) throws InputFailure {
        JsonObject root = WireJson.object(json);
        WireJson.onlyFields(root, ROOT_FIELDS);
        JsonArray lessons = WireJson.array(root, "lessons");
        Map<LessonIdentity, DiscoveryEntry> unique = new LinkedHashMap<>();
        int rejected = 0;
        for (JsonElement element : lessons) {
            JsonObject object = WireJson.objectElement(element);
            WireJson.onlyFields(object, ENTRY_FIELDS);
            Optional<DiscoveryEntry> parsed = parseEntry(object);
            if (parsed.isEmpty()) {
                rejected++;
                continue;
            }
            DiscoveryEntry entry = parsed.get();
            DiscoveryEntry previous = unique.get(entry.lesson());
            if (previous == null) {
                unique.put(entry.lesson(), entry);
            } else if (!previous.equals(entry)) {
                throw WireJson.invalid();
            }
        }
        return new Result(List.copyOf(unique.values()), rejected);
    }

    private static Optional<DiscoveryEntry> parseEntry(JsonObject object) {
        try {
            Optional<String> deployment = optionalIdentifier(object, "deployment");
            Optional<String> account = optionalIdentifier(object, "account");
            Optional<String> classId = optionalIdentifier(object, "classId");
            Optional<String> lessonId = optionalIdentifier(object, "lessonId");
            Optional<String> statusName = WireJson.optionalString(object, "status");
            Optional<Long> ordinal = optionalNonNegativeLong(object, "ordinal");
            Optional<Long> revision = optionalNonNegativeLong(object, "revision");
            Optional<String> title = WireJson.optionalString(object, "title");
            if (deployment.isEmpty() || account.isEmpty() || classId.isEmpty() || lessonId.isEmpty()
                    || statusName.isEmpty() || ordinal.isEmpty() || revision.isEmpty() || title.isEmpty()) {
                return Optional.empty();
            }
            DiscoveryEntry.Status status = switch (statusName.get()) {
                case "ACTIVE" -> DiscoveryEntry.Status.ACTIVE;
                case "ENDED" -> DiscoveryEntry.Status.ENDED;
                default -> null;
            };
            if (status == null || title.get().isBlank()) {
                return Optional.empty();
            }
            String safeTitle = WireJson.validatedText(title.get(), 512, false);
            LessonIdentity identity = new LessonIdentity(deployment.get(), account.get(), classId.get(),
                    lessonId.get());
            return Optional.of(new DiscoveryEntry(identity, status, ordinal.get(), revision.get(), safeTitle));
        } catch (InputFailure invalid) {
            return Optional.empty();
        }
    }

    private static Optional<String> optionalIdentifier(JsonObject object, String field) {
        try {
            Optional<String> value = WireJson.optionalString(object, field);
            if (value.isEmpty() || !Identifiers.isValid(value.get())) {
                return Optional.empty();
            }
            return value;
        } catch (InputFailure invalid) {
            return Optional.empty();
        }
    }

    private static Optional<Long> optionalNonNegativeLong(JsonObject object, String field) {
        try {
            return Optional.of(WireJson.nonNegativeLong(object, field));
        } catch (InputFailure invalid) {
            return Optional.empty();
        }
    }

    record Result(List<DiscoveryEntry> entries, int rejected) {
        Result {
            entries = List.copyOf(entries);
            if (rejected < 0) {
                throw new IllegalArgumentException("Invalid rejected count");
            }
        }
    }
}
