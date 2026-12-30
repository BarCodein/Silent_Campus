package org.quietcampus.yuketang;

import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.SourceKey;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;

/** Wraps a transport continuation token so it cannot be replayed against another binding. */
final class CursorCodec {
    private static final String VERSION = "ykt1";
    private static final int MAX_TOKEN_LENGTH = 2048;

    private CursorCodec() {
    }

    static String encode(String token, SourceBinding binding, SourceKey source) {
        requireToken(token);
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(token.getBytes(StandardCharsets.UTF_8));
        return VERSION + "." + fingerprint(binding, source) + "." + payload;
    }

    static String decode(String cursor, SourceBinding binding, SourceKey source) throws InputFailure {
        if (cursor == null || cursor.isBlank() || cursor.length() > 6_000) {
            throw WireJson.invalid();
        }
        String[] parts = cursor.split("\\.", -1);
        if (parts.length != 3 || !VERSION.equals(parts[0])) {
            throw WireJson.invalid();
        }
        String expected = fingerprint(binding, source);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                parts[1].getBytes(StandardCharsets.UTF_8))) {
            throw WireJson.invalid();
        }
        byte[] decoded;
        try {
            decoded = Base64.getUrlDecoder().decode(parts[2]);
        } catch (IllegalArgumentException failure) {
            throw WireJson.invalid();
        }
        String token = new String(decoded, StandardCharsets.UTF_8);
        if (!isValidToken(token)) {
            throw WireJson.invalid();
        }
        return token;
    }

    static boolean isValidToken(String token) {
        return token != null && !token.isBlank() && token.length() <= MAX_TOKEN_LENGTH
                && token.equals(token.strip())
                && StandardCharsets.UTF_8.newEncoder().canEncode(token)
                && token.codePoints().noneMatch(c -> Character.isISOControl(c)
                || Character.getType(c) == Character.FORMAT);
    }

    private static void requireToken(String token) {
        if (!isValidToken(token)) {
            throw new IllegalArgumentException("Invalid continuation token");
        }
    }

    private static String fingerprint(SourceBinding binding, SourceKey source) {
        String material = "yuketang\u0000" + source.account() + "\u0000" + source.scope() + "\u0000"
                + binding.deployment() + "\u0000" + binding.account() + "\u0000" + binding.classId();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(material.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 16);
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
