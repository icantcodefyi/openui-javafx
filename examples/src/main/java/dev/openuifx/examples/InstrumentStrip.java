package dev.openuifx.examples;

import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.*;
import javafx.scene.shape.Polyline;

import java.time.LocalDate;
import java.util.ArrayDeque;

import static dev.openuifx.examples.SheetUI.*;

final class InstrumentStrip extends HBox {
    private final Label rate = value(), paint = value(), statements = value(), reused = value(),
            recreated = value(), frame = value();
    private final Label project = label("", "micro", "heavy");
    private final Label scale = label("", "micro");
    private final Polyline plot = style(new Polyline(), "trace");
    private final Pane graph = new Pane(plot);
    private final ArrayDeque<Integer> samples = new ArrayDeque<>();
    private StreamMeter last;

    InstrumentStrip() {
        style(this, "strip");
        graph.setMinWidth(0);
        plot.setManaged(false);
        graph.widthProperty().addListener(o -> trace());
        graph.setPrefSize(80, 24);
        graph.setMaxSize(80, 24);
        var block = style(new VBox(6,
                row(8, label("OPENUI  /  JAVAFX", "micro", "heavy"), gap(), project),
                row(8, scale, gap(), label(LocalDate.now().toString(), "micro"))), "title-block");
        block.setPrefWidth(304);
        block.setMinWidth(254);
        getChildren().addAll(
                cell("TOK/S", row(8, rate, graph), "OpenUI lexer tokens per second · last second, final average"),
                cell("FIRST PAINT", paint, "Time to first nonempty JavaFX layout, before display compositing"),
                cell("STATEMENTS", statements, "Complete statements / total known, including pending"),
                cell("REUSED", reused, "Successful in-place component updates"),
                cell("RECREATED", recreated, "Component creations at previously mounted keys"),
                cell("PASS", frame, "Successful root renders"),
                block);
        clear();
    }

    private static Label value() { return label("—", "readout"); }

    private static VBox cell(String title, Region contents, String hint) {
        var cell = style(expand(new VBox(3, label(title, "micro", "muted"), contents)), "cell-meter");
        cell.setPrefWidth(110);
        cell.setMinWidth(Region.USE_COMPUTED_SIZE);
        Tooltip.install(cell, new Tooltip(hint));
        return cell;
    }

    void title(String sheet, String speed) {
        project.setText(sheet);
        scale.setText("SCALE   " + speed);
    }

    void clear() {
        last = null;
        samples.clear();
        plot.setVisible(false);
        plot.getPoints().clear();
        for (var label : new Label[]{rate, paint, statements, reused, recreated, frame}) label.setText("—");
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
                plot.setVisible(samples.size() > 1);
                if (samples.size() > 40) samples.removeFirst();
                trace();
            }
        }
        if (meter.firstPaint >= 0) update(paint, meter.firstPaint + " ms");
        update(statements, meter.resolved + " / " + (meter.resolved + meter.pending));
        update(reused, String.valueOf(meter.reused));
        update(recreated, String.valueOf(meter.recreated));
        update(frame, String.valueOf(meter.passes));
    }

    private void trace() {
        double max = Math.max(1, samples.stream().mapToInt(i -> i).max().orElse(1));
        plot.getPoints().clear();
        int offset = 40 - samples.size();
        for (int y : samples) plot.getPoints().addAll(graph.getWidth() * offset++ / 40, 22 - 20 * y / max);
    }

    private static void update(Label label, String value) {
        if (!value.equals(label.getText())) label.setText(value);
    }
}
