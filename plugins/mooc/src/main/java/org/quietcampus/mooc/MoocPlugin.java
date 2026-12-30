package org.quietcampus.mooc;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.QuizDiscovery;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.quietcampus.api.InputFailure.Reason.INVALID_DATA;
import static org.quietcampus.mooc.MoocSource.*;

public final class MoocPlugin implements PullInput, QuizDiscovery {
    public enum Gap { UNSAFE, NO_BATCH, INCOMPLETE, IMAGE, FORMULA, HIDDEN, MISSING, INVALID_QUESTION }

    private final MoocSource source;
    private final Map<SourceKey, Binding> bindings;
    private final Clock clock;
    private final Consumer<Gap> gaps;

    public MoocPlugin(MoocSource source, Collection<Binding> allowed, Clock clock, Consumer<Gap> gaps) {
        this.source = Objects.requireNonNull(source);
        this.bindings = allowed.stream().collect(Collectors.toUnmodifiableMap(Binding::source, Function.identity()));
        this.clock = Objects.requireNonNull(clock);
        this.gaps = Objects.requireNonNull(gaps);
    }

    @Override public String id() { return "mooc"; }
    @Override public int apiMajor() { return API_MAJOR; }
    @Override public Origin origin() { return Origin.DEMO; }

    @Override
    public Page pull(SourceKey key, Optional<String> cursor) throws InputFailure, InterruptedException {
        return guarded(() -> {
            Binding binding = requireBinding(key);
            String prefix = prefix(binding);
            Optional<Long> committed = cursor.map(token -> {
                if (!token.startsWith(prefix)) throw new IllegalArgumentException();
                long value = Long.parseLong(token.substring(prefix.length()));
                if (value < 0 || !token.equals(prefix + value)) throw new IllegalArgumentException();
                return value;
            });
            var snapshot = snapshot(binding, committed);
            Instant now = clock.instant();
            var items = snapshot.rows().entrySet().stream()
                    .map(e -> item(binding, e.getKey(), e.getValue(), now)).toList();
            return new Page(items, Optional.of(prefix + snapshot.generation()), false);
        });
    }

    private static String prefix(Binding b) {
        var encoder = Base64.getUrlEncoder().withoutPadding();
        return "m1." + encoder.encodeToString(b.source().account().getBytes(StandardCharsets.UTF_8)) + "."
                + encoder.encodeToString(b.source().scope().getBytes(StandardCharsets.UTF_8)) + "."
                + b.entry() + "." + b.course() + "." + b.term() + "." + b.contentTerm() + ".";
    }

    private Binding requireBinding(SourceKey key) throws InputFailure {
        Binding binding = bindings.get(key);
        if (binding == null) throw new InputFailure(INVALID_DATA);
        return binding;
    }

    private record Checked(long generation, Map<String, Row> rows) {}

    private Checked snapshot(Binding binding, Optional<Long> committed) throws InputFailure, InterruptedException {
        Snapshot page = source.list(binding, committed);
        interrupt();
        if (!binding.equals(page.binding()) || !page.complete() || page.generation() < committed.orElse(0L)
                || page.references().stream().anyMatch(ref -> !binding.contentTerm().equals(ref))
                || !binding.term().equals(binding.contentTerm()) && page.references().isEmpty()) {
            throw new InputFailure(INVALID_DATA);
        }
        var rows = new TreeMap<String, Row>();
        for (Row row : page.rows()) {
            interrupt();
            if (!alias(row.task()) || row.revision() < 0 || row.stage() == null || row.receipt() == null
                    || row.title().isBlank() || row.due() == null || row.access() == null || row.batch() == null
                    || row.kind() != RawItem.Kind.ASSIGNMENT
                    && !(row.kind() == RawItem.Kind.QUIZ && row.stage() == Stage.SUBMISSION)) {
                throw new InputFailure(INVALID_DATA);
            }
            String local = String.join(".", binding.entry().name(), binding.course(), binding.term(),
                    binding.contentTerm(), row.kind().name(), row.task(), row.stage().name());
            var prior = rows.putIfAbsent(local, row);
            if (prior != null && !prior.equals(row)) throw new InputFailure(INVALID_DATA);
        }
        return new Checked(page.generation(), rows);
    }

    private static RawItem item(Binding binding, String local, Row row, Instant now) {
        var progress = switch (row.receipt()) {
            case CONFIRMED -> RawItem.Progress.DONE;
            case OUTSTANDING -> RawItem.Progress.OPEN;
            case UNKNOWN -> RawItem.Progress.UNKNOWN;
        };
        String stage = switch (row.stage()) {
            case SUBMISSION -> "提交";
            case PEER_REVIEW -> "互评";
            case SELF_REVIEW -> "自评";
        };
        return new RawItem(new ItemKey(binding.source(), local), row.revision(), row.kind(), row.title(),
                binding.entry() + " · " + stage, now, row.due(), progress);
    }

    @Override
    public Optional<Target> locate(RawItem selected) throws InputFailure, InterruptedException {
        return guarded(() -> current(requireBinding(selected.key().source()), selected.key(),
                selected.revision(), selected));
    }

    private Optional<Target> current(Binding binding, ItemKey key, long revision, RawItem selected)
            throws InputFailure, InterruptedException {
        Row row = snapshot(binding, Optional.empty()).rows().get(key.localId());
        if (row == null || revision != row.revision() || selected != null
                && !selected.equals(item(binding, key.localId(), row, selected.observedAt()))) {
            throw new InputFailure(INVALID_DATA);
        }
        if (row.stage() != Stage.SUBMISSION || row.access() != Access.ENDED_PASSIVE) {
            gaps.accept(Gap.UNSAFE);
            return Optional.empty();
        }
        if (row.batch().filter(MoocSource::alias).isEmpty()) {
            gaps.accept(Gap.NO_BATCH);
            return Optional.empty();
        }
        return Optional.of(new Target(key, revision, row.batch().orElseThrow()));
    }

    @Override
    public Sheet read(Target target) throws InputFailure, InterruptedException {
        return guarded(() -> {
            Binding binding = requireBinding(target.item().source());
            if (!current(binding, target.item(), target.revision(), null).equals(Optional.of(target))) {
                throw new InputFailure(INVALID_DATA);
            }
            Paper paper = source.preview(binding, target);
            interrupt();
            if (!binding.equals(paper.binding()) || !target.equals(paper.target())
                    || paper.access() != Access.ENDED_PASSIVE) throw new InputFailure(INVALID_DATA);
            if (paper.declaredSize() != paper.blocks().size() || paper.blocks().isEmpty()) {
                throw missing(Gap.INCOMPLETE);
            }
            try {
                var questions = new ArrayList<Question>();
                for (Block block : paper.blocks()) {
                    interrupt();
                    requireText(block.material());
                    var choices = new ArrayList<Choice>();
                    for (Option option : block.options()) {
                        requireText(option.material());
                        choices.add(new Choice(option.id(), option.text()));
                    }
                    questions.add(new Question(block.id(), block.kind(), block.prompt(), choices));
                }
                return new Sheet(target, questions);
            } catch (IllegalArgumentException | NullPointerException malformed) {
                throw missing(Gap.INVALID_QUESTION);
            }
        });
    }

    private void requireText(Material material) throws InputFailure {
        if (material != Material.TEXT) throw missing(Gap.valueOf(material.name()));
    }

    private InputFailure missing(Gap gap) {
        gaps.accept(gap);
        return new InputFailure(INVALID_DATA);
    }

    private interface Read<T> {
        T get() throws InputFailure, InterruptedException;
    }

    private static <T> T guarded(Read<T> operation) throws InputFailure, InterruptedException {
        interrupt();
        try {
            T result = operation.get();
            interrupt();
            return result;
        } catch (RuntimeException malformed) {
            interrupt();
            throw new InputFailure(INVALID_DATA);
        }
    }

    static void interrupt() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }
}
