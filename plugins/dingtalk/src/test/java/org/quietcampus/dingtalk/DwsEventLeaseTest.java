package org.quietcampus.dingtalk;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.InputFailure;

import java.util.ArrayDeque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DwsEventLeaseTest {
    private static final DwsBinding OWNER = new DwsBinding("org", "user", DwsBinding.Kind.GROUP, "scope", "scope");
    private static final String READY = "[event] ready event_key=user_im_message_receive_group bus_pid=99 subscribe_id=one";
    private static final String EMPTY = """
            {"identity":{"corp_id":"org","user_id":"user"},"subscriptions":[]}""";
    private static final String ACTIVE = EMPTY.replace("[]", """
            [{"event_key":"user_im_message_receive_group","subscribe_id":"one","status":"active"}]""");

    private static class Client implements DwsEventLease.Control {
        final ArrayDeque<String> replies;
        final java.util.List<List<String>> requests = new java.util.ArrayList<>();

        Client(String... replies) { this.replies = new ArrayDeque<>(List.of(replies)); }

        public DwsHistoryReader.Reply run(List<String> command) {
            assertEquals("org:user", command.get(command.indexOf("--profile") + 1));
            assertFalse(command.contains("--all"));
            requests.add(command);
            return new DwsHistoryReader.Reply(0, replies.removeFirst());
        }
    }

    @Test void stopsOnlyTheOwnedSubscriptionAfterPreviewAndRechecks() throws Exception {
        var client = new Client(EMPTY, ACTIVE,
                "{\"action\":\"sample\",\"identity\":\"synthetic\",\"subscribe_id\":\"one\"}", ACTIVE, "ok", EMPTY);
        var lease = new DwsEventLease(OWNER, client);
        assertTrue(lease.ready(READY));
        assertTrue(lease.release());
        assertEquals(6, client.requests.size());
        assertTrue(client.requests.get(2).contains("--dry-run"));
        assertEquals("status", client.requests.get(3).get(1));
        assertTrue(client.requests.get(4).contains("--yes"));
        assertEquals(List.of("event", "stop", "one"), client.requests.get(4).subList(0, 3));
        assertEquals("status", client.requests.getLast().get(1));
    }

    @Test void earlierClientAndOtherProfilesAreNeverTouched() {
        for (var row : List.of(ACTIVE, EMPTY.replace("org\"", "other\""), "{}")) {
            var client = new Client(row);
            assertThrows(InputFailure.class, () -> new DwsEventLease(OWNER, client));
            assertEquals(1, client.requests.size());
        }
    }

    @Test void rejectsUntrustedOrMissingIdentifiers() throws Exception {
        var client = new Client(EMPTY);
        var lease = new DwsEventLease(OWNER, client);
        for (var row : List.of(READY.replace("one", "--all"), READY.replace("group", "o2o"),
                READY + " subscribe_id=one", "message: " + READY, "[event] ready")) {
            assertFalse(lease.ready(row));
        }
        assertFalse(lease.release());
        assertEquals(1, client.requests.size());
    }

    @Test void unrelatedOrIncompleteStatusAndAmbiguousReadyNeverProveOwnership() throws Exception {
        for (var status : List.of(EMPTY.replace("{\"identity\"", "{\"partial\":true,\"identity\""),
                EMPTY.replace("[]", "[],\"hasMore\":true"), EMPTY.replace("[]", "[],\"error\":\"private\""))) {
            assertThrows(InputFailure.class, () -> new DwsEventLease(OWNER, new Client(status)));
        }
        var client = new Client(EMPTY);
        var lease = new DwsEventLease(OWNER, client);
        assertFalse(lease.ready(READY.replace("ready", "ready-for-other")));
        assertTrue(lease.ready(READY));
        assertFalse(lease.ready(READY.replace("one", "two")));
        assertFalse(lease.release());
        assertEquals(1, client.requests.size());
    }

    @Test void requiresStructuredSingleTargetAndRechecksOwnershipAfterPreview() throws Exception {
        for (String preview : List.of("error: one", "{\"message\":\"one\",\"subscribe_id\":\"other\"}",
                "{\"subscribe_id\":\"one\",\"action\":\"stop --all\"}",
                "{\"subscribe_id\":\"one\",\"all\":true}", "{\"subscribe_id\":\"one\",\"ids\":[\"other\"]}",
                "{\"subscribe_id\":\"one\",\"event_key\":\"other\"}", "{\"subscribe_id\":\"one\",\"ok\":false}")) {
            var client = new Client(EMPTY, ACTIVE, preview);
            var lease = new DwsEventLease(OWNER, client);
            assertTrue(lease.ready(READY));
            assertFalse(lease.release());
            assertEquals(3, client.requests.size());
        }
        var changed = new Client(EMPTY, ACTIVE, "{\"subscribe_id\":\"one\"}", ACTIVE.replace("group", "o2o"));
        var lease = new DwsEventLease(OWNER, changed);
        assertTrue(lease.ready(READY));
        assertFalse(lease.release());
        assertEquals(4, changed.requests.size());
        assertTrue(changed.requests.stream().noneMatch(cmd -> cmd.contains("--yes")));
    }

    @Test void neverReusesAProvenIdOrAddressesAnotherSubscription() throws Exception {
        String prior = EMPTY.replace("[]", "[{\"event_key\":\"other\",\"subscribe_id\":\"mine\"}]");
        String both = ACTIVE.replace("[{", "[{\"event_key\":\"other\",\"subscribe_id\":\"mine\"},{");
        var client = new Client(prior, both, "{\"subscribe_id\":\"one\"}", both, "ok", prior);
        var lease = new DwsEventLease(OWNER, client);
        assertFalse(lease.ready(READY.replace("one", "mine")));
        assertTrue(lease.ready(READY));
        assertTrue(lease.release());
        assertTrue(lease.release());
        assertEquals(1, client.requests.stream().filter(cmd -> cmd.contains("--yes")).count());
        assertTrue(client.requests.stream().noneMatch(cmd -> cmd.contains("mine")));
    }

    @Test void noStopForMismatchedPreviewChangedTypeOrMissingSubscription() throws Exception {
        for (var response : List.of("someone", "stop --all one", "unrelated")) {
            var client = new Client(EMPTY, ACTIVE, response);
            var lease = new DwsEventLease(OWNER, client);
            assertTrue(lease.ready(READY));
            assertFalse(lease.release());
            assertEquals(3, client.requests.size());
        }
        var changed = new Client(EMPTY, ACTIVE.replace("group", "o2o"));
        var lease = new DwsEventLease(OWNER, changed);
        assertTrue(lease.ready(READY));
        assertFalse(lease.release());
        var gone = new Client(EMPTY, EMPTY);
        var expired = new DwsEventLease(OWNER, gone);
        assertTrue(expired.ready(READY));
        assertTrue(expired.release());
        assertEquals(2, gone.requests.size());
    }
}
