package org.quietcampus.yuketang;

import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;

import java.util.Objects;
import java.util.Set;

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

    public YuketangConnector() {
        this(new PlaywrightYuketangBrowserFactory(), YuketangRetryWaiter.production());
    }

    YuketangConnector(YuketangBrowserFactory browserFactory, YuketangRetryWaiter waiter) {
        this.browserFactory = Objects.requireNonNull(browserFactory);
        this.waiter = Objects.requireNonNull(waiter);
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
        YuketangBrowserSession session = null;
        try {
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
        return new YuketangLiveSession(context, browserFactory, waiter);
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
