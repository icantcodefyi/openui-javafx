package dev.openuifx.examples;

import javafx.geometry.Pos;
import javafx.scene.control.Slider;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Line;

import java.util.function.DoubleConsumer;

import static dev.openuifx.examples.SheetUI.style;

/** A native keyboard-operable slider over a graduated tape with live progress rule. */
final class TapePosition extends StackPane {
    private final Slider slider = style(new Slider(0, 1, 0), "position");
    private final Region fill = style(new Region(), "tape-fill");
    private boolean moving;

    TapePosition(DoubleConsumer seek) {
        var marks = new Pane();
        marks.setMouseTransparent(true);
        marks.setMaxHeight(20);
        for (int i = 0; i <= 80; i++) {
            var tick = style(new Line(0, 0, 0, i % 10 == 0 ? 16 : i % 5 == 0 ? 10 : 5), "tick");
            tick.translateXProperty().bind(marks.widthProperty().subtract(6).multiply(i / 80d).add(3.5));
            tick.setTranslateY((20 - tick.getEndY()) / 2);
            marks.getChildren().add(tick);
        }
        fill.setMouseTransparent(true);
        fill.setMaxHeight(2);
        fill.setMinHeight(2);
        fill.prefWidthProperty().bind(marks.widthProperty().subtract(6).multiply(slider.valueProperty()));
        fill.maxWidthProperty().bind(fill.prefWidthProperty());
        fill.setTranslateX(3);
        StackPane.setAlignment(fill, Pos.CENTER_LEFT);

        slider.setBlockIncrement(.02);
        slider.setAccessibleText("Replay position");
        slider.valueProperty().addListener((o, old, value) -> {
            if (!moving) seek.accept(value.doubleValue());
        });
        getChildren().addAll(marks, fill, slider);
    }

    void move(double value) {
        moving = true;
        slider.setValue(value);
        moving = false;
    }
}
