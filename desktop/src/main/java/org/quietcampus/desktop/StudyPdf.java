package org.quietcampus.desktop;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/** A4 image PDF. File ownership, publication and cleanup stay with the caller. */
final class StudyPdf {
    // 210 × 297 mm in PDF points. All pages share a drawing command, but resolve /Im locally.
    private static final String WIDTH = "595.275591";
    private static final String HEIGHT = "841.889764";
    private static final String DRAW = "q\n" + WIDTH + " 0 0 " + HEIGHT + " 0 0 cm\n/Im Do\nQ";
    private static final int FIRST_PAGE = 4;
    private final OutputStream out;
    private final long[] offsets;
    private long position;

    private StudyPdf(OutputStream out, int pages) {
        this.out = Objects.requireNonNull(out);
        // Catalog, page tree, shared content, then a page, image and image length for each sheet.
        this.offsets = new long[FIRST_PAGE + pages * 3];
    }

    static void write(StudyPaper paper, OutputStream out) throws IOException {
        new StudyPdf(out, paper.count()).writeDocument(paper);
    }

    private void writeDocument(StudyPaper paper) throws IOException {
        text("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n");
        object(1, "<< /Type /Catalog /Pages 2 0 R >>");
        var children = new StringBuilder();
        for (int page = FIRST_PAGE; page < offsets.length; page += 3) children.append(page).append(" 0 R ");
        object(2, "<< /Type /Pages /Count " + paper.count() + " /Kids [" + children + "] >>");
        object(3, "<< /Length " + DRAW.length() + " >>\nstream\n" + DRAW + "\nendstream");
        for (int index = 0; index < paper.count(); index++) {
            int page = FIRST_PAGE + index * 3;
            object(page, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + WIDTH + " " + HEIGHT
                    + "] /Resources << /XObject << /Im " + (page + 1) + " 0 R >> >> /Contents 3 0 R >>");
            checkInterrupted();
            writeImage(page + 1, paper.render(index));
        }
        long xref = position;
        text("xref\n0 " + offsets.length + "\n0000000000 65535 f \n");
        for (int id = 1; id < offsets.length; id++) {
            text(String.format(Locale.ROOT, "%010d 00000 n \n", offsets[id]));
        }
        text("trailer\n<< /Size " + offsets.length + " /Root 1 0 R >>\nstartxref\n" + xref + "\n%%EOF\n");
        checkInterrupted();
    }

    private void writeImage(int id, BufferedImage page) throws IOException {
        try {
            offsets[id] = position;
            text(id + " 0 obj\n<< /Type /XObject /Subtype /Image /Width " + page.getWidth()
                    + " /Height " + page.getHeight() + " /ColorSpace /DeviceRGB /BitsPerComponent 8"
                    + " /Filter /FlateDecode /Length " + (id + 1) + " 0 R >>\nstream\n");
            // An indirect length lets us emit compressed pixels without buffering or seeking.
            long length = compress(page);
            position += length;
            text("\nendstream\nendobj\n");
            object(id + 1, Long.toString(length));
        } finally {
            page.flush();
        }
    }

    private long compress(BufferedImage page) throws IOException {
        int width = page.getWidth();
        int[] pixels = new int[width];
        byte[] rgb = new byte[width * 3];
        var compressor = new Deflater();
        try {
            // finish() writes the zlib trailer without flushing or closing the caller's stream.
            var compressed = new DeflaterOutputStream(out, compressor, 16 * 1024);
            for (int y = 0; y < page.getHeight(); y++) {
                checkInterrupted();
                page.getRGB(0, y, width, 1, pixels, 0, width);
                int i = 0;
                for (int pixel : pixels) {
                    rgb[i++] = (byte) (pixel >>> 16);
                    rgb[i++] = (byte) (pixel >>> 8);
                    rgb[i++] = (byte) pixel;
                }
                compressed.write(rgb);
            }
            checkInterrupted();
            compressed.finish();
            return compressor.getBytesWritten();
        } finally {
            compressor.end();
        }
    }

    private void object(int id, String value) throws IOException {
        offsets[id] = position;
        text(id + " 0 obj\n" + value + "\nendobj\n");
    }

    private void text(String value) throws IOException {
        checkInterrupted();
        byte[] bytes = value.getBytes(StandardCharsets.ISO_8859_1);
        out.write(bytes);
        position += bytes.length;
    }

    private static void checkInterrupted() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
    }
}
