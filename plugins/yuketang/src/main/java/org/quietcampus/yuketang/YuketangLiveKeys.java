package org.quietcampus.yuketang;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Deterministic opaque keys for live read records. Capture time is never part of a key. */
final class YuketangLiveKeys {
    private YuketangLiveKeys() {
    }

    static String lessonLocalId(String deployment, String account, String course, String group,
                                String lessonKey) {
        return "live/lesson/" + sha256(deployment + "\u0000" + account + "\u0000" + course + "\u0000"
                + group + "\u0000" + lessonKey);
    }

    static String announcementLocalId(String deployment, String account, String course, String group,
                                      String noticeKey) {
        return "live/announcement/" + sha256(deployment + "\u0000" + account + "\u0000" + course + "\u0000"
                + group + "\u0000" + noticeKey);
    }

    static String sha256(String material) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(material.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
