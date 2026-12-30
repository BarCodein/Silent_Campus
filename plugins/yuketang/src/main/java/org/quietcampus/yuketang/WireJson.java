package org.quietcampus.yuketang;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import org.quietcampus.api.InputFailure;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.Set;

/** Strict readers for the synthetic JSON protocol. Errors never include raw payloads. */
final class WireJson {
    private WireJson() {
    }

    static InputFailure invalid() {
        return new InputFailure(InputFailure.Reason.INVALID_DATA);
    }

    static JsonObject object(String json) throws InputFailure {
        if (json == null) {
            throw invalid();
        }
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            reader.setStrictness(Strictness.STRICT);
            JsonElement element = JsonParser.parseReader(reader);
            if (reader.peek() != JsonToken.END_DOCUMENT || element == null || !element.isJsonObject()) {
                throw invalid();
            }
            return element.getAsJsonObject();
        } catch (IOException | RuntimeException failure) {
            throw invalid();
        }
    }

    static JsonObject objectElement(JsonElement element) throws InputFailure {
        if (element == null || !element.isJsonObject()) {
            throw invalid();
        }
        return element.getAsJsonObject();
    }

    static void onlyFields(JsonObject object, Set<String> allowed) throws InputFailure {
        for (String key : object.keySet()) {
            if (!allowed.contains(key)) {
                throw invalid();
            }
        }
    }

    static String requiredString(JsonObject object, String field) throws InputFailure {
        JsonElement element = object.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw invalid();
        }
        return element.getAsString();
    }

    static Optional<String> optionalString(JsonObject object, String field) throws InputFailure {
        if (!object.has(field)) {
            return Optional.empty();
        }
        JsonElement element = object.get(field);
        if (element.isJsonNull()) {
            return Optional.empty();
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw invalid();
        }
        return Optional.of(element.getAsString());
    }

    static String identifier(JsonObject object, String field) throws InputFailure {
        String value = requiredString(object, field);
        if (!Identifiers.isValid(value)) {
            throw invalid();
        }
        return value;
    }

    static Optional<String> optionalIdentifier(JsonObject object, String field) throws InputFailure {
        Optional<String> value = optionalString(object, field);
        if (value.isPresent() && value.get().isBlank()) {
            return Optional.empty();
        }
        if (value.isPresent() && !Identifiers.isValid(value.get())) {
            throw invalid();
        }
        return value;
    }

    static long nonNegativeLong(JsonObject object, String field) throws InputFailure {
        long value = integral(object, field);
        if (value < 0) {
            throw invalid();
        }
        return value;
    }

    static long integral(JsonObject object, String field) throws InputFailure {
        JsonElement element = object.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw invalid();
        }
        try {
            BigDecimal decimal = element.getAsBigDecimal();
            if (decimal.stripTrailingZeros().scale() > 0) {
                throw invalid();
            }
            return decimal.longValueExact();
        } catch (ArithmeticException | NumberFormatException failure) {
            throw invalid();
        }
    }

    static int nonNegativeInt(JsonObject object, String field) throws InputFailure {
        long value = nonNegativeLong(object, field);
        if (value > Integer.MAX_VALUE) {
            throw invalid();
        }
        return (int) value;
    }

    static int intValue(JsonObject object, String field) throws InputFailure {
        long value = integral(object, field);
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw invalid();
        }
        return (int) value;
    }

    static boolean bool(JsonObject object, String field) throws InputFailure {
        JsonElement element = object.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw invalid();
        }
        return element.getAsBoolean();
    }

    static boolean optionalBool(JsonObject object, String field, boolean defaultValue) throws InputFailure {
        if (!object.has(field)) {
            return defaultValue;
        }
        JsonElement element = object.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw invalid();
        }
        return element.getAsBoolean();
    }

    static JsonArray array(JsonObject object, String field) throws InputFailure {
        JsonElement element = object.get(field);
        if (element == null || !element.isJsonArray()) {
            throw invalid();
        }
        return element.getAsJsonArray();
    }

    static String text(JsonObject object, String field, int maxLength, boolean allowNewlines) throws InputFailure {
        String value = requiredString(object, field);
        if (value.isBlank()) {
            throw invalid();
        }
        return validatedText(value, maxLength, allowNewlines);
    }

    static String textAllowEmpty(JsonObject object, String field, int maxLength, boolean allowNewlines)
            throws InputFailure {
        return validatedText(requiredString(object, field), maxLength, allowNewlines);
    }

    static String validatedText(String value, int maxLength, boolean allowNewlines) throws InputFailure {
        if (value == null || value.length() > maxLength
                || !StandardCharsets.UTF_8.newEncoder().canEncode(value)) {
            throw invalid();
        }
        for (int index = 0; index < value.length(); ) {
            int codePoint = value.codePointAt(index);
            if (Character.getType(codePoint) == Character.FORMAT) {
                throw invalid();
            }
            if (Character.isISOControl(codePoint)
                    && !(allowNewlines && (codePoint == '\n' || codePoint == '\t'))) {
                throw invalid();
            }
            index += Character.charCount(codePoint);
        }
        return value;
    }

    static Optional<Instant> optionalInstant(JsonObject object, String field) throws InputFailure {
        Optional<String> raw = optionalString(object, field);
        if (raw.isEmpty() || raw.get().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(parseInstant(raw.get()));
    }

    static Instant parseInstant(String value) throws InputFailure {
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException failure) {
            throw invalid();
        }
    }

    static Optional<String> optionalNonBlankString(JsonObject object, String field, int maxLength)
            throws InputFailure {
        Optional<String> raw = optionalString(object, field);
        if (raw.isEmpty() || raw.get().isBlank()) {
            return Optional.empty();
        }
        String value = raw.get();
        if (value.length() > maxLength || !StandardCharsets.UTF_8.newEncoder().canEncode(value)
                || value.codePoints().anyMatch(Character::isISOControl)) {
            throw invalid();
        }
        return Optional.of(value);
    }
}
