package org.quietcampus.core;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.PushInput;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.api.InputFailure;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class PluginCatalogTest {
    record Reader(String id, int apiMajor) implements PullInput {
        public Origin origin() { return Origin.DEMO; }

        public Page pull(SourceKey source, Optional<String> cursor) {
            return new Page(List.of(), Optional.empty(), false);
        }
    }

    static class Writer implements ActionOutput {
        public String id() { return "writer"; }
        public Origin origin() { return Origin.LIVE; }
        public int apiMajor() { return 1; }
        public Set<String> supportedActions() { return Set.of("demo"); }
        public Outcome execute(Request request) { throw new AssertionError("Implicit execution"); }
    }

    static class Stream extends Writer implements PushInput {
        public String id() { return "stream"; }
        public Subscription subscribe(SourceKey key, Consumer<RawItem> sink, Consumer<InputFailure> error) {
            throw new AssertionError("Implicit subscription");
        }
    }

    @Test
    void acceptsSeparateAndCombinedCapabilitiesWithoutRunningThem() {
        var input = new Reader("reader", 1);
        var catalog = new PluginCatalog(List.of(input, new Writer(), new Stream()));
        assertEquals(Set.of("reader", "writer", "stream"), catalog.ids());
        assertSame(input, catalog.requirePull("reader", CampusPlugin.Origin.DEMO));
        assertThrows(IllegalArgumentException.class,
                () -> catalog.requirePull("writer", CampusPlugin.Origin.LIVE));
        assertThrows(IllegalArgumentException.class,
                () -> catalog.requirePull("reader", CampusPlugin.Origin.LIVE));
    }

    @Test
    void refusesDuplicatesAndUnsupportedVersions() {
        var first = new Reader("sample", 1);
        assertThrows(IllegalArgumentException.class, () -> new PluginCatalog(List.of(first, first)));
        assertThrows(IllegalArgumentException.class, () -> new PluginCatalog(List.of(new Reader("old", 0))));
    }
}
