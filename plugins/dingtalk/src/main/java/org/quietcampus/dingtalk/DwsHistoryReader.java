package org.quietcampus.dingtalk;

import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.SourceKey;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Explicitly configured bridge. Not registered with ServiceLoader or used by the demo.
 * Real reads check the selected DWS account before and after the bounded history request.
 */
public final class DwsHistoryReader implements HistoryReader {
    @FunctionalInterface
    interface Runner {
        Reply run(DwsHistoryCommand command) throws InputFailure, InterruptedException;
    }

    record Reply(int exitCode, String output) {
        @Override public String toString() { return "Reply[exitCode=" + exitCode + "]"; }
    }

    private final Map<SourceKey, DwsBinding> bindings;
    private final Runner runner;
    private final int pageSize;
    private final boolean exactConversation;

    /** Read-only fallback for a confirmed direct conversation. Never used to start an event listener. */
    public static DwsHistoryReader oneDirectByConversation(Path executable, SourceKey source, DwsBinding binding) {
        return new DwsHistoryReader(Map.of(source, binding),
                new DwsProcess(executable, Duration.ofSeconds(15), 4 * 1024 * 1024), 1, true);
    }

    public DwsHistoryReader(Path executable, Map<SourceKey, DwsBinding> bindings) {
        this(executable, bindings, DingTalkInput.MAX_LIVE_PAGE);
    }

    public DwsHistoryReader(Path executable, Map<SourceKey, DwsBinding> bindings, int pageSize) {
        this(bindings, new DwsProcess(executable, Duration.ofSeconds(25), 4 * 1024 * 1024), pageSize);
    }

    DwsHistoryReader(Map<SourceKey, DwsBinding> bindings, Runner runner) {
        this(bindings, runner, DingTalkInput.MAX_LIVE_PAGE);
    }

    private DwsHistoryReader(Map<SourceKey, DwsBinding> bindings, Runner runner, int pageSize) {
        this(bindings, runner, pageSize, false);
    }

    private DwsHistoryReader(Map<SourceKey, DwsBinding> bindings, Runner runner, int pageSize, boolean exactConversation) {
        this.exactConversation = exactConversation;
        if (pageSize < 1 || pageSize > DingTalkInput.MAX_LIVE_PAGE) {
            throw new IllegalArgumentException("Invalid page size");
        }
        this.pageSize = pageSize;
        this.bindings = Map.copyOf(bindings);
        this.runner = Objects.requireNonNull(runner);
    }

    @Override
    public boolean requiresLiveAccount() {
        return runner instanceof DwsProcess;
    }

    @Override
    public Optional<String> bindingTag(SourceKey source) throws InputFailure {
        return Optional.of(resolve(source).tag(exactConversation));
    }

    private DwsBinding resolve(SourceKey source) throws InputFailure {
        var binding = bindings.get(source);
        if (binding == null || !DingTalkInput.ID.equals(source.pluginId())) throw HistoryWindow.invalid();
        return binding;
    }

    @Override
    public Batch read(Query query) throws InputFailure, InterruptedException {
        var source = query.source();
        var binding = resolve(source);
        if (Thread.interrupted()) throw new InterruptedException();
        var command = new DwsHistoryCommand(binding, query, pageSize, exactConversation);
        if (runner instanceof DwsProcess process) {
            process.verify(binding);
            var reply = process.run(command);
            process.verify(binding);
            return DwsHistoryDecoder.decodeVerified(reply, binding, query, pageSize);
        }
        var reply = runner.run(command);
        return DwsHistoryDecoder.decode(reply, binding, source);
    }
}
