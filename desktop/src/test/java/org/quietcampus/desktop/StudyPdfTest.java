package org.quietcampus.desktop;

import org.junit.jupiter.api.Test;
import org.quietcampus.desktop.WorkspaceStudy.Draft;
import org.quietcampus.desktop.WorkspaceStudy.Paper;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.zip.InflaterInputStream;

import static org.junit.jupiter.api.Assertions.*;

final class StudyPdfTest {
    private static StudyPaper paper(String body, Paper style) {
        return StudyPaper.compose(new Draft("单摆实验笔记", body, style, true, "", List.of()));
    }

    private static StudyPaper sample() {
        var body = new StringBuilder("""
                ## 实验目的
                探究单摆周期与摆长的关系。
                ## 小角度近似
                $$T=2\\pi\\sqrt{\\frac{L}{g}}$$
                ## 实验记录
                """);
        for (int i = 1; i <= 18; i++) body.append("第 ").append(i).append(" 次计时：________ 秒\n");
        body.append("""
                ## 数据处理
                $$g=\\frac{4\\pi^2L}{T^2}$$
                ## 误差分析
                待填写误差来源与改进方法。
                """);
        return paper(body.toString(), Paper.GRID);
    }

    private static byte[] export(StudyPaper paper) throws IOException {
        var bytes = new ByteArrayOutputStream();
        StudyPdf.write(paper, bytes);
        return bytes.toByteArray();
    }

    @Test
    void singlePageHasAnAccurateCrossReferenceAndNoPlainTextMetadata() throws IOException {
        var paper = paper("private-example-17\n$x^2+y^2$", Paper.PLAIN);
        byte[] pdf = export(paper);
        var text = new String(pdf, StandardCharsets.ISO_8859_1);
        assertTrue(text.startsWith("%PDF-1.4\n%"));
        assertFalse(text.contains("private-example-17"));
        assertFalse(text.contains("/Metadata"));
        assertEquals(1, paper.count());
        verify(paper, pdf);
        assertArrayEquals(pdf, export(paper));
    }

    @Test
    void imageOrderAndEveryRgbPixelMatchThePreviewAcrossPageBreaks() throws IOException {
        var paper = sample();
        assertTrue(paper.count() > 1);
        byte[] pdf = export(paper);
        assertTrue(pdf.length < (long) StudyPaper.WIDTH * StudyPaper.HEIGHT * paper.count());
        verify(paper, pdf);
    }

    @Test
    void outputStaysOpenAndIsNotFlushedByTheEncoder() throws IOException {
        var out = new Probe();
        StudyPdf.write(paper("## 横线纸\n第二行", Paper.RULED), out);
        assertFalse(out.closed);
        assertFalse(out.flushed);
        assertTrue(out.bytes.toString(StandardCharsets.ISO_8859_1).endsWith("%%EOF\n"));
    }

    @Test
    void outputFailurePropagatesWithoutClosingOrWritingACompleteTrailer() {
        var out = new Probe();
        var failure = new IOException("synthetic output failure");
        out.failure = failure;
        assertSame(failure, assertThrows(IOException.class, () -> StudyPdf.write(sample(), out)));
        assertFalse(out.closed);
        assertFalse(out.bytes.toString(StandardCharsets.ISO_8859_1).contains("%%EOF"));
    }

    @Test
    void cancellationBeforeWritingAndDuringImageOutputRetainsTheInterruptFlag() {
        var paper = sample();
        var out = new Probe();
        try {
            Thread.currentThread().interrupt();
            assertThrows(CancellationException.class, () -> StudyPdf.write(paper, out));
            assertTrue(Thread.interrupted());
            assertEquals(0, out.bytes.size());
            out.cancel = true;
            assertThrows(CancellationException.class, () -> StudyPdf.write(paper, out));
            assertTrue(Thread.currentThread().isInterrupted());
            assertFalse(out.closed);
            assertFalse(out.bytes.toString(StandardCharsets.ISO_8859_1).contains("%%EOF"));
        } finally {
            Thread.interrupted();
        }
    }

    /** Follow startxref and indirect image lengths, including streams with arbitrary binary payload. */
    private static void verify(StudyPaper paper, byte[] pdf) throws IOException {
        String file = new String(pdf, StandardCharsets.ISO_8859_1);
        int tail = file.lastIndexOf("startxref\n");
        int xref = Integer.parseInt(file.substring(tail + "startxref\n".length(), file.indexOf("\n%%EOF", tail)));
        int size = 4 + paper.count() * 3;
        String[] lines = file.substring(xref).split("\n");
        assertEquals("xref", lines[0]);
        assertEquals("0 " + size, lines[1]);
        assertEquals("0000000000 65535 f ", lines[2]);
        int[] offset = new int[size + 1];
        for (int id = 1; id < size; id++) {
            String entry = lines[id + 2];
            assertTrue(entry.matches("[0-9]{10} 00000 n "));
            offset[id] = Integer.parseInt(entry.substring(0, 10));
            assertTrue(offset[id] > offset[id - 1]);
            assertTrue(file.startsWith(id + " 0 obj\n", offset[id]));
        }
        offset[size] = xref;
        assertEquals("trailer", lines[size + 2]);
        assertEquals("<< /Size " + size + " /Root 1 0 R >>", lines[size + 3]);
        assertTrue(file.substring(offset[1], offset[2]).contains("/Catalog /Pages 2 0 R"));
        String tree = file.substring(offset[2], offset[3]);
        assertTrue(tree.contains("/Count " + paper.count() + " /Kids ["));
        String command = "q\n595.275591 0 0 841.889764 0 0 cm\n/Im Do\nQ";
        assertTrue(file.substring(offset[3], offset[4]).contains(
                "/Length " + command.length() + " >>\nstream\n" + command + "\nendstream"));
        var kids = new StringBuilder();
        for (int i = 0; i < paper.count(); i++) {
            int id = 4 + 3 * i;
            kids.append(id).append(" 0 R ");
            String page = file.substring(offset[id], offset[id + 1]);
            assertTrue(page.contains("/Parent 2 0 R /MediaBox [0 0 595.275591 841.889764]"));
            assertTrue(page.contains("/Im " + (id + 1) + " 0 R"));
            assertTrue(page.contains("/Contents 3 0 R"));
            int start = file.indexOf("stream\n", offset[id + 1]) + "stream\n".length();
            String image = file.substring(offset[id + 1], start);
            assertTrue(image.contains("/Subtype /Image /Width 1240 /Height 1754"));
            assertTrue(image.contains("/DeviceRGB /BitsPerComponent 8 /Filter /FlateDecode"));
            assertTrue(image.contains("/Length " + (id + 2) + " 0 R"));
            int length = Integer.parseInt(file.substring(offset[id + 2], offset[id + 3]).split("\n")[1]);
            assertEquals("\nendstream\nendobj\n", file.substring(start + length, offset[id + 2]));
            compare(paper, i, new ByteArrayInputStream(pdf, start, length));
        }
        assertTrue(tree.contains("/Kids [" + kids + "]"));
    }

    private static void compare(StudyPaper paper, int page, ByteArrayInputStream encoded) throws IOException {
        var preview = paper.render(page);
        int w = preview.getWidth();
        int[] expected = new int[w];
        int[] actual = new int[w];
        byte[] row = new byte[w * 3];
        try (var pixels = new InflaterInputStream(encoded)) {
            for (int y = 0; y < preview.getHeight(); y++) {
                assertEquals(row.length, pixels.readNBytes(row, 0, row.length));
                preview.getRGB(0, y, w, 1, expected, 0, w);
                for (int x = 0; x < w; x++) {
                    actual[x] = 0xff000000 | (row[3 * x] & 255) << 16
                            | (row[3 * x + 1] & 255) << 8 | (row[3 * x + 2] & 255);
                }
                assertArrayEquals(expected, actual);
            }
            assertEquals(-1, pixels.read());
        } finally {
            preview.flush();
        }
    }

    private static final class Probe extends OutputStream {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        boolean closed;
        boolean flushed;
        boolean image;
        boolean cancel;
        IOException failure;

        @Override public void write(int b) throws IOException { write(new byte[] {(byte) b}, 0, 1); }
        @Override public void close() { closed = true; }
        @Override public void flush() { flushed = true; }

        @Override
        public void write(byte[] data, int offset, int length) throws IOException {
            if (image) {
                if (failure != null) throw failure;
                if (cancel) Thread.currentThread().interrupt();
            } else {
                image = new String(data, offset, length, StandardCharsets.ISO_8859_1).contains("/Subtype /Image");
            }
            bytes.write(data, offset, length);
        }
    }

    /** Optional independent reader check. Binary stdout contains synthetic data only. */
    public static void main(String[] args) throws IOException {
        if (args.length == 1 && args[0].equals("--max")) {
            var full = paper("sample\n".repeat(21 * 31 + 1), Paper.RULED);
            if (full.count() != StudyPaper.PAGE_LIMIT) throw new AssertionError("Expected maximum page count");
            StudyPdf.write(full, OutputStream.nullOutputStream());
            System.out.println("PDF_MAX_OK pages=" + full.count());
            return;
        }
        var paper = sample();
        if (args.length == 0) {
            StudyPdf.write(paper, System.out);
        } else if (args.length == 2 && args[0].equals("--preview")) {
            var page = paper.render(Integer.parseInt(args[1]));
            try (var stream = new MemoryCacheImageOutputStream(System.out)) {
                if (!ImageIO.write(page, "png", stream)) throw new IOException("PNG unavailable");
            } finally {
                page.flush();
            }
        } else throw new IllegalArgumentException("Expected --preview index or --max");
        if (System.out.checkError()) throw new IOException("Output interrupted");
    }
}
