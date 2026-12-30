package org.quietcampus.app;

import org.quietcampus.desktop.WorkspaceChats.Choice;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.dingtalk.DwsDirectory;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/** One short-lived listing per dialog. The directory verifies both identities again on confirmation. */
final class ChatDirectory {
    private record Ticket(long version, WorkspaceEnrollment.Directory remote, List<DwsDirectory.Option> options,
                          Instant expires) {}
    private final AtomicReference<Ticket> offer = new AtomicReference<>();
    private final AtomicLong epoch = new AtomicLong();
    private final Supplier<WorkspaceEnrollment.Directory> remote;
    private final Clock clock;
    final DwsBinding owner;

    ChatDirectory(Clock clock, DwsBinding owner, Supplier<WorkspaceEnrollment.Directory> remote) {
        this.owner = owner;
        this.clock = clock;
        this.remote = remote;
    }

    static ChatDirectory live(Path file, Clock clock, DwsBinding owner, Supplier<ChatScope> current) {
        return new ChatDirectory(clock, owner, () -> new WorkspaceEnrollment.Directory() {
            final DwsDirectory directory = DwsDirectory.open(file);
            public List<DwsDirectory.Option> load() throws Exception {
                return directory.additionsFor(owner, current.get().bindings().values());
            }
            public Map<UUID, DwsBinding> resolve(List<DwsDirectory.Option> options) throws Exception {
                try (directory) { return directory.resolve(options); }
            }
        });
    }

    void discard() {
        epoch.incrementAndGet();
        offer.set(null);
    }

    private static Choice choice(DwsDirectory.Option option) {
        return new Choice(option.id(), option.name(), option.kind() == DwsBinding.Kind.DIRECT);
    }

    long begin() {
        discard();
        return epoch.get();
    }

    List<Choice> load(long version) {
        try {
            if (version != epoch.get()) throw new IllegalStateException();
            var directory = remote.get();
            var rows = List.copyOf(directory.load());
            var ticket = new Ticket(version, directory, rows, clock.instant().plusSeconds(180));
            if (version != epoch.get() || !offer.compareAndSet(null, ticket)) throw new IllegalStateException();
            if (epoch.get() != version) {
                offer.compareAndSet(ticket, null);
                throw new IllegalStateException();
            }
            return rows.stream().map(ChatDirectory::choice).toList();
        } catch (Exception unavailable) {
            if (unavailable instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IllegalStateException("Directory unavailable");
        }
    }

    Map<UUID, DwsBinding> resolve(List<Choice> add) {
        var ticket = offer.getAndSet(null);
        if (add.isEmpty()) return Map.of();
        try {
            if (ticket == null || add.size() > 64 || !clock.instant().isBefore(ticket.expires())
                    || ticket.version() != epoch.get()) throw new IllegalArgumentException();
            var approved = add.stream().map(choice -> ticket.options().stream()
                    .filter(o -> choice(o).equals(choice)).findFirst().orElseThrow()).toList();
            var verified = ticket.remote().resolve(approved);
            if (ticket.version() != epoch.get() || !clock.instant().isBefore(ticket.expires())) {
                throw new IllegalStateException();
            }
            return Map.copyOf(verified);
        } catch (Exception unavailable) {
            if (unavailable instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IllegalStateException("Directory confirmation failed");
        }
    }
}
