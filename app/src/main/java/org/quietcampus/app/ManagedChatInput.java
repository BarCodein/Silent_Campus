package org.quietcampus.app;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.dingtalk.DingTalkInput;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.dingtalk.HistoryReader;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/** One consent floor per conversation. Other conversations and teaching inputs keep their running readers. */
final class ManagedChatInput implements PullInput {
    private final Function<Map<SourceKey, DwsBinding>, HistoryReader> readers;
    private final Clock clock;
    private final DingTalkInbox inbox;
    private volatile ChatScope scope;

    ManagedChatInput(ChatScope initial, Function<Map<SourceKey, DwsBinding>, HistoryReader> readers,
                     Clock clock, DingTalkInbox inbox) {
        this.readers = readers;
        this.clock = clock;
        this.inbox = inbox;
        replace(initial, () -> {});
    }

    public String id() { return DingTalkInput.ID; }
    public int apiMajor() { return 1; }
    public Origin origin() { return Origin.LIVE; }
    ChatScope scope() { return scope; }

    void replace(ChatScope next, Runnable save) {
        // Serialize consent and page commits, never hold the lock while waiting for a network call.
        synchronized (inbox) {
            save.run();
            scope = next;
            inbox.restrictChats(next.entries().keySet());
        }
    }

    public Page pull(SourceKey key, Optional<String> cursor) throws InputFailure, InterruptedException {
        var entry = scope.entries().get(key);
        if (entry == null) throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        var reader = readers.apply(Map.of(key, entry.binding()));
        var input = new DingTalkInput(reader, Set.of(key), clock, Origin.LIVE, entry.since(), inbox);
        var page = input.pull(key, cursor);
        if (!entry.equals(scope.entries().get(key))) throw new InterruptedException();
        return page;
    }
}
