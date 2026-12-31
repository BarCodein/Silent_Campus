package org.quietcampus.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.time.Clock;
import java.time.Duration;

import org.quietcampus.desktop.WorkspaceCommand;

import static org.quietcampus.app.ImEvent.*;

/** 分别核对 D 的合成假设与宿主策略。提醒仅写临时合成库。 */
final class ImCrossCheck {
    private record Sequence(App app, Channel channel, long session) {}
    private record Expected(int rows, int reminders) {}
    private record Outcome(int ordinary, int gap, int restart) {}

    private ImCrossCheck() {}

    static void check(List<ImEvent> rows) throws IOException {
        var expectations = readExpected(Path.of("target-round8/D/expected-reminders.tsv"));
        var sequences = new LinkedHashMap<Sequence, List<ImEvent>>();
        for (var row : rows) {
            var key = new Sequence(row.platform(), row.channel(), row.session());
            sequences.computeIfAbsent(key, ignored -> new ArrayList<>()).add(row);
        }
        if (!sequences.keySet().equals(expectations.keySet())) throw new IllegalArgumentException();
        int gap = 0, restart = 0, ordinary = 0;
        for (var entry : sequences.entrySet()) {
            var result = compare(entry.getValue());
            var expected = expectations.get(entry.getKey());
            int laboratory = result.ordinary() + result.gap() + result.restart();
            if (expected.rows() != entry.getValue().size() || expected.reminders() != laboratory) {
                throw new IllegalStateException("Unexpected synthetic result");
            }
            gap += result.gap();
            restart += result.restart();
            ordinary += result.ordinary();
        }
        int refused = checkNegative(Path.of("tools/p0/im-r8/negative"));
        int delivered = verifyDelivery(rows);
        if (delivered != ordinary) throw new IllegalStateException("Inconsistent host delivery");
        System.out.printf("IM_D_COMPARE sequences=%d rows=%d lab=%d host=%d missingBaseline=%d "
                        + "needsRestart=%d invalidRejected=%d receipts=%d reopenedDuplicates=0%n", sequences.size(),
                rows.size(), ordinary + gap + restart, ordinary, gap, restart, refused, delivered);
    }

    private static int verifyDelivery(List<ImEvent> rows) throws IOException {
        // 一次只接一个通道。切换通道后复用同一个合成仓库，检验跨通道、跨来源同号隔离。
        Path scratch = Files.createTempDirectory("im-replay-");
        int count = 0;
        for (int pass = 0; pass <= 1; pass++) {
            var clock = Clock.offset(Clock.systemUTC(), Duration.ofHours(pass));
            for (var channel : Channel.values()) {
                var delivery = new ImPreviewTest.Delivery();
                try (var host = new ImPreview(scratch, clock, channel)) {
                    for (var input : rows) {
                        if (input.channel() != channel) continue;
                        var outcome = host.receive(input);
                        host.snapshot();
                        int before = delivery.received.size();
                        host.deliver(delivery);
                        boolean expected = pass == 0 && outcome == ImGate.Result.ALERT;
                        if (delivery.received.size() != before + (expected ? 1 : 0)) {
                            throw new IllegalStateException("Unexpected reminder count");
                        }
                        if (!expected) continue;
                        var alert = delivery.received.lastEntry();
                        if (!alert.getValue().equals(ImPreview.key(input))) {
                            throw new IllegalStateException("Wrong source");
                        }
                        host.execute(new WorkspaceCommand.Reminder(alert.getKey(), Optional.empty()))
                                .toCompletableFuture().join();
                    }
                    count += host.receipts();
                }
            }
        }
        return count;
    }

    private static Outcome compare(List<ImEvent> events) {
        var channel = events.getFirst().channel();
        int ordinary = 0, gap = 0, restart = 0;
        // 只有这个离线对照组模拟“缺口后仍在线、重新打开时已获新授权”。
        // 不能通过 BASELINE 恢复宿主授权。宿主路径始终由另一个独立实例运行。
        var seen = new java.util.HashSet<String>();
        boolean blocked = false;
        try (var gate = new ImGate(ImRun.scope(channel), ignored -> {})) {
            for (var event : events) {
                var actual = gate.receive(event);
                boolean predicted = false;
                switch (event.event()) {
                    case BASELINE -> blocked = false;
                    case CLOSE, REVOKE -> blocked = true;
                    case ARRIVE -> predicted = seen.add(event.id()) && !blocked && event.kind() != Kind.UNKNOWN;
                    case UPDATE, REMOVE -> seen.add(event.id());
                    case GAP -> { }
                }
                if (actual == ImGate.Result.ALERT && !predicted) throw new IllegalStateException("Unexpected alert");
                if (!predicted) continue;
                switch (actual) {
                    case ALERT -> ordinary++;
                    case GAP -> gap++;
                    case CLOSED -> restart++;
                    default -> throw new IllegalStateException("Unexplained difference");
                }
            }
        }
        return new Outcome(ordinary, gap, restart);
    }

    private static Map<Sequence, Expected> readExpected(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > 256 * 1024) {
            throw new IllegalArgumentException();
        }
        List<String> lines = Files.readAllLines(path);
        if (!lines.getFirst().startsWith("sequence\tsource\tplatform\tchannel\tsession\tevents\treminders\t")) {
            throw new IllegalArgumentException();
        }
        var result = new LinkedHashMap<Sequence, Expected>();
        for (var line : lines.subList(1, lines.size())) {
            var cells = line.split("\t");
            var key = new Sequence(App.valueOf(cells[2]), Channel.valueOf(cells[3]), Long.parseLong(cells[4]));
            if (result.put(key, new Expected(Integer.parseInt(cells[5]), Integer.parseInt(cells[6]))) != null) {
                throw new IllegalArgumentException();
            }
        }
        return result;
    }

    private static int checkNegative(Path root) throws IOException {
        int checked = 0;
        if (Files.isSymbolicLink(root)) throw new IllegalArgumentException();
        try (var paths = Files.newDirectoryStream(root, "*.jsonl")) {
            for (var file : paths) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IllegalArgumentException();
                try {
                    ImEvent.batch(file);
                } catch (IllegalArgumentException invalid) {
                    checked++;
                    continue;
                }
                throw new IllegalStateException("Bad fixture accepted");
            }
        }
        if (checked == 0) throw new IllegalArgumentException();
        return checked;
    }
}
