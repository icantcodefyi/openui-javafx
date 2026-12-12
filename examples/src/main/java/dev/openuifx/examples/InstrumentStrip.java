package dev.openuifx.examples;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.*;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polyline;
import javafx.scene.text.Text;

import java.util.ArrayDeque;

import static dev.openuifx.examples.SheetUI.*;

final class InstrumentStrip extends HBox {
    private final Label rate = value(), paint = value(), statements = value(), reused = value(),
            recreated = value(), frames = value();
    private final Label reuseRatio = label("", "micro", "muted", "ratio");
    private final Label project = label("", "micro", "heavy");
    private final Label subtitle = label("", "micro", "muted");
    private final Label scale = label("", "micro");
    private final Polyline plot = style(new Polyline(), "trace");
    private final Line baseline = style(new Line(), "trace-axis");
    private final Pane graph = new Pane(baseline, plot);
    private final ArrayDeque<Integer> samples = new ArrayDeque<>();
    private StreamMeter last;

    InstrumentStrip() {
        style(this, "strip");
        graph.setMinWidth(32);
        graph.setPrefSize(72, 24);
        graph.setMaxSize(88, 24);
        HBox.setHgrow(graph, Priority.SOMETIMES);
        plot.setManaged(false);
        baseline.setManaged(false);
        graph.widthProperty().addListener(o -> trace());

        var word = miniWordmark();
        var block = style(new VBox(5,
                row(8, word, gap(), project),
                row(8, subtitle, gap(), scale)), "title-block");
        block.setPrefWidth(276);
        block.setMinWidth(220);

        var reusedBox = row(8, reused, reuseRatio);
        reusedBox.setAlignment(Pos.BASELINE_LEFT);

        getChildren().addAll(
                cell("TOK/S", row(8, rate, graph), "OpenUI lexer tokens per second · trailing 1 s window, final average"),
                cell("FIRST PAINT", paint, "Elapsed ms to first non-empty JavaFX layout pass"),
                cell("STATEMENTS", statements, "Parsed statements / total statements known"),
                cell("REUSED", reusedBox, "In-place component updates without node recreation (and reuse rate)"),
                cell("RECREATED", recreated, "Components recreated at a previously mounted key"),
                cell("FRAMES", frames, "Incremental reconciler render passes committed to the live tree"),
                block);
        clear();
    }

    /** Authentic OPENUI/FX title-block wordmark with vermilion slash (docs/brand/BRAND.md). */
    private static HBox miniWordmark() {
        var openui = style(new Text("OPENUI"), "title-word");
        var slash = style(new Text("/"), "title-word", "wordmark-slash");
        var fx = style(new Text("FX"), "title-word");
        var box = new HBox(openui, slash, fx);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private static Label value() { return label("—", "readout"); }

    private static VBox cell(String title, Region contents, String hint) {
        var cell = style(expand(new VBox(3, label(title, "micro", "muted"), contents)), "cell-meter");
        cell.setPrefWidth(104);
        cell.setMinWidth(Region.USE_COMPUTED_SIZE);
        Tooltip.install(cell, new Tooltip(hint));
        return cell;
    }

    void title(String sheetCode, String detail, String speed) {
        project.setText(sheetCode);
        subtitle.setText(detail);
        scale.setText(speed);
    }

    void title(String sheetCode, String speed) {
        title(sheetCode, "", speed);
    }

    void clear() {
        last = null;
        samples.clear();
        plot.setVisible(false);
        baseline.setVisible(false);
        plot.getPoints().clear();
        reuseRatio.setText("");
        for (var label : new Label[]{rate, paint, statements, reused, recreated, frames}) label.setText("—");
    }

    void refresh(StreamMeter meter, boolean timed) {
        if (meter == null) return;
        if (last != meter) {
            clear();
            last = meter;
        }
        if (timed) {
            Integer sample = meter.sample();
            if (sample != null) {
                rate.setText(sample.toString());
                samples.addLast(sample);
                boolean showTrace = samples.size() > 1;
                plot.setVisible(showTrace);
                baseline.setVisible(showTrace);
                if (samples.size() > 40) samples.removeFirst();
                trace();
            }
        }
        if (meter.firstPaint >= 0) update(paint, meter.firstPaint + " ms");
        update(statements, meter.resolved + " / " + (meter.resolved + meter.pending));
        update(reused, String.valueOf(meter.reused));
        int totalUpdates = meter.reused + meter.recreated;
        if (totalUpdates > 0) {
            int pct = (int) Math.round(100.0 * meter.reused / totalUpdates);
            update(reuseRatio, pct + "%");
        } else {
            update(reuseRatio, "");
        }
        update(recreated, String.valueOf(meter.recreated));
        update(frames, String.valueOf(meter.passes));
    }

    private void trace() {
        double w = graph.getWidth();
        baseline.setStartX(0);
        baseline.setEndX(w);
        baseline.setStartY(22.5);
        baseline.setEndY(22.5);
        double max = Math.max(1, samples.stream().mapToInt(i -> i).max().orElse(1));
        plot.getPoints().clear();
        int offset = 40 - samples.size();
        for (int y : samples) plot.getPoints().addAll(w * offset++ / 40, 21 - 19 * y / max);
    }

    private static void update(Label label, String value) {
        if (!value.equals(label.getText())) label.setText(value);
    }
}
