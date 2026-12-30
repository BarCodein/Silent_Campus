package org.quietcampus.desktop;

import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.quietcampus.desktop.StudyAssistant.Preview;
import org.quietcampus.desktop.StudyAssistant.Result;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** A separate JavaFX process with an in-memory request. No model adapter or external files. */
class StudyModelDialogChecks implements StudyAssistant.Request<String> {
    private static final String BODY = "## 合成小测\n\n**1.** 计算 2 + 3 = ?";
    private static final String DRAFT = "<strong>仅合成草稿</strong>\n[答案](#) 5";
    private final AtomicInteger calls = new AtomicInteger();
    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final CountDownLatch interrupted = new CountDownLatch(1);
    private Preview outgoing = new Preview(BODY, 21, 9_999_979);
    private Exception failure;
    private Function<String, String> render = Function.identity();
    private String accepted;
    private Stage owner;
    private Stage dialog;
    private Thread worker;

    @BeforeAll
    static void startup() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll
    static void shutdown() {
        Platform.exit();
    }

    @AfterEach
    void close() throws Exception {
        release.countDown();
        fx(() -> {
            if (dialog != null) dialog.hide();
            if (owner != null) owner.hide();
        });
    }

    @Override public Preview preview() { return outgoing; }

    @Override public Result<String> run() throws Exception {
        assertFalse(Platform.isFxApplicationThread());
        calls.incrementAndGet();
        worker = Thread.currentThread();
        started.countDown();
        try {
            assertTrue(release.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException late) {
            interrupted.countDown(); // Deliberately return a result after cancellation.
        }
        if (failure != null) throw failure;
        return new Result<>(DRAFT, 3, 9_999_982);
    }

    private static void fx(Runnable action) throws Exception {
        var task = new FutureTask<>(action, null);
        Platform.runLater(task);
        task.get(6, TimeUnit.SECONDS);
    }

    private static void await(BooleanSupplier ready) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        do {
            var check = new FutureTask<>(ready::getAsBoolean);
            Platform.runLater(check);
            if (check.get(5, TimeUnit.SECONDS)) return;
            Thread.sleep(15);
        } while (System.nanoTime() < end);
        fail("Dialog did not reach the expected state");
    }

    private void open(boolean dark) throws Exception {
        fx(() -> {
            owner = new Stage();
            var scene = new Scene(new VBox(), 400, 450);
            scene.getStylesheets().add(StudyModelDialog.class.getResource("inbox.css").toExternalForm());
            scene.getRoot().pseudoClassStateChanged(PseudoClass.getPseudoClass("dark"), dark);
            owner.setScene(scene);
            owner.show();
            StudyModelDialog.open(owner, "合成练习", this, render, "采用候选", value -> {
                assertTrue(Platform.isFxApplicationThread());
                assertNull(accepted);
                accepted = value;
            });
            dialog = Window.getWindows().stream().filter(w -> w instanceof Stage s && s.getOwner() == owner)
                    .map(Stage.class::cast).findFirst().orElseThrow();
            assertEquals(Modality.WINDOW_MODAL, dialog.getModality());
            assertEquals("study-model-dialog", dialog.getScene().getRoot().getId());
        });
    }

    private Button button(String id) { return (Button) dialog.getScene().lookup("#study-model-" + id); }
    private CheckBox consent() { return (CheckBox) dialog.getScene().lookup("#study-model-consent"); }
    private TextArea text(String id) { return (TextArea) dialog.getScene().lookup("#study-model-" + id); }
    private String label(String id) { return ((Label) dialog.getScene().lookup("#study-model-" + id)).getText(); }

    private void send() throws Exception {
        fx(() -> {
            assertFalse(consent().isSelected());
            assertTrue(button("run").isDisabled());
            button("run").fire();
            consent().fire();
            assertFalse(button("run").isDisabled());
            assertEquals(0, calls.get());
            button("run").fire();
            button("run").fire();
            assertTrue(consent().isDisabled());
            assertTrue(button("run").isDisabled());
            assertTrue(button("accept").isDisabled());
        });
        assertTrue(started.await(4, TimeUnit.SECONDS));
    }

    @Test
    void exactBudgetBoundaryAndSecondConfirmationAreIndependent() throws Exception {
        open(false);
        fx(() -> {
            assertEquals(BODY, text("preview").getText());
            assertFalse(text("preview").isEditable());
            assertTrue(label("cost").contains("9.999979 元 / 10 元"));
            assertTrue(label("cost").contains("0.000021 元"));
        });
        send();
        fx(() -> assertNull(accepted));
        release.countDown();
        await(() -> button("accept").isVisible());
        fx(() -> {
            assertFalse(text("result").isEditable());
            assertEquals(DRAFT, text("result").getText());
            assertTrue(label("cost").contains("0.000003 元"));
            assertTrue(label("cost").contains("9.999982 元"));
            assertNull(accepted);
            assertEquals("采用候选", button("accept").getText());
            var accept = button("accept");
            accept.fire();
            accept.fire();
            assertEquals(DRAFT, accepted);
            assertFalse(dialog.isShowing());
            assertEquals(1, calls.get());
        });
    }

    @Test
    void narrowDarkPreviewCanBeCancelledWithoutSending() throws Exception {
        outgoing = new Preview(BODY.repeat(100), 50_000, 0);
        open(true);
        fx(() -> { dialog.setWidth(375); dialog.setHeight(440); });
        await(() -> dialog.getScene().getWidth() < 390);
        fx(() -> {
            var root = (ScrollPane) dialog.getScene().getRoot();
            root.applyCss();
            root.layout();
            assertTrue(root.getPseudoClassStates().contains(PseudoClass.getPseudoClass("dark")));
            assertTrue(root.getContent().getLayoutBounds().getWidth() <= root.getViewportBounds().getWidth() + 1);
            assertTrue(consent().isWrapText());
            assertEquals(outgoing.markdown(), text("preview").getText());
            consent().fire();
            button("cancel").fire();
            assertFalse(dialog.isShowing());
            assertEquals(0, calls.get());
        });
    }

    @Test
    void overBudgetCannotBeBypassedThroughOverflow() throws Exception {
        outgoing = new Preview(BODY, Long.MAX_VALUE, 9_999_999);
        open(false);
        fx(() -> {
            assertTrue(label("status").contains("超过 10 元"));
            assertTrue(consent().isDisabled());
            consent().setSelected(true);
            button("run").fire();
            assertTrue(button("run").isDisabled());
            assertEquals(0, calls.get());
        });
    }

    @Test
    void closingOwnerInterruptsWorkerAndDiscardsLateDraft() throws Exception {
        cancelDuringRequest(true);
    }

    @Test
    void closingDialogInterruptsWorkerButLeavesOwnerOpen() throws Exception {
        cancelDuringRequest(false);
    }

    private void cancelDuringRequest(boolean closeOwner) throws Exception {
        var rendered = new AtomicInteger();
        render = value -> { rendered.incrementAndGet(); return value; };
        open(false);
        send();
        fx(() -> {
            if (closeOwner) owner.hide();
            else button("cancel").fire();
        });
        assertTrue(interrupted.await(3, TimeUnit.SECONDS));
        worker.join(3000);
        assertFalse(worker.isAlive());
        fx(() -> {
            assertFalse(dialog.isShowing());
            assertEquals(!closeOwner, owner.isShowing());
            assertEquals(0, rendered.get());
            assertNull(accepted);
        });
    }

    @Test
    void textAreaFilteringCannotSilentlyChangeTheApprovedPrompt() throws Exception {
        outgoing = new Preview(BODY + '\u0001', 200, 0);
        open(false);
        fx(() -> {
            assertTrue(label("status").contains("无法完整显示"));
            assertTrue(consent().isDisabled());
            assertTrue(button("run").isDisabled());
            assertEquals(0, calls.get());
        });
    }

    @Test
    void renderFailureStillShowsFeeAndDisablesAdoption() throws Exception {
        render = value -> { throw new IllegalArgumentException("synthetic-detail"); };
        open(false);
        send();
        release.countDown();
        await(() -> label("status").contains("无法显示本次草稿"));
        fx(() -> {
            assertTrue(label("cost").contains("0.000003 元"));
            assertFalse(label("status").contains("synthetic-detail"));
            assertTrue(button("accept").isDisabled());
            assertNull(accepted);
        });
    }

    @Test
    void dismissingReadyDraftNeverAppliesIt() throws Exception {
        open(false);
        send();
        release.countDown();
        await(() -> button("accept").isVisible());
        fx(() -> {
            var accept = button("accept");
            button("cancel").fire();
            accept.fire();
            assertNull(accepted);
        });
    }

    @Test
    void controlledFailureIsVisibleAndNeverRetried() throws Exception {
        failure = new StudyAssistant.Failure(StudyAssistant.Reason.INVALID);
        open(false);
        send();
        release.countDown();
        await(() -> label("status").equals(failure.getMessage()));
        fx(() -> {
            button("run").fire();
            assertEquals(1, calls.get());
            assertFalse(button("accept").isVisible());
            assertNull(accepted);
        });
    }

    @Test
    void unexpectedExceptionDoesNotExposeTheMessage() throws Exception {
        failure = new IllegalStateException("synthetic-detail");
        open(false);
        send();
        release.countDown();
        await(() -> label("status").contains("未能确认结果"));
        fx(() -> {
            assertFalse(label("status").contains("synthetic-detail"));
            assertTrue(button("run").isDisabled());
            assertTrue(button("accept").isDisabled());
            assertNull(accepted);
        });
    }
}
