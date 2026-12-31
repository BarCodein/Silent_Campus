package org.quietcampus.app;

import org.quietcampus.desktop.WorkspaceLauncher;
import org.quietcampus.desktop.WorkspaceWindow;
import org.quietcampus.dingtalk.DwsBinding;
import org.quietcampus.dingtalk.HistoryReader;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.PrivateWorkspace;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CancellationException;

import static org.quietcampus.dingtalk.HistoryReader.*;

/** Explicit workspace selection is the boundary for reading a profile and starting transport. */
final class WorkspaceApplication {
    private static final SourceKey CLASS = new SourceKey("dingtalk", "school", "practice-class");
    private static final SourceKey DIRECT = new SourceKey("dingtalk", "school", "practice-direct");

    private WorkspaceApplication() {}

    static WorkspaceWindow.Handle start(WorkspaceLauncher.Mode mode) throws Exception {
        Clock clock = Clock.systemDefaultZone();
        boolean live = mode == WorkspaceLauncher.Mode.PERSONAL;
        var vault = live ? PersonalVault.currentUser() : practiceVault();
        var saved = vault.load();
        if (live && saved.isEmpty()) {
            if (!WorkspaceEnrollment.run(vault, clock)) throw new CancellationException();
            saved = vault.load();
        }
        if (!live && saved.isEmpty()) {
            vault.enroll(clock.instant().minusSeconds(60), samples());
            saved = vault.load();
        }
        var profile = saved.orElseThrow(() -> new IllegalStateException("Personal setup required"));
        var db = PrivateWorkspace.openExisting(vault.dataFile(), profile.key());
        PersonalSync transport = null;
        PersonalHost host = null;
        try {
            if (live) {
                var root = vault.preferencesFile().getParent().getParent();
                var teaching = new CourseConnectorHost(db, clock, root, connectors(), false);
                transport = PersonalSync.live(DwsLocation.executable(), profile, db, clock, teaching);
            } else {
                if (!profile.bindings().equals(samples())) throw new IllegalStateException("Invalid practice binding");
                transport = practice(db, clock, profile.since());
            }
            host = new PersonalHost(db, vault.preferencesFile(), live ? transport.chatScope().bindings() : profile.bindings(), clock, transport,
                    live ? PersonalFocus.Monitor.windows() : receive -> () -> {});
            if (Thread.interrupted()) throw new InterruptedException();
            var handle = host.open();
            if (!live) handle.markOffline();
            return handle;
        } catch (Exception | LinkageError failure) {
            if (host != null) host.close();
            else {
                if (transport != null) transport.close();
                db.close();
            }
            throw failure;
        }
    }

    /** The optional web runtime may be absent from the standard Windows image. */
    static List<org.quietcampus.api.CourseConnector> connectors() {
        try {
            var loader = WorkspaceApplication.class.getClassLoader();
            Class.forName("com.microsoft.playwright.Playwright", false, loader);
            Class.forName("com.microsoft.playwright.impl.driver.Driver", false, loader);
            return List.of(new CourseConnectorHost.PublicMooc(org.quietcampus.mooc.MoocConnector::forWorkspace,
                            org.quietcampus.mooc.MoocConnector::withOwnerArrival,
                            (selection, source, cursor, diagnostics, confirm) -> {
                                var read = org.quietcampus.mooc.MoocOwnerList.read(
                                        selection, source, cursor, diagnostics, confirm);
                                return new CourseConnectorHost.Import(read.match(), read.page());
                            }, (db, context, item, permit, active) -> LiveMoocExercise.run(
                                    db, context, item, permit, active, (label, n) -> {}, false)),
                    new org.quietcampus.yuketang.YuketangConnector());
        } catch (ClassNotFoundException | LinkageError missing) {
            return List.of();
        }
    }

    private static PersonalVault practiceVault() {
        var dir = Path.of(System.getenv("LOCALAPPDATA"), "QuietCampus", "Practice");
        return new PersonalVault(dir, new WindowsProtection());
    }

    static Map<SourceKey, DwsBinding> samples() {
        return Map.of(CLASS, new DwsBinding("sample", "student", DwsBinding.Kind.GROUP, "group", "group"),
                DIRECT, new DwsBinding("sample", "student", DwsBinding.Kind.DIRECT, "peer", "direct"));
    }

    static PersonalSync practice(PrivateWorkspace db, Clock clock, Instant base) {
        return practice(db, clock, base, PracticeCourses.installed(base, clock));
    }

    static PersonalSync practice(PrivateWorkspace db, Clock clock, Instant base, CourseSources courses) {
        List<Message> records = List.of(
                sample(CLASS, "lab", base, "实验课作业：请提交光学实验报告，明天 18:00 截止。"),
                sample(CLASS, "notice", base.plusSeconds(8), "通知：下周答疑地点调整到教学楼二层。"),
                sample(CLASS, "reply", base.plusSeconds(13), "收到"),
                sample(CLASS, "quiz", base.plusSeconds(20), "请完成线上测验，明天 20:00 截止。"),
                sample(DIRECT, "visit", base.plusSeconds(30), "现在方便来办公室一趟吗？我半小时后离校。"));
        HistoryReader reader = query -> {
            var page = records.stream().filter(row -> row.source().equals(query.source())
                    && !row.createdAt().isBefore(query.fromInclusive())
                    && row.createdAt().isBefore(query.untilExclusive())).toList();
            return new Batch(query.source(), page, Coverage.COMPLETE, Optional.empty());
        };
        return PersonalSync.practice(reader, samples().keySet(), db, clock, courses);
    }

    private static Message sample(SourceKey source, String id, Instant time, String text) {
        return new Message(source, id, time, Optional.empty(), Type.TEXT, text);
    }
}
