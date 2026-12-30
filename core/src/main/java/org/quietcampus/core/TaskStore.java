package org.quietcampus.core;

import org.quietcampus.domain.Task;

import java.time.Instant;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** 本地任务及其有序证据。版本与来源进度、原始记录修订号相互独立。读写失败必须上抛。 */
public interface TaskStore {
    record Snapshot(Task task, long version) {
        public Snapshot {
            Objects.requireNonNull(task);
            if (version < 1) {
                throw new IllegalArgumentException("Expected a persisted task version");
            }
        }
    }

    /** 截止时间采用左闭右开区间。任一时间边界存在时排除无截止任务。 */
    record Query(Optional<Task.Status> status, Optional<Instant> fromInclusive, Optional<Instant> untilExclusive) {
        public Query {
            Objects.requireNonNull(status);
            Objects.requireNonNull(fromInclusive);
            Objects.requireNonNull(untilExclusive);
            if (fromInclusive.isPresent() && untilExclusive.isPresent()
                    && !fromInclusive.get().isBefore(untilExclusive.get())) {
                throw new IllegalArgumentException("Expected a non-empty deadline range");
            }
        }

        public static Query all() {
            return new Query(Optional.empty(), Optional.empty(), Optional.empty());
        }
    }

    /** 由仓储生成。调用方只在同一数据集和同一查询中原样传回。 */
    interface Cursor {}

    record Page(List<Snapshot> entries, Optional<Cursor> next) {
        public Page {
            entries = List.copyOf(entries);
            Objects.requireNonNull(next);
        }

        @Override
        public String toString() {
            return "Page[size=" + entries.size() + ", hasNext=" + next.isPresent() + "]";
        }
    }

    /** 仅在任务不存在时返回空。 */
    Optional<Snapshot> find(UUID id);

    /**
     * 原子保存任务及证据，创建传 0，更新传读到的版本，内容改变时版本加一。
     * 内容相同且传入当前或前一版本时直接返回已有快照，不推进版本。
     * @throws IllegalArgumentException 传入负版本
     * @throws ConcurrentModificationException 其他版本冲突
     */
    Snapshot save(Task task, long expectedVersion);

    /**
     * 每页 1 至 200 项。按截止时间升序，无截止排最后，同一时刻按标准 UUID 文本升序。
     * @throws IllegalArgumentException 页容量不合法或游标与查询不符
     * @throws ConcurrentModificationException 数据集不同或任务集合已变化，应重新读取首页
     */
    Page page(Query query, Optional<Cursor> after, int limit);
}
