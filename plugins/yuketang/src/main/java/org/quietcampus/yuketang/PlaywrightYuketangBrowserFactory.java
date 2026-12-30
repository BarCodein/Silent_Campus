package org.quietcampus.yuketang;

import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.TimeoutError;
import org.quietcampus.api.InputFailure;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;

/** Lazily launches Chrome against the host-provided dedicated profile. No I/O on construction. */
final class PlaywrightYuketangBrowserFactory implements YuketangBrowserFactory {
    private final YuketangDiagnostics diagnostics;

    PlaywrightYuketangBrowserFactory() {
        this(YuketangDiagnostics.noop());
    }

    PlaywrightYuketangBrowserFactory(YuketangDiagnostics diagnostics) {
        this.diagnostics = Objects.requireNonNull(diagnostics);
    }

    @Override
    public YuketangBrowserSession open(Path profile, Duration timeout)
            throws InputFailure, InterruptedException {
        Objects.requireNonNull(profile);
        Objects.requireNonNull(timeout);
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
        try {
            return new PlaywrightYuketangBrowserSession(profile, timeout, diagnostics);
        } catch (PlaywrightException failure) {
            if (failure instanceof TimeoutError) {
                diagnostics.increment(YuketangDiagnostics.Count.TIMEOUT, 1);
            }
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        } catch (RuntimeException failure) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
    }
}
