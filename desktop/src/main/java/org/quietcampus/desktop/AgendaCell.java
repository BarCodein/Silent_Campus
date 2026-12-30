package org.quietcampus.desktop;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.time.ZonedDateTime;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.quietcampus.desktop.Controls.*;

final class AgendaCell extends ListCell<AgendaEntry> {
    private final Supplier<ZonedDateTime> clock;
    private final Label title = label("", "row-title");
    private final Label preview = label("", "row-preview");
    private final boolean previews;
    private final Function<AgendaEntry, String> inbox;
    private final Label origin = label("", "muted");
    private final Label due = label("", "small");
    private final Label observed = label("", "small");
    private final Tooltip fullTitle = new Tooltip();
    private final HBox line = new HBox(8);
    private final HBox metadata = new HBox(5, origin, spacer(), observed);
    private final VBox row = new VBox(5, line, title, preview, metadata);

    AgendaCell(Supplier<ZonedDateTime> clock) {
        this(clock, false, row -> "");
    }

    AgendaCell(Supplier<ZonedDateTime> clock, boolean previews, Function<AgendaEntry, String> inbox) {
        this.clock = clock;
        this.previews = previews;
        this.inbox = inbox;
        preview.managedProperty().bind(preview.visibleProperty());
        line.setAlignment(Pos.CENTER_LEFT);
        metadata.setAlignment(Pos.CENTER_LEFT);
        fullTitle.setMaxWidth(380);
        fullTitle.setWrapText(true);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMinWidth(0);
        row.prefWidthProperty().bind(widthProperty().subtract(36));
        row.setMaxWidth(USE_PREF_SIZE);
    }

    @Override
    protected void updateItem(AgendaEntry entry, boolean empty) {
        super.updateItem(entry, empty);
        if (empty || entry == null) {
            preview.setText("");
            preview.setVisible(false);
            setGraphic(null);
            setAccessibleText(null);
            setTooltip(null);
            return;
        }
        var now = clock.get();
        var rank = entry.rank(now);
        var tag = badge(rank);
        if (rank == AgendaEntry.Rank.CLOSED) {
            tag.setText(entry.progress());
        }
        title.setText(entry.title().replaceAll("\\R", " "));
        preview.setText(previews ? entry.preview() : "");
        preview.setVisible(!preview.getText().isEmpty());
        fullTitle.setText(entry.title());
        setTooltip(fullTitle);
        String local = inbox.apply(entry);
        origin.setText((local.isEmpty() ? "" : local + "   ·   ") + entry.kind() + "   ·   " + entry.source());
        observed.setText(entry.observed().map(value -> entry.hasSentTime()
                ? TimeLabels.shortTime(value, now) : TimeLabels.collected(value, now)).orElse(""));
        observed.setManaged(entry.observed().isPresent());
        due.setText(entry.conversation() ? "" : entry.lessonLog() ? "仅供回顾" : TimeLabels.due(entry.due(), now));
        line.getChildren().setAll(tag, spacer(), due);
        setGraphic(row);
        setAccessibleText(String.join("，", title.getText() + (preview.isVisible() ? "，" + preview.getText() : ""),
                tag.getText(), due.getText(),
                origin.getText(), entry.progress()) + (entry.localTask() ? "" : "，" + observed.getText()));
    }
}
