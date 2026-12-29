package org.quietcampus.core;

import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.util.List;

/** 读取和写入都以来源为边界。存储错误必须上抛，不能返回空收件箱。 */
public interface InboxStore {
    SourceState state(SourceKey source);

    List<RawItem> items(SourceKey source);

    /**
     * 在同一事务中更新记录与进度。next.generation 必须等于现值加一。
     * 并发覆盖抛 ConcurrentModificationException，整页回滚。
     */
    void commit(SourceKey source, SourceState next, List<RawItem> items);
}
