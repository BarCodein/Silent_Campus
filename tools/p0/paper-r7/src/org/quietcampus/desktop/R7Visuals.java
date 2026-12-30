package org.quietcampus.desktop;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Contact sheets and same-region enlargements built from exported PNG pages. */
final class R7Visuals {
    record NamedPages(String label, List<BufferedImage> pages) {}
    record NamedImage(String label, BufferedImage image) {}

    private R7Visuals() {}

    static BufferedImage read(Path file) throws IOException {
        BufferedImage image = ImageIO.read(file.toFile());
        if (image == null) throw new IOException("Cannot decode " + file.getFileName());
        return image;
    }

    static void write(BufferedImage image, Path file) throws IOException {
        Files.createDirectories(file.getParent());
        if (!ImageIO.write(image, "png", file.toFile())) throw new IOException("No PNG writer");
    }

    static BufferedImage crop(BufferedImage page, int x, int y, int width, int height, double scale) {
        if (x < 0 || y < 0 || width <= 0 || height <= 0
                || x + width > page.getWidth() || y + height > page.getHeight()) {
            throw new IllegalArgumentException("Crop outside the page");
        }
        var source = page.getSubimage(x, y, width, height);
        int targetWidth = Math.max(1, (int) Math.round(width * scale));
        int targetHeight = Math.max(1, (int) Math.round(height * scale));
        var target = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);
        var g = target.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(source, 0, 0, targetWidth, targetHeight, null);
        } finally {
            g.dispose();
        }
        return target;
    }

    static void overview(String title, List<NamedPages> columns, Path file, double scale) throws IOException {
        int pageWidth = (int) Math.round(R7Paper.WIDTH * scale);
        int pageHeight = (int) Math.round(R7Paper.HEIGHT * scale);
        int rows = columns.stream().mapToInt(column -> column.pages().size()).max().orElse(1);
        int labelHeight = 28;
        int gap = 14;
        int margin = 20;
        int width = margin * 2 + columns.size() * pageWidth + Math.max(0, columns.size() - 1) * gap;
        int height = margin * 2 + rows * (labelHeight + pageHeight + gap) - gap;
        var sheet = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var g = sheet.createGraphics();
        try {
            g.setColor(new Color(0xf2f4f6));
            g.fillRect(0, 0, width, height);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setFont(new Font("SansSerif", Font.BOLD, 16));
            for (int column = 0; column < columns.size(); column++) {
                var pages = columns.get(column).pages();
                for (int row = 0; row < pages.size(); row++) {
                    int x = margin + column * (pageWidth + gap);
                    int y = margin + row * (labelHeight + pageHeight + gap);
                    g.setColor(new Color(0x20334a));
                    g.drawString(columns.get(column).label() + " | page " + (row + 1), x + 3,
                            y + 20);
                    g.drawImage(pages.get(row), x, y + labelHeight, pageWidth, pageHeight, null);
                }
            }
            g.setColor(new Color(0x41556b));
            g.setFont(new Font("SansSerif", Font.PLAIN, 15));
            g.drawString(title + " | equal scale " + scale + "x", width - 410, 16);
        } finally {
            g.dispose();
        }
        write(sheet, file);
    }

    static void zoomSheet(String title, List<NamedImage> panels, double scale, Path file)
            throws IOException {
        int maxWidth = panels.stream().mapToInt(panel -> (int) Math.round(panel.image().getWidth() * scale))
                .max().orElse(100);
        int labelHeight = 30;
        int gap = 16;
        int margin = 20;
        int width = margin * 2 + maxWidth;
        int height = margin * 2 + labelHeight + 8;
        for (var panel : panels) {
            height += (int) Math.round(panel.image().getHeight() * scale) + labelHeight + gap;
        }
        var sheet = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var g = sheet.createGraphics();
        try {
            g.setColor(new Color(0xf4f5f7));
            g.fillRect(0, 0, width, height);
            g.setColor(new Color(0x1d2f42));
            g.setFont(new Font("SansSerif", Font.BOLD, 18));
            g.drawString(title + " | same region, " + scale + "x", margin, 22);
            int y = margin + labelHeight + 8;
            for (var panel : panels) {
                g.setFont(new Font("SansSerif", Font.BOLD, 16));
                g.setColor(new Color(0x20334a));
                g.drawString(panel.label(), margin + 2, y + 20);
                y += labelHeight;
                int targetWidth = (int) Math.round(panel.image().getWidth() * scale);
                int targetHeight = (int) Math.round(panel.image().getHeight() * scale);
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.drawImage(panel.image(), margin, y, targetWidth, targetHeight, null);
                y += targetHeight + gap;
            }
        } finally {
            g.dispose();
        }
        write(sheet, file);
    }

    static void contactSheet(String title, List<NamedImage> items, int columns, Path file) throws IOException {
        if (items.isEmpty()) throw new IllegalArgumentException("No images");
        int cellWidth = items.getFirst().image().getWidth();
        int cellHeight = items.getFirst().image().getHeight();
        int labelHeight = 26;
        int gap = 14;
        int margin = 20;
        int rows = (items.size() + columns - 1) / columns;
        int width = margin * 2 + columns * cellWidth + (columns - 1) * gap;
        int height = margin * 2 + rows * (cellHeight + labelHeight + gap) - gap;
        var sheet = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var g = sheet.createGraphics();
        try {
            g.setColor(new Color(0xf2f4f6));
            g.fillRect(0, 0, width, height);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setFont(new Font("SansSerif", Font.BOLD, 15));
            for (int index = 0; index < items.size(); index++) {
                int column = index % columns;
                int row = index / columns;
                int x = margin + column * (cellWidth + gap);
                int y = margin + row * (cellHeight + labelHeight + gap);
                g.setColor(new Color(0x20334a));
                g.drawString(items.get(index).label(), x + 2, y + 18);
                g.drawImage(items.get(index).image(), x, y + labelHeight, null);
            }
            g.setColor(new Color(0x41556b));
            g.setFont(new Font("SansSerif", Font.PLAIN, 14));
            g.drawString(title, width - 530, 15);
        } finally {
            g.dispose();
        }
        write(sheet, file);
    }
}
