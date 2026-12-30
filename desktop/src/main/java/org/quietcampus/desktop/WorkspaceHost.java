package org.quietcampus.desktop;

import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** 非 JavaFX 线程调用。默认只读。每个窗口持有自己的宿主，最终关闭时释放一次。 */
public interface WorkspaceHost extends AutoCloseable {
    default Set<WorkspaceCommand.Kind> capabilities() {
        return Set.of();
    }

    /** 异常完成时窗口保留上次成功的快照，错误正文不进入界面。 */
    default CompletionStage<WorkspaceSnapshot> execute(WorkspaceCommand command) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException());
    }

    /** 仅对已配置且 canPause 的来源调用。宿主提交前重新核对来源与权限。 */
    default CompletionStage<WorkspaceSnapshot> setPaused(SourceKey source, boolean paused) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException());
    }

    default boolean supportsManualTasks() { return false; }

    /** 同一新建请求的重试保持相同 UUID 和内容。 */
    default CompletionStage<WorkspaceSnapshot> createTask(UUID id, String title, Optional<Instant> dueAt) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException());
    }

    default CompletionStage<WorkspaceSnapshot> editTask(Task expected, String title, Optional<Instant> dueAt) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException());
    }

    default CompletionStage<WorkspaceSnapshot> cancelTask(Task expected) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException());
    }

    default CompletionStage<WorkspaceSnapshot> configureSource(SourceKey source, SourcePreferences expected,
                                                               SourcePreferences desired) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException());
    }

    @Override
    default void close() {}
}
