package org.quietcampus.core.material.html;

import org.junit.jupiter.api.Test;
import org.quietcampus.core.material.MaterialMarkdown;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HtmlMaterialTest {
    @Test
    void paragraphsAndBreaksPreserveVisibleOrder() {
        var result = HtmlMaterial.render(
                "<p>第一段 &amp; 说明</p><p>第二段<br>换行 &lt; 结束</p>");
        assertFalse(result.requiresReview());
        assertEquals("第一段 &amp; 说明\n\n第二段  \n换行 &lt; 结束", result.markdown());
    }

    @Test
    void listsKeepMarkersAndItemOrder() {
        var result = HtmlMaterial.render(
                "<ul><li>第一项</li><li>第二 <b>项</b></li></ul>"
                        + "<ol><li>甲</li><li>乙</li></ol>");
        assertFalse(result.requiresReview());
        assertEquals("• 第一项  \n• 第二 项\n\n1\\. 甲  \n2\\. 乙", result.markdown());
    }

    @Test
    void namedAndNumericEntitiesDecodeExactlyOnce() {
        var result = HtmlMaterial.render(
                "<p>&#x4E2D;&#25991; &amp; &lt;tag&gt; &nbsp; &alpha; &times; &divide; "
                        + "&mdash; &copy; &eacute;</p>");
        assertFalse(result.requiresReview());
        assertEquals("中文 &amp; &lt;tag&gt; \u00A0 α × ÷ — © é", result.markdown());
    }

    @Test
    void superscriptAndSubscriptBecomeFormulaFragments() {
        var result = HtmlMaterial.render("<p>H<sub>2</sub>O &amp; x<sup>2</sup></p>");
        assertFalse(result.requiresReview());
        assertEquals("H$_{\\text{2}}$O &amp; x$^{\\text{2}}$", result.markdown());

        var escaped = HtmlMaterial.render("<p>a<sup>1&amp;2</sup></p>");
        assertFalse(escaped.requiresReview());
        assertEquals("a$^{\\text{1\\&2}}$", escaped.markdown());
    }

    @Test
    void explicitLatexIsAuthoritativeAndChildrenAreNotDuplicated() {
        var result = HtmlMaterial.render(
                "<p>令 <span data-latex=\"\\frac{a}{b}\">a/b</span>，求值。</p>"
                        + "<div data-latex=\"x^2+y^2=z^2\">x²+y²=z²</div>");
        assertFalse(result.requiresReview());
        assertEquals("令 $\\frac{a}{b}$，求值。\n\n$$\nx^2+y^2=z^2\n$$", result.markdown());
        assertFalse(result.markdown().contains("a/b"));
        assertFalse(result.markdown().contains("x²+y²=z²"));

        var attributeEntity = HtmlMaterial.render(
                "<p><span data-latex=\"a &amp; b\">a &amp; b</span></p>");
        assertFalse(attributeEntity.requiresReview());
        assertEquals("$a & b$", attributeEntity.markdown());
    }

    @Test
    void unsafeExplicitLatexUsesTheExistingAmbiguousFormulaIssue() {
        var result = HtmlMaterial.render(
                "<p>公式 <span data-latex=\"\\href{javascript:alert(1)}{x}\">x</span>。</p>");
        assertTrue(result.requiresReview());
        assertTrue(result.issues().contains(MaterialMarkdown.Issue.AMBIGUOUS_FORMULA));
        assertTrue(result.markdown().contains("需人工复核"));
        assertTrue(result.markdown().contains("\\href{javascript:alert(1)}{x}"));
        assertFalse(result.markdown().contains("<script"));
    }

    @Test
    void formulaOnlySegmentsAndListItemsKeepTheirBoundaries() {
        var broken = HtmlMaterial.render(
                "<p><span data-latex=\"a\">a</span><br><span data-latex=\"b\">b</span></p>");
        assertFalse(broken.requiresReview());
        assertEquals("$a$  \n$b$", broken.markdown());

        var paragraphs = HtmlMaterial.render(
                "<p><span data-latex=\"a\">a</span></p>"
                        + "<p><span data-latex=\"b\">b</span></p>");
        assertFalse(paragraphs.requiresReview());
        assertEquals("$a$\n\n$b$", paragraphs.markdown());

        var list = HtmlMaterial.render(
                "<ul><li>计算 <span data-latex=\"x+1\">x+1</span></li><li>求解</li></ul>");
        assertFalse(list.requiresReview());
        assertEquals("• 计算 $x+1$  \n• 求解", list.markdown());
    }

    @Test
    void simpleTablesUseExplicitHeadersAndRetainRaggedRowsForReview() {
        var result = HtmlMaterial.render(
                "<table><thead><tr><th>组</th><th>值</th></tr></thead>"
                        + "<tbody><tr><td>甲</td><td>1 &amp; 2</td></tr>"
                        + "<tr><td>乙</td><td>3</td></tr></tbody></table>");
        assertFalse(result.requiresReview());
        assertEquals("""
                | 组 | 值 |
                | --- | --- |
                | 甲 | 1 &amp; 2 |
                | 乙 | 3 |""", result.markdown());

        var directRows = HtmlMaterial.render(
                "<table><tr><th>列</th></tr><tr><td>值</td></tr></table>");
        assertFalse(directRows.requiresReview());
        assertEquals("| 列 |\n| --- |\n| 值 |", directRows.markdown());

        var bodyHeader = HtmlMaterial.render(
                "<table><tbody><tr><th>列</th></tr><tr><td>值</td></tr></tbody></table>");
        assertFalse(bodyHeader.requiresReview());
        assertEquals("| 列 |\n| --- |\n| 值 |", bodyHeader.markdown());

        var ragged = HtmlMaterial.render(
                "<table><thead><tr><th>甲</th><th>乙</th></tr></thead>"
                        + "<tbody><tr><td>只有一列</td></tr></tbody></table>");
        assertTrue(ragged.requiresReview());
        assertTrue(ragged.issues().contains(MaterialMarkdown.Issue.TABLE_MISALIGNED));
        assertTrue(ragged.markdown().contains("只有一列"));

        var cellBreak = HtmlMaterial.render(
                "<table><thead><tr><th>甲</th><th>乙</th></tr></thead><tbody>"
                        + "<tr><td>上<br>下</td><td>正</td></tr></tbody></table>");
        assertTrue(cellBreak.requiresReview());
        assertTrue(cellBreak.issues().contains(MaterialMarkdown.Issue.TABLE_CELL_NEWLINE));
        assertTrue(cellBreak.markdown().contains("上\n下"));
        assertTrue(cellBreak.markdown().contains("正"));
    }

    @Test
    void imagesUseOnlyReliableLocalDescriptions() {
        var result = HtmlMaterial.render(
                "<p>见图 <img src=\"https://example.invalid/a.png\" "
                        + "alt=\"一个圆形被两条直线分割\"> 所示。</p>");
        assertFalse(result.requiresReview());
        assertEquals("见图\n\n图示（替代文字）：一个圆形被两条直线分割\n\n所示。", result.markdown());
        assertFalse(result.markdown().contains("https://"));
        assertFalse(result.markdown().contains("<img"));

        var missing = HtmlMaterial.render("<img src=\"synthetic-image://one\">");
        assertTrue(missing.requiresReview());
        assertTrue(missing.issues().contains(MaterialMarkdown.Issue.MISSING_IMAGE));
        assertTrue(missing.markdown().contains("图示缺失"));
        assertFalse(missing.markdown().contains("synthetic-image"));

        var shortCaption = HtmlMaterial.render("<img alt=\"图\">");
        assertTrue(shortCaption.requiresReview());
        assertTrue(shortCaption.issues().contains(MaterialMarkdown.Issue.IMAGE_DESCRIPTION_TOO_SHORT));

        var filename = HtmlMaterial.render("<img alt=\"diagram.png\">");
        assertTrue(filename.requiresReview());
        assertTrue(filename.issues().contains(MaterialMarkdown.Issue.MISSING_IMAGE));
        assertFalse(filename.markdown().contains("diagram.png"));

        var placeholder = HtmlMaterial.render("<img alt=\"picture\">");
        assertTrue(placeholder.requiresReview());
        assertTrue(placeholder.issues().contains(MaterialMarkdown.Issue.MISSING_IMAGE));
    }

    @Test
    void literalTextCannotBecomeHtmlOrMarkdownStructure() {
        var result = HtmlMaterial.render(
                "<p># 标题 &lt;script&gt; *星* |表| $x$ [链接](https://example.invalid)</p>");
        assertFalse(result.requiresReview());
        String markdown = result.markdown();
        assertTrue(markdown.contains("\\# 标题 &lt;script&gt;"));
        assertTrue(markdown.contains("\\*星\\*"));
        assertTrue(markdown.contains("\\|表\\|"));
        assertTrue(markdown.contains("\\$x\\$"));
        assertTrue(markdown.contains("\\[链接\\](https://example.invalid)"));
        assertFalse(markdown.contains("<script>"));
    }

    @Test
    void externalReferencesAreNeverEmittedOrResolved() {
        var link = HtmlMaterial.render(
                "<p>阅读<a href=\"https://example.invalid/private?token=SECRET\">国际单位</a>。</p>");
        assertFalse(link.requiresReview());
        assertEquals("阅读国际单位。", link.markdown());
        assertFalse(link.markdown().contains("token"));

        var image = HtmlMaterial.render(
                "<p>图<img src=\"file:///SECRET.png\" alt=\"一个圆形被两条直线分割\">完</p>");
        assertFalse(image.requiresReview());
        assertTrue(image.markdown().contains("图示（替代文字）：一个圆形被两条直线分割"));
        assertFalse(image.markdown().contains("SECRET.png"));
        assertFalse(image.markdown().contains("file:"));
    }

    @Test
    void emptyDocumentsUseTheExistingEmptyMaterialIssue() {
        for (var empty : List.of("", " \n\t ", "<p></p>", "<p> </p>", "<ul></ul>")) {
            var result = HtmlMaterial.render(empty);
            assertTrue(result.requiresReview());
            assertEquals("", result.markdown());
            assertEquals(List.of(MaterialMarkdown.Issue.EMPTY_MATERIAL), result.issues());
        }

        var nonBreakingOnly = HtmlMaterial.render("<p>&nbsp;</p>");
        assertTrue(nonBreakingOnly.requiresReview());
        assertTrue(nonBreakingOnly.issues().contains(MaterialMarkdown.Issue.EMPTY_TEXT));
    }

    @Test
    void malformedOrUnsafeMarkupIsRejectedWithoutLeakingIt() {
        var rejected = List.of(
                "<script>SECRET-01</script>",
                "<style>SECRET-02</style>",
                "<math><mi>SECRET-03</mi></math>",
                "<svg>SECRET-04</svg>",
                "<p onclick=\"SECRET-05\">x</p>",
                "<p hidden>SECRET-06</p>",
                "<span style=\"display:none\">SECRET-07</span>",
                "<p>SECRET-08</p><!-- hidden SECRET-08 -->",
                "<p>SECRET-09</p><p>",
                "<p>SECRET-10</div>",
                "<p>&bogus;SECRET-11</p>",
                "<p><img alt=\"SECRET-12\" onerror=\"x\"></p>",
                "<ul>SECRET-13</ul>",
                "<ul><li><p>SECRET-14</p></li></ul>",
                "<ul><li>甲<ul><li>SECRET-24</li></ul></li></ul>",
                "<table><thead><tr><th>SECRET-15</th></tr>"
                        + "<tr><th>x</th></tr></thead></table>",
                "<table><tbody><tr><td>SECRET-16</td></tr></tbody></table>",
                "<table><thead><tr><th colspan=\"2\">SECRET-17</th></tr></thead></table>",
                "<table><thead><tr><th><span data-latex=\"x\">SECRET-18</span></th>"
                        + "</tr></thead></table>",
                "<p><span data-latex=\"\">SECRET-19</span></p>",
                "<p><a href=\"x\" target=\"_blank\">SECRET-20</a></p>",
                "<p><span class=\"SECRET-21\">x</span></p>",
                "<p><sup><b>SECRET-22</b></sup></p>",
                "<p><span data-latex=\"x\"><script>SECRET-23</script></span></p>",
                "<!DOCTYPE html>",
                "<?xml version=\"1.0\"?>");
        for (var html : rejected) assertInvalid(html, "SECRET-");
        assertInvalid(null, "SECRET-");
    }

    @Test
    void depthInputAndOutputLimitsFailClosed() {
        String deep = "<span>".repeat(32) + "深层" + "</span>".repeat(32);
        assertEquals("深层", HtmlMaterial.render(deep).markdown());
        String tooDeep = "<span>".repeat(33) + "SECRET-DEEP" + "</span>".repeat(33);
        assertInvalid(tooDeep, "SECRET");
        assertInvalid("<b></b>".repeat(2_001), "SECRET");
        assertInvalid("SECRET-LONG-" + "a".repeat(HtmlParser.MAX_INPUT + 1), "SECRET");

        var tooLong = HtmlMaterial.render("<p>" + "*".repeat(17_000) + "</p>");
        assertTrue(tooLong.requiresReview());
        assertEquals(List.of(MaterialMarkdown.Issue.TOO_LONG), tooLong.issues());
        assertEquals("\\*".repeat(17_000), tooLong.markdown());
    }

    @Test
    void resultToStringDoesNotExposeVisibleContent() {
        var result = HtmlMaterial.render("<p>SECRET-VISIBLE-TEXT</p>");
        assertEquals("SECRET-VISIBLE-TEXT", result.markdown());
        assertFalse(result.toString().contains("SECRET"));
        assertFalse(result.toString().contains("VISIBLE"));
    }

    private static void assertInvalid(String html, String sentinel) {
        var error = assertThrows(IllegalArgumentException.class, () -> HtmlMaterial.render(html));
        assertEquals("Invalid HTML material", error.getMessage());
        assertNull(error.getCause());
        assertFalse(error.getMessage().contains(sentinel));
    }
}
