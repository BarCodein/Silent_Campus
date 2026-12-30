package org.quietcampus.core.material;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaterialMarkdownTest {
    @Test
    void legacyReviewMarkdownShowsTheReproducibleC61Gap() throws Exception {
        String legacy = MaterialFixtures.review(MaterialFixtures.QUESTIONS, MaterialFixtures.TARGET).markdown();

        // The old view is reproducible: pipes stay raw and a missing figure leaves no review signal.
        assertTrue(legacy.contains("表达式 | 取值；a | b | 2"));
        assertTrue(legacy.contains("观察图，选择正确的结论。"));
        assertTrue(legacy.contains("$x \\neq 1$"));
        assertFalse(legacy.contains("需人工复核"));
        assertFalse(legacy.contains("\\|"));
    }

    @Test
    void inlineAndBlockFormulasRemainStructured() {
        var result = MaterialMarkdown.render(List.of(
                new Block.Text("计算 "),
                new Block.Formula("\\frac{a}{b}", Block.FormulaMode.INLINE),
                new Block.Text(" 的值。"),
                new Block.Formula("x^2 + y^2 = z^2", Block.FormulaMode.BLOCK),
                new Block.Text("完成。")));

        assertFalse(result.requiresReview());
        assertTrue(result.issues().isEmpty());
        assertEquals("计算 $\\frac{a}{b}$ 的值。\n\n$$\nx^2 + y^2 = z^2\n$$\n\n完成。",
                result.markdown());

        String aligned = "\\begin{aligned}\na &= b \\\\\nd &= \\sqrt{a^2 + 1}\n\\end{aligned}";
        var display = MaterialMarkdown.render(List.of(
                new Block.Formula(aligned, Block.FormulaMode.BLOCK)));
        assertFalse(display.requiresReview());
        assertEquals("$$\n" + aligned + "\n$$", display.markdown());

        var escapedPercent = MaterialMarkdown.render(List.of(
                new Block.Formula("100\\% \\text{完成}", Block.FormulaMode.INLINE)));
        assertFalse(escapedPercent.requiresReview());
        assertEquals("$100\\% \\text{完成}$", escapedPercent.markdown());
    }

    @Test
    void ambiguousFormulasKeepTheirSourceInsideAnInertReviewFence() {
        for (var source : List.of("\\frac{a}{b", "\\begin{aligned} a &= b", "x < y",
                "\\href{javascript:alert(1)}{x}", "x % y", "$x$")) {
            var result = MaterialMarkdown.render(List.of(
                    new Block.Formula(source, Block.FormulaMode.INLINE)));
            assertTrue(result.issues().contains(MaterialMarkdown.Issue.AMBIGUOUS_FORMULA), source);
            assertTrue(result.requiresReview());
            assertTrue(result.markdown().contains("需人工复核"));
            assertTrue(result.markdown().contains(source));
        }

        var inlineNewline = MaterialMarkdown.render(List.of(
                new Block.Formula("x\ny", Block.FormulaMode.INLINE)));
        assertTrue(inlineNewline.issues().contains(MaterialMarkdown.Issue.AMBIGUOUS_FORMULA));
        assertTrue(inlineNewline.markdown().contains("x\ny"));

        String hostile = "\\text{<script>alert(1)</script>}";
        var dangerous = MaterialMarkdown.render(List.of(
                new Block.Formula(hostile, Block.FormulaMode.INLINE)));
        assertTrue(dangerous.issues().contains(MaterialMarkdown.Issue.AMBIGUOUS_FORMULA));
        int opening = dangerous.markdown().indexOf("```text");
        int tag = dangerous.markdown().indexOf("<script>");
        int closing = dangerous.markdown().lastIndexOf("```");
        assertTrue(opening >= 0 && opening < tag && tag < closing,
                "The raw formula is retained only inside a closed fence");

        String fenceSource = "```not-a-fence\n$x$";
        var fenced = MaterialMarkdown.render(List.of(
                new Block.Formula(fenceSource, Block.FormulaMode.INLINE)));
        assertTrue(fenced.issues().contains(MaterialMarkdown.Issue.AMBIGUOUS_FORMULA));
        assertTrue(fenced.markdown().contains("````text"));
        assertTrue(fenced.markdown().contains(fenceSource));
    }

    @Test
    void tablePipesAreEscapedAndCellWhitespaceIsPreserved() {
        var table = new Block.Table(
                List.of("列 | 一", " 值 "),
                List.of(List.of("a | b", "x"), List.of(" *星* ", "第二行")));
        var result = MaterialMarkdown.render(List.of(table));

        assertFalse(result.requiresReview());
        assertTrue(result.issues().isEmpty());
        assertEquals("""
                | 列 \\| 一 | &#32;值&#32; |
                | --- | --- |
                | a \\| b | x |
                | &#32;\\*星\\*&#32; | 第二行 |""", result.markdown());
    }

    @Test
    void tableNewlinesAndMisalignmentFallBackWithoutDroppingCells() {
        var withNewline = MaterialMarkdown.render(List.of(new Block.Table(
                List.of("甲", "乙"),
                List.of(List.of("第一行\n第二行", "正常"), List.of("尾行", "另一行")))));
        assertTrue(withNewline.requiresReview());
        assertTrue(withNewline.issues().contains(MaterialMarkdown.Issue.TABLE_CELL_NEWLINE));
        assertFalse(withNewline.issues().contains(MaterialMarkdown.Issue.TABLE_MISALIGNED));
        for (var content : List.of("需人工复核", "第一行\n第二行", "正常", "尾行", "另一行")) {
            assertTrue(withNewline.markdown().contains(content), content);
        }

        var ragged = MaterialMarkdown.render(List.of(new Block.Table(
                List.of("甲", "乙"), List.of(List.of("只有一列"), List.of("一", "二", "三")))));
        assertTrue(ragged.requiresReview());
        assertTrue(ragged.issues().contains(MaterialMarkdown.Issue.TABLE_MISALIGNED));
        assertFalse(ragged.issues().contains(MaterialMarkdown.Issue.TABLE_CELL_NEWLINE));
        for (var content : List.of("只有一列", "一", "二", "三")) {
            assertTrue(ragged.markdown().contains(content), content);
        }

        var both = MaterialMarkdown.render(List.of(new Block.Table(
                List.of("甲", "乙"), List.of(List.of("第一行\n第二行")))));
        assertTrue(both.issues().contains(MaterialMarkdown.Issue.TABLE_MISALIGNED));
        assertTrue(both.issues().contains(MaterialMarkdown.Issue.TABLE_CELL_NEWLINE));
        assertTrue(both.markdown().contains("第一行\n第二行"));

        var empty = MaterialMarkdown.render(List.of(new Block.Table(List.of(), List.of())));
        assertTrue(empty.issues().contains(MaterialMarkdown.Issue.TABLE_MISALIGNED));
    }

    @Test
    void imageReviewStatesAndSafeLocalDescriptions() {
        var missing = MaterialMarkdown.render(List.of(
                new Block.Text("观察："), new Block.Image("")));
        assertTrue(missing.issues().contains(MaterialMarkdown.Issue.MISSING_IMAGE));
        assertFalse(missing.issues().contains(MaterialMarkdown.Issue.IMAGE_DESCRIPTION_TOO_SHORT));
        assertTrue(missing.requiresReview());
        assertTrue(missing.markdown().contains("需人工复核：图示缺失"));
        assertFalse(missing.markdown().contains("<img"));

        var shortCaption = MaterialMarkdown.render(List.of(new Block.Image("见图")));
        assertTrue(shortCaption.issues().contains(MaterialMarkdown.Issue.IMAGE_DESCRIPTION_TOO_SHORT));
        assertTrue(shortCaption.markdown().contains("图注不足"));
        assertTrue(shortCaption.markdown().contains("见图"));

        var valid = MaterialMarkdown.render(List.of(
                new Block.Image("从左到右依次为三角形、正方形和圆形")));
        assertFalse(valid.requiresReview());
        assertEquals("图示（替代文字）：从左到右依次为三角形、正方形和圆形", valid.markdown());
        assertFalse(valid.markdown().contains("http"));
        assertFalse(valid.markdown().contains("<"));

        var hostile = MaterialMarkdown.render(List.of(
                new Block.Image("[本地图](https://example.invalid) <script>alert(1)</script>")));
        assertFalse(hostile.requiresReview());
        assertFalse(hostile.markdown().contains("<script>"));
        assertTrue(hostile.markdown().contains("\\[本地图\\]"));
        assertTrue(hostile.markdown().contains("&lt;script&gt;"));
    }

    @Test
    void emptyMaterialAndEmptyTextAreReportedInsteadOfSilentlyDropped() {
        var empty = MaterialMarkdown.render(List.of());
        assertTrue(empty.requiresReview());
        assertEquals("", empty.markdown());
        assertEquals(List.of(MaterialMarkdown.Issue.EMPTY_MATERIAL), empty.issues());

        var blankText = MaterialMarkdown.render(List.of(new Block.Text(" \n\t ")));
        assertTrue(blankText.requiresReview());
        assertTrue(blankText.issues().contains(MaterialMarkdown.Issue.EMPTY_TEXT));
    }

    @Test
    void plainTextCannotBecomeHtmlOrMarkdownBlocks() {
        String source = "# 标题\n<script>alert(1)</script>\n[链接](https://example.invalid)\n"
                + "- 项目\n0. 零项\n1. 条目\n    缩进代码\n`代码` $x$ *粗* |表|";
        var result = MaterialMarkdown.render(List.of(new Block.Text(source)));

        assertFalse(result.requiresReview());
        String markdown = result.markdown();
        assertTrue(markdown.contains("\\# 标题"));
        assertTrue(markdown.contains("&lt;script&gt;alert(1)&lt;/script&gt;"));
        assertTrue(markdown.contains("\\[链接\\](https://example.invalid)"));
        assertTrue(markdown.contains("\\- 项目"));
        assertTrue(markdown.contains("0\\. 零项"));
        assertTrue(markdown.contains("1\\. 条目"));
        assertTrue(markdown.contains("&#32;   缩进代码"));
        assertTrue(markdown.contains("\\`代码\\`"));
        assertTrue(markdown.contains("\\$x\\$"));
        assertTrue(markdown.contains("\\*粗\\*"));
        assertTrue(markdown.contains("\\|表\\|"));
        assertFalse(markdown.contains("<script>"));
        assertFalse(markdown.lines().anyMatch(line -> line.startsWith("# ")
                || line.startsWith("- ") || line.startsWith("0. ") || line.startsWith("1. ")
                || line.startsWith("    ")));
    }

    @Test
    void reviewedFormulaDoesNotRemoveOrReorderSurroundingBlocks() {
        var result = MaterialMarkdown.render(List.of(
                new Block.Text("前缀"),
                new Block.Formula("\\frac{1}{2", Block.FormulaMode.INLINE),
                new Block.Text("后缀"),
                new Block.Table(List.of("列"), List.of(List.of("值"))),
                new Block.Text("末尾")));
        assertTrue(result.issues().contains(MaterialMarkdown.Issue.AMBIGUOUS_FORMULA));
        String markdown = result.markdown();
        int prefix = markdown.indexOf("前缀");
        int review = markdown.indexOf("需人工复核");
        int suffix = markdown.indexOf("后缀");
        int table = markdown.indexOf("| 列 |");
        int tail = markdown.indexOf("末尾");
        assertTrue(prefix >= 0 && prefix < review && review < suffix
                && suffix < table && table < tail);
        assertTrue(markdown.contains("\\frac{1}{2"));
        assertTrue(markdown.contains("| 列 |\n| --- |\n| 值 |"));
    }

    @Test
    void tooLongMaterialIsNotTruncated() {
        String source = "字".repeat(32_001);
        var result = MaterialMarkdown.render(List.of(new Block.Text(source)));
        assertTrue(result.requiresReview());
        assertTrue(result.issues().contains(MaterialMarkdown.Issue.TOO_LONG));
        assertEquals(source, result.markdown());
    }

    @Test
    void resultsAndBlocksRedactContentAndEnforceTheirInvariants() {
        var text = new Block.Text("敏感正文");
        var formula = new Block.Formula("敏感公式", Block.FormulaMode.INLINE);
        var table = new Block.Table(List.of("敏感表头"), List.of(List.of("敏感单元")));
        var image = new Block.Image("敏感图注");
        for (var block : List.of(text, formula, table, image)) {
            assertFalse(block.toString().contains("敏感"), block.toString());
        }

        var result = MaterialMarkdown.render(List.of(new Block.Text("私有正文")));
        assertFalse(result.toString().contains("私有正文"));
        assertTrue(result.issues().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> result.issues().clear());

        assertThrows(IllegalArgumentException.class,
                () -> new MaterialMarkdown.Result("", List.of(), false));
        assertThrows(IllegalArgumentException.class,
                () -> new MaterialMarkdown.Result("正文", List.of(), true));
        assertThrows(IllegalArgumentException.class,
                () -> new MaterialMarkdown.Result("正文", List.of(MaterialMarkdown.Issue.TOO_LONG), true));
        assertThrows(IllegalArgumentException.class,
                () -> new MaterialMarkdown.Result("字".repeat(32_001), List.of(), false));
        assertEquals(List.of(MaterialMarkdown.Issue.EMPTY_MATERIAL, MaterialMarkdown.Issue.EMPTY_TEXT),
                new MaterialMarkdown.Result("", List.of(MaterialMarkdown.Issue.EMPTY_TEXT,
                        MaterialMarkdown.Issue.EMPTY_MATERIAL, MaterialMarkdown.Issue.EMPTY_TEXT), true).issues());

        var textError = assertThrows(IllegalArgumentException.class, () -> new Block.Text("敏感\u0000"));
        var formulaError = assertThrows(IllegalArgumentException.class,
                () -> new Block.Formula("敏感\u0007", Block.FormulaMode.INLINE));
        var imageError = assertThrows(IllegalArgumentException.class, () -> new Block.Image(null));
        var tableError = assertThrows(IllegalArgumentException.class,
                () -> new Block.Table(null, List.of()));
        for (var error : List.of(textError, formulaError, imageError, tableError)) {
            assertFalse(error.getMessage().contains("敏感"));
            assertEquals(null, error.getCause());
        }
    }

    @Test
    void blocksAndQuestionMaterialCopyTheirInputs() {
        var headers = new ArrayList<>(List.of("甲"));
        var row = new ArrayList<>(List.of("子项"));
        var rows = new ArrayList<>(List.<List<String>>of(row));
        var table = new Block.Table(headers, rows);
        headers.set(0, "改写");
        row.set(0, "改写");
        rows.clear();
        assertEquals(List.of("甲"), table.headers());
        assertEquals(List.of("子项"), table.rows().getFirst());
        assertThrows(UnsupportedOperationException.class, () -> table.headers().add("x"));
        assertThrows(UnsupportedOperationException.class, () -> table.rows().getFirst().add("x"));

        var options = new ArrayList<>(List.of("甲"));
        var optionResults = new ArrayList<>(List.of(
                MaterialFixtures.result(new Block.Text("甲"))));
        var material = new QuestionMaterial("题干", options,
                MaterialFixtures.result(new Block.Text("题干")), optionResults);
        options.set(0, "改写");
        optionResults.clear();
        assertEquals(List.of("甲"), material.options());
        assertEquals(1, material.optionMaterials().size());
        assertThrows(UnsupportedOperationException.class, () -> material.options().add("x"));
        assertThrows(UnsupportedOperationException.class, () -> material.optionMaterials().add(null));
    }
}
