package org.quietcampus.desktop;

import java.awt.AWTError;
import java.awt.AWTException;
import java.awt.Color;
import java.awt.EventQueue;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** AWT 托盘只使用通用图标和应用名。测试注入替身，不改系统托盘。 */
interface WorkspaceTray {
    CompletionStage<Boolean> install(Runnable restore, Runnable exit);
    void remove();

    final class SystemIcon implements WorkspaceTray {
        private TrayIcon icon;

        @Override
        public CompletionStage<Boolean> install(Runnable restore, Runnable exit) {
            var result = new CompletableFuture<Boolean>();
            EventQueue.invokeLater(() -> {
                try {
                    if (!SystemTray.isSupported()) {
                        result.complete(false);
                        return;
                    }
                    var image = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
                    var pen = image.createGraphics();
                    try {
                        pen.setColor(new Color(0x08695b));
                        pen.fillRoundRect(0, 0, 32, 32, 10, 10);
                        pen.setColor(Color.WHITE);
                        pen.fillOval(6, 5, 20, 20);
                        pen.setColor(new Color(0x08695b));
                        pen.fillOval(10, 9, 12, 12);
                        pen.setColor(Color.WHITE);
                        pen.fillRoundRect(19, 20, 8, 7, 3, 3);
                    } finally {
                        pen.dispose();
                    }
                    var menu = new PopupMenu();
                    var show = new MenuItem("打开 QuietCampus");
                    var quit = new MenuItem("退出 QuietCampus");
                    show.addActionListener(event -> restore.run());
                    quit.addActionListener(event -> exit.run());
                    menu.add(show);
                    menu.addSeparator();
                    menu.add(quit);
                    var candidate = new TrayIcon(image, "QuietCampus", menu);
                    candidate.setImageAutoSize(true);
                    candidate.addActionListener(event -> restore.run());
                    SystemTray.getSystemTray().add(candidate);
                    icon = candidate;
                    result.complete(true);
                } catch (RuntimeException | AWTException | LinkageError | AWTError unavailable) {
                    result.complete(false);
                }
            });
            return result;
        }

        @Override
        public void remove() {
            EventQueue.invokeLater(() -> {
                if (icon != null) {
                    SystemTray.getSystemTray().remove(icon);
                    icon = null;
                }
            });
        }
    }
}
