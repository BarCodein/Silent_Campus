package org.quietcampus.app;

import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.app.Round12IntegrationTest.NOW;

/** Run in its own test JVM with synthetic hosts. Never use a saved profile. */
class Round12WindowCheck {
    @TempDir Path folder;

    @Test void exerciseFeedbackTracksLookupAndRetakeWithoutInboxChanges() throws Exception {
        var reader = new CourseConnectorHostTest.OwnerList();
        var lookup = new java.util.concurrent.CountDownLatch(1);
        var retake = new java.util.concurrent.CountDownLatch(1);
        String url = "https://www.icourse163.org/spoc/learn/sample-3?tid=9#/learn/testlist";
        var connector = new CourseConnectorHost.PublicMooc(sink -> reader.automatic, null, reader,
                (db, context, item, permit, active) -> {
                    if (permit.lookup()) {
                        assertTrue(SpocPairing.remember(db, context, url));
                        assertTrue(lookup.await(12, TimeUnit.SECONDS));
                        return new MoocDelegation.Decision(MoocDelegation.Result.RECORDED,
                                false, "有效提交 1/2", true, true);
                    }
                    assertTrue(permit.isRetake());
                    assertTrue(retake.await(12, TimeUnit.SECONDS));
                    return new MoocDelegation.Decision(MoocDelegation.Result.CHECK_PLATFORM, false);
                });
        var host = StudyWindowCheck.personal(folder.resolve("exercise-feedback"), NOW, List.of(connector));
        var handle = host.open();
        try {
            handle.ready().toCompletableFuture().get(15, TimeUnit.SECONDS);
            title = "QuietCampus";
            click("来源");
            var api = host.courses().orElseThrow();
            var candidate = api.readWithOwner(java.util.UUID.randomUUID(), step -> true)
                    .toCompletableFuture().get(5, TimeUnit.SECONDS).value().orElseThrow();
            assertTrue(api.confirm(candidate.ticket(), "合成账号")
                    .toCompletableFuture().get(5, TimeUnit.SECONDS).value().orElseThrow());
            click("mooc-assessments-toggle");
            var item = reader.fourth;
            assertTrue(api.spocExercise(item, url, true).toCompletableFuture().get(5, TimeUnit.SECONDS));
            until("lookup", root -> feedback(root).contains("第4周单元测验 · 正在核对 SPOC 成绩"));
            lookup.countDown();
            until("result", root -> feedback(root).contains("已核对 SPOC 成绩")
                    && contains(root, "有效提交 1/2") && !contains(root, "正在核对 SPOC 成绩")
                    && root.lookupAll(".button").stream().anyMatch(n ->
                            n instanceof Button button && "第二次作答".equals(button.getText())));
            assertTrue(api.retakeSpoc(item).toCompletableFuture().get(5, TimeUnit.SECONDS));
            until("retake", root -> feedback(root).contains("第4周单元测验 · 正在处理第二次作答"));
            retake.countDown();
            until("stopped", root -> feedback(root).contains("操作结果待核对") && !contains(root, "正在处理"));
        } finally {
            lookup.countDown();
            retake.countDown();
            handle.close();
            handle.closed().toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
    }

    private static String feedback(Parent root) {
        return ((Label) root.lookup("#feedback")).getText();
    }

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
            var redirect = new AtomicBoolean(true);
            var connector = new CourseConnectorHost.PublicMooc(sink -> {
                if (!redirect.compareAndSet(true, false)) return teacher;
                var blocked = new StudyWindowCheck.SyntheticCourses("mooc");
                blocked.failure = org.quietcampus.api.InputFailure.Reason.UNAVAILABLE;
                sink.accept("HOME_302", 1);
                return blocked;
            }, (sink, confirm) -> {
                if (!confirm.test("HOME_READY") || !confirm.test("DIRECTORY_READY")) {
                    throw new java.util.concurrent.CancellationException();
                }
                return teacher;
            });
            var rootDir = folder.resolve("courses");
            var second = StudyWindowCheck.personal(rootDir, NOW, List.of(connector));
            title = "QuietCampus";
            var courses = second.open();
            try {
                courses.ready().toCompletableFuture().get(15, TimeUnit.SECONDS);
                click("来源");
                openCourse();
                until("redirect", root -> contains(root, "尚未判断登录状态"));
                closeCourse();
                openGuided();
                click("owner-home");
                until("cancel at directory", root -> root.lookup("#owner-directory") != null);
                closeCourse();
                openCourse();
                until("review", root -> root.lookup("#course-account") != null);
                closeCourse();
                openGuided();
                click("owner-home");
                click("owner-directory");
                until("manual review only", root -> contains(root, "本人核对已通过"));
                until("confirm", root -> {
                    if (!(root.lookup("#course-account") instanceof TextField name)) return false;
                    var confirm = (Button) root.lookup("#confirm-course");
                    name.setText("合成账号");
                    assertTrue(confirm.isDisabled());
                    ((CheckBox) root.lookup("#agree-course")).fire();
                    assertFalse(confirm.isDisabled());
                    confirm.fire();
                    return true;
                });
                until("first sync", root -> contains(root, "2 项测验与作业，1 项进度未知"));
                closeCourse();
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
            var reopened = StudyWindowCheck.personal(rootDir, NOW, List.of(connector)).open();
            try {
                reopened.ready().toCompletableFuture().get(15, TimeUnit.SECONDS);
                click("来源");
                click("mooc-assessments-toggle");
                until("reopened", root -> contains(root, "第一周单元测验") && contains(root, "第一周作业")
                        && root.lookup("#mooc-assessments-toggle") instanceof Button b
                        && b.getText().contains("测验 1 项 · 作业 1 项"));
            } finally {
                reopened.close();
                reopened.closed().toCompletableFuture().get(10, TimeUnit.SECONDS);
            }
            ownerListInOneWindow();
        } finally {
            demo.close();
            demo.closed().toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
    }

    private void ownerListInOneWindow() throws Exception {
        var path = folder.resolve("owner-list");
        var reader = new CourseConnectorHostTest.OwnerList();
        var handle = StudyWindowCheck.personal(path, NOW, List.of(reader.connector())).open();
        try {
            handle.ready().toCompletableFuture().get(15, TimeUnit.SECONDS);
            click("来源");
            openList();
            until("third step", root -> contains(root, "保持折叠"));
            closeCourse();
            openList();
            click("owner-list");
            until("counts", root -> contains(root, "测验 6 项 · 作业 6 项") && contains(root, "12 项进度未知")
                    && !contains(root, " · 开课 ") && root.lookup("#course-account") != null);
            closeCourse();
            until("unconfirmed", root -> root.lookup("#mooc-assessments-toggle") == null);
            for (boolean refresh : new boolean[]{false, true}) {
                openList();
                click("owner-list");
                until("review owner", root -> {
                    if (!(root.lookup("#course-account") instanceof TextField name)) return false;
                    var confirm = (Button) root.lookup("#confirm-course");
                    assertEquals(refresh ? "确认刷新" : "绑定并导入", confirm.getText());
                    ((CheckBox) root.lookup("#agree-course")).fire();
                    assertTrue(confirm.isDisabled());
                    name.setText("合成账号");
                    assertFalse(confirm.isDisabled());
                    confirm.fire();
                    return true;
                });
                until("saved list", root -> contains(root, "清单已导入") && contains(root, "12 项测验与作业"));
                closeCourse();
                assertNull(reader.automatic.opened);
            }
            click("mooc-assessments-toggle");
            until("visible import", root -> contains(root, "第1周单元测验") && contains(root, "第6周综合作业"));
        } finally {
            handle.close();
            handle.closed().toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
        reader.automatic.failure = org.quietcampus.api.InputFailure.Reason.LOGIN_REQUIRED;
        var restored = StudyWindowCheck.personal(path, NOW, List.of(reader.connector())).open();
        try {
            restored.ready().toCompletableFuture().get(15, TimeUnit.SECONDS);
            click("来源");
            click("mooc-assessments-toggle");
            until("failed automatic refresh", root -> contains(root, "同步未完成，以下仅为本机记录")
                    && root.lookup("#mooc-last-success") != null && contains(root, "第6周综合作业"));
            assertEquals(4, reader.reads.get());
        } finally {
            restored.close();
            restored.closed().toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
    }

    private void openList() throws Exception {
        click("manage-courses");
        title = "QuietCampus · 教学来源";
        click("owner-list-mooc");
        click("owner-home");
        click("owner-directory");
    }

    private static boolean contains(Parent root, String text) {
        return root.lookupAll(".label").stream().anyMatch(n -> n instanceof Label label
                && label.getText() != null && label.getText().contains(text));
    }

    private String title = "QuietCampus · 离线体验";

    private void openGuided() throws Exception {
        click("manage-courses");
        title = "QuietCampus · 教学来源";
        click("owner-mooc");
    }

    private void openCourse() throws Exception {
        click("manage-courses");
        title = "QuietCampus · 教学来源";
        click("find-mooc");
    }

    private void closeCourse() throws Exception {
        click("close-course");
        title = "QuietCampus";
    }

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
