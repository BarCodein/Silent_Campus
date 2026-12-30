package org.quietcampus.dingtalk;

import com.github.cliftonlabs.json_simple.JsonException;
import org.quietcampus.api.InputFailure;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.quietcampus.dingtalk.HistoryWindow.invalid;

/** One short-lived enrollment session. No message endpoint is available here. */
public final class DwsDirectory implements AutoCloseable {
    @FunctionalInterface
    interface Reader {
        DwsHistoryReader.Reply read(List<String> command) throws InputFailure, InterruptedException;
    }

    public record Option(UUID id, String name, DwsBinding.Kind kind) {
        @Override public String toString() { return "Option[kind=" + kind + "]"; }
    }

    private record Account(String organization, String user) {
        String selector() { return organization + ":" + user; }
        @Override public String toString() { return "Account[redacted]"; }
    }

    private record Entry(String name, String conversation, DwsBinding.Kind kind) {
        @Override public String toString() { return "Entry[kind=" + kind + "]"; }
    }

    private final Reader reader;
    private Map<UUID, Entry> choices = Map.of();
    private Account owner;
    private boolean closed;

    public static DwsDirectory open(Path executable) {
        return new DwsProcess(executable, Duration.ofSeconds(45), 8 * 1024 * 1024).directory();
    }

    DwsDirectory(Reader reader) {
        this.reader = reader;
    }

    /** Calling this method is the first remote operation. Only call after explicit UI consent. */
    public synchronized List<Option> load() throws InputFailure, InterruptedException {
        if (closed) throw invalid();
        choices = Map.of();
        owner = null;
        var account = account();
        var entries = directory(account);
        ensureCurrent(account);
        var index = new LinkedHashMap<UUID, Entry>();
        var options = new ArrayList<Option>();
        for (var entry : entries.values()) {
            var id = UUID.randomUUID();
            index.put(id, entry);
            options.add(new Option(id, entry.name(), entry.kind()));
        }
        choices = Map.copyOf(index);
        owner = account;
        return List.copyOf(options);
    }

    /** Refetch names and IDs before binding. A directory name alone never selects a conversation. */
    public synchronized Map<UUID, DwsBinding> resolve(List<Option> selected) throws InputFailure, InterruptedException {
        if (closed || owner == null || selected.isEmpty() || selected.size() > 64) throw invalid();
        var unique = new HashSet<UUID>();
        for (var option : selected) {
            var entry = choices.get(option.id());
            if (entry == null || !entry.name().equals(option.name()) || entry.kind() != option.kind()
                    || !unique.add(option.id())) throw invalid();
        }
        ensureCurrent(owner);
        var refreshed = directory(owner);
        var resolved = new HashMap<UUID, DwsBinding>();
        for (var option : selected) {
            var entry = choices.get(option.id());
            if (!entry.equals(refreshed.get(entry.conversation()))
                    || refreshed.values().stream().filter(e -> e.kind() == entry.kind()
                    && e.name().equals(entry.name())).count() != 1) throw invalid();
            String target = entry.kind() == DwsBinding.Kind.DIRECT ? verifyPeer(entry) : entry.conversation();
            try {
                resolved.put(option.id(), new DwsBinding(owner.organization(), owner.user(), entry.kind(),
                        target, entry.conversation()));
            } catch (IllegalArgumentException malformed) {
                throw invalid();
            }
        }
        ensureCurrent(owner);
        return Map.copyOf(resolved);
    }

    private String verifyPeer(Entry entry) throws InputFailure, InterruptedException {
        if (entry.name().startsWith("-")) throw invalid();
        var search = scoped(owner, "contact", "+search-user", "--query", entry.name());
        var page = object(search.get("data"));
        if (!Boolean.TRUE.equals(page.get("complete")) || !(page.get("users") instanceof List<?> users)
                || users.size() != 1) throw invalid();
        String peer = identifier(object(users.getFirst()).get("openDingTalkId"));
        var chat = scoped(owner, "chat", "+conversation-info", "--open-dingtalk-id", peer);
        var info = object(object(chat.get("result")).get("conversationInfo"));
        if (!Boolean.TRUE.equals(chat.get("success")) || !Boolean.TRUE.equals(info.get("singleChat"))
                || !entry.conversation().equals(info.get("openConversationId"))) throw invalid();
        return peer;
    }

    private Map<String, Entry> directory(Account account) throws InputFailure, InterruptedException {
        var items = new LinkedHashMap<String, Entry>();
        append(items, scoped(account, "chat", "+my-groups", "--page-all"), DwsBinding.Kind.GROUP);
        append(items, scoped(account, "chat", "+chat-list", "--types", "p2p", "--page-all"), DwsBinding.Kind.DIRECT);
        return items;
    }

    private static void append(Map<String, Entry> items, Map<?, ?> result, DwsBinding.Kind kind) throws InputFailure {
        boolean direct = kind == DwsBinding.Kind.DIRECT;
        if (!Boolean.TRUE.equals(result.get("complete"))
                || !(result.get(direct ? "chats" : "groups") instanceof List<?> rows)) throw invalid();
        for (var raw : rows) {
            var row = object(raw);
            var id = identifier(row.get(direct ? "openConversationId" : "conversationId"));
            if (!(row.get("name") instanceof String name) || name.isBlank() || name.length() > 256
                    || name.chars().anyMatch(Character::isISOControl)) throw invalid();
            var entry = new Entry(name, id, kind);
            var prior = items.putIfAbsent(id, entry);
            if (prior != null && !entry.equals(prior)) throw invalid();
        }
    }

    private Account account() throws InputFailure, InterruptedException {
        var auth = request(List.of("auth", "status", "--format", "json", "--timeout", "12"));
        if (!Boolean.TRUE.equals(auth.get("authenticated"))) throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        String organization = identifier(auth.get("corp_id"));
        String user = identifier(auth.get("user_id"));
        if (organization.contains(":") || user.contains(":")) throw invalid();
        return new Account(organization, user);
    }

    private void ensureCurrent(Account expected) throws InputFailure, InterruptedException {
        if (!account().equals(expected)) throw invalid();
    }

    private Map<?, ?> scoped(Account account, String... args) throws InputFailure, InterruptedException {
        var command = new ArrayList<>(List.of(args));
        command.addAll(List.of("--profile", account.selector(), "--format", "json", "--timeout", "15"));
        return request(List.copyOf(command));
    }

    private Map<?, ?> request(List<String> command) throws InputFailure, InterruptedException {
        if (Thread.interrupted()) throw new InterruptedException();
        var reply = reader.read(command);
        try {
            var root = DwsHistoryDecoder.parse(reply.output());
            DwsHistoryDecoder.checkErrors(root, reply.exitCode());
            return root;
        } catch (JsonException | RuntimeException malformed) {
            throw invalid();
        }
    }

    private static String identifier(Object value) throws InputFailure {
        if (!(value instanceof String id) || id.isBlank() || id.length() > 1024 || id.startsWith("-")
                || id.contains(",") || id.chars().anyMatch(c -> Character.isWhitespace(c)
                || Character.isISOControl(c))) throw invalid();
        return id;
    }

    private static Map<?, ?> object(Object value) throws InputFailure {
        if (value instanceof Map<?, ?> row) return row;
        throw invalid();
    }

    @Override public synchronized void close() {
        closed = true;
        owner = null;
        choices = Map.of();
    }
}
