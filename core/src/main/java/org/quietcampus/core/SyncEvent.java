package org.quietcampus.core;

import org.quietcampus.domain.SourceKey;

import static org.quietcampus.core.SourceState.Status;

/** 进程内刷新信号。只用本机来源别名定位，既不传原文，也不传游标。 */
public record SyncEvent(Kind kind, SourceKey source, long generation, Status previous, Status status) {
    public enum Kind { PAGE_COMMITTED, STATUS_CHANGED }

    @Override
    public String toString() {
        return "SyncEvent[kind=" + kind + ", generation=" + generation
                + ", previous=" + previous + ", status=" + status + "]";
    }
}
