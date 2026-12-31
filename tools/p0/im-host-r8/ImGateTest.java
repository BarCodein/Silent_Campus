package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.app.ImEvent.*;
import static org.quietcampus.app.ImGate.Result.*;

class ImGateTest {
    static final String FIRST = """
            {"v":1,"platform":"QQ","channel":"UIA","session":1,"seq":1,"event":"ARRIVE","id":"e1","kind":"DIRECT","delayMs":15}
            """.strip();
    private final List<ImEvent> sent = new ArrayList<>();
    private static final String BASE = FIRST.replace("ARRIVE", "BASELINE")
            .replace("e1", "").replace("DIRECT", "UNKNOWN");
    private final ImGate gate = new ImGate(ImRun.scope(Channel.UIA), sent::add);

    static ImEvent item(App app, long session, long seq, Event event, String id) {
        return new ImEvent(app, Channel.UIA, session, seq, event, id,
                id.isEmpty() ? Kind.UNKNOWN : app == App.QQ ? Kind.DIRECT : Kind.GROUP, 5);
    }

    private ImGate.Result qq(int seq, Event event, String id) {
        return gate.receive(item(App.QQ, 1, seq, event, id));
    }

    @Test void acceptDFormatAndRejectWholeBadBatch(@TempDir Path root) throws Exception {
        Path file = root.resolve("example.jsonl");
        Files.writeString(file, BASE + "\r\n" + FIRST + "\r\n" + FIRST + "\r\n");
        ImEvent.batch(file).forEach(gate::receive);
        assertEquals(List.of(ImEvent.parse(FIRST)), sent);
        Files.writeString(file, BASE + "\n" + FIRST.replace("e1", "e2") + "\n" + FIRST + " another");
        assertThrows(IllegalArgumentException.class, () -> ImEvent.batch(file).forEach(gate::receive));
        assertEquals(1, sent.size());
        Files.write(file, new byte[2 * 1024 * 1024 + 1]);
        assertThrows(IllegalArgumentException.class, () -> ImEvent.batch(file));
    }

    @Test void noMixedChannelsOrImplicitActivation(@TempDir Path root) throws Exception {
        var file = root.resolve("invalid.jsonl");
        for (String data : List.of(FIRST, "\uFEFF" + BASE, BASE + "\n" + FIRST.replace("UIA", "TOAST"),
                BASE + "\n" + BASE.replace("BASELINE", "CLOSE") + "\n" + FIRST, BASE + "\n\n" + FIRST)) {
            Files.writeString(file, data);
            assertThrows(IllegalArgumentException.class, () -> ImEvent.batch(file));
        }
    }

    @ParameterizedTest @ValueSource(strings = {
            "\"v\":1", "\"\\u0076\":1", "\"text\":\"private\"", "\"url\":\"private\"",
            "\"user\":\"private\"", "\"scope\":{}", "\"name\":null", "\"nested\":[]"
    })
    void closedSchema(String extra) {
        var ex = assertThrows(IllegalArgumentException.class, () -> ImEvent.parse("{" + extra + "," + FIRST.substring(1)));
        assertEquals("Invalid synthetic event", ex.getMessage());
        assertNull(ex.getCause());
    }

    @ParameterizedTest @ValueSource(strings = {"0", "-1", "1.0", "1e0", "\"1\"", "true", "null", "9223372036854775808"})
    void positiveInteger(String number) {
        assertThrows(IllegalArgumentException.class, () -> ImEvent.parse(FIRST.replace("\"seq\":1", "\"seq\":" + number)));
    }

    @ParameterizedTest @ValueSource(strings = {"v", "platform", "kind", "session", "seq", "channel", "event", "id", "delayMs"})
    void required(String key) {
        assertThrows(IllegalArgumentException.class, () -> ImEvent.parse(FIRST.replace("\"" + key + "\"", "\"other\"")));
    }

    @Test void noHiddenPayload() {
        for (String bad : List.of(FIRST + FIRST, FIRST.replace("QQ", "private"),
                FIRST.replace("e1", "e1x"), FIRST.replace("ARRIVE", "REVOKE"),
                FIRST.replace(":15", ":-1"), FIRST.replace("DIRECT", "private"), FIRST.replace("\"v\":1", "\"v\":2"))) {
            assertThrows(IllegalArgumentException.class, () -> ImEvent.parse(bad));
        }
    }

    @Test void firstViewAndTombstonesAreQuiet() {
        assertEquals(BASELINE, qq(1, Event.BASELINE, ""));
        assertEquals(SUPPRESSED, qq(1, Event.UPDATE, "e1"));
        assertEquals(SEEN, qq(2, Event.ARRIVE, "e1"));
        assertEquals(SUPPRESSED, qq(3, Event.UPDATE, "e2"));
        assertEquals(SUPPRESSED, qq(4, Event.REMOVE, "e3"));
        assertEquals(SEEN, qq(2, Event.ARRIVE, "e3"));
        assertEquals(SEEN, qq(1, Event.ARRIVE, "e2"));
        assertTrue(sent.isEmpty());
        assertEquals(2, gate.reordered(App.QQ));
    }

    @Test void denyByDefaultAndScope() {
        var limited = new ImGate(Map.of(App.QQ, new ImGate.Grant(Channel.UIA, Set.of(Kind.DIRECT))), sent::add);
        limited.receive(item(App.QQ, 1, 1, Event.BASELINE, ""));
        assertEquals(DENIED, limited.receive(item(App.WEIXIN, 1, 1, Event.ARRIVE, "e1")));
        assertEquals(DENIED, limited.receive(ImEvent.parse(FIRST.replace("UIA", "TOAST"))));
        assertEquals(DENIED, limited.receive(ImEvent.parse(FIRST.replace("DIRECT", "GROUP"))));
        assertEquals(UNKNOWN, limited.receive(ImEvent.parse(FIRST.replace("DIRECT", "UNKNOWN").replace("e1", "e2"))));
        assertEquals(SEEN, limited.receive(ImEvent.parse(FIRST)));
        assertTrue(sent.isEmpty());
    }

    @Test void gapsRequireBaselineAndNeverReissueEarlierAlerts() {
        assertEquals(BASELINE, qq(1, Event.BASELINE, ""));
        assertEquals(ALERT, qq(1, Event.ARRIVE, "e1"));
        assertEquals(GAP, qq(2, Event.GAP, ""));
        assertEquals(GAP, qq(3, Event.ARRIVE, "e2"));
        assertEquals(STALE, qq(1, Event.BASELINE, ""));
        assertEquals(BASELINE, qq(4, Event.BASELINE, ""));
        assertEquals(SEEN, qq(5, Event.ARRIVE, "e2"));
        assertEquals(SEEN, qq(6, Event.ARRIVE, "e1"));
        assertEquals(ALERT, qq(7, Event.ARRIVE, "e4"));
        assertEquals(2, sent.size());
    }

    @Test void changedSessionAndLateCallbacks() {
        qq(1, Event.BASELINE, "");
        gate.receive(item(App.WEIXIN, 1, 1, Event.BASELINE, ""));
        assertEquals(ALERT, qq(1, Event.ARRIVE, "e1"));
        assertEquals(GAP, gate.receive(item(App.QQ, 2, 1, Event.ARRIVE, "e1")));
        assertEquals(BASELINE, gate.receive(item(App.QQ, 2, 2, Event.BASELINE, "")));
        assertEquals(STALE, qq(2, Event.ARRIVE, "e2"));
        assertEquals(ALERT, gate.receive(item(App.QQ, 2, 3, Event.ARRIVE, "e2")));
        assertEquals(REVOKED, gate.receive(item(App.QQ, 2, 4, Event.REVOKE, "")));
        assertEquals(CLOSED, gate.receive(item(App.QQ, 3, 1, Event.ARRIVE, "e3")));
        assertEquals(ALERT, gate.receive(item(App.WEIXIN, 1, 1, Event.ARRIVE, "e1")));
        assertEquals(CLOSED, gate.receive(item(App.WEIXIN, 1, 2, Event.CLOSE, "")));
        assertEquals(CLOSED, gate.receive(item(App.WEIXIN, 1, 3, Event.ARRIVE, "e2")));
        assertEquals(3, sent.size());
    }

    @Test void raceAndStop() throws Exception {
        qq(1, Event.BASELINE, "");
        var go = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int n = 0; n < 128; n++) {
                pool.submit(() -> {
                    go.await();
                    return qq(1, Event.ARRIVE, "e1");
                });
            }
            go.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
        gate.close();
        assertEquals(CLOSED, qq(2, Event.ARRIVE, "e2"));
        assertEquals(1, sent.size());
    }

    @Test void noBaselineNoAlert() {
        assertEquals(GAP, qq(1, Event.ARRIVE, "e1"));
        assertEquals(BASELINE, qq(2, Event.BASELINE, ""));
        assertEquals(SEEN, qq(3, Event.ARRIVE, "e1"));
        assertTrue(sent.isEmpty());
    }

    @Test void sinkFailureDoesNotBlindlyResend() {
        try (var broken = new ImGate(ImRun.scope(Channel.UIA), event -> {
            sent.add(event);
            throw new IllegalStateException("Unconfirmed receipt");
        })) {
            broken.receive(item(App.QQ, 1, 1, Event.BASELINE, ""));
            assertThrows(IllegalStateException.class, () -> broken.receive(item(App.QQ, 1, 2, Event.ARRIVE, "e2")));
            assertEquals(GAP, broken.receive(item(App.QQ, 1, 3, Event.ARRIVE, "e3")));
            broken.receive(item(App.QQ, 1, 4, Event.BASELINE, ""));
            assertEquals(SEEN, broken.receive(item(App.QQ, 1, 5, Event.ARRIVE, "e2")));
            assertEquals(1, sent.size());
        }
    }
}
