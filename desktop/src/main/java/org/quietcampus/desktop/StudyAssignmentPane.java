package org.quietcampus.desktop;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.quietcampus.core.StudyAssignment;
import org.quietcampus.core.AssignmentExchange;
import org.quietcampus.core.StudyAssignment.Plan;
import org.quietcampus.desktop.WorkspaceStudy.Draft;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

import static org.quietcampus.desktop.Controls.*;

/** A plan remains a suggestion until the user transfers it. Changing the prompt invalidates its checks. */
final class StudyAssignmentPane {
    private final StudyWindow owner;
    private final StudySplit split;
    private final TextArea source = new TextArea();
    private final VBox card = new VBox(12);
    private final ScrollPane sheet = scroll("核对要求、格式和提纲");
    private final Label progress = label("", "small");
    private final Label length = label("", "small");
    private final Set<String> checked = new LinkedHashSet<>();
    private final Button replace;
    private final Button append;
    private final Button model = button("DeepSeek 起草", "预览要求，确认后联网起草", "theme", this::model);
    private Plan plan;
    private String original;

    StudyAssignmentPane(StudyWindow owner, BiConsumer<Plan, Boolean> transfer) {
        this.owner = owner;
        source.setId("study-requirements");
        source.setWrapText(true);
        source.setMinHeight(74);
        source.setPromptText("粘贴题目、格式和评分要求，分条或分行均可。");
        source.setAccessibleText("作业要求原文");
        owner.limit(source, 4000);
        source.textProperty().addListener((o, old, value) -> {
            owner.changed();
            update();
        });
        VBox.setVgrow(source, Priority.ALWAYS);
        var sample = button("载入示例", "载入单摆实验要求，保留文稿和小测", "text-button", this::example);
        sample.setId("requirements-example");
        var exercise = button("计算示例", "载入小车运动计算题，保留文稿和小测", "text-button",
                () -> example(AssignmentExchange.sample()));
        exercise.setId("requirements-calculation");
        var top = new HBox(6, label("作业要求", "section-title"), spacer(), exercise, sample);
        top.setAlignment(Pos.CENTER_LEFT);
        var generate = button("生成提纲", "提取要求并建议提纲，Ctrl + 回车", "change-status", this::prepare);
        generate.setId("requirements-generate");
        model.setId("requirements-model");
        model.setVisible(owner.assistant().isPresent());
        model.setManaged(model.isVisible());
        var tools = new FlowPane(8, 6, generate, model, length);
        tools.setAlignment(Pos.CENTER_LEFT);
        var editor = new VBox(12, top, source,
                paragraph("在本机整理实验报告、习题和文章。请自行补充实测数据、计算步骤与引用。", "small"), tools);
        editor.setMinHeight(0);

        card.getStyleClass().add("study-card");
        sheet.setContent(card);
        VBox.setVgrow(sheet, Priority.ALWAYS);
        progress.setId("requirements-progress");
        replace = button("用提纲写作", "把提纲带到排版页编辑", "change-status", () -> transfer.accept(plan, true));
        append = button("追加到文稿", "保留文稿，末尾追加提纲", "theme", () -> transfer.accept(plan, false));
        replace.setId("requirements-use");
        append.setId("requirements-append");
        var heading = new HBox(8, label("核对清单", "section-title"), spacer(), progress);
        heading.setAlignment(Pos.CENTER_LEFT);
        var result = new VBox(12, heading, sheet, new HBox(10, replace, append));
        result.setMinHeight(0);
        split = new StudySplit(editor, result, "编辑要求", "提纲与清单");
        update();
    }

    StudySplit content() { return split; }
    String text() { return source.getText(); }
    List<String> reviewed() {
        return current() ? plan.checklist().stream().filter(checked::contains).toList() : List.of();
    }

    static Plan recover(Draft draft) {
        if (draft.requirements().isBlank()) return null;
        try {
            return StudyAssignment.prepare(draft.requirements());
        } catch (IllegalArgumentException unreadable) {
            // A saved prompt can still be edited even if no plan can be inferred.
            return null;
        }
    }

    void load(Draft draft, Plan restored) {
        source.setText(draft.requirements());
        source.positionCaret(0);
        original = text();
        plan = restored;
        if (plan != null) {
            checked.addAll(draft.reviewed());
            checked.retainAll(plan.checklist());
        }
        update();
    }

    private void example() {
        example(StudyAssignment.sample());
    }

    private void example(String sample) {
        Runnable insert = () -> {
            source.setText(sample);
            source.positionCaret(0);
            prepare();
        };
        if (text().isBlank() || text().equals(sample)) insert.run();
        else owner.ask("替换作业要求和核对记录？文稿不会改动。", "载入示例", insert);
    }

    private void model() {
        String input = text();
        if (input.isBlank() || owner.assistant().isEmpty()) return;
        var service = owner.assistant().orElseThrow();
        owner.work(() -> service.assignment(input), request ->
                StudyModelDialog.open(owner.stage(), "作业起草", request, StudyAssignmentPane::draft,
                        "追加到文稿", result -> {
                            if (!input.equals(text())) {
                                owner.note("作业要求已变化，未追加旧回复。", true);
                                return;
                            }
                            owner.appendDraft(draft(result), result.needsReview());
                        }), "无法准备这份作业，请检查要求和长度。");
    }

    private static String draft(AssignmentExchange.Result result) {
        String document = "## " + result.title() + "\n\n" + result.body();
        if (result.warnings().isEmpty()) return document;
        return document + "\n\n## 需要核对\n\n" + String.join("\n", result.warnings());
    }

    void prepare() {
        String input = text();
        if (input.isBlank()) {
            owner.note("请先填写作业要求，或载入示例。", true);
            return;
        }
        owner.work(() -> StudyAssignment.prepare(input), result -> {
            if (!input.equals(original)) checked.clear();
            original = input;
            plan = result;
            update();
            split.show(true);
            owner.note("已整理 " + result.checklist().size() + " 项要求。请对照原文核对，再将提纲带到排版页编辑。", false);
        }, "未能整理要求，请去除不可见字符，并检查题目和分行。");
    }

    private boolean current() { return plan != null && text().equals(original); }

    private void update() {
        model.setDisable(text().isBlank());
        length.setText(source.getLength() + " / 4000 字符");
        card.getChildren().clear();
        sheet.setVvalue(0);
        replace.setDisable(!current());
        append.setDisable(!current());
        if (!current()) {
            progress.setText("");
            card.getChildren().add(paragraph(plan == null
                    ? "生成提纲后，可逐项勾选已核对的要求。保存草稿会一同保存核对记录。"
                    : "要求已修改。重新生成或保存后，旧核对记录将失效。", "muted"));
            return;
        }
        var name = paragraph(plan.title(), "section-title");
        name.setId("requirements-title");
        card.getChildren().add(name);
        for (var warning : plan.warnings()) card.getChildren().add(paragraph(warning, "warning-text"));
        int index = 0;
        for (String text : plan.checklist()) {
            var box = new CheckBox(text);
            box.setId("requirement-" + index++);
            box.setWrapText(true);
            box.setMaxWidth(Double.MAX_VALUE);
            box.setMinWidth(0);
            box.setSelected(checked.contains(text));
            box.setOnAction(e -> {
                if (box.isSelected()) checked.add(text);
                else checked.remove(text);
                owner.changed();
                count();
            });
            card.getChildren().add(box);
        }
        card.getChildren().add(label("写作提纲", "section-title"));
        for (var section : plan.outline().split("\n\n## ")) {
            var parts = section.replaceFirst("^## ", "").split("\n\n", 2);
            var block = new VBox(5, paragraph(parts[0], "strong"));
            if (parts.length > 1) block.getChildren().add(paragraph(parts[1], "muted"));
            block.getStyleClass().add("study-explanation");
            card.getChildren().add(block);
        }
        count();
    }

    private void count() {
        progress.setText("已核对 " + checked.size() + " / " + plan.checklist().size());
    }
}
