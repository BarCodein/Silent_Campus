package org.quietcampus.desktop;

import org.quietcampus.domain.SourceKey;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/** Temporary directory choices contain no remote identifiers. No read until explicit consent. */
public interface WorkspaceChats {
    record Choice(UUID id, String name, boolean direct) {
        @Override public String toString() { return "Choice[direct=" + direct + "]"; }
    }

    CompletionStage<List<Choice>> load();
    void discard();
    CompletionStage<WorkspaceSnapshot> change(Set<SourceKey> expected, Set<SourceKey> stop, List<Choice> add);
    CompletionStage<WorkspaceSnapshot> setGroupMode(SourceKey source, GroupMode expected, GroupMode desired);
}
