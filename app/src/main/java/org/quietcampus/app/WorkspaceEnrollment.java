package org.quietcampus.app;

import org.quietcampus.core.LocalGroups;
import org.quietcampus.desktop.WorkspaceSetup;
import org.quietcampus.dingtalk.DingTalkInput;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.dingtalk.DwsDirectory;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** Directory callbacks are invoked on background threads only after the corresponding consent. */
final class WorkspaceEnrollment implements WorkspaceSetup.Directory {
    interface Directory {
        List<DwsDirectory.Option> load() throws Exception;
        Map<UUID, DwsBinding> resolve(List<DwsDirectory.Option> selection) throws Exception;
    }

    private final PersonalVault vault;
    private final Clock clock;
    private final Directory directory;
    private Map<String, DwsDirectory.Option> current = Map.of();

    WorkspaceEnrollment(PersonalVault vault, Clock clock, Directory directory) {
        this.vault = vault;
        this.clock = clock;
        this.directory = directory;
    }

    static boolean run(PersonalVault vault, Clock clock) throws Exception {
        try (var remote = DwsDirectory.open(DwsLocation.executable())) {
            var enrollment = new WorkspaceEnrollment(vault, clock, new Directory() {
                @Override public List<DwsDirectory.Option> load() throws Exception { return remote.load(); }

                @Override public Map<UUID, DwsBinding> resolve(List<DwsDirectory.Option> rows) throws Exception {
                    return remote.resolve(rows);
                }
            });
            var dialog = WorkspaceSetup.open(enrollment);
            try {
                return dialog.get();
            } catch (InterruptedException shutdown) {
                if (!dialog.cancel(false)) dialog.join();
                Thread.currentThread().interrupt();
                throw shutdown;
            }
        }
    }

    private void requireNew() throws Exception {
        if (Thread.interrupted()) throw new InterruptedException();
        if (vault.load().isPresent()) throw new IllegalStateException("Profile already exists");
    }

    private static WorkspaceSetup.Choice choice(DwsDirectory.Option option) {
        return new WorkspaceSetup.Choice(option.id().toString(), option.name(), option.kind() == DwsBinding.Kind.DIRECT);
    }

    @Override public synchronized CompletionStage<List<WorkspaceSetup.Choice>> load() {
        current = Map.of();
        try {
            requireNew();
            var next = new LinkedHashMap<String, DwsDirectory.Option>();
            for (var row : directory.load()) {
                if (next.put(row.id().toString(), row) != null) throw new IllegalArgumentException();
            }
            var display = next.values().stream().map(WorkspaceEnrollment::choice).toList();
            current = Map.copyOf(next);
            return CompletableFuture.completedStage(display);
        } catch (Exception failure) {
            return failed(failure);
        }
    }

    @Override public synchronized CompletionStage<Void> create(List<WorkspaceSetup.Choice> selected) {
        try {
            requireNew();
            var rows = List.copyOf(selected);
            if (rows.isEmpty() || rows.size() > 64 || rows.stream().map(WorkspaceSetup.Choice::id)
                    .distinct().count() != rows.size()) throw new IllegalArgumentException();
            var approved = new ArrayList<DwsDirectory.Option>();
            for (var row : rows) {
                var option = current.get(row.id());
                if (option == null || !row.equals(choice(option))) throw new IllegalArgumentException();
                approved.add(option);
            }
            var resolved = directory.resolve(List.copyOf(approved));
            if (resolved.size() != approved.size()) throw new IllegalArgumentException();
            var labels = new LocalGroups();
            var targets = new HashMap<SourceKey, DwsBinding>();
            int index = 0;
            for (var option : approved) {
                var binding = resolved.get(option.id());
                if (binding == null || binding.kind() != option.kind()) throw new IllegalArgumentException();
                String prefix = option.kind() == DwsBinding.Kind.DIRECT ? "direct-" : "group-";
                var key = new SourceKey(DingTalkInput.ID, "school", prefix + ++index);
                targets.put(key, binding);
                String name = option.name().strip();
                if (!name.isEmpty() && name.length() <= 128) {
                    labels.assign(key, Optional.empty(), new LocalGroups.Labels(false, false, Optional.of(name)));
                }
            }
            requireNew();
            vault.enroll(clock.instant(), targets, Optional.of(labels.exportState()));
            current = Map.of();
            return CompletableFuture.completedStage(null);
        } catch (Exception failure) {
            return failed(failure);
        }
    }

    private static <T> CompletionStage<T> failed(Exception failure) {
        if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
        return CompletableFuture.failedStage(new IllegalStateException("Enrollment not confirmed"));
    }
}
