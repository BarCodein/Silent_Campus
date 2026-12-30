package org.quietcampus.check;

import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.core.ActionCommands;
import org.quietcampus.core.ActionJournal;
import org.quietcampus.core.CampusRules;
import org.quietcampus.core.MessageContext;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncService;
import org.quietcampus.core.TaskProcessor;
import org.quietcampus.core.TrustedPluginLoader;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.quietcampus.api.CampusPlugin.Origin.DEMO;

public final class ExtensionCheck {
    private static final String INPUT = "sample.inbox";
    private static final String OUTPUT = "sample.archive";
    private static final String BOTH = "sample.both";
    private static final String ACTION = "offline.archive";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T02:01:00Z"), ZoneId.of("Asia/Shanghai"));
    private final MemoryStores.Inbox inbox = new MemoryStores.Inbox();
    private final MemoryStores.Tasks tasks = new MemoryStores.Tasks();
    private final MemoryStores.Journal journal = new MemoryStores.Journal();
    private final SyncService sync;

    private ExtensionCheck(PluginCatalog catalog) {
        sync = new SyncService(catalog, inbox, CLOCK, DEMO);
    }

    public static void main(String[] args) throws Exception {
        Path file = Path.of(args[0]);
        require(CampusPlugin.class.getClassLoader().getResource("org/quietcampus/example/CourseInput.class") == null);
        UUID confirmed;
        try (var extensions = TrustedPluginLoader.open(List.of(file))) {
            require(extensions.problems().isEmpty());
            var catalog = extensions.catalog();
            var capabilities = catalog.capabilities();
            require(capabilities.size() == 3);
            require(capabilities.get(INPUT).equals(new PluginCatalog.Capabilities(DEMO, true, false, false, false)));
            require(capabilities.get(OUTPUT).equals(new PluginCatalog.Capabilities(DEMO, false, false, true, false)));
            require(capabilities.get(BOTH).equals(new PluginCatalog.Capabilities(DEMO, true, false, true, false)));
            var check = new ExtensionCheck(catalog);
            try {
                check.sync.pullOnce(course(INPUT));
                throw new AssertionError("Disabled input accepted");
            } catch (IllegalStateException disabled) {
                require(check.inbox.items(course(INPUT)).isEmpty());
            }
            catalog.ids().forEach(catalog::enable);
            check.readCourse(INPUT);
            confirmed = check.runCommand(catalog, BOTH, check.readCourse(BOTH));
            // 仅输出插件的目标由宿主合成，不能从该插件拉取。
            var target = new ItemKey(course(OUTPUT), "material-1");
            check.runCommand(catalog, OUTPUT, new RawItem(target, 1, RawItem.Kind.MESSAGE, "模拟资料",
                    "请整理资料", CLOCK.instant(), Optional.empty(), RawItem.Progress.UNKNOWN));
            var foreign = new SourceKey(BOTH, "wrong", "course");
            require(check.sync.pullOnce(foreign).status() == SourceState.Status.INVALID_DATA);
            require(check.inbox.items(foreign).isEmpty());
        }
        // Windows 关闭后可以移动原 JAR。重开保持默认关闭，旧内存回执不应残留。
        Path moved = file.resolveSibling("closed-extension.jar");
        Files.move(file, moved);
        try (var reopened = TrustedPluginLoader.open(List.of(moved, moved))) {
            require(reopened.problems().equals(List.of(new TrustedPluginLoader.Problem(1,
                    TrustedPluginLoader.Reason.DUPLICATE_JAR))));
            var catalog = reopened.catalog();
            require(catalog.capabilities().values().stream().noneMatch(PluginCatalog.Capabilities::enabled));
            catalog.enable(BOTH);
            require(new ExtensionCheck(catalog).lookup(confirmed).isEmpty());
        } finally {
            Files.move(moved, file);
        }
        System.out.println("PASS API 1 | 3 providers | 2 course pulls + replay | 2 verified commands | close + reload");
    }

    private RawItem readCourse(String plugin) throws InterruptedException {
        var source = course(plugin);
        var first = sync.pullOnce(source);
        require(first.status() == SourceState.Status.CURRENT && first.cursor().isPresent());
        var next = sync.pullOnce(source);
        require(next.status() == SourceState.Status.CURRENT && next.generation() == first.generation() + 1);
        require(inbox.items(source).size() == 1);
        return inbox.items(source).getFirst();
    }

    private UUID runCommand(PluginCatalog catalog, String plugin, RawItem item) throws InterruptedException {
        var processor = new TaskProcessor(tasks, new CampusRules(CLOCK));
        var snapshot = processor.process(item, MessageContext.empty()).saved().orElseThrow();
        require(snapshot.task().handler() == Task.Handler.AGENT_CANDIDATE);
        var commands = new ActionCommands(catalog, tasks, journal, CLOCK,
                Map.of(course(plugin), Set.of(ACTION)), this::lookup);
        var request = new ActionOutput.Request(UUID.randomUUID(), item.key(), ACTION, Map.of());
        require(lookup(request.operationId()).isEmpty());
        // 此处只代替离线验收中的合成确认，宿主必须取得用户对单条命令的明确授权。
        var grant = commands.authorize(snapshot, request, CLOCK.instant().plusSeconds(60));
        var committed = commands.execute(grant);
        require(committed.status() == ActionJournal.Status.CONFIRMED);
        require(committed.equals(commands.execute(grant)));
        require(committed.equals(commands.reconcile(request.operationId())));
        require(tasks.find(snapshot.task().id()).orElseThrow().equals(snapshot));
        return request.operationId();
    }

    private Optional<ActionCommands.Receipt> lookup(UUID operation) throws InterruptedException {
        var source = new SourceKey(BOTH, "demo", "receipt-" + operation);
        if (sync.pullOnce(source).status() != SourceState.Status.CURRENT) return Optional.empty();
        var records = inbox.items(source);
        if (records.size() != 1) return Optional.empty();
        var row = records.getFirst();
        if (!row.key().localId().equals(operation.toString()) || row.progress() != RawItem.Progress.DONE
                || !Set.of(BOTH, OUTPUT).contains(row.title()) || !ACTION.equals(row.body())) return Optional.empty();
        var key = new ItemKey(course(row.title()), "material-1");
        return Optional.of(new ActionCommands.Receipt(operation, key, row.body(), ActionOutput.Outcome.CONFIRMED));
    }

    private static SourceKey course(String plugin) {
        return new SourceKey(plugin, "demo", "course");
    }

    private static void require(boolean ok) {
        if (!ok) throw new AssertionError("Extension check failed");
    }
}
