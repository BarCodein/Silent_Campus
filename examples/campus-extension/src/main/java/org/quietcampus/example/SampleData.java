package org.quietcampus.example;

import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.ItemKey;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 仅限固定合成来源。没有网络、文件、配置或业务数据库访问。 */
final class SampleData {
    static final String ARCHIVE = "offline.archive";
    private static final Instant OBSERVED = Instant.parse("2026-12-30T02:00:00Z");
    private static final ConcurrentHashMap<UUID, Confirmation> RECEIPTS = new ConcurrentHashMap<>();

    private record Confirmation(ItemKey target, String action) {}

    private SampleData() {}

    static PullInput.Page read(String pluginId, SourceKey source, Optional<String> cursor,
                               boolean readReceipts) throws InputFailure {
        if (!source.pluginId().equals(pluginId) || !source.account().equals("demo")) throw invalid();
        if (source.scope().equals("course")) {
            if (cursor.isEmpty()) {
                var item = new RawItem(new ItemKey(source, "material-1"), 1, RawItem.Kind.MESSAGE,
                        "模拟课程资料", "请整理资料", OBSERVED, Optional.empty(), RawItem.Progress.UNKNOWN);
                return new PullInput.Page(List.of(item), Optional.of("seen-1"), false);
            }
            if (!cursor.get().equals("seen-1")) throw invalid();
            return new PullInput.Page(List.of(), cursor, false);
        }
        if (!readReceipts || cursor.isPresent() || !source.scope().startsWith("receipt-")) throw invalid();
        String token = source.scope().substring("receipt-".length());
        UUID operation;
        try {
            operation = UUID.fromString(token);
        } catch (IllegalArgumentException malformed) {
            throw invalid();
        }
        if (!operation.toString().equals(token)) throw invalid();
        var receipt = RECEIPTS.get(operation);
        if (receipt == null) return new PullInput.Page(List.of(), Optional.empty(), false);
        // 只返回经过精确白名单核对的合成字段。账号、范围、目标键为本示例固定值。
        var item = new RawItem(new ItemKey(source, token), 1, RawItem.Kind.OTHER,
                receipt.target().source().pluginId(), receipt.action(), OBSERVED,
                Optional.empty(), RawItem.Progress.DONE);
        return new PullInput.Page(List.of(item), Optional.empty(), false);
    }

    static ActionOutput.Outcome archive(String pluginId, ActionOutput.Request request) {
        var expected = new ItemKey(new SourceKey(pluginId, "demo", "course"), "material-1");
        if (!request.target().equals(expected) || !request.action().equals(ARCHIVE)
                || !request.parameters().isEmpty()) return ActionOutput.Outcome.REJECTED;
        var confirmation = new Confirmation(expected, ARCHIVE);
        var previous = RECEIPTS.putIfAbsent(request.operationId(), confirmation);
        return previous == null || previous.equals(confirmation)
                ? ActionOutput.Outcome.CONFIRMED : ActionOutput.Outcome.REJECTED;
    }

    static void clear() {
        RECEIPTS.clear();
    }

    private static InputFailure invalid() {
        return new InputFailure(InputFailure.Reason.INVALID_DATA);
    }
}
