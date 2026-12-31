package org.quietcampus.desktop;

import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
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

    /** 仅离线示例显式开放。关闭工作区时由宿主同时释放示例扩展。 */
    default Optional<WorkspaceExtensions> extensions() { return Optional.empty(); }

    /** Explicitly offline. Personal workspaces never provide this service. */
    interface Delegation {
        enum Mode { MANUAL, ALLOWED, EXPIRED, COMPLETED, CHECK }
        record Entry(RawItem item, Mode mode, Optional<Instant> until, boolean configurable) {}
        record Summary(List<Entry> entries, int newReports) {
            public Summary { entries = List.copyOf(entries); }
        }
        CompletionStage<Summary> inspect();
        CompletionStage<Summary> change(Entry expected, boolean allow);
        CompletionStage<Summary> simulate();
    }

    default Optional<Delegation> delegation() { return Optional.empty(); }

    /** Host-supplied storage for local work. Personal mode does not enable the lab. */
    default Optional<WorkspaceStudy> study() { return Optional.empty(); }

    default Optional<WorkspaceCourses> courses() { return Optional.empty(); }

    default Optional<WorkspaceChats> chats() { return Optional.empty(); }

    default boolean supportsRulePreview() { return false; }

    /** 只读比较，不保存草稿、不投递消息、不触发平台操作。 */
    default CompletionStage<RulePreview> previewRules(WorkspaceSettings draft) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException());
    }

    default boolean supportsWorkspaceHealth() { return false; }

    default CompletionStage<WorkspaceHealth> workspaceHealth() {
        return CompletableFuture.failedFuture(new UnsupportedOperationException());
    }

    /** 只向用户确认的新位置排他创建密文副本。宿主须拒绝覆盖，不得导出绑定密钥。 */
    default CompletionStage<Void> exportBackup(Path destination) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException());
    }

    default boolean supportsInboxActions() { return false; }

    default boolean supportsFollowUp() { return false; }

    /** 仅允许编辑快照中明确标记的人工跟进。宿主仍须验证处理器登记和版本。 */
    default boolean supportsFollowUpEditing() { return false; }

    /** 提交前核对完整来源键、原文修订和预期本地标记。 */
    default CompletionStage<WorkspaceSnapshot> updateInbox(RawItem item, InboxMark expected,
                                                            boolean read, boolean archived) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException());
    }

    /** 宿主按完整消息身份保证跟进关系唯一。同一操作重试时 id 和内容不变。 */
    default CompletionStage<WorkspaceSnapshot> createFollowUp(RawItem item, UUID id, String title,
                                                               Optional<Instant> dueAt) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException());
    }

    default CompletionStage<WorkspaceSnapshot> editFollowUp(Task expected, String title, Optional<Instant> dueAt) {
        return CompletableFuture.failedFuture(new UnsupportedOperationException());
    }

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
