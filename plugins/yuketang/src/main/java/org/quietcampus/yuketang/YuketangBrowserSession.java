package org.quietcampus.yuketang;

import org.quietcampus.api.InputFailure;

/** Dedicated-profile browser session exposing only two bounded read operations. */
interface YuketangBrowserSession extends AutoCloseable {
    YuketangDirectoryView readDirectory(String courseHint) throws InputFailure, InterruptedException;

    YuketangLogStream openClassroomLogs(org.quietcampus.api.CourseConnector.Binding binding, String expectedAccount)
            throws InputFailure, InterruptedException;

    /** A thread-confined browser may not survive a handoff between scheduler workers. */
    default boolean closeAfterPull() { return false; }

    /** False when an active course card might open a live lesson instead of the log. */
    default boolean hasIndependentLogEntry() { return false; }

    @Override
    void close();
}
