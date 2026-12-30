package org.quietcampus.app;

import org.quietcampus.core.InboxStore;
import org.quietcampus.desktop.WorkspaceSnapshot;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Local opt-in only. Compare committed revisions, never count a replay as a new arrival. */
final class ChatTrace {
    enum Trigger { STARTUP, EVENT, TIMER, MANUAL, RECONNECT }

    private final Consumer<String> output;
    private final Map<SourceKey, Map<ItemKey, Long>> before = new HashMap<>();

    ChatTrace(Consumer<String> output) {
        this.output = output;
    }

    void start(SourceKey source, Trigger trigger, InboxStore inbox) {
        if (output == null) return;
        try {
            var versions = new HashMap<ItemKey, Long>();
            for (var item : inbox.items(source)) versions.put(item.key(), item.revision());
            before.put(source, versions);
            output.accept("CHAT_QUERY trigger=" + trigger);
        } catch (RuntimeException ignored) {
            before.remove(source);
        }
    }

    void discard(SourceKey source) {
        before.remove(source);
    }

    void finish(SourceKey source, Trigger trigger, WorkspaceSnapshot data) {
        var versions = before.remove(source);
        if (versions == null) return;
        for (var item : data.items()) {
            if (!item.key().source().equals(source)
                    || versions.getOrDefault(item.key(), -1L) >= item.revision()) continue;
            var flags = data.flags().get(item.key());
            if (flags == null) continue;
            var elapsed = flags.sentAt().filter(sent -> !sent.isAfter(item.observedAt()))
                    .map(sent -> Duration.between(sent, item.observedAt()).toMillis());
            output.accept("CHAT_CAPTURE trigger=" + trigger + " kind=" + (flags.privateChat() ? "DIRECT" : "GROUP")
                    + elapsed.map(ms -> " sentToCaptureMs=" + ms).orElse(""));
        }
    }
}
