package org.quietcampus.desktop;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Local stroke experiment using eight public Make Me a Hanzi / Hanzi Writer Data
 * records (Arphic Public License). Only the public medians are drawn here by our
 * own code. No connecting line is invented between neighbouring strokes or
 * characters, and this is not a personal handwriting sample.
 */
final class R9StrokeLab {
    static final List<String> CHARACTERS = List.of("平", "衡", "位", "置", "振", "动", "速", "度");
    private static final int WIDTH = R9Paper.WIDTH;
    private static final int HEIGHT = R9Paper.HEIGHT;
    private static final Color PAPER = new Color(0xfffefa);
    private static final Color INK = new Color(0x1c3963);
    private static final Color HEAD = new Color(0x142f57);
    private static final Color LABEL = new Color(0x41556b);
    private static final Color SKELETON = new Color(0x2b5f8a);
    private static final Color ORDER = new Color(0xa4553d);
    private static final Color BORDER = new Color(0xd9e5ed);
    private static final FontRenderContext METRICS = new FontRenderContext(null, true, true);
    private static final int[] PHRASE_X = {430, 760, 940};

    record GlyphData(String character, List<List<double[]>> medians) {
        int strokeCount() {
            return medians.size();
        }
    }

    record FontChoice(String label, Font font, boolean available) {
    }

    record Result(BufferedImage mediansPage, BufferedImage phrasePage) {
    }

    private R9StrokeLab() {
    }

    static List<GlyphData> load(Path directory) throws IOException {
        var result = new ArrayList<GlyphData>();
        for (String character : CHARACTERS) {
            Path file = directory.resolve(character + ".json");
            if (!Files.isRegularFile(file)) throw new IOException("Missing Hanzi Writer Data: " + character);
            JsonObject object = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            JsonArray medians = object.getAsJsonArray("medians");
            var strokes = new ArrayList<List<double[]>>();
            for (int index = 0; index < medians.size(); index++) {
                JsonArray stroke = medians.get(index).getAsJsonArray();
                var points = new ArrayList<double[]>();
                for (int p = 0; p < stroke.size(); p++) {
                    JsonArray point = stroke.get(p).getAsJsonArray();
                    points.add(new double[]{point.get(0).getAsDouble(), point.get(1).getAsDouble()});
                }
                if (points.size() < 2) throw new IOException("Median has fewer than two points: " + character);
                strokes.add(List.copyOf(points));
            }
            if (strokes.size() != object.getAsJsonArray("strokes").size()) {
                throw new IOException("Stroke/median count mismatch: " + character);
            }
            result.add(new GlyphData(character, List.copyOf(strokes)));
        }
        return List.copyOf(result);
    }

    static Result render(List<GlyphData> data, List<FontChoice> fonts) {
        var mediansPage = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        var phrasePage = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        var g1 = mediansPage.createGraphics();
        try {
            setup(g1);
            g1.setColor(PAPER);
            g1.fillRect(0, 0, WIDTH, HEIGHT);
            g1.setColor(HEAD);
            g1.setFont(new Font("SansSerif", Font.BOLD, 34));
            g1.drawString("笔顺中线与受控提按 · 局部实验", 64, 76);
            g1.setColor(LABEL);
            g1.setFont(new Font("SansSerif", Font.PLAIN, 19));
            g1.drawString("公开 Arphic 笔顺中线（Make Me a Hanzi / Hanzi Writer Data）· 只画真实轨迹与自主宽度，"
                    + "不把印刷轮廓当真实笔迹。", 64, 114);
            g1.drawString("每格：中线/序号、受控提按重建、Yozai Light 参照；不连接相邻笔画或相邻字。", 64, 142);

            var yozai = new Font("Yozai Light", Font.PLAIN, 1);
            int cellWidth = 550;
            int cellHeight = 300;
            int startX = 62;
            int startY = 170;
            int tile = 164;
            int innerGap = 10;
            for (int index = 0; index < data.size(); index++) {
                var glyph = data.get(index);
                int column = index % 2;
                int row = index / 2;
                int x = startX + column * (cellWidth + 16);
                int y = startY + row * cellHeight;
                g1.setColor(HEAD);
                g1.setFont(new Font("SansSerif", Font.BOLD, 21));
                String code = String.format(Locale.ROOT, "U+%04X", glyph.character().codePointAt(0));
                g1.drawString(glyph.character() + "  " + code + "  ·  " + glyph.strokeCount() + " 画",
                        x + 4, y + 24);
                int tileY = y + 38;
                int x0 = x + 4;
                int x1 = x0 + tile + innerGap;
                int x2 = x1 + tile + innerGap;
                drawTileBorder(g1, x0, tileY, tile);
                drawTileBorder(g1, x1, tileY, tile);
                drawTileBorder(g1, x2, tileY, tile);
                drawSkeleton(g1, glyph, x0, tileY, tile);
                drawPressureGlyph(g1, glyph, x1, tileY, tile, INK);
                drawReference(g1, glyph.character(), x2, tileY, tile, yozai);
                g1.setColor(LABEL);
                g1.setFont(new Font("SansSerif", Font.PLAIN, 16));
                g1.drawString("中线+笔顺", x0 + 38, tileY + tile + 24);
                g1.drawString("受控提按(模拟)", x1 + 22, tileY + tile + 24);
                g1.drawString("Yozai 参照", x2 + 34, tileY + tile + 24);
            }
            g1.setColor(LABEL);
            g1.setFont(new Font("SansSerif", Font.PLAIN, 19));
            g1.drawString("宽度模型：每笔按中点较重、两端较轻的可控轮廓，只有笔顺中线来自公开数据；不是原始笔压采集。", 64, 1456);
            g1.drawString("数据许可：Arphic Public License；仅取“平衡位置 / 振动 / 速度”所需 8 字，原始 JSON 留在临时目录，不进入仓库。", 64, 1490);
            g1.drawString("目的：验证连线不能靠把相邻印刷轮廓硬接；字内连笔与算法模拟必须分开判断。", 64, 1524);
        } finally {
            g1.dispose();
        }

        var g2 = phrasePage.createGraphics();
        try {
            setup(g2);
            g2.setColor(PAPER);
            g2.fillRect(0, 0, WIDTH, HEIGHT);
            g2.setColor(HEAD);
            g2.setFont(new Font("SansSerif", Font.BOLD, 34));
            g2.drawString("同区词组选型板 · 字体自带连笔 vs 算法提按", 64, 76);
            g2.setColor(LABEL);
            g2.setFont(new Font("SansSerif", Font.PLAIN, 19));
            g2.drawString("只用同一组 8 个公开中线字；上方各字体是字体自带轮廓，最下行是本实验算法重建。", 64, 114);
            g2.drawString("不把字体自带连笔归功于算法；不向字体轮廓或相邻汉字硬加连线。", 64, 142);

            int[] phraseX = PHRASE_X;
            g2.setFont(new Font("SansSerif", Font.BOLD, 22));
            g2.setColor(HEAD);
            for (int p = 0; p < 3; p++) g2.drawString(R9Sample.phrases()[p], phraseX[p], 204);

            int row = 0;
            int firstRowBaseline = 285;
            for (var choice : fonts) {
                if (!choice.available()) continue;
                boolean covers = true;
                for (String phrase : R9Sample.phrases()) {
                    for (int at = 0; at < phrase.length(); at++) {
                        if (!choice.font().canDisplay(phrase.codePointAt(at))) covers = false;
                    }
                }
                if (!covers) continue;
                int baseline = firstRowBaseline + row * 128;
                drawFontRow(g2, choice, phraseX, baseline, 60.0f);
                row++;
            }
            int medianBaseline = firstRowBaseline + row * 128;
            drawMedianRow(g2, data, "中线提按重建（算法，非字体）", medianBaseline, 62);
            int footerY = medianBaseline + 108;
            g2.setColor(LABEL);
            g2.setFont(new Font("SansSerif", Font.PLAIN, 19));
            g2.drawString("建议判断：先看“平衡位置 / 振动 / 速度”是否一眼可读，再看连笔是否来自字形本身、转折是否自然。", 64, footerY);
            g2.drawString("已知失败：重墨行书会把“速度/振动”压成难辨笔画；纯字体拼接会把不同书写风格混在同一行。", 64, footerY + 34);
            g2.drawString("Yono Hand 本页为 0.100 验证 fixture；当前 0.300 构建文件未取得；Zhi Mang Xing 为行书毛笔风对照，不作首选。", 64, footerY + 68);
            g2.drawString("数据许可：Hanzi Writer Data / Make Me a Hanzi，Arphic Public License；只生成本地合成样张。", 64, footerY + 102);
        } finally {
            g2.dispose();
        }
        return new Result(mediansPage, phrasePage);
    }

    private static void setup(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,
                RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    }

    private static void drawTileBorder(Graphics2D g, int x, int y, int tile) {
        g.setColor(BORDER);
        g.setStroke(new BasicStroke(1.2f));
        g.drawRect(x, y, tile, tile);
    }

    private static void drawSkeleton(Graphics2D g, GlyphData glyph, int x, int y, int tile) {
        final double pad = 13;
        g.setStroke(new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        int index = 0;
        for (var stroke : glyph.medians()) {
            var path = new Path2D.Double();
            double[] first = toTile(stroke.get(0)[0], stroke.get(0)[1], x, y, tile, pad);
            path.moveTo(first[0], first[1]);
            for (var point : stroke) {
                double[] mapped = toTile(point[0], point[1], x, y, tile, pad);
                path.lineTo(mapped[0], mapped[1]);
            }
            g.setColor(SKELETON);
            g.draw(path);
            g.setColor(ORDER);
            g.setFont(new Font("SansSerif", Font.BOLD, 12));
            g.drawString(Integer.toString(index + 1), (float) first[0] + 2, (float) first[1] - 2);
            index++;
        }
    }

    private static void drawPressureGlyph(Graphics2D g, GlyphData glyph, int x, int y,
                                          int tile, Color color) {
        final double pad = 13;
        double baseWidth = tile * 0.033;
        int strokeIndex = 0;
        for (var stroke : glyph.medians()) {
            var smooth = smooth(stroke);
            var mapped = new ArrayList<double[]>();
            for (var point : smooth) mapped.add(toTile(point[0], point[1], x, y, tile, pad));
            double total = 0;
            var cumulative = new double[mapped.size()];
            for (int i = 1; i < mapped.size(); i++) {
                total += Math.hypot(mapped.get(i)[0] - mapped.get(i - 1)[0],
                        mapped.get(i)[1] - mapped.get(i - 1)[1]);
                cumulative[i] = total;
            }
            if (total <= 0.001) { strokeIndex++; continue; }
            var left = new ArrayList<double[]>();
            var right = new ArrayList<double[]>();
            for (int i = 0; i < mapped.size(); i++) {
                double[] previous = mapped.get(Math.max(0, i - 1));
                double[] next = mapped.get(Math.min(mapped.size() - 1, i + 1));
                double tx = next[0] - previous[0];
                double ty = next[1] - previous[1];
                double length = Math.hypot(tx, ty);
                if (length < 1e-9) length = 1;
                double nx = -ty / length;
                double ny = tx / length;
                double t = cumulative[i] / total;
                double profile = 0.55 + 0.45 * Math.pow(Math.max(0.0, Math.sin(Math.PI * Math.min(1, t * 1.05))), 0.45);
                profile *= 1.0 - 0.35 * t;
                profile *= 1.0 + 0.055 * Math.sin(2 * Math.PI * (1.2 * t + 0.17 * strokeIndex));
                double half = baseWidth * profile / 2;
                left.add(new double[]{mapped.get(i)[0] + nx * half, mapped.get(i)[1] + ny * half});
                right.add(new double[]{mapped.get(i)[0] - nx * half, mapped.get(i)[1] - ny * half});
            }
            var polygon = new Path2D.Double();
            polygon.moveTo(left.get(0)[0], left.get(0)[1]);
            for (int i = 1; i < left.size(); i++) polygon.lineTo(left.get(i)[0], left.get(i)[1]);
            for (int i = right.size() - 1; i >= 0; i--) polygon.lineTo(right.get(i)[0], right.get(i)[1]);
            polygon.closePath();
            g.setColor(color);
            g.fill(polygon);
            strokeIndex++;
        }
    }

    private static List<double[]> smooth(List<double[]> points) {
        var result = new ArrayList<double[]>();
        int count = points.size();
        if (count == 2) {
            for (int step = 0; step <= 12; step++) {
                double t = step / 12.0;
                result.add(new double[]{
                        points.get(0)[0] + (points.get(1)[0] - points.get(0)[0]) * t,
                        points.get(0)[1] + (points.get(1)[1] - points.get(0)[1]) * t});
            }
            return result;
        }
        for (int segment = 0; segment < count - 1; segment++) {
            double[] p0 = points.get(Math.max(0, segment - 1));
            double[] p1 = points.get(segment);
            double[] p2 = points.get(segment + 1);
            double[] p3 = points.get(Math.min(count - 1, segment + 2));
            for (int step = 0; step < 10; step++) {
                double t = step / 10.0;
                double t2 = t * t;
                double t3 = t2 * t;
                double x = 0.5 * (2 * p1[0] + (-p0[0] + p2[0]) * t
                        + (2 * p0[0] - 5 * p1[0] + 4 * p2[0] - p3[0]) * t2
                        + (-p0[0] + 3 * p1[0] - 3 * p2[0] + p3[0]) * t3);
                double y = 0.5 * (2 * p1[1] + (-p0[1] + p2[1]) * t
                        + (2 * p0[1] - 5 * p1[1] + 4 * p2[1] - p3[1]) * t2
                        + (-p0[1] + 3 * p1[1] - 3 * p2[1] + p3[1]) * t3);
                result.add(new double[]{x, y});
            }
        }
        result.add(points.get(count - 1));
        return result;
    }

    private static double[] toTile(double dataX, double dataY, int x, int y, int tile, double pad) {
        double scale = (tile - 2 * pad) / 1024.0;
        return new double[]{x + pad + dataX * scale, y + pad + (900.0 - dataY) * scale};
    }

    private static void drawReference(Graphics2D g, String character, int x, int y, int tile, Font font) {
        float size = (float) (tile * 0.86);
        var layout = new TextLayout(character, font.deriveFont(size), METRICS);
        var bounds = layout.getBounds();
        double pad = Math.max(0, -bounds.getMinX());
        double width = Math.max(layout.getAdvance(), bounds.getMaxX()) + pad;
        double above = Math.max(size * .64, -bounds.getMinY());
        double below = Math.max(size * .12, bounds.getMaxY());
        double baseline = y + (tile + above - below) / 2;
        g.setColor(INK);
        layout.draw(g, (float) (x + (tile - width) / 2 + pad), (float) baseline);
    }

    private static void drawFontRow(Graphics2D g, FontChoice choice, int[] phraseX, int baseline, float size) {
        g.setColor(HEAD);
        g.setFont(new Font("SansSerif", Font.BOLD, 20));
        g.drawString(choice.label(), 64, baseline - 3);
        g.setColor(INK);
        for (int p = 0; p < 3; p++) {
            var layout = new TextLayout(R9Sample.phrases()[p], choice.font().deriveFont(size), METRICS);
            layout.draw(g, phraseX[p], baseline);
        }
    }

    private static void drawMedianRow(Graphics2D g, List<GlyphData> data, String label,
                                      int baseline, int tile) {
        g.setColor(HEAD);
        g.setFont(new Font("SansSerif", Font.BOLD, 20));
        g.drawString(label, 64, baseline - 3);
        var map = new LinkedHashMap<String, GlyphData>();
        for (var item : data) map.put(item.character(), item);
        int[] phraseX = PHRASE_X;
        for (int p = 0; p < 3; p++) {
            String phrase = R9Sample.phrases()[p];
            for (int at = 0; at < phrase.length(); at++) {
                String ch = phrase.substring(at, at + 1);
                var glyph = map.get(ch);
                if (glyph == null) continue;
                drawPressureGlyph(g, glyph, phraseX[p] + at * tile, baseline - (int) (tile * 0.93), tile, INK);
            }
        }
    }
}
