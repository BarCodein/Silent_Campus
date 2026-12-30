package org.quietcampus.teaching;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

abstract class TeachingInput implements PullInput {
    static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    static final int MAX_ROWS = 256;
    private final CourseBinding binding;
    private final TeachingReader reader;
    private final Clock clock;
    private final String scope;

    TeachingInput(String id, CourseBinding binding, TeachingReader reader, Clock clock) {
        this.binding = Objects.requireNonNull(binding);
        this.reader = Objects.requireNonNull(reader);
        this.clock = Objects.requireNonNull(clock);
        var source = binding.source();
        require(id.equals(source.pluginId()));
        scope = digest(id, source.account(), source.scope(), binding.accountLabel(), binding.course(), binding.group());
    }

    @Override public final String id() { return binding.source().pluginId(); }
    @Override public final int apiMajor() { return API_MAJOR; }
    @Override public final Origin origin() { return Origin.LIVE; }

    record Entry(RawItem.Kind kind, String title, String summary, Optional<Instant> due,
                 RawItem.Progress progress, String slot) {
        @Override public String toString() { return "Entry[" + kind + "]"; }
    }

    abstract Entry parse(TeachingReader.Row row, Instant observed);

    @Override
    public final Page pull(SourceKey source, Optional<String> cursor) throws InputFailure, InterruptedException {
        checkInterrupted();
        try {
            require(binding.source().equals(source));
            var previous = cursor.map(this::restore).orElseGet(() -> new Checkpoint(0, Map.of()));
            TeachingReader.View view;
            try {
                view = reader.read(binding);
            } catch (RuntimeException failure) {
                checkInterrupted();
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            checkInterrupted();
            require(binding.equals(view.observed()) && !view.rows().isEmpty() && view.rows().size() <= MAX_ROWS);
            var now = clock.instant();
            var entries = new LinkedHashMap<String, Entry>();
            for (var row : view.rows()) {
                var entry = parse(row, now);
                var key = digest(scope, entry.kind().name(), entry.title(), entry.slot());
                var earlier = entries.putIfAbsent(key, entry);
                require(earlier == null || earlier.equals(entry));
            }
            var items = new ArrayList<RawItem>();
            long generation = Math.incrementExact(previous.generation());
            var next = new StringBuilder("t1.").append(scope).append('.').append(generation);
            for (var pair : entries.entrySet()) {
                var key = pair.getKey();
                var value = pair.getValue();
                var stamp = digest(value.summary(), value.due().toString(), value.progress().name());
                var known = previous.rows().get(key);
                long revision = known != null && stamp.equals(known.stamp()) ? known.revision() : generation;
                next.append('.').append(key).append('.').append(stamp).append('.').append(revision);
                items.add(new RawItem(new ItemKey(source, key), revision, value.kind(), value.title(),
                        value.summary(), now, value.due(), value.progress()));
            }
            checkInterrupted();
            return new Page(items, Optional.of(next + "." + digest(next.toString())), false);
        } catch (RuntimeException invalid) {
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
    }

    private record Version(String stamp, long revision) {}
    private record Checkpoint(long generation, Map<String, Version> rows) {}

    // 从已提交游标恢复，失败重试不依赖进程时钟或未提交的内存状态。
    private Checkpoint restore(String encoded) {
        require(encoded.length() <= 40_000);
        var tokens = encoded.split("[.]", -1);
        int end = tokens.length - 1;
        require(end >= 6 && end % 3 == 0 && end <= 3 * (MAX_ROWS + 1));
        require(tokens[0].equals("t1") && tokens[1].equals(scope)
                && tokens[end].equals(digest(encoded.substring(0, encoded.lastIndexOf('.')))));
        long generation = Long.parseLong(tokens[2]);
        var rows = new LinkedHashMap<String, Version>();
        for (int i = 3; i < end; i += 3) {
            long revision = Long.parseLong(tokens[i + 2]);
            require(revision > 0 && revision <= generation && tokens[i].matches("[a-f0-9]{64}")
                    && tokens[i + 1].matches("[a-f0-9]{64}"));
            require(rows.put(tokens[i], new Version(tokens[i + 1], revision)) == null);
        }
        return new Checkpoint(generation, rows);
    }

    private static String digest(String... fields) {
        try {
            var hash = MessageDigest.getInstance("SHA-256");
            for (var field : fields) {
                hash.update(Integer.toString(field.length()).getBytes(StandardCharsets.US_ASCII));
                hash.update((byte) ':');
                hash.update(field.getBytes(StandardCharsets.UTF_8));
            }
            return HexFormat.of().formatHex(hash.digest());
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException();
        }
    }

    static void require(boolean condition) {
        if (!condition) throw new IllegalArgumentException("Unverified teaching data");
    }

    static void checkInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }
}
