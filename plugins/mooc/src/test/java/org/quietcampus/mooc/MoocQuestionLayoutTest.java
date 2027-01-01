package org.quietcampus.mooc;

import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import org.junit.jupiter.api.Test;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.QuizInput;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MoocQuestionLayoutTest {
    private static final int WHITE = 0xFFFFFF;
    private static final int Q1_SWATCH = 0x6A1B9A;
    private static final int Q4_SWATCH = 0x5D4037;
    private static final int Q5_SWATCH = 0xC2185B;
    private static final int TALL_BAND = 0x00897B;
    private static final List<Integer> IMAGE_OPTIONS = List.of(0xE53935, 0x1E88E5, 0x43A047, 0xFB8C00);

    @Test
    void documentAdaptsCountsKindsLettersImagesAndFormulaWithoutControls() throws Exception {
        var imageChoices = IMAGE_OPTIONS.stream().map(rgb -> {
            try {
                return List.of(imagePart(png(80, 60, rgb, 0, 0)));
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
        }).toList();
        var manyChoices = new ArrayList<List<MoocReview.Part>>();
        for (int i = 0; i < 26; i++) manyChoices.add(List.of(textPart("选项" + i)));
        var questions = List.of(
                new MoocReview.Question(0, List.of(textPart(
                        "已知 x^{2} + H_{2}O，比较 \\frac{1}{2}、\\sqrt{a^{2}+b^{2}}、\\mathbf{v} 与 x < y & z。")),
                        List.of(List.of(textPart("甲")), List.of(textPart("乙"))), QuizInput.Kind.SINGLE),
                new MoocReview.Question(1, List.of(textPart("选出所有正确项。")),
                        List.of(List.of(textPart("一项")), List.of(textPart("二项")),
                                List.of(textPart("三项"))), QuizInput.Kind.MULTIPLE),
                new MoocReview.Question(2, List.of(textPart("四幅图均为纯图选项。")), imageChoices,
                        QuizInput.Kind.SINGLE),
                new MoocReview.Question(3, List.of(textPart("本题有二十六个选项。")), manyChoices,
                        QuizInput.Kind.MULTIPLE));

        String html = MoocQuestionLayout.document(questions);
        String[] sections = html.split("<section>", -1);
        assertEquals(5, sections.length);
        int grid = html.split("<ul class='grid'>", -1).length - 1;
        int options = html.split("<ul class='options'>", -1).length - 1;
        assertEquals(1, grid);
        assertEquals(3, options);
        assertTrue(sections[1].contains("class='qno'>Q1.</span>"));
        assertTrue(sections[2].contains("class='qno'>Q2.</span>"));
        assertTrue(sections[3].contains("class='qno'>Q3.</span>"));
        assertTrue(sections[4].contains("class='qno'>Q4.</span>"));
        assertTrue(sections[1].contains("class='kind'>单选</span>"));
        assertTrue(sections[2].contains("class='kind'>多选</span>"));
        assertTrue(sections[3].contains("class='kind'>单选</span>"));
        assertTrue(sections[4].contains("class='kind'>多选</span>"));
        assertEquals(2, labelCount(sections[1]));
        assertEquals(3, labelCount(sections[2]));
        assertEquals(4, labelCount(sections[3]));
        assertEquals(26, labelCount(sections[4]));
        for (char letter = 'A'; letter <= 'F'; letter++)
            assertTrue(sections[4].contains("class='label'>" + letter + ".</span>"));
        assertTrue(sections[4].contains("class='label'>Z.</span>"));
        assertTrue(sections[1].contains("<sup>2</sup>"));
        assertTrue(sections[1].contains("<sub>2</sub>"));
        assertTrue(sections[1].contains("class='frac'"));
        assertTrue(sections[1].contains("class='sqrt'"));
        assertTrue(sections[1].contains("class='math-bold'>v</span>"));
        assertTrue(sections[1].contains("x &lt; y &amp; z"));
        assertFalse(html.contains("^{2}"));
        assertFalse(html.contains("\\frac"));
        assertFalse(html.contains("\\sqrt"));
        assertFalse(html.contains("<input"));
        assertFalse(html.contains("<button"));
        assertFalse(html.contains("<script"));
        assertFalse(html.contains("checked"));
        assertFalse(html.contains("正确答案"));
        assertFalse(html.contains("得分"));
        assertFalse(html.contains("满分"));
        assertTrue(sections[3].contains("<ul class='grid'>"));
        assertTrue(sections[1].contains("<ul class='options'>"));

        String defaultKind = MoocQuestionLayout.document(List.of(
                new MoocReview.Question(0, List.of(textPart("三参构造默认单选。")),
                        List.of(List.of(textPart("甲")), List.of(textPart("乙"))))));
        assertTrue(defaultKind.contains("class='kind'>单选</span>"));
        assertEquals(2, labelCount(defaultKind));
    }

    @Test
    void documentRejectsEmptyOutOfOrderAndNullQuestions() throws Exception {
        var choices = List.of(List.of(textPart("甲")), List.of(textPart("乙")));
        var question = new MoocReview.Question(1, List.of(textPart("题面")), choices);
        assertInvalid(() -> MoocQuestionLayout.document(null));
        assertInvalid(() -> MoocQuestionLayout.document(List.of()));
        assertInvalid(() -> MoocQuestionLayout.document(List.of(question)));
        assertInvalid(() -> MoocQuestionLayout.document(Arrays.asList(
                new MoocReview.Question(0, List.of(textPart("题面")), choices), null)));
    }

    @Test
    void rendersOnlyOnePngPerQuestionInOrderIncludingImageGridAndTallQuestion() throws Exception {
        var questions = mixedQuestions();
        String html = MoocQuestionLayout.document(questions);
        assertEquals(5, html.split("<section>", -1).length - 1);

        try (Playwright driver = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")))) {
            var shots = MoocQuestionLayout.renderWithLaunchOptions(driver, questions, launchOptions());
            assertEquals(questions.size(), shots.size());
            var images = new ArrayList<BufferedImage>();
            for (var shot : shots) {
                assertTrue(shot.text().isEmpty());
                assertTrue(shot.png().length > 1000);
                var image = ImageIO.read(new ByteArrayInputStream(shot.png()));
                assertNotNull(image);
                assertEquals(1200, image.getWidth());
                assertTrue(image.getHeight() > 200);
                images.add(image);
            }
            assertTrue(contains(images.get(0), Q1_SWATCH));
            for (int rgb : IMAGE_OPTIONS) assertTrue(contains(images.get(1), rgb));
            assertTrue(bounds(images.get(1), IMAGE_OPTIONS.get(0))[2] <
                    bounds(images.get(1), IMAGE_OPTIONS.get(1))[0]);
            assertTrue(bounds(images.get(1), IMAGE_OPTIONS.get(2))[2] <
                    bounds(images.get(1), IMAGE_OPTIONS.get(3))[0]);
            assertTrue(bounds(images.get(1), IMAGE_OPTIONS.get(0))[3] <
                    bounds(images.get(1), IMAGE_OPTIONS.get(2))[1]);
            assertTrue(bounds(images.get(1), IMAGE_OPTIONS.get(1))[3] <
                    bounds(images.get(1), IMAGE_OPTIONS.get(3))[1]);
            assertTrue(contains(images.get(2), TALL_BAND));
            assertTrue(images.get(2).getHeight() > 3125,
                    "long question must not be cut at the old 2500 CSS px guard");
            assertTrue(contains(images.get(3), Q4_SWATCH));
            assertTrue(contains(images.get(4), Q5_SWATCH));
        }
    }

    private static List<MoocReview.Question> mixedQuestions() throws Exception {
        var q1 = new MoocReview.Question(0, List.of(
                textPart("已知 "), imagePart(png(48, 32, Q1_SWATCH, 0, 0)),
                textPart(" x^{2} + H_{2}O，且 s = v_{0}t + \\frac{1}{2}at^{2}，比较图像。")),
                List.of(List.of(textPart("速度与时间")), List.of(textPart("位移与时间")),
                        List.of(textPart("时间与位置"))), QuizInput.Kind.SINGLE);
        var q2 = new MoocReview.Question(1, List.of(textPart("选出对应的图形（纯图选项）。")),
                IMAGE_OPTIONS.stream().map(rgb -> {
                    try {
                        return List.of(imagePart(png(80, 60, rgb, 0, 0)));
                    } catch (Exception failure) {
                        throw new IllegalStateException(failure);
                    }
                }).toList(), QuizInput.Kind.MULTIPLE);
        var q3 = new MoocReview.Question(2, List.of(
                textPart("观察超长图中的全部标注。"), imagePart(png(520, 2400, WHITE, TALL_BAND, 80))),
                List.of(List.of(textPart("甲")), List.of(textPart("乙")), List.of(textPart("丙")),
                        List.of(textPart("丁")), List.of(textPart("戊"))), QuizInput.Kind.SINGLE);
        var q4 = new MoocReview.Question(3, List.of(textPart("三参构造保持单选。"),
                        imagePart(png(48, 32, Q4_SWATCH, 0, 0))),
                List.of(List.of(textPart("甲")), List.of(textPart("乙"))));
        var q5 = new MoocReview.Question(4, List.of(
                textPart("这是一道长题干换行检查：".repeat(20)),
                imagePart(png(48, 32, Q5_SWATCH, 0, 0))),
                List.of(List.of(textPart("甲")), List.of(textPart("乙")), List.of(textPart("丙"))),
                QuizInput.Kind.MULTIPLE);
        return List.of(q1, q2, q3, q4, q5);
    }

    private static BrowserType.LaunchOptions launchOptions() {
        var options = new BrowserType.LaunchOptions().setHeadless(true)
                .setArgs(List.of("--disable-background-networking", "--disable-sync"));
        String chrome = System.getProperty("qc.chrome");
        if (chrome == null || chrome.isBlank()) chrome = System.getenv("QC_CHROME");
        if (chrome == null || chrome.isBlank()) options.setChannel("chrome");
        else options.setExecutablePath(Path.of(chrome));
        return options;
    }

    private static int labelCount(String section) {
        int count = 0;
        for (int at = section.indexOf("class='label'>"); at >= 0;
             at = section.indexOf("class='label'>", at + 1)) count++;
        return count;
    }

    private static MoocReview.Part textPart(String text) {
        return new MoocReview.Part(text, new byte[0]);
    }

    private static MoocReview.Part imagePart(byte[] png) {
        return new MoocReview.Part("", png);
    }

    private static byte[] png(int width, int height, int top, int bottom, int band) throws Exception {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            int rgb = band > 0 && y >= height - band ? bottom : top;
            for (int x = 0; x < width; x++) image.setRGB(x, y, rgb);
        }
        var out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static boolean contains(BufferedImage image, int rgb) {
        int target = rgb & 0xFFFFFF;
        for (int y = 0; y < image.getHeight(); y++)
            for (int x = 0; x < image.getWidth(); x++)
                if ((image.getRGB(x, y) & 0xFFFFFF) == target) return true;
        return false;
    }

    private static int[] bounds(BufferedImage image, int rgb) {
        int target = rgb & 0xFFFFFF;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE;
        int maxX = -1, maxY = -1;
        for (int y = 0; y < image.getHeight(); y++)
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) & 0xFFFFFF) == target) {
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                }
            }
        assertTrue(maxX >= 0, "missing synthetic marker");
        return new int[]{minX, minY, maxX, maxY};
    }

    private static void assertInvalid(org.junit.jupiter.api.function.Executable call) {
        var failure = assertThrows(InputFailure.class, call);
        assertEquals(InputFailure.Reason.INVALID_DATA, failure.reason());
        assertNull(failure.getCause());
    }
}
