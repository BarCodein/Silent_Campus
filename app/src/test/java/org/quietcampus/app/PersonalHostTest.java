package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.core.SourceState;
import org.quietcampus.desktop.WorkspaceCommand;
import org.quietcampus.desktop.WorkspaceSettings;
import org.quietcampus.desktop.WorkspaceSnapshot;
import org.quietcampus.desktop.SourcePreferences;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;
import org.quietcampus.storage.PrivateWorkspace;
import org.quietcampus.storage.SqliteActivityStore;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class PersonalHostTest {
    @TempDir Path dir;
    private final TestClock clock = new TestClock();
    private final Instant origin = clock.instant().minusSeconds(60);

    static class TestClock extends Clock {
        private volatile Instant now = Instant.parse("2026-12-30T02:20:00Z");
        void advance(int seconds) { now = now.plusSeconds(seconds); }
        public Instant instant() { return now; }
        public ZoneId getZone() { return ZoneId.of("Asia/Shanghai"); }
        public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
    }

    private static final class Recording implements PersonalHost.Screen {
        private final BlockingQueue<WorkspaceSnapshot> snapshots = new LinkedBlockingQueue<>();
        private final BlockingQueue<String> events = new LinkedBlockingQueue<>();
        public void publish(WorkspaceSnapshot snapshot) { snapshots.add(snapshot); }
        public void task(String id, UUID task) { events.add(id); }
        public void message(String id, ItemKey key) { events.add(id); }

        WorkspaceSnapshot settled() throws Exception {
            for (int i = 0; i < 10; i++) {
                var current = snapshots.poll(5, TimeUnit.SECONDS);
                assertNotNull(current, "Missing refresh result");
                if (current.activity().values().stream().noneMatch(a -> a.syncing())) return current;
            }
            throw new AssertionError("Source never settled");
        }
    }

    private PrivateWorkspace database() {
        return new PrivateWorkspace(dir.resolve("sealed.qc"), new SecretKeySpec(new byte[32], "AES"));
    }

    private PersonalHost start(Recording recording) throws Exception {
        var db = database();
        var host = new PersonalHost(db, dir.resolve("state.db"), WorkspaceApplication.samples(), clock,
                WorkspaceApplication.practice(db, clock, origin), callback -> {
                    throw new AssertionError("Foreground monitor not authorized");
                });
        host.attach(recording).toCompletableFuture().get(5, TimeUnit.SECONDS);
        return host;
    }

    @Test void malformedPauseKeepsOnlyThatSourcePausedAcrossRestart() throws Exception {
        var source = new SourceKey("dingtalk", "school", "practice-class");
        var key = "paused.dingtalk.practice-class";
        try (var db = database()) {
            db.putMetadata(key, "invalid");
        }
        for (int pass = 0; pass < 2; pass++) {
            var screen = new Recording();
            try (var host = start(screen)) {
                var snapshot = screen.settled();
                assertTrue(snapshot.activity().get(source).paused());
                assertEquals(1, snapshot.items().size());
                assertNotEquals(source, snapshot.items().getFirst().key().source());
                if (pass == 1) {
                    host.setPaused(source, false).toCompletableFuture().join();
                    assertEquals(5, screen.settled().items().size());
                }
            }
            try (var db = database()) {
                assertEquals("invalid", db.metadata(key).orElseThrow());
                assertEquals(pass == 0, PersonalHost.paused(db, source));
            }
        }
    }

    @Test void fullPipelineRetainsCompletionPauseAndAcknowledgementAcrossRestart() throws Exception {
        var screen = new Recording();
        UUID completed;
        SourceKey source;
        try (var host = start(screen)) {
            var snapshot = screen.settled();
            assertEquals(5, snapshot.items().size());
            assertTrue(snapshot.states().values().stream().allMatch(s -> s.status() == SourceState.Status.CURRENT));
            assertEquals(2, snapshot.tasks().size());
            assertTrue(snapshot.tasks().stream().allMatch(t -> t.dueAt().isPresent()));
            String event = screen.events.poll(3, TimeUnit.SECONDS);
            assertNotNull(event);
            assertTrue(event.startsWith("msg:"));
            host.execute(new WorkspaceCommand.Reminder(event, Optional.empty())).toCompletableFuture().join();
            var task = snapshot.tasks().getFirst();
            completed = task.id();
            var after = host.execute(new WorkspaceCommand.Status(task, Task.Status.COMPLETED)).toCompletableFuture().join();
            assertTrue(after.tasks().stream().anyMatch(t -> t.id().equals(completed) && t.status() == Task.Status.COMPLETED));
            source = task.evidence().getFirst().source();
            assertTrue(host.setPaused(source, true).toCompletableFuture().join().activity().get(source).paused());
            assertThrows(java.util.concurrent.CompletionException.class, () -> host.setPaused(
                    new SourceKey("dingtalk", "school", "unknown"), true).toCompletableFuture().join());
        }
        clock.advance(9);
        var reopened = new Recording();
        try (var host = start(reopened)) {
            var snapshot = reopened.settled();
            assertTrue(snapshot.activity().get(source).paused());
            assertEquals(5, snapshot.items().size());
            assertEquals(2, snapshot.tasks().size());
            assertTrue(snapshot.tasks().stream().anyMatch(t -> t.id().equals(completed) && t.status() == Task.Status.COMPLETED));
            host.setPaused(source, false).toCompletableFuture().join();
            assertFalse(reopened.settled().activity().get(source).paused());
            assertTrue(reopened.events.isEmpty());
        }
        try (var files = Files.list(dir)) {
            for (var file : files.toList()) {
                var content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                assertFalse(content.contains("光学实验报告"));
                assertFalse(content.contains("办公室"));
            }
        }
    }

    @Test void snoozeSurvivesRestartAndDoesNotChangeTaskStatus() throws Exception {
        var screen = new Recording();
        String id;
        try (var host = start(screen)) {
            screen.settled();
            id = screen.events.poll(3, TimeUnit.SECONDS);
            assertNotNull(id);
            host.execute(new WorkspaceCommand.Reminder(id, Optional.of(clock.instant().plusSeconds(300))))
                    .toCompletableFuture().join();
            assertTrue(screen.events.isEmpty());
        }
        clock.advance(299);
        var next = new Recording();
        try (var host = start(next)) {
            next.settled();
            assertTrue(next.events.isEmpty());
            clock.advance(1);
            var result = host.execute(new WorkspaceCommand.Focus(25)).toCompletableFuture().join();
            assertTrue(result.focus().until().isPresent());
            assertEquals(id, next.events.poll(3, TimeUnit.SECONDS));
            assertTrue(result.tasks().stream().allMatch(t -> t.status() == Task.Status.OPEN));
            clock.advance(35);
            assertEquals(Duration.ofSeconds(35), host.execute(new WorkspaceCommand.Focus(0))
                    .toCompletableFuture().join().focus().today());
        }
    }

    @Test void focusOnlyCapturesWhileOptedInAndStopsAtGaps() throws Exception {
        var active = new AtomicReference<Consumer<String>>();
        var activity = new SqliteActivityStore(dir.resolve("local.db"));
        try (var db = database();
             var focus = new PersonalFocus(clock, db, activity, receive -> {
                 assertTrue(active.compareAndSet(null, receive));
                 return () -> active.set(null);
             })) {
            focus.change(1);
            assertNull(active.get());
            clock.advance(5);
            focus.setCollect(true);
            var sample = active.get();
            sample.accept("sample-editor.exe");
            focus.tick();
            clock.advance(1);
            sample.accept("");
            focus.tick();
            clock.advance(10);
            sample.accept("sample-editor.exe");
            focus.tick();
            clock.advance(12);
            focus.setCollect(false);
            assertNull(active.get());
            sample.accept("never-recorded.exe");
            clock.advance(60);
            var end = focus.snapshot();
            assertTrue(end.until().isEmpty());
            assertEquals(Duration.ofMinutes(1), end.today());
            assertEquals(java.util.Map.of("sample-editor.exe", Duration.ofSeconds(3)), end.applications());
        }
        assertFalse(new String(Files.readAllBytes(dir.resolve("local.db")), StandardCharsets.UTF_8).contains("sample-editor"));
    }

    @Test void preferencesRoundTripAndLegacyFormatNeverEnablesMonitoring() {
        try (var db = database()) {
            var settings = new WorkspaceSettings(false, true, false, 18, List.of("补交"), List.of("日常"),
                    true, true, false, true);
            WorkspacePreferences.save(db, settings);
            assertEquals(settings, WorkspacePreferences.load(db));
            byte[] data = Base64.getDecoder().decode(db.metadata("workspace.settings").orElseThrow());
            data[0] = 1;
            db.putMetadata("workspace.settings", Base64.getEncoder().encodeToString(java.util.Arrays.copyOf(data, data.length - 1)));
            assertFalse(WorkspacePreferences.load(db).collectUsage());
            assertEquals(List.of("补交"), WorkspacePreferences.load(db).urgentKeywords());
        }
    }

    @Test void taskEditsRejectStaleOrPlatformBackedValuesAndPreserveEvidence() throws Exception {
        var screen = new Recording();
        UUID id = UUID.randomUUID();
        try (var host = start(screen)) {
            var original = screen.settled().tasks().getFirst();
            assertThrows(java.util.concurrent.CompletionException.class,
                    () -> host.cancelTask(original).toCompletableFuture().join());
            var created = host.createTask(id, "借书", Optional.empty()).toCompletableFuture().join();
            assertEquals(3, created.tasks().size());
            var manual = created.tasks().stream().filter(t -> t.id().equals(id)).findFirst().orElseThrow();
            var retry = host.createTask(id, "借书", Optional.empty()).toCompletableFuture().join();
            assertEquals(3, retry.tasks().size());
            var changed = host.editTask(manual, "还书", Optional.of(clock.instant().plusSeconds(7200)))
                    .toCompletableFuture().join();
            assertThrows(java.util.concurrent.CompletionException.class,
                    () -> host.cancelTask(manual).toCompletableFuture().join());
            host.cancelTask(changed.tasks().stream().filter(t -> t.id().equals(id)).findFirst().orElseThrow())
                    .toCompletableFuture().join();
        }
        var reopened = new Recording();
        try (var host = start(reopened)) {
            var stored = reopened.settled();
            assertEquals(3, stored.tasks().size());
            var manual = stored.tasks().stream().filter(t -> t.id().equals(id)).findFirst().orElseThrow();
            assertEquals(Task.Status.CANCELLED, manual.status());
            assertEquals("还书", manual.title());
        }
    }

    @Test void labelsAreEncryptedAndCannotTurnGroupMembersIntoTeachers() throws Exception {
        var screen = new Recording();
        var desired = new SourcePreferences("本地课程别名", true, true);
        SourceKey personal;
        try (var host = start(screen)) {
            var data = screen.settled();
            personal = data.activity().keySet().stream().filter(s -> data.activity().get(s).canLabelContact())
                    .findFirst().orElseThrow();
            var group = data.activity().keySet().stream().filter(s -> !s.equals(personal)).findFirst().orElseThrow();
            assertThrows(java.util.concurrent.CompletionException.class, () -> host.configureSource(
                    group, SourcePreferences.defaults(), desired).toCompletableFuture().join());
            var saved = host.configureSource(personal, SourcePreferences.defaults(), desired).toCompletableFuture().join();
            assertEquals(desired, saved.activity().get(personal).preferences());
            assertTrue(saved.flags().values().stream().anyMatch(f -> f.privateChat() && f.importantContact()));
            assertThrows(java.util.concurrent.CompletionException.class, () -> host.configureSource(
                    personal, SourcePreferences.defaults(), SourcePreferences.defaults()).toCompletableFuture().join());
        }
        var reopened = new Recording();
        try (var host = start(reopened)) {
            assertEquals(desired, reopened.settled().activity().get(personal).preferences());
        }
        for (String name : List.of("state.db", "sealed.qc")) {
            assertFalse(new String(Files.readAllBytes(dir.resolve(name)), StandardCharsets.UTF_8).contains(desired.displayName()));
        }
    }

    @Test void ruleTrialDoesNotChangeSettingsTasksOrNotifications() throws Exception {
        var screen = new Recording();
        try (var host = start(screen)) {
            var before = screen.settled();
            assertNotNull(screen.events.poll(3, TimeUnit.SECONDS));
            assertTrue(host.supportsRulePreview());
            var trial = new WorkspaceSettings(true, true, false, 10, List.of("答疑地点"));
            var result = host.previewRules(trial).toCompletableFuture().join();
            assertEquals(5, result.messages());
            assertEquals(result.urgentBefore() + 1, result.urgentAfter());
            assertEquals(1, result.changed());
            assertEquals(0, host.previewRules(before.settings()).toCompletableFuture().join().changed());
            assertTrue(screen.events.isEmpty());
            assertTrue(host.extensions().isPresent());
        }
        try (var db = database()) {
            assertEquals(WorkspaceSettings.defaults(), WorkspacePreferences.load(db));
            assertEquals(2, new TaskUpdates(db.tasks()).snapshot().size());
        }
    }

    @Test void changedRulesReclassifyButDoNotInterruptForOldMessages() throws Exception {
        var screen = new Recording();
        try (var host = start(screen)) {
            screen.settled();
            String event = screen.events.poll(3, TimeUnit.SECONDS);
            assertNotNull(event);
            host.execute(new WorkspaceCommand.Reminder(event, Optional.empty())).toCompletableFuture().join();
            var next = new WorkspaceSettings(true, true, false, 5, List.of("答疑地点"));
            var snapshot = host.execute(new WorkspaceCommand.Settings(next)).toCompletableFuture().join();
            var selected = snapshot.items().stream().filter(r -> r.body().contains("答疑地点")).findFirst().orElseThrow();
            assertEquals(org.quietcampus.core.MessageDecision.Delivery.URGENT,
                    snapshot.flags().get(selected.key()).delivery());
            assertTrue(screen.events.isEmpty());
        }
        var reopened = new Recording();
        try (var host = start(reopened)) {
            reopened.settled();
            host.execute(new WorkspaceCommand.Focus(1)).toCompletableFuture().join();
            assertTrue(reopened.events.isEmpty());
        }
    }

    @Test void inboxReadAndArchiveRequireTheDisplayedMessageAndVersion() throws Exception {
        var initial = new Recording();
        ItemKey key;
        try (var host = start(initial)) {
            var snapshot = initial.settled();
            var message = snapshot.items().stream().filter(i -> i.body().contains("办公室")).findFirst().orElseThrow();
            key = message.key();
            var original = snapshot.inbox().get(key);
            assertFalse(original.read());
            assertFalse(original.archived());
            var read = host.updateInbox(message, original, true, false).toCompletableFuture().join();
            assertTrue(read.inbox().get(key).read());
            assertEquals(original.version() + 1, read.inbox().get(key).version());
            var archived = host.updateInbox(message, read.inbox().get(key), true, true).toCompletableFuture().join();
            assertTrue(archived.inbox().get(key).archived());
            assertThrows(java.util.concurrent.CompletionException.class, () ->
                    host.updateInbox(message, original, false, true).toCompletableFuture().join());
            var forgery = new org.quietcampus.domain.RawItem(key, message.revision(), message.kind(), message.title(),
                    "未经核实的替换内容", message.observedAt(), message.dueAt(), message.progress());
            assertThrows(java.util.concurrent.CompletionException.class, () ->
                    host.updateInbox(forgery, archived.inbox().get(key), true, false).toCompletableFuture().join());
            assertThrows(java.util.concurrent.CompletionException.class, () ->
                    host.createFollowUp(forgery, UUID.randomUUID(), "无效", Optional.empty()).toCompletableFuture().join());
        }
        var reopened = new Recording();
        try (var host = start(reopened)) {
            var snapshot = reopened.settled();
            var mark = snapshot.inbox().get(key);
            assertTrue(mark.read() && mark.archived());
            var message = snapshot.items().stream().filter(i -> i.key().equals(key)).findFirst().orElseThrow();
            var restored = host.updateInbox(message, mark, true, false).toCompletableFuture().join();
            assertTrue(restored.inbox().get(key).read());
            assertFalse(restored.inbox().get(key).archived());
            assertTrue(reopened.events.isEmpty());
        }
    }

    @Test void oneEditableFollowUpPerOriginalNeverHijacksAutomaticallyExtractedTasks() throws Exception {
        var initial = new Recording();
        ItemKey key;
        UUID id;
        try (var host = start(initial)) {
            var snapshot = initial.settled();
            var notice = snapshot.items().stream().filter(i -> i.body().contains("答疑地点")).findFirst().orElseThrow();
            key = notice.key();
            var automatic = snapshot.tasks().getFirst();
            var proof = snapshot.items().stream().filter(i -> automatic.evidence().contains(i.key())).findFirst().orElseThrow();
            var reused = host.createFollowUp(proof, UUID.randomUUID(), "禁止覆盖", Optional.empty()).toCompletableFuture().join();
            assertEquals(2, reused.tasks().size());
            assertTrue(reused.inbox().get(proof.key()).followUp().isEmpty());
            assertThrows(java.util.concurrent.CompletionException.class, () ->
                    host.editFollowUp(automatic, "禁止编辑", Optional.empty()).toCompletableFuture().join());
            var created = host.createFollowUp(notice, UUID.randomUUID(), "确认教室", Optional.empty())
                    .toCompletableFuture().join();
            id = created.inbox().get(key).followUp().orElseThrow();
            var retry = host.createFollowUp(notice, UUID.randomUUID(), "重复", Optional.empty()).toCompletableFuture().join();
            assertEquals(3, retry.tasks().size());
            var task = retry.tasks().stream().filter(t -> t.id().equals(id)).findFirst().orElseThrow();
            assertEquals("确认教室", task.title());
            assertEquals(List.of(key), task.evidence());
            host.editFollowUp(task, "准备答疑问题", Optional.of(clock.instant().plusSeconds(86400)))
                    .toCompletableFuture().join();
            assertThrows(java.util.concurrent.CompletionException.class, () ->
                    host.editFollowUp(task, "过期编辑", Optional.empty()).toCompletableFuture().join());
        }
        var reopened = new Recording();
        try (var host = start(reopened)) {
            var snapshot = reopened.settled();
            assertEquals(3, snapshot.tasks().size());
            assertEquals(id, snapshot.inbox().get(key).followUp().orElseThrow());
            var task = snapshot.tasks().stream().filter(t -> t.id().equals(id)).findFirst().orElseThrow();
            assertEquals("准备答疑问题", task.title());
            var done = host.execute(new WorkspaceCommand.Status(task, Task.Status.COMPLETED)).toCompletableFuture().join();
            assertEquals(id, done.inbox().get(key).followUp().orElseThrow());
        }
    }

    @Test void healthAndBackupUseCommittedStateAndNeverOverwriteAnotherFile() throws Exception {
        var screen = new Recording();
        var backup = dir.resolve("课程资料 备份.qc");
        var key = new SecretKeySpec(new byte[32], "AES");
        try (var host = start(screen)) {
            screen.settled();
            var health = host.workspaceHealth().toCompletableFuture().join();
            assertEquals(2, health.sourceCount());
            assertEquals(2, health.taskCount());
            assertEquals(0, health.pendingActions());
            assertTrue(health.encryptedBytes() > 0);
            assertThrows(java.util.concurrent.CompletionException.class,
                    () -> host.exportBackup(Path.of("relative.qc")).toCompletableFuture().join());
            host.exportBackup(backup).toCompletableFuture().join();
            assertEquals(health.encryptedBytes(), Files.size(backup));
            var original = Files.readAllBytes(backup);
            host.createTask(UUID.randomUUID(), "备份后创建", Optional.empty()).toCompletableFuture().join();
            assertThrows(java.util.concurrent.CompletionException.class,
                    () -> host.exportBackup(backup).toCompletableFuture().join());
            assertArrayEquals(original, Files.readAllBytes(backup));
            assertEquals(3, host.workspaceHealth().toCompletableFuture().join().taskCount());
            assertEquals(2, PrivateWorkspace.inspect(backup, key).tasks());
            assertFalse(new String(original, StandardCharsets.UTF_8).contains("办公室"));
        }
        assertEquals(5, PrivateWorkspace.inspect(backup, key).items());
    }
}
