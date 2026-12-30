package org.quietcampus.app.extensions;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.domain.RawItem;
import org.quietcampus.storage.PrivateWorkspace;

import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.tools.ToolProvider;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.app.extensions.DemoBundle.*;
import static org.quietcampus.core.ActionJournal.Status.*;

class ExtensionDemoTest {
    @TempDir static Path samples;
    @TempDir Path directory;
    private static Path jar;
    private static SecretKey key;

    private static final class TestClock extends Clock {
        private Instant now = Instant.parse("2026-12-30T02:01:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }

    private final TestClock clock = new TestClock();

    @BeforeAll static void compile() throws Exception {
        jar = sample("正常 示例", "", "");
        key = newKey();
    }

    private static SecretKey newKey() throws Exception {
        var generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        return generator.generateKey();
    }

    // 只编译仓库中明确列出的四个合成样例源文件。既不扫描扩展目录，也不加载用户指定的 JAR。
    private static Path sample(String name, String from, String to) throws Exception {
        Path root = Files.isDirectory(Path.of("examples")) ? Path.of(".") : Path.of("..");
        Path main = root.resolve("examples/campus-extension/src/main");
        Path folder = Files.createDirectory(samples.resolve(name));
        Path classes = Files.createDirectory(folder.resolve("classes"));
        var options = new java.util.ArrayList<>(List.of("--release", "21", "-proc:none", "-encoding", "UTF-8",
                "-cp", location(CampusPlugin.class) + File.pathSeparator + location(RawItem.class),
                "-d", classes.toString()));
        boolean replaced = false;
        for (String type : List.of("SampleData", "ArchiveOutput", "CourseInput", "CourseExtension")) {
            String file = type + ".java";
            String source = Files.readString(main.resolve("java/org/quietcampus/example").resolve(file));
            if (!from.isEmpty() && source.contains(from)) {
                source = source.replace(from, to);
                replaced = true;
            }
            options.add(Files.writeString(folder.resolve(file), source).toString());
        }
        assertTrue(from.isEmpty() || replaced);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, options.toArray(String[]::new)));
        Path result = folder.resolve(name + ".jar");
        try (var out = new JarOutputStream(Files.newOutputStream(result))) {
            String descriptor = "META-INF/services/org.quietcampus.api.CampusPlugin";
            out.putNextEntry(new JarEntry(descriptor));
            Files.copy(main.resolve("resources").resolve(descriptor), out);
            out.closeEntry();
            try (var files = Files.walk(classes)) {
                for (var file : files.filter(Files::isRegularFile).toList()) {
                    out.putNextEntry(new JarEntry(classes.relativize(file).toString().replace(File.separatorChar, '/')));
                    Files.copy(file, out);
                    out.closeEntry();
                }
            }
        }
        return result;
    }

    private static String location(Class<?> type) throws Exception {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }

    private ExtensionDemo open(Path path) {
        return ExtensionDemo.openConfirmed(ExtensionDemo.inspect(path), directory, key, clock);
    }

    private static ExtensionDemo.Provider row(ExtensionDemo.Snapshot state, String id) {
        return state.providers().stream().filter(provider -> provider.id().equals(id)).findFirst().orElseThrow();
    }

    @Test void selectionIsBoundToReviewedBytesAndConsumedOnce() throws Exception {
        var copy = Files.copy(jar, directory.resolve("选定 文件.jar"));
        var review = ExtensionDemo.inspect(copy);
        assertEquals("选定 文件.jar", review.fileName());
        assertFalse(review.toString().contains(review.fileName()));
        assertEquals(Files.size(jar), review.bytes());
        assertTrue(review.sha256().matches("[0-9a-f]{64}"));
        Files.writeString(copy, "changed");
        assertThrows(SecurityException.class, () -> ExtensionDemo.openConfirmed(review, directory, key, clock));
        assertThrows(IllegalStateException.class, () -> open(copy));
        assertFalse(Files.exists(directory.resolve("extension-demo-v1")));
        assertThrows(IllegalArgumentException.class, () -> ExtensionDemo.inspect(directory));
        Files.write(copy, new byte[2 * 1024 * 1024 + 1]);
        assertThrows(IllegalArgumentException.class, () -> ExtensionDemo.inspect(copy));
        Files.write(copy, Files.readAllBytes(jar));
        var fresh = ExtensionDemo.inspect(copy);
        try (var host = ExtensionDemo.openConfirmed(fresh, directory, key, clock)) {
            Files.delete(copy);
            assertEquals(1, row(host.sync(), INPUT).items());
        }
        Files.copy(jar, copy);
        assertThrows(SecurityException.class, () -> ExtensionDemo.openConfirmed(fresh, directory, key, clock));
        try (var host = open(jar)) {
            assertEquals(1, row(host.snapshot(), BOTH).items());
        }
    }

    @Test void refusesOtherProvidersAndMismatchedWorkspace() throws Exception {
        Path other = sample("other", "sample.inbox", "foreign.inbox");
        assertThrows(IllegalArgumentException.class, () -> open(other));
        assertFalse(Files.exists(directory.resolve("extension-demo-v1")));
        try (var host = open(jar)) {
            host.sync();
            assertThrows(IllegalStateException.class, () -> open(jar));
        }
        assertThrows(SecurityException.class, () -> open(other));
        assertThrows(IllegalStateException.class, () ->
                ExtensionDemo.openConfirmed(ExtensionDemo.inspect(jar), directory, newKey(), clock));
        try (var host = open(jar)) {
            assertEquals(1, row(host.snapshot(), INPUT).items());
        }
        Files.move(directory.resolve("extension-demo-v1/progress.qc"), directory.resolve("held.qc"));
        assertThrows(IllegalStateException.class, () -> open(jar));
        assertFalse(Files.exists(directory.resolve("extension-demo-v1/progress.qc")));
    }

    @Test void syncPreviewAndExpiryNeverDispatch() throws Exception {
        ExtensionDemo.Proposal previous;
        try (var host = open(jar)) {
            assertThrows(IllegalStateException.class, () -> host.prepare(OUTPUT));
            var state = host.sync();
            assertEquals(List.of(1, 0, 1), state.providers().stream().map(ExtensionDemo.Provider::items).toList());
            assertEquals(state, host.sync());
            assertThrows(IllegalArgumentException.class, () -> host.prepare(INPUT));
            assertThrows(IllegalArgumentException.class, () -> host.prepare("personal"));
            var stale = host.prepare(OUTPUT);
            var proposal = host.prepare(BOTH);
            assertThrows(SecurityException.class, () -> host.executeConfirmed(stale));
            var clone = new ExtensionDemo.Proposal(BOTH, proposal.action(), proposal.target(),
                    proposal.operationId(), proposal.expiresAt());
            assertThrows(SecurityException.class, () -> host.executeConfirmed(clone));
            clock.now = proposal.expiresAt();
            assertThrows(SecurityException.class, () -> host.executeConfirmed(proposal));
            assertEquals(state, host.snapshot());
            previous = host.prepare(BOTH);
        }
        try (var host = open(jar)) {
            assertThrows(SecurityException.class, () -> host.executeConfirmed(previous));
            assertThrows(IllegalStateException.class, () -> host.reconcile(BOTH));
        }
    }

    @Test void simultaneousConfirmationsAndReopenKeepBothVerifiedReceipts() throws Exception {
        ExtensionDemo.Snapshot saved;
        try (var host = open(jar)) {
            host.sync();
            for (String id : List.of(OUTPUT, BOTH)) {
                var proposal = host.prepare(id);
                Callable<Integer> confirm = () -> {
                    try {
                        var result = row(host.executeConfirmed(proposal), id);
                        assertEquals(Optional.of(CONFIRMED), result.status());
                        assertEquals(Optional.of(proposal.operationId()), result.operationId());
                        return 1;
                    } catch (SecurityException denied) {
                        return 0;
                    }
                };
                try (var executor = Executors.newFixedThreadPool(2)) {
                    var results = executor.invokeAll(List.of(confirm, confirm), 10, TimeUnit.SECONDS);
                    assertEquals(1, results.getFirst().get() + results.getLast().get());
                }
                assertFalse(host.snapshot().toString().contains(proposal.operationId().toString()));
                assertThrows(IllegalStateException.class, () -> host.prepare(id));
            }
            saved = host.snapshot();
        }
        Path file = directory.resolve("extension-demo-v1/progress.qc");
        String bytes = Files.readString(file, StandardCharsets.ISO_8859_1);
        assertFalse(bytes.contains("sample.archive"));
        assertFalse(bytes.contains(ExtensionDemo.inspect(jar).sha256()));
        try (var db = PrivateWorkspace.openExisting(file, key)) {
            assertEquals(2, db.health().tasks());
            assertEquals(3, db.health().items());
        }
        try (var host = open(jar)) {
            assertEquals(saved, host.snapshot());
            assertEquals(saved, host.sync());
            for (String id : List.of(OUTPUT, BOTH)) {
                assertEquals(saved, host.reconcile(id));
                assertThrows(IllegalStateException.class, () -> host.prepare(id));
            }
        }
    }

    @Test void unverifiedOutcomeRemainsBlockedEvenAfterRestart() throws Exception {
        Path missing = sample("missing", "if (receipt == null)", "if (true)");
        ExtensionDemo.Snapshot saved;
        try (var host = open(missing)) {
            host.sync();
            saved = host.executeConfirmed(host.prepare(OUTPUT));
            assertEquals(Optional.of(UNKNOWN), row(saved, OUTPUT).status());
            assertThrows(IllegalStateException.class, () -> host.prepare(OUTPUT));
        }
        try (var host = open(missing)) {
            assertEquals(saved, host.reconcile(OUTPUT));
            assertThrows(IllegalStateException.class, () -> host.prepare(OUTPUT));
        }
    }
}
