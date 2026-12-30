package org.quietcampus.dingtalk;

import com.github.cliftonlabs.json_simple.JsonException;
import org.quietcampus.api.InputFailure;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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

    private record Entry(String name, String conversation, DwsBinding.Kind kind, String displayKey) {
        Entry(String name, String conversation, DwsBinding.Kind kind) {
            this(name, conversation, kind, Normalizer.normalize(name, Normalizer.Form.NFKC)
                    .replaceAll("\\p{Cf}", "").strip().toLowerCase(Locale.ROOT));
        }

        boolean uniqueIn(Collection<Entry> choices) {
            return choices.stream().filter(e -> e.kind == kind && e.displayKey.equals(displayKey))
                    .limit(2).count() == 1;
        }

        @Override public String toString() { return "Entry[kind=" + kind + "]"; }
    }

    private final Reader reader;
    private Map<UUID, Entry> choices = Map.of();
    private Account owner;
    private boolean directOnly;
    private boolean closed;

    public static DwsDirectory open(Path executable) {
        return new DwsProcess(executable, Duration.ofSeconds(45), 8 * 1024 * 1024).directory();
    }

    DwsDirectory(Reader reader) {
        this.reader = reader;
    }

    /** Calling this method is the first remote operation. Only call after explicit UI consent. */
    public synchronized List<Option> load() throws InputFailure, InterruptedException {
        return load(null, false, java.util.Set.of());
    }

    /** Restrict the directory and the confirmation read to private chats in the enrolled account. */
    public synchronized List<Option> loadDirectFor(DwsBinding enrolled) throws InputFailure, InterruptedException {
        return load(new Account(enrolled.organizationId(), enrolled.userId()), true, java.util.Set.of());
    }

    /** Re-check the account before reading either directory. Keep hidden rows for ambiguity checks. */
    public synchronized List<Option> additionsFor(DwsBinding owner, Collection<DwsBinding> active)
            throws InputFailure, InterruptedException {
        var excluded = new HashSet<String>();
        for (var row : active) {
            if (!row.userId().equals(owner.userId()) || !row.organizationId().equals(owner.organizationId())) {
                throw invalid();
            }
            excluded.add(row.conversationId());
        }
        return load(new Account(owner.organizationId(), owner.userId()), false, excluded);
    }

    private List<Option> load(Account expected, boolean directOnly, java.util.Set<String> excluded)
            throws InputFailure, InterruptedException {
        if (closed) throw invalid();
        choices = Map.of();
        owner = null;
        var account = account();
        this.directOnly = directOnly;
        if (expected != null && !expected.equals(account)) throw invalid();
        var entries = directory(account);
        ensureCurrent(account);
        var index = new LinkedHashMap<UUID, Entry>();
        var options = new ArrayList<Option>();
        for (var entry : entries.values()) {
            var id = UUID.randomUUID();
            index.put(id, entry);
            if (excluded.contains(entry.conversation())) continue;
            options.add(new Option(id, entry.name(), entry.kind()));
        }
        choices = Map.copyOf(index);
        owner = account;
        return List.copyOf(options);
    }

    /** Refetch names and IDs before binding. A directory name alone never selects a conversation. */
    public synchronized Map<UUID, DwsBinding> resolve(List<Option> selected) throws InputFailure, InterruptedException {
        if (closed || owner == null || selected.isEmpty() || selected.size() > 64) throw invalid();
        selected = List.copyOf(selected);
        var unique = new HashSet<UUID>();
        for (var option : selected) {
            var entry = choices.get(option.id());
            if (entry == null || !entry.name().equals(option.name()) || entry.kind() != option.kind()
                    || !unique.add(option.id()) || !entry.uniqueIn(choices.values())) throw invalid();
        }
        ensureCurrent(owner);
        var refreshed = directory(owner);
        for (var option : selected) {
            var entry = choices.get(option.id());
            if (!entry.equals(refreshed.get(entry.conversation()))
                    || !entry.uniqueIn(refreshed.values())) throw invalid();
        }
        var resolved = new HashMap<UUID, DwsBinding>();
        for (var option : selected) {
            var entry = choices.get(option.id());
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
        var page = checked(search.get("data"), owner);
        var users = completeRows(page, "users");
        if (users.size() != 1) throw invalid();
        String peer = identifier(checked(users.getFirst(), owner).get("openDingTalkId"));
        var chat = scoped(owner, "chat", "+conversation-info", "--open-dingtalk-id", peer);
        var info = checked(checked(chat.get("result"), owner).get("conversationInfo"), owner);
        if (!Boolean.TRUE.equals(chat.get("success")) || !Boolean.TRUE.equals(info.get("singleChat"))
                || !entry.conversation().equals(info.get("openConversationId"))) throw invalid();
        return peer;
    }

    private Map<String, Entry> directory(Account account) throws InputFailure, InterruptedException {
        var items = new LinkedHashMap<String, Entry>();
        if (!directOnly) {
            append(items, account, scoped(account, "chat", "+my-groups", "--page-all"), DwsBinding.Kind.GROUP);
        }
        append(items, account, scoped(account, "chat", "+chat-list", "--types", "p2p", "--page-all"),
                DwsBinding.Kind.DIRECT);
        return items;
    }

    private static List<?> completeRows(Map<?, ?> result, String field) throws InputFailure {
        if (!Boolean.TRUE.equals(result.get("complete"))
                || !(result.get(field) instanceof List<?> rows)
                || result.containsKey("count") && (!(result.get("count") instanceof BigDecimal count)
                || count.compareTo(BigDecimal.valueOf(rows.size())) != 0)) throw invalid();
        return rows;
    }

    private static void append(Map<String, Entry> items, Account account, Map<?, ?> result, DwsBinding.Kind kind)
            throws InputFailure {
        boolean direct = kind == DwsBinding.Kind.DIRECT;
        for (var raw : completeRows(result, direct ? "chats" : "groups")) {
            var row = checked(raw, account);
            var id = identifier(row.get(direct ? "openConversationId" : "conversationId"));
            if (!(row.get("name") instanceof String name) || name.isBlank() || name.length() > 256
                    || !StandardCharsets.UTF_8.newEncoder().canEncode(name)
                    || name.chars().anyMatch(Character::isISOControl)
                    || row.containsKey("singleChat") && !Boolean.valueOf(direct).equals(row.get("singleChat"))
                    || row.containsKey("conversationId") && !id.equals(row.get("conversationId"))
                    || row.containsKey("openConversationId") && !id.equals(row.get("openConversationId"))) throw invalid();
            var entry = new Entry(name, id, kind);
            if (entry.displayKey().isBlank()) throw invalid();
            var prior = items.putIfAbsent(id, entry);
            if (prior != null && !entry.equals(prior)) throw invalid();
        }
    }

    private Account account() throws InputFailure, InterruptedException {
        var auth = request(List.of("auth", "status", "--format", "json", "--timeout", "12"));
        if (!Boolean.TRUE.equals(auth.get("authenticated"))) throw invalid();
        String organization = identifier(auth.get("corp_id"));
        String user = identifier(auth.get("user_id"));
        if (organization.contains(":") || user.contains(":")) throw invalid();
        DwsHistoryDecoder.checkAccount(auth, organization, user);
        return new Account(organization, user);
    }

    private void ensureCurrent(Account expected) throws InputFailure, InterruptedException {
        if (!account().equals(expected)) throw invalid();
    }

    private Map<?, ?> scoped(Account account, String... args) throws InputFailure, InterruptedException {
        var command = new ArrayList<>(List.of(args));
        command.addAll(List.of("--profile", account.selector(), "--format", "json", "--timeout", "15"));
        var response = request(List.copyOf(command));
        // DWS can report a completed p2p listing without a known pagination scheme. It is a
        // list of candidates only. Resolution still requires a unique peer and reverse lookup.
        boolean candidates = "+chat-list".equals(args[1]) && Boolean.FALSE.equals(response.get("paginationKnown"))
                && Boolean.TRUE.equals(response.get("complete")) && Boolean.FALSE.equals(response.get("hasMore"))
                && Boolean.FALSE.equals(response.get("truncated")) && response.containsKey("count")
                && response.get("chats") instanceof List<?>;
        var root = checked(response, account, candidates);
        if (root.containsKey("user_id") && !account.user().equals(root.get("user_id"))) throw invalid();
        return root;
    }

    private Map<?, ?> request(List<String> command) throws InputFailure, InterruptedException {
        if (Thread.interrupted()) throw new InterruptedException();
        var reply = reader.read(command);
        if (Thread.interrupted()) throw new InterruptedException();
        try {
            if (reply.exitCode() != 0 && reply.output().isBlank()) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            var root = DwsHistoryDecoder.parse(reply.output());
            DwsHistoryDecoder.checkErrors(root, reply.exitCode());
            return root;
        } catch (JsonException | RuntimeException malformed) {
            throw invalid();
        }
    }

    private static String identifier(Object value) throws InputFailure {
        if (!(value instanceof String id) || id.isBlank() || id.length() > 1024 || id.startsWith("-")
                || !StandardCharsets.UTF_8.newEncoder().canEncode(id)
                || id.contains(",") || id.chars().anyMatch(c -> Character.isWhitespace(c)
                || Character.isISOControl(c))) throw invalid();
        return id;
    }

    private static Map<?, ?> checked(Object value, Account account) throws InputFailure {
        return checked(value, account, false);
    }

    private static Map<?, ?> checked(Object value, Account account, boolean candidates) throws InputFailure {
        if (!(value instanceof Map<?, ?> row)) throw invalid();
        DwsHistoryDecoder.checkErrors(row, 0);
        DwsHistoryDecoder.checkAccount(row, account.organization(), account.user());
        if (row.containsKey("hasMore") && !Boolean.FALSE.equals(row.get("hasMore"))
                || row.containsKey("complete") && !Boolean.TRUE.equals(row.get("complete"))
                || !candidates && row.containsKey("paginationKnown") && !Boolean.TRUE.equals(row.get("paginationKnown"))
                || row.get("nextPageToken") != null && !"".equals(row.get("nextPageToken"))) throw invalid();
        return row;
    }

    @Override public synchronized void close() {
        closed = true;
        owner = null;
        choices = Map.of();
    }
}
