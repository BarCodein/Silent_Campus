package org.quietcampus.dingtalk;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.InputFailure;
import org.quietcampus.domain.SourceKey;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class DwsEventsTest {
    private static final SourceKey SCOPE = new SourceKey("dingtalk", "sample", "one");
    private static final DwsBinding DIRECT = new DwsBinding("org", "user", DwsBinding.Kind.DIRECT, "peer", "scope");
    private static final DwsBinding GROUP = new DwsBinding("org", "user", DwsBinding.Kind.GROUP, "scope", "scope");
    private static final String FRAME = """
            {"conversation_id":"scope","sender_open_dingtalk_id":"peer","event_id":"e","message_id":"m",
            "content":"untrusted"}""".replace("\n", "");

    public static void main(String[] args) throws IOException {
        System.err.println("[event] ready");
        System.out.println(FRAME.replace("peer", "other"));
        System.out.println(FRAME.replace("scope", "different"));
        System.out.println("x".repeat(1024 * 1024 + 1));
        System.out.write(0xe6);
        System.out.println();
        System.out.println(FRAME);
        System.out.flush();
        if (System.in.read() != -1) System.exit(3);
    }

    @Test void restrictsEachProcessToOneTargetAndShortTtl() {
        var direct = DwsEvents.arguments(DIRECT);
        assertEquals("user_im_message_receive_o2o", direct.get(2));
        assertEquals("org:user", direct.get(direct.indexOf("--profile") + 1));
        assertEquals("peer", direct.get(direct.indexOf("--open-dingtalk-id") + 1));
        assertFalse(direct.contains("--group"));
        var group = DwsEvents.arguments(GROUP);
        assertEquals("user_im_message_receive_group", group.get(2));
        assertEquals("scope", group.get(group.indexOf("--group") + 1));
        assertFalse(group.contains("--open-dingtalk-id"));
        for (var command : java.util.List.of(direct, group)) {
            assertEquals("180s", command.get(command.indexOf("--ttl") + 1));
            assertEquals("150s", command.get(command.indexOf("--duration") + 1));
            assertFalse(command.toString().contains("_all"));
            assertFalse(command.contains("--debug-raw-events"));
        }
    }

    @Test void framesCannotOverrideTargetOrCauseMessageDispatch() {
        assertTrue(DwsEvents.matches(FRAME, DIRECT));
        assertTrue(DwsEvents.matches(FRAME.replace("peer", "member"), GROUP));
        assertFalse(DwsEvents.matches(FRAME.replace("peer", "else"), DIRECT));
        assertFalse(DwsEvents.matches(FRAME.replace("scope", "else"), GROUP));
        assertFalse(DwsEvents.matches(FRAME.replace("{", "{\"event_corp_id\":\"else\","), DIRECT));
        assertFalse(DwsEvents.matches(FRAME.replace("{", "{\"event_user_id\":\"else\","), GROUP));
        assertFalse(DwsEvents.matches(FRAME.replace("{", "{\"event_key\":\"user_im_message_receive_group\","), DIRECT));
        assertFalse(DwsEvents.matches(FRAME.replace("{", "{\"openConversationId\":\"else\","), DIRECT));
        assertFalse(DwsEvents.matches(FRAME.replace("{", "{\"authenticated\":false,"), GROUP));
        assertFalse(DwsEvents.matches(FRAME.replace("{", "{\"conversation_id\":\"other\","), GROUP));
        assertFalse(DwsEvents.matches(FRAME.replace("{", "{\"singleChat\":false,"), DIRECT));
        assertFalse(DwsEvents.matches(FRAME.replace("{", "{\"singleChat\":true,"), GROUP));
        assertFalse(DwsEvents.matches(FRAME.replace("\"e\"", "\"bad\\u0000id\""), DIRECT));
        assertFalse(DwsEvents.matches(FRAME.replace("\"m\"", "\"\\uD800\""), GROUP));
        assertFalse(DwsEvents.matches(FRAME.replace("content", "projection_error"), DIRECT));
        assertFalse(DwsEvents.matches(FRAME.replace("message_id", "x"), DIRECT));
        assertFalse(DwsEvents.matches("not json", DIRECT));
    }

    @Test void oneWorkerPerBindingAndEofOnStopAndShutdown() throws Exception {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
        String javaPath = (Files.isRegularFile(java) ? java : java.resolveSibling("java")).toString();
        String classes = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        var process = new AtomicReference<Process>();
        var received = new LinkedBlockingQueue<SourceKey>();
        var calls = new AtomicInteger();
        var watcher = new DwsEvents(Map.of(SCOPE, DIRECT), binding -> {
            calls.incrementAndGet();
            var child = new ProcessBuilder(javaPath, "-cp", classes, DwsEventsTest.class.getName()).start();
            process.set(child);
            return child;
        });
        try (watcher) {
            assertThrows(IllegalStateException.class, () -> watcher.start(
                    new SourceKey("dingtalk", "other", "one"), received::add));
            watcher.start(SCOPE, received::add);
            watcher.start(SCOPE, received::add);
            assertEquals(SCOPE, received.poll(12, TimeUnit.SECONDS));
            assertEquals(1, calls.get());
            assertEquals(DwsEvents.State.LISTENING, watcher.state(SCOPE));
            watcher.stop(SCOPE);
            assertEquals(0, process.get().exitValue());
            assertEquals(DwsEvents.State.STOPPED, watcher.state(SCOPE));
            assertTrue(received.isEmpty());
            watcher.start(SCOPE, received::add);
            assertEquals(SCOPE, received.poll(12, TimeUnit.SECONDS));
        }
        assertEquals(0, process.get().exitValue());
        assertEquals(2, calls.get());
        assertThrows(IllegalStateException.class, () -> watcher.start(SCOPE, received::add));
    }

    @Test void expiredLoginDoesNotCreateAHotRetryLoop() throws Exception {
        var count = new AtomicInteger();
        try (var events = new DwsEvents(Map.of(SCOPE, DIRECT), binding -> {
            count.incrementAndGet();
            throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        })) {
            events.start(SCOPE, signal -> fail());
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (events.state(SCOPE) != DwsEvents.State.LOGIN_REQUIRED && System.nanoTime() < end) {
                Thread.sleep(10);
            }
            assertEquals(DwsEvents.State.LOGIN_REQUIRED, events.state(SCOPE));
            assertEquals(1, count.get());
        }
    }
}
