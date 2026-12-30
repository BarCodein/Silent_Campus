package org.quietcampus.core.material.html;

import org.junit.jupiter.api.Test;
import org.quietcampus.core.AssignmentExchange;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HtmlMaterialAssignmentTest {
    private static final UUID REQUEST = UUID.fromString("66666666-7777-4888-8999-aaaaaaaaaaaa");

    @Test
    void htmlMaterialTravelsThroughAssignmentExchange() {
        var material = HtmlMaterial.render("""
                <p>根据下表写出每个式子的化简结果，并说明运算顺序。</p>
                <table>
                  <thead><tr><th>式子</th><th>结果</th></tr></thead>
                  <tbody><tr><td>x + x</td><td></td></tr>
                    <tr><td>2x - x</td><td></td></tr></tbody>
                </table>
                <div data-latex="x + x = 2x">x + x = 2x</div>
                """);
        assertFalse(material.requiresReview());
        assertTrue(material.markdown().contains("| 式子 | 结果 |"));
        assertTrue(material.markdown().contains("$$\nx + x = 2x\n$$"));

        var exchange = new AssignmentExchange(material.markdown(), REQUEST);
        String request = exchange.markdown();
        assertTrue(request.startsWith("requestId: " + REQUEST + "\n"));
        assertFalse(request.contains("必须分别标记待补"));
        assertTrue(request.contains("| x + x |  |"));
        assertTrue(request.contains("    $$\n    x + x = 2x\n    $$"));
        assertTrue(AssignmentExchange.instruction().contains("严格 JSON"));

        String reply = "{\"body\":\"## 化简结果\\n第一式 2x。\\n第二式 x。\","
                + "\"requestId\":\"" + REQUEST + "\",\"title\":\"式子化简\",\"version\":1,"
                + "\"warnings\":[],\"needsReview\":false}";
        var result = exchange.decode(reply);
        assertFalse(result.needsReview());
        assertTrue(result.warnings().isEmpty());
        assertEquals("式子化简", result.title());
        assertTrue(result.body().contains("第一式 2x"));
        assertEquals(result, exchange.decode(reply));
        assertFalse(result.toString().contains("式子化简"));

        String wrong = reply.replace(REQUEST.toString(), "77777777-8888-4999-8aaa-bbbbbbbbbbbb");
        var error = assertThrows(IllegalArgumentException.class, () -> exchange.decode(wrong));
        assertEquals("Invalid assignment reply", error.getMessage());
        assertNull(error.getCause());
    }

    @Test
    void htmlMaterialReviewIsEnforcedAsAnAssignmentGap() {
        var material = HtmlMaterial.render(
                "<p>根据缺图说明完成作答。</p><img alt=\"\">");
        assertTrue(material.requiresReview());

        var exchange = new AssignmentExchange(material.markdown(), REQUEST);
        assertTrue(exchange.markdown().contains("必须分别标记待补的项目为图示。"));

        String noWarning = "{\"body\":\"## 作答\\n本题缺少图示，无法给出结论。\","
                + "\"requestId\":\"" + REQUEST + "\",\"title\":\"缺图作答\",\"version\":1,"
                + "\"warnings\":[],\"needsReview\":false}";
        var rejected = assertThrows(AssignmentExchange.Rejected.class, () -> exchange.decode(noWarning));
        assertEquals(AssignmentExchange.Issue.INCOMPLETE, rejected.issue());
        assertNull(rejected.getCause());

        String withWarning = "{\"body\":\"## 作答\\n【待补】图示需补充可核对的替代描述。\","
                + "\"requestId\":\"" + REQUEST + "\",\"title\":\"缺图作答\",\"version\":1,"
                + "\"warnings\":[\"图示需补充可核对的替代描述\"],\"needsReview\":true}";
        var result = exchange.decode(withWarning);
        assertTrue(result.needsReview());
        assertEquals(List.of("图示需补充可核对的替代描述"), result.warnings());
        assertTrue(result.body().contains("【待补】"));
    }
}
