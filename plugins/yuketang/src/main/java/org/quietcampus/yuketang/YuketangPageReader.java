package org.quietcampus.yuketang;

import org.quietcampus.api.InputFailure;

/** Bounded retry for a page that reports PENDING while the first screen is still rendering. */
final class YuketangPageReader {
    static final int MAX_PENDING_ATTEMPTS = 3;

    private YuketangPageReader() {
    }

    static YuketangDirectoryView directory(YuketangBrowserSession browser, YuketangRetryWaiter waiter,
                                           String courseHint)
            throws InputFailure, InterruptedException {
        for (int attempt = 0; attempt < MAX_PENDING_ATTEMPTS; attempt++) {
            checkInterrupted();
            YuketangDirectoryView view = browser.readDirectory(courseHint);
            if (view == null) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            if (view.state() != YuketangPageState.PENDING) {
                return view;
            }
            waitOnce(waiter, attempt);
        }
        throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
    }

    static YuketangLogHeaderView header(YuketangLogStream stream, YuketangRetryWaiter waiter)
            throws InputFailure, InterruptedException {
        for (int attempt = 0; attempt < MAX_PENDING_ATTEMPTS; attempt++) {
            checkInterrupted();
            YuketangLogHeaderView header = stream.header();
            if (header == null) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            if (header.state() != YuketangPageState.PENDING) {
                return header;
            }
            waitOnce(waiter, attempt);
        }
        throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
    }

    static YuketangLogBatchView batch(YuketangLogStream stream, YuketangRetryWaiter waiter)
            throws InputFailure, InterruptedException {
        for (int attempt = 0; attempt < MAX_PENDING_ATTEMPTS; attempt++) {
            checkInterrupted();
            YuketangLogBatchView batch = stream.next();
            if (batch == null) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            if (batch.state() != YuketangPageState.PENDING) {
                return batch;
            }
            waitOnce(waiter, attempt);
        }
        throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
    }

    private static void waitOnce(YuketangRetryWaiter waiter, int attempt)
            throws InputFailure, InterruptedException {
        try {
            waiter.pause(attempt);
        } catch (RuntimeException failure) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
        checkInterrupted();
    }

    private static void checkInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
    }
}
