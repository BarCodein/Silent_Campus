package org.quietcampus.core;

/** 同一记录的同一修订出现不同业务内容，存储已确认整页回滚。 */
public final class RevisionConflictException extends RuntimeException {
    public RevisionConflictException() {
        super("Conflicting content for the same item revision");
    }
}
