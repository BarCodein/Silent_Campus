package org.quietcampus.yuketang;

import com.microsoft.playwright.PlaywrightException;
import org.quietcampus.api.InputFailure;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;

/** Lazily launches Chrome against the host-provided dedicated profile. No I/O on construction. */
final class PlaywrightYuketangBrowserFactory implements YuketangBrowserFactory {
    @Override
    public YuketangBrowserSession open(Path profile, Duration timeout)
            throws InputFailure, InterruptedException {
        Objects.requireNonNull(profile);
        Objects.requireNonNull(timeout);
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
        try {
            return new PlaywrightYuketangBrowserSession(profile, timeout);
        } catch (PlaywrightException failure) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        } catch (RuntimeException failure) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
    }
}
