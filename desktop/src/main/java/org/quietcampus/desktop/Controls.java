package org.quietcampus.desktop;

import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.shape.SVGPath;

final class Controls {
    private Controls() {}

    static Label label(String value, String... styles) {
        var label = new Label(value);
        label.getStyleClass().addAll(styles);
        label.setMinWidth(0);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

    static Label paragraph(String value, String... styles) {
        var label = label(value, styles);
        label.setWrapText(true);
        label.setMaxWidth(Double.MAX_VALUE);
        return label;
    }

    static Label badge(AgendaEntry.Rank rank) {
        var badge = label(rank.label, "badge", rank.style);
        badge.setMinWidth(Region.USE_PREF_SIZE);
        return badge;
    }

    static Button button(String text, String description, String style, Runnable action) {
        var button = button(text, description, style);
        button.setOnAction(event -> action.run());
        return button;
    }

    static Button button(String text, String description, String style) {
        var button = new Button(text);
        button.getStyleClass().add(style);
        button.setMinSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        button.setTooltip(new Tooltip(description));
        button.setAccessibleText(description);
        return button;
    }

    static Region spacer() {
        var space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        return space;
    }

    static SVGPath icon(String path, String style) {
        var graphic = new SVGPath();
        graphic.setContent(path);
        graphic.getStyleClass().add(style);
        return graphic;
    }

    static ScrollPane scroll(String name) {
        var scroll = new ScrollPane();
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setFocusTraversable(true);
        scroll.setAccessibleText(name);
        scroll.setMinWidth(0);
        scroll.setMinHeight(0);
        return scroll;
    }
}
