package org.quietcampus.core;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * 单用户持久化防重协议。只保存操作号、两个绑定摘要和状态，不保存请求、参数、正文或回执原文。
 * 生产适配器必须在同一私有空间内原子检查并提交，失败或提交不明时抛出异常。
 * 不允许超时自动删除、覆盖或重新派发 PENDING 和 UNKNOWN。
 */
public interface ActionJournal {
    enum Status { PENDING, UNKNOWN, CONFIRMED, REJECTED, NOT_SENT }

    record Entry(UUID operationId, UUID effectKey, UUID binding, Status status) {
        public Entry {
            Objects.requireNonNull(operationId);
            Objects.requireNonNull(effectKey);
            Objects.requireNonNull(binding);
            Objects.requireNonNull(status);
        }

        /** 同一目标上的同一动作只允许一次实际派发。只有明确未派发才允许另起操作号。 */
        public boolean blocksDispatch() {
            return status != Status.NOT_SENT;
        }

        /** 适配器应先核对存量与 expected 完全相等，再提交这个返回值。 */
        public Entry transition(Status next) {
            boolean verified = next == Status.CONFIRMED || next == Status.REJECTED;
            if (!(status == Status.PENDING && (verified || next == Status.NOT_SENT || next == Status.UNKNOWN)
                    || status == Status.UNKNOWN && verified)) {
                throw new IllegalArgumentException("Invalid action state transition");
            }
            return new Entry(operationId, effectKey, binding, next);
        }

        @Override
        public String toString() {
            return "ActionEntry[status=" + status + "]";
        }
    }

    /** 记录不存在才返回空，不能吞掉读取异常。 */
    Optional<Entry> find(UUID operationId);

    /**
     * 仅接受 PENDING。原子检查操作号未使用，且不存在相同 effectKey 并阻止派发的记录。
     * 仅在本调用首次成功落盘时返回 true。相同记录的重试也必须返回 false。
     */
    boolean reserve(Entry pending);

    /**
     * 原子比较全部字段并写入 expected.transition(next)，返回已提交记录。
     * @throws java.util.ConcurrentModificationException 记录缺失或不再与 expected 相同
     */
    Entry transition(Entry expected, Status next);
}
