package org.quietcampus.app;

import com.google.gson.Gson;
import org.quietcampus.desktop.WorkspaceChats;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.PrivateWorkspace;

import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** An empty saved selection explicitly revokes all conversations. Only absence means legacy enrollment. */
record ChatScope(Map<SourceKey, ChatScope.Entry> entries) {
    static final String KEY = "dingtalk.selection.v1";
    private static final Gson JSON = new Gson();
    record Entry(DwsBinding binding, long sinceMillis) {
        Entry {
            if (binding == null || sinceMillis < 0) throw new IllegalArgumentException("Invalid enrollment");
        }
        Instant since() { return Instant.ofEpochMilli(sinceMillis); }
        @Override public String toString() { return "Entry[private]"; }
    }

    ChatScope {
        entries = Map.copyOf(entries);
        if (entries.size() > 64) throw new IllegalArgumentException("Conversation limit");
        var ids = new HashSet<String>();
        for (var row : entries.entrySet()) {
            var key = row.getKey();
            if (!"dingtalk".equals(key.pluginId()) || !"school".equals(key.account())
                    || !key.scope().matches("[a-z][a-z0-9-]{0,42}") || !ids.add(row.getValue().binding().conversationId())) {
                throw new IllegalArgumentException("Invalid selection");
            }
        }
    }

    @Override public String toString() { return "ChatScope[size=" + entries.size() + "]"; }

    static ChatScope read(PrivateWorkspace db, PersonalVault.Profile profile) {
        var rows = new HashMap<SourceKey, Entry>();
        var saved = db.metadata(KEY);
        if (saved.isEmpty()) {
            profile.bindings().forEach((k, v) -> rows.put(k, new Entry(v, profile.since().toEpochMilli())));
        } else {
            try {
                for (var row : JSON.fromJson(saved.get(), Stored[].class)) {
                    var key = new SourceKey("dingtalk", "school", row.scope);
                    if (rows.putIfAbsent(key, row.entry) != null) throw new IllegalArgumentException();
                }
            } catch (RuntimeException corrupt) {
                throw new IllegalStateException("Invalid private conversation selection");
            }
        }
        return new ChatScope(rows).checked(profile.bindings().values().iterator().next());
    }

    private record Stored(String scope, Entry entry) {}

    String encode() {
        return JSON.toJson(entries.entrySet().stream().map(e -> new Stored(e.getKey().scope(), e.getValue()))
                .toArray(Stored[]::new));
    }

    private ChatScope checked(DwsBinding owner) {
        for (var entry : entries.values()) {
            var b = entry.binding();
            if (!b.organizationId().equals(owner.organizationId()) || !b.userId().equals(owner.userId())) {
                throw new IllegalArgumentException("Account changed");
            }
        }
        return this;
    }

    Map<SourceKey, DwsBinding> bindings() {
        var result = new HashMap<SourceKey, DwsBinding>();
        entries.forEach((key, entry) -> result.put(key, entry.binding()));
        return Map.copyOf(result);
    }

    record Change(ChatScope next, Map<SourceKey, String> names) {
        @Override public String toString() { return "Change[private]"; }
    }

    Change change(DwsBinding owner, Set<SourceKey> stop, List<WorkspaceChats.Choice> add,
                  Map<UUID, DwsBinding> verified, Instant now) {
        if (!entries.keySet().containsAll(stop) || add.size() != verified.size()
                || add.isEmpty() && stop.isEmpty()) throw new IllegalArgumentException("Invalid change");
        var next = new HashMap<>(entries);
        var names = new HashMap<SourceKey, String>();
        stop.forEach(next::remove);
        for (var choice : add) {
            var binding = verified.get(choice.id());
            if (binding == null || choice.direct() != (binding.kind() == DwsBinding.Kind.DIRECT)
                    || entries.values().stream().anyMatch(e -> e.binding().conversationId().equals(binding.conversationId()))) {
                throw new IllegalArgumentException("Invalid conversation");
            }
            // Never reuse a stopped alias, its page cursor or its original consent time.
            var key = new SourceKey("dingtalk", "school", "chat-" + UUID.randomUUID());
            names.put(key, choice.name().strip());
            next.put(key, new Entry(binding, now.toEpochMilli()));
        }
        return new Change(new ChatScope(next).checked(owner), Map.copyOf(names));
    }
}
