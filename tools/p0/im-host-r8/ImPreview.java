package org.quietcampus.app;

import org.quietcampus.core.MessageDecision;
import org.quietcampus.core.SourceState;
import org.quietcampus.desktop.FocusStats;
import org.quietcampus.desktop.MessageFlags;
import org.quietcampus.desktop.SourceActivity;
import org.quietcampus.desktop.WorkspaceCommand;
import org.quietcampus.desktop.WorkspaceHost;
import org.quietcampus.desktop.WorkspaceSettings;
import org.quietcampus.desktop.WorkspaceSnapshot;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.SqliteReminderStore;
import org.quietcampus.storage.SqliteInboxStore;
import org.quietcampus.storage.SqliteTaskRepository;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import static org.quietcampus.app.ImEvent.*;

/** 本对象只接受合成输入。不给主应用注册新来源，不写正式消息库。 */
final class ImPreview implements WorkspaceHost {
    private final Clock clock;
    private final PersonalReminders reminders;
    private final SqliteInboxStore inbox;
    private final Map<SourceKey, SourceState> states = new HashMap<>();
    private final Map<SourceKey, SourceActivity> activity = new HashMap<>();
    private final Map<SourceKey, Long> sessions = new HashMap<>();
    private final Map<ItemKey, RawItem> items = new LinkedHashMap<>();
    private final Map<ItemKey, MessageFlags> flags = new HashMap<>();
    private final ImGate gate;
    private boolean closed;
    private long revision;
    private int receipts;

    ImPreview(Path scratch, Clock clock) {
        this(scratch, clock, Channel.UIA);
    }

    ImPreview(Path scratch, Clock clock, Channel channel) {
        this.clock = clock;
        var synthetic = scratch.resolve("synthetic.db");
        inbox = new SqliteInboxStore(synthetic);
        reminders = new PersonalReminders(new SqliteReminderStore(scratch.resolve("alerts.db"), clock),
                clock, new SqliteTaskRepository(synthetic));
        gate = new ImGate(ImRun.scope(channel), this::recordAlert);
        for (App app : App.values()) {
            states.put(source(app), SourceState.initial());
            activity.put(source(app), new SourceActivity(false, false, false));
        }
    }

    private static SourceKey source(App app) {
        return new SourceKey(app == App.QQ ? "synthetic.qq" : "synthetic.weixin", "demo", "approved");
    }

    static ItemKey key(ImEvent input) {
        return new ItemKey(source(input.platform()), input.channel() + "-" + input.session() + "-" + input.id());
    }

    private void recordAlert(ImEvent input) {
        var key = key(input);
        var row = new RawItem(key, 1, RawItem.Kind.MESSAGE, "离线测试 · 新消息", "",
                clock.instant(), Optional.empty(), RawItem.Progress.UNKNOWN);
        var source = key.source();
        var next = new SourceState(inbox.state(source).generation() + 1, Optional.empty(),
                SourceState.Status.CURRENT, Optional.of(clock.instant()));
        inbox.commit(source, next, java.util.List.of(row));
        // 和工作区一样，按库内首次采集时刻排入提醒。重放时间不能替换 planned。
        items.put(key, inbox.items(source).stream().filter(i -> i.key().equals(key)).findFirst().orElseThrow());
        flags.put(key, new MessageFlags(input.kind() == Kind.DIRECT, false, false,
                MessageDecision.Delivery.URGENT, MessageFlags.CardHint.NONE, true, Optional.empty()));
    }

    synchronized ImGate.Result receive(ImEvent input) {
        if (closed) return ImGate.Result.CLOSED;
        var source = source(input.platform());
        if (activity.get(source).paused()) return ImGate.Result.CLOSED;
        var outcome = gate.receive(input);
        boolean expired = false;
        switch (outcome) {
            case GAP, REVOKED, CLOSED -> {
                expired = true;
                states.put(source, new SourceState(revision, Optional.empty(), SourceState.Status.UNAVAILABLE,
                        states.get(source).lastSuccess()));
                activity.put(source, new SourceActivity(outcome != ImGate.Result.GAP, false, false));
            }
            case ALERT, BASELINE -> {
                if (outcome == ImGate.Result.BASELINE) {
                    Long previous = sessions.put(source, input.session());
                    expired = previous != null && previous != input.session();
                }
                states.put(source, new SourceState(revision, Optional.empty(),
                        SourceState.Status.CURRENT, Optional.of(clock.instant())));
            }
            case SUPPRESSED, SEEN -> {
                if (input.event() == Event.REMOVE) {
                    flags.remove(key(input));
                    if (items.remove(key(input)) != null) snapshot();
                }
            }
            default -> { }
        }
        // 在同一把锁内撤销旧租约，不能等到下一次窗口刷新。
        if (expired) {
            flags.keySet().removeIf(k -> k.source().equals(source));
            if (items.keySet().removeIf(k -> k.source().equals(source))) snapshot();
        }
        return outcome;
    }

    synchronized WorkspaceSnapshot snapshot() {
        if (closed) throw new IllegalStateException("Closed preview");
        var view = new WorkspaceSnapshot(++revision, new ArrayList<>(items.values()), java.util.List.of(),
                states, WorkspaceSettings.defaults(), FocusStats.empty(), activity, flags);
        reminders.reconcile(view, item -> true);
        return view;
    }

    synchronized void deliver(PersonalReminders.Sink sink) {
        if (!closed) reminders.deliver(sink, true);
    }

    @Override public Set<WorkspaceCommand.Kind> capabilities() {
        return Set.of(WorkspaceCommand.Kind.REMINDER);
    }

    @Override public synchronized CompletionStage<WorkspaceSnapshot> execute(WorkspaceCommand command) {
        if (closed || !(command instanceof WorkspaceCommand.Reminder receipt)) {
            return CompletableFuture.failedFuture(new IllegalStateException("Inactive receipt"));
        }
        reminders.reply(receipt);
        receipts++;
        return CompletableFuture.completedFuture(snapshot());
    }

    synchronized int receipts() { return receipts; }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        gate.close();
        reminders.release();
        items.clear();
        flags.clear();
    }
}
