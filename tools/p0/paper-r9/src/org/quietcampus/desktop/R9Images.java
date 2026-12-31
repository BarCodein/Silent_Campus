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

/** Crops, uniformly scaled panels and labelled contact sheets for round nine. */
final class R9Images {
    record Panel(String label, BufferedImage image) {
    }

    private R9Images() {
    }

    static void writePng(BufferedImage image, Path file) throws IOException {
        Files.createDirectories(file.getParent());
        if (!ImageIO.write(image, "png", file.toFile())) throw new IOException("No PNG writer");
    }

    static BufferedImage read(Path file) throws IOException {
        var image = ImageIO.read(file.toFile());
        if (image == null) throw new IOException("Cannot decode " + file.getFileName());
        return image;
    }

    /** Crop to an exact 3:4 region and scale both axes by the same factor. */
    static BufferedImage crop3x4(BufferedImage page, int x, int y, int width, double scale) {
        int height = width * 4 / 3;
        if (width % 3 != 0 || x < 0 || y < 0 || width <= 0
                || x + width > page.getWidth() || y + height > page.getHeight()) {
            throw new IllegalArgumentException("Invalid 3:4 crop");
        }
        return crop(page, x, y, width, height, scale, scale);
    }

    static BufferedImage crop(BufferedImage page, int x, int y, int width, int height,
                              double scaleX, double scaleY) {
        if (x < 0 || y < 0 || width <= 0 || height <= 0
                || x + width > page.getWidth() || y + height > page.getHeight()) {
            throw new IllegalArgumentException("Crop outside the source image");
        }
        int targetWidth = Math.max(1, (int) Math.round(width * scaleX));
        int targetHeight = Math.max(1, (int) Math.round(height * scaleY));
        var target = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);
        var g = target.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(page.getSubimage(x, y, width, height), 0, 0, targetWidth, targetHeight, null);
        } finally {
            g.dispose();
        }
        return target;
    }

    /** Uniformly fit each image into a 3:4 panel without stretching. */
    static BufferedImage panel3x4(BufferedImage source, int panelWidth) {
        int panelHeight = panelWidth * 4 / 3;
        double scale = Math.min(panelWidth / (double) source.getWidth(),
                panelHeight / (double) source.getHeight());
        int width = (int) Math.round(source.getWidth() * scale);
        int height = (int) Math.round(source.getHeight() * scale);
        var panel = new BufferedImage(panelWidth, panelHeight, BufferedImage.TYPE_INT_RGB);
        var g = panel.createGraphics();
        try {
            g.setColor(new Color(0xf2f4f6));
            g.fillRect(0, 0, panelWidth, panelHeight);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(source, (panelWidth - width) / 2, (panelHeight - height) / 2,
                    width, height, null);
        } finally {
            g.dispose();
        }
        return panel;
    }

    static BufferedImage onPaper(BufferedImage source) {
        var target = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        var g = target.createGraphics();
        try {
            g.setColor(new Color(0xfffefa));
            g.fillRect(0, 0, target.getWidth(), target.getHeight());
            g.drawImage(source, 0, 0, null);
        } finally {
            g.dispose();
        }
        return target;
    }

    static BufferedImage contactSheet(String title, List<Panel> panels, int columns) throws IOException {
        if (panels.isEmpty() || columns < 1) throw new IllegalArgumentException("No panels");
        int cellWidth = panels.stream().mapToInt(panel -> panel.image().getWidth()).max().orElse(1);
        int cellHeight = panels.stream().mapToInt(panel -> panel.image().getHeight()).max().orElse(1);
        int labelHeight = 30;
        int gap = 18;
        int margin = 24;
        int rows = (panels.size() + columns - 1) / columns;
        int width = margin * 2 + columns * cellWidth + (columns - 1) * gap;
        int height = margin * 2 + 42 + rows * (labelHeight + cellHeight + gap) - gap;
        var sheet = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var g = sheet.createGraphics();
        try {
            g.setColor(new Color(0xf2f4f6));
            g.fillRect(0, 0, width, height);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(new Color(0x20334a));
            g.setFont(new Font("SansSerif", Font.BOLD, 19));
            g.drawString(title, margin, 28);
            for (int index = 0; index < panels.size(); index++) {
                int column = index % columns;
                int row = index / columns;
                int x = margin + column * (cellWidth + gap);
                int y = margin + 42 + row * (labelHeight + cellHeight + gap);
                g.setFont(new Font("SansSerif", Font.BOLD, 15));
                g.setColor(new Color(0x20334a));
                g.drawString(panels.get(index).label(), x + 1, y + 20);
                int px = x + (cellWidth - panels.get(index).image().getWidth()) / 2;
                g.drawImage(panels.get(index).image(), px, y + labelHeight, null);
            }
        } finally {
            g.dispose();
        }
        return sheet;
    }
}
