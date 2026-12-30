package org.quietcampus.desktop;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** 不构造 WindowsSource。只向协议层送入合成文件名。 */
class ForegroundAppsTest {
    @Test
    void oldSettingsAndDefaultsDoNotGrantPermission() {
        assertFalse(WorkspaceSettings.defaults().collectUsage());
        assertFalse(new WorkspaceSettings(true, false, false, 10, List.of()).collectUsage());
        assertFalse(new WorkspaceSettings(true, false, false, 10, List.of(), List.of(), true, true, true)
                .collectUsage());
    }

    @Test
    void invalidAliasesNeverReachUsageAccounting() {
        assertEquals("writer.exe", ForegroundApps.alias("Writer.EXE"));
        assertEquals("教学工具.exe", ForegroundApps.alias("教学工具.exe"));
        for (var input : List.of("", "title", "C:\\test\\program.exe", "dir/app.exe", "app.exe -option",
                "prompt\n.exe", ".exe", "x".repeat(252) + ".exe")) {
            assertEquals("", ForegroundApps.alias(input));
        }
    }

    @Test
    void samplesOnlyAfterStartAndInterruptsOnClose() throws Exception {
        var opened = new AtomicInteger();
        var ended = new CountDownLatch(1);
        var events = new LinkedBlockingQueue<String>();
        var sampler = new ForegroundApps(() -> {
            opened.incrementAndGet();
            return new ForegroundApps.Source() {
                public String sample() { return "Writer.EXE"; }
                public void close() { ended.countDown(); }
            };
        });
        try (sampler) {
            assertEquals(0, opened.get());
            assertFalse(sampler.available());
            sampler.start(events::add);
            assertEquals("writer.exe", events.poll(3, TimeUnit.SECONDS));
            assertTrue(sampler.available());
            assertThrows(IllegalStateException.class, () -> sampler.start(events::add));
        }
        sampler.close();
        assertTrue(ended.await(3, TimeUnit.SECONDS));
        assertFalse(sampler.available());
        assertTrue(events.isEmpty());
        assertEquals(1, opened.get());
        assertThrows(IllegalStateException.class, () -> sampler.start(events::add));
    }

    @Test
    void inaccessibleForegroundAndEndOfStreamBreakAttribution() throws Exception {
        var events = new LinkedBlockingQueue<String>();
        try (var sampler = new ForegroundApps(() -> new ForegroundApps.Source() {
            boolean first = true;
            public String sample() {
                if (!first) {
                    return null;
                }
                first = false;
                return "";
            }
            public void close() {}
        })) {
            sampler.start(events::add);
            assertEquals("", events.poll(3, TimeUnit.SECONDS));
            assertTrue(sampler.available());
            assertEquals("", events.poll(3, TimeUnit.SECONDS));
            assertFalse(sampler.available());
        }
    }

    @Test
    void startupFailureAndCloseBeforeStartAreSafe() throws Exception {
        var events = new LinkedBlockingQueue<String>();
        try (var sampler = new ForegroundApps(() -> { throw new IOException("private"); })) {
            sampler.start(events::add);
            assertEquals("", events.poll(3, TimeUnit.SECONDS));
            assertFalse(sampler.available());
        }
        var opened = new AtomicBoolean();
        var unopened = new ForegroundApps(() -> {
            opened.set(true);
            throw new IOException();
        });
        unopened.close();
        assertThrows(IllegalStateException.class, () -> unopened.start(events::add));
        assertFalse(opened.get());
    }
}
