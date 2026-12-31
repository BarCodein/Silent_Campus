package org.quietcampus.desktop;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Isolated 70px repeated-character sheet. Whole-glyph and line jitter are off,
 * so every visible change in this sheet comes only from R9GlyphWarp.
 */
final class R9InkSheet {
    static final int WIDTH = R9Paper.WIDTH;
    static final int HEIGHT = R9Paper.HEIGHT;
    private static final Color PAPER = new Color(0xfffefa);
    private static final Color INK = new Color(0x1c3963);
    private static final Color HEAD = new Color(0x142f57);
    private static final Color LABEL = new Color(0x41556b);
    private static final long STYLE_SEED = 81437L;

    record Row(String label, R9InkStyle ink) {
    }

    private R9InkSheet() {
    }

    static BufferedImage render(R9InkStyle off, R9InkStyle bend, R9InkStyle mild,
                                R9InkStyle otherSeed, R9InkStyle stronger) {
        var image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,
                    RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g.setColor(PAPER);
            g.fillRect(0, 0, WIDTH, HEIGHT);

            g.setColor(HEAD);
            g.setFont(new Font("SansSerif", Font.BOLD, 36));
            g.drawString("字内笔画变化 · 重复字隔离实验", 96, 112);
            g.setColor(LABEL);
            g.setFont(new Font("SansSerif", Font.PLAIN, 20));
            g.drawString("悠哉 Light · 70px · 关闭整字/行扰动，只比较同一个字在不同位置的笔画", 96, 154);

            var rows = new ArrayList<Row>();
            rows.add(new Row("A 关闭字内变形（整字/行也关闭）", off));
            rows.add(new Row(String.format(Locale.ROOT, "B 只加平滑弯曲 %.2fpx · 种子 81437", bend.bendPx()), bend));
            rows.add(new Row(String.format(Locale.ROOT,
                    "C 弯曲 %.2fpx + 提按 %.2f · 种子 81437", mild.bendPx(), mild.pressure()), mild));
            rows.add(new Row(String.format(Locale.ROOT,
                    "D 同参数换种子 · 种子 %d", otherSeed.seed()), otherSeed));
            rows.add(new Row(String.format(Locale.ROOT,
                    "E 过量对照（不推荐，强度测试）· 弯曲 %.2fpx + 提按 %.2f",
                    stronger.bendPx(), stronger.pressure()),
                    stronger));

            var fonts = new R9TextFonts(true, "Yozai Light");
            var style = R7Style.original(STYLE_SEED);
            int rowTop = 208;
            int index = 0;
            for (var row : rows) {
                g.setColor(LABEL);
                g.setFont(new Font("SansSerif", Font.BOLD, 21));
                g.drawString(row.label(), 96, rowTop);
                g.setColor(INK);
                var first = fonts.jittered(R9Sample.inkSheetLine(), 70, style,
                        "ink-row-" + index, 0, row.ink());
                first.paint(g, 100, rowTop + 82);
                var second = fonts.jittered(R9Sample.inkSheetSecondLine(), 70, style,
                        "ink-row-second-" + index, 0, row.ink());
                second.paint(g, 100, rowTop + 166);
                rowTop += 260;
                index++;
            }
            g.setColor(LABEL);
            g.setFont(new Font("SansSerif", Font.PLAIN, 20));
            g.drawString("所有行使用同一字体、字号、纸色与墨色；A 为关闭态，B–E 只改变字内变形。", 96, 1570);
            g.drawString("随机键由种子、稳定行名和字符位置决定；同种子重复渲染应逐像素相同。", 96, 1606);
            g.drawString("本页是隔离实验，不是物理稿；纸面为浅色平纸，无公式。", 96, 1642);
        } finally {
            g.dispose();
        }
        return image;
    }
}
