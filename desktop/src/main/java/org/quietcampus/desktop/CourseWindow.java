package org.quietcampus.desktop;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.css.PseudoClass;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.domain.Task;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

import static org.quietcampus.desktop.Controls.*;
import static org.quietcampus.desktop.WorkspaceCourses.*;

/** A separate, short-lived viewer. It has no notebook, export, model or answer actions. */
final class CourseWindow {
    private final Stage stage = new Stage();
    private final WorkspaceCourses api;
    private final VBox body = new VBox(14);
    private final Label title = label("教学来源", "heading");
    private final javafx.scene.control.Button close = button("关闭", "取消读取并关闭", "theme", stage::close);
    private final UUID request = UUID.randomUUID();
    private final Label content = paragraph("", "body");
    private final Label syncStatus = paragraph("已启用，正在等待首次同步。", "muted");
    private boolean publicCourse;
    private boolean guided;
    private boolean readingList;
    private final javafx.animation.PauseTransition expiry =
            new javafx.animation.PauseTransition(javafx.util.Duration.seconds(120));
    private int confirmedSteps;
    private boolean lookupDone;
    private CompletableFuture<Boolean> prompt;
    private boolean committing;
    private Task selected;
    private RawItem item;

    CourseWindow(Scene owner, boolean dark, WorkspaceCourses api) {
        this.api = api;
        stage.initOwner(owner.getWindow());
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("QuietCampus · 教学来源");
        var header = new HBox(10, title, spacer(), close);
        header.setAlignment(Pos.CENTER_LEFT);
        close.setId("close-course");
        syncStatus.setId("course-sync-status");
        close.setCancelButton(true);
        var pane = scroll("教学来源操作区");
        body.setPadding(new Insets(20, 8, 12, 0));
        pane.setContent(body);
        var root = new BorderPane(pane, header, null, null, null);
        root.setPadding(new Insets(22));
        root.pseudoClassStateChanged(PseudoClass.getPseudoClass("dark"), dark);
        var bounds = Screen.getPrimary().getVisualBounds();
        var scene = new Scene(root, Math.min(580, bounds.getWidth() * .9), Math.min(490, bounds.getHeight() * .86));
        scene.getStylesheets().setAll(owner.getStylesheets());
        stage.setScene(scene);
        stage.setOnCloseRequest(event -> { if (committing) event.consume(); });
        stage.setOnHidden(event -> {
            expiry.stop();
            expiry.setOnFinished(null);
            endLookup();
            api.cancel(request);
            content.setText("");
            publicCourse = false;
            body.getChildren().clear();
            item = null;
            selected = null;
        });
    }

    void manage() {
        body.getChildren().add(paragraph("选择入口后，用本机专用浏览器核对课程。确认后才会自动同步，随时可在来源页暂停。", "muted"));
        for (var entry : api.options()) {
            var row = new VBox(8, paragraph(entry.label(), "section-title"));
            row.getStyleClass().add("source-card");
            if ("mooc".equals(entry.id()) && api.supportsOwnerList()
                    && (entry.state() == State.AVAILABLE || entry.state() == State.ENABLED)) {
                var read = button("本人打开并读取清单", "本人在专用窗口读取测验与作业清单", "change-status", () -> {
                    publicCourse = true;
                    readingList = true;
                    title.setText("读取测验与作业");
                    body.getChildren().setAll(paragraph("正在打开专用浏览器。五分钟内完成三步核对，关闭即可取消。", "muted"));
                    complete(api.readWithOwner(request, this::awaitOwner), this::review);
                });
                read.setId("owner-list-mooc");
                row.getChildren().addAll(read, paragraph(entry.state() == State.ENABLED
                        ? "仅刷新原账号与开课期的清单。确认导入前保留现有记录。"
                        : "在同一窗口核对课程和清单。先查看统计，确认后才绑定并导入。", "muted"));
            }
            if (entry.state() == State.AVAILABLE) {
                var find = button("核对课程", "在专用浏览器核对" + entry.label(), "theme", () -> {
                    publicCourse = "mooc".equals(entry.id());
                    title.setText("核对课程");
                    body.getChildren().setAll(paragraph("正在核对登录状态和唯一课程，关闭窗口可取消。", "muted"));
                    complete(api.find(entry.id(), request), this::review);
                });
                find.setId("find-" + entry.id());
                row.getChildren().add(find);
                if ("mooc".equals(entry.id()) && api.supportsOwnerArrival()) {
                    var guidedFind = button("由我打开课程目录", "我在专用窗口打开 MOOC 课程目录", "theme", () -> {
                        publicCourse = true;
                        guided = true;
                        title.setText("本人核对 MOOC 课程");
                        body.getChildren().setAll(paragraph("正在打开专用浏览器。五分钟内完成两步核对，关闭即可取消。", "muted"));
                        complete(api.findWithOwner(request, this::awaitOwner), this::review);
                    });
                    guidedFind.setId("owner-mooc");
                    row.getChildren().addAll(guidedFind, paragraph("自动核对遇到登录跳转时可选。仅核对目录和开课期，绑定仍需另行确认。", "muted"));
                }
            } else {
                row.getChildren().add(paragraph(switch (entry.state()) {
                    case ENABLED -> "已绑定，回到来源页可查看同步状态或暂停。";
                    case NO_DRIVER -> "当前版本缺少网页连接组件，其他来源仍可使用。";
                    case INVALID_BINDING -> "现有绑定无法核实，已停止读取。";
                    default -> throw new IllegalStateException();
                }, "muted"));
            }
            body.getChildren().add(row);
        }
        stage.show();
    }

    private boolean awaitOwner(String step) {
        if (Platform.isFxApplicationThread()) return false;
        var reply = new CompletableFuture<Boolean>();
        Platform.runLater(() -> {
            boolean home = confirmedSteps == 0;
            boolean list = confirmedSteps == 2;
            if (lookupDone || confirmedSteps >= (readingList ? 3 : 2) || !stage.isShowing() || prompt != null
                    || !(home ? "HOME_READY" : list ? "LIST_READY" : "DIRECTORY_READY").equals(step) || reply.isDone()) {
                reply.complete(false);
                return;
            }
            prompt = reply;
            var next = button(home ? "已看到我的课程" : list ? "清单已加载" : "已看到课程卡片",
                    home ? "确认官网首页" : list ? "确认折叠清单" : "确认课程目录", "change-status", () -> {
                if (prompt != reply) return;
                prompt = null;
                confirmedSteps++;
                body.getChildren().setAll(paragraph("正在核对，请保持专用窗口打开。", "muted"));
                reply.complete(true);
            });
            next.setId(home ? "owner-home" : list ? "owner-list" : "owner-directory");
            body.getChildren().setAll(paragraph(home ? "第一步 · 官网首页" : list ? "第三步 · 测验与作业" : "第二步 · 课程目录", "section-title"),
                    paragraph(home
                            ? "请在专用窗口打开 https://www.icourse163.org/ 并自行登录。看到「我的课程」先别点，回这里确认。确认后将从官网加载的目录核对目标课的开课期。"
                            : list ? "请保留个人中心，点击近代物理课程标题，进入「测验与作业」。等清单加载完毕，保持折叠，不点任务。确认后仅此浏览器会离线复读并关闭。"
                            : readingList ? "请点「我的课程」，停在「MOOC课程」。看到唯一在学的近代物理卡片后回这里确认，暂不进入课程。"
                            : "请点击「我的课程」，停在「MOOC课程」。看到唯一的在学近代物理卡片后再确认，不进入课程。确认后专用窗口将离线核对并关闭。", "body"),
                    paragraph((readingList ? "三" : "两") + "步共限五分钟，关闭本窗口可取消。", "muted"), next);
        });
        try {
            return reply.get();
        } catch (InterruptedException interrupted) {
            reply.complete(false);
            Thread.currentThread().interrupt();
            return false;
        } catch (java.util.concurrent.ExecutionException error) {
            return false;
        }
    }

    private void endLookup() {
        lookupDone = true;
        if (prompt != null) prompt.complete(false);
        prompt = null;
    }

    private void review(Candidate candidate) {
        if (readingList && (confirmedSteps != 3 || candidate.summary().isEmpty())) {
            api.cancel(request);
            body.getChildren().setAll(paragraph("未完成清单核对，未导入。", "muted"));
            return;
        }
        boolean refresh = candidate.summary().map(Summary::refresh).orElse(false);
        if (readingList) title.setText(refresh ? "核对本次刷新" : "核对本次导入");
        var name = new TextField();
        name.setId("course-account");
        name.setPromptText("输入专用浏览器里显示的名字");
        name.setAccessibleText("账号显示名");
        name.getStyleClass().add("search");
        name.setStyle("-fx-background-color: -qc-wash; -fx-padding: 9 12;");
        var caption = label("账号显示名", "body");
        caption.setId("course-account-label");
        caption.setLabelFor(name);
        var accountField = new VBox(6, caption, name, paragraph("请在两分钟内填写，请勿输入密码。", "muted"));
        var agree = new CheckBox(readingList ? "课程和开课期正确，允许只读同步并保存清单" : "课程和班级正确，允许只读同步");
        agree.setId("agree-course");
        agree.setWrapText(true);
        var confirm = button(readingList ? (refresh ? "确认刷新" : "绑定并导入") : "确认并启用",
                readingList ? "仅导入本次核对的清单" : "仅启用本次核对的课程", "change-status", () -> {
            expiry.stop();
            expiry.setOnFinished(null);
            committing = true;
            close.setDisable(true);
            var account = name.getText().strip();
            name.clear();
            body.getChildren().setAll(paragraph(readingList ? "正在加密保存清单…" : "正在加密保存绑定…", "muted"));
            complete(api.confirm(candidate.ticket(), account), enabled -> {
                if (enabled && publicCourse) {
                    title.setText(readingList ? "清单已导入" : "课程已绑定");
                    body.getChildren().setAll(paragraph(candidate.course(), "section-title"), syncStatus,
                            paragraph("关闭后在「来源 → 课程与课堂」查看每项截止时间和进度。", "muted"));
                } else {
                    body.getChildren().setAll(paragraph(enabled ? "已启用。返回来源页查看首次同步结果。"
                            : "未能启用，请重新核对。", "accent-text"));
                }
            });
        });
        confirm.setId("confirm-course");
        var missingName = Bindings.createBooleanBinding(() -> name.getText() == null || name.getText().isBlank(),
                name.textProperty());
        confirm.disableProperty().bind(agree.selectedProperty().not().or(missingName));
        var term = publicCourse ? candidate.group().replaceFirst(" · 开课 [0-9a-f]{20}$", "") : candidate.group();
        body.getChildren().setAll(paragraph(candidate.course(), "section-title"), paragraph(term, "accent-text"),
                paragraph("绑定、任务和课堂日志在本机加密保存。不会进入课堂、签到或作答。", "muted"),
                accountField, agree, confirm);
        if (guided) body.getChildren().add(2,
                paragraph("本人核对已通过。后台能否独立登录和读取清单，要等首次同步后才能确定。", "muted"));
        candidate.summary().ifPresent(s -> {
            var counts = paragraph(s.counts() + "\n"
                    + s.deadlines() + " 项有截止时间，" + s.unknown() + " 项进度未知。确认后仅在本机加密保存。", "body");
            counts.setId("course-import-summary");
            body.getChildren().set(2, counts);
        });
        expiry.setOnFinished(event -> {
            expiry.setOnFinished(null);
            api.cancel(request);
            name.clear();
            body.getChildren().setAll(paragraph("核对已过期，未保存。请关闭后重新读取。", "muted"));
        });
        expiry.playFromStart();
        name.requestFocus();
    }

    void preview(Task task, RawItem evidence) {
        selected = task;
        item = evidence;
        title.setText("只读回顾");
        var read = button("确认查看一题", "只读查看一题，关闭后清除", "change-status", () -> {
            body.getChildren().setAll(paragraph("正在核对原任务和回顾权限…", "muted"));
            complete(api.preview(task, evidence, request), text -> {
                content.setId("course-question");
                content.setText(text);
                body.getChildren().setAll(paragraph("仅本次查看，关闭即清除。", "accent-text"), content);
            });
        });
        read.setId("read-course-question");
        body.getChildren().setAll(paragraph(task.title(), "section-title"),
                paragraph("仅查看已结束测验中允许回顾的一道单选题。每个平台只尝试读取一次，读取中断也可能用掉机会。", "muted"),
                paragraph("题面不会保存、交给模型或填回平台。", "muted"), read);
        stage.show();
    }

    void update(WorkspaceSnapshot snapshot) {
        if (item != null && (!WorkspaceView.available(snapshot, item) || !snapshot.tasks().contains(selected))) dispose();
        // The first frame can arrive before the confirmation future returns.
        if (publicCourse && stage.isShowing()) syncStatus.setText(publicStatus(snapshot));
    }

    private static String publicStatus(WorkspaceSnapshot data) {
        var key = new SourceKey("mooc", "courses", "mooc");
        var state = data.states().get(key);
        var activity = data.activity().get(key);
        if (activity != null && activity.paused()) return "已暂停同步。";
        if (state == null || activity != null && activity.syncing()) return "正在读取测验与作业…";
        return switch (state.status()) {
            case NEVER, MORE -> "正在核对课程清单…";
            case LOGIN_REQUIRED -> "已绑定，但需要登录后才能读取清单。";
            case INVALID_DATA, UNAVAILABLE -> "已绑定，本次同步未完成。请在来源页查看状态。";
            case CURRENT -> {
                var records = WorkspaceView.assessmentRecords(data, key);
                if (records.isEmpty()) yield "已同步，本机暂无测验或作业记录。";
                var summary = Summary.count(records, false);
                if (summary.reviews() > 0) yield "已同步。" + summary.counts() + "，" + summary.unknown() + " 项进度未知。";
                yield "已同步。本机有 " + records.size() + " 项测验与作业，" + summary.unknown() + " 项进度未知。";
            }
        };
    }

    private <T> void complete(CompletionStage<Result<T>> operation, Consumer<T> done) {
        operation.whenComplete((result, failure) -> Platform.runLater(() -> {
            endLookup();
            if (!stage.isShowing()) return;
            committing = false;
            close.setDisable(false);
            if (failure == null && result != null && result.value().isPresent()) {
                done.accept(result.value().get());
                return;
            }
            var reason = failure == null && result != null ? result.problem().orElseThrow() : Problem.UNAVAILABLE;
            body.getChildren().setAll(paragraph(switch (reason) {
                case LOGIN_REQUIRED -> "请先在该平台的专用浏览器登录，再重新核对。";
                case HOME_REDIRECT -> "MOOC 首页要求跳转，自动核对已停在首页。尚未判断登录状态，未绑定课程。"
                        + (api.supportsOwnerArrival() ? "可关闭后重新打开「课程与课堂」，选择「由我打开课程目录」。" : "");
                case OWNER_UNVERIFIED -> "未能确认个人中心属于当前账号。请核对专用浏览器中的账号，原有绑定不变。";
                case TERM_UNVERIFIED -> "已找到课程，但未能确认开课期次。原有绑定和清单保持不变。";
                case MISMATCH -> "账号或课程不匹配、存在重名，或页面已变化。请关闭后重新核对。";
                case NO_PREVIEW -> "没有可安全查看的回顾题目，或本平台的读取机会已用完。";
                case CANCELLED -> "读取已取消。";
                case BUSY_OR_PAUSED -> "请在来源页恢复同步或等待本次同步结束，再重新读取。";
                case IMPORT_FAILED -> "课程已绑定，本次清单导入未能确认。请在来源页核对上次成功时间，可再次选择本人读取。";
                case UNAVAILABLE -> "未能读取。请检查网络、专用浏览器是否被占用及网页连接组件。";
            }, "muted"));
            body.getChildren().getFirst().setId("course-problem");
        }));
    }

    void dispose() { stage.hide(); }
}
