package org.quietcampus.desktop;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;

/** Isolated render harness for the existing PaperFormula class; not part of the app. */
final class FormulaBaseline {
    public static void main(String[] args) throws IOException {
        if (args.length != 4) {
            throw new IllegalArgumentException("usage: FormulaBaseline <input.tsv> <outDir> <size> <status.tsv>");
        }
        Path input = Path.of(args[0]);
        Path outDir = Path.of(args[1]);
        double size = Double.parseDouble(args[2]);
        Path status = Path.of(args[3]);
        Files.createDirectories(outDir);
        var fonts = new PaperFormula.Fonts(true);
        var lines = new StringBuilder();
        for (String row : Files.readAllLines(input, StandardCharsets.UTF_8)) {
            if (row.isBlank()) continue;
            int split = row.indexOf('\t');
            String id = row.substring(0, split);
            String latex = row.substring(split + 1);
            try {
                var box = PaperFormula.parse(latex, fonts, size);
                int margin = 28;
                int width = (int) Math.ceil(box.width()) + 2 * margin;
                int height = (int) Math.ceil(box.above() + box.below()) + 2 * margin;
                var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                var g = image.createGraphics();
                try {
                    g.setColor(Color.WHITE);
                    g.fillRect(0, 0, width, height);
                    g.setColor(Color.BLACK);
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    box.paint(g, margin, margin + box.above());
                } finally {
                    g.dispose();
                }
                Path file = outDir.resolve(id + ".png");
                ImageIO.write(image, "png", file.toFile());
                lines.append(id).append('\t').append("true").append('\t')
                     .append(width).append('\t').append(height).append('\t').append('\n');
            } catch (PaperFormula.LayoutError error) {
                lines.append(id).append('\t').append("false").append('\t').append('\t').append('\t')
                     .append(error.getMessage().replace('\t', ' ').replace('\n', ' ')).append('\n');
            }
        }
        Files.writeString(status, lines.toString(), StandardCharsets.UTF_8);
    }
}
