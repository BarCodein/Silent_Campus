package org.quietcampus.desktop;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import static org.quietcampus.desktop.Controls.button;

/** Keep both sides at usable widths. A narrow window switches sides without recreating editors. */
final class StudySplit extends BorderPane {
    private final Region editor;
    private final Region result;
    private final HBox compact;
    private final HBox columns;
    private boolean onRight;
    private boolean small;

    StudySplit(Region editor, Region result, String inputName, String outputName) {
        this.editor = editor;
        this.result = result;
        editor.setMinWidth(0);
        result.setMinWidth(0);
        editor.setPrefWidth(480);
        result.setPrefWidth(540);
        editor.getStyleClass().add("study-editor");
        result.getStyleClass().add("study-output");
        HBox.setHgrow(editor, Priority.ALWAYS);
        HBox.setHgrow(result, Priority.ALWAYS);
        var left = button(inputName, inputName, "theme", () -> show(false));
        var right = button(outputName, outputName, "theme", () -> show(true));
        compact = new HBox(12, left, right);
        compact.getStyleClass().add("study-compact");
        compact.setAlignment(Pos.CENTER);
        columns = new HBox(editor, result);
        setCenter(columns);
        widthProperty().addListener((o, old, width) -> {
            if (small != (width.doubleValue() < 840)) {
                small = !small;
                layoutPanes();
            }
        });
    }

    void show(boolean right) {
        onRight = right;
        if (small) layoutPanes();
    }

    private void layoutPanes() {
        setTop(small ? compact : null);
        show(editor, !small || !onRight);
        show(result, !small || onRight);
        compact.getChildren().get(0).setDisable(!onRight);
        compact.getChildren().get(1).setDisable(onRight);
    }

    private static void show(Node node, boolean show) {
        node.setManaged(show);
        node.setVisible(show);
    }
}
