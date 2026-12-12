package dev.openuifx.examples;

import javafx.animation.Interpolator;
import javafx.animation.ScaleTransition;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;

import static dev.openuifx.examples.SheetUI.*;

final class Plot extends StackPane {
    final VBox content = style(new VBox(16), "plot-content");
    final ScrollPane paper = scroll(content);
    private final Canvas grid = new Canvas();
    private final Region rule = style(new Region(), "rule");
    private final ScaleTransition draw = new ScaleTransition(Duration.millis(180), rule);
    private boolean dark;

    Plot() {
        setMinSize(0, 0);
        grid.setManaged(false);
        grid.setMouseTransparent(true);
        rule.setMouseTransparent(true);
        rule.setMaxHeight(2);
        rule.setVisible(false);
        setAlignment(rule, Pos.TOP_LEFT);
        rule.translateXProperty().bind(rule.scaleXProperty().subtract(1).multiply(rule.widthProperty()).divide(2));
        draw.setFromX(0);
        draw.setToX(1);
        draw.setInterpolator(Interpolator.EASE_OUT);
        draw.setOnFinished(e -> rule.setVisible(false));
        getChildren().addAll(grid, paper, rule);
    }

    private final StackPane shade = new StackPane();

    void settings(VBox fields) {
        if (closeSettings()) return;
        fields.setMaxSize(360, Region.USE_PREF_SIZE);
        shade.getChildren().setAll(fields);
        shade.setAlignment(Pos.TOP_RIGHT);
        shade.setOnMousePressed(e -> { if (e.getTarget() == shade) closeSettings(); });
        getChildren().add(shade);
    }

    boolean closeSettings() {
        return getChildren().remove(shade);
    }

    void mount() {
        rule.setVisible(true);
        draw.playFromStart();
    }

    void dark(boolean dark) {
        this.dark = dark;
        redraw();
    }

    @Override protected void layoutChildren() {
        super.layoutChildren();
        if (grid.getWidth() != getWidth() || grid.getHeight() != getHeight()) redraw();
    }

    private void redraw() {
        double w = getWidth(), h = getHeight();
        grid.setWidth(w);
        grid.setHeight(h);
        var g = grid.getGraphicsContext2D();
        g.clearRect(0, 0, w, h);
        g.setFill(Color.web(dark ? "#3A3934" : "#CFCABD"));
        for (int x = 16; x < w; x += 16)
            for (int y = 16; y < h; y += 16) g.fillRect(x, y, 1, 1);
        g.setStroke(Color.web(dark ? "#BBB7AD" : "#5C5A54"));
        for (double x : new double[]{16.5, w - 16.5}) {
            for (double y : new double[]{16.5, h - 16.5}) {
                g.strokeLine(x - 6, y, x + 6, y);
                g.strokeLine(x, y - 6, x, y + 6);
            }
        }
    }
}
