package org.quietcampus.dingtalk;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.InputFailure;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class DwsEventLeaseTest {
    private static final DwsBinding OWNER = new DwsBinding("org", "user", DwsBinding.Kind.GROUP, "scope", "scope");
    private static final String READY = "[event] ready event_key=user_im_message_receive_group bus_pid=99 subscribe_id=one";
    private static final String EMPTY = """
            {"identity":{"corp_id":"org","user_id":"user"},"subscriptions":[]}""";
    private static final String ACTIVE = EMPTY.replace("[]", """
            [{"event_key":"user_im_message_receive_group","subscribe_id":"one","status":"active"}]""");
    private static final String PREVIEW = "{\"subscribe_id\":\"one\"}";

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

    @Test void explicitSingleTargetFlagsRequireExactBooleansAndACompletePreview() throws Exception {
        var sample = """
                {"action":"sample","all":false,"dry_run":true,"identity":"account","subscribe_id":"one"}""";
        var client = new Client(EMPTY, ACTIVE, sample, ACTIVE, "ok", EMPTY);
        var lease = new DwsEventLease(OWNER, client);
        assertTrue(lease.ready(READY));
        assertTrue(lease.release());
        assertEquals(1, client.requests.stream().filter(cmd -> cmd.contains("--yes")).count());
        for (var invalid : List.of(sample.replace("false", "true"), sample.replace("true", "false"),
                sample.replace("false", "\"false\""), sample.replace("true", "\"true\""),
                sample.replace("\"all\":false,", ""), sample.replace("\"dry_run\":true,", ""),
                sample.replace("one", "other"), sample.replace("{", "{\"ids\":[\"two\"],"))) {
            var bad = new Client(EMPTY, ACTIVE, invalid);
            var guard = new DwsEventLease(OWNER, bad);
            assertTrue(guard.ready(READY));
            assertFalse(guard.release());
            assertTrue(bad.requests.stream().noneMatch(cmd -> cmd.contains("--yes")));
        }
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

    @Test void delayedRemovalIsVerifiedWithoutSendingASecondStop() throws Exception {
        var client = new Client(EMPTY, ACTIVE, PREVIEW, ACTIVE, "ok", ACTIVE, EMPTY);
        var lease = new DwsEventLease(OWNER, client);
        assertTrue(lease.ready(READY));
        assertTrue(lease.release());
        assertTrue(lease.release());
        assertEquals(List.of("status", "status", "stop", "status", "stop", "status", "status"),
                client.requests.stream().map(cmd -> cmd.get(1)).toList());
        assertEquals(1, client.requests.stream().filter(cmd -> cmd.contains("--yes")).count());
    }

    @Test void stillActiveAfterBoundedChecksIsNeverReportedClean() throws Exception {
        var client = new Client(EMPTY, ACTIVE, PREVIEW, ACTIVE, "ok", ACTIVE, ACTIVE, ACTIVE);
        var lease = new DwsEventLease(OWNER, client);
        assertTrue(lease.ready(READY));
        assertFalse(lease.release());
        assertFalse(lease.release());
        assertEquals(8, client.requests.size());
        assertEquals(DwsEventLease.Stage.CONFIRMATION, lease.stage());
        assertEquals(1, client.requests.stream().filter(cmd -> cmd.contains("--yes")).count());
    }

    @Test void consumerCanExpireWhilePreviewOrStopIsInFlight() throws Exception {
        for (String phase : List.of("--dry-run", "--yes")) {
            var client = new Client(EMPTY, ACTIVE, PREVIEW, ACTIVE, "ok", EMPTY);
            var lease = new DwsEventLease(OWNER, cmd -> {
                if (cmd.contains(phase)) {
                    client.requests.add(cmd);
                    client.replies.clear();
                    client.replies.add(EMPTY);
                    return new DwsHistoryReader.Reply(2, "");
                }
                return client.run(cmd);
            });
            assertTrue(lease.ready(READY));
            assertTrue(lease.release());
            assertEquals("status", client.requests.getLast().get(1));
            assertEquals(phase.equals("--yes") ? 1 : 0,
                    client.requests.stream().filter(cmd -> cmd.contains("--yes")).count());
        }
    }

    @Test void lostStopReplyAndTransientStatusErrorOnlyRetryTheRead() throws Exception {
        var stops = new AtomicInteger();
        var client = new Client(EMPTY, ACTIVE, PREVIEW, ACTIVE, EMPTY);
        var unavailable = new AtomicInteger();
        var lease = new DwsEventLease(OWNER, cmd -> {
            if (cmd.contains("--yes")) {
                stops.incrementAndGet();
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            if (stops.get() > 0 && unavailable.getAndIncrement() == 0) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            return client.run(cmd);
        });
        assertTrue(lease.ready(READY));
        assertTrue(lease.release());
        assertEquals(1, stops.get());
        assertEquals(2, unavailable.get());
    }

    @Test void scopeChangeDuringVerificationIsNotRetriedOrTakenAsAbsence() throws Exception {
        var client = new Client(EMPTY, ACTIVE, PREVIEW, ACTIVE, "ok", ACTIVE, EMPTY.replace("org", "other"), EMPTY);
        var lease = new DwsEventLease(OWNER, client);
        assertTrue(lease.ready(READY));
        assertEquals(InputFailure.Reason.INVALID_DATA, assertThrows(InputFailure.class, lease::release).reason());
        assertFalse(lease.release());
        assertEquals(7, client.requests.size());
    }

    @Test void conflictingReadyDuringPreviewRevokesAuthorityToStop() throws Exception {
        var current = new AtomicReference<DwsEventLease>();
        var client = new Client(EMPTY, ACTIVE, PREVIEW, ACTIVE, "ok", EMPTY);
        var lease = new DwsEventLease(OWNER, cmd -> {
            if (cmd.contains("--dry-run")) {
                var accepted = new AtomicBoolean();
                var competing = Thread.startVirtualThread(() ->
                        accepted.set(current.get().ready(READY.replace("one", "two"))));
                assertTrue(competing.join(java.time.Duration.ofSeconds(2)));
                assertFalse(accepted.get());
            }
            return client.run(cmd);
        });
        current.set(lease);
        assertTrue(lease.ready(READY));
        assertFalse(lease.release());
        assertEquals(DwsEventLease.Stage.CONTESTED, lease.stage());
        assertTrue(client.requests.stream().noneMatch(cmd -> cmd.contains("--yes")));
    }

    @Test void escapedAllOrBlankPreviewDescriptorsAndContradictoryIdentityCannotAuthorizeStop() throws Exception {
        for (String preview : List.of(
                "{\"subscribe_id\":\"one\",\"action\":\"stop \\u002d\\u002dall\"}",
                "{\"subscribe_id\":\"one\",\"identity\":\" \"}",
                "{\"subscribe_id\":\"one\",\"action\":\"stop\\nother\"}")) {
            var client = new Client(EMPTY, ACTIVE, preview, ACTIVE, "ok", EMPTY);
            var lease = new DwsEventLease(OWNER, client);
            assertTrue(lease.ready(READY));
            assertFalse(lease.release());
            assertEquals(DwsEventLease.Stage.PREVIEW, lease.stage());
            assertTrue(client.requests.stream().noneMatch(cmd -> cmd.contains("--yes")));
        }
        for (String field : List.of("\"user_id\":\"other\"", "\"paginationKnown\":false")) {
            var client = new Client(EMPTY.replace("\"subscriptions\"", field + ",\"subscriptions\""));
            assertThrows(InputFailure.class, () -> new DwsEventLease(OWNER, client));
        }
        for (String field : List.of("\"authenticated\":false", "\"accountUserId\":\"other\"")) {
            var client = new Client(EMPTY.replace("\"corp_id\"", field + ",\"corp_id\""));
            assertThrows(InputFailure.class, () -> new DwsEventLease(OWNER, client));
        }
        var client = new Client(EMPTY, ACTIVE.replace("\"status\"", "\"user_id\":\"other\",\"status\""),
                PREVIEW, ACTIVE, "ok", EMPTY);
        var lease = new DwsEventLease(OWNER, client);
        assertTrue(lease.ready(READY));
        assertThrows(InputFailure.class, lease::release);
        assertTrue(client.requests.stream().noneMatch(cmd -> cmd.contains("stop")));
    }

    @Test void incompleteOrMalformedPreviewFieldsNeverAuthorizeStop() throws Exception {
        for (String preview : List.of("{\"subscribe_id\":\"one\",}",
                "{\"subscribe_id\":\"one\" \"action\":\"sample\"}",
                "{\"subscribe_id\":\"one\",\"action\":\"\\uD800\"}",
                "{\"subscribe_id\":\"one\",\"identity\":\"first\",\"identity\":\"second\"}")) {
            var client = new Client(EMPTY, ACTIVE, preview, ACTIVE, "ok", EMPTY);
            var lease = new DwsEventLease(OWNER, client);
            assertTrue(lease.ready(READY));
            assertFalse(lease.release());
            assertEquals(DwsEventLease.Stage.PREVIEW, lease.stage());
            assertTrue(client.requests.stream().noneMatch(cmd -> cmd.contains("--yes")));
        }
    }

    @Test void anUnfamiliarStateNeverPermitsStopAndCannotProveRemoval() throws Exception {
        String changing = ACTIVE.replace("active", "in transition");
        var earlier = new Client(EMPTY, changing);
        var unknown = new DwsEventLease(OWNER, earlier);
        assertTrue(unknown.ready(READY));
        assertThrows(InputFailure.class, unknown::release);
        assertTrue(earlier.requests.stream().noneMatch(cmd -> cmd.contains("stop")));
        var later = new Client(EMPTY, ACTIVE, PREVIEW, ACTIVE, "ok", changing, EMPTY);
        var stopped = new DwsEventLease(OWNER, later);
        assertTrue(stopped.ready(READY));
        assertTrue(stopped.release());
        assertEquals(7, later.requests.size());
        assertEquals(1, later.requests.stream().filter(cmd -> cmd.contains("--yes")).count());
    }
}
