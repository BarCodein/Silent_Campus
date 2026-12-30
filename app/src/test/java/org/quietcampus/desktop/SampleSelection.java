package org.quietcampus.desktop;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;

/** The acceptance test supplies its own reviewed sample without driving the OS file chooser. */
public final class SampleSelection {
    private SampleSelection() {}

    public static WorkspaceWindow.Handle study(WorkspaceHost host, Clock clock, Path folder) {
        var initial = new WorkspaceSnapshot(0, List.of(), List.of(), Map.of());
        return WorkspaceWindow.open(initial, clock, host, new WorkspaceTray.SystemIcon(),
                owner -> { throw new AssertionError("Unexpected backup"); },
                owner -> { throw new AssertionError("Unexpected extension"); }, owner -> folder);
    }

    public static WorkspaceWindow.Handle open(WorkspaceHost host, Clock clock, Path sample) {
        var initial = new WorkspaceSnapshot(0, List.of(), List.of(), Map.of());
        return WorkspaceWindow.open(initial, clock, host, new WorkspaceTray.SystemIcon(),
                owner -> { throw new AssertionError("Unexpected export"); }, owner -> sample);
    }
}
