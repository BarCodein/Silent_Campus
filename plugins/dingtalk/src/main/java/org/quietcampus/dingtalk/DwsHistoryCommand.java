package org.quietcampus.dingtalk;

import org.quietcampus.api.InputFailure;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Only the history subcommand is representable. No shell interpolation, output path or download. */
final class DwsHistoryCommand {
    private final List<String> arguments;

    DwsHistoryCommand(DwsBinding binding, HistoryReader.Query query) throws InputFailure {
        this(binding, query, DingTalkInput.MAX_LIVE_PAGE);
    }

    DwsHistoryCommand(DwsBinding binding, HistoryReader.Query query, int pageSize) throws InputFailure {
        this(binding, query, pageSize, false);
    }

    DwsHistoryCommand(DwsBinding binding, HistoryReader.Query query, int pageSize, boolean exactConversation)
            throws InputFailure {
        if (pageSize < 1 || pageSize > DingTalkInput.MAX_LIVE_PAGE) {
            throw new IllegalArgumentException("Invalid history page size");
        }
        var span = Duration.between(query.fromInclusive(), query.untilExclusive());
        if (!span.isPositive() || span.compareTo(Duration.ofDays(1)) > 0) throw HistoryWindow.invalid();
        String selector = binding.kind() == DwsBinding.Kind.GROUP ? "--group" : "--open-dingtalk-id";
        if (exactConversation && (pageSize != 1 || binding.kind() != DwsBinding.Kind.DIRECT
                || !binding.conversationId().startsWith("cid"))) throw HistoryWindow.invalid();
        var parts = new ArrayList<>(List.of("chat", "+chat-messages",
                "--profile", binding.organizationId() + ":" + binding.userId(),
                exactConversation ? "--open-conversation-id" : selector,
                exactConversation ? binding.conversationId() : binding.targetId(),
                "--start", query.fromInclusive().toString(),
                "--end", query.untilExclusive().toString(), "--order", "desc", "--limit", Integer.toString(pageSize),
                "--no-reactions", "--format", "json", "--timeout", "15"));
        if (query.pageToken().isPresent()) {
            String token = query.pageToken().get();
            HistoryWindow.validateToken(token);
            parts.add("--page-token=" + token);
        }
        arguments = List.copyOf(parts);
    }

    List<String> arguments() { return arguments; }

    @Override
    public String toString() { return "DwsHistoryCommand[redacted]"; }
}
