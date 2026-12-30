package org.quietcampus.teaching;

import org.quietcampus.api.PullInput.Page;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static org.quietcampus.teaching.TeachingInput.MAX_ROWS;
import static org.quietcampus.teaching.TeachingInput.checkInterrupted;
import static org.quietcampus.teaching.TeachingInput.require;

/** 浏览器拉取与本人选择的清单沿用相同修订规则，但插件标识及恢复点彼此隔离。 */
final class TeachingBatch {
    record Entry(RawItem.Kind kind, String title, String summary, Optional<Instant> due,
                 RawItem.Progress progress, String slot) {
        @Override public String toString() { return "Entry[" + kind + "]"; }
    }

    private final SourceKey source;
    private final String scope;
    private final Checkpoint previous;
    private final Map<String, Entry> entries = new LinkedHashMap<>();

    TeachingBatch(CourseBinding binding, Optional<String> cursor) {
        source = binding.source();
        scope = digest(source.pluginId(), source.account(), source.scope(),
                binding.accountLabel(), binding.course(), binding.group());
        previous = cursor.map(this::restore).orElseGet(() -> new Checkpoint(0, Map.of()));
    }

    void add(Entry entry) {
        var key = digest(scope, entry.kind().name(), entry.title(), entry.slot());
        var earlier = entries.putIfAbsent(key, entry);
        require(earlier == null || earlier.equals(entry));
    }

    Page page(Instant now) throws InterruptedException {
        require(!entries.isEmpty() && entries.size() <= MAX_ROWS);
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
}
