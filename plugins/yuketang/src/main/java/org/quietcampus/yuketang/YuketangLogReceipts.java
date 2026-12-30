package org.quietcampus.yuketang;

import org.quietcampus.api.InputFailure;

import java.util.ArrayList;
import java.util.List;

/** One classroom filter run. Keep only ordered title digests, never the response bodies. */
final class YuketangLogReceipts {
    private final String classroomId;
    private final List<String> titles = new ArrayList<>();
    private int nextPage;
    private boolean ended;
    private boolean failed;

    YuketangLogReceipts(String classroomId) {
        this.classroomId = classroomId;
    }

    String classroomId() {
        return classroomId;
    }

    synchronized void fail() {
        failed = true;
        titles.clear();
    }

    synchronized void accept(int page, String response) {
        if (failed || ended || page != nextPage) {
            fail();
            return;
        }
        try {
            var root = WireJson.object(response);
            if (root.has("errcode") && WireJson.intValue(root, "errcode") != 0) {
                throw WireJson.invalid();
            }
            var data = WireJson.objectElement(root.get("data"));
            var rows = WireJson.array(data, data.has("activities") ? "activities" : "list");
            if (rows.isEmpty() || rows.size() > 2_000 - titles.size()) {
                throw WireJson.invalid();
            }
            for (var entry : rows) {
                titles.add(digest(WireJson.requiredString(WireJson.objectElement(entry), "title")));
            }
            ended = !WireJson.bool(data, "has_more");
            nextPage++;
        } catch (InputFailure | RuntimeException invalid) {
            fail();
        }
    }

    synchronized boolean complete(List<YuketangLogRowView> rows, int distinct) throws InputFailure {
        if (failed) throw WireJson.invalid();
        if (!ended || !matchesCount(rows, distinct, titles.size())) return false;
        for (int i = 0; i < rows.size(); i++) {
            if (!titles.get(i).equals(digest(rows.get(i).title()))) throw WireJson.invalid();
        }
        return true;
    }

    // The web panel appends pages. A replaced or partially rendered frame cannot
    // complete on the strength of the running total from earlier snapshots.
    static boolean matchesCount(List<YuketangLogRowView> rows, int distinct, int required) throws InputFailure {
        if (required < 0) return false;
        if (distinct > required || rows.size() > required) throw WireJson.invalid();
        return required > 0 && distinct == required && rows.size() == required
                && rows.stream().map(YuketangLogRowView::lessonKey).distinct().count() == required;
    }

    private static String digest(String title) throws InputFailure {
        return YuketangLiveKeys.sha256(YuketangLiveParser.visibleText(title, 512));
    }
}
