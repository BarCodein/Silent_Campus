package org.quietcampus.app;

import org.quietcampus.api.CourseConnector.Match;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.PullInput.Page;
import org.quietcampus.core.InboxStore;
import org.quietcampus.core.PluginCatalog;
import org.quietcampus.core.SourceState;
import org.quietcampus.core.SyncService;
import org.quietcampus.desktop.WorkspaceCourses;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

import static org.quietcampus.api.InputFailure.Reason.INVALID_DATA;
import static org.quietcampus.app.CourseConnectorHost.Slot.PUBLIC;

/** The confirmed snapshot runs through the normal sync transaction, never the browser or scheduler. */
record CourseImport(SourceState before, Optional<Match> previous, Page page) implements PullInput {
    @Override public String id() { return PUBLIC.platform; }
    @Override public int apiMajor() { return API_MAJOR; }
    @Override public Origin origin() { return Origin.LIVE; }
    @Override public String toString() { return "CourseImport[private]"; }

    void validate(InboxStore store) throws InputFailure {
        if (page.hasMore() || page.nextCursor().isEmpty() || !before.equals(store.state(PUBLIC.source))
                || previous.isEmpty() && before.generation() != 0) throw new InputFailure(INVALID_DATA);
        var rows = new HashMap<ItemKey, RawItem>();
        for (var item : page.items()) {
            if (!PUBLIC.source.equals(item.key().source()) || rows.put(item.key(), item) != null
                    || item.kind() != RawItem.Kind.QUIZ && item.kind() != RawItem.Kind.ASSIGNMENT) {
                throw new InputFailure(INVALID_DATA);
            }
        }
        // A full list cannot silently drop an existing row or rewind its revision.
        for (var old : store.items(PUBLIC.source)) {
            var current = rows.get(old.key());
            if (current == null || current.kind() != old.kind() || current.revision() < old.revision()) {
                throw new InputFailure(INVALID_DATA);
            }
        }
    }

    WorkspaceCourses.Summary summary() {
        return WorkspaceCourses.Summary.count(page.items(), previous.isPresent());
    }

    @Override public Page pull(SourceKey source, Optional<String> cursor) throws InputFailure {
        if (!source.equals(PUBLIC.source) || !cursor.equals(before.cursor())) throw new InputFailure(INVALID_DATA);
        return page;
    }

    boolean save(InboxStore store, Clock clock) {
        var catalog = new PluginCatalog(List.of(this));
        catalog.enable(id());
        try {
            var sync = new SyncService(catalog, store, clock, origin());
            return sync.pullOnce(PUBLIC.source).status() == SourceState.Status.CURRENT;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
