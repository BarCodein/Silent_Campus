package org.quietcampus.desktop;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.RawItem;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;

/** 只接收已经读取的快照，JavaFX 线程不访问插件或数据库。 */
public final class InboxWindow {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MM 月 dd 日  HH:mm")
            .withZone(ZoneId.systemDefault());

    private InboxWindow() {}

    public static void showDemo(List<RawItem> items, SourceState state, boolean smoke) {
        Platform.startup(() -> {
            try {
                var window = new Stage();
                window.setTitle("QuietCampus · 本地演示");
                window.setMinWidth(740);
                window.setMinHeight(460);
                var list = new ListView<RawItem>();
                var filter = new CheckBox("只看有截止时间的事项");
                Scene scene = create(items, state, list, filter);
                window.setScene(scene);
                window.show();
                list.requestFocus();
                if (smoke) {
                    filter.fire();
                    if (list.getItems().size() != 2 || list.getSelectionModel().isEmpty()) {
                        throw new IllegalStateException("Unexpected filtered demo");
                    }
                    filter.fire();
                    if (list.getItems().size() != 3) {
                        throw new IllegalStateException("Unexpected demo size");
                    }
                    System.out.println("UI_SMOKE_OK items=3 filtered=2");
                    Platform.runLater(window::close);
                }
            } catch (RuntimeException | Error failure) {
                System.err.println("Desktop startup failed: " + failure.getClass().getSimpleName());
                System.exit(1);
            }
        });
    }

    private static Scene create(List<RawItem> items, SourceState state, ListView<RawItem> list, CheckBox filter) {
        var spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        var header = new HBox(16, label("QuietCampus", "brand"), spacer,
                label("模拟数据", "badge"), label(health(state.status()), "muted"));
        header.getStyleClass().add("header");
        header.setAlignment(Pos.CENTER_LEFT);

        var detail = new VBox(18);
        detail.getStyleClass().add("detail");
        list.setPlaceholder(label("当前筛选下没有事项", "muted"));
        list.setCellFactory(view -> new ListCell<>() {
            @Override
            protected void updateItem(RawItem item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : new VBox(6, label(item.title(), "row-title"),
                        label(kind(item) + "    " + due(item), "muted")));
            }
        });
        list.getSelectionModel().selectedItemProperty().addListener((observable, old, item) -> {
            if (item == null) {
                detail.getChildren().setAll(label("选择一条记录查看详情", "muted"));
                return;
            }
            var body = label(item.body(), "body");
            body.setWrapText(true);
            detail.getChildren().setAll(label(kind(item) + "   /   演示课程", "type"),
                    label(item.title(), "title"), label(due(item), "muted"), body);
        });
        Runnable refresh = () -> {
            list.setItems(FXCollections.observableArrayList(items.stream()
                    .filter(i -> !filter.isSelected() || i.dueAt().isPresent()).toList()));
            list.getSelectionModel().selectFirst();
        };
        filter.setOnAction(event -> refresh.run());
        refresh.run();
        var sidebar = new VBox(15, label("收件箱", "heading"), filter, list);
        VBox.setVgrow(list, Priority.ALWAYS);
        sidebar.setPrefWidth(318);
        sidebar.getStyleClass().add("sidebar");
        var scene = new Scene(new BorderPane(detail, header, null, null, sidebar), 890, 540);
        scene.getStylesheets().add(Objects.requireNonNull(InboxWindow.class.getResource("inbox.css")).toExternalForm());
        return scene;
    }

    private static String health(SourceState.Status status) {
        return switch (status) {
            case CURRENT -> "本轮同步完成";
            case MORE -> "仍有未读取的记录";
            case NEVER -> "尚未同步";
            case LOGIN_REQUIRED -> "需要重新登录";
            case UNAVAILABLE -> "同步失败，数据可能过期";
            case INVALID_DATA -> "来源返回异常，数据可能不完整";
        };
    }

    private static String kind(RawItem item) {
        return switch (item.kind()) {
            case ASSIGNMENT -> "作业";
            case QUIZ -> "测验";
            case ANNOUNCEMENT -> "公告";
            case LESSON -> "课堂";
            case CHECK_IN -> "签到";
            case MESSAGE -> "消息";
            case OTHER -> "其他";
        };
    }

    private static String due(RawItem item) {
        return item.dueAt().map(time -> TIME.format(time) + " 截止").orElse("未提供截止时间");
    }

    private static Label label(String value, String style) {
        var label = new Label(value);
        label.getStyleClass().add(style);
        return label;
    }
}
