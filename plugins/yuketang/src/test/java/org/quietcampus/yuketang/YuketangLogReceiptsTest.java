package org.quietcampus.yuketang;

import org.junit.jupiter.api.Test;
import org.quietcampus.api.InputFailure;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class YuketangLogReceiptsTest {
    private static final String FIRST = """
            {"errcode":0,"data":{"has_more":true,"activities":[{"title":"题  一"}]}}
            """;
    private static final String LAST = """
            {"errcode":0,"data":{"has_more":false,"list":[{"title":"题二"}]}}
            """;
    private static final YuketangLogRowView ONE = new YuketangLogRowView("one", 1, "题 一", "");
    private static final YuketangLogRowView TWO = new YuketangLogRowView("two", 1, "题二", "");

    @Test void onlyTheCompletePanelInReceiptOrderCanFinish() throws Exception {
        var proof = new YuketangLogReceipts("test");
        assertFalse(proof.complete(List.of(), 0));
        proof.accept(0, FIRST);
        assertFalse(proof.complete(List.of(ONE), 1));
        proof.accept(1, LAST);
        assertFalse(proof.complete(List.of(TWO), 2));
        assertFalse(proof.complete(List.of(TWO, TWO), 2));
        assertTrue(proof.complete(List.of(ONE, TWO), 2));
        assertThrows(InputFailure.class, () -> proof.complete(List.of(TWO, ONE), 2));
        assertThrows(InputFailure.class, () -> proof.complete(List.of(ONE, TWO, TWO), 2));
    }

    @Test void equalCountsCannotHideStaleHeadings() {
        var proof = new YuketangLogReceipts("test");
        proof.accept(0, LAST);
        var failure = assertThrows(InputFailure.class, () -> proof.complete(List.of(ONE), 1));
        assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
        assertFalse(failure.toString().contains("题"));
    }

    @Test void replayGapAndResponsesAfterTerminalInvalidateTheWholeRead() {
        for (int wrong : List.of(0, 2)) {
            var proof = new YuketangLogReceipts("test");
            proof.accept(0, FIRST);
            proof.accept(wrong, FIRST);
            proof.accept(1, LAST);
            assertThrows(InputFailure.class, () -> proof.complete(List.of(ONE, TWO), 2));
        }
        var after = new YuketangLogReceipts("test");
        after.accept(0, LAST);
        after.accept(1, LAST);
        assertThrows(InputFailure.class, () -> after.complete(List.of(TWO), 1));
    }

    @Test void applicationErrorsAndIncompleteRecordsCannotBecomeEmptySuccess() {
        for (String response : List.of("{}", LAST.replace(":0", ":1"),
                LAST.replace("false", "null"), LAST.replace("题二", "   "),
                LAST.replace("title", "other"), LAST.replace("{\"title\":\"题二\"}", ""))) {
            var proof = new YuketangLogReceipts("test");
            proof.accept(0, response);
            assertThrows(InputFailure.class, () -> proof.complete(List.of(TWO), 1));
        }
    }
}
