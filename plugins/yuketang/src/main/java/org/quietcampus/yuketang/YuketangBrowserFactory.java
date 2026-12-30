package org.quietcampus.yuketang;

import org.quietcampus.api.InputFailure;

import java.nio.file.Path;
import java.time.Duration;

/** Injected browser boundary. Only match/pull call open; factory construction performs no I/O. */
interface YuketangBrowserFactory extends AutoCloseable {
    YuketangBrowserSession open(Path profile, Duration timeout) throws InputFailure, InterruptedException;

    @Override
    default void close() {
    }
}
