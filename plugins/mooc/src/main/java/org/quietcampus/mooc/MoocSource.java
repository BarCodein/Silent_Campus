package org.quietcampus.mooc;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Only pre-existing, synthetic observations. Neither method may open an attempt. */
public interface MoocSource {
    Snapshot list(Binding binding, Optional<Long> committed) throws InputFailure, InterruptedException;

    Paper preview(Binding binding, QuizInput.Target target) throws InputFailure, InterruptedException;

    enum Entry { MOOC, SPOC }
    enum Stage { SUBMISSION, PEER_REVIEW, SELF_REVIEW }
    enum Receipt { CONFIRMED, OUTSTANDING, UNKNOWN }
    enum Access { ENDED_PASSIVE, TIMED, ACTIVE, HISTORY_DISABLED, UNKNOWN }
    enum Material { TEXT, IMAGE, FORMULA, HIDDEN, MISSING }

    record Binding(SourceKey source, Entry entry, String course, String term, String contentTerm) {
        public Binding {
            if (!source.pluginId().equals("mooc") || entry == null || !alias(course)
                    || !alias(term) || !alias(contentTerm) || entry == Entry.MOOC && !term.equals(contentTerm)) {
                throw new IllegalArgumentException("Invalid course binding");
            }
        }

        @Override public String toString() { return "Binding[" + entry + "]"; }
    }

    static boolean alias(String value) {
        return value != null && value.matches("[a-zA-Z0-9_-]{1,80}");
    }

    /** Full snapshot, even on resume. References are explicit source-term claims on this entry. */
    record Snapshot(Binding binding, List<String> references, long generation, boolean complete, List<Row> rows) {
        public Snapshot {
            references = List.copyOf(references);
            rows = List.copyOf(rows);
        }

        @Override public String toString() { return "Snapshot[size=" + rows.size() + "]"; }
    }

    /** Revision covers the whole observation including access and batch. Receipt is stage-specific. */
    record Row(String task, RawItem.Kind kind, Stage stage, long revision, String title,
               Optional<Instant> due, Receipt receipt, Integer remaining, Integer score,
               Access access, Optional<String> batch) {
        @Override public String toString() { return "Row[redacted]"; }
    }

    record Paper(Binding binding, QuizInput.Target target, Access access, int declaredSize, List<Block> blocks) {
        public Paper { blocks = List.copyOf(blocks); }
        @Override public String toString() { return "Paper[size=" + blocks.size() + "]"; }
    }

    record Block(String id, QuizInput.Kind kind, Material material, String prompt, List<Option> options) {
        public Block { options = List.copyOf(options); }
        @Override public String toString() { return "Block[redacted]"; }
    }

    record Option(String id, Material material, String text) {
        @Override public String toString() { return "Option[redacted]"; }
    }
}
