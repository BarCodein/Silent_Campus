package org.quietcampus.yuketang;

import java.util.function.BiConsumer;

/**
 * Fixed-key, fixed-value diagnostics. Only the contract stage/count enums can be emitted;
 * callback failures never change an operation's authorization or result.
 */
final class YuketangDiagnostics {
    enum Stage {
        PROFILE,
        LAUNCH,
        HOME,
        DIRECTORY,
        IDENTITY,
        CANDIDATE,
        DETAIL,
        RECORDS,
        CLOSE
    }

    enum Count {
        BLOCK_DOCUMENT,
        BLOCK_METHOD,
        BLOCK_POST,
        BLOCK_RESOURCE,
        BLOCK_SCRIPT,
        BLOCK_STYLE,
        BLOCK_DATA,
        BLOCK_DATA_SAME_SITE,
        BLOCK_DATA_OTHER_SOURCE,
        BLOCK_DATA_GET,
        BLOCK_DATA_POST,
        BLOCK_DATA_OTHER_METHOD,
        BLOCK_OTHER,
        BLOCK_SOCKET,
        IDENTITY_REQUEST_SEEN,
        IDENTITY_REQUEST_BLOCKED,
        IDENTITY_REQUEST_LOAD_FAILED,
        IDENTITY_REQUEST_RESPONSE_OK,
        COURSE_REQUEST_SEEN,
        COURSE_REQUEST_BLOCKED,
        COURSE_REQUEST_LOAD_FAILED,
        COURSE_REQUEST_RESPONSE_OK,
        OTHER_REQUEST_SEEN,
        OTHER_REQUEST_BLOCKED,
        OTHER_REQUEST_LOAD_FAILED,
        OTHER_REQUEST_RESPONSE_OK,
        LOAD_FAILED,
        LOGIN_VISIBLE,
        LOGIN_TRANSIENT,
        LOGIN_PERSISTENT,
        LOGIN_CONFLICT,
        LOGIN_DATA_BLOCKED,
        SHELL_VISIBLE,
        LIST_VISIBLE,
        EMPTY_VISIBLE,
        MATCH_COUNT,
        ROW_COUNT,
        TIMEOUT
    }

    private static final YuketangDiagnostics NOOP = new YuketangDiagnostics(null);
    private final BiConsumer<String, Integer> sink;

    YuketangDiagnostics(BiConsumer<String, Integer> sink) {
        this.sink = sink;
    }

    static YuketangDiagnostics noop() {
        return NOOP;
    }

    boolean enabled() {
        return sink != null;
    }

    void enter(Stage stage) {
        emit(stage.name(), 1);
    }

    void increment(Count count, int delta) {
        if (delta < 0) {
            throw new IllegalArgumentException("Negative diagnostic delta");
        }
        if (delta == 0) {
            return;
        }
        emit(count.name(), delta);
    }

    private void emit(String key, int value) {
        if (sink == null) {
            return;
        }
        synchronized (this) {
            try {
                sink.accept(key, value);
            } catch (RuntimeException ignored) {
                // A diagnostic callback cannot alter authorization or a read result.
            }
        }
    }
}
