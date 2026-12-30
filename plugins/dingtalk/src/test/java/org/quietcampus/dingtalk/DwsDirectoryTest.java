package org.quietcampus.dingtalk;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.InputFailure;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DwsDirectoryTest {
    @Test void confirmedDirectPollingUsesOnlyTheExactConversationAndNoPeerSearch() throws Exception {
        var source = new org.quietcampus.domain.SourceKey("dingtalk", "test", "direct");
        var start = java.time.Instant.parse("2026-12-30T02:03:04Z");
        var query = new HistoryReader.Query(source, start, start.plusSeconds(10), java.util.Optional.empty());
        var binding = new DwsBinding("org", "user", DwsBinding.Kind.DIRECT, "ignored-peer", "cid-demo");
        var args = new DwsHistoryCommand(binding, query, 1, true).arguments();
        assertEquals("cid-demo", args.get(args.indexOf("--open-conversation-id") + 1));
        assertEquals("1", args.get(args.indexOf("--limit") + 1));
        assertFalse(args.contains("--group") || args.contains("--user") || args.contains("ignored-peer"));
        assertTrue(new DwsHistoryCommand(binding, query, 1).arguments().contains("--open-dingtalk-id"));
        for (var other : List.of(new DwsBinding("org", "user", DwsBinding.Kind.GROUP, "cid-demo", "cid-demo"),
                new DwsBinding("org", "user", DwsBinding.Kind.DIRECT, "peer", "display-name"))) {
            assertThrows(InputFailure.class, () -> new DwsHistoryCommand(other, query, 1, true));
        }
    }

    private static final String AUTH = """
            {"authenticated":true,"corp_id":"org","user_id":"user"}""";
    private static final String GROUPS = """
            {"complete":true,"groups":[{"name":"实验小组","conversationId":"class"}]}""";
    private static final String DIRECT = """
            {"complete":true,"chats":[{"name":"合成联系人","openConversationId":"direct"}]}""";
    private static final String SEARCH = """
            {"data":{"complete":true,"users":[{"openDingTalkId":"peer"}]}}""";
    private static final String INFO = """
            {"success":true,"result":{"conversationInfo":{"singleChat":true,"openConversationId":"direct"}}}""";

    private static class Fixture implements DwsDirectory.Reader {
        final List<String> calls = new ArrayList<>();
        String auth = AUTH;
        String groups = GROUPS;
        String dm = DIRECT;
        String search = SEARCH;
        String info = INFO;

        @Override public DwsHistoryReader.Reply read(List<String> args) {
            String name = args.get(1);
            calls.add(name);
            if (!name.equals("status")) assertEquals("org:user", args.get(args.indexOf("--profile") + 1));
            return new DwsHistoryReader.Reply(0, switch (name) {
                case "status" -> auth;
                case "+my-groups" -> groups;
                case "+chat-list" -> dm;
                case "+search-user" -> search;
                case "+conversation-info" -> info;
                default -> throw new AssertionError("Unexpected endpoint");
            });
        }
    }

    @Test void additionsRequireSameAccountBeforeDirectoryAndHideCurrentSelections() throws Exception {
        var fixture = new Fixture();
        var owner = new DwsBinding("org", "user", DwsBinding.Kind.GROUP, "class", "class");
        try (var directory = new DwsDirectory(fixture)) {
            var choices = directory.additionsFor(owner, List.of(owner));
            assertEquals(1, choices.size());
            assertEquals(DwsBinding.Kind.DIRECT, choices.getFirst().kind());
            fixture.calls.clear();
            fixture.auth = AUTH.replace("user_id\":\"user", "user_id\":\"other");
            assertThrows(InputFailure.class, () -> directory.additionsFor(owner, List.of()));
            assertEquals(List.of("status"), fixture.calls);
            assertThrows(InputFailure.class, () -> directory.resolve(choices));
        }
    }

    @Test void noReadBeforeLoadAndNoUnselectedLookup() throws Exception {
        var fixture = new Fixture();
        var directory = new DwsDirectory(fixture);
        assertTrue(fixture.calls.isEmpty());
        var choices = directory.load();
        assertEquals(2, choices.size());
        assertFalse(choices.toString().contains("实验"));
        assertFalse(choices.toString().contains("联系人"));
        var group = choices.getFirst();
        var result = directory.resolve(List.of(group));
        assertEquals(1, result.size());
        assertEquals("class", result.get(group.id()).targetId());
        assertFalse(fixture.calls.contains("+search-user"));
        directory.close();
        assertThrows(InputFailure.class, () -> directory.resolve(choices));
        assertThrows(InputFailure.class, directory::load);
    }

    @Test void privateDirectoryChecksEnrolledAccountBeforeAnyListingAndNeverLoadsGroups() throws Exception {
        var fixture = new Fixture();
        try (var directory = new DwsDirectory(fixture)) {
            var expected = new DwsBinding("org", "user", DwsBinding.Kind.GROUP, "class", "class");
            fixture.auth = AUTH.replace("org", "other");
            assertThrows(InputFailure.class, () -> directory.loadDirectFor(expected));
            assertEquals(List.of("status"), fixture.calls);
            fixture.auth = AUTH;
            var selected = directory.loadDirectFor(expected);
            assertEquals(1, selected.size());
            assertEquals(DwsBinding.Kind.DIRECT, selected.getFirst().kind());
            assertEquals("peer", directory.resolve(selected).get(selected.getFirst().id()).targetId());
            assertEquals(2, fixture.calls.stream().filter("+chat-list"::equals).count());
            assertFalse(fixture.calls.contains("+my-groups"));
            assertEquals(2, directory.load().size());
        }
    }

    @Test void resolvesPrivatePeerOnlyAfterVerifyingItsConversation() throws Exception {
        var fixture = new Fixture();
        try (var directory = new DwsDirectory(fixture)) {
            var choices = directory.load();
            var result = directory.resolve(choices);
            assertEquals(new DwsBinding("org", "user", DwsBinding.Kind.DIRECT, "peer", "direct"),
                    result.get(choices.getLast().id()));
            fixture.info = INFO.replace("direct", "different");
            assertThrows(InputFailure.class, () -> directory.resolve(choices));
            fixture.info = INFO;
            fixture.search = SEARCH.replace("true", "false");
            assertThrows(InputFailure.class, () -> directory.resolve(choices));
        }
    }

    @Test void completedDirectCandidatesWithUnknownPaginationRequireIndependentPeerVerification() throws Exception {
        var fixture = new Fixture();
        var page = DIRECT.replace("\"chats\"", "\"count\":1,\"paginationKnown\":false,"
                + "\"truncated\":false,\"hasMore\":false,\"chats\"");
        try (var directory = new DwsDirectory(fixture)) {
            fixture.dm = page;
            var selection = List.of(directory.load().getLast());
            fixture.search = "{\"data\":{\"complete\":true,\"users\":[]}}";
            assertThrows(InputFailure.class, () -> directory.resolve(selection));
            fixture.search = SEARCH;
            assertEquals("peer", directory.resolve(selection).get(selection.getFirst().id()).targetId());
            for (String invalid : List.of(page.replace("\"count\":1", "\"count\":2"),
                    page.replace("\"hasMore\":false", "\"hasMore\":true"),
                    page.replace("\"truncated\":false,", ""), page.replace("\"truncated\":false", "\"truncated\":true"),
                    page.replace("\"count\":1", "\"nextPageToken\":\"next\",\"count\":1"))) {
                fixture.dm = invalid;
                assertThrows(InputFailure.class, directory::load);
            }
        }
    }

    @Test void refusesUnknownTamperedRepeatedAndStaleChoicesBeforeReadingMore() throws Exception {
        var fixture = new Fixture();
        try (var directory = new DwsDirectory(fixture)) {
            var stale = directory.load().getFirst();
            var original = directory.load().getFirst();
            int requests = fixture.calls.size();
            for (var selection : List.of(List.of(stale), List.of(original, original),
                    List.of(new DwsDirectory.Option(UUID.randomUUID(), original.name(), original.kind())),
                    List.of(new DwsDirectory.Option(original.id(), "替换", original.kind())),
                    List.of(new DwsDirectory.Option(original.id(), original.name(), DwsBinding.Kind.DIRECT)))) {
                assertThrows(InputFailure.class, () -> directory.resolve(selection));
            }
            assertThrows(InputFailure.class, () -> directory.resolve(List.of()));
            assertEquals(requests, fixture.calls.size());
        }
    }

    @Test void ambiguousNamesOrChangedMembershipFailClosed() throws Exception {
        var fixture = new Fixture();
        try (var directory = new DwsDirectory(fixture)) {
            var all = directory.load();
            fixture.groups = GROUPS.replace("class", "other");
            assertThrows(InputFailure.class, () -> directory.resolve(all));
            fixture.groups = GROUPS.replace("}]", "},{\"name\":\"实验小组\",\"conversationId\":\"other\"}]");
            assertThrows(InputFailure.class, () -> directory.resolve(all));
            fixture.groups = GROUPS;
            fixture.auth = AUTH.replace("org", "else");
            assertThrows(InputFailure.class, () -> directory.resolve(all));
        }
    }

    @Test void ambiguousOriginalChoiceDoesNotBecomeSafeWhenOtherEntryDisappears() throws Exception {
        for (String name : List.of("实验小组", " 实验小组　", "实验\u200B小组")) {
            var fixture = new Fixture();
            fixture.groups = GROUPS.replace("}]", "},{\"name\":\"" + name + "\",\"conversationId\":\"other\"}]");
            try (var directory = new DwsDirectory(fixture)) {
                var selected = directory.load().getFirst();
                fixture.groups = GROUPS;
                assertThrows(InputFailure.class, () -> directory.resolve(List.of(selected)));
                assertFalse(fixture.calls.contains("+search-user"));
            }
        }
    }

    @Test void directoryAndPeerChecksRejectContradictoryCoverageIdentityAndNestedErrors() throws Exception {
        var fixture = new Fixture();
        try (var directory = new DwsDirectory(fixture)) {
            for (String field : List.of("\"hasMore\":true", "\"nextPageToken\":\"more\"",
                    "\"paginationKnown\":false", "\"accountUserId\":\"other\"", "\"corp_id\":\"other\"",
                    "\"count\":2")) {
                fixture.groups = GROUPS.replace("\"groups\"", field + ",\"groups\"");
                assertThrows(InputFailure.class, directory::load);
            }
            fixture.groups = GROUPS;
            var options = directory.load();
            for (String field : List.of("\"partial\":true", "\"hasMore\":true", "\"warnings\":[\"private\"]",
                    "\"accountUserId\":\"other\"", "\"success\":false")) {
                fixture.search = SEARCH.replace("\"users\"", field + ",\"users\"");
                assertThrows(InputFailure.class, () -> directory.resolve(options));
            }
            fixture.search = SEARCH;
            fixture.info = INFO.replace("\"singleChat\"", "\"error\":\"private\",\"singleChat\"");
            assertThrows(InputFailure.class, () -> directory.resolve(options));
        }
    }

    @Test void distinguishesLoggedOutFromUnknownOrExpiringCredentials() throws Exception {
        try (var directory = new DwsDirectory(args -> new DwsHistoryReader.Reply(2, "{\"authenticated\":false}"))) {
            assertEquals(InputFailure.Reason.LOGIN_REQUIRED, assertThrows(InputFailure.class, directory::load).reason());
        }
        var fixture = new Fixture();
        try (var directory = new DwsDirectory(fixture)) {
            fixture.auth = "{}";
            assertEquals(InputFailure.Reason.INVALID_DATA, assertThrows(InputFailure.class, directory::load).reason());
            fixture.auth = AUTH.replace("}", ",\"refresh_token_valid\":true}");
            assertEquals(2, directory.load().size());
            fixture.auth = AUTH.replace("}", ",\"token_valid\":false,\"refresh_token_valid\":false}");
            assertEquals(InputFailure.Reason.LOGIN_REQUIRED, assertThrows(InputFailure.class, directory::load).reason());
        }
    }

    @Test void failedReloadInvalidatesPriorOptionsAndDoesNotLeakRawOutput() throws Exception {
        var fixture = new Fixture();
        try (var directory = new DwsDirectory(fixture)) {
            var saved = directory.load();
            for (String invalid : List.of(DIRECT.replace("true", "false"), "{\"error\":\"私有内容\"}", "broken")) {
                fixture.dm = invalid;
                var failure = assertThrows(InputFailure.class, directory::load);
                assertFalse(failure.toString().contains("私有内容"));
                assertThrows(InputFailure.class, () -> directory.resolve(saved));
            }
            fixture.auth = "{\"authenticated\":false}";
            assertEquals(InputFailure.Reason.LOGIN_REQUIRED,
                    assertThrows(InputFailure.class, directory::load).reason());
        }
    }
}
