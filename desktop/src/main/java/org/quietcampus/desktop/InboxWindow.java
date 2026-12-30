package org.quietcampus.desktop;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.quietcampus.core.SourceState;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.function.BiFunction;

/** 只接收已经读取的快照，JavaFX 线程不访问插件或数据库。 */
public final class InboxWindow {
    private InboxWindow() {}

    public static void showDemo(List<RawItem> items, SourceState state, boolean smoke) {
        launch(Agenda.single(items, state), Clock.systemDefaultZone(), smoke, null);
    }

    /** 多来源模拟入口，和原入口一样由宿主在 JavaFX 启动前调用一次。 */
    public static void showDemo(List<RawItem> items, List<Task> tasks,
                                Map<SourceKey, SourceState> states, Clock clock) {
        showDemo(items, tasks, states, clock, false);
    }

    public static void showDemo(List<RawItem> items, List<Task> tasks,
                                Map<SourceKey, SourceState> states, Clock clock, boolean smoke) {
        launch(new Agenda(items, tasks, states), clock, smoke, null);
    }

    /** 唯一带本地写操作的模拟入口。回调在后台接收原始任务及目标状态，完成时返回已持久化的任务。 */
    public static void showDemo(List<RawItem> items, List<Task> tasks,
                                Map<SourceKey, SourceState> states, Clock clock, boolean smoke,
                                BiFunction<Task, Task.Status, CompletionStage<Task>> changeStatus) {
        launch(new Agenda(items, tasks, states), clock, smoke, Objects.requireNonNull(changeStatus));
    }

    private static void launch(Agenda agenda, Clock clock, boolean smoke,
                               BiFunction<Task, Task.Status, CompletionStage<Task>> changeStatus) {
        Platform.startup(() -> {
            try {
                var bounds = Screen.getPrimary().getVisualBounds();
                var view = new InboxView(agenda, clock,
                        Math.min(1050, bounds.getWidth() * 0.9), Math.min(710, bounds.getHeight() * 0.86),
                        changeStatus);
                var window = new Stage();
                window.setTitle("QuietCampus · 本地演示");
                window.setMinWidth(Math.min(400, bounds.getWidth()));
                window.setMinHeight(Math.min(500, bounds.getHeight()));
                window.setScene(view.scene());
                window.show();
                if (smoke) {
                    view.verifyDemo();
                    System.out.println("UI_SMOKE_OK items=3 filtered=2");
                    Platform.runLater(window::close);
                } else {
                    var refresh = new Timeline(new KeyFrame(Duration.seconds(30), event -> view.tick()));
                    refresh.setCycleCount(Animation.INDEFINITE);
                    window.setOnHidden(event -> refresh.stop());
                    refresh.play();
                }
            } catch (RuntimeException | Error failure) {
                System.err.println("Desktop startup failed: " + failure.getClass().getSimpleName());
                System.exit(1);
            }
        });
    }
}
