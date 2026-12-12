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
    private final ArrayDeque<Integer> samples = new ArrayDeque<>();
    private StreamMeter last;

    InstrumentStrip() {
        style(this, "strip");
        var graph = new Pane(plot);
        graph.setPrefSize(80, 24);
        graph.setMaxSize(80, 24);
        var block = style(new VBox(6,
                row(8, label("OPENUI  /  JAVAFX", "micro", "heavy"), gap(), project),
                row(8, scale, gap(), label(LocalDate.now().toString(), "micro"))), "title-block");
        block.setPrefWidth(304);
        getChildren().addAll(
                cell("TOK/S", row(8, rate, graph), "OpenUI lexer tokens per second · last ½ s, final average"),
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
                if (samples.size() > 40) samples.removeFirst();
                double max = samples.stream().mapToInt(i -> i).max().orElse(1);
                plot.getPoints().clear();
                int x = 80 - 2 * samples.size();
                for (int y : samples) {
                    plot.getPoints().addAll((double) x, 22 - 20 * y / Math.max(max, 1));
                    x += 2;
                }
            }
        }
        if (meter.firstPaint >= 0) paint.setText(meter.firstPaint + " ms");
        statements.setText(meter.resolved + " / " + (meter.resolved + meter.pending));
        reused.setText(String.valueOf(meter.reused));
        recreated.setText(String.valueOf(meter.recreated));
        if (meter.passes != Integer.parseInt(frame.getText().equals("—") ? "-1" : frame.getText())) {
            frame.setText(String.valueOf(meter.passes));
            recreated.setAccessibleText(meter.created + " created, " + meter.recreated + " recreated");
        }
    }
}
