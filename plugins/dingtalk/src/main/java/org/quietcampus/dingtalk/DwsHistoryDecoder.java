package org.quietcampus.dingtalk;

import com.github.cliftonlabs.json_simple.JsonException;
import com.github.cliftonlabs.json_simple.Jsoner;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.SourceKey;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.quietcampus.dingtalk.HistoryReader.*;
import static org.quietcampus.dingtalk.HistoryWindow.invalid;

/** DWS 1.0.74 returns a local wall time for messages and offset timestamps for query bounds. */
final class DwsHistoryDecoder {
    private static final DateTimeFormatter WALL_TIME = DateTimeFormatter
            .ofPattern("uuuu-MM-dd HH:mm:ss", java.util.Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);

    private DwsHistoryDecoder() {}

    static void verifyProfile(DwsHistoryReader.Reply reply, DwsBinding binding) throws InputFailure {
        try {
            if (reply.output().isBlank()) throw unavailable();
            var status = parse(reply.output());
            checkErrors(status, reply.exitCode());
            checkAccount(status, binding.organizationId(), binding.userId());
            if (!flag(status, "authenticated") || !binding.organizationId().equals(status.get("corp_id"))
                    || !binding.userId().equals(status.get("user_id"))) throw invalid();
        } catch (JsonException | RuntimeException error) {
            throw invalid();
        }
    }

    static Map<?, ?> parse(String json) throws InputFailure, JsonException {
        if (json.startsWith("\uFEFF")) json = json.substring(1);
        int fields = fieldCount(json);
        var root = object(Jsoner.deserialize(json));
        if (fields != decodedFieldCount(root)) throw invalid();
        return root;
    }

    static Batch decode(DwsHistoryReader.Reply reply, DwsBinding binding, SourceKey source)
            throws InputFailure {
        return decode(reply, binding, source, null, DingTalkInput.MAX_LIVE_PAGE);
    }

    /** Only called after the fixed-scope command and both profile checks succeed. */
    static Batch decodeVerified(DwsHistoryReader.Reply reply, DwsBinding binding, Query query, int limit)
            throws InputFailure {
        return decode(reply, binding, query.source(), query, limit);
    }

    private static Batch decode(DwsHistoryReader.Reply reply, DwsBinding binding, SourceKey source,
                                Query verified, int limit) throws InputFailure {
        try {
            String json = reply.output();
            if (json.isBlank() && reply.exitCode() != 0) throw unavailable();
            var root = parse(json);
            checkErrors(root, reply.exitCode());
            checkScope(root, binding);
            requireMatch(root, "user_id", binding.userId());
            var page = root;
            if (root.containsKey("data")) {
                if (root.containsKey("messages") || root.containsKey("hasMore") || root.containsKey("complete")
                        || root.containsKey("nextPageToken") || root.containsKey("paginationKnown")
                        || root.containsKey("queryRange") || root.containsKey("count")) throw invalid();
                page = object(root.get("data"));
                checkErrors(page, 0);
                checkScope(page, binding);
                requireMatch(page, "user_id", binding.userId());
            }
            if (verified == null) {
                if (!matches(root, page, "corpId", binding.organizationId())
                        || !matches(root, page, "accountUserId", binding.userId())) throw invalid();
            } else {
                var range = object(page.get("queryRange"));
                checkErrors(range, 0);
                checkScope(range, binding);
                requireMatch(range, "user_id", binding.userId());
                if (!flag(page, "paginationKnown") || !"desc".equals(range.get("order"))
                        || !verified.fromInclusive().equals(timestamp(range.get("startTime")))
                        || !verified.untilExclusive().equals(timestamp(range.get("endTime")))) throw invalid();
            }
            if (page.containsKey("paginationKnown") && !flag(page, "paginationKnown")) throw invalid();
            boolean hasMore = flag(page, "hasMore");
            boolean complete = flag(page, "complete");
            if (complete == hasMore) throw invalid();
            Optional<String> token = optionalText(page, "nextPageToken").filter(s -> !s.isEmpty());
            if (hasMore != token.isPresent()) throw invalid();
            if (token.isPresent()) {
                HistoryWindow.validateToken(token.get());
                if (verified != null && token.equals(verified.pageToken())) throw invalid();
            }
            if (!(page.get("messages") instanceof List<?> rows) || rows.size() > limit) throw invalid();
            if ((verified != null || page.containsKey("count")) && (!(page.get("count") instanceof BigDecimal n)
                    || n.intValueExact() != rows.size())) throw invalid();
            boolean scoped = binding.conversationId().equals(page.get("conversationId"))
                    || binding.conversationId().equals(root.get("conversationId"));
            if (rows.isEmpty() && !scoped && verified == null) throw invalid();
            var messages = new ArrayList<Message>(rows.size());
            var creationTimes = new HashMap<String, Instant>();
            for (Object row : rows) {
                var message = object(row);
                checkErrors(message, 0);
                checkScope(message, binding);
                if ((!scoped || verified != null)
                        && !binding.conversationId().equals(message.get("conversationId"))) throw invalid();
                String id = requiredText(message, "messageId");
                if (id.chars().anyMatch(Character::isISOControl)) throw invalid();
                Instant created = timestamp(message.get("createTime"));
                // A changed createTime is not an edit signal. Dynamic cards must retain their
                // original send time across snapshots within the same verified response.
                var previous = creationTimes.putIfAbsent(id, created);
                if (previous != null && !previous.equals(created)) throw invalid();
                if (verified != null && (created.isBefore(verified.fromInclusive())
                        || !created.isBefore(verified.untilExclusive()))) throw invalid();
                Optional<Instant> updated = message.get("updateTime") == null
                        ? Optional.empty() : Optional.of(timestamp(message.get("updateTime")));
                if (updated.isPresent() && updated.get().isBefore(created)) throw invalid();
                var type = switch (optionalText(message, "messageType").orElse("")) {
                    case "text" -> Type.TEXT;
                    case "image", "picture" -> Type.IMAGE;
                    case "file" -> Type.FILE;
                    case "interactiveCard" -> Type.INTERACTIVE_CARD;
                    default -> Type.UNKNOWN;
                };
                checkResourceFailures(message.get("resourceRefs"));
                var body = optionalText(message, "text");
                if (body.isEmpty() && type != Type.IMAGE && type != Type.FILE) throw invalid();
                if (type == Type.TEXT && body.orElseThrow().isBlank()) throw invalid();
                messages.add(new Message(source, id, created, updated, type, body.orElse("")));
            }
            return new Batch(source, messages, hasMore ? Coverage.MORE : Coverage.COMPLETE, token);
        } catch (JsonException | RuntimeException malformed) {
            // Avoid propagating serialization exceptions containing source values or original input.
            throw invalid();
        }
    }

    // References are not content and never cause a download. Honor explicit failure signals
    // when supplied without assuming a layout for file names, IDs or attachment URLs.
    private static void checkResourceFailures(Object references) throws InputFailure {
        if (references == null) return;
        var rows = references instanceof List<?> list ? list : List.of(references);
        for (var row : rows) {
            if (!(row instanceof Map<?, ?> fields)) continue;
            // Only the response can report a login failure. Attachment metadata has no authority.
            if (fields.get("error") != null) throw invalid();
            checkCompleteness(fields);
        }
    }

    // Jsoner materializes a Map and silently replaces duplicate keys. In a JSON document every
    // member contributes exactly one unquoted colon. Count before parsing and compare with the
    // materialized tree, including nested objects and equivalent escaped spellings of a key.
    // Jsoner also accepts misplaced commas, which cannot authorize a scoped stop.
    private static int fieldCount(String json) throws InputFailure {
        int depth = 0;
        int fields = 0;
        boolean quoted = false;
        char last = 0;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (quoted) {
                if (c < 0x20) throw invalid();
                if (c == '\\') i++;
                else if (c == '"') quoted = false;
                continue;
            }
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') continue;
            if (c == '"' || c == '{' || c == '[') {
                if (last != 0 && last != '{' && last != '[' && last != ',' && last != ':') throw invalid();
                if (c == '"') quoted = true;
                else if (++depth > 64) throw invalid();
            } else if (c == '}' || c == ']') {
                if (--depth < 0 || last == ',') throw invalid();
            } else if (c == ':') {
                fields++;
            } else if (c == ',' && (last == ',' || last == '[' || last == '{' || last == ':')) {
                throw invalid();
            }
            last = c;
        }
        if (quoted || depth != 0) throw invalid();
        return fields;
    }

    private static int decodedFieldCount(Object value) {
        int count = 0;
        if (value instanceof Map<?, ?> map) {
            count = map.size();
            for (var child : map.values()) count += decodedFieldCount(child);
        } else if (value instanceof List<?> list) {
            for (var child : list) count += decodedFieldCount(child);
        }
        return count;
    }

    static void checkErrors(Map<?, ?> value, int exit) throws InputFailure {
        if (value.containsKey("authenticated") && (!flag(value, "authenticated")
                || Boolean.FALSE.equals(value.get("token_valid"))
                && Boolean.FALSE.equals(value.get("refresh_token_valid")))) {
            throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        }
        Object status = value.get("code");
        boolean errorCode = status != null && !"success".equals(status) && !"ok".equals(status)
                && !"0".equals(status) && !(status instanceof BigDecimal n && n.signum() == 0);
        if (exit != 0 || errorCode || value.get("error") != null || value.containsKey("ok") && !flag(value, "ok")
                || value.containsKey("success") && !flag(value, "success")) {
            Object error = value.get("error");
            Object code = error instanceof Map<?, ?> fields ? fields.get("code") : value.get("code");
            if ("login_required".equals(code) || "unauthenticated".equals(code)) {
                throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            }
            if ("request_timeout".equals(code) || "network_error".equals(code)
                    || "local_state_unreadable".equals(code)) throw unavailable();
            throw invalid();
        }
        checkCompleteness(value);
    }

    private static void checkCompleteness(Map<?, ?> value) throws InputFailure {
        for (String field : List.of("truncated", "partial", "decryptionFailed", "decryptFailed")) {
            if (value.containsKey(field) && flag(value, field)) throw invalid();
        }
        for (String field : List.of("warnings", "failures", "pageFailures", "decryptFailures")) {
            if (value.containsKey(field) && (!(value.get(field) instanceof List<?> errors) || !errors.isEmpty())) {
                throw invalid();
            }
        }
        for (String field : List.of("failedCount", "decryptFailedCount")) {
            if (value.containsKey(field) && (!(value.get(field) instanceof BigDecimal n) || n.signum() != 0)) {
                throw invalid();
            }
        }
    }

    private static boolean matches(Map<?, ?> root, Map<?, ?> page, String field, String expected) {
        return expected.equals(root.get(field)) || expected.equals(page.get(field));
    }

    static void checkAccount(Map<?, ?> value, String organization, String user) throws InputFailure {
        checkAccountFields(value, organization, user);
        if (value.containsKey("identity")) {
            var identity = object(value.get("identity"));
            checkErrors(identity, 0);
            checkAccountFields(identity, organization, user);
            requireMatch(identity, "user_id", user);
        }
    }

    private static void checkAccountFields(Map<?, ?> value, String organization, String user) throws InputFailure {
        requireMatch(value, "corpId", organization);
        requireMatch(value, "corp_id", organization);
        requireMatch(value, "accountUserId", user);
        requireMatch(value, "account_user_id", user);
    }

    private static void requireMatch(Map<?, ?> value, String field, String expected) throws InputFailure {
        if (value.containsKey(field) && !expected.equals(value.get(field))) throw invalid();
    }

    static void checkScope(Map<?, ?> value, DwsBinding binding) throws InputFailure {
        checkAccount(value, binding.organizationId(), binding.userId());
        requireMatch(value, "conversationId", binding.conversationId());
        requireMatch(value, "openConversationId", binding.conversationId());
        requireMatch(value, "conversation_id", binding.conversationId());
        if (value.containsKey("singleChat") && flag(value, "singleChat") != (binding.kind() == DwsBinding.Kind.DIRECT)) {
            throw invalid();
        }
    }

    private static Map<?, ?> object(Object value) throws InputFailure {
        if (value instanceof Map<?, ?> result) return result;
        throw invalid();
    }

    private static boolean flag(Map<?, ?> fields, String name) throws InputFailure {
        if (fields.get(name) instanceof Boolean value) return value;
        throw invalid();
    }

    private static Optional<String> optionalText(Map<?, ?> fields, String name) throws InputFailure {
        Object value = fields.get(name);
        if (value == null) return Optional.empty();
        if (value instanceof String text && java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(text)) {
            return Optional.of(text);
        }
        throw invalid();
    }

    private static String requiredText(Map<?, ?> fields, String name) throws InputFailure {
        return optionalText(fields, name).filter(s -> !s.isBlank()).orElseThrow(HistoryWindow::invalid);
    }

    private static Instant timestamp(Object value) throws InputFailure {
        if (value instanceof String text) {
            if (text.length() == 19 && text.charAt(10) == ' ') {
                var local = LocalDateTime.parse(text, WALL_TIME);
                var offsets = ZoneId.systemDefault().getRules().getValidOffsets(local);
                if (offsets.size() != 1) throw invalid();
                return local.toInstant(offsets.getFirst());
            }
            return OffsetDateTime.parse(text).toInstant();
        }
        if (value instanceof BigDecimal number) {
            long millis = number.longValueExact();
            if (millis >= 1_000_000_000_000L && millis < 10_000_000_000_000L) {
                return Instant.ofEpochMilli(millis);
            }
        }
        throw invalid();
    }

    private static InputFailure unavailable() {
        return new InputFailure(InputFailure.Reason.UNAVAILABLE);
    }
}
