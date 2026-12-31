package org.quietcampus.desktop;

import javafx.stage.Window;

import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** 仅暴露本次宿主已授权的设置页操作。所有宿主工作在同一后台队列启动。 */
record WorkspaceServices(WorkspaceBackup.Operations backup, Function<Window, Path> backupChooser,
                         Optional<WorkspaceExtensions> extensions, Function<Window, Path> jarChooser,
                         Function<WorkspaceSettings, CompletionStage<RulePreview>> preview, Runner runner,
                         Optional<WorkspaceStudy> study, Function<Window, Path> studyFolder,
                         Optional<WorkspaceCourses> courses, Optional<WorkspaceChats> chats,
                         Optional<WorkspaceHost.Delegation> delegation) {
    @FunctionalInterface
    interface Runner {
        <T> void query(Supplier<CompletionStage<T>> work, Consumer<T> result);
    }
}
