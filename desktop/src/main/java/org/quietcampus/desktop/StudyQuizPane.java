package org.quietcampus.desktop;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.quietcampus.core.StudyQuiz;
import org.quietcampus.core.StudyQuiz.Kind;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static org.quietcampus.desktop.Controls.*;

final class StudyQuizPane {
    private final StudyWindow owner;
    private final Consumer<String> append;
    private final Optional<WorkspaceStudy.PracticeQuiz> sample;
    private int index;
    private final TextArea source = new TextArea();
    private final StudySplit split;
    private final Label count = label("", "muted");
    private final Label progress = paragraph("", "accent-text");
    private final VBox card = new VBox(12);
    private final ScrollPane sheet = scroll("查看当前题和可用的计算建议");
    private final Button previous = button("上一题", "回到上一题", "theme", () -> display(index - 1));
    private final Button next = button("下一题", "查看下一题", "theme", () -> display(index + 1));
    private final Button adopt = button("采用建议", "采用本题建议，不覆盖现有答案", "theme", this::adopt);
    private final Button apply = button("填入空题", "仅给未填写且可核算的题目填入建议", "theme", this::apply);
    private final Button model = button("DeepSeek 试答", "预览小测题面，确认后联网试答", "theme", this::model);
    private final Button add = button("追加到作业", "在文稿末尾追加当前答题记录，保留已有文稿", "change-status", this::append);
    private final Button undo = button("还原题目", "还原解析时的原题，保留答题草稿", "text-button", this::restore);
    private final Button verify = button("核对题号", "通过离线插件重新读取样卷，比对批次、题号和选项顺序", "theme", this::verify);
    private StudyQuizRun run;
    private String lastAppend;

    StudyQuizPane(StudyWindow owner, Consumer<String> append, Optional<WorkspaceStudy.PracticeQuiz> sample) {
        this.owner = owner;
        this.append = append;
        this.sample = sample;
        source.setId("study-questions");
        source.setPromptText("请粘贴题目。每道题用题型开头，选项从 A 开始。");
        source.setAccessibleText("待解析的小测原文");
        source.setWrapText(true);
        source.setMinHeight(100);
        owner.limit(source, 20000);
        source.textProperty().addListener((o, old, value) -> {
            owner.changed();
            refresh();
        });
        VBox.setVgrow(source, Priority.ALWAYS);
        var example = button("载入示例", "载入五类练习题，替换当前题目和答案", "text-button", this::example);
        example.setId("quiz-sample");
        var read = button("读取样卷", "从离线示例插件读取有题号的练习卷", "theme", this::importSample);
        read.setId("quiz-import");
        read.setVisible(sample.isPresent());
        read.setManaged(sample.isPresent());
        var actions = new HBox(5, label("题目原文", "section-title"), spacer(), example, read);
        actions.setAlignment(Pos.CENTER_LEFT);
        var parse = button("解析题目", "解析本地小测，Ctrl + 回车", "change-status", this::parse);
        parse.setId("quiz-parse");
        model.setId("quiz-model");
        model.setVisible(owner.assistant().isPresent());
        model.setManaged(model.isVisible());
        undo.setId("quiz-restore");
        undo.managedProperty().bind(undo.visibleProperty());
        var editor = new VBox(10, actions, source,
                paragraph("支持 [单选]、[多选]、[判断]、[填空]、[简答]。每题单独起行，选择题使用 A. 和 B. 标注选项。", "small"),
                new FlowPane(8, 6, parse, model, undo));
        owner.course().ifPresent(course -> {
            source.setEditable(false);
            source.setAccessibleText("只读课程题面");
            var exercises = new FlowPane(8, 6);
            if (course.canRehearse()) {
                var mine = button("试填我的答案", "用当前选择试填本机空白副本并回读", "change-status", () -> rehearse(false));
                mine.setId("quiz-rehearse");
                exercises.getChildren().add(mine);
            }
            if (course.hasExample()) {
                var fixed = button("演练示例答案", "用固定回复测试回填，保留当前答案", "theme", () -> rehearse(true));
                fixed.setId("quiz-rehearse-example");
                exercises.getChildren().add(fixed);
            }
            editor.getChildren().setAll(label("课程题面 · 只读", "section-title"), source,
                    paragraph(course.canRehearse() ? "在独立空白副本中核对选项。试填不改草稿，不提交，也不会完成任务。"
                            : "题面只读。填写的答案只能保存为本机草稿。", "small"), exercises);
        });
        editor.setMinHeight(0);
        previous.setId("quiz-prev");
        next.setId("quiz-next");
        adopt.setId("quiz-apply-one");
        apply.setId("quiz-apply-empty");
        add.setId("quiz-append");
        verify.setId("quiz-verify");
        verify.managedProperty().bind(verify.visibleProperty());
        count.setId("quiz-count");
        progress.setId("quiz-progress");
        var nav = new HBox(9, previous, spacer(), count, spacer(), next);
        nav.setAlignment(Pos.CENTER_LEFT);
        card.getStyleClass().add("study-card");
        sheet.setMinHeight(110);
        sheet.setContent(card);
        VBox.setVgrow(sheet, Priority.ALWAYS);
        var result = new VBox(10, nav, sheet, progress, new FlowPane(10, 5, apply, verify, add));
        result.setMinHeight(0);
        split = new StudySplit(editor, result, "编辑题目", "答题草稿");
        display(0);
    }

    StudySplit content() { return split; }
    String text() { return source.getText(); }
    List<String> answers() { return run == null ? List.of() : run.saveFor(text()); }
    Optional<String> fingerprint() { return current() ? run.fingerprint() : Optional.empty(); }

    private void importSample() {
        Runnable replace = () -> owner.work(
                () -> StudyQuizRun.from(sample.orElseThrow().read().toCompletableFuture().get()), parsed -> {
                    load(parsed.source(), parsed);
                    owner.changed();
                    split.show(true);
                    owner.note("已通过离线插件读入 " + parsed.items().size() + " 题。可在作答后核对题号和选项。", false);
                }, "无法完整读取样卷，原草稿已保留。");
        if (text().isBlank() && (run == null || run.filled() == 0)) replace.run();
        else owner.ask("用插件样卷替换当前小测和答案？", "读取样卷", replace);
    }

    private void verify() {
        if (fingerprint().isEmpty() || sample.isEmpty()) return;
        var original = run;
        owner.work(() -> {
            var fresh = sample.get().read().toCompletableFuture().get();
            try {
                return original.verify(fresh);
            } catch (java.util.ConcurrentModificationException changed) {
                throw new IllegalArgumentException("Quiz changed");
            }
        }, mapped -> {
            long count = mapped.stream().filter(org.quietcampus.core.QuizReview.Answer::filled).count();
            owner.note("批次、题号与选项一致。已核对 " + count + " / " + mapped.size()
                    + " 题的答案归属。未判分，未提交。", false);
        }, "未能核对题号或选项。请检查样卷是否已变化，旧答案已保留。");
    }

    private void rehearse(boolean example) {
        if (!current() || fingerprint().isEmpty()) return;
        var service = owner.course().orElseThrow();
        var fingerprint = run.fingerprint().orElseThrow();
        var questions = run.items().stream().map(StudyQuizRun.Item::question).toList();
        var values = run.answers();
        if (!example && run.filled() == 0) {
            owner.note("请先填写至少一道题，也可以使用示例答案演练。", true);
            return;
        }
        owner.note("正在校验当前题面并回读本地副本…", false);
        owner.work(() -> service.rehearse(fingerprint, questions, values, example).toCompletableFuture().get(),
                read -> owner.note((read.example() ? "示例答案" : "我的答案") + " · 本地回读一致，已填 "
                        + read.filled() + " 题，未动 " + read.untouched() + " 题。未提交。", false),
                "题面或回读结果不符，已停止演练。没有提交。");
    }

    void load(String text, StudyQuizRun saved) {
        run = saved;
        source.setText(text);
        source.positionCaret(0);
        display(0);
    }

    private void example() {
        Runnable load = () -> {
            load(StudyQuiz.sample(), null);
            owner.changed();
            parse();
        };
        if (text().isBlank() && (run == null || run.filled() == 0)) load.run();
        else owner.ask("替换当前小测和答案？", "载入示例", load);
    }

    private void restore() {
        if (run == null) return;
        source.setText(run.source());
        owner.note("已还原解析时的原题和选项顺序。", false);
    }

    private boolean current() { return run != null && text().equals(run.source()); }

    void parse() {
        if (current()) {
            split.show(true);
            owner.note("原题没有变化，已保留当前答案。", false);
            return;
        }
        String snapshot = text();
        Runnable read = () -> {
            owner.note("正在本地解析题目…", false);
            owner.work(() -> {
                try { return StudyQuizRun.read(snapshot, List.of()); }
                catch (IllegalArgumentException input) {
                    throw new PaperFormula.LayoutError(input.getMessage());
                }
            }, parsed -> {
                run = parsed;
                display(0);
                split.show(true);
                owner.changed();
                owner.note("只对可核算的算式给出建议。选择和填写仅修改本地草稿。", false);
            }, "无法解析题目，请核对格式。");
        };
        if (run != null && run.filled() > 0) owner.ask("新题解析成功后将清空旧答案。", "重新解析", read);
        else read.run();
    }

    private void refresh() {
        boolean ready = current();
        verify.setVisible(fingerprint().isPresent() && sample.isPresent());
        undo.setVisible(!ready && run != null);
        sheet.setDisable(!ready && run != null);
        previous.setDisable(!ready || index == 0);
        next.setDisable(!ready || index == run.items().size() - 1);
        add.setDisable(!ready || run.filled() == 0);
        model.setDisable(!ready || run.filled() == run.items().size());
        adopt.setDisable(!ready || !run.canApply(index));
        apply.setDisable(!ready || java.util.stream.IntStream.range(0, run.items().size()).noneMatch(run::canApply));
        if (ready) {
            count.setText("第 " + (index + 1) + " / " + run.items().size() + " 题");
            progress.setText("已填 " + run.filled() + " 题    ·    可核算 " + run.suggested() + " 题    ·    待填 "
                    + (run.items().size() - run.filled()) + " 题");
        } else {
            count.setText(run == null ? "待解析" : "原题已修改");
            progress.setText(run == null ? "支持四则、整数次幂、精确平方根和比较式。"
                    : "请重新解析或还原题目。原先的答案不会套用到新题上。");
        }
    }

    private void display(int selected) {
        index = selected;
        card.getChildren().clear();
        sheet.setVvalue(0);
        if (run == null) {
            card.getChildren().addAll(label("先解析，再核对", "section-title"),
                    paragraph("解析题目后，可逐题核对推算依据，或手动填写答案。"
                            + "「填入空题」只会采用可核算的建议，保留你已经填写的内容。", "body"),
                    paragraph("此处不连接教学网站，也不会提交答卷。", "muted"));
        } else {
            var item = run.items().get(index);
            var q = item.question();
            var kind = switch (q.kind()) {
                case SINGLE -> "单选题";
                case MULTIPLE -> "多选题";
                case TRUE_FALSE -> "判断题";
                case FILL -> "填空题";
                case OPEN -> "简答题";
            };
            card.getChildren().addAll(label(kind, "badge", "accent"), paragraph(q.prompt(), "section-title"));
            if (q.options().isEmpty()) freeText(q.kind() == Kind.OPEN);
            else options(q);
            var help = item.suggestion();
            var answer = label(help.answer().map(a -> "建议答案  " + a).orElse("需人工核对"), "accent-text");
            answer.setId("quiz-suggestion");
            var info = new VBox(8, answer, paragraph(help.reason(), "muted"));
            info.getStyleClass().add("study-explanation");
            if (help.answer().isPresent()) info.getChildren().add(adopt);
            card.getChildren().add(info);
        }
        refresh();
    }

    private void options(StudyQuiz.Question q) {
        var group = new ToggleGroup();
        for (int i = 0; i < q.options().size(); i++) {
            String letter = Character.toString('A' + i);
            String caption = letter + ".   " + q.options().get(i);
            boolean chosen = run.answer(index).contains(letter);
            javafx.scene.control.Labeled choice;
            if (q.kind() == Kind.MULTIPLE) {
                var check = new CheckBox(caption);
                check.setSelected(chosen);
                check.setOnAction(e -> {
                    var value = run.answer(index);
                    if (!check.isSelected()) value = value.replace(letter, "");
                    else value = (value + letter).chars().sorted().collect(StringBuilder::new,
                            StringBuilder::appendCodePoint, StringBuilder::append).toString();
                    answer(value);
                });
                choice = check;
            } else {
                var radio = new RadioButton(caption);
                radio.setToggleGroup(group);
                radio.setSelected(chosen);
                radio.setOnAction(e -> answer(letter));
                choice = radio;
            }
            choice.setId("quiz-choice-" + letter);
            choice.setWrapText(true);
            choice.setMaxWidth(Double.MAX_VALUE);
            choice.setMinHeight(Region.USE_PREF_SIZE);
            card.getChildren().add(choice);
        }
        var clear = button("清除选择", "仅清除此题的选择", "text-button", () -> {
            answer("");
            display(index);
        });
        clear.setId("quiz-clear");
        card.getChildren().add(clear);
    }

    private void freeText(boolean multiline) {
        var field = multiline ? new TextArea() : new TextField();
        if (field instanceof TextArea area) {
            area.setWrapText(true);
            area.setPrefRowCount(4);
        } else {
            field.getStyleClass().add("editor-input");
        }
        field.setId("quiz-answer");
        field.setAccessibleText("填写本题答案");
        field.setPromptText("在这里写下自己的答案");
        owner.limit(field, 2000);
        field.setText(run.answer(index));
        field.textProperty().addListener((o, old, value) -> answer(value));
        card.getChildren().add(field);
    }

    private void answer(String value) {
        if (!current()) return;
        run.answer(index, value);
        owner.changed();
        refresh();
    }

    private void adopt() {
        if (!current() || !run.canApply(index)) return;
        answer(run.items().get(index).suggestion().answer().orElseThrow());
        display(index);
        owner.note("已采用本题建议，仍可编辑。", false);
    }

    private void apply() {
        if (!current()) return;
        int changed = run.applyEmpty();
        display(index);
        if (changed > 0) owner.changed();
        owner.note("已填写 " + changed + " 个空题，原答案已保留。请核对后再整理到文稿。", false);
    }

    private void model() {
        if (!current() || owner.assistant().isEmpty()) return;
        var original = run;
        var questions = original.items().stream().map(StudyQuizRun.Item::question).toList();
        var existing = original.answers();
        var service = owner.assistant().orElseThrow();
        owner.work(() -> {
            if (original.fingerprint().isEmpty()) return service.quiz(questions);
            var plugin = sample.orElseThrow();
            var reviewed = plugin.read().toCompletableFuture().get(10, java.util.concurrent.TimeUnit.SECONDS);
            original.verify(reviewed);
            return service.quiz(reviewed, plugin);
        }, request ->
                StudyModelDialog.open(owner.stage(), "小测试答", request, values -> {
                    if (values.size() != questions.size()) throw new IllegalArgumentException("Invalid reply");
                    var preview = new StringBuilder();
                    for (int i = 0; i < values.size(); i++) {
                        String value = values.get(i);
                        preview.append("第 ").append(i + 1).append(" 题");
                        if (!existing.get(i).isBlank()) preview.append("（保留你的答案）");
                        preview.append("\n").append(value.isBlank() ? "请人工复核" : value);
                        var options = questions.get(i).options();
                        if (!options.isEmpty()) {
                            for (char key : value.toCharArray()) {
                                preview.append("\n    ").append(key).append(". ").append(options.get(key - 'A'));
                            }
                        }
                        preview.append("\n\n");
                    }
                    return preview.toString().stripTrailing();
                }, "仅填入空题", values -> {
                    if (run != original || !current() || !run.answers().equals(existing)) {
                        owner.note("题目或作答已变化，未应用旧回复。", true);
                        return;
                    }
                    int changed = run.applySuggestions(values);
                    if (changed > 0) owner.changed();
                    display(index);
                    split.show(true);
                    owner.note("已填入 " + changed + " 个空题，已有答案未改动。请核对后再整理到文稿。", false);
                }), "无法复核题目或选项，请检查题面。");
    }

    private void append() {
        if (!current()) return;
        String addition = run.asDocument();
        Runnable insert = () -> {
            append.accept(addition);
            lastAppend = addition;
        };
        if (addition.equals(lastAppend)) owner.ask("已追加过相同内容。", "再次追加", insert);
        else insert.run();
    }
}
