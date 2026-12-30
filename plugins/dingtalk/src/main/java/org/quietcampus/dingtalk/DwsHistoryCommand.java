package org.quietcampus.dingtalk;

import org.quietcampus.api.InputFailure;

import java.util.ArrayList;
import java.util.List;

/** Only the history subcommand is representable. No shell interpolation, output path or download. */
final class DwsHistoryCommand {
    private final List<String> arguments;

    DwsHistoryCommand(DwsBinding binding, HistoryReader.Query query) throws InputFailure {
        this(binding, query, 50);
    }

    DwsHistoryCommand(DwsBinding binding, HistoryReader.Query query, int pageSize) throws InputFailure {
        if (pageSize < 1 || pageSize > 50) throw new IllegalArgumentException("Invalid history page size");
        if (!query.fromInclusive().isBefore(query.untilExclusive())) throw HistoryWindow.invalid();
        String selector = binding.kind() == DwsBinding.Kind.GROUP ? "--group" : "--open-dingtalk-id";
        var parts = new ArrayList<>(List.of("chat", "+chat-messages",
                "--profile", binding.organizationId() + ":" + binding.userId(),
                selector, binding.targetId(), "--start", query.fromInclusive().toString(),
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
