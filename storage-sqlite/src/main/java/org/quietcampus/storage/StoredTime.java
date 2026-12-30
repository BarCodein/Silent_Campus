package org.quietcampus.storage;

import java.time.Instant;
import java.util.Locale;

/** 固定宽度的秒偏移与纳秒，按二进制字典序精确比较整个 Instant 范围。 */
final class StoredTime {
    private StoredTime() {}

    static String encode(Instant value) {
        return String.format(Locale.ROOT, "%017d%09d", value.getEpochSecond() - Instant.MIN.getEpochSecond(),
                value.getNano());
    }

    static Instant decode(String value) {
        if (value.length() != 26) {
            throw new IllegalStateException("Invalid stored instant");
        }
        return Instant.ofEpochSecond(Long.parseLong(value, 0, 17, 10) + Instant.MIN.getEpochSecond(),
                Integer.parseInt(value, 17, 26, 10));
    }
}
