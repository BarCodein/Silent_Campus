package org.quietcampus.desktop;

import javafx.scene.layout.StackPane;
import javafx.scene.shape.SVGPath;

/** 矢量线条跟随 JavaFX 输出缩放，文字始终由对应按钮或标签提供。 */
enum WorkspaceIcon {
    CAMPUS("M1 6 L9 2 L17 6 L9 10 Z M4 8 V13 Q9 17 14 13 V8 M17 6 V12"),
    CALENDAR("M2 5 Q2 3 4 3 H14 Q16 3 16 5 V14 Q16 16 14 16 H4 Q2 16 2 14 Z M2 7 H16 M6 1 V5 M12 1 V5 M6 11 H9"),
    INBOX("M1 10 L4 3 H14 L17 10 V15 H1 Z M1 10 H6 L7 12 H11 L12 10 H17"),
    TASKS("M13 8 V15 H2 V4 H10 M6 7 L9 10 L16 2"),
    STUDY("M2 3 Q5 2 9 4 Q13 2 16 3 V15 Q12 14 9 16 Q6 14 2 15 Z M9 4 V16 M4 6 L7 7 M4 9 L7 10"),
    BRIEFING("M2 2 H13 V14 Q13 16 15 16 H4 Q2 16 2 14 Z M13 6 H17 V14 Q17 16 15 16 M5 6 H10 M5 9 H10 M5 12 H8"),
    SOURCES("M2 5 H16 V1 H2 Z M2 12 H16 V8 H2 Z M5 3 H6 M5 10 H6 M9 12 V16 M5 16 H13"),
    FOCUS("M9 4 A6 6 0 1 1 8.99 4 Z M9 10 L12 7 M7 1 H11 M9 1 V4 M14 5 L16 3"),
    SETTINGS("M2 5 H5 M9 5 H16 M7 3 A2 2 0 1 0 7.01 3 Z M2 13 H9 M13 13 H16 M11 11 A2 2 0 1 0 11.01 11 Z"),
    OFFLINE("M2 3 H16 V13 H2 Z M1 16 H17 M6 8 L8 10 L12 6"),
    PERSONAL("M9 2 A3.2 3.2 0 1 1 8.99 2 Z M2 16 Q2 11 9 11 Q16 11 16 16"),
    REFRESH("M16 8 A7 7 0 1 0 15 13 M16 3 V8 H11"),
    SEARCH("M7 2 A5.5 5.5 0 1 1 6.99 2 Z M11 12 L16 17"),
    CHECK("M9 1 A8 8 0 1 1 8.99 1 Z M5 9 L8 12 L13 6"),
    NOTICE("M9 1 A8 8 0 1 1 8.99 1 Z M9 5 V10 M9 13 V13.2"),
    PAUSE("M6 3 V15 M12 3 V15"),
    PLAY("M5 2 L15 9 L5 16 Z"),
    BELL("M3 13 V8 Q3 3 9 3 Q15 3 15 8 V13 L17 14 H1 Z M7 16 Q9 18 11 16 M9 1 V3");

    private final String path;

    WorkspaceIcon(String path) {
        this.path = path;
    }

    StackPane graphic() {
        SVGPath shape = Controls.icon(path, "workspace-icon");
        var box = new StackPane(shape);
        box.setMinSize(18, 18);
        box.setPrefSize(18, 18);
        box.setMaxSize(18, 18);
        box.setMouseTransparent(true);
        return box;
    }
}
