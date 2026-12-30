package org.quietcampus.yuketang;

import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.SourceKey;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.stream.Collectors;

/**
 * Terminal cursor for a complete, small-list reread. It is bound to the exact source,
 * section, course, group and access set, and never stores page content or an account label.
 */
final class YuketangLiveCursor {
    private static final String PREFIX = "yktlive1";

    private YuketangLiveCursor() {
    }

    static String encode(SourceKey source, CourseConnector.Binding binding) {
        return PREFIX + "." + fingerprint(source, binding);
    }

    static void require(String cursor, SourceKey source, CourseConnector.Binding binding)
            throws InputFailure {
        if (cursor == null || cursor.isBlank() || cursor.length() > 256) {
            throw invalid();
        }
        String expected = encode(source, binding);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                cursor.getBytes(StandardCharsets.UTF_8))) {
            throw invalid();
        }
    }

    private static String fingerprint(SourceKey source, CourseConnector.Binding binding) {
        String access = binding.access().stream().map(Enum::name).sorted()
                .collect(Collectors.joining(","));
        String material = "yuketang-live\u0000" + source.pluginId() + "\u0000" + source.account() + "\u0000"
                + source.scope() + "\u0000" + binding.section() + "\u0000" + binding.course() + "\u0000"
                + binding.group() + "\u0000" + access;
        return YuketangLiveKeys.sha256(material);
    }

    private static InputFailure invalid() {
        return new InputFailure(InputFailure.Reason.INVALID_DATA);
    }
}
