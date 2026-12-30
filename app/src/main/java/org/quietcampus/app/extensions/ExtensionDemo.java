package org.quietcampus.app.extensions;

import javafx.application.Platform;
import org.quietcampus.api.ActionOutput;
import org.quietcampus.core.ActionCommands;
import org.quietcampus.core.ActionJournal;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncService;
import org.quietcampus.core.TaskStore;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.PrivateActionJournal;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.SecretKey;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.quietcampus.api.CampusPlugin.Origin.DEMO;
import static org.quietcampus.app.extensions.DemoBundle.*;

/** 桌面离线课程示例。在后台串行调用。文件加载与单项操作分别需要用户确认。 */
public final class ExtensionDemo implements AutoCloseable {
    static final String ACTION = "offline.archive";
    private static final String TARGET = "material-1";

    /** 仅用于显示和随后复核。绝不根据历史目录或上次选择自动加载。 */
    public static final class Review {
        private final Path file;
        private final String sha256;
        private final long bytes;
        private boolean consumed;

        private Review(Path file) {
            this.file = file;
            byte[] content = read(file);
            sha256 = digest(content);
            bytes = content.length;
        }

        private synchronized byte[] consume() {
            if (consumed) throw new SecurityException("Select and review the sample again");
            consumed = true;
            byte[] content = read(file);
            if (!digest(content).equals(sha256)) throw new SecurityException("Sample changed since review");
            return content;
        }

        public String fileName() { return file.getFileName().toString(); }
        public String sha256() { return sha256; }
        public long bytes() { return bytes; }

        @Override public String toString() { return "Review[bytes=" + bytes + "]"; }
    }

    public record Snapshot(List<Provider> providers) {
        public Snapshot {
            providers = List.copyOf(providers);
        }
    }

    public record Provider(String id, boolean input, boolean output, int items,
                           Optional<UUID> operationId, Optional<ActionJournal.Status> status) {
        @Override public String toString() {
            return "Provider[id=" + id + ", items=" + items + ", status=" + status + "]";
        }
    }

    public record Proposal(String pluginId, String action, String target, UUID operationId, Instant expiresAt) {
        @Override public String toString() { return "Proposal[redacted]"; }
    }

    private record Selection(Proposal proposal, TaskStore.Snapshot expected) {}

    private final DemoBundle bundle;
    private final Clock clock;
    private final PrivateWorkspace db;
    private final PrivateActionJournal journal;
    private final ActionCommands commands;
    private Selection selected;
    private boolean closed;

    public static Review inspect(Path jar) {
        background();
        return new Review(local(jar));
    }

    /** 仅在 UI 告知会执行本机代码、用户明确确认该已审核文件后调用。须使用独立合成目录和密钥。 */
    public static ExtensionDemo openConfirmed(Review review, Path demoDirectory, SecretKey demoKey, Clock clock) {
        background();
        Objects.requireNonNull(clock);
        Objects.requireNonNull(demoKey);
        byte[] bytes = review.consume();
        var bundle = new DemoBundle(bytes, demoDirectory, demoKey);
        try {
            return new ExtensionDemo(bundle, clock);
        } catch (RuntimeException | Error failure) {
            bundle.close();
            throw failure;
        }
    }

    private ExtensionDemo(DemoBundle bundle, Clock clock) {
        this.bundle = bundle;
        this.clock = clock;
        db = bundle.workspace();
        journal = new PrivateActionJournal(db);
        commands = new ActionCommands(bundle.catalog(), db.tasks(), journal, clock,
                Map.of(course(OUTPUT), Set.of(ACTION), course(BOTH), Set.of(ACTION)),
                new DemoReceipts(bundle.catalog(), clock));
    }

    public synchronized Snapshot snapshot() {
        checkOpen();
        return new Snapshot(List.of(provider(INPUT), provider(OUTPUT), provider(BOTH)));
    }

    private Provider provider(String id) {
        var last = last(id);
        return new Provider(id, !id.equals(OUTPUT), !id.equals(INPUT),
                id.equals(OUTPUT) ? 0 : db.inbox().items(course(id)).size(),
                last.map(ActionJournal.Entry::operationId), last.map(ActionJournal.Entry::status));
    }

    private Optional<ActionJournal.Entry> last(String id) {
        return db.metadata("operation." + id).map(UUID::fromString).flatMap(journal::find);
    }

    /** 同步不会触发授权或执行。只输出的插件使用宿主生成的固定目标，不伪计为拉取。 */
    public synchronized Snapshot sync() throws InterruptedException {
        checkOpen();
        selected = null;
        var sync = new SyncService(bundle.catalog(), db.inbox(), clock, DEMO);
        for (String id : List.of(INPUT, BOTH)) {
            var state = sync.pullOnce(course(id));
            var items = db.inbox().items(course(id));
            if (state.status() != SourceState.Status.CURRENT || items.size() != 1
                    || !items.getFirst().key().equals(target(id))) {
                throw new IllegalStateException("Unexpected sample input");
            }
        }
        if (db.inbox().state(course(OUTPUT)).generation() == 0) {
            var now = clock.instant();
            var evidence = new RawItem(target(OUTPUT), 1, RawItem.Kind.MESSAGE, "模拟资料", "请整理资料",
                    now, Optional.empty(), RawItem.Progress.UNKNOWN);
            db.inbox().commit(course(OUTPUT), new SourceState(1, Optional.empty(), SourceState.Status.CURRENT,
                    Optional.of(now)), List.of(evidence));
        }
        for (String id : List.of(OUTPUT, BOTH)) {
            if (db.tasks().find(taskId(id)).isEmpty()) {
                db.tasks().save(new Task(taskId(id), "离线示例归档", Optional.empty(), Task.Status.OPEN,
                        Task.Urgency.UNASSESSED, Task.Handler.AGENT_CANDIDATE, List.of(target(id))), 0);
            }
        }
        return snapshot();
    }

    /** 只生成预览。新选择使上一次预览失效。 */
    public synchronized Proposal prepare(String pluginId) {
        checkOpen();
        selected = null;
        requireOutput(pluginId);
        if (last(pluginId).filter(ActionJournal.Entry::blocksDispatch).isPresent()) {
            throw new IllegalStateException("This sample action is already reserved");
        }
        var task = db.tasks().find(taskId(pluginId)).orElseThrow(() -> new IllegalStateException("Sync first"));
        var proposal = new Proposal(pluginId, ACTION, TARGET, UUID.randomUUID(), clock.instant().plusSeconds(60));
        selected = new Selection(proposal, task);
        return proposal;
    }

    /** 仅传回用户刚确认的原预览对象。取消时宿主须丢弃预览，过期或重开后无法执行。 */
    public synchronized Snapshot executeConfirmed(Proposal proposal) throws InterruptedException {
        checkOpen();
        if (selected == null || selected.proposal() != proposal) throw new SecurityException("Invalid selection");
        var pending = selected;
        selected = null;
        var request = new ActionOutput.Request(proposal.operationId(), target(proposal.pluginId()), ACTION, Map.of());
        var grant = commands.authorize(pending.expected(), request, proposal.expiresAt());
        // 先存索引，随后由核心原子占位。中断在两者之间意味着尚未派发，不能把索引当作回执。
        db.putMetadata("operation." + proposal.pluginId(), proposal.operationId().toString());
        commands.execute(grant);
        return snapshot();
    }

    /** 仅按已持久化的操作号核对。缺回执时保留占位，绝不补发。 */
    public synchronized Snapshot reconcile(String pluginId) throws InterruptedException {
        checkOpen();
        requireOutput(pluginId);
        var entry = last(pluginId).orElseThrow(() -> new IllegalStateException("No sample operation"));
        commands.reconcile(entry.operationId());
        return snapshot();
    }

    private static void requireOutput(String id) {
        if (!OUTPUT.equals(id) && !BOTH.equals(id)) throw new IllegalArgumentException("Expected sample output");
    }

    private static UUID taskId(String id) {
        return UUID.nameUUIDFromBytes(("extension.task." + id).getBytes(UTF_8));
    }

    private static SourceKey course(String id) {
        return new SourceKey(id, "demo", "course");
    }

    static ItemKey target(String id) {
        return new ItemKey(course(id), TARGET);
    }

    private static void background() {
        if (Platform.isFxApplicationThread()) throw new IllegalStateException("Use an extension worker");
    }

    private void checkOpen() {
        background();
        if (closed) throw new IllegalStateException("Extension demo closed");
    }

    @Override public synchronized void close() {
        background();
        if (!closed) {
            closed = true;
            selected = null;
            bundle.close();
        }
    }
}
