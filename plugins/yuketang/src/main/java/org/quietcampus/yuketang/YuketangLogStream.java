package org.quietcampus.yuketang;

import org.quietcampus.api.InputFailure;

/** Reading the classroom filter until the visible end evidence; never opens a lesson. */
interface YuketangLogStream extends AutoCloseable {
    YuketangLogHeaderView header() throws InputFailure, InterruptedException;

    YuketangLogBatchView next() throws InputFailure, InterruptedException;

    @Override
    default void close() {
    }
}
