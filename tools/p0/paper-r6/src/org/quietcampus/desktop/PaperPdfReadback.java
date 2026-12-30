package org.quietcampus.desktop;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.InflaterInputStream;

/**
 * Reads the image-only PDF produced by StudyPdf back from disk. This verifies
 * the local writer's xref, page tree, page size, image lengths and RGB pixels;
 * it is not a general PDF parser or a substitute for an independent viewer.
 */
final class PaperPdfReadback {
    private static final int WIDTH = StudyPaper.WIDTH;
    private static final int HEIGHT = StudyPaper.HEIGHT;
    private static final String WIDTH_POINTS = "595.275591";
    private static final String HEIGHT_POINTS = "841.889764";

    record Document(int pages, String widthPoints, String heightPoints, List<BufferedImage> images) {}

    private PaperPdfReadback() {}

    static Document read(Path file, Path extractedDirectory) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        if (!text.startsWith("%PDF-1.4\n%")) throw new IllegalStateException("PDF header is not 1.4");
        int tail = text.lastIndexOf("startxref\n");
        if (tail < 0 || !text.endsWith("%%EOF\n")) throw new IllegalStateException("PDF end marker is missing");
        int end = text.indexOf("\n%%EOF", tail);
        int xref;
        try {
            xref = Integer.parseInt(text.substring(tail + "startxref\n".length(), end).strip());
        } catch (NumberFormatException invalid) {
            throw new IllegalStateException("PDF xref offset is invalid", invalid);
        }
        String[] lines = text.substring(xref).split("\n", -1);
        if (lines.length < 2 || !lines[0].equals("xref")) {
            throw new IllegalStateException("PDF xref table is missing");
        }
        String[] sizeField = lines[1].split(" ");
        if (sizeField.length != 2 || !sizeField[0].equals("0")) {
            throw new IllegalStateException("PDF xref range is invalid");
        }
        int size;
        try {
            size = Integer.parseInt(sizeField[1]);
        } catch (NumberFormatException invalid) {
            throw new IllegalStateException("PDF xref size is invalid", invalid);
        }
        if (size < 4 || (size - 4) % 3 != 0) throw new IllegalStateException("PDF object count is invalid");
        int pages = (size - 4) / 3;
        int[] offset = new int[size + 1];
        for (int id = 1; id < size; id++) {
            String[] fields = lines[id + 2].split(" ");
            if (fields.length < 3 || !fields[0].matches("[0-9]{10}") || !fields[1].equals("00000")
                    || !fields[2].equals("n")) {
                throw new IllegalStateException("PDF xref entry is invalid: " + id);
            }
            offset[id] = Integer.parseInt(fields[0]);
            if (offset[id] <= offset[id - 1] || offset[id] >= xref
                    || !text.startsWith(id + " 0 obj\n", offset[id])) {
                throw new IllegalStateException("PDF object offset is invalid: " + id);
            }
        }
        offset[size] = xref;
        if (!text.substring(offset[1], offset[2]).contains("/Catalog /Pages 2 0 R")) {
            throw new IllegalStateException("PDF catalog is invalid");
        }
        String tree = text.substring(offset[2], offset[3]);
        if (!tree.contains("/Type /Pages /Count " + pages + " /Kids [")) {
            throw new IllegalStateException("PDF page tree count is invalid");
        }
        var kids = new StringBuilder();
        for (int id = 4; id < size; id += 3) {
            kids.append(id).append(" 0 R ");
        }
        if (!tree.contains("/Kids [" + kids + "]")) {
            throw new IllegalStateException("PDF page tree children are invalid");
        }
        if (extractedDirectory != null) Files.createDirectories(extractedDirectory);
        var images = new ArrayList<BufferedImage>();
        for (int index = 0; index < pages; index++) {
            int page = 4 + index * 3;
            String pageObject = text.substring(offset[page], offset[page + 1]);
            if (!pageObject.contains("/Type /Page /Parent 2 0 R /MediaBox [0 0 "
                    + WIDTH_POINTS + " " + HEIGHT_POINTS + "]")
                    || !pageObject.contains("/Im " + (page + 1) + " 0 R")
                    || !pageObject.contains("/Contents 3 0 R")) {
                throw new IllegalStateException("PDF page entry is invalid: " + (index + 1));
            }
            String imageObject = text.substring(offset[page + 1], offset[page + 2]);
            if (!imageObject.contains("/Type /XObject /Subtype /Image /Width " + WIDTH
                    + " /Height " + HEIGHT + " /ColorSpace /DeviceRGB /BitsPerComponent 8")
                    || !imageObject.contains("/Filter /FlateDecode /Length " + (page + 2) + " 0 R")) {
                throw new IllegalStateException("PDF image descriptor is invalid: " + (index + 1));
            }
            String[] lengthObject = text.substring(offset[page + 2], offset[page + 3]).split("\n", -1);
            if (lengthObject.length < 2 || !lengthObject[0].equals((page + 2) + " 0 obj")
                    || !lengthObject[2].equals("endobj")) {
                throw new IllegalStateException("PDF image length object is invalid: " + (index + 1));
            }
            int length;
            try {
                length = Integer.parseInt(lengthObject[1]);
            } catch (NumberFormatException invalid) {
                throw new IllegalStateException("PDF image length is invalid", invalid);
            }
            int stream = imageObject.indexOf("stream\n");
            if (stream < 0) throw new IllegalStateException("PDF image stream is missing: " + (index + 1));
            int start = offset[page + 1] + stream + "stream\n".length();
            if (length <= 0 || start + length > offset[page + 2]
                    || !text.startsWith("\nendstream\nendobj\n", start + length)) {
                throw new IllegalStateException("PDF image stream boundary is invalid: " + (index + 1));
            }
            BufferedImage image = decode(bytes, start, length, index + 1);
            if (extractedDirectory != null) {
                Path extracted = extractedDirectory.resolve(String.format(java.util.Locale.ROOT, "%02d.png",
                        index + 1));
                if (!ImageIO.write(image, "png", extracted.toFile())) {
                    throw new IOException("PNG writer is unavailable");
                }
            }
            images.add(image);
        }
        return new Document(pages, WIDTH_POINTS, HEIGHT_POINTS, List.copyOf(images));
    }

    private static BufferedImage decode(byte[] pdf, int start, int length, int page) throws IOException {
        var image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        byte[] row = new byte[WIDTH * 3];
        int[] pixels = new int[WIDTH];
        try (var stream = new InflaterInputStream(new ByteArrayInputStream(pdf, start, length))) {
            for (int y = 0; y < HEIGHT; y++) {
                int read = 0;
                while (read < row.length) {
                    int got = stream.read(row, read, row.length - read);
                    if (got < 0) throw new IllegalStateException("PDF image is truncated: " + page);
                    read += got;
                }
                for (int x = 0; x < WIDTH; x++) {
                    pixels[x] = 0xff000000 | (row[3 * x] & 255) << 16
                            | (row[3 * x + 1] & 255) << 8 | (row[3 * x + 2] & 255);
                }
                image.setRGB(0, y, WIDTH, 1, pixels, 0, WIDTH);
            }
            if (stream.read() != -1) throw new IllegalStateException("PDF image has trailing pixels: " + page);
        }
        return image;
    }
}
