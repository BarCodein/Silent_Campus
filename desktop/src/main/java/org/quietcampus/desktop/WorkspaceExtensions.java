package org.quietcampus.desktop;

import org.quietcampus.core.ActionJournal;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/** 每个离线工作区一个会话。宿主负责校验所选文件、绑定审阅结果、限制模拟动作及最终关闭。 */
public interface WorkspaceExtensions {
    record Review(String fileName, String sha256, long bytes) {
        public Review {
            requireLabel(fileName);
            if (fileName.contains("/") || fileName.contains("\\") || !sha256.matches("[0-9a-fA-F]{64}") || bytes < 0) {
                throw new IllegalArgumentException("Invalid file review");
            }
        }
        @Override public String toString() { return "Review[redacted]"; }
    }

    record Provider(String id, boolean input, boolean output, int items,
                    Optional<UUID> operationId, Optional<ActionJournal.Status> status) {
        public Provider {
            requireLabel(id);
            Objects.requireNonNull(operationId);
            Objects.requireNonNull(status);
            if ((!input && !output) || items < 0 || status.isPresent() && operationId.isEmpty()) {
                throw new IllegalArgumentException("Invalid provider");
            }
        }

        @Override public String toString() { return "Provider[redacted]"; }
    }

    record Snapshot(List<Provider> providers) {
        public Snapshot {
            providers = List.copyOf(providers);
            if (providers.stream().map(Provider::id).distinct().count() != providers.size()) {
                throw new IllegalArgumentException("Duplicate providers");
            }
        }
    }

    record Proposal(String pluginId, String action, String target, UUID operationId, Instant expiresAt) {
        public Proposal {
            requireLabel(pluginId);
            requireLabel(action);
            requireLabel(target);
            Objects.requireNonNull(operationId);
            Objects.requireNonNull(expiresAt);
        }

        @Override public String toString() { return "Proposal[redacted]"; }
    }

    private static void requireLabel(String text) {
        if (text.isBlank() || text.codePoints().anyMatch(c -> Character.isISOControl(c)
                || Character.getType(c) == Character.FORMAT || c == 0x2028 || c == 0x2029)) {
            throw new IllegalArgumentException("Invalid display text");
        }
    }

    /** 仅检查用户选择的单个文件，不执行其中的代码。 */
    CompletionStage<Review> inspect(Path jar);
    CompletionStage<Snapshot> openConfirmed(Review review);
    CompletionStage<Snapshot> snapshot();
    CompletionStage<Snapshot> sync();
    CompletionStage<Proposal> prepare(String pluginId);
    CompletionStage<Snapshot> executeConfirmed(Proposal proposal);
    CompletionStage<Snapshot> reconcile(String pluginId);
}
