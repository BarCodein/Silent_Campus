package org.quietcampus.yuketang;

/** Injectable wait between bounded reads of a not-yet-rendered page. */
@FunctionalInterface
interface YuketangRetryWaiter {
    void pause(int attempt) throws InterruptedException;

    static YuketangRetryWaiter production() {
        return attempt -> Thread.sleep(200L);
    }
}
