package org.quietcampus.yuketang;

import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * Live read-only Yuketang connector. Construction and open perform no disk/network access;
 * only match and pull launch the injected browser against a dedicated host-provided profile.
 * This round supports classroom logs and optional directory notices/task-emptiness evidence,
 * and refuses PREVIEW and every other unsupported access combination.
 */
public final class YuketangConnector implements CourseConnector {
    public static final String ID = "yuketang";

    private final YuketangBrowserFactory browserFactory;
    private final YuketangRetryWaiter waiter;
    private final YuketangDiagnostics diagnostics;

    public YuketangConnector() {
        this(new PlaywrightYuketangBrowserFactory(YuketangDiagnostics.noop()),
                YuketangRetryWaiter.production(), YuketangDiagnostics.noop());
    }

    public static YuketangConnector withDiagnostics(BiConsumer<String, Integer> sink) {
        YuketangDiagnostics diagnostics = sink == null
                ? YuketangDiagnostics.noop() : new YuketangDiagnostics(sink);
        return new YuketangConnector(new PlaywrightYuketangBrowserFactory(diagnostics),
                YuketangRetryWaiter.production(), diagnostics);
    }

    YuketangConnector(YuketangBrowserFactory browserFactory, YuketangRetryWaiter waiter) {
        this(browserFactory, waiter, YuketangDiagnostics.noop());
    }

    YuketangConnector(YuketangBrowserFactory browserFactory, YuketangRetryWaiter waiter,
                      YuketangDiagnostics diagnostics) {
        this.browserFactory = Objects.requireNonNull(browserFactory);
        this.waiter = Objects.requireNonNull(waiter);
        this.diagnostics = Objects.requireNonNull(diagnostics);
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Match match(Selection selection) throws InputFailure, InterruptedException {
        Objects.requireNonNull(selection);
        if (!"classroom".equals(selection.section())) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
        checkInterrupted();
        diagnostics.enter(YuketangDiagnostics.Stage.PROFILE);
        YuketangBrowserSession session = null;
        try {
            checkInterrupted();
            diagnostics.enter(YuketangDiagnostics.Stage.LAUNCH);
            session = browserFactory.open(selection.profile(), selection.timeout());
            if (session == null) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            YuketangDirectoryView view = YuketangPageReader.directory(session, waiter, selection.courseHint());
            checkInterrupted();
            return YuketangLiveParser.match(view, selection);
        } catch (InputFailure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        } finally {
            closeQuietly(session);
            diagnostics.enter(YuketangDiagnostics.Stage.CLOSE);
        }
    }

    @Override
    public Session open(Context context) throws InputFailure {
        Objects.requireNonNull(context);
        for (CourseConnector.Binding binding : context.bindings()) {
            if (!ID.equals(binding.source().pluginId())) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            if (!"classroom".equals(binding.section())) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            Set<Access> access = binding.access();
            if (!access.contains(Access.LOGS) || access.contains(Access.PREVIEW)
                    || !Set.of(Access.LOGS, Access.TASKS, Access.OPEN_NOTICE).containsAll(access)) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
        }
        return new YuketangLiveSession(context, browserFactory, waiter, diagnostics);
    }

    /** Directory-only probe for the local test-entry smoke. Never opens a course detail. */
    YuketangDirectoryView probeDirectory(Path profile, Duration timeout, String courseHint)
            throws InputFailure, InterruptedException {
        Objects.requireNonNull(profile);
        Objects.requireNonNull(timeout);
        Objects.requireNonNull(courseHint);
        checkInterrupted();
        diagnostics.enter(YuketangDiagnostics.Stage.PROFILE);
        YuketangBrowserSession session = null;
        try {
            checkInterrupted();
            diagnostics.enter(YuketangDiagnostics.Stage.LAUNCH);
            session = browserFactory.open(profile, timeout);
            if (session == null) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            YuketangDirectoryView view = YuketangPageReader.directory(session, waiter, courseHint);
            checkInterrupted();
            return view;
        } catch (InputFailure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        } finally {
            closeQuietly(session);
            diagnostics.enter(YuketangDiagnostics.Stage.CLOSE);
        }
    }

    private static void closeQuietly(YuketangBrowserSession session) {
        if (session != null) {
            try {
                session.close();
            } catch (RuntimeException ignored) {
                // Keep the classified match failure or result.
            }
        }
    }

    private static void checkInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
    }
}
