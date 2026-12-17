package dev.openuifx.components.support;

import javafx.geometry.Orientation;
import javafx.scene.canvas.Canvas;
import javafx.scene.layout.Region;

/**
 * Hosts a fixed-size canvas drawing and scales it down when the host is narrower than the
 * drawing, so a chart never holds its card wider than the surface.
 */
public final class ScaleToWidthPane extends Region {

    private final Canvas canvas;

    public ScaleToWidthPane(Canvas canvas) {
        this.canvas = canvas;
        getChildren().add(canvas);
        setMinHeight(USE_PREF_SIZE);
        canvas.widthProperty().addListener((obs, old, next) -> requestLayout());
        canvas.heightProperty().addListener((obs, old, next) -> requestLayout());
    }

    private double scaleFor(double width) {
        return width <= 0 || canvas.getWidth() <= 0 ? 1 : Math.min(1, width / canvas.getWidth());
    }

    @Override
    public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override
    protected double computeMinWidth(double height) {
        return 0;
    }

    @Override
    protected double computePrefWidth(double height) {
        return canvas.getWidth();
    }

    @Override
    protected double computePrefHeight(double width) {
        return canvas.getHeight() * scaleFor(width);
    }

    @Override
    protected void layoutChildren() {
        double scale = scaleFor(getWidth());
        canvas.setScaleX(scale);
        canvas.setScaleY(scale);
        // Scaling is about the centre, so centring the unscaled bounds centres the drawing.
        canvas.relocate((getWidth() - canvas.getWidth()) / 2, (getHeight() - canvas.getHeight()) / 2);
    }
}
