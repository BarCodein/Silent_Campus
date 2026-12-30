package org.quietcampus.dingtalk;

import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.SourceKey;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

/**
 * Freeze the upper bound through pagination. A restart after a complete scan replays a small
 * overlap to recover late arrivals. A restart inside a scan continues the exact same window.
 */
record HistoryWindow(String prefix, long from, long until, long horizon, Optional<String> token) {
    private static final long SPAN = Duration.ofDays(1).toMillis();
    private static final long OVERLAP = Duration.ofMinutes(10).toMillis();
    private static final int MAX_TOKEN_BYTES = 4096;

    static HistoryWindow resume(SourceKey source, Optional<String> tag, Optional<String> saved, long now)
            throws InputFailure {
        if (now < SPAN) throw invalid();
        if (tag.isPresent() && !tag.get().matches("[a-f0-9]{64}")) throw invalid();
        String version = tag.map(value -> "dt2-" + value).orElse("dt1");
        String prefix = version + ":" + encode(source.account()) + ":" + encode(source.scope()) + ":";
        if (prefix.length() > 16384 - 64) throw invalid();
        if (saved.isEmpty()) return new HistoryWindow(prefix, now - SPAN, now, now, Optional.empty());

        String cursor = saved.get();
        if (cursor.length() > 16384 || !cursor.startsWith(prefix)) throw invalid();
        String[] fields = cursor.substring(prefix.length()).split(":", -1);
        try {
            if (fields.length == 1) {
                long last = Long.parseLong(fields[0]);
                if (last < SPAN || last > now) throw invalid();
                return first(prefix, last - OVERLAP, now);
            }
            if (fields.length != 4) throw invalid();
            long from = Long.parseLong(fields[0]);
            long until = Long.parseLong(fields[1]);
            long horizon = Long.parseLong(fields[2]);
            if (from < 0 || until <= from || until - from > SPAN || horizon < until || horizon > now) {
                throw invalid();
            }
            Optional<String> token = Optional.empty();
            if (!fields[3].isEmpty()) {
                String decoded = new String(Base64.getUrlDecoder().decode(fields[3]), StandardCharsets.UTF_8);
                if (!encode(decoded).equals(fields[3])) throw invalid();
                validateToken(decoded);
                token = Optional.of(decoded);
            }
            return new HistoryWindow(prefix, from, until, horizon, token);
        } catch (IllegalArgumentException malformed) {
            throw invalid();
        }
    }

    private static HistoryWindow first(String prefix, long start, long horizon) {
        return new HistoryWindow(prefix, start, start + Math.min(horizon - start, SPAN), horizon, Optional.empty());
    }

    HistoryReader.Query query(SourceKey source) {
        return new HistoryReader.Query(source, Instant.ofEpochMilli(from), Instant.ofEpochMilli(until), token);
    }

    record Next(String cursor, boolean more) {
        @Override
        public String toString() {
            return "Next[more=" + more + "]";
        }
    }

    Next advance(HistoryReader.Batch batch) throws InputFailure {
        if (batch.coverage() == null || batch.nextToken() == null) throw invalid();
        if (batch.coverage() == HistoryReader.Coverage.MORE) {
            String next = batch.nextToken().orElseThrow(HistoryWindow::invalid);
            validateToken(next);
            if (token.equals(batch.nextToken())) throw invalid();
            return new Next(prefix + from + ":" + until + ":" + horizon + ":" + encode(next), true);
        }
        if (batch.coverage() != HistoryReader.Coverage.COMPLETE || batch.nextToken().isPresent()) {
            throw invalid();
        }
        if (until == horizon) return new Next(prefix + horizon, false);
        HistoryWindow following = first(prefix, until, horizon);
        return new Next(prefix + following.from + ":" + following.until + ":" + horizon + ":", true);
    }

    static void validateToken(String token) throws InputFailure {
        if (token.isBlank() || token.length() > MAX_TOKEN_BYTES
                || token.chars().anyMatch(Character::isISOControl)
                || !StandardCharsets.UTF_8.newEncoder().canEncode(token)
                || token.getBytes(StandardCharsets.UTF_8).length > MAX_TOKEN_BYTES) throw invalid();
    }

    private static String encode(String field) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(field.getBytes(StandardCharsets.UTF_8));
    }

    static InputFailure invalid() {
        return new InputFailure(InputFailure.Reason.INVALID_DATA);
    }

    @Override
    public String toString() {
        return "HistoryWindow[continuation=" + token.isPresent() + "]";
    }
}
