package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.domain.SourceKey;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class LocalGroupsTest extends RuleFixture {
    final LocalGroups groups = new LocalGroups();
    final Optional<String> sender = Optional.of("verified-synthetic");
    final Optional<String> none = Optional.empty();
    final LocalGroups.Labels roles = new LocalGroups.Labels(true, true, Optional.of("  课程甲  "));

    @Test
    void groupRolesRequireVerifiedSenderAndNeverTrustDisplayText() {
        groups.assign(FIRST, none, roles);
        var unknown = groups.resolve(FIRST, none, EMPTY);
        assertEquals(Optional.of("课程甲"), unknown.courseAlias());
        assertFalse(unknown.context().teacher());
        assertFalse(unknown.context().importantContact());
        groups.assign(FIRST, sender, roles);
        var recognized = groups.resolve(FIRST, sender, EMPTY);
        assertTrue(recognized.context().teacher());
        assertTrue(recognized.context().importantContact());
        assertEquals(MessageDecision.Delivery.URGENT,
                RULES.evaluate(message("课前讨论"), recognized.context()).delivery());
        assertEquals(MessageDecision.Delivery.SILENT,
                RULES.evaluate(message("verified-synthetic 老师"), groups.resolve(FIRST, none, EMPTY).context()).delivery());
        assertFalse(groups.resolve(FIRST, Optional.of("peer"), EMPTY).context().teacher());
        assertThrows(IllegalArgumentException.class, () -> groups.assign(FIRST, Optional.of(" "), roles));
    }

    @Test
    void privateChannelCanBeLabeledButDoesNotCrossAnySourceBoundary() {
        var direct = new MessageContext(true, false, false, false, none, Optional.of(NOW), none);
        groups.assign(FIRST, none, roles);
        assertTrue(groups.resolve(FIRST, none, direct).context().teacher());
        for (var foreign : List.of(SECOND, new SourceKey(FIRST.pluginId(), "b", FIRST.scope()),
                new SourceKey("other", FIRST.account(), FIRST.scope()))) {
            assertEquals(direct, groups.resolve(foreign, none, direct).context());
            assertTrue(groups.resolve(foreign, none, direct).courseAlias().isEmpty());
        }
        groups.remove(FIRST, none);
        assertEquals(direct, groups.resolve(FIRST, none, direct).context());
    }

    @Test
    void senderAliasOverridesDisplayOnlyAndCannotCreateAnAutomaticMerge() {
        var store = new MemoryTasks();
        var processor = new TaskProcessor(store, RULES);
        var taskOnly = new MessageContext(false, true, false, false, none, Optional.of(NOW), Optional.of("same"));
        for (var item : List.of(A, B)) {
            groups.assign(item.source(), none, roles);
            groups.assign(item.source(), sender, new LocalGroups.Labels(false, false, Optional.of("本地别名")));
            var matched = groups.resolve(item.source(), sender, taskOnly);
            assertEquals(Optional.of("本地别名"), matched.courseAlias());
            assertEquals(taskOnly, matched.context());
            processor.process(work(item, 1, "报告", NOW), matched.context());
        }
        assertEquals(2, store.tasks.size());
        assertEquals(TEACHER, groups.resolve(FIRST, sender, TEACHER).context());
        groups.remove(FIRST, sender);
        assertEquals(Optional.of("课程甲"), groups.resolve(FIRST, sender, TEACHER).courseAlias());
    }

    @Test
    void stateRoundTripRestoresLabelsWithoutExposingSourceOrSenderInDiagnostics() {
        var source = new SourceKey("offline", "synthetic-user", "synthetic-channel");
        groups.assign(source, sender, roles);
        var state = groups.exportState();
        var restored = new LocalGroups(state);
        assertEquals(state, restored.exportState());
        assertEquals(roles, restored.labels(source, sender));
        var bytes = Base64.getUrlDecoder().decode(state);
        assertFalse(new String(bytes, StandardCharsets.ISO_8859_1).contains("synthetic"));
        assertFalse(restored.resolve(source, sender, EMPTY).toString().contains("课程甲"));
        assertFalse(roles.toString().contains("课程甲"));
        bytes[8] ^= 1;
        var error = assertThrows(IllegalArgumentException.class,
                () -> new LocalGroups(Base64.getUrlEncoder().encodeToString(bytes)));
        assertEquals("Invalid local group state", error.getMessage());
        restored.assign(source, sender, new LocalGroups.Labels(false, false, none));
        assertEquals(new LocalGroups().exportState(), restored.exportState());
    }

    @Test
    void invalidOrInvisibleAliasesAreNotPersisted() {
        for (String invalid : List.of("  ", "甲\n乙", "x".repeat(129))) {
            assertThrows(IllegalArgumentException.class,
                    () -> new LocalGroups.Labels(false, false, Optional.of(invalid)));
        }
    }
}
