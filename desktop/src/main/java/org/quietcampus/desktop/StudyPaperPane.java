package org.quietcampus.desktop;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.quietcampus.desktop.WorkspaceStudy.Draft;
import org.quietcampus.desktop.WorkspaceStudy.Paper;

import java.awt.image.DataBufferInt;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.function.Function;

import static org.quietcampus.desktop.Controls.*;

/** The preview and exporter consume exactly the same immutable composition. */
final class StudyPaperPane {
    private final StudyWindow owner;
    private final Clock clock;
    private final Function<Window, Path> folder;
    private final StudyHandwritingPane handwritingPane;
    private final StudySplit split;
    private final TextField title = new TextField();
    private final TextArea body = new TextArea();
    private final Label counter = label("", "small");
    private final ChoiceBox<Paper> style = new ChoiceBox<>();
    private final CheckBox hand = new CheckBox("手写风格");
    private final Label pages = label("未排版", "muted");
    private final ImageView image = new ImageView();
    private final Label placeholder = paragraph("填写正文后，点击「排版预览」查看页面。", "muted");
    private final ScrollPane preview = new ScrollPane();
    private final Button back = button("‹", "上一页", "theme", () -> display(index() - 1));
    private final Button next = button("›", "下一页", "theme", () -> display(index() + 1));
    private final Button zoom = button("放大", "切换整页与原始大小", "text-button", this::zoom);
    private final Button export = button("导出 PNG", "将每页保存为一张普通图片", "theme", () -> export(false));
    private final Button pdf = button("导出 PDF", "将全部页面合并为一个图片 PDF", "change-status", () -> export(true));
    private Rendered shown;
    private boolean enlarged;

    private record Rendered(StudyPaper paper, int index, int[] pixels) {}

    StudyPaperPane(StudyWindow owner, Clock clock, Function<Window, Path> folder) {
        this.owner = owner;
        this.clock = clock;
        this.folder = folder;
        handwritingPane = new StudyHandwritingPane(owner::handwriting, folder, title::getText, body::getText);
        title.setId("study-title");
        title.setPromptText("填写标题，可留空");
        title.setAccessibleText("作业标题");
        title.getStyleClass().add("editor-input");
        owner.limit(title, 120);
        body.setId("study-body");
        body.setPromptText("在这里输入正文，或从小测助手追加答案…");
        body.setAccessibleText("作业正文，支持部分 LaTeX 公式");
        body.setWrapText(true);
        body.setMinHeight(110);
        body.setPrefRowCount(10);
        owner.limit(body, 20000);
        VBox.setVgrow(body, Priority.ALWAYS);
        var tools = new FlowPane(6, 4,
                insert("分式", "$\\frac{a}{b}$", "a"),
                insert("根式", "$\\sqrt{x}$", "x"),
                insert("上下标", "$x_{1}^{2}$", "x"),
                insert("独立公式", "\n$$E=mc^2$$\n", "E=mc^2"));
        var sample = button("载入示例", "用物理练习替换当前正文和标题", "text-button", this::example);
        sample.setId("study-sample");
        var intro = new HBox(6, label("文稿", "section-title"), spacer(), sample);
        intro.setAlignment(Pos.CENTER_LEFT);
        style.getItems().setAll(Paper.values());
        style.setValue(Paper.RULED);
        style.setId("study-paper-format");
        style.setAccessibleText("纸张样式");
        hand.setId("study-hand");
        hand.setSelected(true);
        var layout = button("排版预览", "预览当前正文，Ctrl + 回车", "change-status", () -> preview(true));
        layout.setId("study-preview");
        var settings = new FlowPane(10, 5, style, hand, layout);
        var hint = paragraph("用 $…$ 包住行内公式，$$…$$ 单独占一行。支持分式、平方根、上下标和常用希腊字母。", "small");
        var editor = new VBox(10, intro, title, tools, body, counter, hint, settings);
        editor.setMinHeight(0);
        var toolbar = new FlowPane(8, 4, back, pages, next, zoom);
        toolbar.setAlignment(Pos.CENTER);
        zoom.setId("study-zoom");
        back.setId("study-prev");
        next.setId("study-next");
        pages.setId("study-page");
        export.setId("study-export");
        pdf.setId("study-export-pdf");
        preview.setId("study-view");
        preview.setAccessibleText("作业图片预览");
        preview.setFitToHeight(true);
        preview.setFitToWidth(true);
        preview.setPannable(true);
        preview.setMinHeight(90);
        preview.setMinWidth(0);
        image.setPreserveRatio(true);
        image.setSmooth(true);
        image.setId("study-image");
        image.setAccessibleText("作业内容，请对照左侧正文");
        var paper = new StackPane(image, placeholder);
        paper.getStyleClass().add("paper-canvas");
        preview.setContent(paper);
        preview.viewportBoundsProperty().addListener((o, old, value) -> resize());
        VBox.setVgrow(preview, Priority.ALWAYS);
        var output = new FlowPane(10, 4, label("A4  ·  本地明文文件", "small"), export, pdf);
        output.setAlignment(Pos.CENTER_RIGHT);
        var result = new VBox(10, toolbar, preview, output, handwritingPane);
        result.setMinHeight(0);
        split = new StudySplit(editor, result, "编辑正文", "图片预览");
        body.textProperty().addListener((o, old, value) -> invalidate());
        title.textProperty().addListener((o, old, value) -> invalidate());
        style.valueProperty().addListener((o, old, value) -> invalidate());
        hand.selectedProperty().addListener((o, old, value) -> invalidate());
        invalidate();
    }

    private Button insert(String name, String template, String selection) {
        return button(name, "插入" + name, "theme", () -> {
            int start = body.getSelection().getStart();
            String chosen = body.getSelectedText();
            String replacement = template;
            int marker = template.lastIndexOf(selection);
            if (!chosen.isBlank() && !chosen.contains("$") && !chosen.contains("\n")) {
                replacement = template.substring(0, marker) + chosen + template.substring(marker + selection.length());
            } else if (!chosen.isEmpty()) {
                owner.note("请只选中一段普通文本，或先将光标移到插入位置。", true);
                return;
            }
            if (body.getLength() - chosen.length() + replacement.length() > 20000) {
                owner.note("插入后将超过 20000 字符。", true);
                return;
            }
            body.replaceSelection(replacement);
            body.requestFocus();
            body.selectRange(start + marker, start + marker + (chosen.isEmpty() ? selection.length() : chosen.length()));
        });
    }

    private void example() {
        Runnable replace = () -> {
            load(StudyExamples.notebook(""));
            preview(true);
        };
        if (body.getText().isBlank() && title.getText().isBlank()) replace.run();
        else owner.ask("用示例替换当前文稿和纸张设置？", "载入示例", replace);
    }

    void load(Draft draft) {
        title.setText(draft.title());
        body.setText(draft.body());
        body.positionCaret(0);
        style.setValue(draft.paper());
        hand.setSelected(draft.handwriting());
    }

    private void invalidate() {
        counter.setText(body.getLength() + " / 20000 字符");
        boolean hadPreview = shown != null;
        shown = null;
        image.setImage(null);
        placeholder.setVisible(true);
        placeholder.setManaged(true);
        if (hadPreview) {
            placeholder.setText("正文或样式已变化，请重新排版。");
            owner.note("当前预览已失效。按 Ctrl + 回车重新排版。", false);
        }
        pages.setText("未排版");
        for (var button : List.of(back, next, zoom, export, pdf)) button.setDisable(true);
        owner.changed();
    }

    Draft draft(String questions, List<String> answers, String requirements, List<String> reviewed,
                java.util.Optional<String> fingerprint) {
        return new Draft(title.getText(), body.getText(), style.getValue(), hand.isSelected(), questions, answers,
                requirements, reviewed, fingerprint);
    }

    boolean hasText() { return !body.getText().isBlank() || !title.getText().isBlank(); }

    void outline(String name, String text) {
        title.setText(name);
        body.setText(text);
        body.positionCaret(0);
    }

    StudySplit content() { return split; }

    boolean append(String text) {
        String separator = body.getText().isBlank() ? "" : "\n\n";
        if (body.getLength() + text.length() + separator.length() > 20000) {
            owner.note("追加后将超过 20000 字符。请缩短文稿或答案。", true);
            return false;
        }
        body.appendText(separator + text);
        body.end();
        return true;
    }

    void preview(boolean select) {
        Draft snapshot;
        try {
            snapshot = draft("", List.of(), "", List.of(), java.util.Optional.empty());
        } catch (IllegalArgumentException malformed) {
            owner.note("请检查文稿长度及是否含有不可见的控制符。", true);
            return;
        }
        if (select) owner.note("正在排版…", false);
        owner.work(() -> render(StudyPaper.compose(snapshot), 0), value -> {
            publish(value);
            if (select) {
                split.show(true);
                owner.note("已排版 " + value.paper.count() + " 页。导出为普通图片，请核对公式并选择合适的保存位置。", false);
            }
        }, "排版失败，请缩短内容或检查公式。");
    }

    private static Rendered render(StudyPaper paper, int page) {
        var pixelMap = paper.render(page);
        int[] pixels = ((DataBufferInt) pixelMap.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < pixels.length; i++) pixels[i] |= 0xff000000;
        return new Rendered(paper, page, pixels);
    }

    private int index() { return shown == null ? 0 : shown.index; }

    private void display(int index) {
        if (shown == null || index < 0 || index >= shown.paper.count()) return;
        var paper = shown.paper;
        owner.work(() -> render(paper, index), this::publish, "无法预览此页。");
    }

    private void publish(Rendered value) {
        shown = value;
        var page = new WritableImage(StudyPaper.WIDTH, StudyPaper.HEIGHT);
        page.getPixelWriter().setPixels(0, 0, StudyPaper.WIDTH, StudyPaper.HEIGHT,
                PixelFormat.getIntArgbPreInstance(), value.pixels, 0, StudyPaper.WIDTH);
        image.setImage(page);
        placeholder.setVisible(false);
        placeholder.setManaged(false);
        pages.setText("第 " + (value.index + 1) + " / " + value.paper.count() + " 页");
        back.setDisable(value.index == 0);
        next.setDisable(value.index + 1 == value.paper.count());
        zoom.setDisable(false);
        export.setDisable(false);
        pdf.setDisable(false);
        preview.setVvalue(0);
        preview.setHvalue(.5);
        resize();
    }

    private void zoom() {
        enlarged = !enlarged;
        zoom.setText(enlarged ? "整页" : "放大");
        preview.setFitToHeight(!enlarged);
        preview.setFitToWidth(!enlarged);
        preview.setVvalue(0);
        preview.setHvalue(0);
        resize();
    }

    private void resize() {
        var area = preview.getViewportBounds();
        image.setFitWidth(enlarged ? StudyPaper.WIDTH : Math.max(1, area.getWidth() - 32));
        image.setFitHeight(enlarged ? StudyPaper.HEIGHT : Math.max(1, area.getHeight() - 32));
    }

    private void export(boolean document) {
        if (shown == null) return;
        var paper = shown.paper;
        Path parent;
        try { parent = folder.apply(split.getScene().getWindow()); }
        catch (RuntimeException failure) {
            owner.note("无法选择目录。请检查本机文件权限。", true);
            return;
        }
        if (parent == null) return;
        owner.note("正在生成所有页面…", false);
        owner.work(() -> document ? StudyExport.pdf(paper, parent, clock) : StudyExport.png(paper, parent, clock),
                result -> owner.note("已导出 " + result.pages() + (document ? " 页 PDF" : " 张图片")
                        + "，位于所选目录下的 " + result.directory().getFileName() + "。未上传。", false),
                "导出失败。请检查目标目录的写入权限及可用空间。");
    }

    /** Cancel an in-flight optional handwriting job when the workbench is invalidated or closed. */
    void cancelHandwriting() {
        handwritingPane.cancelActive();
    }
}
