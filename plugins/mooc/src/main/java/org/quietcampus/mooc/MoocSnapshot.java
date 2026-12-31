package org.quietcampus.mooc;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.api.QuizInput.Target;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.*;
import java.util.regex.Pattern;

import static org.quietcampus.api.CourseConnector.*;
import static org.quietcampus.domain.RawItem.Progress.*;
import static org.quietcampus.mooc.MoocConnector.*;

record MoocSnapshot(String term, List<Row> rows, boolean explicitEmpty) {
    MoocSnapshot { rows = List.copyOf(rows); }

    record Row(String id, String title, String details, String passiveBatch) {}

    record Segment(String term, int number, int pages, int total, List<Row> rows) {
        Segment { rows = List.copyOf(rows); }
    }

    // Merge a complete read only. Browser pagination remains blocked without an audited page source.
    static MoocSnapshot merge(String term, List<Segment> segments) throws InputFailure {
        require(!term.isBlank());
        available(!segments.isEmpty() && segments.size() <= 2000);
        int total = segments.getFirst().total();
        require(total > 0 && total <= 2000);
        record Key(boolean quiz, String id) {}
        var rows = new LinkedHashMap<Key, Row>();
        int number = 0;
        for (var segment : segments) {
            number++;
            require(term.equals(segment.term()) && segment.total() == total);
            available(segment.pages() == segments.size() && segment.number() == number
                    && !segment.rows().isEmpty() && segment.rows().size() <= total);
            var onPage = new HashSet<Key>();
            int before = rows.size();
            for (var row : segment.rows()) {
                require(row.id().matches("[1-9][0-9]{0,23}"));
                boolean quiz = row.title().contains("测试") || row.title().contains("测验");
                require(quiz != row.title().contains("作业"));
                var key = new Key(quiz, row.id());
                require(onPage.add(key));
                var old = rows.putIfAbsent(key, row);
                require(old == null || old.equals(row));
            }
            available(rows.size() > before && rows.size() <= total);
        }
        available(rows.size() == total);
        return new MoocSnapshot(term, List.copyOf(rows.values()), false);
    }
    record Preview(Target target, int position, String batch) {}
    private record Version(long number, String digest) {}
    private record Entry(RawItem item, String digest, int position, String batch) {}

    private static final Pattern DUE = Pattern.compile("(?:(互评|提交|作答)\\s*)?截止时间[：:\\s]+(\\d{4}/\\d{2}/\\d{2} \\d{2}:\\d{2})(?![:\\d])");
    private static final Pattern COUNT = Pattern.compile("有效提交次数[：:\\s]*(\\d+)\\s*/\\s*(\\d+)");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu/MM/dd HH:mm")
            .withResolverStyle(ResolverStyle.STRICT);

    static String hash(Object... fields) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (var field : fields) {
                String value = field.toString();
                digest.update((value.length() + ":" + value).getBytes(StandardCharsets.UTF_8));
            }
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    private String scope(Context context, Binding b) throws InputFailure {
        require(!term.isBlank());
        return hash(context.accountLabel(), b.source().account(), b.source().scope(),
                b.section(), b.course(), b.group(), term);
    }

    // Only the host's committed cursor advances the per-item sequence.
    private Map<String, Version> previous(Optional<String> cursor, String scope) throws InputFailure {
        var map = new HashMap<String, Version>();
        if (cursor.isEmpty()) return map;
        String token = cursor.get();
        require(token.length() < 500_000 && token.startsWith("m2." + scope + "."));
        int last = token.lastIndexOf('.');
        require(hash(token.substring(0, last)).equals(token.substring(last + 1)));
        String[] parts = token.substring(0, last).split("\\.", -1);
        require(parts.length >= 2 && parts[1].equals(scope));
        for (int i = 2; i < parts.length; i++) {
            String part = parts[i];
            var fields = part.split(":", -1);
            require(fields.length == 3 && fields[0].length() == 43 && fields[2].length() == 43);
            long number = Long.parseLong(fields[1]);
            require(number > 0 && number < Long.MAX_VALUE
                    && map.put(fields[0], new Version(number, fields[2])) == null);
        }
        return map;
    }

    PullInput.Page page(Context context, Binding binding, Optional<String> cursor) throws InputFailure {
        String scope = scope(context, binding);
        var old = previous(cursor, scope);
        var next = new StringBuilder("m2.").append(scope);
        var items = new ArrayList<RawItem>();
        for (var pair : entries(context, binding).entrySet()) {
            var entry = pair.getValue();
            var row = entry.item();
            var prior = old.remove(pair.getKey());
            long number = prior == null ? 1 : prior.number() + (prior.digest().equals(entry.digest()) ? 0 : 1);
            next.append('.').append(pair.getKey()).append(':').append(number).append(':').append(entry.digest());
            items.add(new RawItem(row.key(), number, row.kind(), row.title(), row.body(), row.observedAt(),
                    row.dueAt(), row.progress()));
        }
        available(old.isEmpty());
        return new PullInput.Page(items, Optional.of(next + "." + hash(next)), false);
    }

    Optional<Preview> preview(Context context, Binding binding, ItemKey key, long revision, RawItem selected)
            throws InputFailure {
        var entry = entries(context, binding).get(key.localId());
        require(entry != null && revision > 0);
        var current = entry.item();
        if (selected != null) {
            if (entry.batch().isEmpty()) return Optional.empty();
            require(current.kind() == selected.kind() && current.title().equals(selected.title())
                    && current.body().equals(selected.body()) && current.dueAt().equals(selected.dueAt())
                    && current.progress() == selected.progress());
        }
        if (entry.batch().isEmpty()) return Optional.empty();
        String attempt = "single." + hash(key.localId(), revision, entry.digest(), entry.batch());
        return Optional.of(new Preview(new Target(key, revision, attempt), entry.position(), entry.batch()));
    }

    private Map<String, Entry> entries(Context context, Binding binding) throws InputFailure {
        available(!rows.isEmpty() || explicitEmpty);
        require(rows.size() <= 2000 && rows.isEmpty() == explicitEmpty);
        var result = new TreeMap<String, Entry>();
        String scope = scope(context, binding);
        Instant now = context.clock().instant();
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            String title = row.title();
            require(!title.isBlank() && title.length() <= 512
                    && title.codePoints().noneMatch(c -> Character.getType(c) == Character.FORMAT || Character.isISOControl(c)));
            boolean quiz = title.contains("测试") || title.contains("测验");
            require(quiz != title.contains("作业"));
            var kind = quiz ? RawItem.Kind.QUIZ : RawItem.Kind.ASSIGNMENT;
            var dates = dates(row.details(), context.clock().getZone());
            String identity;
            if (!row.id().isEmpty()) {
                require(row.id().matches("[1-9][0-9]{0,23}"));
                identity = hash(scope, kind, "id", row.id());
            } else {
                require(dates.containsKey(false));
                identity = hash(scope, kind, "evidence", title, dates.get(false));
            }
            var lines = row.details().lines().map(String::strip).toList();
            boolean yes = lines.contains("本人已提交") || lines.contains("已提交");
            boolean no = lines.contains("本人未提交") || lines.contains("未提交");
            var counts = COUNT.matcher(row.details());
            String count = "";
            if (counts.find()) {
                int used = Integer.parseInt(counts.group(1)), total = Integer.parseInt(counts.group(2));
                require(used <= total && !counts.find());
                count = " 有效提交次数 " + used + "/" + total;
                // Attempt counts describe usage. Only an explicit personal status proves progress.
                if (!binding.section().equals("mooc")) {
                    yes |= used > 0;
                    no |= used == 0;
                }
            }
            require(!(yes && no));
            boolean unknown = row.details().contains("提交结果未知");
            String batch = quiz && !unknown && lines.contains("已结束") && dates.containsKey(false)
                    && now.isAfter(dates.get(false)) ? row.passiveBatch() : "";
            require(batch.isEmpty() || batch.matches("[A-Za-z0-9_-]{1,80}"));
            String preview = batch.isEmpty() ? "" : " · 单题回顾 " + hash(identity, batch).substring(0, 16);
            add(result, binding, identity, kind, title, "提交" + count + preview, now, dates.get(false),
                    unknown ? UNKNOWN : yes ? DONE : no ? OPEN : UNKNOWN, i, batch);
            boolean reviewed = lines.contains("已互评") || lines.contains("本人已互评");
            boolean pending = lines.contains("未互评") || lines.contains("本人未互评");
            boolean reviewUnknown = binding.section().equals("mooc") && lines.contains("互评结果未知");
            if (dates.containsKey(true) || reviewed || pending || reviewUnknown) {
                require(!quiz && !(reviewed && pending));
                add(result, binding, identity, kind, title + " · 互评", "互评", now, dates.get(true),
                        reviewUnknown ? UNKNOWN : reviewed ? DONE : pending ? OPEN : UNKNOWN, i, "");
            }
        }
        return result;
    }

    private static void add(Map<String, Entry> result, Binding binding, String identity, RawItem.Kind kind,
                            String title, String body, Instant now, Instant due, RawItem.Progress progress,
                            int position, String batch) throws InputFailure {
        String id = hash(identity, body.startsWith("互评") ? "peer" : "submission");
        var item = new RawItem(new ItemKey(binding.source(), id), 1, kind, title, body, now,
                Optional.ofNullable(due), progress);
        require(result.put(id, new Entry(item, hash(kind, title, body, item.dueAt(), progress, batch),
                position, batch)) == null);
    }

    private static Map<Boolean, Instant> dates(String text, ZoneId zone) throws InputFailure {
        var values = new HashMap<Boolean, Instant>();
        var matcher = DUE.matcher(text);
        while (matcher.find()) {
            boolean peer = "互评".equals(matcher.group(1)) || matcher.group(1) == null
                    && text.lastIndexOf("学生互评", matcher.start()) > text.lastIndexOf("截止时间", matcher.start() - 1);
            try {
                var date = LocalDateTime.parse(matcher.group(2), DATE);
                var offsets = zone.getRules().getValidOffsets(date);
                require(offsets.size() == 1 && values.put(peer, date.toInstant(offsets.getFirst())) == null);
            } catch (java.time.DateTimeException invalid) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
        }
        require(!matcher.replaceAll("").contains("截止时间"));
        require(!values.containsKey(true) || !values.containsKey(false) || !values.get(true).isBefore(values.get(false)));
        return values;
    }
}
