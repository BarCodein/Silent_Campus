package org.quietcampus.app;

import org.quietcampus.api.InputFailure;
import org.quietcampus.core.InboxStore;
import org.quietcampus.core.SourceState;
import org.quietcampus.dingtalk.DingTalkInput;
import org.quietcampus.dingtalk.HistoryReader;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.PrivateMessageStore;
import org.quietcampus.storage.PrivateWorkspace;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** SyncService reads state, pulls one page and commits on a single worker, with sources in parallel. */
final class DingTalkInbox implements InboxStore, DingTalkInput.MetadataSink {
    private record Version(ItemKey key, long revision) {}
    private record Pending(SourceKey source, long generation, Map<Version, PrivateMessageStore.Facts> facts) {}

    private final ThreadLocal<Pending> page = new ThreadLocal<>();
    private final InboxStore inbox;
    private final PrivateMessageStore messages;
    private java.util.Set<SourceKey> authorized;

    synchronized void restrictChats(java.util.Set<SourceKey> active) {
        authorized = java.util.Set.copyOf(active);
    }

    DingTalkInbox(PrivateWorkspace db) {
        inbox = db.inbox();
        messages = new PrivateMessageStore(db);
    }

    @Override public SourceState state(SourceKey source) {
        // A cancellation may have skipped commit. A new pull cannot inherit those facts.
        page.remove();
        var previous = inbox.state(source);
        // Only DingTalk emits message facts. Other registered providers use the plain inbox transaction.
        if (!DingTalkInput.ID.equals(source.pluginId())) return previous;
        page.set(new Pending(source, previous.generation(), new HashMap<>()));
        return previous;
    }

    @Override public List<RawItem> items(SourceKey source) {
        return inbox.items(source);
    }

    @Override public void accept(ItemKey key, long revision, HistoryReader.Metadata metadata) throws InputFailure {
        var current = page.get();
        if (current == null || !current.source().equals(key.source()) || current.facts().size() >= 50
                || metadata.createdAt().toEpochMilli() > revision) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
        var details = new PrivateMessageStore.Facts(metadata.createdAt(), metadata.sentByMe(),
                metadata.mentionedMe(), metadata.senderAlias());
        if (current.facts().putIfAbsent(new Version(key, revision), details) != null) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
    }

    @Override public synchronized void commit(SourceKey source, SourceState next, List<RawItem> items) {
        var current = page.get();
        page.remove();
        if (authorized != null && DingTalkInput.ID.equals(source.pluginId()) && !authorized.contains(source)) {
            throw new java.util.concurrent.CancellationException("Conversation stopped");
        }
        if (items.isEmpty() || !DingTalkInput.ID.equals(source.pluginId())) {
            // Also handles the independent INVALID_DATA state after a rejected transaction.
            inbox.commit(source, next, items);
            return;
        }
        if (current == null || !source.equals(current.source()) || current.generation() + 1 != next.generation()
                || current.facts().size() != items.size()) throw new IllegalStateException("Unmatched message page");
        var batch = new ArrayList<PrivateMessageStore.Message>(items.size());
        for (var item : items) {
            var facts = current.facts().remove(new Version(item.key(), item.revision()));
            if (facts == null) throw new IllegalStateException("Missing message facts");
            batch.add(new PrivateMessageStore.Message(item, facts));
        }
        messages.commit(source, next, batch);
    }
}
