package org.quietcampus.yuketang;

/** Explicit page states extracted by a read-only browser adapter. */
enum YuketangPageState {
    READY,
    PENDING,
    UNPUBLISHED,
    LOGIN_REQUIRED,
    UNAVAILABLE,
    INVALID
}
