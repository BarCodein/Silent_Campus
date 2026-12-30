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
        BLOCK_RESOURCE,
        BLOCK_SOCKET,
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
