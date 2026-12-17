package dev.openuifx.examples;

import com.openui.lang.OpenUIError;
import dev.openuifx.OpenUIView;
import javafx.animation.PauseTransition;
import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.shape.Circle;
import javafx.util.Duration;

import java.util.List;
import java.util.function.IntConsumer;

import static dev.openuifx.examples.SheetUI.*;

/** Paste &amp; stream: an editable source pane, rendered at once or streamed at a chosen pace. */
final class PasteBench {
    static final String EXAMPLE = """
            root = Stack([header, chart, note])
            header = CardHeader(
              "Your program",
              "Edit the source, then Render or Stream it")
            chart = BarChart(days, [signups])
            days = ["Mon", "Tue", "Wed", "Thu", "Fri"]
            signups = Series("Signups", [12, 19, 17, 26, 31])
            note = Callout(
              "info", "Try breaking it",
              "Rename a chart or delete a line to see diagnostics.")
            """;
    private static final int[] CHUNKS = {1, 4, 16, 64, 256};
    private static final int[] RATES = {20, 100, 200, 800, 3200};
    /** Time one frame may spend pushing chunks, so single characters at a high rate stay responsive. */
    private static final long FRAME_BUDGET_NANOS = 8_000_000;

    private final Playground app;
    private final TextArea editor = style(new TextArea(EXAMPLE), "bench-editor");
    private final SourceTape tape;
    private final VBox pane;
    private final Label caret = label("", "micro", "muted");
    private final Label count = label("", "micro", "heavy");
    private final VBox problems = new VBox();
    private final Circle dot = style(new Circle(3), "status-dot");
    private final Label state = label("", "micro");
    private final Label progress = label("", "micro");
    private final ProgressBar bar = style(new ProgressBar(0), "bench-progress");
    private final Label title = label("Paste & stream", "heading");
    private final Button render = style(button("Render", "Render at once · " + Playground.MOD + "Enter",
            this::render), "transport-btn");
    private final Button stream = style(button("Stream", "Stream or stop · " + Playground.MOD + "Shift+Enter",
            this::toggle), "primary", "transport-btn");
    private final Button restart = style(button("Restart", "Stream again from the start · " + Playground.MOD + "R",
            this::stream), "transport-btn");
    private final HBox transport;
    private final PauseTransition check = new PauseTransition(Duration.millis(300));
    private OpenUIView view;
    private PasteStream run;
    private boolean streaming;
    private int chunk = 4, rate = 200;
    /** The source the sheet currently shows in full, or null after an edit or a partial stream. */
    private String rendered;

    PasteBench(Playground app, Runnable hide) {
        this.app = app;
        this.tape = new SourceTape(hide);
        editor.setAccessibleText("OpenUI Lang source");
        editor.setPromptText("Paste or type OpenUI Lang. Start with: root = Stack([...])");
        editor.textProperty().addListener((o, old, text) -> {
            rendered = null;
            setState("EDITED", "warn");
            check.playFromStart();
        });
        editor.caretPositionProperty().addListener(o -> caret());
        check.setOnFinished(e -> report());
        tape.setVisible(false);

        var header = style(row(8, label("SOURCE", "micro", "heavy"), gap(),
                button("Example", "Restore the example program", () -> replace(EXAMPLE)),
                button("Clear", "Empty the editor", () -> replace("")),
                button("Hide", "Hide the source pane", hide)), "toolbar");
        var list = scroll(problems);
        list.setPrefHeight(132);
        list.setMinHeight(72);
        var editing = new VBox(header, expand(editor),
                style(row(8, caret), "tape-state"),
                style(new VBox(6, count, list), "diagnostics"));
        style(editing, "tape");
        pane = new VBox(expand(new StackPane(editing, tape)));
        pane.setMinWidth(0);
        tape.visibleProperty().addListener((o, old, shown) -> editing.setVisible(!shown));

        bar.setMaxWidth(Double.MAX_VALUE);
        bar.setMinWidth(24);
        bar.setAccessibleText("Stream progress");
        progress.setMinWidth(36);
        transport = style(row(8,
                label("CHUNK", "micro", "muted"),
                menu("Characters per chunk", CHUNKS, chunk, value -> value + (value == 1 ? " char" : " chars"),
                        value -> chunk = value),
                label("RATE", "micro", "muted"),
                menu("Characters per second", RATES, rate, value -> value + " ch/s", value -> rate = value),
                expand(bar), progress), "transport");
        caret();
    }

    private interface Format { String of(int value); }

    private MenuButton menu(String hint, int[] values, int initial, Format format, IntConsumer choose) {
        var menu = style(new MenuButton(format.of(initial)), "speed", "pace");
        menu.setTooltip(new Tooltip(hint));
        menu.setAccessibleText(hint);
        for (int value : values) {
            var item = new MenuItem(format.of(value));
            item.setOnAction(e -> {
                choose.accept(value);
                menu.setText(format.of(value));
                if (run != null) run.pace(chunk, rate);
                app.pasteTitle(pace());
            });
            menu.getItems().add(item);
        }
        return menu;
    }

    Node pane() { return pane; }
    SourceTape tape() { return tape; }
    TextArea editor() { return editor; }
    boolean streaming() { return streaming; }
    /** An instant render has no token rate to report. */
    boolean timed() { return run != null; }

    void compact(boolean compact) {
        title.setVisible(!compact);
        title.setManaged(!compact);
    }

    /** Puts the controls around the sheet and renders whatever the editor holds. */
    void show() {
        app.toolbar(title, style(row(6, dot, state), "status-cluster"), gap(), render, stream, restart);
        app.dock(transport);
        render();
        editor.requestFocus();
    }

    void leave() {
        stop();
        check.stop();
    }

    void render() {
        halt();
        String source = editor.getText();
        if (source.isBlank()) {
            empty();
            return;
        }
        run = null;
        view = fresh(source);
        app.receive(source, source, true);
        rendered = source;
        finished("RENDERED");
    }

    void stream() {
        halt();
        String source = editor.getText();
        if (source.isBlank()) {
            empty();
            return;
        }
        view = fresh(source);
        run = new PasteStream(source, chunk, rate);
        rendered = null;
        streaming = true;
        editor.setEditable(false);
        tape.show("", true);
        tape.setVisible(true);
        stream.requestFocus();
        check.stop();
        list(List.of(), "DIAGNOSTICS  /  AFTER THE STREAM");
        setState("STREAMING", "active");
        controls();
        progress(0);
    }

    private void toggle() {
        if (streaming) stop();
        else stream();
    }

    /** Stops the stream and keeps the partial sheet. */
    void stop() {
        if (!streaming) return;
        halt();
        app.pausePaste();
        setState("STOPPED", "warn");
        report();
    }

    private void halt() {
        streaming = false;
        editor.setEditable(true);
        tape.setVisible(false);
        controls();
    }

    void tick(long now) {
        if (!streaming) return;
        run.tick(now);
        var delta = new StringBuilder();
        long deadline = System.nanoTime() + FRAME_BUDGET_NANOS;
        for (String piece; System.nanoTime() < deadline && (piece = run.next()) != null; delta.append(piece)) {
            view.push(piece);
            view.flush(); // One parse per chunk, so the chunk size means what it says.
        }
        if (delta.isEmpty()) return;
        boolean done = run.done();
        app.reflect(delta.toString(), run.sent(), done);
        progress(run.fraction());
        if (done) {
            rendered = run.text();
            halt();
            finished("COMPLETE");
        }
    }

    private OpenUIView fresh(String source) {
        var next = app.pasteView(source, pace());
        // Tool calls can fail after the render that started them.
        next.getErrors().addListener((ListChangeListener<OpenUIError>) change -> {
            if (next == view && !streaming && rendered != null) report();
        });
        return next;
    }

    private void finished(String word) {
        check.stop();
        progress(1);
        controls();
        report();
        setState(word, "idle");
    }

    private void empty() {
        view = null;
        run = null;
        rendered = null;
        app.pasteEmpty(pace());
        progress(0);
        controls();
        report();
        setState("EMPTY", "idle");
    }

    private void replace(String text) {
        stop();
        editor.setText(text);
        render();
        editor.requestFocus();
    }

    private void controls() {
        stream.setText(streaming ? "Stop" : "Stream");
        stream.setGraphic(glyph(streaming ? ICON_PAUSE : ICON_PLAY, false));
        restart.setDisable(run == null);
    }

    private void report() {
        String source = editor.getText();
        var items = Diagnostics.of(source, view != null && source.equals(rendered) ? view.getErrors() : List.of());
        list(items, "DIAGNOSTICS  /  " + items.size());
    }

    private void list(List<Diagnostics.Item> items, String heading) {
        setTrackedText(count, heading);
        problems.getChildren().clear();
        for (var item : items) {
            var line = button(item.toString(), null, () -> jump(item.line()));
            line.getStyleClass().add("diagnostic");
            line.setWrapText(true);
            line.setMinWidth(0);
            line.setMaxWidth(Double.MAX_VALUE);
            line.setMinHeight(Region.USE_PREF_SIZE);
            problems.getChildren().add(line);
        }
        if (items.isEmpty() && !streaming) problems.getChildren().add(label("No problems found", "muted", "guide-copy"));
    }

    /** Selects a source line, counted from 1. */
    void jump(int number) {
        if (number < 1) return;
        String text = editor.getText();
        int start = 0;
        for (int i = 1; i < number && text.indexOf('\n', start) >= 0; i++) start = text.indexOf('\n', start) + 1;
        int end = text.indexOf('\n', start);
        editor.requestFocus();
        editor.selectRange(start, end < 0 ? text.length() : end);
    }

    private void caret() {
        String text = editor.getText();
        int at = Math.min(editor.getCaretPosition(), text.length());
        int line = 1, column = 1;
        for (int i = 0; i < at; i++) {
            if (text.charAt(i) == '\n') {
                line++;
                column = 1;
            } else column++;
        }
        setTrackedText(caret, "LN %d  ·  COL %d".formatted(line, column));
    }

    private void progress(double fraction) {
        bar.setProgress(fraction);
        progress.setText("%3d%%".formatted((int) (100 * fraction)));
    }

    private String pace() { return chunk + " CH · " + rate + "/S"; }

    private void setState(String word, String kind) {
        state.setText("[ " + word + " ]");
        state.getStyleClass().removeAll("signal", "ochre-text", "muted");
        dot.getStyleClass().removeAll("active-dot", "warn-dot", "idle-dot");
        state.getStyleClass().add(switch (kind) { case "active" -> "signal"; case "warn" -> "ochre-text"; default -> "muted"; });
        dot.getStyleClass().add(switch (kind) { case "active" -> "active-dot"; case "warn" -> "warn-dot"; default -> "idle-dot"; });
    }
}
