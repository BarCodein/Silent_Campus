package org.quietcampus.core;

import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.util.ConcurrentModificationException;
import java.util.List;

/** 读取和写入都以来源为边界。存储错误必须上抛，不能返回空收件箱。 */
public interface InboxStore {
    SourceState state(SourceKey source);

    List<RawItem> items(SourceKey source);

    /**
     * 在同一事务中更新记录与进度。next.generation 必须等于现值加一。
     * 同一 ItemKey 仅接受更高 revision，已有更高版本时可忽略旧记录。
     * 同一键同一修订的 kind、title、body、dueAt、progress 必须一致，允许 observedAt 不同。
     * 对本页各项与已存版本的核对须在事务内完成，不依赖全量读取。
     * @throws ConcurrentModificationException 代次冲突，整页回滚
     * @throws RevisionConflictException 同版内容冲突且整页已回滚，允许另行记录失败状态。
     *         回滚失败或结果不明时须抛其他存储异常
     */
    void commit(SourceKey source, SourceState next, List<RawItem> items);
}
