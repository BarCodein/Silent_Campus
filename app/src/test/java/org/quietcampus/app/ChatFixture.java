package org.quietcampus.app;

import org.quietcampus.api.InputFailure;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.dingtalk.DwsDirectory;
import org.quietcampus.dingtalk.HistoryReader;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.spec.SecretKeySpec;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.quietcampus.dingtalk.HistoryReader.*;

/** Synthetic live-shaped session. No DWS executable, platform connection or foreground monitor. */
final class ChatFixture extends Clock implements WorkspaceEnrollment.Directory {
    static final SourceKey DIRECT = new SourceKey("dingtalk", "school", "direct-1");
    static final SourceKey GROUP = new SourceKey("dingtalk", "school", "group-2");
    static final DwsBinding PEER = new DwsBinding("org", "me", DwsBinding.Kind.DIRECT, "peer", "chat");
    static final DwsBinding CLASS = new DwsBinding("org", "me", DwsBinding.Kind.GROUP, "a", "a");
    final DwsDirectory.Option extra = new DwsDirectory.Option(UUID.randomUUID(), "实验讨论", DwsBinding.Kind.GROUP);
    final Path root;
    final List<Message> rows = new CopyOnWriteArrayList<>();
    final Map<SourceKey, Query> queries = new ConcurrentHashMap<>();
    final AtomicInteger loads = new AtomicInteger();
    final PersonalVault.Profile profile;
    volatile DwsBinding resolved = new DwsBinding("org", "me", DwsBinding.Kind.GROUP, "b", "b");
    volatile Instant now = Instant.parse("2026-12-30T15:58:00Z");
    volatile InputFailure.Reason unavailable;
    HistoryReader reader = this::read;

    ChatFixture(Path root) {
        this.root = root;
        profile = new PersonalVault.Profile(new SecretKeySpec(new byte[32], "AES"), now.minusSeconds(3600),
                Map.of(DIRECT, PEER, GROUP, CLASS));
    }

    public Instant instant() { return now; }
    public ZoneId getZone() { return ZoneId.of("Asia/Shanghai"); }
    public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
    void advance(int seconds) { now = now.plusSeconds(seconds); }

    public List<DwsDirectory.Option> load() {
        loads.incrementAndGet();
        return List.of(extra);
    }

    public Map<UUID, DwsBinding> resolve(List<DwsDirectory.Option> selected) {
        if (!selected.equals(List.of(extra))) throw new IllegalArgumentException();
        return Map.of(extra.id(), resolved);
    }

    void add(SourceKey key, String id, String body, Boolean own) {
        var time = now.minusSeconds(3);
        rows.add(new Message(key, id, time, Optional.empty(), Type.TEXT, body,
                new Metadata(time, Optional.ofNullable(own), Optional.of(true), Optional.empty())));
    }

    Batch read(Query query) throws InputFailure {
        queries.put(query.source(), query);
        if (unavailable != null) throw new InputFailure(unavailable);
        return new Batch(query.source(), rows.stream().filter(row -> row.source().equals(query.source())
                && !row.createdAt().isBefore(query.fromInclusive()) && row.createdAt().isBefore(query.untilExclusive()))
                .toList(), Coverage.COMPLETE, Optional.empty());
    }

    PrivateWorkspace database() {
        return new PrivateWorkspace(root.resolve("private.qc"), profile.key());
    }

    PersonalHost host() {
        return host(new ChatTrace(Boolean.getBoolean("quietcampus.chatDiagnostics") ? System.err::println : null));
    }

    PersonalHost host(ChatTrace trace) {
        var db = database();
        var scope = ChatScope.read(db, profile);
        var inbox = new DingTalkInbox(db);
        var input = new ManagedChatInput(scope, ignored -> reader, this, inbox);
        var sync = PersonalSync.managed(input, inbox, this, null, null, new ChatDirectory(this, PEER, () -> this), trace);
        return new PersonalHost(db, root.resolve("state.db"), scope.bindings(), this, sync,
                receive -> { throw new AssertionError("Unexpected monitor"); });
    }
}
