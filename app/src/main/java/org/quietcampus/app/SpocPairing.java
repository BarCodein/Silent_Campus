package org.quietcampus.app;

import org.quietcampus.api.CourseConnector;
import org.quietcampus.mooc.SpocReceipt;
import org.quietcampus.storage.PrivateWorkspace;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** One verified list for the active public course. Never grants permission to start a quiz. */
final class SpocPairing {
    static final String KEY = "teaching.spoc-list.v1";
    private static final CourseConnectorHost.Slot SLOT = CourseConnectorHost.Slot.PUBLIC;

    private SpocPairing() {}

    private static String tag(String binding) {
        return UUID.nameUUIDFromBytes((SLOT.metadata() + "\n" + binding).getBytes(StandardCharsets.UTF_8)) + "\n";
    }

    static Optional<String> address(PrivateWorkspace db) {
        var data = db.metadataBatch(Set.of(SLOT.metadata(), KEY)).values();
        String binding = data.get(SLOT.metadata());
        if (binding == null) return Optional.empty();
        String prefix = tag(binding);
        return Optional.ofNullable(data.get(KEY)).filter(value -> value.startsWith(prefix))
                .map(value -> value.substring(prefix.length())).filter(SpocReceipt::validAddress);
    }

    /** Called only after the platform confirmed owner, source term and the matching list row. */
    static boolean remember(PrivateWorkspace db, CourseConnector.Context context, String address) {
        if (context.bindings().size() != 1 || !SpocReceipt.validAddress(address)) return false;
        var course = context.bindings().getFirst();
        if (!SLOT.source.equals(course.source()) || !SLOT.section.equals(course.section())) return false;
        String binding = String.join("\n", context.accountLabel(), course.course(), course.group());
        var current = db.metadataBatch(Set.of(SLOT.metadata(), KEY));
        if (!binding.equals(current.values().get(SLOT.metadata()))) return false;
        String value = tag(binding) + address;
        if (!value.equals(current.values().get(KEY))) {
            db.updateMetadata(current.version(), Map.of(KEY, value), Set.of());
        }
        return true;
    }
}
