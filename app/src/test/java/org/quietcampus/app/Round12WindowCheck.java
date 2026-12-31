package org.quietcampus.app;

import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.app.Round12IntegrationTest.NOW;

/** Run in its own test JVM with synthetic hosts. Never use a saved profile. */
class Round12WindowCheck {
    @TempDir Path folder;

    @Test void settingsAndCourseList() throws Exception {
        var host = Round12IntegrationTest.practice(Files.createDirectory(folder.resolve("demo")), NOW);
        var demo = host.open();
        try {
            demo.ready().toCompletableFuture().get(15, TimeUnit.SECONDS);
            demo.markOffline();
            click("设置");
            click("practice-allow-list");
            click("practice-toggle-quiz");
            until("permit", root -> contains(root, "自动处理至"));
            click("practice-toggle-quiz");
            until("revoked", root -> !contains(root, "自动处理至"));
            click("practice-toggle-assignment");
            until("assignment", root -> contains(root, "自动处理至"));
            click("practice-run");
            until("result", root -> contains(root, "本次新增完成 1 项") && contains(root, "已核验"));
            click("practice-run");
            until("deduplication", root -> contains(root, "本次新增完成 0 项"));
            var teacher = CourseConnectorHostTest.weeklyCourse(NOW.instant().plusSeconds(7200));
            var second = StudyWindowCheck.personal(folder.resolve("courses"), NOW, List.of(teacher));
            title = "QuietCampus";
            var courses = second.open();
            try {
                courses.ready().toCompletableFuture().get(15, TimeUnit.SECONDS);
                var api = second.courses().orElseThrow();
                var identity = api.find("mooc", UUID.randomUUID()).toCompletableFuture()
                        .get(5, TimeUnit.SECONDS).value().orElseThrow();
                assertTrue(api.confirm(identity.ticket(), "合成账号").toCompletableFuture()
                        .get(5, TimeUnit.SECONDS).value().orElseThrow());
                click("来源");
                click("mooc-assessments-toggle");
                until("visible records", root -> contains(root, "第一周单元测验") && contains(root, "第一周作业")
                        && contains(root, "18:00 · 进度未知") && contains(root, "18:00 · 待完成"));
                click("设置");
                until("personal settings", root -> root.lookup("#urgent-keywords") != null
                        && root.lookup("#practice-delegation") == null);
            } finally {
                courses.close();
                courses.closed().toCompletableFuture().get(10, TimeUnit.SECONDS);
            }
        } finally {
            demo.close();
            demo.closed().toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
    }

    private static boolean contains(Parent root, String text) {
        return root.lookupAll(".label").stream().anyMatch(n -> n instanceof Label label
                && label.getText() != null && label.getText().contains(text));
    }

    private String title = "QuietCampus · 离线体验";

    private void click(String button) throws Exception {
        until(button, root -> {
            for (var control : root.lookupAll(".button")) {
                if (control instanceof Button b && (button.equals(b.getId()) || button.equals(b.getText()))
                        && b.isVisible() && !b.isDisabled()) {
                    b.fire();
                    return true;
                }
            }
            return false;
        });
    }

    private void until(String step, Predicate<Parent> action) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        do {
            Callable<Boolean> check = () -> Window.getWindows().stream()
                    .filter(w -> w instanceof Stage s && s.isShowing() && title.equals(s.getTitle()))
                    .map(w -> w.getScene().getRoot()).reduce((first, last) -> last).map(action::test).orElse(false);
            var result = new FutureTask<>(check);
            Platform.runLater(result);
            if (result.get(5, TimeUnit.SECONDS)) return;
            Thread.sleep(35);
        } while (System.nanoTime() < end);
        fail("No window state for " + step);
    }
}
